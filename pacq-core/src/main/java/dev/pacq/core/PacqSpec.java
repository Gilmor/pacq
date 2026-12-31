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
package dev.pacq.core;

import cz.gil.outcome.Outcome;
import dev.pacq.core.field.ChecksumNode;
import dev.pacq.core.field.DataNode;
import dev.pacq.core.field.DecodedText;
import dev.pacq.core.field.FieldNode;
import dev.pacq.core.field.FieldNodeVisitor;
import dev.pacq.core.field.LengthNode;
import dev.pacq.core.field.NodeKind;
import dev.pacq.core.field.PaddingNode;
import dev.pacq.core.field.Prefix;
import dev.pacq.core.field.PrefixKind;
import dev.pacq.core.field.SeparatorNode;
import dev.pacq.core.field.StructureNode;
import dev.pacq.core.field.UnknownNode;
import dev.pacq.core.layer.Layer;
import dev.pacq.core.layer.ParseCtx;
import dev.pacq.core.layer.PrefixPart;
import dev.pacq.core.layer.PrefixWriter;
import dev.pacq.core.layer.PrefixedLayer;
import dev.pacq.core.layer.SerCtx;
import dev.pacq.core.outcome.PacqError;
import dev.pacq.core.outcome.ParseError;
import dev.pacq.core.outcome.SerializationError;
import dev.pacq.core.sensitivity.FieldSensitivity;
import io.vavr.Lazy;
import io.vavr.collection.List;
import io.vavr.control.Option;
import org.jspecify.annotations.NullMarked;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.IntFunction;

/**
 * An immutable, thread-safe, declaratively built specification for a binary-protocol field layout.
 *
 * <p>Instances are created exclusively via the static factory {@link #builder(Object)}; no
 * public constructor is provided. Each call to {@link Builder#withField(FieldKey, Layer)}
 * mirrors one row in a vendor spec table, binding a {@link FieldKey} (which carries a
 * {@link FieldId}) to a composed {@link Layer}{@code <PacqBuf, ?>} that drives both parse and
 * serialize for that field. Calling {@link Builder#build()} produces the immutable
 * {@code PacqSpec} instance.
 *
 * <p><strong>Parse pipeline.</strong> {@link #parse(PacqBuf)} drives a single forward pass over
 * the declared fields, threading the {@link PacqBuf} reader index through each field's
 * {@link Layer}. On success it returns a {@link ParseResult} carrying:
 * <ul>
 *   <li>a coverage-complete root {@link dev.pacq.core.field.StructureNode} tree with one node per
 *       declared field, of the declared {@link NodeKind}, plus an
 *       {@link dev.pacq.core.field.UnknownNode} for bytes nobody declared; and</li>
 *   <li>a {@link Message}{@code <S>} with the decoded field values.</li>
 * </ul>
 * On failure the result carries the nodes parsed so far and a
 * {@link ParseError} with the absolute byte offset.
 *
 * <p><strong>100% byte coverage.</strong> The root spans the whole readable input on success and on
 * failure. The bytes after the last parsed node are one {@link UnknownNode}, so no byte is
 * silently dropped. Such a node, and one of {@link Builder#withUnknown}, displays stars: its bytes can
 * be a PAN or a track that was not read or not declared. A test environment can show them with
 * {@link dev.pacq.core.trace.UnknownBytes#SHOWN}.
 *
 * <p><strong>Never-throw invariant for data errors.</strong> {@link #parse(PacqBuf)}
 * never throws on malformed input. A field-decode failure is always returned as a
 * {@link ParseResult} with {@link ParseResult#isFailure()} {@code == true}. Only programmer
 * errors throw, such as a {@code null} argument, or a layer that returns a {@code null} value or moves
 * the reader index back.
 *
 * <p><strong>Programmer errors throw OUTSIDE lambdas.</strong> The pipeline uses an
 * explicit imperative loop over declared fields, so all control flow — including any
 * invariant-violation throws — stays outside {@code flatMap}/{@code map}/{@code fold} lambdas.
 * This prevents the Outcome library from swallowing programmer-error
 * {@link RuntimeException}s as {@code Outcome.failure} instances.
 *
 * <h2>Thread Safety</h2>
 * <p>This class is <strong>immutable</strong> after {@link Builder#build()} returns. All internal
 * field descriptors are held in a Vavr {@link io.vavr.collection.List} (immutable). After safe
 * publication (e.g., storing the built instance in a {@code final} field or via any
 * happens-before edge), any number of threads may call {@link #parse(PacqBuf)} concurrently
 * without external synchronisation — each invocation allocates its own per-parse mutable state
 * (buffer reader index, node accumulator, field-value map) and shares NO mutable state with
 * other parse invocations or with the {@code PacqSpec} itself. The {@link Builder} is
 * <em>not</em> thread-safe; configure it on a single thread and discard it after
 * {@link Builder#build()} returns.</p>
 *
 * @param <S> the specification type that scopes field registration (phantom — not reified at
 *            runtime). Unused at runtime; enforces compile-time field-access discipline via
 *            {@link FieldKey}{@code <S, T>}.
 */
@NullMarked
public final class PacqSpec<S> {

    /** The nesting depth a spec allows unless {@link Builder#withDepthLimit(int)} says otherwise. */
    private static final int DEFAULT_DEPTH_LIMIT = 100;

    /** The declared fields and unknown ranges in wire order. */
    private final List<Entry> entries;

    /** How the scan that built this spec failed; none when the entries describe the whole input. */
    private final Option<ScanEnd> scanEnd;

    /**
     * Ordered list of recomputation hooks declared via {@link Builder#withRecomputation}.
     * Immutable after construction; empty when no hooks are registered.
     */
    private final List<RecomputeHook<S>> recomputeHooks;

    /**
     * The maximum {@code childFormat} recursion depth permitted for this spec, configured via
     * {@link Builder#withDepthLimit(int)} (default 100). A parse or a serialize descending
     * into a {@code childFormat} field at a depth that would exceed this bound fails as a
     * {@code RECURSION_LIMIT_EXCEEDED} data error rather than recursing further.
     */
    private final int depthLimit;

    private PacqSpec(List<Entry> entries, Option<ScanEnd> scanEnd, List<RecomputeHook<S>> recomputeHooks,
                     int depthLimit) {
        this.entries = entries;
        this.scanEnd = scanEnd;
        this.recomputeHooks = recomputeHooks;
        this.depthLimit = depthLimit;
    }

    // -----------------------------------------------------------------------
    // Static factory
    // -----------------------------------------------------------------------

    /**
     * Creates a new, empty {@code Builder} scoped to {@code spec}.
     *
     * <p>The {@code spec} instance defines the scope for field-ID collision detection (via
     * {@link FieldKeyRegistry#register}): two distinct {@link FieldKey} instances carrying the
     * same {@link FieldId} in scope {@code spec} will throw {@link IllegalStateException} from
     * {@link Builder#withField}.
     *
     * @param <S>  the specification type.
     * @param spec the specification instance scoping this builder; must not be {@code null}.
     *             Must have stable {@code equals}/{@code hashCode} — singleton or {@code enum}
     *             constants are the safest choice.
     * @return a fresh, empty {@code Builder<S>}.
     * @throws NullPointerException if {@code spec} is {@code null}.
     */
    public static <S> Builder<S> builder(S spec) {
        Objects.requireNonNull(spec, "spec");
        return new Builder<>(spec);
    }

    // -----------------------------------------------------------------------
    // Parse pipeline
    // -----------------------------------------------------------------------

