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
 * Unit tests for {@link TraceNode}: construction, null-guards, negative offset/length rejection,
 * {@link TraceNode#SCHEMA_VERSION}, and Vavr-typed components.
 *
 * <p>Conventions: JUnit 5 + AssertJ; {@code test_<action>_<when>_<expected>} snake_case;
 * AAA layout.
 */
class TraceNodeTest {

    @Test
    void test_construction_withValidArgs_leafNode_accessorsReturnExpectedValues() {
        TraceNode node = new TraceNode(
                TraceNodeType.DATA, Option.some("2"), 4, 6, "0000000042", List.empty());

        assertThat(node.type()).isEqualTo(TraceNodeType.DATA);
        assertThat(node.fieldId()).isEqualTo(Option.some("2"));
        assertThat(node.offset()).isEqualTo(4);
        assertThat(node.length()).isEqualTo(6);
        assertThat(node.displayValue()).isEqualTo("0000000042");
        assertThat(node.children()).isEmpty();
    }

    @Test
    void test_construction_withChildren_containerNode_childrenPreserved() {
        TraceNode leaf = new TraceNode(
                TraceNodeType.DATA, Option.some("1"), 0, 2, "AB", List.empty());

        TraceNode container = new TraceNode(
                TraceNodeType.STRUCTURE, Option.none(), 0, 2, "", List.of(leaf));

        assertThat(container.children()).hasSize(1).containsExactly(leaf);
    }

    @Test
    void test_construction_withNullType_throwsNullPointerException() {
        assertThatThrownBy(() ->
                new TraceNode(null, Option.none(), 0, 0, "", List.empty()))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void test_construction_withNullFieldId_throwsNullPointerException() {
        assertThatThrownBy(() ->
                new TraceNode(TraceNodeType.DATA, null, 0, 0, "", List.empty()))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void test_construction_withNullDisplayValue_throwsNullPointerException() {
        assertThatThrownBy(() ->
                new TraceNode(TraceNodeType.DATA, Option.none(), 0, 0, null, List.empty()))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void test_construction_withNullChildren_throwsNullPointerException() {
        assertThatThrownBy(() ->
                new TraceNode(TraceNodeType.DATA, Option.none(), 0, 0, "", null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void test_construction_withNegativeOffset_throwsIllegalArgumentException() {
        assertThatThrownBy(() ->
                new TraceNode(TraceNodeType.DATA, Option.none(), -1, 0, "", List.empty()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void test_construction_withNegativeLength_throwsIllegalArgumentException() {
        assertThatThrownBy(() ->
                new TraceNode(TraceNodeType.DATA, Option.none(), 0, -1, "", List.empty()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void test_construction_withNonEmptyChildrenAndNonEmptyDisplayValue_throwsIllegalArgumentException() {
        TraceNode leaf = new TraceNode(
                TraceNodeType.DATA, Option.some("1"), 0, 2, "AB", List.empty());

        assertThatThrownBy(() -> new TraceNode(
                TraceNodeType.STRUCTURE, Option.none(), 0, 2, "AB", List.of(leaf)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void test_schemaVersion_isTwo() {
        assertThat(TraceNode.SCHEMA_VERSION).isEqualTo(2);
    }

    @Test
    void test_fieldId_isVavrOption_notJdkOptional() {
        TraceNode node = new TraceNode(
                TraceNodeType.DATA, Option.some("9F26"), 0, 4, "DEADBEEF", List.empty());

        assertThat(node.fieldId()).isInstanceOf(Option.class);
    }

    @Test
    void test_children_isVavrList_notJdkList() {
        TraceNode node = new TraceNode(
                TraceNodeType.STRUCTURE, Option.none(), 0, 0, "", List.empty());

        assertThat(node.children()).isInstanceOf(List.class);
    }

    @Test
    void test_toString_rendersOnlyProjectedDisplayValue_neverRawSurfaceToken() {
        TraceNode node = new TraceNode(
                TraceNodeType.DATA, Option.some("2"), 0, 4, "****", List.empty());

        String rendered = node.toString();

        assertThat(rendered).contains("****");
        assertThat(rendered).doesNotContain("rawBytes").doesNotContain("rawValue");
    }
}
