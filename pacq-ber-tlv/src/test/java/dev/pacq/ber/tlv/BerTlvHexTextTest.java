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
import dev.pacq.ber.tlv.Samples.Receipt;
import dev.pacq.core.Message;
import dev.pacq.core.PacqBuf;
import dev.pacq.core.ParseResult;
import dev.pacq.core.field.FieldNode;
import dev.pacq.core.field.Prefix;
import dev.pacq.core.field.PrefixKind;
import dev.pacq.core.outcome.ParseError;
import dev.pacq.core.sensitivity.FieldSensitivity;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.function.Function;

import static dev.pacq.ber.tlv.Samples.ORDER_STATE;
import static dev.pacq.ber.tlv.Samples.ORDER_TABLE;
import static dev.pacq.ber.tlv.Samples.RECEIPT_NUMBER;
import static dev.pacq.ber.tlv.Samples.SEAL;
import static dev.pacq.ber.tlv.Samples.ascii;
import static dev.pacq.ber.tlv.Samples.drawn;
import static dev.pacq.ber.tlv.Samples.hex;
import static dev.pacq.ber.tlv.Samples.in;
import static dev.pacq.ber.tlv.Samples.parsed;
import static dev.pacq.ber.tlv.Samples.shape;
import static dev.pacq.ber.tlv.Samples.wire;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

/** What is special about {@link BerTlvTable#asHexText()}: characters, offsets of the wire and the display. */
class BerTlvHexTextTest {

    private static final BerTlvTable<Order> TABLE = ORDER_TABLE.asHexText();

    private static ParseError errorOf(byte[] wire) {
        ParseResult<Order> result = TABLE.parse(PacqBuf.wrap(wire));
        assertThat(result.isFailure()).isTrue();
        Samples.assertCoversEachByteOnce(result, wire.length, "");
        return result.error().get();
    }

    private static ParseError errorOf(String characters) {
        return errorOf(ascii(characters));
    }

    // --- letter case -------------------------------------------------------------------------

    @Test
    void test_parse_lowerAndMixedCase_isReadAndWrittenInUpperCase() {
        for (String wire : new String[] {"DF01020A0BE1048202C1D2", "df01020a0be1048202c1d2", "dF01020A0be1048202C1d2"}) {
            ParseResult<Order> result = parsed(TABLE, ascii(wire));

            Message<Order> order = result.message().get();
            assertThat(order.get(ORDER_STATE).get()).isEqualTo(hex("0A0B"));
            assertThat(shape(result.rootNode())).isEqualTo("?(DF01 E1(82))");
            assertThat(TABLE.serialize(order).get()).isEqualTo(ascii("DF01020A0BE1048202C1D2"));
            assertThat(drawn(result, ascii(wire))).contains("\"State\" @0+10 0A0B");
        }
    }

    @Test
    void test_message_readInHexText_canBeWrittenInBinaryAndBack() {
        Message<Order> order = parsed(TABLE, ascii("DF01020A0BE1048202C1D2")).message().get();

        byte[] binary = ORDER_TABLE.serialize(order).get();

        assertThat(binary).isEqualTo(hex("DF01020A0BE1048202C1D2"));
        assertThat(TABLE.serialize(parsed(ORDER_TABLE, binary).message().get()).get())
                .isEqualTo(ascii("DF01020A0BE1048202C1D2"));
    }

    // --- offsets -----------------------------------------------------------------------------

    @Test
    void test_tree_offsetsLengthsAndPrefixes_countCharacters() {
        FieldNode root = parsed(TABLE, ascii("DF01020A0BE1048202C1D2")).rootNode();

        FieldNode state = root.children().get(0);
        assertThat(state.offset()).isZero();
        assertThat(state.length()).isEqualTo(10);
        assertThat(state.prefixes()).containsExactly(
                new Prefix(PrefixKind.TAG, 0, 4), new Prefix(PrefixKind.LENGTH, 4, 2));
        FieldNode receipt = root.children().get(1);
        assertThat(receipt.prefixes()).containsExactly(
                new Prefix(PrefixKind.TAG, 10, 2), new Prefix(PrefixKind.LENGTH, 12, 2));
        FieldNode seal = receipt.children().single();
        assertThat(seal.offset()).isEqualTo(14);
        assertThat(seal.valueOffset()).isEqualTo(18);
        assertThat(seal.valueLength()).isEqualTo(4);
    }

    @Test
    void test_parse_readerIndexAboveZero_offsetsAreThoseOfTheBuffer() {
        PacqBuf buf = PacqBuf.wrap(ascii("--DF01020A?B"));
        buf.readerIndex(2);

        ParseResult<Order> result = TABLE.parse(buf);

        assertThat(result.error().get().byteOffset()).isEqualTo(10);
        assertThat(result.rootNode().offset()).isEqualTo(2);
    }

