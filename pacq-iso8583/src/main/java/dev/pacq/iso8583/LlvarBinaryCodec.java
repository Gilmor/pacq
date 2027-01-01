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
import dev.pacq.core.field.PrefixKind;
import dev.pacq.core.layer.Layer;
import dev.pacq.core.layer.ParseCtx;
import dev.pacq.core.layer.PrefixPart;
import dev.pacq.core.layer.PrefixedLayer;
import dev.pacq.core.layer.SerCtx;
import dev.pacq.core.outcome.ParseError;
import dev.pacq.core.outcome.SerializationError;
import io.vavr.collection.List;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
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

        private final int prefixDigits;
        private final int maxLength;

        VarLenBinaryLayer(int prefixDigits, int maxLength) {
            // A prefix of ten digits can hold a number that does not fit an int.
            if (prefixDigits < 1 || prefixDigits > 9) {
                throw new IllegalArgumentException("prefixDigits must be in [1, 9], got: " + prefixDigits);
            }
            if (maxLength < 0) {
                throw new IllegalArgumentException("maxLength must be >= 0, got: " + maxLength);
            }
            int maxPrefixValue = (int) Math.pow(10, prefixDigits) - 1;
            if (maxLength > maxPrefixValue) {
                throw new IllegalArgumentException(
                        "maxLength " + maxLength + " exceeds the largest value a " + prefixDigits
                        + "-digit prefix can encode (" + maxPrefixValue + ")");
            }
            this.prefixDigits = prefixDigits;
            this.maxLength = maxLength;
        }

        @Override
        public Outcome<byte[]> parse(PacqBuf input, ParseCtx ctx) {
            Objects.requireNonNull(input, "input");
            Objects.requireNonNull(ctx, "ctx");
            int base = input.readerIndex();
            if (input.readableBytes() < prefixDigits) {
                return Outcome.failure(ParseError.of(
                        ctx.absoluteOffset(),
                        prefixDigits + " ASCII length-prefix digits",
                        "only " + input.readableBytes() + " readable"));
            }
            byte[] prefixBytes = input.getBytes(base, prefixDigits);
            for (int i = 0; i < prefixBytes.length; i++) {
                if (prefixBytes[i] < '0' || prefixBytes[i] > '9') {
                    return Outcome.failure(ParseError.of(
                            ctx.absoluteOffset() + i,
                            "ASCII digit '0'-'9' (length prefix)",
                            "0x" + Integer.toHexString(prefixBytes[i] & 0xFF).toUpperCase(Locale.ROOT)));
                }
            }
            int length = Integer.parseInt(new String(prefixBytes, StandardCharsets.US_ASCII));
            if (length > maxLength) {
                return Outcome.failure(ParseError.of(
                        ctx.absoluteOffset(),
                        "length prefix <= " + maxLength,
                        "length prefix " + length));
            }
            if (input.readableBytes() - prefixDigits < length) {
                return Outcome.failure(ParseError.of(
                        ctx.absoluteOffset() + prefixDigits,
                        length + " payload bytes",
                        "only " + (input.readableBytes() - prefixDigits) + " readable"));
            }
            byte[] payload = input.getBytes(base + prefixDigits, length);
            input.readerIndex(base + prefixDigits + length);
            return Outcome.success(payload);
        }

        @Override
        public Outcome<PacqBuf> serialize(byte[] value, SerCtx ctx) {
            Objects.requireNonNull(value, "value");
            Objects.requireNonNull(ctx, "ctx");
            if (value.length > maxLength) {
                return Outcome.failure(SerializationError.of(
                        "llvar-binary(" + prefixDigits + "): value byte-length " + value.length
                        + " exceeds max " + maxLength));
            }
            String prefixText = String.format(Locale.ROOT, "%0" + prefixDigits + "d", value.length);
            byte[] prefixBytes = prefixText.getBytes(StandardCharsets.US_ASCII);
            byte[] combined = new byte[prefixBytes.length + value.length];
            System.arraycopy(prefixBytes, 0, combined, 0, prefixBytes.length);
            System.arraycopy(value, 0, combined, prefixBytes.length, value.length);
            return Outcome.success(PacqBuf.wrap(combined));
        }

        @Override
        public List<PrefixPart> prefixes(PacqBuf field) {
            return List.of(new PrefixPart(PrefixKind.LENGTH, prefixDigits));
        }
    }
}
