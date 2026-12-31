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
import dev.pacq.core.field.UnknownNode;
import dev.pacq.core.layer.Layers;
import dev.pacq.core.outcome.ParseError;
import dev.pacq.core.sensitivity.FieldSensitivity;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Malformed EMV data keep what was read, report an absolute offset, and never lose a byte. Random
 * inputs come from fixed seeds, so a failure names the seed that repeats it.
 */
class EmvMalformedDataTest {

    private static final HexFormat HEX = HexFormat.of().withUpperCase();
    private static final int MESSAGES = 300;
    private static final int CHANGES_PER_MESSAGE = 40;
    private static final String[] PRIMITIVE_TAGS = {"9A", "9C", "57", "5A", "9F26", "DF8101", "4F"};
    private static final String[] TEMPLATE_TAGS = {"70", "6F", "A5", "61"};

    interface HostSpec {
    }

    private static byte[] behind(int start, byte[] content) {
        byte[] whole = new byte[start + content.length];
        System.arraycopy(content, 0, whole, start, content.length);
        return whole;
    }

    private static ParseResult<EmvBerTlvSpec> parseAt(int start, byte[] content, String description) {
        PacqBuf buf = PacqBuf.wrap(behind(start, content));
        buf.readerIndex(start);
        ParseResult<EmvBerTlvSpec> result = EmvBerTlvSpec.parse(buf);
        EmvChecks.assertCoversEachByteOnce(result, buf, start, description);
        EmvChecks.assertBothModes(result, buf, description);
        result.error().forEach(error ->
                assertThat(error.byteOffset()).as(description).isBetween(start, start + content.length));
        return result;
    }

    private static String shape(FieldNode node) {
        String name = node.id().map(id -> id.asText()).getOrElse("?");
        return node.hasChildren()
                ? name + node.children().map(EmvMalformedDataTest::shape).mkString("(", " ", ")")
                : name;
    }

    // --- what is kept ------------------------------------------------------------------------

    @Test
    void test_parse_malformedItem_keepsTheItemsBeforeItAndMasksTheRest() {
        ParseResult<EmvBerTlvSpec> result = parseAt(0, HEX.parseHex("9C0100" + "4F01AA" + "9A80" + "9C0100"), "");

        assertThat(result.error().get().byteOffset()).isEqualTo(7);
        assertThat(shape(result.rootNode())).isEqualTo("?(9C 4F ?)");
        FieldNode rest = result.rootNode().children().last();
        assertThat(rest).isInstanceOf(UnknownNode.class);
        assertThat(rest.offset()).isEqualTo(6);
        assertThat(rest.effectiveSensitivity()).isEqualTo(FieldSensitivity.masked());
    }

    @Test
    void test_parse_malformedItemInsideTemplate_reportsTheBadByteAndKeepsTheTemplate() {
        ParseResult<EmvBerTlvSpec> result =
                parseAt(3, HEX.parseHex("9C0100" + "700A" + "4F01AA" + "A505" + "4F01BB" + "9A80" + "9C0100"), "");

        assertThat(result.error().get().byteOffset()).isEqualTo(3 + 14);
        assertThat(result.error().get().causes().isEmpty()).isTrue();
        assertThat(shape(result.rootNode())).isEqualTo("?(9C 70(4F A5(4F ?)) ?)");
    }

    @Test
    void test_parse_templatesLongerThanTheData_keepTheirCompleteItems() {
        ParseResult<EmvBerTlvSpec> result = parseAt(0, HEX.parseHex("6F20" + "4F01AA" + "A510" + "4F01BB" + "9F26"), "");

        assertThat(result.error().get().byteOffset()).isEqualTo(2);
        assertThat(result.error().get().expected()).isEqualTo("32 value bytes");
        assertThat(shape(result.rootNode())).isEqualTo("?(6F(4F A5(4F ?)))");
    }

    // --- offsets -----------------------------------------------------------------------------

    @Test
    void test_parse_readerIndexAboveZero_offsetsAreAbsoluteInTheBuffer() {
        ParseResult<EmvBerTlvSpec> valid = parseAt(3, HEX.parseHex("9C0100" + "7003" + "4F01AA"), "");
        ParseResult<EmvBerTlvSpec> cut = parseAt(3, HEX.parseHex("9C0100" + "9F2608AABB"), "");

        assertThat(valid.isSuccess()).isTrue();
        assertThat(valid.rootNode().children().last().children().head().offset()).isEqualTo(8);
        assertThat(cut.error().get().byteOffset()).isEqualTo(9);
        assertThat(cut.error().get().message()).startsWith("Parse error at byte 9:");
    }

