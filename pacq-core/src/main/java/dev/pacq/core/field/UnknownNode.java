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
 * An unclassifiable byte-range node (UNKNOWN).
 *
 * <p>Represents bytes that could not be classified by the active spec. {@code UnknownNode} is the
 * always-valid fallback classification — no field author is ever blocked from representing
 * incidental or unrecognized bytes. The originating byte range ({@link #offset()},
 * {@link #length()}) is always preserved.
 *
 * <p><strong>Display:</strong> nothing is known about these bytes, so they can hold card data. Whatever
 * created the node, {@link #displayValue} and {@link #displayBytes} show one star per byte, and the
 * hidden placeholder under a hidden ancestor. {@link dev.pacq.core.trace.UnknownBytes#SHOWN} shows them
 * in a trace.
 *
 * <p>{@link #id()} returns {@code Option.none()} when the unclassified bytes have no known
 * field identifier.
 *
 * <h2>Thread Safety</h2>
 * <p>This class is immutable and safe for concurrent use.</p>
 *
 * @param id          the optional field identifier ({@code Option.none()} when bytes are unidentified).
 * @param offset      the absolute byte offset of this node; must be &ge; 0.
 * @param length      the byte length of this node; must be &ge; 0.
 * @param parent      the optional parent node.
 * @param children    the direct children as an immutable Vavr {@link List}.
 * @param sensitivity the node's own declared sensitivity level; {@link FieldSensitivity#none()}
 *                    in a parsed tree. {@link #effectiveSensitivity()} is at least masked whatever
 *                    it is.
 * @param name        the optional human-readable field name.
 * @param prefixes    the prefixes at the start of the node, in wire order; empty when the
 *                    node has none.
 */
public record UnknownNode(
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
    public UnknownNode {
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
    public UnknownNode(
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
    public UnknownNode(
            Option<FieldId> id, int offset, int length, Option<FieldNode> parent, List<FieldNode> children,
            FieldSensitivity sensitivity) {
        this(id, offset, length, parent, children, sensitivity, Option.none(), List.empty());
    }

    @Override
    public List<Prefix> prefixes() {
        return List.ofAll(prefixes);
    }

    /**
     * Returns {@link FieldSensitivity#hidden()} when this node or an ancestor is hidden, else
     * {@link FieldSensitivity#masked()}. A custom level never applies: its handler is written for the
     * whole value of its field, so it could show a part of one in clear.
     *
     * @return the effective sensitivity, masked or hidden; never {@code null}.
     */
    @Override
    public FieldSensitivity effectiveSensitivity() {
        return FieldNode.super.effectiveSensitivity() == FieldSensitivity.hidden()
                ? FieldSensitivity.hidden()
                : FieldSensitivity.masked();
    }

    @Override
    public String toString() {
        return NodeText.of(this);
    }

    @Override
    public <R> R accept(FieldNodeVisitor<R> visitor) {
        return visitor.visitUnknown(this);
    }

    /**
     * Creates an unidentified {@link UnknownNode} with no parent and no children.
     *
     * <p>This is the canonical factory for the always-valid fallback classification. The
     * {@code id} component is set to {@code Option.none()}.
     *
     * @param offset the absolute byte offset of the unclassified range; must be &ge; 0.
     * @param length the byte length of the unclassified range; must be &ge; 0.
     * @return a new {@link UnknownNode} with {@code id == Option.none()}.
     * @throws IllegalArgumentException if {@code offset} or {@code length} is negative.
     */
    public static UnknownNode of(int offset, int length) {
        return new UnknownNode(Option.none(), offset, length, Option.none(), List.empty());
    }
}
