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
import dev.pacq.core.outcome.ParseError;
import dev.pacq.core.outcome.SerializationError;
import dev.pacq.core.sensitivity.FieldSensitivity;
import dev.pacq.core.trace.AsciiArtExporter;
import dev.pacq.core.trace.Trace;
import dev.pacq.tlv.emv.EmvBerTlvSpec;
import dev.pacq.tlv.emv.EmvTags;
import org.junit.jupiter.api.Test;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Messages written with a field table of an invented dialect: bytes, limits, digits and refused messages. */
class FieldTableWriteTest {

    private static final class Toy {
    }

    private static final Toy MARKER = new Toy();
    private static final HexFormat HEX = HexFormat.of();

    private static final FieldKey<Toy, String> PAN = FieldKey.of(2);
    private static final FieldKey<Toy, String> CODE = FieldKey.of(3);
    private static final FieldKey<Toy, String> NAME = FieldKey.of(43);
    private static final FieldKey<Toy, byte[]> RAW = FieldKey.of(64);
    private static final FieldKey<Toy, String> FIRST_SECONDARY = FieldKey.of(65);
    private static final FieldKey<Toy, byte[]> LAST = FieldKey.of(128);

    private static final FieldTable<Toy> TABLE = FieldTable.<Toy>builder(MARKER)
            .field(PAN, "PAN", TextField.variable(2, 19).digits())
            .field(CODE, "Code", TextField.fixed(3)).censor(FieldSensitivity.none())
            .field(NAME, "Name", TextField.variable(2, 5)).censor(FieldSensitivity.none())
            .field(RAW, "Raw", BinaryField.fixed(2)).censor(FieldSensitivity.none())
            .field(FIRST_SECONDARY, "First secondary", TextField.fixed(1))
            .field(LAST, "Last", BinaryField.fixed(1))
            .build();

    private static byte[] write(Message<Toy> message) {
        Outcome<byte[]> outcome = TABLE.serialize(message);
        assertThat(outcome.isSuccess()).as("%s", outcome.causeOption()).isTrue();
        return outcome.get();
    }

    private static String refused(FieldTable<Toy> table, Message<Toy> message) {
        Outcome<byte[]> outcome = table.serialize(message);
        assertThat(outcome.isFailure()).isTrue();
        assertThat(outcome.causeOption().get()).isInstanceOf(SerializationError.class);
        return outcome.causeOption().get().message();
    }

    private static String refused(Message<Toy> message) {
        return refused(TABLE, message);
    }

    private static ParseResult<Toy> parse(byte[] wire) {
        return TABLE.parse(PacqBuf.wrap(wire));
    }

    /** A received message: the primary bitmap in hexadecimal and the fields, one character per byte. */
    private static byte[] received(String bitmap, String fields) {
        return HEX.parseHex("30323030" + bitmap + HEX.formatHex(fields.getBytes(StandardCharsets.ISO_8859_1)));
    }

    // --- bytes -------------------------------------------------------------------------------

    @Test
    void test_serialize_primaryFieldsInAnyOrder_writesTheExpectedBytes() {
        Message<Toy> message = TABLE.message("0200")
                .withField(NAME, "AB")
                .withField(CODE, "0A1")
                .withField(PAN, "4111111111111111")
                .build();

        assertThat(write(message)).isEqualTo(HEX.parseHex("30323030" + "6000000000200000"
                + "3136" + "34313131313131313131313131313131" + "304131" + "3032" + "4142"));
    }

    @Test
    void test_serialize_fieldsOnBothSidesOf64_writesTheSecondaryBitmap() {
        Message<Toy> message = TABLE.message("0800")
                .withField(LAST, new byte[] {(byte) 0xFF})
                .withField(FIRST_SECONDARY, "Z")
                .withField(RAW, new byte[] {0, (byte) 0x80})
                .withField(CODE, "0A1")
                .build();

        assertThat(write(message)).isEqualTo(HEX.parseHex("30383030" + "A000000000000001" + "8000000000000001"
                + "304131" + "0080" + "5A" + "FF"));
    }

