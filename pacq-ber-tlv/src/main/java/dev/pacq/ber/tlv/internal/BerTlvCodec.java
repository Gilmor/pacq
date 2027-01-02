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
package dev.pacq.ber.tlv.internal;

import cz.gil.outcome.Cause;
import cz.gil.outcome.Outcome;
import dev.pacq.core.FieldId;
import dev.pacq.core.FieldKey;
import dev.pacq.core.Message;
import dev.pacq.core.PacqBuf;
import dev.pacq.core.PacqSpec;
import dev.pacq.core.ParseResult;
import dev.pacq.core.StringFieldId;
import dev.pacq.core.field.PrefixKind;
import dev.pacq.core.layer.Layer;
import dev.pacq.core.layer.ParseCtx;
import dev.pacq.core.layer.PrefixPart;
import dev.pacq.core.layer.PrefixedLayer;
import dev.pacq.core.layer.SerCtx;
import dev.pacq.core.outcome.PacqError;
import dev.pacq.core.outcome.ParseError;
import dev.pacq.core.outcome.SerializationError;
import dev.pacq.core.sensitivity.FieldSensitivity;
import io.vavr.collection.List;
import io.vavr.control.Either;
import io.vavr.control.Option;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.Objects;

/**
 * The reader and writer of BER-TLV streams: the recursive scan of tags and lengths and the assembly of a
 * {@link PacqSpec} for one message. What a tag means comes from a {@link TagDictionary}, how the wire carries an
 * octet from an {@link OctetForm}.
 *
 * <p>{@link #parse} first walks the buffer without consuming it and lists every TLV item in stream order,
 * descending into the value of a constructed one. It then builds a matching {@link PacqSpec} and hands it the
 * whole buffer. Every item is one field with its tag and length as prefixes; a repeated tag is the next
 * occurrence of its field.
 *
 * <p>A scan that fails keeps what it has read: the spec declares the items before the error, also those inside
 * an unfinished template, and then fails.
 *
 * <h2>Thread Safety</h2>
 * <p>Stateless static utility — safe for concurrent use. Each call assembles and discards its own
 * {@code PacqSpec} tree.
 */
public final class BerTlvCodec {

    /**
     * The maximum nesting depth for reading and for writing, equal to {@code PacqSpec}'s own
     * default {@code depthLimit}. The TLV stream itself is level 1, so 99 templates fit inside each
     * other.
     *
     * <p>The scan and the assembly of the spec for writing both recurse before {@code PacqSpec}'s
     * guard is reached, so each enforces this bound itself; a genuinely adversarial input would
     * otherwise exhaust the Java call stack there. The assembled spec is also built with
     * {@code withDepthLimit(DEPTH_LIMIT)} explicitly, so all guards agree.
     */
    static final int DEPTH_LIMIT = 100;

    private static final int CONSTRUCTED_BIT = 0x20;

    private BerTlvCodec() {
        // static utility class — no instances
    }

    // -----------------------------------------------------------------------
    // Entry points
    // -----------------------------------------------------------------------

    /**
     * Parses a BER-TLV stream.
     *
     * <p>A malformed stream is reported with the error of the scan itself, whose offset is that of
     * the bad byte also when it lies inside a template.
     *
     * @param buf        the input buffer; must not be {@code null}.
     * @param dictionary the meaning of the tags; must not be {@code null}.
     * @param form       how the wire carries an octet; must not be {@code null}.
     * @param <S>        the marker type.
     * @return the full tree and the message on success, or the tree read so far and the error on
     *         failure. Never {@code null}; never throws on bad data.
     * @throws NullPointerException if an argument is {@code null}.
     */
    public static <S> ParseResult<S> parse(PacqBuf buf, TagDictionary<S> dictionary, OctetForm form) {
        int base = Objects.requireNonNull(buf, "buf").readerIndex();
        Scan scan = scanItems(buf, base, buf.writerIndex(), 1, form);
        ParseResult<S> result = buildSpec(scan, base, dictionary, form).parse(buf);
        return scan.failure().isDefined()
                ? ParseResult.failure(result.rootNode(), scan.failure().get())
                : result;
    }

