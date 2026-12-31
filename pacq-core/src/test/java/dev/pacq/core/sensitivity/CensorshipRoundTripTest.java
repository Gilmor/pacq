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
package dev.pacq.core.sensitivity;

import cz.gil.outcome.Outcome;
import dev.pacq.core.FieldKey;
import dev.pacq.core.Message;
import dev.pacq.core.MessageBuilder;
import dev.pacq.core.PacqBuf;
import dev.pacq.core.PacqSpec;
import dev.pacq.core.ParseResult;
import dev.pacq.core.RecomputeHook;
import dev.pacq.core.field.FieldNode;
import dev.pacq.core.layer.Layers;
import dev.pacq.core.layer.SerCtx;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Proves the CUSTOM censorship round-trip: activated {@code CUSTOM} display projection,
 * the {@link SensitivityMasks} presets, a full censor-to-wire-bytes-and-back round-trip,
 * length-changing masking recompute via the recomputation hook, and parent-wins honored across a
 * {@code childFormat} boundary in the censored byte image.
 *
 * <p>Conventions: JUnit 5 + AssertJ; {@code test_<action>_<when>_<expected>} snake_case;
 * AAA layout; no inline comments. In-code byte fixtures only — no {@code .bin} files.
 */
class CensorshipRoundTripTest {

    private static final String SIXTEEN_DIGIT_PAN = "4111111122223333";

    private static final String MASKED_SIXTEEN_DIGIT_PAN = "4111110000003333";

    // -----------------------------------------------------------------------
    // Flat spec: a single numericText(16) PAN field censored custom(pan())
    // -----------------------------------------------------------------------

    interface PanSpec {}

    private static PanSpec panSpecInstance() {
        return new PanSpec() {};
    }

    private static final FieldKey<PanSpec, String> PAN_KEY = FieldKey.of(1);

    private static PacqSpec<PanSpec> panSpec() {
        return PacqSpec.<PanSpec>builder(panSpecInstance())
                .withField(PAN_KEY, Layers.numericText(16))
                .censor(FieldSensitivity.custom(SensitivityMasks.pan()))
                .build();
    }

    // -----------------------------------------------------------------------
    // CUSTOM display projection applies the handler
    // -----------------------------------------------------------------------

    @Test
    void test_displayBytes_customPanField_equalsHandlerAppliedToRawBytesSameLength() {
        PacqSpec<PanSpec> spec = panSpec();
        PacqBuf source = PacqBuf.wrap(SIXTEEN_DIGIT_PAN.getBytes(StandardCharsets.US_ASCII));
        ParseResult<PanSpec> result = spec.parse(source);
        FieldNode panNode = result.rootNode().children().get(0);

        PacqBuf displayed = panNode.displayBytes(source);
        PacqBuf expected = SensitivityMasks.pan().apply(panNode.rawBytes(source));

        assertThat(bytesOf(displayed)).isEqualTo(bytesOf(expected));
        assertThat(displayed.readableBytes()).isEqualTo(panNode.rawBytes(source).readableBytes());
        assertThat(new String(bytesOf(displayed), StandardCharsets.US_ASCII))
                .isNotEqualTo(SIXTEEN_DIGIT_PAN)
                .isEqualTo(MASKED_SIXTEEN_DIGIT_PAN);
    }

    @Test
    void test_displayValue_customPanField_equalsHexOfMaskedBytesAndOmitsRawMiddleDigits() {
        PacqSpec<PanSpec> spec = panSpec();
        PacqBuf source = PacqBuf.wrap(SIXTEEN_DIGIT_PAN.getBytes(StandardCharsets.US_ASCII));
        ParseResult<PanSpec> result = spec.parse(source);
        FieldNode panNode = result.rootNode().children().get(0);

        String displayValue = panNode.displayValue(source);
        String expectedHex = hexOf(MASKED_SIXTEEN_DIGIT_PAN.getBytes(StandardCharsets.US_ASCII));

        assertThat(displayValue).isEqualTo(expectedHex);
        assertThat(displayValue).doesNotContain(hexOf("112222".getBytes(StandardCharsets.US_ASCII)));
        assertThat(panNode.displayBytes(source)).satisfies(buf ->
                assertThat(new String(bytesOf(buf), StandardCharsets.US_ASCII)).doesNotContain("112222"));
    }

