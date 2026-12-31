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

/**
 * Visitor over both {@link PacqError} variants.
 *
 * <p>Implement this interface to dispatch on the concrete type of a {@link PacqError} without
 * using {@code instanceof} chains or type-pattern {@code switch}. Adding a third error variant
 * to the sealed hierarchy forces a corresponding method here, causing all existing visitor
 * implementations to fail compilation — this is the compile-time exhaustiveness mechanism
 * replacing type-pattern {@code switch} under the Java 17 baseline (mirrors
 * {@code dev.pacq.core.field.FieldNodeVisitor}).
 *
 * <p>Call {@link PacqError#accept(PacqErrorVisitor)} to invoke the appropriate visit method.
 *
 * @param <R> the return type of all visit methods; use a meaningful result type (e.g.
 *            {@link Boolean}, a unit-enum, or a dedicated result class) even for side-effect-only
 *            visitors. Do NOT use {@link Void} — the package is {@code @NullMarked}, so a
 *            {@code Void}-typed visit method would need {@code return null}, violating the
 *            non-null return contract. Return {@link Boolean#TRUE} or a sentinel singleton if
 *            only side effects are needed.
 *
 * <h2>Thread Safety</h2>
 * <p>This class is immutable and safe for concurrent use.</p>
 */
public interface PacqErrorVisitor<R> {

    /**
     * Visits a {@link ParseError}.
     *
     * @param error the parse error; never {@code null}.
     * @return the visitor result.
     */
    R visitParse(ParseError error);

    /**
     * Visits a {@link SerializationError}.
     *
     * @param error the serialization error; never {@code null}.
     * @return the visitor result.
     */
    R visitSerialization(SerializationError error);
}
