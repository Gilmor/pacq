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

import cz.gil.outcome.Outcome;
import dev.pacq.core.FieldKey;
import dev.pacq.core.Message;
import dev.pacq.core.PacqBuf;
import dev.pacq.core.PacqSpec;
import dev.pacq.core.ParseResult;
import dev.pacq.core.field.FieldNode;
import dev.pacq.core.field.StructureNode;
import dev.pacq.core.layer.Layers;
import io.vavr.control.Option;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Unit tests for {@link FieldNode#effectiveSensitivity()} — the read-time, parent-wins /
 * max-sensitivity resolution walk — and for the
 * deep parent wiring ({@code PacqSpec.wireParent}) that makes the walk reach across
 * {@code childFormat} graft boundaries.
 *
 * <p>Conventions: JUnit 5 + AssertJ; {@code test_<action>_<when>_<expected>} snake_case; AAA
 * layout; no inline comments. In-code byte fixtures only — no {@code .bin} files.
 */
class ParentWinsPropagationTest {

    // -----------------------------------------------------------------------
    // Flat spec fixture — no childFormat nesting
    // -----------------------------------------------------------------------

    interface FlatSpec {}

    private static FlatSpec flatSpecInstance() {
        return new FlatSpec() {};
    }

    private static final FieldKey<FlatSpec, String> FLAT_MASKED = FieldKey.of(1);
    private static final FieldKey<FlatSpec, String> FLAT_PLAIN = FieldKey.of(2);

    private static PacqSpec<FlatSpec> flatSpec() {
        return PacqSpec.<FlatSpec>builder(flatSpecInstance())
                .withField(FLAT_MASKED, Layers.asciiText(2))
                .censor(FieldSensitivity.masked())
                .withField(FLAT_PLAIN, Layers.asciiText(2))
                .build();
    }

    // -----------------------------------------------------------------------
    // Two-level fixture: EnvelopeSpec --childFormat(2)--> InnerSpec
    // -----------------------------------------------------------------------

    interface InnerSpec {}

    private static InnerSpec innerSpecInstance() {
        return new InnerSpec() {};
    }

    private static final FieldKey<InnerSpec, String> INNER_FIELD = FieldKey.of(1);

    private static PacqSpec<InnerSpec> innerSpecDeclaring(FieldSensitivity innerSensitivity) {
        return PacqSpec.<InnerSpec>builder(innerSpecInstance())
                .withField(INNER_FIELD, Layers.numericText(2))
                .censor(innerSensitivity)
                .build();
    }

    interface EnvelopeSpec {}

    private static EnvelopeSpec envelopeSpecInstance() {
        return new EnvelopeSpec() {};
    }

    private static final FieldKey<EnvelopeSpec, Message<InnerSpec>> ENVELOPE_CHILD = FieldKey.of(1);

    private static PacqSpec<EnvelopeSpec> envelopeSpec(
            PacqSpec<InnerSpec> inner, FieldSensitivity envelopeSensitivity) {
        PacqSpec.Builder<EnvelopeSpec> builder = PacqSpec.<EnvelopeSpec>builder(envelopeSpecInstance())
                .withChildFormat(ENVELOPE_CHILD, 2, inner);
        if (envelopeSensitivity != null) {
            builder.censor(envelopeSensitivity);
        }
        return builder.build();
    }

    private static byte[] envelopePayload() {
        return "42".getBytes(StandardCharsets.US_ASCII);
    }

    // -----------------------------------------------------------------------
    // Self-similar N-level chain: ChainSpec --childFormat--> ChainSpec --> ... --> leaf
    // -----------------------------------------------------------------------

    interface ChainSpec {}

    private static ChainSpec chainSpecInstance() {
        return new ChainSpec() {};
    }

    private static final FieldKey<ChainSpec, String> CHAIN_VAL = FieldKey.of(1);
    private static final FieldKey<ChainSpec, Message<ChainSpec>> CHAIN_CHILD = FieldKey.of(2);

    private static PacqSpec<ChainSpec> buildChain(int levels, FieldSensitivity outermostSensitivity) {
        PacqSpec<ChainSpec> current = PacqSpec.<ChainSpec>builder(chainSpecInstance())
                .withField(CHAIN_VAL, Layers.numericText(2))
                .build();

        int width = 2;
        for (int i = 1; i < levels; i++) {
            PacqSpec.Builder<ChainSpec> builder = PacqSpec.<ChainSpec>builder(chainSpecInstance())
                    .withField(CHAIN_VAL, Layers.numericText(2))
                    .withChildFormat(CHAIN_CHILD, width, current);
            if (i == levels - 1) {
                builder.censor(outermostSensitivity);
            }
            current = builder.build();
            width = 2 + width;
        }
        return current;
    }

    private static byte[] chainPayload(int levels) {
        byte[] result = new byte[levels * 2];
        for (int i = 0; i < levels; i++) {
            byte digit = (byte) ('0' + (i % 10));
            result[i * 2] = digit;
            result[i * 2 + 1] = digit;
        }
        return result;
    }

    private static FieldNode deepestLeafNode(FieldNode root, int levels) {
        FieldNode current = root;
        for (int i = 1; i < levels; i++) {
            current = current.children().get(1);
        }
        return current.children().get(0);
    }

    private static void assertCoverageCompleteRecursively(FieldNode node) {
        assertThat(node.isCoverageComplete()).isTrue();
        for (FieldNode child : node.children()) {
            assertCoverageCompleteRecursively(child);
        }
    }

    // -----------------------------------------------------------------------
    // Outer fixture wrapping the EnvelopeSpec as a childFormat field, followed by a field that
    // is made to fail — exercises the failure/partial-tree parent wiring.
    // -----------------------------------------------------------------------

    interface OuterSpec {}

    private static OuterSpec outerSpecInstance() {
        return new OuterSpec() {};
    }

    private static final FieldKey<OuterSpec, Message<EnvelopeSpec>> OUTER_ENVELOPE = FieldKey.of(1);
    private static final FieldKey<OuterSpec, String> OUTER_TRAILING = FieldKey.of(2);

    private static PacqSpec<OuterSpec> outerSpecWithTrailingFailure(PacqSpec<EnvelopeSpec> envelope) {
        return PacqSpec.<OuterSpec>builder(outerSpecInstance())
                .withChildFormat(OUTER_ENVELOPE, 2, envelope)
                .withField(OUTER_TRAILING, Layers.numericText(2))
                .build();
    }

    // -----------------------------------------------------------------------
    // Flat spec: own declaration, no ancestors
    // -----------------------------------------------------------------------

    @Test
    void test_effectiveSensitivity_flatMaskedFieldUnderNoneRoot_returnsMasked() {
        PacqSpec<FlatSpec> spec = flatSpec();
        ParseResult<FlatSpec> result = spec.parse(PacqBuf.wrap("ABCD".getBytes(StandardCharsets.US_ASCII)));

        FieldNode maskedField = result.rootNode().children().get(0);

        assertThat(maskedField.effectiveSensitivity()).isEqualTo(FieldSensitivity.masked());
    }

    @Test
    void test_effectiveSensitivity_flatUndeclaredFieldUnderNoneRoot_returnsNone() {
        PacqSpec<FlatSpec> spec = flatSpec();
        ParseResult<FlatSpec> result = spec.parse(PacqBuf.wrap("ABCD".getBytes(StandardCharsets.US_ASCII)));

        FieldNode plainField = result.rootNode().children().get(1);

        assertThat(plainField.effectiveSensitivity()).isEqualTo(FieldSensitivity.none());
        assertThat(plainField.effectiveSensitivity()).isNotNull();
    }

    // -----------------------------------------------------------------------
    // Parent-wins core case: HIDDEN envelope overrides an own NONE declaration
    // -----------------------------------------------------------------------

    @Test
    void test_effectiveSensitivity_nestedNoneUnderHiddenEnvelope_resolvesHiddenWhileOwnSensitivityStaysNone() {
        PacqSpec<InnerSpec> inner = innerSpecDeclaring(FieldSensitivity.none());
        PacqSpec<EnvelopeSpec> spec = envelopeSpec(inner, FieldSensitivity.hidden());

        ParseResult<EnvelopeSpec> result = spec.parse(PacqBuf.wrap(envelopePayload()));

        FieldNode envelope = result.rootNode().children().get(0);
        FieldNode nestedField = envelope.children().get(0);

        assertThat(nestedField.sensitivity()).isEqualTo(FieldSensitivity.none());
        assertThat(nestedField.effectiveSensitivity()).isEqualTo(FieldSensitivity.hidden());
    }

    // -----------------------------------------------------------------------
    // Cross-boundary depth: deep wiring reaches several levels down
    // -----------------------------------------------------------------------

    @Test
    void test_effectiveSensitivity_crossBoundaryDeepLeafUnderHiddenOutermostEnvelope_resolvesHidden() {
        int levels = 5;
        PacqSpec<ChainSpec> spec = buildChain(levels, FieldSensitivity.hidden());
        byte[] payload = chainPayload(levels);

        ParseResult<ChainSpec> result = spec.parse(PacqBuf.wrap(payload));

        assertThat(result.isSuccess()).isTrue();
        FieldNode leaf = deepestLeafNode(result.rootNode(), levels);

        assertThat(leaf.sensitivity()).isEqualTo(FieldSensitivity.none());
        assertThat(leaf.effectiveSensitivity()).isEqualTo(FieldSensitivity.hidden());
    }

    @Test
    void test_effectiveSensitivity_crossBoundaryDeepLeaf_parentChainReachesRootStructureNode() {
        int levels = 5;
        PacqSpec<ChainSpec> spec = buildChain(levels, FieldSensitivity.hidden());
        byte[] payload = chainPayload(levels);

        ParseResult<ChainSpec> result = spec.parse(PacqBuf.wrap(payload));
        FieldNode root = result.rootNode();
        FieldNode leaf = deepestLeafNode(root, levels);

        int hops = 0;
        FieldNode terminal = leaf;
        Option<FieldNode> cursor = leaf.parent();
        while (cursor.isDefined()) {
            terminal = cursor.get();
            cursor = terminal.parent();
            hops++;
        }

        assertThat(terminal).isInstanceOf(StructureNode.class);
        assertThat(terminal.offset()).isEqualTo(root.offset());
        assertThat(terminal.length()).isEqualTo(root.length());
        assertThat(hops).isGreaterThanOrEqualTo(levels - 1);
        assertCoverageCompleteRecursively(root);
    }

    // -----------------------------------------------------------------------
    // Own declaration wins when it is the strongest level in the chain
    // -----------------------------------------------------------------------

    @Test
    void test_effectiveSensitivity_nestedMaskedUnderOnlyNoneAncestors_resolvesMasked() {
        PacqSpec<InnerSpec> inner = innerSpecDeclaring(FieldSensitivity.masked());
        PacqSpec<EnvelopeSpec> spec = envelopeSpec(inner, null);

        ParseResult<EnvelopeSpec> result = spec.parse(PacqBuf.wrap(envelopePayload()));

        FieldNode envelope = result.rootNode().children().get(0);
        FieldNode nestedField = envelope.children().get(0);

        assertThat(envelope.effectiveSensitivity()).isEqualTo(FieldSensitivity.none());
        assertThat(nestedField.effectiveSensitivity()).isEqualTo(FieldSensitivity.masked());
    }

    // -----------------------------------------------------------------------
    // Severity / tie behavior
    // -----------------------------------------------------------------------

    @Test
    void test_effectiveSensitivity_severityRankOrdering_isNoneLessThanMaskedLessThanCustomLessThanHidden() {
        assertThat(FieldSensitivity.severityRank(FieldSensitivity.none()))
                .isLessThan(FieldSensitivity.severityRank(FieldSensitivity.masked()));
        assertThat(FieldSensitivity.severityRank(FieldSensitivity.masked()))
                .isLessThan(FieldSensitivity.severityRank(FieldSensitivity.custom(buf -> buf)));
        assertThat(FieldSensitivity.severityRank(FieldSensitivity.custom(buf -> buf)))
                .isLessThan(FieldSensitivity.severityRank(FieldSensitivity.hidden()));
    }

    @Test
    void test_effectiveSensitivity_ancestorMaskedDescendantNone_resolvesMasked() {
        PacqSpec<InnerSpec> inner = innerSpecDeclaring(FieldSensitivity.none());
        PacqSpec<EnvelopeSpec> spec = envelopeSpec(inner, FieldSensitivity.masked());

        ParseResult<EnvelopeSpec> result = spec.parse(PacqBuf.wrap(envelopePayload()));

        FieldNode envelope = result.rootNode().children().get(0);
        FieldNode nestedField = envelope.children().get(0);

        assertThat(nestedField.effectiveSensitivity()).isEqualTo(FieldSensitivity.masked());
    }

    @Test
    void test_effectiveSensitivity_ancestorNoneDescendantHidden_resolvesHidden() {
        PacqSpec<InnerSpec> inner = innerSpecDeclaring(FieldSensitivity.hidden());
        PacqSpec<EnvelopeSpec> spec = envelopeSpec(inner, null);

        ParseResult<EnvelopeSpec> result = spec.parse(PacqBuf.wrap(envelopePayload()));

        FieldNode envelope = result.rootNode().children().get(0);
        FieldNode nestedField = envelope.children().get(0);

        assertThat(nestedField.effectiveSensitivity()).isEqualTo(FieldSensitivity.hidden());
    }

    @Test
    void test_effectiveSensitivity_customAncestorOverNoneDescendant_returnsAncestorCustomInstanceWithHandler() {
        Function<PacqBuf, PacqBuf> ancestorHandler = buf -> buf;
        FieldSensitivity ancestorCustom = FieldSensitivity.custom(ancestorHandler);
        PacqSpec<InnerSpec> inner = innerSpecDeclaring(FieldSensitivity.none());
        PacqSpec<EnvelopeSpec> spec = envelopeSpec(inner, ancestorCustom);

        ParseResult<EnvelopeSpec> result = spec.parse(PacqBuf.wrap(envelopePayload()));

        FieldNode envelope = result.rootNode().children().get(0);
        FieldNode nestedField = envelope.children().get(0);
        FieldSensitivity resolved = nestedField.effectiveSensitivity();

        assertThat(resolved).isInstanceOf(FieldSensitivity.Custom.class);
        assertThat(((FieldSensitivity.Custom) resolved).handler()).isSameAs(ancestorHandler);
        assertThat(resolved).isSameAs(ancestorCustom);
    }

    @Test
    void test_effectiveSensitivity_customOverCustomTie_ancestorInstanceWins() {
        Function<PacqBuf, PacqBuf> ancestorHandler = buf -> buf;
        Function<PacqBuf, PacqBuf> descendantHandler = buf -> buf;
        FieldSensitivity ancestorCustom = FieldSensitivity.custom(ancestorHandler);
        FieldSensitivity descendantCustom = FieldSensitivity.custom(descendantHandler);
        PacqSpec<InnerSpec> inner = innerSpecDeclaring(descendantCustom);
        PacqSpec<EnvelopeSpec> spec = envelopeSpec(inner, ancestorCustom);

        ParseResult<EnvelopeSpec> result = spec.parse(PacqBuf.wrap(envelopePayload()));

        FieldNode envelope = result.rootNode().children().get(0);
        FieldNode nestedField = envelope.children().get(0);

        assertThat(nestedField.sensitivity()).isSameAs(descendantCustom);
        assertThat(nestedField.effectiveSensitivity()).isSameAs(ancestorCustom);
    }

    // -----------------------------------------------------------------------
    // Regression: deep wiring does not change offsets/lengths/ids/coverage/bytes
    // -----------------------------------------------------------------------

    @Test
    void test_effectiveSensitivity_deepWiringPass_doesNotChangeOffsetsLengthsIdsOrCoverage() {
        PacqSpec<FlatSpec> spec = flatSpec();
        ParseResult<FlatSpec> result = spec.parse(PacqBuf.wrap("ABCD".getBytes(StandardCharsets.US_ASCII)));

        FieldNode root = result.rootNode();
        assertThat(root.isCoverageComplete()).isTrue();
        assertThat(root.hasChildOverlap()).isFalse();
        assertThat(root.offset()).isZero();
        assertThat(root.length()).isEqualTo(4);

        FieldNode first = root.children().get(0);
        FieldNode second = root.children().get(1);
        assertThat(first.id()).isEqualTo(Option.some(FLAT_MASKED.id()));
        assertThat(first.offset()).isZero();
        assertThat(first.length()).isEqualTo(2);
        assertThat(second.id()).isEqualTo(Option.some(FLAT_PLAIN.id()));
        assertThat(second.offset()).isEqualTo(2);
        assertThat(second.length()).isEqualTo(2);
    }

    @Test
    void test_effectiveSensitivity_deepWiringPass_childFormatSubtreeStillReproducesOriginalBytes() {
        PacqSpec<InnerSpec> inner = innerSpecDeclaring(FieldSensitivity.masked());
        PacqSpec<EnvelopeSpec> spec = envelopeSpec(inner, FieldSensitivity.hidden());
        byte[] original = envelopePayload();

        ParseResult<EnvelopeSpec> parsed = spec.parse(PacqBuf.wrap(original));
        Outcome<byte[]> serialized = spec.serialize(parsed.message().get());

        assertThat(serialized.isSuccess()).isTrue();
        assertThat(serialized.get()).isEqualTo(original);
        assertCoverageCompleteRecursively(parsed.rootNode());
    }

    // -----------------------------------------------------------------------
    // Failure/partial-tree parent wiring
    // -----------------------------------------------------------------------

    @Test
    void test_effectiveSensitivity_failureTreePartialNodeNestedUnderHiddenEnvelope_resolvesHidden() {
        PacqSpec<InnerSpec> inner = innerSpecDeclaring(FieldSensitivity.none());
        PacqSpec<EnvelopeSpec> envelope = envelopeSpec(inner, FieldSensitivity.hidden());
        PacqSpec<OuterSpec> spec = outerSpecWithTrailingFailure(envelope);
        byte[] payload = "42XY".getBytes(StandardCharsets.US_ASCII);

        ParseResult<OuterSpec> result = spec.parse(PacqBuf.wrap(payload));

        assertThat(result.isFailure()).isTrue();
        FieldNode partialRoot = result.rootNode();
        FieldNode envelopeRoot = partialRoot.children().get(0);
        FieldNode hiddenEnvelope = envelopeRoot.children().get(0);
        FieldNode nestedField = hiddenEnvelope.children().get(0);

        assertThat(hiddenEnvelope.sensitivity()).isEqualTo(FieldSensitivity.hidden());
        assertThat(nestedField.sensitivity()).isEqualTo(FieldSensitivity.none());
        assertThat(nestedField.effectiveSensitivity()).isEqualTo(FieldSensitivity.hidden());
    }
}