    /**
     * Writes a message as a BER-TLV stream.
     *
     * @param message    the message; must not be {@code null}.
     * @param dictionary the meaning of the tags; must not be {@code null}.
     * @param form       how the wire carries an octet; must not be {@code null}.
     * @param <S>        the marker type.
     * @return the bytes, or a {@link SerializationError}. Never {@code null}; never throws on bad data.
     * @throws NullPointerException if an argument is {@code null}.
     */
    public static <S> Outcome<byte[]> serialize(Message<S> message, TagDictionary<S> dictionary, OctetForm form) {
        return childSpec(message, dictionary, form).serialize(message);
    }

    /**
     * Assembles the {@link PacqSpec} that parses {@code buf}'s remaining content, for grafting into
     * a host format's {@code childFormat} field. If the scan fails, the returned spec declares
     * what was read and then fails its parse with the scan error.
     *
     * @param buf        the content to scan (not consumed); must not be {@code null}.
     * @param dictionary the meaning of the tags; must not be {@code null}.
     * @param form       how the wire carries an octet; must not be {@code null}.
     * @param <S>        the marker type.
     * @return the assembled spec, whose error offsets count from the reader index of {@code buf};
     *         never {@code null}.
     * @throws NullPointerException if an argument is {@code null}.
     */
    public static <S> PacqSpec<S> childSpec(PacqBuf buf, TagDictionary<S> dictionary, OctetForm form) {
        int base = Objects.requireNonNull(buf, "buf").readerIndex();
        return buildSpec(scanItems(buf, base, buf.writerIndex(), 1, form), base, dictionary, form);
    }

    /**
     * Assembles the {@link PacqSpec} that serializes {@code message}: one field per
     * {@link Message#fieldIds()} entry, in that order. A field that cannot be written as a TLV item
     * is declared with a layer that returns a {@link SerializationError} naming it. A template that
     * would go deeper than {@link #DEPTH_LIMIT} is such a field, so any depth of {@code message} is
     * safe here.
     *
     * @param message    the message to serialize; must not be {@code null}.
     * @param dictionary the meaning of the tags; must not be {@code null}.
     * @param form       how the wire carries an octet; must not be {@code null}.
     * @param <S>        the marker type.
     * @return the assembled spec; never {@code null}.
     * @throws NullPointerException if an argument is {@code null}.
     */
    public static <S> PacqSpec<S> childSpec(Message<S> message, TagDictionary<S> dictionary, OctetForm form) {
        return childSpec(Objects.requireNonNull(message, "message"), dictionary, form, 1);
    }

    /**
     * Returns whether {@code id} is the hex form, in any letter case, of exactly one BER-TLV tag.
     *
     * @param id the id of a field; must not be {@code null}.
     * @return {@code true} for a tag.
     */
    public static boolean isTag(FieldId id) {
        return tagOf(id).isDefined();
    }

    /**
     * Returns whether a tag is constructed, that is bit 6 ({@code 0x20}) of its first octet.
     *
     * @param firstOctet the first octet of the tag, unsigned.
     * @return {@code true} for a constructed tag, {@code false} for a primitive one.
     */
    public static boolean isConstructed(int firstOctet) {
        return (firstOctet & CONSTRUCTED_BIT) != 0;
    }

    /**
     * Returns whether {@code id} names a constructed tag.
     *
     * @param id the id of a field; must not be {@code null}.
     * @return {@code true} for a constructed tag; {@code false} for a primitive one and for an id that is no tag.
     */
    public static boolean isConstructed(FieldId id) {
        return tagOf(id).exists(TagInfo::constructed);
    }

    // -----------------------------------------------------------------------
    // Assembly for writing
    // -----------------------------------------------------------------------

    private static <S> PacqSpec<S> childSpec(
            Message<S> message, TagDictionary<S> dictionary, OctetForm form, int depth) {
        PacqSpec.Builder<S> builder = newBuilder(dictionary);
        for (FieldId id : message.fieldIds()) {
            Object value = message.navigate(id).get();
            Option<TagInfo> tag = tagOf(id);
            if (tag.isEmpty()) {
                addUnwritable(builder, id, "field " + id.asText() + " is not a BER-TLV tag");
            } else if (tag.get().constructed()) {
                addTemplate(builder, id, tag.get(), value, dictionary.template(tag.get().hex()), form, depth);
            } else {
                addPrimitive(builder, id, tag.get(), value, dictionary.primitive(tag.get().hex()), form);
            }
        }
        return builder.build();
    }

