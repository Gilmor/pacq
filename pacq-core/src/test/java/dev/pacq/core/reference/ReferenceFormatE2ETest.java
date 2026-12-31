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
package dev.pacq.core.reference;

import cz.gil.outcome.Outcome;
import dev.pacq.core.Message;
import dev.pacq.core.PacqBuf;
import dev.pacq.core.PacqSpec;
import dev.pacq.core.ParseResult;
import dev.pacq.core.field.FieldNode;
import dev.pacq.core.field.StructureNode;
import dev.pacq.core.field.UnknownNode;
import dev.pacq.core.outcome.ParseError;
import dev.pacq.core.reference.ReferenceFormat.ChildSpec;
import dev.pacq.core.reference.ReferenceFormat.ParentSpec;
import dev.pacq.testfixtures.FixtureLoader;
import io.vavr.control.Option;
import org.assertj.vavr.api.VavrAssertions;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import static dev.pacq.core.reference.ReferenceFormat.CHILD_ASCII;
import static dev.pacq.core.reference.ReferenceFormat.CHILD_NUM;
import static dev.pacq.core.reference.ReferenceFormat.PARENT_CHILD;
import static dev.pacq.core.reference.ReferenceFormat.PARENT_PREFIX;
import static dev.pacq.core.reference.ReferenceFormat.PARENT_SUFFIX;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

/**
 * One coherent end-to-end scenario chain exercising the whole {@code pacq-core} engine against
 * {@link ReferenceFormat}, built exclusively from the public API.
 *
 * <p>Golden/unknown/malformed inputs are committed as raw {@code .bin} fixtures under
 * {@code src/test/resources/reference/} and loaded via {@link FixtureLoader} — no
 * hex-string-in-Java for these fixtures.
 *
 * <p>Each {@code @Test} covers one step of the scenario: parse, typed access, navigate
 * across the {@code childFormat} boundary, mutation, byte-identity serialize, mutated
 * round-trip, UNKNOWN handling, partial-tree-on-failure, and nested-subtree addressability.
 *
 * <p>Conventions: JUnit 5 + AssertJ + assertj-vavr; {@code test_<action>_<when>_<expected>}
 * snake_case; AAA layout, blank-line separated, no inline comments.
 */
class ReferenceFormatE2ETest {

    private static byte[] golden() {
        return FixtureLoader.load("reference/golden.bin");
    }

    private static byte[] unknownTail() {
        return FixtureLoader.load("reference/unknown-tail.bin");
    }

    private static byte[] malformed() {
        return FixtureLoader.load("reference/malformed.bin");
    }

    // -----------------------------------------------------------------------
    // (a) parse
    // -----------------------------------------------------------------------

    @Test
    void test_parse_goldenFixture_succeedsWithCoverageCompleteTree() {
        PacqSpec<ParentSpec> spec = ReferenceFormat.parentSpec();
        byte[] bytes = golden();

        ParseResult<ParentSpec> result = spec.parse(PacqBuf.wrap(bytes));

        assertThat(bytes).isEqualTo(ReferenceFormat.GOLDEN_TEXT.getBytes(StandardCharsets.US_ASCII));
        assertThat(result.isSuccess()).isTrue();
        assertThat(result.rootNode().isCoverageComplete()).isTrue();
        assertThat(result.rootNode().children()).hasSize(3);
    }

    // -----------------------------------------------------------------------
    // (b) typed access
    // -----------------------------------------------------------------------

    @Test
    void test_get_childFormatAndFlatFields_returnsExpectedTypedValues() {
        PacqSpec<ParentSpec> spec = ReferenceFormat.parentSpec();
        ParseResult<ParentSpec> result = spec.parse(PacqBuf.wrap(golden()));
        Message<ParentSpec> message = result.message().get();

        VavrAssertions.assertThat(message.get(PARENT_PREFIX)).contains("PX");
        VavrAssertions.assertThat(message.get(PARENT_SUFFIX)).contains("99");

        Option<Message<ChildSpec>> nested = message.get(PARENT_CHILD);
        assertThat(nested.isDefined()).isTrue();
        VavrAssertions.assertThat(nested.get().get(CHILD_NUM)).contains("42");
        VavrAssertions.assertThat(nested.get().get(CHILD_ASCII)).contains("AB");
    }

    // -----------------------------------------------------------------------
    // (c) navigate across the childFormat boundary + single-segment paths
    // -----------------------------------------------------------------------

    @Test
    void test_navigate_acrossChildFormatBoundary_andSingleSegmentPath_resolvesValues() {
        PacqSpec<ParentSpec> spec = ReferenceFormat.parentSpec();
        ParseResult<ParentSpec> result = spec.parse(PacqBuf.wrap(golden()));
        Message<ParentSpec> message = result.message().get();

        Option<Object> nestedValue = message.navigate(PARENT_CHILD.id(), CHILD_NUM.id());
        Option<Object> flatValue = message.navigate(PARENT_PREFIX.id());

        VavrAssertions.assertThat(nestedValue).contains("42");
        VavrAssertions.assertThat(flatValue).contains("PX");
    }

    // -----------------------------------------------------------------------
    // (d) mutation via message.with / nested parent.with(cfKey, child.with(...))
    // -----------------------------------------------------------------------

