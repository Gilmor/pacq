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

import cz.gil.outcome.Outcome;
import dev.pacq.core.PacqBuf;
import io.vavr.control.Option;

import java.util.Objects;

/**
 * A single bidirectional abstraction over one element of a wire-format field encoding.
 *
 * <p>ONE {@code Layer} definition expresses BOTH directions of the codec:
 * <ul>
 *   <li><strong>parse (forward, decode):</strong> {@link #parse(Object, ParseCtx)} converts
 *       {@code In} to {@code Outcome<Out>}.</li>
 *   <li><strong>serialize (reverse, encode):</strong> {@link #serialize(Object, SerCtx)} converts
 *       {@code Out} back to {@code Outcome<In>} (the exact inverse).</li>
 * </ul>
 *
 * <p>Layers are composed linearly via {@link #then(Layer)}: given
 * {@code Layer<A, B>} and {@code Layer<B, C>}, {@code first.then(second)} yields a
 * {@code Layer<A, C>}. The middle type {@code B} must align at compile time — a mismatch
 * is a javac error, never a runtime surprise.
 *
 * <p><strong>Never-throw invariant:</strong> both {@code parse}
 * and {@code serialize} MUST NOT throw on malformed or invalid data. A parse failure
 * is returned as {@code Outcome.failure(ParseError)};
 * a serialize failure as {@code Outcome.failure(SerializationError)}.
 * Only programmer errors throw: a null argument ({@link NullPointerException}) or a layer that
 * moves the reader index back ({@link IllegalStateException}, see {@link #then(Layer)}).
 *
 * <p><strong>Strictly linear:</strong> {@link #then(Layer)} is the ONLY
 * composition operator on this interface. There is no branching ({@code branch}/
 * {@code when}), no cross-field dependency, and no nesting hook. A nested format is declared
 * with {@code PacqSpec.Builder.withChildFormat(...)}, a value that depends on another field with
 * {@code PacqSpec.Builder.withRecomputation(...)}.
 *
 * <h2>Thread Safety</h2>
 * <p>Implementations SHOULD be stateless and immutable. A stateless {@code Layer}
 * instance may be shared freely across threads without external synchronisation.
 * Any implementation that holds mutable state MUST document its own thread-safety
 * contract.</p>
 *
 * @param <In>  the input type consumed on the parse path and produced on the serialize
 *              path; typically {@link dev.pacq.core.PacqBuf} at the chain head.
 * @param <Out> the output type produced on the parse path and consumed on the serialize
 *              path; the domain value type (e.g. {@code String}, {@code byte[]},
 *              {@code Long}).
 */
public interface Layer<In, Out> {

    /**
     * Decodes {@code input} into an {@code Out} value.
     *
     * <p>The parse direction consumes bytes from {@code input} (advancing its reader
     * index) and returns the decoded domain value. If decoding fails (short read,
     * invalid encoding, constraint violation) the method returns
     * {@code Outcome.failure(ParseError)} — it NEVER throws on bad data.
     *
     * @param input the input to decode; must not be {@code null}.
     * @param ctx   the parse context carrying the absolute byte offset at which this
     *              layer began reading; must not be {@code null}.
     * @return {@code Outcome.success(out)} on success, or
     *         {@code Outcome.failure(parseError)} on any decoding failure.
     * @throws NullPointerException if {@code input} or {@code ctx} is {@code null}
     *                              (programmer error — NOT a data error).
     */
    Outcome<Out> parse(In input, ParseCtx ctx);

    /**
     * Encodes {@code value} back into the {@code In} representation.
     *
     * <p>The serialize direction is the exact inverse of {@link #parse(Object, ParseCtx)}.
     * If encoding fails (wrong length, invalid character, constraint violation) the method
     * returns {@code Outcome.failure(SerializationError)} — it NEVER throws on bad data. The error
     * reaches the caller of {@code PacqSpec.serialize}, so no part of it may contain a sensitive value.
     *
     * @param value the domain value to encode; must not be {@code null}.
     * @param ctx   the serialize context; must not be {@code null}.
     * @return {@code Outcome.success(in)} on success, or
     *         {@code Outcome.failure(serializationError)} on any encoding failure.
     * @throws NullPointerException if {@code value} or {@code ctx} is {@code null}
     *                              (programmer error — NOT a data error).
     */
    Outcome<In> serialize(Out value, SerCtx ctx);

    /**
     * Returns the text a trace shows for a value this layer has parsed, if the field is not sensitive.
     * Without one the trace shows the bytes of the value in hex. By default only a {@code String} has one,
     * itself. Override it when the bytes on the wire are not what people should read, such as
     * bytes sent as hex characters.
     *
     * <p>The text is as sensitive as the value: a masked or hidden field does not show it.
     *
     * @param value the value {@link #parse(Object, ParseCtx)} returned; must not be {@code null}.
     * @return the text, or none; never {@code null}.
     */
    default Option<String> displayText(Out value) {
        return value instanceof String text ? Option.some(text) : Option.none();
    }

