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
/**
 * PACQ error model: sealed {@link dev.pacq.core.outcome.PacqError} hierarchy extending
 * {@code cz.gil.outcome.Cause}, and {@code Outcome<T>} as the public failure channel.
 *
 * <p>This package provides:
 * <ul>
 *   <li>{@link dev.pacq.core.outcome.PacqError} — sealed interface extending {@code Cause};
 *       the two permitted variants are {@link dev.pacq.core.outcome.ParseError} and
 *       {@link dev.pacq.core.outcome.SerializationError}.</li>
 *   <li>{@link dev.pacq.core.outcome.PacqErrorVisitor} — exhaustive visitor over the
 *       two {@code PacqError} variants (the exhaustiveness mechanism under the Java 17 baseline).</li>
 * </ul>
 *
 * <p>All parse and serialization failures are returned as typed error data: through
 * {@code Outcome<T>} (single type parameter; failure channel is the fixed {@code Cause}
 * type — realized by {@code PacqError extends Cause}) or, from {@code PacqSpec.parse}, in a
 * {@code ParseResult}. Malformed input never throws; only programmer errors throw unchecked
 * exceptions, such as a misuse of the specification builder or a {@code null} argument.
 *
 * <p>All types in this package are immutable records safe for concurrent use.
 */
@NullMarked
package dev.pacq.core.outcome;

import org.jspecify.annotations.NullMarked;
