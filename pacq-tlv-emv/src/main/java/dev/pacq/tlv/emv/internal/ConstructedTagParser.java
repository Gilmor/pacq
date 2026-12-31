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
package dev.pacq.tlv.emv.internal;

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
import dev.pacq.core.outcome.ParseError;
import dev.pacq.core.outcome.SerializationError;
import dev.pacq.core.sensitivity.FieldSensitivity;
import dev.pacq.tlv.emv.EmvBerTlvSpec;
import dev.pacq.tlv.emv.EmvTags;
import dev.pacq.tlv.emv.EmvTemplates;
import io.vavr.collection.List;
import io.vavr.control.Either;
import io.vavr.control.Option;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;
import java.util.Objects;

/**
 * The recursive BER-TLV tag/length pre-scan and per-message {@code PacqSpec<EmvBerTlvSpec>}
 * assembly that backs {@link EmvBerTlvSpec#parse(PacqBuf)}/{@link EmvBerTlvSpec#serialize(Message)}.
 *
 * <p>{@link #parse(PacqBuf)} first walks the buffer without consuming it and lists every TLV item in
 * stream order, descending into the value of a constructed one. It then builds a matching
 * {@link PacqSpec}{@code <EmvBerTlvSpec>} and hands it the whole buffer. Every item is one field with
 * its tag and length octets as prefixes; a repeated tag is the next occurrence of its field.
 *
 * <p>A scan that fails keeps what it has read: the spec declares the items before the error, also
 * those inside an unfinished template, and then fails.
 *
 * <h2>Thread Safety</h2>
 * <p>Stateless static utility — safe for concurrent use. Each {@link #parse(PacqBuf)}/
 * {@link #serialize(Message)} call assembles and discards its own per-call {@code PacqSpec} tree.
 */
public final class ConstructedTagParser {

    /**
     * The maximum nesting depth for reading and for writing, equal to {@code PacqSpec}'s own
     * default {@code depthLimit}. The TLV stream itself is level 1, so 99 templates fit inside each
     * other.
     *
     * <p>The pre-scan and the assembly of the spec for writing both recurse before {@code PacqSpec}'s
     * guard is reached, so each enforces this bound itself; a genuinely adversarial input would
     * otherwise exhaust the Java call stack there. The assembled spec is also built with
     * {@code withDepthLimit(DEPTH_LIMIT)} explicitly, so all guards agree.
     */
    static final int DEPTH_LIMIT = 100;

    private ConstructedTagParser() {
        // static utility class — no instances
    }

    // -----------------------------------------------------------------------
    // Public entry points (consumed only by EmvBerTlvSpec)
    // -----------------------------------------------------------------------

    /**
     * Parses a BER-TLV stream: pre-scans the buffer, assembles the matching per-message
     * {@link PacqSpec}, and delegates to it.
     *
     * <p>A malformed stream is reported with the error of the scan itself, whose offset is that of
     * the bad byte also when it lies inside a template.
     *
     * @param buf the input buffer; must not be {@code null}.
     * @return a {@link ParseResult} carrying the full tree + message on success, or the tree read so
     *         far + {@link ParseError} on failure. Never {@code null}; never throws on bad data.
     * @throws NullPointerException if {@code buf} is {@code null}.
     */
    public static ParseResult<EmvBerTlvSpec> parse(PacqBuf buf) {
        return parse(buf, Map.of());
    }

    /**
     * As {@link #parse(PacqBuf)}, with the sensitivity of further tags, see
     * {@link EmvBerTlvSpec#parse(PacqBuf, Map)}.
     *
     * @param buf              the input buffer; must not be {@code null}.
     * @param tagSensitivities the sensitivity by the hex form of the tag; must not be {@code null}.
     * @return the result, as {@link #parse(PacqBuf)} returns it.
     * @throws NullPointerException     if an argument, a key or a value is {@code null}.
     * @throws IllegalArgumentException if {@code tagSensitivities} names a tag that cannot be set.
     */
    public static ParseResult<EmvBerTlvSpec> parse(PacqBuf buf, Map<String, FieldSensitivity> tagSensitivities) {
        Objects.requireNonNull(buf, "buf");
        Map<String, FieldSensitivity> sensitivities = checked(tagSensitivities);
        int base = buf.readerIndex();
        Scan scan = scanItems(buf, base, buf.writerIndex(), 1);
        ParseResult<EmvBerTlvSpec> result = buildSpec(scan, base, sensitivities).parse(buf);
        return scan.failure().isDefined()
                ? ParseResult.failure(result.rootNode(), scan.failure().get())
                : result;
    }

