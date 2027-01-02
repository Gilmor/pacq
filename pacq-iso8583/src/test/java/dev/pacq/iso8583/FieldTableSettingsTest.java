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
import dev.pacq.core.FieldKey;
import dev.pacq.core.Message;
import dev.pacq.core.MessageBuilder;
import dev.pacq.core.PacqBuf;
import dev.pacq.core.ParseResult;
import dev.pacq.core.field.FieldNode;
import dev.pacq.core.field.Prefix;
import dev.pacq.core.field.PrefixKind;
import dev.pacq.core.outcome.ParseError;
import dev.pacq.core.sensitivity.FieldSensitivity;
import dev.pacq.core.sensitivity.SensitivityMasks;
import dev.pacq.core.trace.Trace;
import dev.pacq.tlv.emv.EmvBerTlvSpec;
import dev.pacq.tlv.emv.EmvTags;
import org.junit.jupiter.api.Test;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** A table with a message type in BCD, lengths in EBCDIC and text in EBCDIC, each alone and all together. */
class FieldTableSettingsTest {

    private static final class Toy {
    }

    private static final Toy MARKER = new Toy();
    private static final HexFormat HEX = HexFormat.of();
    private static final Charset IBM273 = Charset.forName("IBM273");
    private static final List<Charset> EBCDIC = List.of(Charset.forName("IBM037"), IBM273, Charset.forName("IBM500"),
            Charset.forName("IBM1047"));

    private static final FieldKey<Toy, String> MTI = FieldKey.of("MTI");
    private static final FieldKey<Toy, String> PAN = FieldKey.of(2);
    private static final FieldKey<Toy, String> NAME = FieldKey.of(43);
    private static final FieldKey<Toy, String> ASCII_TEXT = FieldKey.of(44);
    private static final FieldKey<Toy, Message<EmvBerTlvSpec>> CHIP = FieldKey.of(55);
    private static final FieldKey<Toy, byte[]> RAW = FieldKey.of(128);

    /** Fields 2, 43, 44, 55 and 128 with all three settings; the bytes are written by hand. */
    private static final String WIRE = "0200"
            + "c000000000300200" + "0000000000000001"
            + "f0f3" + "12345f"
            + "f0f3" + "c1d4f1"
            + "f0f2" + "4131"
            + "f0f0f5" + "9f36020042"
            + "f0f0f0f2" + "00ff";

    private static FieldTable.Builder<Toy> builder() {
        return FieldTable.<Toy>builder(MARKER)
                .field(PAN, "PAN", BcdField.variable(2, 19)).censor(FieldSensitivity.none())
                .field(NAME, "Name", TextField.variable(2, 20)).censor(FieldSensitivity.none())
                .field(ASCII_TEXT, "ASCII", TextField.variable(2, 20).charset(StandardCharsets.US_ASCII))
                .censor(FieldSensitivity.none())
                .field(CHIP, "Chip", NestedField.variable(3, 255, EmvBerTlvSpec::childSpec, EmvBerTlvSpec::childSpec))
                .censor(FieldSensitivity.none())
                .field(RAW, "Raw", BinaryField.variable(4, 9999)).censor(FieldSensitivity.none());
    }

    private static FieldTable<Toy> host() {
        return builder().messageType(MessageTypeEncoding.BCD).lengthPrefixes(LengthEncoding.EBCDIC).charset(IBM273)
                .build();
    }

    private static Message<Toy> message(FieldTable<Toy> table) {
        return table.message("0200").withField(PAN, "12345").withField(NAME, "AM1").withField(ASCII_TEXT, "A1")
                .withField(CHIP, MessageBuilder.forSpec(EmvBerTlvSpec.marker())
                        .withField(EmvTags.TAG_9F36_APP_TRANSACTION_COUNTER, new byte[] {0, 0x42}).build())
                .withField(RAW, new byte[] {0, (byte) 0xFF}).build();
    }

    private static ParseResult<Toy> parse(FieldTable<Toy> table, String wire) {
        return table.parse(PacqBuf.wrap(HEX.parseHex(wire)));
    }

    private static FieldNode node(ParseResult<Toy> result, String id) {
        return result.rootNode().children().find(child -> child.id().exists(own -> own.asText().equals(id))).get();
    }

    private static String shown(ParseResult<Toy> result, PacqBuf source, String id) {
        return Trace.of(result, source).root().children().find(child -> child.fieldId().contains(id)).get()
                .displayValue();
    }

