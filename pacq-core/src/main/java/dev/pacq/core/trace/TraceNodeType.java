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
 * A stable, JSON-serializer-friendly token mirroring the seven
 * {@link dev.pacq.core.field.FieldNode} variants.
 *
 * <p>An explicit enum — rather than reusing the internal {@link dev.pacq.core.field.FieldNode}
 * class names — keeps the trace schema decoupled from {@code pacq-core}'s internal node type
 * names, so a {@link TraceSerializer} can emit a stable per-node type string
 * independent of any internal renames.
 *
 * <h2>Thread Safety</h2>
 * <p>This class is immutable and safe for concurrent use.</p>
 */
public enum TraceNodeType {

    /** Mirrors {@link dev.pacq.core.field.DataNode} — a classified, value-carrying field. */
    DATA,

    /** Mirrors {@link dev.pacq.core.field.StructureNode} — a grouping or bitmap container field. */
    STRUCTURE,

    /** Mirrors {@link dev.pacq.core.field.LengthNode} — a length-prefix field. */
    LENGTH,

    /** Mirrors {@link dev.pacq.core.field.SeparatorNode} — a field or element separator. */
    SEPARATOR,

    /** Mirrors {@link dev.pacq.core.field.PaddingNode} — filler bytes. */
    PADDING,

    /** Mirrors {@link dev.pacq.core.field.ChecksumNode} — an integrity field (LRC / CRC / MAC). */
    CHECKSUM,

    /** Mirrors {@link dev.pacq.core.field.UnknownNode} — bytes unclassified by the active spec. */
    UNKNOWN
}
