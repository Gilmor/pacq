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
package dev.pacq.core.sensitivity;

import dev.pacq.core.PacqBuf;

import java.util.Locale;
import java.util.Objects;

/**
 * Stateless projection helper that renders a field's raw byte slice through its {@link
 * dev.pacq.core.field.FieldNode#effectiveSensitivity() effective sensitivity} tier, producing
 * the leak-safe {@code displayBytes}/{@code displayValue} surfaces.
 *
 * <p>Both methods branch on the same four-tier table:
 * <ul>
 *   <li>{@code NONE} — no protection; the raw slice (or its plain hex rendering) passes through
 *       unchanged.</li>
 *   <li>{@code MASKED} — a deterministic, length-preserving mask: every byte becomes {@code
 *       0x2A} (<code>'*'</code>); the value tier renders {@code length()} asterisks.</li>
 *   <li>{@code HIDDEN} — a fixed, content-free placeholder that reveals neither value nor
 *       length (a canonical empty {@link PacqBuf} for the byte tier, the literal {@code
 *       "[hidden]"} token for the value tier).</li>
 *   <li>{@code CUSTOM} — the caller-supplied {@link FieldSensitivity.Custom#handler()} is
 *       invoked exactly once per projection call — {@code projectBytes} and {@code
 *       projectValue} each independently invoke it once on the raw slice, which is correct
 *       per-call behavior, not a double-invocation; {@code projectBytes} returns {@code
 *       handler().apply(rawSlice)} directly, and {@code projectValue} returns its uppercase-hex
 *       rendering. The handler runs only when {@code CUSTOM} is the effective
 *       (parent-wins-resolved) winner. It must not mutate {@code rawSlice}, which shares the array
 *       of the parsed buffer.</li>
 * </ul>
 *
 * <p>This type is purely a rendering function of {@code (effective sensitivity, raw slice) ->
 * projection} — it does not read {@link dev.pacq.core.field.FieldNode#sensitivity()} itself and
 * has no opinion on which sensitivity value is "correct" for a node; that resolution is {@link
 * dev.pacq.core.field.FieldNode#effectiveSensitivity()}'s job. Callers (the {@code
 * FieldNode} default accessors) are responsible for passing the effective, parent-wins-resolved
 * value.
 *
 * <h2>Thread Safety</h2>
 * <p>This class is a stateless utility — safe for concurrent use. It holds no mutable state and
 * never mutates its arguments.</p>
 */
public final class SensitivityProjection {

    private static final byte MASK_BYTE = 0x2A;

    private static final String HIDDEN_PLACEHOLDER_TOKEN = "[hidden]";

    private SensitivityProjection() {
        // no instances — stateless utility
    }

    /**
     * Projects {@code rawSlice} through {@code effective}'s byte tier.
     *
     * @param effective the effective (parent-wins-resolved) sensitivity gating the projection;
     *                  must not be {@code null}.
     * @param rawSlice  the field's raw byte slice (typically {@code node.rawValueBytes(source)});
     *                  must not be {@code null}.
     * @return the projected {@link PacqBuf}: the raw slice unchanged for {@code NONE}; a
     *         same-length all-{@code 0x2A} buffer for {@code MASKED}; a canonical zero-length
     *         placeholder for {@code HIDDEN}; the result of {@code custom.handler().apply(rawSlice)}
     *         for {@code CUSTOM}.
     * @throws NullPointerException if {@code effective} or {@code rawSlice} is {@code null}.
     */
    public static PacqBuf projectBytes(FieldSensitivity effective, PacqBuf rawSlice) {
        Objects.requireNonNull(effective, "effective");
        Objects.requireNonNull(rawSlice, "rawSlice");

        if (effective == FieldSensitivity.none()) {
            return rawSlice;
        }
        if (effective == FieldSensitivity.masked()) {
            return maskedCopyOf(rawSlice);
        }
        if (effective == FieldSensitivity.hidden()) {
            return PacqBuf.allocate(0);
        }
        if (effective instanceof FieldSensitivity.Custom custom) {
            return Objects.requireNonNull(
                    custom.handler().apply(rawSlice), "CUSTOM handler result");
        }
        throw new IllegalStateException(
                "projectBytes: unsupported FieldSensitivity variant " + effective.getClass());
    }

    /**
     * Projects {@code rawSlice} through {@code effective}'s String ("value") tier.
     *
     * @param effective the effective (parent-wins-resolved) sensitivity gating the projection;
     *                  must not be {@code null}.
     * @param rawSlice  the field's raw byte slice (typically {@code node.rawValueBytes(source)});
     *                  must not be {@code null}.
     * @return an uppercase hex rendering of {@code rawSlice} for {@code NONE}; {@code "*"}
     *         repeated {@code rawSlice.readableBytes()} times for {@code MASKED}; the fixed
     *         token {@code "[hidden]"} for {@code HIDDEN}; an uppercase hex rendering of
     *         {@code custom.handler().apply(rawSlice)} for {@code CUSTOM}.
     * @throws NullPointerException if {@code effective} or {@code rawSlice} is {@code null}.
     */
    public static String projectValue(FieldSensitivity effective, PacqBuf rawSlice) {
        Objects.requireNonNull(effective, "effective");
        Objects.requireNonNull(rawSlice, "rawSlice");

        if (effective == FieldSensitivity.none()) {
            return hexOf(rawSlice);
        }
        if (effective == FieldSensitivity.masked()) {
            return "*".repeat(rawSlice.readableBytes());
        }
        if (effective == FieldSensitivity.hidden()) {
            return HIDDEN_PLACEHOLDER_TOKEN;
        }
        if (effective instanceof FieldSensitivity.Custom custom) {
            return hexOf(Objects.requireNonNull(
                    custom.handler().apply(rawSlice), "CUSTOM handler result"));
        }
        throw new IllegalStateException(
                "projectValue: unsupported FieldSensitivity variant " + effective.getClass());
    }

    private static PacqBuf maskedCopyOf(PacqBuf rawSlice) {
        int length = rawSlice.readableBytes();
        PacqBuf masked = PacqBuf.allocate(length);
        for (int i = 0; i < length; i++) {
            masked.writeByte(MASK_BYTE);
        }
        return masked;
    }

    private static String hexOf(PacqBuf slice) {
        int length = slice.readableBytes();
        StringBuilder hex = new StringBuilder(length * 2);
        for (int i = 0; i < length; i++) {
            String byteHex = Integer.toHexString(slice.getUnsignedByte(i)).toUpperCase(Locale.ROOT);
            if (byteHex.length() < 2) {
                hex.append('0');
            }
            hex.append(byteHex);
        }
        return hex.toString();
    }
}
