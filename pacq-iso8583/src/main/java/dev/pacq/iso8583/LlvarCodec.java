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
package dev.pacq.iso8583;

import cz.gil.outcome.Outcome;
import dev.pacq.core.PacqBuf;
import dev.pacq.core.layer.Layer;
import dev.pacq.core.layer.Layers;
import dev.pacq.core.layer.ParseCtx;
import dev.pacq.core.layer.PrefixPart;
import dev.pacq.core.layer.PrefixedLayer;
import dev.pacq.core.layer.SerCtx;
import dev.pacq.core.outcome.SerializationError;
import io.vavr.collection.List;

import java.nio.charset.Charset;
import java.util.Objects;
import java.util.function.IntFunction;

/**
 * LLVAR / LLLVAR variable-length text codecs, and {@link #var(int, int)} for a
 * prefix of another number of digits: a self-describing {@link Layer}
 * that reads/writes an ASCII decimal length prefix immediately followed by that many payload
 * bytes, decoded/encoded as US-ASCII text; {@link #text(int, int)} and
 * {@link #text(int, int, Charset)} for text that can hold national letters.
 *
 * <p>Prefix and payload are ONE {@link Layer} — never a separate framing layer — so that a
 * variable-length field slots directly into {@code PacqSpec}'s strictly linear per-field parse
 * loop: the returned layer advances the shared reader index by
 * exactly {@code prefixDigits + payloadLength} on every successful parse.
 *
 * <h2>Thread Safety</h2>
 * <p>Returned {@link Layer} instances are stateless and safe for concurrent use.</p>
 */
public final class LlvarCodec {

    private LlvarCodec() {
        // static factory class — no instances
    }

    /**
     * Returns an LLVAR layer: a 2-ASCII-digit length prefix followed by up to {@code maxLength}
     * ASCII-text payload bytes.
     *
     * @param maxLength the maximum payload length in bytes; must be in {@code [0, 99]}.
     * @return a stateless, reusable {@code Layer<PacqBuf, String>}.
     * @throws IllegalArgumentException if {@code maxLength} is negative or exceeds 99.
     */
    public static Layer<PacqBuf, String> llvar(int maxLength) {
        return var(2, maxLength);
    }

    /**
     * Returns an LLLVAR layer: a 3-ASCII-digit length prefix followed by up to {@code maxLength}
     * ASCII-text payload bytes.
     *
     * @param maxLength the maximum payload length in bytes; must be in {@code [0, 999]}.
     * @return a stateless, reusable {@code Layer<PacqBuf, String>}.
     * @throws IllegalArgumentException if {@code maxLength} is negative or exceeds 999.
     */
    public static Layer<PacqBuf, String> lllvar(int maxLength) {
        return var(3, maxLength);
    }

    /**
     * Returns a layer with an ASCII decimal length prefix of {@code prefixDigits} digits followed by
     * up to {@code maxLength} ASCII-text payload bytes, for prefixes other than two or three digits.
     *
     * @param prefixDigits the number of prefix digits; must be in {@code [1, 9]}.
     * @param maxLength    the maximum payload length in bytes; must not be negative or exceed what
     *                     the prefix can encode.
     * @return a stateless, reusable {@code Layer<PacqBuf, String>}.
     * @throws IllegalArgumentException if an argument is out of its range.
     */
    public static Layer<PacqBuf, String> var(int prefixDigits, int maxLength) {
        return new VarLenTextLayer(prefixDigits, maxLength, Layers::asciiText);
    }

    /**
     * Returns a layer with an ASCII decimal length prefix of {@code prefixDigits} digits followed by up to
     * {@code maxLength} bytes of text whose code page the format does not declare: it reads any byte and
     * writes US-ASCII only, see {@link Layers#text(int)}.
     *
     * @param prefixDigits the number of prefix digits; must be in {@code [1, 9]}.
     * @param maxLength    the maximum payload length in bytes; must not be negative or exceed what
     *                     the prefix can encode.
     * @return a stateless, reusable {@code Layer<PacqBuf, String>}.
     * @throws IllegalArgumentException if an argument is out of its range.
     */
    public static Layer<PacqBuf, String> text(int prefixDigits, int maxLength) {
        return new VarLenTextLayer(prefixDigits, maxLength, Layers::text);
    }

