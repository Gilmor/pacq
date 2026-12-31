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
import dev.pacq.core.PacqBuf;
import dev.pacq.core.layer.Layer;
import dev.pacq.core.layer.ParseCtx;
import dev.pacq.core.layer.SerCtx;
import dev.pacq.core.outcome.ParseError;
import org.junit.jupiter.api.Test;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Unit tests for {@link LlvarCodec}. */
class LlvarCodecTest {

    @Test
    void test_parse_llvarPayload_decodesPrefixAndPayload() {
        Layer<PacqBuf, String> layer = LlvarCodec.llvar(19);
        PacqBuf buf = PacqBuf.wrap("165413330089010434".getBytes(StandardCharsets.US_ASCII));

        Outcome<String> result = layer.parse(buf, ParseCtx.at(0));

        assertThat(result.isSuccess()).isTrue();
        assertThat(result.get()).isEqualTo("5413330089010434");
        assertThat(buf.readerIndex()).isEqualTo(18);
    }

    @Test
    void test_serialize_llvarPayload_emitsZeroPaddedPrefixThenPayload() {
        Layer<PacqBuf, String> layer = LlvarCodec.llvar(19);

        Outcome<PacqBuf> result = layer.serialize("7031", SerCtx.INSTANCE);

        assertThat(result.isSuccess()).isTrue();
        PacqBuf out = result.get();
        assertThat(out.readBytes(out.readableBytes())).isEqualTo("047031".getBytes(StandardCharsets.US_ASCII));
    }

    @Test
    void test_serializeThenParse_llvarPayload_roundTrips() {
        Layer<PacqBuf, String> layer = LlvarCodec.llvar(99);

        Outcome<PacqBuf> serialized = layer.serialize("HELLOWORLD", SerCtx.INSTANCE);
        PacqBuf reparseBuf = PacqBuf.wrap(serialized.get().readBytes(serialized.get().readableBytes()));
        Outcome<String> reparsed = layer.parse(reparseBuf, ParseCtx.at(0));

        assertThat(reparsed.isSuccess()).isTrue();
        assertThat(reparsed.get()).isEqualTo("HELLOWORLD");
    }

    @Test
    void test_parse_lllvarPayload_readsThreeDigitPrefix() {
        Layer<PacqBuf, String> layer = LlvarCodec.lllvar(999);
        PacqBuf buf = PacqBuf.wrap("005HELLO".getBytes(StandardCharsets.US_ASCII));

        Outcome<String> result = layer.parse(buf, ParseCtx.at(0));

        assertThat(result.isSuccess()).isTrue();
        assertThat(result.get()).isEqualTo("HELLO");
    }

    @Test
    void test_serialize_lllvarPayload_emitsThreeDigitZeroPaddedPrefix() {
        Layer<PacqBuf, String> layer = LlvarCodec.lllvar(999);

        Outcome<PacqBuf> result = layer.serialize("HELLO", SerCtx.INSTANCE);

        PacqBuf out = result.get();
        assertThat(out.readBytes(out.readableBytes())).isEqualTo("005HELLO".getBytes(StandardCharsets.US_ASCII));
    }

    @Test
    void test_parse_truncatedPrefix_returnsFailureNotException() {
        Layer<PacqBuf, String> layer = LlvarCodec.llvar(19);
        PacqBuf buf = PacqBuf.wrap(new byte[]{'1'});

        Outcome<String> result = layer.parse(buf, ParseCtx.at(0));

        assertThat(result.isFailure()).isTrue();
        assertThat(buf.readerIndex()).isZero();
    }

    @Test
    void test_parse_nonDigitPrefix_returnsFailureAtCorrectAbsoluteOffset() {
        Layer<PacqBuf, String> layer = LlvarCodec.llvar(19);
        PacqBuf buf = PacqBuf.wrap("1Xhello".getBytes(StandardCharsets.US_ASCII));

        Outcome<String> result = layer.parse(buf, ParseCtx.at(5));

        assertThat(result.isFailure()).isTrue();
        Outcome.Failure<String> failure = (Outcome.Failure<String>) result;
        ParseError error = (ParseError) failure.cause();
        assertThat(error.byteOffset()).isEqualTo(6);
        assertThat(buf.readerIndex()).isZero();
    }

    @Test
    void test_parse_prefixExceedsDeclaredMax_returnsFailure() {
        Layer<PacqBuf, String> layer = LlvarCodec.llvar(19);
        PacqBuf buf = PacqBuf.wrap("20ABCDEFGHIJKLMNOPQR".getBytes(StandardCharsets.US_ASCII));

        Outcome<String> result = layer.parse(buf, ParseCtx.at(0));

        assertThat(result.isFailure()).isTrue();
        assertThat(buf.readerIndex()).isZero();
    }

    @Test
    void test_parse_truncatedPayload_returnsFailureNotException() {
        Layer<PacqBuf, String> layer = LlvarCodec.llvar(19);
        PacqBuf buf = PacqBuf.wrap("10AB".getBytes(StandardCharsets.US_ASCII));

        Outcome<String> result = layer.parse(buf, ParseCtx.at(0));

        assertThat(result.isFailure()).isTrue();
        assertThat(buf.readerIndex()).isZero();
    }

