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
 * The {@link dev.pacq.core.sensitivity.FieldSensitivity} declaration model for
 * {@code pacq-core} and its projection for display.
 *
 * <p>This package provides:
 * <ul>
 *   <li>{@link dev.pacq.core.sensitivity.FieldSensitivity} — the sealed sensitivity-level
 *       type ({@code NONE}, {@code MASKED}, {@code HIDDEN}, {@code CUSTOM}) declared once at
 *       the specification level via {@code PacqSpec.Builder#censor(FieldSensitivity)} and
 *       carried structurally on every parsed {@code FieldNode}.</li>
 *   <li>{@link dev.pacq.core.sensitivity.SensitivityProjection} — renders the bytes of a field
 *       by its effective sensitivity.</li>
 *   <li>{@link dev.pacq.core.sensitivity.SensitivityMasks} — ready-made handlers for a
 *       {@code CUSTOM} level.</li>
 * </ul>
 *
 * <p>All types in this package are immutable and safe for concurrent use; a {@code CUSTOM}
 * level's caller-supplied function is invoked by
 * {@link dev.pacq.core.sensitivity.SensitivityProjection} on the calling
 * thread — its own thread-safety remains the caller's responsibility.
 */
@NullMarked
package dev.pacq.core.sensitivity;

import org.jspecify.annotations.NullMarked;
