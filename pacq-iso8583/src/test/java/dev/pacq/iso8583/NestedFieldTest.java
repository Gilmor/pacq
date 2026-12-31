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
package dev.pacq.iso8583;

import cz.gil.outcome.Outcome;
import dev.pacq.core.FieldKey;
import dev.pacq.core.Message;
import dev.pacq.core.MessageBuilder;
import dev.pacq.core.PacqBuf;
import dev.pacq.core.ParseResult;
import dev.pacq.core.field.FieldNode;
import dev.pacq.core.field.Prefix;
import dev.pacq.core.field.PrefixKind;
import dev.pacq.core.field.StructureNode;
import dev.pacq.core.field.UnknownNode;
import dev.pacq.core.outcome.ParseError;
import dev.pacq.core.outcome.SerializationError;
import dev.pacq.core.sensitivity.FieldSensitivity;
import dev.pacq.core.sensitivity.SensitivityMasks;
import dev.pacq.core.trace.Trace;
import dev.pacq.core.trace.TraceNode;
import dev.pacq.tlv.emv.EmvBerTlvSpec;
import dev.pacq.tlv.emv.EmvTags;
import dev.pacq.tlv.emv.EmvTemplates;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** EMV data in field 55 of an invented dialect: read, written, malformed and displayed. */
class NestedFieldTest {

    private static final class MyBank {
        static final FieldKey<MyBank, String> PAN = FieldKey.of(2);
        static final FieldKey<MyBank, String> AMOUNT = FieldKey.of(4);
        static final FieldKey<MyBank, Message<EmvBerTlvSpec>> CHIP = FieldKey.of(55);
        static final FieldKey<MyBank, String> AFTER = FieldKey.of(60);

        static final FieldTable<MyBank> TABLE = FieldTable.<MyBank>builder(new MyBank())
                .field(PAN, "PAN", TextField.variable(2, 19).digits())
                .censor(FieldSensitivity.custom(SensitivityMasks.pan()))
                .field(AMOUNT, "Amount", TextField.fixed(12).digits()).censor(FieldSensitivity.none())
                .field(CHIP, "Chip data", NestedField.variable(3, 255, EmvBerTlvSpec::childSpec, EmvBerTlvSpec::childSpec))
                .field(AFTER, "After", TextField.fixed(2)).censor(FieldSensitivity.none())
                .build();
    }

    private static final HexFormat HEX = HexFormat.of().withUpperCase();
    private static final FieldKey<EmvBerTlvSpec, byte[]> TAG_5A = FieldKey.of("5A");
    private static final int CONTENT = 4 + 8 + 3;

    /** 9F02 in clear, 5A masked and 57 hidden by the EMV format itself. */
    private static final String AMOUNT_TLV = "9F0206000000012300";
    private static final String PAN_TLV = "5A084111111111111111";
    private static final String TRACK_TLV = "5707411111111111D9";

    /** A table with field 55 of the given form and sensitivity and field 60. */
    private static FieldTable<MyBank> table(NestedField<EmvBerTlvSpec> form, FieldSensitivity sensitivity) {
        return FieldTable.<MyBank>builder(new MyBank())
                .field(MyBank.CHIP, "Chip data", form).censor(sensitivity)
                .field(MyBank.AFTER, "After", TextField.fixed(2)).censor(FieldSensitivity.none())
                .build();
    }

    private static NestedField<EmvBerTlvSpec> variable(int maxLength) {
        return NestedField.variable(3, maxLength, EmvBerTlvSpec::childSpec, EmvBerTlvSpec::childSpec);
    }

    /** A message with field 55 behind the given prefix, and field 60 when {@code after} is not empty. */
    private static PacqBuf received(String prefix, String contentHex, String after) {
        return PacqBuf.wrap(HEX.parseHex("30323030" + (after.isEmpty() ? "0000000000000200" : "0000000000000210")
                + HEX.formatHex(prefix.getBytes(StandardCharsets.US_ASCII)) + contentHex
                + HEX.formatHex(after.getBytes(StandardCharsets.US_ASCII))));
    }

