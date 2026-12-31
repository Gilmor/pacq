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

import dev.pacq.core.field.Prefix;
import io.vavr.collection.List;
import io.vavr.control.Option;

import java.util.Objects;

/**
 * One node of a {@link Trace}: where a {@link dev.pacq.core.field.FieldNode} lies in the input and
 * what it may show.
 *
 * <p>It is a separate record, not a view of the {@code FieldNode}: {@link #displayValue()} is already
 * masked by the sensitivity of the field. The only exception is an {@code UNKNOWN} node of a trace
 * made with {@link UnknownBytes#SHOWN}, which shows its bytes. A viewer that is allowed to show full
 * data reads the bytes itself through {@link #valueOffset()} and {@link #valueLength()}.
 *
 * <p>A container carries an empty {@code displayValue}: its span would otherwise show the bytes of a
 * masked child.
 *
 * <h2>Thread Safety</h2>
 * <p>This class is immutable and safe for concurrent use.</p>
 *
 * @param type         the node's type token; must not be {@code null}.
 * @param fieldId      the field identifier as text (see {@link dev.pacq.core.FieldId#asText()});
 *                     {@code Option.none()} for a node without one, such as the root or unknown
 *                     bytes; must not be {@code null}.
 * @param occurrence   which occurrence of the field in its message this is, counted from 1; 1 for a
 *                     node without a field identifier.
 * @param name         the declared field name, if any; must not be {@code null}.
 * @param offset       the absolute byte offset of the node, prefixes included; must be &ge; 0.
 * @param length       the byte length of the node, prefixes included; must be &ge; 0.
 * @param valueOffset  the absolute byte offset of the value, right after the prefixes.
 * @param valueLength  the byte length of the value.
 * @param prefixes     the prefixes in wire order; must not be {@code null}.
 * @param displayValue the value to show; empty for a container (a node with children); must not be
 *                     {@code null}.
 * @param children     the direct children; must not be {@code null}.
 */
public record TraceNode(
        TraceNodeType type,
        Option<String> fieldId,
        int occurrence,
        Option<String> name,
        int offset,
        int length,
        int valueOffset,
        int valueLength,
        List<Prefix> prefixes,
        String displayValue,
        List<TraceNode> children
) {

    /**
     * The current trace schema version, written once per document. See
     * {@link Trace#schemaVersion()}.
     */
    public static final int SCHEMA_VERSION = 2;

    /**
     * Validates the components.
     *
     * @param type         the node type; must not be {@code null}.
     * @param fieldId      the optional field identifier text; must not be {@code null}.
     * @param occurrence   the occurrence; must be &ge; 1.
     * @param name         the optional field name; must not be {@code null}.
     * @param offset       the absolute byte offset; must be &ge; 0.
     * @param length       the byte length; must be &ge; 0.
     * @param valueOffset  {@code offset} plus the length of the prefixes.
     * @param valueLength  {@code length} minus the length of the prefixes; must be &ge; 0.
     * @param prefixes     the prefixes; must not be {@code null}.
     * @param displayValue the value to show; must not be {@code null}.
     * @param children     the direct children; must not be {@code null}.
     * @throws NullPointerException     if any reference argument is {@code null}.
     * @throws IllegalArgumentException if a number is out of its range, if the value position does
     *                                  not match the prefixes, or if a node with children has a
     *                                  non-empty {@code displayValue}.
     */
    public TraceNode {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(fieldId, "fieldId");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(prefixes, "prefixes");
        Objects.requireNonNull(displayValue, "displayValue");
        Objects.requireNonNull(children, "children");
        if (occurrence < 1) {
            throw new IllegalArgumentException("occurrence must be >= 1, got: " + occurrence);
        }
        if (offset < 0) {
            throw new IllegalArgumentException("offset must be >= 0, got: " + offset);
        }
        if (length < 0) {
            throw new IllegalArgumentException("length must be >= 0, got: " + length);
        }
        int prefixLength = prefixes.foldLeft(0, (sum, part) -> sum + part.length());
        if (valueLength < 0 || valueOffset != offset + prefixLength || valueLength != length - prefixLength) {
            throw new IllegalArgumentException(
                    "value [" + valueOffset + "+" + valueLength + "] does not follow " + prefixLength
                    + " prefix bytes of node [" + offset + "+" + length + "]");
        }
        if (!children.isEmpty() && !displayValue.isEmpty()) {
            throw new IllegalArgumentException(
                    "TraceNode invariant violated: a container node (non-empty children) must "
                    + "carry an empty displayValue, got: \"" + displayValue + "\"");
        }
        prefixes = List.ofAll(prefixes);
    }

    /**
     * Returns the prefixes in wire order.
     *
     * @return the prefixes; empty when the whole node is the value.
     */
    @Override
    public List<Prefix> prefixes() {
        return List.ofAll(prefixes);
    }

    /**
     * Creates a node of a first occurrence without a name and prefixes: the whole node is the value.
     *
     * @param type         the node type; must not be {@code null}.
     * @param fieldId      the optional field identifier text; must not be {@code null}.
     * @param offset       the absolute byte offset; must be &ge; 0.
     * @param length       the byte length; must be &ge; 0.
     * @param displayValue the value to show; must not be {@code null}.
     * @param children     the direct children; must not be {@code null}.
     */
    public TraceNode(TraceNodeType type, Option<String> fieldId, int offset, int length, String displayValue,
                     List<TraceNode> children) {
        this(type, fieldId, 1, Option.none(), offset, length, offset, length, List.empty(), displayValue, children);
    }
}