    @Test
    void test_customHandler_invokedExactlyOncePerAccessorCall() {
        AtomicInteger invocations = new AtomicInteger(0);
        Function<PacqBuf, PacqBuf> countingPan = buf -> {
            invocations.incrementAndGet();
            return SensitivityMasks.pan().apply(buf);
        };
        MySpec spec = mySpecInstance();
        FieldKey<MySpec, String> key = FieldKey.of(1);
        PacqSpec<MySpec> pacqSpec = PacqSpec.<MySpec>builder(spec)
                .withField(key, Layers.numericText(16))
                .censor(FieldSensitivity.custom(countingPan))
                .build();
        PacqBuf source = PacqBuf.wrap(SIXTEEN_DIGIT_PAN.getBytes(StandardCharsets.US_ASCII));
        ParseResult<MySpec> result = pacqSpec.parse(source);
        FieldNode node = result.rootNode().children().get(0);

        node.displayBytes(source);

        assertThat(invocations.get()).isEqualTo(1);

        node.displayValue(source);

        assertThat(invocations.get()).isEqualTo(2);
    }

    interface MySpec {}

    private static MySpec mySpecInstance() {
        return new MySpec() {};
    }

    // -----------------------------------------------------------------------
    // Handler NOT invoked when a HIDDEN ancestor outranks CUSTOM
    // -----------------------------------------------------------------------

    interface ThrowingInnerSpec {}

    private static ThrowingInnerSpec throwingInnerSpecInstance() {
        return new ThrowingInnerSpec() {};
    }

    private static final FieldKey<ThrowingInnerSpec, String> THROWING_FIELD = FieldKey.of(1);

    private static PacqSpec<ThrowingInnerSpec> throwingInnerSpec() {
        Function<PacqBuf, PacqBuf> throwingHandler = buf -> {
            throw new AssertionError("handler must not run under a HIDDEN ancestor");
        };
        return PacqSpec.<ThrowingInnerSpec>builder(throwingInnerSpecInstance())
                .withField(THROWING_FIELD, Layers.numericText(2))
                .censor(FieldSensitivity.custom(throwingHandler))
                .build();
    }

    interface HiddenEnvelopeSpec {}

    private static HiddenEnvelopeSpec hiddenEnvelopeSpecInstance() {
        return new HiddenEnvelopeSpec() {};
    }

    private static final FieldKey<HiddenEnvelopeSpec, Message<ThrowingInnerSpec>> HIDDEN_ENVELOPE_CHILD =
            FieldKey.of(1);

    private static PacqSpec<HiddenEnvelopeSpec> hiddenEnvelopeSpec() {
        return PacqSpec.<HiddenEnvelopeSpec>builder(hiddenEnvelopeSpecInstance())
                .withChildFormat(HIDDEN_ENVELOPE_CHILD, 2, throwingInnerSpec())
                .censor(FieldSensitivity.hidden())
                .build();
    }

    @Test
    void test_displayBytes_customFieldUnderHiddenAncestor_returnsHiddenPlaceholderWithoutInvokingHandler() {
        PacqSpec<HiddenEnvelopeSpec> spec = hiddenEnvelopeSpec();
        PacqBuf source = PacqBuf.wrap("42".getBytes(StandardCharsets.US_ASCII));
        ParseResult<HiddenEnvelopeSpec> result = spec.parse(source);
        FieldNode envelope = result.rootNode().children().get(0);
        FieldNode nested = envelope.children().get(0);

        PacqBuf displayed = nested.displayBytes(source);
        String displayValue = nested.displayValue(source);

        assertThat(displayed.readableBytes()).isZero();
        assertThat(displayValue).isEqualTo("[hidden]");
    }

    // -----------------------------------------------------------------------
    // Full censor -> re-serialize -> re-parse-clean round-trip
    // -----------------------------------------------------------------------