    // --- all settings ------------------------------------------------------------------------

    @Test
    void test_serialize_allSettings_writesTheExpectedBytes() {
        FieldTable<Toy> table = host();

        assertThat(HEX.formatHex(table.serialize(message(table)).get())).isEqualTo(WIRE);
    }

    @Test
    void test_parse_allSettings_readsTheValuesAndWritesTheSameBytes() {
        ParseResult<Toy> result = parse(host(), WIRE);

        assertThat(result.isSuccess()).as("%s", result.error()).isTrue();
        Message<Toy> read = result.message().get();
        assertThat(read.get(MTI).get()).isEqualTo("0200");
        assertThat(read.get(PAN).get()).isEqualTo("12345");
        assertThat(read.get(NAME).get()).isEqualTo("AM1");
        assertThat(read.get(ASCII_TEXT).get()).isEqualTo("A1");
        assertThat(read.get(CHIP).get().get(EmvTags.TAG_9F36_APP_TRANSACTION_COUNTER).get()).containsExactly(0, 0x42);
        assertThat(read.get(RAW).get()).containsExactly(0, 0xFF);
        assertThat(HEX.formatHex(host().serialize(read).get())).isEqualTo(WIRE);
    }

    @Test
    void test_trace_allSettings_showsLettersAndLengthPrefixes() {
        PacqBuf source = PacqBuf.wrap(HEX.parseHex(WIRE));

        ParseResult<Toy> result = host().parse(source);

        assertThat(shown(result, source, "MTI")).isEqualTo("0200");
        assertThat(node(result, "MTI").length()).isEqualTo(2);
        assertThat(shown(result, source, "43")).isEqualTo("AM1");
        assertThat(shown(result, source, "44")).isEqualTo("A1");
        Map<String, Integer> prefixDigits = Map.of("2", 2, "43", 2, "44", 2, "55", 3, "128", 4);
        prefixDigits.forEach((id, digits) -> assertThat(node(result, id).prefixes().asJava()).as(id)
                .containsExactly(new Prefix(PrefixKind.LENGTH, node(result, id).offset(), digits)));
        Iso8583Checks.assertCoversEachByteOnce(result, source, 0, "all settings");
    }

    @Test
    void test_withCharset_keepsTheMessageTypeAndTheLengths() {
        FieldTable<Toy> table = builder().messageType(MessageTypeEncoding.BCD).lengthPrefixes(LengthEncoding.EBCDIC)
                .build().withCharset(IBM273);

        assertThat(HEX.formatHex(table.serialize(message(table)).get())).isEqualTo(WIRE);
        assertThat(parse(table, WIRE).message().get().get(NAME).get()).isEqualTo("AM1");
    }

    @Test
    void test_settings_inAnyOrder_keepEachOther() {
        FieldTable<Toy> table = builder().charset(IBM273).lengthPrefixes(LengthEncoding.EBCDIC)
                .messageType(MessageTypeEncoding.BCD).build();

        assertThat(HEX.formatHex(table.serialize(message(table)).get())).isEqualTo(WIRE);
    }

    // --- defaults and one setting alone ------------------------------------------------------

    @Test
    void test_defaults_areAsciiMessageTypeAndLengths() {
        String ascii = "30323030" + "c000000000300200" + "0000000000000001" + "3033" + "12345f" + "3033" + "414d31"
                + "3032" + "4131" + "303035" + "9f36020042" + "30303032" + "00ff";
        FieldTable<Toy> unset = builder().build();
        FieldTable<Toy> set =
                builder().messageType(MessageTypeEncoding.ASCII).lengthPrefixes(LengthEncoding.ASCII).build();

        assertThat(HEX.formatHex(unset.serialize(message(unset)).get())).isEqualTo(ascii);
        assertThat(HEX.formatHex(set.serialize(message(set)).get())).isEqualTo(ascii);
        assertThat(parse(unset, ascii).message().get().get(NAME).get()).isEqualTo("AM1");
    }

    @Test
    void test_charsetAlone_changesNeitherTheMessageTypeNorTheLengths() {
        FieldTable<Toy> table = builder().charset(IBM273).build();

        assertThat(HEX.formatHex(table.serialize(table.message("0200").withField(NAME, "AM1").build()).get()))
                .isEqualTo("30323030" + "0000000000200000" + "3033" + "c1d4f1");
    }

    // --- message type in BCD -----------------------------------------------------------------

