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

import com.fasterxml.jackson.core.JsonEncoding;
import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.pacq.core.trace.TraceNode;
import dev.pacq.core.trace.TraceSerializer;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Objects;

/**
 * The Jackson-backed {@link TraceSerializer} implementation.
 *
 * <p>Produces deterministic, compact (no indentation), UTF-8 JSON with a fixed envelope
 * ({@code schemaVersion}, {@code root}) and a fixed per-node field order — see
 * {@code docs/trace-json-schema.md} ("Node object") for the full schema-stability
 * commitment. This is the ONLY module in the PACQ codebase allowed to depend on Jackson:
 * {@code pacq-core} ships only the {@link TraceSerializer} interface.
 *
 * <h2>Thread Safety</h2>
 * <p>This class is immutable and safe for concurrent use: the internal {@link ObjectMapper} is
 * configured once in the constructor and never mutated afterward.</p>
 */
public final class JacksonTraceSerializer implements TraceSerializer {

    private final ObjectMapper mapper;

    /**
     * Constructs a serializer with a freshly configured {@link ObjectMapper} — compact output
     * (no {@code SerializationFeature.INDENT_OUTPUT}, the deterministic default) with the
     * {@link TraceNodeModule} registered.
     */
    public JacksonTraceSerializer() {
        this.mapper = new ObjectMapper().registerModule(new TraceNodeModule());
    }

    /**
     * Serializes {@code node} into compact, deterministic JSON: {@code {"schemaVersion":
     * <int>,"root":<node>}}.
     *
     * <p>The envelope is emitted directly via {@link JsonGenerator} calls ({@code
     * writeStartObject} &rarr; {@code writeNumberField("schemaVersion", ...)} &rarr; {@code
     * writeFieldName("root")} &rarr; {@code writeObject(node)} &rarr; {@code writeEndObject})
     * rather than via a reflectively-serialized envelope type, so no JPMS {@code opens} directive
     * is needed for Jackson to reach a private record's accessors.
     *
     * @param node the trace-tree root to serialize; must not be {@code null}.
     * @return the UTF-8 JSON document bytes; never {@code null}.
     * @throws NullPointerException  if {@code node} is {@code null}.
     * @throws IllegalStateException if the well-formed in-memory tree unexpectedly fails to
     *                                serialize (should never happen; wraps the checked {@link
     *                                IOException}, which the {@link TraceSerializer} interface
     *                                does not declare).
     */
    @Override
    public byte[] serialize(TraceNode node) {
        Objects.requireNonNull(node, "node");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (JsonGenerator gen = mapper.getFactory().createGenerator(out, JsonEncoding.UTF8)) {
            gen.writeStartObject();
            gen.writeNumberField("schemaVersion", TraceNode.SCHEMA_VERSION);
            gen.writeFieldName("root");
            gen.writeObject(node);
            gen.writeEndObject();
        } catch (IOException e) {
            throw new IllegalStateException(
                    "unexpected JSON serialization failure for a well-formed TraceNode tree", e);
        }
        return out.toByteArray();
    }
}