    private static Message<EmvBerTlvSpec> emv(int valueLength) {
        return MessageBuilder.forSpec(EmvBerTlvSpec.marker())
                .withField(EmvTags.TAG_9F10_ISSUER_APPLICATION_DATA, new byte[valueLength]).build();
    }

    private static FieldNode chip(ParseResult<?> result) {
        return result.rootNode().children().find(node -> node.id().exists(id -> id.asText().equals("55"))).get();
    }

    // --- read and written --------------------------------------------------------------------

    @Test
    void test_serialize_emvInField55_writesTheExpectedBytesAndReadsThemAgain() {
        Message<EmvBerTlvSpec> chip = MessageBuilder.forSpec(EmvBerTlvSpec.marker())
                .withField(EmvTags.TAG_9F02_AMOUNT_AUTHORISED, HEX.parseHex("000000012300"))
                .withField(TAG_5A, HEX.parseHex("4111111111111111"))
                .build();
        Message<MyBank> request = MyBank.TABLE.message("0200")
                .withField(MyBank.CHIP, chip)
                .withField(MyBank.PAN, "4111111111111111")
                .withField(MyBank.AMOUNT, "000000012300")
                .build();

        byte[] wire = MyBank.TABLE.serialize(request).get();
        ParseResult<MyBank> result = MyBank.TABLE.parse(PacqBuf.wrap(wire));

        assertThat(wire).isEqualTo(HEX.parseHex("30323030" + "5000000000000200"
                + "3136" + "34313131313131313131313131313131" + "303030303030303132333030"
                + "303139" + AMOUNT_TLV + PAN_TLV));
        Message<EmvBerTlvSpec> read = result.message().get().get(MyBank.CHIP).get();
        assertThat(read.get(EmvTags.TAG_9F02_AMOUNT_AUTHORISED).get()).isEqualTo(HEX.parseHex("000000012300"));
        assertThat(read.get(TAG_5A).get()).isEqualTo(HEX.parseHex("4111111111111111"));
        assertThat(MyBank.TABLE.serialize(result.message().get()).get()).isEqualTo(wire);
    }

    @Test
    void test_parse_emvInField55_isOneNodeWithPrefixNameAndNestedFields() {
        PacqBuf source = received("019", AMOUNT_TLV + PAN_TLV, "ZZ");

        ParseResult<MyBank> result = MyBank.TABLE.parse(source);

        Iso8583Checks.assertCoversEachByteOnce(result, source, 0, "EMV");
        FieldNode chip = chip(result);
        assertThat(chip).isInstanceOf(StructureNode.class);
        assertThat(chip.name()).contains("Chip data");
        assertThat(chip.prefixes().asJava()).containsExactly(new Prefix(PrefixKind.LENGTH, 12, 3));
        assertThat(chip.length()).isEqualTo(3 + 19);
        assertThat(chip.children().map(FieldNode::offset).asJava()).containsExactly(CONTENT, CONTENT + 9);
        assertThat(result.message().get().get(MyBank.AFTER).get()).isEqualTo("ZZ");
    }

    @Test
    void test_roundTrip_template_keepsItsNestedFields() {
        PacqBuf source = received("021", "7013" + AMOUNT_TLV + PAN_TLV, "ZZ");
        byte[] wire = source.getBytes(0, source.writerIndex());

        Message<MyBank> message = MyBank.TABLE.parse(source).message().get();

        assertThat(message.get(MyBank.CHIP).get().get(EmvTemplates.TAG_70_RESPONSE_MESSAGE_TEMPLATE).get()
                .get(TAG_5A).get()).isEqualTo(HEX.parseHex("4111111111111111"));
        assertThat(MyBank.TABLE.serialize(message).get()).isEqualTo(wire);
    }

