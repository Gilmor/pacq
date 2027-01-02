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
import dev.pacq.core.PacqBuf;
import dev.pacq.core.sensitivity.FieldSensitivity;
import dev.pacq.core.sensitivity.SensitivityProjection;
import io.vavr.collection.List;
import io.vavr.control.Option;

import java.util.Objects;

/**
 * Sealed interface over the seven typed node variants that compose a parsed payment-protocol
 * message tree.
 *
 * <p>The seven permitted variants are:
 * <ol>
 *   <li>{@link DataNode} — a classified, value-carrying field.</li>
 *   <li>{@link StructureNode} — a grouping or bitmap container field.</li>
 *   <li>{@link LengthNode} — a length-prefix field.</li>
 *   <li>{@link SeparatorNode} — a field or element separator.</li>
 *   <li>{@link PaddingNode} — filler bytes.</li>
 *   <li>{@link ChecksumNode} — an integrity field (LRC / CRC / MAC).</li>
 *   <li>{@link UnknownNode} — bytes that could not be classified by the active spec.</li>
 * </ol>
 *
 * <p>Every node carries the common metadata {@link #id()}, {@link #offset()}, {@link #length()},
 * {@link #parent()}, {@link #children()}, {@link #sensitivity()}, {@link #name()} and
 * {@link #prefixes()} as record components.
 * All collection-typed
 * components use Vavr immutable collections — never JDK {@code java.util.List} or
 * {@code java.util.Optional}.
 *
 * <p><strong>Prefixes and value:</strong> a node spans its prefixes (a tag, a length, a separator)
 * and its value. {@link #prefixes()} lists the former, {@link #valueOffset()} and
 * {@link #valueLength()} give the latter. The display accessors show the value only.
 *
 * <p><strong>100% byte coverage invariant:</strong> A well-formed message tree satisfies
 * {@link #isCoverageComplete()} at every node — the prefixes and the direct children's ranges tile
 * the parent's {@code [offset, offset+length)} range with no gap. {@link #gaps()} reports any uncovered
 * sub-ranges. {@link UnknownNode} is the always-valid fallback for bytes that could not be
 * classified, ensuring no byte is silently lost.
 *
 * <p><strong>Overlap semantics:</strong> when two direct children's ranges overlap,
 * {@link #hasChildOverlap()} returns {@code true}. Overlap is treated as a spec-definition
 * defect exposed as data, not thrown as an exception at this level.
 *
 * <p><strong>Parent back-link:</strong> the {@link #parent()} component is a plain
 * {@code Option<FieldNode>} field set at construction. Real tree wiring (ensuring every child's
 * {@code parent()} points to its containing node) is performed by the parse pipeline. A node
 * created on its own has the parent it was given.
 *
 * <h2>Thread Safety</h2>
 * <p>This class is immutable and safe for concurrent use.</p>
 */
