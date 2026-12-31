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
import dev.pacq.core.field.FieldNode;
import dev.pacq.core.trace.Trace;
import io.vavr.control.Option;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Searches every display surface of parsed EMV data for the PAN carried in tag 5A and in tag 57
 * (track 2 equivalent data) and for the application cryptogram (9F26): node display values, the
 * trace, {@code toString()} of the result and error texts. The module declares no PIN block tag.
 */
class EmvLeakTest {

    private static final HexFormat HEX = HexFormat.of().withUpperCase();
    private static final String PAN = "4111111111111111";
    private static final String TRACK2 = PAN + "D29122011234567F";
    private static final String CRYPTOGRAM = "0412AC89ABCDEF67";

    /** Template 70 with tags 5A, 57 and 9F26, followed by a top-level 9C. */
    private static byte[] wire() {
        return HEX.parseHex("7027" + "5A08" + PAN + "5710" + TRACK2 + "9F2608" + CRYPTOGRAM + "9C0100");
    }

    private static void assertNoLeak(String surface) {
        assertThat(surface.toUpperCase(Locale.ROOT)).doesNotContain(PAN).doesNotContain(CRYPTOGRAM);
    }

    private static void assertNoLeakInTree(FieldNode node, PacqBuf buf) {
        assertNoLeak(node.displayValue(buf));
        for (FieldNode child : node.children()) {
            assertNoLeakInTree(child, buf);
        }
    }

    @Test
    void test_parse_templateWithTrack2_showsNoPanInTreeNorToString() {
        PacqBuf buf = PacqBuf.wrap(wire());

        ParseResult<EmvBerTlvSpec> result = EmvBerTlvSpec.parse(buf);

        assertThat(result.isSuccess()).isTrue();
        assertThat(result.rootNode().rawValue(buf)).contains(PAN).contains(CRYPTOGRAM);
        assertNoLeakInTree(result.rootNode(), buf);
        assertNoLeak(result.toString());
    }

    @Test
    void test_parse_otherTrackDataTags_showNoPan() {
        for (String tag : new String[] {"56", "9F6B"}) {
            PacqBuf buf = PacqBuf.wrap(HEX.parseHex(tag + "10" + TRACK2));

            ParseResult<EmvBerTlvSpec> result = EmvBerTlvSpec.parse(buf);

            assertThat(result.isSuccess()).as("tag %s", tag).isTrue();
            assertNoLeakInTree(result.rootNode(), buf);
        }
    }

    interface HostSpec {
    }

    @Test
    void test_trace_ofEmvDataInHostSpec_showsNoPan() {
        PacqBuf buf = PacqBuf.wrap(wire());
        PacqSpec<HostSpec> host = PacqSpec.<HostSpec>builder(new HostSpec() {
        })
                .withChildFormat(FieldKey.<HostSpec, Message<EmvBerTlvSpec>>of(55), buf.readableBytes(),
                        EmvBerTlvSpec.childSpec(buf))
                .build();

        ParseResult<HostSpec> result = host.parse(buf);

        assertThat(result.isSuccess()).isTrue();
        assertThat(Trace.of(result, buf).toString()).contains("9F26").contains("[hidden]");
        assertNoLeak(EmvChecks.everythingPrinted(result, buf));
    }

    @Test
    void test_error_ofTruncatedData_showsNoPan() {
        for (int length = 1; length < wire().length - 3; length++) {
            PacqBuf buf = PacqBuf.wrap(Arrays.copyOf(wire(), length));

            ParseResult<EmvBerTlvSpec> result = EmvBerTlvSpec.parse(buf);

            assertThat(result.isFailure()).as("length %d", length).isTrue();
            assertNoLeak(result.error().get().toString());
            assertNoLeak(result.toString());
            assertNoLeakInTree(result.rootNode(), buf);
        }
    }

    // --- repeated tags and data that cannot be read to the end -------------------------------

    /** Every part of these values is unlike the rest of the data, so a leaked part is found too. */
    private static final String OTHER_PAN = "5413330089010434";
    private static final String OTHER_TRACK2 = OTHER_PAN + "D29126782345678F";
    private static final String OTHER_CRYPTOGRAM = "C3D4E5F6A7B8C9DA";

    private static String pan() {
        return "5A08" + OTHER_PAN;
    }

    private static String track2() {
        return "5710" + OTHER_TRACK2;
    }

    private static String cryptogram() {
        return "9F2608" + OTHER_CRYPTOGRAM;
    }

