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

/**
 * How a message carries its message type, see {@link FieldTable.Builder#messageType(MessageTypeEncoding)}. The
 * value is a text of 4 characters in both cases, for example {@code "0200"}.
 *
 * <h2>Thread Safety</h2>
 * <p>Immutable — safe for concurrent use.</p>
 */
public enum MessageTypeEncoding {

    /** 4 ASCII characters. */
    ASCII,

    /** 4 digits in 2 bytes, two digits in a byte: {@code 02 00}. */
    BCD
}
