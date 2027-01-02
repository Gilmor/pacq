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
import dev.pacq.core.layer.ParseCtx;
import dev.pacq.core.layer.PrefixPart;
import dev.pacq.core.layer.PrefixedLayer;
import dev.pacq.core.layer.SerCtx;
import dev.pacq.core.outcome.SerializationError;
import io.vavr.collection.List;

import java.util.Objects;

/**
 * LLVAR / LLLVAR variable-length raw-binary codecs: a self-describing {@link Layer}
 * that reads/writes an ASCII decimal length prefix immediately followed by that many raw
 * (unencoded) payload bytes — e.g. a binary track-2 or PIN-block-shaped variable field.
 *
 * <p>Prefix and payload are ONE {@link Layer}, mirroring {@link LlvarCodec}'s design:
 * the returned layer advances the shared reader index by exactly
 * {@code prefixDigits + payloadLength} on every successful parse. The payload itself is copied verbatim
 * (no charset decoding), unlike {@link LlvarCodec}'s ASCII-text payload.
 *
 * <h2>Thread Safety</h2>
 * <p>Returned {@link Layer} instances are stateless and safe for concurrent use.</p>
 */
public final class LlvarBinaryCodec {

    private LlvarBinaryCodec() {
        // static factory class — no instances
    }

    /**
     * Returns an LLVAR layer: a 2-ASCII-digit length prefix followed by up to {@code maxLength}
     * raw binary payload bytes.
     *
     * @param maxLength the maximum payload length in bytes; must be in {@code [0, 99]}.
     * @return a stateless, reusable {@code Layer<PacqBuf, byte[]>}.
     * @throws IllegalArgumentException if {@code maxLength} is negative or exceeds 99.
     */
    public static Layer<PacqBuf, byte[]> llvar(int maxLength) {
        return new VarLenBinaryLayer(2, maxLength);
    }

    /**
     * Returns an LLLVAR layer: a 3-ASCII-digit length prefix followed by up to {@code maxLength}
     * raw binary payload bytes.
     *
     * @param maxLength the maximum payload length in bytes; must be in {@code [0, 999]}.
     * @return a stateless, reusable {@code Layer<PacqBuf, byte[]>}.
     * @throws IllegalArgumentException if {@code maxLength} is negative or exceeds 999.
     */
    public static Layer<PacqBuf, byte[]> lllvar(int maxLength) {
        return new VarLenBinaryLayer(3, maxLength);
    }

    /**
     * Single self-describing prefix+payload {@link Layer}. Kept package-private — callers use the
     * {@link #llvar(int)}/{@link #lllvar(int)} factories, mirroring {@link LlvarCodec}'s pattern.
     *
     * <p>The length is reported as a prefix of the field, so display, masks and custom handlers
     * see the payload only.
     *
     * <h2>Thread Safety</h2>
     * <p>Stateless — safe for concurrent use.</p>
     */
    static final class VarLenBinaryLayer implements PrefixedLayer<byte[]> {

        private final LengthPrefix prefix;

        VarLenBinaryLayer(int prefixDigits, int maxLength) {
            this(new LengthPrefix(prefixDigits, maxLength, LengthEncoding.ASCII));
        }

        VarLenBinaryLayer(LengthPrefix prefix) {
            this.prefix = prefix;
        }

        @Override
        public Outcome<byte[]> parse(PacqBuf input, ParseCtx ctx) {
            Objects.requireNonNull(input, "input");
            Objects.requireNonNull(ctx, "ctx");
            return prefix.contentOf(input, ctx).map(content -> {
                byte[] payload = content.readBytes(content.readableBytes());
                input.readerIndex(input.readerIndex() + prefix.digits() + payload.length);
                return payload;
            });
        }

        @Override
        public Outcome<PacqBuf> serialize(byte[] value, SerCtx ctx) {
            Objects.requireNonNull(value, "value");
            Objects.requireNonNull(ctx, "ctx");
            if (value.length > prefix.maxLength()) {
                return Outcome.failure(SerializationError.of(
                        "llvar-binary(" + prefix.digits() + "): value byte-length " + value.length
                        + " exceeds max " + prefix.maxLength()));
            }
            return Outcome.success(prefix.inFrontOf(value));
        }

        @Override
        public List<PrefixPart> prefixes(PacqBuf field) {
            return prefix.parts();
        }
    }
}
