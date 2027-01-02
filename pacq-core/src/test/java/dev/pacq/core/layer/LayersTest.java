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
import dev.pacq.core.PacqBuf;
import dev.pacq.core.outcome.ParseError;
import dev.pacq.core.outcome.SerializationError;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Unit tests for the {@link Layers} primitive factory: fixedBytes, asciiText, numericText,
 * strict {@code bcd()}, and lenient {@code bcdTrack()}.
 *
 * <p>Test naming follows the {@code test_<action>_<when>_<expected>} snake_case convention.
 * Layout follows AAA (Arrange / Act / Assert) with blank-line separation.
 */
class LayersTest {

    // -----------------------------------------------------------------------
    // Helpers
    // -----------------------------------------------------------------------

    private static final ParseCtx CTX_ZERO = ParseCtx.at(0);
    private static final SerCtx SER_CTX = SerCtx.INSTANCE;

    private static <T> void assertSuccess(Outcome<T> result, T expected) {
        assertThat(result.isSuccess()).as("expected success but got failure").isTrue();
        assertThat(result.get()).isEqualTo(expected);
    }

    private static <T> ParseError assertFailureParse(Outcome<T> result) {
        assertThat(result.isFailure()).as("expected failure but got success").isTrue();
        return (ParseError) ((Outcome.Failure<T>) result).cause();
    }

    private static <T> SerializationError assertFailureSer(Outcome<T> result) {
        assertThat(result.isFailure()).as("expected failure but got success").isTrue();
        return (SerializationError) ((Outcome.Failure<T>) result).cause();
    }

    // -----------------------------------------------------------------------
    // fixedBytes — parse happy path
    // -----------------------------------------------------------------------

    @Test
    void test_fixedBytes_parse_exactLength_returnsBytes() {
        Layer<PacqBuf, byte[]> layer = Layers.fixedBytes(3);
        PacqBuf buf = PacqBuf.wrap(new byte[]{1, 2, 3});

        Outcome<byte[]> result = layer.parse(buf, CTX_ZERO);

        assertSuccess(result, new byte[]{1, 2, 3});
    }

    @Test
    void test_fixedBytes_parse_shortRead_returnsParseError() {
        Layer<PacqBuf, byte[]> layer = Layers.fixedBytes(5);
        PacqBuf buf = PacqBuf.wrap(new byte[]{1, 2});

        Outcome<byte[]> result = layer.parse(buf, ParseCtx.at(3));

        ParseError err = assertFailureParse(result);
        assertThat(err.byteOffset()).isEqualTo(3);
        assertThat(err.expected()).contains("5");
    }

    @Test
    void test_fixedBytes_parse_returnsDefensiveCopy() {
        Layer<PacqBuf, byte[]> layer = Layers.fixedBytes(2);
        byte[] original = {10, 20};
        PacqBuf buf = PacqBuf.wrap(original);

        Outcome<byte[]> result = layer.parse(buf, CTX_ZERO);

        byte[] parsed = result.get();
        // Mutate the returned array — must not affect anything else
        parsed[0] = (byte) 99;
        assertThat(parsed[0]).isEqualTo((byte) 99);
        // The original array has been transferred to buf (wrap = ownership transfer),
        // so we just verify the returned array is a separate object
        assertThat(parsed).isNotSameAs(original);
    }

    // -----------------------------------------------------------------------
    // fixedBytes — serialize happy path and failures
    // -----------------------------------------------------------------------

    @Test
    void test_fixedBytes_serialize_correctLength_returnsPacqBuf() {
        Layer<PacqBuf, byte[]> layer = Layers.fixedBytes(3);

        Outcome<PacqBuf> result = layer.serialize(new byte[]{5, 6, 7}, SER_CTX);

        assertThat(result.isSuccess()).isTrue();
        PacqBuf buf = result.get();
        assertThat(buf.readableBytes()).isEqualTo(3);
        assertThat(buf.readBytes(3)).isEqualTo(new byte[]{5, 6, 7});
    }

    @Test
    void test_fixedBytes_serialize_wrongLength_returnsSerializationError() {
        Layer<PacqBuf, byte[]> layer = Layers.fixedBytes(4);

        Outcome<PacqBuf> result = layer.serialize(new byte[]{1, 2}, SER_CTX);

        SerializationError err = assertFailureSer(result);
        assertThat(err.message()).contains("4").contains("2");
    }

    @Test
    void test_fixedBytes_serialize_returnsDefensiveCopy() {
        Layer<PacqBuf, byte[]> layer = Layers.fixedBytes(2);
        byte[] input = {11, 22};

        Outcome<PacqBuf> result = layer.serialize(input, SER_CTX);

        // Mutate input after serialize — the PacqBuf should be isolated
        input[0] = (byte) 99;
        PacqBuf buf = result.get();
        // The buf was created from a defensive copy, so byte 0 should still be 11
        assertThat(buf.getByte(0)).isEqualTo((byte) 11);
    }

