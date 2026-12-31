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
package dev.pacq.core.layer;

import dev.pacq.core.field.PrefixKind;

import java.util.Objects;

/**
 * One prefix a {@link PrefixedLayer} reports: its kind and length. The position follows from the order of
 * the parts, because prefixes follow each other from the start of the field.
 *
 * <h2>Thread Safety</h2>
 * <p>This class is immutable and safe for concurrent use.</p>
 *
 * @param kind   what the part is for; must not be {@code null}.
 * @param length the byte length of the part; must be &ge; 1.
 */
public record PrefixPart(PrefixKind kind, int length) {

    /**
     * Validates the components.
     *
     * @param kind   what the part is for; must not be {@code null}.
     * @param length the byte length; must be &ge; 1.
     * @throws NullPointerException     if {@code kind} is {@code null}.
     * @throws IllegalArgumentException if {@code length} is below 1.
     */
    public PrefixPart {
        Objects.requireNonNull(kind, "kind");
        if (length < 1) {
            throw new IllegalArgumentException("length must be >= 1, got: " + length);
        }
    }
}
