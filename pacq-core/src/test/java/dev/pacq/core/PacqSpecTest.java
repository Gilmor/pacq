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
import dev.pacq.core.field.DataNode;
import dev.pacq.core.field.FieldNode;
import dev.pacq.core.field.StructureNode;
import dev.pacq.core.field.UnknownNode;
import dev.pacq.core.layer.Layer;
import dev.pacq.core.layer.Layers;
import dev.pacq.core.layer.ParseCtx;
import dev.pacq.core.layer.SerCtx;
import dev.pacq.core.outcome.ParseError;
import dev.pacq.core.sensitivity.FieldSensitivity;
import io.vavr.Lazy;
import io.vavr.collection.List;
import io.vavr.control.Option;
import org.assertj.vavr.api.VavrAssertions;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Unit tests for {@link PacqSpec}: builder + parse pipeline.
 *
 * <p>Conventions: JUnit 5 + AssertJ; {@code test_<action>_<when>_<expected>} snake_case;
 * AAA layout. In-code byte fixtures only — no payment-domain types.
 */
class PacqSpecTest {

    // -----------------------------------------------------------------------
    // Synthetic test spec type (phantom S)
    // -----------------------------------------------------------------------

    /** Simple synthetic spec marker used throughout these tests. */
    interface MySpec {}

    /** Helper: anonymous instance of the synthetic spec type. */
    private static MySpec mySpec() {
        return new MySpec() {};
    }

    // -----------------------------------------------------------------------
    // Reusable field keys
    // -----------------------------------------------------------------------

    /** 2-byte numeric-text field (field 1). */
    private static final FieldKey<MySpec, String> KEY_NUMERIC_2 = FieldKey.of(1);
    /** 4-byte ASCII-text field (field 2). */
    private static final FieldKey<MySpec, String> KEY_ASCII_4 = FieldKey.of(2);
    /** 3-byte fixed-bytes field (field 3). */
    private static final FieldKey<MySpec, byte[]> KEY_FIXED_3 = FieldKey.of(3);

    // -----------------------------------------------------------------------
    // Reusable byte-payload builder
    // -----------------------------------------------------------------------

    /** Builds a 9-byte payload: 2 numeric digits + 4 ASCII chars + 3 raw bytes. */
    private static byte[] happyPayload() {
        byte[] result = new byte[9];
        // bytes 0-1: "42" (numeric)
        result[0] = '4';
        result[1] = '2';
        // bytes 2-5: "ABCD" (ASCII)
        result[2] = 'A';
        result[3] = 'B';
        result[4] = 'C';
        result[5] = 'D';
        // bytes 6-8: 0x01 0x02 0x03 (fixed)
        result[6] = 0x01;
        result[7] = 0x02;
        result[8] = 0x03;
        return result;
    }

    /** Builds a PacqSpec with the three standard test fields. */
    private static PacqSpec<MySpec> threeFieldSpec() {
        MySpec spec = mySpec();
        return PacqSpec.<MySpec>builder(spec)
                .withField(KEY_NUMERIC_2, Layers.numericText(2))
                .withField(KEY_ASCII_4, Layers.asciiText(4))
                .withField(KEY_FIXED_3, Layers.fixedBytes(3))
                .build();
    }

    // -----------------------------------------------------------------------
    // Builder guards
    // -----------------------------------------------------------------------

    @Test
    void test_builder_happyPath_producesNonNullSpec() {
        MySpec spec = mySpec();

        PacqSpec<MySpec> result = PacqSpec.<MySpec>builder(spec)
                .withField(KEY_NUMERIC_2, Layers.numericText(2))
                .build();

        assertThat(result).isNotNull();
    }

