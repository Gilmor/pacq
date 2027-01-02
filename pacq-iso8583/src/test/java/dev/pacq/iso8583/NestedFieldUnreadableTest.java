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
import dev.pacq.ber.tlv.BerTlvTable;
import dev.pacq.core.FieldKey;
import dev.pacq.core.Message;
import dev.pacq.core.MessageBuilder;
import dev.pacq.core.PacqBuf;
import dev.pacq.core.PacqSpec;
import dev.pacq.core.ParseResult;
import dev.pacq.core.field.DataNode;
import dev.pacq.core.field.FieldNode;
import dev.pacq.core.field.Prefix;
import dev.pacq.core.field.PrefixKind;
import dev.pacq.core.field.StructureNode;
import dev.pacq.core.layer.Layer;
import dev.pacq.core.layer.Layers;
import dev.pacq.core.layer.ParseCtx;
import dev.pacq.core.layer.SerCtx;
import dev.pacq.core.outcome.SerializationError;
import dev.pacq.core.sensitivity.FieldSensitivity;
import dev.pacq.core.trace.Trace;
import dev.pacq.core.trace.TraceNode;
import dev.pacq.core.trace.UnknownBytes;
import dev.pacq.tlv.emv.EmvBerTlvSpec;
import dev.pacq.tlv.emv.EmvTags;
import dev.pacq.tlv.emv.EmvTemplates;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** {@link NestedField#keepUnreadable()}: a content that its format cannot read is one block of an invented dialect. */
class NestedFieldUnreadableTest {

    private enum Shop { MARKER }

    private enum Order { MARKER }

    private static final FieldKey<Shop, Message<Order>> ORDER = FieldKey.of(48);
    private static final FieldKey<Shop, Message<EmvBerTlvSpec>> CHIP = FieldKey.of(55);
    private static final FieldKey<Shop, String> AFTER = FieldKey.of(60);
    private static final FieldKey<Order, String> NUMBER = FieldKey.of("81");

    private static final BerTlvTable<Order> ORDERS = BerTlvTable.<Order>builder(Order.MARKER)
            .text(NUMBER, "Number").censor(FieldSensitivity.none())
            .build().asHexText();

    private static final HexFormat HEX = HexFormat.of().withUpperCase();

    /** The position of the first field: type and bitmap. */
    private static final int FIRST = 4 + 8;

    /** The position of the content of the first field behind a prefix of three digits. */
    private static final int CONTENT = FIRST + 3;

    /** A readable tag 95 and a tag 9F26 that announces 8 bytes and has 2. */
    private static final byte[] BROKEN = HEX.parseHex("95050000008000" + "9F2608" + "4111");

    private static NestedField<EmvBerTlvSpec> emv(int maxLength) {
        return NestedField.variable(3, maxLength, EmvBerTlvSpec::childSpec, EmvBerTlvSpec::childSpec);
    }

    private static FieldTable<Shop> table(NestedField<EmvBerTlvSpec> chip, FieldSensitivity sensitivity) {
        return FieldTable.<Shop>builder(Shop.MARKER)
                .field(ORDER, "Order",
                        NestedField.variable(3, 999, ORDERS::childSpec, ORDERS::childSpec).keepUnreadable())
                .censor(FieldSensitivity.none())
                .field(CHIP, "Chip data", chip).censor(sensitivity)
                .field(AFTER, "After", TextField.fixed(2)).censor(FieldSensitivity.none())
                .build();
    }

    private static FieldTable<Shop> table() {
        return table(emv(999).keepUnreadable(), FieldSensitivity.none());
    }

    /** One field on the wire, its prefix included. */
    private record Part(int field, byte[] bytes) {
    }

    private static Part prefixed(int field, byte[] content) {
        return new Part(field, join(ascii(String.format(Locale.ROOT, "%03d", content.length)), content));
    }

    private static Part after() {
        return new Part(60, ascii("ZZ"));
    }

    private static byte[] wire(Part... parts) {
        byte[] bitmap = new byte[8];
        byte[] fields = new byte[0];
        for (Part part : parts) {
            bitmap[(part.field() - 1) / 8] |= (byte) (0x80 >> ((part.field() - 1) % 8));
            fields = join(fields, part.bytes());
        }
        return join(ascii("0200"), bitmap, fields);
    }

    private static byte[] join(byte[]... parts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] part : parts) {
            out.writeBytes(part);
        }
        return out.toByteArray();
    }

    private static byte[] ascii(String text) {
        return text.getBytes(StandardCharsets.US_ASCII);
    }

    private static FieldNode field(ParseResult<?> result, int number) {
        String id = Integer.toString(number);
        return result.rootNode().children().find(node -> node.id().exists(each -> each.asText().equals(id))).get();
    }

    private static byte[] block(Message<?> nested) {
        return (byte[]) nested.navigate(NestedField.UNREADABLE.id()).get();
    }

    /** Asserts that the field is one DATA child over exactly the content, and that the message has its bytes. */
    private static void assertBlock(ParseResult<Shop> result, int number, int offset, byte[] content) {
        assertThat(result.isSuccess()).as("%s", result.error()).isTrue();
        FieldNode field = field(result, number);
        assertThat(field).isInstanceOf(StructureNode.class);
        assertThat(field.endExclusive()).isEqualTo(offset + content.length);
        assertThat(field.children()).hasSize(1);
        FieldNode block = field.children().head();
        assertThat(block).isInstanceOf(DataNode.class);
        assertThat(block.id().get()).isEqualTo(NestedField.UNREADABLE.id());
        assertThat(block.name()).contains("Unreadable content");
        assertThat(block.offset()).isEqualTo(offset);
        assertThat(block.length()).isEqualTo(content.length);
        assertThat(block.prefixes()).isEmpty();
        assertThat(block.children()).isEmpty();
        Message<?> nested = (Message<?>) result.message().get().navigate(field.id().get()).get();
        assertThat(nested.fieldIds()).containsExactly(NestedField.UNREADABLE.id());
        assertThat(block(nested)).isEqualTo(content);
    }

    // --- reading -----------------------------------------------------------------------------

    @Test
    void test_unreadable_key_hasItsDocumentedId() {
        assertThat(NestedField.UNREADABLE.id().asText()).isEqualTo("UNREADABLE");
    }

    @Test
    void test_parse_brokenEmv_isOneBlockAndTheNextFieldIsRead() {
        byte[] wire = wire(prefixed(55, BROKEN), after());
        PacqBuf source = PacqBuf.wrap(wire);

        ParseResult<Shop> result = table().parse(source);

        assertBlock(result, 55, CONTENT, BROKEN);
        Iso8583Checks.assertCoversEachByteOnce(result, source, 0, "broken EMV");
        FieldNode chip = field(result, 55);
        assertThat(chip.offset()).isEqualTo(FIRST);
        assertThat(chip.name()).contains("Chip data");
        assertThat(chip.prefixes().asJava()).containsExactly(new Prefix(PrefixKind.LENGTH, FIRST, 3));
        assertThat(field(result, 60).offset()).isEqualTo(CONTENT + BROKEN.length);
        assertThat(result.message().get().get(AFTER).get()).isEqualTo("ZZ");
        assertThat(result.message().get().get(CHIP).get().get(NestedField.UNREADABLE).get()).isEqualTo(BROKEN);
        assertThat(table().serialize(result.message().get()).get()).isEqualTo(wire);
    }

    @Test
    void test_parse_fromTheReaderIndex_hasTheAbsoluteOffset() {
        byte[] wire = join(new byte[5], wire(prefixed(55, BROKEN), after()));
        PacqBuf source = PacqBuf.wrap(wire);
        source.readerIndex(5);

        ParseResult<Shop> result = table().parse(source);

        assertBlock(result, 55, 5 + CONTENT, BROKEN);
        Iso8583Checks.assertCoversEachByteOnce(result, source, 5, "shifted");
    }

    /** A bad character in the middle, at the last byte, in a template, and a character missing at the end. */
    @ParameterizedTest
    @ValueSource(strings = {"81023?32" + "810133", "8102343?", "810134" + "E30482021?34", "8102343", "8102"})
    void test_parse_brokenHexTable_isOneBlock(String content) {
        byte[] wire = wire(prefixed(48, ascii(content)), after());
        PacqBuf source = PacqBuf.wrap(wire);

        ParseResult<Shop> result = table().parse(source);

        assertBlock(result, 48, CONTENT, ascii(content));
        Iso8583Checks.assertCoversEachByteOnce(result, source, 0, content);
        assertThat(result.message().get().get(AFTER).get()).isEqualTo("ZZ");
        assertThat(table().serialize(result.message().get()).get()).isEqualTo(wire);
    }

    /** A tag cut in its name, in its length and in its value, each at the last byte, and one inside a template. */
    @ParameterizedTest
    @ValueSource(strings = {"95050000008000" + "9F", "95050000008000" + "9C", "95050000008000" + "9C02" + "20",
            "7009" + "95050000008000" + "9C01"})
    void test_parse_emvBrokenAtTheLastByte_isOneBlock(String content) {
        byte[] wire = wire(prefixed(55, HEX.parseHex(content)), after());

        ParseResult<Shop> result = table().parse(PacqBuf.wrap(wire));

        assertBlock(result, 55, CONTENT, HEX.parseHex(content));
        assertThat(result.message().get().get(AFTER).get()).isEqualTo("ZZ");
        assertThat(table().serialize(result.message().get()).get()).isEqualTo(wire);
    }

    @Test
    void test_parse_contentCutAtEveryByte_isReadOrABlockAndWrittenWithTheSameBytes() {
        byte[] whole = HEX.parseHex("9C0120" + "700A" + "5A085413330089010434");
        int blocks = 0;
        for (int length = 0; length <= whole.length; length++) {
            byte[] content = Arrays.copyOf(whole, length);
            byte[] wire = wire(prefixed(55, content), after());
            PacqBuf source = PacqBuf.wrap(wire);

            ParseResult<Shop> result = table().parse(source);

            if (length == 0 || length == 3 || length == whole.length) {
                assertThat(result.message().get().get(CHIP).get().get(NestedField.UNREADABLE)).isEmpty();
            } else {
                assertBlock(result, 55, CONTENT, content);
                blocks++;
            }
            assertThat(result.message().get().get(AFTER).get()).isEqualTo("ZZ");
            assertThat(Iso8583Checks.everythingPrinted(result, source)).doesNotContain("5413").doesNotContain("0434");
            assertThat(table().serialize(result.message().get()).get()).isEqualTo(wire);
        }
        assertThat(blocks).isEqualTo(whole.length + 1 - 3);
    }

    @Test
    void test_parse_readableContent_isTheSameAsWithoutTheOption() {
        byte[] wire = wire(prefixed(55, HEX.parseHex("9C0120" + "700A" + "5A085413330089010434")), after());
        PacqBuf kept = PacqBuf.wrap(wire);
        PacqBuf plain = PacqBuf.wrap(wire);

        ParseResult<Shop> result = table().parse(kept);

        assertThat(Trace.of(result, kept))
                .isEqualTo(Trace.of(table(emv(999), FieldSensitivity.none()).parse(plain), plain));
        Message<EmvBerTlvSpec> chip = result.message().get().get(CHIP).get();
        assertThat(chip.get(EmvTags.TAG_9C_TRANSACTION_TYPE).get()).isEqualTo(new byte[] {0x20});
        assertThat(chip.fieldIds()).hasSize(2);
    }

    @Test
    void test_parse_emptyContent_isAnEmptyMessageAndNotABlock() {
        byte[] wire = wire(prefixed(48, new byte[0]), prefixed(55, new byte[0]), after());

        ParseResult<Shop> result = table().parse(PacqBuf.wrap(wire));

        assertThat(result.message().get().get(ORDER).get().fieldIds()).isEmpty();
        assertThat(result.message().get().get(CHIP).get().fieldIds()).isEmpty();
        assertThat(field(result, 55).children()).isEmpty();
        assertThat(table().serialize(result.message().get()).get()).isEqualTo(wire);
    }

    @Test
    void test_parse_emptyContentThatItsFormatRefuses_isAnEmptyBlock() {
        PacqSpec<EmvBerTlvSpec> oneByte = PacqSpec.builder(EmvBerTlvSpec.marker())
                .withField(FieldKey.<EmvBerTlvSpec, byte[]>of("ONE"), Layers.fixedBytes(1)).build();
        FieldTable<Shop> table = table(
                NestedField.variable(3, 9, content -> oneByte, message -> oneByte).keepUnreadable(),
                FieldSensitivity.none());
        byte[] wire = wire(prefixed(55, new byte[0]), after());

        ParseResult<Shop> result = table.parse(PacqBuf.wrap(wire));

        assertBlock(result, 55, CONTENT, new byte[0]);
        assertThat(table.serialize(result.message().get()).get()).isEqualTo(wire);
    }

    @Test
    void test_parse_twoUnreadableFields_areTwoBlocks() {
        byte[] order = ascii("8105" + "34");
        byte[] wire = wire(prefixed(48, order), prefixed(55, BROKEN), after());
        PacqBuf source = PacqBuf.wrap(wire);

        ParseResult<Shop> result = table().parse(source);

        assertBlock(result, 48, CONTENT, order);
        assertBlock(result, 55, CONTENT + order.length + 3, BROKEN);
        Iso8583Checks.assertCoversEachByteOnce(result, source, 0, "two blocks");
        assertThat(result.message().get().get(AFTER).get()).isEqualTo("ZZ");
        assertThat(table().serialize(result.message().get()).get()).isEqualTo(wire);
    }

    // --- length of the field -----------------------------------------------------------------

    @Test
    void test_parse_fixedLength_keepsTheBlockAndItsLength() {
        FieldTable<Shop> table = table(NestedField.fixed(BROKEN.length, EmvBerTlvSpec::childSpec,
                EmvBerTlvSpec::childSpec).keepUnreadable(), FieldSensitivity.none());
        byte[] wire = wire(new Part(55, BROKEN), after());

        ParseResult<Shop> result = table.parse(PacqBuf.wrap(wire));

        assertBlock(result, 55, FIRST, BROKEN);
        assertThat(field(result, 55).prefixes()).isEmpty();
        assertThat(result.message().get().get(AFTER).get()).isEqualTo("ZZ");
        assertThat(table.serialize(result.message().get()).get()).isEqualTo(wire);
        for (int length : new int[] {BROKEN.length - 1, BROKEN.length + 1}) {
            Outcome<byte[]> refused = table.serialize(result.message().get()
                    .withFieldTransform(CHIP, chip -> chip.with(NestedField.UNREADABLE, new byte[length])));
            assertThat(refused.causeOption().get().message()).contains("field 55 (Chip data)")
                    .contains("got " + length);
        }
        ParseResult<Shop> cut = table.parse(PacqBuf.wrap(wire(new Part(55, Arrays.copyOf(BROKEN, 11)))));
        assertThat(cut.error().get().byteOffset()).isEqualTo(FIRST);
        assertThat(cut.error().get().message()).contains("field 55 (Chip data)");
    }

    @Test
    void test_maxLength_holdsForTheBlockOnBothSides() {
        FieldTable<Shop> table = table(emv(BROKEN.length).keepUnreadable(), FieldSensitivity.none());
        byte[] wire = wire(prefixed(55, BROKEN), after());
        byte[] longer = Arrays.copyOf(BROKEN, BROKEN.length + 1);

        ParseResult<Shop> atTheLimit = table.parse(PacqBuf.wrap(wire));
        ParseResult<Shop> tooLong = table.parse(PacqBuf.wrap(wire(prefixed(55, longer), after())));
        Outcome<byte[]> refused = table.serialize(atTheLimit.message().get()
                .withFieldTransform(CHIP, chip -> chip.with(NestedField.UNREADABLE, longer)));

        assertBlock(atTheLimit, 55, CONTENT, BROKEN);
        assertThat(table.serialize(atTheLimit.message().get()).get()).isEqualTo(wire);
        assertThat(tooLong.error().get().byteOffset()).isEqualTo(FIRST);
        assertThat(refused.causeOption().get().message()).contains("field 55 (Chip data)").contains("13").contains("12")
                .doesNotContain("4111");
    }

    @Test
    void test_parse_wrongOrCutLength_stillFails() {
        record Case(byte[] field, int offset) {
        }
        for (Case each : List.of(new Case(ascii(""), FIRST), new Case(ascii("01"), FIRST),
                new Case(join(ascii("0X2"), BROKEN), FIRST + 1), new Case(join(ascii("013"), BROKEN), CONTENT))) {
            PacqBuf source = PacqBuf.wrap(wire(new Part(55, each.field())));

            ParseResult<Shop> result = table().parse(source);

            assertThat(result.isFailure()).isTrue();
            assertThat(result.error().get().byteOffset()).isEqualTo(each.offset());
            assertThat(result.error().get().message()).contains("field 55 (Chip data)");
            Iso8583Checks.assertCoversEachByteOnce(result, source, 0, "offset " + each.offset());
            assertThat(Iso8583Checks.everythingPrinted(result, source)).doesNotContain("UNREADABLE");
        }
    }

    @Test
    void test_keepUnreadable_doesNotChangeTheFormItIsCalledOn() {
        NestedField<EmvBerTlvSpec> plain = emv(999);
        NestedField<EmvBerTlvSpec> kept = plain.keepUnreadable();
        byte[] wire = wire(prefixed(55, BROKEN), after());

        ParseResult<Shop> failed = table(plain, FieldSensitivity.none()).parse(PacqBuf.wrap(wire));

        assertThat(kept).isNotSameAs(plain);
        assertThat(failed.isFailure()).isTrue();
        assertThat(failed.error().get().byteOffset()).isEqualTo(CONTENT);
        assertThat(failed.error().get().deepest().byteOffset()).isEqualTo(CONTENT + 7 + 3);
        assertBlock(table(kept.keepUnreadable(), FieldSensitivity.none()).parse(PacqBuf.wrap(wire)),
                55, CONTENT, BROKEN);
    }

    // --- nesting -----------------------------------------------------------------------------

    /** {@code levels} EMV templates inside each other around tag 9C. */
    private static byte[] templates(int levels) {
        Message<EmvBerTlvSpec> message = MessageBuilder.forSpec(EmvBerTlvSpec.marker())
                .withField(EmvTags.TAG_9C_TRANSACTION_TYPE, new byte[] {0x20}).build();
        for (int level = 0; level < levels; level++) {
            message = MessageBuilder.forSpec(EmvBerTlvSpec.marker())
                    .withField(EmvTemplates.TAG_70_RESPONSE_MESSAGE_TEMPLATE, message).build();
        }
        return EmvBerTlvSpec.serialize(message).get();
    }

    @Test
    void test_nesting_contentReadableAloneButNotInTheField_isABlock() {
        byte[] fits = wire(prefixed(55, templates(98)), after());
        byte[] tooDeep = templates(99);
        byte[] wire = wire(prefixed(55, tooDeep), after());

        ParseResult<Shop> read = table().parse(PacqBuf.wrap(fits));
        ParseResult<Shop> kept = table().parse(PacqBuf.wrap(wire));

        assertThat(EmvBerTlvSpec.parse(PacqBuf.wrap(tooDeep)).isSuccess()).isTrue();
        assertThat(read.message().get().get(CHIP).get().get(NestedField.UNREADABLE)).isEmpty();
        assertThat(table().serialize(read.message().get()).get()).isEqualTo(fits);
        assertBlock(kept, 55, CONTENT, tooDeep);
        assertThat(kept.message().get().get(AFTER).get()).isEqualTo("ZZ");
        assertThat(table().serialize(kept.message().get()).get()).isEqualTo(wire);
    }

    @Test
    void test_nesting_deepHostileContent_isABlock() {
        byte[] hostile = HEX.parseHex("9C0120");
        for (int level = 0; level < 250; level++) {
            String length = hostile.length < 0x80 ? "%02X" : hostile.length <= 0xFF ? "81%02X" : "82%04X";
            hostile = join(HEX.parseHex("70" + String.format(Locale.ROOT, length, hostile.length)), hostile);
        }

        assertThat(EmvBerTlvSpec.parse(PacqBuf.wrap(hostile)).error().get().deepest().expected())
                .isEqualTo("RECURSION_LIMIT_EXCEEDED");
        assertBlock(table().parse(PacqBuf.wrap(wire(prefixed(55, hostile), after()))), 55, CONTENT, hostile);
    }

    /** Reads and writes all remaining bytes as a message of a table. */
    private record TableLayer(FieldTable<Shop> table) implements Layer<PacqBuf, Message<Shop>> {

        @Override
        public Outcome<Message<Shop>> parse(PacqBuf input, ParseCtx ctx) {
            ParseResult<Shop> result = table.parse(PacqBuf.wrap(input.readBytes(input.readableBytes())));
            return result.isSuccess()
                    ? Outcome.success(result.message().get())
                    : Outcome.failure(result.error().get());
        }

        @Override
        public Outcome<PacqBuf> serialize(Message<Shop> value, SerCtx ctx) {
            return table.serialize(value).map(PacqBuf::wrap);
        }
    }

    /**
     * A whole message in a field of another one. Its table starts at level 1 again, for the block as for the
     * message itself, and a block of the inner message does not make one of the outer field.
     */
    @Test
    void test_nesting_messageInAMessage_keepsTheBlockOfTheInnermostFieldThatCannotBeRead() {
        FieldKey<Order, Message<Shop>> inner = FieldKey.of("INNER");
        PacqSpec<Order> format = PacqSpec.builder(Order.MARKER)
                .withField(inner, new TableLayer(table())).censor(FieldSensitivity.hidden()).build();
        FieldTable<Shop> outer = FieldTable.<Shop>builder(Shop.MARKER)
                .field(ORDER, "Order", NestedField.<Order>variable(3, 999, content -> format, message -> format)
                        .keepUnreadable())
                .field(AFTER, "After", TextField.fixed(2)).censor(FieldSensitivity.none())
                .build();
        for (byte[] chip : List.of(BROKEN, templates(99))) {
            byte[] wire = wire(prefixed(48, wire(prefixed(55, chip), after())), after());

            ParseResult<Shop> result = outer.parse(PacqBuf.wrap(wire));

            Message<Order> order = result.message().get().get(ORDER).get();
            assertThat(order.get(NestedField.UNREADABLE)).isEmpty();
            assertThat(block(order.get(inner).get().get(CHIP).get())).isEqualTo(chip);
            assertThat(order.get(inner).get().get(AFTER).get()).isEqualTo("ZZ");
            assertThat(outer.serialize(result.message().get()).get()).isEqualTo(wire);
        }
        byte[] cutInner = wire(new Part(55, join(ascii("013"), BROKEN)));
        byte[] wire = wire(prefixed(48, cutInner), after());

        ParseResult<Shop> result = outer.parse(PacqBuf.wrap(wire));

        assertBlock(result, 48, CONTENT, cutInner);
        assertThat(outer.serialize(result.message().get()).get()).isEqualTo(wire);
    }

    // --- sensitivity and leaks ---------------------------------------------------------------

    /** What the tree and both modes of the trace show for the block of field 55. */
    private static void assertShown(FieldTable<Shop> table, String expected) {
        PacqBuf source = PacqBuf.wrap(wire(prefixed(55, BROKEN), after()));
        ParseResult<Shop> result = table.parse(source);

        assertBlock(result, 55, CONTENT, BROKEN);
        assertThat(field(result, 55).children().head().displayValue(source)).isEqualTo(expected);
        for (UnknownBytes mode : UnknownBytes.values()) {
            TraceNode chip = Trace.of(result, source, mode).root().children()
                    .find(node -> node.offset() == FIRST).get();
            assertThat(chip.displayValue()).isEmpty();
            assertThat(chip.children().map(TraceNode::displayValue).asJava()).containsExactly(expected);
        }
    }

    @Test
    void test_sensitivity_noneAndMasked_showStars() {
        String stars = "*".repeat(BROKEN.length);
        assertShown(table(emv(999).keepUnreadable(), FieldSensitivity.none()), stars);
        assertShown(table(emv(999).keepUnreadable(), FieldSensitivity.masked()), stars);
        assertShown(FieldTable.<Shop>builder(Shop.MARKER)
                .field(CHIP, "Chip data", emv(999).keepUnreadable())
                .field(AFTER, "After", TextField.fixed(2)).build(), stars);
    }

    @Test
    void test_sensitivity_hidden_staysHidden() {
        assertShown(table(emv(999).keepUnreadable(), FieldSensitivity.hidden()), "[hidden]");
    }

    @Test
    void test_sensitivity_custom_hidesTheBlockAndDoesNotGetItsBytes() {
        AtomicInteger calls = new AtomicInteger();
        FieldTable<Shop> table = table(emv(999).keepUnreadable(), FieldSensitivity.custom(bytes -> {
            calls.incrementAndGet();
            return bytes;
        }));

        assertShown(table, "[hidden]");

        assertThat(calls).hasValue(0);
        PacqBuf readable = PacqBuf.wrap(wire(prefixed(55, HEX.parseHex("9C0120"))));
        assertThat(Trace.of(table.parse(readable), readable).root().children().last().children().head().displayValue())
                .isEqualTo("20");
        assertThat(calls).hasPositiveValue();
    }

    @Test
    void test_leak_cardNumberInABlock_isNowhereInWhatIsPrinted() {
        byte[] chip = HEX.parseHex("5A085413330089010434" + "C10A" + "4111111111111111");
        byte[] order = ascii("8110" + HEX.formatHex(ascii("4111111111111111")) + "5413330089010434" + "?");
        PacqBuf source = PacqBuf.wrap(wire(prefixed(48, order), prefixed(55, chip), after()));
        for (FieldSensitivity sensitivity : List.of(FieldSensitivity.none(), FieldSensitivity.masked(),
                FieldSensitivity.hidden(), FieldSensitivity.custom(bytes -> bytes))) {
            ParseResult<Shop> result = table(emv(999).keepUnreadable(), sensitivity).parse(source);
            source.readerIndex(0);

            assertBlock(result, 48, CONTENT, order);
            assertBlock(result, 55, CONTENT + order.length + 3, chip);
            String printed = Iso8583Checks.everythingPrinted(result, source)
                    + Iso8583Checks.printed(Iso8583Checks.assertBothModes(result, source, "blocks"));
            assertThat(printed).contains("UNREADABLE").doesNotContain("5413").doesNotContain("4111")
                    .doesNotContain("0434").doesNotContain("3431").doesNotContain("3534");
        }
    }

    // --- writing -----------------------------------------------------------------------------

    private static Message<EmvBerTlvSpec> blockOf(byte[] content) {
        return MessageBuilder.forSpec(EmvBerTlvSpec.marker()).withField(NestedField.UNREADABLE, content).build();
    }

    private static Message<Shop> request(Message<EmvBerTlvSpec> chip) {
        return table().message("0200").withField(CHIP, chip).withField(AFTER, "ZZ").build();
    }

    @Test
    void test_serialize_onlyUnreadable_writesItsBytesWithoutTheFunctionForWriting() {
        NestedField<EmvBerTlvSpec> form = NestedField.<EmvBerTlvSpec>variable(3, 999, EmvBerTlvSpec::childSpec,
                message -> {
                    throw new IllegalStateException("not for a block");
                }).keepUnreadable();

        byte[] written = table(form, FieldSensitivity.none()).serialize(request(blockOf(BROKEN))).get();

        assertThat(written).isEqualTo(wire(prefixed(55, BROKEN), after()));
    }

    @Test
    void test_serialize_afterAnotherFieldChanged_keepsTheBlock() {
        byte[] changed = wire(prefixed(48, ascii("81023939")), prefixed(55, BROKEN), new Part(60, ascii("YY")));

        Message<Shop> message = table()
                .parse(PacqBuf.wrap(wire(prefixed(48, ascii("81023432")), prefixed(55, BROKEN), after())))
                .message().get()
                .with(AFTER, "YY")
                .withFieldTransform(ORDER, order -> order.with(NUMBER, "99"));
        byte[] written = table().serialize(message).get();
        ParseResult<Shop> again = table().parse(PacqBuf.wrap(written));

        assertThat(written).isEqualTo(changed);
        assertBlock(again, 55, CONTENT + 8 + 3, BROKEN);
        assertThat(again.message().get().get(ORDER).get().get(NUMBER).get()).isEqualTo("99");
        assertThat(again.message().get().get(AFTER).get()).isEqualTo("YY");
    }

    @Test
    void test_serialize_unreadableReplacedByAReadableMessage_isWrittenByItsFormat() {
        Message<Shop> message = table().parse(PacqBuf.wrap(wire(prefixed(55, BROKEN), after()))).message().get()
                .withFieldTransform(CHIP, chip -> chip.with(EmvTags.TAG_9C_TRANSACTION_TYPE, new byte[] {0x20})
                        .without(NestedField.UNREADABLE));

        assertThat(table().serialize(message).get()).isEqualTo(wire(prefixed(55, HEX.parseHex("9C0120")), after()));
    }

    /** Asserts the refusal of field 55 and that no text of it has the card number. */
    private static SerializationError assertRefused(Outcome<byte[]> outcome) {
        assertThat(outcome.isFailure()).isTrue();
        SerializationError error = (SerializationError) outcome.causeOption().get();
        assertThat(error.message()).contains("field 55 (Chip data)");
        assertThat(error.toString() + error.causes()).doesNotContain("4111").doesNotContain("65, 17")
                .doesNotContain("[B@");
        return error;
    }

    @Test
    void test_serialize_unreadableWithAnotherField_isRefusedWithoutAValue() {
        byte[] content = HEX.parseHex("4111111111111111");
        Message<EmvBerTlvSpec> after = blockOf(content).with(EmvTags.TAG_9C_TRANSACTION_TYPE, new byte[] {0x20});
        Message<EmvBerTlvSpec> before = MessageBuilder.forSpec(EmvBerTlvSpec.marker())
                .withField(EmvTags.TAG_9C_TRANSACTION_TYPE, new byte[] {0x20})
                .withField(NestedField.UNREADABLE, content).build();
        Message<EmvBerTlvSpec> twice = blockOf(content).with(NestedField.UNREADABLE.occurrence(2), content);

        for (Message<EmvBerTlvSpec> chip : List.of(after, before, twice)) {
            assertThat(assertRefused(table().serialize(request(chip))).message())
                    .contains("UNREADABLE must be the only field").contains("got 2 fields");
        }
    }

    @Test
    void test_serialize_otherTypeUnderTheSameId_isRefusedWithoutAValue() {
        Message<EmvBerTlvSpec> text = MessageBuilder.forSpec(EmvBerTlvSpec.marker())
                .withField(FieldKey.<EmvBerTlvSpec, String>of("UNREADABLE"), "4111111111111111").build();

        assertThat(assertRefused(table().serialize(request(text))).message()).contains("byte[]");
    }

    @Test
    void test_serialize_withoutTheOption_isRefusedByTheNestedFormat() {
        FieldTable<Shop> plain = FieldTable.<Shop>builder(Shop.MARKER)
                .field(ORDER, "Order", NestedField.variable(3, 999, ORDERS::childSpec, ORDERS::childSpec))
                .field(CHIP, "Chip data", emv(999))
                .field(AFTER, "After", TextField.fixed(2))
                .build();
        byte[] content = HEX.parseHex("4111111111111111");
        Message<Order> order = ORDERS.message().withField(NestedField.UNREADABLE, content).build();

        SerializationError chip = assertRefused(plain.serialize(request(blockOf(content))));
        SerializationError refusedOrder = (SerializationError) plain
                .serialize(plain.message("0200").withField(ORDER, order).build()).causeOption().get();

        assertThat(chip.causes().head()).isEqualTo(EmvBerTlvSpec.serialize(blockOf(content)).causeOption().get());
        assertThat(refusedOrder.causes().head()).isEqualTo(ORDERS.serialize(order).causeOption().get());
        assertThat(refusedOrder.toString()).contains("field 48 (Order)").doesNotContain("4111");
    }

    // --- exceptions of the caller's code -----------------------------------------------------

    @Test
    void test_exceptionOfAFunctionOrALayer_passesThrough() {
        IllegalStateException thrown = new IllegalStateException("from the caller");
        NestedField<EmvBerTlvSpec> function = NestedField.variable(3, 999, content -> {
            throw thrown;
        }, message -> {
            throw thrown;
        });
        Layer<PacqBuf, byte[]> throwing = new Layer<>() {
            @Override
            public Outcome<byte[]> parse(PacqBuf input, ParseCtx ctx) {
                throw thrown;
            }

            @Override
            public Outcome<PacqBuf> serialize(byte[] value, SerCtx ctx) {
                throw thrown;
            }
        };
        PacqSpec<EmvBerTlvSpec> spec = PacqSpec.builder(EmvBerTlvSpec.marker())
                .withField(FieldKey.<EmvBerTlvSpec, byte[]>of("ONE"), throwing).build();
        NestedField<EmvBerTlvSpec> layer = NestedField.variable(3, 999, content -> spec, message -> spec);
        Message<EmvBerTlvSpec> one = MessageBuilder.forSpec(EmvBerTlvSpec.marker())
                .withField(FieldKey.<EmvBerTlvSpec, byte[]>of("ONE"), new byte[1]).build();

        for (NestedField<EmvBerTlvSpec> form : List.of(function, layer)) {
            FieldTable<Shop> table = table(form.keepUnreadable(), FieldSensitivity.none());
            assertThatThrownBy(() -> table.parse(PacqBuf.wrap(wire(prefixed(55, BROKEN))))).isSameAs(thrown);
            assertThatThrownBy(() -> table.serialize(request(one))).isSameAs(thrown);
        }
        FieldTable<Shop> returnsNull = table(NestedField.<EmvBerTlvSpec>variable(3, 999, content -> null,
                message -> null).keepUnreadable(), FieldSensitivity.none());
        assertThatThrownBy(() -> returnsNull.parse(PacqBuf.wrap(wire(prefixed(55, BROKEN)))))
                .isInstanceOf(NullPointerException.class).hasMessageContaining("forReading");
    }
}
