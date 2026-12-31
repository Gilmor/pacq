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
import dev.pacq.testfixtures.FixtureLoader;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.List;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Reads and writes the BER-TLV data in {@code src/test/resources/conformance}. The data is invented:
 * cryptograms, random numbers and issuer data are plain counting patterns.
 *
 * <p>{@link #streams()} states the bytes of every {@code <name>.bin} item by item (tag, length, value), so a
 * reader can check them against the format without running any code. {@code <name>.expected.properties}
 * holds the values a parser must return, by tag.
 */
class EmvBerTlvConformanceTest {

    private static final HexFormat HEX = HexFormat.of().withUpperCase();

    /** A file and its bytes in parts. */
    private record Written(String name, byte[] bytes) {

        @Override
        public String toString() {
            return name;
        }
    }

    private static byte[] hex(String digits) {
        return HEX.parseHex(digits);
    }

    private static Written written(String name, String... items) {
        return new Written(name, hex(String.join("", items)));
    }

    /** One line is one item: tag, length and value in hex. */
    static List<Written> streams() {
        return List.of(
                written("purchase",
                        "82" + "02" + "3900",
                        "84" + "07" + "A0000000041010",
                        "95" + "05" + "C000008000",
                        "9A" + "03" + "270315",
                        "9C" + "01" + "09",
                        "5F2A" + "02" + "0826",
                        "9F02" + "06" + "000000007350",
                        "9F1A" + "02" + "0826",
                        "9F10" + "07" + "1A1B1C1D1E1F20",
                        "9F26" + "08" + "A1A2A3A4A5A6A7A8",
                        "9F27" + "01" + "80",
                        "9F36" + "02" + "012C",
                        "9F37" + "04" + "C1C2C3C4",
                        "9F34" + "03" + "1E0300"),
                written("nineteen-tags",
                        "DF01" + "03" + "D1D2D3",
                        "87" + "01" + "01",
                        "8A" + "02" + "3035",
                        "8C" + "08" + "9F02069F1A029A03",
                        "95" + "05" + "A000048000",
                        "9A" + "03" + "270808",
                        "9B" + "02" + "E800",
                        "5F24" + "03" + "301231",
                        "5F2A" + "02" + "0752",
                        "5F34" + "01" + "03",
                        "9F02" + "06" + "000000014990",
                        "9F07" + "02" + "FF00",
                        "9F0D" + "05" + "F040008800",
                        "9F1A" + "02" + "0752",
                        "9F1E" + "08" + "5041435130303432",
                        "9F21" + "03" + "201534",
                        "9F35" + "01" + "25",
                        "9F37" + "04" + "E1E2E3E4",
                        "9F41" + "04" + "00002716"),
                written("single-tag",
                        "9A" + "03" + "270704"),
                written("text-values",
                        "50" + "0A" + "50414351204445424954",
                        "5F2D" + "04" + "6373656E",
                        "9F12" + "09" + "506163712043617264",
                        "9F1E" + "08" + "5041435130303137"),
                written("purchase-selected-tags",
                        "9F37" + "04" + "C1C2C3C4",
                        "84" + "07" + "A0000000041010",
                        "9F02" + "06" + "000000007350",
                        "9F36" + "02" + "012C",
                        "9F34" + "03" + "1E0300",
                        "9F1A" + "02" + "0826"),
                written("refund",
                        "9A" + "03" + "271121",
                        "9C" + "01" + "20",
                        "9F1A" + "02" + "0616",
                        "5F2A" + "02" + "0985",
                        "9F02" + "06" + "000000250099",
                        "9F35" + "01" + "21"),
                written("integer-negative",
                        "9F0A" + "04" + "FFFFFF38"),
                written("integer-above-signed-range",
                        "9F0A" + "04" + "80000001"),
                written("counter-above-signed-range",
                        "9F36" + "02" + "9C40"));
    }

    private static byte[] file(String name) {
        return FixtureLoader.load("conformance/" + name + ".bin");
    }

    private static Message<EmvBerTlvSpec> parsed(String name) {
        ParseResult<EmvBerTlvSpec> result = EmvBerTlvSpec.parse(PacqBuf.wrap(file(name)));
        assertThat(result.isSuccess()).as("%s: %s", name, result.error()).isTrue();
        return result.message().get();
    }

    private static FieldKey<EmvBerTlvSpec, byte[]> tag(String tagHex) {
        return FieldKey.of(tagHex);
    }

    private static String valueHex(Message<EmvBerTlvSpec> message, String tagHex) {
        return HEX.formatHex(message.get(tag(tagHex)).get());
    }

    private static String valueText(Message<EmvBerTlvSpec> message, String tagHex) {
        return new String(message.get(tag(tagHex)).get(), StandardCharsets.US_ASCII);
    }

    private static void assertReadsBackTheSame(byte[] wire) {
        ParseResult<EmvBerTlvSpec> result = EmvBerTlvSpec.parse(PacqBuf.wrap(wire));

        assertThat(result.isSuccess()).as("%s", result.error()).isTrue();
        assertThat(result.rootNode().isCoverageComplete()).isTrue();
        assertThat(EmvBerTlvSpec.serialize(result.message().get()).get()).isEqualTo(wire);
    }

    // --- every file --------------------------------------------------------------------------

    @ParameterizedTest
    @MethodSource("streams")
    void test_file_holdsTheStatedBytes(Written stream) {
        assertThat(file(stream.name())).isEqualTo(stream.bytes());
    }

    @ParameterizedTest
    @MethodSource("streams")
    void test_parse_everyFile_coversAllBytesAndWritesTheSameBytes(Written stream) {
        assertReadsBackTheSame(stream.bytes());
    }

    @ParameterizedTest
    @ValueSource(strings = {"purchase", "nineteen-tags"})
    void test_parse_fileWithExpectedValues_returnsExactlyThem(String name) throws IOException {
        Properties expected = new Properties();
        expected.load(new ByteArrayInputStream(FixtureLoader.load("conformance/" + name + ".expected.properties")));

        ParseResult<EmvBerTlvSpec> result = EmvBerTlvSpec.parse(PacqBuf.wrap(file(name)));

        assertThat(result.rootNode().children().size()).isEqualTo(expected.size());
        for (String tagHex : expected.stringPropertyNames()) {
            assertThat(valueHex(result.message().get(), tagHex)).as("tag %s", tagHex)
                    .isEqualTo(expected.getProperty(tagHex));
        }
    }

    // --- reading -----------------------------------------------------------------------------

    @Test
    void test_parse_nineteenTags_keepsTheirNumberAndOrder() {
        ParseResult<EmvBerTlvSpec> result = EmvBerTlvSpec.parse(PacqBuf.wrap(file("nineteen-tags")));

        assertThat(result.rootNode().children().map(node -> node.id().get().asText()).asJava()).containsExactly(
                "DF01", "87", "8A", "8C", "95", "9A", "9B", "5F24", "5F2A", "5F34", "9F02", "9F07",
                "9F0D", "9F1A", "9F1E", "9F21", "9F35", "9F37", "9F41");
    }

    @Test
    void test_parse_valueOfOneByte_isReturned() {
        assertThat(parsed("purchase").get(EmvTags.TAG_9F27_CRYPTOGRAM_INFO_DATA).get()).containsExactly(0x80);
    }

    @Test
    void test_parse_valueOfEightBytes_isReturned() {
        assertThat(parsed("purchase").get(EmvTags.TAG_9F26_APP_CRYPTOGRAM).get()).isEqualTo(hex("A1A2A3A4A5A6A7A8"));
    }

    @Test
    void test_parse_tagOfTwoBytes_isFoundByItsKey() {
        assertThat(parsed("purchase").get(EmvTags.TAG_5F2A_TXN_CURRENCY_CODE).get()).isEqualTo(hex("0826"));
        assertThat(parsed("nineteen-tags").get(EmvTags.TAG_5F2A_TXN_CURRENCY_CODE).get()).isEqualTo(hex("0752"));
    }

    @Test
    void test_parse_tagsNotInTheData_areEmpty() {
        Message<EmvBerTlvSpec> message = parsed("single-tag");

        assertThat(message.get(EmvTags.TAG_9A_TRANSACTION_DATE).get()).isEqualTo(hex("270704"));
        assertThat(message.get(EmvTags.TAG_9F26_APP_CRYPTOGRAM).isDefined()).isFalse();
        assertThat(message.get(tag("DF02")).isDefined()).isFalse();
    }

    @Test
    void test_parse_manyTags_tellsPresentFromMissing() {
        Message<EmvBerTlvSpec> message = parsed("purchase");

        assertThat(message.get(EmvTags.TAG_82_APP_INTERCHANGE_PROFILE).isDefined()).isTrue();
        assertThat(message.get(EmvTags.TAG_84_DF_NAME).isDefined()).isTrue();
        assertThat(message.get(EmvTags.TAG_9F36_APP_TRANSACTION_COUNTER).isDefined()).isTrue();
        assertThat(message.get(EmvTags.TAG_9F35_TERMINAL_TYPE).isDefined()).isFalse();
        assertThat(message.get(tag("DF02")).isDefined()).isFalse();
    }

    @Test
    void test_parse_textValues_areTheirAsciiBytes() {
        Message<EmvBerTlvSpec> message = parsed("text-values");

        assertThat(valueText(message, "50")).isEqualTo("PACQ DEBIT");
        assertThat(valueText(message, "5F2D")).isEqualTo("csen");
        assertThat(valueText(message, "9F12")).isEqualTo("Pacq Card");
        assertThat(message.get(EmvTags.TAG_9F1E_IFD_SERIAL_NUMBER).get())
                .isEqualTo("PACQ0017".getBytes(StandardCharsets.US_ASCII));
    }

    @Test
    void test_parse_tagWithoutConstant_isReadAndWritten() {
        byte[] wire = hex("9F7A" + "05" + "F1F2F3F4F5");

        Message<EmvBerTlvSpec> message = EmvBerTlvSpec.parse(PacqBuf.wrap(wire)).message().get();

        assertThat(EmvTags.byHex("9F7A").isDefined()).isFalse();
        assertThat(valueHex(message, "9F7A")).isEqualTo("F1F2F3F4F5");
        assertReadsBackTheSame(wire);
    }

    @Test
    void test_parse_noBytes_isAnEmptyMessage() {
        ParseResult<EmvBerTlvSpec> result = EmvBerTlvSpec.parse(PacqBuf.wrap(new byte[0]));

        assertThat(result.isSuccess()).isTrue();
        assertThat(result.rootNode().isCoverageComplete()).isTrue();
        assertThat(result.rootNode().children()).isEmpty();
    }

    // --- values as numbers -------------------------------------------------------------------

    @Test
    void test_parse_oneByteNumber_keepsItsValue() {
        byte[] terminalType = parsed("nineteen-tags").get(EmvTags.TAG_9F35_TERMINAL_TYPE).get();

        assertThat(new BigInteger(1, terminalType)).isEqualTo(37);
    }

    @Test
    void test_parse_fourByteNumber_keepsItsSign() {
        byte[] value = parsed("integer-negative")
                .get(EmvTags.TAG_9F0A_APP_SELECTION_REGISTERED_PROPRIETARY_DATA).get();

        assertThat(new BigInteger(value)).isEqualTo(-200);
    }

    @Test
    void test_parse_fourByteNumberAboveTheSignedRange_keepsItsValue() {
        byte[] value = parsed("integer-above-signed-range")
                .get(EmvTags.TAG_9F0A_APP_SELECTION_REGISTERED_PROPRIETARY_DATA).get();

        assertThat(new BigInteger(1, value)).isEqualTo(2_147_483_649L);
    }

    @Test
    void test_parse_twoByteNumberAboveTheSignedRange_keepsItsValue() {
        byte[] counter = parsed("counter-above-signed-range").get(EmvTags.TAG_9F36_APP_TRANSACTION_COUNTER).get();

        assertThat(new BigInteger(1, counter)).isEqualTo(40_000);
    }

    // --- writing -----------------------------------------------------------------------------

    @Test
    void test_serialize_oneTagOfOneByte_writesTagLengthValue() {
        Message<EmvBerTlvSpec> message = MessageBuilder.forSpec(EmvBerTlvSpec.marker())
                .withField(EmvTags.TAG_9C_TRANSACTION_TYPE, hex("17"))
                .build();

        assertThat(EmvBerTlvSpec.serialize(message).get()).isEqualTo(hex("9C" + "01" + "17"));
    }

    @Test
    void test_serialize_oneTagOfTwoBytes_writesTagLengthValue() {
        Message<EmvBerTlvSpec> message = MessageBuilder.forSpec(EmvBerTlvSpec.marker())
                .withField(EmvTags.TAG_9F1A_TERMINAL_COUNTRY_CODE, hex("0616"))
                .build();

        assertThat(EmvBerTlvSpec.serialize(message).get()).isEqualTo(hex("9F1A" + "02" + "0616"));
    }

    @Test
    void test_serialize_valueOfEightBytes_canBeReadBack() {
        Message<EmvBerTlvSpec> message = MessageBuilder.forSpec(EmvBerTlvSpec.marker())
                .withField(EmvTags.TAG_9F26_APP_CRYPTOGRAM, hex("3132333435363738"))
                .build();

        byte[] wire = EmvBerTlvSpec.serialize(message).get();

        assertThat(wire).isEqualTo(hex("9F26" + "08" + "3132333435363738"));
        assertReadsBackTheSame(wire);
    }

    @Test
    void test_serialize_twoTags_writesBothInTheOrderOfTheBuilder() {
        Message<EmvBerTlvSpec> message = MessageBuilder.forSpec(EmvBerTlvSpec.marker())
                .withField(EmvTags.TAG_9F36_APP_TRANSACTION_COUNTER, hex("0007"))
                .withField(EmvTags.TAG_82_APP_INTERCHANGE_PROFILE, hex("5800"))
                .build();

        byte[] wire = EmvBerTlvSpec.serialize(message).get();

        assertThat(wire).isEqualTo(hex("9F36" + "02" + "0007" + "82" + "02" + "5800"));
        assertThat(EmvBerTlvSpec.parse(PacqBuf.wrap(wire)).rootNode().children()).hasSize(2);
    }

    @Test
    void test_serialize_threeTags_canBeReadBack() {
        Message<EmvBerTlvSpec> message = MessageBuilder.forSpec(EmvBerTlvSpec.marker())
                .withField(EmvTags.TAG_9A_TRANSACTION_DATE, hex("270912"))
                .withField(EmvTags.TAG_9F33_TERMINAL_CAPABILITIES, hex("E0B8C8"))
                .withField(EmvTags.TAG_95_TERMINAL_VERIFICATION_RESULTS, hex("0010000000"))
                .build();

        byte[] wire = EmvBerTlvSpec.serialize(message).get();

        assertThat(wire).isEqualTo(
                hex("9A" + "03" + "270912" + "9F33" + "03" + "E0B8C8" + "95" + "05" + "0010000000"));
        assertReadsBackTheSame(wire);
    }

    @Test
    void test_serialize_messageBuiltByHand_writesTheRefund() {
        Message<EmvBerTlvSpec> message = MessageBuilder.forSpec(EmvBerTlvSpec.marker())
                .withField(EmvTags.TAG_9A_TRANSACTION_DATE, hex("271121"))
                .withField(EmvTags.TAG_9C_TRANSACTION_TYPE, hex("20"))
                .withField(EmvTags.TAG_9F1A_TERMINAL_COUNTRY_CODE, hex("0616"))
                .withField(EmvTags.TAG_5F2A_TXN_CURRENCY_CODE, hex("0985"))
                .withField(EmvTags.TAG_9F02_AMOUNT_AUTHORISED, hex("000000250099"))
                .withField(EmvTags.TAG_9F35_TERMINAL_TYPE, hex("21"))
                .build();

        Outcome<byte[]> wire = EmvBerTlvSpec.serialize(message);

        assertThat(wire.get()).isEqualTo(file("refund"));
    }

    @Test
    void test_serialize_tagsTakenFromAParsedMessage_writesOnlyThem() {
        Message<EmvBerTlvSpec> purchase = parsed("purchase");
        MessageBuilder<EmvBerTlvSpec> selected = MessageBuilder.forSpec(EmvBerTlvSpec.marker());
        for (String tagHex : List.of("9F37", "84", "9F02", "9F36", "9F34", "9F1A")) {
            selected = selected.withField(tag(tagHex), purchase.get(tag(tagHex)).get());
        }

        Outcome<byte[]> wire = EmvBerTlvSpec.serialize(selected.build());

        assertThat(wire.get()).isEqualTo(file("purchase-selected-tags"));
    }

    @Test
    void test_serialize_templateBuiltByHand_isWrittenWithItsContent() {
        Message<EmvBerTlvSpec> content = MessageBuilder.forSpec(EmvBerTlvSpec.marker())
                .withField(EmvTags.TAG_84_DF_NAME, hex("F0E0D0"))
                .build();
        Message<EmvBerTlvSpec> message = MessageBuilder.forSpec(EmvBerTlvSpec.marker())
                .withField(EmvTemplates.TAG_6F_FCI_TEMPLATE, content)
                .build();

        byte[] wire = EmvBerTlvSpec.serialize(message).get();

        assertThat(wire).isEqualTo(hex("6F" + "05" + "84" + "03" + "F0E0D0"));
        assertReadsBackTheSame(wire);
        Message<EmvBerTlvSpec> readBack = EmvBerTlvSpec.parse(PacqBuf.wrap(wire)).message().get()
                .get(EmvTemplates.TAG_6F_FCI_TEMPLATE).get();
        assertThat(valueHex(readBack, "84")).isEqualTo("F0E0D0");
    }

    @Test
    void test_serialize_emptyMessage_writesNoBytes() {
        Message<EmvBerTlvSpec> message = MessageBuilder.forSpec(EmvBerTlvSpec.marker()).build();

        assertThat(EmvBerTlvSpec.serialize(message).get()).isEmpty();
    }
}