    @Test
    void test_messageTypeInBcd_malformed_failsAtItsOffset() {
        Map<String, Integer> offsets = Map.of("", 0, "02", 0, "a200" + "0000000000000000", 0,
                "020f" + "0000000000000000", 1);
        offsets.forEach((wire, offset) -> {
            ParseError error = parse(host(), wire).error().get();

            assertThat(error.byteOffset()).as(wire).isEqualTo(offset);
            assertThat(error.expected()).as(wire).contains("MTI");
        });
        assertThat(parse(host(), "0200" + "00").error().get().byteOffset()).as("bitmap cut").isEqualTo(2);
    }

    @Test
    void test_messageTypeInBcd_valueThatIsNotFourDigits_isRefused() {
        FieldTable<Toy> table = host();
        for (String mti : List.of("", "020", "02000", "02A0", "020D", " 200")) {
            Outcome<byte[]> outcome = table.serialize(table.message(mti).build());

            assertThat(outcome.isFailure()).as(mti).isTrue();
            assertThat(outcome.causeOption().get().message()).startsWith("serialize: MTI: bcd:");
        }
        assertThat(table.serialize(table.message("9999").build()).get())
                .isEqualTo(HEX.parseHex("9999" + "0000000000000000"));
    }

    // --- lengths in EBCDIC -------------------------------------------------------------------

    @Test
    void test_lengthInEbcdic_otherByte_failsAtItsOffsetForEveryForm() {
        // The bitmap of one field and the bytes of its length; 10 or 18 bytes are in front of the field.
        Map<String, String> bitmaps = Map.of("4000000000000000", "f0f1", "0000000000200000", "f0f1",
                "0000000000100000", "f0f1", "0000000000000200", "f0f0f1",
                "8000000000000000" + "0000000000000001", "f0f0f0f1");
        bitmaps.forEach((bitmap, length) -> {
            byte[] message = HEX.parseHex("0200" + bitmap + length + "00000000");
            int start = 2 + bitmap.length() / 2;
            for (int position = 0; position < length.length() / 2; position++) {
                // An ASCII digit and the neighbours of F0 and F9.
                for (int other : new int[] {0x31, 0xEF, 0xFA, 0x00}) {
                    byte[] changed = message.clone();
                    changed[start + position] = (byte) other;

                    ParseError error = host().parse(PacqBuf.wrap(changed)).error().get();

                    assertThat(error.byteOffset()).as("%s, byte %d", bitmap, position).isEqualTo(start + position);
                    assertThat(error.expected()).contains("EBCDIC digit '0'-'9' (length prefix) in field");
                }
            }
            ParseError cut = host().parse(PacqBuf.wrap(Arrays.copyOf(message, start + 1))).error().get();
            assertThat(cut.byteOffset()).as("%s cut", bitmap).isEqualTo(start);
            assertThat(cut.expected()).contains("EBCDIC length-prefix digits");
        });
    }

    @Test
    void test_lengthInEbcdic_overTheLimitOrCutValue_failsAtItsOffset() {
        String header = "0200" + "0000000000200000";

        assertThat(parse(host(), header + "f2f0" + "c1".repeat(20)).isSuccess()).isTrue();
        assertThat(parse(host(), header + "f2f1" + "c1".repeat(21)).error().get().byteOffset()).isEqualTo(10);
        assertThat(parse(host(), header + "f2f0" + "c1".repeat(19)).error().get().byteOffset()).isEqualTo(12);
    }

    @Test
    void test_lengthInEbcdic_everyDigit_isWrittenAndRead() {
        FieldTable<Toy> table = host();
        for (int length : new int[] {0, 9, 10, 255, 1234, 6789, 9999}) {
            byte[] wire = table.serialize(table.message("0200").withField(RAW, new byte[length]).build()).get();

            assertThat(new String(wire, 18, 4, IBM273)).isEqualTo("%04d".formatted(length));
            assertThat(table.parse(PacqBuf.wrap(wire)).message().get().get(RAW).get()).hasSize(length);
        }
    }