    /** The content is looked at in the host buffer itself, where it does not start at 0. */
    @Test
    void test_childSpec_contentWithReaderIndexThree_shiftsOffsetsOnce() {
        for (String content : new String[] {"9C0100" + "9F2608AABB", "7008" + "9C0100" + "9F2608AABB"}) {
            byte[] whole = behind(3, HEX.parseHex(content));
            PacqBuf buf = PacqBuf.wrap(whole);
            buf.readerIndex(3);
            PacqSpec<EmvBerTlvSpec> child = EmvBerTlvSpec.childSpec(buf);
            PacqSpec<HostSpec> host = PacqSpec.<HostSpec>builder(new HostSpec() {
            })
                    .withField(FieldKey.<HostSpec, byte[]>of(1), Layers.fixedBytes(3))
                    .withChildFormat(FieldKey.<HostSpec, Message<EmvBerTlvSpec>>of(55), whole.length - 3, child)
                    .build();

            ParseResult<HostSpec> result = host.parse(PacqBuf.wrap(whole));

            assertThat(buf.readerIndex()).isEqualTo(3);
            ParseError direct = parseAt(3, HEX.parseHex(content), content).error().get();
            assertThat(result.error().get().deepest().byteOffset()).as(content)
                    .isEqualTo(direct.byteOffset())
                    .isEqualTo(whole.length - 2);
            assertThat(result.error().get().deepest().message()).as(content).isEqualTo(direct.message());
            EmvChecks.assertCoversEachByteOnce(result, PacqBuf.wrap(whole), 0, content);
        }
    }

    // --- random input ------------------------------------------------------------------------

    private static byte[] randomItems(Random random, int depth) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int count = random.nextInt(5);
        for (int i = 0; i < count; i++) {
            boolean template = depth < 4 && random.nextInt(3) == 0;
            byte[] value;
            if (template) {
                value = randomItems(random, depth + 1);
            } else {
                value = new byte[random.nextInt(20) == 0 ? 130 : random.nextInt(9)];
                random.nextBytes(value);
            }
            String[] tags = template ? TEMPLATE_TAGS : PRIMITIVE_TAGS;
            byte[] item = item(tags[random.nextInt(tags.length)], value);
            out.writeBytes(item);
            if (random.nextInt(4) == 0) {
                out.writeBytes(item);
            }
        }
        return out.toByteArray();
    }

    private static byte[] item(String tag, byte[] value) {
        String length = value.length < 128 ? "" : value.length < 256 ? "81" : "82";
        String digits = value.length < 256 ? "%02X" : "%04X";
        return HEX.parseHex(tag + length + String.format(java.util.Locale.ROOT, digits, value.length)
                + HEX.formatHex(value));
    }

    @Test
    void test_parse_randomValidStream_coversEachByteAndSerializesBack() {
        for (int seed = 0; seed < MESSAGES; seed++) {
            Random random = new Random(seed);
            byte[] valid = randomItems(random, 0);

            ParseResult<EmvBerTlvSpec> result = parseAt(random.nextInt(3), valid, "seed " + seed);

            assertThat(result.isSuccess()).as("seed %d: %s", seed, result.error()).isTrue();
            assertThat(EmvBerTlvSpec.serialize(result.message().get()).get()).as("seed %d", seed).isEqualTo(valid);
        }
    }

    @Test
    void test_parse_randomChangedStream_neverThrowsAndCoversEachByteOnce() {
        int failed = 0;
        for (int seed = 0; seed < MESSAGES; seed++) {
            Random random = new Random(seed);
            byte[] valid = randomItems(random, 0);
            for (int change = 0; change < CHANGES_PER_MESSAGE; change++) {
                byte[] input = Arrays.copyOf(valid, random.nextInt(valid.length + 3));
                for (int i = random.nextInt(3); i > 0 && input.length > 0; i--) {
                    input[random.nextInt(input.length)] = (byte) random.nextInt(256);
                }

                String description = "seed " + seed + ", change " + change;
                ParseResult<EmvBerTlvSpec> result = parseAt(random.nextInt(3), input, description);

                failed += result.isFailure() ? 1 : 0;
                assertGraftedLikewise(input, result, description);
            }
        }
        assertThat(failed).isBetween(MESSAGES * CHANGES_PER_MESSAGE / 4, MESSAGES * CHANGES_PER_MESSAGE - MESSAGES);
    }

    private static void assertGraftedLikewise(byte[] input, ParseResult<EmvBerTlvSpec> direct, String description) {
        PacqBuf buf = PacqBuf.wrap(input);
        PacqSpec<HostSpec> host = PacqSpec.<HostSpec>builder(new HostSpec() {
        })
                .withChildFormat(FieldKey.<HostSpec, Message<EmvBerTlvSpec>>of(55), input.length,
                        EmvBerTlvSpec.childSpec(buf))
                .build();
        ParseResult<HostSpec> result = host.parse(buf);
        EmvChecks.assertCoversEachByteOnce(result, buf, 0, description);
        assertThat(result.isSuccess()).as(description).isEqualTo(direct.isSuccess());
    }
}
