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
package dev.pacq.core.field;

import dev.pacq.core.FieldId;
import dev.pacq.core.sensitivity.FieldSensitivity;
import io.vavr.collection.List;
import io.vavr.control.Option;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Unit tests for the {@link FieldNode} sealed hierarchy: all seven variants, common accessors,
 * derived helpers, and validation.
 */
class FieldNodeTest {

    // -----------------------------------------------------------------------
    // DataNode
    // -----------------------------------------------------------------------

    @Test
    void test_dataNode_leaf_accessors_returnExpectedValues() {
        FieldId id = FieldId.numeric(2);

        DataNode node = DataNode.leaf(id, 0, 10);

        assertThat(node.id()).isEqualTo(Option.some(id));
        assertThat(node.offset()).isEqualTo(0);
        assertThat(node.length()).isEqualTo(10);
        assertThat(node.parent()).isEqualTo(Option.none());
        assertThat(node.children().isEmpty()).isTrue();
    }

    @Test
    void test_dataNode_isLeaf_withNoChildren_returnsTrue() {
        DataNode node = DataNode.of(0, 5);

        assertThat(node.isLeaf()).isTrue();
        assertThat(node.hasChildren()).isFalse();
    }

    @Test
    void test_dataNode_endExclusive_returnsOffsetPlusLength() {
        DataNode node = DataNode.of(4, 6);

        assertThat(node.endExclusive()).isEqualTo(10);
    }

    // -----------------------------------------------------------------------
    // StructureNode
    // -----------------------------------------------------------------------

    @Test
    void test_structureNode_of_withChildren_hasCorrectChildren() {
        DataNode child = DataNode.of(0, 5);

        StructureNode node = StructureNode.of(0, 10, List.of(child));

        assertThat(node.children()).hasSize(1);
        assertThat(node.isLeaf()).isFalse();
        assertThat(node.hasChildren()).isTrue();
    }

    @Test
    void test_structureNode_leaf_hasNoChildren() {
        StructureNode node = StructureNode.leaf(0, 10);

        assertThat(node.isLeaf()).isTrue();
    }

    // -----------------------------------------------------------------------
    // LengthNode
    // -----------------------------------------------------------------------

    @Test
    void test_lengthNode_of_accessors() {
        LengthNode node = LengthNode.of(2, 2);

        assertThat(node.offset()).isEqualTo(2);
        assertThat(node.length()).isEqualTo(2);
        assertThat(node.id()).isEqualTo(Option.none());
    }

    // -----------------------------------------------------------------------
    // SeparatorNode
    // -----------------------------------------------------------------------

    @Test
    void test_separatorNode_of_accessors() {
        SeparatorNode node = SeparatorNode.of(9, 1);

        assertThat(node.offset()).isEqualTo(9);
        assertThat(node.length()).isEqualTo(1);
    }

    // -----------------------------------------------------------------------
    // PaddingNode
    // -----------------------------------------------------------------------

    @Test
    void test_paddingNode_of_accessors() {
        PaddingNode node = PaddingNode.of(8, 2);

        assertThat(node.offset()).isEqualTo(8);
        assertThat(node.length()).isEqualTo(2);
    }

    // -----------------------------------------------------------------------
    // ChecksumNode
    // -----------------------------------------------------------------------

    @Test
    void test_checksumNode_of_accessors() {
        ChecksumNode node = ChecksumNode.of(10, 1);

        assertThat(node.offset()).isEqualTo(10);
        assertThat(node.length()).isEqualTo(1);
    }

    // -----------------------------------------------------------------------
    // UnknownNode
    // -----------------------------------------------------------------------

    @Test
    void test_unknownNode_of_carriesRange() {
        UnknownNode node = UnknownNode.of(5, 3);

        assertThat(node.offset()).isEqualTo(5);
        assertThat(node.length()).isEqualTo(3);
        assertThat(node.id()).isEqualTo(Option.none());
        assertThat(node.parent()).isEqualTo(Option.none());
        assertThat(node.children().isEmpty()).isTrue();
    }

    // -----------------------------------------------------------------------
    // Validation: negative offset/length
    // -----------------------------------------------------------------------

    @Test
    void test_dataNode_withNegativeOffset_throwsIllegalArgumentException() {
        assertThatThrownBy(() -> DataNode.of(-1, 5))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("offset");
    }