    @Test
    void test_censoredByteImage_reparsesCleanly_withMaskedValueInPlaceAndNoRawMiddleDigits() {
        PacqSpec<PanSpec> spec = panSpec();
        byte[] original = SIXTEEN_DIGIT_PAN.getBytes(StandardCharsets.US_ASCII);
        PacqBuf source = PacqBuf.wrap(original);
        ParseResult<PanSpec> result = spec.parse(source);
        FieldNode panNode = result.rootNode().children().get(0);
        PacqBuf masked = SensitivityMasks.pan().apply(panNode.rawBytes(source));

        byte[] censored = spliceMaskedBytes(original, panNode, masked);
        ParseResult<PanSpec> reparsed = spec.parse(PacqBuf.wrap(censored));

        assertThat(reparsed.isSuccess()).isTrue();
        assertThat(reparsed.message().get().get(PAN_KEY)).contains(MASKED_SIXTEEN_DIGIT_PAN);
        assertThat(new String(censored, StandardCharsets.US_ASCII)).doesNotContain("112222");
    }

    private static byte[] spliceMaskedBytes(byte[] original, FieldNode node, PacqBuf masked) {
        byte[] copy = Arrays.copyOf(original, original.length);
        byte[] maskedBytes = masked.getBytes(0, masked.readableBytes());
        System.arraycopy(maskedBytes, 0, copy, node.offset(), node.length());
        return copy;
    }

    // -----------------------------------------------------------------------
    // Length-changing masking triggers derived-field recompute (RecomputeHook)
    // -----------------------------------------------------------------------

    interface RecomputeSpec {}

    private static RecomputeSpec recomputeSpecInstance() {
        return new RecomputeSpec() {};
    }

    private static final FieldKey<RecomputeSpec, String> LEN_KEY = FieldKey.of(1);
    private static final FieldKey<RecomputeSpec, String> DATA_KEY = FieldKey.of(2);

    private static RecomputeHook<RecomputeSpec> lengthPrefixHook() {
        return message -> {
            String data = message.get(DATA_KEY).getOrElse("");
            int actualByteLength =
                    Layers.bcd().serialize(data, SerCtx.INSTANCE).get().readableBytes();
            return message.with(LEN_KEY, String.format("%02d", actualByteLength));
        };
    }

    private static PacqSpec<RecomputeSpec> recomputeSpec() {
        return PacqSpec.<RecomputeSpec>builder(recomputeSpecInstance())
                .withField(LEN_KEY, Layers.numericText(2))
                .withField(DATA_KEY, Layers.bcd())
                .withRecomputation(lengthPrefixHook())
                .build();
    }

    @Test
    void test_serialize_dataFieldReplacedWithShorterMaskedValue_recomputesLengthPrefixAndReparsesCleanly() {
        PacqSpec<RecomputeSpec> spec = recomputeSpec();
        byte[] original = concatenate(
                "05".getBytes(StandardCharsets.US_ASCII),
                new byte[] {0x12, 0x34, 0x56, 0x78, (byte) 0x90});
        ParseResult<RecomputeSpec> parsed = spec.parse(PacqBuf.wrap(original));
        Message<RecomputeSpec> masked = parsed.message().get().with(DATA_KEY, "12");

        Outcome<byte[]> serialized = spec.serialize(masked);

        assertThat(serialized.isSuccess()).isTrue();
        byte[] expected = concatenate("01".getBytes(StandardCharsets.US_ASCII), new byte[] {0x12});
        assertThat(serialized.get()).isEqualTo(expected);
        assertThat(serialized.get().length).isNotEqualTo(original.length);

        ParseResult<RecomputeSpec> reparsed = spec.parse(PacqBuf.wrap(serialized.get()));
        assertThat(reparsed.isSuccess()).isTrue();
        assertThat(reparsed.message().get().get(LEN_KEY)).contains("01");
        assertThat(reparsed.message().get().get(DATA_KEY)).contains("12");
    }

    @Test
    void test_serialize_dataFieldReplacedWithLongerMaskedValue_recomputesLengthPrefixAndReparsesCleanly() {
        PacqSpec<RecomputeSpec> spec = recomputeSpec();
        Message<RecomputeSpec> initial = MessageBuilder.forSpec(recomputeSpecInstance())
                .withField(LEN_KEY, "01")
                .withField(DATA_KEY, "12")
                .build();
        Message<RecomputeSpec> masked = initial.with(DATA_KEY, "1234567890");

        Outcome<byte[]> serialized = spec.serialize(masked);

        assertThat(serialized.isSuccess()).isTrue();
        byte[] expected = concatenate(
                "05".getBytes(StandardCharsets.US_ASCII),
                new byte[] {0x12, 0x34, 0x56, 0x78, (byte) 0x90});
        assertThat(serialized.get()).isEqualTo(expected);

        Outcome<byte[]> shorterSerialized = spec.serialize(initial);
        assertThat(shorterSerialized.isSuccess()).isTrue();
        assertThat(serialized.get().length).isNotEqualTo(shorterSerialized.get().length);

        ParseResult<RecomputeSpec> reparsed = spec.parse(PacqBuf.wrap(serialized.get()));
        assertThat(reparsed.isSuccess()).isTrue();
        assertThat(reparsed.message().get().get(LEN_KEY)).contains("05");
        assertThat(reparsed.message().get().get(DATA_KEY)).contains("1234567890");
    }