    /**
     * Parses {@code buf} against the declared field layout and returns a {@link ParseResult}.
     *
     * <p><strong>Success path:</strong> all declared fields are consumed in order, each
     * advancing the {@link PacqBuf} reader index. Any remaining bytes are wrapped in an
     * {@link UnknownNode} child. The result is a coverage-complete root
     * {@link dev.pacq.core.field.StructureNode} ({@code isCoverageComplete() == true}) plus a
     * {@link Message}{@code <S>} with the decoded field values.
     *
     * <p><strong>Failure path:</strong> when a field's {@link Layer#parse(Object, ParseCtx)}
     * returns {@code Outcome.failure}, parsing stops at that field. The result carries all nodes
     * parsed before the failure, one {@link UnknownNode} with the bytes from the failed
     * field onward, and the {@link ParseError}. The same holds inside a {@code childFormat} field:
     * its node spans the whole field and keeps what was read of it.
     *
     * <p>A spec that ends with {@link Builder#failWith} or {@link Builder#failAtUnknown}
     * parses its declared fields first and then fails.
     *
     * <p><strong>Safety:</strong> the loop is bounded by the declared field count;
     * adversarial/truncated/empty input fails fast at the first short read without
     * OOM or unbounded processing.
     *
     * <p><strong>Programmer errors:</strong> a {@code null} {@code buf} throws before the parse
     * starts. A layer that returns a {@code null} value or moves the reader index back throws at its
     * field.
     *
     * <p>For a printable tree of the result see
     * {@link dev.pacq.core.trace.Trace#of(ParseResult, PacqBuf)}.
     *
     * @param buf the input buffer; must not be {@code null}. The buffer is consumed in-place —
     *            the caller must not share it across threads or reuse it during this call.
     * @return a {@link ParseResult} carrying the full tree + message on success, or the tree read
     *         so far + {@link ParseError} on failure. Never {@code null}; never throws on bad data.
     * @throws NullPointerException if {@code buf} is {@code null}, or if a layer returns a
     *         {@code null} value.
     * @throws IllegalStateException if a layer moves the reader index back.
     */
    public ParseResult<S> parse(PacqBuf buf) {
        Objects.requireNonNull(buf, "buf");
        return parse(buf, 1);
    }

    /**
     * Package-private depth-threaded parse entry point consumed by the {@code childFormat}
     * recursive descent.
     *
     * <p>{@link #parse(PacqBuf)} delegates here with {@code depth = 1}. Each {@code childFormat}
     * descent calls {@code childSpec.parse(slice, depth + 1)}. When {@code depth} would exceed
     * this spec's {@link #depthLimit}, the descent does not recurse and yields a data-error
     * carrying the stable token {@code RECURSION_LIMIT_EXCEEDED} instead of throwing —
     * arbitrarily deep adversarial input degrades to a data error, never a
     * {@link StackOverflowError}.
     *
     * @param buf   the input buffer (or {@code childFormat} slice); must not be {@code null}.
     * @param depth the 1-based recursion depth of this parse invocation.
     * @return a {@link ParseResult} carrying the full tree + message on success, or the partial
     *         tree + {@link ParseError} on failure. Never {@code null}; never throws on bad data.
     * @throws NullPointerException if {@code buf} is {@code null}.
     */
    ParseResult<S> parse(PacqBuf buf, int depth) {
        Objects.requireNonNull(buf, "buf");

        // The root starts where the caller's reader index is, not at 0: nodes carry the absolute
        // offsets of this buffer. A childFormat slice always starts at 0.
        int baseOffset = buf.readerIndex();
        int inputEnd = buf.writerIndex();

        // Per-parse mutable accumulators (all local — no shared state modified here).
        java.util.List<FieldNode> nodes = new ArrayList<>(entries.size() + 1);
        Map<FieldId, Lazy<Object>> fieldValues = new LinkedHashMap<>(entries.size() * 2);

        // Imperative loop — NO flatMap/map/fold lambdas — so that programmer-error exceptions are
        // not swallowed by Outcome.
        for (Entry entry : entries) {
            Option<ParseError> error = entry instanceof FieldDescriptor descriptor
                    ? parseField(descriptor, buf, depth, nodes, fieldValues)
                    : parseUnknown((UnknownRange) entry, buf, nodes);
            if (error.isDefined()) {
                return ParseResult.failure(buildRoot(nodes, baseOffset, inputEnd, depth), error.get());
            }
        }

        if (scanEnd.isDefined()) {
            return ParseResult.failure(buildRoot(nodes, baseOffset, inputEnd, depth),
                    scanEnd.get().errorAt().apply(buf.readerIndex()));
        }
        return ParseResult.success(buildRoot(nodes, baseOffset, inputEnd, depth), new Message<>(fieldValues));
    }

    /**
     * Parses one declared field: skips its declared prefixes, then runs its layer or child spec.
     *
     * @param descriptor  the field.
     * @param buf         the buffer, positioned at the start of the field.
     * @param depth       the recursion depth of this parse.
     * @param nodes       the nodes so far; the node of this field is appended.
     * @param fieldValues the values so far; the value of this field is added.
     * @return the error, or none on success. A failed {@code childFormat} field still appends a
     *         node, with what was read of it.
     */
    private Option<ParseError> parseField(FieldDescriptor descriptor, PacqBuf buf, int depth,
                                          java.util.List<FieldNode> nodes, Map<FieldId, Lazy<Object>> fieldValues) {
        int startOffset = buf.readerIndex();
        long prefixLength = descriptor.prefixLength();
        if (prefixLength > buf.readableBytes()) {
            return Option.some(ParseError.of(startOffset,
                    prefixLength + " prefix bytes of field " + label(descriptor.fieldId()),
                    buf.readableBytes() + " readable"));
        }
        buf.readerIndex(startOffset + (int) prefixLength);
        return descriptor.childFormat().isDefined()
                ? parseChild(descriptor, descriptor.childFormat().get(), buf, depth, startOffset, nodes, fieldValues)
                : parseValue(descriptor, buf, startOffset, nodes, fieldValues);
    }

    private static Option<ParseError> parseValue(FieldDescriptor descriptor, PacqBuf buf, int startOffset,
                                                 java.util.List<FieldNode> nodes,
                                                 Map<FieldId, Lazy<Object>> fieldValues) {
        int contentStart = buf.readerIndex();
        @SuppressWarnings("unchecked")
        Layer<PacqBuf, Object> layer = (Layer<PacqBuf, Object>) descriptor.layer().get();
        Outcome<Object> result = layer.parse(buf, ParseCtx.at(contentStart));

        if (result.isFailure()) {
            cz.gil.outcome.Cause cause = result.causeOption().get();
            return Option.some(cause instanceof ParseError parseError
                    ? parseError
                    : ParseError.of(contentStart, "valid field bytes", "layer failure: " + cause.message()));
        }

        // A null value would surface as an NPE deep in Message.get() with no context.
        Object value = Objects.requireNonNull(result.get(),
                () -> "layer produced a null decoded value for field: " + label(descriptor.fieldId()));
        int endOffset = buf.readerIndex();
        if (endOffset < contentStart) {
            throw new IllegalStateException(
                    "the layer of field " + label(descriptor.fieldId()) + " moved the reader index back from "
                    + contentStart + " to " + endOffset + ". This is a programmer error, not malformed data.");
        }

        List<PrefixPart> parts = layer instanceof PrefixedLayer<Object> prefixed
                ? prefixed.prefixes(buf.slice(startOffset, endOffset - startOffset))
                : descriptor.prefixes().map(DeclaredPrefix::part);
        nodes.add(valueNode(descriptor, startOffset, endOffset - startOffset, prefixesAt(startOffset, parts),
                value instanceof String text ? Option.some(DecodedText.of(text)) : Option.none()));
        fieldValues.put(descriptor.fieldId(), Lazy.of(() -> value));
        return Option.none();
    }

    private static FieldNode valueNode(FieldDescriptor descriptor, int offset, int length, List<Prefix> prefixes,
                                       Option<DecodedText> text) {
        Option<FieldId> id = Option.some(descriptor.fieldId());
        Option<String> name = descriptor.name();
        FieldSensitivity sensitivity = descriptor.sensitivity();
        return switch (descriptor.kind()) {
            case DATA -> new DataNode(
                    id, offset, length, Option.none(), List.empty(), sensitivity, name, prefixes, text);
            case SEPARATOR -> new SeparatorNode(
                    id, offset, length, Option.none(), List.empty(), sensitivity, name, prefixes, text);
            case CHECKSUM -> new ChecksumNode(
                    id, offset, length, Option.none(), List.empty(), sensitivity, name, prefixes, text);
            case PADDING -> new PaddingNode(
                    id, offset, length, Option.none(), List.empty(), sensitivity, name, prefixes, text);
        };
    }

    private static List<Prefix> prefixesAt(int startOffset, List<PrefixPart> parts) {
        List<Prefix> prefixes = List.empty();
        int offset = startOffset;
        for (PrefixPart part : parts) {
            prefixes = prefixes.append(new Prefix(part.kind(), offset, part.length()));
            offset += part.length();
        }
        return prefixes;
    }

    private static Option<ParseError> parseUnknown(UnknownRange unknown, PacqBuf buf,
                                                   java.util.List<FieldNode> nodes) {
        int startOffset = buf.readerIndex();
        if (unknown.length() > buf.readableBytes()) {
            return Option.some(ParseError.of(
                    startOffset, unknown.length() + " unknown bytes", buf.readableBytes() + " readable"));
        }
        nodes.add(UnknownNode.of(startOffset, unknown.length()));
        buf.readerIndex(startOffset + unknown.length());
        return Option.none();
    }

