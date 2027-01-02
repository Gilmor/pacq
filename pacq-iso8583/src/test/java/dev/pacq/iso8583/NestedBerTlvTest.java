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
import dev.pacq.ber.tlv.BerTlvTable;
import dev.pacq.core.FieldKey;
import dev.pacq.core.Message;
import dev.pacq.core.PacqBuf;
import dev.pacq.core.ParseResult;
import dev.pacq.core.sensitivity.FieldSensitivity;
import dev.pacq.tlv.emv.EmvBerTlvSpec;
import dev.pacq.tlv.emv.EmvHexText;
import dev.pacq.tlv.emv.EmvTags;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HexFormat;

import static org.assertj.core.api.Assertions.assertThat;

/** A BER-TLV table and EMV data in hex text as the content of fields of an invented dialect. */
class NestedBerTlvTest {

    private enum Shop { MARKER }

    private enum Order { MARKER }

    private static final FieldKey<Shop, Message<Order>> ORDER = FieldKey.of(48);
    private static final FieldKey<Shop, Message<EmvBerTlvSpec>> CHIP = FieldKey.of(55);
    private static final FieldKey<Order, String> NUMBER = FieldKey.of("81");

    /** A tag and a template that no table declares. */
    private static final FieldKey<Order, byte[]> SEAL = FieldKey.of("C5");
    private static final FieldKey<Order, Message<Order>> WRAPPER = FieldKey.of("E3");

    private static final BerTlvTable<Order> ORDERS = BerTlvTable.<Order>builder(Order.MARKER)
            .text(NUMBER, "Number").censor(FieldSensitivity.none())
            .build();

    private static final HexFormat HEX = HexFormat.of().withUpperCase();

    /** The position of the content of the first field: type, bitmap and a prefix of three digits. */
    private static final int CONTENT = 4 + 8 + 3;

    private static FieldTable<Shop> table(boolean hexText) {
        BerTlvTable<Order> orders = hexText ? ORDERS.asHexText() : ORDERS;
        EmvHexText chip = EmvBerTlvSpec.asHexText();
        return FieldTable.<Shop>builder(Shop.MARKER)
                .field(ORDER, "Order", NestedField.variable(3, 999, orders::childSpec, orders::childSpec))
                .censor(FieldSensitivity.none())
                .field(CHIP, "Chip data", NestedField.variable(3, 999, chip::childSpec, chip::childSpec))
                .censor(FieldSensitivity.none())
                .build();
    }

    private static byte[] received(int field, byte[] content) {
        byte[] head = ("0200" + "00000000" + String.format(java.util.Locale.ROOT, "%03d", content.length))
                .getBytes(StandardCharsets.US_ASCII);
        byte[] wire = Arrays.copyOf(head, CONTENT + content.length);
        Arrays.fill(wire, 4, 12, (byte) 0);
        wire[4 + (field - 1) / 8] = (byte) (0x80 >> ((field - 1) % 8));
        System.arraycopy(content, 0, wire, CONTENT, content.length);
        return wire;
    }

    private static byte[] ascii(String text) {
        return text.getBytes(StandardCharsets.US_ASCII);
    }

    private static Message<Order> wrapped(int levels) {
        Message<Order> message = ORDERS.message().withField(SEAL, new byte[] {7}).build();
        for (int level = 0; level < levels; level++) {
            message = ORDERS.message().withField(WRAPPER, message).build();
        }
        return message;
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void test_roundTrip_tableInAField_readsShowsAndWrites(boolean hexText) {
        String content = "81023432" + "C502BEEF";
        byte[] wire = received(48, hexText ? ascii(content) : HEX.parseHex(content));
        PacqBuf source = PacqBuf.wrap(wire);

        ParseResult<Shop> result = table(hexText).parse(source);

        assertThat(result.isSuccess()).as("%s", result.error()).isTrue();
        Iso8583Checks.assertCoversEachByteOnce(result, source, 0, content);
        assertThat(result.message().get().get(ORDER).get().get(NUMBER).get()).isEqualTo("42");
        assertThat(Iso8583Checks.everythingPrinted(result, source)).contains("42")
                .doesNotContainIgnoringCase("BEEF").doesNotContain(HEX.formatHex(ascii("BEEF")));
        assertThat(table(hexText).serialize(result.message().get()).get()).isEqualTo(wire);
    }

    @Test
    void test_roundTrip_emvHexTextInAField_readsShowsAndWrites() {
        byte[] wire = received(55, ascii("9F0206000000012300" + "5A084111111111111111"));
        PacqBuf source = PacqBuf.wrap(wire);

        ParseResult<Shop> result = table(true).parse(source);

        assertThat(result.isSuccess()).as("%s", result.error()).isTrue();
        Iso8583Checks.assertCoversEachByteOnce(result, source, 0, "EMV");
        assertThat(result.message().get().get(CHIP).get().get(EmvTags.TAG_9F02_AMOUNT_AUTHORISED).get())
                .isEqualTo(HEX.parseHex("000000012300"));
        assertThat(Iso8583Checks.everythingPrinted(result, source)).contains("000000012300")
                .doesNotContain("4111").doesNotContain(HEX.formatHex(ascii("4111")));
        assertThat(table(true).serialize(result.message().get()).get()).isEqualTo(wire);
    }

    @Test
    void test_parse_badCharacter_hasItsOffsetInTheWholeMessage() {
        for (int field : new int[] {48, 55}) {
            byte[] wire = received(field, ascii("810134" + "E30482021?34"));

            ParseResult<Shop> result = table(true).parse(PacqBuf.wrap(wire));

            assertThat(result.error().get().deepest().byteOffset()).isEqualTo(CONTENT + 15);
            assertThat(result.error().get().deepest().observed()).isEqualTo("another character");
            assertThat(result.error().get().message()).contains("field " + field);
            Iso8583Checks.assertCoversEachByteOnce(result, PacqBuf.wrap(wire), 0, "field " + field);
        }
    }

    /** The field takes one of the 100 levels, as for EMV data. */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void test_nesting_98TemplatesInTheField_isTheLimitForReadingAndWriting(boolean hexText) {
        FieldTable<Shop> table = table(hexText);
        for (int levels : new int[] {0, 1, 97, 98}) {
            byte[] wire = table.serialize(table.message("0200").withField(ORDER, wrapped(levels)).build()).get();
            ParseResult<Shop> result = table.parse(PacqBuf.wrap(wire));
            assertThat(result.isSuccess()).as("%d levels: %s", levels, result.error()).isTrue();
            assertThat(table.serialize(result.message().get()).get()).isEqualTo(wire);
        }
        for (int levels : new int[] {99, 100, 20_000}) {
            Outcome<byte[]> refused = table.serialize(table.message("0200").withField(ORDER, wrapped(levels)).build());
            assertThat(refused.isFailure()).as("%d levels", levels).isTrue();
            assertThat(refused.causeOption().get().message()).contains("field 48 (Order)").contains("depth limit 100");
        }
        byte[] tooDeep = (hexText ? ORDERS.asHexText() : ORDERS).serialize(wrapped(99)).get();
        assertThat(table.parse(PacqBuf.wrap(received(48, tooDeep))).error().get().deepest().expected())
                .isEqualTo("RECURSION_LIMIT_EXCEEDED");
    }
}
