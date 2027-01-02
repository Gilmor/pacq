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

import cz.gil.outcome.Outcome;
import dev.pacq.core.PacqBuf;
import dev.pacq.core.layer.Layer;
import dev.pacq.core.layer.Layers;
import dev.pacq.core.layer.ParseCtx;
import dev.pacq.core.layer.SerCtx;
import io.vavr.control.Option;

import java.nio.charset.Charset;
import java.util.function.IntFunction;
import java.util.function.ToIntFunction;

/**
 * The type of the value of a primitive tag and how it is read from the octets of the tag and written back.
 *
 * <h2>Thread Safety</h2>
 * <p>Immutable — safe for concurrent use.</p>
 *
 * @param <T> the type of the value.
 */
public final class ValueForm<T> {

    private static final ValueForm<byte[]> BYTES =
            new ValueForm<>(byte[].class, "a byte array", octets -> octets.length, Layers::fixedBytes);

    private final Class<T> type;
    private final String description;
    private final ToIntFunction<T> length;

    /** Gives the layer for a value of so many octets. */
    private final IntFunction<Layer<PacqBuf, T>> layer;

    private ValueForm(Class<T> type, String description, ToIntFunction<T> length,
                      IntFunction<Layer<PacqBuf, T>> layer) {
        this.type = type;
        this.description = description;
        this.length = length;
        this.layer = layer;
    }

    /**
     * Returns the form of a value that is the octets themselves.
     *
     * @return the form.
     */
    public static ValueForm<byte[]> bytes() {
        return BYTES;
    }

    /**
     * Returns the form of a text, one octet per character.
     *
     * @param charset the code page; without one the text is read and written as {@link Layers#text(int)} does.
     * @return the form.
     */
    public static ValueForm<String> text(Option<Charset> charset) {
        return new ValueForm<>(String.class, "a text", String::length,
                length -> charset.map(codePage -> Layers.text(length, codePage)).getOrElse(() -> Layers.text(length)));
    }

    /** Returns whether {@code value} has the type of this form. */
    boolean accepts(Object value) {
        return type.isInstance(value);
    }

    /** Returns what an error calls the type. */
    String description() {
        return description;
    }

    /** Returns the value of {@code octets}. Each form reads any octets. */
    Outcome<T> valueOf(byte[] octets) {
        return layer.apply(octets.length).parse(PacqBuf.wrap(octets), ParseCtx.at(0));
    }

    /** Returns the octets of {@code value}, or an error that does not hold it. */
    Outcome<byte[]> octetsOf(T value) {
        Outcome<PacqBuf> written = layer.apply(length.applyAsInt(value)).serialize(value, SerCtx.INSTANCE);
        return written.map(octets -> octets.getBytes(0, octets.readableBytes()));
    }
}
