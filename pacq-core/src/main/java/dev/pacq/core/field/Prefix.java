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
package dev.pacq.core.field;

import io.vavr.collection.List;

import java.util.Objects;

/**
 * One prefix of a node: bytes in front of the value that say where the value starts or ends, such as a
 * length, a separator or a tag.
 *
 * <p>The prefixes of a node follow each other from its start without a gap. What comes after them is the
 * value, see {@link FieldNode#valueOffset()}.
 *
 * <h2>Thread Safety</h2>
 * <p>This class is immutable and safe for concurrent use.</p>
 *
 * @param kind   what the bytes are for; must not be {@code null}.
 * @param offset the absolute byte offset of the prefix, on the same scale as the node's own offset;
 *               must be &ge; 0.
 * @param length the byte length of the prefix; must be &ge; 1.
 */
public record Prefix(PrefixKind kind, int offset, int length) {

    /**
     * Validates the components.
     *
     * @param kind   what the bytes are for; must not be {@code null}.
     * @param offset the absolute byte offset; must be &ge; 0.
     * @param length the byte length; must be &ge; 1.
     * @throws NullPointerException     if {@code kind} is {@code null}.
     * @throws IllegalArgumentException if {@code offset} is negative or {@code length} is below 1.
     */
    public Prefix {
        Objects.requireNonNull(kind, "kind");
        if (offset < 0) {
            throw new IllegalArgumentException("offset must be >= 0, got: " + offset);
        }
        if (length < 1) {
            throw new IllegalArgumentException("length must be >= 1, got: " + length);
        }
    }

    /**
     * Checks that the prefixes follow each other from the start of the node {@code [offset, endExclusive)}.
     *
     * @param prefixes     the prefixes in wire order.
     * @param offset       the start of the node.
     * @param endExclusive the end of the node.
     */
    static void requireContiguous(List<Prefix> prefixes, int offset, int endExclusive) {
        Objects.requireNonNull(prefixes, "prefixes");
        int expected = offset;
        for (Prefix prefix : prefixes) {
            Objects.requireNonNull(prefix, "prefixes element");
            if (prefix.offset() != expected || prefix.length() > endExclusive - expected) {
                throw new IllegalArgumentException(
                        prefix + " does not follow the start or the previous prefix of node ["
                        + offset + "," + endExclusive + ") at " + expected);
            }
            expected += prefix.length();
        }
    }
}