    // --- errors ------------------------------------------------------------------------------

    /** In the first and second character of tags, lengths and values, at the top and in templates. */
    @Test
    void test_parse_badCharacterAnywhere_isAnErrorAtItThatDoesNotHoldIt() {
        // Tags of one and two octets, a long length, a template in a template.
        String content = "DF0181020A0B" + "E10B" + "8103313233" + "E304" + "C502FFFE";
        assertThat(TABLE.parse(PacqBuf.wrap(ascii(content))).isSuccess()).isTrue();
        for (int i = 0; i < content.length(); i++) {
            for (int bad : new int[] {'?', 'G', 'g', ' ', '/', ':', '@', '`', 0x00, 0x7F, 0x80, 0xB2, 0xFF}) {
                byte[] wire = ascii(content);
                wire[i] = (byte) bad;

                ParseError error = errorOf(wire);

                assertThat(error.byteOffset()).as("character %d = %02X", i, bad).isEqualTo(i);
                assertThat(error.message())
                        .isEqualTo("Parse error at byte " + i + ": expected a hex digit, observed another character");
            }
        }
    }

    @Test
    void test_parse_badCharacter_keepsTheItemsBeforeIt() {
        assertThat(shape(TABLE.parse(PacqBuf.wrap(ascii("C50101" + "E105" + "8101?1" + "8100"))).rootNode()))
                .isEqualTo("?(C5 E1(?))");
        assertThat(shape(TABLE.parse(PacqBuf.wrap(ascii("C50101" + "E106" + "810131" + "82010?"))).rootNode()))
                .isEqualTo("?(C5 E1(81 ?))");
        assertThat(shape(TABLE.parse(PacqBuf.wrap(ascii("C50101" + "C50102" + "C?0102"))).rootNode()))
                .isEqualTo("?(C5 C5 ?)");
    }

    @Test
    void test_parse_oddNumberOfCharacters_isAnErrorAtTheUnpairedOne() {
        for (String content : new String[] {"8", "9F0", "810", "8101317", "E103810131C"}) {
            assertThat(errorOf(content).byteOffset()).as(content).isEqualTo(content.length() - 1);
            assertThat(errorOf(content).observed()).as(content).isEqualTo("one unpaired character");
        }
        // The unpaired one is no digit either.
        assertThat(errorOf("810131?").byteOffset()).isEqualTo(6);
    }

    /** The cut value is found at its length, in front of the unpaired character. */
    @Test
    void test_parse_oddNumberInAValueThatIsCut_isTheErrorOfTheValue() {
        ParseError error = errorOf("81013");

        assertThat(error.byteOffset()).isEqualTo(4);
        assertThat(error.expected()).isEqualTo("2 value bytes");
        assertThat(error.observed()).isEqualTo("1 remaining");
    }

    @Test
    void test_parse_cutTagAndLength_countWireBytes() {
        assertThat(errorOf("9F").expected()).isEqualTo("complete multi-byte tag");
        assertThat(errorOf("81").byteOffset()).isEqualTo(2);
        assertThat(errorOf("81820").message())
                .isEqualTo("Parse error at byte 2: expected 4 long-form length characters, observed 1 remaining");
        assertThat(errorOf("8180").expected()).isEqualTo("definite-form BER-TLV length");
        assertThat(errorOf("81847FFFFFFF").expected()).isEqualTo("4294967294 value bytes");
        assertThat(errorOf("818480000000").observed()).isEqualTo("overflowing long-form length");
    }

    /** ASCII digits only: these are digits of other scripts or other bytes that look like one in a code page. */
    @Test
    void test_parse_nonAsciiDigits_areErrors() {
        assertThat(errorOf("81013\u0661".getBytes(StandardCharsets.UTF_8)).byteOffset()).isEqualTo(5);
        assertThat(errorOf("\uFF18\uFF11".getBytes(StandardCharsets.UTF_8)).byteOffset()).isZero();
        assertThat(errorOf("8101\u00B2\u00B3".getBytes(StandardCharsets.ISO_8859_1)).byteOffset()).isEqualTo(4);
    }

    // --- display -----------------------------------------------------------------------------

    private static String shown(FieldSensitivity sensitivity, boolean hexText, String value) {
        BerTlvTable<Receipt> table = BerTlvTable.<Receipt>builder(Receipt.MARKER)
                .bytes(SEAL, "Seal").censor(sensitivity).build();
        byte[] wire = wire(Samples.item("82", value), hexText);
        String line = drawn(parsed(in(table, hexText), wire), wire).lines().toList().get(1);
        return line.substring(line.indexOf('@')).replaceFirst("@\\S+ ?", "");
    }