    @Test
    void test_dataNode_withNegativeLength_throwsIllegalArgumentException() {
        assertThatThrownBy(() -> DataNode.of(0, -1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("length");
    }

    @Test
    void test_unknownNode_withNegativeOffset_throwsIllegalArgumentException() {
        assertThatThrownBy(() -> UnknownNode.of(-1, 5))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void test_unknownNode_withNegativeLength_throwsIllegalArgumentException() {
        assertThatThrownBy(() -> UnknownNode.of(0, -1))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // -----------------------------------------------------------------------
    // Validation: overflow (offset + length > Integer.MAX_VALUE)
    // -----------------------------------------------------------------------

    @Test
    void test_dataNode_withOverflowingOffsetPlusLength_throwsIllegalArgumentException() {
        assertThatThrownBy(() -> DataNode.of(Integer.MAX_VALUE, 1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("overflows");
    }

    @Test
    void test_range_withOverflowingOffsetPlusLength_throwsIllegalArgumentException() {
        assertThatThrownBy(() -> new Range(Integer.MAX_VALUE, 1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("overflows");
    }

    // -----------------------------------------------------------------------
    // Validation: null id/parent/children
    // -----------------------------------------------------------------------

    @Test
    void test_dataNode_withNullId_throwsNullPointerException() {
        assertThatThrownBy(() -> new DataNode(null, 0, 5, Option.none(), List.empty()))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("id");
    }

    @Test
    void test_dataNode_withNullParent_throwsNullPointerException() {
        assertThatThrownBy(() -> new DataNode(Option.none(), 0, 5, null, List.empty()))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("parent");
    }

    @Test
    void test_dataNode_withNullChildren_throwsNullPointerException() {
        assertThatThrownBy(() -> new DataNode(Option.none(), 0, 5, Option.none(), null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("children");
    }

    @Test
    void test_dataNode_withNullElementInChildren_throwsNullPointerException() {
        List<FieldNode> childrenWithNull = List.of(DataNode.of(0, 2), null);

        assertThatThrownBy(() -> new DataNode(Option.none(), 0, 5, Option.none(), childrenWithNull))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("children element");
    }

    // -----------------------------------------------------------------------
    // Validation: child-containment invariant
    // -----------------------------------------------------------------------

    @Test
    void test_structureNode_withChildOutsideParentRange_throwsIllegalArgumentException() {
        DataNode outsideChild = DataNode.of(0, 15);

        assertThatThrownBy(() -> StructureNode.of(0, 10, List.of(outsideChild)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("outside parent range");
    }

    @Test
    void test_structureNode_withChildStartingBeforeParent_throwsIllegalArgumentException() {
        FieldNode childBeforeParent = new DataNode(Option.none(), 0, 5, Option.none(), List.empty());

        assertThatThrownBy(() -> new StructureNode(Option.none(), 3, 10, Option.none(),
                List.of(childBeforeParent)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("outside parent range");
    }

    // -----------------------------------------------------------------------
    // Exhaustiveness proof — visitor-based dispatch over FieldNode
    // -----------------------------------------------------------------------

    @Test
    void test_accept_overAllSevenVariants_dispatchesToCorrectVisitMethod() {
        FieldNodeVisitor<String> visitor = new FieldNodeVisitor<String>() {
            @Override public String visitData(DataNode n)      { return "data"; }
            @Override public String visitStructure(StructureNode n) { return "structure"; }
            @Override public String visitLength(LengthNode n)  { return "length"; }
            @Override public String visitSeparator(SeparatorNode n) { return "separator"; }
            @Override public String visitPadding(PaddingNode n) { return "padding"; }
            @Override public String visitChecksum(ChecksumNode n) { return "checksum"; }
            @Override public String visitUnknown(UnknownNode n) { return "unknown"; }
        };

        assertThat(DataNode.of(0, 1).accept(visitor)).isEqualTo("data");
        assertThat(StructureNode.leaf(0, 1).accept(visitor)).isEqualTo("structure");
        assertThat(LengthNode.of(0, 1).accept(visitor)).isEqualTo("length");
        assertThat(SeparatorNode.of(0, 1).accept(visitor)).isEqualTo("separator");
        assertThat(PaddingNode.of(0, 1).accept(visitor)).isEqualTo("padding");
        assertThat(ChecksumNode.of(0, 1).accept(visitor)).isEqualTo("checksum");
        assertThat(UnknownNode.of(0, 1).accept(visitor)).isEqualTo("unknown");
    }

    // -----------------------------------------------------------------------
    // Reflective guard — permitted subclasses of FieldNode
    // -----------------------------------------------------------------------

    @Test
    void test_fieldNode_permittedSubclasses_containsExactlyExpectedVariants() {
        Set<String> permitted = Arrays.stream(FieldNode.class.getPermittedSubclasses())
                .map(Class::getSimpleName)
                .collect(Collectors.toSet());

        assertThat(permitted)
                .as("If this fails, extend FieldNodeVisitor with a new visitXxx method "
                        + "and update all dispatch sites.")
                .containsExactlyInAnyOrder(
                        "DataNode", "StructureNode", "LengthNode",
                        "SeparatorNode", "PaddingNode", "ChecksumNode", "UnknownNode");
    }

    // -----------------------------------------------------------------------
    // sensitivity() default (5-arg constructors / leaf / of factories)
    // -----------------------------------------------------------------------

    @Test
    void test_dataNode_leafFactory_sensitivityDefaultsToNone() {
        DataNode node = DataNode.leaf(FieldId.numeric(1), 0, 5);

        assertThat(node.sensitivity()).isEqualTo(FieldSensitivity.none());
    }

    @Test
    void test_dataNode_ofFactory_sensitivityDefaultsToNone() {
        DataNode node = DataNode.of(0, 5);

        assertThat(node.sensitivity()).isEqualTo(FieldSensitivity.none());
    }

    @Test
    void test_dataNode_fiveArgConstructor_sensitivityDefaultsToNone() {
        DataNode node = new DataNode(Option.none(), 0, 5, Option.none(), List.empty());

        assertThat(node.sensitivity()).isEqualTo(FieldSensitivity.none());
    }

    @Test
    void test_dataNode_sixArgConstructor_carriesDeclaredSensitivity() {
        DataNode node = new DataNode(
                Option.none(), 0, 5, Option.none(), List.empty(), FieldSensitivity.masked());

        assertThat(node.sensitivity()).isEqualTo(FieldSensitivity.masked());
    }

    @Test
    void test_dataNode_sixArgConstructor_withNullSensitivity_throwsNullPointerException() {
        assertThatThrownBy(() -> new DataNode(Option.none(), 0, 5, Option.none(), List.empty(), null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("sensitivity");
    }

    @Test
    void test_structureNode_ofFactory_sensitivityDefaultsToNone() {
        StructureNode node = StructureNode.of(0, 5, List.empty());

        assertThat(node.sensitivity()).isEqualTo(FieldSensitivity.none());
    }

    @Test
    void test_structureNode_leafFactory_sensitivityDefaultsToNone() {
        StructureNode node = StructureNode.leaf(0, 5);

        assertThat(node.sensitivity()).isEqualTo(FieldSensitivity.none());
    }

    @Test
    void test_lengthNode_ofFactory_sensitivityDefaultsToNone() {
        LengthNode node = LengthNode.of(0, 2);

        assertThat(node.sensitivity()).isEqualTo(FieldSensitivity.none());
    }

    @Test
    void test_separatorNode_ofFactory_sensitivityDefaultsToNone() {
        SeparatorNode node = SeparatorNode.of(0, 1);

        assertThat(node.sensitivity()).isEqualTo(FieldSensitivity.none());
    }

    @Test
    void test_paddingNode_ofFactory_sensitivityDefaultsToNone() {
        PaddingNode node = PaddingNode.of(0, 1);

        assertThat(node.sensitivity()).isEqualTo(FieldSensitivity.none());
    }

    @Test
    void test_checksumNode_ofFactory_sensitivityDefaultsToNone() {
        ChecksumNode node = ChecksumNode.of(0, 1);

        assertThat(node.sensitivity()).isEqualTo(FieldSensitivity.none());
    }

    @Test
    void test_unknownNode_ofFactory_sensitivityDefaultsToNone() {
        UnknownNode node = UnknownNode.of(0, 1);

        assertThat(node.sensitivity()).isEqualTo(FieldSensitivity.none());
    }

    @Test
    void test_fieldNode_sensitivity_isDeclaredOnTheSealedInterface() {
        FieldNode node = DataNode.of(0, 1);

        assertThat(node.sensitivity()).isNotNull();
    }
}
