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
package dev.pacq.gicc;

import dev.pacq.core.FieldId;
import dev.pacq.core.Message;
import dev.pacq.core.MessageBuilder;
import dev.pacq.core.PacqBuf;
import dev.pacq.core.ParseResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.TreeMap;

import static org.assertj.core.api.Assertions.assertThat;

/** Three whole messages written by hand, each read and written. */
class GiccMessageTest {

    private static final GiccSpec GICC = GiccSpec.standard();

    @Test
    void test_parse_authorization_givesEachValue() {
        assertThat(Samples.text(Samples.parsed(GICC, Samples.AUTHORIZATION))).isEqualTo("{MTI=0200, "
                + "BITMAP=7020048020809290, 2=" + Samples.PAN + ", 3=000000, 4=000000012300, 11=000042, 22=051, 25=00, "
                + "35=" + Samples.TRACK2 + ", 41=TERM0001, 49=978, 52=a1b2c3d4e5f60718, "
                + "55={1=1122334455667788, 5=0042, 9=000000012300}, "
                + "57={1=00000001, 2=f0}, "
                + "60={30=739 , 40=05, 52={1=1, 2=0}}}");
    }

    @Test
    void test_serialize_authorization_givesTheBytesOfTheSpecification() {
        Message<ChipData> chip = MessageBuilder.forSpec(ChipData.marker())
                .withField(ChipData.APPLICATION_CRYPTOGRAM, Samples.hex("1122334455667788"))
                .withField(ChipData.APPLICATION_TRANSACTION_COUNTER, Samples.hex("0042"))
                .withField(ChipData.TRANSACTION_AMOUNT, Samples.hex("000000012300"))
                .build();
        Message<SecuritySequence> security = MessageBuilder.forSpec(SecuritySequence.marker())
                .withField(SecuritySequence.SEQUENCE_NUMBER, "00000001")
                .withField(SecuritySequence.GENERATION_NUMBER, Samples.hex("F0"))
                .build();
        Message<PointOfServiceData> place = MessageBuilder.forSpec(PointOfServiceData.marker())
                .withField(PointOfServiceData.OPERATING_ENVIRONMENT, "1")
                .withField(PointOfServiceData.CARDHOLDER_PRESENCE, "0")
                .build();
        Message<AdditionalData> additional = MessageBuilder.forSpec(AdditionalData.marker())
                .withField(AdditionalData.CVV2, Samples.CVV2 + " ")
                .withField(AdditionalData.ECOMMERCE_INDICATOR, "05")
                .withField(AdditionalData.POINT_OF_SERVICE_DATA, place)
                .build();
        Message<GiccSpec> message = GICC.message("0200")
                .withField(GiccSpec.ADDITIONAL_DATA, additional)
                .withField(GiccSpec.PAN, Samples.PAN)
                .withField(GiccSpec.PROCESSING_CODE, "000000")
                .withField(GiccSpec.TRANSACTION_AMOUNT, "000000012300")
                .withField(GiccSpec.STAN, "000042")
                .withField(GiccSpec.POS_ENTRY_MODE, "051")
                .withField(GiccSpec.POS_CONDITION_CODE, "00")
                .withField(GiccSpec.TRACK2, Samples.TRACK2)
                .withField(GiccSpec.TERMINAL_ID, "TERM0001")
                .withField(GiccSpec.CURRENCY_CODE, "978")
                .withField(GiccSpec.PIN_BLOCK, Samples.hex(Samples.PIN_BLOCK))
                .withField(GiccSpec.CHIP_DATA, chip)
                .withField(GiccSpec.SECURITY_SEQUENCE, security)
                .build();

        assertThat(Samples.written(GICC.serialize(message))).isEqualToIgnoringCase(Samples.AUTHORIZATION);
    }

    @Test
    void test_response_isReadAndWritten() {
        assertThat(Samples.text(Samples.parsed(GICC, Samples.RESPONSE))).isEqualTo("{MTI=0210, "
                + "BITMAP=3020000006900000, 3=000000, 4=000000012300, 11=000042, 38=A12345, 39=00, 41=TERM0001, "
                + "44=GENEHMIGT}");

        Message<GiccSpec> message = GICC.message("0210")
                .withField(GiccSpec.PROCESSING_CODE, "000000")
                .withField(GiccSpec.TRANSACTION_AMOUNT, "000000012300")
                .withField(GiccSpec.STAN, "000042")
                .withField(GiccSpec.AUTHORIZATION_CODE, "A12345")
                .withField(GiccSpec.RESPONSE_CODE, "00")
                .withField(GiccSpec.TERMINAL_ID, "TERM0001")
                .withField(GiccSpec.ADDITIONAL_RESPONSE_DATA, "GENEHMIGT")
                .build();
        assertThat(Samples.written(GICC.serialize(message))).isEqualToIgnoringCase(Samples.RESPONSE);
    }

