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
package dev.pacq.trace.jackson;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.pacq.core.FieldKey;
import dev.pacq.core.Message;
import dev.pacq.core.PacqBuf;
import dev.pacq.core.PacqSpec;
import dev.pacq.core.layer.Layers;
import dev.pacq.core.sensitivity.FieldSensitivity;
import dev.pacq.core.trace.Trace;
import dev.pacq.core.trace.TraceNode;
import io.vavr.collection.List;
import io.vavr.control.Option;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;

import static dev.pacq.core.trace.TraceNodeType.DATA;
import static dev.pacq.core.trace.TraceNodeType.STRUCTURE;
import static dev.pacq.core.trace.TraceNodeType.UNKNOWN;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Unit tests for {@link JacksonTraceSerializer}.
 *
 * <p>Conventions: JUnit 5 + AssertJ; {@code test_<action>_<when>_<expected>} snake_case; AAA
 * layout.
 */
class JacksonTraceSerializerTest {

    // -----------------------------------------------------------------------
    // Canonical fixture tree, described in docs/trace-json-schema.md ("Canonical example")
    // -----------------------------------------------------------------------

    private static TraceNode canonicalTree() {
        TraceNode panLeaf = new TraceNode(DATA, Option.some("2"), 0, 4, "****", List.empty());
        TraceNode innerLeaf = new TraceNode(DATA, Option.some("1"), 4, 4, "48656C6C", List.empty());
        TraceNode graft = new TraceNode(STRUCTURE, Option.some("3"), 4, 4, "", List.of(innerLeaf));
        TraceNode unknown = new TraceNode(UNKNOWN, Option.none(), 8, 2, "FFEE", List.empty());
        return new TraceNode(STRUCTURE, Option.none(), 0, 10, "", List.of(panLeaf, graft, unknown));
    }

