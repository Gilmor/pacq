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
 * Layer composition engine — the universal bidirectional wire-format building block for
 * {@code pacq-core}.
 *
 * <p>This package provides:
 * <ul>
 *   <li>{@link dev.pacq.core.layer.Layer} — a single bidirectional {@code Layer<In, Out>}
 *       abstraction expressing BOTH parse (decode) and serialize (encode) directions.
 *       Linear composition via {@link dev.pacq.core.layer.Layer#then(Layer)} produces
 *       type-checked {@code Layer<In, C>} pipelines.</li>
 *   <li>{@link dev.pacq.core.layer.Layers} — factory for the primitive layer set:
 *       fixed-length bytes, ASCII text, text in a single-byte code page, numeric text, strict packed-BCD, and lenient
 *       (track-data) packed-BCD.</li>
 *   <li>{@link dev.pacq.core.layer.PrefixedLayer} — a layer that reads the prefixes of its field and
 *       reports them as {@link dev.pacq.core.layer.PrefixPart}s.</li>
 *   <li>{@link dev.pacq.core.layer.PrefixWriter} — writes a prefix declared with
 *       {@code PacqSpec.Builder.prefix(...)} on serialize.</li>
 *   <li>{@link dev.pacq.core.layer.ParseCtx} — a thin parse context carrying the absolute
 *       byte offset so mid-chain failures can report their position accurately.</li>
 *   <li>{@link dev.pacq.core.layer.SerCtx} — a thin serialize context (a stateless
 *       marker).</li>
 * </ul>
 *
 * <p>Composition is strictly linear — {@code .then(...)} is the ONLY combinator.
 * No cross-field dependency, branching, or nesting mechanism is exposed here; a nested format
 * is declared with {@code PacqSpec.Builder.withChildFormat(...)}.
 *
 * <p>All types in this package are immutable and safe for concurrent use.
 */
@NullMarked
package dev.pacq.core.layer;

import org.jspecify.annotations.NullMarked;
