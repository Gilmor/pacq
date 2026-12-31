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

import java.util.function.Function;

/**
 * Ready-made {@link Function}&lt;{@link PacqBuf}, {@link PacqBuf}&gt; maskers for use as {@link
 * FieldSensitivity#custom(Function)} handlers.
 *
 * <p>Every preset is <strong>length-preserving</strong> and operates directly on wire bytes — it
 * never decodes through a field codec. Each
 * preset allocates a fresh {@link PacqBuf} per invocation and reads its input via non-consuming
 * absolute getters ({@link PacqBuf#getByte(int)}); it never mutates the buffer passed to it (that
 * buffer aliases the source message's backing array — see {@link
 * dev.pacq.core.field.FieldNode#rawBytes(PacqBuf)}).
 *
 * <p>These are <strong>generic defaults</strong> for the common ASCII decimal-digit and raw-binary
 * wire representations. Format-specific maskers (e.g. BCD-packed PANs) belong in per-format
 * modules, not here.
 *
 * <h2>Thread Safety</h2>
 * <p>This class is a stateless utility, safe for concurrent use; the returned functions are pure
 * and hold no state.</p>
 */
public final class SensitivityMasks {

    private static final byte ASCII_ZERO = 0x30;

    private static final byte TRACK2_SEPARATOR = 0x3D;

    private static final int PAN_KEEP_PREFIX = 6;

    private static final int PAN_KEEP_SUFFIX = 4;

    private SensitivityMasks() {
        // no instances — stateless utility
    }

    /**
     * Returns a length-preserving, format-validity-preserving masker for an ASCII decimal-digit
     * PAN (the {@code numericText}/{@code asciiText} wire representation).
     *
     * <p>Keeps the first 6 and last 4 bytes (PCI DSS 3.3 masking window) and replaces every byte
     * in between with ASCII {@code '0'} ({@code 0x30}), so the result stays digit-valid and
     * re-parses through a numeric layer. For short inputs ({@code readableBytes() <= 10}), the
     * window is clamped so that no more than the first-6/last-4 bytes are ever revealed: inputs
     * of 4 bytes or fewer are kept entirely as the "last 4" (or fewer) window and are therefore
     * revealed in full, unmasked, since there is nothing left to mask once the reveal window
     * covers the whole value. Output {@code readableBytes()} is always equal to input
     * {@code readableBytes()}.
     *
     * @return a pure, stateless {@link Function} masking PAN bytes.
     * @apiNote this is a generic default assuming an ASCII decimal-digit wire representation; it
     *          does not decode or validate a Luhn checksum and does not claim to decode values —
     *          it is a byte transform.
     */
    public static Function<PacqBuf, PacqBuf> pan() {
        return SensitivityMasks::maskPanBytes;
    }

    /**
     * Returns a length-preserving masker that fully obscures a PIN block by replacing every byte
     * with {@code 0x00}.
     *
     * <p>PIN blocks are binary ({@code fixedBytes}); any byte value is format-valid, so a zero
     * fill is wire-valid and reveals nothing about the original content.
     *
     * @return a pure, stateless {@link Function} zero-filling the input.
     * @apiNote this is a generic default assuming a binary/{@code fixedBytes} wire representation;
     *          it does not decode values — it is a byte transform.
     */
    public static Function<PacqBuf, PacqBuf> pin() {
        return SensitivityMasks::maskPinBytes;
    }

    /**
     * Returns a length-preserving masker for Track-2 data (ASCII representation: {@code PAN '='
     * expiry serviceCode discretionary}, field separator {@code '='} = {@code 0x3D}).
     *
     * <p>Keeps the PAN segment (bytes before the first {@code '='}) masked via the same
     * first-6/last-4 rule as {@link #pan()}, keeps the {@code '='} separator itself, and replaces
     * every byte after it (expiry + service code + discretionary data) with ASCII {@code '0'}. If
     * no {@code '='} is present, the whole input is treated as a PAN and the {@link #pan()} rule
     * is applied to it. Length-preserving.
     *
     * @return a pure, stateless {@link Function} masking Track-2 bytes.
     * @apiNote this is a generic default assuming an ASCII Track-2 wire representation; it does
     *          not decode values — it is a byte transform.
     */
    public static Function<PacqBuf, PacqBuf> track2() {
        return SensitivityMasks::maskTrack2Bytes;
    }

    private static PacqBuf maskPanBytes(PacqBuf src) {
        int n = src.readableBytes();
        PacqBuf masked = PacqBuf.allocate(n);
        writeMaskedPan(masked, src, 0, n);
        return masked;
    }

    private static PacqBuf maskPinBytes(PacqBuf src) {
        int n = src.readableBytes();
        PacqBuf masked = PacqBuf.allocate(n);
        for (int i = 0; i < n; i++) {
            masked.writeByte(0x00);
        }
        return masked;
    }

    private static PacqBuf maskTrack2Bytes(PacqBuf src) {
        int n = src.readableBytes();
        int separatorIndex = -1;
        for (int i = 0; i < n; i++) {
            if (src.getByte(i) == TRACK2_SEPARATOR) {
                separatorIndex = i;
                break;
            }
        }

        if (separatorIndex < 0) {
            return maskPanBytes(src);
        }

        PacqBuf masked = PacqBuf.allocate(n);
        writeMaskedPan(masked, src, 0, separatorIndex);
        masked.writeByte(TRACK2_SEPARATOR);
        for (int i = separatorIndex + 1; i < n; i++) {
            masked.writeByte(ASCII_ZERO);
        }
        return masked;
    }

    /**
     * Writes a first-6/last-4-preserving masked rendering of {@code src[srcStart, srcStart+len)}
     * into {@code dest}, clamping the keep window for short segments so that at most
     * first-6/last-4 bytes are ever revealed.
     *
     * @param dest     the destination buffer, already positioned at the desired writer index.
     * @param src      the source buffer to read from via absolute {@code getByte}.
     * @param srcStart the absolute start index within {@code src} of the segment to mask.
     * @param len      the length of the segment to mask.
     */
    private static void writeMaskedPan(PacqBuf dest, PacqBuf src, int srcStart, int len) {
        int prefix;
        int suffix;
        if (len <= PAN_KEEP_SUFFIX) {
            prefix = 0;
            suffix = len;
        } else if (len <= PAN_KEEP_PREFIX + PAN_KEEP_SUFFIX) {
            prefix = 0;
            suffix = PAN_KEEP_SUFFIX;
        } else {
            prefix = PAN_KEEP_PREFIX;
            suffix = PAN_KEEP_SUFFIX;
        }

        int maskedStart = prefix;
        int maskedEndExclusive = len - suffix;
        for (int i = 0; i < len; i++) {
            if (i >= maskedStart && i < maskedEndExclusive) {
                dest.writeByte(ASCII_ZERO);
            } else {
                dest.writeByte(src.getByte(srcStart + i));
            }
        }
    }
}
