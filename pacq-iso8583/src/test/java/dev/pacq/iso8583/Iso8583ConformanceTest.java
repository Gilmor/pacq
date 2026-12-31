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
import dev.pacq.testfixtures.FixtureLoader;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.List;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Reads and writes the messages in {@code src/test/resources/conformance}. The messages are invented; their
 * card numbers are public test numbers or plain digit patterns.
 *
 * <p>{@link #messages()} states the bytes of every {@code <name>.bin} field by field, so a reader can check
 * them against the format without running any code. {@code <name>.expected.properties} holds the values a
 * parser must return, by field number; the message type is under {@code MTI}.
 */
class Iso8583ConformanceTest {

    private static final HexFormat HEX = HexFormat.of().withUpperCase();

    /** A message file and its bytes in parts. */
    private record Written(String name, byte[] bytes) {

        @Override
        public String toString() {
            return name;
        }
    }

    private static byte[] text(String ascii) {
        return ascii.getBytes(StandardCharsets.US_ASCII);
    }

    private static byte[] hex(String digits) {
        return HEX.parseHex(digits);
    }

    private static Written written(String name, byte[]... parts) {
        ByteArrayOutputStream all = new ByteArrayOutputStream();
        for (byte[] part : parts) {
            all.writeBytes(part);
        }
        return new Written(name, all.toByteArray());
    }

    /** Message type, bitmap, then the fields 2, 3, 4, 11, 12 and, where the bitmap says so, 41 and 52. */
    static List<Written> messages() {
        return List.of(
                written("financial-request",
                        text("1200"), hex("7030000000000000"),
                        text("14" + "30569309025904"),
                        text("200000"),
                        text("000000031980"),
                        text("730164"),
                        text("280229235959")),
                written("authorization-request",
                        text("1100"), hex("7030000000000000"),
                        text("16" + "5413330089010434"),
                        text("003000"),
                        text("000000004275"),
                        text("104233"),
                        text("270315091542")),
                written("terminal-id",
                        text("1100"), hex("7030000000800000"),
                        text("15" + "378282246310005"),
                        text("000000"),
                        text("000000018650"),
                        text("000386"),
                        text("270704183007"),
                        text("PACQ0017")),
                written("terminal-id-and-pin-block",
                        text("1200"), hex("7030000000801000"),
                        text("16" + "5555555555554444"),
                        text("010000"),
                        text("000000120000"),
                        text("450917"),
                        text("271121080640"),
                        text("PACQ0042"),
                        hex("F0E1D2C3B4A59687")),
                written("amount-zero",
                        text("1100"), hex("7030000000000000"),
                        text("16" + "4111111111111111"),
                        text("310000"),
                        text("000000000000"),
                        text("617359"),
                        text("270419112736")),
                written("amount-maximum",
                        text("1100"), hex("7030000000000000"),
                        text("16" + "5413330089010434"),
                        text("090000"),
                        text("999999999999"),
                        text("358206"),
                        text("280516173428")),
                written("pan-one-digit",
                        text("1100"), hex("7030000000000000"),
                        text("01" + "7"),
                        text("300000"),
                        text("000000006400"),
                        text("812340"),
                        text("270912141516")),
                written("pan-nineteen-digits",
                        text("1100"), hex("7030000000000000"),
                        text("19" + "9081726354453627189"),
                        text("011000"),
                        text("000000052075"),
                        text("290817"),
                        text("270808200000")));
    }

    private static byte[] file(String name) {
        return FixtureLoader.load("conformance/" + name + ".bin");
    }

    private static Message<Iso8583Spec> parsed(String name) {
        ParseResult<Iso8583Spec> result = Iso8583Spec.parse(PacqBuf.wrap(file(name)));
        assertThat(result.isSuccess()).as("%s: %s", name, result.error()).isTrue();
        return result.message().get();
    }

    private static Properties expectedValues(String name) throws IOException {
        Properties values = new Properties();
        values.load(new ByteArrayInputStream(FixtureLoader.load("conformance/" + name + ".expected.properties")));
        return values;
    }

    private static String valueAsText(Message<Iso8583Spec> message, String field) {
        if ("MTI".equals(field)) {
            return message.get(Iso8583Fields.MTI).get();
        }
        Object value = message.get(FieldKey.<Iso8583Spec, Object>of(Integer.parseInt(field))).get();
        return value instanceof byte[] bytes ? HEX.formatHex(bytes) : value.toString();
    }

    // --- every message file ------------------------------------------------------------------

    @ParameterizedTest
    @MethodSource("messages")
    void test_file_holdsTheStatedBytes(Written message) {
        assertThat(file(message.name())).isEqualTo(message.bytes());
    }

    @ParameterizedTest
    @MethodSource("messages")
    void test_parse_everyMessage_returnsTheExpectedValuesAndWritesTheSameBytes(Written message) throws IOException {
        Properties expected = expectedValues(message.name());

        ParseResult<Iso8583Spec> result = Iso8583Spec.parse(PacqBuf.wrap(message.bytes()));

        assertThat(result.isSuccess()).as("%s", result.error()).isTrue();
        assertThat(result.rootNode().isCoverageComplete()).isTrue();
        assertThat(result.rootNode().children().size()).as("the expected fields and the bitmap")
                .isEqualTo(expected.size() + 1);
        for (String field : expected.stringPropertyNames()) {
            assertThat(valueAsText(result.message().get(), field)).as("field %s", field)
                    .isEqualTo(expected.getProperty(field));
        }
        assertThat(Iso8583Spec.serialize(result.message().get()).get()).isEqualTo(message.bytes());
    }

    // --- what each message shows -------------------------------------------------------------

    @Test
    void test_serialize_messageBuiltByHand_writesTheFinancialRequest() {
        Message<Iso8583Spec> message = MessageBuilder.forSpec(Iso8583Spec.marker())
                .withField(Iso8583Fields.MTI, "1200")
                .withField(Iso8583Fields.F002_PAN, "30569309025904")
                .withField(Iso8583Fields.F003_PROC_CODE, "200000")
                .withField(Iso8583Fields.F004_AMOUNT, "000000031980")
                .withField(Iso8583Fields.F011_STAN, "730164")
                .withField(Iso8583Fields.F012_DATETIME, "280229235959")
                .build();

        Outcome<byte[]> wire = Iso8583Spec.serialize(message);

        assertThat(wire.get()).isEqualTo(file("financial-request"));
    }

    @Test
    void test_parse_authorizationRequest_returnsEveryField() {
        Message<Iso8583Spec> message = parsed("authorization-request");

        assertThat(message.get(Iso8583Fields.MTI).get()).isEqualTo("1100");
        assertThat(message.get(Iso8583Fields.F002_PAN).get()).isEqualTo("5413330089010434");
        assertThat(message.get(Iso8583Fields.F003_PROC_CODE).get()).isEqualTo("003000");
        assertThat(message.get(Iso8583Fields.F004_AMOUNT).get()).isEqualTo("000000004275");
        assertThat(message.get(Iso8583Fields.F011_STAN).get()).isEqualTo("104233");
        assertThat(message.get(Iso8583Fields.F012_DATETIME).get()).isEqualTo("270315091542");
        assertThat(message.get(Iso8583Fields.F041_TERMINAL_ID).isDefined()).isFalse();
    }

    @Test
    void test_parse_terminalId_isReadBehindTheFieldsWithLowerNumbers() {
        Message<Iso8583Spec> message = parsed("terminal-id");

        assertThat(message.get(Iso8583Fields.F002_PAN).get()).isEqualTo("378282246310005");
        assertThat(message.get(Iso8583Fields.F041_TERMINAL_ID).get()).isEqualTo("PACQ0017");
        assertThat(message.get(Iso8583Fields.F052_PIN_BLOCK).isDefined()).isFalse();
    }

    @Test
    void test_parse_pinBlock_isReadAsEightRawBytes() {
        Message<Iso8583Spec> message = parsed("terminal-id-and-pin-block");

        assertThat(message.get(Iso8583Fields.F002_PAN).get()).isEqualTo("5555555555554444");
        assertThat(message.get(Iso8583Fields.F041_TERMINAL_ID).get()).isEqualTo("PACQ0042");
        assertThat(message.get(Iso8583Fields.F052_PIN_BLOCK).get()).isEqualTo(hex("F0E1D2C3B4A59687"));
    }

    @Test
    void test_parse_amountZero_keepsTheLeadingZeros() {
        Message<Iso8583Spec> message = parsed("amount-zero");

        assertThat(message.get(Iso8583Fields.F004_AMOUNT).get()).isEqualTo("0".repeat(12));
        assertThat(message.get(Iso8583Fields.F011_STAN).get()).isEqualTo("617359");
    }

    @Test
    void test_parse_amountMaximum_returnsTwelveNines() {
        Message<Iso8583Spec> message = parsed("amount-maximum");

        assertThat(message.get(Iso8583Fields.F004_AMOUNT).get()).isEqualTo("9".repeat(12));
        assertThat(message.get(Iso8583Fields.F011_STAN).get()).isEqualTo("358206");
    }

    @Test
    void test_parse_panOfOneDigit_isReadByItsLengthPrefix() {
        assertThat(parsed("pan-one-digit").get(Iso8583Fields.F002_PAN).get()).isEqualTo("7");
    }

    @Test
    void test_parse_panOfNineteenDigits_isReadWhole() {
        assertThat(parsed("pan-nineteen-digits").get(Iso8583Fields.F002_PAN).get())
                .hasSize(19).isEqualTo("9081726354453627189");
    }

    // --- messages without a file -------------------------------------------------------------

    @Test
    void test_build_severalFields_areReturnedByTheirKeys() {
        Message<Iso8583Spec> message = MessageBuilder.forSpec(Iso8583Spec.marker())
                .withField(Iso8583Fields.MTI, "1804")
                .withField(Iso8583Fields.F002_PAN, "4111111111111111")
                .withField(Iso8583Fields.F004_AMOUNT, "000000000350")
                .withField(Iso8583Fields.F011_STAN, "660021")
                .withField(Iso8583Fields.F041_TERMINAL_ID, "KIOSK-07")
                .build();

        assertThat(message.get(Iso8583Fields.MTI).get()).isEqualTo("1804");
        assertThat(message.get(Iso8583Fields.F002_PAN).get()).isEqualTo("4111111111111111");
        assertThat(message.get(Iso8583Fields.F004_AMOUNT).get()).isEqualTo("000000000350");
        assertThat(message.get(Iso8583Fields.F011_STAN).get()).isEqualTo("660021");
        assertThat(message.get(Iso8583Fields.F041_TERMINAL_ID).get()).isEqualTo("KIOSK-07");
    }

    @Test
    void test_build_withTerminalId_leavesThePinBlockEmpty() {
        Message<Iso8583Spec> message = MessageBuilder.forSpec(Iso8583Spec.marker())
                .withField(Iso8583Fields.MTI, "1804")
                .withField(Iso8583Fields.F041_TERMINAL_ID, "KIOSK-08")
                .build();

        assertThat(message.get(Iso8583Fields.F041_TERMINAL_ID).get()).isEqualTo("KIOSK-08");
        assertThat(message.get(Iso8583Fields.F052_PIN_BLOCK).isDefined()).isFalse();
    }

    @Test
    void test_build_messageTypeOnly_leavesTheTerminalIdEmpty() {
        Message<Iso8583Spec> message = MessageBuilder.forSpec(Iso8583Spec.marker())
                .withField(Iso8583Fields.MTI, "1804")
                .build();

        assertThat(message.get(Iso8583Fields.F041_TERMINAL_ID).isDefined()).isFalse();
    }
}
