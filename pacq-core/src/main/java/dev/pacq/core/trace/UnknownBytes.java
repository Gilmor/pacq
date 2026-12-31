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
package dev.pacq.core.trace;

/**
 * What a {@link Trace} shows for the bytes of an {@code UNKNOWN} node: bytes nobody declared and bytes
 * that were not read because the parse failed in front of them. Declared fields that were read look the
 * same in both modes.
 *
 * <h2>Thread Safety</h2>
 * <p>This enum is immutable and safe for concurrent use.</p>
 */
public enum UnknownBytes {

    /** One star per byte, or the hidden placeholder under a hidden field. For production. */
    MASKED,

    /**
     * All bytes as uppercase hex, also inside a masked, hidden or custom field.
     *
     * <p><strong>For test environments only.</strong> The bytes can hold card data in clear: a PAN, a
     * track or a PIN block that was not read. Never write such a trace to a production log.
     */
    SHOWN
}
