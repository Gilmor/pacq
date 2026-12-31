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
import dev.pacq.core.MessageBuilder;
import dev.pacq.core.PacqBuf;
import dev.pacq.core.ParseResult;
import dev.pacq.core.field.FieldNode;
import dev.pacq.core.field.UnknownNode;
import dev.pacq.core.sensitivity.FieldSensitivity;
import dev.pacq.core.trace.Trace;
import dev.pacq.core.trace.UnknownBytes;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Malformed messages keep what was read, report an absolute offset, and never lose a byte. Random
 * inputs come from fixed seeds, so a failure names the seed that repeats it.
 */
class Iso8583MalformedMessageTest {

    private static final int BITMAP_OFFSET = 4;
    private static final int MESSAGES = 200;
    private static final int CHANGES_PER_MESSAGE = 40;

    /** Fields 2, 3, 41, 52 and 70. */
    private static byte[] valid() {
        return Iso8583Spec.serialize(MessageBuilder.forSpec(Iso8583Spec.marker())
                .withField(Iso8583Fields.MTI, "1200")
                .withField(Iso8583Fields.F002_PAN, "4111111111111111")
                .withField(Iso8583Fields.F003_PROC_CODE, "003000")
                .withField(Iso8583Fields.F041_TERMINAL_ID, "PACQ0042")
                .withField(Iso8583Fields.F052_PIN_BLOCK, new byte[] {1, 2, 3, 4, 5, 6, 7, 8})
                .withField(Iso8583Fields.F070_NETWORK_MGMT_INFO_CODE, "301")
                .build()).get();
    }

    private static byte[] withBit(byte[] message, int fieldNumber) {
        byte[] changed = message.clone();
        changed[BITMAP_OFFSET + (fieldNumber - 1) / 8] |= (byte) (0x80 >> ((fieldNumber - 1) % 8));
        return changed;
    }

    private static ParseResult<Iso8583Spec> parseAt(int start, byte[] message, String description) {
        byte[] whole = new byte[start + message.length];
        System.arraycopy(message, 0, whole, start, message.length);
        PacqBuf buf = PacqBuf.wrap(whole);
        buf.readerIndex(start);
        ParseResult<Iso8583Spec> result = Iso8583Spec.parse(buf);
        Iso8583Checks.assertCoversEachByteOnce(result, buf, start, description);
        Iso8583Checks.assertBothModes(result, buf, description);
        result.error().forEach(error ->
                assertThat(error.byteOffset()).as(description).isBetween(start, whole.length));
        return result;
    }

    private static List<String> ids(ParseResult<Iso8583Spec> result) {
        return result.rootNode().children().map(node -> node.id().map(id -> id.asText()).getOrElse("?")).asJava();
    }

    // --- undeclared bitmap bit ---------------------------------------------------------------

    @Test
    void test_parse_undeclaredBit_keepsTheFieldsBeforeItAndNamesTheField() {
        int startOfF041 = 4 + 16 + 18 + 6;
        int startOfF070 = startOfF041 + 8 + 8;
        int end = startOfF070 + 3;
        record Case(int field, int offset, List<String> ids) {
        }
        for (Case each : List.of(
                new Case(5, startOfF041, List.of("MTI", "BITMAP", "2", "3", "?")),
                new Case(48, startOfF041 + 8, List.of("MTI", "BITMAP", "2", "3", "41", "?")),
                new Case(64, startOfF070, List.of("MTI", "BITMAP", "2", "3", "41", "52", "?")),
                new Case(65, startOfF070, List.of("MTI", "BITMAP", "2", "3", "41", "52", "?")),
                new Case(66, startOfF070, List.of("MTI", "BITMAP", "2", "3", "41", "52", "?")),
                new Case(100, end, List.of("MTI", "BITMAP", "2", "3", "41", "52", "70")),
                new Case(128, end, List.of("MTI", "BITMAP", "2", "3", "41", "52", "70")))) {
            for (int start : new int[] {0, 3}) {
                String description = "field " + each.field() + " at " + start;

                ParseResult<Iso8583Spec> result = parseAt(start, withBit(valid(), each.field()), description);

                assertThat(result.isFailure()).as(description).isTrue();
                assertThat(result.error().get().byteOffset()).as(description).isEqualTo(start + each.offset());
                assertThat(result.error().get().observed()).endsWith("undeclared field " + each.field());
                assertThat(ids(result)).as(description).isEqualTo(each.ids());
            }
        }
    }

    @Test
    void test_parse_undeclaredBitAsTheOnlyField_startsRightBehindTheBitmap() {
        byte[] message = {'1', '2', '0', '0', 0x08, 0, 0, 0, 0, 0, 0, 0, 'A', 'B'};

        ParseResult<Iso8583Spec> result = parseAt(3, message, "field 5 only");

        assertThat(result.error().get().byteOffset()).isEqualTo(3 + 12);
        assertThat(ids(result)).containsExactly("MTI", "BITMAP", "?");
    }