    @Test
    void test_trace_bytes_areTheHexOnTheWireAndNotTheHexOfIt() {
        assertThat(shown(FieldSensitivity.none(), true, "000000012300")).isEqualTo("000000012300");
        assertThat(shown(FieldSensitivity.none(), true, "")).isEmpty();
        assertThat(shown(FieldSensitivity.masked(), true, "000000012300")).isEqualTo("*".repeat(12));
        assertThat(shown(FieldSensitivity.hidden(), true, "000000012300")).isEqualTo("[hidden]");
    }

    @Test
    void test_trace_text_isDecoded() {
        byte[] wire = ascii("E1088101418203010203");

        assertThat(drawn(parsed(TABLE, wire), wire)).contains("\"Receipt number\" @4+6 A");
    }

    @Test
    void test_customSensitivity_getsTheOctetsAndIsShownAsInBinary() {
        for (String value : new String[] {"C1C2C3C4", "41424344", "0A1B2C3D"}) {
            List<String> seen = new ArrayList<>();
            Function<PacqBuf, PacqBuf> lastTwo = octets -> {
                seen.add(hex(octets.getBytes(0, octets.readableBytes())));
                return octets.slice(octets.readableBytes() - 2, 2);
            };

            String inHexText = shown(FieldSensitivity.custom(lastTwo), true, value);
            String inBinary = shown(FieldSensitivity.custom(lastTwo), false, value);

            assertThat(seen).containsExactly(value, value);
            assertThat(inHexText).isEqualTo(inBinary).isEqualTo(value.substring(4));
        }
    }

    @Test
    void test_customSensitivity_ofLowerCaseText_isTheSame() {
        BerTlvTable<Receipt> table = BerTlvTable.<Receipt>builder(Receipt.MARKER)
                .bytes(SEAL, "Seal").censor(FieldSensitivity.custom(octets -> octets.slice(0, 1))).build().asHexText();

        assertThat(drawn(parsed(table, ascii("8202abcd")), ascii("8202abcd"))).contains("@0+8 AB").doesNotContain("CD");
    }

    @Test
    void test_customSensitivity_ofAText_isShownAsTextAsInBinary() {
        BerTlvTable<Receipt> binary = BerTlvTable.<Receipt>builder(Receipt.MARKER)
                .text(RECEIPT_NUMBER, "Receipt number").censor(FieldSensitivity.custom(octets -> octets.slice(0, 2)))
                .build();
        byte[] octets = HexFormat.of().parseHex("81034A4B37");
        assertThat(drawn(parsed(binary, octets), octets)).contains("@0+5 JK").doesNotContain("JK7");

        for (String text : new String[] {"81034A4B37", "81034a4b37"}) {
            byte[] wire = ascii(text);
            assertThat(drawn(parsed(binary.asHexText(), wire), wire))
                    .contains("@0+10 JK").doesNotContain("JK7").doesNotContainIgnoringCase("4A4B");
        }
    }

    /** As in binary: a result that is not printable, and a text that is not ASCII, are shown in hex. */
    @Test
    void test_customSensitivity_ofATextThatCannotBeShownAsText_isShownInHex() {
        BerTlvTable<Receipt> control = BerTlvTable.<Receipt>builder(Receipt.MARKER)
                .text(RECEIPT_NUMBER, "Receipt number")
                .censor(FieldSensitivity.custom(octets -> PacqBuf.wrap(new byte[] {0x01, 0x42})))
                .build().asHexText();
        byte[] ascii = ascii("8103523137");
        assertThat(drawn(parsed(control, ascii), ascii)).contains("@0+10 0142");

        BerTlvTable<Receipt> first = BerTlvTable.<Receipt>builder(Receipt.MARKER)
                .text(RECEIPT_NUMBER, "Receipt number").censor(FieldSensitivity.custom(octets -> octets.slice(0, 1)))
                .build().asHexText();
        byte[] accented = ascii("810252E9");
        assertThat(drawn(parsed(first, accented), accented)).contains("@0+8 52");
    }

    @Test
    void test_customSensitivity_overABufferThatWasNotParsed_throwsWithoutItsContent() {
        BerTlvTable<Receipt> table = BerTlvTable.<Receipt>builder(Receipt.MARKER)
                .bytes(SEAL, "Seal").censor(FieldSensitivity.custom(octets -> octets)).build().asHexText();
        FieldNode seal = parsed(table, ascii("8202ABCD")).rootNode().children().single();

        assertThatIllegalStateException().isThrownBy(() -> seal.displayValue(PacqBuf.wrap(ascii("8202WXYZ"))))
                .withMessage("the buffer is not the one that was parsed");
    }
}
