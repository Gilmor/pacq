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
package dev.pacq.iso8583;

import cz.gil.outcome.Outcome;
import dev.pacq.core.PacqBuf;
import dev.pacq.core.PacqSpec;
import dev.pacq.core.layer.Layer;
import dev.pacq.core.layer.ParseCtx;
import dev.pacq.core.layer.PrefixPart;
import dev.pacq.core.layer.PrefixedLayer;
import dev.pacq.core.layer.SerCtx;
import dev.pacq.core.outcome.ParseError;
import dev.pacq.core.outcome.SerializationError;
import io.vavr.collection.List;

import java.util.HexFormat;
import java.util.Objects;

/**
 * A field of digits in packed BCD, two digits in a byte. Sizes count digits, not bytes, and the value is the text
 * of the digits without padding.
 *
 * <pre>{@code
 * .field(CURRENCY, "Currency", BcdField.fixed(3))      // 09 78           is "978"
 * .field(PAN, "PAN", BcdField.variable(2, 19))         // '0' '3' 12 34 5F is "12345"
 * .field(TRACK2, "Track 2", BcdField.track2(2, 37))    // '0' '3' 12 D3 4F is "12D34"
 * }</pre>
 *
 * <p>No code page applies to it. An error has the position of a wrong digit, never the digit.
 *
 * <p><strong>Sensitivity.</strong> The masks of {@link dev.pacq.core.sensitivity.SensitivityMasks} expect one
 * character in a byte. On this form {@code pan()} and {@code track2()} can show more of a card number than they
 * should, for example its last 8 digits, or of track 2 data the first 12 digits and the end behind the separator.
 * Use {@code masked()}, {@code hidden()} or a mask of your own that works with two digits in a byte.
 *
 * <h2>Thread Safety</h2>
 * <p>Immutable — safe for concurrent use.</p>
 */
public final class BcdField extends FieldForm<String> {

    /** Writes a byte as its two nibbles, so digits of the text are digits of packed BCD. */
    private static final HexFormat NIBBLES = HexFormat.of().withUpperCase();

    private static final char PAD = 'F';
    private static final char SEPARATOR = 'D';

    /** Digits of the length prefix, 0 for a fixed length. */
    private final int prefixDigits;

    /** The fixed or the largest number of digits, the separator of track 2 included. */
    private final int digits;

    private final boolean track2;

    private BcdField(int prefixDigits, int digits, boolean track2) {
        super(String.class);
        this.prefixDigits = prefixDigits;
        this.digits = digits;
        this.track2 = track2;
    }

    /**
     * Returns a fixed number of digits in {@code (digits + 1) / 2} bytes. For an odd number the first half of the
     * first byte is a padding 0: {@code fixed(3)} reads {@code 09 78} as {@code "978"}, and anything else than 0
     * there is an error. A value to write must have exactly {@code digits} digits, zeros are not added.
     *
     * @param digits the number of digits; must be &ge; 0.
     * @return the form.
     * @throws IllegalArgumentException if {@code digits} is negative.
     */
    public static BcdField fixed(int digits) {
        return new BcdField(0, requireNotNegative("digits", digits), false);
    }

    /**
     * Returns up to {@code maxDigits} digits behind their length. The length counts bytes, not digits. For an odd
     * number of digits the last half of the last byte is a padding {@code F}: {@code "12345"} is the length 03
     * and {@code 12 34 5F}. {@code F} elsewhere, or {@code A} to {@code E}, is an error.
     *
     * @param prefixDigits the number of digits of the length; must be in {@code [1, 9]}.
     * @param maxDigits    the largest number of digits, for reading and for writing; must not be negative, and the
     *                     bytes it takes must not exceed what the prefix can encode.
     * @return the form.
     * @throws IllegalArgumentException if an argument is out of its range.
     */
    public static BcdField variable(int prefixDigits, int maxDigits) {
        return prefixed(prefixDigits, maxDigits, false);
    }

