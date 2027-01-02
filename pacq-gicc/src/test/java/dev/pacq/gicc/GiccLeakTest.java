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

import dev.pacq.core.FieldKey;
import dev.pacq.core.PacqBuf;
import dev.pacq.core.ParseResult;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * What a result prints of card data: the trace, {@code toString()} of the message and the result, and every error, for
 * whole messages and for messages and contents cut at each byte.
 */
class GiccLeakTest {

    private static final GiccSpec GICC = GiccSpec.standard();

    private static final String CHIP_CONTENT = Samples.subfield(1, "1122334455667788")
            + Samples.subfield(25, "3530303143594B38") + Samples.subfield(70, "C2C1C4C6C1C3C5");
    private static final String ADDITIONAL_CONTENT = Samples.subfield(30, "F7F3F940")
            + Samples.subfield(61, "5152535455565758") + Samples.subfield(85, "E2C5C3D9C5E3")
            + Samples.subfield(52, Samples.subfield(66, "D8E4C9C5E3"));

    /** BMP 2, 14, 35, 52, 55, 57, 60, 110. */
    private static final String CARD_DATA = Samples.message(
            "F1F0" + Samples.PAN + "F" + "3107" + "F1F9" + Samples.TRACK2 + "F" + Samples.PIN_BLOCK
            + variable(CHIP_CONTENT)
            + "F0F5F8" + "F0F0F0F0F0F0F0F1" + "01" + "02" + "313233343536" + "4142434445464748494A".repeat(4) + "4B4C"
            + variable(ADDITIONAL_CONTENT)
            + "F0F0F0F8" + "6162636465666768", 2, 14, 35, 52, 55, 57, 60, 110);

    private static String variable(String content) {
        return Samples.ebcdic(String.format(Locale.ROOT, "%03d", content.length() / 2)) + content;
    }

    /** Returns everything that may not be printed, each long enough not to be there by chance. */
    private static List<String> secrets() {
        List<String> secrets = new ArrayList<>(List.of(
                "3012201", "D3012",                                     // track 2 behind the PAN
                "739", "F7F3F9",                                        // CVV2
                "33445566", "35303031", "5001CY",                       // 55.01, 55.25
                "C2C1C4C6", "BADF", "E2C5C3D9", "SECRET",               // undeclared 55.70 and 60.85
                "D8E4C9C5", "QUIET",                                    // undeclared 60.52.66
                "51525354", "QRST",                                     // 60.61
                "41424344", "ABCDEF", "31323334",                       // 57
                "61626364", "3107"));                                   // 110 and the expiry date
        for (int i = 0; i + 6 <= Samples.PIN_BLOCK.length(); i += 2) {
            secrets.add(Samples.PIN_BLOCK.substring(i, i + 6).toUpperCase(Locale.ROOT));
        }
        // 5 digits that have at least one between the first 6 and the last 4
        for (int i = 2; i < Samples.PAN.length() - 4; i++) {
            secrets.add(Samples.PAN.substring(i, i + 5));
        }
        return secrets;
    }

    private static void assertNoSecret(ParseResult<?> result, byte[] wire, String description) {
        String printed = Samples.everythingPrinted(result, wire);
        assertThat(secrets()).allSatisfy(secret -> assertThat(printed).as(description).doesNotContain(secret));
    }

    @Test
    void test_secrets_areInTheValuesSoTheTestCanFindThem() {
        String values = Samples.text(Samples.parsed(GICC, CARD_DATA)).toUpperCase(Locale.ROOT)
                + CARD_DATA.toUpperCase(Locale.ROOT) + "BADFACE SECRET QUIET QRSTUVWX 5001CYK8 ABCDEFGHIJKL";

        assertThat(secrets()).allSatisfy(secret -> assertThat(values).contains(secret));
    }

    @Test
    void test_print_wholeMessages_hasNoCardData() {
        for (String wire : List.of(CARD_DATA, Samples.AUTHORIZATION)) {
            byte[] bytes = Samples.hex(wire);

            ParseResult<GiccSpec> result = GICC.parse(PacqBuf.wrap(bytes));

            assertThat(result.isSuccess()).isTrue();
            assertNoSecret(result, bytes, "whole message");
            assertThat(Samples.everythingPrinted(result, bytes)).contains("9081720000000007189F");
        }
    }

    @Test
    void test_print_messageCutAtEachByte_hasNoCardData() {
        for (String wire : List.of(CARD_DATA, Samples.AUTHORIZATION)) {
            byte[] bytes = Samples.hex(wire);
            for (int length = 0; length < bytes.length; length++) {
                byte[] cut = Arrays.copyOf(bytes, length);

                ParseResult<GiccSpec> result = GICC.parse(PacqBuf.wrap(cut));

                assertThat(result.isFailure()).as("cut at %d", length).isTrue();
                assertNoSecret(result, cut, "cut at " + length);
            }
        }
    }

    /** The field has the right length, so the error is in the content, which is kept as unreadable. */
    @Test
    void test_print_contentCutAtEachByte_hasNoCardData() {
        int unreadable = 0;
        for (int number : new int[] {55, 60}) {
            String content = number == 55 ? CHIP_CONTENT : ADDITIONAL_CONTENT;
            for (int digits = 0; digits < content.length(); digits += 2) {
                byte[] wire = Samples.hex(Samples.message(
                        variable(content.substring(0, digits)) + "040300", number, 63));

                ParseResult<GiccSpec> result = GICC.parse(PacqBuf.wrap(wire));

                assertThat(result.isSuccess()).isTrue();
                assertNoSecret(result, wire, number + " cut at " + digits / 2);
                unreadable += Samples.text(result.message().get()).contains("UNREADABLE") ? 1 : 0;
            }
        }
        // all but the empty content and the cuts behind a subfield: 2 in 55, 3 in 60
        assertThat(unreadable).isEqualTo((CHIP_CONTENT.length() + ADDITIONAL_CONTENT.length()) / 2 - 2 - 5);
    }

    @Test
    void test_print_contentAloneCutAtEachByte_hasNoCardData() {
        for (int digits = 0; digits < ADDITIONAL_CONTENT.length(); digits += 2) {
            byte[] wire = Samples.hex(ADDITIONAL_CONTENT.substring(0, digits));

            assertNoSecret(AdditionalData.declared().build().parse(PacqBuf.wrap(wire)), wire, "cut at " + digits / 2);
        }
    }

    /** A value that cannot be written, in each field that is not displayed in clear. */
    @Test
    void test_serialize_wrongCardData_isNotInTheError() {
        String tooLong = "9081726354453627189012345";
        Stream<String> errors = Stream.<FieldKey<GiccSpec, String>>of(GiccSpec.PAN, GiccSpec.TRACK2, GiccSpec.EXPIRY_DATE)
                .flatMap(key -> Stream.of(tooLong + "9081726354453627189", tooLong + "X", "90817263544\u20AC")
                        .map(value -> Samples.errorOf(
                                GICC.serialize(GICC.message("0200").withField(key, value).build()))));

        assertThat(errors).hasSize(9).allSatisfy(error -> assertThat(error).doesNotContain("9081", "6354", "\u20AC"));
    }
}
