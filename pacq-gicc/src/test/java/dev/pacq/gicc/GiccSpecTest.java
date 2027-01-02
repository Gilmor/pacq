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
import dev.pacq.core.Message;
import dev.pacq.core.MessageBuilder;
import dev.pacq.core.PacqBuf;
import dev.pacq.core.ParseResult;
import dev.pacq.core.sensitivity.FieldSensitivity;
import dev.pacq.iso8583.BinaryField;
import dev.pacq.iso8583.NestedField;
import dev.pacq.iso8583.TextField;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Limits of the fields, content that cannot be read, code pages and {@link GiccSpec#extend()}. */
class GiccSpecTest {

    private static final GiccSpec GICC = GiccSpec.standard();
    private static final Charset IBM273 = Charset.forName("IBM273");

    private static ParseResult<GiccSpec> parse(String wire) {
        return GICC.parse(PacqBuf.wrap(Samples.hex(wire)));
    }

    // --- limits -------------------------------------------------------------------------------------------

    /** The prefix counts bytes, so 19 digits are 10 and not 9. */
    @ParameterizedTest
    @CsvSource({
        "9081726354453627189, F1F09081726354453627189F",
        "908172635445362718,  F0F9908172635445362718",
        "4111111111111111,    F0F84111111111111111",
        "1234567890123,       F0F71234567890123F"})
    void test_pan_ofEachLength_isReadAndWritten(String pan, String field) {
        String wire = Samples.message(field, 2);

        assertThat(Samples.parsed(GICC, wire).get(GiccSpec.PAN).get()).isEqualTo(pan);
        assertThat(Samples.written(GICC.serialize(GICC.message("0800").withField(GiccSpec.PAN, pan).build())))
                .isEqualToIgnoringCase(wire);
    }

    @Test
    void test_parse_lengthInAscii_isAnErrorAtTheDigit() {
        assertThat(Samples.errorOf(parse(Samples.message("3038" + "4111111111111111", 2))).deepest().byteOffset())
                .isEqualTo(10);
    }

    @Test
    void test_parse_fieldThatGiccDoesNotHave_isAnError() {
        ParseResult<GiccSpec> result = parse(Samples.message("000042" + "F0F0F1C1", 11, 62));

        assertThat(result.isFailure()).isTrue();
        assertThat(result.rootNode().children().last().isLeaf()).isTrue();
        assertThat(Samples.drawn(result, Samples.hex(Samples.message("000042" + "F0F0F1C1", 11, 62))))
                .contains("#11 \"STAN\"");
    }

    @Test
    void test_parse_bytesAfterTheLastField_areAnUnknownNode() {
        String wire = Samples.message("000042" + "ABCD", 11);

        ParseResult<GiccSpec> result = parse(wire);

        assertThat(result.isSuccess()).isTrue();
        assertThat(Samples.drawn(result, Samples.hex(wire))).endsWith("`-- UNKNOWN @13+2 **");
    }

    @Test
    void test_serialize_wrongValues_areErrorsWithoutTheValue() {
        assertThat(error(GiccSpec.STAN, "98765")).contains("field 11 (STAN)").doesNotContain("98765");
        assertThat(error(GiccSpec.STAN, "98765X")).contains("field 11 (STAN)").doesNotContain("98765");
        assertThat(error(GiccSpec.TERMINAL_ID, "TERM7")).contains("field 41 (Terminal ID)").doesNotContain("TERM7");
        assertThat(error(GiccSpec.PAN, Samples.PAN + "0")).contains("field 2 (PAN)").doesNotContain("9081");
        assertThat(error(GiccSpec.PIN_BLOCK, new byte[7])).contains("field 52 (PIN block)");
    }

    private static <T> String error(FieldKey<GiccSpec, T> key, T value) {
        return Samples.errorOf(GICC.serialize(GICC.message("0800").withField(key, value).build()));
    }

    @Test
    void test_serialize_partsOfFields57And97_areNeededAndChecked() {
        MessageBuilder<SecuritySequence> mixed = MessageBuilder.forSpec(SecuritySequence.marker())
                .withField(SecuritySequence.SEQUENCE_NUMBER, "00000001")
                .withField(SecuritySequence.GENERATION_NUMBER, new byte[1])
                .withField(SecuritySequence.IDENTIFICATION, new byte[16]);
        MessageBuilder<SecuritySequence> shortNumber = MessageBuilder.forSpec(SecuritySequence.marker())
                .withField(SecuritySequence.SEQUENCE_NUMBER, "7654321")
                .withField(SecuritySequence.GENERATION_NUMBER, new byte[1]);
        MessageBuilder<NetAmount> noSign = MessageBuilder.forSpec(NetAmount.marker())
                .withField(NetAmount.AMOUNT, "0000000000000001");
        MessageBuilder<NetAmount> shortAmount = MessageBuilder.forSpec(NetAmount.marker())
                .withField(NetAmount.SIGN, "D").withField(NetAmount.AMOUNT, "765432");

        assertThat(error(GiccSpec.SECURITY_SEQUENCE, mixed.build())).contains("57");
        assertThat(error(GiccSpec.SECURITY_SEQUENCE, shortNumber.build()))
                .contains("part 1 (Sequence number)").doesNotContain("7654321");
        assertThat(error(GiccSpec.NET_AMOUNT, noSign.build())).contains("97");
        assertThat(error(GiccSpec.NET_AMOUNT, shortAmount.build()))
                .contains("part 2 (Amount): expected 16 digits, got 6").doesNotContain("765432");
    }

    // --- content that cannot be read ----------------------------------------------------------------------

    /** Each is followed by BMP 63, which still has to be read. */
    @ParameterizedTest
    @CsvSource({
        "55, F0F0F7, F0F0F3F0F1C1C1",
        "55, F0F0F4, 9F260811",
        "57, F0F1F0, F0F0F0F0F0F0F0F1F0F0",
        "57, F0F0F0, ''",
        "60, F0F0F6, F0F0F9F3F0C1",
        "60, F0F0F6, 303033F3F0C1"})
    void test_parse_unreadableContent_isKeptAndTheNextFieldIsRead(int number, String length, String content) {
        String wire = Samples.message(length + content + "040300", number, 63);

        Message<GiccSpec> message = Samples.parsed(GICC, wire);

        assertThat(message.get(GiccSpec.MESSAGE_FORMAT_VERSION).get()).isEqualTo("040300");
        Message<?> kept = (Message<?>) message.get(FieldKey.<GiccSpec, Object>of(number)).get();
        assertThat(Samples.text(kept)).isEqualToIgnoringCase("{UNREADABLE=" + content + "}");
        assertThat(kept.get(NestedField.UNREADABLE).get()).isEqualTo(Samples.hex(content));
        assertThat(Samples.written(GICC.serialize(message))).isEqualToIgnoringCase(wire);
        String printed = Samples.everythingPrinted(parse(wire), Samples.hex(wire));
        if (!content.isEmpty()) {
            assertThat(printed).doesNotContain(content);
        }
    }

    // --- code pages ---------------------------------------------------------------------------------------

    /**
     * {@code 5A} is {@code !} in IBM1047 and U with diaeresis in IBM273. It is in BMP 41, 43, 57, 60.40, 60.52.01,
     * 97 and 55.99; BMP 44 has it as ASCII {@code Z}.
     */
    @Test
    void test_withCharset_holdsAtEachDepthButNotForField44() {
        String wire = Samples.message("5AF0F0F0F0F0F0F0"                            // 41
                + "F0F15A"                                                          // 43
                + "F0F15A"                                                          // 44
                + "F0F0F6" + "F0F0F3F9F95A"                                         // 55
                + "F0F0F9" + "5AF0F0F0F0F0F0F0" + "F0"                              // 57
                + "F0F1F7" + "F0F0F3F4F05A" + "F0F0F8F5F2" + "F0F0F3F0F15A"         // 60
                + "5A" + "0000000000000001", 41, 43, 44, 55, 57, 60, 97);
        GiccSpec german = GICC.withCharset(IBM273);

        Message<GiccSpec> standard = Samples.parsed(GICC, wire);
        Message<GiccSpec> other = Samples.parsed(german, wire);

        assertThat(Samples.text(standard)).endsWith(values("!"));
        assertThat(Samples.text(other)).endsWith(values("\u00DC"));
        assertThat(Samples.written(german.serialize(other))).isEqualToIgnoringCase(wire);
        assertThat(Samples.text(Samples.parsed(GICC, wire))).isEqualTo(Samples.text(standard));
        assertThat(Samples.text(Samples.parsed(GiccSpec.extend().charset(IBM273).build(), wire)))
                .isEqualTo(Samples.text(other));
        assertThat(Samples.text(Samples.parsed(german.withCharset(Charset.forName("IBM1047")), wire)))
                .isEqualTo(Samples.text(standard));
    }

    /** {@code AD} is {@code [} in IBM1047; in IBM037 that is {@code BA}. */
    @Test
    void test_standard_codePage_isIbm1047() {
        String wire = Samples.message("ADF1F2F3F4F5F6F7", 41);

        Message<GiccSpec> message = Samples.parsed(GiccSpec.standard(), wire);

        assertThat(message.get(GiccSpec.TERMINAL_ID).get()).isEqualTo("[1234567");
        assertThat(Samples.written(GICC.serialize(
                GICC.message("0800").withField(GiccSpec.TERMINAL_ID, "[1234567").build())))
                .isEqualToIgnoringCase(wire);
    }

    private static String values(String c) {
        return "41=" + c + "0000000, 43=" + c + ", 44=Z, 55={99=" + c + "}, 57={1=" + c + "0000000, 2=f0}, 60={40="
                + c + ", 52={1=" + c + "}}, 97={1=" + c + ", 2=0000000000000001}}";
    }

    @Test
    void test_withCharset_unsupported_throws() {
        assertThatThrownBy(() -> GICC.withCharset(StandardCharsets.UTF_16))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> GiccSpec.extend().charset(StandardCharsets.UTF_16))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> GICC.withCharset(null)).isInstanceOf(NullPointerException.class);
    }

    // --- extension ----------------------------------------------------------------------------------------

    private static final class Partner {
    }

    private static final FieldKey<GiccSpec, String> TEXT_112 = FieldKey.of(112);
    private static final FieldKey<GiccSpec, byte[]> BYTES_62 = FieldKey.of(62);
    private static final FieldKey<ChipData, String> CHIP_60 = FieldKey.of(60);
    private static final FieldKey<ChipData, byte[]> CHIP_61 = FieldKey.of(61);
    private static final FieldKey<AdditionalData, String> FLAG_81 = FieldKey.of(81);
    private static final FieldKey<AdditionalData, Message<Partner>> LIST_82 = FieldKey.of(82);
    private static final FieldKey<Partner, String> LEVEL = FieldKey.of(1);
    private static final FieldKey<GiccSpec, Message<Partner>> LIST_62 = FieldKey.of(62);

    private static GiccSpec extended() {
        GiccSubfieldTable<Partner> list = GiccSubfieldTable.builder(new Partner())
                .text(LEVEL, "Level").censor(FieldSensitivity.none()).build();
        return GiccSpec.extend()
                .field(TEXT_112, "Partner text", TextField.variable(3, 999)).censor(FieldSensitivity.none())
                .field(62, "Partner bytes", BinaryField.variable(3, 999))
                .chipData(table -> table.text(CHIP_60, "Partner chip").censor(FieldSensitivity.none()))
                .chipData(table -> table.bytes(CHIP_61, "Partner configuration"))
                .additionalData(table -> table
                        .text(FLAG_81, "Partner flag").censor(FieldSensitivity.none())
                        .nested(LIST_82, "Partner list", list).censor(FieldSensitivity.none()))
                .build();
    }

    private static final String EXTENDED = Samples.message(
            "F0F1F2" + "F0F0F3F6F05A" + "F0F0F3F6F101"                                          // 55: 60, 61
            + "F0F1F8" + "F0F0F4F8F15AF1" + "F0F0F8F8F2" + "F0F0F3F0F15A"                       // 60: 81, 82
            + "F0F0F2" + "0102"                                                                 // 62
            + "F0F0F15A", 55, 60, 62, 112);                                                     // 112

    @Test
    void test_extend_addedFieldsAndSubfields_areReadWrittenAndShown() {
        GiccSpec spec = extended();
        byte[] bytes = Samples.hex(EXTENDED);

        Message<GiccSpec> message = Samples.parsed(spec, EXTENDED);

        assertThat(Samples.text(message)).endsWith("55={60=!, 61=01}, 60={81=!1, 82={1=!}}, 62=0102, 112=!}");
        assertThat(message.get(TEXT_112).get()).isEqualTo("!");
        assertThat(message.get(BYTES_62).get()).containsExactly(1, 2);
        assertThat(message.get(GiccSpec.ADDITIONAL_DATA).get().get(LIST_82).get().get(LEVEL).get()).isEqualTo("!");
        assertThat(Samples.written(spec.serialize(message))).isEqualToIgnoringCase(EXTENDED);
        ParseResult<GiccSpec> result = spec.parse(PacqBuf.wrap(bytes));
        assertThat(Samples.displayed(result, bytes, 112)).isEqualTo("!");
        assertThat(Samples.displayed(result, bytes, 62)).isEqualTo("**");
        assertThat(Samples.displayed(result, bytes, 55, 61)).isEqualTo("*");
        assertThat(Samples.displayed(result, bytes, 60, 81)).isEqualTo("!1");
        assertThat(spec.fieldNumbers()).hasSize(48).contains(62, 112);
    }

    /** The code page of the message does not reach the table: {@code 5A} stays {@code !} in it. */
    @Test
    void test_extend_tableInAFieldOfYourOwn_isReadAndWrittenInItsOwnCodePage() {
        GiccSubfieldTable<Partner> table = GiccSubfieldTable.builder(new Partner())
                .text(LEVEL, "Level").censor(FieldSensitivity.none()).build();
        String wire = Samples.message("F0F0F6" + "F0F0F3F0F15A" + "F0F0F15A", 62, 112);

        Message<GiccSpec> own = Samples.parsed(withTable(table), wire);
        Message<GiccSpec> german = Samples.parsed(withTable(table.withCharset(IBM273)), wire);

        assertThat(own.get(LIST_62).get().get(LEVEL).get()).isEqualTo("!");
        assertThat(Samples.text(own)).endsWith("62={1=!}, 112=\u00DC}");
        assertThat(Samples.text(german)).endsWith("62={1=\u00DC}, 112=\u00DC}");
        assertThat(Samples.written(withTable(table).serialize(own))).isEqualToIgnoringCase(wire);
        Message<GiccSpec> built = withTable(table).message("0800")
                .withField(LIST_62, table.message().withField(LEVEL, "!").build())
                .withField(TEXT_112, "\u00DC").build();
        assertThat(Samples.written(withTable(table).serialize(built))).isEqualToIgnoringCase(wire);
    }

    private static GiccSpec withTable(GiccSubfieldTable<Partner> table) {
        return GiccSpec.extend()
                .field(LIST_62, "Partner list", NestedField.variable(3, 999, table::childSpec, table::childSpec))
                .field(TEXT_112, "Partner text", TextField.variable(3, 999))
                .charset(IBM273).build();
    }

    @Test
    void test_extend_stillReadsWhatTheSpecificationHas() {
        assertThat(Samples.text(Samples.parsed(extended(), Samples.AUTHORIZATION)))
                .isEqualTo(Samples.text(Samples.parsed(GICC, Samples.AUTHORIZATION)));
    }

    @Test
    void test_extend_withCharset_reachesWhatWasAdded() {
        assertThat(Samples.text(Samples.parsed(extended().withCharset(IBM273), EXTENDED)))
                .endsWith("55={60=\u00DC, 61=01}, 60={81=\u00DC1, 82={1=\u00DC}}, 62=0102, 112=\u00DC}");
    }

    @Test
    void test_extend_doesNotChangeTheStandardSpec() {
        extended();

        assertThat(GiccSpec.standard().fieldNumbers()).hasSize(46).doesNotContain(62, 112);
        String wire = Samples.message("F0F0F7" + "F0F0F4F8F15AF1", 60);
        assertThat(Samples.text(Samples.parsed(GiccSpec.standard(), wire))).endsWith("60={81=5af1}}");
    }

    @Test
    void test_extend_builderUsedOn_doesNotChangeTheBuiltSpec() {
        GiccSpec.Builder builder = GiccSpec.extend().field(62, "First", BinaryField.fixed(1));
        GiccSpec first = builder.build();

        builder.field(112, "Second", BinaryField.fixed(1)).censor(FieldSensitivity.none());

        assertThat(first.fieldNumbers()).hasSize(47).doesNotContain(112);
        assertThat(builder.build().fieldNumbers()).hasSize(48);
    }

    /** The caller means the subfield; without the error the field 62 would be displayed. */
    @Test
    void test_censor_afterSubfields_throwsInsteadOfShowingTheFieldBeforeThem() {
        GiccSpec.Builder chip = GiccSpec.extend().field(62, "Secret", BinaryField.fixed(1))
                .chipData(table -> table.text(CHIP_60, "x"));
        GiccSpec.Builder additional = GiccSpec.extend().field(62, "Secret", BinaryField.fixed(1))
                .additionalData(table -> table.text(FLAG_81, "x"));
        byte[] bytes = Samples.hex(Samples.message("01", 62));

        for (GiccSpec.Builder builder : List.of(chip, additional)) {
            assertThatThrownBy(() -> builder.censor(FieldSensitivity.none()))
                    .isInstanceOf(IllegalStateException.class);
            assertThat(Samples.displayed(builder.build().parse(PacqBuf.wrap(bytes)), bytes, 62)).isEqualTo("*");
        }
    }

    @Test
    void test_extend_tableBuilderKeptAndUsedLater_changesNothing() {
        List<GiccSubfieldTable.Builder<AdditionalData>> kept = new ArrayList<>();
        GiccSpec.Builder builder = GiccSpec.extend().additionalData(table -> kept.add(table.text(FLAG_81, "Flag")));

        kept.get(0).censor(FieldSensitivity.none()).text(FieldKey.of(83), "Late");

        byte[] bytes = Samples.hex(Samples.message("F0F1F2" + "F0F0F3F8F1C1" + "F0F0F3F8F3C1", 60));
        ParseResult<GiccSpec> result = builder.build().parse(PacqBuf.wrap(bytes));
        assertThat(Samples.text(result.message().get())).endsWith("60={81=A, 83=c1}}");
        assertThat(Samples.displayed(result, bytes, 60, 81)).isEqualTo("*");
    }

    @Test
    void test_extend_eachNumberOfTheSpecification_isRefused() {
        assertThat(GICC.fieldNumbers()).hasSize(46).allSatisfy(number -> {
            assertThatThrownBy(() -> GiccSpec.extend().field(number, "x", BinaryField.fixed(1)))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("field " + number + " is in GICC 4.3e and cannot be changed");
            assertThatThrownBy(() -> GiccSpec.extend().field(FieldKey.of(number), "x", BinaryField.fixed(1)))
                    .isInstanceOf(IllegalArgumentException.class);
        });
        List<Integer> chip = IntStream.concat(IntStream.rangeClosed(1, 32), IntStream.of(51, 52, 53, 54, 99))
                .boxed().toList();
        assertThat(chip).hasSize(37).allSatisfy(number -> assertThatThrownBy(
                () -> GiccSpec.extend().chipData(table -> table.bytes(FieldKey.of(number), "x")))
                .isInstanceOf(IllegalArgumentException.class));
        List<Integer> additional = List.of(30, 31, 32, 34, 35, 36, 37, 40, 41, 42, 43, 44, 45, 46, 47, 48, 49, 50, 51,
                52, 61, 62, 63, 64, 65, 66, 67, 68, 69);
        assertThat(additional).hasSize(29).allSatisfy(number -> assertThatThrownBy(
                () -> GiccSpec.extend().additionalData(table -> table.bytes(FieldKey.of(number), "x")))
                .isInstanceOf(IllegalArgumentException.class));
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 129})
    void test_extend_numberThatCannotBeAField_isRefused(int number) {
        assertThatThrownBy(() -> GiccSpec.extend().field(number, "x", BinaryField.fixed(1)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("[2, 128]");
    }

    @Test
    void test_extend_wrongUse_throws() {
        assertThatThrownBy(() -> GiccSpec.extend().censor(FieldSensitivity.none()))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> GiccSpec.extend().additionalData(table -> table.censor(FieldSensitivity.none())))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> GiccSpec.extend()
                .field(62, "x", BinaryField.fixed(1)).field(62, "y", BinaryField.fixed(1)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("already added");
        assertThatThrownBy(() -> GiccSpec.extend()
                .additionalData(table -> table.text(FLAG_81, "x")).additionalData(table -> table.text(FLAG_81, "x")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> GiccSpec.extend().field(FieldKey.of("62"), "x", BinaryField.fixed(1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> GiccSpec.extend().field(BYTES_62.occurrence(2), "x", BinaryField.fixed(1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> GiccSpec.extend().chipData(null)).isInstanceOf(NullPointerException.class);
    }
}
