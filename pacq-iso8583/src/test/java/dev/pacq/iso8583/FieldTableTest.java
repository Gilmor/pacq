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

import dev.pacq.core.FieldKey;
import dev.pacq.core.PacqBuf;
import dev.pacq.core.ParseResult;
import dev.pacq.core.field.FieldNode;
import dev.pacq.core.field.Prefix;
import dev.pacq.core.field.PrefixKind;
import dev.pacq.core.field.UnknownNode;
import dev.pacq.core.sensitivity.FieldSensitivity;
import dev.pacq.core.trace.Trace;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The field table on a small invented dialect: declaration, reading, code pages and display. */
class FieldTableTest {

    private static final class Toy {
    }

    private static final Toy MARKER = new Toy();
    private static final Charset WINDOWS_1250 = Charset.forName("windows-1250");
    private static final Charset ISO_8859_15 = Charset.forName("ISO-8859-15");

    /** Bytes 8A E8 A4: other letters in every code page used here. */
    private static final String LETTERS = "\u008A\u00E8\u00A4";

    private static FieldTable.Builder<Toy> builder() {
        return FieldTable.<Toy>builder(MARKER)
                .field(43, "Name", TextField.variable(2, 40)).censor(FieldSensitivity.none())
                .field(3, "Code", TextField.fixed(3)).censor(FieldSensitivity.none())
                .field(44, "Own page", TextField.variable(2, 25).charset(ISO_8859_15)).censor(FieldSensitivity.none())
                .field(52, "Raw", BinaryField.fixed(2)).censor(FieldSensitivity.none())
                .field(60, "Forgotten", TextField.fixed(4))
                .field(61, "Fixed own page", TextField.fixed(3).charset(ISO_8859_15))
                .field(128, "Last", TextField.fixed(1)).censor(FieldSensitivity.hidden());
    }

    /** A message with these fields; one character is one byte. */
    private static PacqBuf message(Map<Integer, String> fields) {
        long primary = 0;
        long secondary = 0;
        for (int number : fields.keySet()) {
            if (number > 64) {
                secondary |= 1L << (128 - number);
            } else {
                primary |= 1L << (64 - number);
            }
        }
        StringBuilder wire = new StringBuilder("1200");
        append(wire, secondary == 0 ? primary : primary | Long.MIN_VALUE);
        if (secondary != 0) {
            append(wire, secondary);
        }
        new TreeMap<>(fields).values().forEach(wire::append);
        return PacqBuf.wrap(wire.toString().getBytes(StandardCharsets.ISO_8859_1));
    }

    private static void append(StringBuilder wire, long block) {
        for (int shift = 56; shift >= 0; shift -= 8) {
            wire.append((char) (block >>> shift & 0xFF));
        }
    }

    private static String text(ParseResult<Toy> result, int number) {
        return result.message().get().get(FieldKey.<Toy, String>of(number)).get();
    }

    private static FieldNode node(ParseResult<?> result, String id) {
        return result.rootNode().children().find(child -> child.id().exists(own -> own.asText().equals(id))).get();
    }

    private static String shown(ParseResult<?> result, PacqBuf source, String id) {
        return Trace.of(result, source).root().children().find(child -> child.fieldId().contains(id)).get()
                .displayValue();
    }

    @Test
    void test_parse_allFields_readsValuesNamesAndPositions() {
        PacqBuf source = message(Map.of(3, "0A1", 43, "05HELLO", 52, "\u0000\u00FF", 128, "Z"));

        ParseResult<Toy> result = builder().build().parse(source);

        assertThat(result.isSuccess()).isTrue();
        assertThat(result.message().get().get(FieldKey.<Toy, String>of("MTI")).get()).isEqualTo("1200");
        assertThat(result.message().get().get(FieldKey.<Toy, byte[]>of("BITMAP")).get()).hasSize(16);
        assertThat(result.message().get().get(FieldKey.<Toy, byte[]>of(52)).get()).containsExactly(0, 0xFF);
        assertThat(text(result, 3)).isEqualTo("0A1");
        assertThat(text(result, 43)).isEqualTo("HELLO");
        assertThat(text(result, 128)).isEqualTo("Z");
        FieldNode name = node(result, "43");
        assertThat(name.name()).contains("Name");
        assertThat(name.offset()).isEqualTo(4 + 16 + 3);
        assertThat(name.prefixes().asJava()).containsExactly(new Prefix(PrefixKind.LENGTH, name.offset(), 2));
        assertThat(result.rootNode().endExclusive()).isEqualTo(source.writerIndex());
    }

    @Test
    void test_parse_fromTheReaderIndex_readsTheSameMessage() {
        PacqBuf message = message(Map.of(3, "0A1"));
        byte[] shifted = new byte[message.writerIndex() + 5];
        System.arraycopy(message.getBytes(0, message.writerIndex()), 0, shifted, 5, message.writerIndex());
        PacqBuf source = PacqBuf.wrap(shifted);
        source.readerIndex(5);

        ParseResult<Toy> result = builder().build().parse(source);

        assertThat(text(result, 3)).isEqualTo("0A1");
        assertThat(node(result, "3").offset()).isEqualTo(5 + 4 + 8);
    }

    @Test
    void test_parse_undeclaredField_keepsTheFieldsBeforeIt() {
        ParseResult<Toy> result = builder().build().parse(message(Map.of(3, "0A1", 4, "000000000001", 43, "01X")));

        assertThat(result.isFailure()).isTrue();
        assertThat(result.error().get().observed()).endsWith("undeclared field 4");
        assertThat(result.error().get().byteOffset()).isEqualTo(4 + 8 + 3);
        assertThat(node(result, "3").length()).isEqualTo(3);
    }

