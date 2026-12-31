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

import cz.gil.outcome.Outcome;
import dev.pacq.core.field.FieldNode;
import dev.pacq.core.field.StructureNode;
import dev.pacq.core.field.UnknownNode;
import dev.pacq.core.layer.Layers;
import dev.pacq.core.outcome.ParseError;
import dev.pacq.core.outcome.SerializationError;
import dev.pacq.core.trace.AsciiArtExporter;
import dev.pacq.core.trace.Trace;
import io.vavr.control.Option;
import org.assertj.vavr.api.VavrAssertions;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Unit tests for {@code childFormat} recursive nesting: {@link PacqSpec.Builder#withChildFormat}
 * / {@link PacqSpec.Builder#withDepthLimit}, the recursive parse graft/re-base path, descending
 * {@link Message#navigate(FieldId...)}, and the recursive {@link PacqSpec#serialize(Message)}
 * path.
 *
 * <p>Conventions: JUnit 5 + AssertJ; {@code test_<action>_<when>_<expected>} snake_case;
 * AAA layout; no inline comments. In-code byte fixtures only — no {@code .bin} files.
 */
class PacqSpecChildFormatTest {

    // -----------------------------------------------------------------------
    // Two-level fixture: ParentSpec --childFormat(4)--> ChildSpec
    // -----------------------------------------------------------------------

    interface ChildSpec {}

    private static ChildSpec childSpecInstance() {
        return new ChildSpec() {};
    }

    private static final FieldKey<ChildSpec, String> CHILD_NUM = FieldKey.of(1);
    private static final FieldKey<ChildSpec, String> CHILD_ASCII = FieldKey.of(2);

    private static PacqSpec<ChildSpec> childSpec() {
        return PacqSpec.<ChildSpec>builder(childSpecInstance())
                .withField(CHILD_NUM, Layers.numericText(2))
                .withField(CHILD_ASCII, Layers.asciiText(2))
                .build();
    }

    interface ParentSpec {}

    private static ParentSpec parentSpecInstance() {
        return new ParentSpec() {};
    }

    private static final FieldKey<ParentSpec, String> PARENT_PREFIX = FieldKey.of(1);
    private static final FieldKey<ParentSpec, Message<ChildSpec>> PARENT_CHILD = FieldKey.of(2);

    private static PacqSpec<ParentSpec> parentSpec() {
        return PacqSpec.<ParentSpec>builder(parentSpecInstance())
                .withField(PARENT_PREFIX, Layers.asciiText(2))
                .withChildFormat(PARENT_CHILD, 4, childSpec())
                .build();
    }

    private static byte[] parentPayload() {
        return "PX42AB".getBytes(StandardCharsets.US_ASCII);
    }

    private static byte[] parentPayloadWithBadChildDigit() {
        return "PX4XAB".getBytes(StandardCharsets.US_ASCII);
    }

    // -----------------------------------------------------------------------
    // Self-similar N-level chain: ChainSpec --childFormat--> ChainSpec --> ... --> leaf
    // -----------------------------------------------------------------------

    interface ChainSpec {}

    private static ChainSpec chainSpec() {
        return new ChainSpec() {};
    }

    private static final FieldKey<ChainSpec, String> CHAIN_VAL = FieldKey.of(1);
    private static final FieldKey<ChainSpec, Message<ChainSpec>> CHAIN_CHILD = FieldKey.of(2);

    private static PacqSpec<ChainSpec> buildChain(int levels) {
        return buildChain(levels, null);
    }

    private static PacqSpec<ChainSpec> buildChain(int levels, Integer depthLimit) {
        PacqSpec.Builder<ChainSpec> leafBuilder = PacqSpec.<ChainSpec>builder(chainSpec())
                .withField(CHAIN_VAL, Layers.numericText(2));
        if (depthLimit != null) {
            leafBuilder.withDepthLimit(depthLimit);
        }
        PacqSpec<ChainSpec> current = leafBuilder.build();

        int width = 2;
        for (int i = 1; i < levels; i++) {
            PacqSpec.Builder<ChainSpec> builder = PacqSpec.<ChainSpec>builder(chainSpec())
                    .withField(CHAIN_VAL, Layers.numericText(2))
                    .withChildFormat(CHAIN_CHILD, width, current);
            if (depthLimit != null) {
                builder.withDepthLimit(depthLimit);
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

    private static FieldId[] chainLeafPath(int levels) {
        FieldId[] path = new FieldId[levels];
        for (int i = 0; i < levels - 1; i++) {
            path[i] = CHAIN_CHILD.id();
        }
        path[levels - 1] = CHAIN_VAL.id();
        return path;
    }

    private static void assertCoverageCompleteRecursively(FieldNode node) {
        assertThat(node.isCoverageComplete()).isTrue();
        for (FieldNode child : node.children()) {
            assertCoverageCompleteRecursively(child);
        }
    }

    // -----------------------------------------------------------------------
    // Graft: subtree StructureNode carrying the fieldId
    // -----------------------------------------------------------------------

    @Test
    void test_withChildFormat_happyPath_graftsSubtreeWithFieldIdAndCoverageComplete() {
        PacqSpec<ParentSpec> spec = parentSpec();
        PacqBuf buf = PacqBuf.wrap(parentPayload());

        ParseResult<ParentSpec> result = spec.parse(buf);

        assertThat(result.isSuccess()).isTrue();
        FieldNode root = result.rootNode();
        assertThat(root.isCoverageComplete()).isTrue();
        assertThat(root.children()).hasSize(2);

        FieldNode grafted = root.children().get(1);
        assertThat(grafted).isInstanceOf(StructureNode.class);
        VavrAssertions.assertThat(grafted.id()).contains(PARENT_CHILD.id());
        assertThat(grafted.offset()).isEqualTo(2);
        assertThat(grafted.length()).isEqualTo(4);
        assertThat(grafted.isCoverageComplete()).isTrue();

        assertThat(grafted.children()).hasSize(2);
        assertThat(grafted.children().get(0).offset()).isEqualTo(2);
        assertThat(grafted.children().get(1).offset()).isEqualTo(4);
    }

    // -----------------------------------------------------------------------
    // Nested access: get / navigate / flatMap across the boundary
    // -----------------------------------------------------------------------

    @Test
    void test_parse_childFormat_nestedAccessGetNavigateFlatMap_resolvesAcrossBoundary() {
        PacqSpec<ParentSpec> spec = parentSpec();
        PacqBuf buf = PacqBuf.wrap(parentPayload());

        ParseResult<ParentSpec> result = spec.parse(buf);
        Message<ParentSpec> message = result.message().get();

        Option<Message<ChildSpec>> nested = message.get(PARENT_CHILD);
        assertThat(nested.isDefined()).isTrue();
        VavrAssertions.assertThat(nested.get().get(CHILD_NUM)).contains("42");

        Option<Object> navigated = message.navigate(PARENT_CHILD.id(), CHILD_NUM.id());
        VavrAssertions.assertThat(navigated).contains("42");

        Option<String> flatMapped = message.get(PARENT_CHILD).flatMap(c -> c.get(CHILD_NUM));
        VavrAssertions.assertThat(flatMapped).contains("42");
    }

    @Test
    void test_navigate_unresolvableIntermediateSegment_returnsNoneWithoutThrowing() {
        PacqSpec<ParentSpec> spec = parentSpec();
        ParseResult<ParentSpec> result = spec.parse(PacqBuf.wrap(parentPayload()));
        Message<ParentSpec> message = result.message().get();

        Option<Object> navigated = message.navigate(PARENT_PREFIX.id(), CHILD_NUM.id());

        assertThat(navigated.isEmpty()).isTrue();
    }

    // -----------------------------------------------------------------------
    // Arbitrary depth, no depth-specific code paths
    // -----------------------------------------------------------------------

    @Test
    void test_parse_fiveLevelChain_reachesDeepestLeafAndEveryLevelCoverageComplete() {
        int levels = 5;
        PacqSpec<ChainSpec> spec = buildChain(levels);
        byte[] payload = chainPayload(levels);

        ParseResult<ChainSpec> result = spec.parse(PacqBuf.wrap(payload));

        assertThat(result.isSuccess()).isTrue();
        assertCoverageCompleteRecursively(result.rootNode());

        Message<ChainSpec> level = result.message().get();
        for (int i = 0; i < levels - 1; i++) {
            Option<Message<ChainSpec>> child = level.get(CHAIN_CHILD);
            assertThat(child.isDefined()).isTrue();
            level = child.get();
        }
        VavrAssertions.assertThat(level.get(CHAIN_VAL)).contains("44");

        Option<Object> navigated = result.message().get().navigate(chainLeafPath(levels));
        VavrAssertions.assertThat(navigated).contains("44");
    }

    // -----------------------------------------------------------------------
    // Depth limit
    // -----------------------------------------------------------------------

    @Test
    void test_parse_chainDepthEqualsLimit_succeeds() {
        PacqSpec<ChainSpec> spec = buildChain(3, 3);
        byte[] payload = chainPayload(3);

        ParseResult<ChainSpec> result = spec.parse(PacqBuf.wrap(payload));

        assertThat(result.isSuccess()).isTrue();
        assertCoverageCompleteRecursively(result.rootNode());
        VavrAssertions.assertThat(result.message().get().navigate(chainLeafPath(3))).contains("22");
    }

    @Test
    void test_parse_chainDepthExceedsLimit_failsWithRecursionLimitTokenPropagated() {
        PacqSpec<ChainSpec> spec = buildChain(4, 3);
        byte[] payload = chainPayload(4);

        ParseResult<ChainSpec> result = spec.parse(PacqBuf.wrap(payload));

        assertThat(result.isFailure()).isTrue();
        assertThat(result.error().get().message()).contains("RECURSION_LIMIT_EXCEEDED");
        assertThat(result.rootNode()).isNotNull();
        assertThatCode(() -> spec.parse(PacqBuf.wrap(payload))).doesNotThrowAnyException();
    }

    @Test
    void test_parse_depthLimitOne_failsImmediatelyWithRecursionLimitExceededToken() {
        PacqSpec<ParentSpec> spec = PacqSpec.<ParentSpec>builder(parentSpecInstance())
                .withField(PARENT_PREFIX, Layers.asciiText(2))
                .withChildFormat(PARENT_CHILD, 4, childSpec())
                .withDepthLimit(1)
                .build();

        ParseResult<ParentSpec> result = spec.parse(PacqBuf.wrap(parentPayload()));

        assertThat(result.isFailure()).isTrue();
        ParseError error = result.error().get();
        assertThat(error.expected()).isEqualTo("RECURSION_LIMIT_EXCEEDED");
        assertThat(error.message()).contains("RECURSION_LIMIT_EXCEEDED");
        assertThat(result.rootNode().children()).hasSize(2);
        assertThat(result.rootNode().children().last()).isInstanceOf(UnknownNode.class);
    }

    @Test
    void test_withDepthLimit_default_admitsFiveLevelChain() {
        PacqSpec<ChainSpec> spec = buildChain(5);
        byte[] payload = chainPayload(5);

        ParseResult<ChainSpec> result = spec.parse(PacqBuf.wrap(payload));

        assertThat(result.isSuccess()).isTrue();
    }

    // -----------------------------------------------------------------------
    // Child parse failure composes into parent causes()
    // -----------------------------------------------------------------------

    @Test
    void test_parse_childParseFailure_composesCausesWithRebasedOffsetAndKeepsSiblingsAddressable() {
        PacqSpec<ParentSpec> spec = parentSpec();
        PacqBuf buf = PacqBuf.wrap(parentPayloadWithBadChildDigit());

        ParseResult<ParentSpec> result = spec.parse(buf);

        assertThat(result.isFailure()).isTrue();
        ParseError error = result.error().get();
        assertThat(error.causes()).hasSize(1);
        ParseError childCause = (ParseError) error.causes().head();
        assertThat(childCause.byteOffset()).isEqualTo(3);

        FieldNode root = result.rootNode();
        assertThat(root.children()).hasSize(2);
        VavrAssertions.assertThat(root.children().get(0).id()).contains(PARENT_PREFIX.id());
        assertThat(root.children().get(0).offset()).isZero();
        assertThat(root.children().get(0).length()).isEqualTo(2);
    }

    @Test
    void test_parse_truncatedChildFormatInput_doesNotThrowAndFailsAsDataError() {
        PacqSpec<ParentSpec> spec = parentSpec();
        byte[] truncated = "PX423".getBytes(StandardCharsets.US_ASCII);

        ParseResult<ParentSpec> result = spec.parse(PacqBuf.wrap(truncated));

        assertThat(result.isFailure()).isTrue();
        ParseError error = result.error().get();
        assertThat(error.byteOffset()).isEqualTo(2);
        assertThat(result.rootNode().children()).hasSize(2);
        assertThat(result.rootNode().children().last()).isInstanceOf(UnknownNode.class);
        assertThatCode(() -> spec.parse(PacqBuf.wrap(truncated))).doesNotThrowAnyException();
    }

    interface Level1Spec {}

    interface Level2Spec {}

    interface Level3Spec {}

    interface Level4Spec {}

    @Test
    void test_parse_failureThreeChildFormatsDeep_reportsAbsoluteOffsetAtEveryCauseLevel() {
        PacqSpec<Level4Spec> level4 = PacqSpec.<Level4Spec>builder(new Level4Spec() {})
                .withField(FieldKey.<Level4Spec, String>of(1), Layers.numericText(4))
                .build();
        PacqSpec<Level3Spec> level3 = PacqSpec.<Level3Spec>builder(new Level3Spec() {})
                .withField(FieldKey.<Level3Spec, String>of(1), Layers.asciiText(2))
                .withChildFormat(FieldKey.<Level3Spec, Message<Level4Spec>>of(2), 4, level4)
                .build();
        PacqSpec<Level2Spec> level2 = PacqSpec.<Level2Spec>builder(new Level2Spec() {})
                .withField(FieldKey.<Level2Spec, String>of(1), Layers.asciiText(3))
                .withChildFormat(FieldKey.<Level2Spec, Message<Level3Spec>>of(2), 6, level3)
                .build();
        PacqSpec<Level1Spec> level1 = PacqSpec.<Level1Spec>builder(new Level1Spec() {})
                .withField(FieldKey.<Level1Spec, String>of(1), Layers.asciiText(5))
                .withChildFormat(FieldKey.<Level1Spec, Message<Level2Spec>>of(2), 9, level2)
                .build();
        byte[] wire = "AAAAABBBCC123X".getBytes(StandardCharsets.US_ASCII);

        ParseError error = level1.parse(PacqBuf.wrap(wire)).error().get();

        java.util.List<Integer> offsets = new ArrayList<>();
        ParseError innermost = error;
        offsets.add(innermost.byteOffset());
        while (innermost.causes().nonEmpty()) {
            innermost = (ParseError) innermost.causes().head();
            offsets.add(innermost.byteOffset());
        }
        assertThat(offsets).containsExactly(5, 8, 10, 13);
        assertThat(error.deepest()).isSameAs(innermost);
        assertThat(innermost.message()).startsWith("Parse error at byte 13:");
        assertThat(error.message()).contains("Parse error at byte 13:").doesNotContain("at byte 3:");
    }

    // -----------------------------------------------------------------------
    // Byte-identity through nesting
    // -----------------------------------------------------------------------

    @Test
    void test_serialize_fullyCoveredNestedParse_reproducesOriginalBytes() {
        PacqSpec<ParentSpec> spec = parentSpec();
        byte[] original = parentPayload();
        ParseResult<ParentSpec> parsed = spec.parse(PacqBuf.wrap(original));

        Outcome<byte[]> serialized = spec.serialize(parsed.message().get());

        assertThat(serialized.isSuccess()).isTrue();
        assertThat(serialized.get()).isEqualTo(original);
    }

    @Test
    void test_serialize_threeLevelFixture_reproducesOriginalBytes() {
        PacqSpec<ChainSpec> spec = buildChain(3);
        byte[] original = chainPayload(3);
        ParseResult<ChainSpec> parsed = spec.parse(PacqBuf.wrap(original));

        Outcome<byte[]> serialized = spec.serialize(parsed.message().get());

        assertThat(serialized.isSuccess()).isTrue();
        assertThat(serialized.get()).isEqualTo(original);
    }

    // -----------------------------------------------------------------------
    // Modify nested field → serialize → re-parse
    // -----------------------------------------------------------------------

    @Test
    void test_modifyNestedField_serializeThenReparse_preservesChangeAndStaysCoverageComplete() {
        PacqSpec<ParentSpec> spec = parentSpec();
        ParseResult<ParentSpec> parsed = spec.parse(PacqBuf.wrap(parentPayload()));
        Message<ParentSpec> original = parsed.message().get();
        Message<ChildSpec> originalChild = original.get(PARENT_CHILD).get();

        Message<ChildSpec> newChild = originalChild.with(CHILD_NUM, "99");
        Message<ParentSpec> modified = original.with(PARENT_CHILD, newChild);

        Outcome<byte[]> serialized = spec.serialize(modified);
        assertThat(serialized.isSuccess()).isTrue();

        ParseResult<ParentSpec> reparsed = spec.parse(PacqBuf.wrap(serialized.get()));

        assertThat(reparsed.isSuccess()).isTrue();
        Message<ParentSpec> reparsedMessage = reparsed.message().get();
        VavrAssertions.assertThat(
                reparsedMessage.get(PARENT_CHILD).flatMap(c -> c.get(CHILD_NUM))).contains("99");
        assertThat(reparsed.rootNode().isCoverageComplete()).isTrue();
    }

    // -----------------------------------------------------------------------
    // Never-throw + programmer errors
    // -----------------------------------------------------------------------

    @Test
    void test_serialize_absentChildFormatField_returnsFailure() {
        PacqSpec<ParentSpec> spec = parentSpec();
        Message<ParentSpec> message = MessageBuilder.forSpec(parentSpecInstance())
                .withField(PARENT_PREFIX, "PX")
                .build();

        Outcome<byte[]> result = spec.serialize(message);

        assertThat(result.isFailure()).isTrue();
        SerializationError error = (SerializationError) ((Outcome.Failure<byte[]>) result).cause();
        assertThat(error.message()).contains(PARENT_CHILD.id().asText());
    }

    @Test
    void test_serialize_nestedSerializeFailure_returnsFailureNamingChildCause() {
        PacqSpec<ParentSpec> spec = parentSpec();
        Message<ChildSpec> incompleteChild = MessageBuilder.forSpec(childSpecInstance())
                .withField(CHILD_NUM, "42")
                .build();
        Message<ParentSpec> message = MessageBuilder.forSpec(parentSpecInstance())
                .withField(PARENT_PREFIX, "PX")
                .withField(PARENT_CHILD, incompleteChild)
                .build();

        Outcome<byte[]> result = spec.serialize(message);

        assertThat(result.isFailure()).isTrue();
        SerializationError error = (SerializationError) ((Outcome.Failure<byte[]>) result).cause();
        assertThat(error.message()).contains("childFormat field");
        assertThat(error.message()).contains("has no value in the message");
    }

    @Test
    void test_withChildFormat_withNullKey_throwsNullPointerException() {
        assertThatThrownBy(() -> PacqSpec.<ParentSpec>builder(parentSpecInstance())
                        .withChildFormat(null, 4, childSpec()))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("key");
    }

    @Test
    void test_withChildFormat_withNullChildSpec_throwsNullPointerException() {
        assertThatThrownBy(() -> PacqSpec.<ParentSpec>builder(parentSpecInstance())
                        .withChildFormat(PARENT_CHILD, 4, null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("childSpec");
    }

    @Test
    void test_withChildFormat_withNegativeByteLength_throwsIllegalArgumentException() {
        assertThatThrownBy(() -> PacqSpec.<ParentSpec>builder(parentSpecInstance())
                        .withChildFormat(PARENT_CHILD, -1, childSpec()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("byteLength");
    }

    @Test
    void test_withDepthLimit_withZero_throwsIllegalArgumentException() {
        assertThatThrownBy(() -> PacqSpec.<ParentSpec>builder(parentSpecInstance())
                        .withDepthLimit(0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("depthLimit");
    }

    // -----------------------------------------------------------------------
    // Thread safety: same nested PacqSpec parsed AND serialized on N threads
    // -----------------------------------------------------------------------

    @Test
    void test_parseAndSerialize_concurrentOnSameNestedSpec_allThreadsByteIdentical() throws Exception {
        PacqSpec<ParentSpec> spec = parentSpec();
        int threadCount = 12;
        ExecutorService pool = Executors.newFixedThreadPool(threadCount);
        CountDownLatch startLatch = new CountDownLatch(1);

        java.util.List<Future<byte[]>> results = new ArrayList<>(threadCount);

        for (int t = 0; t < threadCount; t++) {
            final int threadIdx = t;
            Future<byte[]> future = pool.submit(() -> {
                startLatch.await();
                byte[] payload = parentPayload();
                byte digit = (byte) ('0' + (threadIdx % 10));
                payload[2] = digit;
                payload[3] = digit;
                ParseResult<ParentSpec> parsed = spec.parse(PacqBuf.wrap(payload));
                Outcome<byte[]> serialized = spec.serialize(parsed.message().get());
                return serialized.get();
            });
            results.add(future);
        }

        startLatch.countDown();
        pool.shutdown();

        for (int t = 0; t < threadCount; t++) {
            byte[] expected = parentPayload();
            byte digit = (byte) ('0' + (t % 10));
            expected[2] = digit;
            expected[3] = digit;
            assertThat(results.get(t).get())
                    .as("Thread %d should reproduce its own distinct input", t)
                    .isEqualTo(expected);
        }
    }

    // -----------------------------------------------------------------------
    // The depth limit holds for serialize as it does for parse
    // -----------------------------------------------------------------------

    /** The message {@link #chainPayload} parses to, built by hand. */
    private static Message<ChainSpec> chainMessage(int levels) {
        Message<ChainSpec> message = MessageBuilder.forSpec(chainSpec()).build();
        for (int i = levels - 1; i >= 0; i--) {
            String value = String.valueOf(i % 10).repeat(2);
            MessageBuilder<ChainSpec> builder = MessageBuilder.forSpec(chainSpec()).withField(CHAIN_VAL, value);
            message = i == levels - 1 ? builder.build() : builder.withField(CHAIN_CHILD, message).build();
        }
        return message;
    }

    @Test
    void test_serialize_everyDepthAroundALimit_isWrittenExactlyWhenItIsRead() {
        for (int limit = 1; limit <= 5; limit++) {
            for (int levels = 1; levels <= limit + 2; levels++) {
                PacqSpec<ChainSpec> spec = buildChain(levels, limit);

                Outcome<byte[]> written = spec.serialize(chainMessage(levels));

                assertThat(written.isSuccess()).as("%d levels, limit %d", levels, limit).isEqualTo(levels <= limit);
                assertThat(spec.parse(PacqBuf.wrap(chainPayload(levels))).isSuccess())
                        .as("%d levels, limit %d", levels, limit).isEqualTo(levels <= limit);
                if (written.isSuccess()) {
                    assertThat(written.get()).isEqualTo(chainPayload(levels));
                } else {
                    assertThat(written.causeOption().get()).isInstanceOf(SerializationError.class);
                    assertThat(written.causeOption().get().message()).contains("RECURSION_LIMIT_EXCEEDED")
                            .contains("depth limit " + limit);
                }
            }
        }
    }

    @Test
    void test_serialize_errorInANestedMessage_isKeptInTheCausesOfEachLevel() {
        SerializationError outer = (SerializationError) buildChain(5, 3).serialize(chainMessage(5)).causeOption().get();

        assertThat(outer.causes()).hasSize(1);
        SerializationError middle = (SerializationError) outer.causes().head();
        assertThat(middle.causes()).hasSize(1);
        SerializationError innermost = (SerializationError) middle.causes().head();
        assertThat(innermost.causes()).isEmpty();
        assertThat(innermost.message()).contains("RECURSION_LIMIT_EXCEEDED");
        assertThat(middle.message()).endsWith(" failed: " + innermost.message());
        assertThat(outer.message()).endsWith(" failed: " + middle.message());
    }

    @Test
    void test_withDepthLimit_default_is100ForParseAndSerialize() {
        PacqSpec<ChainSpec> atLimit = buildChain(100);
        PacqSpec<ChainSpec> above = buildChain(101);

        ParseResult<ChainSpec> read = atLimit.parse(PacqBuf.wrap(chainPayload(100)));
        ParseResult<ChainSpec> refused = above.parse(PacqBuf.wrap(chainPayload(101)));

        assertThat(read.isSuccess()).withFailMessage("parse failed: %s", read.error()).isTrue();
        assertThat(atLimit.serialize(read.message().get()).get()).isEqualTo(chainPayload(100));
        assertThat(atLimit.serialize(chainMessage(100)).get()).isEqualTo(chainPayload(100));
        assertThat(refused.error().get().deepest().expected()).isEqualTo("RECURSION_LIMIT_EXCEEDED");
        assertThat(refused.error().get().deepest().observed()).contains("100");
        assertThat(above.serialize(chainMessage(101)).causeOption().get().message()).contains("depth limit 100");
    }

    @Test
    void test_parse_failureAtTheLimit_keepsTextsAndTraceBounded() {
        byte[] payload = chainPayload(100);
        payload[payload.length - 1] = 'X';
        PacqBuf source = PacqBuf.wrap(payload);

        ParseResult<ChainSpec> result = buildChain(100).parse(source);

        ParseError error = result.error().get();
        assertThat(error.deepest().byteOffset()).isEqualTo(199);
        assertThat(error.message()).hasSizeLessThan(10_000);
        assertThat(error.toString()).hasSizeLessThan(1_000_000);
        assertThat(result.rootNode().toString()).hasSizeLessThan(1_000_000);
        assertThat(new AsciiArtExporter().render(Trace.of(result, source))).hasSizeLessThan(1_000_000).contains("44");
    }

    @Test
    void test_serialize_undeclaredFieldInAChild_namesBothFieldsWithoutTheValue() {
        FieldKey<ChildSpec, String> undeclared = FieldKey.of(77);
        Message<ParentSpec> message = parentSpec().parse(PacqBuf.wrap(parentPayload())).message().get()
                .withFieldTransform(PARENT_CHILD, child -> child.with(undeclared, "secret"));

        assertThat(parentSpec().serialize(message).causeOption().get().message())
                .contains("field 2").contains("field 77").contains("not declared").doesNotContain("secret");
    }
}
