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
package dev.pacq.gicc;

import dev.pacq.core.PacqBuf;

import java.util.HexFormat;

/**
 * The mask of a card number in packed BCD. {@link dev.pacq.core.sensitivity.SensitivityMasks#pan()} counts bytes,
 * which hold two digits here; this one counts digits.
 *
 * <p>It returns packed BCD of the same length, because a trace prints the result of a mask over packed BCD in hex,
 * so the digits are readable and a padding {@code F} stays at the end.
 *
 * <h2>Thread Safety</h2>
 * <p>Stateless static utility — safe for concurrent use.</p>
 */
final class PanMask {

    private static final int SHOWN_FIRST = 6;
    private static final int SHOWN_LAST = 4;
    private static final char PADDING = 'F';

    private PanMask() {
        // static utility class: no instances
    }

    /**
     * Returns the card number with zeros instead of the digits between the first 6 and the last 4. Of up to 10
     * digits only the last 4 stay, as in {@code SensitivityMasks.pan()}.
     *
     * @param packed the digits, with a padding {@code F} at the end of an odd number of them; not consumed.
     */
    static PacqBuf mask(PacqBuf packed) {
        char[] nibbles = HexFormat.of().withUpperCase()
                .formatHex(packed.getBytes(packed.readerIndex(), packed.readableBytes())).toCharArray();
        int digits = nibbles.length;
        if (digits > 0 && nibbles[digits - 1] == PADDING) {
            digits--;
        }
        int start = digits > SHOWN_FIRST + SHOWN_LAST ? SHOWN_FIRST : 0;
        for (int i = start; i < digits - SHOWN_LAST; i++) {
            nibbles[i] = '0';
        }
        return PacqBuf.wrap(HexFormat.of().parseHex(new String(nibbles)));
    }
}
