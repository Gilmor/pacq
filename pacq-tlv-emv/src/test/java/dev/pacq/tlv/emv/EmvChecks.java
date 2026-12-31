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
package dev.pacq.tlv.emv;

import dev.pacq.core.PacqBuf;
import dev.pacq.core.ParseResult;
import dev.pacq.core.field.FieldNode;
import dev.pacq.core.field.Prefix;
import dev.pacq.core.outcome.PacqError;
import dev.pacq.core.outcome.ParseError;
import dev.pacq.core.trace.AsciiArtExporter;
import dev.pacq.core.trace.Trace;
import dev.pacq.core.trace.TraceNode;
import dev.pacq.core.trace.TraceNodeType;
import dev.pacq.core.trace.UnknownBytes;

import java.util.HexFormat;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;

/** Checks shared by the tests of this module: byte coverage of a tree and everything a result prints. */
final class EmvChecks {

    private EmvChecks() {
    }

    /** Asserts that leaves and prefixes cover {@code [start, end of source)} exactly once. */
    static void assertCoversEachByteOnce(ParseResult<?> result, PacqBuf source, int start, String description) {
        FieldNode root = result.rootNode();
        int[] covered = new int[source.writerIndex()];
        cover(root, covered);
        for (int i = 0; i < covered.length; i++) {
            assertThat(covered[i]).as("%s: times byte %d is covered", description, i).isEqualTo(i < start ? 0 : 1);
        }
        assertThat(root.offset()).as(description).isEqualTo(start);
        assertThat(root.endExclusive()).as(description).isEqualTo(covered.length);
        assertThat(root.isCoverageComplete()).as(description).isTrue();
    }

    private static void cover(FieldNode node, int[] covered) {
        for (Prefix part : node.prefixes()) {
            for (int i = part.offset(); i < part.offset() + part.length(); i++) {
                covered[i]++;
            }
        }
        if (node.isLeaf()) {
            for (int i = node.valueOffset(); i < node.endExclusive(); i++) {
                covered[i]++;
            }
        }
        node.children().forEach(child -> cover(child, covered));
    }

    /**
     * Returns all a caller can print of {@code result} in upper case: the display value of every tree
     * and trace node, the trace and its drawing, {@code toString()} and the error with all causes.
     * The JSON export prints the display values of the trace nodes.
     */
    static String everythingPrinted(ParseResult<?> result, PacqBuf source) {
        StringBuilder text = new StringBuilder(result.toString()).append('\n');
        addTree(result.rootNode(), source, text);
        Trace trace = Trace.of(result, source);
        addTrace(trace.root(), text);
        text.append(trace).append('\n').append(new AsciiArtExporter().render(trace)).append('\n');
        result.message().forEach(message -> text.append(message).append('\n'));
        result.error().forEach(error -> addError(error, text));
        return text.toString().toUpperCase(Locale.ROOT);
    }

    /**
     * Asserts what both modes of a trace show: the bytes of an {@code UNKNOWN} node as stars or as
     * hex, every other node alike. Returns the trace that shows the unknown bytes.
     */
    static Trace assertBothModes(ParseResult<?> result, PacqBuf source, String description) {
        Trace masked = Trace.of(result, source);
        Trace shown = Trace.of(result, source, UnknownBytes.SHOWN);
        assertBothModes(masked.root(), shown.root(), source, description);
        return shown;
    }

    private static void assertBothModes(TraceNode masked, TraceNode shown, PacqBuf source, String description) {
        if (masked.type() == TraceNodeType.UNKNOWN) {
            assertThat(masked.displayValue()).as(description).isEqualTo("*".repeat(masked.length()));
            assertThat(shown.displayValue()).as(description).isEqualTo(
                    HexFormat.of().withUpperCase().formatHex(source.getBytes(masked.offset(), masked.length())));
        } else {
            assertThat(shown.displayValue()).as(description).isEqualTo(masked.displayValue());
        }
        assertThat(shown.children()).as(description).hasSameSizeAs(masked.children());
        masked.children().zip(shown.children())
                .forEach(pair -> assertBothModes(pair._1, pair._2, source, description));
    }

    /** Returns the trace and its drawing in upper case. */
    static String printed(Trace trace) {
        return (trace + "\n" + new AsciiArtExporter().render(trace)).toUpperCase(Locale.ROOT);
    }

    private static void addTree(FieldNode node, PacqBuf source, StringBuilder text) {
        text.append(node.displayValue(source)).append('\n').append(node).append('\n');
        node.children().forEach(child -> addTree(child, source, text));
    }

    private static void addTrace(TraceNode node, StringBuilder text) {
        text.append(node.displayValue()).append('\n');
        node.children().forEach(child -> addTrace(child, text));
    }

    private static void addError(PacqError error, StringBuilder text) {
        text.append(error).append('\n').append(error.message()).append('\n');
        if (error instanceof ParseError parseError) {
            parseError.causes().forEach(cause -> addError(cause, text));
        }
    }

    /** Asserts that no three consecutive bytes of the hex string {@code secret} are in {@code text}. */
    static void assertNoPartOf(String secret, String text, String description) {
        for (int i = 0; i + 6 <= secret.length(); i += 2) {
            assertThat(text).as(description).doesNotContain(secret.substring(i, i + 6));
        }
    }
}
