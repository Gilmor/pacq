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
import dev.pacq.core.Message;
import dev.pacq.core.MessageBuilder;
import dev.pacq.core.PacqBuf;
import dev.pacq.core.ParseResult;
import dev.pacq.core.field.DataNode;
import dev.pacq.core.field.FieldNode;
import dev.pacq.core.field.UnknownNode;
import dev.pacq.core.layer.Layer;
import dev.pacq.core.layer.Layers;
import dev.pacq.core.layer.ParseCtx;
import dev.pacq.core.layer.SerCtx;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * What {@link Iso8583Spec} does with messages built in the test: the bitmap follows the fields that are
 * present, a field above 64 adds a secondary bitmap, and malformed input is an error, never an exception.
 */
class Iso8583SpecTest {

    private static Message<Iso8583Spec> baseMessage() {
        return MessageBuilder.forSpec(Iso8583Spec.marker())
                .withField(Iso8583Fields.MTI, "1200")
                .withField(Iso8583Fields.F002_PAN, "5555555555554444")
                .withField(Iso8583Fields.F003_PROC_CODE, "200000")
                .withField(Iso8583Fields.F004_AMOUNT, "000000061825")
                .withField(Iso8583Fields.F011_STAN, "318204")
                .withField(Iso8583Fields.F012_DATETIME, "270926173045")
                .build();
    }

    // -----------------------------------------------------------------------
    // Null arguments
    // -----------------------------------------------------------------------

