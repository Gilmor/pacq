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

import dev.pacq.core.TestSpecs.TestUnrelatedSpec;
import dev.pacq.core.TestSpecs.TestVariantA;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Unit tests for {@link FieldKey}.
 */
class FieldKeyTest {

    // -----------------------------------------------------------------------
    // Factory: of(FieldId)
    // -----------------------------------------------------------------------

    @Test
    void test_ofFieldId_withValidFieldId_returnsKeyWithCorrectId() {
        FieldId id = FieldId.numeric(2);

        FieldKey<TestVariantA, String> key = FieldKey.of(id);

        assertThat(key.id()).isEqualTo(id);
    }

    @Test
    void test_ofFieldId_withNullFieldId_throwsNullPointerException() {
        assertThatThrownBy(() -> FieldKey.of((FieldId) null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("id");
    }

    // -----------------------------------------------------------------------
    // Factory: of(int)
    // -----------------------------------------------------------------------

    @Test
    void test_ofInt_withValidNumber_returnsKeyWithNumericId() {
        FieldKey<TestVariantA, String> key = FieldKey.of(48);

        assertThat(key.id()).isEqualTo(FieldId.numeric(48));
    }

    @Test
    void test_ofInt_withZero_returnsKeyWithNumericIdZero() {
        FieldKey<TestVariantA, String> key = FieldKey.of(0);

        assertThat(key.id()).isEqualTo(FieldId.numeric(0));
    }

    @Test
    void test_ofInt_withNegativeNumber_throwsIllegalArgumentException() {
        assertThatThrownBy(() -> FieldKey.of(-1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("number");
    }

    // -----------------------------------------------------------------------
    // Factory: of(String)
    // -----------------------------------------------------------------------

    @Test
    void test_ofString_withValidTag_returnsKeyWithStringId() {
        FieldKey<TestVariantA, String> key = FieldKey.of("9F26");

        assertThat(key.id()).isEqualTo(FieldId.string("9F26"));
    }

    @Test
    void test_ofString_withNullTag_throwsNullPointerException() {
        assertThatThrownBy(() -> FieldKey.of((String) null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("tag");
    }

    @Test
    void test_ofString_withEmptyTag_throwsIllegalArgumentException() {
        assertThatThrownBy(() -> FieldKey.of(""))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("empty");
    }

    // -----------------------------------------------------------------------
    // equals / hashCode
    // -----------------------------------------------------------------------

    @Test
    void test_equals_whenSameId_returnsTrue() {
        FieldKey<TestVariantA, String> a = FieldKey.of(2);
        FieldKey<TestVariantA, String> b = FieldKey.of(2);

        assertThat(a).isEqualTo(b);
    }

    @Test
    void test_equals_whenSameIdButDifferentPhantomTypes_returnsTrue() {
        // Phantom parameters are erased — two keys with same id are equal regardless of S/T
        FieldKey<TestVariantA, String> a = FieldKey.of(2);
        FieldKey<TestUnrelatedSpec, Long> b = FieldKey.of(2);

        assertThat(a).isEqualTo(b);
    }

    @Test
    void test_equals_whenDifferentId_returnsFalse() {
        FieldKey<TestVariantA, String> a = FieldKey.of(2);
        FieldKey<TestVariantA, String> b = FieldKey.of(3);

        assertThat(a).isNotEqualTo(b);
    }

    @Test
    void test_equals_whenNull_returnsFalse() {
        FieldKey<TestVariantA, String> key = FieldKey.of(2);

        assertThat(key).isNotEqualTo(null);
    }

    @Test
    void test_equals_whenDifferentType_returnsFalse() {
        FieldKey<TestVariantA, String> key = FieldKey.of(2);

        assertThat(key).isNotEqualTo("not-a-field-key");
    }

    @Test
    void test_hashCode_whenEqualKeys_produceSameHashCode() {
        FieldKey<TestVariantA, String> a = FieldKey.of(2);
        FieldKey<TestUnrelatedSpec, Long> b = FieldKey.of(2);

        assertThat(a.hashCode()).isEqualTo(b.hashCode());
    }

    // -----------------------------------------------------------------------
    // toString
    // -----------------------------------------------------------------------

    @Test
    void test_toString_withNumericId_containsAsText() {
        FieldKey<TestVariantA, String> key = FieldKey.of(48);

        assertThat(key.toString()).contains("48");
    }

    @Test
    void test_toString_withStringId_containsTag() {
        FieldKey<TestVariantA, String> key = FieldKey.of("9F26");

        assertThat(key.toString()).contains("9F26");
    }

    @Test
    void test_toString_withNumericId_matchesExpectedFormat() {
        FieldKey<TestVariantA, String> key = FieldKey.of(2);

        assertThat(key.toString()).isEqualTo("FieldKey[id=2]");
    }
}
