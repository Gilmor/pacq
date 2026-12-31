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

import cz.gil.outcome.Outcome;
import dev.pacq.core.FieldId;
import dev.pacq.core.FieldKey;
import dev.pacq.core.Message;
import dev.pacq.core.MessageBuilder;
import dev.pacq.core.PacqBuf;
import dev.pacq.core.ParseResult;
import dev.pacq.core.field.FieldNode;
import dev.pacq.core.field.PrefixKind;
import dev.pacq.core.outcome.SerializationError;
import org.junit.jupiter.api.Test;

import java.util.HexFormat;

import static org.assertj.core.api.Assertions.assertThat;

/** Repeated tags, the prefixes of an item, and which messages can be written. */
class EmvRepeatedTagTest {

    private static final HexFormat HEX = HexFormat.of().withUpperCase();
    private static final FieldKey<EmvBerTlvSpec, Message<EmvBerTlvSpec>> TAG_61 = FieldKey.of("61");
    private static final FieldKey<EmvBerTlvSpec, byte[]> TAG_4F = FieldKey.of("4F");

    private static ParseResult<EmvBerTlvSpec> parse(String hex) {
        PacqBuf buf = PacqBuf.wrap(HEX.parseHex(hex));
        ParseResult<EmvBerTlvSpec> result = EmvBerTlvSpec.parse(buf);
        EmvChecks.assertCoversEachByteOnce(result, buf, 0, hex);
        return result;
    }

    /** Parses {@code hex} and asserts that it serializes to the same bytes. */
    private static Message<EmvBerTlvSpec> roundTrip(String hex) {
        ParseResult<EmvBerTlvSpec> result = parse(hex);
        assertThat(result.isSuccess()).as("%s: %s", hex, result.error()).isTrue();
        assertThat(HEX.formatHex(EmvBerTlvSpec.serialize(result.message().get()).get())).isEqualTo(hex);
        return result.message().get();
    }

    private static java.util.List<String> values(Message<EmvBerTlvSpec> message, FieldKey<EmvBerTlvSpec, byte[]> key) {
        return message.getAll(key).map(HEX::formatHex).asJava();
    }

    @Test
    void test_parse_repeatedPrimitiveTag_returnsEveryValueInWireOrder() {
        Message<EmvBerTlvSpec> message = roundTrip("4F02A001" + "4F02A002");

        assertThat(values(message, TAG_4F)).containsExactly("A001", "A002");
        assertThat(message.get(TAG_4F).get()).isEqualTo(HEX.parseHex("A001"));
        assertThat(message.get(TAG_4F.occurrence(2)).get()).isEqualTo(HEX.parseHex("A002"));
    }

    @Test
    void test_parse_repeatInFrontOfAnotherTag_keepsBoth() {
        Message<EmvBerTlvSpec> message = roundTrip("9A03250101" + "9A03250102" + "9C0100");

        assertThat(values(message, EmvTags.TAG_9A_TRANSACTION_DATE)).containsExactly("250101", "250102");
        assertThat(values(message, EmvTags.TAG_9C_TRANSACTION_TYPE)).containsExactly("00");
    }

    @Test
    void test_parse_repeatedTemplate_returnsEveryNestedMessage() {
        Message<EmvBerTlvSpec> message = roundTrip("6104" + "4F02A001" + "6104" + "4F02A002");

        assertThat(message.getAll(TAG_61).map(entry -> HEX.formatHex(entry.get(TAG_4F).get())).asJava())
                .containsExactly("A001", "A002");
    }

    @Test
    void test_parse_repeatInsideTemplateAndNotAdjacent_keepsWireOrder() {
        Message<EmvBerTlvSpec> message = roundTrip("700C" + "4F01AA" + "9C0101" + "4F01BB" + "4F01CC" + "4F01DD");

        Message<EmvBerTlvSpec> record = message.get(EmvTemplates.TAG_70_RESPONSE_MESSAGE_TEMPLATE).get();
        assertThat(values(record, TAG_4F)).containsExactly("AA", "BB", "CC");
        assertThat(values(message, TAG_4F)).containsExactly("DD");
        assertThat(record.fieldIds().map(FieldId::asText).asJava()).containsExactly("4F", "9C", "4F", "4F");
    }

    @Test
    void test_parse_repeatedSensitiveTags_returnEveryValueToTheCaller() {
        assertThat(values(roundTrip("5A021234" + "5A025678"), FieldKey.of("5A"))).containsExactly("1234", "5678");
        assertThat(values(roundTrip("57021234" + "57025678"), EmvTags.TAG_57_TRACK2_EQUIVALENT_DATA))
                .containsExactly("1234", "5678");
        assertThat(values(roundTrip("9F26021234" + "9F26025678"), EmvTags.TAG_9F26_APP_CRYPTOGRAM))
                .containsExactly("1234", "5678");
    }

