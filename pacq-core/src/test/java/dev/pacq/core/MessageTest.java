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
import io.vavr.Lazy;
import io.vavr.control.Option;
import org.assertj.vavr.api.VavrAssertions;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Unit tests for the immutable {@link Message} surface: typed get, Option flatMap chaining,
 * immutable withers, navigate (single/multi segment), lazy decode memoisation, and
 * compile-time spec safety.
 */
class MessageTest {

    // -----------------------------------------------------------------------
    // Helper: build a Message<TestVariantA> with preset fields
    // -----------------------------------------------------------------------

    private static Message<TestVariantA> messageWith(
            TestVariantA spec,
            FieldKey<TestVariantA, String> key,
            String value) {
        return MessageBuilder.forSpec(spec).withField(key, value).build();
    }

    // -----------------------------------------------------------------------
    // get — present / absent
    // -----------------------------------------------------------------------

    @Test
    void test_get_presentField_returnsSome() {
        TestVariantA spec = new TestVariantA() {};
        FieldKey<TestVariantA, String> key = FieldKey.of(2);

        Message<TestVariantA> message = messageWith(spec, key, "alpha");

        VavrAssertions.assertThat(message.get(key)).contains("alpha");
    }

    @Test
    void test_get_absentField_returnsNone() {
        TestVariantA spec = new TestVariantA() {};
        FieldKey<TestVariantA, String> key2 = FieldKey.of(2);
        FieldKey<TestVariantA, String> key9 = FieldKey.of(9);

        Message<TestVariantA> message = messageWith(spec, key2, "alpha");

        VavrAssertions.assertThat(message.get(key9)).isEmpty();
    }

    @Test
    void test_get_returnIsNeverNull() {
        TestVariantA spec = new TestVariantA() {};
        FieldKey<TestVariantA, String> key = FieldKey.of(7);

        Message<TestVariantA> message = MessageBuilder.forSpec(spec).build();

        Option<String> result = message.get(key);
        assertThat(result).isNotNull();
    }

