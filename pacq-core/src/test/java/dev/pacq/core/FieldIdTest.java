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

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Unit tests for {@link FieldId}, {@link NumericFieldId}, and {@link StringFieldId}.
 */
class FieldIdTest {

    // -----------------------------------------------------------------------
    // Factory: FieldId.numeric(int)
    // -----------------------------------------------------------------------

    @Test
    void test_numeric_withPositiveNumber_returnsNumericFieldId() {
        NumericFieldId id = FieldId.numeric(2);

        assertThat(id).isInstanceOf(NumericFieldId.class);
        assertThat(id.number()).isEqualTo(2);
    }

    @Test
    void test_numeric_withZero_returnsNumericFieldIdWithNumberZero() {
        NumericFieldId id = FieldId.numeric(0);

        assertThat(id.number()).isEqualTo(0);
    }

    @Test
    void test_numeric_withNegativeNumber_throwsIllegalArgumentException() {
        assertThatThrownBy(() -> FieldId.numeric(-1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("number");
    }

    // -----------------------------------------------------------------------
    // Factory: FieldId.string(String)
    // -----------------------------------------------------------------------

    @Test
    void test_string_withTag_returnsStringFieldId() {
        StringFieldId id = FieldId.string("9F26");

        assertThat(id).isInstanceOf(StringFieldId.class);
        assertThat(id.tag()).isEqualTo("9F26");
    }

    @Test
    void test_string_withNull_throwsNullPointerException() {
        assertThatThrownBy(() -> FieldId.string(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("tag");
    }

    @Test
    void test_string_withEmptyTag_throwsIllegalArgumentException() {
        assertThatThrownBy(() -> FieldId.string(""))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("empty");
    }

    // -----------------------------------------------------------------------
    // asText()
    // -----------------------------------------------------------------------

    @Test
    void test_asText_forNumericFieldId_returnsDecimalString() {
        FieldId id = FieldId.numeric(48);

        assertThat(id.asText()).isEqualTo("48");
    }

    @Test
    void test_asText_forStringFieldId_returnsTagAsIs() {
        FieldId id = FieldId.string("05");

        assertThat(id.asText()).isEqualTo("05");
    }

    // -----------------------------------------------------------------------
    // Exhaustiveness proof — visitor-based dispatch over FieldId
    // -----------------------------------------------------------------------

    @Test
    void test_accept_overFieldId_numericVariant_dispatchesToVisitNumeric() {
        FieldId id = FieldId.numeric(2);

        String result = id.accept(new FieldIdVisitor<String>() {
            @Override
            public String visitNumeric(NumericFieldId n) {
                return "numeric:" + n.number();
            }

            @Override
            public String visitString(StringFieldId s) {
                return "string:" + s.tag();
            }
        });

        assertThat(result).isEqualTo("numeric:2");
    }

    @Test
    void test_accept_overFieldId_stringVariant_dispatchesToVisitString() {
        FieldId id = FieldId.string("9F26");

        String result = id.accept(new FieldIdVisitor<String>() {
            @Override
            public String visitNumeric(NumericFieldId n) {
                return "numeric:" + n.number();
            }

            @Override
            public String visitString(StringFieldId s) {
                return "string:" + s.tag();
            }
        });

        assertThat(result).isEqualTo("string:9F26");
    }

    // -----------------------------------------------------------------------
    // Reflective guard — permitted subclasses of FieldId
    // -----------------------------------------------------------------------

    @Test
    void test_fieldId_permittedSubclasses_containsExactlyExpectedVariants() {
        Set<String> permitted = Arrays.stream(FieldId.class.getPermittedSubclasses())
                .map(Class::getSimpleName)
                .collect(Collectors.toSet());

        assertThat(permitted)
                .as("If this fails, extend FieldIdVisitor with a new visitXxx method "
                        + "and update all dispatch sites.")
                .containsExactlyInAnyOrder("NumericFieldId", "StringFieldId");
    }

    // -----------------------------------------------------------------------
    // Record equality (auto-generated from components)
    // -----------------------------------------------------------------------

    @Test
    void test_numericFieldId_equality_sameNumber_equal() {
        NumericFieldId a = FieldId.numeric(3);
        NumericFieldId b = FieldId.numeric(3);

        assertThat(a).isEqualTo(b);
    }

    @Test
    void test_stringFieldId_equality_sameTag_equal() {
        StringFieldId a = FieldId.string("9F26");
        StringFieldId b = FieldId.string("9F26");

        assertThat(a).isEqualTo(b);
    }

    @Test
    void test_stringFieldId_constructedDirectly_withNullTag_throwsNullPointerException() {
        assertThatThrownBy(() -> new StringFieldId(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("tag");
    }

    @Test
    void test_numericFieldId_constructedDirectly_withNegativeNumber_throwsIllegalArgumentException() {
        assertThatThrownBy(() -> new NumericFieldId(-1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("number");
    }

    @Test
    void test_stringFieldId_constructedDirectly_withEmptyTag_throwsIllegalArgumentException() {
        assertThatThrownBy(() -> new StringFieldId(""))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("empty");
    }
}
