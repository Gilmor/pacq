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
import dev.pacq.core.PacqBuf;
import dev.pacq.core.layer.PrefixPart;
import dev.pacq.core.sensitivity.FieldSensitivity;
import dev.pacq.core.trace.TraceNode;
import dev.pacq.core.trace.TraceNodeType;
import io.vavr.collection.List;
import io.vavr.control.Option;
import org.junit.jupiter.api.Test;

import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Unit tests for the prefixes, the name and the decoded text of a {@link FieldNode}. */
class PrefixTest {

    private static final Prefix TAG = new Prefix(PrefixKind.TAG, 2, 1);
    private static final Prefix LENGTH = new Prefix(PrefixKind.LENGTH, 3, 2);

    /** Each node type with prefixes over the range 2 to 8. */
    private static final List<Function<List<Prefix>, FieldNode>> NODES = List.of(
            prefixes -> new DataNode(Option.none(), 2, 6, Option.none(), List.empty(), FieldSensitivity.none(),
                    Option.some("n"), prefixes, Option.none()),
            prefixes -> new LengthNode(Option.none(), 2, 6, Option.none(), List.empty(), FieldSensitivity.none(),
                    Option.some("n"), prefixes, Option.none()),
            prefixes -> new SeparatorNode(Option.none(), 2, 6, Option.none(), List.empty(), FieldSensitivity.none(),
                    Option.some("n"), prefixes, Option.none()),
            prefixes -> new PaddingNode(Option.none(), 2, 6, Option.none(), List.empty(), FieldSensitivity.none(),
                    Option.some("n"), prefixes, Option.none()),
            prefixes -> new ChecksumNode(Option.none(), 2, 6, Option.none(), List.empty(), FieldSensitivity.none(),
                    Option.some("n"), prefixes, Option.none()),
            prefixes -> new StructureNode(Option.none(), 2, 6, Option.none(), List.empty(), FieldSensitivity.none(),
                    Option.some("n"), prefixes),
            prefixes -> new UnknownNode(Option.none(), 2, 6, Option.none(), List.empty(), FieldSensitivity.none(),
                    Option.some("n"), prefixes));

    @Test
    void test_node_withPrefixes_valueFollowsThem() {
        PacqBuf source = PacqBuf.wrap(new byte[] {0, 1, 2, 3, 4, 5, 6, 7, 8});
        for (Function<List<Prefix>, FieldNode> factory : NODES) {
            FieldNode node = factory.apply(List.of(TAG, LENGTH));

            assertThat(node.name()).isEqualTo(Option.some("n"));
            assertThat(node.valueOffset()).isEqualTo(5);
            assertThat(node.valueLength()).isEqualTo(3);
            assertThat(node.rawValueBytes(source).readBytes(3)).containsExactly(5, 6, 7);
            assertThat(node.rawBytes(source).readableBytes()).isEqualTo(6);
        }
    }

    @Test
    void test_node_prefixesNotFollowingEachOther_throwsIllegalArgumentException() {
        List<List<Prefix>> wrong = List.of(
                List.of(LENGTH),
                List.of(LENGTH, TAG),
                List.of(TAG, new Prefix(PrefixKind.LENGTH, 4, 1)),
                List.of(new Prefix(PrefixKind.LENGTH, 2, 7)));
        for (Function<List<Prefix>, FieldNode> factory : NODES) {
            for (List<Prefix> prefixes : wrong) {
                assertThatThrownBy(() -> factory.apply(prefixes)).isInstanceOf(IllegalArgumentException.class);
            }
        }
    }

    @Test
    void test_node_prefixOverTheWholeNode_leavesAnEmptyValue() {
        FieldNode node = NODES.head().apply(List.of(new Prefix(PrefixKind.TAG, 2, 6)));

        assertThat(node.valueOffset()).isEqualTo(8);
        assertThat(node.valueLength()).isZero();
    }

