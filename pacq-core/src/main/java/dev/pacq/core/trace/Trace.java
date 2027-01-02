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

import dev.pacq.core.FieldId;
import dev.pacq.core.PacqBuf;
import dev.pacq.core.ParseResult;
import dev.pacq.core.field.ChecksumNode;
import dev.pacq.core.field.DataNode;
import dev.pacq.core.field.DecodedText;
import dev.pacq.core.field.FieldNode;
import dev.pacq.core.field.FieldNodeVisitor;
import dev.pacq.core.field.LengthNode;
import dev.pacq.core.field.PaddingNode;
import dev.pacq.core.field.SeparatorNode;
import dev.pacq.core.field.StructureNode;
import dev.pacq.core.field.UnknownNode;
import dev.pacq.core.outcome.ParseError;
import dev.pacq.core.sensitivity.FieldSensitivity;
import dev.pacq.core.sensitivity.SensitivityProjection;
import io.vavr.control.Option;

import java.nio.charset.StandardCharsets;
import java.util.Objects;

/**
 * The printable tree of one parsed message: a {@link TraceNode} tree plus where the parse failed, if
 * it did.
 *
 * <p>{@link #of(ParseResult, PacqBuf)} derives it from a finished {@link ParseResult}, successful or
 * failed. The values in it are already masked by the sensitivity of their fields. Bytes the parse could
 * not name are masked too, unless the caller asks for them with {@link UnknownBytes#SHOWN}.
 *
 * <p>For a successful parse {@link #isComplete()} is {@code true} and {@link #failurePoint()} is
 * {@link Option#none()}. For a failed one {@link #isComplete()} is {@code false} and
 * {@link #failurePoint()} carries the byte offset of the innermost error,
 * {@link ParseError#deepest()} of {@code ParseResult.error()}: inside a nested field it is the place
 * that failed there, not the start of the field's content.
 *
 * <h2>Thread Safety</h2>
 * <p>This class is immutable and safe for concurrent use.</p>
 *
 * @param root         the trace tree root; must not be {@code null}.
 * @param complete     {@code true} iff the parse was successful.
 * @param failurePoint the failing byte offset when {@code complete} is {@code false};
 *                      {@link Option#none()} when {@code complete} is {@code true}; must not be
 *                      {@code null}.
 */
public record Trace(TraceNode root, boolean complete, Option<Integer> failurePoint) {

    /** Maps each {@link FieldNode} variant to its token; a new variant fails to compile here. */
    private static final FieldNodeVisitor<TraceNodeType> TYPE_OF = new FieldNodeVisitor<>() {
        @Override
        public TraceNodeType visitData(DataNode node) {
            return TraceNodeType.DATA;
        }

        @Override
        public TraceNodeType visitStructure(StructureNode node) {
            return TraceNodeType.STRUCTURE;
        }

        @Override
        public TraceNodeType visitLength(LengthNode node) {
            return TraceNodeType.LENGTH;
        }

        @Override
        public TraceNodeType visitSeparator(SeparatorNode node) {
            return TraceNodeType.SEPARATOR;
        }

        @Override
        public TraceNodeType visitPadding(PaddingNode node) {
            return TraceNodeType.PADDING;
        }

        @Override
        public TraceNodeType visitChecksum(ChecksumNode node) {
            return TraceNodeType.CHECKSUM;
        }

        @Override
        public TraceNodeType visitUnknown(UnknownNode node) {
            return TraceNodeType.UNKNOWN;
        }
    };

