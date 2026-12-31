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

import dev.pacq.core.layer.Layers;
import io.vavr.Lazy;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Unit tests for {@link Message#without} and {@link Message#withoutAll}. */
class MessageRemovalTest {

    interface Base {}

    interface Spec extends Base {}

    private static final Spec SPEC = new Spec() {};
    private static final FieldKey<Spec, String> A = FieldKey.of("9A");
    private static final FieldKey<Spec, String> B = FieldKey.of("5A");
    private static final FieldKey<Spec, String> ABSENT = FieldKey.of("57");
    private static final FieldKey<Spec, Message<Spec>> CHILD = FieldKey.of("70");

    /** A three times with B between the first and the second. */
    private static Message<Spec> repeated() {
        return MessageBuilder.forSpec(SPEC)
                .withField(A, "a1").withField(B, "b")
                .withField(A.occurrence(2), "a2").withField(A.occurrence(3), "a3").build();
    }

    @Test
    void test_without_onlyOccurrence_removesTheFieldAndKeepsTheOriginal() {
        Message<Spec> message = repeated();

        Message<Spec> without = message.without(B);

        assertThat(without.get(B).isEmpty()).isTrue();
        assertThat(without.fieldIds()).containsExactly(A.id(), A.occurrence(2).id(), A.occurrence(3).id());
        assertThat(without.getAll(A)).containsExactly("a1", "a2", "a3");
        assertThat(message.get(B).get()).isEqualTo("b");
        assertThat(message.fieldIds()).hasSize(4);
    }

    @Test
    void test_without_firstOfThree_movesTheOthersDownAndKeepsTheOrder() {
        Message<Spec> without = repeated().without(A);

        assertThat(without.get(A).get()).isEqualTo("a2");
        assertThat(without.get(A.occurrence(2)).get()).isEqualTo("a3");
        assertThat(without.get(A.occurrence(3)).isEmpty()).isTrue();
        assertThat(without.fieldIds()).containsExactly(B.id(), A.id(), A.occurrence(2).id());
    }

    @Test
    void test_without_middleOfThree_movesOnlyTheLastDown() {
        Message<Spec> without = repeated().without(A.occurrence(2));

        assertThat(without.getAll(A)).containsExactly("a1", "a3");
        assertThat(without.fieldIds()).containsExactly(A.id(), B.id(), A.occurrence(2).id());
    }

    @Test
    void test_without_lastOfThree_keepsTheOthers() {
        Message<Spec> without = repeated().without(A.occurrence(3));

        assertThat(without.getAll(A)).containsExactly("a1", "a2");
        assertThat(without.fieldIds()).containsExactly(A.id(), B.id(), A.occurrence(2).id());
    }

    @Test
    void test_without_untilNothingIsLeft_givesAnEmptyMessage() {
        Message<Spec> message = repeated().without(A).without(A).without(A).without(B);

        assertThat(message.fieldIds()).isEmpty();
        assertThat(message.without(A).fieldIds()).isEmpty();
    }

    @Test
    void test_without_occurrencesHeldInAnotherOrder_closesTheGapInTheNumbers() {
        Message<Spec> message = MessageBuilder.forSpec(SPEC)
                .withField(A.occurrence(3), "a3").withField(A.occurrence(2), "a2").withField(A, "a1").build();

        Message<Spec> without = message.without(A.occurrence(2));

        assertThat(without.fieldIds()).containsExactly(A.occurrence(2).id(), A.id());
        assertThat(without.get(A).get()).isEqualTo("a1");
        assertThat(without.get(A.occurrence(2)).get()).isEqualTo("a3");
    }

    @Test
    void test_withoutAll_anyOccurrenceInTheKey_removesEveryOccurrence() {
        for (int occurrence : new int[] {1, 2, 3, 9}) {
            Message<Spec> message = repeated();

            Message<Spec> without = message.withoutAll(A.occurrence(occurrence));

            assertThat(without.getAll(A)).isEmpty();
            assertThat(without.fieldIds()).containsExactly(B.id());
            assertThat(message.getAll(A)).hasSize(3);
        }
    }

    @Test
    void test_without_absentField_returnsTheMessageUnchanged() {
        Message<Spec> message = repeated();

        assertThat(message.without(ABSENT)).isSameAs(message);
        assertThat(message.without(A.occurrence(4))).isSameAs(message);
        assertThat(message.withoutAll(ABSENT)).isSameAs(message);
    }

    @Test
    void test_without_numberAndTextWithTheSameDigits_areTwoFields() {
        FieldKey<Spec, String> number = FieldKey.of(4);
        FieldKey<Spec, String> text = FieldKey.of("4");
        Message<Spec> message = MessageBuilder.forSpec(SPEC).withField(number, "n").withField(text, "t").build();

        assertThat(message.without(number).fieldIds()).containsExactly(text.id());
        assertThat(message.withoutAll(text).fieldIds()).containsExactly(number.id());
    }

    @Test
    void test_without_lazyValues_decodesNone() {
        Map<FieldId, Lazy<Object>> fields = new LinkedHashMap<>();
        for (FieldId id : new FieldId[] {A.id(), A.occurrence(2).id(), B.id()}) {
            fields.put(id, Lazy.of(() -> {
                throw new AssertionError("decoded " + id);
            }));
        }
        Message<Spec> message = new Message<>(fields);

        assertThat(message.without(A).fieldIds()).containsExactly(A.id(), B.id());
        assertThat(message.withoutAll(A).fieldIds()).containsExactly(B.id());
    }

    @Test
    void test_without_fieldOfANestedMessage_isRemovedByATransform() {
        Message<Spec> message = MessageBuilder.forSpec(SPEC).withField(CHILD, repeated()).build();

        Message<Spec> changed = message.withFieldTransform(CHILD, child -> child.without(A));
        Message<Spec> all = message.withFieldTransform(CHILD, child -> child.withoutAll(A));

        assertThat(changed.get(CHILD).get().getAll(A)).containsExactly("a2", "a3");
        assertThat(all.get(CHILD).get().fieldIds()).containsExactly(B.id());
        assertThat(message.get(CHILD).get().getAll(A)).hasSize(3);
    }

    @Test
    void test_without_keyOfASupertype_compiles() {
        FieldKey<Base, String> base = FieldKey.of("9A");

        assertThat(repeated().without(base).getAll(A)).containsExactly("a2", "a3");
        assertThat(repeated().withoutAll(base).getAll(A)).isEmpty();
    }

    @Test
    void test_without_removedDeclaredField_isAnErrorOfTheSpec() {
        PacqSpec<Spec> spec = PacqSpec.<Spec>builder(SPEC).withField(B, Layers.asciiText(1)).build();
        Message<Spec> message = MessageBuilder.forSpec(SPEC).withField(B, "b").withField(A, "a").build();

        assertThat(spec.serialize(message.without(A)).get()).containsExactly('b');
        assertThat(spec.serialize(message.without(A).without(B)).causeOption().get().message())
                .contains("5A").contains("no value");
    }

    @Test
    void test_without_nullKey_throwsNullPointerException() {
        assertThatThrownBy(() -> repeated().without(null)).isInstanceOf(NullPointerException.class)
                .hasMessageContaining("key");
        assertThatThrownBy(() -> repeated().withoutAll(null)).isInstanceOf(NullPointerException.class)
                .hasMessageContaining("key");
    }
}