    /**
     * Returns the data of track 2 behind its length, which counts bytes. As {@link #variable(int, int)}, with two
     * differences: the value can hold one separator {@code D}, for example {@code "4111111111111111D2512"}, and
     * any number of padding {@code F} at the end is accepted and left out of the value, also whole {@code FF}
     * bytes. They are not kept: a value is written with one {@code F} if its length is odd, else with none.
     *
     * @param prefixDigits the number of digits of the length; must be in {@code [1, 9]}.
     * @param maxDigits    the largest number of digits, the separator included; must not be negative, and the
     *                     bytes it takes must not exceed what the prefix can encode. The padding has to fit into
     *                     these bytes too.
     * @return the form.
     * @throws IllegalArgumentException if an argument is out of its range.
     */
    public static BcdField track2(int prefixDigits, int maxDigits) {
        return prefixed(prefixDigits, maxDigits, true);
    }

    private static BcdField prefixed(int prefixDigits, int maxDigits, boolean track2) {
        if (prefixDigits < 1 || prefixDigits > LengthPrefix.MAX_DIGITS) {
            throw new IllegalArgumentException("prefixDigits must be in [1, 9], got: " + prefixDigits);
        }
        int bytes = bytesOf(requireNotNegative("maxDigits", maxDigits));
        if (bytes > LengthPrefix.largestLength(prefixDigits)) {
            throw new IllegalArgumentException("maxDigits " + maxDigits + " takes " + bytes + " bytes, which exceeds"
                    + " the largest value a " + prefixDigits + "-digit prefix can encode ("
                    + LengthPrefix.largestLength(prefixDigits) + ")");
        }
        return new BcdField(prefixDigits, maxDigits, track2);
    }

    private static int requireNotNegative(String name, int value) {
        if (value < 0) {
            throw new IllegalArgumentException(name + " must be >= 0, got: " + value);
        }
        return value;
    }

    /** Returns how many bytes the digits take; {@code digits + 1} could overflow. */
    private static int bytesOf(int digits) {
        return digits / 2 + digits % 2;
    }

    /** Returns the layer of a fixed number of digits. */
    static Layer<PacqBuf, String> fixedLayer(int digits) {
        return new FixedLayer(digits);
    }

    @Override
    <S> int declare(PacqSpec.Builder<S> spec, FieldTable.Row<String> row, PacqBuf message, int offset,
                    FieldTable.Settings settings) {
        declareLayer(spec, row, layer(settings));
        return LengthPrefix.offsetBehind(message, offset, prefixDigits, bytesOf(digits), settings.lengths());
    }

    @Override
    Outcome<byte[]> write(String value, FieldTable.Settings settings) {
        return encode(layer(settings), value);
    }

    private Layer<PacqBuf, String> layer(FieldTable.Settings settings) {
        return prefixDigits == 0
                ? new FixedLayer(digits)
                : new VariableLayer(new LengthPrefix(prefixDigits, bytesOf(digits), settings.lengths()), digits,
                        track2);
    }

    private static boolean isDigit(char nibble) {
        return nibble >= '0' && nibble <= '9';
    }

    /** Returns the index of the first character that is not a digit, or -1; one separator can be allowed. */
    private static int firstOther(String value, boolean separatorAllowed) {
        boolean allowed = separatorAllowed;
        for (int i = 0; i < value.length(); i++) {
            char character = value.charAt(i);
            if (allowed && character == SEPARATOR) {
                allowed = false;
            } else if (!isDigit(character)) {
                return i;
            }
        }
        return -1;
    }

    /**
     * A fixed number of digits, with a 0 in front of an odd one.
     *
     * <h2>Thread Safety</h2>
     * <p>Immutable — safe for concurrent use.</p>
     */
    private record FixedLayer(int digits) implements Layer<PacqBuf, String> {

