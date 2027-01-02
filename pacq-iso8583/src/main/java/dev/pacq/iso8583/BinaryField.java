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

/**
 * A field of raw bytes, for example a PIN block. No code page applies to it.
 *
 * <h2>Thread Safety</h2>
 * <p>Immutable — safe for concurrent use.</p>
 */
public final class BinaryField extends FieldForm<byte[]> {

    /** Digits of the length prefix, 0 for a fixed length. */
    private final int prefixDigits;

    /** The fixed or the largest length in bytes, without the prefix. */
    private final int length;

    private BinaryField(int prefixDigits, int length) {
        super(byte[].class);
        this.prefixDigits = prefixDigits;
        this.length = length;
        // Refuses a wrong argument here, not at the first message.
        layer(prefixDigits, length, FieldTable.Settings.DEFAULT);
    }

    /**
     * Returns a field of a fixed number of bytes.
     *
     * @param length the number of bytes; must be &ge; 0.
     * @return the form.
     * @throws IllegalArgumentException if {@code length} is negative.
     */
    public static BinaryField fixed(int length) {
        return new BinaryField(0, length);
    }

    /**
     * Returns a field of raw bytes behind their length in decimal digits, in ASCII unless the table says
     * otherwise, see {@link FieldTable.Builder#lengthPrefixes(LengthEncoding)}.
     *
     * @param prefixDigits the number of prefix digits; must be in {@code [1, 9]}.
     * @param maxLength    the largest length in bytes; must not be negative or exceed what the prefix can
     *                     encode.
     * @return the form.
     * @throws IllegalArgumentException if an argument is out of its range.
     */
    public static BinaryField variable(int prefixDigits, int maxLength) {
        if (prefixDigits < 1) {
            throw new IllegalArgumentException("prefixDigits must be in [1, 9], got: " + prefixDigits);
        }
        return new BinaryField(prefixDigits, maxLength);
    }

    /** Returns the layer of raw bytes behind a length of {@code prefixDigits} digits, 0 for a fixed length. */
    static Layer<PacqBuf, byte[]> layer(int prefixDigits, int length, FieldTable.Settings settings) {
        return prefixDigits == 0
                ? Layers.fixedBytes(length)
                : new LlvarBinaryCodec.VarLenBinaryLayer(new LengthPrefix(prefixDigits, length, settings.lengths()));
    }

    @Override
    <S> int declare(PacqSpec.Builder<S> spec, FieldTable.Row<byte[]> row, PacqBuf message, int offset,
                    FieldTable.Settings settings) {
        declareLayer(spec, row, layer(prefixDigits, length, settings));
        return LengthPrefix.offsetBehind(message, offset, prefixDigits, length, settings.lengths());
    }

    @Override
    Outcome<byte[]> write(byte[] value, FieldTable.Settings settings) {
        return encode(layer(prefixDigits, length, settings), value);
    }
}
