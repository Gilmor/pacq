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
package dev.pacq.core;

import cz.gil.outcome.Outcome;
import dev.pacq.core.field.ChecksumNode;
import dev.pacq.core.field.DataNode;
import dev.pacq.core.field.FieldNode;
import dev.pacq.core.field.NodeKind;
import dev.pacq.core.field.PaddingNode;
import dev.pacq.core.field.Prefix;
import dev.pacq.core.field.PrefixKind;
import dev.pacq.core.field.SeparatorNode;
import dev.pacq.core.field.StructureNode;
import dev.pacq.core.field.UnknownNode;
import dev.pacq.core.layer.Layer;
import dev.pacq.core.layer.Layers;
import dev.pacq.core.layer.ParseCtx;
import dev.pacq.core.layer.PrefixPart;
import dev.pacq.core.layer.PrefixWriter;
import dev.pacq.core.layer.PrefixedLayer;
import dev.pacq.core.layer.SerCtx;
import dev.pacq.core.outcome.ParseError;
import dev.pacq.core.outcome.SerializationError;
import dev.pacq.core.sensitivity.FieldSensitivity;
import io.vavr.collection.List;
import io.vavr.control.Option;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Unit tests for what {@link PacqSpec.Builder} declares beyond a plain field: name, kind, prefixes,
 * repeated fields, unknown bytes and the two ways a scan ends with an error.
 */
class PacqSpecDeclarationTest {

    interface Spec {}

    interface Child {}

    private static final FieldKey<Spec, String> A = FieldKey.of(1);
    private static final FieldKey<Spec, String> B = FieldKey.of(2);
    private static final FieldKey<Spec, Message<Child>> NESTED = FieldKey.of(3);
    private static final FieldKey<Child, String> CHILD_A = FieldKey.of(1);
    private static final FieldKey<Child, String> CHILD_B = FieldKey.of(2);

    private static PacqSpec.Builder<Spec> spec() {
        return PacqSpec.builder(new Spec() {});
    }

    private static PacqSpec.Builder<Child> child() {
        return PacqSpec.builder(new Child() {});
    }

    private static PacqBuf ascii(String text) {
        return PacqBuf.wrap(text.getBytes(StandardCharsets.US_ASCII));
    }

    private static String text(Outcome<byte[]> outcome) {
        return new String(outcome.get(), StandardCharsets.US_ASCII);
    }

    /** Writes the length as {@code digits} ASCII digits. */
    private static PrefixWriter digits(int digits) {
        return length -> Outcome.success(
                String.format(Locale.ROOT, "%0" + digits + "d", length).getBytes(StandardCharsets.US_ASCII));
    }

    private static PrefixWriter constant(String text) {
        return length -> Outcome.success(text.getBytes(StandardCharsets.US_ASCII));
    }

    private static void assertRange(FieldNode node, int offset, int length) {
        assertThat(node.offset()).isEqualTo(offset);
        assertThat(node.length()).isEqualTo(length);
    }

    private static void assertUnknown(FieldNode node, int offset, int length) {
        assertThat(node).isInstanceOf(UnknownNode.class);
        assertRange(node, offset, length);
        assertThat(node.effectiveSensitivity()).isEqualTo(FieldSensitivity.masked());
    }

    // --- name and kind -----------------------------------------------------------------------

    @Test
    void test_name_onFlatFieldAndChildFormat_isOnTheNode() {
        PacqSpec<Spec> spec = spec()
                .withField(A, Layers.asciiText(1)).name("Message type")
                .withField(B, Layers.asciiText(1))
                .withChildFormat(NESTED, 1, child().withField(CHILD_A, Layers.asciiText(1)).name("Inner").build())
                .name("Additional data")
                .build();

        FieldNode root = spec.parse(ascii("xyz")).rootNode();

        assertThat(root.children().map(FieldNode::name)).containsExactly(
                Option.some("Message type"), Option.none(), Option.some("Additional data"));
        assertThat(root.children().last().children().head().name()).isEqualTo(Option.some("Inner"));
    }

