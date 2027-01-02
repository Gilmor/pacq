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
import dev.pacq.core.PacqBuf;
import dev.pacq.core.ParseResult;
import dev.pacq.core.outcome.ParseError;
import dev.pacq.core.sensitivity.FieldSensitivity;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Lists of subfields outside a message, with a table of the test. */
class GiccSubfieldTableTest {

    private static final class Outer {
    }

    private static final class Inner {
    }

    private static final Charset IBM273 = Charset.forName("IBM273");

    private static final FieldKey<Inner, String> INNER_TEXT = FieldKey.of(1);
    private static final FieldKey<Inner, byte[]> UNDECLARED = FieldKey.of(77);
    private static final FieldKey<Outer, byte[]> ZERO = FieldKey.of(0);
    private static final FieldKey<Outer, String> TEXT = FieldKey.of(1);
    private static final FieldKey<Outer, byte[]> RAW = FieldKey.of(2);
    private static final FieldKey<Outer, Message<Inner>> LIST = FieldKey.of(3);
    private static final FieldKey<Outer, String> LAST = FieldKey.of(99);

    private static final GiccSubfieldTable<Inner> INNER = GiccSubfieldTable.builder(new Inner())
            .text(INNER_TEXT, "Inner text").censor(FieldSensitivity.none())
            .build();
    private static final GiccSubfieldTable<Outer> TABLE = GiccSubfieldTable.builder(new Outer())
            .bytes(ZERO, "Zero").censor(FieldSensitivity.none())
            .text(TEXT, "Text").censor(FieldSensitivity.none())
            .bytes(RAW, "Raw")
            .nested(LIST, "List", INNER).censor(FieldSensitivity.none())
            .text(LAST, "Last").censor(FieldSensitivity.none())
            .build();

    private static ParseResult<Outer> parse(String wire) {
        return TABLE.parse(PacqBuf.wrap(Samples.hex(wire)));
    }

    private static void assertBothWays(String wire, String values) {
        ParseResult<Outer> result = parse(wire);

        assertThat(result.isSuccess()).as("%s", result.error()).isTrue();
        Samples.assertCoversEachByteOnce(result, wire.length() / 2, wire);
        assertThat(Samples.text(result.message().get())).isEqualTo(values);
        assertThat(Samples.written(TABLE.serialize(result.message().get()))).isEqualToIgnoringCase(wire);
    }

    // --- reading ------------------------------------------------------------------------------------------

    @Test
    void test_parse_listWithNestedList_isReadAndWritten() {
        // 004 01 AB, 003 02 7F, 015 03 (004 01 XY, 003 77 01): the nested list has 7 + 6 bytes, its number 2
        assertBothWays("F0F0F4" + "F0F1" + "C1C2"
                        + "F0F0F3" + "F0F2" + "7F"
                        + "F0F1F5" + "F0F3" + "F0F0F4F0F1E7E8" + "F0F0F3F7F701",
                "{1=AB, 2=7f, 3={1=XY, 77=01}}");
    }

    @Test
    void test_parse_numbers00And99_areSubfields() {
        assertBothWays("F0F0F3" + "F0F0" + "01" + "F0F0F3" + "F9F9" + "C1", "{0=01, 99=A}");
    }

    @Test
    void test_parse_emptyContent_isAnEmptyMessage() {
        assertBothWays("", "{}");
    }

    @Test
    void test_parse_length002_isASubfieldWithoutData() {
        assertBothWays("F0F0F2F0F1" + "F0F0F2F0F2" + "F0F0F2F0F3", "{1=, 2=, 3={}}");
    }

    @Test
    void test_parse_length999_has997BytesOfData() {
        assertBothWays("F9F9F9" + "F0F2" + "AB".repeat(997) + "F0F0F3F0F1C1",
                "{2=" + "ab".repeat(997) + ", 1=A}");
    }

    @Test
    void test_parse_repeatedSubfield_isTheNextOccurrence() {
        String wire = "F0F0F3F0F1C1" + "F0F0F3F0F201" + "F0F0F3F0F1C2" + "F0F0F3F0F1C3";

        assertBothWays(wire, "{1=A, 2=01, 1/2=B, 1/3=C}");

        Message<Outer> message = parse(wire).message().get();
        assertThat(message.get(TEXT).get()).isEqualTo("A");
        assertThat(message.getAll(TEXT)).containsExactly("A", "B", "C");
    }