public sealed interface FieldNode
        permits DataNode, StructureNode, LengthNode, SeparatorNode,
                PaddingNode, ChecksumNode, UnknownNode {

    /**
     * Accepts a {@link FieldNodeVisitor}, dispatching to the visit method that matches this
     * node's concrete type.
     *
     * <p>This is the primary exhaustiveness mechanism for the sealed hierarchy under the
     * Java 17 baseline. Every concrete node type must implement this method by calling
     * {@code visitor.visitXxx(this)}.
     *
     * @param <R>     the return type of the visitor.
     * @param visitor the visitor; must not be {@code null}.
     * @return the result returned by the matching visit method.
     */
    <R> R accept(FieldNodeVisitor<R> visitor);

    /**
     * Returns the optional field identifier for this node.
     *
     * @return {@code Option.some(id)} when this node has a known field identifier;
     *         {@code Option.none()} for structural or unclassified nodes.
     */
    Option<FieldId> id();

    /**
     * Returns the absolute byte offset of the start of this node's range within the whole input.
     *
     * @return the offset; always &ge; 0.
     */
    int offset();

    /**
     * Returns the byte length of this node's range.
     *
     * @return the length; always &ge; 0.
     */
    int length();

    /**
     * Returns the parent node, or {@code Option.none()} when this node is the root.
     *
     * <p><strong>Snapshot semantics:</strong> the returned node is a snapshot of the containing
     * node wired by the parse pipeline — its own {@code id()}/{@code offset()}/{@code length()}/
     * {@code sensitivity()} and its own {@code parent()} (reaching all the way up to the root)
     * are all correct. It is <strong>not record-equal</strong> to the "live" containing node for
     * any internal (non-leaf) node, because the snapshot's {@code children()} were captured
     * before this node's own back-link was wired, and record equality includes {@code children}.
     * Consequently, downward navigation via {@code parent().children()} is unsupported/unwired —
     * it may not reflect the live tree. Only <em>upward</em> walks via repeated {@code parent()}
     * calls are meaningful; that is exactly what {@link #effectiveSensitivity()} does.
     *
     * @return the optional parent node.
     */
    Option<FieldNode> parent();

    /**
     * Returns the direct children of this node as an immutable Vavr {@link List}.
     *
     * @return the children; empty for leaf nodes.
     */
    List<FieldNode> children();

    /**
     * Returns this node's own declared sensitivity level.
     *
     * <p>This is the node's <em>own</em> declaration only — copied from the declaring
     * {@link dev.pacq.core.PacqSpec.Builder#censor} call at parse time. It does
     * NOT walk ancestors; {@link #effectiveSensitivity()} does. The root {@link StructureNode} and
     * every {@link UnknownNode} of a parsed tree declare {@link FieldSensitivity#none()}.
     *
     * @return the node's own declared sensitivity level; never {@code null}.
     * @see #effectiveSensitivity() for the ancestor-aware, parent-wins-resolved counterpart.
     */
    FieldSensitivity sensitivity();

    /**
     * Returns the human-readable name of this field, as declared with
     * {@code PacqSpec.Builder.name(String)}.
     *
     * @return the name, or {@code Option.none()} when the field has none.
     */
    Option<String> name();

    /**
     * Returns the prefixes at the start of this node, in wire order. They follow each other without a
     * gap.
     *
     * @return the prefixes; empty when the whole node is the value.
     */
    List<Prefix> prefixes();

    /**
     * Returns the decoded value as text, unmasked: what
     * {@link dev.pacq.core.layer.Layer#displayText(Object)} of the layer of the field returned.
     *
     * @return the text holder; {@code Option.none()} for a value without a text, by default every
     *         one that is not a {@code String}, and for a node that carries no value.
     * @apiNote returns a raw value bypassing sensitivity masking — do NOT use in log or display
     *          output.
     */
    default Option<DecodedText> rawText() {
        return Option.none();
    }

    // -----------------------------------------------------------------------
    // Derived accessors (default implementations shared by all seven records)
    // -----------------------------------------------------------------------

    /**
     * Returns the absolute byte offset at which the value starts, after the prefixes.
     *
     * @return the value offset; equal to {@link #offset()} for a node without prefixes.
     */
    default int valueOffset() {
        return offset() + prefixes().foldLeft(0, (sum, part) -> sum + part.length());
    }

    /**
     * Returns the byte length of the value, without the prefixes.
     *
     * @return the value length; always &ge; 0.
     */
    default int valueLength() {
        return endExclusive() - valueOffset();
    }

    /**
     * Returns the read-time, parent-wins-resolved sensitivity for this node.
     *
     * <p><strong>Contrast with {@link #sensitivity()}:</strong> {@code sensitivity()} returns
     * only this node's <em>own</em> declared level (default {@link FieldSensitivity#none()}),
     * with no ancestor awareness. {@code effectiveSensitivity()} is a separate, additional
     * accessor: it walks the ancestor chain {@code self -> parent() -> parent() -> ... -> root}
     * and returns the <strong>strongest</strong> (highest {@link FieldSensitivity#severityRank})
     * level found anywhere along that chain, including this node's own declaration. The two
     * accessors must never be confused: {@code sensitivity()} answers "what did this field
     * declare?"; {@code effectiveSensitivity()} answers "what protection actually applies here,
     * once ancestors are taken into account?".
     *
     * <p><strong>Parent-wins — the surprising-but-intentional case:</strong> a stronger ancestor
     * always overrides a weaker (or absent) own declaration, even when this node itself declares
     * {@link FieldSensitivity#none()} explicitly. Worked example: a deeply nested field inside a
     * {@code childFormat} envelope is explicitly censored {@code NONE}, but a remote ancestor
     * several levels up — the enclosing envelope itself — is censored {@link
     * FieldSensitivity#hidden()}. That nested field's {@code sensitivity()} still reports
     * {@code NONE} (its own declaration is unchanged), but its {@code effectiveSensitivity()}
     * reports {@code HIDDEN} — the remote ancestor wins. This is intentional parent-wins
     * behavior, not a bug: marking one envelope field {@code HIDDEN} must reliably
     * protect everything nested inside it, regardless of any descendant's own declaration.
     *
     * <p><strong>Ordering and ties:</strong> severity is compared via {@link
     * FieldSensitivity#severityRank(FieldSensitivity)}, a total order
     * {@code NONE < MASKED < CUSTOM < HIDDEN}. When two nodes in the chain tie at the same rank
     * (only observable {@code CUSTOM}-vs-{@code CUSTOM}), the <em>more-ancestral</em> node wins,
     * consistent with the "parent-wins" spirit. The winning node's actual {@link FieldSensitivity}
     * <em>instance</em> is returned — not a canonical re-derived value — so when the winner is
     * {@link FieldSensitivity.Custom}, its {@code handler()} is carried through intact.
     * {@link #displayBytes(PacqBuf)} and {@link #displayValue(PacqBuf)} apply it; this method never
     * invokes a {@code CUSTOM} handler itself.
     *
     * <p><strong>Exception:</strong> an {@link UnknownNode} is {@code HIDDEN} below a hidden node and
     * {@code MASKED} everywhere else. See {@link UnknownNode#effectiveSensitivity()}.
     *
     * <p><strong>Cost and purity:</strong> {@code O(depth)}, where {@code depth} is bounded by
     * the parser's recursion limit. It never re-parses, never allocates a new tree,
     * and never returns {@code null}. Memoization is intentionally omitted — {@link FieldNode}
     * records are immutable, so a mutable cache field would not be idiomatic here.
     *
     * @return the effective, parent-wins-resolved sensitivity; never {@code null}.
     */
    default FieldSensitivity effectiveSensitivity() {
        FieldSensitivity winner = sensitivity();
        Option<FieldNode> current = parent();
        while (current.isDefined()) {
            FieldNode ancestor = current.get();
            if (FieldSensitivity.severityRank(ancestor.sensitivity())
                    >= FieldSensitivity.severityRank(winner)) {
                winner = ancestor.sensitivity();
            }
            current = ancestor.parent();
        }
        return winner;
    }

    // -----------------------------------------------------------------------
    // Display / raw byte-and-value accessors
    // -----------------------------------------------------------------------

    /**
     * Returns this node's <strong>raw, unmasked</strong> byte slice from {@code source}: the whole
     * node, prefixes included. {@link #rawValueBytes(PacqBuf)} returns the value alone.
     *
     * <p><strong>Source-buffer contract:</strong> {@code source} must be the exact {@link
     * PacqBuf} instance originally passed to {@code PacqSpec.parse(buf)} for the tree this node
     * belongs to. Every node's {@link #offset()} in the tree of a successful or failed parse
     * is absolute with respect to that original buffer, so {@code
     * source.slice(offset(), length())} is this field's exact byte range at any depth. Passing a
     * different buffer produces meaningless or out-of-bounds results.
     *
     * <p><strong>Unsafe — contrast with {@link #displayBytes(PacqBuf)}:</strong> this accessor
     * bypasses sensitivity masking entirely; it returns exactly what is on the wire regardless of
     * {@link #sensitivity()} or {@link #effectiveSensitivity()}. Prefer {@link
     * #displayBytes(PacqBuf)} for any log, error message, or default display surface.
     *
     * @param source the exact buffer passed to {@code PacqSpec.parse}; must not be {@code null}.
     * @return a zero-copy slice view over this field's raw bytes.
     * @throws NullPointerException if {@code source} is {@code null}.
     * @apiNote returns raw bytes bypassing sensitivity masking — do NOT use in log or display
     *          output.
     */
    default PacqBuf rawBytes(PacqBuf source) {
        Objects.requireNonNull(source, "source");
        return source.slice(offset(), length());
    }

    /**
     * Returns the <strong>raw, unmasked</strong> bytes of the value, without the prefixes.
     *
     * <p>Same source-buffer contract as {@link #rawBytes(PacqBuf)}.
     *
     * @param source the exact buffer passed to {@code PacqSpec.parse}; must not be {@code null}.
     * @return a zero-copy slice view over the value.
     * @throws NullPointerException if {@code source} is {@code null}.
     * @apiNote returns raw bytes bypassing sensitivity masking — do NOT use in log or display
     *          output.
     */
    default PacqBuf rawValueBytes(PacqBuf source) {
        Objects.requireNonNull(source, "source");
        return source.slice(valueOffset(), valueLength());
    }

    /**
     * Returns the sensitivity-respecting byte projection of this field's value, gated on {@link
     * #effectiveSensitivity()} — never on the own-declaration {@link #sensitivity()} (a
     * remote {@code HIDDEN} ancestor must still mask a descendant that itself declares {@code
     * NONE}).
     *
     * <p>Only the value is projected; a prefix never reaches a mask or a handler. Tiers (see
     * {@link SensitivityProjection#projectBytes}): {@code NONE} returns the raw
     * slice unchanged; {@code MASKED} returns a same-length buffer of {@code 0x2A} bytes;
     * {@code HIDDEN} returns a fixed, content-free (zero-length) placeholder; {@code CUSTOM}
     * invokes the caller-supplied {@link FieldSensitivity.Custom#handler()} on the raw slice and
     * returns its result directly — the handler runs only when {@code CUSTOM} is the
     * effective (parent-wins-resolved) winner.
     *
     * <p>Same source-buffer contract as {@link #rawBytes(PacqBuf)}. Safe for logs, error
     * messages, and any default display surface — for a field whose {@link
     * #effectiveSensitivity()} is {@code MASKED} or {@code HIDDEN}, the returned buffer never
     * contains the raw bytes; for {@code CUSTOM} it contains what the handler returns.
     *
     * <p><strong>Container nodes:</strong> a node with children returns an empty buffer, for the
     * reason given at {@link #displayValue(PacqBuf)}.
     *
     * @param source the exact buffer passed to {@code PacqSpec.parse}; must not be {@code null}.
     * @return the masked/hidden/unchanged byte projection, per {@link #effectiveSensitivity()};
     *         an empty buffer for a node with children.
     * @throws NullPointerException if {@code source} is {@code null}.
     */
    default PacqBuf displayBytes(PacqBuf source) {
        Objects.requireNonNull(source, "source");
        if (hasChildren() || this instanceof StructureNode) {
            return PacqBuf.wrap(new byte[0]);
        }
        return SensitivityProjection.projectBytes(effectiveSensitivity(), rawValueBytes(source));
    }

    /**
     * Returns an uppercase hex rendering of the <strong>raw, unmasked</strong> bytes of this
     * field's value, without the prefixes, from {@code source}.
     *
     * <p>Same source-buffer contract as {@link #rawBytes(PacqBuf)}.
     *
     * <p><strong>Unsafe — contrast with {@link #displayValue(PacqBuf)}:</strong> this accessor
     * bypasses sensitivity masking entirely, rendering the raw wire bytes regardless of {@link
     * #sensitivity()} or {@link #effectiveSensitivity()}. Prefer {@link #displayValue(PacqBuf)}
     * for any log, error message, or default display surface.
     *
     * @param source the exact buffer passed to {@code PacqSpec.parse}; must not be {@code null}.
     * @return an uppercase hex string (no separators) of the raw bytes; empty string for a
     *         zero-length field.
     * @throws NullPointerException if {@code source} is {@code null}.
     * @apiNote returns a raw value bypassing sensitivity masking — do NOT use in log or display
     *          output.
     */
    default String rawValue(PacqBuf source) {
        Objects.requireNonNull(source, "source");
        return SensitivityProjection.projectValue(FieldSensitivity.none(), rawValueBytes(source));
    }

    /**
     * Returns the sensitivity-respecting String projection of this field's value, gated on {@link
     * #effectiveSensitivity()} — never on the own-declaration {@link #sensitivity()} (see {@link
     * #displayBytes(PacqBuf)} for the same rationale).
     *
     * <p>Only the value is projected, not the prefixes. Tiers (see {@link
     * SensitivityProjection#projectValue}): {@code NONE} renders an
     * uppercase hex string of the raw bytes; {@code MASKED} renders {@code "*"} repeated {@link
     * #valueLength()} times; {@code HIDDEN} renders the fixed placeholder token {@code "[hidden]"};
     * {@code CUSTOM} invokes the caller-supplied {@link FieldSensitivity.Custom#handler()} on the
     * raw slice and renders its result's uppercase hex — the handler runs only when
     * {@code CUSTOM} is the effective (parent-wins-resolved) winner.
     *
     * <p><strong>Container nodes:</strong> a node with children returns an empty string whatever its
     * sensitivity. Its own sensitivity says nothing about its descendants, so rendering its span
     * would show the raw bytes of a masked or hidden child. Read the leaf nodes instead. The same
     * holds for a {@link StructureNode} without children: nothing says how sensitive its bytes are.
     *
     * <p>Same source-buffer contract as {@link #rawBytes(PacqBuf)}. Safe for logs, error
     * messages, and any default display surface.
     *
     * @param source the exact buffer passed to {@code PacqSpec.parse}; must not be {@code null}.
     * @return the masked/hidden/hex-rendered text projection, per {@link #effectiveSensitivity()};
     *         an empty string for a node with children.
     * @throws NullPointerException if {@code source} is {@code null}.
     */
    default String displayValue(PacqBuf source) {
        Objects.requireNonNull(source, "source");
        if (hasChildren() || this instanceof StructureNode) {
            return "";
        }
        return SensitivityProjection.projectValue(effectiveSensitivity(), rawValueBytes(source));
    }

    /**
     * Returns the exclusive end offset of this node's range ({@code offset() + length()}).
     *
     * @return the exclusive end offset.
     */
    default int endExclusive() {
        return offset() + length();
    }

    /**
     * Returns {@code true} when this node has no direct children.
     *
     * @return {@code true} iff {@link #children()} is empty.
     */
    default boolean isLeaf() {
        return children().isEmpty();
    }

    /**
     * Returns {@code true} when this node has at least one direct child.
     *
     * @return {@code true} iff {@link #children()} is non-empty.
     */
    default boolean hasChildren() {
        return !children().isEmpty();
    }

    /**
     * Returns {@code true} when the prefixes and the direct children's byte ranges tile this node's
     * {@code [offset, offset+length)} range completely with no gap.
     *
     * <p>A leaf node (no children) trivially returns {@code true} — the node itself is the
     * covered unit.
     *
     * <p>Coverage is evaluated over <em>direct children only</em>; recursive completeness is
     * the caller's composition. Overlapping children do not create gaps (overlap is detected
     * separately via {@link #hasChildOverlap()}).
     *
     * @return {@code true} iff {@link #gaps()} is empty.
     */
    default boolean isCoverageComplete() {
        return gaps().isEmpty();
    }

    /**
     * Returns the uncovered sub-ranges within {@code [offset, offset+length)} that are covered
     * neither by the prefixes nor by any direct child's range, in ascending offset order.
     *
     * <p>Returns an empty {@link List} when {@link #isCoverageComplete()} is {@code true}.
     * Overlapping children's ranges are merged (union) before gap detection — overlap itself
     * is not a gap.
     *
     * <p>The child-containment invariant (enforced at construction) guarantees every child's
     * range lies within {@code [offset, endExclusive())}; no clamping or out-of-range child
     * can occur at runtime.
     *
     * @return an immutable Vavr {@link List} of {@link Range} records describing the gaps;
     *         empty when coverage is complete.
     */
    default List<Range> gaps() {
        List<FieldNode> sorted = children().sortBy(FieldNode::offset);
        if (sorted.isEmpty()) {
            return List.empty();
        }

        List<Range> result = List.empty();
        int cursor = valueOffset();
        int end = endExclusive();

        for (FieldNode child : sorted) {
            int childStart = child.offset();
            int childEnd = child.endExclusive();

            if (childStart > cursor) {
                // gap before this child
                result = result.append(new Range(cursor, childStart - cursor));
            }
            // advance cursor (clamp to parent end to avoid phantom negative trailing gap)
            cursor = Math.max(cursor, Math.min(childEnd, end));
        }

        // trailing gap
        if (cursor < end) {
            result = result.append(new Range(cursor, end - cursor));
        }

        return result;
    }

    /**
     * Returns {@code true} when any two direct children's byte ranges overlap, or when a child
     * reaches into the prefixes of this node.
     *
     * <p>Overlap is defined as: child A's {@code endExclusive()} is strictly greater than
     * child B's {@code offset()} (when children are sorted by offset). Overlap is a
     * spec-definition defect exposed as data, not thrown as an exception at this level.
     *
     * <p>The child-containment invariant (enforced at construction) guarantees every child's
     * range lies within {@code [offset, endExclusive())}.
     * @return {@code true} iff at least one pair of direct children has overlapping ranges.
     */
    default boolean hasChildOverlap() {
        List<FieldNode> sorted = children().sortBy(FieldNode::offset);
        if (sorted.isEmpty()) {
            return false;
        }

        int cursor = valueOffset();
        for (FieldNode child : sorted) {
            if (child.offset() < cursor) {
                return true;
            }
            cursor = Math.max(cursor, child.endExclusive());
        }
        return false;
    }
}
