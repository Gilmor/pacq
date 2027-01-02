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
import dev.pacq.core.field.PrefixKind;
import dev.pacq.core.layer.ParseCtx;
import dev.pacq.core.layer.PrefixPart;
import dev.pacq.core.outcome.ParseError;
import io.vavr.collection.List;

import java.util.Locale;

/**
 * The length in decimal digits in front of a variable field. It counts the bytes behind it. Every form of a
 * variable field reads, writes and skips its length here.
 *
 * <h2>Thread Safety</h2>
 * <p>Immutable — safe for concurrent use.</p>
 *
 * @param digits    the number of digits, 1 to 9.
 * @param maxLength the largest length in bytes.
 * @param encoding  how the digits are written.
 */
record LengthPrefix(int digits, int maxLength, LengthEncoding encoding) {

    /** A prefix of ten digits can hold a number that does not fit an int. */
    static final int MAX_DIGITS = 9;

    LengthPrefix {
        if (digits < 1 || digits > MAX_DIGITS) {
            throw new IllegalArgumentException("prefixDigits must be in [1, 9], got: " + digits);
        }
        if (maxLength < 0) {
            throw new IllegalArgumentException("maxLength must be >= 0, got: " + maxLength);
        }
        if (maxLength > largestLength(digits)) {
            throw new IllegalArgumentException("maxLength " + maxLength + " exceeds the largest value a " + digits
                    + "-digit prefix can encode (" + largestLength(digits) + ")");
        }
    }

    /** Returns the largest length that a prefix of {@code digits} digits, 1 to 9, can hold. */
    static int largestLength(int digits) {
        return (int) Math.pow(10, digits) - 1;
    }

    /**
     * Returns the bytes behind the prefix, or the error of a wrong or cut length. The reader index of
     * {@code input} does not move.
     */
    Outcome<PacqBuf> contentOf(PacqBuf input, ParseCtx ctx) {
        int base = input.readerIndex();
        if (input.readableBytes() < digits) {
            return Outcome.failure(ParseError.of(
                    ctx.absoluteOffset(),
                    digits + " " + encoding + " length-prefix digits",
                    "only " + input.readableBytes() + " readable"));
        }
        byte[] prefix = input.getBytes(base, digits);
        int length = 0;
        for (int i = 0; i < digits; i++) {
            int digit = encoding.digitOf(prefix[i]);
            if (digit < 0) {
                return Outcome.failure(ParseError.of(
                        ctx.absoluteOffset() + i,
                        encoding + " digit '0'-'9' (length prefix)",
                        "0x" + Integer.toHexString(prefix[i] & 0xFF).toUpperCase(Locale.ROOT)));
            }
            length = 10 * length + digit;
        }
        if (length > maxLength) {
            return Outcome.failure(ParseError.of(
                    ctx.absoluteOffset(), "length prefix <= " + maxLength, "length prefix " + length));
        }
        int readable = input.readableBytes() - digits;
        if (readable < length) {
            return Outcome.failure(ParseError.of(
                    ctx.absoluteOffset() + digits, length + " payload bytes", "only " + readable + " readable"));
        }
        return Outcome.success(input.slice(base + digits, length));
    }

    /** Returns the prefix and {@code content}, which must not be longer than {@link #maxLength()}. */
    PacqBuf inFrontOf(byte[] content) {
        byte[] field = new byte[digits + content.length];
        int rest = content.length;
        for (int i = digits - 1; i >= 0; i--) {
            field[i] = encoding.byteOf(rest % 10);
            rest /= 10;
        }
        System.arraycopy(content, 0, field, digits, content.length);
        return PacqBuf.wrap(field);
    }

    /** Returns what a {@link dev.pacq.core.layer.PrefixedLayer} reports for a field with this prefix. */
    List<PrefixPart> parts() {
        return List.of(new PrefixPart(PrefixKind.LENGTH, digits));
    }

    /**
     * Returns the offset behind a field, see {@link BitmapWalker#offsetBehind(PacqBuf, int, int, int)}.
     *
     * @param digits the number of length digits, 0 for a field of the fixed length {@code maxLength}.
     */
    static int offsetBehind(PacqBuf message, int offset, int digits, int maxLength, LengthEncoding encoding) {
        long end = message.writerIndex();
        long valueStart = (long) offset + digits;
        if (valueStart > end) {
            return BitmapWalker.STOP;
        }
        int length = maxLength;
        if (digits > 0) {
            length = 0;
            for (byte wire : message.getBytes(offset, digits)) {
                int digit = encoding.digitOf(wire);
                if (digit < 0) {
                    return BitmapWalker.STOP;
                }
                length = 10 * length + digit;
            }
        }
        return length <= maxLength && valueStart + length <= end ? (int) valueStart + length : BitmapWalker.STOP;
    }
}