    /**
     * Returns a layer as {@link #text(int, int)} for text in a declared single-byte code page, see
     * {@link Layers#text(int, Charset)}. The digits of the prefix are ASCII in every code page.
     *
     * @param prefixDigits the number of prefix digits; must be in {@code [1, 9]}.
     * @param maxLength    the maximum payload length in bytes; must not be negative or exceed what
     *                     the prefix can encode.
     * @param charset      a code page that {@link Layers#text(int, Charset)} supports; must not be
     *                     {@code null}.
     * @return a stateless, reusable {@code Layer<PacqBuf, String>}.
     * @throws IllegalArgumentException if a number is out of its range or {@code charset} is not supported.
     * @throws NullPointerException     if {@code charset} is {@code null}.
     */
    public static Layer<PacqBuf, String> text(int prefixDigits, int maxLength, Charset charset) {
        // Refuses the code page here, not at the first message.
        Layers.text(0, charset);
        return new VarLenTextLayer(prefixDigits, maxLength, length -> Layers.text(length, charset));
    }

    /**
     * Single self-describing prefix+payload {@link Layer}. Kept package-private — callers use the
     * {@link #llvar(int)}/{@link #lllvar(int)}/{@link #var(int, int)} factories, mirroring
     * {@link dev.pacq.core.layer.Layers}' factory-plus-package-private-impl pattern.
     *
     * <p>The length is reported as a prefix of the field, so display, masks and custom handlers
     * see the payload only.
     *
     * <h2>Thread Safety</h2>
     * <p>Stateless — safe for concurrent use.</p>
     */
    static final class VarLenTextLayer implements PrefixedLayer<String> {

        private final LengthPrefix prefix;

        /** The layer of a payload of the given length. */
        private final IntFunction<Layer<PacqBuf, String>> payload;

        VarLenTextLayer(int prefixDigits, int maxLength, IntFunction<Layer<PacqBuf, String>> payload) {
            this(new LengthPrefix(prefixDigits, maxLength, LengthEncoding.ASCII), payload);
        }

        VarLenTextLayer(LengthPrefix prefix, IntFunction<Layer<PacqBuf, String>> payload) {
            this.prefix = prefix;
            this.payload = payload;
        }

        @Override
        public Outcome<String> parse(PacqBuf input, ParseCtx ctx) {
            Objects.requireNonNull(input, "input");
            Objects.requireNonNull(ctx, "ctx");
            return prefix.contentOf(input, ctx).flatMap(content -> {
                int length = content.readableBytes();
                Outcome<String> value = payload.apply(length)
                        .parse(content, ParseCtx.at(ctx.absoluteOffset() + prefix.digits()));
                if (value.isSuccess()) {
                    input.readerIndex(input.readerIndex() + prefix.digits() + length);
                }
                return value;
            });
        }

        @Override
        public Outcome<PacqBuf> serialize(String value, SerCtx ctx) {
            Objects.requireNonNull(value, "value");
            Objects.requireNonNull(ctx, "ctx");
            // One character is one byte in every payload layer, so both lengths are the same.
            int length = value.length();
            if (length > prefix.maxLength()) {
                return Outcome.failure(SerializationError.of("llvar(" + prefix.digits() + "): value byte-length "
                        + length + " exceeds max " + prefix.maxLength()));
            }
            return payload.apply(length).serialize(value, ctx)
                    .map(encoded -> prefix.inFrontOf(encoded.getBytes(0, length)));
        }

        @Override
        public List<PrefixPart> prefixes(PacqBuf field) {
            return prefix.parts();
        }
    }
}