    @Test
    void test_lengthInEbcdic_unreadableContent_isKeptAndWrittenBackWithItsLength() {
        FieldTable<Toy> table = FieldTable.<Toy>builder(MARKER).lengthPrefixes(LengthEncoding.EBCDIC)
                .field(CHIP, "Chip", NestedField.variable(3, 255, EmvBerTlvSpec::childSpec, EmvBerTlvSpec::childSpec)
                        .keepUnreadable())
                .build();
        // The tag 9F is cut behind its first byte.
        String wire = "30323030" + "0000000000000200" + "f0f0f1" + "9f";

        Message<Toy> read = parse(table, wire).message().get();

        assertThat(read.get(CHIP).get().get(NestedField.UNREADABLE).get()).containsExactly(0x9F);
        assertThat(HEX.formatHex(table.serialize(read).get())).isEqualTo(wire);
    }

    // --- text in EBCDIC ----------------------------------------------------------------------

    @Test
    void test_digits_inEveryEbcdicCodePage_checksTheCharacterNotTheByte() {
        for (Charset page : EBCDIC) {
            FieldTable<Toy> table = FieldTable.<Toy>builder(MARKER).charset(page)
                    .field(NAME, "Number", TextField.fixed(3).digits()).build();
            String header = "30323030" + "0000000000200000";

            assertThat(parse(table, header + "f0f5f9").message().get().get(NAME).get()).as("%s", page)
                    .isEqualTo("059");
            assertThat(HEX.formatHex(table.serialize(table.message("0200").withField(NAME, "059").build()).get()))
                    .as("%s", page).isEqualTo(header + "f0f5f9");
            ParseError ascii = parse(table, header + "f03539").error().get();
            assertThat(ascii.byteOffset()).as("%s", page).isEqualTo(13);
            assertThat(ascii.expected()).isEqualTo("digit '0'-'9' in field 43 (Number)");
        }
    }

    @Test
    void test_stripAccents_inEbcdic_replacesWhatTheCodePageDoesNotHave() {
        FieldTable<Toy> table = FieldTable.<Toy>builder(MARKER).charset(IBM273)
                .field(NAME, "Name", TextField.variable(2, 20).stripAccents()).build();

        // IBM273 has A with a diaeresis (4A) and sharp s (A1), but no c with a caron; 6F is the question mark.
        assertThat(HEX.formatHex(table.serialize(table.message("0200").withField(NAME, "\u00C4\u00DF\u010D\u0416")
                .build()).get())).isEqualTo("30323030" + "0000000000200000" + "3034" + "4aa1836f");
    }

    @Test
    void test_trace_maskOfTheCardNumberInEbcdic_keepsSixAndFourDigitsInHex() {
        FieldTable<Toy> table = FieldTable.<Toy>builder(MARKER).charset(IBM273)
                .field(PAN, "PAN", TextField.fixed(16)).censor(FieldSensitivity.custom(SensitivityMasks.pan())).build();
        PacqBuf source = PacqBuf.wrap(HEX.parseHex("30323030" + "4000000000000000" + "f4f1f1f1f1f1" + "f7f7f7f7f7f7"
                + "f1f1f1f1"));

        assertThat(shown(table.parse(source), source, "2")).isEqualTo("F4F1F1F1F1F1" + "303030303030" + "F1F1F1F1");
    }

    // --- arguments ---------------------------------------------------------------------------

    @Test
    void test_settings_null_throwsNullPointerException() {
        assertThatThrownBy(() -> builder().messageType(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> builder().lengthPrefixes(null)).isInstanceOf(NullPointerException.class);
    }

    // --- random bytes ------------------------------------------------------------------------

    @Test
    void test_parse_randomChanges_coverEachByteOnceAndNeverThrow() {
        FieldTable<Toy> table = host();
        byte[] valid = HEX.parseHex(WIRE);
        int failures = 0;
        int inputs = 20_000;
        Random random = new Random(18);
        for (int i = 0; i < inputs; i++) {
            byte[] input = Arrays.copyOf(valid, random.nextInt(4) == 0 ? random.nextInt(valid.length + 3) : valid.length);
            for (int change = random.nextInt(4); change > 0 && input.length > 0; change--) {
                input[random.nextInt(input.length)] = (byte) random.nextInt(256);
            }
            PacqBuf source = PacqBuf.wrap(input);
            String description = "input " + HEX.formatHex(input);

            ParseResult<Toy> result = table.parse(source);

            Iso8583Checks.assertCoversEachByteOnce(result, source, 0, description);
            Iso8583Checks.assertBothModes(result, source, description);
            if (result.isFailure()) {
                failures++;
                assertThat(result.error().get().byteOffset()).as(description).isBetween(0, input.length);
            }
        }
        assertThat(failures).isBetween(inputs / 10, inputs - inputs / 10);
    }
}