    @Test
    void test_parse_bytesAfterTheLastField_areOneUnknownNodeAndTheParseSucceeds() {
        PacqBuf source = message(Map.of(3, "0A1rest"));

        ParseResult<Toy> result = builder().build().parse(source);

        assertThat(result.isSuccess()).isTrue();
        FieldNode rest = result.rootNode().children().last();
        assertThat(rest).isInstanceOf(UnknownNode.class);
        assertThat(rest.offset()).isEqualTo(4 + 8 + 3);
        assertThat(rest.length()).isEqualTo(4);
    }

    @Test
    void test_charset_ownOfTheFieldWinsThenTheTableThenIso88591() {
        PacqBuf source = message(Map.of(3, LETTERS, 43, "03" + LETTERS, 44, "03" + LETTERS, 61, LETTERS));
        String latin9 = new String(LETTERS.getBytes(StandardCharsets.ISO_8859_1), ISO_8859_15);
        String windows = new String(LETTERS.getBytes(StandardCharsets.ISO_8859_1), WINDOWS_1250);
        FieldTable<Toy> undeclared = builder().build();
        assertThat(latin9).isNotEqualTo(windows).isNotEqualTo(LETTERS);

        for (FieldTable<Toy> table : List.of(builder().charset(WINDOWS_1250).build(),
                undeclared.withCharset(WINDOWS_1250))) {
            ParseResult<Toy> result = table.parse(source.slice(0, source.writerIndex()));

            assertThat(text(result, 3)).isEqualTo(windows);
            assertThat(text(result, 43)).isEqualTo(windows);
            assertThat(text(result, 44)).isEqualTo(latin9);
            assertThat(text(result, 61)).isEqualTo(latin9);
        }
        ParseResult<Toy> result = undeclared.parse(source);
        assertThat(text(result, 43)).as("withCharset does not change the table").isEqualTo(LETTERS);
        assertThat(text(result, 44)).isEqualTo(latin9);
    }

    @Test
    void test_charset_byteOutsideTheCodePage_isTheReplacementCharacterAndItsBytesStay() {
        PacqBuf source = message(Map.of(43, "03A\u0081B"));

        ParseResult<Toy> result = builder().charset(WINDOWS_1250).build().parse(source);

        assertThat(text(result, 43)).isEqualTo("A\uFFFDB");
        assertThat(shown(result, source, "43")).isEqualTo("A\uFFFDB");
        assertThat(node(result, "43").rawValueBytes(source).getUnsignedByte(1)).isEqualTo((short) 0x81);
    }

    @Test
    void test_sensitivity_fieldWithoutCensor_isMasked() {
        PacqBuf source = message(Map.of(3, "0A1", 52, "\u0000\u00FF", 60, "1234", 128, "Z"));

        ParseResult<Toy> result = builder().build().parse(source);

        assertThat(shown(result, source, "3")).isEqualTo("0A1");
        assertThat(shown(result, source, "52")).isEqualTo("00FF");
        assertThat(shown(result, source, "60")).isEqualTo("****");
        assertThat(shown(result, source, "128")).doesNotContain("Z");
        assertThat(node(result, "60").sensitivity()).isEqualTo(FieldSensitivity.masked());
    }

    @Test
    void test_build_laterChangeOfTheBuilder_doesNotChangeTheTable() {
        FieldTable.Builder<Toy> builder = builder();
        FieldTable<Toy> table = builder.build();

        builder.field(5, "Later", TextField.fixed(1)).charset(WINDOWS_1250);

        assertThat(table.fieldNumbers()).containsExactly(3, 43, 44, 52, 60, 61, 128);
        assertThat(builder.build().fieldNumbers()).contains(5);
        assertThatThrownBy(() -> table.fieldNumbers().add(7)).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void test_declaration_wrongArgument_throwsBeforeTheFirstMessage() {
        TextField one = TextField.fixed(1);
        for (int number : new int[] {-1, 0, 1, 129}) {
            assertThatThrownBy(() -> builder().field(number, "x", one)).isInstanceOf(IllegalArgumentException.class);
        }
        assertThatThrownBy(() -> builder().field(3, "twice", one)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("field 3");
        assertThatThrownBy(() -> FieldTable.<Toy>builder(MARKER).censor(FieldSensitivity.none()))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> TextField.fixed(-1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> TextField.variable(0, 5)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> TextField.variable(2, 100)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> BinaryField.fixed(-1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> builder().charset(StandardCharsets.UTF_8))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> one.charset(StandardCharsets.UTF_8)).isInstanceOf(IllegalArgumentException.class);
        FieldTable<Toy> table = builder().build();
        assertThatThrownBy(() -> table.withCharset(StandardCharsets.UTF_16))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void test_nullArgument_throwsNullPointerException() {
        FieldTable<Toy> table = builder().build();
        List<ThrowingCallable> calls = List.of(() -> FieldTable.builder(null), () -> table.parse(null),
                () -> table.withCharset(null), () -> builder().charset(null), () -> builder().censor(null),
                () -> builder().field(5, null, TextField.fixed(1)), () -> builder().field(5, "x", null),
                () -> TextField.fixed(1).charset(null));

        for (ThrowingCallable call : calls) {
            assertThatThrownBy(call).isInstanceOf(NullPointerException.class);
        }
    }
}
