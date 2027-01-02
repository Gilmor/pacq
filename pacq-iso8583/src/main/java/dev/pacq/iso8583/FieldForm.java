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
import dev.pacq.core.FieldKey;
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

/**
 * How one field of a {@link FieldTable} is written in the message: {@link TextField}, {@link BcdField},
 * {@link BinaryField} or {@link NestedField}.
 *
 * <h2>Thread Safety</h2>
 * <p>Implementations are immutable — safe for concurrent use.</p>
 *
 * @param <T> the type of the value.
 */
public abstract sealed class FieldForm<T> permits TextField, BcdField, BinaryField, NestedField {

    private final Class<?> valueType;

    FieldForm(Class<?> valueType) {
        this.valueType = valueType;
    }

    /**
     * Declares the field in the spec of one received message.
     *
     * @param spec     the spec under assembly.
     * @param row      the row of the field.
     * @param message  the message.
     * @param offset   the absolute offset where the field starts.
     * @param settings what the table sets for all its fields.
     * @return the absolute offset behind the field, or {@link BitmapWalker#STOP} when its end cannot be told.
     */
    abstract <S> int declare(PacqSpec.Builder<S> spec, FieldTable.Row<T> row, PacqBuf message, int offset,
                             FieldTable.Settings settings);

    /**
     * Returns the bytes of the whole field, its length prefix included.
     *
     * @param value    the value.
     * @param settings what the table sets for all its fields.
     */
    abstract Outcome<byte[]> write(T value, FieldTable.Settings settings);

    /**
     * Returns the bytes of the whole field for a value of any type, because a caller can put a value into a
     * message under a key of another type than the form has.
     */
    final Outcome<byte[]> writeAny(Object value, FieldTable.Settings settings) {
        if (!valueType.isInstance(value)) {
            return Outcome.failure(SerializationError.of("expected a value of type " + valueType.getSimpleName()
                    + ", got " + value.getClass().getSimpleName()));
        }
        @SuppressWarnings("unchecked")
        T typed = (T) value;
        return write(typed, settings);
    }

    /** Declares a field that one layer reads. */
    static <S, T> void declareLayer(PacqSpec.Builder<S> spec, FieldTable.Row<T> row, Layer<PacqBuf, T> layer) {
        FieldKey<S, T> key = FieldKey.of(row.number());
        spec.withField(key, named(layer, row.label())).name(row.name()).censor(row.sensitivity());
    }

    /** Returns {@code layer} that names the field in its parse errors. */
    static <T> Layer<PacqBuf, T> named(Layer<PacqBuf, T> layer, String label) {
        return new NamedLayer<>(layer, label);
    }

    /** Returns {@code error} with the field named. */
    static ParseError named(ParseError error, String label) {
        return ParseError.of(error.byteOffset(), error.expected() + " in " + label, error.observed());
    }

    /** Returns what {@code layer} writes for {@code value}. */
    static <T> Outcome<byte[]> encode(Layer<PacqBuf, T> layer, T value) {
        return layer.serialize(value, SerCtx.INSTANCE).map(encoded -> encoded.readBytes(encoded.readableBytes()));
    }

    /**
     * Names the field in the parse errors of its layer; everything else is up to the layer.
     *
     * <h2>Thread Safety</h2>
     * <p>Immutable — safe for concurrent use.</p>
     */
    private record NamedLayer<T>(Layer<PacqBuf, T> layer, String label) implements PrefixedLayer<T> {

        @Override
        public Outcome<T> parse(PacqBuf input, ParseCtx ctx) {
            Outcome<T> result = layer.parse(input, ctx);
            return result.isFailure() && result.causeOption().get() instanceof ParseError error
                    ? Outcome.failure(named(error, label))
                    : result;
        }

        @Override
        public Outcome<PacqBuf> serialize(T value, SerCtx ctx) {
            return layer.serialize(value, ctx);
        }

        @Override
        public List<PrefixPart> prefixes(PacqBuf field) {
            return layer instanceof PrefixedLayer<T> prefixed ? prefixed.prefixes(field) : List.empty();
        }
    }
}
