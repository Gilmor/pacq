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
package dev.pacq.core.sensitivity;

import dev.pacq.core.PacqBuf;

import java.util.Objects;
import java.util.function.Function;

/**
 * The declared sensitivity level attached to a field in a {@link dev.pacq.core.PacqSpec}.
 *
 * <p>Exactly four conceptual variants exist:
 * <ul>
 *   <li>{@link #none()} — no sensitivity; the field's raw value is freely accessible.</li>
 *   <li>{@link #masked()} — the field carries sensitive data that should be masked on
 *       display (e.g. a PAN).</li>
 *   <li>{@link #hidden()} — the field carries highly sensitive data that should be fully
 *       hidden on display (e.g. a PIN block).</li>
 *   <li>{@link #custom(Function)} — the field's display projection is produced by a
 *       caller-supplied byte-transform function.</li>
 * </ul>
 *
 * <p>This type is the declaration only — it is stored on the immutable
 * {@link dev.pacq.core.PacqSpec} and threaded onto the parsed {@link dev.pacq.core.field.FieldNode}
 * tree so that {@code sensitivity()} is a structural node accessor, not a side lookup.
 * {@link dev.pacq.core.field.FieldNode#effectiveSensitivity()} resolves it against the ancestors,
 * and {@link SensitivityProjection} applies the {@link #custom(Function)} handler to bytes.
 *
 * <h2>Thread Safety</h2>
 * <p>This class is immutable and safe for concurrent use. The three stateless levels are
 * canonical singletons; a {@code CUSTOM} instance's stored function is treated as an opaque,
 * caller-owned reference and is never invoked by this type.</p>
 */
public sealed interface FieldSensitivity permits FieldSensitivity.Level, FieldSensitivity.Custom {

    /**
     * Returns the canonical {@code NONE} sensitivity level — the default for every field that
     * has not been explicitly censored.
     *
     * @return the canonical {@code NONE} singleton.
     */
    static FieldSensitivity none() {
        return Level.NONE;
    }

    /**
     * Returns the canonical {@code MASKED} sensitivity level.
     *
     * @return the canonical {@code MASKED} singleton.
     */
    static FieldSensitivity masked() {
        return Level.MASKED;
    }

    /**
     * Returns the canonical {@code HIDDEN} sensitivity level.
     *
     * @return the canonical {@code HIDDEN} singleton.
     */
    static FieldSensitivity hidden() {
        return Level.HIDDEN;
    }

    /**
     * Returns a {@code CUSTOM} sensitivity level carrying {@code fn} as its byte-transform
     * handler.
     *
     * <p>{@code fn} is stored as-is and retrievable via {@link Custom#handler()}.
     * {@link SensitivityProjection} applies it to produce a display projection.
     *
     * @param fn the byte-transform handler; must not be {@code null}.
     * @return a new {@code CUSTOM} sensitivity level wrapping {@code fn}.
     * @throws NullPointerException if {@code fn} is {@code null}.
     */
    static FieldSensitivity custom(Function<PacqBuf, PacqBuf> fn) {
        return new Custom(fn);
    }

    /**
     * Returns {@code sensitivity}'s rank in the total order used for max-severity parent-wins
     * resolution by {@link dev.pacq.core.field.FieldNode#effectiveSensitivity()}:
     * {@code NONE(0) < MASKED(1) < CUSTOM(2) < HIDDEN(3)}.
     *
     * <p>{@code HIDDEN} reveals nothing
     * and must always be supreme (a parent marked {@code HIDDEN} masks all descendants regardless
     * of their own setting); {@code CUSTOM} applies a caller-supplied transformation whose
     * protection is intentful but opaque, so it must outrank the generic {@code MASKED} — an
     * ancestor's plain mask must never silently discard a descendant's deliberately attached
     * custom handler; {@code NONE} is unprotected and ranks lowest.
     *
     * <p>Every one of the four conceptual variants ({@link Level#NONE}, {@link Level#MASKED},
     * {@link Custom}, {@link Level#HIDDEN}) maps to a distinct {@code int}, so the order is total
     * (no ties across different conceptual variants — the only tie possible is
     * {@code CUSTOM}-vs-{@code CUSTOM}, both ranking {@code 2}).
     *
     * @param sensitivity the sensitivity value to rank; must not be {@code null}.
     * @return the rank as a non-negative {@code int}; higher means more sensitive.
     * @throws NullPointerException if {@code sensitivity} is {@code null}.
     */
    static int severityRank(FieldSensitivity sensitivity) {
        Objects.requireNonNull(sensitivity, "sensitivity");
        if (sensitivity == Level.NONE) {
            return 0;
        }
        if (sensitivity == Level.MASKED) {
            return 1;
        }
        if (sensitivity instanceof Custom) {
            return 2;
        }
        if (sensitivity == Level.HIDDEN) {
            return 3;
        }
        throw new IllegalStateException(
                "severityRank: unsupported FieldSensitivity variant " + sensitivity.getClass());
    }

    /**
     * The three stateless sensitivity levels, represented as canonical enum singletons.
     *
     * <p>Nested inside {@link FieldSensitivity} — not a top-level type — so the
     * {@code Thread Safety} Javadoc marker and null-marking conventions apply only to the
     * enclosing top-level {@link FieldSensitivity} type.
     */
    enum Level implements FieldSensitivity {
        /** No sensitivity — the field's raw value is freely accessible. */
        NONE,
        /** The field should be masked on display. */
        MASKED,
        /** The field should be fully hidden on display. */
        HIDDEN
    }

    /**
     * The {@code CUSTOM} sensitivity level, carrying a caller-supplied byte-transform function.
     *
     * <p>Nested inside {@link FieldSensitivity} — not a top-level type.
     *
     * @param handler the byte-transform function that {@link SensitivityProjection} applies to
     *                produce a display projection; never {@code null}.
     */
    record Custom(Function<PacqBuf, PacqBuf> handler) implements FieldSensitivity {

        /**
         * Compact constructor — validates the handler is non-null.
         *
         * @param handler the byte-transform function; must not be {@code null}.
         * @throws NullPointerException if {@code handler} is {@code null}.
         */
        public Custom {
            Objects.requireNonNull(handler, "handler");
        }
    }
}