    @Test
    void test_fixedBytes_negativeLength_throwsIllegalArgumentException() {
        assertThatThrownBy(() -> Layers.fixedBytes(-1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("-1");
    }

    @Test
    void test_fixedBytes_parse_nullInput_throwsNullPointerException() {
        Layer<PacqBuf, byte[]> layer = Layers.fixedBytes(2);
        assertThatThrownBy(() -> layer.parse(null, CTX_ZERO))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void test_fixedBytes_parse_nullCtx_throwsNullPointerException() {
        Layer<PacqBuf, byte[]> layer = Layers.fixedBytes(2);
        assertThatThrownBy(() -> layer.parse(PacqBuf.wrap(new byte[]{1, 2}), null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void test_fixedBytes_serialize_nullValue_throwsNullPointerException() {
        Layer<PacqBuf, byte[]> layer = Layers.fixedBytes(2);
        assertThatThrownBy(() -> layer.serialize(null, SER_CTX))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void test_fixedBytes_serialize_nullCtx_throwsNullPointerException() {
        Layer<PacqBuf, byte[]> layer = Layers.fixedBytes(2);
        assertThatThrownBy(() -> layer.serialize(new byte[]{1, 2}, null))
                .isInstanceOf(NullPointerException.class);
    }

    // -----------------------------------------------------------------------
    // asciiText — parse and serialize
    // -----------------------------------------------------------------------

    @Test
    void test_asciiText_parse_happyPath_returnsString() {
        Layer<PacqBuf, String> layer = Layers.asciiText(5);
        PacqBuf buf = PacqBuf.wrap("Hello".getBytes(java.nio.charset.StandardCharsets.US_ASCII));

        Outcome<String> result = layer.parse(buf, CTX_ZERO);

        assertSuccess(result, "Hello");
    }

    @Test
    void test_asciiText_parse_shortRead_returnsParseError() {
        Layer<PacqBuf, String> layer = Layers.asciiText(10);
        PacqBuf buf = PacqBuf.wrap("Hi".getBytes(java.nio.charset.StandardCharsets.US_ASCII));

        Outcome<String> result = layer.parse(buf, ParseCtx.at(7));

        ParseError err = assertFailureParse(result);
        assertThat(err.byteOffset()).isEqualTo(7);
    }

    @Test
    void test_asciiText_serialize_happyPath_returnsPacqBuf() {
        Layer<PacqBuf, String> layer = Layers.asciiText(5);

        Outcome<PacqBuf> result = layer.serialize("World", SER_CTX);

        assertThat(result.isSuccess()).isTrue();
        PacqBuf buf = result.get();
        assertThat(buf.readableBytes()).isEqualTo(5);
        assertThat(new String(buf.readBytes(5), java.nio.charset.StandardCharsets.US_ASCII))
                .isEqualTo("World");
    }

    @Test
    void test_asciiText_serialize_lengthMismatch_returnsSerializationError() {
        Layer<PacqBuf, String> layer = Layers.asciiText(5);

        Outcome<PacqBuf> result = layer.serialize("Hi", SER_CTX);

        assertFailureSer(result);
    }

    @Test
    void test_asciiText_roundTrip_parseThenSerialize() {
        Layer<PacqBuf, String> layer = Layers.asciiText(4);
        PacqBuf buf = PacqBuf.wrap("ABCD".getBytes(java.nio.charset.StandardCharsets.US_ASCII));

        Outcome<String> parsed = layer.parse(buf, CTX_ZERO);
        Outcome<PacqBuf> serialized = layer.serialize(parsed.get(), SER_CTX);

        assertThat(serialized.isSuccess()).isTrue();
        assertThat(serialized.get().readableBytes()).isEqualTo(4);
    }

    @Test
    void test_asciiText_parse_byteAbove7F_returnsParseErrorAtThatByte() {
        Layer<PacqBuf, String> layer = Layers.asciiText(4);
        PacqBuf buf = PacqBuf.wrap(new byte[] {'A', 0x7F, (byte) 0x80, (byte) 0xE1});

        Outcome<String> result = layer.parse(buf, ParseCtx.at(10));

        ParseError err = assertFailureParse(result);
        assertThat(err.byteOffset()).isEqualTo(12);
        assertThat(err.expected()).isEqualTo("US-ASCII byte (< 0x80)");
        assertThat(err.observed()).isEqualTo("0x80");
    }

    @Test
    void test_asciiText_parse_byte7F_isAccepted() {
        Outcome<String> result = Layers.asciiText(2).parse(PacqBuf.wrap(new byte[] {0x00, 0x7F}), CTX_ZERO);

        assertSuccess(result, "\u0000\u007F");
    }

    @Test
    void test_asciiText_serialize_characterAbove7F_returnsSerializationError() {
        Outcome<PacqBuf> result = Layers.asciiText(4).serialize("AB\u00E1D", SER_CTX);

        SerializationError err = assertFailureSer(result);
        assertThat(err.message()).contains("index 2").contains("0xE1");
    }

    @Test
    void test_bcdFixed_wrongLength_errorTextDoesNotContainTheValue() {
        SerializationError err = assertFailureSer(Layers.bcd(2).serialize("4111111111111111", SER_CTX));

        assertThat(err.message()).doesNotContain("4111").contains("2 packed bytes").contains("8 bytes");
    }

    @Test
    void test_bcdTrackFixed_wrongLength_errorTextDoesNotContainTheValue() {
        SerializationError err = assertFailureSer(
                Layers.bcdTrack(2).serialize("4111111111111111D2912", SER_CTX));

        assertThat(err.message()).doesNotContain("4111").doesNotContain("D29")
                .contains("2 packed bytes").contains("11 bytes");
    }

    @Test
    void test_bcdFixedAndBcdTrackFixed_invalidCharacter_errorTextNamesOnlyThePosition() {
        SerializationError strict = assertFailureSer(Layers.bcd(2).serialize("41X1", SER_CTX));
        SerializationError lenient = assertFailureSer(Layers.bcdTrack(2).serialize("41X1", SER_CTX));

        assertThat(strict.message()).doesNotContain("X").contains("index 2").contains("0-9");
        assertThat(lenient.message()).doesNotContain("X").contains("index 2").contains("0-9 or A-F");
    }

    @Test
    void test_bcdAndBcdTrack_invalidCharacter_errorTextNamesOnlyThePosition() {
        SerializationError strict = assertFailureSer(Layers.bcd().serialize("41X1", SER_CTX));
        SerializationError lenient = assertFailureSer(Layers.bcdTrack().serialize("41X1", SER_CTX));

        assertThat(strict.message()).doesNotContain("X").contains("index 2").contains("0-9");
        assertThat(lenient.message()).doesNotContain("X").contains("index 2").contains("0-9 or A-F");
    }

    @Test
    void test_bcdFixed_parseInvalidNibble_errorTextNamesOnlyThePosition() {
        ParseError high = assertFailureParse(
                Layers.bcd(2).parse(PacqBuf.wrap(new byte[] {0x41, (byte) 0xD1}), ParseCtx.at(5)));
        ParseError low = assertFailureParse(
                Layers.bcd(2).parse(PacqBuf.wrap(new byte[] {0x41, 0x1D}), ParseCtx.at(5)));

        assertThat(high.byteOffset()).isEqualTo(6);
        assertThat(high.message()).doesNotContain("0xD").contains("high nibble");
        assertThat(low.byteOffset()).isEqualTo(6);
        assertThat(low.message()).doesNotContain("0xD").contains("low nibble");
    }

    @Test
    void test_asciiText_negativeLength_throwsIllegalArgumentException() {
        assertThatThrownBy(() -> Layers.asciiText(-1))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // -----------------------------------------------------------------------
    // text — one byte per character
    // -----------------------------------------------------------------------

    private static byte[] everyByte() {
        byte[] all = new byte[256];
        for (int i = 0; i < all.length; i++) {
            all[i] = (byte) i;
        }
        return all;
    }

    @Test
    void test_text_parse_everyByteValue_isOneCharacterOfTheSameNumber() {
        String text = Layers.text(256).parse(PacqBuf.wrap(everyByte()), CTX_ZERO).get();

        assertThat(text).hasSize(256);
        for (int i = 0; i < 256; i++) {
            assertThat((int) text.charAt(i)).isEqualTo(i);
        }
    }

    @Test
    void test_text_serialize_writesAsciiAndNamesThePositionOfAnotherCharacter() {
        Layer<PacqBuf, String> layer = Layers.text(4);

        assertThat(layer.serialize("AB\u007FD", SER_CTX).get().getBytes(0, 4)).containsExactly('A', 'B', 0x7F, 'D');
        assertThat(assertFailureSer(layer.serialize("AB\u00E1D", SER_CTX)).message())
                .contains("index 2").contains("US-ASCII").doesNotContain("\u00E1");
        assertFailureSer(layer.serialize("ABC", SER_CTX));
        assertFailureSer(layer.serialize("ABCDE", SER_CTX));
    }

    @Test
    void test_text_everyCodePage_reads256CharactersAndWritesBackThoseItDefines() {
        java.util.Map<String, Integer> undefined = java.util.Map.of("US-ASCII", 128, "ISO-8859-1", 0, "ISO-8859-2", 0,
                "ISO-8859-15", 0, "windows-1250", 5, "windows-1252", 5, "IBM037", 0, "IBM273", 0, "IBM500", 0,
                "IBM1047", 0);
        java.util.Set<String> twoLineFeeds = java.util.Set.of("IBM037", "IBM273", "IBM500");
        undefined.forEach((name, count) -> {
            java.nio.charset.Charset charset = java.nio.charset.Charset.forName(name);
            String text = Layers.text(256, charset).parse(PacqBuf.wrap(everyByte()), CTX_ZERO).get();

            assertThat(text).as(name).hasSize(256);
            assertThat(text.chars().filter(c -> c == 0xFFFD).count()).as(name).isEqualTo((long) count);
            for (int i = 0; i < 256; i++) {
                Outcome<PacqBuf> written = Layers.text(1, charset).serialize(text.substring(i, i + 1), SER_CTX);
                if (text.charAt(i) == 0xFFFD) {
                    assertFailureSer(written);
                } else {
                    int expected = i == 0x25 && twoLineFeeds.contains(name) ? 0x15 : i;
                    assertThat(written.get().getUnsignedByte(0)).as("%s byte %d", name, i).isEqualTo(expected);
                }
            }
        });
    }

    @Test
    void test_text_codePage_decidesTheLetter() {
        byte[] wire = {(byte) 0x8A, (byte) 0xE8};
        java.nio.charset.Charset windows1250 = java.nio.charset.Charset.forName("windows-1250");

        assertSuccess(Layers.text(2, windows1250).parse(PacqBuf.wrap(wire), CTX_ZERO), "\u0160\u010D");
        assertSuccess(Layers.text(2).parse(PacqBuf.wrap(wire), CTX_ZERO), "\u008A\u00E8");
    }

    @Test
    void test_text_ebcdic_hasItsOwnBytesForLettersAndDigits() {
        byte[] wire = {(byte) 0xC1, (byte) 0x81, (byte) 0xE9, (byte) 0x40, (byte) 0xF0, (byte) 0xF9, (byte) 0x4A};
        java.util.Map<String, String> texts = java.util.Map.of("IBM037", "AaZ 09\u00A2", "IBM273", "AaZ 09\u00C4",
                "IBM500", "AaZ 09[", "IBM1047", "AaZ 09\u00A2");

        texts.forEach((name, text) -> {
            Layer<PacqBuf, String> layer = Layers.text(7, java.nio.charset.Charset.forName(name));
            assertSuccess(layer.parse(PacqBuf.wrap(wire), CTX_ZERO), text);
            assertThat(layer.serialize(text, SER_CTX).get().getBytes(0, 7)).as(name).isEqualTo(wire);
            assertThat(layer.displayText(text)).as(name).contains(text);
            assertThat(assertFailureSer(layer.serialize("abc\u20ACdef", SER_CTX)).message())
                    .contains("index 3").contains(name);
        });
    }

    @Test
    void test_text_shortRead_returnsParseErrorAndLeavesTheReaderIndex() {
        PacqBuf buf = PacqBuf.wrap(new byte[] {'A', (byte) 0xE1});

        assertThat(assertFailureParse(Layers.text(3).parse(buf, ParseCtx.at(7))).byteOffset()).isEqualTo(7);
        assertThat(buf.readerIndex()).isZero();
        assertSuccess(Layers.text(0).parse(buf, CTX_ZERO), "");
    }

    @Test
    void test_text_wrongArgument_throws() {
        for (String refused : java.util.List.of("UTF-8", "UTF-16", "windows-1251", "ISO-8859-7", "IBM930", "IBM01140")) {
            assertThatThrownBy(() -> Layers.text(1, java.nio.charset.Charset.forName(refused)))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining(refused)
                    .hasMessageContaining("windows-1250");
        }
        assertThatThrownBy(() -> Layers.text(-1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Layers.text(1, null)).isInstanceOf(NullPointerException.class);
    }

    // -----------------------------------------------------------------------
    // numericText — happy path and failure cases
    // -----------------------------------------------------------------------

    @Test
    void test_numericText_parse_happyPath_returnsDigitString() {
        Layer<PacqBuf, String> layer = Layers.numericText(6);
        PacqBuf buf = PacqBuf.wrap("123456".getBytes(java.nio.charset.StandardCharsets.US_ASCII));

        Outcome<String> result = layer.parse(buf, CTX_ZERO);

        assertSuccess(result, "123456");
    }

    @Test
    void test_numericText_parse_nonDigitByte_returnsParseError() {
        Layer<PacqBuf, String> layer = Layers.numericText(3);
        // '1', 'A', '3' — second byte is non-digit
        PacqBuf buf = PacqBuf.wrap(new byte[]{'1', 'A', '3'});

        Outcome<String> result = layer.parse(buf, ParseCtx.at(10));

        ParseError err = assertFailureParse(result);
        // Error offset should be at the non-digit position: base 10 + index 1 = 11
        assertThat(err.byteOffset()).isEqualTo(11);
        assertThat(err.expected()).contains("digit");
    }

    @Test
    void test_numericText_parse_shortRead_returnsParseError() {
        Layer<PacqBuf, String> layer = Layers.numericText(5);
        PacqBuf buf = PacqBuf.wrap("12".getBytes(java.nio.charset.StandardCharsets.US_ASCII));

        Outcome<String> result = layer.parse(buf, CTX_ZERO);

        assertFailureParse(result);
    }

    @Test
    void test_numericText_serialize_validDigits_returnsPacqBuf() {
        Layer<PacqBuf, String> layer = Layers.numericText(4);

        Outcome<PacqBuf> result = layer.serialize("0042", SER_CTX);

        assertThat(result.isSuccess()).isTrue();
        byte[] bytes = result.get().readBytes(4);
        assertThat(new String(bytes, java.nio.charset.StandardCharsets.US_ASCII)).isEqualTo("0042");
    }

    @Test
    void test_numericText_serialize_nonDigitChar_returnsSerializationError() {
        Layer<PacqBuf, String> layer = Layers.numericText(3);

        Outcome<PacqBuf> result = layer.serialize("1A3", SER_CTX);

        SerializationError err = assertFailureSer(result);
        assertThat(err.message()).contains("index 1").doesNotContain("A");
    }

    @Test
    void test_numericText_serialize_lengthMismatch_returnsSerializationError() {
        Layer<PacqBuf, String> layer = Layers.numericText(4);

        Outcome<PacqBuf> result = layer.serialize("123", SER_CTX);

        assertFailureSer(result);
    }

    @Test
    void test_numericText_negativeLength_throwsIllegalArgumentException() {
        assertThatThrownBy(() -> Layers.numericText(-1))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // -----------------------------------------------------------------------
    // bcd (STRICT) — happy path and nibble A..F rejection
    // -----------------------------------------------------------------------

    @Test
    void test_bcd_parse_happyPath_returnsDigitString() {
        Layer<PacqBuf, String> layer = Layers.bcd();
        // 0x12 0x34 → "1234"
        PacqBuf buf = PacqBuf.wrap(new byte[]{0x12, 0x34});

        Outcome<String> result = layer.parse(buf, CTX_ZERO);

        assertSuccess(result, "1234");
    }

    @Test
    void test_bcd_parse_nibbleAF_highNibble_returnsParseError() {
        Layer<PacqBuf, String> layer = Layers.bcd();
        // 0x1A — low nibble A is invalid for strict BCD
        PacqBuf buf = PacqBuf.wrap(new byte[]{0x1A});

        Outcome<String> result = layer.parse(buf, ParseCtx.at(2));

        ParseError err = assertFailureParse(result);
        assertThat(err.byteOffset()).isEqualTo(2);
        assertThat(err.expected()).contains("BCD");
    }

    @Test
    void test_bcd_parse_nibbleAF_highNibbleOnly_returnsParseError() {
        Layer<PacqBuf, String> layer = Layers.bcd();
        // 0xA1 — high nibble A is invalid
        PacqBuf buf = PacqBuf.wrap(new byte[]{(byte) 0xA1});

        Outcome<String> result = layer.parse(buf, CTX_ZERO);

        assertFailureParse(result);
    }

    @Test
    void test_bcd_parse_emptyBuffer_returnsEmptyString() {
        Layer<PacqBuf, String> layer = Layers.bcd();
        PacqBuf buf = PacqBuf.wrap(new byte[0]);

        Outcome<String> result = layer.parse(buf, CTX_ZERO);

        assertSuccess(result, "");
    }

    @Test
    void test_bcd_serialize_evenDigits_returnsPackedBytes() {
        Layer<PacqBuf, String> layer = Layers.bcd();

        Outcome<PacqBuf> result = layer.serialize("1234", SER_CTX);

        assertThat(result.isSuccess()).isTrue();
        byte[] bytes = result.get().readBytes(2);
        assertThat(bytes).isEqualTo(new byte[]{0x12, 0x34});
    }

    @Test
    void test_bcd_serialize_oddDigits_leftPadsWithZero() {
        Layer<PacqBuf, String> layer = Layers.bcd();

        Outcome<PacqBuf> result = layer.serialize("123", SER_CTX);

        assertThat(result.isSuccess()).isTrue();
        byte[] bytes = result.get().readBytes(2);
        // "0123" → 0x01 0x23
        assertThat(bytes).isEqualTo(new byte[]{0x01, 0x23});
    }

    @Test
    void test_bcd_serialize_nonDigitChar_returnsSerializationError() {
        Layer<PacqBuf, String> layer = Layers.bcd();

        Outcome<PacqBuf> result = layer.serialize("12A4", SER_CTX);

        SerializationError err = assertFailureSer(result);
        assertThat(err.message()).doesNotContain("A").contains("index 2");
    }

    @Test
    void test_bcd_parse_nullInput_throwsNullPointerException() {
        Layer<PacqBuf, String> layer = Layers.bcd();
        assertThatThrownBy(() -> layer.parse(null, CTX_ZERO))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void test_bcd_serialize_nullValue_throwsNullPointerException() {
        Layer<PacqBuf, String> layer = Layers.bcd();
        assertThatThrownBy(() -> layer.serialize(null, SER_CTX))
                .isInstanceOf(NullPointerException.class);
    }

    // -----------------------------------------------------------------------
    // bcdTrack (LENIENT) — permits A..F nibbles
    // -----------------------------------------------------------------------

    @Test
    void test_bcdTrack_parse_happyPath_returnsDigitString() {
        Layer<PacqBuf, String> layer = Layers.bcdTrack();
        // 0x12 0x34 → "1234"
        PacqBuf buf = PacqBuf.wrap(new byte[]{0x12, 0x34});

        Outcome<String> result = layer.parse(buf, CTX_ZERO);

        assertSuccess(result, "1234");
    }

    @Test
    void test_bcdTrack_parse_nibbleAF_permittedAsHexChar_returnsString() {
        Layer<PacqBuf, String> layer = Layers.bcdTrack();
        // 0x1A — the SAME byte that bcd() REJECTS; bcdTrack() should ACCEPT it
        PacqBuf buf = PacqBuf.wrap(new byte[]{0x1A});

        Outcome<String> result = layer.parse(buf, CTX_ZERO);

        // Lenient: low nibble A → 'A' character
        assertSuccess(result, "1A");
    }

    @Test
    void test_bcdTrack_parse_trackSeparatorD_isPermitted() {
        Layer<PacqBuf, String> layer = Layers.bcdTrack();
        // 0x5D — common Track-2 separator pattern: '5' then 'D'
        PacqBuf buf = PacqBuf.wrap(new byte[]{0x5D});

        Outcome<String> result = layer.parse(buf, CTX_ZERO);

        assertSuccess(result, "5D");
    }

    @Test
    void test_bcdTrack_parse_padNibbleF_isPermitted() {
        Layer<PacqBuf, String> layer = Layers.bcdTrack();
        // 0xFF — both nibbles are F (pad nibbles)
        PacqBuf buf = PacqBuf.wrap(new byte[]{(byte) 0xFF});

        Outcome<String> result = layer.parse(buf, CTX_ZERO);

        assertSuccess(result, "FF");
    }

    /**
     * The SAME {@code 0x1A} byte that {@link Layers#bcd()} REJECTS
     * is ACCEPTED by {@link Layers#bcdTrack()}.
     *
     * <p>This asserts strict-vs-lenient are distinct layer TYPES, not one layer with a flag.
     */
    @Test
    void test_strictVsLenientBcd_sameInput_exhibitsDifferentBehavior() {
        // Same input byte 0x1A, strict rejects, lenient accepts
        byte[] data = {0x1A};

        Layer<PacqBuf, String> strictLayer = Layers.bcd();
        Layer<PacqBuf, String> lenientLayer = Layers.bcdTrack();

        Outcome<String> strictResult = strictLayer.parse(PacqBuf.wrap(data), CTX_ZERO);
        Outcome<String> lenientResult = lenientLayer.parse(PacqBuf.wrap(Arrays.copyOf(data, data.length)), CTX_ZERO);

        // Strict rejects
        assertThat(strictResult.isFailure())
                .as("strict bcd() must reject nibble A..F")
                .isTrue();

        // Lenient accepts and decodes 'A' as the character 'A'
        assertThat(lenientResult.isSuccess())
                .as("lenient bcdTrack() must accept nibble A..F")
                .isTrue();
        assertThat(lenientResult.get()).isEqualTo("1A");
    }

    @Test
    void test_bcdTrack_serialize_validTrackData_returnsPacked() {
        Layer<PacqBuf, String> layer = Layers.bcdTrack();

        Outcome<PacqBuf> result = layer.serialize("5D1234F", SER_CTX);

        // "5D1234F" is odd-length — right-padded with 'F' → "5D1234FF"
        assertThat(result.isSuccess()).isTrue();
        PacqBuf buf = result.get();
        assertThat(buf.readableBytes()).isEqualTo(4);
        // 0x5D, 0x12, 0x34, 0xFF
        assertThat(buf.getByte(0)).isEqualTo((byte) 0x5D);
        assertThat(buf.getByte(1)).isEqualTo((byte) 0x12);
        assertThat(buf.getByte(2)).isEqualTo((byte) 0x34);
        assertThat(buf.getByte(3)).isEqualTo((byte) 0xFF);
    }

    @Test
    void test_bcdTrack_serialize_invalidChar_returnsSerializationError() {
        Layer<PacqBuf, String> layer = Layers.bcdTrack();

        // 'G' is not a valid track nibble character (only 0-9, A-F)
        Outcome<PacqBuf> result = layer.serialize("1G2", SER_CTX);

        SerializationError err = assertFailureSer(result);
        assertThat(err.message()).doesNotContain("G").contains("index 1");
    }

    @Test
    void test_bcdTrack_parse_emptyBuffer_returnsEmptyString() {
        Layer<PacqBuf, String> layer = Layers.bcdTrack();
        PacqBuf buf = PacqBuf.wrap(new byte[0]);

        Outcome<String> result = layer.parse(buf, CTX_ZERO);

        assertSuccess(result, "");
    }

    @Test
    void test_bcdTrack_parse_nullInput_throwsNullPointerException() {
        Layer<PacqBuf, String> layer = Layers.bcdTrack();
        assertThatThrownBy(() -> layer.parse(null, CTX_ZERO))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void test_bcdTrack_serialize_nullValue_throwsNullPointerException() {
        Layer<PacqBuf, String> layer = Layers.bcdTrack();
        assertThatThrownBy(() -> layer.serialize(null, SER_CTX))
                .isInstanceOf(NullPointerException.class);
    }

    // -----------------------------------------------------------------------
    // bcd(int) — exact-length STRICT overload
    // -----------------------------------------------------------------------

    @Test
    void test_bcdFixedLen_parse_exactLength_returnsDigitString() {
        Layer<PacqBuf, String> layer = Layers.bcd(2);
        // 0x12 0x34 followed by extra bytes that must NOT be consumed
        PacqBuf buf = PacqBuf.wrap(new byte[]{0x12, 0x34, 0x56});

        Outcome<String> result = layer.parse(buf, CTX_ZERO);

        assertSuccess(result, "1234");
        // Only 2 bytes consumed — 1 byte remains
        assertThat(buf.readableBytes()).isEqualTo(1);
    }

    @Test
    void test_bcdFixedLen_parse_underflow_returnsParseError() {
        Layer<PacqBuf, String> layer = Layers.bcd(3);
        PacqBuf buf = PacqBuf.wrap(new byte[]{0x12});

        Outcome<String> result = layer.parse(buf, ParseCtx.at(4));

        ParseError err = assertFailureParse(result);
        assertThat(err.byteOffset()).isEqualTo(4);
        assertThat(err.expected()).contains("BCD");
    }

    @Test
    void test_bcdFixedLen_parse_nibbleAF_returnsParseError() {
        Layer<PacqBuf, String> layer = Layers.bcd(1);
        PacqBuf buf = PacqBuf.wrap(new byte[]{0x1A});

        Outcome<String> result = layer.parse(buf, CTX_ZERO);

        assertFailureParse(result);
    }

    @Test
    void test_bcdFixedLen_serialize_happyPath_returnsPackedBytes() {
        Layer<PacqBuf, String> layer = Layers.bcd(2);

        Outcome<PacqBuf> result = layer.serialize("1234", SER_CTX);

        assertThat(result.isSuccess()).isTrue();
        assertThat(result.get().readBytes(2)).isEqualTo(new byte[]{0x12, 0x34});
    }

    @Test
    void test_bcdFixedLen_serialize_overLong_returnsSerializationError() {
        // bcd(2) expects exactly 2 packed bytes; "123456" packs to 3 bytes — too many
        Layer<PacqBuf, String> layer = Layers.bcd(2);

        Outcome<PacqBuf> result = layer.serialize("123456", SER_CTX);

        SerializationError err = assertFailureSer(result);
        assertThat(err.message()).contains("2").contains("3");
    }

    @Test
    void test_bcdFixedLen_serialize_underLong_returnsSerializationError() {
        // bcd(2) expects exactly 2 packed bytes; "1" packs to 1 byte (left-padded "01") — too few
        Layer<PacqBuf, String> layer = Layers.bcd(2);

        Outcome<PacqBuf> result = layer.serialize("1", SER_CTX);

        SerializationError err = assertFailureSer(result);
        assertThat(err.message()).contains("2").contains("1");
    }

    @Test
    void test_bcdFixedLen_negativeByteCount_throwsIllegalArgumentException() {
        assertThatThrownBy(() -> Layers.bcd(-1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("-1");
    }

    @Test
    void test_bcdFixedLen_midChain_composesCorrectly() {
        // Verify bcd(int) can be used mid-chain: fixedLen BCD followed by another layer.
        // Layer1: bcd(1) reads exactly 1 byte from buffer → "12"
        // Layer2: a pass-through String→Integer length layer
        Layer<PacqBuf, String> bcdLayer = Layers.bcd(1);
        Layer<String, Integer> lengthLayer = new Layer<String, Integer>() {
            @Override
            public Outcome<Integer> parse(String input, ParseCtx ctx) {
                return Outcome.success(input.length());
            }

            @Override
            public Outcome<String> serialize(Integer value, SerCtx ctx) {
                return Outcome.success("0".repeat(value));
            }
        };

        Layer<PacqBuf, Integer> composed = bcdLayer.then(lengthLayer);
        // Buffer: 0x12 (1 BCD byte → "12") followed by extra byte that must remain
        PacqBuf buf = PacqBuf.wrap(new byte[]{0x12, (byte) 0xFF});

        Outcome<Integer> result = composed.parse(buf, CTX_ZERO);

        assertThat(result.isSuccess()).isTrue();
        assertThat(result.get()).isEqualTo(2); // "12" has length 2
        // 1 byte consumed, 1 remains
        assertThat(buf.readableBytes()).isEqualTo(1);
    }

    // -----------------------------------------------------------------------
    // bcdTrack(int) — exact-length LENIENT overload
    // -----------------------------------------------------------------------

    @Test
    void test_bcdTrackFixedLen_parse_exactLength_returnsString() {
        Layer<PacqBuf, String> layer = Layers.bcdTrack(2);
        // 0x1A 0x5D — sentinel nibbles A and D are permitted
        PacqBuf buf = PacqBuf.wrap(new byte[]{0x1A, 0x5D, (byte) 0xFF});

        Outcome<String> result = layer.parse(buf, CTX_ZERO);

        assertSuccess(result, "1A5D");
        // Only 2 bytes consumed — 1 remains
        assertThat(buf.readableBytes()).isEqualTo(1);
    }

    @Test
    void test_bcdTrackFixedLen_parse_underflow_returnsParseError() {
        Layer<PacqBuf, String> layer = Layers.bcdTrack(3);
        PacqBuf buf = PacqBuf.wrap(new byte[]{0x12});

        Outcome<String> result = layer.parse(buf, ParseCtx.at(7));

        ParseError err = assertFailureParse(result);
        assertThat(err.byteOffset()).isEqualTo(7);
    }

    @Test
    void test_bcdTrackFixedLen_serialize_happyPath_returnsPackedBytes() {
        Layer<PacqBuf, String> layer = Layers.bcdTrack(2);

        Outcome<PacqBuf> result = layer.serialize("5D12", SER_CTX);

        assertThat(result.isSuccess()).isTrue();
        assertThat(result.get().readBytes(2)).isEqualTo(new byte[]{0x5D, 0x12});
    }

    @Test
    void test_bcdTrackFixedLen_serialize_overLong_returnsSerializationError() {
        // bcdTrack(2) expects exactly 2 packed bytes; "1A5D12" packs to 3 bytes — too many
        Layer<PacqBuf, String> layer = Layers.bcdTrack(2);

        Outcome<PacqBuf> result = layer.serialize("1A5D12", SER_CTX);

        SerializationError err = assertFailureSer(result);
        assertThat(err.message()).contains("2").contains("3");
    }

    @Test
    void test_bcdTrackFixedLen_serialize_underLong_returnsSerializationError() {
        // bcdTrack(2) expects exactly 2 packed bytes; "A" packs to 1 byte (right-padded "AF") — too few
        Layer<PacqBuf, String> layer = Layers.bcdTrack(2);

        Outcome<PacqBuf> result = layer.serialize("A", SER_CTX);

        SerializationError err = assertFailureSer(result);
        assertThat(err.message()).contains("2").contains("1");
    }

    @Test
    void test_bcdTrackFixedLen_negativeByteCount_throwsIllegalArgumentException() {
        assertThatThrownBy(() -> Layers.bcdTrack(-1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("-1");
    }

    @Test
    void test_bcdTrackFixedLen_midChain_composesCorrectly() {
        // bcdTrack(1) reads exactly 1 byte (e.g. the lenient BCD byte), rest stays in buf.
        Layer<PacqBuf, String> bcdTrackLayer = Layers.bcdTrack(1);
        Layer<String, Integer> lengthLayer = new Layer<String, Integer>() {
            @Override
            public Outcome<Integer> parse(String input, ParseCtx ctx) {
                return Outcome.success(input.length());
            }

            @Override
            public Outcome<String> serialize(Integer value, SerCtx ctx) {
                return Outcome.success("1A".repeat(value / 2));
            }
        };

        Layer<PacqBuf, Integer> composed = bcdTrackLayer.then(lengthLayer);
        // 0x1A → "1A" (lenient), extra byte stays
        PacqBuf buf = PacqBuf.wrap(new byte[]{0x1A, 0x23});

        Outcome<Integer> result = composed.parse(buf, CTX_ZERO);

        assertThat(result.isSuccess()).isTrue();
        assertThat(result.get()).isEqualTo(2); // "1A" has length 2
        assertThat(buf.readableBytes()).isEqualTo(1);
    }

    // -----------------------------------------------------------------------
    // ParseCtx and SerCtx
    // -----------------------------------------------------------------------

    @Test
    void test_parseCtx_at_returnsCorrectOffset() {
        ParseCtx ctx = ParseCtx.at(42);
        assertThat(ctx.absoluteOffset()).isEqualTo(42);
    }

    @Test
    void test_parseCtx_negativeOffset_throwsIllegalArgumentException() {
        assertThatThrownBy(() -> ParseCtx.at(-1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("-1");
    }

    @Test
    void test_serCtx_singleton_isNotNull() {
        // SerCtx.INSTANCE is the shared stateless singleton — verify it is non-null.
        // The Javadoc explicitly forbids identity-comparison use of INSTANCE,
        // so we do NOT assert isSameAs(SerCtx.INSTANCE) here.
        assertThat(SerCtx.INSTANCE).isNotNull();
        assertThat(SerCtx.INSTANCE).isInstanceOf(SerCtx.class);
    }

    // -----------------------------------------------------------------------
    // Never-throws for each primitive
    // -----------------------------------------------------------------------

    @Test
    void test_allPrimitives_adversarialInput_neverThrow() {
        assertThatCode(() -> {
            Outcome<byte[]> r1 = Layers.fixedBytes(99).parse(PacqBuf.wrap(new byte[0]), CTX_ZERO);
            assertThat(r1.isFailure()).isTrue();
        }).doesNotThrowAnyException();

        assertThatCode(() -> {
            Outcome<String> r2 = Layers.asciiText(99).parse(PacqBuf.wrap(new byte[0]), CTX_ZERO);
            assertThat(r2.isFailure()).isTrue();
        }).doesNotThrowAnyException();

        assertThatCode(() -> {
            Outcome<String> r3 = Layers.numericText(99).parse(PacqBuf.wrap(new byte[0]), CTX_ZERO);
            assertThat(r3.isFailure()).isTrue();
        }).doesNotThrowAnyException();
    }
}