    /**
     * Serializes a message back to BER-TLV wire bytes, see {@link EmvBerTlvSpec#serialize(Message)}.
     *
     * @param message the message to serialize; must not be {@code null}.
     * @return {@code Outcome.success(bytes)} on success, or {@code Outcome.failure(...)} on
     *         failure. Never {@code null}; never throws on bad data.
     * @throws NullPointerException if {@code message} is {@code null}.
     */
    public static Outcome<byte[]> serialize(Message<EmvBerTlvSpec> message) {
        Objects.requireNonNull(message, "message");
        return childSpec(message).serialize(message);
    }

    /**
     * Assembles the {@link PacqSpec} that parses {@code buf}'s remaining content, for grafting into
     * a host format's {@code childFormat} field. If the pre-scan fails, the returned spec declares
     * what was read and then fails its parse with the scan error.
     *
     * @param buf the content to pre-scan (not consumed); must not be {@code null}.
     * @return the assembled spec, whose error offsets count from the reader index of {@code buf};
     *         never {@code null}.
     * @throws NullPointerException if {@code buf} is {@code null}.
     */
    public static PacqSpec<EmvBerTlvSpec> childSpec(PacqBuf buf) {
        return childSpec(buf, Map.of());
    }

    /**
     * As {@link #childSpec(PacqBuf)}, with the sensitivity of further tags, see
     * {@link EmvBerTlvSpec#parse(PacqBuf, Map)}.
     *
     * @param buf              the content to pre-scan (not consumed); must not be {@code null}.
     * @param tagSensitivities the sensitivity by the hex form of the tag; must not be {@code null}.
     * @return the assembled spec, as {@link #childSpec(PacqBuf)} returns it.
     * @throws NullPointerException     if an argument, a key or a value is {@code null}.
     * @throws IllegalArgumentException if {@code tagSensitivities} names a tag that cannot be set.
     */
    public static PacqSpec<EmvBerTlvSpec> childSpec(PacqBuf buf, Map<String, FieldSensitivity> tagSensitivities) {
        Objects.requireNonNull(buf, "buf");
        Map<String, FieldSensitivity> sensitivities = checked(tagSensitivities);
        int base = buf.readerIndex();
        return buildSpec(scanItems(buf, base, buf.writerIndex(), 1), base, sensitivities);
    }

    /**
     * Assembles the {@link PacqSpec} that serializes {@code message}: one field per
     * {@link Message#fieldIds()} entry, in that order. A field that cannot be written as a TLV item
     * is declared with a layer that returns a {@link SerializationError} naming it. A template that
     * would go deeper than {@link #DEPTH_LIMIT} is such a field, so any depth of {@code message} is
     * safe here.
     *
     * @param message the message to serialize; must not be {@code null}.
     * @return the assembled spec; never {@code null}.
     * @throws NullPointerException if {@code message} is {@code null}.
     */
    public static PacqSpec<EmvBerTlvSpec> childSpec(Message<EmvBerTlvSpec> message) {
        Objects.requireNonNull(message, "message");
        return childSpec(message, 1);
    }