    @Test
    void test_parse_nullBuffer_throwsNullPointerException() {
        assertThatThrownBy(() -> Iso8583Spec.parse(null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    void test_serialize_nullMessage_throwsNullPointerException() {
        assertThatThrownBy(() -> Iso8583Spec.serialize(null)).isInstanceOf(NullPointerException.class);
    }

    // -----------------------------------------------------------------------
    // Bitmap as bytes + basic round trip
    // -----------------------------------------------------------------------

    @Test
    void test_serialize_baseMessage_thenParse_bitmapSurfacesAsBytes() {
        Message<Iso8583Spec> message = baseMessage();

        Outcome<byte[]> serialized = Iso8583Spec.serialize(message);
        assertThat(serialized.isSuccess()).isTrue();
        ParseResult<Iso8583Spec> reparsed = Iso8583Spec.parse(PacqBuf.wrap(serialized.get()));

        assertThat(reparsed.isSuccess()).isTrue();
        assertThat(reparsed.rootNode().isCoverageComplete()).isTrue();
        FieldNode bitmapNode = reparsed.rootNode().children().get(1);
        assertThat(bitmapNode).isInstanceOf(DataNode.class);
        assertThat(bitmapNode.offset()).isEqualTo(4);
        assertThat(bitmapNode.length()).isEqualTo(Bitmap.PRIMARY_BYTES);
        byte[] bitmap = reparsed.message().get().get(Iso8583Fields.BITMAP).get();
        assertThat(Bitmap.decode(bitmap, 1)).containsExactly(2, 3, 4, 11, 12);
    }

    @Test
    void test_serialize_baseMessage_thenParse_reproducesTypedFieldValues() {
        Message<Iso8583Spec> message = baseMessage();

        Outcome<byte[]> serialized = Iso8583Spec.serialize(message);
        ParseResult<Iso8583Spec> reparsed = Iso8583Spec.parse(PacqBuf.wrap(serialized.get()));

        Message<Iso8583Spec> reparsedMessage = reparsed.message().get();
        assertThat(reparsedMessage.get(Iso8583Fields.MTI).get()).isEqualTo("1200");
        assertThat(reparsedMessage.get(Iso8583Fields.F002_PAN).get()).isEqualTo("5555555555554444");
        assertThat(reparsedMessage.get(Iso8583Fields.F011_STAN).get()).isEqualTo("318204");
    }

    // -----------------------------------------------------------------------
    // The bitmap follows the fields that are present
    // -----------------------------------------------------------------------

    @Test
    void test_serialize_withOptionalFieldAdded_bitmapChangesAndNodeAppearsOnReparse() {
        Message<Iso8583Spec> withoutTerminal = baseMessage();
        Message<Iso8583Spec> withTerminal = withoutTerminal.with(Iso8583Fields.F041_TERMINAL_ID, "PACQ0042");

        byte[] wireWithout = Iso8583Spec.serialize(withoutTerminal).get();
        byte[] wireWith = Iso8583Spec.serialize(withTerminal).get();

        ParseResult<Iso8583Spec> reparsedWithout = Iso8583Spec.parse(PacqBuf.wrap(wireWithout));
        ParseResult<Iso8583Spec> reparsedWith = Iso8583Spec.parse(PacqBuf.wrap(wireWith));

        assertThat(reparsedWithout.message().get().get(Iso8583Fields.F041_TERMINAL_ID).isDefined()).isFalse();
        assertThat(reparsedWith.message().get().get(Iso8583Fields.F041_TERMINAL_ID).get()).isEqualTo("PACQ0042");
        assertThat(reparsedWith.rootNode().children().size())
                .isGreaterThan(reparsedWithout.rootNode().children().size());
        assertThat(wireWith).isNotEqualTo(wireWithout);
    }

    @Test
    void test_serialize_removingPreviouslyPresentField_bitmapNoLongerSetsThatBit() {
        Message<Iso8583Spec> withTerminal = baseMessage().with(Iso8583Fields.F041_TERMINAL_ID, "PACQ0042");
        byte[] wireWith = Iso8583Spec.serialize(withTerminal).get();
        Message<Iso8583Spec> reparsedWith = Iso8583Spec.parse(PacqBuf.wrap(wireWith)).message().get();

        Message<Iso8583Spec> withoutTerminal = withoutTerminalId(reparsedWith);
        byte[] wireWithout = Iso8583Spec.serialize(withoutTerminal).get();
        ParseResult<Iso8583Spec> reparsedWithout = Iso8583Spec.parse(PacqBuf.wrap(wireWithout));

        assertThat(reparsedWithout.message().get().get(Iso8583Fields.F041_TERMINAL_ID).isDefined()).isFalse();
        assertThat(wireWithout.length).isLessThan(wireWith.length);
    }

    private static Message<Iso8583Spec> withoutTerminalId(Message<Iso8583Spec> source) {
        return MessageBuilder.forSpec(Iso8583Spec.marker())
                .withField(Iso8583Fields.MTI, source.get(Iso8583Fields.MTI).get())
                .withField(Iso8583Fields.F002_PAN, source.get(Iso8583Fields.F002_PAN).get())
                .withField(Iso8583Fields.F003_PROC_CODE, source.get(Iso8583Fields.F003_PROC_CODE).get())
                .withField(Iso8583Fields.F004_AMOUNT, source.get(Iso8583Fields.F004_AMOUNT).get())
                .withField(Iso8583Fields.F011_STAN, source.get(Iso8583Fields.F011_STAN).get())
                .withField(Iso8583Fields.F012_DATETIME, source.get(Iso8583Fields.F012_DATETIME).get())
                .build();
    }

    // -----------------------------------------------------------------------
    // Secondary bitmap, by field 70
    // -----------------------------------------------------------------------

    @Test
    void test_serialize_fieldAbove64Present_setsSecondaryIndicatorAndSecondaryBlock() {
        Message<Iso8583Spec> withSecondaryField = baseMessage().with(Iso8583Fields.F070_NETWORK_MGMT_INFO_CODE, "007");

        byte[] wire = Iso8583Spec.serialize(withSecondaryField).get();

        byte[] primaryBitmapBytes = PacqBuf.wrap(wire).slice(4, Bitmap.PRIMARY_BYTES)
                .readBytes(Bitmap.PRIMARY_BYTES);
        assertThat(Bitmap.hasSecondaryIndicator(primaryBitmapBytes)).isTrue();
        assertThat(wire.length).isEqualTo(4 + Bitmap.PRIMARY_BYTES + Bitmap.SECONDARY_BYTES + expectedBaseFieldBytes());
    }

    @Test
    void test_serialize_fieldAbove64Present_thenParse_roundTripsAndBitmapNodeSpansSixteenBytes() {
        Message<Iso8583Spec> withSecondaryField = baseMessage().with(Iso8583Fields.F070_NETWORK_MGMT_INFO_CODE, "007");
        byte[] wire = Iso8583Spec.serialize(withSecondaryField).get();

        ParseResult<Iso8583Spec> reparsed = Iso8583Spec.parse(PacqBuf.wrap(wire));

        assertThat(reparsed.isSuccess()).isTrue();
        assertThat(reparsed.rootNode().isCoverageComplete()).isTrue();
        FieldNode bitmapNode = reparsed.rootNode().children().get(1);
        assertThat(bitmapNode.length()).isEqualTo(Bitmap.PRIMARY_BYTES + Bitmap.SECONDARY_BYTES);
        assertThat(reparsed.message().get().get(Iso8583Fields.F070_NETWORK_MGMT_INFO_CODE).get()).isEqualTo("007");
    }

    @Test
    void test_serialize_withoutFieldAbove64_hasNoSecondaryIndicator() {
        Message<Iso8583Spec> message = baseMessage();

        byte[] wire = Iso8583Spec.serialize(message).get();

        byte[] primaryBitmapBytes = PacqBuf.wrap(wire).slice(4, Bitmap.PRIMARY_BYTES)
                .readBytes(Bitmap.PRIMARY_BYTES);
        assertThat(Bitmap.hasSecondaryIndicator(primaryBitmapBytes)).isFalse();
    }

    private static int expectedBaseFieldBytes() {
        return 2 + 16 + 6 + 12 + 6 + 12 + 3;
    }

    // -----------------------------------------------------------------------
    // Malformed or truncated input never throws
    // -----------------------------------------------------------------------

    @Test
    void test_parse_bufferShorterThanMti_returnsFailureNotException() {
        AtomicReference<ParseResult<Iso8583Spec>> resultRef = new AtomicReference<>();

        assertThatCode(() -> resultRef.set(Iso8583Spec.parse(PacqBuf.wrap(new byte[]{'1', '2'}))))
                .doesNotThrowAnyException();

        assertThat(resultRef.get().isFailure()).isTrue();
    }

    @Test
    void test_parse_bufferShorterThanBitmap_returnsFailureNotException() {
        byte[] truncated = "1200\0\0\0".getBytes(StandardCharsets.US_ASCII);

        ParseResult<Iso8583Spec> result = Iso8583Spec.parse(PacqBuf.wrap(truncated));

        assertThat(result.isFailure()).isTrue();
    }

    @Test
    void test_parse_bitmapBitSetForUndeclaredField_returnsFailureNotException() {
        byte[] mti = "1200".getBytes(StandardCharsets.US_ASCII);
        byte[] bitmap = {0x08, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00};
        byte[] wire = new byte[mti.length + bitmap.length];
        System.arraycopy(mti, 0, wire, 0, mti.length);
        System.arraycopy(bitmap, 0, wire, mti.length, bitmap.length);

        ParseResult<Iso8583Spec> result = Iso8583Spec.parse(PacqBuf.wrap(wire));

        assertThat(result.isFailure()).isTrue();
    }

    @Test
    void test_parse_nonNumericProcessingCode_returnsFailureAtCorrectOffset() {
        Message<Iso8583Spec> message = baseMessage();
        byte[] wire = Iso8583Spec.serialize(message).get();
        byte[] corrupted = wire.clone();
        int procCodeOffset = 4 + Bitmap.PRIMARY_BYTES + 2 + "5555555555554444".length();
        corrupted[procCodeOffset] = 'X';

        ParseResult<Iso8583Spec> result = Iso8583Spec.parse(PacqBuf.wrap(corrupted));

        assertThat(result.isFailure()).isTrue();
        assertThat(result.error().get().byteOffset()).isEqualTo(procCodeOffset);
    }

    // -----------------------------------------------------------------------
    // Trailing bytes are kept as an UnknownNode
    // -----------------------------------------------------------------------

    @Test
    void test_parse_trailingBytesAfterValidMessage_yieldsUnknownNodeFiller() {
        Message<Iso8583Spec> message = baseMessage();
        byte[] wire = Iso8583Spec.serialize(message).get();
        byte[] withTrailer = new byte[wire.length + 3];
        System.arraycopy(wire, 0, withTrailer, 0, wire.length);
        withTrailer[wire.length] = (byte) 0xAA;
        withTrailer[wire.length + 1] = (byte) 0xBB;
        withTrailer[wire.length + 2] = (byte) 0xCC;

        ParseResult<Iso8583Spec> result = Iso8583Spec.parse(PacqBuf.wrap(withTrailer));

        assertThat(result.isSuccess()).isTrue();
        FieldNode last = result.rootNode().children().last();
        assertThat(last).isInstanceOf(UnknownNode.class);
        assertThat(last.offset()).isEqualTo(wire.length);
        assertThat(last.length()).isEqualTo(3);
    }

    // -----------------------------------------------------------------------
    // Packed BCD, which no field of the built-in table uses
    // -----------------------------------------------------------------------

    @Test
    void test_bcdLayer_usedAsIso8583StyleField_roundTrips() {
        Layer<PacqBuf, String> bcdLayer = Layers.bcd(3);

        Outcome<PacqBuf> serialized = bcdLayer.serialize("052199", SerCtx.INSTANCE);
        assertThat(serialized.isSuccess()).isTrue();
        PacqBuf serializedBuf = serialized.get();
        byte[] encoded = serializedBuf.readBytes(serializedBuf.readableBytes());
        Outcome<String> reparsed = bcdLayer.parse(PacqBuf.wrap(encoded), ParseCtx.at(0));

        assertThat(reparsed.isSuccess()).isTrue();
        assertThat(reparsed.get()).isEqualTo("052199");
        assertThat(encoded).hasSize(3);
    }
}
