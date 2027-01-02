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
package dev.pacq.ber.tlv;

import dev.pacq.ber.tlv.Samples.Order;
import dev.pacq.ber.tlv.Samples.Parcel;
import dev.pacq.ber.tlv.Samples.Receipt;
import dev.pacq.core.FieldId;
import dev.pacq.core.FieldKey;
import dev.pacq.core.Message;
import dev.pacq.core.MessageBuilder;
import dev.pacq.core.PacqBuf;
import dev.pacq.core.PacqSpec;
import dev.pacq.core.ParseResult;
import dev.pacq.core.field.FieldNode;
import dev.pacq.core.sensitivity.FieldSensitivity;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static dev.pacq.ber.tlv.Samples.ORDER_NUMBER;
import static dev.pacq.ber.tlv.Samples.ORDER_STATE;
import static dev.pacq.ber.tlv.Samples.ORDER_TABLE;
import static dev.pacq.ber.tlv.Samples.PARCEL;
import static dev.pacq.ber.tlv.Samples.PARCEL_TABLE;
import static dev.pacq.ber.tlv.Samples.RECEIPT;
import static dev.pacq.ber.tlv.Samples.RECEIPT_NUMBER;
import static dev.pacq.ber.tlv.Samples.RECEIPT_TABLE;
import static dev.pacq.ber.tlv.Samples.SEAL;
import static dev.pacq.ber.tlv.Samples.WEIGHT;
import static dev.pacq.ber.tlv.Samples.drawn;
import static dev.pacq.ber.tlv.Samples.errorOf;
import static dev.pacq.ber.tlv.Samples.hex;
import static dev.pacq.ber.tlv.Samples.in;
import static dev.pacq.ber.tlv.Samples.item;
import static dev.pacq.ber.tlv.Samples.parsed;
import static dev.pacq.ber.tlv.Samples.wire;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/** Reading, writing and building of a {@link BerTlvTable}. Methods with a parameter run in binary and in hex text. */
class BerTlvTableTest {

    private static final Charset LATIN_2 = Charset.forName("ISO-8859-2");

    /** E1 and E2 both hold tag 81: a text in E1, hidden bytes in E2. */
    private static final String CONTENT = item("81", "3432") + item("DF01", "0A0B")
            + item("E1", item("81", "523137") + item("82", "C1C2C3")) + item("E2", item("81", "07D0"));

    private static FieldKey<Order, byte[]> bytesKey(String tag) {
        return FieldKey.of(tag);
    }

    private static FieldKey<Order, Message<Order>> undeclaredTemplate(String tag) {
        return FieldKey.of(tag);
    }