    private static <S, T> void addPrimitive(PacqSpec.Builder<S> builder, FieldId id, TagInfo tag, Object value,
                                            TagDictionary.Primitive<T> meaning, OctetForm form) {
        if (meaning.form().accepts(value)) {
            addPrimitive(builder, id, tag.octets(), meaning, form);
        } else {
            addUnwritable(builder, id,
                    "the value of tag " + id.asText() + " must be " + meaning.form().description());
        }
    }

    private static <S, C> void addTemplate(PacqSpec.Builder<S> builder, FieldId id, TagInfo tag, Object value,
                                           TagDictionary.Template<C> meaning, OctetForm form, int depth) {
        if (!(value instanceof Message<?> nested)) {
            addUnwritable(builder, id, "the value of tag " + id.asText() + " must be a nested message");
        } else if (depth >= DEPTH_LIMIT) {
            addUnwritable(builder, id, "template " + id.asText()
                    + ": RECURSION_LIMIT_EXCEEDED (depth limit " + DEPTH_LIMIT + " exceeded)");
        } else {
            // The marker type is not known at run time. An id of another format inside the message that is no
            // tag, or a value of a wrong type, is rejected there.
            @SuppressWarnings("unchecked")
            Message<C> content = (Message<C>) nested;
            addTemplate(builder, id, tag.octets(), 1, 0, meaning,
                    childSpec(content, meaning.content(), form, depth + 1), form);
        }
    }

    private static <S> void addUnwritable(PacqSpec.Builder<S> builder, FieldId id, String reason) {
        builder.withField(FieldKey.of(id), new UnwritableLayer(reason));
    }

    // -----------------------------------------------------------------------
    // Tag/length codec — BER-TLV encoding rules, ISO 7816-4 / EMV Book 3
    // -----------------------------------------------------------------------

    /** One decoded tag: its octets and the primitive/constructed classification. */
    private record TagInfo(byte[] octets, boolean constructed) {

        /** Returns the tag as a dictionary knows it. */
        String hex() {
            return OctetForm.text(octets);
        }
    }

    /** One decoded BER-TLV length: the octets of the value and how many octets the length itself took. */
    private record LengthInfo(int length, int octetCount) {
    }

    /**
     * Decodes one BER-TLV tag at absolute offset {@code pos} via non-consuming absolute reads.
     *
     * @param buf  the buffer to read from (never mutated by this method).
     * @param pos  the absolute offset of the tag's first byte.
     * @param end  the absolute exclusive upper bound of readable bytes.
     * @param form how the wire carries an octet.
     * @return the tag, or the error of a truncated or unreadable one.
     */
    private static Either<ParseError, TagInfo> decodeTag(PacqBuf buf, int pos, int end, OctetForm form) {
        if (pos >= end) {
            return Either.left(ParseError.of(pos, "at least 1 tag byte", "0 readable"));
        }
        ByteArrayOutputStream tag = new ByteArrayOutputStream(4);
        int next = pos;
        boolean continues;
        do {
            if (next >= end) {
                return Either.left(ParseError.of(pos, "complete multi-byte tag", "truncated tag"));
            }
            Either<ParseError, Integer> octet = form.octet(buf, next, end);
            if (octet.isLeft()) {
                return Either.left(octet.getLeft());
            }
            int value = octet.get();
            continues = tag.size() == 0 ? (value & 0x1F) == 0x1F : (value & 0x80) != 0;
            tag.write(value);
            next += form.width();
        } while (continues);
        byte[] octets = tag.toByteArray();
        return Either.right(new TagInfo(octets, isConstructed(octets[0])));
    }

