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
import org.junit.jupiter.api.Test;

import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Unit tests for {@link FieldSensitivity}: the four variants, static factories, equality,
 * immutability, and the {@code CUSTOM} handler retrieval.
 *
 * <p>Conventions: JUnit 5 + AssertJ; {@code test_<action>_<when>_<expected>} snake_case;
 * AAA layout; no inline comments.
 */
class FieldSensitivityTest {

    // -----------------------------------------------------------------------
    // Static factories — identity / singleton behaviour
    // -----------------------------------------------------------------------

    @Test
    void test_none_returnsNonNullInstance() {
        FieldSensitivity result = FieldSensitivity.none();

        assertThat(result).isNotNull();
    }

    @Test
    void test_masked_returnsNonNullInstance() {
        FieldSensitivity result = FieldSensitivity.masked();

        assertThat(result).isNotNull();
    }

    @Test
    void test_hidden_returnsNonNullInstance() {
        FieldSensitivity result = FieldSensitivity.hidden();

        assertThat(result).isNotNull();
    }

    @Test
    void test_none_calledTwice_returnsSameCanonicalInstance() {
        FieldSensitivity first = FieldSensitivity.none();
        FieldSensitivity second = FieldSensitivity.none();

        assertThat(first).isSameAs(second);
    }

    @Test
    void test_masked_calledTwice_returnsSameCanonicalInstance() {
        FieldSensitivity first = FieldSensitivity.masked();
        FieldSensitivity second = FieldSensitivity.masked();

        assertThat(first).isSameAs(second);
    }

    @Test
    void test_hidden_calledTwice_returnsSameCanonicalInstance() {
        FieldSensitivity first = FieldSensitivity.hidden();
        FieldSensitivity second = FieldSensitivity.hidden();

        assertThat(first).isSameAs(second);
    }

    @Test
    void test_none_masked_hidden_areMutuallyDistinct() {
        assertThat(FieldSensitivity.none()).isNotEqualTo(FieldSensitivity.masked());
        assertThat(FieldSensitivity.none()).isNotEqualTo(FieldSensitivity.hidden());
        assertThat(FieldSensitivity.masked()).isNotEqualTo(FieldSensitivity.hidden());
    }

    @Test
    void test_none_hashCode_isStableAcrossCalls() {
        assertThat(FieldSensitivity.none().hashCode()).isEqualTo(FieldSensitivity.none().hashCode());
    }

    // -----------------------------------------------------------------------
    // custom(fn) — factory, null-check, handler retrieval
    // -----------------------------------------------------------------------

    @Test
    void test_custom_withNonNullFunction_returnsNonNullInstance() {
        Function<PacqBuf, PacqBuf> fn = buf -> buf;

        FieldSensitivity result = FieldSensitivity.custom(fn);

        assertThat(result).isNotNull();
    }

