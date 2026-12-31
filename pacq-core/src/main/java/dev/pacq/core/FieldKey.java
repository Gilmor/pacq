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

import java.util.Objects;

/**
 * A phantom-typed key that identifies a field within a payment-protocol message,
 * binding the field to both its owning specification type {@code S} and the projected
 * value type {@code T} at compile time.
 *
 * <p>Neither {@code S} nor {@code T} is reified anywhere in this class: there is no
 * {@code Class<S>}, no {@code Class<T>}, no {@code TypeToken}, and no
 * {@code java.lang.reflect.Type} field, parameter, or return value in the public API or
 * private state. The phantom guarantee is mechanically
 * checked by a test.
 *
 * <p>Instances are created exclusively via the static factory methods
 * {@link #of(FieldId)}, {@link #of(int)}, and {@link #of(String)}.
 * No public constructor is provided.
 *
 * <h2>Thread Safety</h2>
 * <p>This class is immutable and safe for concurrent use.</p>
 *
 * @param <S> the specification type this key belongs to (phantom — not reified at runtime).
 * @param <T> the value type this key projects to (phantom — not reified at runtime;
 *            used only by typed signatures such as {@link Message#get} and
 *            {@link MessageBuilder#withField}).
 */
@NullMarked
public final class FieldKey<S, T> {

    private final FieldId id;

    private FieldKey(FieldId id) {
        this.id = id;
    }

    // -----------------------------------------------------------------------
    // Static factories
    // -----------------------------------------------------------------------

    /**
     * Creates a {@code FieldKey} wrapping the given {@link FieldId}.
     *
     * <p>Both type parameters {@code S} and {@code T} are inferred from the assignment
     * context — do not pass type tokens.
     *
     * @param <S> the specification type (phantom).
     * @param <T> the value type (phantom).
     * @param id  the field identifier; must not be {@code null}.
     * @return a new {@code FieldKey} wrapping {@code id}.
     * @throws NullPointerException if {@code id} is {@code null}.
     */
    public static <S, T> FieldKey<S, T> of(FieldId id) {
        Objects.requireNonNull(id, "id");
        return new FieldKey<>(id);
    }

    /**
     * Creates a {@code FieldKey} for an ISO 8583 numeric field number.
     *
     * <p>Delegates to {@link FieldId#numeric(int)} — the same validation applies:
     * {@code number} must be &ge; 0.
     *
     * @param <S>    the specification type (phantom).
     * @param <T>    the value type (phantom).
     * @param number the ISO 8583 field number; must be &ge; 0.
     * @return a new {@code FieldKey} wrapping a {@link NumericFieldId}.
     * @throws IllegalArgumentException if {@code number} is negative.
     */
    public static <S, T> FieldKey<S, T> of(int number) {
        return of(FieldId.numeric(number));
    }

    /**
     * Creates a {@code FieldKey} for a TLV tag string.
     *
     * <p>Delegates to {@link FieldId#string(String)} — the same validation applies:
     * {@code tag} must not be {@code null} or empty.
     *
     * @param <S> the specification type (phantom).
     * @param <T> the value type (phantom).
     * @param tag the tag string; must not be {@code null} or empty.
     * @return a new {@code FieldKey} wrapping a {@link StringFieldId}.
     * @throws NullPointerException     if {@code tag} is {@code null}.
     * @throws IllegalArgumentException if {@code tag} is empty.
     */
    public static <S, T> FieldKey<S, T> of(String tag) {
        return of(FieldId.string(tag));
    }

    // -----------------------------------------------------------------------
    // Accessor
    // -----------------------------------------------------------------------

    /**
     * Returns the {@link FieldId} that identifies this field.
     *
     * @return the field identifier; never {@code null}.
     */
    public FieldId id() {
        return id;
    }

    /**
     * Returns the key of the given occurrence of this field, for a field that repeats in one
     * message.
     *
     * @param occurrence the occurrence, counted from 1.
     * @return the key with the same types; this key itself when it already names that occurrence.
     * @throws IllegalArgumentException if {@code occurrence} is below 1.
     */
    public FieldKey<S, T> occurrence(int occurrence) {
        return occurrence == id.occurrence() ? this : new FieldKey<>(id.withOccurrence(occurrence));
    }

    // -----------------------------------------------------------------------
    // Value semantics
    // -----------------------------------------------------------------------

    /**
     * Returns {@code true} if {@code obj} is a {@code FieldKey} with an equal {@link FieldId}.
     *
     * <p>The phantom type parameters {@code S} and {@code T} are erased at runtime and do not
     * participate in equality: two keys with the same {@code FieldId} but different declared
     * phantom types are considered equal.
     *
     * @param obj the object to compare.
     * @return {@code true} if {@code obj} is a {@code FieldKey} with an id equal to this key's id.
     */
    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof FieldKey<?, ?> other)) {
            return false;
        }
        return id.equals(other.id);
    }

    /**
     * Returns a hash code based solely on the wrapped {@link FieldId}.
     *
     * @return the hash code.
     */
    @Override
    public int hashCode() {
        return Objects.hash(id);
    }

    /**
     * Returns a stable, non-sensitive string representation of this key.
     *
     * <p>Field identifiers are never sensitive; only field <em>values</em> are.
     *
     * @return a string of the form {@code FieldKey[id=<asText>]}, with {@code occurrence=<n>} added
     *         for a repeat.
     */
    @Override
    public String toString() {
        String occurrence = id.occurrence() == 1 ? "" : ", occurrence=" + id.occurrence();
        return "FieldKey[id=" + id.asText() + occurrence + "]";
    }
}
