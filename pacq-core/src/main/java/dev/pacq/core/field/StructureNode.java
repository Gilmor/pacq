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

import dev.pacq.core.FieldId;
import dev.pacq.core.sensitivity.FieldSensitivity;
import io.vavr.collection.List;
import io.vavr.control.Option;

import java.util.Objects;

/**
 * A grouping or bitmap container field node (STRUCTURE).
 *
 * <p>Represents a field that aggregates child fields, such as an ISO 8583 bitmap
 * or a TLV constructed data object that contains nested TLV primitives.
 *
 * <h2>Thread Safety</h2>
 * <p>This class is immutable and safe for concurrent use.</p>
 *
 * @param id          the optional field identifier.
 * @param offset      the absolute byte offset of this node; must be &ge; 0.
 * @param length      the byte length of this node; must be &ge; 0.
 * @param parent      the optional parent node.
 * @param children    the direct children as an immutable Vavr {@link List}.
 * @param sensitivity the node's own declared sensitivity level; must not be {@code null}.
 * @param name        the optional human-readable field name.
 * @param prefixes    the prefixes at the start of the node, in wire order; empty when the
 *                    node has none.
 */
public record StructureNode(
        Option<FieldId> id,
        int offset,
        int length,
        Option<FieldNode> parent,
        List<FieldNode> children,
        FieldSensitivity sensitivity,
        Option<String> name,
        List<Prefix> prefixes
) implements FieldNode {

    /**
     * Compact constructor — validates non-null collections and non-negative dimensions.
     *
     * @param id          the optional field identifier; must not be {@code null}.
     * @param offset      the absolute byte offset; must be &ge; 0.
     * @param length      the byte length; must be &ge; 0.
     * @param parent      the optional parent node; must not be {@code null}.
     * @param children    the direct children; must not be {@code null}.
     * @param sensitivity the declared sensitivity level; must not be {@code null}.
     * @param name        the optional field name; must not be {@code null}.
     * @param prefixes    the prefixes in wire order; must not be {@code null}.
     * @throws NullPointerException     if any reference argument is {@code null}.
     * @throws IllegalArgumentException if {@code offset} or {@code length} is negative, or if
     *                                  {@code prefixes} do not follow each other from its start.
     */
    public StructureNode {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(parent, "parent");
        Objects.requireNonNull(children, "children");
        Objects.requireNonNull(sensitivity, "sensitivity");
        Objects.requireNonNull(name, "name");
        if (offset < 0) {
            throw new IllegalArgumentException("offset must be >= 0, got: " + offset);
        }
        if (length < 0) {
            throw new IllegalArgumentException("length must be >= 0, got: " + length);
        }
        if ((long) offset + length > Integer.MAX_VALUE) {
            throw new IllegalArgumentException(
                    "offset + length overflows int: offset=" + offset + ", length=" + length);
        }
        int endExcl = offset + length;
        children.forEach(c -> {
            Objects.requireNonNull(c, "children element");
            if (c.offset() < offset || c.endExclusive() > endExcl) {
                throw new IllegalArgumentException(
                        "child range [" + c.offset() + "," + c.endExclusive()
                        + ") lies outside parent range [" + offset + "," + endExcl + ")");
            }
        });
        Prefix.requireContiguous(prefixes, offset, endExcl);
        prefixes = List.ofAll(prefixes);
    }

    /**
     * Creates a node without a name and prefixes, with {@link #sensitivity()} set to
     * {@link FieldSensitivity#none()}.
     *
     * @param id       the optional field identifier; must not be {@code null}.
     * @param offset   the absolute byte offset; must be &ge; 0.
     * @param length   the byte length; must be &ge; 0.
     * @param parent   the optional parent node; must not be {@code null}.
     * @param children the direct children; must not be {@code null}.
     */
    public StructureNode(
            Option<FieldId> id, int offset, int length, Option<FieldNode> parent, List<FieldNode> children) {
        this(id, offset, length, parent, children, FieldSensitivity.none());
    }

    /**
     * Creates a node with a sensitivity level but without a name and prefixes.
     *
     * @param id          the optional field identifier; must not be {@code null}.
     * @param offset      the absolute byte offset; must be &ge; 0.
     * @param length      the byte length; must be &ge; 0.
     * @param parent      the optional parent node; must not be {@code null}.
     * @param children    the direct children; must not be {@code null}.
     * @param sensitivity the declared sensitivity level; must not be {@code null}.
     */
    public StructureNode(
            Option<FieldId> id, int offset, int length, Option<FieldNode> parent, List<FieldNode> children,
            FieldSensitivity sensitivity) {
        this(id, offset, length, parent, children, sensitivity, Option.none(), List.empty());
    }

    @Override
    public List<Prefix> prefixes() {
        return List.ofAll(prefixes);
    }

    @Override
    public String toString() {
        return NodeText.of(this);
    }

    @Override
    public <R> R accept(FieldNodeVisitor<R> visitor) {
        return visitor.visitStructure(this);
    }

    /**
     * Creates a {@link StructureNode} with the given children, no parent, and no field identifier.
     *
     * @param offset   the absolute byte offset; must be &ge; 0.
     * @param length   the byte length; must be &ge; 0.
     * @param children the direct children; must not be {@code null}.
     * @return a new {@link StructureNode}.
     * @throws NullPointerException     if {@code children} is {@code null}.
     * @throws IllegalArgumentException if {@code offset} or {@code length} is negative.
     */
    public static StructureNode of(int offset, int length, List<FieldNode> children) {
        Objects.requireNonNull(children, "children");
        return new StructureNode(Option.none(), offset, length, Option.none(), children);
    }

    /**
     * Creates a leaf {@link StructureNode} with no parent, no children, and no field identifier.
     *
     * @param offset the absolute byte offset; must be &ge; 0.
     * @param length the byte length; must be &ge; 0.
     * @return a new leaf {@link StructureNode}.
     * @throws IllegalArgumentException if {@code offset} or {@code length} is negative.
     */
    public static StructureNode leaf(int offset, int length) {
        return new StructureNode(Option.none(), offset, length, Option.none(), List.empty());
    }
}