    /**
     * Decodes one BER-TLV length at absolute offset {@code pos} (short form: bit 8 clear, value in
     * {@code [0,127]}; long form: bit 8 set, low 7 bits = number of subsequent big-endian length
     * octets) via non-consuming absolute reads.
     *
     * <p><strong>Non-minimal encoding (canonicalization).</strong> A legal BER long-form length may
     * be encoded with more octets than strictly necessary (e.g. a value of 5 encoded as
     * {@code 0x82 0x00 0x05} instead of the minimal {@code 0x05}) — this method tolerates and
     * decodes any such non-minimal long-form encoding without rejecting it. However, {@link
     * #encodeLength(int)} — used on every serialize — always re-emits the MINIMAL form for a given
     * length. Consequently, the byte-identity round-trip holds for minimally encoded input, while
     * other input is silently written in its minimal form rather than with the original octet count.
     * This is deliberate, not a defect.
     *
     * @param buf  the buffer to read from (never mutated by this method).
     * @param pos  the absolute offset of the length's first octet.
     * @param end  the absolute exclusive upper bound of readable bytes.
     * @param form how the wire carries an octet.
     * @return the length, or the error of a truncated, unreadable or invalid one.
     */
    private static Either<ParseError, LengthInfo> decodeLength(PacqBuf buf, int pos, int end, OctetForm form) {
        if (pos >= end) {
            return Either.left(ParseError.of(pos, "at least 1 length byte", "0 readable"));
        }
        Either<ParseError, Integer> first = form.octet(buf, pos, end);
        if (first.isLeft()) {
            return Either.left(first.getLeft());
        }
        int firstOctet = first.get();
        if ((firstOctet & 0x80) == 0) {
            return Either.right(new LengthInfo(firstOctet, 1));
        }
        int numOctets = firstOctet & 0x7F;
        if (numOctets == 0) {
            return Either.left(ParseError.of(
                    pos, "definite-form BER-TLV length", "0x80 (indefinite-form length, unsupported)"));
        }
        int width = form.width();
        int start = pos + width;
        if (start + numOctets * width > end) {
            return Either.left(ParseError.of(pos, numOctets * width + " long-form length " + form.unit(),
                    (end - start) + " remaining"));
        }
        long value = 0;
        for (int i = 0; i < numOctets; i++) {
            Either<ParseError, Integer> octet = form.octet(buf, start + i * width, end);
            if (octet.isLeft()) {
                return Either.left(octet.getLeft());
            }
            value = (value << 8) | octet.get();
            if (value > Integer.MAX_VALUE) {
                return Either.left(ParseError.of(
                        pos, "length value <= " + Integer.MAX_VALUE, "overflowing long-form length"));
            }
        }
        return Either.right(new LengthInfo((int) value, 1 + numOctets));
    }

    /**
     * Encodes {@code length} as BER-TLV length octets: short form (one octet) when
     * {@code length <= 127}, otherwise long form ({@code 0x80 | octetCount} followed by the
     * minimal big-endian octets).
     *
     * <p><strong>Always emits the minimal encoding</strong> (canonicalization) — never the possibly
     * larger octet count a non-minimally-encoded input was originally read with. See
     * {@link #decodeLength}'s Javadoc "Non-minimal encoding" for the resulting byte-identity
     * limitation.
     *
     * @param length the value length to encode; must be &ge; 0.
     * @return the encoded length octets.
     */
    private static byte[] encodeLength(int length) {
        if (length <= 127) {
            return new byte[]{(byte) length};
        }
        int octets = 0;
        int remaining = length;
        while (remaining > 0) {
            octets++;
            remaining >>>= 8;
        }
        byte[] result = new byte[1 + octets];
        result[0] = (byte) (0x80 | octets);
        for (int i = 0; i < octets; i++) {
            result[octets - i] = (byte) (length >> (8 * i));
        }
        return result;
    }

    // -----------------------------------------------------------------------
    // Recursive scan
    // -----------------------------------------------------------------------

    /**
     * The items of one nesting level.
     *
     * @param items   the items read, in stream order. When the scan failed inside a template, that
     *                template is the last one.
     * @param failure the error that stopped the scan, with an absolute offset; none when the level
     *                was read to its end.
     */
    private record Scan(List<ScannedItem> items, Option<ParseError> failure) {
    }

    /**
     * One scanned TLV item. Offsets and lengths are those of the wire.
     *
     * @param tag           the tag.
     * @param lengthLength  the length of the length.
     * @param contentStart  the absolute offset of the value.
     * @param contentLength the length of the value; for a template that claims more bytes than there
     *                      are, the bytes that remain.
     * @param children      the content of a constructed item; none for a primitive one.
     */
    private record ScannedItem(
            TagInfo tag, int lengthLength, int contentStart, int contentLength, Option<Scan> children) {
    }

