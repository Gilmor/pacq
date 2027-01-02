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

/**
 * How a message writes the decimal digits of the length in front of a variable field, see
 * {@link FieldTable.Builder#lengthPrefixes(LengthEncoding)}.
 *
 * <h2>Thread Safety</h2>
 * <p>Immutable — safe for concurrent use.</p>
 */
public enum LengthEncoding {

    /** One byte per digit, {@code 0x30} to {@code 0x39}. */
    ASCII(0x30),

    /** One byte per digit, {@code 0xF0} to {@code 0xF9}. */
    EBCDIC(0xF0);

    /** The byte of the digit 0; the other digits follow it. */
    private final int zero;

    LengthEncoding(int zero) {
        this.zero = zero;
    }

    /** Returns the digit that {@code wire} stands for, or -1 when it is not a digit. */
    int digitOf(byte wire) {
        int digit = (wire & 0xFF) - zero;
        return digit >= 0 && digit <= 9 ? digit : -1;
    }

    /** Returns the byte of a digit from 0 to 9. */
    byte byteOf(int digit) {
        return (byte) (zero + digit);
    }
}
