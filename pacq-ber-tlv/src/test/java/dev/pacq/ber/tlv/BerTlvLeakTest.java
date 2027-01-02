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
package dev.pacq.ber.tlv;

import dev.pacq.ber.tlv.Samples.Order;
import dev.pacq.core.FieldKey;
import dev.pacq.core.Message;
import dev.pacq.core.PacqBuf;
import dev.pacq.core.PacqSpec;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Arrays;
import java.util.List;

import static dev.pacq.ber.tlv.Samples.ORDER_NUMBER;
import static dev.pacq.ber.tlv.Samples.ORDER_TABLE;
import static dev.pacq.ber.tlv.Samples.ascii;
import static dev.pacq.ber.tlv.Samples.errorOf;
import static dev.pacq.ber.tlv.Samples.everythingPrinted;
import static dev.pacq.ber.tlv.Samples.hex;
import static dev.pacq.ber.tlv.Samples.in;
import static dev.pacq.ber.tlv.Samples.item;
import static dev.pacq.ber.tlv.Samples.wire;
import static org.assertj.core.api.Assertions.assertThat;

/** Searches all that a result prints for a card number, as digits, as hex of them and as hex of that hex. */
class BerTlvLeakTest {

    private static final String PAN = "5413330089010434";

    /** The card number as text, and packed with two digits in an octet. */
    private static final String PAN_TEXT = hex(ascii(PAN));

    private interface Host {
    }

    private static void assertNoCardNumber(byte[] input, boolean hexText) {
        BerTlvTable<Order> table = in(ORDER_TABLE, hexText);
        PacqSpec<Host> host = PacqSpec.<Host>builder(new Host() {
        }).withChildFormat(FieldKey.<Host, Message<Order>>of(1), input.length,
                table.childSpec(PacqBuf.wrap(input))).build();
        for (String printed : List.of(everythingPrinted(table.parse(PacqBuf.wrap(input)), input),
                everythingPrinted(host.parse(PacqBuf.wrap(input)), input))) {
            for (String digits : List.of(PAN, PAN_TEXT, hex(ascii(PAN_TEXT)))) {
                // Any 8 characters of it in a row; fewer could be an offset or a length.
                for (int i = 0; i + 8 <= digits.length(); i++) {
                    assertThat(printed).doesNotContain(digits.substring(i, i + 8));
                }
            }
        }
    }

    private static List<String> contents() {
        return List.of(
                // Undeclared, packed and as text, at the top and in templates.
                item("C5", PAN) + item("C5", PAN_TEXT),
                item("E3", item("81", PAN_TEXT) + item("E1", item("82", PAN))),
                item("E1", item("C5", PAN_TEXT) + item("E1", item("81", PAN_TEXT))),
                // Declared and masked or hidden, a text and bytes.
                item("81", PAN_TEXT) + item("E1", item("82", PAN)) + item("E2", item("81", PAN)),
                item("81", PAN_TEXT) + item("81", PAN_TEXT));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void test_parse_cardNumberInSensitiveTags_isNotPrinted(boolean hexText) {
        for (String content : contents()) {
            assertThat(in(ORDER_TABLE, hexText).parse(PacqBuf.wrap(wire(content, hexText))).isSuccess()).isTrue();
            assertNoCardNumber(wire(content, hexText), hexText);
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void test_parse_contentCutAtEveryByte_printsNoCardNumber(boolean hexText) {
        for (String content : contents()) {
            byte[] whole = wire(content, hexText);
            for (int length = 0; length < whole.length; length++) {
                assertNoCardNumber(Arrays.copyOf(whole, length), hexText);
            }
        }
    }

    @Test
    void test_parse_badCharacterInTheCardNumber_printsNoneOfIt() {
        for (String content : contents()) {
            for (int i = 0; i < content.length(); i++) {
                byte[] input = ascii(content);
                input[i] = '?';
                assertNoCardNumber(input, true);
            }
        }
    }

    /** The number is the whole text that is not allowed, so each part of it would be found. */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void test_serialize_cardNumberThatIsRefused_isNotInTheError(boolean hexText) {
        Message<Order> message = ORDER_TABLE.message().withField(ORDER_NUMBER, PAN + "\u0161").build();

        String error = errorOf(in(ORDER_TABLE, hexText).serialize(message));

        assertThat(error).contains("tag 81").doesNotContain(PAN.substring(0, 4)).doesNotContain("\u0161");
    }

    /** The control of the search itself: without a mask it finds the number in both forms. */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void test_everythingPrinted_cardNumberInATagThatIsShown_isFound(boolean hexText) {
        byte[] input = wire(item("DF01", PAN) + item("E1", item("81", PAN_TEXT)), hexText);

        assertThat(everythingPrinted(in(ORDER_TABLE, hexText).parse(PacqBuf.wrap(input)), input))
                .contains("\"STATE\" @0+" + (hexText ? 22 : 11) + " " + PAN)
                .contains("\"RECEIPT NUMBER\" @" + (hexText ? "26+36 " : "13+18 ") + PAN);
    }
}
