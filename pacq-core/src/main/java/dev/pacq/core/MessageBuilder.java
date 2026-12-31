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

import io.vavr.Lazy;
import org.jspecify.annotations.NullMarked;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * A mutable, fluent, spec-scoped builder for {@link Message}{@code <S>} instances.
 *
 * <p>Instances are created via the static factory {@link #forSpec(Object)}; no public
 * constructor is provided. Each builder is single-use: calling {@link #build()} a second
 * time, or calling {@link #withField} after {@link #build()}, throws
 * {@link IllegalStateException}.
 *
 * <p><strong>Fluent-mutating vs immutable-wither distinction.</strong>
 * {@link #withField} on this builder mutates the builder in place and returns {@code this} —
 * it is a <em>fluent mutator</em>. In contrast, {@link Message#with(FieldKey, Object)} on the
 * produced {@link Message} returns a <em>new</em> {@code Message} and leaves the original
 * unchanged — it is an <em>immutable wither</em>. These are two distinct patterns.
 *
 * <p><strong>Create or change.</strong> {@link #withField(FieldKey, Object)} adds the field, or
 * overwrites its value when the builder already holds one with the same {@link FieldId}: the last
 * write wins, as in {@link Message#with}. It does not matter whether the key is the same
 * {@link FieldKey} instance or another one with that id. Two keys with one id are an error where a
 * format is declared, see {@link PacqSpec.Builder#withField}, not where a message is filled.
 *
 * <p><strong>Builder misuse.</strong> Builder-time misuse
 * (double {@link #build()}, {@link #withField} after build) is a <em>programmer error</em> and surfaces as an unchecked
 * {@link IllegalStateException}. It does NOT produce an {@code Outcome.failure}.
 *
 * <h2>Thread Safety</h2>
 * <p>This builder is <strong>not</strong> thread-safe. It is designed for single-threaded
 * setup use: configure all fields on one thread, call {@link #build()}, and then share the
 * produced (immutable, thread-safe) {@link Message} across threads.</p>
 *
 * @param <S> the specification type that scopes field registration and access (phantom —
 *            not reified at runtime).
 */
@NullMarked
public final class MessageBuilder<S> {

    private final Map<FieldId, Lazy<Object>> fields;
    private boolean built;

    private MessageBuilder() {
        this.fields = new LinkedHashMap<>();
        this.built = false;
    }

    // -----------------------------------------------------------------------
    // Static factory
    // -----------------------------------------------------------------------

    /**
     * Creates a new, empty {@code MessageBuilder} scoped to {@code spec}.
     *
     * @param <S>  the specification type.
     * @param spec the specification instance; it only fixes the type {@code S} of the message. Must
     *             not be {@code null}.
     * @return a fresh, empty {@code MessageBuilder<S>}.
     * @throws NullPointerException if {@code spec} is {@code null}.
     */
    public static <S> MessageBuilder<S> forSpec(S spec) {
        Objects.requireNonNull(spec, "spec");
        return new MessageBuilder<>();
    }

    // -----------------------------------------------------------------------
    // Fluent mutator
    // -----------------------------------------------------------------------

    /**
     * Sets the field identified by {@code key} to {@code value}, returning {@code this} for
     * chaining.
     *
     * <p>A field the builder does not hold yet is added. One with the same {@link FieldId} is
     * overwritten and keeps its place, also when {@code key} is another {@link FieldKey} instance:
     * the last write wins. The value type is not compared: a key of another type under the same id
     * replaces the value, and serializing it is an error or a {@link ClassCastException}, see
     * {@link PacqSpec#serialize(Message)}.
     *
     * <p>To add a repeat of a field, pass {@link FieldKey#occurrence(int)} of its key. The message
     * keeps the fields in the order in which they were added.
     *
     * @param <T>   the value type projected by {@code key}.
     * @param key   the field key; must not be {@code null}.
     * @param value the field value; must not be {@code null} (see class-level null-value
     *              policy on {@link Message}).
     * @return {@code this} builder for chaining.
     * @throws NullPointerException  if {@code key} or {@code value} is {@code null}.
     * @throws IllegalStateException if this builder has already been consumed by a prior call
     *                               to {@link #build()}.
     */
    public <T> MessageBuilder<S> withField(FieldKey<? super S, T> key, T value) {
        if (built) {
            throw new IllegalStateException("builder already consumed — withField called after build()");
        }
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(value, "value");
        fields.put(key.id(), Lazy.of(() -> value));
        return this;
    }

    // -----------------------------------------------------------------------
    // Terminal
    // -----------------------------------------------------------------------

    /**
     * Builds and returns an immutable {@link Message}{@code <S>} snapshot of the accumulated
     * fields.
     *
     * <p>After this method returns, the builder is <em>spent</em>: calling {@link #build()}
     * again or calling {@link #withField} on this builder throws {@link IllegalStateException}.
     *
     * @return a new immutable {@link Message}{@code <S>}.
     * @throws IllegalStateException if this builder has already been consumed by a prior call
     *                               to {@link #build()} (double-build).
     */
    public Message<S> build() {
        if (built) {
            throw new IllegalStateException("builder already consumed — build() called twice");
        }
        built = true;
        return new Message<>(fields);
    }
}