    private static byte[] concatenate(byte[] first, byte[] second) {
        byte[] result = Arrays.copyOf(first, first.length + second.length);
        System.arraycopy(second, 0, result, first.length, second.length);
        return result;
    }

    // -----------------------------------------------------------------------
    // Parent-wins honored across a childFormat boundary in censored output
    // -----------------------------------------------------------------------

    interface InnerNoneSpec {}

    private static InnerNoneSpec innerNoneSpecInstance() {
        return new InnerNoneSpec() {};
    }

    private static final FieldKey<InnerNoneSpec, String> INNER_NONE_PAN = FieldKey.of(1);

    private static PacqSpec<InnerNoneSpec> innerNoneSpec() {
        return PacqSpec.<InnerNoneSpec>builder(innerNoneSpecInstance())
                .withField(INNER_NONE_PAN, Layers.numericText(16))
                .build();
    }

    interface CustomEnvelopeSpec {}

    private static CustomEnvelopeSpec customEnvelopeSpecInstance() {
        return new CustomEnvelopeSpec() {};
    }

    private static final FieldKey<CustomEnvelopeSpec, Message<InnerNoneSpec>> CUSTOM_ENVELOPE_CHILD =
            FieldKey.of(1);

    private static PacqSpec<CustomEnvelopeSpec> customEnvelopeSpec() {
        return PacqSpec.<CustomEnvelopeSpec>builder(customEnvelopeSpecInstance())
                .withChildFormat(CUSTOM_ENVELOPE_CHILD, 16, innerNoneSpec())
                .censor(FieldSensitivity.custom(SensitivityMasks.pan()))
                .build();
    }

    @Test
    void test_effectiveSensitivity_nestedNoneFieldUnderCustomEnvelope_resolvesAncestorCustomInstance() {
        PacqSpec<CustomEnvelopeSpec> spec = customEnvelopeSpec();
        PacqBuf source = PacqBuf.wrap(SIXTEEN_DIGIT_PAN.getBytes(StandardCharsets.US_ASCII));
        ParseResult<CustomEnvelopeSpec> result = spec.parse(source);
        FieldNode envelope = result.rootNode().children().get(0);
        FieldNode nested = envelope.children().get(0);

        assertThat(nested.sensitivity()).isEqualTo(FieldSensitivity.none());
        assertThat(nested.effectiveSensitivity()).isSameAs(envelope.sensitivity());
        assertThat(new String(bytesOf(nested.displayBytes(source)), StandardCharsets.US_ASCII))
                .isEqualTo(MASKED_SIXTEEN_DIGIT_PAN);
    }

    @Test
    void test_censoredNestedFieldAcrossChildFormatBoundary_reparsesCleanlyWithMaskedNestedValue() {
        PacqSpec<CustomEnvelopeSpec> spec = customEnvelopeSpec();
        byte[] original = SIXTEEN_DIGIT_PAN.getBytes(StandardCharsets.US_ASCII);
        PacqBuf source = PacqBuf.wrap(original);
        ParseResult<CustomEnvelopeSpec> result = spec.parse(source);
        FieldNode envelope = result.rootNode().children().get(0);
        FieldNode nested = envelope.children().get(0);
        PacqBuf masked = nested.displayBytes(source);

        byte[] censored = spliceMaskedBytes(original, nested, masked);
        ParseResult<CustomEnvelopeSpec> reparsed = spec.parse(PacqBuf.wrap(censored));

        assertThat(reparsed.isSuccess()).isTrue();
        Message<InnerNoneSpec> nestedMessage = reparsed.message().get().get(CUSTOM_ENVELOPE_CHILD).get();
        assertThat(nestedMessage.get(INNER_NONE_PAN)).contains(MASKED_SIXTEEN_DIGIT_PAN);
    }