    private static PacqSpec<EmvBerTlvSpec> childSpec(Message<EmvBerTlvSpec> message, int depth) {
        PacqSpec.Builder<EmvBerTlvSpec> builder = newBuilder();
        for (FieldId id : message.fieldIds()) {
            Object value = message.navigate(id).get();
            Option<TagInfo> tag = tagOf(id);
            if (tag.isEmpty()) {
                builder.withField(FieldKey.of(id), new UnwritableLayer("field " + id.asText()
                        + " is not a BER-TLV tag"));
            } else if (tag.get().constructed() && value instanceof Message<?> && depth >= DEPTH_LIMIT) {
                builder.withField(FieldKey.of(id), new UnwritableLayer("template " + id.asText()
                        + ": RECURSION_LIMIT_EXCEEDED (depth limit " + DEPTH_LIMIT + " exceeded)"));
            } else if (tag.get().constructed() && value instanceof Message<?> nested) {
                // Every key of a constructed tag is typed Message<EmvBerTlvSpec>; an id of another
                // spec inside it is no tag and is rejected there.
                @SuppressWarnings("unchecked")
                Message<EmvBerTlvSpec> template = (Message<EmvBerTlvSpec>) nested;
                addTemplate(builder, id, tag.get().tagBytes(), 1, 0, childSpec(template, depth + 1));
            } else if (!tag.get().constructed() && value instanceof byte[]) {
                addPrimitive(builder, id, tag.get().tagBytes());
            } else {
                builder.withField(FieldKey.of(id), new UnwritableLayer("the value of tag " + id.asText()
                        + " must be " + (tag.get().constructed() ? "a nested message" : "a byte array")));
            }
        }
        return builder.build();
    }

    // -----------------------------------------------------------------------
    // Tag/length codec — BER-TLV encoding rules, ISO 7816-4 / EMV Book 3
    // -----------------------------------------------------------------------

    /** One decoded tag: its raw octets and the primitive/constructed classification (bit 0x20). */
    record TagInfo(byte[] tagBytes, boolean constructed) {
    }

    /** One decoded BER-TLV length: the value length and how many length octets it occupied. */
    record LengthInfo(int length, int octetCount) {
    }

