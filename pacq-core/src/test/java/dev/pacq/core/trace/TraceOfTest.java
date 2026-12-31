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
package dev.pacq.core.trace;

import cz.gil.outcome.Outcome;
import dev.pacq.core.FieldId;
import dev.pacq.core.FieldKey;
import dev.pacq.core.Message;
import dev.pacq.core.PacqBuf;
import dev.pacq.core.PacqSpec;
import dev.pacq.core.ParseResult;
import dev.pacq.core.field.FieldNode;
import dev.pacq.core.field.NodeKind;
import dev.pacq.core.field.Prefix;
import dev.pacq.core.field.PrefixKind;
import dev.pacq.core.field.UnknownNode;
import dev.pacq.core.layer.Layer;
import dev.pacq.core.layer.Layers;
import dev.pacq.core.layer.ParseCtx;
import dev.pacq.core.layer.SerCtx;
import dev.pacq.core.outcome.ParseError;
import dev.pacq.core.sensitivity.FieldSensitivity;
import io.vavr.collection.List;
import io.vavr.control.Option;
import org.junit.jupiter.api.Test;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.Map;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Unit tests for {@link Trace#of(ParseResult, PacqBuf)}. */
class TraceOfTest {

    interface Spec {}

    interface Child {}

    private static final String PAN = "4111111111111111";
    private static final FieldKey<Spec, String> A = FieldKey.of(1);
    private static final FieldKey<Spec, String> B = FieldKey.of(2);
    private static final FieldKey<Spec, byte[]> BYTES = FieldKey.of(3);
    private static final FieldKey<Spec, Message<Child>> NESTED = FieldKey.of(4);
    private static final FieldKey<Child, String> CHILD_A = FieldKey.of(1);
    private static final FieldKey<Child, String> CHILD_B = FieldKey.of(2);

    private static PacqSpec.Builder<Spec> spec() {
        return PacqSpec.builder(new Spec() {});
    }

    private static PacqSpec<Child> child() {
        return PacqSpec.<Child>builder(new Child() {})
                .withField(CHILD_A, Layers.numericText(2)).name("Inner")
                .withField(CHILD_B, Layers.asciiText(2))
                .build();
    }

    private static PacqBuf ascii(String text) {
        return PacqBuf.wrap(text.getBytes(StandardCharsets.US_ASCII));
    }

    private static Trace trace(PacqSpec<Spec> spec, String input) {
        return Trace.of(spec.parse(ascii(input)), ascii(input));
    }

    /** The trace value of a single one-field spec. */
    private static String shown(Layer<PacqBuf, String> layer, FieldSensitivity sensitivity, byte[] input) {
        PacqSpec<Spec> spec = spec().withField(A, layer).censor(sensitivity).build();
        return Trace.of(spec.parse(PacqBuf.wrap(input)), PacqBuf.wrap(input)).root().children().single().displayValue();
    }

    private static void assertParallel(FieldNode field, TraceNode trace) {
        assertThat(trace.offset()).isEqualTo(field.offset());
        assertThat(trace.length()).isEqualTo(field.length());
        assertThat(trace.valueOffset()).isEqualTo(field.valueOffset());
        assertThat(trace.valueLength()).isEqualTo(field.valueLength());
        assertThat(trace.prefixes()).isEqualTo(field.prefixes());
        assertThat(trace.name()).isEqualTo(field.name());
        assertThat(trace.fieldId()).isEqualTo(field.id().map(FieldId::asText));
        assertThat(trace.children()).hasSize(field.children().size());
        field.children().zip(trace.children()).forEach(pair -> assertParallel(pair._1, pair._2));
    }

    // --- shape -------------------------------------------------------------------------------

    @Test
    void test_of_successWithChildFormat_isCompleteAndParallelToTheTree() {
        PacqSpec<Spec> spec = spec()
                .withField(A, Layers.asciiText(2)).name("Prefix")
                .withChildFormat(NESTED, 4, child()).name("Additional data").prefix(PrefixKind.LENGTH, 3)
                .build();
        ParseResult<Spec> result = spec.parse(ascii("PX00442AB?"));

        Trace trace = Trace.of(result, ascii("PX00442AB?"));

        assertThat(trace.isComplete()).isTrue();
        assertThat(trace.failurePoint()).isEqualTo(Option.none());
        assertParallel(result.rootNode(), trace.root());
        TraceNode nested = trace.root().children().get(1);
        assertThat(nested.type()).isEqualTo(TraceNodeType.STRUCTURE);
        assertThat(nested.name()).isEqualTo(Option.some("Additional data"));
        assertThat(nested.prefixes()).containsExactly(new Prefix(PrefixKind.LENGTH, 2, 3));
        assertThat(nested.displayValue()).isEmpty();
        assertThat(nested.children().map(TraceNode::displayValue)).containsExactly("42", "AB");
        TraceNode trailing = trace.root().children().last();
        assertThat(trailing.type()).isEqualTo(TraceNodeType.UNKNOWN);
        assertThat(trailing.displayValue()).isEqualTo("*");
    }

    @Test
    void test_of_failure_keepsTheTreeAndCarriesTheErrorOffset() {
        PacqSpec<Spec> spec = spec()
                .withField(A, Layers.asciiText(4)).withField(B, Layers.asciiText(4)).build();
        ParseResult<Spec> result = spec.parse(ascii("ABCDE"));

        Trace trace = Trace.of(result, ascii("ABCDE"));

        assertThat(trace.isComplete()).isFalse();
        assertThat(trace.failurePoint()).isEqualTo(Option.some(4));
        assertParallel(result.rootNode(), trace.root());
        assertThat(trace.root().children().map(TraceNode::displayValue)).containsExactly("ABCD", "*");
    }

    @Test
    void test_of_failureInsideChildFormat_failurePointIsTheBadByte() {
        PacqSpec<Child> inner = child();
        FieldKey<Child, Message<Child>> deeper = FieldKey.of(3);
        PacqSpec<Child> middle = PacqSpec.<Child>builder(new Child() {})
                .withField(CHILD_A, Layers.asciiText(1)).withChildFormat(deeper, 4, inner).build();
        PacqSpec<Spec> spec = spec()
                .withField(A, Layers.asciiText(2)).withChildFormat(NESTED, 5, middle).prefix(PrefixKind.LENGTH, 1)
                .build();
        String input = "ab5c1xYZ";
        ParseResult<Spec> result = spec.parse(ascii(input));

        Trace trace = Trace.of(result, ascii(input));

        assertThat(result.error().get().byteOffset()).isEqualTo(3);
        assertThat(result.error().get().deepest().byteOffset()).isEqualTo(5);
        assertThat(trace.failurePoint()).isEqualTo(Option.some(5));
        assertThat(new AsciiArtExporter().render(trace)).endsWith("!! parse failed at byte offset 5");
    }

    // --- bytes nobody declared or read -------------------------------------------------------

    private static PacqSpec.Builder<Child> childSpec() {
        return PacqSpec.builder(new Child() {});
    }

    /** Four bytes become one UNKNOWN node in each way a parse makes one. */
    private static Map<String, PacqSpec<Child>> specsOfFourUnknownBytes() {
        return Map.of(
                "behind a failed field", childSpec().withField(CHILD_A, Layers.asciiText(5)).build(),
                "behind the end of the scan", childSpec().failWith(ParseError.of(0, "a tag", "none")).build(),
                "undeclared", childSpec().failAtUnknown("a declared field", "field 9").build(),
                "trailing", childSpec().build(),
                "withUnknown", childSpec().withUnknown(4).build());
    }

    /** What an UNKNOWN node below a field with {@code ancestor} shows, in every way a value is shown. */
    private static void assertUnknownShows(FieldSensitivity ancestor, String value, String bytes) {
        specsOfFourUnknownBytes().forEach((origin, unknown) -> {
            PacqSpec<Child> between = childSpec()
                    .withChildFormat(FieldKey.<Child, Message<Child>>of(5), 4, unknown).build();
            PacqSpec<Spec> direct = spec().withChildFormat(NESTED, 4, unknown).censor(ancestor).build();
            PacqSpec<Spec> remote = spec().withChildFormat(NESTED, 4, between).censor(ancestor).build();
            for (PacqSpec<Spec> spec : List.of(direct, remote)) {
                PacqBuf source = ascii("5413");
                ParseResult<Spec> result = spec.parse(source);
                FieldNode node = result.rootNode();
                TraceNode masked = Trace.of(result, source).root();
                TraceNode shown = Trace.of(result, source, UnknownBytes.SHOWN).root();
                while (node.hasChildren()) {
                    node = node.children().single();
                    masked = masked.children().single();
                    shown = shown.children().single();
                }

                PacqBuf displayed = node.displayBytes(source);
                assertThat(node).as(origin).isInstanceOf(UnknownNode.class);
                assertThat(node.displayValue(source)).as(origin).isEqualTo(value);
                assertThat(new String(displayed.getBytes(0, displayed.readableBytes()), StandardCharsets.US_ASCII))
                        .as(origin).isEqualTo(bytes);
                assertThat(masked.displayValue()).as(origin).isEqualTo(value);
                assertThat(shown.displayValue()).as(origin).isEqualTo("35343133");
            }
        });
    }

    @Test
    void test_of_unknownBytes_areStarsUnlessHiddenAndHexOnRequest() {
        FieldSensitivity custom = FieldSensitivity.custom(bytes -> {
            throw new IllegalStateException("the handler was called for unknown bytes");
        });

        assertUnknownShows(FieldSensitivity.none(), "****", "****");
        assertUnknownShows(FieldSensitivity.masked(), "****", "****");
        assertUnknownShows(custom, "****", "****");
        assertUnknownShows(FieldSensitivity.hidden(), "[hidden]", "");
    }

    @Test
    void test_of_declaredFields_areAlikeInBothModes() {
        PacqSpec<Spec> spec = spec()
                .withField(A, Layers.asciiText(4)).censor(FieldSensitivity.masked())
                .withField(B, Layers.asciiText(4)).censor(FieldSensitivity.hidden())
                .withField(BYTES, Layers.fixedBytes(4)).censor(FieldSensitivity.custom(value -> value.slice(0, 1)))
                .withChildFormat(NESTED, 4, child())
                .build();
        ParseResult<Spec> result = spec.parse(ascii("abcdefghijkl42ABREST"));

        Trace masked = Trace.of(result, ascii("abcdefghijkl42ABREST"), UnknownBytes.MASKED);
        Trace shown = Trace.of(result, ascii("abcdefghijkl42ABREST"), UnknownBytes.SHOWN);

        assertThat(Trace.of(result, ascii("abcdefghijkl42ABREST"))).isEqualTo(masked);
        assertThat(masked.root().children().map(TraceNode::displayValue))
                .containsExactly("****", "[hidden]", "69", "", "****");
        assertThat(shown.root().children().init()).isEqualTo(masked.root().children().init());
        assertThat(shown.root().children().last().displayValue()).isEqualTo("52455354");
    }

    @Test
    void test_of_everyKind_hasItsType() {
        FieldKey<Spec, String> c = FieldKey.of(8);
        FieldKey<Spec, String> d = FieldKey.of(9);
        PacqSpec<Spec> spec = spec()
                .withField(A, Layers.asciiText(1)).kind(NodeKind.DATA)
                .withField(B, Layers.asciiText(1)).kind(NodeKind.SEPARATOR)
                .withField(c, Layers.asciiText(1)).kind(NodeKind.CHECKSUM)
                .withField(d, Layers.asciiText(1)).kind(NodeKind.PADDING)
                .build();

        List<TraceNode> nodes = trace(spec, "abcd").root().children();

        assertThat(nodes.map(TraceNode::type)).containsExactly(
                TraceNodeType.DATA, TraceNodeType.SEPARATOR, TraceNodeType.CHECKSUM, TraceNodeType.PADDING);
        assertThat(nodes.map(TraceNode::displayValue)).containsExactly("a", "b", "c", "d");
    }

    @Test
    void test_of_repeatedField_hasTheSameFieldIdAndItsOccurrence() {
        PacqSpec<Spec> spec = spec().allowRepeats()
                .withField(A, Layers.asciiText(1)).withField(A, Layers.asciiText(1)).build();

        Trace trace = trace(spec, "xy");

        assertThat(trace.root().children().map(TraceNode::fieldId))
                .containsExactly(Option.some("1"), Option.some("1"));
        assertThat(trace.root().children().map(TraceNode::occurrence)).containsExactly(1, 2);
        assertThat(new AsciiArtExporter().render(trace)).isEqualTo(
                "STRUCTURE @0+2\n+-- DATA #1 @0+1 x\n`-- DATA #1[2] @1+1 y");
    }

    // --- source buffer -----------------------------------------------------------------------

    @Test
    void test_of_bufferTheParseHasMoved_givesTheSameTraceAndDoesNotMoveIt() {
        PacqSpec<Spec> spec = spec().withField(A, Layers.asciiText(2)).withField(B, Layers.numericText(2)).build();
        for (String input : new String[] {"ab12", "ab1x"}) {
            PacqBuf buf = ascii(input);
            ParseResult<Spec> result = spec.parse(buf);
            int moved = buf.readerIndex();

            Trace trace = Trace.of(result, buf);

            assertThat(trace).isEqualTo(Trace.of(result, ascii(input)));
            assertThat(buf.readerIndex()).isEqualTo(moved);
        }
    }

    @Test
    void test_of_parseStartedAboveZero_offsetsAreThoseOfTheBuffer() {
        PacqSpec<Spec> spec = spec()
                .withField(A, Layers.asciiText(1)).prefix(PrefixKind.LENGTH, 1)
                .withChildFormat(NESTED, 4, child()).build();
        PacqBuf buf = ascii("??1a42AB");
        buf.readerIndex(2);
        ParseResult<Spec> result = spec.parse(buf);

        Trace trace = Trace.of(result, buf);

        assertThat(trace.root().offset()).isEqualTo(2);
        assertThat(trace.root().length()).isEqualTo(6);
        assertThat(trace.root().children().get(0).valueOffset()).isEqualTo(3);
        assertThat(trace.root().children().get(0).displayValue()).isEqualTo("a");
        assertThat(trace.root().children().get(1).children().map(TraceNode::offset)).containsExactly(4, 6);
        assertThat(trace.root().children().get(1).children().map(TraceNode::displayValue)).containsExactly("42", "AB");
    }

    @Test
    void test_of_nullArguments_throwNullPointerException() {
        ParseResult<Spec> result = spec().build().parse(ascii(""));

        assertThatThrownBy(() -> Trace.of(null, ascii(""))).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> Trace.of(result, null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> Trace.of(result, ascii(""), null)).isInstanceOf(NullPointerException.class);
    }

    // --- what a leaf shows -------------------------------------------------------------------

    @Test
    void test_displayValue_none_textAsTextAndBytesAsHexWithoutPrefixes() {
        PacqSpec<Spec> spec = spec()
                .withField(A, Layers.asciiText(2)).prefix(PrefixKind.LENGTH, 1)
                .withField(B, Layers.bcd(2))
                .withField(BYTES, Layers.fixedBytes(2))
                .build();
        byte[] input = {'2', 'o', 'k', 0x12, 0x34, (byte) 0xCA, (byte) 0xFE};

        Trace trace = Trace.of(spec.parse(PacqBuf.wrap(input)), PacqBuf.wrap(input));

        assertThat(trace.root().children().map(TraceNode::displayValue)).containsExactly("ok", "1234", "CAFE");
    }

    @Test
    void test_displayValue_maskedAndHidden_neverShowTheText() {
        byte[] pan = PAN.getBytes(StandardCharsets.US_ASCII);

        assertThat(shown(Layers.asciiText(16), FieldSensitivity.masked(), pan)).isEqualTo("*".repeat(16));
        assertThat(shown(Layers.asciiText(16), FieldSensitivity.hidden(), pan)).isEqualTo("[hidden]");
    }

    @Test
    void test_displayValue_custom_isTextOnlyForAsciiValueAndPrintableResult() {
        Function<PacqBuf, PacqBuf> firstTwo = value -> value.slice(0, 2);
        byte[] ascii = "SEKR".getBytes(StandardCharsets.US_ASCII);

        assertThat(shown(Layers.asciiText(4), FieldSensitivity.custom(firstTwo), ascii)).isEqualTo("SE");
        assertThat(shown(Layers.asciiText(4), FieldSensitivity.custom(value -> PacqBuf.wrap(new byte[] {1})), ascii))
                .isEqualTo("01");
        assertThat(shown(Layers.bcd(4), FieldSensitivity.custom(firstTwo), new byte[] {0x41, 0x42, 0x43, 0x44}))
                .isEqualTo("4142");
        // EBCDIC digits have the length of the text but are not its ASCII form.
        assertThat(shown(ebcdic(4), FieldSensitivity.custom(firstTwo),
                new byte[] {(byte) 0xF1, (byte) 0xF2, (byte) 0xF3, (byte) 0xF4})).isEqualTo("F1F2");
    }

    private static Layer<PacqBuf, String> ebcdic(int length) {
        Charset charset = Charset.forName("IBM037");
        return new Layer<>() {
            @Override
            public Outcome<String> parse(PacqBuf input, ParseCtx ctx) {
                return Outcome.success(new String(input.readBytes(length), charset));
            }

            @Override
            public Outcome<PacqBuf> serialize(String value, SerCtx ctx) {
                return Outcome.success(PacqBuf.wrap(value.getBytes(charset)));
            }
        };
    }

    @Test
    void test_displayValue_sensitiveParent_winsOverTheTextOfItsChildren() {
        PacqSpec<Spec> spec = spec().withChildFormat(NESTED, 4, child()).censor(FieldSensitivity.masked()).build();

        Trace trace = trace(spec, "42AB");

        assertThat(trace.root().children().single().children().map(TraceNode::displayValue)).containsExactly("**", "**");
    }

    @Test
    void test_of_throwingCustomHandler_propagatesFromOfAndNotFromParse() {
        PacqSpec<Spec> spec = spec().withField(A, Layers.asciiText(1)).censor(FieldSensitivity.custom(value -> {
            throw new IllegalStateException("boom");
        })).build();

        ParseResult<Spec> result = spec.parse(ascii("a"));

        assertThat(result.isSuccess()).isTrue();
        assertThatThrownBy(() -> Trace.of(result, ascii("a")))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("boom");
    }

    // --- no leak -----------------------------------------------------------------------------

    @Test
    void test_sensitiveText_isInNoStringOfTheResultOrTheTrace() {
        PacqSpec<Spec> spec = spec().withField(A, Layers.numericText(16)).name("PAN")
                .censor(FieldSensitivity.masked()).build();
        ParseResult<Spec> result = spec.parse(ascii(PAN));
        Trace trace = Trace.of(result, ascii(PAN));

        assertThat(result.rootNode().children().single().toString()).contains("DecodedText[length=16]");
        assertNoPan(result.toString(), result.message().toString(), trace.toString(),
                new AsciiArtExporter().render(trace));
    }

    @Test
    void test_brokenFieldBeforeSensitiveOne_restIsMaskedEverywhere() {
        PacqSpec<Child> childSpec = PacqSpec.<Child>builder(new Child() {})
                .withField(CHILD_A, Layers.numericText(2))
                .withField(CHILD_B, Layers.numericText(16)).censor(FieldSensitivity.masked())
                .build();
        PacqSpec<Spec> flat = spec()
                .withField(A, Layers.numericText(2))
                .withField(B, Layers.numericText(16)).censor(FieldSensitivity.masked())
                .build();
        PacqSpec<Spec> nested = spec().withChildFormat(NESTED, 18, childSpec).build();

        for (PacqSpec<Spec> spec : List.of(flat, nested)) {
            ParseResult<Spec> result = spec.parse(ascii("0x" + PAN));
            Trace trace = Trace.of(result, ascii("0x" + PAN));

            assertThat(result.isFailure()).isTrue();
            assertThat(new AsciiArtExporter().render(trace)).contains("UNKNOWN @0+18 " + "*".repeat(18));
            assertNoPan(result.toString(), result.error().get().message(), trace.toString(),
                    new AsciiArtExporter().render(trace));
        }
    }

    private static void assertNoPan(String... texts) {
        for (String text : texts) {
            assertThat(text).doesNotContain("4111")
                    .doesNotContain(HexFormat.of().formatHex("4111".getBytes(StandardCharsets.US_ASCII)));
        }
    }

    // --- ASCII exporter ----------------------------------------------------------------------

    @Test
    void test_render_controlAndInvisibleCharacters_areEscaped() {
        String value = "a\n\u001B[2J\u202E\u2028\u0085z\u00E9";
        TraceNode leaf = new TraceNode(TraceNodeType.DATA, Option.some("1"), 1, Option.some("na\rme"),
                0, 4, 0, 4, List.empty(), value, List.empty());

        String line = new AsciiArtExporter().render(leaf);

        assertThat(line).isEqualTo(
                "DATA #1 \"na\\u000Dme\" @0+4 a\\u000A\\u001B[2J\\u202E\\u2028\\u0085z\u00E9");
    }
}