    @Test
    void test_serialize_onlyAFieldAbove64_setsBit1Only() {
        assertThat(write(TABLE.message("0800").withField(LAST, new byte[] {7}).build()))
                .isEqualTo(HEX.parseHex("30383030" + "8000000000000000" + "0000000000000001" + "07"));
    }

    @Test
    void test_serialize_noField_writesAnEmptyBitmap() {
        assertThat(write(TABLE.message("0800").build())).isEqualTo(HEX.parseHex("30383030" + "0000000000000000"));
    }

    @Test
    void test_serialize_bitmapSetByTheCaller_isComputedAgain() {
        byte[] expected = write(TABLE.message("0800").withField(CODE, "0A1").build());
        Message<Toy> wrongBytes = TABLE.message("0800").withField(CODE, "0A1")
                .withField(FieldKey.<Toy, byte[]>of("BITMAP"), new byte[] {1, 2, 3}).build();
        Message<Toy> wrongType = TABLE.message("0800").withField(CODE, "0A1")
                .withField(FieldKey.<Toy, String>of("BITMAP"), "no bitmap").build();

        assertThat(write(wrongBytes)).isEqualTo(expected);
        assertThat(write(wrongType)).isEqualTo(expected);
    }

    @Test
    void test_serialize_fieldAddedToAParsedMessage_growsTheBitmap() {
        Message<Toy> parsed = parse(write(TABLE.message("0800").withField(CODE, "0A1").build())).message().get();

        assertThat(write(parsed.with(LAST, new byte[] {7}))).isEqualTo(HEX.parseHex(
                "30383030" + "A000000000000000" + "0000000000000001" + "304131" + "07"));
    }

    // --- round trip --------------------------------------------------------------------------

    /** One random field: its form, a value of it and what the value looks like when it is read again. */
    private record Sample(FieldForm<?> form, Object value) {
    }

