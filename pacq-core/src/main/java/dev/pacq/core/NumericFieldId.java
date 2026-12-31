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
 * A {@link FieldId} backed by an integer field number, used for ISO 8583 fields such as
 * F002 ({@code number=2}) or F048 ({@code number=48}).
 *
 * <p>Instances are created via {@link FieldId#numeric(int)}.
 *
 * <h2>Thread Safety</h2>
 * <p>This class is immutable and safe for concurrent use.</p>
 *
 * @param number     the ISO 8583 field number; must be &ge; 0.
 * @param occurrence which occurrence of the field in its message, counted from 1.
 */
@NullMarked
public record NumericFieldId(int number, int occurrence) implements FieldId {

    /**
     * Compact constructor — validates that {@code number} is non-negative.
     *
     * @param number     the ISO 8583 field number; must be &ge; 0.
     * @param occurrence the occurrence; must be &ge; 1.
     * @throws IllegalArgumentException if {@code number} is negative or
     *                                  {@code occurrence} is below 1.
     */
    public NumericFieldId {
        if (number < 0) {
            throw new IllegalArgumentException("number must be >= 0, got: " + number);
        }
        if (occurrence < 1) {
            throw new IllegalArgumentException("occurrence must be >= 1, got: " + occurrence);
        }
    }

    /**
     * Creates the id of the first occurrence.
     *
     * @param number the ISO 8583 field number; must be &ge; 0.
     */
    public NumericFieldId(int number) {
        this(number, 1);
    }

    @Override
    public NumericFieldId withOccurrence(int newOccurrence) {
        return newOccurrence == occurrence ? this : new NumericFieldId(number, newOccurrence);
    }

    @Override
    public <R> R accept(FieldIdVisitor<R> visitor) {
        return visitor.visitNumeric(this);
    }

    /**
     * Returns the decimal string representation of the field number.
     *
     * @return the decimal string of {@link #number()}.
     */
    @Override
    public String asText() {
        return Integer.toString(number);
    }
}