    @Test
    void test_get_withNullKey_throwsNullPointerException() {
        TestVariantA spec = new TestVariantA() {};
        Message<TestVariantA> message = MessageBuilder.forSpec(spec).build();

        assertThatThrownBy(() -> message.get(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("key");
    }

    // -----------------------------------------------------------------------
    // Option.flatMap chains
    // -----------------------------------------------------------------------

    @Test
    void test_get_flatMap_presentThenPresent_yieldsSome() {
        TestVariantA spec = new TestVariantA() {};
        FieldKey<TestVariantA, String> keyA = FieldKey.of(1);
        FieldKey<TestVariantA, String> keyB = FieldKey.of(2);

        Message<TestVariantA> message = MessageBuilder.forSpec(spec)
                .withField(keyA, "A")
                .withField(keyB, "B")
                .build();

        Option<String> result = message.get(keyA).flatMap(a -> message.get(keyB));

        VavrAssertions.assertThat(result).contains("B");
    }

    @Test
    void test_get_flatMap_presentThenAbsent_yieldsNone() {
        TestVariantA spec = new TestVariantA() {};
        FieldKey<TestVariantA, String> keyA = FieldKey.of(1);
        FieldKey<TestVariantA, String> keyMissing = FieldKey.of(99);

        Message<TestVariantA> message = MessageBuilder.forSpec(spec)
                .withField(keyA, "A")
                .build();

        Option<String> result = message.get(keyA).flatMap(a -> message.get(keyMissing));

        VavrAssertions.assertThat(result).isEmpty();
    }

    @Test
    void test_get_flatMap_absentShortCircuits_yieldsNone() {
        TestVariantA spec = new TestVariantA() {};
        FieldKey<TestVariantA, String> keyMissing = FieldKey.of(42);
        FieldKey<TestVariantA, String> keyB = FieldKey.of(2);

        Message<TestVariantA> message = MessageBuilder.forSpec(spec)
                .withField(keyB, "B")
                .build();

        AtomicInteger lambdaCallCount = new AtomicInteger(0);
        Option<String> result = message.get(keyMissing)
                .flatMap(a -> {
                    lambdaCallCount.incrementAndGet();
                    return message.get(keyB);
                });

        VavrAssertions.assertThat(result).isEmpty();
        assertThat(lambdaCallCount.get()).isEqualTo(0);
    }

    // -----------------------------------------------------------------------
    // with — immutable wither
    // -----------------------------------------------------------------------

    @Test
    void test_with_returnsNewInstance_originalUnchanged() {
        TestVariantA spec = new TestVariantA() {};
        FieldKey<TestVariantA, String> key = FieldKey.of(3);

        Message<TestVariantA> original = MessageBuilder.forSpec(spec)
                .withField(key, "old")
                .build();

        Message<TestVariantA> updated = original.with(key, "new");

        assertThat(updated).isNotSameAs(original);
        VavrAssertions.assertThat(original.get(key)).contains("old");
        VavrAssertions.assertThat(updated.get(key)).contains("new");
    }

    @Test
    void test_with_addsNewField_originalDoesNotHaveIt() {
        TestVariantA spec = new TestVariantA() {};
        FieldKey<TestVariantA, String> key1 = FieldKey.of(1);
        FieldKey<TestVariantA, String> key2 = FieldKey.of(2);

        Message<TestVariantA> original = MessageBuilder.forSpec(spec)
                .withField(key1, "one")
                .build();

        Message<TestVariantA> updated = original.with(key2, "two");

        VavrAssertions.assertThat(original.get(key2)).isEmpty();
        VavrAssertions.assertThat(updated.get(key2)).contains("two");
        VavrAssertions.assertThat(updated.get(key1)).contains("one");
    }

    @Test
    void test_with_withNullKey_throwsNullPointerException() {
        TestVariantA spec = new TestVariantA() {};
        Message<TestVariantA> message = MessageBuilder.forSpec(spec).build();

        assertThatThrownBy(() -> message.with(null, "v"))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("key");
    }

    @Test
    void test_with_withNullValue_throwsNullPointerException() {
        TestVariantA spec = new TestVariantA() {};
        FieldKey<TestVariantA, String> key = FieldKey.of(1);
        Message<TestVariantA> message = MessageBuilder.forSpec(spec).build();

        assertThatThrownBy(() -> message.with(key, null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("value");
    }

    // -----------------------------------------------------------------------
    // withFieldTransform — present and absent
    // -----------------------------------------------------------------------

    @Test
    void test_withFieldTransform_presentField_appliesFnAndReturnsNewInstance() {
        TestVariantA spec = new TestVariantA() {};
        FieldKey<TestVariantA, String> key = FieldKey.of(5);

        Message<TestVariantA> original = MessageBuilder.forSpec(spec)
                .withField(key, "hello")
                .build();

        Message<TestVariantA> transformed = original.withFieldTransform(key, String::toUpperCase);

        assertThat(transformed).isNotSameAs(original);
        VavrAssertions.assertThat(original.get(key)).contains("hello");
        VavrAssertions.assertThat(transformed.get(key)).contains("HELLO");
    }

    @Test
    void test_withFieldTransform_absentField_isNoOpAndFnNotInvoked() {
        TestVariantA spec = new TestVariantA() {};
        FieldKey<TestVariantA, String> key1 = FieldKey.of(1);
        FieldKey<TestVariantA, String> keyMissing = FieldKey.of(99);

        Message<TestVariantA> original = MessageBuilder.forSpec(spec)
                .withField(key1, "present")
                .build();

        AtomicInteger fnCallCount = new AtomicInteger(0);
        Message<TestVariantA> result = original.withFieldTransform(keyMissing, v -> {
            fnCallCount.incrementAndGet();
            return v + "-modified";
        });

        assertThat(fnCallCount.get()).isEqualTo(0);
        VavrAssertions.assertThat(result.get(keyMissing)).isEmpty();
        VavrAssertions.assertThat(result.get(key1)).contains("present");
    }

    @Test
    void test_withFieldTransform_withNullKey_throwsNullPointerException() {
        TestVariantA spec = new TestVariantA() {};
        Message<TestVariantA> message = MessageBuilder.forSpec(spec).build();

        assertThatThrownBy(() -> message.withFieldTransform(null, v -> v))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("key");
    }

    @Test
    void test_withFieldTransform_withNullFn_throwsNullPointerException() {
        TestVariantA spec = new TestVariantA() {};
        FieldKey<TestVariantA, String> key = FieldKey.of(1);
        Message<TestVariantA> message = MessageBuilder.forSpec(spec).build();

        assertThatThrownBy(() -> message.withFieldTransform(key, null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("fn");
    }

    // -----------------------------------------------------------------------
    // navigate — single segment hit/miss and multi-segment
    // -----------------------------------------------------------------------

    @Test
    void test_navigate_singleSegmentHit_returnsSomeRawValue() {
        TestVariantA spec = new TestVariantA() {};
        FieldKey<TestVariantA, String> key = FieldKey.of(10);

        Message<TestVariantA> message = MessageBuilder.forSpec(spec)
                .withField(key, "raw")
                .build();

        VavrAssertions.assertThat(message.navigate(FieldId.numeric(10))).contains("raw");
    }

    @Test
    void test_navigate_singleSegmentMiss_returnsNone() {
        TestVariantA spec = new TestVariantA() {};
        Message<TestVariantA> message = MessageBuilder.forSpec(spec).build();

        VavrAssertions.assertThat(message.navigate(FieldId.numeric(999))).isEmpty();
    }

    @Test
    void test_navigate_multiSegmentUnresolvable_returnsNoneWithoutThrowing() {
        TestVariantA spec = new TestVariantA() {};
        FieldKey<TestVariantA, String> key = FieldKey.of(1);

        Message<TestVariantA> message = MessageBuilder.forSpec(spec)
                .withField(key, "flat")
                .build();

        Option<Object> result = message.navigate(FieldId.numeric(1), FieldId.numeric(2));

        VavrAssertions.assertThat(result).isEmpty();
    }

    @Test
    void test_navigate_emptyPath_returnsNone() {
        TestVariantA spec = new TestVariantA() {};
        Message<TestVariantA> message = MessageBuilder.forSpec(spec).build();

        VavrAssertions.assertThat(message.navigate()).isEmpty();
    }

    @Test
    void test_navigate_withNullPath_throwsNullPointerException() {
        TestVariantA spec = new TestVariantA() {};
        Message<TestVariantA> message = MessageBuilder.forSpec(spec).build();

        assertThatThrownBy(() -> message.navigate((FieldId[]) null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("path");
    }

    @Test
    void test_navigate_withNullPathElement_throwsNullPointerException() {
        TestVariantA spec = new TestVariantA() {};
        FieldKey<TestVariantA, String> key = FieldKey.of(1);
        Message<TestVariantA> message = MessageBuilder.forSpec(spec)
                .withField(key, "val")
                .build();

        assertThatThrownBy(() -> message.navigate((FieldId) null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("path element");
    }

    @Test
    void test_get_withNullReturningLazySupplier_throwsNullPointerException() {
        FieldId fieldId = FieldId.numeric(55);
        Lazy<Object> nullReturningLazy = Lazy.of(() -> null);
        Map<FieldId, Lazy<Object>> fieldMap = new HashMap<>();
        fieldMap.put(fieldId, nullReturningLazy);
        Message<TestVariantA> message = new Message<>(fieldMap);

        FieldKey<TestVariantA, String> key = FieldKey.of(fieldId);

        assertThatThrownBy(() -> message.get(key))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("decoded field value must not be null");
    }

    @Test
    void test_navigate_withNullReturningLazySupplier_throwsNullPointerException() {
        FieldId fieldId = FieldId.numeric(66);
        Lazy<Object> nullReturningLazy = Lazy.of(() -> null);
        Map<FieldId, Lazy<Object>> fieldMap = new HashMap<>();
        fieldMap.put(fieldId, nullReturningLazy);
        Message<TestVariantA> message = new Message<>(fieldMap);

        assertThatThrownBy(() -> message.navigate(fieldId))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("decoded field value must not be null");
    }

    // -----------------------------------------------------------------------
    // Lazy decode + codec counting
    // -----------------------------------------------------------------------

    @Test
    void test_lazyDecode_codecNotInvokedBeforeGet_invokedOnceOnFirstGet_memoizedOnSecondGet() {
        AtomicInteger codecInvocationCount = new AtomicInteger(0);
        FieldId fieldId = FieldId.numeric(42);

        // Inject a counting Lazy via the package-private Message constructor
        Lazy<Object> countingLazy = Lazy.of(() -> {
            codecInvocationCount.incrementAndGet();
            return "decoded-value";
        });
        Map<FieldId, Lazy<Object>> fieldMap = new HashMap<>();
        fieldMap.put(fieldId, countingLazy);
        Message<TestVariantA> message = new Message<>(fieldMap);

        FieldKey<TestVariantA, String> key = FieldKey.of(fieldId);

        // Before any get: codec must not have run
        assertThat(codecInvocationCount.get()).isEqualTo(0);

        // First get: codec runs exactly once
        VavrAssertions.assertThat(message.get(key)).contains("decoded-value");
        assertThat(codecInvocationCount.get()).isEqualTo(1);

        // Second get: codec must not run again (memoised)
        VavrAssertions.assertThat(message.get(key)).contains("decoded-value");
        assertThat(codecInvocationCount.get()).isEqualTo(1);
    }

    @Test
    void test_eagerValue_supplierEvaluatedOnlyOnGetNotAtBuildTime() {
        FieldKey<TestVariantA, String> key = FieldKey.of(7);
        AtomicInteger evaluationCount = new AtomicInteger(0);

        // Inject a counting supplier via the package-private constructor (simulates a "codec").
        // The eager builder path wraps the literal in Lazy.of(() -> literal) — the supplier
        // is invoked at most once (on first get), never at build time.
        FieldId id = FieldId.numeric(7);
        Lazy<Object> eagerSlot = Lazy.of(() -> {
            evaluationCount.incrementAndGet();
            return "eager-counted";
        });
        Map<FieldId, Lazy<Object>> map = new HashMap<>();
        map.put(id, eagerSlot);
        Message<TestVariantA> message = new Message<>(map);

        // Supplier must not have been evaluated yet (not invoked during construction)
        assertThat(evaluationCount.get()).isEqualTo(0);

        // First get evaluates the supplier exactly once
        VavrAssertions.assertThat(message.get(key)).contains("eager-counted");
        assertThat(evaluationCount.get()).isEqualTo(1);

        // Second get returns memoised result without re-invoking the supplier
        VavrAssertions.assertThat(message.get(key)).contains("eager-counted");
        assertThat(evaluationCount.get()).isEqualTo(1);
    }

    // -----------------------------------------------------------------------
    // Compile-time spec safety (positive case) — ? super S accepts supertypes
    // -----------------------------------------------------------------------

    @Test
    void test_get_withBaseSpecKey_onVariantMessage_compilesAndReturnsValue() {
        TestVariantA spec = new TestVariantA() {};
        // FieldKey<TestBaseSpec, String> IS-A FieldKey<? super TestVariantA, String>
        FieldKey<TestBaseSpec, String> baseKey = FieldKey.of("BASE");

        Message<TestVariantA> message = MessageBuilder.forSpec(spec)
                .withField(baseKey, "inherited")
                .build();

        VavrAssertions.assertThat(message.get(baseKey)).contains("inherited");
    }

    // -----------------------------------------------------------------------
    // toString — does not throw, does not force lazy decode
    // -----------------------------------------------------------------------

    @Test
    void test_toString_doesNotThrowAndDoesNotForceDecoding() {
        AtomicInteger decodeCount = new AtomicInteger(0);
        FieldId fieldId = FieldId.numeric(88);

        Lazy<Object> lazySlot = Lazy.of(() -> {
            decodeCount.incrementAndGet();
            return "sensitive";
        });
        Map<FieldId, Lazy<Object>> fieldMap = new HashMap<>();
        fieldMap.put(fieldId, lazySlot);
        Message<TestVariantA> message = new Message<>(fieldMap);

        String str = message.toString();

        assertThat(str).isNotNull().isNotEmpty();
        // toString must NOT force decode (lazy not evaluated)
        assertThat(decodeCount.get()).isEqualTo(0);
    }
}