    /**
     * Compact constructor — validates non-null components and the
     * {@code complete == failurePoint.isEmpty()} invariant.
     *
     * @param root         the trace tree root; must not be {@code null}.
     * @param complete     the completeness flag.
     * @param failurePoint the optional failing byte offset; must not be {@code null}.
     * @throws NullPointerException     if {@code root} or {@code failurePoint} is {@code null}.
     * @throws IllegalArgumentException if {@code complete} and {@code failurePoint.isEmpty()}
     *                                  disagree (exactly one of "complete" or "has a failure
     *                                  point" must hold).
     */
    public Trace {
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(failurePoint, "failurePoint");
        if (complete != failurePoint.isEmpty()) {
            throw new IllegalArgumentException(
                    "Trace invariant violated: complete=" + complete
                    + " but failurePoint.isEmpty()=" + failurePoint.isEmpty()
                    + " (complete must equal failurePoint.isEmpty())");
        }
    }

    /**
     * Derives the trace of a parse with the bytes of {@code UNKNOWN} nodes masked. Same as
     * {@link #of(ParseResult, PacqBuf, UnknownBytes)} with {@link UnknownBytes#MASKED}.
     *
     * @param result the result of {@code PacqSpec.parse(source)}; must not be {@code null}.
     * @param source the exact buffer that was parsed; must not be {@code null}.
     * @return the trace; never {@code null}.
     * @throws NullPointerException if an argument is {@code null}.
     */
    public static Trace of(ParseResult<?> result, PacqBuf source) {
        return of(result, source, UnknownBytes.MASKED);
    }

    /**
     * Derives the trace of a parse, successful or failed. Every node of the result is in the trace.
     *
     * <p>A leaf shows its value without the prefixes, by its effective sensitivity:
     * <ul>
     *   <li>none: the text {@link dev.pacq.core.layer.Layer#displayText(Object)} gives for the value,
     *       else uppercase hex;</li>
     *   <li>masked and hidden: as {@link FieldNode#displayValue(PacqBuf)};</li>
     *   <li>custom: what the handler returns, as text when the bytes of the value are the ASCII form
     *       of its decoded text, or that form in hex characters, and the result is printable ASCII,
     *       else as uppercase hex.</li>
     * </ul>
     * A container shows an empty value; its children show theirs.
     *
     * <p>An {@code UNKNOWN} node shows stars, or with {@link UnknownBytes#SHOWN} all its bytes as
     * uppercase hex whatever its ancestors are. <strong>These bytes can hold card data in
     * clear:</strong> use {@code SHOWN} in test environments and never write such a trace to a
     * production log. No custom handler is called for an {@code UNKNOWN} node in either mode.
     *
     * <p>An exception thrown by a custom handler propagates: it is an error of the caller's
     * configuration, not of the data.
     *
     * @param result       the result of {@code PacqSpec.parse(source)}; must not be {@code null}.
     * @param source       the exact buffer that was parsed; its reader index does not matter and is
     *                     not moved; must not be {@code null}.
     * @param unknownBytes what {@code UNKNOWN} nodes show; must not be {@code null}.
     * @return the trace; never {@code null}.
     * @throws NullPointerException if an argument is {@code null}.
     */
    public static Trace of(ParseResult<?> result, PacqBuf source, UnknownBytes unknownBytes) {
        Objects.requireNonNull(result, "result");
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(unknownBytes, "unknownBytes");
        TraceNode root = nodeOf(result.rootNode(), source, unknownBytes);
        return new Trace(root, result.isSuccess(), result.error().map(error -> error.deepest().byteOffset()));
    }

    private static TraceNode nodeOf(FieldNode node, PacqBuf source, UnknownBytes unknownBytes) {
        return new TraceNode(
                node.accept(TYPE_OF),
                node.id().map(FieldId::asText),
                node.id().map(FieldId::occurrence).getOrElse(1),
                node.name(),
                node.offset(),
                node.length(),
                node.valueOffset(),
                node.valueLength(),
                node.prefixes(),
                displayValue(node, source, unknownBytes),
                node.children().map(child -> nodeOf(child, source, unknownBytes)));
    }