    @Test
    void test_parse_nonAsciiPayloadByte_returnsFailureAtCorrectAbsoluteOffsetAndLeavesReaderIndexUnmoved() {
        Layer<PacqBuf, String> layer = LlvarCodec.llvar(19);
        PacqBuf buf = PacqBuf.wrap(new byte[]{'0', '2', 'A', (byte) 0xFF});

        Outcome<String> result = layer.parse(buf, ParseCtx.at(0));

        assertThat(result.isFailure()).isTrue();
        Outcome.Failure<String> failure = (Outcome.Failure<String>) result;
        ParseError error = (ParseError) failure.cause();
        assertThat(error.byteOffset()).isEqualTo(3);
        assertThat(buf.readerIndex()).isZero();
    }

    @Test
    void test_serialize_nonAsciiCharacter_returnsFailureNotSilentSubstitution() {
        Layer<PacqBuf, String> layer = LlvarCodec.llvar(19);

        Outcome<PacqBuf> result = layer.serialize("HELLÖ", SerCtx.INSTANCE);

        assertThat(result.isFailure()).isTrue();
    }

    @Test
    void test_serialize_payloadExceedsDeclaredMax_returnsFailure() {
        Layer<PacqBuf, String> layer = LlvarCodec.llvar(3);

        Outcome<PacqBuf> result = layer.serialize("TOOLONG", SerCtx.INSTANCE);

        assertThat(result.isFailure()).isTrue();
    }

    @Test
    void test_llvar_maxLengthExceedsPrefixCapacity_throwsIllegalArgumentException() {
        assertThatThrownBy(() -> LlvarCodec.llvar(100)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void test_var_fourDigitPrefix_roundTripsAndRejectsOneByteOverMax() {
        Layer<PacqBuf, String> layer = LlvarCodec.var(4, 1200);
        byte[] longest = ("1200" + "A".repeat(1200)).getBytes(StandardCharsets.US_ASCII);
        byte[] tooLong = ("1201" + "A".repeat(1201)).getBytes(StandardCharsets.US_ASCII);

        Outcome<String> parsed = layer.parse(PacqBuf.wrap(longest), ParseCtx.at(0));
        Outcome<String> empty = layer.parse(PacqBuf.wrap("0000".getBytes(StandardCharsets.US_ASCII)), ParseCtx.at(0));
        PacqBuf written = layer.serialize(parsed.get(), SerCtx.INSTANCE).get();

        assertThat(parsed.get()).isEqualTo("A".repeat(1200));
        assertThat(empty.get()).isEmpty();
        assertThat(written.readBytes(written.readableBytes())).isEqualTo(longest);
        assertThat(layer.parse(PacqBuf.wrap(tooLong), ParseCtx.at(0)).isFailure()).isTrue();
    }

    @Test
    void test_var_nineDigitPrefix_readsTheLargestLengthAsAnError() {
        Layer<PacqBuf, String> layer = LlvarCodec.var(9, 999_999_999);

        Outcome<String> result = layer.parse(
                PacqBuf.wrap("999999999".getBytes(StandardCharsets.US_ASCII)), ParseCtx.at(0));

        assertThat(result.isFailure()).isTrue();
    }

    @Test
    void test_var_argumentOutOfRange_throwsIllegalArgumentException() {
        assertThatThrownBy(() -> LlvarCodec.var(0, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> LlvarCodec.var(10, 1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> LlvarCodec.var(4, 10_000)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> LlvarCodec.var(4, -1)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void test_text_nationalLetters_areReadAndNotWrittenWithoutACodePage() {
        Layer<PacqBuf, String> layer = LlvarCodec.text(5, 99_999);
        PacqBuf buf = PacqBuf.wrap("00003A\u00E1\u00FF!".getBytes(StandardCharsets.ISO_8859_1));

        assertThat(layer.parse(buf, ParseCtx.at(0)).get()).isEqualTo("A\u00E1\u00FF");
        assertThat(buf.readerIndex()).isEqualTo(8);
        assertThat(layer.serialize("A\u00E1", SerCtx.INSTANCE).isFailure()).isTrue();
        PacqBuf written = layer.serialize("AB", SerCtx.INSTANCE).get();
        assertThat(written.readBytes(written.readableBytes())).isEqualTo("00002AB".getBytes(StandardCharsets.US_ASCII));
    }

    @Test
    void test_text_codePage_readsAndWritesItsLetters() {
        Layer<PacqBuf, String> layer = LlvarCodec.text(2, 5, Charset.forName("windows-1250"));
        byte[] wire = {'0', '2', (byte) 0x8A, (byte) 0xE8};

        assertThat(layer.parse(PacqBuf.wrap(wire), ParseCtx.at(0)).get()).isEqualTo("\u0160\u010D");
        PacqBuf written = layer.serialize("\u0160\u010D", SerCtx.INSTANCE).get();
        assertThat(written.readBytes(written.readableBytes())).isEqualTo(wire);
        assertThat(layer.serialize("\u0160".repeat(6), SerCtx.INSTANCE).isFailure()).isTrue();
        assertThatThrownBy(() -> LlvarCodec.text(2, 5, StandardCharsets.UTF_8))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void test_parse_nullInput_throwsNullPointerException() {
        Layer<PacqBuf, String> layer = LlvarCodec.llvar(19);

        assertThatThrownBy(() -> layer.parse(null, ParseCtx.at(0))).isInstanceOf(NullPointerException.class);
    }

    @Test
    void test_serialize_nullValue_throwsNullPointerException() {
        Layer<PacqBuf, String> layer = LlvarCodec.llvar(19);

        assertThatThrownBy(() -> layer.serialize(null, SerCtx.INSTANCE)).isInstanceOf(NullPointerException.class);
    }
}