    @Test
    void test_roundTrip_emptyContent_isAnEmptyMessage() {
        PacqBuf source = received("000", "", "ZZ");
        byte[] wire = source.getBytes(0, source.writerIndex());

        Message<MyBank> message = MyBank.TABLE.parse(source).message().get();

        assertThat(message.get(MyBank.CHIP).get().fieldIds()).isEmpty();
        assertThat(MyBank.TABLE.serialize(message).get()).isEqualTo(wire);
    }

    @Test
    void test_parse_fromTheReaderIndex_readsTheSameNestedMessage() {
        byte[] message = received("009", AMOUNT_TLV, "ZZ").getBytes(0, CONTENT + 9 + 2);
        byte[] shifted = new byte[message.length + 5];
        System.arraycopy(message, 0, shifted, 5, message.length);
        PacqBuf source = PacqBuf.wrap(shifted);
        source.readerIndex(5);

        ParseResult<MyBank> result = MyBank.TABLE.parse(source);

        Iso8583Checks.assertCoversEachByteOnce(result, source, 5, "shifted");
        assertThat(result.message().get().get(MyBank.CHIP).get().get(EmvTags.TAG_9F02_AMOUNT_AUTHORISED).get())
                .isEqualTo(HEX.parseHex("000000012300"));
    }

    // --- length ------------------------------------------------------------------------------

    @Test
    void test_variable_maxLength_holdsForReadingAndWriting() {
        FieldTable<MyBank> table = table(variable(10), FieldSensitivity.none());

        byte[] atTheLimit = table.serialize(table.message("0200").withField(MyBank.CHIP, emv(7)).build()).get();
        Outcome<byte[]> tooLong = table.serialize(table.message("0200").withField(MyBank.CHIP, emv(8)).build());
        ParseResult<MyBank> tooLongRead = table.parse(received("011", "9F1008" + "00".repeat(8), ""));

        assertThat(atTheLimit).isEqualTo(received("010", "9F1007" + "00".repeat(7), "").getBytes(0, CONTENT + 10));
        assertThat(table.parse(PacqBuf.wrap(atTheLimit)).isSuccess()).isTrue();
        assertThat(tooLong.causeOption().get().message()).contains("field 55 (Chip data)").contains("11").contains("10");
        assertThat(tooLongRead.error().get().byteOffset()).isEqualTo(12);
        assertThat(tooLongRead.error().get().message()).contains("field 55 (Chip data)").contains("10");
    }

    @Test
    void test_fixed_otherLength_isRefusedOnBothSides() {
        FieldTable<MyBank> table = table(
                NestedField.fixed(10, EmvBerTlvSpec::childSpec, EmvBerTlvSpec::childSpec), FieldSensitivity.none());

        byte[] wire = table.serialize(table.message("0200").withField(MyBank.CHIP, emv(7))
                .withField(MyBank.AFTER, "ZZ").build()).get();

        assertThat(wire).isEqualTo(received("", "9F1007" + "00".repeat(7), "ZZ").getBytes(0, 12 + 10 + 2));
        ParseResult<MyBank> read = table.parse(PacqBuf.wrap(wire));
        assertThat(read.message().get().get(MyBank.AFTER).get()).isEqualTo("ZZ");
        assertThat(chip(read).prefixes()).isEmpty();
        for (int length : new int[] {6, 8}) {
            assertThat(table.serialize(table.message("0200").withField(MyBank.CHIP, emv(length)).build())
                    .causeOption().get().message()).contains("field 55 (Chip data)").contains("got " + (length + 3));
        }
        ParseError cut = table.parse(received("", "9F1007" + "00".repeat(6), "")).error().get();
        assertThat(cut.byteOffset()).isEqualTo(12);
        assertThat(cut.message()).contains("field 55 (Chip data)");
    }

    // --- malformed ---------------------------------------------------------------------------

