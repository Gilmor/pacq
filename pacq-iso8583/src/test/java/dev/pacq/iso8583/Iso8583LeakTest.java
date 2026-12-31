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

import dev.pacq.core.Message;
import dev.pacq.core.PacqBuf;
import dev.pacq.core.ParseResult;
import dev.pacq.core.field.FieldNode;
import dev.pacq.core.sensitivity.FieldSensitivity;
import dev.pacq.core.trace.Trace;
import dev.pacq.core.trace.TraceNode;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Searches every display surface of a parsed ISO 8583 message for the PAN (F002) and the PIN block
 * (F052): node display values, the trace, {@code toString()} of the result and error texts.
 */
class Iso8583LeakTest {

    private static final HexFormat HEX = HexFormat.of().withUpperCase();
    private static final String PAN = "4111111111111111";
    private static final String PAN_ASCII_HEX = HEX.formatHex(PAN.getBytes(StandardCharsets.US_ASCII));
    private static final String PIN_BLOCK_HEX = "0412AC89ABCDEF67";
    private static final String MTI_AND_BITMAP_HEX = "31323030" + "4000000000001000";
    private static final int PAN_VALUE_OFFSET = 14;
    private static final int PIN_BLOCK_OFFSET = 30;

    private static byte[] wire() {
        return HEX.parseHex(MTI_AND_BITMAP_HEX + "3136" + PAN_ASCII_HEX + PIN_BLOCK_HEX);
    }

    private static void assertNoLeak(String surface) {
        String pinAsText = new String(HEX.parseHex(PIN_BLOCK_HEX), StandardCharsets.ISO_8859_1);
        assertThat(surface.toUpperCase(java.util.Locale.ROOT))
                .doesNotContain(PAN)
                .doesNotContain(PAN_ASCII_HEX)
                .doesNotContain(PIN_BLOCK_HEX);
        assertThat(surface).doesNotContain(pinAsText);
    }

    private static void assertNoLeakInTree(FieldNode node, PacqBuf buf) {
        assertNoLeak(node.displayValue(buf));
        for (FieldNode child : node.children()) {
            assertNoLeakInTree(child, buf);
        }
    }

    @Test
    void test_parse_messageWithPanAndPinBlock_showsNeitherInTreeNorToString() {
        PacqBuf buf = PacqBuf.wrap(wire());

        ParseResult<Iso8583Spec> result = Iso8583Spec.parse(buf);

        Message<Iso8583Spec> message = result.message().get();
        assertThat(message.get(Iso8583Fields.F002_PAN).get()).isEqualTo(PAN);
        assertThat(message.get(Iso8583Fields.F052_PIN_BLOCK).get()).isEqualTo(HEX.parseHex(PIN_BLOCK_HEX));
        assertNoLeakInTree(result.rootNode(), buf);
        assertNoLeak(result.toString());
    }

    @Test
    void test_displayValue_panAndPinBlock_areMaskedAndHidden() {
        PacqBuf buf = PacqBuf.wrap(wire());

        FieldNode root = Iso8583Spec.parse(buf).rootNode();
        FieldNode pan = root.children().get(2);
        FieldNode pinBlock = root.children().get(3);

        assertThat(pan.sensitivity()).isInstanceOf(FieldSensitivity.Custom.class);
        assertThat(new String(pan.displayBytes(buf).readBytes(pan.valueLength()), StandardCharsets.US_ASCII))
                .isEqualTo("4111110000001111");
        assertThat(pinBlock.sensitivity()).isEqualTo(FieldSensitivity.hidden());
        assertThat(pinBlock.displayValue(buf)).isEqualTo("[hidden]");
    }

    @Test
    void test_trace_ofMessageWithF002AndF052_showsNeither() {
        PacqBuf buf = PacqBuf.wrap(wire());

        ParseResult<Iso8583Spec> result = Iso8583Spec.parse(buf);

        assertThat(Trace.of(result, buf).root().children()).hasSize(4);
        assertNoLeak(Iso8583Checks.everythingPrinted(result, buf));
    }

    @Test
    void test_trace_ofPan_showsFirstSixAndLastFourDigitsOnly() {
        for (String pan : new String[] {PAN, "9081726354453627189"}) {
            byte[] wire = HEX.parseHex(MTI_AND_BITMAP_HEX
                    + HEX.formatHex((pan.length() + pan).getBytes(StandardCharsets.US_ASCII)) + PIN_BLOCK_HEX);
            PacqBuf buf = PacqBuf.wrap(wire);

            ParseResult<Iso8583Spec> result = Iso8583Spec.parse(buf);

            TraceNode node = Trace.of(result, buf).root().children().get(2);
            assertThat(result.message().get().get(Iso8583Fields.F002_PAN).get()).isEqualTo(pan);
            assertThat(node.displayValue()).isEqualTo(
                    pan.substring(0, 6) + "0".repeat(pan.length() - 10) + pan.substring(pan.length() - 4));
            assertThat(node.valueOffset()).isEqualTo(PAN_VALUE_OFFSET);
            assertThat(node.valueLength()).isEqualTo(pan.length());
            assertThat(Iso8583Checks.everythingPrinted(result, buf)).doesNotContain(pan.substring(6, pan.length() - 4));
        }
    }

    @Test
    void test_parse_messageCutAtEveryLength_showsNoPartOfPanNorPinBlock() {
        String pan = "5413330089010434";
        byte[] whole = HEX.parseHex(MTI_AND_BITMAP_HEX
                + HEX.formatHex(("16" + pan).getBytes(StandardCharsets.US_ASCII)) + PIN_BLOCK_HEX);
        for (int length = 0; length < whole.length; length++) {
            PacqBuf buf = PacqBuf.wrap(Arrays.copyOf(whole, length));

            ParseResult<Iso8583Spec> result = Iso8583Spec.parse(buf);

            assertThat(result.isFailure()).as("length %d", length).isTrue();
            assertNoPart(pan, Iso8583Checks.everythingPrinted(result, buf), "length " + length);
        }
    }

