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
import dev.pacq.core.PacqBuf;
import dev.pacq.core.ParseResult;
import dev.pacq.core.field.FieldNode;
import dev.pacq.core.field.Prefix;
import dev.pacq.core.field.PrefixKind;
import dev.pacq.core.outcome.ParseError;
import dev.pacq.core.outcome.SerializationError;
import dev.pacq.core.sensitivity.FieldSensitivity;
import dev.pacq.core.trace.Trace;
import org.junit.jupiter.api.Test;

import java.util.HexFormat;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** {@link BcdField}: fixed vectors written by hand, both sides of each limit and the offset of each error. */
class BcdFieldTest {

    private static final class Toy {
    }

    private static final HexFormat HEX = HexFormat.of();
    private static final FieldKey<Toy, String> DIGITS = FieldKey.of(2);
    private static final FieldKey<Toy, String> BEHIND = FieldKey.of(3);

    /** Message type 0200 and the bitmap of fields 2 and 3. */
    private static final String HEADER = "30323030" + "6000000000000000";

    /** Where field 2 starts. */
    private static final int START = 12;

    /** One form, the bytes of the field and the value they stand for. */
    private record Vector(FieldForm<String> form, String wire, String value) {
    }

    /** One form, the bytes of the field and how far behind its start the error is. */
    private record Malformed(FieldForm<String> form, String wire, int offset) {
    }

    /** One form, a value it does not write and a part of the error. */
    private record Refused(FieldForm<String> form, String value, String reason) {
    }

    private static final List<Vector> VECTORS = List.of(
            new Vector(BcdField.fixed(0), "", ""),
            new Vector(BcdField.fixed(1), "07", "7"),
            new Vector(BcdField.fixed(2), "70", "70"),
            new Vector(BcdField.fixed(3), "0978", "978"),
            new Vector(BcdField.fixed(3), "0000", "000"),
            new Vector(BcdField.fixed(12), "000000012300", "000000012300"),
            new Vector(BcdField.variable(2, 19), "3030", ""),
            new Vector(BcdField.variable(2, 19), "3031" + "5f", "5"),
            new Vector(BcdField.variable(2, 19), "3031" + "50", "50"),
            new Vector(BcdField.variable(2, 19), "3033" + "12345f", "12345"),
            new Vector(BcdField.variable(2, 19), "3038" + "4111111111111111", "4111111111111111"),
            new Vector(BcdField.variable(2, 19), "3130" + "1234567890123456789f", "1234567890123456789"),
            new Vector(BcdField.variable(3, 4), "303032" + "0001", "0001"),
            new Vector(BcdField.variable(1, 0), "30", ""),
            new Vector(BcdField.track2(2, 37), "3030", ""),
            new Vector(BcdField.track2(2, 37), "3033" + "12d34f", "12D34"),
            new Vector(BcdField.track2(2, 37), "3033" + "123d45", "123D45"),
            new Vector(BcdField.track2(2, 37), "3032" + "1234", "1234"),
            new Vector(BcdField.track2(2, 37), "3031" + "df", "D"),
            new Vector(BcdField.track2(2, 37), "3139" + "4111111111111111d" + "30122010000000000000" + "f",
                    "4111111111111111D30122010000000000000"));

    private static FieldTable<Toy> table(FieldForm<String> form) {
        return FieldTable.<Toy>builder(new Toy())
                .field(DIGITS, "Digits", form).censor(FieldSensitivity.none())
                .field(BEHIND, "Behind", TextField.fixed(1)).censor(FieldSensitivity.none())
                .build();
    }

    private static PacqBuf received(String field) {
        return PacqBuf.wrap(HEX.parseHex(HEADER + field));
    }

    private static Outcome<byte[]> write(FieldForm<String> form, String value) {
        FieldTable<Toy> table = table(form);
        return table.serialize(table.message("0200").withField(DIGITS, value).withField(BEHIND, "Z").build());
    }

    private static FieldNode node(ParseResult<Toy> result) {
        return result.rootNode().children().find(child -> child.id().exists(id -> id.asText().equals("2"))).get();
    }

    // --- values ------------------------------------------------------------------------------

