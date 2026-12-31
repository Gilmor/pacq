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

import dev.pacq.core.FieldKey;
import dev.pacq.core.PacqBuf;
import dev.pacq.core.PacqSpec;
import dev.pacq.core.ParseResult;
import dev.pacq.core.layer.Layers;
import dev.pacq.core.sensitivity.FieldSensitivity;
import io.vavr.collection.List;
import io.vavr.control.Option;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

import static dev.pacq.core.trace.TraceNodeType.DATA;
import static dev.pacq.core.trace.TraceNodeType.STRUCTURE;
import static dev.pacq.core.trace.TraceNodeType.UNKNOWN;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Unit tests for {@link AsciiArtExporter}.
 *
 * <p>Conventions: JUnit 5 + AssertJ; {@code test_<action>_<when>_<expected>} snake_case; AAA
 * layout.
 */
class AsciiArtExporterTest {

    // -----------------------------------------------------------------------
    // Canonical fixture tree (mirrors JacksonTraceSerializerTest.canonicalTree()).
    // -----------------------------------------------------------------------

    private static TraceNode canonicalTree() {
        TraceNode panLeaf = new TraceNode(DATA, Option.some("2"), 0, 4, "****", List.empty());
        TraceNode innerLeaf = new TraceNode(DATA, Option.some("1"), 4, 4, "48656c6c", List.empty());
        TraceNode graft = new TraceNode(STRUCTURE, Option.some("3"), 4, 4, "", List.of(innerLeaf));
        TraceNode unknown = new TraceNode(UNKNOWN, Option.none(), 8, 2, "ffee", List.empty());
        return new TraceNode(STRUCTURE, Option.none(), 0, 10, "", List.of(panLeaf, graft, unknown));
    }

    private static final String CANONICAL_EXPECTED =
            "STRUCTURE @0+10\n"
            + "+-- DATA #2 @0+4 ****\n"
            + "+-- STRUCTURE #3 @4+4\n"
            + "|   `-- DATA #1 @4+4 48656c6c\n"
            + "`-- UNKNOWN @8+2 ffee";

    // -----------------------------------------------------------------------
    // Deep fixture tree (>= 5 levels, with an interior node that has a following sibling so the
    // "|   " vertical continuation guide is exercised) — mirrors golden-ascii-deep.txt.
    // -----------------------------------------------------------------------

    private static TraceNode deepTree() {
        TraceNode leafF = new TraceNode(DATA, Option.some("6"), 60, 4, "deadbeef", List.empty());
        TraceNode nodeE = new TraceNode(STRUCTURE, Option.some("5"), 60, 4, "", List.of(leafF));
        TraceNode nodeD = new TraceNode(STRUCTURE, Option.some("4"), 60, 4, "", List.of(nodeE));
        TraceNode nodeC = new TraceNode(STRUCTURE, Option.some("3"), 60, 4, "", List.of(nodeD));
        TraceNode nodeB = new TraceNode(STRUCTURE, Option.some("2"), 60, 4, "", List.of(nodeC));
        TraceNode nodeA = new TraceNode(STRUCTURE, Option.some("1"), 60, 4, "", List.of(nodeB));
        TraceNode nodeZ = new TraceNode(DATA, Option.some("9"), 64, 2, "ff00", List.empty());
        return new TraceNode(STRUCTURE, Option.none(), 60, 6, "", List.of(nodeA, nodeZ));
    }

