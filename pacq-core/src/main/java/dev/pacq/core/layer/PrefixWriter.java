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
package dev.pacq.core.layer;

import cz.gil.outcome.Outcome;

/**
 * Writes one prefix of a field on serialize, such as its length.
 *
 * <h2>Thread Safety</h2>
 * <p>Implementations should be stateless: the spec that holds a writer is shared between threads.</p>
 */
@FunctionalInterface
public interface PrefixWriter {

    /**
     * Returns the bytes of the prefix. Their number may differ from the length declared for
     * parse, for example when a BER-TLV length needs one more octet.
     *
     * @param valueLength the length of the encoded value or child, without any prefix.
     * @return the bytes, or a failure when the length cannot be expressed; never {@code null} and
     *         never an exception for a value that is too long.
     */
    Outcome<byte[]> write(int valueLength);
}
