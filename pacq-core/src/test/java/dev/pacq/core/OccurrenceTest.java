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

import io.vavr.collection.List;
import io.vavr.control.Option;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Unit tests for the occurrence of a {@link FieldId} and the access to repeated message fields. */
class OccurrenceTest {

    interface Spec {}

    private static final FieldKey<Spec, String> A = FieldKey.of("9A");
    private static final FieldKey<Spec, String> B = FieldKey.of("5A");

    private static MessageBuilder<Spec> message() {
        return MessageBuilder.forSpec(new Spec() {});
    }

    @Test
    void test_fieldId_occurrence_isPartOfEqualsButNotOfTheText() {
        for (FieldId id : List.of(FieldId.numeric(55), FieldId.string("9A"))) {
            FieldId second = id.withOccurrence(2);

            assertThat(id.occurrence()).isEqualTo(1);
            assertThat(second.occurrence()).isEqualTo(2);
            assertThat(second).isNotEqualTo(id).isEqualTo(id.withOccurrence(2));
            assertThat(second.withOccurrence(1)).isEqualTo(id);
            assertThat(second.asText()).isEqualTo(id.asText());
            assertThatThrownBy(() -> id.withOccurrence(0)).isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void test_fieldKey_occurrence_hasTheIdOfThatOccurrence() {
        assertThat(A.occurrence(3).id()).isEqualTo(FieldId.string("9A").withOccurrence(3));
        assertThat(A.occurrence(1)).isEqualTo(A);
        assertThat(A.occurrence(3).occurrence(1)).isEqualTo(A);
        assertThat(A.occurrence(3).toString()).contains("occurrence=3");
        assertThat(A.toString()).doesNotContain("occurrence");
        assertThatThrownBy(() -> A.occurrence(0)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void test_message_repeatedField_getIsTheFirstAndGetAllIsAllInOrder() {
        Message<Spec> message = message()
                .withField(A, "a1").withField(B, "b").withField(A.occurrence(2), "a2").build();

        assertThat(message.get(A)).isEqualTo(Option.some("a1"));
        assertThat(message.get(A.occurrence(2))).isEqualTo(Option.some("a2"));
        assertThat(message.getAll(A)).containsExactly("a1", "a2");
        assertThat(message.getAll(B)).containsExactly("b");
        assertThat(message.getAll(FieldKey.<Spec, String>of("57"))).isEmpty();
        assertThatThrownBy(() -> message.getAll(null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    void test_message_fieldIds_keepTheOrderOfTheCallsThroughWith() {
        Message<Spec> message = message().withField(A, "a").withField(B, "b").build();

        Message<Spec> changed = message.with(A, "x").with(A.occurrence(2), "y").with(B, "z");

        assertThat(message.fieldIds()).containsExactly(A.id(), B.id());
        assertThat(changed.fieldIds()).containsExactly(A.id(), B.id(), A.occurrence(2).id());
        assertThat(changed.getAll(A)).containsExactly("x", "y");
        assertThat(message().build().fieldIds()).isEmpty();
    }
}