    @Test
    void test_kind_eachValue_givesItsNodeTypeAndKeepsTheFieldReadable() {
        FieldKey<Spec, String> c = FieldKey.of(4);
        FieldKey<Spec, String> d = FieldKey.of(5);
        PacqSpec<Spec> spec = spec()
                .withField(A, Layers.asciiText(1)).kind(NodeKind.SEPARATOR)
                .withField(B, Layers.asciiText(1)).kind(NodeKind.CHECKSUM)
                .withField(c, Layers.asciiText(1)).kind(NodeKind.PADDING)
                .withField(d, Layers.asciiText(1)).kind(NodeKind.DATA)
                .build();

        ParseResult<Spec> result = spec.parse(ascii("abcd"));

        List<FieldNode> nodes = result.rootNode().children();
        assertThat(nodes.get(0)).isInstanceOf(SeparatorNode.class);
        assertThat(nodes.get(1)).isInstanceOf(ChecksumNode.class);
        assertThat(nodes.get(2)).isInstanceOf(PaddingNode.class);
        assertThat(nodes.get(3)).isInstanceOf(DataNode.class);
        assertThat(nodes.map(FieldNode::id)).containsExactly(
                Option.some(A.id()), Option.some(B.id()), Option.some(c.id()), Option.some(d.id()));
        assertThat(result.message().get().get(B)).isEqualTo(Option.some("b"));
        assertThat(text(spec.serialize(result.message().get()))).isEqualTo("abcd");
    }

    @Test
    void test_kind_onChildFormat_throwsIllegalStateException() {
        PacqSpec.Builder<Spec> builder = spec().withChildFormat(NESTED, 1, child().build());

        assertThatThrownBy(() -> builder.kind(NodeKind.PADDING))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("childFormat field 3");
    }

    @Test
    void test_modifiers_redeclaredField_keepNameKindAndSensitivityButNotPrefixes() {
        PacqSpec<Spec> spec = spec()
                .withField(A, Layers.asciiText(2)).name("Lrc").kind(NodeKind.CHECKSUM)
                .censor(FieldSensitivity.masked()).prefix(PrefixKind.LENGTH, 1)
                .withField(A, Layers.asciiText(3))
                .build();

        FieldNode node = spec.parse(ascii("abc")).rootNode().children().single();

        assertThat(node).isInstanceOf(ChecksumNode.class);
        assertThat(node.name()).isEqualTo(Option.some("Lrc"));
        assertThat(node.sensitivity()).isEqualTo(FieldSensitivity.masked());
        assertThat(node.prefixes()).isEmpty();
        assertRange(node, 0, 3);
    }

    @Test
    void test_modifiers_withoutField_throwIllegalStateException() {
        List<Consumer<PacqSpec.Builder<Spec>>> modifiers = List.of(
                builder -> builder.name("x"),
                builder -> builder.kind(NodeKind.DATA),
                builder -> builder.prefix(PrefixKind.TAG, 1),
                builder -> builder.prefix(PrefixKind.TAG, 1, digits(1)),
                builder -> builder.censor(FieldSensitivity.masked()));

        for (Consumer<PacqSpec.Builder<Spec>> modifier : modifiers) {
            assertThatThrownBy(() -> modifier.accept(spec())).isInstanceOf(IllegalStateException.class);
            assertThatThrownBy(() -> modifier.accept(spec().withField(A, Layers.asciiText(1)).withUnknown(1)))
                    .isInstanceOf(IllegalStateException.class);
            PacqSpec.Builder<Spec> built = spec().withField(A, Layers.asciiText(1));
            built.build();
            assertThatThrownBy(() -> modifier.accept(built)).isInstanceOf(IllegalStateException.class);
        }
    }

