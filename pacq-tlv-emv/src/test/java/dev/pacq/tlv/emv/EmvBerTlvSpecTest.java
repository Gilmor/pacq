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
package dev.pacq.tlv.emv;

import cz.gil.outcome.Outcome;
import dev.pacq.core.FieldKey;
import dev.pacq.core.Message;
import dev.pacq.core.MessageBuilder;
import dev.pacq.core.PacqBuf;
import dev.pacq.core.ParseResult;
import dev.pacq.core.field.FieldNode;
import dev.pacq.core.outcome.SerializationError;
import dev.pacq.core.trace.AsciiArtExporter;
import dev.pacq.core.trace.Trace;
import org.junit.jupiter.api.Test;

import java.util.HexFormat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * What {@link EmvBerTlvSpec} does with data built in the test: tags and lengths of more than one byte,
 * templates, unknown tags, malformed input, the nesting limit, the masking of tag 57 and {@code null}
 * arguments.
 */
class EmvBerTlvSpecTest {

    private static byte[] hex(String hexString) {
        return HexFormat.of().parseHex(hexString);
    }

    private static FieldNode findByTagHex(FieldNode root, String tagHex) {
        for (FieldNode child : root.children()) {
            if (child.id().map(id -> id.asText().equals(tagHex)).getOrElse(false)) {
                return child;
            }
        }
        throw new AssertionError("no top-level child found for tag " + tagHex);
    }

    // -----------------------------------------------------------------------
    // Null arguments
    // -----------------------------------------------------------------------

