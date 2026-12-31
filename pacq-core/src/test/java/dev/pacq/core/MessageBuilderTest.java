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

import dev.pacq.core.TestSpecs.TestBaseSpec;
import dev.pacq.core.TestSpecs.TestVariantA;
import dev.pacq.core.TestSpecs.TestVariantB;
import org.assertj.vavr.api.VavrAssertions;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Unit tests for {@link MessageBuilder}.
 *
 * <p>Covers: factory, withField/build happy-path, overwriting a field,
 * double-build throw, post-build withField throw, null-argument guards, and one id under two
 * specs.
 */
class MessageBuilderTest {

    // -----------------------------------------------------------------------
    // forSpec + withField + build → Message with typed get
    // -----------------------------------------------------------------------

    @Test
    void test_forSpecWithFieldBuild_withPresentKey_getReturnsSome() {
        TestVariantA spec = new TestVariantA() {};
        FieldKey<TestVariantA, String> key = FieldKey.of(2);

        Message<TestVariantA> message = MessageBuilder.forSpec(spec)
                .withField(key, "hello")
                .build();

        VavrAssertions.assertThat(message.get(key)).contains("hello");
    }

    @Test
    void test_forSpecWithFieldBuild_withAbsentKey_getReturnsNone() {
        TestVariantA spec = new TestVariantA() {};
        FieldKey<TestVariantA, String> key2 = FieldKey.of(2);
        FieldKey<TestVariantA, String> key99 = FieldKey.of(99);

        Message<TestVariantA> message = MessageBuilder.forSpec(spec)
                .withField(key2, "world")
                .build();

        VavrAssertions.assertThat(message.get(key99)).isEmpty();
    }

    @Test
    void test_forSpecWithFieldBuild_withMultipleFields_allRetrievable() {
        TestVariantA spec = new TestVariantA() {};
        FieldKey<TestVariantA, String> keyPan = FieldKey.of("PAN");
        FieldKey<TestVariantA, Integer> keyAmount = FieldKey.of(4);

        Message<TestVariantA> message = MessageBuilder.forSpec(spec)
                .withField(keyPan, "1234567890")
                .withField(keyAmount, 9999)
                .build();

        VavrAssertions.assertThat(message.get(keyPan)).contains("1234567890");
        VavrAssertions.assertThat(message.get(keyAmount)).contains(9999);
    }

    // -----------------------------------------------------------------------
    // Another key instance with the same FieldId — last wins
    // -----------------------------------------------------------------------

    @Test
    void test_withField_distinctKeysSameId_lastValueWinsInTheFirstPlace() {
        FieldKey<TestVariantA, String> key1 = FieldKey.of(2);
        FieldKey<TestVariantA, String> between = FieldKey.of(3);
        FieldKey<TestVariantA, String> key2 = FieldKey.of(2);
        FieldKey<TestBaseSpec, Integer> ofAnotherType = FieldKey.of(2);

        Message<TestVariantA> message = MessageBuilder.<TestVariantA>forSpec(new TestVariantA() {})
                .withField(key1, "first").withField(between, "x").withField(key2, "second").build();
        Message<TestVariantA> retyped = MessageBuilder.<TestVariantA>forSpec(new TestVariantA() {})
                .withField(key1, "first").withField(ofAnotherType, 7).build();

        VavrAssertions.assertThat(message.get(key1)).contains("second");
        assertThat(message.getAll(key2)).containsExactly("second");
        assertThat(message.fieldIds()).containsExactly(key1.id(), between.id());
        VavrAssertions.assertThat(retyped.get(ofAnotherType)).contains(7);
    }

    @Test
    void test_withField_distinctKeysOfOneLaterOccurrence_overwriteThatOccurrenceOnly() {
        FieldKey<TestVariantA, String> key = FieldKey.of(2);

        Message<TestVariantA> message = MessageBuilder.<TestVariantA>forSpec(new TestVariantA() {})
                .withField(key, "a").withField(key.occurrence(2), "b").withField(key.occurrence(2), "c").build();

        assertThat(message.getAll(key)).containsExactly("a", "c");
    }

    // -----------------------------------------------------------------------
    // Same key instance twice, different value — last wins
    // -----------------------------------------------------------------------

