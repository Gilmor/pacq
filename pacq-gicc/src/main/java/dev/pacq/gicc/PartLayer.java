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
package dev.pacq.gicc;

import cz.gil.outcome.Cause;
import cz.gil.outcome.Outcome;
import dev.pacq.core.PacqBuf;
import dev.pacq.core.layer.Layer;
import dev.pacq.core.layer.ParseCtx;
import dev.pacq.core.layer.SerCtx;
import dev.pacq.core.outcome.PacqError;
import dev.pacq.core.outcome.SerializationError;
import io.vavr.collection.List;
import io.vavr.control.Option;

import java.util.Objects;

/**
 * The layer of one part of a nested content. It adds to another layer what a message of a caller needs: an error of
 * writing names the part, and a value of another type, put there under another key of the same number, is an error
 * and not a {@link ClassCastException}.
 *
 * <h2>Thread Safety</h2>
 * <p>Immutable — safe for concurrent use.</p>
 *
 * @param label what an error calls the part.
 * @param type  the type of the value.
 * @param layer reads and writes the value.
 * @param <T>   the type of the value.
 */
record PartLayer<T>(String label, Class<T> type, Layer<PacqBuf, T> layer) implements Layer<PacqBuf, T> {

    @Override
    public Outcome<T> parse(PacqBuf input, ParseCtx ctx) {
        return layer.parse(input, ctx);
    }

    @Override
    public Outcome<PacqBuf> serialize(T value, SerCtx ctx) {
        // Widened: the type of a key in a message is not checked at run time.
        Object actual = Objects.requireNonNull(value, "value");
        if (!type.isInstance(actual)) {
            return Outcome.failure(SerializationError.of("serialize: " + label + ": expected a value of type "
                    + type.getSimpleName() + ", got " + actual.getClass().getSimpleName()));
        }
        Outcome<PacqBuf> written = layer.serialize(value, ctx);
        if (written.isSuccess()) {
            return written;
        }
        Cause cause = written.causeOption().get();
        return Outcome.failure(new SerializationError("serialize: " + label + ": " + cause.message(),
                cause instanceof PacqError error ? List.of(error) : List.empty()));
    }

    @Override
    public Option<String> displayText(T value) {
        return layer.displayText(value);
    }
}
