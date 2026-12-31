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

import dev.pacq.core.TestSpecs.TestVariantA;
import dev.pacq.core.TestSpecs.TestVariantB;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Unit tests for {@link FieldKeyRegistry}.
 */
class FieldKeyRegistryTest {

    // -----------------------------------------------------------------------
    // create() factory
    // -----------------------------------------------------------------------

    @Test
    void test_create_returnsNewRegistryInstance() {
        FieldKeyRegistry registry = FieldKeyRegistry.create();

        assertThat(registry).isNotNull();
    }

    // -----------------------------------------------------------------------
    // register + isRegistered
    // -----------------------------------------------------------------------

    @Test
    void test_register_withValidSpecAndKey_isRegisteredReturnsTrue() {
        FieldKeyRegistry registry = FieldKeyRegistry.create();
        TestVariantA spec = new TestVariantA() {};
        FieldKey<TestVariantA, String> key = FieldKey.of(2);

        registry.register(spec, key);

        assertThat(registry.isRegistered(spec, FieldId.numeric(2))).isTrue();
    }

    @Test
    void test_isRegistered_whenKeyNotRegistered_returnsFalse() {
        FieldKeyRegistry registry = FieldKeyRegistry.create();
        TestVariantA spec = new TestVariantA() {};

        assertThat(registry.isRegistered(spec, FieldId.numeric(2))).isFalse();
    }

    @Test
    void test_isRegistered_whenSpecNotRegisteredAtAll_returnsFalse() {
        FieldKeyRegistry registry = FieldKeyRegistry.create();
        TestVariantA specA = new TestVariantA() {};
        TestVariantA specB = new TestVariantA() {};
        FieldKey<TestVariantA, String> key = FieldKey.of(2);

        registry.register(specA, key);

        assertThat(registry.isRegistered(specB, FieldId.numeric(2))).isFalse();
    }

    // -----------------------------------------------------------------------
    // Per-spec isolation — same id under two specs is NOT a collision
    // -----------------------------------------------------------------------

    @Test
    void test_register_sameIdUnderDifferentSpecs_bothSucceedAndAreIndependent() {
        FieldKeyRegistry registry = FieldKeyRegistry.create();
        TestVariantA specA = new TestVariantA() {};
        TestVariantB specB = new TestVariantB() {};
        FieldId id = FieldId.numeric(5);
        FieldKey<TestVariantA, String> keyA = FieldKey.of(id);
        FieldKey<TestVariantB, String> keyB = FieldKey.of(id);

        registry.register(specA, keyA);
        registry.register(specB, keyB);

        assertThat(registry.isRegistered(specA, id)).isTrue();
        assertThat(registry.isRegistered(specB, id)).isTrue();
    }

    // -----------------------------------------------------------------------
    // Idempotent re-registration
    // -----------------------------------------------------------------------

    @Test
    void test_register_sameKeyRegisteredTwice_isIdempotentNoError() {
        FieldKeyRegistry registry = FieldKeyRegistry.create();
        TestVariantA spec = new TestVariantA() {};
        FieldKey<TestVariantA, String> key = FieldKey.of(2);

        registry.register(spec, key);
        registry.register(spec, key);

        assertThat(registry.isRegistered(spec, FieldId.numeric(2))).isTrue();
    }

    @Test
    void test_register_differentInstanceEqualId_throwsCollision() {
        // Two distinct FieldKey instances wrapping the same FieldId are equals-equivalent
        // (id-based equals), but registering both under the same spec is a collision —
        // the registry uses identity (==) to distinguish "same constant re-registered"
        // (idempotent) from "distinct key, same id" (spec-definition error).
        FieldKeyRegistry registry = FieldKeyRegistry.create();
        TestVariantA spec = new TestVariantA() {};
        FieldKey<TestVariantA, String> key1 = FieldKey.of(2);
        FieldKey<TestVariantA, String> key2 = FieldKey.of(2);

        registry.register(spec, key1);

        assertThatThrownBy(() -> registry.register(spec, key2))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(FieldId.numeric(2).asText());
    }

    // -----------------------------------------------------------------------
    // Multiple distinct ids in the same spec
    // -----------------------------------------------------------------------

