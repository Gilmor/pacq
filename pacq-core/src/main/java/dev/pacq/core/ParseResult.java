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

import dev.pacq.core.field.FieldNode;
import dev.pacq.core.outcome.ParseError;
import io.vavr.control.Option;
import org.jspecify.annotations.NullMarked;

import java.util.Objects;

/**
 * The unified result of a {@link PacqSpec#parse(PacqBuf)} invocation.
 *
 * <p>On <strong>success</strong> ({@link #error()} is {@link Option#none()}):
 * <ul>
 *   <li>{@link #rootNode()} is the root {@link dev.pacq.core.field.StructureNode} covering the
 *       whole readable input with 100% byte coverage ({@code isCoverageComplete() == true}).
 *   </li>
 *   <li>{@link #message()} is {@link Option#some(Object)} carrying the decoded
 *       {@link Message}{@code <S>}.</li>
 * </ul>
 *
 * <p>On <strong>failure</strong> ({@link #error()} is {@link Option#some(Object)}):
 * <ul>
 *   <li>{@link #rootNode()} covers the whole readable input too: the nodes parsed before the
 *       failure and one {@link dev.pacq.core.field.UnknownNode} with the bytes after them.</li>
 *   <li>{@link #message()} is {@link Option#none()} — no complete decoded message is available.</li>
 *   <li>{@link #error()} carries the {@link ParseError} with the exact byte offset and description.</li>
 * </ul>
 *
 * <p>This type is the parse-side result carrier. {@link PacqSpec#serialize(Message)} returns an
 * {@code Outcome<byte[]>} instead.
 *
 * <p>{@link dev.pacq.core.trace.Trace#of} turns a result, also a failed one, into a printable tree.
 *
 * <h2>Thread Safety</h2>
 * <p>This class is immutable and safe for concurrent use once the instance is safely published.
 * The {@link Message} it wraps provides its own thread-safety guarantees (see
 * {@link Message}).</p>
 *
 * @param <S>       the specification type this result is scoped to (phantom — not reified).
 * @param rootNode  the root tree node; never {@code null}.
 * @param message   {@link Option#some(Object)} on success, {@link Option#none()} on failure.
 * @param error     {@link Option#none()} on success, {@link Option#some(Object)} with a
 *                  {@link ParseError} on failure.
 */
@NullMarked
public record ParseResult<S>(
        FieldNode rootNode,
        Option<Message<S>> message,
        Option<ParseError> error
) {

    /**
     * Compact constructor — validates non-null components and mutual-exclusion invariant.
     *
     * @param rootNode  the root node; must not be {@code null}.
     * @param message   the optional message; must not be {@code null}.
     * @param error     the optional error; must not be {@code null}.
     * @throws NullPointerException     if any component is {@code null}.
     * @throws IllegalArgumentException if both {@code message} and {@code error} are present,
     *                                  or if both are absent (exactly one must be present).
     */
    public ParseResult {
        Objects.requireNonNull(rootNode, "rootNode");
        Objects.requireNonNull(message, "message");
        Objects.requireNonNull(error, "error");
        boolean hasMessage = message.isDefined();
        boolean hasError = error.isDefined();
        if (hasMessage == hasError) {
            throw new IllegalArgumentException(
                    "ParseResult requires exactly one of message or error to be present;"
                    + " message.isDefined()=" + hasMessage
                    + ", error.isDefined()=" + hasError);
        }
    }

    /**
     * Returns {@code true} when parsing succeeded (the root tree is fully coverage-complete
     * and a {@link Message} is available).
     *
     * @return {@code true} iff {@link #error()} is {@link Option#none()}.
     */
    public boolean isSuccess() {
        return error.isEmpty();
    }

    /**
     * Returns {@code true} when parsing failed (a
     * {@link ParseError} is available).
     *
     * @return {@code true} iff {@link #error()} is {@link Option#some(Object)}.
     */
    public boolean isFailure() {
        return error.isDefined();
    }

    /**
     * Creates a successful {@code ParseResult} carrying the coverage-complete root tree and
     * a decoded {@link Message}.
     *
     * @param <S>      the specification type.
     * @param rootNode the root node with 100% byte coverage; must not be {@code null}.
     * @param message  the decoded message; must not be {@code null}.
     * @return a success {@code ParseResult}.
     * @throws NullPointerException if {@code rootNode} or {@code message} is {@code null}.
     */
    public static <S> ParseResult<S> success(FieldNode rootNode, Message<S> message) {
        Objects.requireNonNull(rootNode, "rootNode");
        Objects.requireNonNull(message, "message");
        return new ParseResult<>(rootNode, Option.some(message), Option.none());
    }

    /**
     * Creates a failure {@code ParseResult} carrying the tree read so far and a {@link ParseError}.
     *
     * @param <S>         the specification type.
     * @param partialTree the root node with the parsed nodes and the unread rest; must not be
     *                    {@code null}.
     * @param error       the parse error with the failing byte offset; must not be {@code null}.
     * @return a failure {@code ParseResult}.
     * @throws NullPointerException if {@code partialTree} or {@code error} is {@code null}.
     */
    public static <S> ParseResult<S> failure(FieldNode partialTree, ParseError error) {
        Objects.requireNonNull(partialTree, "partialTree");
        Objects.requireNonNull(error, "error");
        return new ParseResult<>(partialTree, Option.none(), Option.some(error));
    }
}
