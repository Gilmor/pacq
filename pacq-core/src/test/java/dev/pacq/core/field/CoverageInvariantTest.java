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

import io.vavr.collection.List;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Unit tests for the 100% byte-coverage invariant on {@link FieldNode}:
 * {@link FieldNode#isCoverageComplete()}, {@link FieldNode#gaps()}, and
 * {@link FieldNode#hasChildOverlap()}.
 */
class CoverageInvariantTest {

    // -----------------------------------------------------------------------
    // Full-tiling: [0,4) + [4,10) covers [0,10)
    // -----------------------------------------------------------------------

    @Test
    void test_isCoverageComplete_withFullTilingChildren_returnsTrue() {
        FieldNode child1 = DataNode.of(0, 4);
        FieldNode child2 = DataNode.of(4, 6);

        StructureNode parent = StructureNode.of(0, 10, List.of(child1, child2));

        assertThat(parent.isCoverageComplete()).isTrue();
        assertThat(parent.gaps().isEmpty()).isTrue();
    }

    // -----------------------------------------------------------------------
    // Gap between children: [0,3) + [6,10) leaves [3,6) uncovered
    // -----------------------------------------------------------------------

    @Test
    void test_isCoverageComplete_withGapBetweenChildren_returnsFalse() {
        FieldNode child1 = DataNode.of(0, 3);
        FieldNode child2 = DataNode.of(6, 4);

        StructureNode parent = StructureNode.of(0, 10, List.of(child1, child2));

        assertThat(parent.isCoverageComplete()).isFalse();

        List<Range> gaps = parent.gaps();
        assertThat(gaps).hasSize(1);
        assertThat(gaps.head().offset()).isEqualTo(3);
        assertThat(gaps.head().length()).isEqualTo(3);
    }

    // -----------------------------------------------------------------------
    // Leading gap: child starts at 2, leaving [0,2) uncovered
    // -----------------------------------------------------------------------

    @Test
    void test_isCoverageComplete_withLeadingGap_reportsLeadingGap() {
        FieldNode child = DataNode.of(2, 8);

        StructureNode parent = StructureNode.of(0, 10, List.of(child));

        assertThat(parent.isCoverageComplete()).isFalse();

        List<Range> gaps = parent.gaps();
        assertThat(gaps).hasSize(1);
        assertThat(gaps.head().offset()).isEqualTo(0);
        assertThat(gaps.head().length()).isEqualTo(2);
    }

    // -----------------------------------------------------------------------
    // Trailing gap: child ends at 8, parent ends at 10 → [8,10) uncovered
    // -----------------------------------------------------------------------

    @Test
    void test_isCoverageComplete_withTrailingGap_reportsTrailingGap() {
        FieldNode child = DataNode.of(0, 8);

        StructureNode parent = StructureNode.of(0, 10, List.of(child));

        assertThat(parent.isCoverageComplete()).isFalse();

        List<Range> gaps = parent.gaps();
        assertThat(gaps).hasSize(1);
        assertThat(gaps.head().offset()).isEqualTo(8);
        assertThat(gaps.head().length()).isEqualTo(2);
    }

    // -----------------------------------------------------------------------
    // Leaf: no children → trivially complete
    // -----------------------------------------------------------------------

    @Test
    void test_isCoverageComplete_withLeafNode_returnsTrue() {
        DataNode leaf = DataNode.of(0, 10);

        assertThat(leaf.isCoverageComplete()).isTrue();
        assertThat(leaf.gaps().isEmpty()).isTrue();
    }

    // -----------------------------------------------------------------------
    // Overlap: [0,6) + [4,10) → hasChildOverlap true, no false gap
    // -----------------------------------------------------------------------

    @Test
    void test_hasChildOverlap_withOverlappingChildren_returnsTrue() {
        FieldNode child1 = DataNode.of(0, 6);
        FieldNode child2 = DataNode.of(4, 6);

        StructureNode parent = StructureNode.of(0, 10, List.of(child1, child2));

        assertThat(parent.hasChildOverlap()).isTrue();
        assertThat(parent.isCoverageComplete()).isTrue();
        assertThat(parent.gaps().isEmpty()).isTrue();
    }

    // -----------------------------------------------------------------------
    // No overlap: children adjacent — hasChildOverlap false
    // -----------------------------------------------------------------------

    @Test
    void test_hasChildOverlap_withAdjacentChildren_returnsFalse() {
        FieldNode child1 = DataNode.of(0, 5);
        FieldNode child2 = DataNode.of(5, 5);

        StructureNode parent = StructureNode.of(0, 10, List.of(child1, child2));

        assertThat(parent.hasChildOverlap()).isFalse();
    }

    // -----------------------------------------------------------------------
    // Leaf node: hasChildOverlap false
    // -----------------------------------------------------------------------

    @Test
    void test_hasChildOverlap_withLeafNode_returnsFalse() {
        DataNode leaf = DataNode.of(0, 10);

        assertThat(leaf.hasChildOverlap()).isFalse();
    }

    // -----------------------------------------------------------------------
    // Multiple gaps: [1,3) + [5,7) in parent [0,10) → gaps at [0,1), [3,5), [7,10)
    // -----------------------------------------------------------------------

    @Test
    void test_gaps_withMultipleHoles_reportsAllInOrder() {
        FieldNode child1 = DataNode.of(1, 2);
        FieldNode child2 = DataNode.of(5, 2);

        StructureNode parent = StructureNode.of(0, 10, List.of(child1, child2));

        List<Range> gaps = parent.gaps();
        assertThat(gaps).hasSize(3);

        assertThat(gaps.get(0).offset()).isEqualTo(0);
        assertThat(gaps.get(0).length()).isEqualTo(1);

        assertThat(gaps.get(1).offset()).isEqualTo(3);
        assertThat(gaps.get(1).length()).isEqualTo(2);

        assertThat(gaps.get(2).offset()).isEqualTo(7);
        assertThat(gaps.get(2).length()).isEqualTo(3);
    }

    // -----------------------------------------------------------------------
    // Children provided out-of-order: algorithm sorts them
    // -----------------------------------------------------------------------

    @Test
    void test_isCoverageComplete_withChildrenOutOfOrder_sortsCorrectly() {
        FieldNode child1 = DataNode.of(5, 5);
        FieldNode child2 = DataNode.of(0, 5);

        StructureNode parent = StructureNode.of(0, 10, List.of(child1, child2));

        assertThat(parent.isCoverageComplete()).isTrue();
        assertThat(parent.gaps().isEmpty()).isTrue();
    }

    // -----------------------------------------------------------------------
    // Child-containment invariant: child overshooting parent end is rejected
    // -----------------------------------------------------------------------

    @Test
    void test_structureNode_withChildOvershootingParentEnd_throwsIllegalArgumentException() {
        DataNode overshootingChild = DataNode.of(0, 15);

        assertThatThrownBy(() -> StructureNode.of(0, 10, List.of(overshootingChild)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("outside parent range");
    }

    @Test
    void test_structureNode_withChildExactlyAtParentEnd_isAccepted() {
        DataNode exactChild = DataNode.of(2, 8);

        StructureNode parent = StructureNode.of(0, 10, List.of(exactChild));

        assertThat(parent.children()).hasSize(1);
    }

    @Test
    void test_structureNode_withChildCoveringParentExactly_isAccepted() {
        DataNode exactCoverChild = DataNode.of(0, 10);

        StructureNode parent = StructureNode.of(0, 10, List.of(exactCoverChild));

        assertThat(parent.children()).hasSize(1);
        assertThat(parent.isCoverageComplete()).isTrue();
        assertThat(parent.gaps().isEmpty()).isTrue();
    }

    // -----------------------------------------------------------------------
    // UnknownNode as child for fallback coverage
    // -----------------------------------------------------------------------

    @Test
    void test_isCoverageComplete_withUnknownNodeFillsGap_returnsTrue() {
        FieldNode data    = DataNode.of(0, 5);
        FieldNode unknown = UnknownNode.of(5, 5);

        StructureNode parent = StructureNode.of(0, 10, List.of(data, unknown));

        assertThat(parent.isCoverageComplete()).isTrue();
        assertThat(parent.gaps().isEmpty()).isTrue();
    }

    // -----------------------------------------------------------------------
    // Range record: validation
    // -----------------------------------------------------------------------

    @Test
    void test_range_withNegativeOffset_throwsIllegalArgumentException() {
        assertThatThrownBy(() -> new Range(-1, 5))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("offset");
    }

    @Test
    void test_range_withNegativeLength_throwsIllegalArgumentException() {
        assertThatThrownBy(() -> new Range(0, -1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("length");
    }

    @Test
    void test_range_withOverflow_throwsIllegalArgumentException() {
        assertThatThrownBy(() -> new Range(Integer.MAX_VALUE, 1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("overflows");
    }

    @Test
    void test_range_endExclusive_returnsOffsetPlusLength() {
        Range r = new Range(3, 4);

        assertThat(r.endExclusive()).isEqualTo(7);
    }
}
