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
import dev.pacq.core.layer.Layers;
import dev.pacq.core.layer.ParseCtx;
import dev.pacq.core.layer.SerCtx;
import dev.pacq.core.outcome.ParseError;
import dev.pacq.core.outcome.SerializationError;
import io.vavr.control.Option;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.function.IntFunction;

/**
 * A field of text, one byte per character. The value is not checked: digits, letters and any other byte are
 * read, see {@link Layers#text(int)}. {@link #digits()} accepts digits only. A character the code page of the
 * field does not have cannot be written, unless {@link #stripAccents()} replaces it.
 *
 * <h2>Thread Safety</h2>
 * <p>Immutable — safe for concurrent use.</p>
 */
public final class TextField extends FieldForm<String> {

    /** Digits of the length prefix, 0 for a fixed length. */
    private final int prefixDigits;

    /** The fixed or the largest length in bytes, without the prefix. */
    private final int length;

    private final Option<Charset> charset;
    private final boolean digitsOnly;
    private final boolean stripsAccents;

    private TextField(int prefixDigits, int length, Option<Charset> charset, boolean digitsOnly,
                      boolean stripsAccents) {
        super(String.class);
        this.prefixDigits = prefixDigits;
        this.length = length;
        this.charset = charset;
        this.digitsOnly = digitsOnly;
        this.stripsAccents = stripsAccents;
        // Refuses a wrong argument here, not at the first message.
        layer(FieldTable.Settings.DEFAULT);
    }

    /**
     * Returns a text of a fixed length.
     *
     * @param length the length in bytes; must be &ge; 0.
     * @return the form.
     * @throws IllegalArgumentException if {@code length} is negative.
     */
    public static TextField fixed(int length) {
        return new TextField(0, length, Option.none(), false, false);
    }

    /**
     * Returns a text behind its length in decimal digits, in ASCII unless the table says otherwise, see
     * {@link FieldTable.Builder#lengthPrefixes(LengthEncoding)}.
     *
     * @param prefixDigits the number of prefix digits; must be in {@code [1, 9]}.
     * @param maxLength    the largest length in bytes; must not be negative or exceed what the prefix can
     *                     encode.
     * @return the form.
     * @throws IllegalArgumentException if an argument is out of its range.
     */
    public static TextField variable(int prefixDigits, int maxLength) {
        if (prefixDigits < 1) {
            throw new IllegalArgumentException("prefixDigits must be in [1, 9], got: " + prefixDigits);
        }
        return new TextField(prefixDigits, maxLength, Option.none(), false, false);
    }

    /**
     * Returns this form with its own code page. It wins over the one of the table. It has no effect on the length
     * in front of the text.
     *
     * @param codePage a code page that {@link Layers#text(int, Charset)} supports; must not be {@code null}.
     * @return the form with the code page.
     * @throws IllegalArgumentException if {@code codePage} is not supported.
     * @throws NullPointerException     if {@code codePage} is {@code null}.
     */
    public TextField charset(Charset codePage) {
        Layers.text(0, codePage);
        return new TextField(prefixDigits, length, Option.some(codePage), digitsOnly, stripsAccents);
    }

    /**
     * Returns this form for digits only: a character other than {@code '0'} to {@code '9'} is an error, when
     * reading and when writing. The error carries the position of the character, not the character. An empty
     * value is accepted if the length allows it.
     *
     * @return the form that refuses other characters.
     * @throws IllegalStateException after {@link #stripAccents()}: a changed text is not a number.
     */
    public TextField digits() {
        requireNotBoth(stripsAccents);
        return new TextField(prefixDigits, length, charset, true, false);
    }

