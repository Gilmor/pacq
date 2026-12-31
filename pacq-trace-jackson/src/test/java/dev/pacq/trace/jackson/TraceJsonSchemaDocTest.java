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

import dev.pacq.core.field.Prefix;
import dev.pacq.core.field.PrefixKind;
import dev.pacq.core.trace.TraceNode;
import io.vavr.collection.List;
import io.vavr.control.Option;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static dev.pacq.core.trace.TraceNodeType.DATA;
import static dev.pacq.core.trace.TraceNodeType.STRUCTURE;
import static dev.pacq.core.trace.TraceNodeType.UNKNOWN;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Proves that the examples in the documented schema match the actual serializer output: reads
 * {@code docs/trace-json-schema.md}, asserts it embeds the canonical golden JSON verbatim, and
 * asserts the golden equals {@code serialize(canonicalTree())} — so the examples in the doc can
 * never silently drift from the serializer.
 *
 * <p>Conventions: JUnit 5 + AssertJ; {@code test_<action>_<when>_<expected>} snake_case; AAA
 * layout.
 */
class TraceJsonSchemaDocTest {

    private static TraceNode canonicalTree() {
        TraceNode panLeaf = new TraceNode(DATA, Option.some("2"), 0, 4, "****", List.empty());
        TraceNode innerLeaf = new TraceNode(DATA, Option.some("1"), 4, 4, "48656C6C", List.empty());
        TraceNode graft = new TraceNode(STRUCTURE, Option.some("3"), 4, 4, "", List.of(innerLeaf));
        TraceNode unknown = new TraceNode(UNKNOWN, Option.none(), 8, 2, "FFEE", List.empty());
        return new TraceNode(STRUCTURE, Option.none(), 0, 10, "", List.of(panLeaf, graft, unknown));
    }

    private static byte[] goldenFixtureBytes() {
        try (InputStream in = TraceJsonSchemaDocTest.class.getResourceAsStream("/trace/golden-trace.json")) {
            if (in == null) {
                throw new IllegalStateException("golden-trace.json test resource not found");
            }
            return in.readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Resolves {@code docs/trace-json-schema.md} relative to the reactor repo root. Surefire runs
     * with the module directory as CWD ({@code pacq-trace-jackson}), so the doc lives one level up
     * at {@code ../docs/trace-json-schema.md}. Falls back to walking up from
     * {@code user.dir} to the first ancestor containing {@code docs/trace-json-schema.md} when the
     * tests run in another directory.
     */
    private static Path resolveSchemaDocPath() {
        Path direct = Path.of("..", "docs", "trace-json-schema.md");
        if (Files.exists(direct)) {
            return direct;
        }
        Path candidate = Path.of(System.getProperty("user.dir"));
        while (candidate != null) {
            Path docPath = candidate.resolve("docs").resolve("trace-json-schema.md");
            if (Files.exists(docPath)) {
                return docPath;
            }
            candidate = candidate.getParent();
        }
        throw new IllegalStateException(
                "docs/trace-json-schema.md not found relative to module dir or any ancestor of "
                + System.getProperty("user.dir"));
    }

    @Test
    void test_schemaDoc_containsCanonicalExample_matchingSerializerOutput() throws IOException {
        Path schemaDocPath = resolveSchemaDocPath();
        String schemaDocContent = Files.readString(schemaDocPath, StandardCharsets.UTF_8);
        String goldenJson = new String(goldenFixtureBytes(), StandardCharsets.UTF_8);

        assertThat(schemaDocContent).contains(goldenJson);

        JacksonTraceSerializer serializer = new JacksonTraceSerializer();
        byte[] actual = serializer.serialize(canonicalTree());
        assertThat(actual).isEqualTo(goldenFixtureBytes());
    }

    @Test
    void test_schemaDoc_containsPrefixedNodeExample_matchingSerializerOutput() throws IOException {
        TraceNode prefixed = new TraceNode(DATA, Option.some("2"), 1, Option.some("Primary account number"),
                0, 18, 2, 16, List.of(new Prefix(PrefixKind.LENGTH, 0, 2)), "*".repeat(16), List.empty());

        String json = new String(new JacksonTraceSerializer().serialize(prefixed), StandardCharsets.UTF_8);

        String node = json.substring("{\"schemaVersion\":2,\"root\":".length(), json.length() - 1);
        assertThat(Files.readString(resolveSchemaDocPath(), StandardCharsets.UTF_8))
                .contains("```json\n" + node + "\n```");
    }
}