    @Test
    void test_parse_brokenEmv_hasTheAbsoluteOffsetAndKeepsWhatWasRead() {
        PacqBuf source = received("012", "95050000008000" + "9F2608" + "4111", "ZZ");

        ParseResult<MyBank> result = MyBank.TABLE.parse(source);

        assertThat(result.isFailure()).isTrue();
        assertThat(result.error().get().byteOffset()).isEqualTo(CONTENT);
        assertThat(result.error().get().message()).contains("field 55");
        assertThat(result.error().get().deepest().byteOffset()).isEqualTo(CONTENT + 7 + 3);
        Iso8583Checks.assertCoversEachByteOnce(result, source, 0, "broken EMV");
        FieldNode chip = chip(result);
        assertThat(chip.children().head().id().get().asText()).isEqualTo("95");
        assertThat(chip.children().last()).isInstanceOf(UnknownNode.class);
        assertThat(Iso8583Checks.everythingPrinted(result, source)).doesNotContain("4111");
    }

    @Test
    void test_parse_errorInsideATemplate_hasTheAbsoluteOffset() {
        PacqBuf source = received("014", "700C" + "95050000008000" + "9F2608" + "4111", "");

        ParseResult<MyBank> result = MyBank.TABLE.parse(source);

        assertThat(result.error().get().deepest().byteOffset()).isEqualTo(CONTENT + 2 + 7 + 3);
        assertThat(chip(result).children().head().children().head().id().get().asText()).isEqualTo("95");
    }

    @Test
    void test_parse_brokenPrefixOrCutContent_failsInTheFieldAndCoversEachByte() {
        record Case(String prefix, String content, int offset) {
        }
        for (Case each : List.of(new Case("", "", 12), new Case("00", "", 12), new Case("0X9", AMOUNT_TLV, 13),
                new Case("010", AMOUNT_TLV, CONTENT), new Case("999", AMOUNT_TLV, 12))) {
            PacqBuf source = received(each.prefix(), each.content(), "");

            ParseResult<MyBank> result = MyBank.TABLE.parse(source);

            assertThat(result.error().get().byteOffset()).as("%s", each).isEqualTo(each.offset());
            assertThat(result.error().get().message()).as("%s", each).contains("field 55 (Chip data)");
            Iso8583Checks.assertCoversEachByteOnce(result, source, 0, each.toString());
        }
    }

    @Test
    void test_parse_messageCutAtEveryLength_neverThrowsAndShowsNoPan() {
        PacqBuf whole = received("019", AMOUNT_TLV + PAN_TLV, "ZZ");
        for (int length = 0; length < whole.writerIndex(); length++) {
            PacqBuf source = PacqBuf.wrap(Arrays.copyOf(whole.getBytes(0, whole.writerIndex()), length));

            ParseResult<MyBank> result = MyBank.TABLE.parse(source);

            assertThat(result.isFailure()).as("length %d", length).isTrue();
            Iso8583Checks.assertCoversEachByteOnce(result, source, 0, "length " + length);
            assertThat(Iso8583Checks.everythingPrinted(result, source)).as("length %d", length).doesNotContain("4111");
        }
    }

    @Test
    void test_serialize_nestedValueRefusedByItsFormat_namesTheFieldWithoutTheValue() {
        Message<EmvBerTlvSpec> notATag = MessageBuilder.forSpec(EmvBerTlvSpec.marker())
                .withField(FieldKey.<EmvBerTlvSpec, byte[]>of("XX"), HEX.parseHex("4111111111111111")).build();

        SerializationError refused = (SerializationError) MyBank.TABLE
                .serialize(MyBank.TABLE.message("0200").withField(MyBank.CHIP, notATag).build()).causeOption().get();
        String error = refused.message();
        String otherType = MyBank.TABLE.serialize(MyBank.TABLE.message("0200")
                .withField(FieldKey.<MyBank, String>of(55), "4111111111111111").build()).causeOption().get().message();

        assertThat(error).contains("field 55 (Chip data)").contains("XX").doesNotContain("4111");
        assertThat(refused.causes()).hasSize(1);
        assertThat(refused.causes().head()).isEqualTo(EmvBerTlvSpec.serialize(notATag).causeOption().get());
        assertThat(refused.toString()).doesNotContain("4111");
        assertThat(otherType).contains("field 55 (Chip data)").contains("Message").doesNotContain("4111");
    }

