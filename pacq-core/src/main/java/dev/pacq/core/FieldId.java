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
 * A sealed discriminator that identifies a field within a payment-protocol message.
 *
 * <p>Exactly two variants exist:
 * <ul>
 *   <li>{@link NumericFieldId} — for ISO 8583 field numbers such as F002 or F048.</li>
 *   <li>{@link StringFieldId} — for TLV tag strings such as {@code "05"} or {@code "9F26"}.</li>
 * </ul>
 *
 * <p>Use the static factory methods {@link #numeric(int)} and {@link #string(String)} to
 * construct instances. Exhaustive dispatch over the two variants is enforced via
 * {@link #accept(FieldIdVisitor)} — adding a third variant forces a new visitor method, causing
 * all existing {@link FieldIdVisitor} implementations to fail compilation.
 *
 * <p>A field that repeats in one message has one id per occurrence: the ids share the number or tag
 * and differ in {@link #occurrence()}, which is part of {@code equals}.
 *
 * <h2>Thread Safety</h2>
 * <p>This class is immutable and safe for concurrent use.</p>
 */
@NullMarked
public sealed interface FieldId permits NumericFieldId, StringFieldId {

    /**
     * Accepts a {@link FieldIdVisitor}, dispatching to the visit method that matches this
     * identifier's concrete type.
     *
     * @param <R>     the return type of the visitor.
     * @param visitor the visitor; must not be {@code null}.
     * @return the result returned by the matching visit method.
     */
    <R> R accept(FieldIdVisitor<R> visitor);

    /**
     * Returns a stable textual representation of this field identifier.
     *
     * <p>For {@link NumericFieldId} this is the decimal string of the field number.
     * For {@link StringFieldId} this is the tag string itself.
     * The occurrence is not part of the text.
     *
     * @return a non-null textual form of this identifier.
     */
    String asText();

    /**
     * Returns which occurrence of the field in its message this id names.
     *
     * @return the occurrence, counted from 1; 1 for a field that does not repeat.
     */
    int occurrence();

    /**
     * Returns the id of another occurrence of the same field.
     *
     * @param occurrence the occurrence, counted from 1.
     * @return the id with the given occurrence.
     * @throws IllegalArgumentException if {@code occurrence} is below 1.
     */
    FieldId withOccurrence(int occurrence);

    /**
     * Creates a {@link NumericFieldId} for the given ISO 8583 field number.
     *
     * @param number the field number (e.g. {@code 2} for F002); must be &ge; 0.
     * @return a new {@link NumericFieldId}.
     * @throws IllegalArgumentException if {@code number} is negative.
     */
    static NumericFieldId numeric(int number) {
        if (number < 0) {
            throw new IllegalArgumentException("number must be >= 0, got: " + number);
        }
        return new NumericFieldId(number);
    }

    /**
     * Creates a {@link StringFieldId} for the given TLV tag string.
     *
     * @param tag the tag string, e.g. {@code "05"} or {@code "9F26"}; must not be {@code null}
     *            or empty.
     * @return a new {@link StringFieldId}.
     * @throws NullPointerException     if {@code tag} is {@code null}.
     * @throws IllegalArgumentException if {@code tag} is empty.
     */
    static StringFieldId string(String tag) {
        Objects.requireNonNull(tag, "tag");
        if (tag.isEmpty()) {
            throw new IllegalArgumentException("tag must not be empty");
        }
        return new StringFieldId(tag);
    }
}