    // --- reading and writing -----------------------------------------------------------------

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void test_parse_declaredTags_haveTheirTypesAndAreWrittenBack(boolean hexText) {
        byte[] wire = wire(CONTENT, hexText);

        Message<Order> order = parsed(in(ORDER_TABLE, hexText), wire).message().get();

        assertThat(order.get(ORDER_NUMBER).get()).isEqualTo("42");
        assertThat(order.get(ORDER_STATE).get()).containsExactly(0x0A, 0x0B);
        assertThat(order.get(RECEIPT).flatMap(receipt -> receipt.get(SEAL)).get()).isEqualTo(hex("C1C2C3"));
        assertThat(in(ORDER_TABLE, hexText).serialize(order).get()).isEqualTo(wire);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void test_parse_sameTagUnderTwoParents_hasTheMeaningOfItsParent(boolean hexText) {
        byte[] wire = wire(CONTENT, hexText);

        ParseResult<Order> result = parsed(in(ORDER_TABLE, hexText), wire);

        Message<Order> order = result.message().get();
        assertThat(order.get(RECEIPT).flatMap(receipt -> receipt.get(RECEIPT_NUMBER)).get()).isEqualTo("R17");
        assertThat(order.get(PARCEL).flatMap(parcel -> parcel.get(WEIGHT)).get()).isEqualTo(hex("07D0"));
        int width = hexText ? 2 : 1;
        assertThat(drawn(result, wire).lines().map(line -> line.replaceAll("@\\S+ ?", "").stripTrailing())).containsExactly(
                "STRUCTURE",
                "+-- DATA #81 \"Order number\" " + "*".repeat(2 * width),
                "+-- DATA #DF01 \"State\" 0A0B",
                "+-- STRUCTURE #E1 \"Receipt\"",
                "|   +-- DATA #81 \"Receipt number\" R17",
                "|   `-- DATA #82 \"Seal\" " + "*".repeat(3 * width),
                "`-- STRUCTURE #E2 \"Parcel\"",
                "    `-- DATA #81 \"Weight\" [hidden]");
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void test_serialize_messageBuiltByHand_writesInTheOrderOfTheBuilder(boolean hexText) {
        Message<Order> order = ORDER_TABLE.message()
                .withField(RECEIPT, RECEIPT_TABLE.message().withField(RECEIPT_NUMBER, "R17").build())
                .withField(ORDER_NUMBER, "42")
                .build();

        assertThat(in(ORDER_TABLE, hexText).serialize(order).get())
                .isEqualTo(wire(item("E1", item("81", "523137")) + item("81", "3432"), hexText));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void test_parse_repeatedTags_areOccurrencesAndWrittenBack(boolean hexText) {
        String receipt = item("E1", item("81", "31") + item("81", "32"));
        byte[] wire = wire(receipt + item("81", "39") + receipt + item("C5", "01") + item("C5", "02"), hexText);

        ParseResult<Order> result = parsed(in(ORDER_TABLE, hexText), wire);

        Message<Order> order = result.message().get();
        assertThat(order.getAll(RECEIPT)).hasSize(2);
        assertThat(order.getAll(RECEIPT).last().getAll(RECEIPT_NUMBER)).containsExactly("1", "2");
        assertThat(order.getAll(bytesKey("C5")).map(Samples::hex)).containsExactly("01", "02");
        assertThat(in(ORDER_TABLE, hexText).serialize(order).get()).isEqualTo(wire);
        assertThat(result.rootNode().children().get(2).name().get()).isEqualTo("Receipt");
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void test_parse_emptyContentValueAndTemplate_areReadAndWrittenBack(boolean hexText) {
        BerTlvTable<Order> table = in(ORDER_TABLE, hexText);
        assertThat(parsed(table, new byte[0]).message().get().fieldIds()).isEmpty();
        assertThat(table.serialize(table.message().build()).get()).isEmpty();

        byte[] wire = wire("8100" + "DF0100" + "E100" + "E300", hexText);
        Message<Order> order = parsed(table, wire).message().get();

        assertThat(order.get(ORDER_NUMBER).get()).isEmpty();
        assertThat(order.get(ORDER_STATE).get()).isEmpty();
        assertThat(order.get(RECEIPT).get().fieldIds()).isEmpty();
        assertThat(order.get(undeclaredTemplate("E3")).get().fieldIds()).isEmpty();
        assertThat(table.serialize(order).get()).isEqualTo(wire);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void test_lengths_aroundEachFormOfTheLength_areReadAndWrittenInTheShortestForm(boolean hexText) {
        int width = hexText ? 2 : 1;
        for (int length : new int[] {0, 1, 127, 128, 255, 256, 65_535, 65_536}) {
            String lengthDigits = length < 128 ? "%02X" : length < 256 ? "81%02X" : length < 65_536 ? "82%04X" : "83%06X";
            String value = "4B".repeat(length);
            byte[] wire = wire("DF01" + lengthDigits.formatted(length) + value, hexText);

            ParseResult<Order> result = parsed(in(ORDER_TABLE, hexText), wire);

            Message<Order> order = result.message().get();
            assertThat(order.get(ORDER_STATE).get()).as("length %d", length).hasSize(length);
            FieldNode node = result.rootNode().children().single();
            assertThat(node.valueLength()).isEqualTo(length * width);
            assertThat(node.prefixes().map(part -> part.length()))
                    .containsExactly(2 * width, lengthDigits.formatted(length).length() / 2 * width);
            assertThat(in(ORDER_TABLE, hexText).serialize(order).get()).as("length %d", length).isEqualTo(wire);
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void test_lengths_ofATemplateAround127And255_areThoseOfItsContent(boolean hexText) {
        for (int content : new int[] {127, 128, 255, 256}) {
            int overhead = content > 129 ? 3 : 2;
            String digits = item("E1", item("82", "4B".repeat(content - overhead)));
            byte[] wire = wire(digits, hexText);

            ParseResult<Order> result = parsed(in(ORDER_TABLE, hexText), wire);

            assertThat(digits).startsWith("E1" + (content < 128 ? "7F" : content < 256 ? "81" : "82"));
            assertThat(in(ORDER_TABLE, hexText).serialize(result.message().get()).get())
                    .as("content of %d", content).isEqualTo(wire);
        }
    }

    @Test
    void test_serialize_lengthNotInTheShortestForm_isWrittenInIt() {
        Message<Order> order = parsed(ORDER_TABLE, hex("E1820005" + "8183000000")).message().get();

        assertThat(hex(ORDER_TABLE.serialize(order).get())).isEqualTo("E102" + "8100");
    }

    // --- undeclared tags ---------------------------------------------------------------------

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void test_parse_undeclaredTags_areMaskedAtEveryDepthAndWrittenBack(boolean hexText) {
        // 81 is declared in the order, but not in the undeclared template E3.
        String undeclared = item("C5", "4B4C") + item("E3", item("81", "4B4C") + item("E1", item("81", "4B4C")));
        byte[] wire = wire(undeclared + item("E1", item("C5", "4B4C") + item("E3", item("81", "4B4C"))), hexText);

        ParseResult<Order> result = parsed(in(ORDER_TABLE, hexText), wire);

        Message<Order> order = result.message().get();
        assertThat(order.get(bytesKey("C5")).get()).isEqualTo(hex("4B4C"));
        assertThat(order.navigate(FieldId.string("E3"), FieldId.string("E1"), FieldId.string("81")).get())
                .isEqualTo(hex("4B4C"));
        assertThat(order.get(undeclaredTemplate("E3")).flatMap(content -> content.get(bytesKey("81"))).get())
                .isEqualTo(hex("4B4C"));
        assertThat(in(ORDER_TABLE, hexText).serialize(order).get()).isEqualTo(wire);
        assertThat(Samples.everythingPrinted(result, wire)).doesNotContain("4B4C").doesNotContain("KL");
        assertAllLeavesMasked(result.rootNode());
    }

    private static void assertAllLeavesMasked(FieldNode node) {
        if (node.isLeaf()) {
            assertThat(node.effectiveSensitivity()).isEqualTo(FieldSensitivity.masked());
        }
        node.children().forEach(BerTlvTableTest::assertAllLeavesMasked);
    }

    // --- sensitivity -------------------------------------------------------------------------

    @Test
    void test_censor_templateWithoutIt_masksWhatItsTableShows() {
        BerTlvTable<Order> table = BerTlvTable.<Order>builder(Order.MARKER)
                .template(RECEIPT, "Receipt", RECEIPT_TABLE)
                .build();
        byte[] wire = hex(item("E1", item("81", "523137")));

        String drawn = drawn(parsed(table, wire), wire);

        assertThat(drawn).contains("\"Receipt number\"").contains("***").doesNotContain("R17");
    }

    @Test
    void test_censor_customInsideAMaskedTemplate_isShownAsItsTransformReturnsIt() {
        BerTlvTable<Receipt> receipt = BerTlvTable.<Receipt>builder(Receipt.MARKER)
                .text(RECEIPT_NUMBER, "Receipt number").censor(FieldSensitivity.custom(value -> value.slice(0, 1)))
                .build();
        BerTlvTable<Order> table = BerTlvTable.<Order>builder(Order.MARKER)
                .template(RECEIPT, "Receipt", receipt)
                .build();
        byte[] wire = hex(item("E1", item("81", "523137")));

        assertThat(drawn(parsed(table, wire), wire)).contains("\"Receipt number\" @2+5 R").doesNotContain("R1");
    }

    // --- text --------------------------------------------------------------------------------

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void test_text_withoutCodePage_readsLatin1AndWritesAsciiOnly(boolean hexText) {
        BerTlvTable<Receipt> table = in(RECEIPT_TABLE, hexText);

        Message<Receipt> message = parsed(table, wire(item("81", "4BE9"), hexText)).message().get();

        assertThat(message.get(RECEIPT_NUMBER).get()).isEqualTo("K\u00E9");
        assertThat(errorOf(table.serialize(message)))
                .isEqualTo("serialize: tag 81: text(2): the character at index 1 is not in US-ASCII");
    }

    /** 81 is not defined in windows-1252. */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void test_text_byteTheCodePageDoesNotDefine_isReadAndNotWritten(boolean hexText) {
        BerTlvTable<Receipt> table = in(RECEIPT_TABLE.withCharset(Charset.forName("windows-1252")), hexText);

        Message<Receipt> message = parsed(table, wire(item("81", "4B81"), hexText)).message().get();

        assertThat(message.get(RECEIPT_NUMBER).get()).isEqualTo("K\uFFFD");
        assertThat(errorOf(table.serialize(message))).contains("tag 81").doesNotContain("K\uFFFD");
    }

    /** B9 is š in ISO 8859-2 and ¹ in ISO 8859-1; A9 is Š and ©. */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void test_text_codePage_isInheritedByTemplatesUnlessTheyHaveTheirOwn(boolean hexText) {
        BerTlvTable<Parcel> own = BerTlvTable.<Parcel>builder(Parcel.MARKER)
                .text(FieldKey.of("82"), "Carrier")
                .charset(StandardCharsets.ISO_8859_1)
                .build();
        BerTlvTable.Builder<Order> builder = BerTlvTable.<Order>builder(Order.MARKER)
                .text(ORDER_NUMBER, "Order number")
                .template(RECEIPT, "Receipt", RECEIPT_TABLE)
                .template(PARCEL, "Parcel", own);
        BerTlvTable<Order> without = builder.build();
        byte[] wire = wire(item("81", "B9") + item("E1", item("81", "A9")) + item("E2", item("82", "A9")), hexText);
        FieldKey<Parcel, String> carrier = FieldKey.of("82");

        for (BerTlvTable<Order> table : List.of(in(without.withCharset(LATIN_2), hexText),
                in(without, hexText).withCharset(LATIN_2), in(builder.charset(LATIN_2).build(), hexText))) {
            Message<Order> order = parsed(table, wire).message().get();
            assertThat(order.get(ORDER_NUMBER).get()).isEqualTo("\u0161");
            assertThat(order.get(RECEIPT).get().get(RECEIPT_NUMBER).get()).isEqualTo("\u0160");
            assertThat(order.get(PARCEL).get().get(carrier).get()).isEqualTo("\u00A9");
            assertThat(table.serialize(order).get()).isEqualTo(wire);
        }
    }

    @Test
    void test_text_codePageOfTheParent_reachesATemplateTwoLevelsBelow() {
        FieldKey<Parcel, Message<Receipt>> inner = FieldKey.of("E1");
        BerTlvTable<Parcel> parcel = BerTlvTable.<Parcel>builder(Parcel.MARKER)
                .template(inner, "Receipt", RECEIPT_TABLE).build();
        BerTlvTable<Order> table = BerTlvTable.<Order>builder(Order.MARKER)
                .template(PARCEL, "Parcel", parcel).charset(LATIN_2).build();

        Message<Order> order = parsed(table, hex(item("E2", item("E1", item("81", "B9"))))).message().get();

        assertThat(order.get(PARCEL).get().get(inner).get().get(RECEIPT_NUMBER).get()).isEqualTo("\u0161");
    }

    @Test
    void test_text_inEbcdic_isReadAndWrittenBack() {
        BerTlvTable<Receipt> table = BerTlvTable.<Receipt>builder(Receipt.MARKER)
                .text(RECEIPT_NUMBER, "Receipt number").charset(Charset.forName("IBM273")).build();
        byte[] wire = hex(item("81", "D9F1F7"));

        Message<Receipt> message = parsed(table, wire).message().get();

        assertThat(message.get(RECEIPT_NUMBER).get()).isEqualTo("R17");
        assertThat(table.serialize(message).get()).isEqualTo(wire);
    }

    @Test
    void test_withCharset_andAsHexText_doNotChangeTheTable() {
        BerTlvTable<Receipt> table = BerTlvTable.<Receipt>builder(Receipt.MARKER)
                .text(RECEIPT_NUMBER, "Receipt number").build();
        table.withCharset(LATIN_2);
        table.asHexText();

        Message<Receipt> message = parsed(table, hex(item("81", "B9"))).message().get();

        assertThat(message.get(RECEIPT_NUMBER).get()).isEqualTo("\u00B9");
    }

    // --- write errors ------------------------------------------------------------------------

    /** A key whose type does not match the table, as a caller can make one by mistake. */
    private static <T> Message<Order> with(String id, T value) {
        return MessageBuilder.forSpec(Order.MARKER).withField(FieldKey.<Order, T>of(id), value).build();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void test_serialize_valueThatDoesNotFit_isAnErrorThatNamesTheTagAndNotTheValue(boolean hexText) {
        BerTlvTable<Order> table = in(ORDER_TABLE, hexText);

        assertThat(errorOf(table.serialize(with("81", hex("5EC2"))))).isEqualTo("serialize: the value of tag 81 must be a text");
        assertThat(errorOf(table.serialize(with("DF01", "SECRET"))))
                .isEqualTo("serialize: the value of tag DF01 must be a byte array");
        assertThat(errorOf(table.serialize(with("C5", "SECRET"))))
                .isEqualTo("serialize: the value of tag C5 must be a byte array");
        for (String template : new String[] {"E1", "E3"}) {
            assertThat(errorOf(table.serialize(with(template, "SECRET"))))
                    .isEqualTo("serialize: the value of tag " + template + " must be a nested message");
        }
        assertThat(errorOf(table.serialize(with("81", "SECRET\u0161")))).contains("tag 81").doesNotContain("SECRET");
        assertThat(errorOf(table.serialize(with("E1", with("81", "SECRET\u0161")))))
                .contains("E1").contains("tag 81").doesNotContain("SECRET");
    }

    @Test
    void test_serialize_idThatIsNoTag_isAnErrorThatNamesIt() {
        for (String id : new String[] {"8", "9F", "8182", "XY", "MTI", "\uFF18\uFF11"}) {
            assertThat(errorOf(ORDER_TABLE.serialize(with(id, "SECRET")))).as(id)
                    .isEqualTo("serialize: field " + id + " is not a BER-TLV tag");
        }
        Message<Order> numeric = MessageBuilder.forSpec(Order.MARKER).withField(FieldKey.of(81), "SECRET").build();
        assertThat(errorOf(ORDER_TABLE.serialize(numeric))).isEqualTo("serialize: field 81 is not a BER-TLV tag");
    }

    // --- nesting -----------------------------------------------------------------------------

    private static String nested(int levels) {
        String content = item("C5", "01");
        for (int level = 0; level < levels; level++) {
            content = item("E3", content);
        }
        return content;
    }

    private static Message<Order> nestedMessage(int levels) {
        Message<Order> message = with("C5", hex("01"));
        for (int level = 0; level < levels; level++) {
            message = with("E3", message);
        }
        return message;
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void test_nesting_99Templates_isTheLimitForReadingAndWriting(boolean hexText) {
        BerTlvTable<Order> table = in(ORDER_TABLE, hexText);
        byte[] deepest = wire(nested(99), hexText);
        assertThat(table.serialize(parsed(table, deepest).message().get()).get()).isEqualTo(deepest);
        assertThat(table.serialize(nestedMessage(99)).get()).isEqualTo(deepest);

        for (int levels : new int[] {100, 101, 150}) {
            ParseResult<Order> tooDeep = table.parse(PacqBuf.wrap(wire(nested(levels), hexText)));
            assertThat(tooDeep.error().get().expected()).as("%d", levels).isEqualTo("RECURSION_LIMIT_EXCEEDED");
        }
        for (int levels : new int[] {100, 20_000}) {
            assertThat(errorOf(table.serialize(nestedMessage(levels)))).contains("depth limit 100");
        }
    }

    // --- in a field of another format --------------------------------------------------------

    private interface Host {
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void test_childSpec_inAHostFormat_readsAndWritesAsTheTable(boolean hexText) {
        byte[] wire = wire(CONTENT, hexText);
        BerTlvTable<Order> table = in(ORDER_TABLE, hexText);
        FieldKey<Host, Message<Order>> field = FieldKey.of(1);
        PacqBuf content = PacqBuf.wrap(wire);
        PacqSpec<Host> reader = PacqSpec.<Host>builder(new Host() {
        }).withChildFormat(field, wire.length, table.childSpec(content)).build();

        Message<Host> host = reader.parse(PacqBuf.wrap(wire)).message().get();

        assertThat(content.readerIndex()).isZero();
        Message<Order> order = host.get(field).get();
        assertThat(order.get(ORDER_NUMBER).get()).isEqualTo("42");
        PacqSpec<Host> writer = PacqSpec.<Host>builder(new Host() {
        }).withChildFormat(field, 0, table.childSpec(order)).build();
        assertThat(writer.serialize(host).get()).isEqualTo(wire);
    }

    /** The spec of one content used for another one: still an error, not an exception. */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void test_childSpec_usedForOtherContent_isAnErrorAndDoesNotThrow(boolean hexText) {
        PacqSpec<Order> spec = in(ORDER_TABLE, hexText).childSpec(PacqBuf.wrap(wire("DF01020A0B", hexText)));

        for (String other : new String[] {"", "DF", "DF01", "DF0180", "DF01820A", "DF01050A0B"}) {
            assertThat(spec.parse(PacqBuf.wrap(wire(other, hexText))).isFailure()).as(other).isTrue();
        }
        if (hexText) {
            ParseResult<Order> bad = spec.parse(PacqBuf.wrap(Samples.ascii("DF01020A0?")));
            assertThat(bad.error().get().byteOffset()).isEqualTo(9);
        }
    }

    // --- building ----------------------------------------------------------------------------

    private static BerTlvTable.Builder<Order> builder() {
        return BerTlvTable.builder(Order.MARKER);
    }

    @Test
    void test_builder_keyThatIsNotOneUpperCaseTag_isRefused() {
        for (String tag : new String[] {"8", "9F", "8182", "df01", "dF01", "XY", "9F8", "\uFF18\uFF11"}) {
            assertThatIllegalArgumentException().as(tag).isThrownBy(() -> builder().text(FieldKey.of(tag), "A"))
                    .withMessageContaining("upper-case hex");
            assertThatIllegalArgumentException().as(tag).isThrownBy(() -> builder().bytes(FieldKey.of(tag), "A"));
        }
        for (String tag : new String[] {"E", "e1", "E1E2", "FF"}) {
            assertThatIllegalArgumentException().as(tag)
                    .isThrownBy(() -> builder().template(FieldKey.of(tag), "A", RECEIPT_TABLE));
        }
        assertThatIllegalArgumentException().isThrownBy(() -> builder().bytes(FieldKey.of(81), "A"));
    }

    @Test
    void test_builder_keyOfALaterOccurrence_isRefused() {
        FieldKey<Order, byte[]> second = FieldKey.of(FieldId.string("81").withOccurrence(2));

        assertThatIllegalArgumentException().isThrownBy(() -> builder().bytes(second, "A"));
    }

    @Test
    void test_builder_sameTagTwice_isRefused() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> builder().text(ORDER_NUMBER, "A").bytes(FieldKey.of("81"), "B"))
                .withMessage("tag 81 is already declared");
        assertThatIllegalArgumentException().isThrownBy(
                () -> builder().template(RECEIPT, "A", RECEIPT_TABLE).template(RECEIPT, "B", RECEIPT_TABLE));
    }

    @Test
    void test_builder_formThatDoesNotFitTheTag_isRefused() {
        assertThatIllegalArgumentException().isThrownBy(() -> builder().text(FieldKey.of("E1"), "A"))
                .withMessageContaining("constructed");
        assertThatIllegalArgumentException().isThrownBy(() -> builder().bytes(FieldKey.of("BF01"), "A"))
                .withMessageContaining("constructed");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> builder().template(FieldKey.of("81"), "A", RECEIPT_TABLE))
                .withMessageContaining("primitive");
    }

    @Test
    void test_builder_customSensitivityOfATemplate_isRefused() {
        BerTlvTable.Builder<Order> builder = builder().template(RECEIPT, "Receipt", RECEIPT_TABLE);

        assertThatIllegalArgumentException()
                .isThrownBy(() -> builder.censor(FieldSensitivity.custom(value -> value)))
                .withMessage("template E1 can be masked or hidden only");
    }

    @Test
    void test_builder_nestedTableForHexText_isRefused() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> builder().template(RECEIPT, "Receipt", RECEIPT_TABLE.asHexText()))
                .withMessageContaining("outermost");
    }

    @Test
    void test_builder_unsupportedCodePage_isRefused() {
        assertThatIllegalArgumentException().isThrownBy(() -> builder().charset(StandardCharsets.UTF_8));
        assertThatIllegalArgumentException().isThrownBy(() -> ORDER_TABLE.withCharset(StandardCharsets.UTF_16));
    }

    @Test
    void test_builder_censorWithoutATag_isRefused() {
        assertThatIllegalStateException().isThrownBy(() -> builder().censor(FieldSensitivity.none()));
    }

    @Test
    void test_builder_usedAfterBuild_doesNotChangeTheTable() {
        BerTlvTable.Builder<Order> builder = builder().bytes(ORDER_STATE, "State");
        BerTlvTable<Order> table = builder.build();
        builder.censor(FieldSensitivity.none());
        byte[] wire = hex("DF01020A0B");

        assertThat(drawn(parsed(table, wire), wire)).doesNotContain("0A0B");
        assertThat(drawn(parsed(builder.build(), wire), wire)).contains("0A0B");
    }

    @Test
    void test_nullArguments_throwNullPointerException() {
        assertThatNullPointerException().isThrownBy(() -> BerTlvTable.builder(null));
        assertThatNullPointerException().isThrownBy(() -> builder().text(null, "A"));
        assertThatNullPointerException().isThrownBy(() -> builder().text(ORDER_NUMBER, null));
        assertThatNullPointerException().isThrownBy(() -> builder().template(RECEIPT, null, RECEIPT_TABLE));
        assertThatNullPointerException().isThrownBy(() -> builder().template(PARCEL, "A", null));
        assertThatNullPointerException().isThrownBy(() -> builder().text(ORDER_NUMBER, "A").censor(null));
        assertThatNullPointerException().isThrownBy(() -> builder().charset(null));
        assertThatNullPointerException().isThrownBy(() -> PARCEL_TABLE.withCharset(null));
        assertThatNullPointerException().isThrownBy(() -> PARCEL_TABLE.parse(null));
        assertThatNullPointerException().isThrownBy(() -> PARCEL_TABLE.serialize(null));
        assertThatNullPointerException().isThrownBy(() -> PARCEL_TABLE.childSpec((PacqBuf) null));
        assertThatNullPointerException().isThrownBy(() -> PARCEL_TABLE.childSpec((Message<Parcel>) null));
    }
}
