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
package dev.pacq.core.trace;

import io.vavr.collection.List;
import io.vavr.control.Option;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Unit tests for {@link Trace}: {@link Trace#complete(TraceNode)} /
 * {@link Trace#partial(TraceNode, int)} factories, {@link Trace#isComplete()} /
 * {@link Trace#failurePoint()} / {@link Trace#schemaVersion()}, and the
 * {@code complete == failurePoint.isEmpty()} invariant guard.
 *
 * <p>Conventions: JUnit 5 + AssertJ; {@code test_<action>_<when>_<expected>} snake_case;
 * AAA layout.
 */
class TraceTest {

    private static TraceNode leafRoot() {
        return new TraceNode(TraceNodeType.STRUCTURE, Option.none(), 0, 4, "", List.empty());
    }

    @Test
    void test_complete_factory_isCompleteTrue_failurePointNone() {
        TraceNode root = leafRoot();

        Trace trace = Trace.complete(root);

        assertThat(trace.isComplete()).isTrue();
        assertThat(trace.failurePoint()).isEqualTo(Option.none());
        assertThat(trace.root()).isEqualTo(root);
    }

    @Test
    void test_partial_factory_isCompleteFalse_failurePointSome() {
        TraceNode root = leafRoot();

        Trace trace = Trace.partial(root, 7);

        assertThat(trace.isComplete()).isFalse();
        assertThat(trace.failurePoint()).isEqualTo(Option.some(7));
        assertThat(trace.root()).isEqualTo(root);
    }

    @Test
    void test_partial_factory_withNegativeFailureOffset_throwsIllegalArgumentException() {
        TraceNode root = leafRoot();

        assertThatThrownBy(() -> Trace.partial(root, -1))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void test_schemaVersion_matchesTraceNodeSchemaVersion() {
        Trace trace = Trace.complete(leafRoot());

        assertThat(trace.schemaVersion()).isEqualTo(TraceNode.SCHEMA_VERSION).isEqualTo(2);
    }

    @Test
    void test_constructor_withNullRoot_throwsNullPointerException() {
        assertThatThrownBy(() -> new Trace(null, true, Option.none()))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void test_constructor_withNullFailurePoint_throwsNullPointerException() {
        assertThatThrownBy(() -> new Trace(leafRoot(), true, null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void test_constructor_completeTrueWithFailurePointPresent_throwsIllegalArgumentException() {
        assertThatThrownBy(() -> new Trace(leafRoot(), true, Option.some(3)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void test_constructor_completeFalseWithFailurePointAbsent_throwsIllegalArgumentException() {
        assertThatThrownBy(() -> new Trace(leafRoot(), false, Option.none()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void test_constructor_completeFalseWithFailurePointPresent_succeeds() {
        Trace trace = new Trace(leafRoot(), false, Option.some(5));

        assertThat(trace.isComplete()).isFalse();
        assertThat(trace.failurePoint()).isEqualTo(Option.some(5));
    }

    @Test
    void test_constructor_completeTrueWithFailurePointAbsent_succeeds() {
        Trace trace = new Trace(leafRoot(), true, Option.none());

        assertThat(trace.isComplete()).isTrue();
        assertThat(trace.failurePoint()).isEqualTo(Option.none());
    }
}