    // --- nesting -----------------------------------------------------------------------------

    /** {@code levels} EMV templates inside each other around tag 9C. */
    private static Message<EmvBerTlvSpec> templates(int levels) {
        Message<EmvBerTlvSpec> message = MessageBuilder.forSpec(EmvBerTlvSpec.marker())
                .withField(EmvTags.TAG_9C_TRANSACTION_TYPE, new byte[] {0x20}).build();
        for (int level = 0; level < levels; level++) {
            message = MessageBuilder.forSpec(EmvBerTlvSpec.marker())
                    .withField(EmvTemplates.TAG_70_RESPONSE_MESSAGE_TEMPLATE, message).build();
        }
        return message;
    }

    @Test
    void test_nesting_98TemplatesInTheField_isTheLimitForReadingAndWriting() {
        FieldTable<MyBank> table = table(variable(999), FieldSensitivity.none());
        for (int levels = 0; levels <= 98; levels++) {
            byte[] wire = table.serialize(table.message("0200").withField(MyBank.CHIP, templates(levels)).build()).get();
            ParseResult<MyBank> result = table.parse(PacqBuf.wrap(wire));
            assertThat(result.isSuccess()).as("%d levels: %s", levels, result.error()).isTrue();
            assertThat(table.serialize(result.message().get()).get()).isEqualTo(wire);
        }
        for (int levels : new int[] {99, 100, 101, 20_000}) {
            Outcome<byte[]> refused =
                    table.serialize(table.message("0200").withField(MyBank.CHIP, templates(levels)).build());
            assertThat(refused.isFailure()).as("%d levels", levels).isTrue();
            assertThat(refused.causeOption().get().message()).contains("field 55 (Chip data)")
                    .contains("depth limit 100").hasSizeLessThan(10_000);
        }
        String content = HEX.formatHex(EmvBerTlvSpec.serialize(templates(99)).get());
        ParseResult<MyBank> tooDeep = table.parse(received("%03d".formatted(content.length() / 2), content, ""));
        assertThat(tooDeep.error().get().deepest().expected()).isEqualTo("RECURSION_LIMIT_EXCEEDED");
    }

    @Test
    void test_nesting_fixedLengthField_hasTheSameLimit() {
        int length = EmvBerTlvSpec.serialize(templates(98)).get().length;
        FieldTable<MyBank> table = table(NestedField.fixed(length, EmvBerTlvSpec::childSpec, EmvBerTlvSpec::childSpec),
                FieldSensitivity.none());

        assertThat(table.serialize(table.message("0200").withField(MyBank.CHIP, templates(98)).build()).isSuccess())
                .isTrue();
        assertThat(table.serialize(table.message("0200").withField(MyBank.CHIP, templates(99)).build())
                .causeOption().get().message()).contains("depth limit 100");
    }

    // --- removal -----------------------------------------------------------------------------

    @Test
    void test_without_tagOfTheNestedMessage_isMissingInTheContent() {
        Message<MyBank> request = MyBank.TABLE.parse(received("019", AMOUNT_TLV + PAN_TLV, "ZZ")).message().get();

        Message<MyBank> changed = request.withFieldTransform(MyBank.CHIP, chip -> chip.without(TAG_5A));

        assertThat(MyBank.TABLE.serialize(changed).get()).isEqualTo(received("009", AMOUNT_TLV, "ZZ").getBytes(0, 26));
        assertThat(MyBank.TABLE.serialize(request.without(MyBank.CHIP)).get())
                .isEqualTo(HEX.parseHex("30323030" + "0000000000000010" + "5A5A"));
    }

    // --- sensitivity -------------------------------------------------------------------------

