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

/**
 * Turns the {@link TraceNode} tree of a {@link Trace} into a document. The caller picks an
 * implementation and calls it directly, for example
 * {@code serializer.serialize(Trace.of(result, buffer).root())}.
 *
 * <p><strong>{@code pacq-core} ships ONLY this interface — no implementation, no serializer
 * dependency.</strong> There is no {@code ServiceLoader}/SPI/{@code META-INF/services}
 * auto-discovery. Concrete
 * implementations live in opt-in modules — e.g. {@code pacq-trace-jackson}'s
 * {@code JacksonTraceSerializer}, which produces a documented, versioned JSON encoding (see
 * {@code docs/trace-json-schema.md}). {@code pacq-core} never imports Jackson, Gson, or any other
 * format library (a test checks it).
 *
 * <p>This is a {@link FunctionalInterface}: a serializer may be supplied as a lambda or method
 * reference wherever a concrete implementation class is unnecessary.
 *
 * <h2>Determinism</h2>
 * <p>Implementations MUST be deterministic: for the same {@link TraceNode} input,
 * {@link #serialize(TraceNode)} MUST return byte-identical output across repeated calls, threads,
 * and runs.
 *
 * <h2>Thread Safety</h2>
 * <p>Implementations should be safe for concurrent use, mirroring the immutability of the
 * {@link TraceNode} tree they walk.
 */
@FunctionalInterface
public interface TraceSerializer {

    /**
     * Serializes {@code node} — the trace-tree root (typically {@code trace.root()}) — into
     * the implementation-defined document bytes (JSON for the Jackson implementation).
     *
     * @param node the trace-tree root to serialize; must not be {@code null}.
     * @return the serialized document bytes; never {@code null}.
     * @throws NullPointerException if {@code node} is {@code null}.
     */
    byte[] serialize(TraceNode node);
}