    /**
     * Decodes one BER-TLV tag at absolute offset {@code pos} via non-consuming absolute reads
     * (the validate-prefix-then-commit-index discipline — see {@link TlvItemLayer}, which is the
     * only caller that actually commits a reader-index advance).
     *
     * @param buf the buffer to read from (never mutated by this method).
     * @param pos the absolute offset of the tag's first byte.
     * @param end the absolute exclusive upper bound of readable bytes.
     * @return {@code Either.right(tagInfo)} on success, or {@code Either.left(parseError)} for a
     *         truncated tag.
     */
    static Either<ParseError, TagInfo> decodeTag(PacqBuf buf, int pos, int end) {
        if (pos >= end) {
            return Either.left(ParseError.of(pos, "at least 1 tag byte", "0 readable"));
        }
        int firstByte = buf.getUnsignedByte(pos);
        boolean constructed = EmvTemplates.isConstructedTag(firstByte);
        int length = 1;
        if ((firstByte & 0x1F) == 0x1F) {
            int i = pos + 1;
            boolean continues = true;
            while (continues) {
                if (i >= end) {
                    return Either.left(ParseError.of(
                            pos, "complete multi-byte tag", "truncated tag"));
                }
                int b = buf.getUnsignedByte(i);
                length++;
                continues = (b & 0x80) != 0;
                i++;
            }
        }
        byte[] tagBytes = buf.getBytes(pos, length);
        return Either.right(new TagInfo(tagBytes, constructed));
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
     * @param buf the buffer to read from (never mutated by this method).
     * @param pos the absolute offset of the length's first octet.
     * @param end the absolute exclusive upper bound of readable bytes.
     * @return {@code Either.right(lengthInfo)} on success, or {@code Either.left(parseError)} for a
     *         truncated/invalid length.
     */
    static Either<ParseError, LengthInfo> decodeLength(PacqBuf buf, int pos, int end) {
        if (pos >= end) {
            return Either.left(ParseError.of(pos, "at least 1 length byte", "0 readable"));
        }
        int firstByte = buf.getUnsignedByte(pos);
        if ((firstByte & 0x80) == 0) {
            return Either.right(new LengthInfo(firstByte, 1));
        }
        int numOctets = firstByte & 0x7F;
        if (numOctets == 0) {
            return Either.left(ParseError.of(
                    pos, "definite-form BER-TLV length", "0x80 (indefinite-form length, unsupported)"));
        }
        if (pos + 1 + numOctets > end) {
            return Either.left(ParseError.of(
                    pos, numOctets + " long-form length octets", (end - pos - 1) + " remaining"));
        }
        long value = 0;
        for (int i = 0; i < numOctets; i++) {
            value = (value << 8) | buf.getUnsignedByte(pos + 1 + i);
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
     * @throws IllegalArgumentException if {@code length} is negative.
     */
    static byte[] encodeLength(int length) {
        if (length < 0) {
            throw new IllegalArgumentException("length must be >= 0, got: " + length);
        }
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
    // Recursive pre-scan
    // -----------------------------------------------------------------------

    /**
     * The items of one nesting level.
     *
     * @param items   the items read, in stream order. When the scan failed inside a template, that
     *                template is the last one.
     * @param failure the error that stopped the scan, with an absolute offset; none when the level
     *                was read to its end.
     */
    record Scan(List<ScannedItem> items, Option<ParseError> failure) {
    }

    /**
     * One pre-scanned TLV item.
     *
     * @param tagBytes      the tag octets.
     * @param lengthOctets  the number of length octets.
     * @param contentStart  the absolute offset of the value.
     * @param contentLength the length of the value; for a template that claims more bytes than there
     *                      are, the bytes that remain.
     * @param children      the content of a constructed item; none for a primitive one.
     */
    record ScannedItem(
            byte[] tagBytes, int lengthOctets, int contentStart, int contentLength, Option<Scan> children) {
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
     * @return the items read and the error that stopped the scan, if any.
     */
    private static Scan scanItems(PacqBuf buf, int start, int end, int depth) {
        java.util.List<ScannedItem> items = new ArrayList<>();
        int pos = start;
        while (pos < end) {
            Either<ParseError, TagInfo> tagResult = decodeTag(buf, pos, end);
            if (tagResult.isLeft()) {
                return failed(items, tagResult.getLeft());
            }
            TagInfo tagInfo = tagResult.get();
            int afterTag = pos + tagInfo.tagBytes().length;

            Either<ParseError, LengthInfo> lengthResult = decodeLength(buf, afterTag, end);
            if (lengthResult.isLeft()) {
                return failed(items, lengthResult.getLeft());
            }
            LengthInfo lengthInfo = lengthResult.get();
            int valueStart = afterTag + lengthInfo.octetCount();
            long claimedEnd = (long) valueStart + lengthInfo.length();
            Option<ParseError> overrun = claimedEnd > end
                    ? Option.some(ParseError.of(
                            valueStart, lengthInfo.length() + " value bytes", (end - valueStart) + " remaining"))
                    : Option.none();
            boolean descend = tagInfo.constructed() && depth < DEPTH_LIMIT;
            if (overrun.isDefined() && !descend) {
                return failed(items, overrun.get());
            }
            if (tagInfo.constructed() && !descend) {
                return failed(items, ParseError.of(
                        pos, "RECURSION_LIMIT_EXCEEDED", "nesting depth > " + DEPTH_LIMIT));
            }

            int valueEnd = (int) Math.min(claimedEnd, end);
            Option<Scan> children = Option.none();
            if (descend) {
                Scan content = scanItems(buf, valueStart, valueEnd, depth + 1);
                children = Option.some(overrun.isDefined() ? new Scan(content.items(), overrun) : content);
            }
            items.add(new ScannedItem(
                    tagInfo.tagBytes(), lengthInfo.octetCount(), valueStart, valueEnd - valueStart, children));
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

    private static PacqSpec.Builder<EmvBerTlvSpec> newBuilder() {
        return PacqSpec.<EmvBerTlvSpec>builder(EmvBerTlvSpec.marker()).withDepthLimit(DEPTH_LIMIT).allowRepeats();
    }

    /**
     * Declares the scanned items and then the failure of the scan, if any.
     *
     * @param scan one nesting level.
     * @param base the absolute offset at which the content of that level starts.
     * @param sensitivities the checked sensitivities of the caller, for every level.
     */
    private static PacqSpec<EmvBerTlvSpec> buildSpec(
            Scan scan, int base, Map<String, FieldSensitivity> sensitivities) {
        PacqSpec.Builder<EmvBerTlvSpec> builder = newBuilder();
        for (ScannedItem item : scan.items()) {
            FieldId id = FieldId.string(EmvTags.toHex(item.tagBytes()));
            if (item.children().isDefined()) {
                addTemplate(builder, id, item.tagBytes(), item.lengthOctets(), item.contentLength(),
                        buildSpec(item.children().get(), item.contentStart(), sensitivities));
            } else {
                addPrimitive(builder, id, item.tagBytes());
            }
            Option.of(sensitivities.get(id.asText())).forEach(builder::censor);
        }
        if (scan.failure().isDefined()) {
            ParseError error = scan.failure().get();
            builder.failWith(ParseError.of(error.byteOffset() - base, error.expected(), error.observed()));
        }
        return builder.build();
    }

    private static void addPrimitive(PacqSpec.Builder<EmvBerTlvSpec> builder, FieldId id, byte[] tagBytes) {
        builder.withField(FieldKey.<EmvBerTlvSpec, byte[]>of(id), new TlvItemLayer(tagBytes));
        sensitivityFor(id.asText()).forEach(builder::censor);
    }

    /** Declares a template whose tag and length octets are written from the encoded content. */
    private static void addTemplate(PacqSpec.Builder<EmvBerTlvSpec> builder, FieldId id, byte[] tagBytes,
                                    int lengthOctets, int contentLength, PacqSpec<EmvBerTlvSpec> content) {
        builder.withChildFormat(FieldKey.<EmvBerTlvSpec, Message<EmvBerTlvSpec>>of(id), contentLength, content)
                .prefix(PrefixKind.TAG, tagBytes.length, length -> Outcome.success(tagBytes.clone()))
                .prefix(PrefixKind.LENGTH, lengthOctets, length -> Outcome.success(encodeLength(length)));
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
        byte[] bytes = new byte[hex.length() / 2];
        for (int i = 0; i < bytes.length; i++) {
            char hi = hex.charAt(i * 2);
            char lo = hex.charAt(i * 2 + 1);
            // HexFormat takes ASCII digits only; Character.digit would also take other forms of a digit.
            if (!HexFormat.isHexDigit(hi) || !HexFormat.isHexDigit(lo)) {
                return Option.none();
            }
            bytes[i] = (byte) ((HexFormat.fromHexDigit(hi) << 4) | HexFormat.fromHexDigit(lo));
        }
        return decodeTag(PacqBuf.wrap(bytes), 0, bytes.length)
                .toOption()
                .filter(tag -> tag.tagBytes().length == bytes.length);
    }

    // -----------------------------------------------------------------------
    // Sensitivity
    // -----------------------------------------------------------------------

    private static Option<FieldSensitivity> sensitivityFor(String tagHex) {
        String normalized = EmvTags.normalizeHex(tagHex);
        // Track data: 57 = track 2 equivalent, 56 = track 1, 9F6B = track 2 of contactless mag-stripe mode.
        if ("57".equals(normalized) || "56".equals(normalized) || "9F6B".equals(normalized)) {
            return Option.some(FieldSensitivity.hidden());
        }
        // 5A is the PAN in packed BCD: SensitivityMasks.pan() counts bytes as digits and would leave
        // most of it readable, so the whole item is masked.
        if ("5A".equals(normalized) || "9F26".equals(normalized)) {
            return Option.some(FieldSensitivity.masked());
        }
        return Option.none();
    }

    /**
     * Returns the sensitivities of the caller under upper-case tags, after checking that none of them
     * can make card data readable: a tag this class protects itself is refused, and so is a custom
     * transform of a template, because it would replace the masks of the tags inside.
     */
    private static Map<String, FieldSensitivity> checked(Map<String, FieldSensitivity> tagSensitivities) {
        Objects.requireNonNull(tagSensitivities, "tagSensitivities");
        Map<String, FieldSensitivity> result = new HashMap<>();
        tagSensitivities.forEach((tagHex, sensitivity) -> {
            String normalized = EmvTags.normalizeHex(tagHex);
            Objects.requireNonNull(sensitivity, "sensitivity of tag " + normalized);
            Option<TagInfo> tag = normalized.isEmpty() ? Option.none() : tagOf(FieldId.string(normalized));
            if (tag.isEmpty()) {
                throw new IllegalArgumentException("'" + tagHex + "' is not the hex form of one BER-TLV tag");
            }
            if (sensitivityFor(normalized).isDefined()) {
                throw new IllegalArgumentException("the sensitivity of tag " + normalized + " is fixed");
            }
            if (tag.get().constructed() && sensitivity instanceof FieldSensitivity.Custom) {
                throw new IllegalArgumentException("template " + normalized + " can be masked or hidden only");
            }
            if (result.put(normalized, sensitivity) != null) {
                throw new IllegalArgumentException("tag " + normalized + " is given twice");
            }
        });
        return result;
    }

    // -----------------------------------------------------------------------
    // Layers
    // -----------------------------------------------------------------------

    /**
     * A self-describing {@code [tag][length][value]} {@link Layer} for one primitive TLV item: the
     * whole item is one node with the tag and the length octets as prefixes. The length octets are
     * derived from the current value on every serialize.
     *
     * <h2>Thread Safety</h2>
     * <p>Immutable ({@code tagBytes} is defensively copied) — safe for concurrent use.</p>
     */
    static final class TlvItemLayer implements PrefixedLayer<byte[]> {

        private final byte[] tagBytes;

        TlvItemLayer(byte[] tagBytes) {
            this.tagBytes = tagBytes.clone();
        }

        @Override
        public Outcome<byte[]> parse(PacqBuf input, ParseCtx ctx) {
            Objects.requireNonNull(input, "input");
            Objects.requireNonNull(ctx, "ctx");
            int base = input.readerIndex();
            int end = input.writerIndex();

            if (base + tagBytes.length > end) {
                return Outcome.failure(ParseError.of(
                        ctx.absoluteOffset(), tagBytes.length + " tag bytes", (end - base) + " readable"));
            }

            Either<ParseError, LengthInfo> lengthResult = decodeLength(input, base + tagBytes.length, end);
            if (lengthResult.isLeft()) {
                return Outcome.failure(lengthResult.getLeft());
            }
            LengthInfo lengthInfo = lengthResult.get();
            int valueStart = base + tagBytes.length + lengthInfo.octetCount();
            long valueEndLong = (long) valueStart + lengthInfo.length();
            if (valueEndLong > end) {
                return Outcome.failure(ParseError.of(
                        valueStart, lengthInfo.length() + " value bytes", (end - valueStart) + " readable"));
            }
            int valueEnd = (int) valueEndLong;

            byte[] value = input.getBytes(valueStart, lengthInfo.length());
            input.readerIndex(valueEnd);
            return Outcome.success(value);
        }

        @Override
        public Outcome<PacqBuf> serialize(byte[] value, SerCtx ctx) {
            Objects.requireNonNull(value, "value");
            Objects.requireNonNull(ctx, "ctx");
            byte[] lengthOctets = encodeLength(value.length);
            byte[] combined = new byte[tagBytes.length + lengthOctets.length + value.length];
            System.arraycopy(tagBytes, 0, combined, 0, tagBytes.length);
            System.arraycopy(lengthOctets, 0, combined, tagBytes.length, lengthOctets.length);
            System.arraycopy(value, 0, combined, tagBytes.length + lengthOctets.length, value.length);
            return Outcome.success(PacqBuf.wrap(combined));
        }

        @Override
        public List<PrefixPart> prefixes(PacqBuf field) {
            Objects.requireNonNull(field, "field");
            LengthInfo length = decodeLength(field, tagBytes.length, field.writerIndex()).get();
            return List.of(
                    new PrefixPart(PrefixKind.TAG, tagBytes.length),
                    new PrefixPart(PrefixKind.LENGTH, length.octetCount()));
        }
    }

    /**
     * Stands for a field of a message that cannot be written as a TLV item, so that
     * {@link #childSpec(Message)} can report it as data when the spec is used.
     *
     * <h2>Thread Safety</h2>
     * <p>Immutable — safe for concurrent use.</p>
     */
    static final class UnwritableLayer implements Layer<PacqBuf, Object> {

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
