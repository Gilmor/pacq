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

import dev.pacq.core.FieldId;
import dev.pacq.core.FieldKey;
import dev.pacq.core.Message;
import dev.pacq.core.MessageBuilder;
import dev.pacq.core.PacqBuf;
import dev.pacq.core.PacqSpec;
import dev.pacq.core.ParseResult;
import dev.pacq.core.field.FieldNode;
import dev.pacq.core.sensitivity.FieldSensitivity;
import dev.pacq.core.trace.AsciiArtExporter;
import dev.pacq.core.trace.Trace;
import dev.pacq.testfixtures.FixtureLoader;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/** {@link EmvBerTlvSpec#asHexText()} gives the same as the binary form, with the offsets of the characters. */
class EmvHexTextTest {

    private static final EmvHexText HEX_TEXT = EmvBerTlvSpec.asHexText();
    private static final HexFormat HEX = HexFormat.of().withUpperCase();
    private static final String PAN = "5413330089010434";

    interface HostSpec {
    }

    private static final FieldKey<HostSpec, Message<EmvBerTlvSpec>> EMV_FIELD = FieldKey.of(55);

    private static byte[] ascii(String characters) {
        return characters.getBytes(StandardCharsets.US_ASCII);
    }

    private static PacqBuf buf(String characters) {
        return PacqBuf.wrap(ascii(characters));
    }

    private static PacqSpec<HostSpec> host(int length, PacqSpec<EmvBerTlvSpec> content) {
        return PacqSpec.<HostSpec>builder(new HostSpec() {
        }).withChildFormat(EMV_FIELD, length, content).build();
    }

    private static void assertSameMessage(Message<EmvBerTlvSpec> actual, Message<EmvBerTlvSpec> expected) {
        assertThat(actual.fieldIds()).isEqualTo(expected.fieldIds());
        for (FieldId id : expected.fieldIds()) {
            Object value = expected.navigate(id).get();
            if (value instanceof byte[] octets) {
                assertThat((byte[]) actual.navigate(id).get()).as("%s", id).isEqualTo(octets);
            } else {
                FieldKey<EmvBerTlvSpec, Message<EmvBerTlvSpec>> key = FieldKey.of(id);
                assertSameMessage(actual.get(key).get(), expected.get(key).get());
            }
        }
    }

    /** All numbers of the hex tree are twice those of the binary one; everything else is equal. */
    private static void assertTwiceAsLong(FieldNode actual, FieldNode expected) {
        assertThat(actual.id()).isEqualTo(expected.id());
        assertThat(actual.offset()).isEqualTo(2 * expected.offset());
        assertThat(actual.length()).isEqualTo(2 * expected.length());
        assertThat(actual.sensitivity()).isEqualTo(expected.sensitivity());
        assertThat(actual.prefixes().map(part -> part.length()))
                .isEqualTo(expected.prefixes().map(part -> 2 * part.length()));
        assertThat(actual.children()).hasSameSizeAs(expected.children());
        actual.children().zip(expected.children()).forEach(pair -> assertTwiceAsLong(pair._1, pair._2));
    }

    private static void assertSameAsBinary(byte[] binary) {
        byte[] characters = ascii(HEX.formatHex(binary));
        ParseResult<EmvBerTlvSpec> expected = EmvBerTlvSpec.parse(PacqBuf.wrap(binary));

        ParseResult<EmvBerTlvSpec> result = HEX_TEXT.parse(PacqBuf.wrap(characters));

        assertThat(result.isSuccess()).as("%s", result.error()).isTrue();
        assertSameMessage(result.message().get(), expected.message().get());
        assertTwiceAsLong(result.rootNode(), expected.rootNode());
        EmvChecks.assertCoversEachByteOnce(result, PacqBuf.wrap(characters), 0, "");
        assertThat(HEX_TEXT.serialize(result.message().get()).get()).isEqualTo(characters);
        assertThat(EmvBerTlvSpec.serialize(result.message().get()).get()).isEqualTo(binary);
    }

    @ParameterizedTest
    @ValueSource(strings = {"purchase", "nineteen-tags", "single-tag", "text-values", "purchase-selected-tags",
            "refund", "integer-negative", "integer-above-signed-range", "counter-above-signed-range"})
    void test_parse_conformanceMessageInHexText_isTheSameMessage(String name) {
        assertSameAsBinary(FixtureLoader.load("conformance/" + name + ".bin"));
    }

    @Test
    void test_parse_nestedAndRepeatedTags_areTheSameMessage() {
        assertSameAsBinary(HEX.parseHex("6F0D" + "8403F0E0D0" + "A506" + "9C0100" + "9C0120" + "9C0101"));
        assertSameAsBinary(new byte[0]);
    }

    @Test
    void test_trace_showsTheAmountAsOnTheWireAndMasksTheCard() {
        String characters = "9F02060000000123005A08" + PAN + "9f36020a0b";
        PacqBuf source = buf(characters);

        String drawn = new AsciiArtExporter().render(Trace.of(HEX_TEXT.parse(source), source));

        assertThat(drawn).contains("#9F02 @0+18 000000012300").contains("#5A @18+20 ****************")
                .contains("#9F36 @38+10 0A0B").doesNotContain("3030");
    }

    /** As digits, and as the hex of the characters, in data cut at every character. */
    @Test
    void test_parse_cardDataCutAtEveryCharacter_isNotPrinted() {
        String characters = "70" + "15" + "5A08" + PAN + "5708" + PAN + "9C0100".substring(0, 2);
        assertThat(characters).hasSize(2 * 23);
        for (int length = 0; length <= characters.length(); length++) {
            PacqBuf source = buf(characters.substring(0, length));

            String printed = EmvChecks.everythingPrinted(HEX_TEXT.parse(source), source);

            EmvChecks.assertNoPartOf(PAN, printed, "cut at " + length);
            EmvChecks.assertNoPartOf(HEX.formatHex(ascii(PAN)), printed, "cut at " + length);
        }
    }