    @Test
    void test_parse_everyVector_givesTheValueAndTheFieldBehindIt() {
        for (Vector vector : VECTORS) {
            PacqBuf source = received(vector.wire() + "5a");

            ParseResult<Toy> result = table(vector.form()).parse(source);

            assertThat(result.isSuccess()).as("%s: %s", vector.wire(), result.error()).isTrue();
            Message<Toy> message = result.message().get();
            assertThat(message.get(DIGITS).get()).as(vector.wire()).isEqualTo(vector.value());
            assertThat(message.get(BEHIND).get()).as(vector.wire()).isEqualTo("Z");
            assertThat(node(result).length()).as(vector.wire()).isEqualTo(vector.wire().length() / 2);
            Iso8583Checks.assertCoversEachByteOnce(result, source, 0, vector.wire());
        }
    }

    @Test
    void test_serialize_everyVector_writesItsBytes() {
        for (Vector vector : VECTORS) {
            Outcome<byte[]> wire = write(vector.form(), vector.value());

            assertThat(wire.isSuccess()).as("%s: %s", vector.wire(), wire.causeOption()).isTrue();
            assertThat(HEX.formatHex(wire.get())).isEqualTo(HEADER + vector.wire() + "5a");
        }
    }

    @Test
    void test_track2_morePadding_isReadAndWrittenBackWithTheLeastOfIt() {
        // The padding, the value and what is written again.
        List<List<String>> samples = List.of(
                List.of("3034" + "12d3ffff", "12D3", "3032" + "12d3"),
                List.of("3034" + "12d34fff", "12D34", "3033" + "12d34f"),
                List.of("3032" + "ffff", "", "3030"));
        for (List<String> sample : samples) {
            String value = table(BcdField.track2(2, 37)).parse(received(sample.get(0) + "5a")).message().get()
                    .get(DIGITS).get();

            assertThat(value).isEqualTo(sample.get(1));
            assertThat(HEX.formatHex(write(BcdField.track2(2, 37), value).get()))
                    .isEqualTo(HEADER + sample.get(2) + "5a");
        }
    }

    // --- malformed bytes ---------------------------------------------------------------------

    @Test
    void test_parse_malformedBytes_failAtTheirOffsetWithoutTheDigits() {
        BcdField variable = BcdField.variable(2, 5);
        BcdField track2 = BcdField.track2(2, 7);
        List<Malformed> samples = List.of(
                // A padding that is not 0, then a nibble above 9 in both halves of a byte.
                new Malformed(BcdField.fixed(3), "7978", 0),
                new Malformed(BcdField.fixed(3), "f978", 0),
                new Malformed(BcdField.fixed(3), "0a78", 0),
                new Malformed(BcdField.fixed(3), "09b8", 1),
                new Malformed(BcdField.fixed(4), "787f", 1),
                new Malformed(BcdField.fixed(4), "78", 0),
                new Malformed(BcdField.fixed(1), "", 0),
                // F anywhere but at the end, more than one of it, and A to E.
                new Malformed(variable, "3033" + "f2345f", 2),
                new Malformed(variable, "3033" + "7f785f", 2),
                new Malformed(variable, "3033" + "7878ff", 4),
                new Malformed(variable, "3033" + "7878f7", 4),
                new Malformed(variable, "3032" + "78da", 3),
                new Malformed(variable, "3032" + "787a", 3),
                new Malformed(variable, "3031" + "ff", 2),
                // 6 digits of 5, a length over the limit, a cut value, a cut and a wrong length.
                new Malformed(variable, "3033" + "787878", 4),
                new Malformed(variable, "3034" + "78787878", 0),
                new Malformed(variable, "3033" + "7878", 2),
                new Malformed(variable, "30", 0),
                new Malformed(variable, "305a" + "7878", 1),
                // A second separator, F before the end, A, B, C and E, and 8 digits of 7.
                new Malformed(track2, "3033" + "78d7d8", 4),
                new Malformed(track2, "3032" + "dd78", 2),
                new Malformed(track2, "3033" + "78f878", 3),
                new Malformed(track2, "3033" + "78fff8", 3),
                new Malformed(track2, "3032" + "a878", 2),
                new Malformed(track2, "3032" + "78b8", 3),
                new Malformed(track2, "3032" + "787c", 3),
                new Malformed(track2, "3032" + "78e8", 3),
                new Malformed(track2, "3034" + "787878d7", 5),
                new Malformed(track2, "3035" + "78787878ff", 0));
        for (Malformed sample : samples) {
            PacqBuf source = received(sample.wire());
            ParseResult<Toy> result = table(sample.form()).parse(source);

            assertThat(result.isFailure()).as(sample.wire()).isTrue();
            ParseError error = result.error().get();
            assertThat(error.byteOffset()).as("%s: %s", sample.wire(), error).isEqualTo(START + sample.offset());
            assertThat(error.expected()).as(sample.wire()).endsWith("in field 2 (Digits)");
            assertThat(error.toString()).as(sample.wire()).doesNotContain("78").doesNotContain("87");
            Iso8583Checks.assertCoversEachByteOnce(result, source, 0, sample.wire());
        }
    }