    /**
     * Composes this layer with {@code next}, producing a new layer spanning the full
     * {@code In → C} conversion.
     *
     * <p><strong>Forward parse:</strong> runs {@code this.parse(in) → Out}, then on
     * success feeds the result into {@code next.parse(Out) → C}. Short-circuits on the
     * first {@code Outcome.failure}; downstream layers after the failing one are NOT
     * invoked. When {@code In} is {@link dev.pacq.core.PacqBuf}, the bytes consumed by
     * {@code this} are tracked so that {@code next} receives a {@code ParseCtx} whose
     * {@link ParseCtx#absoluteOffset()} reflects the advancing reader index;
     * for non-buffer inputs the same {@code ctx} is passed through unchanged.
     * A negative reader-index delta after {@code this.parse} (i.e. the layer rewound the
     * buffer) is a programmer error — not malformed data — and throws
     * {@link IllegalStateException}.
     *
     * <p><strong>Reverse serialize:</strong> runs {@code next.serialize(c) → Out} FIRST
     * (because {@code next} owns the outermost {@code C} boundary), then on success feeds
     * the result into {@code this.serialize(Out) → In}. This reverse ordering is the
     * bidirectional symmetry — getting it wrong breaks round-trips.
     *
     * <p><strong>Compile-time boundary check:</strong> the argument type is
     * {@code Layer<Out, C>}, so composing a {@code Layer<A, B>} with a
     * {@code Layer<X, C>} where {@code X} is not {@code B} is a compile error, never
     * a runtime surprise.
     *
     * <p><strong>Display:</strong> {@link #displayText(Object)} of the result is the one of {@code next},
     * which knows the value.
     *
     * <p>Composition is strictly linear. This is the ONLY composition operator —
     * no branching, no cross-field hook, no {@code childFormat}.
     *
     * @param <C>  the output type of the composed layer.
     * @param next the next layer to compose with; must not be {@code null}.
     * @return a new {@code Layer<In, C>} that applies {@code this} then {@code next}
     *         on parse, and {@code next} then {@code this} on serialize.
     * @throws NullPointerException  if {@code next} is {@code null}.
     * @throws IllegalStateException during parse if {@code this} rewinds the
     *                               {@link dev.pacq.core.PacqBuf} reader index (programmer
     *                               error — a layer must never rewind the shared buffer).
     */
    default <C> Layer<In, C> then(Layer<Out, C> next) {
        Objects.requireNonNull(next, "next");
        Layer<In, Out> self = this;
        return new Layer<In, C>() {
            @Override
            public Outcome<C> parse(In in, ParseCtx ctx) {
                // When the input is a PacqBuf, snapshot the reader index before
                // this layer parses so that we can compute how many bytes were
                // consumed and advance the context offset for the next layer.
                // This ensures mid-chain ParseErrors carry the absolute offset of
                // the FAILING layer, not the chain-entry offset.
                int beforeIdx = (in instanceof PacqBuf) ? ((PacqBuf) in).readerIndex() : -1;
                Outcome<Out> firstResult = self.parse(in, ctx);
                if (firstResult.isFailure()) {
                    // Safe unchecked cast: Failure<Out> is covariant in T, so
                    // Failure<Out> is-a Failure<C> when we know the value is absent.
                    @SuppressWarnings("unchecked")
                    Outcome<C> failure = (Outcome<C>) firstResult;
                    return failure;
                }
                // self.parse succeeded — check the reader-index delta before proceeding.
                // A negative delta means this layer REWOUND the buffer, which is a
                // programmer error (broken layer implementation, not malformed data).
                ParseCtx nextCtx;
                if (beforeIdx >= 0 && in instanceof PacqBuf) {
                    int delta = ((PacqBuf) in).readerIndex() - beforeIdx;
                    if (delta < 0) {
                        throw new IllegalStateException(
                                "Layer invariant violated: a layer must never rewind the shared "
                                + "PacqBuf reader index. Reader index moved by " + delta
                                + " bytes (from " + beforeIdx + " to "
                                + ((PacqBuf) in).readerIndex() + "). "
                                + "This indicates a misbehaving layer implementation, not malformed data.");
                    }
                    nextCtx = ParseCtx.at(ctx.absoluteOffset() + delta);
                } else {
                    nextCtx = ctx;
                }
                return next.parse(firstResult.get(), nextCtx);
            }

            @Override
            public Outcome<In> serialize(C value, SerCtx ctx) {
                // REVERSE order: next owns the outer boundary C → Out
                return next.serialize(value, ctx).flatMap(out -> self.serialize(out, ctx));
            }

            @Override
            public Option<String> displayText(C value) {
                return next.displayText(value);
            }
        };
    }
}
