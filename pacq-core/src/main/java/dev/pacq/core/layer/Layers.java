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
package dev.pacq.core.layer;

import cz.gil.outcome.Outcome;
import dev.pacq.core.PacqBuf;
import dev.pacq.core.outcome.ParseError;
import dev.pacq.core.outcome.SerializationError;

import java.nio.charset.Charset;
import java.nio.charset.CharsetEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * Factory for the primitive {@link Layer} set.
 *
 * <p>All methods return stateless, immutable {@code Layer} instances that are safe for
 * concurrent use. The concrete layer classes are package-private; callers interact only
 * through the {@link Layer} interface and the factory methods on this class.
 *
 * <p>Available primitives:
 * <ul>
 *   <li>{@link #fixedBytes(int)} — exact-length raw-byte layer.</li>
 *   <li>{@link #asciiText(int)} — fixed-length US-ASCII text layer.</li>
 *   <li>{@link #text(int)} — fixed-length text of one byte per character, which reads any byte.</li>
 *   <li>{@link #text(int, Charset)} — the same in a declared single-byte code page.</li>
 *   <li>{@link #numericText(int)} — fixed-length decimal-digit-only text layer.</li>
 *   <li>{@link #bcd()} — STRICT packed-BCD layer, greedy (reads all remaining bytes).</li>
 *   <li>{@link #bcd(int)} — STRICT packed-BCD layer, exact-length (reads exactly N bytes).</li>
 *   <li>{@link #bcdTrack()} — LENIENT packed-BCD layer, greedy (nibble {@code A..F} permitted).</li>
 *   <li>{@link #bcdTrack(int)} — LENIENT packed-BCD layer, exact-length (reads exactly N bytes).</li>
 * </ul>
 *
 * <p>Layers of one format, such as LLVAR of ISO 8583, are in the format modules.
 * A layer that reads the prefixes of its field itself (a length, a tag) implements
 * {@link PrefixedLayer}, so that the trace knows where the value starts.
 *
 * <h2>Thread Safety</h2>
 * <p>{@code Layers} is a static-only utility class. All returned {@link Layer} instances
 * are stateless and safe for concurrent use.</p>
 */
public final class Layers {

    /**
     * The code pages of {@link #text(int, Charset)}, all single-byte. Those named IBM are EBCDIC, the others are
     * equal to US-ASCII below {@code 0x80}. Only names, because a Java runtime can lack the EBCDIC ones.
     */
    private static final Set<String> CODE_PAGES = Set.of("US-ASCII", "ISO-8859-1", "ISO-8859-2", "ISO-8859-15",
            "windows-1250", "windows-1252", "IBM037", "IBM273", "IBM500", "IBM1047");

    private Layers() {
        // utility class — no instances
    }

    // -----------------------------------------------------------------------
    // fixedBytes
    // -----------------------------------------------------------------------

    /**
     * Returns a layer that reads and writes exactly {@code length} raw bytes.
     *
     * <p><strong>Parse:</strong> reads {@code length} bytes from the input
     * {@link PacqBuf}, advancing its reader index by {@code length}. Returns
     * {@code Outcome.failure(ParseError)} if fewer than {@code length} bytes are
     * available; the error carries the absolute byte offset at which the layer began
     * reading (from {@link ParseCtx#absoluteOffset()}).
     *
     * <p><strong>Serialize:</strong> accepts a {@code byte[]} of exactly {@code length}
     * bytes and returns it wrapped in a new {@link PacqBuf}. Returns
     * {@code Outcome.failure(SerializationError)} if {@code value.length != length}.
     *
     * <p>The {@code byte[]} returned on parse is always a fresh defensive copy — the
     * backing buffer is not exposed.
     *
     * @param length the exact number of bytes to read/write; must be &ge; 0.
     * @return a stateless, reusable {@code Layer<PacqBuf, byte[]>}.
     * @throws IllegalArgumentException if {@code length} is negative.
     */
    public static Layer<PacqBuf, byte[]> fixedBytes(int length) {
        if (length < 0) {
            throw new IllegalArgumentException("length must be >= 0, got: " + length);
        }
        return new FixedBytesLayer(length);
    }

    // -----------------------------------------------------------------------
    // asciiText
    // -----------------------------------------------------------------------

    /**
     * Returns a layer that reads and writes exactly {@code length} bytes encoded as
     * US-ASCII text.
     *
     * <p><strong>Parse:</strong> reads {@code length} bytes and decodes them as
     * {@link java.nio.charset.StandardCharsets#US_ASCII}. Returns
     * {@code Outcome.failure(ParseError)} if fewer than {@code length} bytes are
     * available, or at the offset of the first byte above {@code 0x7F}.
     *
     * <p><strong>Serialize:</strong> encodes the string to US-ASCII bytes and validates
     * that the result is exactly {@code length} bytes. Returns
     * {@code Outcome.failure(SerializationError)} if the encoded length mismatches or the
     * string holds a character above {@code 0x7F}.
     *
     * @param length the exact number of bytes/characters; must be &ge; 0.
     * @return a stateless, reusable {@code Layer<PacqBuf, String>}.
     * @throws IllegalArgumentException if {@code length} is negative.
     */
    public static Layer<PacqBuf, String> asciiText(int length) {
        if (length < 0) {
            throw new IllegalArgumentException("length must be >= 0, got: " + length);
        }
        return new AsciiTextLayer(length);
    }

    // -----------------------------------------------------------------------
    // text
    // -----------------------------------------------------------------------

    /**
     * Returns a layer for {@code length} bytes of text whose code page the format does not declare.
     *
     * <p><strong>Parse:</strong> decodes the bytes as ISO 8859-1, one character per byte, so no byte value
     * fails. Returns {@code Outcome.failure(ParseError)} only if fewer than {@code length} bytes are
     * available. A national letter that the sender wrote in another code page can come out as another
     * character.
     *
     * <p><strong>Serialize:</strong> writes US-ASCII only, because the code page the receiver expects is not
     * known. Returns {@code Outcome.failure(SerializationError)} for any other character and for a
     * length mismatch.
     *
     * @param length the exact number of bytes/characters; must be &ge; 0.
     * @return a stateless, reusable {@code Layer<PacqBuf, String>}.
     * @throws IllegalArgumentException if {@code length} is negative.
     */
    public static Layer<PacqBuf, String> text(int length) {
        return new TextLayer(length, StandardCharsets.ISO_8859_1, StandardCharsets.US_ASCII);
    }

    /**
     * Returns a layer that reads and writes exactly {@code length} bytes of text in a single-byte code page.
     *
     * <p>Supported code pages: US-ASCII, ISO-8859-1, ISO-8859-2, ISO-8859-15, windows-1250, windows-1252, and
     * the EBCDIC ones IBM037, IBM273, IBM500 and IBM1047. Others are refused: the length of a field counts bytes,
     * so one byte has to be one character.
     *
     * <p>In OpenJDK 17 for Linux the EBCDIC code pages are in the module {@code jdk.charsets}, so a runtime image
     * made with {@code jlink} has to include it ({@code --add-modules jdk.charsets}). Without it
     * {@code Charset.forName("IBM273")} throws {@link java.nio.charset.UnsupportedCharsetException}, an
     * {@link IllegalArgumentException} with the name of the code page.
     *
     * <p><strong>Parse:</strong> a byte the code page does not define becomes the replacement character
     * {@code U+FFFD} and does not fail the parse. Returns {@code Outcome.failure(ParseError)} only if
     * fewer than {@code length} bytes are available.
     *
     * <p><strong>Serialize:</strong> returns {@code Outcome.failure(SerializationError)} for a character the
     * code page does not have, {@code U+FFFD} included, and for a length mismatch. A byte that the code page
     * defines is written back as it was read, with one exception: in IBM037, IBM273 and IBM500 Java reads both
     * {@code 0x15} and {@code 0x25} as a line feed and writes {@code 0x15}.
     *
     * @param length  the exact number of bytes/characters; must be &ge; 0.
     * @param charset one of the supported code pages; must not be {@code null}.
     * @return a stateless, reusable {@code Layer<PacqBuf, String>}.
     * @throws IllegalArgumentException if {@code length} is negative or {@code charset} is not supported.
     * @throws NullPointerException     if {@code charset} is {@code null}.
     */
    public static Layer<PacqBuf, String> text(int length, Charset charset) {
        Objects.requireNonNull(charset, "charset");
        if (!CODE_PAGES.contains(charset.name())) {
            throw new IllegalArgumentException("charset must be one of " + new TreeSet<>(CODE_PAGES)
                    + ", got: " + charset.name());
        }
        return new TextLayer(length, charset, charset);
    }

    // -----------------------------------------------------------------------
    // numericText
    // -----------------------------------------------------------------------

    /**
     * Returns a layer that reads and writes exactly {@code length} bytes of decimal
     * digit text ({@code '0'–'9'} only), encoded as US-ASCII.
     *
     * <p><strong>Parse:</strong> reads {@code length} bytes, decodes them as US-ASCII,
     * then verifies every character is {@code '0'–'9'}. Returns
     * {@code Outcome.failure(ParseError)} on short read or on any non-digit byte.
     *
     * <p><strong>Serialize:</strong> first verifies the string length is exactly
     * {@code length} (matching the parse direction's length-first check), then verifies
     * every character is {@code '0'–'9'}, and finally encodes as US-ASCII. Returns
     * {@code Outcome.failure(SerializationError)} on length mismatch or non-digit character; the
     * error has the index of that character, not the character.
     *
     * <p>Encoding semantics: decimal ASCII digits only (bytes 0x30–0x39). Any other
     * byte/character causes an immediate failure rather than silent replacement.
     *
     * @param length the exact number of digits; must be &ge; 0.
     * @return a stateless, reusable {@code Layer<PacqBuf, String>}.
     * @throws IllegalArgumentException if {@code length} is negative.
     */
    public static Layer<PacqBuf, String> numericText(int length) {
        if (length < 0) {
            throw new IllegalArgumentException("length must be >= 0, got: " + length);
        }
        return new NumericTextLayer(length);
    }

    // -----------------------------------------------------------------------
    // bcd (STRICT)
    // -----------------------------------------------------------------------

    /**
     * Returns a STRICT packed-BCD layer.
     *
     * <p>Packed BCD stores two decimal digits per byte: the high nibble holds the tens
     * digit and the low nibble holds the units digit.
     *
     * <p><strong>Parse:</strong> reads bytes from the input {@link PacqBuf} and unpacks
     * them to a {@code String} of decimal digits. Every nibble MUST be in the range
     * {@code 0..9}; a nibble in the range {@code A..F} (hex values 10–15) causes an
     * immediate {@code Outcome.failure(ParseError)} at the offending byte's absolute
     * offset. The length to read is determined by the number of bytes available from the
     * current reader index to the writer index (the full remaining input).
     *
     * <p><strong>Serialize:</strong> packs a {@code String} of decimal digits into bytes.
     * An odd-length string is left-padded with a leading {@code '0'} so that nibble pairs
     * are aligned. Any non-digit character in the string causes
     * {@code Outcome.failure(SerializationError)}.
     *
     * <p>Strictness: this is the STRICT variant — nibbles {@code A..F} are rejected on
     * parse. Use {@link #bcdTrack()} for lenient track-data parsing that permits
     * sentinel nibbles.
     *
     * <p><strong>Empty-string serialize:</strong> {@code bcd().serialize("")} succeeds and
     * returns an empty (zero-byte) {@link PacqBuf} — the empty string has no nibble pairs
     * and no digits to validate.
     *
     * @return a stateless, reusable STRICT {@code Layer<PacqBuf, String>}.
     */
    public static Layer<PacqBuf, String> bcd() {
        return StrictBcdLayer.INSTANCE;
    }

    /**
     * Returns a STRICT packed-BCD layer that reads exactly {@code byteCount} bytes.
     *
     * <p>Packed BCD stores two decimal digits per byte: the high nibble holds the tens
     * digit and the low nibble holds the units digit.
     *
     * <p><strong>Parse:</strong> reads exactly {@code byteCount} bytes from the input
     * {@link PacqBuf}, then unpacks them to a {@code String} of decimal digits. Returns
     * {@code Outcome.failure(ParseError)} if fewer than {@code byteCount} bytes are
     * available, or if any nibble is in the range {@code A..F}. The absolute byte offset
     * from {@link ParseCtx#absoluteOffset()} is used in any failure. Parse always yields
     * exactly {@code 2 * byteCount} digit characters, so odd-length originals are not
     * recoverable — this is inherent packed-BCD semantics.
     *
     * <p><strong>Serialize:</strong> packs a {@code String} of decimal digits into exactly
     * {@code byteCount} bytes. An odd-length string is left-padded with a leading {@code '0'}.
     * Returns {@code Outcome.failure(SerializationError)} on any non-digit character or if
     * the packed output length does not equal {@code byteCount}.
     *
     * <p>Use this overload when the BCD field length is known in advance (e.g. ISO 8583
     * BCD fields or LLVAR track-2 with explicit byte count). Use {@link #bcd()} for
     * greedy consumption of terminal fields.
     *
     * @param byteCount the exact number of bytes to read; must be &ge; 0.
     * @return a stateless, reusable STRICT {@code Layer<PacqBuf, String>}.
     * @throws IllegalArgumentException if {@code byteCount} is negative.
     */
    public static Layer<PacqBuf, String> bcd(int byteCount) {
        if (byteCount < 0) {
            throw new IllegalArgumentException("byteCount must be >= 0, got: " + byteCount);
        }
        return new FixedLenStrictBcdLayer(byteCount);
    }

    // -----------------------------------------------------------------------
    // bcdTrack (LENIENT)
    // -----------------------------------------------------------------------

    /**
     * Returns a LENIENT packed-BCD layer that permits track-data sentinel nibbles.
     *
     * <p>Packed BCD stores two decimal digits per byte: the high nibble holds the tens
     * digit and the low nibble holds the units digit.
     *
     * <p><strong>Parse:</strong> reads bytes from the input {@link PacqBuf} and unpacks
     * them to a {@code String}. Nibbles {@code 0..9} are decoded to the corresponding
     * ASCII digit character. Nibbles {@code A..F} are decoded to the corresponding
     * upper-case hex character ({@code 'A'–'F'}) instead of causing a failure. Common
     * track-data sentinels: {@code D} (0x0D) is the field separator in ISO/IEC 7813
     * Track 2, and {@code F} (0x0F) is the pad nibble used to fill odd-length data.
     *
     * <p><strong>Serialize:</strong> packs a {@code String} of decimal digits and/or
     * upper-case hex letters ({@code 'A'–'F'}) into bytes. An odd-length string is
     * right-padded with {@code 'F'} (the standard track-data pad nibble). Any character
     * outside {@code 0..9, A..F} causes {@code Outcome.failure(SerializationError)}.
     *
     * <p>Leniency: this is the LENIENT variant — nibbles {@code A..F} are PERMITTED and
     * passed through as uppercase hex characters. This is a DISTINCT layer type from
     * {@link #bcd()} — the two are separate implementations, not one layer with a flag.
     *
     * <p><strong>Trailing-pad ambiguity:</strong> when the BCD digit count is odd, the
     * standard convention pads the last nibble with {@code F} (0x0F). On parse, a trailing
     * {@code F} nibble cannot be distinguished from a real {@code F} sentinel — callers
     * must strip the padding themselves based on protocol-level length knowledge (e.g. the
     * field's LLVAR prefix). This layer returns the raw decoded string including any
     * trailing {@code 'F'} character.
     *
     * <p><strong>Empty-string serialize:</strong> {@code bcdTrack().serialize("")} succeeds
     * and returns an empty (zero-byte) {@link PacqBuf}, consistent with the zero-byte
     * success of {@code bcd().serialize("")}.
     *
     * @return a stateless, reusable LENIENT {@code Layer<PacqBuf, String>}.
     */
    public static Layer<PacqBuf, String> bcdTrack() {
        return LenientBcdTrackLayer.INSTANCE;
    }

    /**
     * Returns a LENIENT packed-BCD layer that reads exactly {@code byteCount} bytes and
     * permits track-data sentinel nibbles.
     *
     * <p>Packed BCD stores two decimal digits per byte: the high nibble holds the tens
     * digit and the low nibble holds the units digit.
     *
     * <p><strong>Parse:</strong> reads exactly {@code byteCount} bytes from the input
     * {@link PacqBuf}, then unpacks them to a {@code String}. Nibbles {@code 0..9} are
     * decoded to the corresponding ASCII digit character; nibbles {@code A..F} are decoded
     * to the corresponding upper-case hex character ({@code 'A'..'F'}). Returns
     * {@code Outcome.failure(ParseError)} if fewer than {@code byteCount} bytes are available.
     * Parse always yields exactly {@code 2 * byteCount} characters (digits or uppercase hex
     * letters), so odd-length originals are not recoverable — this is inherent packed-BCD
     * semantics.
     *
     * <p><strong>Serialize:</strong> packs a {@code String} of decimal digits and/or
     * upper-case hex letters ({@code 'A'..'F'}) into exactly {@code byteCount} bytes. An
     * odd-length string is right-padded with {@code 'F'}. Returns
     * {@code Outcome.failure(SerializationError)} on any character outside {@code 0..9, A..F}
     * or if the packed output length does not equal {@code byteCount}.
     *
     * <p><strong>Trailing-pad ambiguity:</strong> a trailing {@code F} nibble cannot be
     * distinguished from a real {@code F} sentinel on parse — callers must strip padding
     * based on protocol-level length knowledge.
     *
     * <p>Use this overload when the BCD field length is known in advance and the field
     * may contain non-decimal sentinel nibbles (e.g. ISO/IEC 7813 Track 2 LLVAR data).
     * Use {@link #bcdTrack()} for greedy consumption of terminal fields.
     *
     * @param byteCount the exact number of bytes to read; must be &ge; 0.
     * @return a stateless, reusable LENIENT {@code Layer<PacqBuf, String>}.
     * @throws IllegalArgumentException if {@code byteCount} is negative.
     */
    public static Layer<PacqBuf, String> bcdTrack(int byteCount) {
        if (byteCount < 0) {
            throw new IllegalArgumentException("byteCount must be >= 0, got: " + byteCount);
        }
        return new FixedLenLenientBcdLayer(byteCount);
    }

    // =========================================================================
    // Package-private primitive layer implementations
    // =========================================================================

    // -----------------------------------------------------------------------
    // FixedBytesLayer
    // -----------------------------------------------------------------------

    /**
     * STRICT fixed-length raw-byte layer.
     *
     * <h2>Thread Safety</h2>
     * <p>Stateless — safe for concurrent use.</p>
     */
    static final class FixedBytesLayer implements Layer<PacqBuf, byte[]> {

        private final int length;

        FixedBytesLayer(int length) {
            this.length = length;
        }

        @Override
        public Outcome<byte[]> parse(PacqBuf input, ParseCtx ctx) {
            Objects.requireNonNull(input, "input");
            Objects.requireNonNull(ctx, "ctx");
            if (input.readableBytes() < length) {
                return Outcome.failure(ParseError.of(
                        ctx.absoluteOffset(),
                        length + " bytes",
                        "only " + input.readableBytes() + " readable"));
            }
            // readBytes returns a defensive copy (per PacqBuf contract)
            return Outcome.success(input.readBytes(length));
        }

        @Override
        public Outcome<PacqBuf> serialize(byte[] value, SerCtx ctx) {
            Objects.requireNonNull(value, "value");
            Objects.requireNonNull(ctx, "ctx");
            if (value.length != length) {
                return Outcome.failure(SerializationError.of(
                        "fixedBytes(" + length + "): expected array of length " + length
                                + ", got " + value.length));
            }
            // Return a defensive copy in a new PacqBuf (never expose the caller's array)
            byte[] copy = Arrays.copyOf(value, value.length);
            return Outcome.success(PacqBuf.wrap(copy));
        }
    }

    // -----------------------------------------------------------------------
    // AsciiTextLayer
    // -----------------------------------------------------------------------

    /**
     * Fixed-length US-ASCII text layer.
     *
     * <h2>Thread Safety</h2>
     * <p>Stateless — safe for concurrent use.</p>
     */
    static final class AsciiTextLayer implements Layer<PacqBuf, String> {

        private final int length;

        AsciiTextLayer(int length) {
            this.length = length;
        }

        @Override
        public Outcome<String> parse(PacqBuf input, ParseCtx ctx) {
            Objects.requireNonNull(input, "input");
            Objects.requireNonNull(ctx, "ctx");
            if (input.readableBytes() < length) {
                return Outcome.failure(ParseError.of(
                        ctx.absoluteOffset(),
                        length + " bytes (ASCII)",
                        "only " + input.readableBytes() + " readable"));
            }
            byte[] bytes = input.readBytes(length);
            for (int i = 0; i < bytes.length; i++) {
                if ((bytes[i] & 0xFF) >= 0x80) {
                    return Outcome.failure(ParseError.of(
                            ctx.absoluteOffset() + i,
                            "US-ASCII byte (< 0x80)",
                            "0x" + Integer.toHexString(bytes[i] & 0xFF).toUpperCase(Locale.ROOT)));
                }
            }
            return Outcome.success(new String(bytes, StandardCharsets.US_ASCII));
        }

        @Override
        public Outcome<PacqBuf> serialize(String value, SerCtx ctx) {
            Objects.requireNonNull(value, "value");
            Objects.requireNonNull(ctx, "ctx");
            for (int i = 0; i < value.length(); i++) {
                char ch = value.charAt(i);
                if (ch >= 0x80) {
                    return Outcome.failure(SerializationError.of(
                            "asciiText(" + length + "): value contains non-ASCII character at index " + i
                                    + " (0x" + Integer.toHexString(ch).toUpperCase(Locale.ROOT) + ")"));
                }
            }
            byte[] encoded = value.getBytes(StandardCharsets.US_ASCII);
            if (encoded.length != length) {
                return Outcome.failure(SerializationError.of(
                        "asciiText(" + length + "): expected string of ASCII length " + length
                                + ", got " + encoded.length));
            }
            return Outcome.success(PacqBuf.wrap(encoded));
        }
    }

    // -----------------------------------------------------------------------
    // TextLayer
    // -----------------------------------------------------------------------

    /**
     * Fixed-length text of one byte per character.
     *
     * <h2>Thread Safety</h2>
     * <p>Stateless — safe for concurrent use.</p>
     */
    static final class TextLayer implements Layer<PacqBuf, String> {

        private final int length;
        private final Charset read;
        private final Charset written;

        TextLayer(int length, Charset read, Charset written) {
            if (length < 0) {
                throw new IllegalArgumentException("length must be >= 0, got: " + length);
            }
            this.length = length;
            this.read = read;
            this.written = written;
        }

        @Override
        public Outcome<String> parse(PacqBuf input, ParseCtx ctx) {
            Objects.requireNonNull(input, "input");
            Objects.requireNonNull(ctx, "ctx");
            if (input.readableBytes() < length) {
                return Outcome.failure(ParseError.of(
                        ctx.absoluteOffset(),
                        length + " bytes (text)",
                        "only " + input.readableBytes() + " readable"));
            }
            return Outcome.success(new String(input.readBytes(length), read));
        }

        @Override
        public Outcome<PacqBuf> serialize(String value, SerCtx ctx) {
            Objects.requireNonNull(value, "value");
            Objects.requireNonNull(ctx, "ctx");
            if (value.length() != length) {
                return Outcome.failure(SerializationError.of(
                        "text(" + length + "): expected " + length + " characters, got " + value.length()));
            }
            CharsetEncoder encoder = written.newEncoder();
            for (int i = 0; i < length; i++) {
                if (!encoder.canEncode(value.charAt(i))) {
                    return Outcome.failure(SerializationError.of("text(" + length + "): the character at index " + i
                            + " is not in " + written.name()));
                }
            }
            return Outcome.success(PacqBuf.wrap(value.getBytes(written)));
        }
    }

    // -----------------------------------------------------------------------
    // NumericTextLayer
    // -----------------------------------------------------------------------

    /**
     * Fixed-length decimal-digit-only US-ASCII text layer.
     *
     * <h2>Thread Safety</h2>
     * <p>Stateless — safe for concurrent use.</p>
     */
    static final class NumericTextLayer implements Layer<PacqBuf, String> {

        private final int length;

        NumericTextLayer(int length) {
            this.length = length;
        }

        @Override
        public Outcome<String> parse(PacqBuf input, ParseCtx ctx) {
            Objects.requireNonNull(input, "input");
            Objects.requireNonNull(ctx, "ctx");
            if (input.readableBytes() < length) {
                return Outcome.failure(ParseError.of(
                        ctx.absoluteOffset(),
                        length + " numeric bytes",
                        "only " + input.readableBytes() + " readable"));
            }
            byte[] bytes = input.readBytes(length);
            for (int i = 0; i < bytes.length; i++) {
                if (bytes[i] < '0' || bytes[i] > '9') {
                    return Outcome.failure(ParseError.of(
                            ctx.absoluteOffset() + i,
                            "ASCII digit '0'-'9'",
                            "0x" + Integer.toHexString(bytes[i] & 0xFF).toUpperCase(Locale.ROOT)));
                }
            }
            return Outcome.success(new String(bytes, StandardCharsets.US_ASCII));
        }

        @Override
        public Outcome<PacqBuf> serialize(String value, SerCtx ctx) {
            Objects.requireNonNull(value, "value");
            Objects.requireNonNull(ctx, "ctx");
            // Length check first — matches parse direction that also checks length first.
            if (value.length() != length) {
                return Outcome.failure(SerializationError.of(
                        "numericText(" + length + "): expected " + length
                                + " digits, got " + value.length()));
            }
            for (int i = 0; i < value.length(); i++) {
                char ch = value.charAt(i);
                if (ch < '0' || ch > '9') {
                    return Outcome.failure(SerializationError.of(
                            "numericText(" + length + "): the character at index " + i
                                    + " is not a digit '0'-'9'"));
                }
            }
            byte[] encoded = value.getBytes(StandardCharsets.US_ASCII);
            return Outcome.success(PacqBuf.wrap(encoded));
        }
    }

    // -----------------------------------------------------------------------
    // StrictBcdLayer (STRICT packed BCD)
    // -----------------------------------------------------------------------

    /**
     * STRICT packed-BCD layer. Nibbles {@code A..F} are rejected.
     *
     * <h2>Thread Safety</h2>
     * <p>Stateless singleton — safe for concurrent use.</p>
     */
    static final class StrictBcdLayer implements Layer<PacqBuf, String> {

        static final StrictBcdLayer INSTANCE = new StrictBcdLayer();

        private StrictBcdLayer() {
            // singleton
        }

        @Override
        public Outcome<String> parse(PacqBuf input, ParseCtx ctx) {
            Objects.requireNonNull(input, "input");
            Objects.requireNonNull(ctx, "ctx");
            int byteCount = input.readableBytes();
            StringBuilder sb = new StringBuilder(byteCount * 2);
            int baseOffset = ctx.absoluteOffset();
            for (int i = 0; i < byteCount; i++) {
                int b = input.readUnsignedByte();
                int hi = (b >> 4) & 0xF;
                int lo = b & 0xF;
                if (hi > 9) {
                    return Outcome.failure(ParseError.of(
                            baseOffset + i,
                            "BCD nibble 0-9 (high nibble)",
                            "0x" + Integer.toHexString(hi).toUpperCase(Locale.ROOT)));
                }
                if (lo > 9) {
                    return Outcome.failure(ParseError.of(
                            baseOffset + i,
                            "BCD nibble 0-9 (low nibble)",
                            "0x" + Integer.toHexString(lo).toUpperCase(Locale.ROOT)));
                }
                sb.append((char) ('0' + hi));
                sb.append((char) ('0' + lo));
            }
            return Outcome.success(sb.toString());
        }

        @Override
        public Outcome<PacqBuf> serialize(String value, SerCtx ctx) {
            Objects.requireNonNull(value, "value");
            Objects.requireNonNull(ctx, "ctx");
            // Validate all characters are decimal digits
            for (int i = 0; i < value.length(); i++) {
                char ch = value.charAt(i);
                if (ch < '0' || ch > '9') {
                    return Outcome.failure(SerializationError.of(
                            "bcd(): invalid character at index " + i + " (expected 0-9)"));
                }
            }
            // Left-pad with '0' if odd length to align nibble pairs
            String padded = (value.length() % 2 == 0) ? value : "0" + value;
            int byteCount = padded.length() / 2;
            byte[] result = new byte[byteCount];
            for (int i = 0; i < byteCount; i++) {
                int hi = padded.charAt(i * 2) - '0';
                int lo = padded.charAt(i * 2 + 1) - '0';
                result[i] = (byte) ((hi << 4) | lo);
            }
            return Outcome.success(PacqBuf.wrap(result));
        }
    }

    // -----------------------------------------------------------------------
    // LenientBcdTrackLayer (LENIENT packed BCD — track-data sentinels permitted)
    // -----------------------------------------------------------------------

    /**
     * LENIENT packed-BCD layer for track-data parsing. Nibbles {@code A..F} are permitted
     * and decoded as upper-case hex characters.
     *
     * <p>Lenient decode mapping: nibble {@code 0..9} → character {@code '0'..'9'};
     * nibble {@code A..F} → character {@code 'A'..'F'}.
     *
     * <p>This is a DISTINCT implementation from {@link StrictBcdLayer} — strict-vs-lenient
     * is expressed as two different layer types, not a boolean flag on one layer.
     *
     * <h2>Thread Safety</h2>
     * <p>Stateless singleton — safe for concurrent use.</p>
     */
    static final class LenientBcdTrackLayer implements Layer<PacqBuf, String> {

        static final LenientBcdTrackLayer INSTANCE = new LenientBcdTrackLayer();

        private static final char[] NIBBLE_CHARS = {
            '0', '1', '2', '3', '4', '5', '6', '7',
            '8', '9', 'A', 'B', 'C', 'D', 'E', 'F'
        };

        private LenientBcdTrackLayer() {
            // singleton
        }

        @Override
        public Outcome<String> parse(PacqBuf input, ParseCtx ctx) {
            Objects.requireNonNull(input, "input");
            Objects.requireNonNull(ctx, "ctx");
            int byteCount = input.readableBytes();
            StringBuilder sb = new StringBuilder(byteCount * 2);
            for (int i = 0; i < byteCount; i++) {
                int b = input.readUnsignedByte();
                int hi = (b >> 4) & 0xF;
                int lo = b & 0xF;
                // No failure on A..F — this is the lenient path
                sb.append(NIBBLE_CHARS[hi]);
                sb.append(NIBBLE_CHARS[lo]);
            }
            return Outcome.success(sb.toString());
        }

        @Override
        public Outcome<PacqBuf> serialize(String value, SerCtx ctx) {
            Objects.requireNonNull(value, "value");
            Objects.requireNonNull(ctx, "ctx");
            // Validate: each character must be 0-9 or A-F
            for (int i = 0; i < value.length(); i++) {
                char ch = value.charAt(i);
                if (!isValidNibbleChar(ch)) {
                    return Outcome.failure(SerializationError.of(
                            "bcdTrack(): invalid character at index " + i
                                    + " (expected 0-9 or A-F)"));
                }
            }
            // Right-pad with 'F' (standard track pad nibble) if odd length
            String padded = (value.length() % 2 == 0) ? value : value + "F";
            int byteCount = padded.length() / 2;
            byte[] result = new byte[byteCount];
            for (int i = 0; i < byteCount; i++) {
                int hi = nibbleValue(padded.charAt(i * 2));
                int lo = nibbleValue(padded.charAt(i * 2 + 1));
                result[i] = (byte) ((hi << 4) | lo);
            }
            return Outcome.success(PacqBuf.wrap(result));
        }

        private static boolean isValidNibbleChar(char ch) {
            return (ch >= '0' && ch <= '9') || (ch >= 'A' && ch <= 'F');
        }

        private static int nibbleValue(char ch) {
            if (ch >= '0' && ch <= '9') {
                return ch - '0';
            }
            return ch - 'A' + 10;
        }
    }

    // -----------------------------------------------------------------------
    // FixedLenStrictBcdLayer (STRICT packed BCD — exact byte count)
    // -----------------------------------------------------------------------

    /**
     * STRICT packed-BCD layer that reads exactly {@code byteCount} bytes.
     * Nibbles {@code A..F} are rejected.
     *
     * <h2>Thread Safety</h2>
     * <p>Stateless — safe for concurrent use.</p>
     */
    static final class FixedLenStrictBcdLayer implements Layer<PacqBuf, String> {

        private final int byteCount;

        FixedLenStrictBcdLayer(int byteCount) {
            this.byteCount = byteCount;
        }

        @Override
        public Outcome<String> parse(PacqBuf input, ParseCtx ctx) {
            Objects.requireNonNull(input, "input");
            Objects.requireNonNull(ctx, "ctx");
            if (input.readableBytes() < byteCount) {
                return Outcome.failure(ParseError.of(
                        ctx.absoluteOffset(),
                        byteCount + " BCD bytes",
                        "only " + input.readableBytes() + " readable"));
            }
            int baseOffset = ctx.absoluteOffset();
            StringBuilder sb = new StringBuilder(byteCount * 2);
            for (int i = 0; i < byteCount; i++) {
                int b = input.readUnsignedByte();
                int hi = (b >> 4) & 0xF;
                int lo = b & 0xF;
                if (hi > 9) {
                    return Outcome.failure(ParseError.of(
                            baseOffset + i, "BCD nibble 0-9 (high nibble)", "a nibble above 9"));
                }
                if (lo > 9) {
                    return Outcome.failure(ParseError.of(
                            baseOffset + i, "BCD nibble 0-9 (low nibble)", "a nibble above 9"));
                }
                sb.append((char) ('0' + hi));
                sb.append((char) ('0' + lo));
            }
            return Outcome.success(sb.toString());
        }

        @Override
        public Outcome<PacqBuf> serialize(String value, SerCtx ctx) {
            Objects.requireNonNull(value, "value");
            Objects.requireNonNull(ctx, "ctx");
            for (int i = 0; i < value.length(); i++) {
                char ch = value.charAt(i);
                if (ch < '0' || ch > '9') {
                    return Outcome.failure(SerializationError.of(
                            "bcd(" + byteCount + "): invalid character at index " + i + " (expected 0-9)"));
                }
            }
            String padded = (value.length() % 2 == 0) ? value : "0" + value;
            int resultBytes = padded.length() / 2;
            if (resultBytes != byteCount) {
                return Outcome.failure(SerializationError.of(
                        "bcd(" + byteCount + "): expected " + byteCount + " packed bytes but the value packs to "
                                + resultBytes + " bytes"));
            }
            byte[] result = new byte[resultBytes];
            for (int i = 0; i < resultBytes; i++) {
                int hi = padded.charAt(i * 2) - '0';
                int lo = padded.charAt(i * 2 + 1) - '0';
                result[i] = (byte) ((hi << 4) | lo);
            }
            return Outcome.success(PacqBuf.wrap(result));
        }
    }

    // -----------------------------------------------------------------------
    // FixedLenLenientBcdLayer (LENIENT packed BCD — exact byte count)
    // -----------------------------------------------------------------------

    /**
     * LENIENT packed-BCD layer that reads exactly {@code byteCount} bytes and permits
     * track-data sentinel nibbles ({@code A..F}).
     *
     * <p>Lenient decode mapping: nibble {@code 0..9} → character {@code '0'..'9'};
     * nibble {@code A..F} → character {@code 'A'..'F'}.
     *
     * <h2>Thread Safety</h2>
     * <p>Stateless — safe for concurrent use.</p>
     */
    static final class FixedLenLenientBcdLayer implements Layer<PacqBuf, String> {

        private static final char[] NIBBLE_CHARS = {
            '0', '1', '2', '3', '4', '5', '6', '7',
            '8', '9', 'A', 'B', 'C', 'D', 'E', 'F'
        };

        private final int byteCount;

        FixedLenLenientBcdLayer(int byteCount) {
            this.byteCount = byteCount;
        }

        @Override
        public Outcome<String> parse(PacqBuf input, ParseCtx ctx) {
            Objects.requireNonNull(input, "input");
            Objects.requireNonNull(ctx, "ctx");
            if (input.readableBytes() < byteCount) {
                return Outcome.failure(ParseError.of(
                        ctx.absoluteOffset(),
                        byteCount + " BCD track bytes",
                        "only " + input.readableBytes() + " readable"));
            }
            StringBuilder sb = new StringBuilder(byteCount * 2);
            for (int i = 0; i < byteCount; i++) {
                int b = input.readUnsignedByte();
                int hi = (b >> 4) & 0xF;
                int lo = b & 0xF;
                sb.append(NIBBLE_CHARS[hi]);
                sb.append(NIBBLE_CHARS[lo]);
            }
            return Outcome.success(sb.toString());
        }

        @Override
        public Outcome<PacqBuf> serialize(String value, SerCtx ctx) {
            Objects.requireNonNull(value, "value");
            Objects.requireNonNull(ctx, "ctx");
            for (int i = 0; i < value.length(); i++) {
                char ch = value.charAt(i);
                if (!isValidNibbleChar(ch)) {
                    return Outcome.failure(SerializationError.of(
                            "bcdTrack(" + byteCount + "): invalid character at index " + i
                                    + " (expected 0-9 or A-F)"));
                }
            }
            String padded = (value.length() % 2 == 0) ? value : value + "F";
            int resultBytes = padded.length() / 2;
            if (resultBytes != byteCount) {
                return Outcome.failure(SerializationError.of(
                        "bcdTrack(" + byteCount + "): expected " + byteCount
                                + " packed bytes but the value packs to " + resultBytes + " bytes"));
            }
            byte[] result = new byte[resultBytes];
            for (int i = 0; i < resultBytes; i++) {
                int hi = nibbleValue(padded.charAt(i * 2));
                int lo = nibbleValue(padded.charAt(i * 2 + 1));
                result[i] = (byte) ((hi << 4) | lo);
            }
            return Outcome.success(PacqBuf.wrap(result));
        }

        private static boolean isValidNibbleChar(char ch) {
            return (ch >= '0' && ch <= '9') || (ch >= 'A' && ch <= 'F');
        }

        private static int nibbleValue(char ch) {
            if (ch >= '0' && ch <= '9') {
                return ch - '0';
            }
            return ch - 'A' + 10;
        }
    }
}
