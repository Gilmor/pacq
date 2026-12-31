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
package dev.pacq.core.field;

/**
 * What a prefix of a field is for (see {@link Prefix}).
 *
 * <h2>Thread Safety</h2>
 * <p>This enum is immutable and safe for concurrent use.</p>
 */
public enum PrefixKind {

    /** The length of the value that follows. */
    LENGTH,

    /** A separator that opens the field. */
    SEPARATOR,

    /** The identifier of the field on the wire, such as a TLV tag. */
    TAG
}