    @Test
    void test_parse_undeclaredSubfield_isMaskedBytesAtEachDepth() {
        String wire = "F0F0F4F5F00102" + "F0F0F8F0F3" + "F0F0F3F7F703";
        byte[] bytes = Samples.hex(wire);

        ParseResult<Outer> result = TABLE.parse(PacqBuf.wrap(bytes));

        assertBothWays(wire, "{50=0102, 3={77=03}}");
        assertThat(result.message().get().get(LIST).get().get(UNDECLARED).get()).containsExactly(3);
        assertThat(Samples.drawn(result, bytes)).isEqualTo("""
                STRUCTURE @0+18
                +-- DATA #50 @0+7 **
                `-- STRUCTURE #3 "List" @7+11
                    `-- DATA #77 @12+6 *""");
    }

    @Test
    void test_parse_withoutCensor_isMasked() {
        byte[] bytes = Samples.hex("F0F0F4F0F20102");

        assertThat(Samples.displayed(TABLE.parse(PacqBuf.wrap(bytes)), bytes, 2)).isEqualTo("**");
    }

    @Test
    void test_parse_bufferAtAnIndex_readsFromThereAndGivesAbsoluteOffsets() {
        PacqBuf good = PacqBuf.wrap(Samples.hex("FFFF" + "F0F0F3F0F1C1"));
        good.readerIndex(2);
        PacqBuf bad = PacqBuf.wrap(Samples.hex("FFFF" + "F0F0F8F0F3" + "F0F0F3F0C1C1"));
        bad.readerIndex(2);

        assertThat(TABLE.parse(good).message().get().get(TEXT).get()).isEqualTo("A");
        assertThat(Samples.errorOf(TABLE.parse(bad)).byteOffset()).isEqualTo(11);
    }

    // --- malformed content --------------------------------------------------------------------------------

    /**
     * A good subfield of 6 bytes stands before each of these, so the offsets start at 6. The last column is what the
     * error says it read: never the length or the byte, which can be a part of a card number.
     */
    @ParameterizedTest
    @CsvSource(textBlock = """
            F0F0F1F0F1,       6,  a subfield length of at least 2,               a smaller one
            F0F0F0F0F1,       6,  a subfield length of at least 2,               a smaller one
            F0F0F4F0F1C1,     6,  a subfield length up to the 3 bytes behind it, a larger one
            F9F9F9F0F1C1,     6,  a subfield length up to the 3 bytes behind it, a larger one
            F0F0F2,           6,  a subfield length up to the 0 bytes behind it, a larger one
            F0,               6,  3 digits of a subfield length,                 1 bytes
            F0F0,             6,  3 digits of a subfield length,                 2 bytes
            303033F0F1C1,     6,  an EBCDIC digit of a subfield length,          another byte
            F0F033F0F1C1,     8,  an EBCDIC digit of a subfield length,          another byte
            F0F0FAF0F1C1,     8,  an EBCDIC digit of a subfield length,          another byte
            F0F0F33031C1,     9,  an EBCDIC digit of the subfield number,        another byte
            F0F0F3F0EFC1,     10, an EBCDIC digit of the subfield number,        another byte
            F0F0F8F0F3F0F0F4F0F1C1, 11, a subfield length up to the 3 bytes behind it, a larger one
            F0F0F8F0F3F0F0F3F0C1C1, 15, an EBCDIC digit of the subfield number,  another byte
            F0F0F4F0F3F0F0,   11, 3 digits of a subfield length,                 2 bytes""")
    void test_parse_malformed_failsAtTheBadByteAndKeepsWhatWasRead(
            String wire, int offset, String expected, String observed) {
        String whole = "F0F0F3F0F1C1" + wire;

        ParseResult<Outer> result = parse(whole);

        ParseError error = Samples.errorOf(result);
        assertThat(error.byteOffset()).isEqualTo(offset);
        assertThat(error.expected()).isEqualTo(expected);
        assertThat(error.observed()).as("what was read, without the value").isEqualTo(observed);
        assertThat(result.rootNode().children().head().id().get().asText()).isEqualTo("1");
        Samples.assertCoversEachByteOnce(result, whole.length() / 2, whole);
    }

