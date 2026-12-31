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

import java.util.Iterator;
import java.util.Locale;
import java.util.Objects;

/**
 * Renders a {@link TraceNode} tree, or a full {@link Trace} with the point where the parse failed,
 * as a deterministic, human-readable ASCII-art tree.
 *
 * <p>One line per node: {@code TYPE #<fieldId>[<occurrence>] "<name>" @<offset>+<length> <value>}.
 * The occurrence is printed from the second one on; the field id, the name and the value are left
 * out when the node has none.
 *
 * <p>{@code AsciiArtExporter} is a plain direct-call utility, not a {@link TraceSerializer}: a
 * serializer gets only the root node, while the failure point is part of the {@link Trace}.
 *
 * <h2>Leak discipline</h2>
 * <p>The renderer prints {@link TraceNode#displayValue()} as it is and never reads bytes: the trace is
 * already masked, except the unknown bytes of one made with {@link UnknownBytes#SHOWN}. A decoded text can hold any character, so control and invisible formatting characters of
 * names and values are printed as an escape ({@code \}{@code u000A}); a value cannot break the
 * lines of the tree or drive the terminal.
 *
 * <h2>Determinism</h2>
 * <p>For the same input, {@link #render(TraceNode)} / {@link #render(Trace)} return an
 * identical {@link String} across repeated calls, instances, threads, and runs. The line
 * separator is a literal {@code '\n'} (LF) — never {@link System#lineSeparator()} — and there is
 * no trailing newline.
 *
 * <h2>Thread Safety</h2>
 * <p>This class is immutable (stateless) and safe for concurrent use.</p>
 */
public final class AsciiArtExporter {

    private static final String LAST_CONNECTOR = "`-- ";
    private static final String MID_CONNECTOR = "+-- ";
    private static final String LAST_CONTINUATION = "    ";
    private static final String MID_CONTINUATION = "|   ";

    /**
     * Constructs a new {@code AsciiArtExporter}. Stateless — safe to construct once and reuse, or
     * to construct per call.
     */
    public AsciiArtExporter() {
    }

    /**
     * Renders {@code root} and its full descendant tree as an ASCII-art tree, depth-first
     * pre-order, one line per node, LF-separated with no trailing newline.
     *
     * @param root the trace-tree root to render; must not be {@code null}.
     * @return the rendered ASCII-art text; never {@code null}.
     * @throws NullPointerException if {@code root} is {@code null}.
     */
    public String render(TraceNode root) {
        Objects.requireNonNull(root, "root");
        StringBuilder sb = new StringBuilder();
        appendBody(sb, root);
        appendChildren(sb, root, "");
        return sb.toString();
    }

    /**
     * Renders {@code trace}'s tree exactly like {@link #render(TraceNode)}; when {@code trace} is
     * partial ({@link Trace#isComplete()} is {@code false}) additionally appends a
     * trailing failure banner carrying the failing byte offset from
     * {@link Trace#failurePoint()}, which for an error inside a nested field
     * is the offset of the innermost error. A complete trace renders
     * identically to {@code render(trace.root())} — no banner is emitted.
     *
     * @param trace the trace to render; must not be {@code null}.
     * @return the rendered ASCII-art text, with a failure banner appended for a partial trace;
     *          never {@code null}.
     * @throws NullPointerException if {@code trace} is {@code null}.
     */
    public String render(Trace trace) {
        Objects.requireNonNull(trace, "trace");
        String rendered = render(trace.root());
        if (trace.isComplete()) {
            return rendered;
        }
        return rendered + '\n' + "!! parse failed at byte offset " + trace.failurePoint().get();
    }

    /**
     * Appends {@code node}'s children, depth-first pre-order, each preceded by a {@code '\n'} and
     * its computed prefix/connector, recursing with the continuation prefix extended for each
     * child's own descendants.
     */
    private static void appendChildren(StringBuilder sb, TraceNode node, String prefix) {
        Iterator<TraceNode> children = node.children().iterator();
        while (children.hasNext()) {
            TraceNode child = children.next();
            boolean isLast = !children.hasNext();
            sb.append('\n')
                    .append(prefix)
                    .append(isLast ? LAST_CONNECTOR : MID_CONNECTOR);
            appendBody(sb, child);
            String childPrefix = prefix + (isLast ? LAST_CONTINUATION : MID_CONTINUATION);
            appendChildren(sb, child, childPrefix);
        }
    }

    /** Appends the line of one node, without prefix, connector and line separator. */
    private static void appendBody(StringBuilder sb, TraceNode node) {
        sb.append(node.type().name());
        if (node.fieldId().isDefined()) {
            sb.append(" #").append(node.fieldId().get());
            if (node.occurrence() > 1) {
                sb.append('[').append(node.occurrence()).append(']');
            }
        }
        if (node.name().isDefined()) {
            sb.append(" \"");
            appendEscaped(sb, node.name().get());
            sb.append('"');
        }
        sb.append(" @").append(node.offset()).append('+').append(node.length());
        if (!node.displayValue().isEmpty()) {
            sb.append(' ');
            appendEscaped(sb, node.displayValue());
        }
    }

    private static void appendEscaped(StringBuilder sb, String text) {
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (Character.getType(c)) {
                case Character.CONTROL, Character.FORMAT, Character.LINE_SEPARATOR, Character.PARAGRAPH_SEPARATOR ->
                        sb.append(String.format(Locale.ROOT, "\\u%04X", (int) c));
                default -> sb.append(c);
            }
        }
    }
}
