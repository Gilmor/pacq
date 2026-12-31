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

import dev.pacq.core.FieldKey;
import dev.pacq.core.Message;
import dev.pacq.core.PacqBuf;
import dev.pacq.core.PacqSpec;
import dev.pacq.core.ParseResult;
import dev.pacq.core.sensitivity.FieldSensitivity;
import org.junit.jupiter.api.Test;

import java.util.HexFormat;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/** The sensitivity a caller gives to further tags: where it applies and what it must not change. */
class EmvTagSensitivityTest {

    private static final HexFormat HEX = HexFormat.of().withUpperCase();
    private static final String PAN = "5413330089010434";
    private static final Map<String, FieldSensitivity> MASK_DF01 = Map.of("DF01", FieldSensitivity.masked());

    /** An invented value under the proprietary tag DF01. */
    private static final String VALUE = "C3D4E5F6";
    private static final String ITEM = "DF0104" + VALUE;

    private interface HostSpec {
    }

    /** Everything a parse of {@code hex} prints, read directly and as a field of a host message. */
    private static List<String> printed(String hex, Map<String, FieldSensitivity> sensitivities) {
        byte[] content = HEX.parseHex(hex);
        PacqSpec<HostSpec> host = PacqSpec.<HostSpec>builder(new HostSpec() {
        })
                .withChildFormat(FieldKey.<HostSpec, Message<EmvBerTlvSpec>>of(55), content.length,
                        EmvBerTlvSpec.childSpec(PacqBuf.wrap(content), sensitivities))
                .build();
        ParseResult<HostSpec> grafted = host.parse(PacqBuf.wrap(content));
        ParseResult<EmvBerTlvSpec> direct = EmvBerTlvSpec.parse(PacqBuf.wrap(content), sensitivities);
        assertThat(direct.isSuccess()).isTrue();
        assertThat(grafted.isSuccess()).isTrue();
        return List.of(EmvChecks.everythingPrinted(direct, PacqBuf.wrap(content)),
                EmvChecks.everythingPrinted(grafted, PacqBuf.wrap(content)));
    }

    @Test
    void test_parse_proprietaryTagWithoutSensitivity_isDisplayed() {
        assertThat(printed(ITEM, Map.of())).allSatisfy(text -> assertThat(text).contains(VALUE));
    }

    @Test
    void test_parse_maskedTag_isMaskedAtEveryLevelAndRepeat() {
        String template = "7007" + ITEM;
        for (String hex : List.of(ITEM, template, "6F09" + template, ITEM + ITEM)) {
            for (String text : printed(hex, MASK_DF01)) {
                EmvChecks.assertNoPartOf(VALUE, text, hex);
            }
        }
    }

    @Test
    void test_parse_lowerCaseTag_isTheSameTag() {
        assertThat(printed(ITEM, Map.of("df01", FieldSensitivity.hidden())))
                .allSatisfy(text -> assertThat(text).doesNotContain(VALUE).contains("[HIDDEN]"));
    }

    @Test
    void test_parse_maskedTag_keepsTheValueAndTheOtherTags() {
        PacqBuf buf = PacqBuf.wrap(HEX.parseHex("9C0131" + ITEM));

        Message<EmvBerTlvSpec> message = EmvBerTlvSpec.parse(buf, MASK_DF01).message().get();

        assertThat(message.get(FieldKey.<EmvBerTlvSpec, byte[]>of("DF01")).get()).isEqualTo(HEX.parseHex(VALUE));
        assertThat(message.get(FieldKey.<EmvBerTlvSpec, byte[]>of("9C")).get()).isEqualTo(new byte[] {0x31});
        assertThat(EmvBerTlvSpec.serialize(message).get()).isEqualTo(HEX.parseHex("9C0131" + ITEM));
    }

    @Test
    void test_parse_maskedTemplate_masksEverythingInside() {
        String hex = "E007" + ITEM;
        for (FieldSensitivity sensitivity : List.of(FieldSensitivity.masked(), FieldSensitivity.hidden())) {
            for (String text : printed(hex, Map.of("E0", sensitivity))) {
                EmvChecks.assertNoPartOf(VALUE, text, hex);
            }
        }
    }

    @Test
    void test_parse_customTagInTemplate_isShownInMaskedAndNotInHiddenOne() {
        String hex = "E007" + ITEM;
        FieldSensitivity asIs = FieldSensitivity.custom(value -> value);

        assertThat(printed(hex, Map.of("E0", FieldSensitivity.masked(), "DF01", asIs)))
                .allSatisfy(text -> assertThat(text).contains(VALUE));
        assertThat(printed(hex, Map.of("E0", FieldSensitivity.hidden(), "DF01", asIs)))
                .allSatisfy(text -> assertThat(text).doesNotContain(VALUE));
    }

    @Test
    void test_parse_plainTemplate_doesNotUncoverThePan() {
        String hex = "700A5A08" + PAN;

        for (String text : printed(hex, Map.of("70", FieldSensitivity.none()))) {
            EmvChecks.assertNoPartOf(PAN, text, hex);
        }
    }

    @Test
    void test_parse_tagTheModuleProtects_isRefused() {
        for (String tag : List.of("56", "57", "5A", "5a", "9F26", "9F6B", "9f6b")) {
            for (FieldSensitivity sensitivity : List.of(FieldSensitivity.none(), FieldSensitivity.hidden())) {
                assertRefused(Map.of(tag, sensitivity), "fixed");
            }
        }
    }

    @Test
    void test_parse_customTransformOfTemplate_isRefused() {
        assertRefused(Map.of("70", FieldSensitivity.custom(value -> value)), "template 70");
    }

    @Test
    void test_parse_keyThatIsNotOneTag_isRefused() {
        for (String key : List.of("", "D", "DF", "DF0", "ZZ", " 9C", "9C9A", "0x9C",
                "DF\uFF10\uFF11", "\uFF24\uFF26\uFF10\uFF11")) {
            assertRefused(Map.of(key, FieldSensitivity.masked()), "not the hex form of one BER-TLV tag");
        }
    }

    @Test
    void test_parse_sameTagInTwoCases_isRefused() {
        assertRefused(Map.of("DF01", FieldSensitivity.masked(), "df01", FieldSensitivity.none()), "twice");
    }

    @Test
    void test_parse_nullMap_throws() {
        PacqBuf buf = PacqBuf.wrap(HEX.parseHex(ITEM));

        assertThatNullPointerException().isThrownBy(() -> EmvBerTlvSpec.parse(buf, null));
        assertThatNullPointerException().isThrownBy(() -> EmvBerTlvSpec.childSpec(buf, null));
    }

    private static void assertRefused(Map<String, FieldSensitivity> sensitivities, String reason) {
        PacqBuf buf = PacqBuf.wrap(HEX.parseHex(ITEM));

        assertThatIllegalArgumentException().isThrownBy(() -> EmvBerTlvSpec.parse(buf, sensitivities))
                .withMessageContaining(reason);
        assertThatIllegalArgumentException().isThrownBy(() -> EmvBerTlvSpec.childSpec(buf, sensitivities))
                .withMessageContaining(reason);
    }
}
