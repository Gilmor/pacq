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

/**
 * An immutable byte range described by an absolute {@code offset} and a {@code length}.
 *
 * <p>The range covers the half-open interval {@code [offset, offset + length)}.
 * Both {@code offset} and {@code length} must be non-negative; violation is a programmer error
 * and throws {@link IllegalArgumentException} immediately.
 *
 * <p>Used by {@link FieldNode#gaps()} to report uncovered sub-ranges within a node's byte span.
 *
 * <h2>Thread Safety</h2>
 * <p>This class is immutable and safe for concurrent use.</p>
 *
 * @param offset the absolute byte offset of the start of this range; must be &ge; 0.
 * @param length the byte length of this range; must be &ge; 0.
 */
public record Range(int offset, int length) {

    /**
     * Compact constructor — validates that {@code offset} and {@code length} are non-negative.
     *
     * @param offset the absolute byte offset; must be &ge; 0.
     * @param length the byte length; must be &ge; 0.
     * @throws IllegalArgumentException if {@code offset} or {@code length} is negative.
     */
    public Range {
        if (offset < 0) {
            throw new IllegalArgumentException("offset must be >= 0, got: " + offset);
        }
        if (length < 0) {
            throw new IllegalArgumentException("length must be >= 0, got: " + length);
        }
        if ((long) offset + length > Integer.MAX_VALUE) {
            throw new IllegalArgumentException(
                    "offset + length overflows int: offset=" + offset + ", length=" + length);
        }
    }

    /**
     * Returns the exclusive end offset of this range ({@code offset + length}).
     *
     * @return the exclusive end offset.
     */
    public int endExclusive() {
        return offset + length;
    }
}
