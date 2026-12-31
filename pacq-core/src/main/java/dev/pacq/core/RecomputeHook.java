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
package dev.pacq.core;

import org.jspecify.annotations.NullMarked;

/**
 * A message-to-message transform applied at the start of {@link PacqSpec#serialize(Message)},
 * used to recompute derived fields (e.g. a length prefix) whose value depends on the current
 * content of another field.
 *
 * <p>A hook reads the current (possibly modified) {@link Message} and returns a message with
 * one or more derived fields recomputed — typically via {@link Message#with(FieldKey, Object)}
 * or {@link Message#withFieldTransform(FieldKey, java.util.function.Function)}. Registration is
 * via {@link PacqSpec.Builder#withRecomputation(RecomputeHook)}; all registered hooks are folded
 * over the input message, in registration order, before field encoding begins.
 *
 * <p>This is a minimal, general MECHANISM only. No concrete per-format recomputation algorithm
 * (LRC/MAC/CRC/length-prefix formula) ships with {@code pacq-core} — those belong to the format
 * modules or to the caller.
 *
 * <h2>Thread Safety</h2>
 * <p>Implementations SHOULD be pure and stateless (no shared mutable state, no side effects) so
 * that they are safe to invoke concurrently across independent {@link PacqSpec#serialize(Message)}
 * calls on the same {@link PacqSpec}. A hook must not mutate its input {@link Message} (which is
 * itself immutable) and must return a fresh, independent result.</p>
 *
 * @param <S> the specification type the hook operates over (phantom — not reified at runtime).
 */
@NullMarked
@FunctionalInterface
public interface RecomputeHook<S> {

    /**
     * Returns a message derived from {@code message} with any dependent derived field(s)
     * recomputed to reflect the message's current content.
     *
     * @param message the input message; must not be {@code null}. Never mutated.
     * @return a message with the recomputation applied; must not be {@code null}.
     */
    Message<S> recompute(Message<S> message);
}