    @Test
    void test_builder_withNullSpec_throwsNullPointerException() {
        assertThatThrownBy(() -> PacqSpec.builder(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("spec");
    }

    @Test
    void test_builder_withNullKey_throwsNullPointerException() {
        MySpec spec = mySpec();

        assertThatThrownBy(() -> PacqSpec.<MySpec>builder(spec)
                        .withField(null, Layers.numericText(2)))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("key");
    }

    @Test
    void test_builder_withNullLayer_throwsNullPointerException() {
        MySpec spec = mySpec();
        FieldKey<MySpec, String> key = FieldKey.of(10);

        assertThatThrownBy(() -> PacqSpec.<MySpec>builder(spec)
                        .withField(key, null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("layer");
    }

    @Test
    void test_builder_fieldIdCollision_throwsIllegalStateException() {
        MySpec spec = mySpec();
        FieldKey<MySpec, String> key1a = FieldKey.of(1);
        FieldKey<MySpec, String> key1b = FieldKey.of(1);

        assertThatThrownBy(() -> PacqSpec.<MySpec>builder(spec)
                        .withField(key1a, Layers.numericText(2))
                        .withField(key1b, Layers.asciiText(2)))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void test_builder_doubleBuild_throwsIllegalStateException() {
        MySpec spec = mySpec();
        PacqSpec.Builder<MySpec> builder = PacqSpec.builder(spec);
        builder.build();

        assertThatThrownBy(builder::build)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("already consumed");
    }

    @Test
    void test_builder_withFieldAfterBuild_throwsIllegalStateException() {
        MySpec spec = mySpec();
        PacqSpec.Builder<MySpec> builder = PacqSpec.builder(spec);
        builder.build();

        assertThatThrownBy(() -> builder.withField(KEY_NUMERIC_2, Layers.numericText(2)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("already consumed");
    }

    // -----------------------------------------------------------------------
    // Happy-path parse: full tree, correct offsets, coverage complete
    // -----------------------------------------------------------------------

    @Test
    void test_parse_happyPath_returnsSuccess() {
        PacqSpec<MySpec> spec = threeFieldSpec();
        PacqBuf buf = PacqBuf.wrap(happyPayload());

        ParseResult<MySpec> result = spec.parse(buf);

        assertThat(result.isSuccess()).isTrue();
    }

    @Test
    void test_parse_happyPath_rootIsStructureNode() {
        PacqSpec<MySpec> spec = threeFieldSpec();
        PacqBuf buf = PacqBuf.wrap(happyPayload());

        ParseResult<MySpec> result = spec.parse(buf);

        assertThat(result.rootNode()).isInstanceOf(StructureNode.class);
    }

    @Test
    void test_parse_happyPath_rootHasCorrectTotalLength() {
        PacqSpec<MySpec> spec = threeFieldSpec();
        PacqBuf buf = PacqBuf.wrap(happyPayload());

        ParseResult<MySpec> result = spec.parse(buf);

        assertThat(result.rootNode().length()).isEqualTo(9);
        assertThat(result.rootNode().offset()).isEqualTo(0);
    }

    @Test
    void test_parse_happyPath_rootCoverageIsComplete() {
        PacqSpec<MySpec> spec = threeFieldSpec();
        PacqBuf buf = PacqBuf.wrap(happyPayload());

        ParseResult<MySpec> result = spec.parse(buf);

        assertThat(result.rootNode().isCoverageComplete()).isTrue();
        assertThat(result.rootNode().gaps()).isEmpty();
    }

    @Test
    void test_parse_happyPath_childrenAreDataNodesInDeclaredOrder() {
        PacqSpec<MySpec> spec = threeFieldSpec();
        PacqBuf buf = PacqBuf.wrap(happyPayload());

        ParseResult<MySpec> result = spec.parse(buf);

        List<FieldNode> children = result.rootNode().children();
        assertThat(children.size()).isEqualTo(3);
        assertThat(children.get(0)).isInstanceOf(DataNode.class);
        assertThat(children.get(1)).isInstanceOf(DataNode.class);
        assertThat(children.get(2)).isInstanceOf(DataNode.class);
    }

    @Test
    void test_parse_happyPath_childrenHaveCorrectOffsetsAndLengths() {
        PacqSpec<MySpec> spec = threeFieldSpec();
        PacqBuf buf = PacqBuf.wrap(happyPayload());

        ParseResult<MySpec> result = spec.parse(buf);

        List<FieldNode> children = result.rootNode().children();
        // Field 1: numeric 2 bytes at offset 0
        assertThat(children.get(0).offset()).isEqualTo(0);
        assertThat(children.get(0).length()).isEqualTo(2);
        // Field 2: ASCII 4 bytes at offset 2
        assertThat(children.get(1).offset()).isEqualTo(2);
        assertThat(children.get(1).length()).isEqualTo(4);
        // Field 3: fixed 3 bytes at offset 6
        assertThat(children.get(2).offset()).isEqualTo(6);
        assertThat(children.get(2).length()).isEqualTo(3);
    }

    @Test
    void test_parse_happyPath_childLengthSumEqualsInputLength() {
        PacqSpec<MySpec> spec = threeFieldSpec();
        byte[] payload = happyPayload();
        PacqBuf buf = PacqBuf.wrap(payload);

        ParseResult<MySpec> result = spec.parse(buf);

        int childLengthSum = result.rootNode().children()
                .foldLeft(0, (acc, child) -> acc + child.length());
        assertThat(childLengthSum).isEqualTo(payload.length);
    }

    @Test
    void test_parse_happyPath_childrenHaveParentBackLink() {
        PacqSpec<MySpec> spec = threeFieldSpec();
        PacqBuf buf = PacqBuf.wrap(happyPayload());

        ParseResult<MySpec> result = spec.parse(buf);

        FieldNode root = result.rootNode();
        for (FieldNode child : result.rootNode().children()) {
            // Each child must have a parent wired to a StructureNode spanning the full input.
            // FieldNode records are immutable — the parent reference is a distinct-but-equal
            // StructureNode object wrapping the same span (value-equality semantics apply).
            assertThat(child.parent().isDefined()).isTrue();
            FieldNode childParent = child.parent().get();
            assertThat(childParent).isInstanceOf(StructureNode.class);
            assertThat(childParent.offset()).isEqualTo(root.offset());
            assertThat(childParent.length()).isEqualTo(root.length());
        }
    }

    @Test
    void test_parse_happyPath_childrenHaveCorrectFieldIds() {
        PacqSpec<MySpec> spec = threeFieldSpec();
        PacqBuf buf = PacqBuf.wrap(happyPayload());

        ParseResult<MySpec> result = spec.parse(buf);

        List<FieldNode> children = result.rootNode().children();
        assertThat(children.get(0).id()).isEqualTo(Option.some(FieldId.numeric(1)));
        assertThat(children.get(1).id()).isEqualTo(Option.some(FieldId.numeric(2)));
        assertThat(children.get(2).id()).isEqualTo(Option.some(FieldId.numeric(3)));
    }

    // -----------------------------------------------------------------------
    // Message access on happy-path parse result
    // -----------------------------------------------------------------------

    @Test
    void test_parse_happyPath_messageIsPresent() {
        PacqSpec<MySpec> spec = threeFieldSpec();
        PacqBuf buf = PacqBuf.wrap(happyPayload());

        ParseResult<MySpec> result = spec.parse(buf);

        assertThat(result.message().isDefined()).isTrue();
    }

    @Test
    void test_parse_happyPath_messageGetReturnsDecodedValues() {
        PacqSpec<MySpec> spec = threeFieldSpec();
        PacqBuf buf = PacqBuf.wrap(happyPayload());

        ParseResult<MySpec> result = spec.parse(buf);

        Message<MySpec> message = result.message().get();
        VavrAssertions.assertThat(message.get(KEY_NUMERIC_2)).contains("42");
        VavrAssertions.assertThat(message.get(KEY_ASCII_4)).contains("ABCD");
    }

    @Test
    void test_parse_happyPath_messageGetAbsentKeyReturnsNone() {
        PacqSpec<MySpec> spec = threeFieldSpec();
        PacqBuf buf = PacqBuf.wrap(happyPayload());

        ParseResult<MySpec> result = spec.parse(buf);

        Message<MySpec> message = result.message().get();
        FieldKey<MySpec, String> missingKey = FieldKey.of(999);
        VavrAssertions.assertThat(message.get(missingKey)).isEmpty();
    }

    @Test
    void test_parse_happyPath_messageNavigateReachesField() {
        PacqSpec<MySpec> spec = threeFieldSpec();
        PacqBuf buf = PacqBuf.wrap(happyPayload());

        ParseResult<MySpec> result = spec.parse(buf);

        Message<MySpec> message = result.message().get();
        Option<Object> navigated = message.navigate(FieldId.numeric(1));
        assertThat(navigated.isDefined()).isTrue();
        assertThat(navigated.get()).isEqualTo("42");
    }

    // -----------------------------------------------------------------------
    // Field decoded once during parse, not again on get
    // -----------------------------------------------------------------------

    /**
     * A counting layer that wraps an underlying layer and counts parse invocations.
     * The decoded value is returned from the underlying layer but the counter increments once.
     */
    private static final class CountingLayer implements Layer<PacqBuf, String> {
        private final Layer<PacqBuf, String> delegate;
        private final AtomicInteger parseCount;

        CountingLayer(Layer<PacqBuf, String> delegate) {
            this.delegate = delegate;
            this.parseCount = new AtomicInteger(0);
        }

        @Override
        public Outcome<String> parse(PacqBuf input, ParseCtx ctx) {
            parseCount.incrementAndGet();
            return delegate.parse(input, ctx);
        }

        @Override
        public Outcome<PacqBuf> serialize(String value, SerCtx ctx) {
            return delegate.serialize(value, ctx);
        }

        int parseInvocations() {
            return parseCount.get();
        }
    }

    @Test
    void test_parse_lazyDecode_fieldValueNotReinvokedOnSubsequentGet() {
        MySpec spec = mySpec();
        CountingLayer countingLayer = new CountingLayer(Layers.asciiText(4));
        FieldKey<MySpec, String> asciiKey = FieldKey.of(20);

        PacqSpec<MySpec> pacqSpec = PacqSpec.<MySpec>builder(spec)
                .withField(asciiKey, countingLayer)
                .build();

        byte[] payload = "TEST".getBytes(StandardCharsets.US_ASCII);
        PacqBuf buf = PacqBuf.wrap(payload);

        ParseResult<MySpec> result = pacqSpec.parse(buf);

        assertThat(result.isSuccess()).isTrue();
        // Layer is invoked once at parse time
        assertThat(countingLayer.parseInvocations()).isEqualTo(1);

        // Multiple gets do NOT re-invoke the layer (Lazy.of memoizes)
        Message<MySpec> message = result.message().get();
        message.get(asciiKey);
        message.get(asciiKey);
        message.get(asciiKey);

        assertThat(countingLayer.parseInvocations()).isEqualTo(1);
    }

    // -----------------------------------------------------------------------
    // Trailing UnknownNode
    // -----------------------------------------------------------------------

    @Test
    void test_parse_trailingBytes_appendedAsUnknownNode() {
        PacqSpec<MySpec> spec = threeFieldSpec();
        // 9 declared bytes + 3 extra trailing
        byte[] payload = new byte[12];
        System.arraycopy(happyPayload(), 0, payload, 0, 9);
        payload[9] = 0x0A;
        payload[10] = 0x0B;
        payload[11] = 0x0C;
        PacqBuf buf = PacqBuf.wrap(payload);

        ParseResult<MySpec> result = spec.parse(buf);

        assertThat(result.isSuccess()).isTrue();
        List<FieldNode> children = result.rootNode().children();
        // 3 declared DataNodes + 1 trailing UnknownNode = 4 children
        assertThat(children.size()).isEqualTo(4);
        FieldNode last = children.last();
        assertThat(last).isInstanceOf(UnknownNode.class);
        assertThat(last.offset()).isEqualTo(9);
        assertThat(last.length()).isEqualTo(3);
    }

    @Test
    void test_parse_trailingBytes_rootCoverageIsComplete() {
        PacqSpec<MySpec> spec = threeFieldSpec();
        byte[] payload = new byte[12];
        System.arraycopy(happyPayload(), 0, payload, 0, 9);
        PacqBuf buf = PacqBuf.wrap(payload);

        ParseResult<MySpec> result = spec.parse(buf);

        assertThat(result.rootNode().isCoverageComplete()).isTrue();
        assertThat(result.rootNode().gaps()).isEmpty();
    }

    @Test
    void test_parse_trailingBytes_noBytesDropped() {
        PacqSpec<MySpec> spec = threeFieldSpec();
        byte[] payload = new byte[15];
        System.arraycopy(happyPayload(), 0, payload, 0, 9);
        PacqBuf buf = PacqBuf.wrap(payload);

        ParseResult<MySpec> result = spec.parse(buf);

        int childLengthSum = result.rootNode().children()
                .foldLeft(0, (acc, c) -> acc + c.length());
        assertThat(childLengthSum).isEqualTo(payload.length);
    }

    @Test
    void test_parse_trailingBytes_unknownNodeHasCorrectOffsetAndLength() {
        PacqSpec<MySpec> spec = threeFieldSpec();
        int trailingCount = 5;
        byte[] payload = new byte[9 + trailingCount];
        System.arraycopy(happyPayload(), 0, payload, 0, 9);
        PacqBuf buf = PacqBuf.wrap(payload);

        ParseResult<MySpec> result = spec.parse(buf);

        FieldNode unknownNode = result.rootNode().children().last();
        assertThat(unknownNode.offset()).isEqualTo(9);
        assertThat(unknownNode.length()).isEqualTo(trailingCount);
    }

    // -----------------------------------------------------------------------
    // Truncated input: partial tree + ParseError with correct offset
    // -----------------------------------------------------------------------

    @Test
    void test_parse_truncatedInput_returnsFailure() {
        PacqSpec<MySpec> spec = threeFieldSpec();
        // Provide only 5 bytes — enough for field1(2)+field2(4)? No, only 5: field1(2) OK,
        // field2 needs 4 but only 3 remain → fails at field2 (offset 2).
        byte[] payload = {'4', '2', 'A', 'B', 'C'};
        PacqBuf buf = PacqBuf.wrap(payload);

        ParseResult<MySpec> result = spec.parse(buf);

        assertThat(result.isFailure()).isTrue();
    }

    @Test
    void test_parse_truncatedInput_parseErrorHasCorrectByteOffset() {
        PacqSpec<MySpec> spec = threeFieldSpec();
        byte[] payload = {'4', '2', 'A', 'B', 'C'};
        PacqBuf buf = PacqBuf.wrap(payload);

        ParseResult<MySpec> result = spec.parse(buf);

        assertThat(result.isFailure()).isTrue();
        ParseError error = result.error().get();
        // Field2 (ASCII 4) starts at offset 2 — 3 bytes available < 4 needed → failure at 2
        assertThat(error.byteOffset()).isEqualTo(2);
    }

    @Test
    void test_parse_truncatedInput_partialTreeContainsSuccessfullyParsedNodes() {
        PacqSpec<MySpec> spec = threeFieldSpec();
        byte[] payload = {'4', '2', 'A', 'B', 'C'};
        PacqBuf buf = PacqBuf.wrap(payload);

        ParseResult<MySpec> result = spec.parse(buf);

        assertThat(result.isFailure()).isTrue();
        // Partial tree: field1(2) succeeded; field2 failed at offset 2
        FieldNode partialRoot = result.rootNode();
        assertThat(partialRoot).isInstanceOf(StructureNode.class);
        assertThat(partialRoot.children().size()).isEqualTo(2);
        assertThat(partialRoot.children().get(0).offset()).isEqualTo(0);
        assertThat(partialRoot.children().get(0).length()).isEqualTo(2);
        assertUnreadRest(partialRoot, 2, 3);
    }

    @Test
    void test_parse_firstFieldTruncated_partialTreeIsTheUnreadRest() {
        PacqSpec<MySpec> spec = threeFieldSpec();
        byte[] payload = {'4'}; // only 1 byte — field1 needs 2 → fails at offset 0
        PacqBuf buf = PacqBuf.wrap(payload);

        ParseResult<MySpec> result = spec.parse(buf);

        assertThat(result.isFailure()).isTrue();
        assertThat(result.error().get().byteOffset()).isEqualTo(0);
        assertThat(result.rootNode().children()).hasSize(1);
        assertUnreadRest(result.rootNode(), 0, 1);
    }

    /** The last child is the masked unknown node over the bytes that were not read. */
    private static void assertUnreadRest(FieldNode root, int offset, int length) {
        FieldNode rest = root.children().last();
        assertThat(rest).isInstanceOf(UnknownNode.class);
        assertThat(rest.offset()).isEqualTo(offset);
        assertThat(rest.length()).isEqualTo(length);
        assertThat(rest.effectiveSensitivity()).isEqualTo(FieldSensitivity.masked());
        assertThat(root.isCoverageComplete()).isTrue();
    }

    @Test
    void test_parse_truncatedInput_messageIsAbsentOnFailure() {
        PacqSpec<MySpec> spec = threeFieldSpec();
        byte[] payload = {'4', '2', 'A'};
        PacqBuf buf = PacqBuf.wrap(payload);

        ParseResult<MySpec> result = spec.parse(buf);

        assertThat(result.isFailure()).isTrue();
        assertThat(result.message().isEmpty()).isTrue();
    }

    // -----------------------------------------------------------------------
    // Invalid encoding: partial tree + ParseError
    // -----------------------------------------------------------------------

    @Test
    void test_parse_invalidEncoding_returnsFailure() {
        PacqSpec<MySpec> spec = threeFieldSpec();
        // Field 1 (numericText 2) expects digits; 'A' is not a digit
        byte[] payload = new byte[9];
        System.arraycopy(happyPayload(), 0, payload, 0, 9);
        payload[0] = 'A'; // inject non-digit into field 1
        PacqBuf buf = PacqBuf.wrap(payload);

        ParseResult<MySpec> result = spec.parse(buf);

        assertThat(result.isFailure()).isTrue();
    }

    @Test
    void test_parse_invalidEncoding_parseErrorHasCorrectOffset() {
        PacqSpec<MySpec> spec = threeFieldSpec();
        byte[] payload = new byte[9];
        System.arraycopy(happyPayload(), 0, payload, 0, 9);
        payload[0] = 'A';
        PacqBuf buf = PacqBuf.wrap(payload);

        ParseResult<MySpec> result = spec.parse(buf);

        assertThat(result.isFailure()).isTrue();
        // Field 1 starts at offset 0 → error at 0 or within (numericText reports offset of bad byte)
        assertThat(result.error().get().byteOffset()).isGreaterThanOrEqualTo(0);
        assertThat(result.error().get().byteOffset()).isLessThan(2);
    }

    @Test
    void test_parse_invalidEncodingInSecondField_partialTreeContainsFirstField() {
        PacqSpec<MySpec> spec = threeFieldSpec();
        // Field 1 is "42" (valid), field 2 (numericText 2) would fail if it gets non-digits.
        // We use a spec where field 2 is numericText:
        MySpec specInst = mySpec();
        FieldKey<MySpec, String> key1 = FieldKey.of(51);
        FieldKey<MySpec, String> key2 = FieldKey.of(52);
        PacqSpec<MySpec> twoNumericSpec = PacqSpec.<MySpec>builder(specInst)
                .withField(key1, Layers.numericText(2))
                .withField(key2, Layers.numericText(2))
                .build();

        byte[] payload = {'4', '2', 'A', 'B'}; // field1 OK, field2 fails (non-digits)
        PacqBuf buf = PacqBuf.wrap(payload);

        ParseResult<MySpec> result = twoNumericSpec.parse(buf);

        assertThat(result.isFailure()).isTrue();
        // Partial tree: field1 (2 bytes at offset 0) is present
        assertThat(result.rootNode().children().size()).isEqualTo(2);
        assertThat(result.rootNode().children().get(0).offset()).isEqualTo(0);
        assertThat(result.rootNode().children().get(0).length()).isEqualTo(2);
        assertUnreadRest(result.rootNode(), 2, 2);
    }

    // -----------------------------------------------------------------------
    // Never-throws: adversarial / empty input returns Outcome, never throws
    // -----------------------------------------------------------------------

    @Test
    void test_parse_emptyInput_doesNotThrow() {
        PacqSpec<MySpec> spec = threeFieldSpec();
        PacqBuf buf = PacqBuf.wrap(new byte[0]);

        assertThatCode(() -> spec.parse(buf)).doesNotThrowAnyException();
    }

    @Test
    void test_parse_emptyInput_returnsFailureWithOffset0() {
        PacqSpec<MySpec> spec = threeFieldSpec();
        PacqBuf buf = PacqBuf.wrap(new byte[0]);

        ParseResult<MySpec> result = spec.parse(buf);

        assertThat(result.isFailure()).isTrue();
        assertThat(result.error().get().byteOffset()).isEqualTo(0);
    }

    @Test
    void test_parse_adversarialLargeButTruncated_completesPromptlyWithFailure() {
        // Large spec (many fields), but input provides only a few bytes.
        // Proves bounded work / no OOM / no hang:
        // the parse loop is O(field-count), so a 200-field spec with a 5-byte buffer should
        // fail at the FIRST field (field0 needs 10 bytes, only 5 provided) — exactly 1 layer
        // call, not 200. We verify this with a per-field invocation counter instead of
        // wall-clock time, making the assertion deterministic regardless of CI load.
        MySpec specInst = mySpec();
        PacqSpec.Builder<MySpec> builder = PacqSpec.builder(specInst);
        int fieldCount = 200;
        AtomicInteger totalLayerInvocations = new AtomicInteger(0);
        java.util.List<FieldKey<MySpec, String>> keys = new ArrayList<>();
        for (int i = 0; i < fieldCount; i++) {
            FieldKey<MySpec, String> k = FieldKey.of(100 + i);
            keys.add(k);
            // Wrap each layer in an invocation counter
            Layer<PacqBuf, String> countingLayer = new Layer<>() {
                private final Layer<PacqBuf, String> delegate = Layers.asciiText(10);

                @Override
                public Outcome<String> parse(PacqBuf input, ParseCtx ctx) {
                    totalLayerInvocations.incrementAndGet();
                    return delegate.parse(input, ctx);
                }

                @Override
                public Outcome<PacqBuf> serialize(String value, SerCtx ctx) {
                    return delegate.serialize(value, ctx);
                }
            };
            builder.withField(k, countingLayer);
        }
        PacqSpec<MySpec> largeSpec = builder.build();

        // Provide only 5 bytes — far short of what any field (10 bytes each) needs.
        // The loop fails at the first field: exactly 1 layer invocation, not 200.
        byte[] payload = "hello".getBytes(StandardCharsets.US_ASCII);
        PacqBuf buf = PacqBuf.wrap(payload);

        ParseResult<MySpec> result = largeSpec.parse(buf);

        assertThat(result.isFailure()).isTrue();
        // Bounded work: only the first layer was invoked before failing (short-circuit).
        assertThat(totalLayerInvocations.get()).isEqualTo(1);
    }

    @Test
    void test_parse_withNullBuf_throwsNullPointerException() {
        PacqSpec<MySpec> spec = threeFieldSpec();

        assertThatThrownBy(() -> spec.parse(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("buf");
    }

    // -----------------------------------------------------------------------
    // Empty spec — empty input succeeds with empty-span root
    // -----------------------------------------------------------------------

    @Test
    void test_parse_emptySpec_emptyInput_successWithEmptyRoot() {
        MySpec specInst = mySpec();
        PacqSpec<MySpec> emptySpec = PacqSpec.<MySpec>builder(specInst).build();
        PacqBuf buf = PacqBuf.wrap(new byte[0]);

        ParseResult<MySpec> result = emptySpec.parse(buf);

        assertThat(result.isSuccess()).isTrue();
        assertThat(result.rootNode().length()).isEqualTo(0);
        assertThat(result.rootNode().children()).isEmpty();
        assertThat(result.rootNode().isCoverageComplete()).isTrue();
    }

    @Test
    void test_parse_emptySpec_withBytes_rootIsUnknownNode() {
        MySpec specInst = mySpec();
        PacqSpec<MySpec> emptySpec = PacqSpec.<MySpec>builder(specInst).build();
        byte[] payload = {0x01, 0x02, 0x03};
        PacqBuf buf = PacqBuf.wrap(payload);

        ParseResult<MySpec> result = emptySpec.parse(buf);

        assertThat(result.isSuccess()).isTrue();
        // All bytes are trailing unknown
        assertThat(result.rootNode().children().size()).isEqualTo(1);
        assertThat(result.rootNode().children().get(0)).isInstanceOf(UnknownNode.class);
        assertThat(result.rootNode().children().get(0).offset()).isEqualTo(0);
        assertThat(result.rootNode().children().get(0).length()).isEqualTo(3);
        assertThat(result.rootNode().isCoverageComplete()).isTrue();
    }

    // -----------------------------------------------------------------------
    // Thread safety: same PacqSpec parsed concurrently on N threads
    // -----------------------------------------------------------------------

    @Test
    void test_parse_concurrentParsesOnSameSpec_allThreadsProduceCorrectIndependentResults()
            throws Exception {
        PacqSpec<MySpec> spec = threeFieldSpec();

        int threadCount = 16;
        ExecutorService pool = Executors.newFixedThreadPool(threadCount);
        CountDownLatch startLatch = new CountDownLatch(1);

        java.util.List<Future<ParseResult<MySpec>>> futures = new ArrayList<>(threadCount);

        for (int t = 0; t < threadCount; t++) {
            // Each thread gets its own PacqBuf (per-parse buffer — NOT shared).
            // Thread t uses a different value in field1 to verify no cross-talk.
            final int threadIdx = t;
            Future<ParseResult<MySpec>> future = pool.submit(() -> {
                startLatch.await();
                byte[] payload = happyPayload();
                // Stamp first byte with thread index digit ('0' + threadIdx % 10)
                // so each thread's field1 is distinct.
                payload[0] = (byte) ('0' + (threadIdx % 10));
                payload[1] = (byte) ('0' + (threadIdx % 10));
                PacqBuf buf = PacqBuf.wrap(payload);
                return spec.parse(buf);
            });
            futures.add(future);
        }

        // Release all threads simultaneously
        startLatch.countDown();

        // Collect and verify results
        pool.shutdown();
        for (int t = 0; t < threadCount; t++) {
            ParseResult<MySpec> result = futures.get(t).get();
            assertThat(result.isSuccess())
                    .as("Thread %d should succeed", t)
                    .isTrue();

            Message<MySpec> message = result.message().get();
            String expectedDigits = String.valueOf(t % 10) + String.valueOf(t % 10);
            VavrAssertions.assertThat(message.get(KEY_NUMERIC_2)).contains(expectedDigits);
            VavrAssertions.assertThat(message.get(KEY_ASCII_4)).contains("ABCD");

            // No cross-talk: each result's root covers exactly 9 bytes
            assertThat(result.rootNode().length())
                    .as("Thread %d root length should be 9", t)
                    .isEqualTo(9);
        }
    }

    // -----------------------------------------------------------------------
    // ParseResult record — static factories and invariants
    // -----------------------------------------------------------------------

    @Test
    void test_parseResult_success_factory_isSuccess() {
        FieldNode root = StructureNode.leaf(0, 0);
        MySpec specInst = mySpec();
        Message<MySpec> message = MessageBuilder.forSpec(specInst).build();

        ParseResult<MySpec> pr = ParseResult.success(root, message);

        assertThat(pr.isSuccess()).isTrue();
        assertThat(pr.isFailure()).isFalse();
        assertThat(pr.message().isDefined()).isTrue();
        assertThat(pr.error().isEmpty()).isTrue();
    }

    @Test
    void test_parseResult_failure_factory_isFailure() {
        FieldNode partial = StructureNode.leaf(0, 0);
        ParseError err = ParseError.of(0, "bytes", "none");

        ParseResult<MySpec> pr = ParseResult.failure(partial, err);

        assertThat(pr.isFailure()).isTrue();
        assertThat(pr.isSuccess()).isFalse();
        assertThat(pr.error().isDefined()).isTrue();
        assertThat(pr.message().isEmpty()).isTrue();
    }

    @Test
    void test_parseResult_bothMessageAndError_throwsIllegalArgumentException() {
        FieldNode root = StructureNode.leaf(0, 0);
        MySpec specInst = mySpec();
        Message<MySpec> message = MessageBuilder.forSpec(specInst).build();
        ParseError err = ParseError.of(0, "expected", "observed");

        assertThatThrownBy(() ->
                new ParseResult<MySpec>(root, Option.some(message), Option.some(err)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void test_parseResult_neitherMessageNorError_throwsIllegalArgumentException() {
        FieldNode root = StructureNode.leaf(0, 0);

        assertThatThrownBy(() ->
                new ParseResult<MySpec>(root, Option.none(), Option.none()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // -----------------------------------------------------------------------
    // Additional regression tests
    // -----------------------------------------------------------------------

    @Test
    void test_parse_nullReturningLayer_throwsNullPointerExceptionNamingField() {
        // A custom layer whose parse returns Outcome.success(null).
        // The pipeline must fail-fast with NPE naming the offending field id,
        // not defer the failure to a deep Message.get() call with no context.
        MySpec specInst = mySpec();
        FieldKey<MySpec, String> key = FieldKey.of(77);
        Layer<PacqBuf, String> nullLayer = new Layer<>() {
            @Override
            @SuppressWarnings("unchecked")
            public Outcome<String> parse(PacqBuf input, ParseCtx ctx) {
                input.readerIndex(input.readerIndex() + 1);
                return (Outcome<String>) (Outcome<?>) Outcome.success(null);
            }

            @Override
            public Outcome<PacqBuf> serialize(String value, SerCtx ctx) {
                throw new UnsupportedOperationException();
            }
        };

        PacqSpec<MySpec> spec = PacqSpec.<MySpec>builder(specInst)
                .withField(key, nullLayer)
                .build();

        byte[] payload = {0x01, 0x02, 0x03};
        PacqBuf buf = PacqBuf.wrap(payload);

        assertThatThrownBy(() -> spec.parse(buf))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining(key.id().asText());
    }

    @Test
    void test_parse_preAdvancedBuffer_coverageIsComplete() {
        // Enter parse() with readerIndex > 0 (N bytes already consumed by the caller).
        // The root node must start at baseOffset = N, so isCoverageComplete() is true
        // and no bytes are mis-accounted for.
        PacqSpec<MySpec> spec = threeFieldSpec();
        int leadingBytes = 4;
        byte[] withLeading = new byte[leadingBytes + 9];
        System.arraycopy(happyPayload(), 0, withLeading, leadingBytes, 9);
        PacqBuf buf = PacqBuf.wrap(withLeading);
        buf.readerIndex(leadingBytes);

        ParseResult<MySpec> result = spec.parse(buf);

        assertThat(result.isSuccess()).isTrue();
        assertThat(result.rootNode().offset()).isEqualTo(leadingBytes);
        assertThat(result.rootNode().length()).isEqualTo(9);
        assertThat(result.rootNode().isCoverageComplete()).isTrue();
        assertThat(result.rootNode().gaps()).isEmpty();
    }

    @Test
    void test_builder_withFieldSameInstance_replacesDescriptorInsteadOfAppending() {
        // Re-registering the SAME FieldKey instance should produce exactly one DataNode
        // for that field id (last-wins replacement, not duplication).
        MySpec specInst = mySpec();
        FieldKey<MySpec, String> key = FieldKey.of(88);

        PacqSpec<MySpec> spec = PacqSpec.<MySpec>builder(specInst)
                .withField(key, Layers.numericText(2))
                .withField(key, Layers.asciiText(2))
                .build();

        byte[] payload = {'4', '2'};
        PacqBuf buf = PacqBuf.wrap(payload);

        ParseResult<MySpec> result = spec.parse(buf);

        assertThat(result.isSuccess()).isTrue();
        assertThat(result.rootNode().children().size()).isEqualTo(1);
        assertThat(result.rootNode().children().get(0)).isInstanceOf(DataNode.class);
        assertThat(result.rootNode().children().get(0).id())
                .isEqualTo(Option.some(FieldId.numeric(88)));
    }
}