    /**
     * Parses the content of a {@code childFormat} field with its child spec and grafts the child's
     * tree, complete or partial, into the field's node.
     *
     * <p>The errors of this method carry the start of the content, which is the start of the field
     * when it has no prefixes.
     *
     * @param descriptor  the field.
     * @param cf          the length of the content and the child spec.
     * @param buf         the parent buffer, positioned after the prefixes of the field.
     * @param depth       the parent parse's recursion depth.
     * @param startOffset the offset at which the field begins, prefixes included.
     * @param nodes       the nodes so far (mutated).
     * @param fieldValues the values so far (mutated on success).
     * @return the error, or none on success.
     */
    private Option<ParseError> parseChild(FieldDescriptor descriptor, ChildFormat cf, PacqBuf buf, int depth,
                                          int startOffset, java.util.List<FieldNode> nodes,
                                          Map<FieldId, Lazy<Object>> fieldValues) {
        int contentStart = buf.readerIndex();

        // Depth-limit check BEFORE slicing/recursing — a spec chain nested deeper than
        // depthLimit degrades to a data error, never a StackOverflowError.
        if (depth >= depthLimit) {
            return Option.some(ParseError.of(
                    "Parse error at byte " + contentStart + ": RECURSION_LIMIT_EXCEEDED (depth limit "
                    + depthLimit + " exceeded)",
                    contentStart, "RECURSION_LIMIT_EXCEEDED", "nesting depth > " + depthLimit));
        }

        // Bounds check BEFORE slicing: a truncated buffer is a data error, while buf.slice() would
        // throw IndexOutOfBoundsException.
        if (cf.byteLength() > buf.readableBytes()) {
            return Option.some(ParseError.of(
                    "Parse error at byte " + contentStart + ": childFormat field "
                    + label(descriptor.fieldId()) + " declares " + cf.byteLength()
                    + " bytes but only " + buf.readableBytes() + " remain",
                    contentStart, cf.byteLength() + " bytes available", buf.readableBytes() + " bytes remaining"));
        }

        // Zero-copy slice with its own reader index 0, so the child tree's offsets are relative to
        // the start of the content.
        PacqBuf slice = buf.slice(contentStart, cf.byteLength());
        // Unchecked: the parent spec S has no static relationship to the child spec CS.
        @SuppressWarnings("unchecked")
        PacqSpec<Object> childSpec = (PacqSpec<Object>) cf.childSpec();
        ParseResult<Object> childResult = childSpec.parse(slice, depth + 1);
        // The field occupies exactly the declared bytes whatever the child made of them.
        buf.readerIndex(contentStart + cf.byteLength());

        // The child root covers its whole slice on success and on failure, so its children, shifted,
        // cover the content of this node.
        nodes.add(new StructureNode(
                Option.some(descriptor.fieldId()), startOffset, contentStart - startOffset + cf.byteLength(),
                Option.none(), shift(childResult.rootNode(), contentStart).children(), descriptor.sensitivity(),
                descriptor.name(), prefixesAt(startOffset, descriptor.prefixes().map(DeclaredPrefix::part))));

        if (childResult.isFailure()) {
            ParseError childError = rebase(childResult.error().get(), contentStart);
            return Option.some(new ParseError(
                    "childFormat field " + label(descriptor.fieldId())
                    + " failed to parse: " + childError.message(),
                    contentStart, "valid childFormat bytes", "child parse failure",
                    List.of(childError)));
        }

        // get(childFormatKey) / navigate / flatMap all flow through this slot.
        Message<Object> nestedMessage = childResult.message().get();
        fieldValues.put(descriptor.fieldId(), Lazy.of(() -> nestedMessage));
        return Option.none();
    }

    private static String label(FieldId id) {
        return id.occurrence() == 1 ? id.asText() : id.asText() + " (occurrence " + id.occurrence() + ")";
    }

    /**
     * Returns a deep copy of {@code node} with every offset, prefixes included, shifted by
     * {@code +delta}. The {@code parent} back-links are left out; {@link #wireParent} sets them once
     * for the whole tree.
     */
    private static FieldNode shift(FieldNode node, int delta) {
        return copy(node, delta, Option.none(), node.children().map(child -> shift(child, delta)));
    }

    /**
     * Copies {@code node} with another position, parent and children and keeps every other component.
     * This is the only place that rebuilds a node, so a new component has to be added only here.
     */
    private static FieldNode copy(FieldNode node, int delta, Option<FieldNode> parent, List<FieldNode> children) {
        List<Prefix> prefixes = delta == 0
                ? node.prefixes()
                : node.prefixes().map(part -> new Prefix(part.kind(), part.offset() + delta, part.length()));
        return node.accept(new FieldNodeVisitor<FieldNode>() {
            @Override
            public FieldNode visitData(DataNode n) {
                return new DataNode(n.id(), n.offset() + delta, n.length(), parent, children, n.sensitivity(),
                        n.name(), prefixes, n.rawText());
            }

            @Override
            public FieldNode visitStructure(StructureNode n) {
                return new StructureNode(n.id(), n.offset() + delta, n.length(), parent, children, n.sensitivity(),
                        n.name(), prefixes);
            }

            @Override
            public FieldNode visitLength(LengthNode n) {
                return new LengthNode(n.id(), n.offset() + delta, n.length(), parent, children, n.sensitivity(),
                        n.name(), prefixes, n.rawText());
            }

            @Override
            public FieldNode visitSeparator(SeparatorNode n) {
                return new SeparatorNode(n.id(), n.offset() + delta, n.length(), parent, children, n.sensitivity(),
                        n.name(), prefixes, n.rawText());
            }

            @Override
            public FieldNode visitPadding(PaddingNode n) {
                return new PaddingNode(n.id(), n.offset() + delta, n.length(), parent, children, n.sensitivity(),
                        n.name(), prefixes, n.rawText());
            }

            @Override
            public FieldNode visitChecksum(ChecksumNode n) {
                return new ChecksumNode(n.id(), n.offset() + delta, n.length(), parent, children, n.sensitivity(),
                        n.name(), prefixes, n.rawText());
            }

            @Override
            public FieldNode visitUnknown(UnknownNode n) {
                return new UnknownNode(n.id(), n.offset() + delta, n.length(), parent, children, n.sensitivity(),
                        n.name(), prefixes);
            }
        });
    }

    /**
     * Returns a copy of {@code error} with its {@code byteOffset} and the one of every
     * {@link ParseError} below it in {@code causes()} shifted by {@code +delta}, so that a failure
     * any number of {@code childFormat} levels deep reports offsets absolute to the outermost buffer.
     *
     * <p>The offset is also part of the auto-derived message text of {@link ParseError#of(int, String,
     * String)}, and a {@code childFormat} error repeats the text of its first cause. Both are
     * rewritten; any other message text is kept.
     *
     * @param error the error with slice-relative offsets.
     * @param delta the absolute offset at which the slice starts.
     * @return the error with every offset shifted.
     */
    private static ParseError rebase(ParseError error, int delta) {
        List<PacqError> causes = error.causes().map(
                cause -> cause instanceof ParseError nested ? rebase(nested, delta) : cause);
        int newOffset = error.byteOffset() + delta;
        String message = error.message();
        String derivedPrefix = "Parse error at byte " + error.byteOffset() + ":";
        if (message.startsWith(derivedPrefix)) {
            message = "Parse error at byte " + newOffset + ":" + message.substring(derivedPrefix.length());
        } else if (error.causes().nonEmpty() && message.endsWith(error.causes().head().message())) {
            message = message.substring(0, message.length() - error.causes().head().message().length())
                    + causes.head().message();
        }
        return new ParseError(message, newOffset, error.expected(), error.observed(), causes);
    }

    // -----------------------------------------------------------------------
    // Serialize pipeline
    // -----------------------------------------------------------------------

