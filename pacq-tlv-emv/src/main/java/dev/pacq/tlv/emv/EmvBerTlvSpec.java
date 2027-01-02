/*
 * Copyright 2026 the pacq authors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package dev.pacq.tlv.emv;

import cz.gil.outcome.Outcome;
import dev.pacq.ber.tlv.internal.BerTlvCodec;
import dev.pacq.ber.tlv.internal.OctetForm;
import dev.pacq.core.FieldKey;
import dev.pacq.core.Message;
import dev.pacq.core.MessageBuilder;
import dev.pacq.core.PacqBuf;
import dev.pacq.core.PacqSpec;
import dev.pacq.core.ParseResult;
import dev.pacq.core.sensitivity.FieldSensitivity;

import java.util.Map;
import java.util.Objects;

/**
 * The public factory/entry type for the EMV BER-TLV format module: {@link #parse(PacqBuf)}
 * and {@link #serialize(Message)} are the two static orchestration entry points, and this class
 * itself is the phantom {@code S} marker every {@link EmvTags}/{@link EmvTemplates}
 * {@link FieldKey} is scoped to.
 *
 * <p><strong>Design approach.</strong> {@code PacqSpec.parse} is a fixed, linear, declared-field
 * loop, while the tags of a BER-TLV stream are only known from the stream. The BER-TLV reader of
 * {@code pacq-ber-tlv} therefore pre-scans the tag and length octets without consuming them, recursively
 * for constructed templates, and assembles a {@code PacqSpec<EmvBerTlvSpec>} for this one message: one field per
 * item, a {@code childFormat} field for a template. The <em>same</em> phantom type
 * ({@code EmvBerTlvSpec}) scopes the {@link FieldKey}s of every nesting level — a template's value is
 * itself a {@code Message<EmvBerTlvSpec>} — so every {@link EmvTags}/{@link EmvTemplates} constant
 * resolves identically regardless of nesting depth.
 *
 * <p><strong>Tree.</strong> Every item, primitive or constructed, is one node that spans the tag, the
 * length and the value; the tag and length octets are its prefixes
 * ({@link dev.pacq.core.field.FieldNode#prefixes()}).
 *
 * <p><strong>Repeated tags.</strong> A tag that comes again at the same level is the next occurrence of
 * its field: {@link Message#get} returns the first value, {@link Message#getAll} all of them in wire
 * order.
 *
 * <p><strong>Hex text.</strong> {@code parse}, {@code serialize} and {@code childSpec} of this class are for
 * binary data. {@link #asHexText()} gives the same for data that comes as hex characters.
 *
 * <h2>Thread Safety</h2>
 * <p>Stateless — safe for concurrent use. Each {@link #parse(PacqBuf)}/{@link #serialize(Message)}
 * call assembles and discards its own per-call {@code PacqSpec} tree; no state is shared across
 * calls.</p>
 */
public final class EmvBerTlvSpec {

    /**
     * Singleton phantom-marker instance used to scope every {@link EmvTags}/{@link EmvTemplates}
     * {@link FieldKey} via {@link PacqSpec#builder(Object)} and
     * {@link MessageBuilder#forSpec(Object)} — never constructed by callers directly (no
     * public constructor) — reachable only via {@link #marker()}. Reused, safely, as the marker for
     * every nesting level's per-message {@code PacqSpec<EmvBerTlvSpec>}: {@link PacqSpec.Builder}
     * allocates its own fresh {@code FieldKeyRegistry} per {@code builder(...)} call, so reusing
     * this one singleton instance across many independent (outer and nested) builder calls carries
     * no cross-contamination risk.
     */
    private static final EmvBerTlvSpec MARKER = new EmvBerTlvSpec();

    private EmvBerTlvSpec() {
        // phantom marker / static-entry-point class — no public instances
    }

    /**
     * Returns the singleton phantom-marker instance that scopes every {@link EmvTags}/
     * {@link EmvTemplates} {@link FieldKey}, for use as the {@code spec} argument to
     * {@link MessageBuilder#forSpec(Object)} when building a {@code Message<EmvBerTlvSpec>} by
     * hand ({@code EmvBerTlvSpec} itself has no public constructor, so
     * this is the only way to obtain a valid scoping instance).
     *
     * @return the stable, immutable singleton marker instance; never {@code null}.
     */
    public static EmvBerTlvSpec marker() {
        return MARKER;
    }

