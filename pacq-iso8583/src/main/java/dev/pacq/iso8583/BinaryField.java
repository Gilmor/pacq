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
import io.vavr.control.Option;

import java.nio.charset.Charset;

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

    private final Layer<PacqBuf, byte[]> layer;

    private BinaryField(int prefixDigits, int length, Layer<PacqBuf, byte[]> layer) {
        super(byte[].class);
        this.prefixDigits = prefixDigits;
        this.length = length;
        this.layer = layer;
    }

    /**
     * Returns a field of a fixed number of bytes.
     *
     * @param length the number of bytes; must be &ge; 0.
     * @return the form.
     * @throws IllegalArgumentException if {@code length} is negative.
     */
    public static BinaryField fixed(int length) {
        return new BinaryField(0, length, Layers.fixedBytes(length));
    }

    /**
     * Returns a field of raw bytes behind their length in ASCII decimal digits.
     *
     * @param prefixDigits the number of prefix digits; must be in {@code [1, 9]}.
     * @param maxLength    the largest length in bytes; must not be negative or exceed what the prefix can
     *                     encode.
     * @return the form.
     * @throws IllegalArgumentException if an argument is out of its range.
     */
    public static BinaryField variable(int prefixDigits, int maxLength) {
        return new BinaryField(prefixDigits, maxLength,
                new LlvarBinaryCodec.VarLenBinaryLayer(prefixDigits, maxLength));
    }

    @Override
    <S> int declare(PacqSpec.Builder<S> spec, FieldTable.Row<byte[]> row, PacqBuf message, int offset,
                    Option<Charset> tableCharset) {
        declareLayer(spec, row, layer);
        return BitmapWalker.offsetBehind(message, offset, prefixDigits, length);
    }

    @Override
    Outcome<byte[]> write(byte[] value, Option<Charset> tableCharset) {
        return encode(layer, value);
    }
}