    /**
     * Serializes {@code message} back to wire bytes by walking the declared field descriptors
     * in declared (= wire) order, encoding each field's current value via its bound
     * {@link Layer#serialize(Object, dev.pacq.core.layer.SerCtx)}, and concatenating the
     * per-field byte chunks into a single freshly allocated {@code byte[]}.
     *
     * <p><strong>Recomputation hooks:</strong> before field encoding
     * begins, all {@link RecomputeHook}s registered via {@link Builder#withRecomputation} are
     * folded over {@code message} in registration order, producing an effective message whose
     * derived fields (e.g. a length prefix) already reflect the current content of the fields
     * they depend on. With no hooks registered the effective message is {@code message} itself
     * and behaviour is unchanged.
     *
     * <p><strong>Byte-identity.</strong> For a message obtained from an unmodified,
     * fully-covered {@link #parse(PacqBuf)} (no {@link UnknownNode} filler), serializing
     * reproduces the exact original input bytes: each field's stored value is exactly what
     * {@link Layer#parse} produced from its slice of the input, and {@link Layer#serialize} is
     * the exact inverse of {@link Layer#parse}, so
     * concatenating the fields in declared order reproduces the input. Bytes that were
     * classified as an {@link UnknownNode} at parse time are NOT held in the {@link Message} and
     * therefore CANNOT be reproduced by this method — byte-identity is guaranteed only for
     * messages whose declared fields fully account for the original input
     * ({@code rootNode().isCoverageComplete()} on the originating {@link ParseResult}).
     * This {@link UnknownNode} limitation applies recursively: for a {@code childFormat} field
     * (see {@link Builder#withChildFormat}), the nested {@link Message} is serialized via
     * a recursive call to {@code childSpec.serialize}, so any {@link UnknownNode} filler at ANY
     * nesting level — the top level or any descendant {@code childFormat} boundary — breaks
     * byte-identity for that level and every ancestor level whose bytes depend on it.
     *
     * <p><strong>Prefixes:</strong> for a field with {@link Builder#prefix(PrefixKind, int, PrefixWriter)}
     * the value or child is encoded first, then each writer gets its length and the prefixes are put in
     * front of it in wire order. A prefix declared without a writer is a {@link SerializationError}.
     *
     * <p><strong>Read-only specs:</strong> a spec with {@link Builder#withUnknown},
     * {@link Builder#failWith} or {@link Builder#failAtUnknown} describes bytes a message
     * does not hold, so serializing it returns a {@link SerializationError}.
     *
     * <p><strong>Nothing is left out silently:</strong> a value under an id this spec does not declare,
     * another occurrence of a declared field included, is a {@link SerializationError}. It names the
     * field and its occurrence and does not contain the value, which is not read for the check. The
     * check looks at the message the recomputation hooks return. A nested message is checked by its
     * child spec in the same way.
     *
     * <p><strong>Nesting:</strong> the depth limit of {@link Builder#withDepthLimit(int)} holds for
     * serialize as it does for parse, counted the same way: the message itself is level 1. A deeper
     * message is a {@link SerializationError} that names the limit, never a {@link StackOverflowError}.
     *
     * <p><strong>Never-throw invariant for data errors:</strong> a declared field
     * absent from {@code message} ({@link Message#navigate(FieldId...)} returns
     * {@link Option#none()}), or a field value that its bound {@link Layer#serialize} rejects,
     * is returned as {@code Outcome.failure(SerializationError)} — this method never throws on
     * bad data, and never emits partial bytes as a success. The error of a nested message carries the
     * error of its child spec in {@link SerializationError#causes()}. Only programmer errors throw, such as a
     * {@code null} {@code message}, a hook that returns {@code null}, or a value of a wrong type.
     *
     * <p><strong>Empty spec:</strong> a spec with no declared fields serializes an empty message to
     * {@code Outcome.success(new byte[0])}.
     *
     * <p><strong>Programmer errors thrown OUTSIDE lambdas.</strong> The hook-fold and
     * field-encode steps both use explicit imperative loops — never {@code flatMap}/{@code map}/
     * {@code fold} — so that any invariant-violation throw (e.g. a hook returning {@code null})
     * stays outside a lambda. This matters because the Outcome library wraps
     * {@code flatMap}/{@code map}/{@code fold} lambdas in a try/catch that converts any
     * non-fatal {@link RuntimeException} thrown inside into a generic {@code Outcome.failure},
     * silently breaking the sealed {@link dev.pacq.core.outcome.PacqError} failure-channel
     * contract.
     *
     * <p>The returned {@code byte[]} is a fresh array owned by the caller; no internal state
     * (accumulator or backing array) is exposed.
     *
     * <p>This method assumes each declared field's stored value matches its bound layer's
     * {@code Out} type — the typed {@link Message#with(FieldKey, Object)} wither prevents a
     * mismatch in normal use; a caller that circumvents typed access and stores a wrong-typed
     * value will observe a {@link ClassCastException} (an acceptable programmer error, not a
     * data error).
     *
     * @param message the message to serialize; must not be {@code null}.
     * @return {@code Outcome.success(bytes)} with the concatenated wire bytes on success, or
     *         {@code Outcome.failure(serializationError)} naming the absent, undeclared or rejected
     *         field on failure. Never {@code null}; never throws on bad data.
     * @throws NullPointerException if {@code message} is {@code null}, or if a hook returns
     *         {@code null}.
     */
    public Outcome<byte[]> serialize(Message<S> message) {
        Objects.requireNonNull(message, "message");
        return serialize(message, 1);
    }

    /**
     * Serializes {@code message} at the 1-based nesting level {@code depth}, the counterpart of
     * {@link #parse(PacqBuf, int)}.
     */
    private Outcome<byte[]> serialize(Message<S> message, int depth) {

        if (scanEnd.isDefined() || entries.exists(UnknownRange.class::isInstance)) {
            return Outcome.failure(SerializationError.of(
                    "serialize: the spec describes bytes that are not declared as fields, so it can only parse"));
        }

        // Fold registered recomputation hooks over the input message, in registration order,
        // BEFORE field encoding. Imperative loop — no flatMap/map/fold lambdas.
        Message<S> effective = message;
        for (RecomputeHook<S> hook : recomputeHooks) {
            Message<S> recomputed = hook.recompute(effective);
            if (recomputed == null) {
                throw new NullPointerException(
                        "recomputation hook returned null: " + hook);
            }
            effective = recomputed;
        }

        Option<FieldId> undeclared = firstUndeclared(effective);
        if (undeclared.isDefined()) {
            return Outcome.failure(SerializationError.of(
                    "serialize: field " + label(undeclared.get()) + " is not declared in the spec"));
        }

        // Per-serialize mutable accumulators (all local — no shared state modified here).
        java.util.List<byte[]> chunks = new ArrayList<>(entries.size());
        long total = 0;

        // Declared (= wire) order. Imperative loop — NO flatMap/map/fold lambdas — so that
        // programmer-error exceptions are not swallowed by Outcome.
        for (Entry entry : entries) {
            FieldDescriptor descriptor = (FieldDescriptor) entry;
            Option<Object> value = effective.navigate(descriptor.fieldId());
            if (value.isEmpty()) {
                return Outcome.failure(SerializationError.of(
                        "serialize: declared field " + label(descriptor.fieldId())
                        + " has no value in the message"));
            }

            Outcome<byte[]> encoded = descriptor.childFormat().isDefined()
                    ? encodeChild(descriptor, descriptor.childFormat().get(), value.get(), depth)
                    : encodeValue(descriptor, value.get());
            if (encoded.isFailure()) {
                return encoded;
            }
            byte[] content = encoded.get();

            for (DeclaredPrefix prefix : descriptor.prefixes()) {
                Outcome<byte[]> part = encodePrefix(descriptor, prefix, content.length);
                if (part.isFailure()) {
                    return part;
                }
                chunks.add(part.get());
                total += part.get().length;
            }
            chunks.add(content);
            total += content.length;

            // Guard before the final allocation: a >2 GiB aggregate must fail as a data error, never
            // throw an uncaught NegativeArraySizeException.
            if (total > Integer.MAX_VALUE) {
                return Outcome.failure(SerializationError.of(
                        "serialize: total length exceeds 2^31-1 bytes"));
            }
        }

        // Concatenate all field chunks into one fresh byte[] — never expose the accumulator
        // (SpotBugs EI_EXPOSE_REP).
        byte[] out = new byte[(int) total];
        int pos = 0;
        for (byte[] chunk : chunks) {
            System.arraycopy(chunk, 0, out, pos, chunk.length);
            pos += chunk.length;
        }

        return Outcome.success(out);
    }

    /** Returns the first field of {@code message} this spec does not declare; no value is read. */
    private Option<FieldId> firstUndeclared(Message<S> message) {
        Set<FieldId> declared = new HashSet<>();
        for (Entry entry : entries) {
            if (entry instanceof FieldDescriptor descriptor) {
                declared.add(descriptor.fieldId());
            }
        }
        return message.fieldIds().find(id -> !declared.contains(id));
    }