    /**
     * Returns this form that writes a text with letters its code page does not have, without their accents.
     * Reading does not change.
     *
     * <p>The code page is the one of the field, else the one of the table, else US-ASCII. A character it has is
     * written as it is. Any other becomes
     * <ul>
     *   <li>the letter without its accents: {@code č} is {@code c};</li>
     *   <li>one or two letters, for a letter that is not a plain one with an accent: {@code ß} is {@code ss},
     *       {@code Ł} is {@code L}, {@code Æ} is {@code AE}, {@code Ø} is {@code O};</li>
     *   <li>{@code ?} if there is no such letter, for example for Greek, Cyrillic or an emoji. A combining mark
     *       that belongs to no letter the text can form is left out.</li>
     * </ul>
     * A letter followed by a separate combining accent is treated as the one letter they form.
     *
     * <p>The length is checked after the change, and {@code ß} makes the text longer. A text that is too long
     * then is an error; nothing is cut.
     *
     * <p>Use it for names and addresses that people read. Do not use it for identifiers: the receiver gets
     * another one, and two different ones can become the same text.
     *
     * @return the form that replaces characters.
     * @throws IllegalStateException after {@link #digits()}: a changed text is not a number.
     */
    public TextField stripAccents() {
        requireNotBoth(digitsOnly);
        return new TextField(prefixDigits, length, charset, false, true);
    }

    private static void requireNotBoth(boolean other) {
        if (other) {
            throw new IllegalStateException("digits() and stripAccents() cannot be combined");
        }
    }

    @Override
    <S> int declare(PacqSpec.Builder<S> spec, FieldTable.Row<String> row, PacqBuf message, int offset,
                    FieldTable.Settings settings) {
        declareLayer(spec, row, layer(settings));
        return LengthPrefix.offsetBehind(message, offset, prefixDigits, length, settings.lengths());
    }

    @Override
    Outcome<byte[]> write(String value, FieldTable.Settings settings) {
        String written = stripsAccents
                ? AccentStripper.strip(value, charset.orElse(settings.charset()).getOrElse(StandardCharsets.US_ASCII))
                : value;
        return encode(layer(settings), written);
    }

    private Layer<PacqBuf, String> layer(FieldTable.Settings settings) {
        Option<Charset> used = charset.orElse(settings.charset());
        IntFunction<Layer<PacqBuf, String>> value = size -> {
            Layer<PacqBuf, String> text =
                    used.map(page -> Layers.text(size, page)).getOrElse(() -> Layers.text(size));
            return digitsOnly ? new DigitsLayer(text) : text;
        };
        return prefixDigits == 0
                ? value.apply(length)
                : new LlvarCodec.VarLenTextLayer(new LengthPrefix(prefixDigits, length, settings.lengths()), value);
    }

    /**
     * Refuses a text with anything but the characters '0' to '9', whatever bytes the code page has for them.
     * One character is one byte in every supported code page.
     *
     * <h2>Thread Safety</h2>
     * <p>Immutable — safe for concurrent use.</p>
     */
    private record DigitsLayer(Layer<PacqBuf, String> text) implements Layer<PacqBuf, String> {

        @Override
        public Outcome<String> parse(PacqBuf input, ParseCtx ctx) {
            Outcome<String> value = text.parse(input, ctx);
            int other = value.isSuccess() ? firstOther(value.get()) : -1;
            return other < 0
                    ? value
                    : Outcome.failure(ParseError.of(ctx.absoluteOffset() + other, "digit '0'-'9'",
                            "another character"));
        }

        @Override
        public Outcome<PacqBuf> serialize(String value, SerCtx ctx) {
            Outcome<PacqBuf> encoded = text.serialize(value, ctx);
            int other = encoded.isSuccess() ? firstOther(value) : -1;
            return other < 0
                    ? encoded
                    : Outcome.failure(SerializationError.of(
                            "the character at index " + other + " is not a digit '0'-'9'"));
        }

        private static int firstOther(String value) {
            for (int i = 0; i < value.length(); i++) {
                if (value.charAt(i) < '0' || value.charAt(i) > '9') {
                    return i;
                }
            }
            return -1;
        }
    }
}
