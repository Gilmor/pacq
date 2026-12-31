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

import java.util.Objects;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;

/**
 * Pure bit-math ISO 8583 bitmap engine: decodes a fixed 8-byte block into the set of
 * present field numbers it declares, and encodes a set of present field numbers back into an
 * 8-byte block — MSB-first bit numbering, one bit per field.
 *
 * <p>Bit <em>N</em> of a block is bit {@code (N-1) % 8}, counted from 0 at the most-significant bit, of
 * byte {@code (N-1) / 8}. Bit 1 — the most-significant bit of the first byte of the
 * primary block — is the secondary-bitmap indicator ({@link #hasSecondaryIndicator(byte[])} /
 * {@link #setSecondaryIndicator(byte[])}), never itself a data field: {@link #decode(byte[], int)}
 * still reports it as present field {@code fieldBase} when {@code fieldBase == 1} (it does not
 * special-case bit 1), so a caller decoding the primary block must explicitly discard field
 * number 1 from the result — see {@link BitmapWalker}.
 *
 * <h2>Thread Safety</h2>
 * <p>{@code Bitmap} is a static-only utility class — safe for concurrent use.</p>
 */
public final class Bitmap {

    /** The fixed byte length of the primary bitmap block. */
    public static final int PRIMARY_BYTES = 8;

    /** The fixed byte length of the secondary bitmap block (present iff bit 1 is set). */
    public static final int SECONDARY_BYTES = 8;

    private static final int BITS_PER_BLOCK = 64;

    private Bitmap() {
        // static-only utility class — no instances
    }

    /**
     * Decodes an 8-byte bitmap block into the set of field numbers whose bit is set.
     *
     * @param block     exactly 8 raw bitmap bytes (primary or secondary); must not be {@code null}.
     * @param fieldBase the field number that bit 1 of {@code block} represents ({@code 1} for the
     *                  primary block, {@code 65} for the secondary block).
     * @return an ascending {@link SortedSet} of the field numbers {@code [fieldBase, fieldBase+63]}
     *         whose bit is set; never {@code null}, possibly empty.
     * @throws NullPointerException     if {@code block} is {@code null}.
     * @throws IllegalArgumentException if {@code block.length != 8}.
     */
    public static SortedSet<Integer> decode(byte[] block, int fieldBase) {
        Objects.requireNonNull(block, "block");
        if (block.length != PRIMARY_BYTES) {
            throw new IllegalArgumentException(
                    "block must be exactly " + PRIMARY_BYTES + " bytes, got: " + block.length);
        }
        SortedSet<Integer> present = new TreeSet<>();
        for (int i = 0; i < BITS_PER_BLOCK; i++) {
            int byteIndex = i / 8;
            int bitIndexFromMsb = 7 - (i % 8);
            boolean set = ((block[byteIndex] >> bitIndexFromMsb) & 1) == 1;
            if (set) {
                present.add(fieldBase + i);
            }
        }
        return present;
    }

    /**
     * Encodes a set of present field numbers into a fresh 8-byte bitmap block.
     *
     * @param fieldNumbers the present field numbers, each in {@code [fieldBase, fieldBase+63]};
     *                      must not be {@code null}.
     * @param fieldBase     the field number that bit 1 of the result represents ({@code 1} for the
     *                      primary block, {@code 65} for the secondary block).
     * @return a fresh 8-byte block with one bit set per entry in {@code fieldNumbers}.
     * @throws NullPointerException     if {@code fieldNumbers} is {@code null}, or if any element
     *                                  of {@code fieldNumbers} is {@code null}.
     * @throws IllegalArgumentException if any field number lies outside
     *                                  {@code [fieldBase, fieldBase+63]}.
     */
    public static byte[] encode(Set<Integer> fieldNumbers, int fieldBase) {
        Objects.requireNonNull(fieldNumbers, "fieldNumbers");
        byte[] block = new byte[PRIMARY_BYTES];
        for (Integer boxedFieldNumber : fieldNumbers) {
            Objects.requireNonNull(boxedFieldNumber, "fieldNumber");
            int fieldNumber = boxedFieldNumber;
            int i = fieldNumber - fieldBase;
            if (i < 0 || i >= BITS_PER_BLOCK) {
                throw new IllegalArgumentException(
                        "fieldNumber " + fieldNumber + " out of range for base " + fieldBase
                        + " (expected [" + fieldBase + ", " + (fieldBase + BITS_PER_BLOCK - 1) + "])");
            }
            int byteIndex = i / 8;
            int bitIndexFromMsb = 7 - (i % 8);
            block[byteIndex] |= (byte) (1 << bitIndexFromMsb);
        }
        return block;
    }

    /**
     * Returns {@code true} when the primary block's bit 1 (the secondary-bitmap indicator, the
     * most-significant bit of the first byte) is set.
     *
     * @param primaryBlock exactly 8 raw primary bitmap bytes; must not be {@code null}.
     * @return {@code true} iff bit 1 is set.
     * @throws NullPointerException     if {@code primaryBlock} is {@code null}.
     * @throws IllegalArgumentException if {@code primaryBlock.length != 8}.
     */
    public static boolean hasSecondaryIndicator(byte[] primaryBlock) {
        Objects.requireNonNull(primaryBlock, "primaryBlock");
        if (primaryBlock.length != PRIMARY_BYTES) {
            throw new IllegalArgumentException(
                    "primaryBlock must be exactly " + PRIMARY_BYTES + " bytes, got: " + primaryBlock.length);
        }
        return ((primaryBlock[0] >> 7) & 1) == 1;
    }

    /**
     * Returns a copy of {@code primaryBlock} with bit 1 (the secondary-bitmap indicator) set.
     *
     * @param primaryBlock exactly 8 raw primary bitmap bytes; must not be {@code null}.
     * @return a fresh 8-byte copy with bit 1 set.
     * @throws NullPointerException     if {@code primaryBlock} is {@code null}.
     * @throws IllegalArgumentException if {@code primaryBlock.length != 8}.
     */
    public static byte[] setSecondaryIndicator(byte[] primaryBlock) {
        Objects.requireNonNull(primaryBlock, "primaryBlock");
        if (primaryBlock.length != PRIMARY_BYTES) {
            throw new IllegalArgumentException(
                    "primaryBlock must be exactly " + PRIMARY_BYTES + " bytes, got: " + primaryBlock.length);
        }
        byte[] copy = primaryBlock.clone();
        copy[0] |= (byte) 0x80;
        return copy;
    }
}