    @Test
    void test_custom_withNullFunction_throwsNullPointerException() {
        assertThatThrownBy(() -> FieldSensitivity.custom(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("handler");
    }

    @Test
    void test_custom_isInstanceOfCustomRecord() {
        Function<PacqBuf, PacqBuf> fn = buf -> buf;

        FieldSensitivity result = FieldSensitivity.custom(fn);

        assertThat(result).isInstanceOf(FieldSensitivity.Custom.class);
    }

    @Test
    void test_custom_handler_retainsTheSuppliedFunction() {
        Function<PacqBuf, PacqBuf> fn = buf -> buf;

        FieldSensitivity.Custom result = (FieldSensitivity.Custom) FieldSensitivity.custom(fn);

        assertThat(result.handler()).isSameAs(fn);
    }

    @Test
    void test_custom_handler_isInvokableAndReturnsExpectedResult() {
        PacqBuf input = PacqBuf.wrap(new byte[] {0x01, 0x02, 0x03});
        Function<PacqBuf, PacqBuf> fn = buf -> PacqBuf.wrap(new byte[] {0x00});

        FieldSensitivity.Custom custom = (FieldSensitivity.Custom) FieldSensitivity.custom(fn);
        PacqBuf output = custom.handler().apply(input);

        assertThat(output.readableBytes()).isEqualTo(1);
    }

    @Test
    void test_custom_twoDistinctFunctions_areNotEqual() {
        Function<PacqBuf, PacqBuf> fnA = buf -> buf;
        Function<PacqBuf, PacqBuf> fnB = buf -> buf;

        FieldSensitivity customA = FieldSensitivity.custom(fnA);
        FieldSensitivity customB = FieldSensitivity.custom(fnB);

        assertThat(customA).isNotEqualTo(customB);
    }

    @Test
    void test_custom_sameFunctionInstance_producesEqualInstances() {
        Function<PacqBuf, PacqBuf> fn = buf -> buf;

        FieldSensitivity customA = FieldSensitivity.custom(fn);
        FieldSensitivity customB = FieldSensitivity.custom(fn);

        assertThat(customA).isEqualTo(customB);
    }

    // -----------------------------------------------------------------------
    // Sealed hierarchy — exactly four conceptual variants
    // -----------------------------------------------------------------------

    @Test
    void test_level_enum_hasExactlyThreeConstants() {
        assertThat(FieldSensitivity.Level.values()).hasSize(3);
    }

    @Test
    void test_level_none_isFieldSensitivityNone() {
        assertThat((FieldSensitivity) FieldSensitivity.Level.NONE).isEqualTo(FieldSensitivity.none());
    }

    @Test
    void test_level_masked_isFieldSensitivityMasked() {
        assertThat((FieldSensitivity) FieldSensitivity.Level.MASKED).isEqualTo(FieldSensitivity.masked());
    }

    @Test
    void test_level_hidden_isFieldSensitivityHidden() {
        assertThat((FieldSensitivity) FieldSensitivity.Level.HIDDEN).isEqualTo(FieldSensitivity.hidden());
    }

    // -----------------------------------------------------------------------
    // severityRank(FieldSensitivity) — total order for parent-wins resolution
    // -----------------------------------------------------------------------

    @Test
    void test_severityRank_none_isLowestRank() {
        int rank = FieldSensitivity.severityRank(FieldSensitivity.none());

        assertThat(rank).isZero();
    }

    @Test
    void test_severityRank_ordering_isNoneLessThanMaskedLessThanCustomLessThanHidden() {
        int noneRank = FieldSensitivity.severityRank(FieldSensitivity.none());
        int maskedRank = FieldSensitivity.severityRank(FieldSensitivity.masked());
        int customRank = FieldSensitivity.severityRank(FieldSensitivity.custom(buf -> buf));
        int hiddenRank = FieldSensitivity.severityRank(FieldSensitivity.hidden());

        assertThat(noneRank).isLessThan(maskedRank);
        assertThat(maskedRank).isLessThan(customRank);
        assertThat(customRank).isLessThan(hiddenRank);
    }

    @Test
    void test_severityRank_hidden_isHighestRank() {
        int hiddenRank = FieldSensitivity.severityRank(FieldSensitivity.hidden());
        int noneRank = FieldSensitivity.severityRank(FieldSensitivity.none());
        int maskedRank = FieldSensitivity.severityRank(FieldSensitivity.masked());
        int customRank = FieldSensitivity.severityRank(FieldSensitivity.custom(buf -> buf));

        assertThat(hiddenRank).isGreaterThan(noneRank)
                .isGreaterThan(maskedRank)
                .isGreaterThan(customRank);
    }

    @Test
    void test_severityRank_twoDistinctCustomInstances_rankEqually() {
        int customRankA = FieldSensitivity.severityRank(FieldSensitivity.custom(buf -> buf));
        int customRankB = FieldSensitivity.severityRank(FieldSensitivity.custom(buf -> buf));

        assertThat(customRankA).isEqualTo(customRankB);
    }

    @Test
    void test_severityRank_everyVariant_mapsToDistinctRankExceptCustomTies() {
        int noneRank = FieldSensitivity.severityRank(FieldSensitivity.none());
        int maskedRank = FieldSensitivity.severityRank(FieldSensitivity.masked());
        int customRank = FieldSensitivity.severityRank(FieldSensitivity.custom(buf -> buf));
        int hiddenRank = FieldSensitivity.severityRank(FieldSensitivity.hidden());

        assertThat(java.util.Set.of(noneRank, maskedRank, customRank, hiddenRank)).hasSize(4);
    }

    @Test
    void test_severityRank_withNull_throwsNullPointerException() {
        assertThatThrownBy(() -> FieldSensitivity.severityRank(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("sensitivity");
    }
}