    @Test
    void test_parse_items_areOneNodeEachWithTagAndLengthAsPrefixes() {
        ParseResult<EmvBerTlvSpec> result = parse("9F0206000000000100" + "6F8104" + "8402A001");

        FieldNode amount = result.rootNode().children().get(0);
        FieldNode template = result.rootNode().children().get(1);
        assertThat(result.rootNode().children()).hasSize(2);
        assertThat(amount.prefixes().map(part -> part.kind() + " " + part.offset() + "+" + part.length()).asJava())
                .containsExactly(PrefixKind.TAG + " 0+2", PrefixKind.LENGTH + " 2+1");
        assertThat(amount.valueOffset()).isEqualTo(3);
        assertThat(amount.valueLength()).isEqualTo(6);
        assertThat(template.prefixes().map(part -> part.kind() + " " + part.offset() + "+" + part.length()).asJava())
                .containsExactly(PrefixKind.TAG + " 9+1", PrefixKind.LENGTH + " 10+2");
        assertThat(template.children().map(node -> node.id().get().asText()).asJava()).containsExactly("84");
        assertThat(template.children().head().offset()).isEqualTo(12);
    }

    @Test
    void test_toString_manyRepeatedTags_growsWithTheirNumberOnly() {
        ParseResult<EmvBerTlvSpec> result = EmvBerTlvSpec.parse(PacqBuf.wrap(HEX.parseHex("4F01AA".repeat(2000))));

        assertThat(result.isSuccess()).isTrue();
        assertThat(result.toString().length()).isLessThan(2_000_000);
    }

    // --- writing -----------------------------------------------------------------------------

    @Test
    void test_serialize_handBuiltMessage_writesTheOrderOfTheBuilderCalls() {
        FieldKey<EmvBerTlvSpec, byte[]> vendorTag = FieldKey.of("DF01");
        Message<EmvBerTlvSpec> message = MessageBuilder.forSpec(EmvBerTlvSpec.marker())
                .withField(EmvTags.TAG_9C_TRANSACTION_TYPE, new byte[] {0})
                .withField(vendorTag, new byte[] {1})
                .withField(TAG_4F, new byte[] {2})
                .withField(TAG_4F.occurrence(2), new byte[] {3})
                .build();

        assertThat(HEX.formatHex(EmvBerTlvSpec.serialize(message).get())).isEqualTo("9C0100DF0101014F01024F0103");
    }

    @Test
    void test_serialize_tagAddedToParsedMessage_isWrittenLast() {
        Message<EmvBerTlvSpec> message = roundTrip("9C0100").with(TAG_4F, new byte[] {1});

        assertThat(HEX.formatHex(EmvBerTlvSpec.serialize(message).get())).isEqualTo("9C01004F0101");
    }

    private static <T> void assertRejected(FieldKey<EmvBerTlvSpec, T> key, T value) {
        Message<EmvBerTlvSpec> message =
                MessageBuilder.forSpec(EmvBerTlvSpec.marker()).withField(key, value).build();
        Message<EmvBerTlvSpec> outer = MessageBuilder.forSpec(EmvBerTlvSpec.marker())
                .withField(EmvTemplates.TAG_70_RESPONSE_MESSAGE_TEMPLATE, message).build();

        for (Message<EmvBerTlvSpec> written : java.util.List.of(message, outer)) {
            Outcome<byte[]> outcome = EmvBerTlvSpec.serialize(written);
            assertThat(outcome.isFailure()).as("%s", key).isTrue();
            assertThat(outcome.causeOption().get()).isInstanceOf(SerializationError.class);
            assertThat(outcome.causeOption().get().message()).contains(key.id().asText());
        }
    }

    @Test
    void test_serialize_fieldThatIsNoTlvItem_returnsErrorNamingIt() {
        for (String id : new String[] {"9", "9F", "9C9C", "9F99", "XY", "AMOUNT"}) {
            assertRejected(FieldKey.of(id), new byte[] {1});
        }
        assertRejected(FieldKey.of(82), new byte[] {1});
        assertRejected(FieldKey.of("9C"), "text");
        assertRejected(FieldKey.of("61"), new byte[] {1});
        assertRejected(FieldKey.of("9C"), roundTrip("9A03250101"));
    }

    // --- removal -----------------------------------------------------------------------------

    @Test
    void test_without_oneOfThreeRepeats_isNotWritten() {
        Message<EmvBerTlvSpec> message = roundTrip("4F01AA" + "9C0101" + "4F01BB" + "4F01CC");

        assertThat(HEX.formatHex(EmvBerTlvSpec.serialize(message.without(TAG_4F)).get()))
                .isEqualTo("9C0101" + "4F01BB" + "4F01CC");
        assertThat(HEX.formatHex(EmvBerTlvSpec.serialize(message.without(TAG_4F.occurrence(2))).get()))
                .isEqualTo("4F01AA" + "9C0101" + "4F01CC");
        assertThat(HEX.formatHex(EmvBerTlvSpec.serialize(message.without(TAG_4F.occurrence(3))).get()))
                .isEqualTo("4F01AA" + "9C0101" + "4F01BB");
        assertThat(HEX.formatHex(EmvBerTlvSpec.serialize(message.withoutAll(TAG_4F)).get())).isEqualTo("9C0101");
    }

    @Test
    void test_without_tagInATemplate_shortensTheTemplate() {
        Message<EmvBerTlvSpec> message = roundTrip("6107" + "4F02A001" + "9C0101");

        Message<EmvBerTlvSpec> changed = message.withFieldTransform(TAG_61, template -> template.without(TAG_4F));

        assertThat(HEX.formatHex(EmvBerTlvSpec.serialize(changed).get())).isEqualTo("6103" + "9C0101");
    }
}
