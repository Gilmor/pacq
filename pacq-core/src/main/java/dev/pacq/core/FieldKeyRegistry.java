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

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/**
 * A per-spec instance registry that tracks which {@link FieldId} values have been claimed
 * within each specification scope.
 *
 * <p>The registry implements per-spec {@code Map} semantics
 * — the same {@link FieldId} may appear under two <em>different</em>
 * spec objects without conflict; a collision is detected only when the same {@code FieldId}
 * is registered by a <em>different</em> {@link FieldKey} instance under the <em>same</em>
 * spec object.
 *
 * <p>{@link PacqSpec.Builder} uses it where a format is declared. {@link MessageBuilder} does not: a
 * message is filled, not declared, so there a second key with the same id overwrites the value.
 *
 * <p>A per-spec, instance-based registry avoids non-thread-safe global mutable state
 * and makes tests fully isolated.
 *
 * <p>Instances are created via {@link #create()}.
 *
 * <h2>Collision policy</h2>
 * <p>A field-ID collision is a <em>spec-definition error</em> (programmer error) and is
 * reported by throwing {@link IllegalStateException} immediately. The exception message
 * includes both the conflicting {@link FieldId#asText()} representation and the spec's
 * {@link Object#toString()} value.
 *
 * <p>Re-registering the <em>exact same</em> {@link FieldKey} instance under the same spec is
 * idempotent (no error). Re-registering a <em>different</em> {@link FieldKey} instance that
 * carries the same {@link FieldId} under the same spec is a collision and throws.
 *
 * <h2>Spec-key contract</h2>
 * <p>The registry scopes field registrations by the spec object's identity as determined by
 * {@link Object#equals(Object)} and {@link Object#hashCode()}. Therefore, spec objects
 * <strong>must be immutable with stable {@code equals}/{@code hashCode}</strong> — singletons
 * or {@code enum} constants are the safest choice. A mutable spec whose {@code hashCode}
 * changes after registration will make its sub-registry permanently unfindable. Two
 * {@code equals}-equivalent spec objects share a single scope.
 *
 * <h2>Thread Safety</h2>
 * <p>Instances are <strong>not</strong> thread-safe. Do not register keys from multiple
 * threads concurrently without external synchronization. Registration is expected to occur
 * at spec-setup time (single-threaded). Concurrent reads are safe only if the
 * fully-registered registry is <em>safely published</em> — for example, via a {@code final}
 * field, a {@code volatile} write, or another happens-before edge that satisfies the Java
 * Memory Model. Without safe publication, a reader thread may observe a partially-constructed
 * state even after all registrations have finished on the writing thread.</p>
 */
@NullMarked
public final class FieldKeyRegistry {

    /**
     * Outer key: spec object (erased to {@code Object} because {@code S} is a type parameter
     * and is erased at runtime).
     * Inner key: {@link FieldId} registered under that spec.
     * Value:     the {@link FieldKey} that claimed that id, kept for idempotence / collision
     *            detection (same instance → idempotent; another instance → throw).
     */
    private final Map<Object, Map<FieldId, FieldKey<?, ?>>> bySpec;

    private FieldKeyRegistry() {
        this.bySpec = new HashMap<>();
    }

    /**
     * Creates a new, empty {@code FieldKeyRegistry}.
     *
     * @return a fresh registry instance.
     */
    public static FieldKeyRegistry create() {
        return new FieldKeyRegistry();
    }

    // -----------------------------------------------------------------------
    // Registration
    // -----------------------------------------------------------------------

    /**
     * Records {@code key} under {@code spec} in this registry.
     *
     * <ul>
     *   <li>If no key has yet been registered with {@code key.id()} under {@code spec},
     *       the registration succeeds.</li>
     *   <li>If the <em>exact same</em> {@link FieldKey} instance (by reference, {@code ==})
     *       is already registered under {@code spec}, the call is a no-op (idempotent).</li>
     *   <li>If a <em>different</em> {@link FieldKey} instance claims the same {@link FieldId}
     *       under {@code spec}, {@link IllegalStateException} is thrown —
     *       this is a spec-definition error.</li>
     * </ul>
     *
     * <p>The same {@link FieldId} registered under two <em>different</em> spec objects is
     * NOT a collision.
     *
     * <p>The idempotency check is identity-based ({@code prior == key}) rather than
     * equality-based. Since {@link FieldKey#equals} is id-only (both {@code S} and {@code T}
     * are phantom and erased), two distinct {@code FieldKey} instances wrapping the same
     * {@code FieldId} are {@code equals}-equivalent — yet registering them both under the
     * same spec would represent a genuine duplicate claim and is therefore treated as a
     * collision.
     *
     * @param <S>  the specification type.
     * @param spec the specification scope; must not be {@code null}.
     * @param key  the field key to register; must not be {@code null}.
     * @throws NullPointerException  if {@code spec} or {@code key} is {@code null}.
     * @throws IllegalStateException if a different {@link FieldKey} instance already holds
     *                               {@code key.id()} under {@code spec}.
     * @apiNote Throws immediately on collision — spec-definition errors are
     *          programmer errors, not runtime data errors.
     */
    public <S> void register(S spec, FieldKey<? super S, ?> key) {
        Objects.requireNonNull(spec, "spec");
        Objects.requireNonNull(key, "key");

        FieldId id = key.id();
        Map<FieldId, FieldKey<?, ?>> specMap = bySpec.computeIfAbsent(spec, k -> new HashMap<>());

        FieldKey<?, ?> prior = specMap.get(id);
        if (prior == null) {
            specMap.put(id, key);
        } else if (prior != key) {
            // Identity check: same instance → idempotent; different instance with same FieldId → collision.
            // Equality-based check (!prior.equals(key)) would be dead code here because FieldKey.equals
            // is id-only — two distinct instances wrapping the same FieldId are always equals-equivalent,
            // making the equals-branch unreachable. The identity check correctly distinguishes
            // "same constant re-registered" (idempotent) from "distinct key, same id" (collision).
            throw new IllegalStateException(
                    "FieldKey collision in spec " + spec
                            + ": id " + id.asText() + " already registered");
        }
        // else: prior == key → idempotent no-op
    }

    // -----------------------------------------------------------------------
    // Query
    // -----------------------------------------------------------------------

    /**
     * Returns {@code true} if a key with the given {@code id} is registered under {@code spec}.
     *
     * @param spec the specification scope; must not be {@code null}.
     * @param id   the field identifier to query; must not be {@code null}.
     * @return {@code true} if {@code id} is registered under {@code spec}.
     * @throws NullPointerException if {@code spec} or {@code id} is {@code null}.
     */
    public boolean isRegistered(Object spec, FieldId id) {
        Objects.requireNonNull(spec, "spec");
        Objects.requireNonNull(id, "id");

        Map<FieldId, FieldKey<?, ?>> specMap = bySpec.getOrDefault(spec, Collections.emptyMap());
        return specMap.containsKey(id);
    }
}
