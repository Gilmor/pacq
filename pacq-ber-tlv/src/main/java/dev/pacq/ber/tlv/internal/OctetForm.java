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

import dev.pacq.core.PacqBuf;
import dev.pacq.core.outcome.ParseError;
import io.vavr.control.Either;

import java.nio.charset.StandardCharsets;
import java.util.HexFormat;

/**
 * How the wire carries the octets of a BER-TLV stream: each as one byte, or as two hex characters in ASCII.
 * It holds for tags, lengths and values alike. All positions are those of the wire.
 *
 * <h2>Thread Safety</h2>
 * <p>Stateless — safe for concurrent use.</p>
 */
public enum OctetForm {

    /** One byte per octet. */
    BINARY(1, "octets") {
        @Override
        Either<ParseError, Integer> octet(PacqBuf buf, int pos, int end) {
            return Either.right(buf.getUnsignedByte(pos));
        }

        @Override
        Either<ParseError, byte[]> octets(PacqBuf buf, int start, int end) {
            return Either.right(buf.getBytes(start, end - start));
        }

        @Override
        byte[] wire(byte[] octets) {
            return octets.clone();
        }
    },

    /** Two hex characters per octet, read in both letter cases and written in upper case. */
    HEX_TEXT(2, "characters") {
        @Override
        Either<ParseError, Integer> octet(PacqBuf buf, int pos, int end) {
            // An error never holds the character: it can be a part of card data.
            if (pos + 1 >= end) {
                return Either.left(ParseError.of(pos, "two hex characters", "one unpaired character"));
            }
            int value = 0;
            for (int i = pos; i < pos + 2; i++) {
                int character = buf.getUnsignedByte(i);
                if (!HexFormat.isHexDigit(character)) {
                    return Either.left(ParseError.of(i, "a hex digit", "another character"));
                }
                value = (value << 4) | HexFormat.fromHexDigit(character);
            }
            return Either.right(value);
        }

        @Override
        Either<ParseError, byte[]> octets(PacqBuf buf, int start, int end) {
            byte[] octets = new byte[(end - start) / 2];
            for (int i = 0; i < octets.length; i++) {
                Either<ParseError, Integer> octet = octet(buf, start + 2 * i, end);
                if (octet.isLeft()) {
                    return Either.left(octet.getLeft());
                }
                octets[i] = octet.get().byteValue();
            }
            return Either.right(octets);
        }

        @Override
        byte[] wire(byte[] octets) {
            return text(octets).getBytes(StandardCharsets.US_ASCII);
        }
    };

    private static final HexFormat UPPER_CASE = HexFormat.of().withUpperCase();

    private final int width;
    private final String unit;

    OctetForm(int width, String unit) {
        this.width = width;
        this.unit = unit;
    }

    /** Returns the number of wire bytes of one octet. */
    int width() {
        return width;
    }

    /** Returns what an error calls the wire bytes. */
    String unit() {
        return unit;
    }

    /** Reads the octet at {@code pos}, which must be below {@code end}; does not move the reader index. */
    abstract Either<ParseError, Integer> octet(PacqBuf buf, int pos, int end);

    /** Reads {@code [start, end)}, a whole number of octets; does not move the reader index. */
    abstract Either<ParseError, byte[]> octets(PacqBuf buf, int start, int end);

    /** Returns the wire bytes of {@code octets}. */
    abstract byte[] wire(byte[] octets);

    /** Returns {@code octets} in upper-case hex without separators. */
    static String text(byte[] octets) {
        return UPPER_CASE.formatHex(octets);
    }
}