    @Test
    void test_parse_tagSensitivities_holdAndACustomOneGetsTheOctets() {
        List<byte[]> seen = new ArrayList<>();
        Map<String, FieldSensitivity> sensitivities = Map.of("df01", FieldSensitivity.masked(),
                "DF02", FieldSensitivity.custom(octets -> {
                    seen.add(octets.getBytes(0, octets.readableBytes()));
                    return octets.slice(0, 1);
                }));
        String characters = "DF0102C1C2" + "DF0202D1D2";

        for (ParseResult<?> result : List.of(HEX_TEXT.parse(buf(characters), sensitivities),
                host(characters.length(), HEX_TEXT.childSpec(buf(characters), sensitivities)).parse(buf(characters)))) {
            String drawn = new AsciiArtExporter().render(Trace.of(result, buf(characters)));
            assertThat(drawn).contains("#DF01 @0+10 ****").contains("#DF02 @10+10 D1").doesNotContain("D1D2");
        }
        assertThat(seen).hasSize(2).allSatisfy(octets -> assertThat(octets).isEqualTo(HEX.parseHex("D1D2")));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> HEX_TEXT.parse(buf(""), Map.of("5A", FieldSensitivity.none())));
    }

    @Test
    void test_childSpec_inAHostFormat_readsAndWritesHexText() {
        String characters = "9F02060000000123007003" + "9C0100";
        PacqBuf content = buf(characters);

        ParseResult<HostSpec> result = host(characters.length(), HEX_TEXT.childSpec(content)).parse(buf(characters));

        Message<EmvBerTlvSpec> chip = result.message().get().get(EMV_FIELD).get();
        assertThat(chip.get(EmvTags.TAG_9F02_AMOUNT_AUTHORISED).get()).isEqualTo(HEX.parseHex("000000012300"));
        assertThat(host(0, HEX_TEXT.childSpec(chip)).serialize(result.message().get()).get())
                .isEqualTo(ascii(characters));
    }

    @Test
    void test_childSpec_badCharacterInATemplate_hasItsOffsetInTheHost() {
        String characters = "9C0100" + "7005" + "9F02020?00";

        ParseResult<HostSpec> result = host(characters.length(), HEX_TEXT.childSpec(buf(characters))).parse(buf(characters));

        assertThat(result.error().get().deepest().byteOffset()).isEqualTo(17);
        assertThat(result.error().get().deepest().observed()).isEqualTo("another character");
        assertThat(HEX_TEXT.parse(buf(characters)).error().get().byteOffset()).isEqualTo(17);
    }

    @Test
    void test_serialize_valueThatIsNoByteArray_isTheSameErrorAsInBinary() {
        Message<EmvBerTlvSpec> message = MessageBuilder.forSpec(EmvBerTlvSpec.marker())
                .withField(FieldKey.<EmvBerTlvSpec, String>of("9C"), "SECRET").build();

        assertThat(HEX_TEXT.serialize(message).causeOption().get().message())
                .isEqualTo("serialize: the value of tag 9C must be a byte array")
                .isEqualTo(EmvBerTlvSpec.serialize(message).causeOption().get().message());
    }

    @Test
    void test_parse_lowerCase_isWrittenInUpperCase() {
        Message<EmvBerTlvSpec> message = HEX_TEXT.parse(buf("9f36020a0b")).message().get();

        assertThat(message.get(EmvTags.TAG_9F36_APP_TRANSACTION_COUNTER).get()).containsExactly(0x0A, 0x0B);
        assertThat(HEX_TEXT.serialize(message).get()).isEqualTo(ascii("9F36020A0B"));
    }

    @Test
    void test_parse_99Templates_isTheLimit() {
        String content = "";
        for (int level = 1; level <= 100; level++) {
            int length = content.length() / 2;
            content = "70" + (length < 128 ? "" : "81") + String.format(Locale.ROOT, "%02X", length) + content;
            ParseResult<EmvBerTlvSpec> result = HEX_TEXT.parse(buf(content));
            assertThat(result.isSuccess()).as("%d templates", level).isEqualTo(level < 100);
        }
        assertThat(HEX_TEXT.parse(buf(content)).error().get().expected()).isEqualTo("RECURSION_LIMIT_EXCEEDED");
    }

    @Test
    void test_nullArguments_throwNullPointerException() {
        assertThatNullPointerException().isThrownBy(() -> HEX_TEXT.parse(null));
        assertThatNullPointerException().isThrownBy(() -> HEX_TEXT.parse(buf(""), null));
        assertThatNullPointerException().isThrownBy(() -> HEX_TEXT.serialize(null));
        assertThatNullPointerException().isThrownBy(() -> HEX_TEXT.childSpec((PacqBuf) null));
        assertThatNullPointerException().isThrownBy(() -> HEX_TEXT.childSpec((Message<EmvBerTlvSpec>) null));
        assertThatNullPointerException().isThrownBy(() -> HEX_TEXT.childSpec(null, Map.of()));
    }

    @Test
    void test_parse_binaryDataAsHexText_isAnError() {
        byte[] binary = FixtureLoader.load("conformance/purchase.bin");

        assertThat(HEX_TEXT.parse(PacqBuf.wrap(binary)).error().get().byteOffset()).isZero();
        assertThat(HEX_TEXT.parse(PacqBuf.wrap(Arrays.copyOf(binary, 1))).isFailure()).isTrue();
    }
}