    private static byte[] goldenFixtureBytes() {
        try (InputStream in = JacksonTraceSerializerTest.class
                .getResourceAsStream("/trace/golden-trace.json")) {
            if (in == null) {
                throw new IllegalStateException("golden-trace.json test resource not found");
            }
            return in.readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    // -----------------------------------------------------------------------
    // Golden-fixture match
    // -----------------------------------------------------------------------

    @Test
    void test_serialize_canonicalTree_matchesGoldenFixture() {
        JacksonTraceSerializer serializer = new JacksonTraceSerializer();
        TraceNode tree = canonicalTree();

        byte[] actual = serializer.serialize(tree);

        assertThat(actual).isEqualTo(goldenFixtureBytes());
    }

    // -----------------------------------------------------------------------
    // Determinism: same tree twice, and a second instance, are byte-identical
    // -----------------------------------------------------------------------

    @Test
    void test_serialize_sameTreeTwice_isByteIdentical() {
        JacksonTraceSerializer serializer = new JacksonTraceSerializer();
        TraceNode tree = canonicalTree();

        byte[] first = serializer.serialize(tree);
        byte[] second = serializer.serialize(tree);

        assertThat(first).isEqualTo(second);
    }

    @Test
    void test_serialize_secondInstance_isByteIdentical() {
        TraceNode tree = canonicalTree();

        byte[] first = new JacksonTraceSerializer().serialize(tree);
        byte[] second = new JacksonTraceSerializer().serialize(tree);

        assertThat(first).isEqualTo(second);
    }

    // -----------------------------------------------------------------------
    // Arbitrary depth recursion
    // -----------------------------------------------------------------------

    @Test
    void test_serialize_arbitraryDepth_recursesAllLevels() throws IOException {
        JacksonTraceSerializer serializer = new JacksonTraceSerializer();
        TraceNode tree = canonicalTree();

        byte[] json = serializer.serialize(tree);

        ObjectMapper plainMapper = new ObjectMapper();
        JsonNode root = plainMapper.readTree(json).get("root");
        JsonNode graftNode = root.get("children").get(1);
        assertThat(graftNode.get("type").asText()).isEqualTo("STRUCTURE");
        JsonNode nestedLeaf = graftNode.get("children").get(0);
        assertThat(nestedLeaf.get("type").asText()).isEqualTo("DATA");
        assertThat(nestedLeaf.get("fieldId").asText()).isEqualTo("1");
        assertThat(nestedLeaf.get("displayValue").asText()).isEqualTo("48656C6C");
    }

    @Test
    void test_serialize_deepChain_recursesToDeepestLeaf() throws IOException {
        JacksonTraceSerializer serializer = new JacksonTraceSerializer();
        int depth = 64;
        TraceNode tree = deepChain(depth);

        byte[] json = serializer.serialize(tree);

        ObjectMapper plainMapper = new ObjectMapper();
        JsonNode node = plainMapper.readTree(json).get("root");
        for (int i = 0; i < depth; i++) {
            assertThat(node.get("type").asText()).isEqualTo("STRUCTURE");
            node = node.get("children").get(0);
        }
        assertThat(node.get("type").asText()).isEqualTo("DATA");
        assertThat(node.get("fieldId").asText()).isEqualTo("deep-leaf");
        assertThat(node.get("displayValue").asText()).isEqualTo("deadbeef");
    }

    /**
     * Builds a chain of {@code depth} nested {@code STRUCTURE} nodes with a single {@code DATA}
     * leaf at the bottom, deeper than the canonical fixture.
     */
    private static TraceNode deepChain(int depth) {
        TraceNode node = new TraceNode(DATA, Option.some("deep-leaf"), 0, 4, "deadbeef", List.empty());
        for (int i = 0; i < depth; i++) {
            node = new TraceNode(STRUCTURE, Option.none(), 0, 4, "", List.of(node));
        }
        return node;
    }

    // -----------------------------------------------------------------------
    // UNKNOWN node carries type + byte range
    // -----------------------------------------------------------------------

    @Test
    void test_serialize_unknownNode_carriesTypeAndByteRange() throws IOException {
        JacksonTraceSerializer serializer = new JacksonTraceSerializer();
        TraceNode tree = canonicalTree();

        byte[] json = serializer.serialize(tree);

        ObjectMapper plainMapper = new ObjectMapper();
        JsonNode root = plainMapper.readTree(json).get("root");
        JsonNode unknownNode = root.get("children").get(2);
        assertThat(unknownNode.get("type").asText()).isEqualTo("UNKNOWN");
        assertThat(unknownNode.get("fieldId").isNull()).isTrue();
        assertThat(unknownNode.get("offset").asInt()).isEqualTo(8);
        assertThat(unknownNode.get("length").asInt()).isEqualTo(2);
    }

    // -----------------------------------------------------------------------
    // Sensitive leaf emits only its displayValue projection
    // -----------------------------------------------------------------------

    @Test
    void test_serialize_sensitiveLeaf_emitsOnlyDisplayProjection() throws IOException {
        JacksonTraceSerializer serializer = new JacksonTraceSerializer();
        TraceNode tree = canonicalTree();

        byte[] json = serializer.serialize(tree);

        ObjectMapper plainMapper = new ObjectMapper();
        JsonNode root = plainMapper.readTree(json).get("root");
        JsonNode maskedLeaf = root.get("children").get(0);
        assertThat(maskedLeaf.get("type").asText()).isEqualTo("DATA");
        assertThat(maskedLeaf.get("fieldId").asText()).isEqualTo("2");
        assertThat(maskedLeaf.get("displayValue").asText()).isEqualTo("****");
        assertThat(maskedLeaf.get("children")).isEmpty();
        // Only the documented fields — no additional raw-byte surface.
        java.util.List<String> fieldNames = new java.util.ArrayList<>();
        maskedLeaf.fieldNames().forEachRemaining(fieldNames::add);
        assertThat(fieldNames)
                .containsExactly("type", "fieldId", "occurrence", "name", "offset", "length",
                        "valueOffset", "valueLength", "prefixes", "displayValue", "children");
    }

    // -----------------------------------------------------------------------
    // The trace of a failed parse: neither a cut nor a broken field shows the unread PAN
    // -----------------------------------------------------------------------

    interface Spec {}

    @Test
    void test_serialize_traceOfFailedParse_neverContainsThePan() {
        PacqSpec<Spec> spec = PacqSpec.<Spec>builder(new Spec() {})
                .withField(FieldKey.<Spec, String>of(1), Layers.numericText(2)).name("Code")
                .withField(FieldKey.<Spec, String>of(2), Layers.numericText(16)).censor(FieldSensitivity.masked())
                .withField(FieldKey.<Spec, String>of(3), Layers.numericText(2))
                .build();
        java.util.List<String> inputs = new java.util.ArrayList<>(java.util.List.of("0x411111111111111107"));
        String valid = "07411111111111111107";
        for (int length = 0; length <= valid.length(); length++) {
            inputs.add(valid.substring(0, length));
        }

        for (String input : inputs) {
            PacqBuf source = PacqBuf.wrap(input.getBytes(StandardCharsets.US_ASCII));
            Trace trace = Trace.of(spec.parse(source), source);

            String json = new String(new JacksonTraceSerializer().serialize(trace.root()), StandardCharsets.UTF_8);

            assertThat(json).as(input).doesNotContain("4111").doesNotContain("34313131");
        }
    }

    // -----------------------------------------------------------------------
    // The deepest message the default limit allows
    // -----------------------------------------------------------------------

    @Test
    void test_serialize_messageAtTheDefaultDepthLimit_isWrittenAndReadByAPlainMapper() throws IOException {
        FieldKey<Spec, Message<Spec>> child = FieldKey.of(2);
        PacqSpec<Spec> spec = PacqSpec.<Spec>builder(new Spec() {})
                .withField(FieldKey.<Spec, String>of(1), Layers.numericText(2)).build();
        for (int level = 1; level < 100; level++) {
            spec = PacqSpec.<Spec>builder(new Spec() {}).withChildFormat(child, 2, spec).build();
        }
        PacqBuf source = PacqBuf.wrap("42".getBytes(StandardCharsets.US_ASCII));

        byte[] json = new JacksonTraceSerializer().serialize(Trace.of(spec.parse(source), source).root());

        JsonNode node = new ObjectMapper().readTree(json).get("root");
        for (int level = 1; level < 100; level++) {
            node = node.get("children").get(0);
        }
        assertThat(node.get("children").get(0).get("displayValue").asText()).isEqualTo("42");
        assertThat(json).hasSizeLessThan(1_000_000);
    }

    // -----------------------------------------------------------------------
    // Interface null-guard
    // -----------------------------------------------------------------------

    @Test
    void test_serialize_null_throwsNpe() {
        JacksonTraceSerializer serializer = new JacksonTraceSerializer();

        assertThatThrownBy(() -> serializer.serialize(null))
                .isInstanceOf(NullPointerException.class);
    }
}