    /** The display values of 9F02, 5A and 57 when field 55 has the given table. */
    private static List<String> shown(FieldTable<MyBank> table) {
        PacqBuf source = received("028", AMOUNT_TLV + PAN_TLV + TRACK_TLV, "");
        ParseResult<MyBank> result = table.parse(source);
        assertThat(result.isSuccess()).as("%s", result.error()).isTrue();
        TraceNode chip = Trace.of(result, source).root().children().last();
        assertThat(chip.displayValue()).isEmpty();
        assertThat(Iso8583Checks.everythingPrinted(result, source)).doesNotContain("411111");
        return chip.children().map(TraceNode::displayValue).asJava();
    }

    @Test
    void test_sensitivity_fieldWithoutCensor_masksEveryNestedValue() {
        assertThat(shown(MyBank.TABLE)).containsExactly("******", "********", "[hidden]");
    }

    @Test
    void test_sensitivity_none_leavesItToTheNestedFormat() {
        assertThat(shown(table(variable(255), FieldSensitivity.none())))
                .containsExactly("000000012300", "********", "[hidden]");
    }

    @Test
    void test_sensitivity_hidden_hidesEveryNestedValue() {
        assertThat(shown(table(variable(255), FieldSensitivity.hidden())))
                .containsExactly("[hidden]", "[hidden]", "[hidden]");
    }

    /** A custom mask replaces the stars of the nested format, as the Javadoc of NestedField warns. */
    @Test
    void test_sensitivity_custom_replacesTheMaskOfTheNestedFormat() {
        assertThat(shown(table(variable(255), FieldSensitivity.custom(SensitivityMasks.pan()))))
                .containsExactly("303000012300", "3030303011111111", "[hidden]");
    }

    // --- declaration -------------------------------------------------------------------------

    @Test
    void test_functionThatReturnsNull_isNamed() {
        FieldTable<MyBank> table = table(NestedField.variable(3, 255, content -> null, message -> null),
                FieldSensitivity.none());

        assertThatThrownBy(() -> table.parse(received("009", AMOUNT_TLV, "")))
                .isInstanceOf(NullPointerException.class).hasMessageContaining("forReading")
                .hasMessageContaining("field 55 (Chip data)");
        assertThatThrownBy(() -> table.serialize(table.message("0200").withField(MyBank.CHIP, emv(1)).build()))
                .isInstanceOf(NullPointerException.class).hasMessageContaining("forWriting");
    }

    @Test
    void test_serialize_parsedEmvWithALongerLengthForm_writesTheShortestForm() {
        Message<MyBank> message = MyBank.TABLE.parse(received("004", "95810100", "")).message().get();

        assertThat(MyBank.TABLE.serialize(message).get()).isEqualTo(received("003", "950100", "").getBytes(0, 18));
    }

    @Test
    void test_declaration_wrongArgument_throws() {
        for (int prefixDigits : new int[] {-1, 0, 10}) {
            assertThatThrownBy(() -> NestedField.<EmvBerTlvSpec>variable(prefixDigits, 1, EmvBerTlvSpec::childSpec,
                    EmvBerTlvSpec::childSpec)).isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("prefixDigits");
        }
        assertThatThrownBy(() -> variable(1000)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> variable(-1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> NestedField.<EmvBerTlvSpec>fixed(-1, EmvBerTlvSpec::childSpec,
                EmvBerTlvSpec::childSpec)).isInstanceOf(IllegalArgumentException.class);
        Function<PacqBuf, dev.pacq.core.PacqSpec<EmvBerTlvSpec>> reading = EmvBerTlvSpec::childSpec;
        assertThatThrownBy(() -> NestedField.fixed(1, reading, null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> NestedField.<EmvBerTlvSpec>variable(1, 1, null, EmvBerTlvSpec::childSpec))
                .isInstanceOf(NullPointerException.class);
        assertThat(variable(999)).isNotNull();
    }
}
