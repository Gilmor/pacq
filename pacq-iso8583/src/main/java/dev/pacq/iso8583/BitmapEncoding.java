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

import java.nio.charset.StandardCharsets;
import java.util.HexFormat;

/**
 * How a message carries its bitmap: one bit of a byte per field, or the same bytes written as
 * hexadecimal text.
 *
 * <h2>Thread Safety</h2>
 * <p>Immutable — safe for concurrent use.</p>
 */
public enum BitmapEncoding {

    /** 8 raw bytes per block. */
    BINARY(Bitmap.PRIMARY_BYTES),

    /** 16 ASCII hexadecimal characters per block, upper or lower case. */
    HEX_TEXT(2 * Bitmap.PRIMARY_BYTES);

    private final int blockLength;

    BitmapEncoding(int blockLength) {
        this.blockLength = blockLength;
    }

    /**
     * Returns how many bytes of the message one block of 64 fields takes.
     *
     * @return 8 or 16.
     */
    public int blockLength() {
        return blockLength;
    }

    /** Returns the index of the first byte that cannot be part of a block, or -1. */
    int firstInvalid(byte[] wire) {
        if (this == HEX_TEXT) {
            for (int i = 0; i < wire.length; i++) {
                if (!HexFormat.isHexDigit(wire[i])) {
                    return i;
                }
            }
        }
        return -1;
    }

    /** Returns the 8 bitmap bytes of one block without invalid bytes. */
    byte[] decode(byte[] wire) {
        return this == HEX_TEXT ? HexFormat.of().parseHex(new String(wire, StandardCharsets.US_ASCII)) : wire;
    }
}