    @Test
    void test_withField_sameKeyInstanceTwice_doesNotThrowAndLastValueWins() {
        TestVariantA spec = new TestVariantA() {};
        FieldKey<TestVariantA, String> key = FieldKey.of(2);

        Message<TestVariantA> message = MessageBuilder.forSpec(spec)
                .withField(key, "first")
                .withField(key, "last")
                .build();

        VavrAssertions.assertThat(message.get(key)).contains("last");
    }

    // -----------------------------------------------------------------------
    // Double build
    // -----------------------------------------------------------------------

    @Test
    void test_build_calledTwice_secondCallThrowsIllegalStateException() {
        TestVariantA spec = new TestVariantA() {};
        MessageBuilder<TestVariantA> builder = MessageBuilder.forSpec(spec);
        builder.build();

        assertThatThrownBy(builder::build)
                .isInstanceOf(IllegalStateException.class);
    }

    // -----------------------------------------------------------------------
    // withField after build
    // -----------------------------------------------------------------------

    @Test
    void test_withField_afterBuild_throwsIllegalStateException() {
        TestVariantA spec = new TestVariantA() {};
        FieldKey<TestVariantA, String> key = FieldKey.of(3);
        MessageBuilder<TestVariantA> builder = MessageBuilder.forSpec(spec);
        builder.build();

        assertThatThrownBy(() -> builder.withField(key, "late"))
                .isInstanceOf(IllegalStateException.class);
    }

    // -----------------------------------------------------------------------
    // Null-argument guards
    // -----------------------------------------------------------------------

    @Test
    void test_forSpec_withNullSpec_throwsNullPointerException() {
        assertThatThrownBy(() -> MessageBuilder.forSpec(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("spec");
    }

    @Test
    void test_withField_withNullKey_throwsNullPointerException() {
        TestVariantA spec = new TestVariantA() {};

        assertThatThrownBy(() -> MessageBuilder.forSpec(spec).withField(null, "value"))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("key");
    }

    @Test
    void test_withField_withNullValue_throwsNullPointerException() {
        TestVariantA spec = new TestVariantA() {};
        FieldKey<TestVariantA, String> key = FieldKey.of(1);

        assertThatThrownBy(() -> MessageBuilder.forSpec(spec).withField(key, null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("value");
    }

    // -----------------------------------------------------------------------
    // Same FieldId under two different specs is fine
    // -----------------------------------------------------------------------

    @Test
    void test_sameFieldId_underTwoDifferentSpecs_bothBuildCleanly() {
        TestVariantA specA = new TestVariantA() {};
        TestVariantB specB = new TestVariantB() {};
        FieldKey<TestVariantA, String> keyA = FieldKey.of(5);
        FieldKey<TestVariantB, String> keyB = FieldKey.of(5);

        Message<TestVariantA> msgA = MessageBuilder.forSpec(specA).withField(keyA, "valA").build();
        Message<TestVariantB> msgB = MessageBuilder.forSpec(specB).withField(keyB, "valB").build();

        VavrAssertions.assertThat(msgA.get(keyA)).contains("valA");
        VavrAssertions.assertThat(msgB.get(keyB)).contains("valB");
    }

    // -----------------------------------------------------------------------
    // Spec-hierarchy: a base-spec key is accepted on a variant-spec builder (? super S)
    // -----------------------------------------------------------------------

    @Test
    void test_withField_withBaseSpecKey_onVariantSpecBuilder_compiles() {
        TestVariantA spec = new TestVariantA() {};
        // FieldKey<TestBaseSpec, String> is assignable as FieldKey<? super TestVariantA, String>
        FieldKey<TestBaseSpec, String> baseKey = FieldKey.of("BASE");

        Message<TestVariantA> message = MessageBuilder.forSpec(spec)
                .withField(baseKey, "inherited")
                .build();

        VavrAssertions.assertThat(message.get(baseKey)).contains("inherited");
    }

    // -----------------------------------------------------------------------
    // forSpec factory — returns a non-null builder instance
    // -----------------------------------------------------------------------

    @Test
    void test_forSpec_returnsNonNullBuilder() {
        TestVariantA spec = new TestVariantA() {};

        assertThat(MessageBuilder.forSpec(spec)).isNotNull();
    }
}