    /** Stars by default, the bytes only when the caller asks for them. */
    @Test
    void test_parse_undeclaredBit_showsTheRestAsStarsOrOnRequestAsHex() {
        byte[] message = withBit(valid(), 5);

        ParseResult<Iso8583Spec> result = parseAt(0, message, "field 5");

        PacqBuf source = PacqBuf.wrap(message);
        FieldNode rest = result.rootNode().children().last();
        assertThat(rest).isInstanceOf(UnknownNode.class);
        assertThat(rest.effectiveSensitivity()).isEqualTo(FieldSensitivity.masked());
        assertThat(rest.displayValue(source)).isEqualTo("*".repeat(rest.length()));
        assertThat(Trace.of(result, source).root().children().last().displayValue())
                .isEqualTo("*".repeat(rest.length()));
        assertThat(Trace.of(result, source, UnknownBytes.SHOWN).root().children().last().displayValue())
                .startsWith("5041435130303432").hasSize(2 * rest.length());
    }

    @Test
    void test_parse_brokenFieldBeforeUndeclaredOne_failsAtTheBrokenFieldAndMasksTheRest() {
        byte[] message = withBit(valid(), 48);
        message[4 + 16 + 18] = 'X';

        ParseResult<Iso8583Spec> result = parseAt(0, message, "broken F003");

        assertThat(result.error().get().byteOffset()).isEqualTo(4 + 16 + 18);
        assertThat(ids(result)).containsExactly("MTI", "BITMAP", "2", "?");
        assertThat(result.rootNode().children().last().effectiveSensitivity()).isEqualTo(FieldSensitivity.masked());
    }

    // --- short messages ----------------------------------------------------------------------

    @Test
    void test_parse_shortMtiOrBitmap_keepsWhatWasRead() {
        ParseResult<Iso8583Spec> empty = parseAt(3, new byte[0], "empty");
        ParseResult<Iso8583Spec> shortMti = parseAt(3, Arrays.copyOf(valid(), 3), "short MTI");
        ParseResult<Iso8583Spec> shortPrimary = parseAt(3, Arrays.copyOf(valid(), 11), "short primary bitmap");
        ParseResult<Iso8583Spec> shortSecondary = parseAt(3, Arrays.copyOf(valid(), 19), "short secondary bitmap");

        assertThat(empty.error().get().byteOffset()).isEqualTo(3);
        assertThat(ids(empty)).isEmpty();
        assertThat(shortMti.error().get().byteOffset()).isEqualTo(3);
        assertThat(ids(shortMti)).containsExactly("?");
        assertThat(shortPrimary.error().get().byteOffset()).isEqualTo(7);
        assertThat(ids(shortPrimary)).containsExactly("MTI", "?");
        assertThat(shortSecondary.error().get().byteOffset()).isEqualTo(7);
        assertThat(ids(shortSecondary)).containsExactly("MTI", "?");
    }

    // --- random input ------------------------------------------------------------------------

    private static byte[] randomMessage(Random random) {
        Message<Iso8583Spec> message = MessageBuilder.forSpec(Iso8583Spec.marker())
                .withField(Iso8583Fields.MTI, "1200").build();
        if (random.nextBoolean()) {
            message = message.with(Iso8583Fields.F002_PAN, "9081726354453627189".substring(random.nextInt(8)));
        }
        if (random.nextBoolean()) {
            message = message.with(Iso8583Fields.F004_AMOUNT, "000000012345");
        }
        if (random.nextBoolean()) {
            message = message.with(Iso8583Fields.F041_TERMINAL_ID, "PACQ0042");
        }
        if (random.nextBoolean()) {
            byte[] pinBlock = new byte[8];
            random.nextBytes(pinBlock);
            message = message.with(Iso8583Fields.F052_PIN_BLOCK, pinBlock);
        }
        if (random.nextBoolean()) {
            message = message.with(Iso8583Fields.F070_NETWORK_MGMT_INFO_CODE, "301");
        }
        return Iso8583Spec.serialize(message).get();
    }

    @Test
    void test_parse_randomMessages_coverEachByteOnceAndNeverThrow() {
        List<Integer> failures = new ArrayList<>();
        for (int seed = 0; seed < MESSAGES; seed++) {
            Random random = new Random(seed);
            byte[] message = randomMessage(random);
            ParseResult<Iso8583Spec> unchanged = parseAt(random.nextInt(3), message, "seed " + seed);
            assertThat(unchanged.isSuccess()).as("seed %d: %s", seed, unchanged.error()).isTrue();
            assertThat(Iso8583Spec.serialize(unchanged.message().get()).get()).as("seed %d", seed).isEqualTo(message);

            for (int change = 0; change < CHANGES_PER_MESSAGE; change++) {
                byte[] input = Arrays.copyOf(message, random.nextInt(message.length + 3));
                for (int i = random.nextInt(4); i > 0 && input.length > 0; i--) {
                    input[random.nextInt(input.length)] = (byte) random.nextInt(256);
                }
                if (parseAt(random.nextInt(3), input, "seed " + seed + ", change " + change).isFailure()) {
                    failures.add(change);
                }
            }
        }
        assertThat(failures).hasSizeGreaterThan(MESSAGES * CHANGES_PER_MESSAGE / 2);
        assertThat(failures).hasSizeLessThan(MESSAGES * CHANGES_PER_MESSAGE);
    }
}