        @Override
        public Outcome<String> parse(PacqBuf input, ParseCtx ctx) {
            Objects.requireNonNull(input, "input");
            Objects.requireNonNull(ctx, "ctx");
            int bytes = bytesOf(digits);
            if (input.readableBytes() < bytes) {
                return Outcome.failure(ParseError.of(ctx.absoluteOffset(),
                        bytes + " bytes (" + digits + " BCD digits)", "only " + input.readableBytes() + " readable"));
            }
            String nibbles = NIBBLES.formatHex(input.readBytes(bytes));
            int padding = nibbles.length() - digits;
            if (padding > 0 && nibbles.charAt(0) != '0') {
                return Outcome.failure(ParseError.of(ctx.absoluteOffset(),
                        "a padding 0 in front of " + digits + " BCD digits", "another nibble"));
            }
            int other = firstOther(nibbles, false);
            return other < 0
                    ? Outcome.success(nibbles.substring(padding))
                    : Outcome.failure(ParseError.of(ctx.absoluteOffset() + other / 2, "BCD digits 0-9",
                            "a nibble above 9"));
        }

        @Override
        public Outcome<PacqBuf> serialize(String value, SerCtx ctx) {
            Objects.requireNonNull(value, "value");
            Objects.requireNonNull(ctx, "ctx");
            if (value.length() != digits) {
                return Outcome.failure(SerializationError.of(
                        "bcd: expected " + digits + " digits, got " + value.length()));
            }
            int other = firstOther(value, false);
            return other < 0
                    ? Outcome.success(PacqBuf.wrap(NIBBLES.parseHex(digits % 2 == 0 ? value : '0' + value)))
                    : Outcome.failure(SerializationError.of("bcd: the character at index " + other
                            + " is not a digit 0-9"));
        }
    }

    /**
     * Digits behind the length in bytes, with an {@code F} behind an odd number of them.
     *
     * <h2>Thread Safety</h2>
     * <p>Immutable — safe for concurrent use.</p>
     */
    private record VariableLayer(LengthPrefix prefix, int maxDigits, boolean track2)
            implements PrefixedLayer<String> {

        @Override
        public Outcome<String> parse(PacqBuf input, ParseCtx ctx) {
            Objects.requireNonNull(input, "input");
            Objects.requireNonNull(ctx, "ctx");
            int contentOffset = ctx.absoluteOffset() + prefix.digits();
            return prefix.contentOf(input, ctx).flatMap(content -> {
                int end = input.readerIndex() + prefix.digits() + content.readableBytes();
                Outcome<String> value =
                        unpack(NIBBLES.formatHex(content.readBytes(content.readableBytes())), contentOffset);
                if (value.isSuccess()) {
                    input.readerIndex(end);
                }
                return value;
            });
        }

        private Outcome<String> unpack(String nibbles, int offset) {
            int end = nibbles.length();
            // Only track 2 can have more than one.
            int mostPadding = track2 ? end : Math.min(1, end);
            while (end > nibbles.length() - mostPadding && nibbles.charAt(end - 1) == PAD) {
                end--;
            }
            String value = nibbles.substring(0, end);
            int other = firstOther(value, track2);
            if (other >= 0) {
                return Outcome.failure(ParseError.of(offset + other / 2,
                        track2 ? "BCD digits 0-9, one separator D and F only as padding at the end"
                                : "BCD digits 0-9 and F only as padding at the end",
                        "another nibble"));
            }
            return end <= maxDigits
                    ? Outcome.success(value)
                    : Outcome.failure(ParseError.of(offset + maxDigits / 2, "at most " + maxDigits + " BCD digits",
                            end + " digits"));
        }

        @Override
        public Outcome<PacqBuf> serialize(String value, SerCtx ctx) {
            Objects.requireNonNull(value, "value");
            Objects.requireNonNull(ctx, "ctx");
            if (value.length() > maxDigits) {
                return Outcome.failure(SerializationError.of(
                        "bcd: expected at most " + maxDigits + " digits, got " + value.length()));
            }
            int other = firstOther(value, track2);
            return other < 0
                    ? Outcome.success(prefix.inFrontOf(
                            NIBBLES.parseHex(value.length() % 2 == 0 ? value : value + PAD)))
                    : Outcome.failure(SerializationError.of("bcd: the character at index " + other
                            + (track2 ? " is not a digit 0-9 or the only separator D" : " is not a digit 0-9")));
        }

        @Override
        public List<PrefixPart> prefixes(PacqBuf field) {
            return prefix.parts();
        }
    }
}