    @Test
    void test_parse_brokenFieldInFrontOfPinBlock_showsNoPartOfIt() {
        byte[] wire = wire();
        wire[PAN_VALUE_OFFSET - 2] = 'X';
        PacqBuf buf = PacqBuf.wrap(wire);

        ParseResult<Iso8583Spec> result = Iso8583Spec.parse(buf);

        assertThat(result.error().get().byteOffset()).isEqualTo(PAN_VALUE_OFFSET - 2);
        String printed = Iso8583Checks.everythingPrinted(result, buf);
        assertNoLeak(printed);
        assertThat(printed).doesNotContain(PIN_BLOCK_HEX.substring(0, 6)).doesNotContain("343131");
    }

    // --- bytes the format does not know ------------------------------------------------------

    private static final String OTHER_PAN = "5413330089010434";
    private static final String F002_AND_F052_HEX =
            HEX.formatHex(("16" + OTHER_PAN).getBytes(StandardCharsets.US_ASCII)) + PIN_BLOCK_HEX;

    /** F002 and F052 are read, then come {@code unknownHex}: undeclared, trailing and behind a broken F070. */
    private static List<String> messagesWithUnknownBytes(String unknownHex) {
        return List.of(
                "31323030" + "4000000000001001" + F002_AND_F052_HEX + unknownHex,
                "31323030" + "4000000000001000" + F002_AND_F052_HEX + unknownHex,
                "31323030" + "C000000000001000" + "0400000000000000" + F002_AND_F052_HEX + "583031" + unknownHex);
    }

    @Test
    void test_trace_cardDataInUnknownBytes_isMaskedByDefault() {
        String cardData = F002_AND_F052_HEX + OTHER_PAN;
        for (String message : messagesWithUnknownBytes(cardData)) {
            PacqBuf buf = PacqBuf.wrap(HEX.parseHex(message));

            ParseResult<Iso8583Spec> result = Iso8583Spec.parse(buf);

            String printed = Iso8583Checks.everythingPrinted(result, buf);
            assertNoPart(OTHER_PAN, printed, message);
            for (int i = 6; i + 6 <= OTHER_PAN.length(); i += 2) {
                assertThat(printed).as(message).doesNotContain(OTHER_PAN.substring(i, i + 6));
            }
            Trace shown = Iso8583Checks.assertBothModes(result, buf, message);
            assertThat(shown.root().children().last().displayValue()).as(message).endsWith(cardData);
        }
    }

    @Test
    void test_trace_unknownBytesShown_declaredFieldsStayMasked() {
        for (String message : messagesWithUnknownBytes("52455354")) {
            PacqBuf buf = PacqBuf.wrap(HEX.parseHex(message));

            Trace shown = Iso8583Checks.assertBothModes(Iso8583Spec.parse(buf), buf, message);

            assertThat(shown.root().children().last().displayValue()).as(message).endsWith("52455354");
            assertThat(shown.root().children().get(2).displayValue()).as(message).isEqualTo("5413330000000434");
            assertThat(shown.root().children().get(3).displayValue()).as(message).isEqualTo("[hidden]");
            assertNoPart(OTHER_PAN, Iso8583Checks.printed(shown), message);
        }
    }

    /** The first six and the last four digits may be shown; the middle of the PAN may not, nor the PIN block. */
    private static void assertNoPart(String pan, String printed, String description) {
        for (int i = 5; i + 4 <= pan.length() - 3; i++) {
            String digits = pan.substring(i, i + 4);
            assertThat(printed).as(description).doesNotContain(digits)
                    .doesNotContain(HEX.formatHex(digits.getBytes(StandardCharsets.US_ASCII)));
        }
        for (int i = 0; i + 6 <= PIN_BLOCK_HEX.length(); i += 2) {
            assertThat(printed).as(description).doesNotContain(PIN_BLOCK_HEX.substring(i, i + 6));
        }
    }

    @Test
    void test_error_afterOrInsideSensitiveFields_showsNeither() {
        byte[] truncatedPinBlock = Arrays.copyOf(wire(), PIN_BLOCK_OFFSET + 7);
        byte[] nonAsciiInPan = wire();
        nonAsciiInPan[PAN_VALUE_OFFSET + 15] = (byte) 0xE1;
        byte[] panTooLong = wire();
        panTooLong[12] = '2';

        for (byte[] broken : List.of(truncatedPinBlock, nonAsciiInPan, panTooLong)) {
            PacqBuf buf = PacqBuf.wrap(broken);

            ParseResult<Iso8583Spec> result = Iso8583Spec.parse(buf);

            assertThat(result.isFailure()).isTrue();
            assertNoLeak(result.error().get().toString());
            assertNoLeak(result.toString());
            assertNoLeakInTree(result.rootNode(), buf);
        }
    }

    @Test
    void test_serializationError_ofSensitiveFields_showsNeither() {
        Message<Iso8583Spec> message = Iso8583Spec.parse(PacqBuf.wrap(wire())).message().get();

        String panError = Iso8583Spec.serialize(message.with(Iso8583Fields.F002_PAN, PAN + "1111"))
                .causeOption().get().toString();
        String pinError = Iso8583Spec.serialize(message.with(Iso8583Fields.F052_PIN_BLOCK,
                HEX.parseHex(PIN_BLOCK_HEX + "00"))).causeOption().get().toString();

        assertNoLeak(panError);
        assertNoLeak(pinError);
    }
}