    /**
     * Recursively scans {@code [start, end)} for concatenated TLV items, descending into a
     * constructed item's value range at {@code depth + 1} — guarded by {@link #DEPTH_LIMIT} at the
     * point of descent, exactly mirroring {@code PacqSpec}'s own {@code childFormat} recursion
     * guard, so an adversarially deep stream degrades to a data error here rather than a
     * {@link StackOverflowError}.
     *
     * <p>A template whose length claims more bytes than there are is scanned as far as they go and
     * then reports its own length as the error, not what the missing end does to its last child.
     *
     * <p>The end of a value is computed in {@code long} arithmetic: a long-form length near
     * {@link Integer#MAX_VALUE} would overflow an {@code int} and escape the bounds check.
     *
     * @param buf   the buffer to scan (never mutated).
     * @param start the absolute inclusive start offset of this level's range.
     * @param end   the absolute exclusive end offset of this level's range.
     * @param depth the 1-based nesting depth of this scan (1 for the top level).
     * @param form  how the wire carries an octet.
     * @return the items read and the error that stopped the scan, if any.
     */
    private static Scan scanItems(PacqBuf buf, int start, int end, int depth, OctetForm form) {
        java.util.List<ScannedItem> items = new ArrayList<>();
        int pos = start;
        while (pos < end) {
            Either<ParseError, TagInfo> tagResult = decodeTag(buf, pos, end, form);
            if (tagResult.isLeft()) {
                return failed(items, tagResult.getLeft());
            }
            TagInfo tag = tagResult.get();
            int afterTag = pos + tag.octets().length * form.width();

            Either<ParseError, LengthInfo> lengthResult = decodeLength(buf, afterTag, end, form);
            if (lengthResult.isLeft()) {
                return failed(items, lengthResult.getLeft());
            }
            LengthInfo length = lengthResult.get();
            int lengthLength = length.octetCount() * form.width();
            int valueStart = afterTag + lengthLength;
            long claimed = (long) length.length() * form.width();
            long claimedEnd = valueStart + claimed;
            Option<ParseError> overrun = claimedEnd > end
                    ? Option.some(ParseError.of(
                            valueStart, claimed + " value bytes", (end - valueStart) + " remaining"))
                    : Option.none();
            boolean descend = tag.constructed() && depth < DEPTH_LIMIT;
            if (overrun.isDefined() && !descend) {
                return failed(items, overrun.get());
            }
            if (tag.constructed() && !descend) {
                return failed(items, ParseError.of(
                        pos, "RECURSION_LIMIT_EXCEEDED", "nesting depth > " + DEPTH_LIMIT));
            }

            int valueEnd = (int) Math.min(claimedEnd, end);
            Option<Scan> children = Option.none();
            if (descend) {
                Scan content = scanItems(buf, valueStart, valueEnd, depth + 1, form);
                children = Option.some(overrun.isDefined() ? new Scan(content.items(), overrun) : content);
            } else if (form != OctetForm.BINARY) {
                // Found here, a bad character keeps its own offset also inside a template.
                Either<ParseError, byte[]> value = form.octets(buf, valueStart, valueEnd);
                if (value.isLeft()) {
                    return failed(items, value.getLeft());
                }
            }
            items.add(new ScannedItem(tag, lengthLength, valueStart, valueEnd - valueStart, children));
            Option<ParseError> failure = children.flatMap(Scan::failure);
            if (failure.isDefined()) {
                return failed(items, failure.get());
            }
            pos = valueEnd;
        }
        return new Scan(List.ofAll(items), Option.none());
    }

    private static Scan failed(java.util.List<ScannedItem> items, ParseError error) {
        return new Scan(List.ofAll(items), Option.some(error));
    }

    // -----------------------------------------------------------------------
    // Per-message PacqSpec assembly
    // -----------------------------------------------------------------------

    private static <S> PacqSpec.Builder<S> newBuilder(TagDictionary<S> dictionary) {
        return PacqSpec.builder(dictionary.marker()).withDepthLimit(DEPTH_LIMIT).allowRepeats();
    }

    /**
     * Declares the scanned items and then the failure of the scan, if any.
     *
     * @param scan       one nesting level.
     * @param base       the absolute offset at which the content of that level starts.
     * @param dictionary the meaning of the tags of that level.
     * @param form       how the wire carries an octet.
     */
    private static <S> PacqSpec<S> buildSpec(Scan scan, int base, TagDictionary<S> dictionary, OctetForm form) {
        PacqSpec.Builder<S> builder = newBuilder(dictionary);
        for (ScannedItem item : scan.items()) {
            String hex = item.tag().hex();
            FieldId id = FieldId.string(hex);
            if (item.children().isDefined()) {
                addTemplate(builder, id, item, item.children().get(), dictionary.template(hex), form);
            } else {
                addPrimitive(builder, id, item.tag().octets(), dictionary.primitive(hex), form);
            }
        }
        if (scan.failure().isDefined()) {
            ParseError error = scan.failure().get();
            builder.failWith(ParseError.of(error.byteOffset() - base, error.expected(), error.observed()));
        }
        return builder.build();
    }