    private Outcome<byte[]> encodeChild(FieldDescriptor descriptor, ChildFormat cf, Object value, int depth) {
        // The same check as in parseChild, so that what is written can be read back.
        if (depth >= depthLimit) {
            return Outcome.failure(SerializationError.of(
                    "serialize: childFormat field " + label(descriptor.fieldId())
                    + ": RECURSION_LIMIT_EXCEEDED (depth limit " + depthLimit + " exceeded)"));
        }
        // The value is the nested Message<CS> produced by the matching parse path.
        @SuppressWarnings("unchecked")
        PacqSpec<Object> childSpec = (PacqSpec<Object>) cf.childSpec();
        @SuppressWarnings("unchecked")
        Message<Object> nestedMessage = (Message<Object>) value;
        Outcome<byte[]> outcome = childSpec.serialize(nestedMessage, depth + 1);
        if (outcome.isFailure()) {
            return Outcome.failure(wrapped("serialize: childFormat field " + label(descriptor.fieldId())
                    + " failed: ", outcome.causeOption().get()));
        }
        return outcome;
    }

    private static Outcome<byte[]> encodeValue(FieldDescriptor descriptor, Object value) {
        // The layer was bound to this field together with its FieldKey<S, T>, so the stored value
        // has the layer's Out type unless a caller circumvented typed access.
        @SuppressWarnings("unchecked")
        Layer<PacqBuf, Object> layer = (Layer<PacqBuf, Object>) descriptor.layer().get();
        Outcome<PacqBuf> result = layer.serialize(value, SerCtx.INSTANCE);
        if (result.isFailure()) {
            cz.gil.outcome.Cause cause = result.causeOption().get();
            return Outcome.failure(cause instanceof SerializationError error
                    ? error
                    : wrapped("serialize: field " + label(descriptor.fieldId()) + " failed: ", cause));
        }
        // A fresh defensive copy of the field's encoded bytes.
        PacqBuf fieldBuf = result.get();
        return Outcome.success(fieldBuf.readBytes(fieldBuf.readableBytes()));
    }

    private static Outcome<byte[]> encodePrefix(FieldDescriptor descriptor, DeclaredPrefix prefix, int valueLength) {
        if (prefix.writer().isEmpty()) {
            return Outcome.failure(SerializationError.of(
                    "serialize: field " + label(descriptor.fieldId()) + " has a " + prefix.part().kind()
                    + " prefix without a writer, so it can only be parsed"));
        }
        Outcome<byte[]> part = prefix.writer().get().write(valueLength);
        if (part.isFailure()) {
            return Outcome.failure(wrapped("serialize: " + prefix.part().kind() + " prefix of field "
                    + label(descriptor.fieldId()) + " failed: ", part.causeOption().get()));
        }
        return part;
    }

    /** Puts {@code context} in front of the message of {@code cause} and keeps a typed cause in the chain. */
    private static SerializationError wrapped(String context, cz.gil.outcome.Cause cause) {
        return new SerializationError(context + cause.message(),
                cause instanceof PacqError error ? List.of(error) : List.empty());
    }

    // -----------------------------------------------------------------------
    // Private helpers
    // -----------------------------------------------------------------------

    /**
     * Builds the root over {@code [baseOffset, inputEnd)}: the parsed nodes, then one
     * {@link UnknownNode} with the bytes after the last of them, if any. This is the only place that
     * turns a rest into a node, on success and on failure.
     *
     * @param nodes      the nodes parsed so far, contiguous from {@code baseOffset}.
     * @param baseOffset the reader index at which the parse was entered.
     * @param inputEnd   the end of the readable input.
     * @param depth      the 1-based recursion depth of the parse.
     * @return the root. That of the outermost message has every {@code parent()} back-link wired at every
     *         depth, so that {@code effectiveSensitivity()} also resolves in the tree of a failed parse.
     */
    private static FieldNode buildRoot(java.util.List<FieldNode> nodes, int baseOffset, int inputEnd, int depth) {
        List<FieldNode> children = List.ofAll(nodes);
        int restStart = nodes.isEmpty() ? baseOffset : nodes.get(nodes.size() - 1).endExclusive();
        if (restStart < inputEnd) {
            children = children.append(UnknownNode.of(restStart, inputEnd - restStart));
        }
        FieldNode root = StructureNode.of(baseOffset, inputEnd - baseOffset, children);
        // A nested tree is copied by shift(), which drops the links, so only the outermost one is wired.
        return depth == 1 ? wireParent(root, Option.none()) : root;
    }

    /**
     * Returns a copy of the subtree rooted at {@code node} with every node's {@code parent}
     * back-link wired correctly at <strong>every depth</strong> — including descending across
     * {@code childFormat} graft boundaries.
     *
     * <p>{@link FieldNode} records are immutable, so wiring a back-link requires reconstructing
     * the node. Each level is done in two passes:
     * <ol>
     *   <li>Reconstruct {@code node} itself with {@code parent} and its <em>original</em>
     *       (pre-recursion snapshot) children — call this {@code self0}.</li>
     *   <li>Recurse into each <em>original</em> child, wiring it to {@code self0}.</li>
     *   <li>Reconstruct {@code node} again with {@code parent} and the now-wired children.</li>
     * </ol>
     * A child's {@code parent()} therefore resolves to {@code self0} — a snapshot of its
     * containing node carrying the correct upward chain (id/offset/length/sensitivity, and its
     * own {@code parent()} reaching all the way to the root), but {@code self0} is
     * <strong>NOT record-equal</strong> to the final live node for any internal (non-leaf) node:
     * {@code self0.children()} still holds the pre-wiring (pass-1) children snapshot, while the
     * live node's {@code children()} holds the fully-wired (pass-2) children, and record equality
     * includes {@code children}. Consequently, downward navigation via {@code parent().children()}
     * is unsupported/unwired — it observes the stale pre-wiring snapshot, not the live tree. Only
     * <em>upward</em> walks via repeated {@code parent()} are meaningful, which is exactly what
     * {@link FieldNode#effectiveSensitivity()} does.
     *
     * <p>Applying this once to the fully-assembled root — after every {@code childFormat}
     * subtree has already been grafted into {@code root.children()} — wires the entire tree in one
     * recursive sweep, reaching every node {@link #shift} left without a parent.
     *
     * @param node   the node (and its subtree) to wire; must not be {@code null}.
     * @param parent the parent back-link to set on {@code node} itself; {@code Option.none()}
     *               for the root.
     * @return a new {@link FieldNode} subtree with every node's {@code parent} back-link wired.
     */
    private static FieldNode wireParent(FieldNode node, Option<FieldNode> parent) {
        // 1st pass: reconstruct self with the given parent and the ORIGINAL (snapshot) children.
        FieldNode self0 = copy(node, 0, parent, node.children());
        // Recurse: each ORIGINAL child is wired to self0 (the snapshot reconstructed above).
        List<FieldNode> wiredChildren =
                node.children().map(child -> wireParent(child, Option.some(self0)));
        // 2nd pass: reconstruct self again with the given parent and the now-wired children.
        return copy(node, 0, parent, wiredChildren);
    }

    // -----------------------------------------------------------------------
    // Inner types
    // -----------------------------------------------------------------------

    /** One declared range of the input, in wire order. */
    private sealed interface Entry permits FieldDescriptor, UnknownRange {
    }

    /** Bytes declared as unknown with {@link Builder#withUnknown}. */
    private record UnknownRange(int length) implements Entry {
    }

    /**
     * The error with which the parse ends after the declared fields.
     *
     * @param errorAt gives the error for the offset at which the rest starts.
     */
    private record ScanEnd(IntFunction<ParseError> errorAt) {
    }

    /** A prefix declared with {@link Builder#prefix}, with its writer if it has one. */
    private record DeclaredPrefix(PrefixPart part, Option<PrefixWriter> writer) {
    }