    // --- values that are not written ---------------------------------------------------------

    @Test
    void test_serialize_valueThatDoesNotFit_isRefusedWithoutTheValue() {
        List<Refused> samples = List.of(
                new Refused(BcdField.fixed(3), "77", "expected 3 digits, got 2"),
                new Refused(BcdField.fixed(3), "7777", "expected 3 digits, got 4"),
                new Refused(BcdField.fixed(3), "", "expected 3 digits, got 0"),
                new Refused(BcdField.fixed(3), "77D", "index 2"),
                new Refused(BcdField.fixed(3), "7\u06617", "index 1"),
                new Refused(BcdField.variable(2, 5), "777777", "at most 5 digits, got 6"),
                new Refused(BcdField.variable(2, 5), "77F", "index 2"),
                new Refused(BcdField.variable(2, 5), "D77", "index 0"),
                new Refused(BcdField.track2(2, 5), "77D777", "at most 5 digits, got 6"),
                new Refused(BcdField.track2(2, 5), "7D7D7", "index 3"),
                new Refused(BcdField.track2(2, 5), "77d7", "index 2"),
                new Refused(BcdField.track2(2, 5), "77=7", "index 2"),
                new Refused(BcdField.track2(2, 5), "77F", "index 2"));
        for (Refused sample : samples) {
            Outcome<byte[]> outcome = write(sample.form(), sample.value());

            assertThat(outcome.isFailure()).as(sample.value()).isTrue();
            assertThat(outcome.causeOption().get()).isInstanceOf(SerializationError.class);
            assertThat(outcome.causeOption().get().message()).contains("field 2 (Digits)").contains(sample.reason())
                    .doesNotContain("77").doesNotContain("7D").doesNotContain("\u0661");
        }
    }

    // --- declaration -------------------------------------------------------------------------

    @Test
    void test_declaration_countsTheBytesAgainstThePrefix() {
        // 9 bytes are 18 digits, 99 bytes are 198 digits.
        assertThat(write(BcdField.variable(1, 18), "123456789012345678").isSuccess()).isTrue();
        assertThat(BcdField.track2(2, 198)).isNotNull();
        for (int[] wrong : new int[][] {{1, 19}, {2, 199}, {0, 5}, {10, 5}, {-1, 5}, {2, -1}, {9, Integer.MAX_VALUE}}) {
            assertThatThrownBy(() -> BcdField.variable(wrong[0], wrong[1]))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> BcdField.track2(wrong[0], wrong[1]))
                    .isInstanceOf(IllegalArgumentException.class);
        }
        assertThatThrownBy(() -> BcdField.fixed(-1)).isInstanceOf(IllegalArgumentException.class);
    }

    // --- display -----------------------------------------------------------------------------

    @Test
    void test_trace_showsTheDigitsWithoutPaddingAndTheLengthAsAPrefix() {
        PacqBuf source = received("3033" + "12345f" + "5a");

        ParseResult<Toy> result = table(BcdField.variable(2, 19)).parse(source);

        assertThat(Trace.of(result, source).root().children().get(2).displayValue()).isEqualTo("12345");
        assertThat(node(result).prefixes().asJava()).containsExactly(new Prefix(PrefixKind.LENGTH, START, 2));
    }

    @Test
    void test_trace_fieldWithoutCensor_isMasked() {
        FieldTable<Toy> table = FieldTable.<Toy>builder(new Toy())
                .field(DIGITS, "Digits", BcdField.fixed(3)).field(BEHIND, "Behind", TextField.fixed(1)).build();
        PacqBuf source = received("0978" + "5a");

        assertThat(Trace.of(table.parse(source), source).root().children().get(2).displayValue()).isEqualTo("**");
    }
}
