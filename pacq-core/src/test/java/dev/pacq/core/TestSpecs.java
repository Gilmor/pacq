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
package dev.pacq.core;

/**
 * Test-scope marker interfaces used to type the phantom {@code S} parameter of
 * {@link FieldKey} in compile-time safety and registry tests.
 *
 * <p>These interfaces MUST NOT be moved to {@code src/main/java} — they exist only to
 * demonstrate the phantom-typing mechanics.
 *
 * <p>Hierarchy:
 * <pre>
 *   TestBaseSpec
 *   └── TestMidSpec extends TestBaseSpec
 *       ├── TestVariantA extends TestMidSpec
 *       └── TestVariantB extends TestMidSpec  (sibling of A)
 *   TestUnrelatedSpec                         (completely unrelated root)
 * </pre>
 */
final class TestSpecs {

    private TestSpecs() {
        // utility holder — not instantiated
    }

    /** Root base specification marker. */
    interface TestBaseSpec {}

    /** Intermediate specification extending {@link TestBaseSpec}. */
    interface TestMidSpec extends TestBaseSpec {}

    /** Leaf variant A, extending {@link TestMidSpec}. */
    interface TestVariantA extends TestMidSpec {}

    /** Leaf variant B, extending {@link TestMidSpec} — sibling of {@link TestVariantA}. */
    interface TestVariantB extends TestMidSpec {}

    /** Completely unrelated root specification (no inheritance relation to the above). */
    interface TestUnrelatedSpec {}
}