    /**
     * The metadata of one declared field.
     *
     * <p>A descriptor is EITHER a flat field (carries a {@link Layer}{@code <PacqBuf, ?>}) OR a
     * {@code childFormat} field (carries a {@link ChildFormat}) — exactly one of {@link #layer()}
     * / {@link #childFormat()} is present. For a flat field, length is implicit in the layer; the
     * pipeline tracks bytes consumed via the {@link PacqBuf} reader index. For a
     * {@code childFormat} field, the length of the content is {@link ChildFormat#byteLength()}.
     *
     * @param fieldId     the field identifier, with its occurrence.
     * @param layer       the layer of a flat field.
     * @param childFormat the content of a {@code childFormat} field.
     * @param sensitivity the declared sensitivity level, see {@link Builder#censor}.
     * @param name        the declared name, see {@link Builder#name}.
     * @param kind        the declared kind, see {@link Builder#kind}.
     * @param prefixes    the declared prefixes in wire order, see {@link Builder#prefix}.
     */
    private record FieldDescriptor(
            FieldId fieldId, Option<Layer<PacqBuf, ?>> layer, Option<ChildFormat> childFormat,
            FieldSensitivity sensitivity, Option<String> name, NodeKind kind,
            List<DeclaredPrefix> prefixes) implements Entry {

        static FieldDescriptor ofLayer(FieldId fieldId, Layer<PacqBuf, ?> layer) {
            return new FieldDescriptor(fieldId, Option.some(layer), Option.none(), FieldSensitivity.none(),
                    Option.none(), NodeKind.DATA, List.empty());
        }

        static FieldDescriptor ofChildFormat(FieldId fieldId, ChildFormat childFormat) {
            return new FieldDescriptor(fieldId, Option.none(), Option.some(childFormat), FieldSensitivity.none(),
                    Option.none(), NodeKind.DATA, List.empty());
        }

        FieldDescriptor withSensitivity(FieldSensitivity newSensitivity) {
            return new FieldDescriptor(fieldId, layer, childFormat, newSensitivity, name, kind, prefixes);
        }

        FieldDescriptor withName(Option<String> newName) {
            return new FieldDescriptor(fieldId, layer, childFormat, sensitivity, newName, kind, prefixes);
        }

        FieldDescriptor withKind(NodeKind newKind) {
            return new FieldDescriptor(fieldId, layer, childFormat, sensitivity, name, newKind, prefixes);
        }

        FieldDescriptor withPrefix(DeclaredPrefix prefix) {
            return new FieldDescriptor(
                    fieldId, layer, childFormat, sensitivity, name, kind, prefixes.append(prefix));
        }

        long prefixLength() {
            long length = 0;
            for (DeclaredPrefix prefix : prefixes) {
                length += prefix.part().length();
            }
            return length;
        }
    }

    /**
     * One {@code childFormat} field's content length and the child {@link PacqSpec} that
     * parses/serializes it.
     *
     * <p>The content occupies exactly {@link #byteLength()} contiguous bytes. A prefix in front of
     * it is declared with {@link Builder#prefix} and is not part of this length.
     *
     * <h2>Thread Safety</h2>
     * <p>Immutable — safe for concurrent use.</p>
     *
     * @param byteLength the fixed number of content bytes; must be &ge; 0.
     * @param childSpec  the spec that parses/serializes the field's content.
     */
    private record ChildFormat(int byteLength, PacqSpec<?> childSpec) {

        ChildFormat {
            Objects.requireNonNull(childSpec, "childSpec");
            if (byteLength < 0) {
                throw new IllegalArgumentException("byteLength must be >= 0, got: " + byteLength);
            }
        }
    }

    /**
     * A mutable, single-use fluent builder for {@link PacqSpec}{@code <S>}.
     *
     * <p>Obtained via {@link PacqSpec#builder(Object)}. Each {@link #withField} call
     * registers one declared field row (mirroring one row in the vendor spec table).
     * {@link #build()} snapshots the declared fields into an immutable {@link PacqSpec}.
     *
     * <p>The builder is <strong>single-use</strong>: calling {@link #build()} twice, or
     * calling {@link #withField} after {@link #build()}, throws {@link IllegalStateException}.
     *
     * <p>Field-ID collision (two distinct {@link FieldKey} instances carrying the same
     * {@link FieldId} in scope {@code S}) is detected immediately in {@link #withField} by
     * delegating to {@link FieldKeyRegistry#register}. Collision throws
     * {@link IllegalStateException} (a programmer error; not an {@code Outcome.failure}). A
     * message is not a declaration: {@link MessageBuilder#withField} overwrites instead.
     *
     * <h2>Thread Safety</h2>
     * <p>This builder is <strong>not</strong> thread-safe. Configure it on a single thread
     * and discard it after {@link #build()} returns.</p>
     *
     * @param <S> the specification type (phantom — not reified at runtime).
     */
    public static final class Builder<S> {

        private final S spec;
        private final FieldKeyRegistry registry;
        private final java.util.List<Entry> entries;
        /** Index in {@link #entries} of each declared id. */
        private final Map<FieldId, Integer> positions;
        /** Highest declared occurrence of each field, keyed by the id of its first occurrence. */
        private final Map<FieldId, Integer> lastOccurrences;
        private final java.util.List<RecomputeHook<S>> hooks;
        private Option<ScanEnd> scanEnd;
        private int depthLimit;
        private boolean repeats;
        private boolean built;
        /** Index of the field the modifiers apply to; -1 when the last call declared no field. */
        private int lastFieldIndex;

        private Builder(S spec) {
            this.spec = spec;
            this.registry = FieldKeyRegistry.create();
            this.entries = new ArrayList<>();
            this.positions = new HashMap<>();
            this.lastOccurrences = new HashMap<>();
            this.hooks = new ArrayList<>();
            this.scanEnd = Option.none();
            this.depthLimit = DEFAULT_DEPTH_LIMIT;
            this.repeats = false;
            this.built = false;
            this.lastFieldIndex = -1;
        }

        /**
         * Declares one field row in the specification, binding a typed {@link FieldKey} to a
         * composed {@link Layer}{@code <PacqBuf, ?>} that handles parse and serialize
         * for that field.
         *
         * <p>The {@code key} is registered into a per-builder {@link FieldKeyRegistry} under
         * the builder's spec. If a <em>different</em> {@link FieldKey} instance with the same
         * {@link FieldId} has already been registered, {@link IllegalStateException} is thrown
         * immediately (collision). If the <em>exact same</em> {@link FieldKey} instance is
         * re-registered, the call is idempotent (same instance → last descriptor wins, but
         * collision check is identity-based; see {@link FieldKeyRegistry#register}).
         *
         * <p>Re-declaring an already-declared {@link FieldId} preserves its sensitivity level, name
         * and kind — replacing the descriptor never silently resets a level to
         * {@link FieldSensitivity#none()}. To clear a previously
         * declared level, call {@code .censor(FieldSensitivity.none())} explicitly after
         * re-declaring. Prefixes are not kept: they belong to the encoding that is replaced.
         *
         * <p>After {@link #allowRepeats()} a repeated id adds the next occurrence instead.
         *
         * @param <T>   the value type produced by {@code layer} on parse (phantom at call site).
         * @param key   the field key; must not be {@code null}.
         * @param layer the composed layer for this field; must not be {@code null}.
         * @return {@code this} builder for chaining.
         * @throws NullPointerException  if {@code key} or {@code layer} is {@code null}.
         * @throws IllegalStateException if this builder has already been consumed by
         *                               {@link #build()}, OR if a different {@link FieldKey}
         *                               with the same {@link FieldId} is already registered
         *                               under this builder's spec (field-ID collision), OR after
         *                               {@link #failWith} or {@link #failAtUnknown}.
         */
        public <T> Builder<S> withField(FieldKey<? super S, T> key, Layer<PacqBuf, T> layer) {
            // built check BEFORE null checks so double-build/after-build guard fires first.
            requireOpen("withField");
            Objects.requireNonNull(key, "key");
            Objects.requireNonNull(layer, "layer");
            declare(key, FieldDescriptor.ofLayer(key.id(), layer));
            return this;
        }

