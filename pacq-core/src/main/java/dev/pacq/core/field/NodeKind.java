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
 * The kind of a declared field, set with {@code PacqSpec.Builder.kind(NodeKind)}. It decides which
 * {@link FieldNode} variant the field becomes.
 *
 * <p>A separator, checksum or padding that is a unit of its own (STX, ETX, LRC) is a field of that
 * kind. Bytes that belong to one field, such as its length prefix, are {@link Prefix} instead.
 *
 * <h2>Thread Safety</h2>
 * <p>This enum is immutable and safe for concurrent use.</p>
 */
public enum NodeKind {

    /** A value-carrying field, {@link DataNode}. The default. */
    DATA,

    /** A separator, {@link SeparatorNode}. */
    SEPARATOR,

    /** An integrity field, {@link ChecksumNode}. */
    CHECKSUM,

    /** Filler bytes, {@link PaddingNode}. */
    PADDING
}