    private static <S, C> void addTemplate(PacqSpec.Builder<S> builder, FieldId id, ScannedItem item, Scan children,
                                           TagDictionary.Template<C> meaning, OctetForm form) {
        addTemplate(builder, id, item.tag().octets(), item.lengthLength(), item.contentLength(), meaning,
                buildSpec(children, item.contentStart(), meaning.content(), form), form);
    }

    /** Declares a template whose tag and length are written from the encoded content. */
    private static <S, C> void addTemplate(PacqSpec.Builder<S> builder, FieldId id, byte[] tagOctets,
                                           int lengthLength, int contentLength, TagDictionary.Template<C> meaning,
                                           PacqSpec<C> content, OctetForm form) {
        byte[] tag = form.wire(tagOctets);
        builder.withChildFormat(FieldKey.<S, Message<C>>of(id), contentLength, content)
                .prefix(PrefixKind.TAG, tag.length, length -> Outcome.success(tag.clone()))
                .prefix(PrefixKind.LENGTH, lengthLength,
                        length -> Outcome.success(form.wire(encodeLength(length / form.width()))))
                .censor(meaning.sensitivity());
        meaning.name().forEach(builder::name);
    }

    private static <S, T> void addPrimitive(PacqSpec.Builder<S> builder, FieldId id, byte[] tagOctets,
                                            TagDictionary.Primitive<T> meaning, OctetForm form) {
        boolean custom = meaning.sensitivity() instanceof FieldSensitivity.Custom;
        builder.withField(FieldKey.<S, T>of(id),
                        new TlvItemLayer<>(tagOctets, meaning.form(), form, form == OctetForm.HEX_TEXT && !custom))
                .censor(ofOctets(meaning.sensitivity(), form));
        meaning.name().forEach(builder::name);
    }

    /** Returns {@code sensitivity} with a custom transform that gets the octets, whatever the wire holds. */
    private static FieldSensitivity ofOctets(FieldSensitivity sensitivity, OctetForm form) {
        if (form == OctetForm.BINARY || !(sensitivity instanceof FieldSensitivity.Custom custom)) {
            return sensitivity;
        }
        return FieldSensitivity.custom(wire -> custom.handler().apply(PacqBuf.wrap(
                form.octets(wire, 0, wire.readableBytes()).getOrElseThrow(
                        () -> new IllegalStateException("the buffer is not the one that was parsed")))));
    }

    /**
     * Returns the tag {@code id} names, or none when it is not the hex form of exactly one BER-TLV
     * tag.
     */
    private static Option<TagInfo> tagOf(FieldId id) {
        String hex = id.asText();
        if (!(id instanceof StringFieldId) || hex.length() % 2 != 0) {
            return Option.none();
        }
        byte[] octets = new byte[hex.length() / 2];
        for (int i = 0; i < octets.length; i++) {
            char hi = hex.charAt(i * 2);
            char lo = hex.charAt(i * 2 + 1);
            // HexFormat takes ASCII digits only; Character.digit would also take other forms of a digit.
            if (!HexFormat.isHexDigit(hi) || !HexFormat.isHexDigit(lo)) {
                return Option.none();
            }
            octets[i] = (byte) ((HexFormat.fromHexDigit(hi) << 4) | HexFormat.fromHexDigit(lo));
        }
        return decodeTag(PacqBuf.wrap(octets), 0, octets.length, OctetForm.BINARY)
                .toOption()
                .filter(tag -> tag.octets().length == octets.length);
    }

    // -----------------------------------------------------------------------
    // Layers
    // -----------------------------------------------------------------------

    /**
     * A self-describing {@code [tag][length][value]} {@link Layer} for one primitive TLV item: the
     * whole item is one node with the tag and the length as prefixes. The length is
     * derived from the current value on every serialize.
     *
     * <h2>Thread Safety</h2>
     * <p>Immutable — safe for concurrent use.</p>
     */
    private static final class TlvItemLayer<T> implements PrefixedLayer<T> {

        private final byte[] tagOctets;
        private final ValueForm<T> valueForm;
        private final OctetForm form;