        /**
         * Declares a {@code childFormat} field: a field whose content is exactly {@code byteLength}
         * contiguous bytes, parsed/serialized by {@code childSpec}, and whose
         * parsed subtree is grafted into the parent tree at that byte range.
         *
         * <p>The nested value is stored as a {@link Message}{@code <CS>} — {@code get(key)} on
         * the resulting parent {@link Message} returns {@code Option<Message<CS>>}, so typed
         * access, {@link Message#navigate(FieldId...) navigate}, and {@code Option.flatMap} all
         * work identically across the {@code childFormat} boundary.
         *
         * <p>Collision detection and last-wins idempotence mirror {@link #withField} exactly:
         * the same {@link FieldKeyRegistry} scope is used, so a {@link FieldId} already declared
         * via {@link #withField} (or vice versa) collides identically. As with {@link #withField},
         * re-declaring an already-declared {@link FieldId} preserves any sensitivity level
         * previously attached via {@link #censor(FieldSensitivity)}. The child spec has its
         * own independent {@link FieldKeyRegistry} — a {@link FieldId} reused across parent and
         * child scopes is NOT a collision.
         *
         * <p><strong>Byte-identity limitation.</strong> The {@link UnknownNode}
         * byte-identity limitation documented on {@link PacqSpec#serialize(Message)} applies
         * recursively at every nesting level reachable through a {@code childFormat} field: an
         * {@link UnknownNode} filler produced by {@code childSpec}'s own parse (at this level or
         * any deeper {@code childFormat} it declares) means the affected bytes are not held in
         * any {@link Message} and cannot be reproduced on serialize, for this field and every
         * ancestor field whose bytes depend on it.
         *
         * @param <CS>       the child specification type (phantom at call site).
         * @param key        the field key, typed to the nested {@link Message}{@code <CS>} value;
         *                   must not be {@code null}.
         * @param byteLength the fixed number of content bytes, without the prefixes declared by
         *                   {@link #prefix(PrefixKind, int)}; must be &ge; 0.
         * @param childSpec  the spec that parses/serializes the field's content; must not be
         *                   {@code null}.
         * @return {@code this} builder for chaining.
         * @throws NullPointerException     if {@code key} or {@code childSpec} is {@code null}.
         * @throws IllegalArgumentException if {@code byteLength} is negative.
         * @throws IllegalStateException    as {@link #withField}.
         */
        public <CS> Builder<S> withChildFormat(FieldKey<? super S, Message<CS>> key,
                                                int byteLength,
                                                PacqSpec<CS> childSpec) {
            requireOpen("withChildFormat");
            Objects.requireNonNull(key, "key");
            Objects.requireNonNull(childSpec, "childSpec");
            if (byteLength < 0) {
                throw new IllegalArgumentException("byteLength must be >= 0, got: " + byteLength);
            }
            declare(key, FieldDescriptor.ofChildFormat(key.id(), new ChildFormat(byteLength, childSpec)));
            return this;
        }

        /**
         * Appends {@code descriptor}, or puts it in the place of an earlier declaration of the same
         * id. With {@link #allowRepeats()} a declared id gets the next occurrence instead, with the
         * sensitivity and name of the last one, and the key registry, which rejects a second key
         * instance, is not asked.
         */
        private void declare(FieldKey<? super S, ?> key, FieldDescriptor descriptor) {
            FieldId id = key.id();
            FieldId first = id.withOccurrence(1);
            if (repeats) {
                if (positions.containsKey(id)) {
                    id = id.withOccurrence(lastOccurrences.get(first) + 1);
                }
            } else {
                registry.register(spec, key);
            }

            Integer existing = positions.get(id);
            if (existing != null) {
                FieldDescriptor previous = (FieldDescriptor) entries.get(existing);
                FieldDescriptor replacement = descriptor
                        .withSensitivity(previous.sensitivity())
                        .withName(previous.name());
                entries.set(existing,
                        replacement.layer().isDefined() ? replacement.withKind(previous.kind()) : replacement);
                lastFieldIndex = existing;
                return;
            }
            FieldDescriptor added = new FieldDescriptor(id, descriptor.layer(), descriptor.childFormat(),
                    descriptor.sensitivity(), descriptor.name(), descriptor.kind(), descriptor.prefixes());
            Integer lastOccurrence = lastOccurrences.get(first);
            if (repeats && lastOccurrence != null) {
                FieldDescriptor previous =
                        (FieldDescriptor) entries.get(positions.get(id.withOccurrence(lastOccurrence)));
                added = added.withSensitivity(previous.sensitivity()).withName(previous.name());
            }
            lastFieldIndex = entries.size();
            entries.add(added);
            positions.put(id, lastFieldIndex);
            lastOccurrences.merge(first, id.occurrence(), Math::max);
        }

        private void requireNotBuilt(String method) {
            if (built) {
                throw new IllegalStateException("builder already consumed — " + method + " called after build()");
            }
        }

        private void requireOpen(String method) {
            requireNotBuilt(method);
            if (scanEnd.isDefined()) {
                throw new IllegalStateException(
                        method + " called after failWith or failAtUnknown, which end the declaration");
            }
        }

        /** Returns the field the modifier {@code method} applies to. */
        private FieldDescriptor requireField(String method) {
            requireOpen(method);
            if (lastFieldIndex < 0) {
                throw new IllegalStateException(
                        method + " called without a field to apply to — call withField or withChildFormat "
                        + "right before it");
            }
            return (FieldDescriptor) entries.get(lastFieldIndex);
        }

        /**
         * Allows a field to repeat: from this call on, declaring an id that is already declared adds
         * its next occurrence, in the order of the calls, instead of replacing the earlier
         * declaration. Any key with an equal id counts, also another {@link FieldKey} instance.
         *
         * <p>A repeat takes the sensitivity and the name of the previous occurrence, so a censored
         * field stays censored; {@link #censor} and {@link #name} after the repeat win. Its kind and
         * prefixes are not taken: they belong to the encoding of one occurrence.
         *
         * <p>{@link Message#get} returns the first occurrence, {@link Message#getAll} all of them.
         *
         * @return {@code this} builder for chaining.
         * @throws IllegalStateException if this builder has already been consumed by
         *                               {@link #build()}.
         */
        public Builder<S> allowRepeats() {
            requireNotBuilt("allowRepeats");
            repeats = true;
            return this;
        }

        /**
         * Declares {@code length} bytes the format cannot name. They become an {@link UnknownNode}
         * and parsing goes on behind them.
         *
         * <p>The node displays stars, see {@link UnknownNode}.
         *
         * @param length the number of bytes; must be &ge; 0; 0 declares nothing.
         * @return {@code this} builder for chaining.
         * @throws IllegalArgumentException if {@code length} is negative.
         * @throws IllegalStateException    if this builder has already been consumed by
         *                                  {@link #build()}, or after {@link #failWith} or
         *                                  {@link #failAtUnknown}.
         */
        public Builder<S> withUnknown(int length) {
            requireOpen("withUnknown");
            if (length < 0) {
                throw new IllegalArgumentException("length must be >= 0, got: " + length);
            }
            if (length > 0) {
                entries.add(new UnknownRange(length));
            }
            lastFieldIndex = -1;
            return this;
        }

        /**
         * Ends the declaration with an error the scanner of the format has found, such as a short
         * bitmap. The parse reads the declared fields first, so the tree keeps them, and then fails
         * with {@code error}; an earlier field that fails wins. The bytes after the declared fields
         * become one {@link UnknownNode}, which displays stars.
         *
         * @param error the error, with offsets of the buffer the spec will parse; for a child spec
         *              from 0 at the start of its content. Must not be {@code null}.
         * @return {@code this} builder for chaining.
         * @throws NullPointerException  if {@code error} is {@code null}.
         * @throws IllegalStateException if this builder has already been consumed by
         *                               {@link #build()}, or if the declaration has already ended.
         */
        public Builder<S> failWith(ParseError error) {
            requireOpen("failWith");
            Objects.requireNonNull(error, "error");
            scanEnd = Option.some(new ScanEnd(offset -> error));
            return this;
        }

        /**
         * Ends the declaration because the rest of the input belongs to something the format does not
         * know, such as a field announced in a bitmap but not declared, so its length is unknown. The
         * parse reads the declared fields first and then fails with an error at the offset where the
         * rest starts; an earlier field that fails wins.
         *
         * <p>The rest becomes one {@link UnknownNode}, which displays stars.
         *
         * @param expected what the format expected, for the error; must not be {@code null}.
         * @param observed what it found, for the error; must not be {@code null}.
         * @return {@code this} builder for chaining.
         * @throws NullPointerException  if an argument is {@code null}.
         * @throws IllegalStateException if this builder has already been consumed by
         *                               {@link #build()}, or if the declaration has already ended.
         */
        public Builder<S> failAtUnknown(String expected, String observed) {
            requireOpen("failAtUnknown");
            Objects.requireNonNull(expected, "expected");
            Objects.requireNonNull(observed, "observed");
            scanEnd = Option.some(new ScanEnd(offset -> ParseError.of(offset, expected, observed)));
            return this;
        }

        /**
         * Names the most recently declared field for people who read the tree. The name is carried to
         * {@link FieldNode#name()} and to the trace.
         *
         * @param name the name; must not be {@code null}.
         * @return {@code this} builder for chaining.
         * @throws NullPointerException  if {@code name} is {@code null}.
         * @throws IllegalStateException if there is no field to apply it to, see {@link #censor}.
         */
        public Builder<S> name(String name) {
            FieldDescriptor current = requireField("name");
            Objects.requireNonNull(name, "name");
            entries.set(lastFieldIndex, current.withName(Option.some(name)));
            return this;
        }