    /** Parses {@code hex} at the top level and as a grafted field and searches all it prints. */
    private static void assertNoSecretPrinted(String hex, Option<Boolean> success) {
        byte[] content = HEX.parseHex(hex);
        PacqBuf buf = PacqBuf.wrap(content);
        PacqSpec<HostSpec> host = PacqSpec.<HostSpec>builder(new HostSpec() {
        })
                .withChildFormat(FieldKey.<HostSpec, Message<EmvBerTlvSpec>>of(55), content.length,
                        EmvBerTlvSpec.childSpec(buf))
                .build();
        ParseResult<HostSpec> grafted = host.parse(PacqBuf.wrap(content));
        ParseResult<EmvBerTlvSpec> direct = EmvBerTlvSpec.parse(buf);
        for (ParseResult<?> result : List.of(direct, grafted)) {
            success.forEach(expected -> assertThat(result.isSuccess()).as(hex).isEqualTo(expected));
            String printed = EmvChecks.everythingPrinted(result, PacqBuf.wrap(content));
            for (String secret : List.of(OTHER_PAN, OTHER_TRACK2, OTHER_CRYPTOGRAM)) {
                EmvChecks.assertNoPartOf(secret, printed, hex);
            }
        }
    }

    @Test
    void test_parse_repeatedTags_showNoCardData() {
        String date = "9A03250101";
        for (String items : new String[] {
                track2() + track2(), date + date + track2(), date + date + pan(),
                cryptogram() + cryptogram(), pan() + pan()}) {
            assertNoSecretPrinted(items, Option.some(true));
            assertNoSecretPrinted("70" + String.format(Locale.ROOT, "%02X", items.length() / 2) + items,
                    Option.some(true));
        }
    }

    @Test
    void test_parse_dataCutAtEveryLength_showNoCardData() {
        String content = "9C0100" + pan() + track2() + cryptogram();
        String template = "70" + String.format(Locale.ROOT, "%02X", content.length() / 2) + content;
        String nested = "6F" + String.format(Locale.ROOT, "%02X", template.length() / 2) + template;
        for (String whole : new String[] {content, template, nested}) {
            for (int length = 0; length <= whole.length(); length += 2) {
                assertNoSecretPrinted(whole.substring(0, length), Option.none());
            }
        }
    }

    @Test
    void test_parse_brokenItemInFrontOfCardData_masksTheRest() {
        for (String broken : new String[] {"9A80", "9A84FFFFFFFF", "9A817F", "9A830000"}) {
            assertNoSecretPrinted(broken + track2() + pan() + cryptogram(), Option.some(false));
            assertNoSecretPrinted("7040" + broken + track2() + pan() + cryptogram(), Option.some(false));
        }
    }

    // --- bytes that are not EMV items --------------------------------------------------------

    private static final FieldKey<HostSpec, Message<EmvBerTlvSpec>> EMV_FIELD = FieldKey.of(55);

    private static PacqSpec.Builder<HostSpec> host() {
        return PacqSpec.builder(new HostSpec() {
        });
    }

    private static PacqSpec.Builder<HostSpec> withEmv(PacqSpec.Builder<HostSpec> host, String items) {
        PacqBuf content = PacqBuf.wrap(HEX.parseHex(items));
        return host.withChildFormat(EMV_FIELD, content.readableBytes(), EmvBerTlvSpec.childSpec(content));
    }

    /**
     * Tags 5A, 57 and 9F26 are read. The unknown bytes are behind a broken item, in front of the EMV
     * field, and behind it as trailing bytes and as an undeclared field.
     */
    private static Map<String, PacqSpec<HostSpec>> specsWithUnknownBytes(String items, String unknown) {
        String broken = items + "9A80" + unknown;
        return Map.of(
                broken, withEmv(host(), broken).build(),
                unknown + items, withEmv(host().withUnknown(unknown.length() / 2), items).build(),
                items + unknown, withEmv(host(), items).build(),
                items + unknown + "00", withEmv(host(), items)
                        .failAtUnknown("a declared field", "field 63").build());
    }

    @Test
    void test_trace_cardDataInUnknownBytes_isMaskedByDefault() {
        String items = pan() + track2() + cryptogram();
        specsWithUnknownBytes(items, "9C0100" + items).forEach((hex, spec) -> {
            PacqBuf buf = PacqBuf.wrap(HEX.parseHex(hex));

            ParseResult<HostSpec> result = spec.parse(buf);

            String printed = EmvChecks.everythingPrinted(result, buf);
            for (String secret : List.of(OTHER_PAN, OTHER_TRACK2, OTHER_CRYPTOGRAM)) {
                EmvChecks.assertNoPartOf(secret, printed, hex);
            }
            assertThat(EmvChecks.printed(EmvChecks.assertBothModes(result, buf, hex))).as(hex).contains(items);
        });
    }

    @Test
    void test_trace_unknownBytesShown_declaredTagsStayMasked() {
        String items = pan() + track2() + cryptogram();
        specsWithUnknownBytes(items, "52455354").forEach((hex, spec) -> {
            PacqBuf buf = PacqBuf.wrap(HEX.parseHex(hex));

            String shown = EmvChecks.printed(EmvChecks.assertBothModes(spec.parse(buf), buf, hex));

            assertThat(shown).as(hex).contains("52455354").contains("#5A").contains("#57").contains("#9F26");
            for (String secret : List.of(OTHER_PAN, OTHER_TRACK2, OTHER_CRYPTOGRAM)) {
                EmvChecks.assertNoPartOf(secret, shown, hex);
            }
        });
    }
}
