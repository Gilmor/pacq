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
 * A {@link FieldId} backed by a string tag, used for TLV identifiers such as
 * {@code "05"} or {@code "9F26"}.
 *
 * <p>Instances are created via {@link FieldId#string(String)}.
 *
 * <h2>Thread Safety</h2>
 * <p>This class is immutable and safe for concurrent use.</p>
 *
 * @param tag        the TLV tag string; must not be {@code null} or empty.
 * @param occurrence which occurrence of the field in its message, counted from 1.
 */
@NullMarked
public record StringFieldId(String tag, int occurrence) implements FieldId {

    /**
     * Compact constructor — validates that {@code tag} is non-null and non-empty.
     *
     * @param tag        the TLV tag string; must not be {@code null} or empty.
     * @param occurrence the occurrence; must be &ge; 1.
     * @throws NullPointerException     if {@code tag} is {@code null}.
     * @throws IllegalArgumentException if {@code tag} is empty or {@code occurrence}
     *                                  is below 1.
     */
    public StringFieldId {
        Objects.requireNonNull(tag, "tag");
        if (tag.isEmpty()) {
            throw new IllegalArgumentException("tag must not be empty");
        }
        if (occurrence < 1) {
            throw new IllegalArgumentException("occurrence must be >= 1, got: " + occurrence);
        }
    }

    /**
     * Creates the id of the first occurrence.
     *
     * @param tag the TLV tag string; must not be {@code null} or empty.
     */
    public StringFieldId(String tag) {
        this(tag, 1);
    }

    @Override
    public StringFieldId withOccurrence(int newOccurrence) {
        return newOccurrence == occurrence ? this : new StringFieldId(tag, newOccurrence);
    }

    @Override
    public <R> R accept(FieldIdVisitor<R> visitor) {
        return visitor.visitString(this);
    }

    /**
     * Returns the tag string as-is.
     *
     * @return the tag string.
     */
    @Override
    public String asText() {
        return tag;
    }
}