    @Test
    void test_modifiers_nullArguments_throwNullPointerException() {
        PacqSpec.Builder<Spec> builder = spec().withField(A, Layers.asciiText(1));

        assertThatThrownBy(() -> builder.name(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> builder.kind(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> builder.prefix(null, 1)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> builder.prefix(PrefixKind.TAG, 1, null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> builder.failWith(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> builder.failAtUnknown(null, "x")).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> builder.failAtUnknown("x", null)).isInstanceOf(NullPointerException.class);
    }

    // --- prefixes ----------------------------------------------------------------------------

    @Test
    void test_prefix_onFlatField_nodeSpansItAndValueStartsBehindIt() {
        PacqSpec<Spec> spec = spec()
                .withField(A, Layers.asciiText(2))
                .withField(B, Layers.asciiText(3))
                .prefix(PrefixKind.TAG, 2, constant("T:")).prefix(PrefixKind.LENGTH, 1, digits(1))
                .build();
        PacqBuf source = ascii("abT:3xyz");

        ParseResult<Spec> result = spec.parse(source);

        FieldNode node = result.rootNode().children().get(1);
        assertRange(node, 2, 6);
        assertThat(node.prefixes()).containsExactly(
                new Prefix(PrefixKind.TAG, 2, 2), new Prefix(PrefixKind.LENGTH, 4, 1));
        assertThat(node.valueOffset()).isEqualTo(5);
        assertThat(node.valueLength()).isEqualTo(3);
        assertThat(node.displayValue(source)).isEqualTo("78797A");
        assertThat(result.message().get().get(B)).isEqualTo(Option.some("xyz"));
        assertThat(result.rootNode().isCoverageComplete()).isTrue();
        assertThat(text(spec.serialize(result.message().get()))).isEqualTo("abT:3xyz");
    }

    @Test
    void test_prefix_onChildFormat_childOffsetsAreAbsoluteAndTheFieldIsCovered() {
        PacqSpec<Child> childSpec = child()
                .withField(CHILD_A, Layers.asciiText(1)).prefix(PrefixKind.LENGTH, 1, digits(1))
                .withField(CHILD_B, Layers.asciiText(2))
                .build();
        PacqSpec<Spec> spec = spec()
                .withField(A, Layers.asciiText(1))
                .withChildFormat(NESTED, 4, childSpec).prefix(PrefixKind.LENGTH, 3, digits(3))
                .build();

        ParseResult<Spec> result = spec.parse(ascii("x0041abc"));

        FieldNode node = result.rootNode().children().get(1);
        assertThat(node).isInstanceOf(StructureNode.class);
        assertRange(node, 1, 7);
        assertThat(node.prefixes()).containsExactly(new Prefix(PrefixKind.LENGTH, 1, 3));
        assertRange(node.children().get(0), 4, 2);
        assertThat(node.children().get(0).prefixes()).containsExactly(new Prefix(PrefixKind.LENGTH, 4, 1));
        assertRange(node.children().get(1), 6, 2);
        assertThat(node.isCoverageComplete()).isTrue();
        assertThat(node.hasChildOverlap()).isFalse();
        assertThat(text(spec.serialize(result.message().get()))).isEqualTo("x0041abc");
    }

    @Test
    void test_prefix_writer_getsTheLengthOfTheCurrentValue() {
        FieldKey<Child, byte[]> bytes = FieldKey.of(9);
        PacqSpec<Child> childSpec = child().withField(bytes, anyBytes()).build();
        PacqSpec<Spec> spec = spec()
                .withChildFormat(NESTED, 2, childSpec).prefix(PrefixKind.LENGTH, 3, digits(3))
                .build();
        Message<Spec> message = spec.parse(ascii("002ab")).message().get();
        Message<Child> longer = message.get(NESTED).get().with(bytes, new byte[12]);

        byte[] serialized = spec.serialize(message.with(NESTED, longer)).get();

        assertThat(serialized).hasSize(15).startsWith('0', '1', '2');
    }

    @Test
    void test_prefix_withoutWriter_parsesAndSerializeFailsNamingTheField() {
        PacqSpec<Spec> flat = spec()
                .withField(A, Layers.asciiText(1)).prefix(PrefixKind.LENGTH, 1).build();
        PacqSpec<Spec> nested = spec()
                .withChildFormat(NESTED, 1, child().withField(CHILD_A, Layers.asciiText(1)).build())
                .prefix(PrefixKind.TAG, 1).build();

        ParseResult<Spec> flatResult = flat.parse(ascii("1a"));
        ParseResult<Spec> nestedResult = nested.parse(ascii("1a"));

        assertThat(flatResult.message().get().get(A)).isEqualTo(Option.some("a"));
        assertSerializationError(flat.serialize(flatResult.message().get()), "field 1", "LENGTH");
        assertSerializationError(nested.serialize(nestedResult.message().get()), "field 3", "TAG");
    }

    @Test
    void test_prefix_failingWriter_serializeFailsNamingTheField() {
        PacqSpec<Spec> spec = spec().withField(A, Layers.asciiText(1))
                .prefix(PrefixKind.LENGTH, 1, length -> Outcome.failure(SerializationError.of("too long")))
                .build();

        Outcome<byte[]> outcome = spec.serialize(spec.parse(ascii("1a")).message().get());

        assertSerializationError(outcome, "field 1", "too long");
    }

    private static void assertSerializationError(Outcome<byte[]> outcome, String... parts) {
        assertThat(outcome.isFailure()).isTrue();
        assertThat(outcome.causeOption().get()).isInstanceOf(SerializationError.class);
        assertThat(outcome.causeOption().get().message()).contains(parts);
    }

    @Test
    void test_prefix_tooFewBytes_failsAtTheStartOfTheField() {
        PacqSpec<Spec> spec = spec()
                .withField(A, Layers.asciiText(1))
                .withField(B, Layers.asciiText(1)).prefix(PrefixKind.LENGTH, 3)
                .build();

        ParseResult<Spec> result = spec.parse(ascii("a00"));

        assertThat(result.error().get().byteOffset()).isEqualTo(1);
        assertThat(result.error().get().expected()).contains("3 prefix bytes", "field 2");
        assertUnknown(result.rootNode().children().last(), 1, 2);
    }

    @Test
    void test_prefix_valueFails_restStartsAtThePrefixAndErrorAtTheValue() {
        PacqSpec<Spec> spec = spec()
                .withField(A, Layers.numericText(2)).prefix(PrefixKind.LENGTH, 2).build();

        ParseResult<Spec> result = spec.parse(ascii("02x1"));

        assertThat(result.error().get().byteOffset()).isEqualTo(2);
        assertUnknown(result.rootNode().children().single(), 0, 4);
    }

    @Test
    void test_prefix_lengthBelowOne_throwsIllegalArgumentException() {
        PacqSpec.Builder<Spec> builder = spec().withField(A, Layers.asciiText(1));

        assertThatThrownBy(() -> builder.prefix(PrefixKind.LENGTH, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> builder.prefix(PrefixKind.LENGTH, -1)).isInstanceOf(IllegalArgumentException.class);
    }

    /** Takes all readable bytes. */
    private static Layer<PacqBuf, byte[]> anyBytes() {
        return new Layer<>() {
            @Override
            public Outcome<byte[]> parse(PacqBuf input, ParseCtx ctx) {
                return Outcome.success(input.readBytes(input.readableBytes()));
            }

            @Override
            public Outcome<PacqBuf> serialize(byte[] value, SerCtx ctx) {
                return Outcome.success(PacqBuf.wrap(value));
            }
        };
    }

    // --- PrefixedLayer -----------------------------------------------------------------------

    /** One digit with the length, then so many bytes of ASCII. */
    private static PrefixedLayer<byte[]> oneDigitPrefixed() {
        return new PrefixedLayer<>() {
            @Override
            public Outcome<byte[]> parse(PacqBuf input, ParseCtx ctx) {
                int length = input.readBytes(1)[0] - '0';
                return Outcome.success(input.readBytes(length));
            }

            @Override
            public Outcome<PacqBuf> serialize(byte[] value, SerCtx ctx) {
                byte[] out = new byte[value.length + 1];
                out[0] = (byte) ('0' + value.length);
                System.arraycopy(value, 0, out, 1, value.length);
                return Outcome.success(PacqBuf.wrap(out));
            }

            @Override
            public List<PrefixPart> prefixes(PacqBuf field) {
                assertThat(field.readerIndex()).isZero();
                assertThat(field.readableBytes()).isEqualTo(field.getUnsignedByte(0) - '0' + 1);
                return List.of(new PrefixPart(PrefixKind.LENGTH, 1));
            }
        };
    }

    private static Layer<byte[], String> bytesToText() {
        return new Layer<>() {
            @Override
            public Outcome<String> parse(byte[] input, ParseCtx ctx) {
                return Outcome.success(new String(input, StandardCharsets.US_ASCII));
            }

            @Override
            public Outcome<byte[]> serialize(String value, SerCtx ctx) {
                return Outcome.success(value.getBytes(StandardCharsets.US_ASCII));
            }
        };
    }

    @Test
    void test_prefixedLayer_directAndThroughThen_reportsItsPrefixes() {
        FieldKey<Spec, byte[]> bytes = FieldKey.of(8);
        PacqSpec<Spec> spec = spec()
                .withField(bytes, oneDigitPrefixed())
                .withField(A, oneDigitPrefixed().then(bytesToText()))
                .withField(B, oneDigitPrefixed().then(bytesToText()).then(identity()))
                .build();
        PacqBuf source = ascii("2ab3cde1f");

        ParseResult<Spec> result = spec.parse(source);

        List<FieldNode> nodes = result.rootNode().children();
        assertThat(nodes.map(FieldNode::prefixes)).containsExactly(
                List.of(new Prefix(PrefixKind.LENGTH, 0, 1)),
                List.of(new Prefix(PrefixKind.LENGTH, 3, 1)),
                List.of(new Prefix(PrefixKind.LENGTH, 7, 1)));
        assertThat(nodes.map(node -> node.displayValue(source))).containsExactly("6162", "636465", "66");
        assertThat(result.message().get().get(B)).isEqualTo(Option.some("f"));
        assertThat(text(spec.serialize(result.message().get()))).isEqualTo("2ab3cde1f");
    }

    private static Layer<String, String> identity() {
        return new Layer<>() {
            @Override
            public Outcome<String> parse(String input, ParseCtx ctx) {
                return Outcome.success(input);
            }

            @Override
            public Outcome<String> serialize(String value, SerCtx ctx) {
                return Outcome.success(value);
            }
        };
    }

    @Test
    void test_prefixedLayer_customHandlerAndMask_seeTheValueOnly() {
        PacqSpec<Spec> spec = spec()
                .withField(A, oneDigitPrefixed().then(bytesToText())).censor(FieldSensitivity.masked())
                .withField(B, oneDigitPrefixed().then(bytesToText())).censor(FieldSensitivity.custom(value -> {
                    assertThat(value.readableBytes()).isEqualTo(3);
                    return value;
                }))
                .build();
        PacqBuf source = ascii("2ab3cde");

        List<FieldNode> nodes = spec.parse(source).rootNode().children();

        assertThat(nodes.get(0).displayValue(source)).isEqualTo("**");
        assertThat(nodes.get(1).displayValue(source)).isEqualTo("636465");
    }

    @Test
    void test_build_prefixOnPrefixedLayer_throwsIllegalStateException() {
        PacqSpec.Builder<Spec> builder = spec()
                .withField(A, oneDigitPrefixed().then(bytesToText())).prefix(PrefixKind.TAG, 1);

        assertThatThrownBy(builder::build)
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("field 1");
    }

    @Test
    void test_parse_layerMovesReaderIndexBack_throwsIllegalStateExceptionNamingTheField() {
        Layer<PacqBuf, String> rewinding = new Layer<>() {
            @Override
            public Outcome<String> parse(PacqBuf input, ParseCtx ctx) {
                input.readerIndex(0);
                return Outcome.success("x");
            }

            @Override
            public Outcome<PacqBuf> serialize(String value, SerCtx ctx) {
                return Outcome.success(PacqBuf.wrap(new byte[0]));
            }
        };
        PacqSpec<Spec> spec = spec().withField(A, Layers.asciiText(1)).withField(B, rewinding).build();
        PacqBuf source = ascii("ab");

        assertThatThrownBy(() -> spec.parse(source))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("field 2");
    }

    // --- repeated fields ---------------------------------------------------------------------

    @Test
    void test_allowRepeats_sameAndOtherKeyInstance_eachDeclarationIsTheNextOccurrence() {
        FieldKey<Spec, String> otherInstance = FieldKey.of(1);
        PacqSpec<Spec> spec = spec().allowRepeats()
                .withField(A, Layers.asciiText(1)).name("first")
                .withField(B, Layers.asciiText(1))
                .withField(A, Layers.asciiText(2)).name("second")
                .withField(otherInstance, Layers.asciiText(1))
                .build();

        ParseResult<Spec> result = spec.parse(ascii("abcde"));

        Message<Spec> message = result.message().get();
        assertThat(message.get(A)).isEqualTo(Option.some("a"));
        assertThat(message.getAll(A)).containsExactly("a", "cd", "e");
        assertThat(message.get(A.occurrence(3))).isEqualTo(Option.some("e"));
        assertThat(message.fieldIds()).containsExactly(
                A.id(), B.id(), A.occurrence(2).id(), A.occurrence(3).id());
        assertThat(result.rootNode().children().map(FieldNode::name)).containsExactly(
                Option.some("first"), Option.none(), Option.some("second"), Option.some("second"));
        assertThat(text(spec.serialize(message))).isEqualTo("abcde");
        assertThat(text(spec.serialize(message.with(A.occurrence(2), "XY")))).isEqualTo("abXYe");
    }

    @Test
    void test_allowRepeats_repeat_takesSensitivityAndNameOfThePreviousOccurrence() {
        PacqSpec<Spec> spec = spec().allowRepeats()
                .withField(A, Layers.asciiText(1)).censor(FieldSensitivity.hidden()).name("PAN")
                .withField(B, Layers.asciiText(1))
                .withField(A, Layers.asciiText(1))
                .withField(A, Layers.asciiText(1)).censor(FieldSensitivity.masked()).name("Other")
                .withField(FieldKey.<Spec, String>of(1), Layers.asciiText(1))
                .withField(A, Layers.asciiText(1)).censor(FieldSensitivity.none())
                .build();
        PacqBuf source = ascii("abcdef");

        List<FieldNode> nodes = spec.parse(source).rootNode().children();

        assertThat(nodes.map(FieldNode::sensitivity)).containsExactly(
                FieldSensitivity.hidden(), FieldSensitivity.none(), FieldSensitivity.hidden(),
                FieldSensitivity.masked(), FieldSensitivity.masked(), FieldSensitivity.none());
        assertThat(nodes.map(node -> node.name().getOrElse("-")))
                .containsExactly("PAN", "-", "PAN", "Other", "Other", "Other");
        assertThat(nodes.map(node -> node.displayValue(source)))
                .containsExactly("[hidden]", "62", "[hidden]", "*", "*", "66");
    }

    @Test
    void test_allowRepeats_repeat_doesNotTakeKindAndPrefixes() {
        PacqSpec<Spec> spec = spec().allowRepeats()
                .withField(A, Layers.asciiText(1)).kind(NodeKind.CHECKSUM).prefix(PrefixKind.LENGTH, 1)
                .withField(A, Layers.asciiText(1))
                .build();

        FieldNode repeat = spec.parse(ascii("1ab")).rootNode().children().last();

        assertThat(repeat).isInstanceOf(DataNode.class);
        assertThat(repeat.prefixes()).isEmpty();
        assertRange(repeat, 2, 1);
    }

    @Test
    void test_allowRepeats_repeatedChildFormat_isAsSensitiveAsTheFirst() {
        PacqSpec<Child> childSpec = child().withField(CHILD_A, Layers.asciiText(1)).build();
        PacqSpec<Spec> spec = spec().allowRepeats()
                .withChildFormat(NESTED, 1, childSpec).censor(FieldSensitivity.masked())
                .withChildFormat(NESTED, 1, childSpec)
                .build();
        PacqBuf source = ascii("ab");

        FieldNode repeat = spec.parse(source).rootNode().children().last();

        assertThat(repeat.children().single().displayValue(source)).isEqualTo("*");
    }

    @Test
    void test_allowRepeats_childFormat_eachOccurrenceKeepsItsOwnMessage() {
        PacqSpec<Child> childSpec = child().withField(CHILD_A, Layers.asciiText(1)).build();
        PacqSpec<Spec> spec = spec().allowRepeats()
                .withChildFormat(NESTED, 1, childSpec).prefix(PrefixKind.LENGTH, 1, digits(1))
                .withChildFormat(NESTED, 1, childSpec).prefix(PrefixKind.LENGTH, 1, digits(1))
                .build();

        Message<Spec> message = spec.parse(ascii("1a1b")).message().get();

        assertThat(message.getAll(NESTED).map(nested -> nested.get(CHILD_A).get())).containsExactly("a", "b");
        assertThat(text(spec.serialize(message))).isEqualTo("1a1b");
    }

    @Test
    void test_allowRepeats_failingSecondOccurrence_errorNamesTheOccurrence() {
        PacqSpec<Child> childSpec = child().withField(CHILD_A, Layers.numericText(1)).build();
        PacqSpec<Spec> spec = spec().allowRepeats()
                .withChildFormat(NESTED, 1, childSpec).withChildFormat(NESTED, 1, childSpec).build();

        ParseError error = spec.parse(ascii("1x")).error().get();

        assertThat(error.message()).contains("field 3 (occurrence 2)");
        assertThat(error.deepest().byteOffset()).isEqualTo(1);
    }

    @Test
    void test_withoutAllowRepeats_sameInstanceReplacesAndAnotherCollides() {
        PacqSpec.Builder<Spec> builder = spec()
                .withField(A, Layers.asciiText(1)).withField(A, Layers.asciiText(2));
        FieldKey<Spec, String> otherInstance = FieldKey.of(1);

        assertThatThrownBy(() -> builder.withField(otherInstance, Layers.asciiText(1)))
                .isInstanceOf(IllegalStateException.class);
        assertThat(builder.build().parse(ascii("ab")).message().get().getAll(A)).containsExactly("ab");
    }

    // --- unknown bytes and the end of a scan -------------------------------------------------

    @Test
    void test_withUnknown_betweenFields_isAnUnknownNodeAndParsingGoesOn() {
        PacqSpec<Spec> spec = spec()
                .withField(A, Layers.asciiText(1)).withUnknown(2).withUnknown(0).withField(B, Layers.asciiText(1))
                .build();
        PacqBuf source = ascii("a??b");

        ParseResult<Spec> result = spec.parse(source);

        assertThat(result.isSuccess()).isTrue();
        assertThat(result.rootNode().children()).hasSize(3);
        assertUnknown(result.rootNode().children().get(1), 1, 2);
        assertThat(result.rootNode().children().get(1).displayValue(source)).isEqualTo("**");
        assertThat(result.message().get().get(B)).isEqualTo(Option.some("b"));
        assertSerializationError(spec.serialize(result.message().get()), "only parse");
    }

    @Test
    void test_withUnknown_tooFewBytes_failsAtItsStartWithMaskedRest() {
        PacqSpec<Spec> spec = spec().withField(A, Layers.asciiText(1)).withUnknown(3).build();

        ParseResult<Spec> result = spec.parse(ascii("a??"));

        assertThat(result.error().get().byteOffset()).isEqualTo(1);
        assertUnknown(result.rootNode().children().last(), 1, 2);
    }

    @Test
    void test_withUnknown_negativeLength_throwsIllegalArgumentException() {
        assertThatThrownBy(() -> spec().withUnknown(-1)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void test_failWith_topLevel_keepsTheFieldsMasksTheRestAndReturnsTheError() {
        ParseError error = ParseError.of(3, "8 bitmap bytes", "2 readable");
        PacqSpec<Spec> spec = spec().withField(A, Layers.asciiText(2)).failWith(error).build();
        PacqBuf source = ascii("ab??");

        ParseResult<Spec> result = spec.parse(source);

        assertThat(result.error()).isEqualTo(Option.some(error));
        assertRange(result.rootNode(), 0, 4);
        assertRange(result.rootNode().children().get(0), 0, 2);
        assertUnknown(result.rootNode().children().get(1), 2, 2);
        assertThat(result.rootNode().children().get(1).displayValue(source)).isEqualTo("**");
    }

    @Test
    void test_failWith_earlierFieldFails_theFieldErrorWins() {
        PacqSpec<Spec> spec = spec().withField(A, Layers.numericText(2))
                .failWith(ParseError.of(2, "scan", "scan")).build();

        assertThat(spec.parse(ascii("1x")).error().get().expected()).isNotEqualTo("scan");
    }

    @Test
    void test_failWith_noBytesLeft_failsWithoutUnknownNode() {
        PacqSpec<Spec> spec = spec().withField(A, Layers.asciiText(1))
                .failWith(ParseError.of(1, "more", "end of input")).build();

        ParseResult<Spec> result = spec.parse(ascii("a"));

        assertThat(result.isFailure()).isTrue();
        assertThat(result.rootNode().children()).hasSize(1);
    }

    @Test
    void test_failAtUnknown_topLevel_restIsMaskedAndTheErrorIsAtItsStart() {
        PacqSpec<Spec> spec = spec().withField(A, Layers.asciiText(2))
                .failAtUnknown("a declared field", "field 61").build();
        PacqBuf source = ascii("ab??");

        ParseResult<Spec> result = spec.parse(source);

        assertThat(result.error()).isEqualTo(Option.some(ParseError.of(2, "a declared field", "field 61")));
        assertUnknown(result.rootNode().children().last(), 2, 2);
        assertThat(result.rootNode().children().last().displayValue(source)).isEqualTo("**");
    }

    @Test
    void test_scanEnd_insideChildFormat_offsetsAreAbsoluteAndTheParentRestIsMasked() {
        PacqSpec<Child> failing = child().withField(CHILD_A, Layers.asciiText(1))
                .failWith(ParseError.of(1, "a tag", "0x3F")).build();
        PacqSpec<Child> undeclared = child().withField(CHILD_A, Layers.asciiText(1))
                .failAtUnknown("a declared field", "field 9").build();

        assertChildScanEnd(failing);
        assertChildScanEnd(undeclared);
    }

    private static void assertChildScanEnd(PacqSpec<Child> childSpec) {
        PacqSpec<Spec> spec = spec()
                .withField(A, Layers.asciiText(1))
                .withChildFormat(NESTED, 3, childSpec).prefix(PrefixKind.LENGTH, 1, digits(1))
                .withField(B, Layers.asciiText(2))
                .build();

        ParseResult<Spec> result = spec.parse(ascii("x3a??yz"));

        ParseError error = result.error().get();
        assertThat(error.byteOffset()).isEqualTo(2);
        assertThat(error.deepest().byteOffset()).isEqualTo(3);
        assertThat(error.deepest().message()).startsWith("Parse error at byte 3:");
        FieldNode root = result.rootNode();
        assertRange(root, 0, 7);
        assertThat(root.children()).hasSize(3);
        FieldNode nested = root.children().get(1);
        assertRange(nested, 1, 4);
        assertRange(nested.children().get(0), 2, 1);
        assertUnknown(nested.children().get(1), 3, 2);
        assertUnknown(root.children().get(2), 5, 2);
        assertThat(nested.isCoverageComplete()).isTrue();
        assertThat(root.isCoverageComplete()).isTrue();
    }

    @Test
    void test_scanEnd_anyDeclarationAfterIt_throwsIllegalStateException() {
        ParseError error = ParseError.of(0, "x", "y");
        List<Consumer<PacqSpec.Builder<Spec>>> declarations = List.of(
                builder -> builder.withField(B, Layers.asciiText(1)),
                builder -> builder.withChildFormat(NESTED, 1, child().build()),
                builder -> builder.withUnknown(1),
                builder -> builder.failWith(error),
                builder -> builder.failAtUnknown("x", "y"),
                builder -> builder.name("x"),
                builder -> builder.prefix(PrefixKind.TAG, 1));

        for (Consumer<PacqSpec.Builder<Spec>> declaration : declarations) {
            assertThatThrownBy(() -> declaration.accept(
                    spec().withField(A, Layers.asciiText(1)).failWith(error)))
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("end the declaration");
            assertThatThrownBy(() -> declaration.accept(
                    spec().withField(A, Layers.asciiText(1)).failAtUnknown("x", "y")))
                    .isInstanceOf(IllegalStateException.class);
        }
    }

    @Test
    void test_scanEnd_serialize_returnsSerializationError() {
        PacqSpec<Spec> spec = spec().withField(A, Layers.asciiText(1)).failAtUnknown("x", "y").build();
        Message<Spec> message = MessageBuilder.<Spec>forSpec(new Spec() {}).withField(A, "a").build();

        assertSerializationError(spec.serialize(message), "only parse");
    }
}
