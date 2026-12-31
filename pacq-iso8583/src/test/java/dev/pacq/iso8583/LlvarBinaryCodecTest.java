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
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Unit tests for {@link LlvarBinaryCodec}.
 *
 * <p>Conventions: JUnit 5 + AssertJ; {@code test_<action>_<when>_<expected>} snake_case; AAA
 * layout, blank-line separated, no inline comments.
 */
class LlvarBinaryCodecTest {

    @Test
    void test_parse_llvarBinaryPayload_decodesPrefixAndRawBytes() {
        Layer<PacqBuf, byte[]> layer = LlvarBinaryCodec.llvar(20);
        byte[] prefix = "08".getBytes(StandardCharsets.US_ASCII);
        byte[] payload = {0x01, 0x23, 0x45, 0x67, (byte) 0x89, (byte) 0xAB, (byte) 0xCD, (byte) 0xEF};
        byte[] wire = new byte[prefix.length + payload.length];
        System.arraycopy(prefix, 0, wire, 0, prefix.length);
        System.arraycopy(payload, 0, wire, prefix.length, payload.length);
        PacqBuf buf = PacqBuf.wrap(wire);

        Outcome<byte[]> result = layer.parse(buf, ParseCtx.at(0));

        assertThat(result.isSuccess()).isTrue();
        assertThat(result.get()).isEqualTo(payload);
    }

    @Test
    void test_serialize_llvarBinaryPayload_emitsZeroPaddedPrefixThenRawBytes() {
        Layer<PacqBuf, byte[]> layer = LlvarBinaryCodec.llvar(20);
        byte[] payload = {0x01, 0x02, 0x03};

        Outcome<PacqBuf> result = layer.serialize(payload, SerCtx.INSTANCE);

        PacqBuf out = result.get();
        byte[] outBytes = out.readBytes(out.readableBytes());
        assertThat(outBytes).startsWith((byte) '0', (byte) '3');
        assertThat(outBytes).endsWith((byte) 0x01, (byte) 0x02, (byte) 0x03);
    }

    @Test
    void test_serializeThenParse_lllvarBinaryPayload_roundTrips() {
        Layer<PacqBuf, byte[]> layer = LlvarBinaryCodec.lllvar(500);
        byte[] payload = new byte[300];
        for (int i = 0; i < payload.length; i++) {
            payload[i] = (byte) i;
        }

        Outcome<PacqBuf> serialized = layer.serialize(payload, SerCtx.INSTANCE);
        PacqBuf reparseBuf = PacqBuf.wrap(serialized.get().readBytes(serialized.get().readableBytes()));
        Outcome<byte[]> reparsed = layer.parse(reparseBuf, ParseCtx.at(0));

        assertThat(reparsed.isSuccess()).isTrue();
        assertThat(reparsed.get()).isEqualTo(payload);
    }

    @Test
    void test_parse_truncatedPayload_returnsFailureNotException() {
        Layer<PacqBuf, byte[]> layer = LlvarBinaryCodec.llvar(20);
        PacqBuf buf = PacqBuf.wrap("08ABCD".getBytes(StandardCharsets.US_ASCII));

        Outcome<byte[]> result = layer.parse(buf, ParseCtx.at(0));

        assertThat(result.isFailure()).isTrue();
        assertThat(buf.readerIndex()).isZero();
    }

    @Test
    void test_parse_nonDigitPrefix_returnsFailureNotException() {
        Layer<PacqBuf, byte[]> layer = LlvarBinaryCodec.llvar(20);
        PacqBuf buf = PacqBuf.wrap(new byte[]{'0', 'Z', 0x01});

        Outcome<byte[]> result = layer.parse(buf, ParseCtx.at(0));

        assertThat(result.isFailure()).isTrue();
        assertThat(buf.readerIndex()).isZero();
    }

    @Test
    void test_parse_truncatedPrefix_leavesReaderIndexUnmoved() {
        Layer<PacqBuf, byte[]> layer = LlvarBinaryCodec.llvar(20);
        PacqBuf buf = PacqBuf.wrap(new byte[]{'0'});

        Outcome<byte[]> result = layer.parse(buf, ParseCtx.at(0));

        assertThat(result.isFailure()).isTrue();
        assertThat(buf.readerIndex()).isZero();
    }

    @Test
    void test_parse_prefixExceedsDeclaredMax_leavesReaderIndexUnmoved() {
        Layer<PacqBuf, byte[]> layer = LlvarBinaryCodec.llvar(2);
        PacqBuf buf = PacqBuf.wrap("05ABCDE".getBytes(StandardCharsets.US_ASCII));

        Outcome<byte[]> result = layer.parse(buf, ParseCtx.at(0));

        assertThat(result.isFailure()).isTrue();
        assertThat(buf.readerIndex()).isZero();
    }

    @Test
    void test_serialize_payloadExceedsDeclaredMax_returnsFailure() {
        Layer<PacqBuf, byte[]> layer = LlvarBinaryCodec.llvar(2);

        Outcome<PacqBuf> result = layer.serialize(new byte[]{1, 2, 3}, SerCtx.INSTANCE);

        assertThat(result.isFailure()).isTrue();
    }

    @Test
    void test_lllvar_maxLengthExceedsPrefixCapacity_throwsIllegalArgumentException() {
        assertThatThrownBy(() -> LlvarBinaryCodec.lllvar(1000)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void test_parse_nullInput_throwsNullPointerException() {
        Layer<PacqBuf, byte[]> layer = LlvarBinaryCodec.llvar(20);

        assertThatThrownBy(() -> layer.parse(null, ParseCtx.at(0))).isInstanceOf(NullPointerException.class);
    }

    @Test
    void test_serialize_nullValue_throwsNullPointerException() {
        Layer<PacqBuf, byte[]> layer = LlvarBinaryCodec.llvar(20);

        assertThatThrownBy(() -> layer.serialize(null, SerCtx.INSTANCE)).isInstanceOf(NullPointerException.class);
    }
}