    /**
     * Returns the reader and writer of EMV data in hex text, where each octet is two hex characters in ASCII.
     * The keys are those of {@link EmvTags} and {@link EmvTemplates} and the values are the same as in binary.
     *
     * @return the reader and writer; never {@code null}.
     */
    public static EmvHexText asHexText() {
        return EmvHexText.INSTANCE;
    }

    /**
     * Parses a BER-TLV stream (one or more concatenated TLV items, recursively including any
     * constructed template's nested children) into a coverage-complete {@link ParseResult}.
     *
     * <p>Never throws on malformed/truncated/adversarial input: a truncated tag, a length
     * octet claiming more bytes than remain, a long-form length-of-length that overruns the
     * buffer, or a constructed template whose declared length exceeds its own content is returned
     * as a failure {@link ParseResult} at the correct absolute byte offset — never an exception.
     * Its tree holds the items before the error, also those inside an unfinished template, and one
     * masked node with the bytes after them.
     * Up to 99 templates inside each other are read; one more is a depth-limit data error, never a
     * {@link StackOverflowError}. The time grows with the size times the nesting depth; limit the
     * size of input you do not trust.
     *
     * @param buf the input buffer; must not be {@code null}.
     * @return a {@link ParseResult} carrying the full tree + message on success, or the tree
     *         read so far + error on failure. Never {@code null}; never throws on bad data.
     * @throws NullPointerException if {@code buf} is {@code null}.
     */
    public static ParseResult<EmvBerTlvSpec> parse(PacqBuf buf) {
        Objects.requireNonNull(buf, "buf");
        return BerTlvCodec.parse(buf, EmvDictionary.DEFAULT, OctetForm.BINARY);
    }

    /**
     * Parses as {@link #parse(PacqBuf)} does and also applies the sensitivity the caller gives to
     * further tags, at every nesting level. Without it the value of a proprietary tag is displayed.
     * <pre>{@code
     * EmvBerTlvSpec.parse(buf, Map.of("DF01", FieldSensitivity.masked()));
     * }</pre>
     *
     * <p>The tags this module protects itself (track data 56, 57 and 9F6B, the PAN 5A and the
     * cryptogram 9F26) cannot be set. A template can be masked or hidden, but not given a custom
     * transform. A hidden template hides everything in it. A masked one masks the tags in it, except a
     * tag with its own custom transform: that one is displayed as the transform returns it. The same
     * holds in a masked field of a host message. The map affects only what is displayed, never the
     * values in the message.
     *
     * @param buf              the input buffer; must not be {@code null}.
     * @param tagSensitivities the sensitivity by the hex form of the tag, in upper or lower case; must
     *                         not be {@code null}. A tag that is not in the data has no effect.
     * @return the result, as {@link #parse(PacqBuf)} returns it.
     * @throws NullPointerException     if an argument, a key or a value is {@code null}.
     * @throws IllegalArgumentException if a key is not one BER-TLV tag, is given twice in different
     *                                  case, or cannot be set.
     */
    public static ParseResult<EmvBerTlvSpec> parse(PacqBuf buf, Map<String, FieldSensitivity> tagSensitivities) {
        Objects.requireNonNull(buf, "buf");
        return BerTlvCodec.parse(buf, EmvDictionary.with(tagSensitivities), OctetForm.BINARY);
    }

    /**
     * Serializes a previously parsed (or hand-built) {@code Message<EmvBerTlvSpec>} back to BER-TLV
     * wire bytes.
     *
     * <p>The items are written in the order of {@link Message#fieldIds()}: the wire order for a
     * parsed message, <strong>the order of the builder calls for a hand-built one</strong>. A tag
     * added to a parsed message comes last. Any tag can be written, also one that has no constant in
     * {@link EmvTags}.
     *
     * <p>Byte-identity: a message obtained from {@link #parse(PacqBuf)} and not changed
     * serializes to the original input bytes, repeated tags included, if the input encodes its
     * lengths in the shortest form. The length octets are derived from the current values on every
     * call, those of a template from its encoded content (see {@code META-INF/recomputation.md}).
     *
     * <p>A field whose id is not the hex form of one BER-TLV tag, or whose value does not fit the
     * tag (a nested message for a constructed tag, a byte array for a primitive one), is a
     * {@code SerializationError} that names it. More than 99 templates inside each other are one too,
     * as in {@link #parse(PacqBuf)}, so what is written can be read back.
     *
     * @param message the message to serialize; must not be {@code null}.
     * @return {@code Outcome.success(bytes)} with the concatenated wire bytes on success, or
     *         {@code Outcome.failure(serializationError)} on failure. Never {@code null}; never
     *         throws on bad data.
     * @throws NullPointerException if {@code message} is {@code null}.
     */
    public static Outcome<byte[]> serialize(Message<EmvBerTlvSpec> message) {
        Objects.requireNonNull(message, "message");
        return BerTlvCodec.serialize(message, EmvDictionary.DEFAULT, OctetForm.BINARY);
    }

