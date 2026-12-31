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
/**
 * The printable tree of a parsed message.
 *
 * <p>This package provides:
 * <ul>
 *   <li>{@link dev.pacq.core.trace.Trace} — derived with {@code Trace.of(result, buffer)} from a
 *       successful or failed parse; holds the root node and the failure point.</li>
 *   <li>{@link dev.pacq.core.trace.TraceNode} — one node: identifier, name, position, prefixes and
 *       the value to show, already masked by sensitivity.</li>
 *   <li>{@link dev.pacq.core.trace.UnknownBytes} — whether a trace masks the bytes of
 *       {@code UNKNOWN} nodes (the default) or shows them, for test environments only.</li>
 *   <li>{@link dev.pacq.core.trace.TraceNodeType} — a stable token per
 *       {@link dev.pacq.core.field.FieldNode} variant.</li>
 *   <li>{@link dev.pacq.core.trace.AsciiArtExporter} — prints a trace as text.</li>
 *   <li>{@link dev.pacq.core.trace.TraceSerializer} — the interface of a machine-readable export;
 *       the JSON implementation is in {@code pacq-trace-jackson}.</li>
 * </ul>
 *
 * <p>All types in this package are immutable and safe for concurrent use.
 */
@NullMarked
package dev.pacq.core.trace;

import org.jspecify.annotations.NullMarked;
