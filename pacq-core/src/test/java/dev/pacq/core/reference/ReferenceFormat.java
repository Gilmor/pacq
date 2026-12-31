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
package dev.pacq.core.reference;

import dev.pacq.core.FieldKey;
import dev.pacq.core.Message;
import dev.pacq.core.PacqSpec;
import dev.pacq.core.layer.Layers;

/**
 * A fixed-width reference message layout exercising the whole {@code pacq-core} engine
 * end-to-end, assembled ONLY from public factory methods already proven in
 * {@code PacqSpecChildFormatTest} — no package-private core member is touched.
 *
 * <p>Layout (8 bytes total, {@link #parentSpec()}):
 * <pre>
 * offset  0  1 | 2  3  4  5 | 6  7
 *        [ prefix ][ childFormat(4) ][ suffix ]
 *        asciiText  [ childSpec: numericText(2) + asciiText(2) ]  numericText
 * </pre>
 *
 * <p>The {@code childFormat} field proves cross-boundary nesting: its 4-byte
 * extent is parsed/serialized entirely by {@link #childSpec()}, and the resulting nested
 * {@link Message}{@code <ChildSpec>} is grafted into the parent tree at that byte range.
 *
 * <p>{@link #GOLDEN_TEXT} is the canonical byte-identity oracle for {@code golden.bin} (also
 * used directly by {@code ReferenceFormatE2ETest} to cross-check {@code FixtureLoader}-loaded
 * bytes against the same literal this class documents).
 */
final class ReferenceFormat {

    private ReferenceFormat() {
        // utility class — no instances
    }

    /**
     * The exact 8-byte golden payload, as US-ASCII text, mirrored in {@code golden.bin}:
     * prefix {@code "PX"} + child {@code "42AB"} (numeric {@code "42"} + ascii {@code "AB"}) +
     * suffix {@code "99"}.
     */
    static final String GOLDEN_TEXT = "PX42AB99";

    // -----------------------------------------------------------------------
    // Child spec: numericText(2) + asciiText(2) = 4 bytes
    // -----------------------------------------------------------------------

    /** Phantom marker interface scoping the child spec's {@link FieldKey}s. */
    interface ChildSpec {}

    private static final ChildSpec CHILD_SPEC_MARKER = new ChildSpec() {};

    static final FieldKey<ChildSpec, String> CHILD_NUM = FieldKey.of(1);
    static final FieldKey<ChildSpec, String> CHILD_ASCII = FieldKey.of(2);

    /**
     * Builds the 4-byte child specification: a 2-digit numeric field followed by a 2-character
     * ASCII field.
     *
     * @return a new {@link PacqSpec}{@code <ChildSpec>}.
     */
    static PacqSpec<ChildSpec> childSpec() {
        return PacqSpec.<ChildSpec>builder(CHILD_SPEC_MARKER)
                .withField(CHILD_NUM, Layers.numericText(2))
                .withField(CHILD_ASCII, Layers.asciiText(2))
                .build();
    }

    // -----------------------------------------------------------------------
    // Parent spec: asciiText(2) + childFormat(4) + numericText(2) = 8 bytes
    // -----------------------------------------------------------------------

    /** Phantom marker interface scoping the parent spec's {@link FieldKey}s. */
    interface ParentSpec {}

    private static final ParentSpec PARENT_SPEC_MARKER = new ParentSpec() {};

    static final FieldKey<ParentSpec, String> PARENT_PREFIX = FieldKey.of(1);
    static final FieldKey<ParentSpec, Message<ChildSpec>> PARENT_CHILD = FieldKey.of(2);
    static final FieldKey<ParentSpec, String> PARENT_SUFFIX = FieldKey.of(3);

    /**
     * Builds the 8-byte parent specification: a 2-character ASCII prefix, a 4-byte
     * {@code childFormat} field over {@link #childSpec()}, and a 2-digit numeric suffix.
     *
     * @return a new {@link PacqSpec}{@code <ParentSpec>}.
     */
    static PacqSpec<ParentSpec> parentSpec() {
        return PacqSpec.<ParentSpec>builder(PARENT_SPEC_MARKER)
                .withField(PARENT_PREFIX, Layers.asciiText(2))
                .withChildFormat(PARENT_CHILD, 4, childSpec())
                .withField(PARENT_SUFFIX, Layers.numericText(2))
                .build();
    }
}
