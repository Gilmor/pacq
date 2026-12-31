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

/**
 * A minimal parse context that carries the absolute byte offset of the current layer's
 * input within the buffer its spec parses.
 *
 * <p>Each {@link Layer#parse(Object, ParseCtx)} invocation receives a {@code ParseCtx}
 * whose {@link #absoluteOffset()} reports the starting byte position (in the
 * buffer its spec parses) at which that layer began reading. A mid-chain parse failure uses
 * this offset to build a {@link dev.pacq.core.outcome.ParseError} with the correct
 * position.
 *
 * <p>Inside a {@code childFormat} field that buffer is the slice with the content of the field;
 * the parse pipeline shifts the offset of the error to the outermost buffer.
 *
 * <p>This is intentionally minimal: it only carries what the {@code Layer} chain needs to
 * attribute a byte offset to a failure.
 *
 * <h2>Thread Safety</h2>
 * <p>Instances of this class are immutable once constructed and are therefore safe
 * for concurrent use.</p>
 *
 * @param absoluteOffset the absolute byte offset in the buffer its spec parses at which
 *                       the owning layer began reading; must be &ge; 0.
 */
public record ParseCtx(int absoluteOffset) {

    /**
     * Compact constructor — validates that the offset is non-negative.
     *
     * @param absoluteOffset the absolute byte offset; must be &ge; 0.
     * @throws IllegalArgumentException if {@code absoluteOffset} is negative.
     */
    public ParseCtx {
        if (absoluteOffset < 0) {
            throw new IllegalArgumentException(
                    "absoluteOffset must be >= 0, got: " + absoluteOffset);
        }
    }

    /**
     * Creates a new {@code ParseCtx} at the given absolute offset.
     *
     * @param absoluteOffset the absolute byte offset; must be &ge; 0.
     * @return a new {@code ParseCtx} instance.
     * @throws IllegalArgumentException if {@code absoluteOffset} is negative.
     */
    public static ParseCtx at(int absoluteOffset) {
        return new ParseCtx(absoluteOffset);
    }
}