    private static String readClasspathResource(String resourcePath) {
        try (InputStream in = AsciiArtExporterTest.class.getResourceAsStream(resourcePath)) {
            if (in == null) {
                throw new IllegalStateException(resourcePath + " test resource not found");
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String hexOf(byte[] bytes, int offset, int length) {
        StringBuilder hex = new StringBuilder(length * 2);
        for (int i = offset; i < offset + length; i++) {
            String byteHex = Integer.toHexString(bytes[i] & 0xFF).toUpperCase(Locale.ROOT);
            if (byteHex.length() < 2) {
                hex.append('0');
            }
            hex.append(byteHex);
        }
        return hex.toString();
    }

    // -----------------------------------------------------------------------
    // Canonical tree shape (type/fieldId/byte-range/displayValue + branch guides)
    // -----------------------------------------------------------------------

    @Test
    void test_render_canonicalTree_matchesExpectedShape() {
        AsciiArtExporter exporter = new AsciiArtExporter();
        TraceNode tree = canonicalTree();

        String actual = exporter.render(tree);

        assertThat(actual).isEqualTo(CANONICAL_EXPECTED);
    }

    // -----------------------------------------------------------------------
    // Deep (>= 5 level) tree matches the checked-in golden fixture
    // -----------------------------------------------------------------------

    @Test
    void test_render_deepTree_matchesGoldenFixture() {
        AsciiArtExporter exporter = new AsciiArtExporter();
        TraceNode tree = deepTree();

        String actual = exporter.render(tree);

        assertThat(actual).isEqualTo(readClasspathResource("/trace/golden-ascii-deep.txt"));
    }

    // -----------------------------------------------------------------------
    // Partial Trace marks the failure point and byte offset
    // -----------------------------------------------------------------------

    @Test
    void test_render_partialTrace_marksFailurePointAndByteOffset() {
        AsciiArtExporter exporter = new AsciiArtExporter();
        TraceNode dataLeaf = new TraceNode(DATA, Option.some("1"), 0, 4, "41424344", List.empty());
        TraceNode unknownLeaf = new TraceNode(UNKNOWN, Option.none(), 4, 2, "eeff", List.empty());
        TraceNode root = new TraceNode(
                STRUCTURE, Option.none(), 0, 8, "", List.of(dataLeaf, unknownLeaf));
        Trace partial = Trace.partial(root, 6);

        String actual = exporter.render(partial);

        assertThat(actual).isEqualTo(readClasspathResource("/trace/golden-ascii-partial.txt"));
        assertThat(actual).contains("!! parse failed at byte offset 6");
        assertThat(actual).contains("UNKNOWN @4+2");
    }

    // -----------------------------------------------------------------------
    // Complete Trace has no failure banner
    // -----------------------------------------------------------------------

    @Test
    void test_render_completeTrace_hasNoFailureBanner() {
        AsciiArtExporter exporter = new AsciiArtExporter();
        TraceNode tree = canonicalTree();
        Trace complete = Trace.complete(tree);

        String actual = exporter.render(complete);

        assertThat(actual).isEqualTo(exporter.render(complete.root()));
        assertThat(actual).doesNotContain("parse failed");
    }

    // -----------------------------------------------------------------------
    // Masked leaf renders only its projection, never raw bytes
    // -----------------------------------------------------------------------

    interface SensSpec {}

    private static SensSpec sensSpecInstance() {
        return new SensSpec() {};
    }

    private static final FieldKey<SensSpec, String> MASKED_FIELD = FieldKey.of(1);

    @Test
    void test_render_maskedLeaf_showsProjectionNeverRawBytes() {
        byte[] payload = "SEKR".getBytes(StandardCharsets.US_ASCII);
        PacqSpec<SensSpec> spec = PacqSpec.<SensSpec>builder(sensSpecInstance())
                .withField(MASKED_FIELD, Layers.asciiText(4))
                .censor(FieldSensitivity.masked())
                .build();
        ParseResult<SensSpec> result = spec.parse(PacqBuf.wrap(payload));
        assertThat(result.isSuccess()).isTrue();
        Trace trace = Trace.of(result, PacqBuf.wrap(payload));
        AsciiArtExporter exporter = new AsciiArtExporter();

        String actual = exporter.render(trace);

        assertThat(actual).contains("****");
        assertThat(actual).doesNotContain("SEKR");
        String rawHexUpper = hexOf(payload, 0, payload.length);
        assertThat(actual)
                .doesNotContain(rawHexUpper)
                .doesNotContain(rawHexUpper.toLowerCase(Locale.ROOT));
    }

    // -----------------------------------------------------------------------
    // Determinism: same tree twice, and a second instance, are identical
    // -----------------------------------------------------------------------

    @Test
    void test_render_sameTreeTwice_isIdentical() {
        AsciiArtExporter exporter = new AsciiArtExporter();
        TraceNode tree = canonicalTree();

        String first = exporter.render(tree);
        String second = exporter.render(tree);

        assertThat(first).isEqualTo(second);
    }

    @Test
    void test_render_secondInstance_isIdentical() {
        TraceNode tree = canonicalTree();

        String first = new AsciiArtExporter().render(tree);
        String second = new AsciiArtExporter().render(tree);

        assertThat(first).isEqualTo(second);
    }

    // -----------------------------------------------------------------------
    // Null-guarded API
    // -----------------------------------------------------------------------

    @Test
    void test_render_nullTraceNode_throwsNpe() {
        AsciiArtExporter exporter = new AsciiArtExporter();

        assertThatThrownBy(() -> exporter.render((TraceNode) null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("root");
    }

    @Test
    void test_render_nullTrace_throwsNpe() {
        AsciiArtExporter exporter = new AsciiArtExporter();

        assertThatThrownBy(() -> exporter.render((Trace) null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("trace");
    }
}
