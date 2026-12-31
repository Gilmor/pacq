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
package dev.pacq.core.outcome;

import io.vavr.collection.List;

import java.io.Serial;
import java.util.Objects;

/**
 * A parse failure carrying the byte offset, expected token, and observed bytes.
 *
 * <p>Returned by parse call sites when the input bytes cannot be decoded according
 * to the active spec. {@code ParseError} is ALWAYS returned as data: a layer returns
 * {@code Outcome.failure(parseError)}, {@code PacqSpec.parse} a {@code ParseResult} that carries
 * the error. It is never thrown.
 *
 * <p>Use the ergonomic factory {@link #of(int, String, String)} for the common case
 * (auto-derives {@code message}, empty {@code causes}), or the full canonical constructor
 * when a custom message or child errors are needed.
 *
 * <h2>Thread Safety</h2>
 * <p>This class is immutable and safe for concurrent use.</p>
 *
 * @param message    a human-readable description of the parse failure; must not be {@code null}.
 * @param byteOffset the absolute byte offset in the input where the failure was detected;
 *                   must be &ge; 0.
 * @param expected   a description of what the parser expected at {@code byteOffset};
 *                   must not be {@code null}.
 * @param observed   a description of what the parser actually saw at {@code byteOffset};
 *                   must not be {@code null}.
 * @param causes     child errors from nested-format composition; empty for leaf errors;
 *                   must not be {@code null}.
 */
public record ParseError(
        String message,
        int byteOffset,
        String expected,
        String observed,
        List<PacqError> causes
) implements PacqError {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Compact constructor — validates non-null strings, non-negative byte offset, and non-null causes.
     *
     * @param message    the error message; must not be {@code null}.
     * @param byteOffset the byte offset; must be &ge; 0.
     * @param expected   the expected token description; must not be {@code null}.
     * @param observed   the observed token description; must not be {@code null}.
     * @param causes     the child error chain; must not be {@code null}.
     * @throws NullPointerException     if {@code message}, {@code expected}, {@code observed},
     *                                  {@code causes} is {@code null}, or any element of
     *                                  {@code causes} is {@code null}.
     * @throws IllegalArgumentException if {@code byteOffset} is negative.
     */
    public ParseError {
        Objects.requireNonNull(message, "message");
        Objects.requireNonNull(expected, "expected");
        Objects.requireNonNull(observed, "observed");
        Objects.requireNonNull(causes, "causes");
        causes.forEach(c -> Objects.requireNonNull(c, "causes element"));
        if (byteOffset < 0) {
            throw new IllegalArgumentException("byteOffset must be >= 0, got: " + byteOffset);
        }
    }

    @Override
    public <R> R accept(PacqErrorVisitor<R> visitor) {
        return visitor.visitParse(this);
    }

    /**
     * Returns the innermost {@link ParseError} of the first-cause chain: the place where a nested
     * parse really failed, while this error may only name the field that contains it.
     *
     * <p>The walk follows the first element of {@link #causes()} and stops at an error whose first
     * cause is missing or is not a {@code ParseError}.
     *
     * @return the innermost error; this error itself when it has no {@code ParseError} as its first
     *         cause. Never {@code null}.
     */
    public ParseError deepest() {
        ParseError current = this;
        while (current.causes.nonEmpty() && current.causes.head() instanceof ParseError nested) {
            current = nested;
        }
        return current;
    }

    /**
     * Creates a leaf {@link ParseError} with an auto-derived message and empty causes.
     *
     * <p>The message is derived as:
     * {@code "Parse error at byte " + byteOffset + ": expected " + expected + ", observed " + observed}.
     *
     * @param byteOffset the absolute byte offset; must be &ge; 0.
     * @param expected   the expected token description; must not be {@code null}.
     * @param observed   the observed token description; must not be {@code null}.
     * @return a new leaf {@link ParseError}.
     * @throws NullPointerException     if {@code expected} or {@code observed} is {@code null}.
     * @throws IllegalArgumentException if {@code byteOffset} is negative.
     */
    public static ParseError of(int byteOffset, String expected, String observed) {
        Objects.requireNonNull(expected, "expected");
        Objects.requireNonNull(observed, "observed");
        String msg = "Parse error at byte " + byteOffset + ": expected " + expected
                + ", observed " + observed;
        return new ParseError(msg, byteOffset, expected, observed, List.empty());
    }

    /**
     * Creates a leaf {@link ParseError} with an explicit message and empty causes.
     *
     * @param message    the error message; must not be {@code null}.
     * @param byteOffset the absolute byte offset; must be &ge; 0.
     * @param expected   the expected token description; must not be {@code null}.
     * @param observed   the observed token description; must not be {@code null}.
     * @return a new leaf {@link ParseError}.
     * @throws NullPointerException     if {@code message}, {@code expected}, or {@code observed}
     *                                  is {@code null}.
     * @throws IllegalArgumentException if {@code byteOffset} is negative.
     */
    public static ParseError of(String message, int byteOffset, String expected, String observed) {
        return new ParseError(message, byteOffset, expected, observed, List.empty());
    }
}