    /**
     * Returns the assembled {@code PacqSpec<EmvBerTlvSpec>} for a BER-TLV stream, so another format
     * module can graft EMV data into one of its own fields via
     * {@link PacqSpec.Builder#withChildFormat(FieldKey, int, PacqSpec)} (for example field 55 of
     * ISO 8583). The returned spec is exactly the one {@link #parse(PacqBuf)} would assemble for the
     * same bytes, so the grafted subtree surfaces as a coverage-complete {@code STRUCTURE} of EMV tag
     * nodes and re-serializes byte-identically if its lengths are in the shortest form.
     *
     * <p>The stream is pre-scanned without consuming {@code content}. Never throws on
     * malformed/truncated/adversarial content: if the stream cannot be scanned, the returned spec
     * reads the items before the error and then fails. Its error offsets count from
     * {@code content}'s reader index, so the graft shifts them to absolute ones once. An error inside
     * a template is wrapped once per level; {@code ParseError.deepest()} is the original one. When two
     * templates inside each other both claim more bytes than there are, {@link #parse(PacqBuf)}
     * reports the outer one, while the deepest error of the graft is the inner one.
     *
     * <p>The host field takes one nesting level, so in a field of a host message 98 templates fit
     * inside each other, for reading and for writing.
     *
     * @param content the BER-TLV bytes the spec will later parse (typically a slice covering exactly
     *                the grafted field's content); must not be {@code null}.
     * @return a freshly assembled spec; never {@code null}.
     * @throws NullPointerException if {@code content} is {@code null}.
     */
    public static PacqSpec<EmvBerTlvSpec> childSpec(PacqBuf content) {
        Objects.requireNonNull(content, "content");
        return BerTlvCodec.childSpec(content, EmvDictionary.DEFAULT, OctetForm.BINARY);
    }

    /**
     * Returns the spec of {@link #childSpec(PacqBuf)} with the sensitivity the caller gives to further
     * tags, under the rules of {@link #parse(PacqBuf, Map)}. Writing needs no such map: use
     * {@link #childSpec(Message)}.
     *
     * @param content          the BER-TLV bytes the spec will later parse; must not be {@code null}.
     * @param tagSensitivities the sensitivity by the hex form of the tag, in upper or lower case; must
     *                         not be {@code null}.
     * @return a freshly assembled spec; never {@code null}.
     * @throws NullPointerException     if an argument, a key or a value is {@code null}.
     * @throws IllegalArgumentException if a key is not one BER-TLV tag, is given twice in different
     *                                  case, or cannot be set.
     */
    public static PacqSpec<EmvBerTlvSpec> childSpec(PacqBuf content, Map<String, FieldSensitivity> tagSensitivities) {
        Objects.requireNonNull(content, "content");
        return BerTlvCodec.childSpec(content, EmvDictionary.with(tagSensitivities), OctetForm.BINARY);
    }

    /**
     * Returns the {@code PacqSpec<EmvBerTlvSpec>} that serializes {@code message}, for use as the
     * grafted child spec when a host module serializes a message whose EMV field holds
     * {@code message} (the serialize-side counterpart of {@link #childSpec(PacqBuf)}). It writes the
     * items exactly as {@link #serialize(Message)} does. The nesting limit is the one of
     * {@link #childSpec(PacqBuf)}.
     *
     * @param message the EMV message the spec will later serialize; must not be {@code null}.
     * @return a freshly assembled spec; never {@code null}.
     * @throws NullPointerException if {@code message} is {@code null}.
     */
    public static PacqSpec<EmvBerTlvSpec> childSpec(Message<EmvBerTlvSpec> message) {
        Objects.requireNonNull(message, "message");
        return BerTlvCodec.childSpec(message, EmvDictionary.DEFAULT, OctetForm.BINARY);
    }
}
