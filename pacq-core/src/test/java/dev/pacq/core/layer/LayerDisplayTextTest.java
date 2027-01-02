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
package dev.pacq.core.layer;

import cz.gil.outcome.Outcome;
import dev.pacq.core.FieldKey;
import dev.pacq.core.PacqBuf;
import dev.pacq.core.PacqSpec;
import dev.pacq.core.ParseResult;
import dev.pacq.core.field.FieldNode;
import dev.pacq.core.sensitivity.FieldSensitivity;
import dev.pacq.core.trace.Trace;
import io.vavr.collection.List;
import io.vavr.control.Option;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.HexFormat;

import static org.assertj.core.api.Assertions.assertThat;

/** {@link Layer#displayText(Object)}: what a trace shows of a value that is not a {@code String}. */
class LayerDisplayTextTest {

    private enum Parcel { MARKER }

    private static final FieldKey<Parcel, byte[]> SEAL = FieldKey.of(1);

    /** Octets written as hex digits, shown as those digits in upper case. */
    private static final class HexOctets implements Layer<String, byte[]> {
        @Override
        public Outcome<byte[]> parse(String input, ParseCtx ctx) {
            return Outcome.success(HexFormat.of().parseHex(input));
        }

        @Override
        public Outcome<String> serialize(byte[] value, SerCtx ctx) {
            return Outcome.success(HexFormat.of().formatHex(value));
        }

        @Override
        public Option<String> displayText(byte[] value) {
            return Option.some(HexFormat.of().withUpperCase().formatHex(value));
        }
    }

    /** Four characters of text, reported as a field without prefixes. */
    private static final class PrefixedText implements PrefixedLayer<String> {
        @Override
        public Outcome<String> parse(PacqBuf input, ParseCtx ctx) {
            return Layers.asciiText(4).parse(input, ctx);
        }

        @Override
        public Outcome<PacqBuf> serialize(String value, SerCtx ctx) {
            return Layers.asciiText(4).serialize(value, ctx);
        }

        @Override
        public List<PrefixPart> prefixes(PacqBuf field) {
            return List.empty();
        }
    }

    private static PacqBuf wire() {
        return PacqBuf.wrap("c1d2".getBytes(StandardCharsets.US_ASCII));
    }

    private static ParseResult<Parcel> parsed(Layer<PacqBuf, byte[]> layer, FieldSensitivity sensitivity) {
        ParseResult<Parcel> result =
                PacqSpec.builder(Parcel.MARKER).withField(SEAL, layer).censor(sensitivity).build().parse(wire());
        assertThat(result.isSuccess()).isTrue();
        return result;
    }

    private static String shown(ParseResult<Parcel> result) {
        return Trace.of(result, wire()).root().children().head().displayValue();
    }

    @Test
    void test_displayText_default_isTheStringOrNothing() {
        assertThat(Layers.asciiText(2).displayText("ab")).contains("ab");
        assertThat(Layers.fixedBytes(2).displayText(new byte[] {1, 2})).isEmpty();
    }

    @Test
    void test_displayText_composedLayer_isTheOneOfTheLastLayer() {
        byte[] octets = {(byte) 0xC1, (byte) 0xD2};

        assertThat(Layers.asciiText(4).then(new HexOctets()).displayText(octets)).contains("C1D2");
        assertThat(new PrefixedText().then(new HexOctets()).displayText(octets)).contains("C1D2");
    }

    @Test
    void test_trace_fieldThatIsNotSensitive_showsTheTextOfItsLayer() {
        assertThat(shown(parsed(Layers.asciiText(4).then(new HexOctets()), FieldSensitivity.none()))).isEqualTo("C1D2");
        assertThat(shown(parsed(new PrefixedText().then(new HexOctets()), FieldSensitivity.none()))).isEqualTo("C1D2");
        assertThat(shown(parsed(Layers.fixedBytes(4), FieldSensitivity.none()))).isEqualTo("63316432");
    }

    @Test
    void test_trace_sensitiveField_doesNotShowTheTextOfItsLayer() {
        for (FieldSensitivity sensitivity : List.of(FieldSensitivity.masked(), FieldSensitivity.hidden())) {
            ParseResult<Parcel> result = parsed(Layers.asciiText(4).then(new HexOctets()), sensitivity);

            assertThat(shown(result)).doesNotContainIgnoringCase("C1D2").doesNotContain("63316432");
            assertThat(Trace.of(result, wire()).toString()).doesNotContainIgnoringCase("C1D2");
            assertThat(result.toString()).doesNotContainIgnoringCase("C1D2");
        }
    }

    /** Text whose ASCII bytes were sent as hex characters. */
    private static final class HexOfText implements Layer<String, String> {
        @Override
        public Outcome<String> parse(String input, ParseCtx ctx) {
            return Outcome.success(new String(HexFormat.of().parseHex(input), StandardCharsets.ISO_8859_1));
        }

        @Override
        public Outcome<String> serialize(String value, SerCtx ctx) {
            return Outcome.success(HexFormat.of().formatHex(value.getBytes(StandardCharsets.ISO_8859_1)));
        }
    }

    private static String shownByACustomTransform(String wire, String result) {
        FieldKey<Parcel, String> label = FieldKey.of(2);
        PacqBuf buf = PacqBuf.wrap(wire.getBytes(StandardCharsets.US_ASCII));
        ParseResult<Parcel> parsed = PacqSpec.builder(Parcel.MARKER)
                .withField(label, Layers.asciiText(wire.length()).then(new HexOfText()))
                .censor(FieldSensitivity.custom(
                        value -> PacqBuf.wrap(result.getBytes(StandardCharsets.ISO_8859_1))))
                .build().parse(buf);
        assertThat(parsed.isSuccess()).isTrue();
        return Trace.of(parsed, buf).root().children().head().displayValue();
    }

    @Test
    void test_trace_customResultOfATextSentInHex_isShownAsText() {
        assertThat(shownByACustomTransform("4a4B", "J*")).isEqualTo("J*");
        assertThat(shownByACustomTransform("4a4B", "J\u0001")).isEqualTo("4A01");
        // not the ASCII form of the text
        assertThat(shownByACustomTransform("4ae9", "J*")).isEqualTo("4A2A");
    }

    @Test
    void test_toString_ofTheNode_doesNotHoldTheText() {
        FieldNode node = parsed(Layers.asciiText(4).then(new HexOctets()), FieldSensitivity.none())
                .rootNode().children().head();

        assertThat(node.rawText()).isNotEmpty();
        assertThat(node.toString()).doesNotContainIgnoringCase("C1D2");
    }
}