        /**
         * Sets the kind of the most recently declared field, {@link NodeKind#DATA} by default. Use it
         * for bytes that are a unit of their own, such as STX, ETX or LRC.
         *
         * @param kind the kind; must not be {@code null}.
         * @return {@code this} builder for chaining.
         * @throws NullPointerException  if {@code kind} is {@code null}.
         * @throws IllegalStateException if there is no field to apply it to, see {@link #censor}, or
         *                               if the field is a {@link #withChildFormat} field.
         */
        public Builder<S> kind(NodeKind kind) {
            FieldDescriptor current = requireField("kind");
            Objects.requireNonNull(kind, "kind");
            if (current.childFormat().isDefined()) {
                throw new IllegalStateException("kind called on childFormat field " + label(current.fieldId())
                        + ", which is always a structure");
            }
            entries.set(lastFieldIndex, current.withKind(kind));
            return this;
        }

        /**
         * Declares a prefix in front of the value of the most recently declared field, for parse only:
         * serializing the field returns a {@link SerializationError}. See
         * {@link #prefix(PrefixKind, int, PrefixWriter)}.
         *
         * @param kind   what the bytes are for; must not be {@code null}.
         * @param length the number of bytes; must be &ge; 1.
         * @return {@code this} builder for chaining.
         * @throws NullPointerException     if {@code kind} is {@code null}.
         * @throws IllegalArgumentException if {@code length} is below 1.
         * @throws IllegalStateException    if there is no field to apply it to, see {@link #censor}.
         */
        public Builder<S> prefix(PrefixKind kind, int length) {
            return addPrefix(kind, length, Option.none());
        }

        /**
         * Declares a prefix in front of the value of the most recently declared field, such as its
         * length. Another call adds the next prefix in wire order.
         *
         * <p>On parse the bytes are skipped, not checked, before the layer or the child spec runs;
         * the field's node spans them and lists them in {@link FieldNode#prefixes()}. On serialize
         * {@code writer} produces them from the length of the encoded value or child.
         *
         * <p>A layer that reads its prefixes itself is a {@link PrefixedLayer}; it cannot be combined
         * with this method, see {@link #build()}.
         *
         * @param kind   what the bytes are for; must not be {@code null}.
         * @param length the number of bytes on parse; must be &ge; 1.
         * @param writer writes the prefix on serialize; must not be {@code null}.
         * @return {@code this} builder for chaining.
         * @throws NullPointerException     if {@code kind} or {@code writer} is {@code null}.
         * @throws IllegalArgumentException if {@code length} is below 1.
         * @throws IllegalStateException    if there is no field to apply it to, see {@link #censor}.
         */
        public Builder<S> prefix(PrefixKind kind, int length, PrefixWriter writer) {
            return addPrefix(kind, length, Option.some(Objects.requireNonNull(writer, "writer")));
        }

        private Builder<S> addPrefix(PrefixKind kind, int length, Option<PrefixWriter> writer) {
            FieldDescriptor current = requireField("prefix");
            entries.set(lastFieldIndex, current.withPrefix(new DeclaredPrefix(new PrefixPart(kind, length), writer)));
            return this;
        }

        /**
         * Attaches {@code sensitivity} to the most-recently-<em>declared</em> field (the last
         * {@link #withField} or {@link #withChildFormat} call), chaining the {@code .censor(...)}
         * declaration directly onto that field's definition.
         *
         * <p>The target is the field of the last call, not the tail of the declaration: a
         * re-declared {@link FieldId} is replaced <strong>in place at its original
         * index</strong> (e.g. after {@code withField(A).withField(B).withField(A')}, the order is
         * still {@code [A', B]}, and the modifiers apply to {@code A'}).
         *
         * <p>Re-declaring a censored field (via a subsequent {@link #withField}/
         * {@link #withChildFormat} call for the same {@link FieldId}) preserves the previously
         * declared sensitivity level — it is never silently reset to {@link FieldSensitivity#none()}.
         * To explicitly clear a previously declared level after re-declaring, call
         * {@code .censor(FieldSensitivity.none())} again.
         *
         * @param sensitivity the sensitivity level to attach; must not be {@code null}.
         * @return {@code this} builder for chaining.
         * @throws NullPointerException  if {@code sensitivity} is {@code null}.
         * @throws IllegalStateException if this builder has already been consumed by
         *                               {@link #build()}, if no field has been declared yet, if the
         *                               last call was {@link #withUnknown}, or after
         *                               {@link #failWith} or {@link #failAtUnknown}.
         */
        public Builder<S> censor(FieldSensitivity sensitivity) {
            FieldDescriptor current = requireField("censor");
            Objects.requireNonNull(sensitivity, "sensitivity");
            entries.set(lastFieldIndex, current.withSensitivity(sensitivity));
            return this;
        }

        /**
         * Configures the maximum {@code childFormat} recursion depth for the built spec
         * (default 100). A parse descending into a {@code childFormat} field at a
         * depth that would exceed this bound fails as a {@code RECURSION_LIMIT_EXCEEDED} data
         * error rather than recursing further — adversarial deeply-nested input degrades
         * to a data error, never a {@link StackOverflowError}. Serialize has the same
         * limit, counted the same way.
         *
         * <p>The message itself is level 1, so a limit of 100 allows 99 {@code childFormat} fields
         * inside each other. Every spec checks its own limit against the level it is used at. Each
         * level takes space on the thread stack, so a much higher limit gives up the protection
         * against {@link StackOverflowError}.
         *
         * @param depthLimit the maximum recursion depth; must be &ge; 1.
         * @return {@code this} builder for chaining.
         * @throws IllegalArgumentException if {@code depthLimit} is less than 1.
         * @throws IllegalStateException    if this builder has already been consumed by
         *                                  {@link #build()}.
         */
        public Builder<S> withDepthLimit(int depthLimit) {
            requireNotBuilt("withDepthLimit");
            if (depthLimit < 1) {
                throw new IllegalArgumentException("depthLimit must be >= 1, got: " + depthLimit);
            }
            this.depthLimit = depthLimit;
            return this;
        }

        /**
         * Registers a {@link RecomputeHook} to be applied to the message at the start of
         * {@link PacqSpec#serialize(Message)}, before field encoding.
         *
         * <p>Hooks accumulate in registration order into an ordered list snapshotted into the
         * built {@link PacqSpec} at {@link #build()}. At serialize time, all registered hooks
         * are folded over the input message in that same order:
         * {@code effective = hookN.recompute(...hook1.recompute(message)...)}. A spec with no
         * registered hooks carries an empty hook list, and {@link PacqSpec#serialize(Message)}
         * behaves exactly as if no recomputation step existed.
         *
         * @param hook the recomputation hook to register; must not be {@code null}.
         * @return {@code this} builder for chaining.
         * @throws NullPointerException  if {@code hook} is {@code null}.
         * @throws IllegalStateException if this builder has already been consumed by
         *                               {@link #build()}.
         */
        public Builder<S> withRecomputation(RecomputeHook<S> hook) {
            requireNotBuilt("withRecomputation");
            Objects.requireNonNull(hook, "hook");
            hooks.add(hook);
            return this;
        }

        /**
         * Builds and returns an immutable {@link PacqSpec}{@code <S>} from the accumulated
         * field declarations and recomputation hooks.
         *
         * <p>After this method returns the builder is <em>spent</em>: calling {@link #build()}
         * again or calling {@link #withField}/{@link #withRecomputation} on this builder throws
         * {@link IllegalStateException}.
         *
         * @return a new immutable, thread-safe {@link PacqSpec}{@code <S>}.
         * @throws IllegalStateException if this builder has already been consumed (double-build), or
         *                               if a field has both a {@link #prefix} and a
         *                               {@link PrefixedLayer}.
         */
        public PacqSpec<S> build() {
            if (built) {
                throw new IllegalStateException(
                        "builder already consumed — build() called twice");
            }
            built = true;
            for (Entry entry : entries) {
                if (entry instanceof FieldDescriptor descriptor && descriptor.prefixes().nonEmpty()
                        && descriptor.layer().exists(PrefixedLayer.class::isInstance)) {
                    throw new IllegalStateException("field " + label(descriptor.fieldId())
                            + " has a declared prefix and a layer that reads its own prefixes");
                }
            }
            return new PacqSpec<>(List.ofAll(entries), scanEnd, List.ofAll(hooks), depthLimit);
        }
    }
}