    @Test
    void test_settlement_isReadAndWritten() {
        assertThat(Samples.text(Samples.parsed(GICC, Samples.SETTLEMENT))).isEqualTo("{MTI=0500, "
                + "BITMAP=a0200000008000004078078080000001, 3=920000, 11=000043, 41=TERM0001, 66=1, "
                + "74=0000000002, 75=0000000000, 76=0000000015, 77=0000000001, "
                + "86=0000000000004500, 87=0000000000000000, 88=0000000000123400, 89=0000000000000700, "
                + "97={1=D, 2=0000000000118200}, 128=0102030405060708}");

        Message<GiccSpec> message = GICC.message("0500")
                .withField(GiccSpec.PROCESSING_CODE, "920000")
                .withField(GiccSpec.STAN, "000043")
                .withField(GiccSpec.TERMINAL_ID, "TERM0001")
                .withField(GiccSpec.SETTLEMENT_CODE, "1")
                .withField(GiccSpec.CREDITS_NUMBER, "0000000002")
                .withField(GiccSpec.CREDIT_REVERSALS_NUMBER, "0000000000")
                .withField(GiccSpec.DEBITS_NUMBER, "0000000015")
                .withField(GiccSpec.DEBIT_REVERSALS_NUMBER, "0000000001")
                .withField(GiccSpec.CREDITS_AMOUNT, "0000000000004500")
                .withField(GiccSpec.CREDIT_REVERSALS_AMOUNT, "0000000000000000")
                .withField(GiccSpec.DEBITS_AMOUNT, "0000000000123400")
                .withField(GiccSpec.DEBIT_REVERSALS_AMOUNT, "0000000000000700")
                .withField(GiccSpec.NET_AMOUNT, MessageBuilder.forSpec(NetAmount.marker())
                        .withField(NetAmount.SIGN, "D")
                        .withField(NetAmount.AMOUNT, "0000000000118200")
                        .build())
                .withField(GiccSpec.MAC_128, Samples.hex("0102030405060708"))
                .build();
        assertThat(Samples.written(GICC.serialize(message))).isEqualToIgnoringCase(Samples.SETTLEMENT);
    }

    @ParameterizedTest
    @ValueSource(strings = {Samples.AUTHORIZATION, Samples.RESPONSE, Samples.SETTLEMENT})
    void test_serialize_parsedMessage_givesTheSameBytes(String wire) {
        assertThat(Samples.written(GICC.serialize(Samples.parsed(GICC, wire)))).isEqualToIgnoringCase(wire);
    }

    // --- the files in src/test/resources/conformance --------------------------------------------------------

    private static byte[] file(String name) throws IOException {
        try (InputStream in = GiccMessageTest.class.getResourceAsStream("/conformance/" + name)) {
            return Objects.requireNonNull(in, name).readAllBytes();
        }
    }

    /** Adds the values of {@code message}; a part of a nested one is under {@code 60.52.1}. The bitmap is left out. */
    private static void addValues(String prefix, Message<?> message, Map<String, String> values) {
        for (FieldId id : message.fieldIds()) {
            Object value = message.navigate(id).get();
            if (value instanceof Message<?> nested) {
                addValues(prefix + id.asText() + ".", nested, values);
            } else if (!"BITMAP".equals(id.asText())) {
                values.put(prefix + id.asText(), value instanceof byte[] bytes
                        ? Samples.hex(bytes).toUpperCase(Locale.ROOT) : value.toString());
            }
        }
    }

    /** {@link Samples} states the bytes field by field, {@code <name>.expected.properties} what a parser returns. */
    @ParameterizedTest
    @CsvSource({
        "authorization-request,  " + Samples.AUTHORIZATION,
        "authorization-response, " + Samples.RESPONSE,
        "settlement-request,     " + Samples.SETTLEMENT})
    void test_file_hasTheStatedBytesAndGivesTheExpectedValues(String name, String wire) throws IOException {
        Properties expected = new Properties();
        expected.load(new ByteArrayInputStream(file(name + ".expected.properties")));
        byte[] bytes = file(name + ".bin");

        assertThat(Samples.hex(bytes)).isEqualToIgnoringCase(wire);
        Message<GiccSpec> message = GICC.parse(PacqBuf.wrap(bytes)).message().get();
        Map<String, String> values = new TreeMap<>();
        addValues("", message, values);
        assertThat(values).isEqualTo(expected);
        assertThat(GICC.serialize(message).get()).isEqualTo(bytes);
    }

    @Test
    void test_trace_authorization_isDrawnWithMaskedCardData() {
        byte[] wire = Samples.hex(Samples.AUTHORIZATION);

        ParseResult<GiccSpec> result = GICC.parse(PacqBuf.wrap(wire));

        assertThat(Samples.drawn(result, wire)).isEqualTo("""
                STRUCTURE @0+158
                +-- DATA #MTI @0+2 0200
                +-- DATA #BITMAP @2+8 7020048020809290
                +-- DATA #2 "PAN" @10+12 9081720000000007189F
                +-- DATA #3 "Processing code" @22+3 000000
                +-- DATA #4 "Transaction amount" @25+6 000000012300
                +-- DATA #11 "STAN" @31+3 000042
                +-- DATA #22 "POS entry mode" @34+2 051
                +-- DATA #25 "POS condition code" @36+1 00
                +-- DATA #35 "Track 2" @37+21 [hidden]
                +-- DATA #41 "Terminal ID" @58+8 TERM0001
                +-- DATA #49 "Currency code" @66+2 978
                +-- DATA #52 "PIN block" @68+8 [hidden]
                +-- STRUCTURE #55 "Chip data" @76+34
                |   +-- DATA #1 "Application Cryptogram" @79+13 ********
                |   +-- DATA #5 "Application Transaction Counter" @92+7 0042
                |   `-- DATA #9 "Transaction Amount" @99+11 000000012300
                +-- STRUCTURE #57 "Security sequence" @110+12
                |   +-- DATA #1 "Sequence number" @113+8 00000001
                |   `-- DATA #2 "Generation number" @121+1 *
                `-- STRUCTURE #60 "Additional data" @122+36
                    +-- DATA #30 "CVV2" @125+9 [hidden]
                    +-- DATA #40 "E-commerce indicator" @134+7 05
                    `-- STRUCTURE #52 "Point of service data" @141+17
                        +-- DATA #1 "Operating environment" @146+6 1
                        `-- DATA #2 "Cardholder presence" @152+6 0""");
    }
}