    private static String randomText(Random random, int length, boolean digits) {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < length; i++) {
            text.append((char) (digits ? '0' + random.nextInt(10) : random.nextInt(256)));
        }
        return text.toString();
    }

    private static Message<EmvBerTlvSpec> randomEmv(Random random) {
        byte[] amount = new byte[6];
        byte[] counter = new byte[random.nextInt(5)];
        random.nextBytes(amount);
        random.nextBytes(counter);
        return MessageBuilder.forSpec(EmvBerTlvSpec.marker())
                .withField(EmvTags.TAG_9F36_APP_TRANSACTION_COUNTER, counter)
                .withField(EmvTags.TAG_9F02_AMOUNT_AUTHORISED, amount)
                .build();
    }

    private static Sample randomSample(Random random) {
        int prefixDigits = 1 + random.nextInt(4);
        int max = 1 + random.nextInt((int) Math.pow(10, prefixDigits) - 1);
        int length = random.nextInt(Math.min(max, 60) + 1);
        return switch (random.nextInt(7)) {
            case 0 -> new Sample(TextField.fixed(length), randomText(random, length, false));
            case 1 -> new Sample(TextField.variable(prefixDigits, max), randomText(random, length, false));
            case 2 -> new Sample(TextField.fixed(length).digits(), randomText(random, length, true));
            case 3 -> new Sample(TextField.variable(prefixDigits, max).digits(), randomText(random, length, true));
            case 4 -> {
                byte[] bytes = new byte[length];
                random.nextBytes(bytes);
                yield new Sample(BinaryField.fixed(length), bytes);
            }
            case 5 -> {
                byte[] bytes = new byte[length];
                random.nextBytes(bytes);
                yield new Sample(BinaryField.variable(prefixDigits, max), bytes);
            }
            default -> new Sample(NestedField.<EmvBerTlvSpec>variable(3, 255, EmvBerTlvSpec::childSpec,
                    EmvBerTlvSpec::childSpec), randomEmv(random));
        };
    }

    /** A value that can be compared: the bytes of a byte array and of a nested message as hexadecimal. */
    @SuppressWarnings("unchecked")
    private static Object comparable(Object value) {
        if (value instanceof byte[] bytes) {
            return HEX.formatHex(bytes);
        }
        return value instanceof Message<?> nested
                ? HEX.formatHex(EmvBerTlvSpec.serialize((Message<EmvBerTlvSpec>) nested).get())
                : value;
    }

    @Test
    void test_roundTrip_randomTablesAndValues_keepEveryValueAndByte() {
        TreeSet<Integer> written = new TreeSet<>();
        for (int seed = 0; seed < 300; seed++) {
            Random random = new Random(seed);
            SortedMap<Integer, Sample> samples = new TreeMap<>();
            for (int number = 2; number <= 128; number++) {
                samples.put(number, randomSample(random));
            }
            FieldTable.Builder<Toy> builder =
                    FieldTable.<Toy>builder(MARKER).charset(StandardCharsets.ISO_8859_1);
            samples.forEach((number, sample) -> builder.field(number, "Field", sample.form()));
            FieldTable<Toy> table = builder.build();
            int last = seed % 3 == 0 ? 64 : 128;
            samples.keySet().removeIf(number -> number > last || random.nextInt(4) > 0);
            MessageBuilder<Toy> message = table.message("0200");
            samples.forEach((number, sample) ->
                    message.withField(FieldKey.<Toy, Object>of(number), sample.value()));

            byte[] wire = table.serialize(message.build()).get();
            PacqBuf source = PacqBuf.wrap(wire);
            ParseResult<Toy> result = table.parse(source);

            assertThat(result.isSuccess()).as("seed %d: %s", seed, result.error()).isTrue();
            Iso8583Checks.assertCoversEachByteOnce(result, source, 0, "seed " + seed);
            Message<Toy> read = result.message().get();
            assertThat(read.fieldIds()).as("seed %d", seed).hasSize(2 + samples.size());
            String description = "seed " + seed + ", field ";
            samples.forEach((number, sample) ->
                    assertThat(comparable(read.get(FieldKey.<Toy, Object>of(number)).get()))
                            .as(description + number).isEqualTo(comparable(sample.value())));
            assertThat(read.get(FieldKey.<Toy, byte[]>of("BITMAP")).get()).as("seed %d", seed)
                    .hasSize(samples.lastKey() > 64 ? 16 : 8);
            assertThat(table.serialize(read).get()).as("seed %d", seed).isEqualTo(wire);
            written.addAll(samples.keySet());
        }
        assertThat(written).hasSize(127).contains(2, 64, 65, 128);
    }

    // --- length ------------------------------------------------------------------------------

    @Test
    void test_serialize_lengthAtTheLimit_isWrittenAndReadAgain() {
        for (String name : List.of("", "A", "ABCDE")) {
            byte[] wire = write(TABLE.message("0200").withField(NAME, name).build());

            assertThat(wire).isEqualTo(received("0000000000200000", "0" + name.length() + name));
            assertThat(parse(wire).message().get().get(NAME).get()).isEqualTo(name);
        }
    }

    @Test
    void test_serialize_wrongLength_isRefusedAndNamesTheField() {
        assertThat(refused(TABLE.message("0200").withField(NAME, "ABCDEF").build()))
                .contains("field 43 (Name)").contains("6").contains("5").doesNotContain("ABCDEF");
        for (String code : List.of("", "77", "7777")) {
            assertThat(refused(TABLE.message("0200").withField(CODE, code).build()))
                    .contains("field 3 (Code)").contains("got " + code.length()).doesNotContain("77");
        }
        for (int length : new int[] {0, 1, 3}) {
            assertThat(refused(TABLE.message("0200").withField(RAW, new byte[length]).build()))
                    .contains("field 64 (Raw)").contains("got " + length);
        }
    }

    @Test
    void test_parse_tooLongOrCutValue_namesTheField() {
        ParseError tooLong = parse(received("0000000000200000", "06ABCDEF")).error().get();
        ParseError cut = parse(received("2000000000000000", "77")).error().get();

        assertThat(tooLong.byteOffset()).isEqualTo(12);
        assertThat(tooLong.message()).contains("field 43 (Name)").doesNotContain("ABC");
        assertThat(cut.byteOffset()).isEqualTo(12);
        assertThat(cut.message()).contains("field 3 (Code)").doesNotContain("77");
    }

    // --- raw bytes of a variable length ------------------------------------------------------

    /** Field 64 as raw bytes behind a length of 2 digits, at most 3 bytes, and field 65 behind it. */
    private static FieldTable<Toy> variableRaw(FieldSensitivity sensitivity) {
        return FieldTable.<Toy>builder(MARKER)
                .field(RAW, "Raw", BinaryField.variable(2, 3)).censor(sensitivity)
                .field(FIRST_SECONDARY, "First secondary", TextField.fixed(1))
                .build();
    }

    @Test
    void test_variableBytes_upToTheLimit_areWrittenAndReadAgain() {
        FieldTable<Toy> table = variableRaw(FieldSensitivity.none());
        for (String value : List.of("", "FF", "0080FF")) {
            byte[] raw = HEX.parseHex(value);

            byte[] wire = table.serialize(table.message("0200").withField(RAW, raw)
                    .withField(FIRST_SECONDARY, "Z").build()).get();

            assertThat(wire).isEqualTo(HEX.parseHex("30323030" + "8000000000000001" + "8000000000000000"
                    + "303" + raw.length + value + "5A"));
            Message<Toy> read = table.parse(PacqBuf.wrap(wire)).message().get();
            assertThat(read.get(RAW).get()).isEqualTo(raw);
            assertThat(read.get(FIRST_SECONDARY).get()).isEqualTo("Z");
        }
    }

    @Test
    void test_variableBytes_tooLongWritten_isRefusedAndNamesTheField() {
        FieldTable<Toy> table = variableRaw(FieldSensitivity.none());

        assertThat(refused(table, table.message("0200").withField(RAW, new byte[4]).build()))
                .contains("field 64 (Raw)").contains("byte-length 4 exceeds max 3");
    }

    @Test
    void test_variableBytes_wrongReceived_failAtTheirOffsetAndNameTheField() {
        FieldTable<Toy> table = variableRaw(FieldSensitivity.none());
        // Too long, cut, a letter in the length, half a length.
        SortedMap<String, Integer> offsets = new TreeMap<>(
                Map.of("04ABCD", 12, "03AB", 14, "0XAB", 13, "0", 12));
        offsets.forEach((field, offset) -> {
            ParseError error = table.parse(PacqBuf.wrap(received("0000000000000001", field))).error().get();

            assertThat(error.byteOffset()).as(field).isEqualTo(offset);
            assertThat(error.message()).as(field).contains("field 64 (Raw)").doesNotContain("AB")
                    .doesNotContain("4142").doesNotContain("0x41");
        });
    }

    @Test
    void test_variableBytes_undeclaredOrHidden_areNotPrinted() {
        FieldTable<Toy> undeclared = FieldTable.<Toy>builder(MARKER)
                .field(RAW, "Raw", BinaryField.variable(2, 3)).build();
        for (FieldTable<Toy> table : List.of(undeclared, variableRaw(FieldSensitivity.hidden()))) {
            PacqBuf source = PacqBuf.wrap(received("0000000000000001", "03ABC"));

            String tree = new AsciiArtExporter().render(Trace.of(table.parse(source), source));

            assertThat(tree).contains("#64 \"Raw\" @12+5").doesNotContain("414243").doesNotContain("ABC");
        }
    }

    @Test
    void test_variableBytes_argumentOutOfRange_throws() {
        assertThat(BinaryField.variable(9, 999_999_999)).isNotNull();
        for (int[] wrong : new int[][] {{0, 5}, {-1, 5}, {10, 5}, {2, 100}, {2, -1}}) {
            assertThatThrownBy(() -> BinaryField.variable(wrong[0], wrong[1]))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    // --- digits ------------------------------------------------------------------------------

    @Test
    void test_digits_otherCharacterWritten_isRefusedWithItsPositionOnly() {
        // Arabic-Indic digit one, fullwidth digit one, a letter, a space and the neighbours of 0 and 9.
        for (String other : List.of("\u0661", "\uFF11", "X", " ", "/", ":")) {
            String error = refused(TABLE.message("0200").withField(PAN, "41111" + other + "1111111111").build());

            // A character outside US-ASCII is refused by the code page before the digits are checked.
            assertThat(error).isEqualTo(other.charAt(0) > 0x7F
                    ? "serialize: field 2 (PAN): text(16): the character at index 5 is not in US-ASCII"
                    : "serialize: field 2 (PAN): the character at index 5 is not an ASCII digit");
        }
    }

    @Test
    void test_digits_otherCharacterRead_isRefusedAtItsOffset() {
        for (char other : new char[] {'X', ' ', '/', ':', '\u00B2', '\u00FF', '\u0000'}) {
            ParseResult<Toy> result = parse(received("4000000000000000", "0641111" + other));

            ParseError error = result.error().get();
            assertThat(error.byteOffset()).isEqualTo(12 + 2 + 5);
            assertThat(error.expected()).isEqualTo("ASCII digit '0'-'9' in field 2 (PAN)");
            assertThat(error.observed()).isEqualTo("another character");
            assertThat(error.message()).contains("field 2 (PAN)").doesNotContain("4111")
                    .doesNotContain("0x").endsWith("observed another character");
        }
    }

    @Test
    void test_digits_withCharsetInEitherOrder_checksAndKeepsTheForm() {
        Charset page = Charset.forName("windows-1250");
        List<TextField> forms = List.of(TextField.variable(2, 4).digits(), TextField.fixed(4).digits(),
                TextField.variable(2, 4).charset(page).digits(), TextField.variable(2, 4).digits().charset(page),
                TextField.fixed(4).charset(page).digits(), TextField.fixed(4).digits().charset(page));
        for (TextField form : forms) {
            FieldTable<Toy> table = FieldTable.<Toy>builder(MARKER).field(CODE, "Code", form).build();

            byte[] wire = table.serialize(table.message("0200").withField(CODE, "0912").build()).get();
            assertThat(table.parse(PacqBuf.wrap(wire)).message().get().get(CODE).get()).isEqualTo("0912");
            wire[wire.length - 1] = 'A';
            assertThat(table.parse(PacqBuf.wrap(wire)).error().get().byteOffset()).isEqualTo(wire.length - 1);
            assertThat(refused(table, table.message("0200").withField(CODE, "091A").build())).contains("index 3");
            assertThat(refused(table, table.message("0200").withField(CODE, "09123").build())).contains("5");
        }
    }

    @Test
    void test_text_withoutDigits_acceptsAnyAsciiCharacter() {
        byte[] wire = write(TABLE.message("0200").withField(CODE, "a :").build());

        assertThat(parse(wire).message().get().get(CODE).get()).isEqualTo("a :");
    }

    @Test
    void test_digits_emptyVariableValue_isAccepted() {
        byte[] wire = write(TABLE.message("0200").withField(PAN, "").build());

        assertThat(wire).isEqualTo(received("4000000000000000", "00"));
        assertThat(parse(wire).message().get().get(PAN).get()).isEmpty();
    }

    // --- code page ---------------------------------------------------------------------------

    @Test
    void test_serialize_letterOutsideTheCodePage_isRefusedWithoutTheLetter() {
        Message<Toy> message = TABLE.message("0200").withField(NAME, "A\u017D").build();

        assertThat(refused(message)).contains("field 43 (Name)").contains("index 1").doesNotContain("\u017D");
        assertThat(TABLE.withCharset(Charset.forName("windows-1250")).serialize(message).get())
                .isEqualTo(received("0000000000200000", "02A\u008E"));
        assertThat(refused(TABLE.withCharset(StandardCharsets.ISO_8859_1), message)).contains("ISO-8859-1");
    }

    // --- refused messages --------------------------------------------------------------------

    @Test
    void test_serialize_undeclaredKey_isRefusedAndNamed() {
        MessageBuilder<Toy> number = TABLE.message("0200").withField(FieldKey.<Toy, String>of(4), "secret");
        MessageBuilder<Toy> outOfRange = TABLE.message("0200").withField(FieldKey.<Toy, String>of(129), "secret");
        MessageBuilder<Toy> text = TABLE.message("0200").withField(FieldKey.<Toy, String>of("3"), "secret");
        MessageBuilder<Toy> lowerCase = TABLE.message("0200").withField(FieldKey.<Toy, String>of("mti"), "secret");

        assertThat(refused(number.build())).contains("field 4:").contains("not declared").doesNotContain("secret");
        assertThat(refused(outOfRange.build())).contains("field 129:").contains("not declared");
        assertThat(refused(text.build())).contains("field \"3\":").contains("not declared").doesNotContain("secret");
        assertThat(refused(lowerCase.build())).contains("field \"mti\":").contains("not declared");
    }

    @Test
    void test_serialize_laterOccurrence_isRefusedNotDropped() {
        Message<Toy> message = TABLE.message("0200").withField(CODE, "0A1").withField(CODE.occurrence(2), "0A2").build();

        assertThat(refused(message)).contains("field 3 (occurrence 2)").doesNotContain("0A2");
    }

    @Test
    void test_serialize_missingOrWrongMti_isRefused() {
        assertThat(refused(MessageBuilder.forSpec(MARKER).withField(CODE, "0A1").build())).contains("MTI");
        for (String mti : List.of("", "020", "02000")) {
            assertThat(refused(TABLE.message(mti).build())).contains("MTI").contains("got " + mti.length());
        }
        assertThat(refused(TABLE.message("020\u00E1").build())).contains("MTI").contains("index 3");
        assertThat(refused(MessageBuilder.forSpec(MARKER)
                .withField(FieldKey.<Toy, byte[]>of("MTI"), new byte[4]).build())).contains("MTI").contains("String");
    }

    @Test
    void test_serialize_valueOfAnotherType_isRefusedNotThrown() {
        assertThat(refused(TABLE.message("0200").withField(FieldKey.<Toy, byte[]>of(3), new byte[3]).build()))
                .contains("field 3 (Code)").contains("String").contains("byte[]");
        assertThat(refused(TABLE.message("0200").withField(FieldKey.<Toy, String>of(64), "secret").build()))
                .contains("field 64 (Raw)").contains("byte[]").doesNotContain("secret");
    }

    // --- declaration -------------------------------------------------------------------------

    @Test
    void test_field_wrongKey_throws() {
        TextField form = TextField.fixed(1);
        for (int number : new int[] {0, 1, 129}) {
            assertThatThrownBy(() -> FieldTable.<Toy>builder(MARKER).field(FieldKey.<Toy, String>of(number), "x", form))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("[2, 128]");
        }
        assertThatThrownBy(() -> FieldTable.<Toy>builder(MARKER).field(CODE, "x", form).field(CODE, "y", form))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("field 3");
        assertThatThrownBy(() -> FieldTable.<Toy>builder(MARKER).field(3, "x", form).field(CODE, "y", form))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("field 3");
        assertThatThrownBy(() -> FieldTable.<Toy>builder(MARKER).field(FieldKey.<Toy, String>of("3"), "x", form))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> FieldTable.<Toy>builder(MARKER).field(CODE.occurrence(2), "x", form))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(FieldTable.<Toy>builder(MARKER).field(PAN, "x", form).field(LAST, "y", BinaryField.fixed(1))
                .build().fieldNumbers()).containsExactly(2, 128);
    }

    private interface SharedFields {
    }

    private static final class SharingDialect implements SharedFields {
    }

    @Test
    void test_field_keySharedByDialects_declaresAndWritesTheField() {
        FieldKey<SharedFields, String> code = FieldKey.of(3);
        FieldTable<SharingDialect> table = FieldTable.<SharingDialect>builder(new SharingDialect())
                .field(code, "Code", TextField.fixed(1)).build();

        byte[] wire = table.serialize(table.message("0200").withField(code, "7").build()).get();

        assertThat(wire).isEqualTo(HEX.parseHex("30323030" + "2000000000000000" + "37"));
        assertThat(table.parse(PacqBuf.wrap(wire)).message().get().get(code).get()).isEqualTo("7");
    }

    @Test
    void test_nullArgument_throwsNullPointerException() {
        FieldKey<Toy, String> none = null;

        assertThatThrownBy(() -> TABLE.serialize(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> TABLE.message(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> FieldTable.<Toy>builder(MARKER).field(none, "x", TextField.fixed(1)))
                .isInstanceOf(NullPointerException.class);
    }

    // --- the built-in dialect ----------------------------------------------------------------

    @Test
    void test_iso8583Spec_isTheSameTable() {
        byte[] wire = HEX.parseHex("30323030" + "0000000000800000" + "5445524D3030E131");
        ParseResult<Iso8583Spec> result = Iso8583Spec.parse(PacqBuf.wrap(wire));

        Message<Iso8583Spec> message = result.message().get();
        assertThat(message.get(Iso8583Fields.F041_TERMINAL_ID).get()).isEqualTo("TERM00\u00E11");
        assertThat(result.rootNode().children().last().name()).contains("Card acceptor terminal ID");
        assertThat(message.get(Iso8583Fields.BITMAP).get()).isEqualTo(HEX.parseHex("0000000000800000"));
        assertThat(Iso8583Spec.serialize(message).causeOption().get().message()).contains("field 41");
        assertThat(Iso8583Spec.serialize(message.with(Iso8583Fields.F041_TERMINAL_ID, "TERM0002")
                .with(FieldKey.<Iso8583Spec, String>of(5), "1")).causeOption().get().message()).contains("field 5:");
    }

    @Test
    void test_iso8583Spec_numericFields_takeDigitsOnly() {
        List<FieldKey<Iso8583Spec, String>> keys = List.of(Iso8583Fields.F002_PAN, Iso8583Fields.F003_PROC_CODE,
                Iso8583Fields.F004_AMOUNT, Iso8583Fields.F011_STAN, Iso8583Fields.F012_DATETIME,
                Iso8583Fields.F070_NETWORK_MGMT_INFO_CODE);
        int[] lengths = {19, 6, 12, 6, 12, 3};
        for (int i = 0; i < lengths.length; i++) {
            Message<Iso8583Spec> empty = MessageBuilder.forSpec(Iso8583Spec.marker())
                    .withField(Iso8583Fields.MTI, "0200").build();
            byte[] wire = Iso8583Spec.serialize(empty.with(keys.get(i), "7".repeat(lengths[i]))).get();
            wire[wire.length - 1] = 'A';

            assertThat(Iso8583Spec.parse(PacqBuf.wrap(wire)).error().get().byteOffset()).isEqualTo(wire.length - 1);
            assertThat(Iso8583Spec.serialize(empty.with(keys.get(i), "7".repeat(lengths[i] - 1) + "A"))
                    .causeOption().get().message()).contains("not an ASCII digit").doesNotContain("77");
        }
    }

    // --- a field set twice -------------------------------------------------------------------

    @Test
    void test_message_fieldSetAgainWithAnotherKey_writesTheLastValue() {
        Message<Toy> message = TABLE.message("0200")
                .withField(CODE, "0A1")
                .withField(FieldKey.<Toy, String>of(3), "0B2")
                .withField(FieldKey.<Toy, String>of("MTI"), "0210")
                .build();

        assertThat(write(message)).isEqualTo(HEX.parseHex("30323130" + "2000000000000000" + "304232"));
    }

    // --- removal -----------------------------------------------------------------------------

    @Test
    void test_without_onlyFieldAbove64_dropsTheSecondaryBitmap() {
        Message<Toy> parsed = parse(write(TABLE.message("0800").withField(CODE, "0A1")
                .withField(LAST, new byte[] {7}).build())).message().get();

        assertThat(write(parsed)).isEqualTo(HEX.parseHex("30383030" + "A000000000000000" + "0000000000000001"
                + "304131" + "07"));
        assertThat(write(parsed.without(LAST))).isEqualTo(HEX.parseHex("30383030" + "2000000000000000" + "304131"));
        assertThat(write(parsed.without(CODE))).isEqualTo(HEX.parseHex("30383030" + "8000000000000000"
                + "0000000000000001" + "07"));
    }

    @Test
    void test_without_laterOccurrence_makesTheMessageWritableAgain() {
        Message<Toy> message = TABLE.message("0200").withField(CODE, "0A1").withField(CODE.occurrence(2), "0A2").build();

        assertThat(refused(message)).contains("occurrence 2");
        assertThat(write(message.without(CODE))).isEqualTo(write(TABLE.message("0200").withField(CODE, "0A2").build()));
        assertThat(write(message.withoutAll(CODE))).isEqualTo(write(TABLE.message("0200").build()));
    }

    @Test
    void test_without_messageType_isRefused() {
        Message<Toy> message = TABLE.message("0200").withField(CODE, "0A1").build();

        assertThat(refused(message.without(FieldKey.<Toy, String>of("MTI")))).contains("MTI").contains("none");
    }
}