    @Test
    void test_childSpec_malformed_failsWithTheSameDeepestError() {
        PacqBuf content = PacqBuf.wrap(Samples.hex("F0F0F8F0F3F0F0F3F0C1C1"));

        ParseError error = Samples.errorOf(TABLE.childSpec(content).parse(content));

        assertThat(error.deepest().byteOffset()).isEqualTo(9);
        assertThat(error.deepest().expected()).isEqualTo("an EBCDIC digit of the subfield number");
    }

    // --- writing ------------------------------------------------------------------------------------------

    @Test
    void test_serialize_builtMessage_keepsTheOrderOfTheBuilder() {
        Message<Outer> message = TABLE.message()
                .withField(RAW, Samples.hex("01"))
                .withField(TEXT, "A")
                .withField(TEXT.occurrence(2), "B")
                .withField(LIST, INNER.message().withField(INNER_TEXT, "X").withField(UNDECLARED, new byte[] {9}).build())
                .build();

        assertThat(Samples.written(TABLE.serialize(message))).isEqualToIgnoringCase(
                "F0F0F3F0F201" + "F0F0F3F0F1C1" + "F0F0F3F0F1C2" + "F0F1F4F0F3" + "F0F0F3F0F1E7" + "F0F0F3F7F709");
    }

    @Test
    void test_serialize_dataOf998Bytes_isAnErrorAndNotAWrongLength() {
        assertThat(Samples.written(TABLE.serialize(TABLE.message().withField(RAW, new byte[997]).build())))
                .startsWith("f9f9f9f0f2").hasSize(2 * 1002);
        assertThat(Samples.errorOf(TABLE.serialize(TABLE.message().withField(RAW, new byte[998]).build())))
                .contains("expected at most 997 bytes of data, got 998");
        Message<Inner> tooLong = INNER.message().withField(UNDECLARED, new byte[993]).build();
        assertThat(Samples.errorOf(TABLE.serialize(TABLE.message().withField(LIST, tooLong).build())))
                .contains("expected at most 997 bytes of data, got 998");
    }

    @Test
    void test_serialize_wrongValue_isAnErrorThatNamesTheSubfieldWithoutTheValue() {
        FieldKey<Outer, Object> textAsObject = FieldKey.of(1);
        FieldKey<Outer, Object> listAsObject = FieldKey.of(3);

        assertThat(Samples.errorOf(TABLE.serialize(TABLE.message().withField(TEXT, "secret\u20AC").build())))
                .contains("subfield 1 (Text)").doesNotContain("secret").doesNotContain("\u20AC");
        assertThat(Samples.errorOf(TABLE.serialize(
                TABLE.message().withField(textAsObject, new byte[] {1}).build()))).contains("subfield 1 (Text)");
        assertThat(Samples.errorOf(TABLE.serialize(TABLE.message().withField(listAsObject, "secret").build())))
                .contains("subfield 3 (List): expected a nested message, got String").doesNotContain("secret");
        Message<Inner> inner = INNER.message().withField(INNER_TEXT, "secret\u20AC").build();
        assertThat(Samples.errorOf(TABLE.serialize(TABLE.message().withField(LIST, inner).build())))
                .contains("subfield 1 (Inner text)").doesNotContain("secret");
    }

    @Test
    void test_serialize_idThatIsNoSubfield_isAnError() {
        FieldKey<Outer, String> tag = FieldKey.of("9F26");
        FieldKey<Outer, String> hundred = FieldKey.of(100);

        assertThat(Samples.errorOf(TABLE.serialize(TABLE.message().withField(tag, "x").build())))
                .contains("field 9F26 is not a subfield number from 0 to 99");
        assertThat(Samples.errorOf(TABLE.serialize(TABLE.message().withField(hundred, "x").build())))
                .contains("field 100 is not a subfield number from 0 to 99");
    }

    // --- code pages ---------------------------------------------------------------------------------------

