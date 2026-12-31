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
package dev.pacq.core.outcome;

import io.vavr.collection.List;

import java.io.Serial;
import java.util.Objects;

/**
 * A build or write failure during serialization.
 *
 * <p>Returned by serialization call sites when a message tree cannot be encoded according
 * to the active spec. {@code SerializationError} is ALWAYS returned as data via
 * {@code Outcome.failure(serializationError)} — it is never thrown.
 *
 * <p>Use the ergonomic factory {@link #of(String)} for the common leaf-error case
 * (empty causes), or the canonical constructor when child errors are needed.
 *
 * <h2>Thread Safety</h2>
 * <p>This class is immutable and safe for concurrent use.</p>
 *
 * @param message a human-readable description of the serialization failure; must not be {@code null}.
 * @param causes  child errors, such as the error of a nested format that could not be written; empty
 *                for leaf errors; must not be {@code null}.
 */
public record SerializationError(
        String message,
        List<PacqError> causes
) implements PacqError {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Compact constructor — validates non-null message and causes.
     *
     * @param message the error message; must not be {@code null}.
     * @param causes  the child error chain; must not be {@code null}.
     * @throws NullPointerException if {@code message} or {@code causes} is {@code null},
     *                              or any element of {@code causes} is {@code null}.
     */
    public SerializationError {
        Objects.requireNonNull(message, "message");
        Objects.requireNonNull(causes, "causes");
        causes.forEach(c -> Objects.requireNonNull(c, "causes element"));
    }

    @Override
    public <R> R accept(PacqErrorVisitor<R> visitor) {
        return visitor.visitSerialization(this);
    }

    /**
     * Creates a leaf {@link SerializationError} with empty causes.
     *
     * @param message the error message; must not be {@code null}.
     * @return a new leaf {@link SerializationError}.
     * @throws NullPointerException if {@code message} is {@code null}.
     */
    public static SerializationError of(String message) {
        return new SerializationError(message, List.empty());
    }
}
