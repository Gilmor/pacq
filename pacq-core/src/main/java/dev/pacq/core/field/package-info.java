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
 * Sealed {@link dev.pacq.core.field.FieldNode} typed-tree model and 100% byte-coverage
 * invariant for {@code pacq-core}.
 *
 * <p>This package provides:
 * <ul>
 *   <li>{@link dev.pacq.core.field.FieldNode} — sealed interface over the seven node variants
 *       ({@code DataNode}, {@code StructureNode}, {@code LengthNode}, {@code SeparatorNode},
 *       {@code PaddingNode}, {@code ChecksumNode}, {@code UnknownNode}).</li>
 *   <li>{@link dev.pacq.core.field.NodeKind} — the kind of a declared field.</li>
 *   <li>{@link dev.pacq.core.field.Prefix} and {@link dev.pacq.core.field.PrefixKind} — the bytes
 *       in front of the value of a node: a length, a separator, a tag.</li>
 *   <li>{@link dev.pacq.core.field.DecodedText} — the decoded text of a node, never printed by
 *       {@code toString()}.</li>
 *   <li>{@link dev.pacq.core.field.Range} — a half-open byte-range helper used by the coverage
 *       invariant ({@code isCoverageComplete()} / {@code gaps()}).</li>
 * </ul>
 *
 * <p>All types in this package are immutable and safe for concurrent use.
 */
@NullMarked
package dev.pacq.core.field;

import org.jspecify.annotations.NullMarked;
