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
package dev.pacq.core.outcome;

import cz.gil.outcome.Cause;
import cz.gil.outcome.Outcome;
import dev.pacq.core.FieldId;
import dev.pacq.core.FieldKey;
import dev.pacq.core.FieldKeyRegistry;
import io.vavr.collection.List;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.vavr.api.VavrAssertions.assertThat;

/**
 * Unit tests for the {@link PacqError} sealed hierarchy: both variants, common accessors,
 * visitor dispatch, reflective guard, Outcome round-trip, and throw discipline.
 */
class PacqErrorTest {

    // -----------------------------------------------------------------------
    // ParseError — construction and accessors
    // -----------------------------------------------------------------------

    @Test
    void test_parseError_of_threeArg_accessors_returnExpectedValues() {
        ParseError err = ParseError.of(10, "0x55", "0xFF");

        assertThat(err.byteOffset()).isEqualTo(10);
        assertThat(err.expected()).isEqualTo("0x55");
        assertThat(err.observed()).isEqualTo("0xFF");
        assertThat(err.message()).isEqualTo("Parse error at byte 10: expected 0x55, observed 0xFF");
        assertThat(err.causes()).isEqualTo(List.empty());
    }

    @Test
    void test_parseError_of_fourArg_accessors_returnExpectedValues() {
        ParseError err = ParseError.of("custom message", 5, "expected-token", "observed-token");

        assertThat(err.message()).isEqualTo("custom message");
        assertThat(err.byteOffset()).isEqualTo(5);
        assertThat(err.expected()).isEqualTo("expected-token");
        assertThat(err.observed()).isEqualTo("observed-token");
        assertThat(err.causes()).isEqualTo(List.empty());
    }

    @Test
    void test_parseError_canonicalConstructor_withCauses_returnsCauses() {
        ParseError child1 = ParseError.of(1, "a", "b");
        ParseError child2 = ParseError.of(2, "c", "d");

        ParseError parent = new ParseError(
                "nested failure", 0, "nested-expected", "nested-observed",
                List.of(child1, child2));

        assertThat(parent.causes()).isEqualTo(List.of(child1, child2));
    }

    // -----------------------------------------------------------------------
    // ParseError — deepest()
    // -----------------------------------------------------------------------

    @Test
    void test_parseError_deepest_withoutCauses_returnsItself() {
        ParseError err = ParseError.of(1, "a", "b");

        assertThat(err.deepest()).isSameAs(err);
    }

    @Test
    void test_parseError_deepest_nestedCauses_followsTheFirstCause() {
        ParseError innermost = ParseError.of(13, "a", "b");
        ParseError other = ParseError.of(99, "c", "d");
        ParseError middle = new ParseError("middle", 8, "e", "o", List.of(innermost, other));
        ParseError outer = new ParseError("outer", 5, "e", "o", List.of(middle, other));

        assertThat(outer.deepest()).isSameAs(innermost);
    }

    @Test
    void test_parseError_deepest_firstCauseIsNotParseError_stopsThere() {
        ParseError err = new ParseError("outer", 5, "e", "o",
                List.of(SerializationError.of("not a parse error"), ParseError.of(1, "a", "b")));

        assertThat(err.deepest()).isSameAs(err);
    }

    // -----------------------------------------------------------------------
    // ParseError — compact constructor validation
    // -----------------------------------------------------------------------