    @Test
    void test_with_flatAndNestedChildFormatFields_preservesByteWidth() {
        PacqSpec<ParentSpec> spec = ReferenceFormat.parentSpec();
        ParseResult<ParentSpec> result = spec.parse(PacqBuf.wrap(golden()));
        Message<ParentSpec> original = result.message().get();

        Message<ParentSpec> flatModified = original.with(PARENT_PREFIX, "QZ");
        Message<ChildSpec> originalChild = original.get(PARENT_CHILD).get();
        Message<ChildSpec> newChild = originalChild.with(CHILD_NUM, "77");
        Message<ParentSpec> nestedModified = original.with(PARENT_CHILD, newChild);

        VavrAssertions.assertThat(flatModified.get(PARENT_PREFIX)).contains("QZ");
        VavrAssertions.assertThat(nestedModified.get(PARENT_CHILD).flatMap(c -> c.get(CHILD_NUM)))
                .contains("77");
        assertThat(flatModified.get(PARENT_PREFIX).get()).hasSameSizeAs("PX");
        assertThat(nestedModified.get(PARENT_CHILD).get().get(CHILD_NUM).get()).hasSameSizeAs("42");
    }

    // -----------------------------------------------------------------------
    // (e) serialization of the unmodified parse reproduces the input byte-for-byte
    // -----------------------------------------------------------------------

    @Test
    void test_serialize_unmodifiedGoldenParse_reproducesInputByteForByte() {
        PacqSpec<ParentSpec> spec = ReferenceFormat.parentSpec();
        byte[] original = golden();
        ParseResult<ParentSpec> result = spec.parse(PacqBuf.wrap(original));

        Outcome<byte[]> serialized = spec.serialize(result.message().get());

        assertThat(serialized.isSuccess()).isTrue();
        assertThat(serialized.get()).isEqualTo(original);
    }

    // -----------------------------------------------------------------------
    // (f) byte-identity round-trip of the mutated message
    // -----------------------------------------------------------------------

    @Test
    void test_serialize_mutatedMessage_thenReparse_reflectsNewValueAndStaysCoverageComplete() {
        PacqSpec<ParentSpec> spec = ReferenceFormat.parentSpec();
        ParseResult<ParentSpec> result = spec.parse(PacqBuf.wrap(golden()));
        Message<ParentSpec> original = result.message().get();
        Message<ChildSpec> originalChild = original.get(PARENT_CHILD).get();
        Message<ChildSpec> newChild = originalChild.with(CHILD_NUM, "77");
        Message<ParentSpec> mutated = original.with(PARENT_CHILD, newChild);

        Outcome<byte[]> serialized = spec.serialize(mutated);
        assertThat(serialized.isSuccess()).isTrue();

        ParseResult<ParentSpec> reparsed = spec.parse(PacqBuf.wrap(serialized.get()));

        assertThat(reparsed.isSuccess()).isTrue();
        assertThat(reparsed.rootNode().isCoverageComplete()).isTrue();
        Message<ParentSpec> reparsedMessage = reparsed.message().get();
        VavrAssertions.assertThat(reparsedMessage.get(PARENT_CHILD).flatMap(c -> c.get(CHILD_NUM)))
                .contains("77");
    }

    // -----------------------------------------------------------------------
    // (g) UNKNOWN handling
    // -----------------------------------------------------------------------

    @Test
    void test_parse_unknownTailFixture_yieldsUnknownNodeFillerAndNeverThrows() {
        PacqSpec<ParentSpec> spec = ReferenceFormat.parentSpec();
        byte[] bytes = unknownTail();

        AtomicReference<ParseResult<ParentSpec>> resultRef = new AtomicReference<>();
        assertThatCode(() -> resultRef.set(spec.parse(PacqBuf.wrap(bytes)))).doesNotThrowAnyException();
        ParseResult<ParentSpec> result = resultRef.get();

        assertThat(result.isSuccess()).isTrue();
        FieldNode last = result.rootNode().children().last();
        assertThat(last).isInstanceOf(UnknownNode.class);
        assertThat(last.offset()).isEqualTo(8);
        assertThat(last.length()).isEqualTo(2);
    }

    // -----------------------------------------------------------------------
    // (h) partial-tree-on-failure
    // -----------------------------------------------------------------------

    @Test
    void test_parse_malformedFixture_yieldsFailureWithNonNullPartialTreeAndParseError() {
        PacqSpec<ParentSpec> spec = ReferenceFormat.parentSpec();
        byte[] bytes = malformed();

        AtomicReference<ParseResult<ParentSpec>> resultRef = new AtomicReference<>();
        assertThatCode(() -> resultRef.set(spec.parse(PacqBuf.wrap(bytes)))).doesNotThrowAnyException();
        ParseResult<ParentSpec> result = resultRef.get();

        assertThat(result.isFailure()).isTrue();
        assertThat(result.rootNode()).isNotNull();
        VavrAssertions.assertThat(result.error()).isDefined();
        ParseError error = result.error().get();
        assertThat(error).isNotNull();
    }

    // -----------------------------------------------------------------------
    // (i) childFormat nesting — addressable and coverage-complete
    // -----------------------------------------------------------------------

    @Test
    void test_parse_goldenFixture_childFormatSubtreeIsAddressableAndCoverageComplete() {
        PacqSpec<ParentSpec> spec = ReferenceFormat.parentSpec();
        ParseResult<ParentSpec> result = spec.parse(PacqBuf.wrap(golden()));

        FieldNode root = result.rootNode();
        FieldNode grafted = root.children().get(1);

        assertThat(grafted).isInstanceOf(StructureNode.class);
        VavrAssertions.assertThat(grafted.id()).contains(PARENT_CHILD.id());
        assertThat(grafted.offset()).isEqualTo(2);
        assertThat(grafted.length()).isEqualTo(4);
        assertThat(grafted.isCoverageComplete()).isTrue();
        VavrAssertions.assertThat(result.message().get().get(PARENT_CHILD)).isDefined();
    }
}