    // -----------------------------------------------------------------------
    // SensitivityMasks — direct unit coverage
    // -----------------------------------------------------------------------

    @Test
    void test_pan_shortInputAtOrUnderFour_revealsWholeValueUnmasked() {
        PacqBuf src = PacqBuf.wrap("42".getBytes(StandardCharsets.US_ASCII));

        PacqBuf masked = SensitivityMasks.pan().apply(src);

        assertThat(new String(bytesOf(masked), StandardCharsets.US_ASCII)).isEqualTo("42");
    }

    @Test
    void test_pan_shortInputBetweenFiveAndTen_masksAllButLastFour() {
        PacqBuf src = PacqBuf.wrap("1234567".getBytes(StandardCharsets.US_ASCII));

        PacqBuf masked = SensitivityMasks.pan().apply(src);

        assertThat(new String(bytesOf(masked), StandardCharsets.US_ASCII)).isEqualTo("0004567");
    }

    @Test
    void test_pan_inputExactlyTen_masksFirstSixKeepsLastFour() {
        PacqBuf src = PacqBuf.wrap("1234567890".getBytes(StandardCharsets.US_ASCII));

        PacqBuf masked = SensitivityMasks.pan().apply(src);

        assertThat(new String(bytesOf(masked), StandardCharsets.US_ASCII)).isEqualTo("0000007890");
    }

    @Test
    void test_pan_doesNotMutateInputBuffer() {
        byte[] original = SIXTEEN_DIGIT_PAN.getBytes(StandardCharsets.US_ASCII);
        PacqBuf src = PacqBuf.wrap(Arrays.copyOf(original, original.length));

        PacqBuf masked = SensitivityMasks.pan().apply(src);

        assertThat(bytesOf(src)).isEqualTo(original);
        assertThat(masked).isNotSameAs(src);
    }

    @Test
    void test_pin_appliedToBinaryBlock_zerosEveryByteSameLength() {
        PacqBuf src = PacqBuf.wrap(new byte[] {0x12, 0x34, 0x56, 0x78});

        PacqBuf masked = SensitivityMasks.pin().apply(src);

        assertThat(bytesOf(masked)).isEqualTo(new byte[] {0x00, 0x00, 0x00, 0x00});
        assertThat(masked.readableBytes()).isEqualTo(src.readableBytes());
    }

    @Test
    void test_track2_withSeparator_masksPanSegmentKeepsSeparatorZerosRemainder() {
        String track2 = SIXTEEN_DIGIT_PAN + "=25121010000012345";
        PacqBuf src = PacqBuf.wrap(track2.getBytes(StandardCharsets.US_ASCII));

        PacqBuf masked = SensitivityMasks.track2().apply(src);
        String maskedText = new String(bytesOf(masked), StandardCharsets.US_ASCII);

        assertThat(maskedText).startsWith(MASKED_SIXTEEN_DIGIT_PAN + "=");
        assertThat(maskedText).hasSize(track2.length());
        assertThat(maskedText.substring(MASKED_SIXTEEN_DIGIT_PAN.length() + 1))
                .isEqualTo("0".repeat(track2.length() - MASKED_SIXTEEN_DIGIT_PAN.length() - 1));
    }

    @Test
    void test_track2_withoutSeparator_appliesPanRuleToWholeInput() {
        PacqBuf src = PacqBuf.wrap(SIXTEEN_DIGIT_PAN.getBytes(StandardCharsets.US_ASCII));

        PacqBuf masked = SensitivityMasks.track2().apply(src);

        assertThat(new String(bytesOf(masked), StandardCharsets.US_ASCII)).isEqualTo(MASKED_SIXTEEN_DIGIT_PAN);
    }

    // -----------------------------------------------------------------------
    // Test helpers
    // -----------------------------------------------------------------------

    private static byte[] bytesOf(PacqBuf buf) {
        return buf.getBytes(0, buf.readableBytes());
    }

    private static String hexOf(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            String h = Integer.toHexString(b & 0xFF).toUpperCase(java.util.Locale.ROOT);
            if (h.length() < 2) {
                sb.append('0');
            }
            sb.append(h);
        }
        return sb.toString();
    }
}