        /** Whether a trace shows octets by the text of this layer, not by the bytes on the wire. */
        private final boolean showsOctets;

        TlvItemLayer(byte[] tagOctets, ValueForm<T> valueForm, OctetForm form, boolean showsOctets) {
            this.tagOctets = tagOctets.clone();
            this.valueForm = valueForm;
            this.form = form;
            this.showsOctets = showsOctets;
        }

        private int tagLength() {
            return tagOctets.length * form.width();
        }

        @Override
        public Outcome<T> parse(PacqBuf input, ParseCtx ctx) {
            Objects.requireNonNull(input, "input");
            Objects.requireNonNull(ctx, "ctx");
            int base = input.readerIndex();
            int end = input.writerIndex();

            if (base + tagLength() > end) {
                return Outcome.failure(ParseError.of(
                        ctx.absoluteOffset(), tagLength() + " tag bytes", (end - base) + " readable"));
            }

            Either<ParseError, LengthInfo> lengthResult = decodeLength(input, base + tagLength(), end, form);
            if (lengthResult.isLeft()) {
                return Outcome.failure(lengthResult.getLeft());
            }
            LengthInfo length = lengthResult.get();
            int valueStart = base + tagLength() + length.octetCount() * form.width();
            long claimed = (long) length.length() * form.width();
            if (valueStart + claimed > end) {
                return Outcome.failure(ParseError.of(
                        valueStart, claimed + " value bytes", (end - valueStart) + " readable"));
            }
            int valueEnd = valueStart + (int) claimed;

            Either<ParseError, byte[]> octets = form.octets(input, valueStart, valueEnd);
            if (octets.isLeft()) {
                return Outcome.failure(octets.getLeft());
            }
            input.readerIndex(valueEnd);
            return valueForm.valueOf(octets.get());
        }

        @Override
        public Outcome<PacqBuf> serialize(T value, SerCtx ctx) {
            Objects.requireNonNull(value, "value");
            Objects.requireNonNull(ctx, "ctx");
            Outcome<byte[]> octets = valueForm.octetsOf(value);
            if (octets.isFailure()) {
                Cause cause = octets.causeOption().get();
                return Outcome.failure(new SerializationError(
                        "serialize: tag " + OctetForm.text(tagOctets) + ": " + cause.message(),
                        cause instanceof PacqError error ? List.of(error) : List.empty()));
            }
            ByteArrayOutputStream item = new ByteArrayOutputStream();
            item.writeBytes(form.wire(tagOctets));
            item.writeBytes(form.wire(encodeLength(octets.get().length)));
            item.writeBytes(form.wire(octets.get()));
            return Outcome.success(PacqBuf.wrap(item.toByteArray()));
        }

        @Override
        public List<PrefixPart> prefixes(PacqBuf field) {
            Objects.requireNonNull(field, "field");
            LengthInfo length = decodeLength(field, tagLength(), field.writerIndex(), form).get();
            return List.of(
                    new PrefixPart(PrefixKind.TAG, tagLength()),
                    new PrefixPart(PrefixKind.LENGTH, length.octetCount() * form.width()));
        }

        @Override
        public Option<String> displayText(T value) {
            return showsOctets && value instanceof byte[] octets
                    ? Option.some(OctetForm.text(octets))
                    : PrefixedLayer.super.displayText(value);
        }
    }

    /**
     * Stands for a field of a message that cannot be written as a TLV item, so that
     * {@link #childSpec(Message, TagDictionary, OctetForm)} can report it as data when the spec is used.
     *
     * <h2>Thread Safety</h2>
     * <p>Immutable — safe for concurrent use.</p>
     */
    private static final class UnwritableLayer implements Layer<PacqBuf, Object> {

        private final String reason;

        UnwritableLayer(String reason) {
            this.reason = reason;
        }

        @Override
        public Outcome<Object> parse(PacqBuf input, ParseCtx ctx) {
            Objects.requireNonNull(input, "input");
            Objects.requireNonNull(ctx, "ctx");
            return Outcome.failure(ParseError.of(ctx.absoluteOffset(), "a BER-TLV item", reason));
        }

        @Override
        public Outcome<PacqBuf> serialize(Object value, SerCtx ctx) {
            Objects.requireNonNull(value, "value");
            Objects.requireNonNull(ctx, "ctx");
            return Outcome.failure(SerializationError.of("serialize: " + reason));
        }
    }
}