    @Test
    void test_parseError_nullMessage_throwsNullPointerException() {
        assertThatThrownBy(() -> new ParseError(null, 0, "e", "o", List.empty()))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void test_parseError_nullExpected_throwsNullPointerException() {
        assertThatThrownBy(() -> new ParseError("msg", 0, null, "o", List.empty()))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void test_parseError_nullObserved_throwsNullPointerException() {
        assertThatThrownBy(() -> new ParseError("msg", 0, "e", null, List.empty()))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void test_parseError_nullCauses_throwsNullPointerException() {
        assertThatThrownBy(() -> new ParseError("msg", 0, "e", "o", null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void test_parseError_nullElementInCauses_throwsNullPointerException() {
        // A non-null List containing a null element must be rejected at construction.
        List<PacqError> causesWithNull = List.<PacqError>of(ParseError.of(1, "a", "b")).append(null);
        assertThatThrownBy(() -> new ParseError("msg", 0, "e", "o", causesWithNull))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("causes element");
    }

    @Test
    void test_parseError_negativeByteOffset_throwsIllegalArgumentException() {
        assertThatThrownBy(() -> ParseError.of(-1, "expected", "observed"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("byteOffset must be >= 0");
    }

    @Test
    void test_parseError_zeroByteOffset_isValid() {
        ParseError err = ParseError.of(0, "e", "o");

        assertThat(err.byteOffset()).isEqualTo(0);
    }

    // -----------------------------------------------------------------------
    // SerializationError — construction and accessors
    // -----------------------------------------------------------------------

    @Test
    void test_serializationError_of_accessors_returnExpectedValues() {
        SerializationError err = SerializationError.of("cannot encode field");

        assertThat(err.message()).isEqualTo("cannot encode field");
        assertThat(err.causes()).isEqualTo(List.empty());
    }

    @Test
    void test_serializationError_canonicalConstructor_withCauses_returnsCauses() {
        SerializationError child = SerializationError.of("bad value");

        SerializationError err = new SerializationError("wrapped", List.of(child));

        assertThat(err.causes()).isEqualTo(List.of(child));
    }

    @Test
    void test_serializationError_nullMessage_throwsNullPointerException() {
        assertThatThrownBy(() -> SerializationError.of(null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void test_serializationError_nullCauses_throwsNullPointerException() {
        assertThatThrownBy(() -> new SerializationError("msg", null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void test_serializationError_nullElementInCauses_throwsNullPointerException() {
        // A non-null List containing a null element must be rejected at construction.
        List<PacqError> causesWithNull = List.<PacqError>of(SerializationError.of("err")).append(null);
        assertThatThrownBy(() -> new SerializationError("msg", causesWithNull))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("causes element");
    }

    // -----------------------------------------------------------------------
    // causes() chain — composition of nested errors
    // -----------------------------------------------------------------------

    @Test
    void test_causes_leafError_returnsEmptyList() {
        ParseError leaf = ParseError.of(0, "e", "o");

        assertThat(leaf.causes()).isEmpty();
    }

    @Test
    void test_causes_composedError_returnsChildrenInOrder() {
        ParseError child1 = ParseError.of(1, "a", "b");
        SerializationError child2 = SerializationError.of("write failure");

        ParseError parent = new ParseError("parent", 0, "pexp", "pobs", List.of(child1, child2));

        assertThat(parent.causes()).hasSize(2);
        assertThat(parent.causes().head()).isEqualTo(child1);
        assertThat(parent.causes().last()).isEqualTo(child2);
    }

    // -----------------------------------------------------------------------
    // Visitor dispatch
    // -----------------------------------------------------------------------

    @Test
    void test_accept_overBothVariants_dispatchesToCorrectVisitMethod() {
        PacqErrorVisitor<String> visitor = new PacqErrorVisitor<String>() {
            @Override public String visitParse(ParseError error)           { return "parse"; }
            @Override public String visitSerialization(SerializationError error) { return "serialization"; }
        };

        assertThat(ParseError.of(0, "e", "o").accept(visitor)).isEqualTo("parse");
        assertThat(SerializationError.of("write fail").accept(visitor)).isEqualTo("serialization");
    }

    // -----------------------------------------------------------------------
    // Reflective permitted-subclasses guard
    // -----------------------------------------------------------------------

    @Test
    void test_pacqError_permittedSubclasses_containsExactlyExpectedVariants() {
        Set<String> permitted = Arrays.stream(PacqError.class.getPermittedSubclasses())
                .map(Class::getSimpleName)
                .collect(Collectors.toSet());

        assertThat(permitted)
                .as("If this fails, extend PacqErrorVisitor with a new visitXxx method "
                        + "and update all dispatch sites.")
                .containsExactlyInAnyOrder("ParseError", "SerializationError");
    }

    // -----------------------------------------------------------------------
    // PacqError IS-A Cause + Outcome round-trip
    // -----------------------------------------------------------------------

    @Test
    void test_pacqError_isA_cause_isAssignable() {
        assertThat(Cause.class.isAssignableFrom(PacqError.class)).isTrue();
    }

    @Test
    void test_parseError_outcomeRoundTrip_canBeUsedAsFailureCause() {
        ParseError parseError = ParseError.of(42, "0x0A", "0xFF");

        Outcome<String> outcome = Outcome.failure(parseError);

        assertThat(outcome.isFailure()).isTrue();
        assertThat(outcome).isInstanceOf(Outcome.Failure.class);
        Cause cause = ((Outcome.Failure<String>) outcome).cause();
        assertThat(cause).isSameAs(parseError);
        assertThat(cause).isInstanceOf(PacqError.class);
        assertThat(((ParseError) cause).byteOffset()).isEqualTo(42);
    }

    @Test
    void test_serializationError_outcomeRoundTrip_canBeUsedAsFailureCause() {
        SerializationError serErr = SerializationError.of("cannot write BER-TLV tag");

        Outcome<byte[]> outcome = Outcome.failure(serErr);

        assertThat(outcome.isFailure()).isTrue();
        assertThat(outcome).isInstanceOf(Outcome.Failure.class);
        Cause cause = ((Outcome.Failure<byte[]>) outcome).cause();
        assertThat(cause).isSameAs(serErr);
    }

    // -----------------------------------------------------------------------
    // Throw discipline — programmer errors throw, data errors are returned
    // -----------------------------------------------------------------------

    @Test
    void test_throwDiscipline_fieldIdNegative_throwsIllegalArgumentException() {
        // FieldId.numeric(-1) is a real spec-misuse path: invalid field number is a
        // programmer error — throws immediately, not returned as data.
        // ParseError and SerializationError are always data.
        assertThatThrownBy(() -> FieldId.numeric(-1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("number must be >= 0");
    }

    @Test
    void test_throwDiscipline_fieldKeyRegistryCollision_throwsIllegalStateException() {
        // FieldKeyRegistry.register() throws IllegalStateException on collision —
        // registering two distinct FieldKey instances with the same FieldId under the same
        // spec is a spec-definition error: thrown at misuse time, not returned.
        FieldKeyRegistry registry = FieldKeyRegistry.create();
        Object spec = new Object();
        FieldKey<Object, String> key1 = FieldKey.of(7);
        FieldKey<Object, String> key2 = FieldKey.of(7);

        registry.register(spec, key1);

        assertThatThrownBy(() -> registry.register(spec, key2))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("collision");
    }

    @Test
    void test_parseError_isAlwaysReturnedAsData_neverThrown() {
        // ParseError is data — a method returning Outcome.failure(parseError) is the pattern.
        ParseError err = ParseError.of(99, "END_OF_FRAME", "0x00");

        Outcome<String> result = Outcome.failure(err);

        // Verify it is returned as data, not thrown
        assertThat(result.isFailure()).isTrue();
        assertThat(result.isSuccess()).isFalse();
    }

    // -----------------------------------------------------------------------
    // equals / hashCode / toString
    // -----------------------------------------------------------------------

    @Test
    void test_parseError_equalInstances_areEqual() {
        ParseError a = ParseError.of(5, "expected", "observed");
        ParseError b = ParseError.of(5, "expected", "observed");

        assertThat(a).isEqualTo(b);
        assertThat(a.hashCode()).isEqualTo(b.hashCode());
    }

    @Test
    void test_parseError_differentByteOffset_notEqual() {
        ParseError a = ParseError.of(5, "expected", "observed");
        ParseError b = ParseError.of(6, "expected", "observed");

        assertThat(a).isNotEqualTo(b);
    }

    @Test
    void test_parseError_toString_containsComponentValues() {
        ParseError err = ParseError.of(7, "0xA0", "0xB0");

        String s = err.toString();

        assertThat(s).contains("7");
        assertThat(s).contains("0xA0");
        assertThat(s).contains("0xB0");
    }

    @Test
    void test_serializationError_equalInstances_areEqual() {
        SerializationError a = SerializationError.of("write failed");
        SerializationError b = SerializationError.of("write failed");

        assertThat(a).isEqualTo(b);
        assertThat(a.hashCode()).isEqualTo(b.hashCode());
    }

    @Test
    void test_serializationError_differentMessage_notEqual() {
        SerializationError a = SerializationError.of("write failed");
        SerializationError b = SerializationError.of("encode failed");

        assertThat(a).isNotEqualTo(b);
    }
}
