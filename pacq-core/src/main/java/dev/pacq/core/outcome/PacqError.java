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

import cz.gil.outcome.Cause;
import io.vavr.collection.List;

/**
 * Sealed error type for all PACQ parse and serialization failures.
 *
 * <p>The two permitted variants are:
 * <ol>
 *   <li>{@link ParseError} — a parse failure carrying the byte offset, expected token, and
 *       observed bytes.</li>
 *   <li>{@link SerializationError} — a build or write failure.</li>
 * </ol>
 *
 * <p>A misuse of the API, such as a wrong declaration of a spec, is not a {@code PacqError}: it throws an
 * unchecked exception where it happens.
 *
 * <p>{@code PacqError} extends {@link Cause} so that any {@code PacqError} value can be placed
 * on the failure side of {@code cz.gil.outcome.Outcome<T>} via
 * {@code Outcome.failure(pacqError)}. Because {@code Outcome<T>}'s failure channel is the
 * fixed {@code Cause} type (it has a single type parameter), extending
 * {@code Cause} is the integration mechanism.
 *
 * <p>{@code PacqSpec.serialize} and the layers return {@code Outcome<T>} and put a
 * {@code PacqError} on the failure side via {@code Outcome.failure(error)}; {@code PacqSpec.parse}
 * returns a {@code ParseResult} that carries a {@link ParseError} — malformed
 * input never throws.
 *
 * <p>Error composition across nested formats uses the {@link #causes()} chain:
 * an immutable Vavr {@link io.vavr.collection.List}{@code <PacqError>} that is empty for
 * leaf errors and carries the child error when the error of a parent format wraps a nested one.
 *
 * <h2>Thread Safety</h2>
 * <p>This class is immutable and safe for concurrent use.</p>
 */
public sealed interface PacqError extends Cause permits ParseError, SerializationError {

    /**
     * Accepts a {@link PacqErrorVisitor}, dispatching to the visit method that matches this
     * error's concrete type.
     *
     * <p>This is the primary exhaustiveness mechanism for the sealed hierarchy under the
     * Java 17 baseline. Every concrete error type must implement this method by calling
     * {@code visitor.visitXxx(this)}.
     *
     * @param <R>     the return type of the visitor.
     * @param visitor the visitor; must not be {@code null}.
     * @return the result returned by the matching visit method.
     */
    <R> R accept(PacqErrorVisitor<R> visitor);

    /**
     * Returns the chain of nested errors that caused this error.
     *
     * <p>Leaf errors (no nested-format composition) return an empty list. When a
     * parent format wraps a nested format's error, in parsing or in serialization, the child error is
     * attached here so the full error tree is preserved in a typed form.
     *
     * <p>{@code Throwable.cause} is NOT used for data-flow composition; this Vavr
     * {@link io.vavr.collection.List} is the source of truth for PACQ's typed error chain.
     * The list is immutable — {@code io.vavr.collection.List} is a persistent data structure.
     *
     * <p>Note: the Outcome library's {@code Cause.all(...)} factory throws
     * {@link IllegalArgumentException} when called with an empty iterable; callers composing
     * leaf errors that have no child causes must guard against passing an empty collection to
     * that API. The PACQ chain ({@link #causes()}) itself is always non-null and may be empty.
     *
     * @return an immutable Vavr {@link List}{@code <PacqError>}; empty for leaf errors.
     */
    List<PacqError> causes();
}