    @Test
    void test_container_prefixesCountAsCovered() {
        StructureNode node = new StructureNode(Option.none(), 2, 6, Option.none(), List.of(DataNode.of(5, 3)),
                FieldSensitivity.none(), Option.none(), List.of(TAG, LENGTH));
        StructureNode childInPrefix = new StructureNode(Option.none(), 2, 6, Option.none(),
                List.of(DataNode.of(4, 4)), FieldSensitivity.none(), Option.none(), List.of(TAG, LENGTH));

        assertThat(node.gaps()).isEmpty();
        assertThat(node.isCoverageComplete()).isTrue();
        assertThat(node.hasChildOverlap()).isFalse();
        assertThat(childInPrefix.hasChildOverlap()).isTrue();
    }

    @Test
    void test_prefixAndPrefixPart_invalidArguments_throw() {
        assertThatThrownBy(() -> new Prefix(null, 0, 1)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new Prefix(PrefixKind.TAG, -1, 1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Prefix(PrefixKind.TAG, 0, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PrefixPart(null, 1)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new PrefixPart(PrefixKind.TAG, 0)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void test_traceNode_valueThatDoesNotFollowThePrefixes_throwsIllegalArgumentException() {
        assertThatThrownBy(() -> traceNode(1, 2, 6)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> traceNode(1, 5, 2)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> traceNode(0, 5, 3)).isInstanceOf(IllegalArgumentException.class);
        assertThat(traceNode(1, 5, 3).valueLength()).isEqualTo(3);
    }

    private static TraceNode traceNode(int occurrence, int valueOffset, int valueLength) {
        return new TraceNode(TraceNodeType.DATA, Option.some("1"), occurrence, Option.none(), 2, 6,
                valueOffset, valueLength, List.of(TAG, LENGTH), "", List.empty());
    }

    @Test
    void test_toString_everyNodeType_showsItsComponentsAndOnlyTheIdOfTheParent() {
        FieldNode sibling = DataNode.leaf(FieldId.numeric(777), 2, 1);
        Option<FieldNode> parent = Option.some(new StructureNode(Option.some(FieldId.numeric(48)), 0, 9, Option.none(),
                List.of(sibling), FieldSensitivity.masked(), Option.some("parentName"), List.empty()));
        List<FieldNode> children = List.of(DataNode.leaf(FieldId.numeric(555), 5, 3));
        Option<FieldId> id = Option.some(FieldId.numeric(39));
        Option<String> name = Option.some("n");
        List<Prefix> prefixes = List.of(TAG);
        FieldSensitivity hidden = FieldSensitivity.hidden();
        Option<DecodedText> text = Option.some(DecodedText.of("4111"));
        List<FieldNode> nodes = List.of(
                new DataNode(id, 2, 6, parent, children, hidden, name, prefixes, text),
                new LengthNode(id, 2, 6, parent, children, hidden, name, prefixes, text),
                new SeparatorNode(id, 2, 6, parent, children, hidden, name, prefixes, text),
                new PaddingNode(id, 2, 6, parent, children, hidden, name, prefixes, text),
                new ChecksumNode(id, 2, 6, parent, children, hidden, name, prefixes, text),
                new StructureNode(id, 2, 6, parent, children, hidden, name, prefixes),
                new UnknownNode(id, 2, 6, parent, children, hidden, name, prefixes));

        for (FieldNode node : nodes) {
            assertThat(node.toString())
                    .startsWith(node.getClass().getSimpleName() + "[id=" + id + ", offset=2, length=6, ")
                    .contains("parentId=Some(" + FieldId.numeric(48) + ")", "" + FieldId.numeric(555), "HIDDEN", "Some(n)",
                            "" + TAG)
                    .doesNotContain("parentName", "777", "4111");
        }
        assertThat(nodes.head().toString()).contains("DecodedText[length=4]");
        assertThat(DataNode.of(0, 1).toString()).contains("id=None", "parentId=None");
    }

    @Test
    void test_decodedText_showsOnlyItsLength() {
        DecodedText text = DecodedText.of("4111111111111111");

        assertThat(text.rawText()).isEqualTo("4111111111111111");
        assertThat(text).hasToString("DecodedText[length=16]");
        assertThat(text).isEqualTo(DecodedText.of("4111111111111111"))
                .hasSameHashCodeAs(DecodedText.of("4111111111111111"))
                .isNotEqualTo(DecodedText.of("4111")).isNotEqualTo("4111111111111111");
        assertThatThrownBy(() -> DecodedText.of(null)).isInstanceOf(NullPointerException.class);
    }
}