    @Test
    void test_register_multipleDistinctIds_allRegistered() {
        FieldKeyRegistry registry = FieldKeyRegistry.create();
        TestVariantA spec = new TestVariantA() {};
        FieldKey<TestVariantA, String> key2 = FieldKey.of(2);
        FieldKey<TestVariantA, String> key4 = FieldKey.of(4);
        FieldKey<TestVariantA, String> keyPan = FieldKey.of("PAN");

        registry.register(spec, key2);
        registry.register(spec, key4);
        registry.register(spec, keyPan);

        assertThat(registry.isRegistered(spec, FieldId.numeric(2))).isTrue();
        assertThat(registry.isRegistered(spec, FieldId.numeric(4))).isTrue();
        assertThat(registry.isRegistered(spec, FieldId.string("PAN"))).isTrue();
        assertThat(registry.isRegistered(spec, FieldId.numeric(99))).isFalse();
    }

    // -----------------------------------------------------------------------
    // Idempotent same-instance re-registration
    // -----------------------------------------------------------------------

    @Test
    void test_register_sameInstance_registeredTwice_isIdempotent() {
        FieldKeyRegistry registry = FieldKeyRegistry.create();
        TestVariantA spec = new TestVariantA() {};
        FieldId id = FieldId.numeric(42);
        FieldKey<TestVariantA, String> key = FieldKey.of(id);

        registry.register(spec, key);
        registry.register(spec, key);

        assertThat(registry.isRegistered(spec, id)).isTrue();
    }

    // -----------------------------------------------------------------------
    // Collision detection — different instance, same FieldId → throws
    // -----------------------------------------------------------------------

    @Test
    void test_register_differentInstanceSameId_throwsIllegalStateException() {
        FieldKeyRegistry registry = FieldKeyRegistry.create();
        TestVariantA spec = new TestVariantA() {};
        FieldId sharedId = FieldId.numeric(42);
        FieldKey<TestVariantA, String> first = FieldKey.of(sharedId);
        FieldKey<TestVariantA, Long> second = FieldKey.of(sharedId);

        registry.register(spec, first);

        assertThatThrownBy(() -> registry.register(spec, second))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(sharedId.asText())
                .hasMessageContaining(spec.toString());
    }

    // -----------------------------------------------------------------------
    // Null argument guards
    // -----------------------------------------------------------------------

    @Test
    void test_register_withNullSpec_throwsNullPointerException() {
        FieldKeyRegistry registry = FieldKeyRegistry.create();
        FieldKey<Object, String> key = FieldKey.of(2);

        assertThatThrownBy(() -> registry.register(null, key))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("spec");
    }

    @Test
    void test_register_withNullKey_throwsNullPointerException() {
        FieldKeyRegistry registry = FieldKeyRegistry.create();
        TestVariantA spec = new TestVariantA() {};

        assertThatThrownBy(() -> registry.register(spec, null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("key");
    }

    @Test
    void test_isRegistered_withNullSpec_throwsNullPointerException() {
        FieldKeyRegistry registry = FieldKeyRegistry.create();

        assertThatThrownBy(() -> registry.isRegistered(null, FieldId.numeric(1)))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("spec");
    }

    @Test
    void test_isRegistered_withNullId_throwsNullPointerException() {
        FieldKeyRegistry registry = FieldKeyRegistry.create();
        TestVariantA spec = new TestVariantA() {};

        assertThatThrownBy(() -> registry.isRegistered(spec, null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("id");
    }

    // -----------------------------------------------------------------------
    // Spec-key contract: equals-based scoping
    // Two spec instances that are equals-equivalent share a single scope.
    // -----------------------------------------------------------------------

    @Test
    void test_register_twoEqualSpecInstances_shareTheSameScope() {
        // EquatableSpec overrides equals/hashCode so that all instances are mutually equal.
        // This pinning test documents that the registry scopes by equals/hashCode, not by
        // reference identity — and that spec objects must therefore have stable semantics.
        class EquatableSpec {
            @Override
            public boolean equals(Object o) {
                return o instanceof EquatableSpec;
            }

            @Override
            public int hashCode() {
                return 1;
            }
        }

        FieldKeyRegistry registry = FieldKeyRegistry.create();
        EquatableSpec specInstance1 = new EquatableSpec();
        EquatableSpec specInstance2 = new EquatableSpec();
        FieldId id = FieldId.numeric(7);
        FieldKey<EquatableSpec, String> key = FieldKey.of(id);

        registry.register(specInstance1, key);

        assertThat(registry.isRegistered(specInstance2, id)).isTrue();
    }
}