    @Test
    void test_parse_nullBuffer_throwsNullPointerException() {
        assertThatThrownBy(() -> EmvBerTlvSpec.parse(null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    void test_serialize_nullMessage_throwsNullPointerException() {
        assertThatThrownBy(() -> EmvBerTlvSpec.serialize(null)).isInstanceOf(NullPointerException.class);
    }

    // -----------------------------------------------------------------------
    // Tags of one and of two bytes
    // -----------------------------------------------------------------------

    @Test
    void test_parse_singleAndMultiByteTagsMixed_bothDecodeAndRoundTrip() {
        byte[] wire = hex("9C0100" + "9F2608AABBCCDDEEFF0011");

        ParseResult<EmvBerTlvSpec> result = EmvBerTlvSpec.parse(PacqBuf.wrap(wire));

        assertThat(result.isSuccess()).isTrue();
        Message<EmvBerTlvSpec> message = result.message().get();
        assertThat(message.get(EmvTags.TAG_9C_TRANSACTION_TYPE).get()).isEqualTo(hex("00"));
        assertThat(message.get(EmvTags.TAG_9F26_APP_CRYPTOGRAM).get()).isEqualTo(hex("AABBCCDDEEFF0011"));
        assertThat(result.rootNode().isCoverageComplete()).isTrue();
        assertThat(EmvBerTlvSpec.serialize(message).get()).isEqualTo(wire);
    }

    // -----------------------------------------------------------------------
    // Length in the long form
    // -----------------------------------------------------------------------

    @Test
    void test_parse_longFormLength_decodesAndRoundTrips() {
        byte[] value = new byte[200];
        for (int i = 0; i < value.length; i++) {
            value[i] = (byte) i;
        }
        byte[] wire = new byte[3 + value.length];
        wire[0] = (byte) 0x9C;
        wire[1] = (byte) 0x81;
        wire[2] = (byte) 0xC8;
        System.arraycopy(value, 0, wire, 3, value.length);

        ParseResult<EmvBerTlvSpec> result = EmvBerTlvSpec.parse(PacqBuf.wrap(wire));

        assertThat(result.isSuccess()).isTrue();
        Message<EmvBerTlvSpec> message = result.message().get();
        assertThat(message.get(EmvTags.TAG_9C_TRANSACTION_TYPE).get()).isEqualTo(value);
        assertThat(result.rootNode().isCoverageComplete()).isTrue();
        assertThat(EmvBerTlvSpec.serialize(message).get()).isEqualTo(wire);
    }

    // -----------------------------------------------------------------------
    // Templates inside templates
    // -----------------------------------------------------------------------

    @Test
    void test_parse_constructedTemplateNesting_childrenAddressableAndCoverageComplete() {
        byte[] wire = hex("9C0100" + "6F0AA5089F2602AABB870101");

        ParseResult<EmvBerTlvSpec> result = EmvBerTlvSpec.parse(PacqBuf.wrap(wire));

        assertThat(result.isSuccess()).withFailMessage("parse failed: %s", result.error()).isTrue();
        assertThat(result.rootNode().isCoverageComplete()).isTrue();
        Message<EmvBerTlvSpec> message = result.message().get();

        Message<EmvBerTlvSpec> fci = message.get(EmvTemplates.TAG_6F_FCI_TEMPLATE).get();
        Message<EmvBerTlvSpec> fciProprietary = fci.get(EmvTemplates.TAG_A5_FCI_PROPRIETARY_TEMPLATE).get();
        assertThat(fciProprietary.get(EmvTags.TAG_9F26_APP_CRYPTOGRAM).get()).isEqualTo(hex("AABB"));
        assertThat(fciProprietary.get(FieldKey.<EmvBerTlvSpec, byte[]>of("87")).get()).isEqualTo(hex("01"));

        Outcome<byte[]> reSerialized = EmvBerTlvSpec.serialize(message);
        assertThat(reSerialized.isSuccess()).isTrue();
        assertThat(reSerialized.get()).isEqualTo(wire);
    }

    // -----------------------------------------------------------------------
    // Unknown tags
    // -----------------------------------------------------------------------

    @Test
    void test_parse_unknownTagBetweenKnownTags_parseContinuesPastIt() {
        byte[] wire = hex("9C0100" + "9F7A03F1F2F3" + "9A03270704");

        ParseResult<EmvBerTlvSpec> result = EmvBerTlvSpec.parse(PacqBuf.wrap(wire));

        assertThat(result.isSuccess()).withFailMessage("parse failed: %s", result.error()).isTrue();
        assertThat(result.rootNode().isCoverageComplete()).isTrue();
        Message<EmvBerTlvSpec> message = result.message().get();
        assertThat(message.get(EmvTags.TAG_9C_TRANSACTION_TYPE).get()).isEqualTo(hex("00"));
        assertThat(message.get(FieldKey.<EmvBerTlvSpec, byte[]>of("9F7A")).get()).isEqualTo(hex("F1F2F3"));
        assertThat(message.get(EmvTags.TAG_9A_TRANSACTION_DATE).get()).isEqualTo(hex("270704"));
        assertThat(EmvBerTlvSpec.serialize(message).get()).isEqualTo(wire);
    }

    // -----------------------------------------------------------------------
    // Malformed or truncated input never throws
    // -----------------------------------------------------------------------

    @Test
    void test_parse_truncatedMultiByteTag_returnsFailureNotException() {
        byte[] wire = hex("9F");

        ParseResult<EmvBerTlvSpec> result = EmvBerTlvSpec.parse(PacqBuf.wrap(wire));

        assertThat(result.isFailure()).isTrue();
    }

    @Test
    void test_parse_missingLengthByte_returnsFailureNotException() {
        byte[] wire = hex("9C");

        ParseResult<EmvBerTlvSpec> result = EmvBerTlvSpec.parse(PacqBuf.wrap(wire));

        assertThat(result.isFailure()).isTrue();
    }

    @Test
    void test_parse_declaredLengthExceedsRemainingBytes_returnsFailureAtCorrectOffset() {
        byte[] wire = hex("9C05" + "0011");

        ParseResult<EmvBerTlvSpec> result = EmvBerTlvSpec.parse(PacqBuf.wrap(wire));

        assertThat(result.isFailure()).isTrue();
        assertThat(result.error().get().byteOffset()).isEqualTo(2);
    }

    @Test
    void test_parse_longFormLengthOfLengthOverrunsBuffer_returnsFailureNotException() {
        byte[] wire = hex("9C82FF");

        ParseResult<EmvBerTlvSpec> result = EmvBerTlvSpec.parse(PacqBuf.wrap(wire));

        assertThat(result.isFailure()).isTrue();
    }

    @Test
    void test_parse_constructedTemplateDeclaredLengthExceedsContent_returnsFailureNotException() {
        byte[] wire = hex("6F0A" + "A502AABB");

        ParseResult<EmvBerTlvSpec> result = EmvBerTlvSpec.parse(PacqBuf.wrap(wire));

        assertThat(result.isFailure()).isTrue();
    }

    // -----------------------------------------------------------------------
    // Deep nesting is an error of the data, never a StackOverflowError.
    // The stream itself is level 1 of 100, so 99 templates fit inside each other. A message is written
    // exactly when it can be read back.
    // -----------------------------------------------------------------------

    private static final int DEEPEST = 99;
    private static final FieldKey<EmvBerTlvSpec, Message<EmvBerTlvSpec>> TEMPLATE = FieldKey.of("E0");

    /** The message with {@code levels} templates inside each other around {@code innermost}. */
    private static Message<EmvBerTlvSpec> nested(int levels, Message<EmvBerTlvSpec> innermost) {
        Message<EmvBerTlvSpec> message = innermost;
        for (int level = 0; level < levels; level++) {
            message = MessageBuilder.forSpec(EmvBerTlvSpec.marker()).withField(TEMPLATE, message).build();
        }
        return message;
    }

    private static Message<EmvBerTlvSpec> leaf() {
        return MessageBuilder.forSpec(EmvBerTlvSpec.marker())
                .withField(EmvTags.TAG_9C_TRANSACTION_TYPE, new byte[] {0x20}).build();
    }

    /** The bytes of {@link #nested} around a value, made without PACQ. */
    private static byte[] nestedWire(int levels, byte[] innermost) {
        byte[] wire = innermost;
        for (int level = 0; level < levels; level++) {
            int length = wire.length;
            byte[] header = length < 0x80 ? new byte[] {(byte) 0xE0, (byte) length}
                    : length < 0x100 ? new byte[] {(byte) 0xE0, (byte) 0x81, (byte) length}
                    : new byte[] {(byte) 0xE0, (byte) 0x82, (byte) (length >> 8), (byte) length};
            byte[] wrapped = new byte[header.length + length];
            System.arraycopy(header, 0, wrapped, 0, header.length);
            System.arraycopy(wire, 0, wrapped, header.length, length);
            wire = wrapped;
        }
        return wire;
    }

    @Test
    void test_nesting_upTo99Templates_isReadAndWritten() {
        for (int levels = 0; levels <= DEEPEST; levels++) {
            byte[] wire = nestedWire(levels, hex("9C0120"));

            ParseResult<EmvBerTlvSpec> result = EmvBerTlvSpec.parse(PacqBuf.wrap(wire));

            assertThat(result.isSuccess()).as("%d levels: %s", levels, result.error()).isTrue();
            assertThat(result.rootNode().isCoverageComplete()).isTrue();
            assertThat(EmvBerTlvSpec.serialize(result.message().get()).get()).as("%d levels", levels).isEqualTo(wire);
            assertThat(EmvBerTlvSpec.serialize(nested(levels, leaf())).get()).as("%d levels", levels).isEqualTo(wire);
        }
    }

    @Test
    void test_nesting_moreThan99Templates_isRefusedOnBothSides() {
        for (int levels : new int[] {DEEPEST + 1, DEEPEST + 2, 1000}) {
            ParseResult<EmvBerTlvSpec> read = EmvBerTlvSpec.parse(PacqBuf.wrap(nestedWire(levels, hex("9C0120"))));
            Outcome<byte[]> written = EmvBerTlvSpec.serialize(nested(levels, leaf()));

            assertThat(read.error().get().expected()).isEqualTo("RECURSION_LIMIT_EXCEEDED");
            assertThat(read.error().get().observed()).contains("100");
            assertThat(written.causeOption().get()).isInstanceOf(SerializationError.class);
            assertThat(written.causeOption().get().message()).contains("RECURSION_LIMIT_EXCEEDED")
                    .contains("depth limit 100").contains("E0").hasSizeLessThan(10_000);
        }
    }

    @Test
    void test_nesting_emptyInnermostTemplate_countsAsALevelOnBothSides() {
        Message<EmvBerTlvSpec> empty = MessageBuilder.forSpec(EmvBerTlvSpec.marker()).build();

        assertThat(EmvBerTlvSpec.parse(PacqBuf.wrap(nestedWire(DEEPEST, new byte[0]))).isSuccess()).isTrue();
        assertThat(EmvBerTlvSpec.serialize(nested(DEEPEST, empty)).isSuccess()).isTrue();
        assertThat(EmvBerTlvSpec.parse(PacqBuf.wrap(nestedWire(DEEPEST + 1, new byte[0]))).isFailure()).isTrue();
        assertThat(EmvBerTlvSpec.serialize(nested(DEEPEST + 1, empty)).isFailure()).isTrue();
    }

    @Test
    void test_serialize_20000Templates_isAnErrorNotAStackOverflow() {
        Message<EmvBerTlvSpec> message = nested(20_000, leaf());

        assertThat(EmvBerTlvSpec.serialize(message).causeOption().get().message()).contains("depth limit 100");
        assertThat(EmvBerTlvSpec.childSpec(message).serialize(message).isFailure()).isTrue();
    }

    @Test
    void test_serialize_deepTemplateRemoved_canBeWrittenAgain() {
        Message<EmvBerTlvSpec> message = leaf().with(TEMPLATE, nested(DEEPEST, leaf()));

        assertThat(EmvBerTlvSpec.serialize(message).isFailure()).isTrue();
        assertThat(EmvBerTlvSpec.serialize(message.without(TEMPLATE)).get()).isEqualTo(hex("9C0120"));
    }

    @Test
    void test_parse_brokenItemAtTheLimit_keepsTextsBounded() {
        byte[] wire = nestedWire(DEEPEST, hex("9C0120" + "9C05AA"));
        PacqBuf source = PacqBuf.wrap(wire);

        ParseResult<EmvBerTlvSpec> alone = EmvBerTlvSpec.parse(source);
        ParseResult<EmvBerTlvSpec> grafted = EmvBerTlvSpec.childSpec(PacqBuf.wrap(wire)).parse(PacqBuf.wrap(wire));

        assertThat(alone.error().get().byteOffset()).isEqualTo(wire.length - 1);
        assertThat(grafted.error().get().deepest().byteOffset()).isEqualTo(wire.length - 1);
        assertThat(grafted.error().get().message()).hasSizeLessThan(10_000);
        assertThat(grafted.error().get().toString()).hasSizeLessThan(1_000_000);
        assertThat(alone.rootNode().toString()).hasSizeLessThan(1_000_000);
        assertThat(new AsciiArtExporter().render(Trace.of(alone, source))).hasSizeLessThan(1_000_000).contains("9C");
    }

    // -----------------------------------------------------------------------
    // A length near Integer.MAX_VALUE does not overflow the bounds check
    // -----------------------------------------------------------------------

    @Test
    void test_parse_adversarialLongFormLengthNearIntMax_returnsFailureNotException() {
        byte[] wire = {(byte) 0x9C, (byte) 0x84, 0x7F, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF};

        assertThatCode(() -> {
            ParseResult<EmvBerTlvSpec> result = EmvBerTlvSpec.parse(PacqBuf.wrap(wire));
            assertThat(result.isFailure()).isTrue();
        }).doesNotThrowAnyException();
    }

    // -----------------------------------------------------------------------
    // A template gets a length in the long form when its content grows over 127 bytes
    // -----------------------------------------------------------------------

    @Test
    void test_serialize_childResizeCrossesShortLongFormLengthBoundary_headerRecomputesAndCascades() {
        byte[] smallWire = hex("6F0B" + "9F2608" + "0102030405060708");
        ParseResult<EmvBerTlvSpec> parsed = EmvBerTlvSpec.parse(PacqBuf.wrap(smallWire));
        assertThat(parsed.isSuccess()).withFailMessage("parse failed: %s", parsed.error()).isTrue();
        Message<EmvBerTlvSpec> message = parsed.message().get();

        byte[] largeValue = new byte[200];
        for (int i = 0; i < largeValue.length; i++) {
            largeValue[i] = (byte) i;
        }
        Message<EmvBerTlvSpec> fci = message.get(EmvTemplates.TAG_6F_FCI_TEMPLATE).get();
        Message<EmvBerTlvSpec> resizedFci = fci.with(EmvTags.TAG_9F26_APP_CRYPTOGRAM, largeValue);
        Message<EmvBerTlvSpec> resizedMessage = message.with(EmvTemplates.TAG_6F_FCI_TEMPLATE, resizedFci);

        Outcome<byte[]> reSerialized = EmvBerTlvSpec.serialize(resizedMessage);

        assertThat(reSerialized.isSuccess()).withFailMessage("serialize failed").isTrue();
        ParseResult<EmvBerTlvSpec> reparsed = EmvBerTlvSpec.parse(PacqBuf.wrap(reSerialized.get()));
        assertThat(reparsed.isSuccess()).withFailMessage("reparse failed: %s", reparsed.error()).isTrue();
        Message<EmvBerTlvSpec> reparsedFci = reparsed.message().get().get(EmvTemplates.TAG_6F_FCI_TEMPLATE).get();
        assertThat(reparsedFci.get(EmvTags.TAG_9F26_APP_CRYPTOGRAM).get()).isEqualTo(largeValue);
    }

    // -----------------------------------------------------------------------
    // Tag 57 is not displayed
    // -----------------------------------------------------------------------

    @Test
    void test_parse_tag57Track2_isHiddenOnDisplaySurface() {
        byte[] track2Value = hex("4111111111111111D251210112345000");
        byte[] wire = buildTrack2Wire(track2Value);

        ParseResult<EmvBerTlvSpec> result = EmvBerTlvSpec.parse(PacqBuf.wrap(wire));

        assertThat(result.isSuccess()).withFailMessage("parse failed: %s", result.error()).isTrue();
        FieldNode track2Node = findByTagHex(result.rootNode(), "57");
        assertThat(track2Node.effectiveSensitivity()).isEqualTo(dev.pacq.core.sensitivity.FieldSensitivity.hidden());
        assertThat(track2Node.displayValue(PacqBuf.wrap(wire))).isEqualTo("[hidden]");
    }

    private static byte[] buildTrack2Wire(byte[] track2Value) {
        byte[] wire = new byte[2 + track2Value.length];
        wire[0] = 0x57;
        wire[1] = (byte) track2Value.length;
        System.arraycopy(track2Value, 0, wire, 2, track2Value.length);
        return wire;
    }

    // -----------------------------------------------------------------------
    // childSpec: EMV data in a field of another format
    // -----------------------------------------------------------------------

    @Test
    void test_childSpecFromBuffer_validContent_parsesLikeParseAndIsCoverageComplete() {
        byte[] wire = hex("9C0100" + "6F0AA5089F2602AABB870101");

        ParseResult<EmvBerTlvSpec> result = EmvBerTlvSpec.childSpec(PacqBuf.wrap(wire)).parse(PacqBuf.wrap(wire));

        assertThat(result.isSuccess()).withFailMessage("parse failed: %s", result.error()).isTrue();
        assertThat(result.rootNode().isCoverageComplete()).isTrue();
        Message<EmvBerTlvSpec> message = result.message().get();
        assertThat(message.get(EmvTags.TAG_9C_TRANSACTION_TYPE).get()).isEqualTo(hex("00"));
        Message<EmvBerTlvSpec> fci = message.get(EmvTemplates.TAG_6F_FCI_TEMPLATE).get();
        assertThat(fci.get(EmvTemplates.TAG_A5_FCI_PROPRIETARY_TEMPLATE).isDefined()).isTrue();
    }

    @Test
    void test_childSpecFromBuffer_truncatedContent_failsParseAtSameOffsetAsParse() {
        byte[] wire = hex("9C0100" + "9F2608AABB");

        ParseResult<EmvBerTlvSpec> direct = EmvBerTlvSpec.parse(PacqBuf.wrap(wire));
        ParseResult<EmvBerTlvSpec> viaChildSpec =
                EmvBerTlvSpec.childSpec(PacqBuf.wrap(wire)).parse(PacqBuf.wrap(wire));

        assertThat(direct.isFailure()).isTrue();
        assertThat(viaChildSpec.isFailure()).isTrue();
        assertThat(viaChildSpec.error().get().byteOffset()).isEqualTo(direct.error().get().byteOffset());
    }

    @Test
    void test_childSpecFromBuffer_doesNotConsumeContent() {
        byte[] wire = hex("9C0100");
        PacqBuf content = PacqBuf.wrap(wire);

        EmvBerTlvSpec.childSpec(content);

        assertThat(content.readerIndex()).isZero();
    }

    @Test
    void test_childSpecFromMessage_parsedMessage_serializesByteIdentically() {
        byte[] wire = hex("9C0100" + "6F0AA5089F2602AABB870101");
        Message<EmvBerTlvSpec> message = EmvBerTlvSpec.parse(PacqBuf.wrap(wire)).message().get();

        Outcome<byte[]> serialized = EmvBerTlvSpec.childSpec(message).serialize(message);

        assertThat(serialized.isSuccess()).isTrue();
        assertThat(serialized.get()).isEqualTo(wire);
    }

    @Test
    void test_childSpecFromMessage_handBuiltMessage_serializesNamedTags() {
        Message<EmvBerTlvSpec> message = dev.pacq.core.MessageBuilder.forSpec(EmvBerTlvSpec.marker())
                .withField(EmvTags.TAG_9C_TRANSACTION_TYPE, hex("00"))
                .build();

        Outcome<byte[]> serialized = EmvBerTlvSpec.childSpec(message).serialize(message);

        assertThat(serialized.isSuccess()).isTrue();
        assertThat(serialized.get()).isEqualTo(hex("9C0100"));
    }

    @Test
    void test_childSpec_nullArguments_throwNullPointerException() {
        assertThatThrownBy(() -> EmvBerTlvSpec.childSpec((PacqBuf) null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> EmvBerTlvSpec.childSpec((Message<EmvBerTlvSpec>) null))
                .isInstanceOf(NullPointerException.class);
    }

    // -----------------------------------------------------------------------
    // PacqBuf.getBytes does not move the reader index
    // -----------------------------------------------------------------------

    @Test
    void test_getBytes_doesNotMoveReaderIndex() {
        PacqBuf buf = PacqBuf.wrap(hex("0102030405"));
        buf.readerIndex(2);

        byte[] peeked = buf.getBytes(0, 3);

        assertThat(peeked).isEqualTo(hex("010203"));
        assertThat(buf.readerIndex()).isEqualTo(2);
    }
}
