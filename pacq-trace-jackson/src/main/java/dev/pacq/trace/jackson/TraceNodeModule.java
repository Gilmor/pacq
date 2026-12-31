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

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.fasterxml.jackson.databind.ser.std.StdSerializer;
import dev.pacq.core.field.Prefix;
import dev.pacq.core.trace.TraceNode;
import io.vavr.control.Option;

import java.io.IOException;

/**
 * Registers the {@link TraceNode} JSON serializer with a Jackson {@link com.fasterxml.jackson.databind.ObjectMapper}.
 *
 * <p>Emits a node object in the FIXED field order defined by the schema-stability commitment
 * ({@code docs/trace-json-schema.md}, "Node object"): {@code type}, {@code fieldId},
 * {@code occurrence}, {@code name}, {@code offset}, {@code length}, {@code valueOffset},
 * {@code valueLength}, {@code prefixes}, {@code displayValue}, {@code children}. Vavr's
 * {@code Option}/{@code List} are handled manually — no Vavr-Jackson datatype module is on the
 * classpath.
 *
 * <h2>Thread Safety</h2>
 * <p>This class is effectively immutable after construction (the constructor mutates the
 * inherited {@link SimpleModule} state via {@code addSerializer}, then no further mutation
 * occurs) and safe for concurrent use.</p>
 */
public final class TraceNodeModule extends SimpleModule {

    /**
     * SpotBugs SE_NO_SERIALVERSIONID: {@link SimpleModule} is {@link java.io.Serializable} (a
     * Jackson base-class artifact); this module carries no serializable state of its own, so the
     * version id is a formality never expected to matter.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Constructs the module and registers the nested {@link TraceNode} serializer.
     */
    public TraceNodeModule() {
        super("TraceNodeModule");
        addSerializer(TraceNode.class, new TraceNodeSerializer());
    }

    /**
     * Writes a {@link TraceNode} as a JSON object with the fields in the fixed order given at
     * {@link TraceNodeModule}, recursing into {@code children} via the same registered serializer.
     */
    private static final class TraceNodeSerializer extends StdSerializer<TraceNode> {

        /**
         * SpotBugs SE_NO_SERIALVERSIONID: {@link StdSerializer} is {@link java.io.Serializable}
         * (a Jackson base-class artifact); this serializer carries no serializable state of its
         * own, so the version id is a formality never expected to matter.
         */
        private static final long serialVersionUID = 1L;

        TraceNodeSerializer() {
            super(TraceNode.class);
        }

        @Override
        public void serialize(TraceNode node, JsonGenerator gen, SerializerProvider provider) throws IOException {
            gen.writeStartObject();

            gen.writeStringField("type", node.type().name());

            writeOptional(gen, "fieldId", node.fieldId());
            gen.writeNumberField("occurrence", node.occurrence());
            writeOptional(gen, "name", node.name());
            gen.writeNumberField("offset", node.offset());
            gen.writeNumberField("length", node.length());
            gen.writeNumberField("valueOffset", node.valueOffset());
            gen.writeNumberField("valueLength", node.valueLength());

            gen.writeArrayFieldStart("prefixes");
            for (Prefix part : node.prefixes()) {
                gen.writeStartObject();
                gen.writeStringField("kind", part.kind().name());
                gen.writeNumberField("offset", part.offset());
                gen.writeNumberField("length", part.length());
                gen.writeEndObject();
            }
            gen.writeEndArray();

            gen.writeStringField("displayValue", node.displayValue());

            gen.writeArrayFieldStart("children");
            for (TraceNode child : node.children()) {
                gen.writeObject(child);
            }
            gen.writeEndArray();

            gen.writeEndObject();
        }

        private static void writeOptional(JsonGenerator gen, String field, Option<String> value)
                throws IOException {
            if (value.isDefined()) {
                gen.writeStringField(field, value.get());
            } else {
                gen.writeNullField(field);
            }
        }
    }
}