    /** {@code 5A} is {@code !} in IBM1047 and U with diaeresis in IBM273. */
    @Test
    void test_withCharset_reachesNestedTablesExceptThoseWithTheirOwn() {
        String wire = "F0F0F3F0F15A" + "F0F0F8F0F3" + "F0F0F3F0F15A";
        byte[] bytes = Samples.hex(wire);
        GiccSubfieldTable<Outer> german = TABLE.withCharset(IBM273);
        GiccSubfieldTable<Outer> mixed = GiccSubfieldTable.builder(new Outer())
                .text(TEXT, "Text")
                .nested(LIST, "List", INNER.withCharset(Charset.forName("IBM1047")))
                .build().withCharset(IBM273);

        assertBothWays(wire, "{1=!, 3={1=!}}");
        Message<Outer> read = german.parse(PacqBuf.wrap(bytes)).message().get();
        assertThat(Samples.text(read)).isEqualTo("{1=\u00DC, 3={1=\u00DC}}");
        assertThat(Samples.written(german.serialize(read))).isEqualToIgnoringCase(wire);
        assertThat(Samples.text(mixed.parse(PacqBuf.wrap(bytes)).message().get())).isEqualTo("{1=\u00DC, 3={1=!}}");
    }

    @Test
    void test_withCharset_ascii_keepsLengthsAndNumbersInEbcdic() {
        GiccSubfieldTable<Outer> ascii = TABLE.withCharset(StandardCharsets.US_ASCII);

        assertThat(Samples.written(ascii.serialize(ascii.message().withField(TEXT, "A1").build())))
                .isEqualToIgnoringCase("F0F0F4" + "F0F1" + "4131");
    }

    @Test
    void test_withCharset_unsupported_throws() {
        assertThatThrownBy(() -> TABLE.withCharset(StandardCharsets.UTF_16))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> TABLE.withCharset(null)).isInstanceOf(NullPointerException.class);
    }

    // --- declarations -------------------------------------------------------------------------------------

    @ParameterizedTest
    @ValueSource(ints = {100, 999})
    void test_builder_numberOutOfRange_throws(int number) {
        assertThatThrownBy(() -> GiccSubfieldTable.builder(new Outer()).text(FieldKey.of(number), "x"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("from 0 to 99");
    }

    @Test
    void test_builder_wrongDeclarations_throw() {
        GiccSubfieldTable.Builder<Outer> builder = GiccSubfieldTable.builder(new Outer());

        assertThatThrownBy(() -> builder.censor(FieldSensitivity.none())).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> builder.text(FieldKey.of("01"), "x")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> builder.text(TEXT.occurrence(2), "x")).isInstanceOf(IllegalArgumentException.class);
        builder.text(TEXT, "Text");
        assertThatThrownBy(() -> builder.bytes(FieldKey.of(1), "x")).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("subfield 1 is already declared");
        builder.nested(LIST, "List", INNER);
        assertThatThrownBy(() -> builder.censor(FieldSensitivity.custom(buf -> buf)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("nested subfield 3");
        assertThatThrownBy(() -> GiccSubfieldTable.builder(null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    void test_builder_usedOn_doesNotChangeTheTable() {
        GiccSubfieldTable.Builder<Outer> builder = GiccSubfieldTable.builder(new Outer()).text(TEXT, "Text");
        GiccSubfieldTable<Outer> table = builder.build();

        builder.censor(FieldSensitivity.none()).text(LAST, "Last");

        byte[] bytes = Samples.hex("F0F0F3F0F1C1" + "F0F0F3F9F9C1");
        ParseResult<Outer> result = table.parse(PacqBuf.wrap(bytes));
        assertThat(Samples.displayed(result, bytes, 1)).isEqualTo("*");
        assertThat(Samples.text(result.message().get())).isEqualTo("{1=A, 99=c1}");
    }

    @Test
    void test_censor_nestedListMaskedOrHidden_coversWhatIsInside() {
        byte[] bytes = Samples.hex("F0F0F8F0F3" + "F0F0F3F0F1C1");
        GiccSubfieldTable<Outer> masked = GiccSubfieldTable.builder(new Outer()).nested(LIST, "List", INNER).build();
        GiccSubfieldTable<Outer> hidden = GiccSubfieldTable.builder(new Outer())
                .nested(LIST, "List", INNER).censor(FieldSensitivity.hidden()).build();

        assertThat(Samples.displayed(masked.parse(PacqBuf.wrap(bytes)), bytes, 3, 1)).isEqualTo("*");
        assertThat(Samples.displayed(hidden.parse(PacqBuf.wrap(bytes)), bytes, 3, 1)).isEqualTo("[hidden]");
    }
}