    /**
     * Only a leaf may show a value: the sensitivity of a container says nothing about its
     * descendants, so its span would show the bytes of a masked child.
     */
    private static String displayValue(FieldNode node, PacqBuf source, UnknownBytes unknownBytes) {
        if (unknownBytes == UnknownBytes.SHOWN && node instanceof UnknownNode && node.isLeaf()) {
            return node.rawValue(source);
        }
        Option<DecodedText> decoded = node.rawText();
        if (node.hasChildren() || decoded.isEmpty()) {
            return node.displayValue(source);
        }
        String text = decoded.get().rawText();
        FieldSensitivity effective = node.effectiveSensitivity();
        if (effective == FieldSensitivity.none()) {
            return text;
        }
        if (effective instanceof FieldSensitivity.Custom) {
            PacqBuf value = node.rawValueBytes(source);
            if (isAsciiForm(value, text) || isHexOfAsciiForm(value, text)) {
                // The handler runs once: its result is rendered here, not projected again.
                PacqBuf shown = node.displayBytes(source);
                return isPrintableAscii(shown)
                        ? new String(shown.getBytes(0, shown.readableBytes()), StandardCharsets.US_ASCII)
                        : SensitivityProjection.projectValue(FieldSensitivity.none(), shown);
            }
        }
        return node.displayValue(source);
    }

    /** Returns whether {@code value} is the ASCII form of {@code text} with each byte sent as two hex characters. */
    private static boolean isHexOfAsciiForm(PacqBuf value, String text) {
        if (value.readableBytes() != 2L * text.length()) {
            return false;
        }
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c >= 0x80
                    || Character.digit(value.getUnsignedByte(2 * i), 16) != c >> 4
                    || Character.digit(value.getUnsignedByte(2 * i + 1), 16) != (c & 0x0F)) {
                return false;
            }
        }
        return true;
    }

    private static boolean isAsciiForm(PacqBuf value, String text) {
        if (value.readableBytes() != text.length()) {
            return false;
        }
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c >= 0x80 || value.getUnsignedByte(i) != c) {
                return false;
            }
        }
        return true;
    }

    private static boolean isPrintableAscii(PacqBuf bytes) {
        for (int i = 0; i < bytes.readableBytes(); i++) {
            int b = bytes.getUnsignedByte(i);
            if (b < 0x20 || b > 0x7E) {
                return false;
            }
        }
        return true;
    }

    /**
     * Returns {@code true} when this trace was derived from a successful parse.
     *
     * @return {@code true} iff {@link #failurePoint()} is {@link Option#none()}.
     */
    public boolean isComplete() {
        return complete;
    }

    /**
     * Returns the trace schema version, {@link TraceNode#SCHEMA_VERSION}.
     *
     * @return the current trace schema version.
     */
    public int schemaVersion() {
        return TraceNode.SCHEMA_VERSION;
    }

    /**
     * Creates a complete {@link Trace} — {@link #failurePoint()} is {@link Option#none()}.
     *
     * @param root the complete trace tree root; must not be {@code null}.
     * @return a new complete {@link Trace}.
     * @throws NullPointerException if {@code root} is {@code null}.
     */
    public static Trace complete(TraceNode root) {
        return new Trace(root, true, Option.none());
    }

    /**
     * Creates a partial {@link Trace} — {@link #failurePoint()} is
     * {@code Option.some(failureOffset)}.
     *
     * @param root           the partial trace tree root; must not be {@code null}.
     * @param failureOffset  the absolute byte offset at which the parse failed; must be &ge; 0.
     * @return a new partial {@link Trace}.
     * @throws NullPointerException     if {@code root} is {@code null}.
     * @throws IllegalArgumentException if {@code failureOffset} is negative.
     */
    public static Trace partial(TraceNode root, int failureOffset) {
        if (failureOffset < 0) {
            throw new IllegalArgumentException(
                    "failureOffset must be >= 0, got: " + failureOffset);
        }
        return new Trace(root, false, Option.some(failureOffset));
    }
}
