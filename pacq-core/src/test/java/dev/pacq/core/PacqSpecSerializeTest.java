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
import dev.pacq.core.layer.Layers;
import dev.pacq.core.outcome.SerializationError;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Unit tests for {@link PacqSpec#serialize(Message)} and {@link PacqSpec.Builder#withRecomputation}.
 *
 * <p>Conventions: JUnit 5 + AssertJ; {@code test_<action>_<when>_<expected>} snake_case;
 * AAA layout. In-code byte fixtures only — no payment-domain types.
 */
class PacqSpecSerializeTest {

    // -----------------------------------------------------------------------
    // Synthetic test spec type (phantom S)
    // -----------------------------------------------------------------------

    interface MySpec {}

    private static MySpec mySpec() {
        return new MySpec() {};
    }

    // -----------------------------------------------------------------------
    // Reusable field keys
    // -----------------------------------------------------------------------

    private static final FieldKey<MySpec, String> KEY_NUMERIC_2 = FieldKey.of(1);
    private static final FieldKey<MySpec, String> KEY_ASCII_4 = FieldKey.of(2);
    private static final FieldKey<MySpec, byte[]> KEY_FIXED_3 = FieldKey.of(3);
    private static final FieldKey<MySpec, String> KEY_BCD_4 = FieldKey.of(4);
    private static final FieldKey<MySpec, String> KEY_LEN = FieldKey.of(10);
    private static final FieldKey<MySpec, String> KEY_DATA = FieldKey.of(11);

    // -----------------------------------------------------------------------
    // Reusable byte-payload builders and specs
    // -----------------------------------------------------------------------

    private static byte[] happyPayload() {
        byte[] result = new byte[9];
        result[0] = '4';
        result[1] = '2';
        result[2] = 'A';
        result[3] = 'B';
        result[4] = 'C';
        result[5] = 'D';
        result[6] = 0x01;
        result[7] = 0x02;
        result[8] = 0x03;
        return result;
    }

    private static PacqSpec<MySpec> threeFieldSpec() {
        return PacqSpec.<MySpec>builder(mySpec())
                .withField(KEY_NUMERIC_2, Layers.numericText(2))
                .withField(KEY_ASCII_4, Layers.asciiText(4))
                .withField(KEY_FIXED_3, Layers.fixedBytes(3))
                .build();
    }

    private static byte[] mixedPayload() {
        byte[] result = new byte[13];
        result[0] = '1';
        result[1] = '3';
        result[2] = 'W';
        result[3] = 'X';
        result[4] = 'Y';
        result[5] = 'Z';
        result[6] = (byte) 0xAA;
        result[7] = (byte) 0xBB;
        result[8] = (byte) 0xCC;
        result[9] = (byte) 0x12;
        result[10] = (byte) 0x34;
        result[11] = (byte) 0x56;
        result[12] = (byte) 0x78;
        return result;
    }

    private static PacqSpec<MySpec> mixedSpec() {
        return PacqSpec.<MySpec>builder(mySpec())
                .withField(KEY_NUMERIC_2, Layers.numericText(2))
                .withField(KEY_ASCII_4, Layers.asciiText(4))
                .withField(KEY_FIXED_3, Layers.fixedBytes(3))
                .withField(KEY_BCD_4, Layers.bcd(4))
                .build();
    }

    // -----------------------------------------------------------------------
    // Serialize happy path
    // -----------------------------------------------------------------------

    @Test
    void test_serialize_happyPath_returnsSuccessWithConcatenatedBytes() {
        PacqSpec<MySpec> spec = threeFieldSpec();
        Message<MySpec> message = MessageBuilder.forSpec(mySpec())
                .withField(KEY_NUMERIC_2, "42")
                .withField(KEY_ASCII_4, "ABCD")
                .withField(KEY_FIXED_3, new byte[] {0x01, 0x02, 0x03})
                .build();

        Outcome<byte[]> result = spec.serialize(message);

        assertThat(result.isSuccess()).isTrue();
        assertThat(result.get()).hasSize(9);
        assertThat(result.get()).isEqualTo(happyPayload());
    }

    @Test
    void test_serialize_returnsFreshArray_notExposingInternalState() {
        PacqSpec<MySpec> spec = threeFieldSpec();
        Message<MySpec> message = MessageBuilder.forSpec(mySpec())
                .withField(KEY_NUMERIC_2, "42")
                .withField(KEY_ASCII_4, "ABCD")
                .withField(KEY_FIXED_3, new byte[] {0x01, 0x02, 0x03})
                .build();

        byte[] first = spec.serialize(message).get();
        first[0] = (byte) 'X';
        byte[] second = spec.serialize(message).get();

        assertThat(second[0]).isEqualTo((byte) '4');
    }

    // -----------------------------------------------------------------------
    // Byte-identity round-trip across specs/fixtures
    // -----------------------------------------------------------------------

    @Test
    void test_serialize_byteIdentity_threeFieldSpec_matchesOriginalInput() {
        PacqSpec<MySpec> spec = threeFieldSpec();
        byte[] original = happyPayload();
        PacqBuf buf = PacqBuf.wrap(original);
        ParseResult<MySpec> parsed = spec.parse(buf);
        assertThat(parsed.isSuccess()).isTrue();
        assertThat(parsed.rootNode().isCoverageComplete()).isTrue();

        Outcome<byte[]> result = spec.serialize(parsed.message().get());

        assertThat(result.isSuccess()).isTrue();
        assertThat(result.get()).isEqualTo(original);
    }

    @Test
    void test_serialize_byteIdentity_mixedSpecWithBcd_matchesOriginalInput() {
        PacqSpec<MySpec> spec = mixedSpec();
        byte[] original = mixedPayload();
        PacqBuf buf = PacqBuf.wrap(original);
        ParseResult<MySpec> parsed = spec.parse(buf);
        assertThat(parsed.isSuccess()).isTrue();
        assertThat(parsed.rootNode().isCoverageComplete()).isTrue();

        Outcome<byte[]> result = spec.serialize(parsed.message().get());

        assertThat(result.isSuccess()).isTrue();
        assertThat(result.get()).isEqualTo(original);
    }

    @Test
    void test_serialize_byteIdentity_bcdOnlySpec_matchesOriginalInput() {
        MySpec s = mySpec();
        FieldKey<MySpec, String> key = FieldKey.of(20);
        PacqSpec<MySpec> spec = PacqSpec.<MySpec>builder(s)
                .withField(key, Layers.bcd(3))
                .build();
        byte[] original = {0x12, 0x34, 0x56};
        PacqBuf buf = PacqBuf.wrap(original);
        ParseResult<MySpec> parsed = spec.parse(buf);
        assertThat(parsed.isSuccess()).isTrue();
        assertThat(parsed.rootNode().isCoverageComplete()).isTrue();

        Outcome<byte[]> result = spec.serialize(parsed.message().get());

        assertThat(result.isSuccess()).isTrue();
        assertThat(result.get()).isEqualTo(original);
    }

    @Test
    void test_serialize_byteIdentity_fixedBytesOnlySpec_matchesOriginalInput() {
        MySpec s = mySpec();
        FieldKey<MySpec, byte[]> key = FieldKey.of(21);
        PacqSpec<MySpec> spec = PacqSpec.<MySpec>builder(s)
                .withField(key, Layers.fixedBytes(5))
                .build();
        byte[] original = {0x00, 0x01, 0x02, 0x03, 0x04};
        PacqBuf buf = PacqBuf.wrap(original);
        ParseResult<MySpec> parsed = spec.parse(buf);
        assertThat(parsed.isSuccess()).isTrue();

        Outcome<byte[]> result = spec.serialize(parsed.message().get());

        assertThat(result.isSuccess()).isTrue();
        assertThat(result.get()).isEqualTo(original);
    }

    // -----------------------------------------------------------------------
    // Modify → serialize → re-parse
    // -----------------------------------------------------------------------

    @Test
    void test_serialize_afterModifyingFixedLengthField_reparseYieldsNewValueAndFullCoverage() {
        PacqSpec<MySpec> spec = threeFieldSpec();
        PacqBuf buf = PacqBuf.wrap(happyPayload());
        ParseResult<MySpec> parsed = spec.parse(buf);
        Message<MySpec> modified = parsed.message().get().with(KEY_ASCII_4, "WXYZ");

        Outcome<byte[]> serialized = spec.serialize(modified);
        assertThat(serialized.isSuccess()).isTrue();

        ParseResult<MySpec> reparsed = spec.parse(PacqBuf.wrap(serialized.get()));

        assertThat(reparsed.isSuccess()).isTrue();
        assertThat(reparsed.message().get().get(KEY_ASCII_4)).contains("WXYZ");
        assertThat(reparsed.rootNode().isCoverageComplete()).isTrue();
    }

    // -----------------------------------------------------------------------
    // Recomputation hook mechanism
    // -----------------------------------------------------------------------

    private static final class CountingHook implements RecomputeHook<MySpec> {
        private final RecomputeHook<MySpec> delegate;
        private final AtomicInteger count = new AtomicInteger(0);

        CountingHook(RecomputeHook<MySpec> delegate) {
            this.delegate = delegate;
        }

        @Override
        public Message<MySpec> recompute(Message<MySpec> message) {
            count.incrementAndGet();
            return delegate.recompute(message);
        }

        int invocations() {
            return count.get();
        }
    }

    private static RecomputeHook<MySpec> lengthPrefixHook() {
        return message -> {
            String data = message.get(KEY_DATA).getOrElse("");
            int logicalLength = data.stripTrailing().length();
            String formatted = String.format("%02d", logicalLength);
            return message.with(KEY_LEN, formatted);
        };
    }

    @Test
    void test_serialize_withRecomputationHook_outputCarriesRecomputedLengthPrefix() {
        MySpec s = mySpec();
        CountingHook hook = new CountingHook(lengthPrefixHook());
        PacqSpec<MySpec> spec = PacqSpec.<MySpec>builder(s)
                .withField(KEY_LEN, Layers.numericText(2))
                .withField(KEY_DATA, Layers.asciiText(10))
                .withRecomputation(hook)
                .build();
        Message<MySpec> original = MessageBuilder.forSpec(mySpec())
                .withField(KEY_LEN, "04")
                .withField(KEY_DATA, "AB12      ")
                .build();
        Message<MySpec> modified = original.with(KEY_DATA, "HELLOWORLD");

        Outcome<byte[]> result = spec.serialize(modified);

        assertThat(result.isSuccess()).isTrue();
        assertThat(hook.invocations()).isEqualTo(1);
        byte[] expected = "10HELLOWORLD".getBytes(StandardCharsets.US_ASCII);
        assertThat(result.get()).isEqualTo(expected);
    }

    @Test
    void test_serialize_withRecomputationHook_reparseYieldsConsistentLengthPrefix() {
        MySpec s = mySpec();
        PacqSpec<MySpec> spec = PacqSpec.<MySpec>builder(s)
                .withField(KEY_LEN, Layers.numericText(2))
                .withField(KEY_DATA, Layers.asciiText(10))
                .withRecomputation(lengthPrefixHook())
                .build();
        Message<MySpec> modified = MessageBuilder.forSpec(mySpec())
                .withField(KEY_LEN, "04")
                .withField(KEY_DATA, "HELLOWORLD")
                .build();

        Outcome<byte[]> serialized = spec.serialize(modified);
        assertThat(serialized.isSuccess()).isTrue();

        ParseResult<MySpec> reparsed = spec.parse(PacqBuf.wrap(serialized.get()));

        assertThat(reparsed.isSuccess()).isTrue();
        Message<MySpec> reparsedMessage = reparsed.message().get();
        assertThat(reparsedMessage.get(KEY_LEN)).contains("10");
        assertThat(reparsedMessage.get(KEY_DATA)).contains("HELLOWORLD");
    }

    @Test
    void test_serialize_withoutRegisteredHook_leavesStaleLengthPrefixUnchanged() {
        MySpec s = mySpec();
        PacqSpec<MySpec> spec = PacqSpec.<MySpec>builder(s)
                .withField(KEY_LEN, Layers.numericText(2))
                .withField(KEY_DATA, Layers.asciiText(10))
                .build();
        Message<MySpec> modified = MessageBuilder.forSpec(mySpec())
                .withField(KEY_LEN, "04")
                .withField(KEY_DATA, "HELLOWORLD")
                .build();

        Outcome<byte[]> result = spec.serialize(modified);

        assertThat(result.isSuccess()).isTrue();
        byte[] expected = "04HELLOWORLD".getBytes(StandardCharsets.US_ASCII);
        assertThat(result.get()).isEqualTo(expected);
    }

    @Test
    void test_serialize_hookReturningNull_throwsNullPointerException() {
        MySpec s = mySpec();
        RecomputeHook<MySpec> nullHook = message -> null;
        PacqSpec<MySpec> spec = PacqSpec.<MySpec>builder(s)
                .withField(KEY_LEN, Layers.numericText(2))
                .withField(KEY_DATA, Layers.asciiText(10))
                .withRecomputation(nullHook)
                .build();
        Message<MySpec> message = MessageBuilder.forSpec(mySpec())
                .withField(KEY_LEN, "04")
                .withField(KEY_DATA, "HELLOWORLD")
                .build();

        assertThatThrownBy(() -> spec.serialize(message))
                .isInstanceOf(NullPointerException.class);
    }

    // -----------------------------------------------------------------------
    // Absent declared field → SerializationError
    // -----------------------------------------------------------------------

    @Test
    void test_serialize_absentDeclaredField_returnsFailureNamingField() {
        PacqSpec<MySpec> spec = threeFieldSpec();
        Message<MySpec> incomplete = MessageBuilder.forSpec(mySpec())
                .withField(KEY_NUMERIC_2, "42")
                .withField(KEY_ASCII_4, "ABCD")
                .build();

        Outcome<byte[]> result = spec.serialize(incomplete);

        assertThat(result.isFailure()).isTrue();
        SerializationError error = (SerializationError) ((Outcome.Failure<byte[]>) result).cause();
        assertThat(error.message()).contains(FieldId.numeric(3).asText());
    }

    @Test
    void test_serialize_absentDeclaredField_doesNotThrow() {
        PacqSpec<MySpec> spec = threeFieldSpec();
        Message<MySpec> incomplete = MessageBuilder.forSpec(mySpec())
                .withField(KEY_NUMERIC_2, "42")
                .withField(KEY_ASCII_4, "ABCD")
                .build();

        assertThatCode(() -> spec.serialize(incomplete)).doesNotThrowAnyException();
    }

    // -----------------------------------------------------------------------
    // Layer-serialize failure → SerializationError
    // -----------------------------------------------------------------------

    @Test
    void test_serialize_nonDigitValueForNumericTextField_returnsFailure() {
        PacqSpec<MySpec> spec = threeFieldSpec();
        Message<MySpec> message = MessageBuilder.forSpec(mySpec())
                .withField(KEY_NUMERIC_2, "4A")
                .withField(KEY_ASCII_4, "ABCD")
                .withField(KEY_FIXED_3, new byte[] {0x01, 0x02, 0x03})
                .build();

        Outcome<byte[]> result = spec.serialize(message);

        assertThat(result.isFailure()).isTrue();
        SerializationError error = (SerializationError) ((Outcome.Failure<byte[]>) result).cause();
        assertThat(error.message()).contains("index 1").doesNotContain("A");
    }

    @Test
    void test_serialize_wrongLengthValueForFixedBytesField_returnsFailure() {
        PacqSpec<MySpec> spec = threeFieldSpec();
        Message<MySpec> message = MessageBuilder.forSpec(mySpec())
                .withField(KEY_NUMERIC_2, "42")
                .withField(KEY_ASCII_4, "ABCD")
                .withField(KEY_FIXED_3, new byte[] {0x01, 0x02})
                .build();

        Outcome<byte[]> result = spec.serialize(message);

        assertThat(result.isFailure()).isTrue();
        SerializationError error = (SerializationError) ((Outcome.Failure<byte[]>) result).cause();
        assertThat(error.message()).contains("expected array of length");
    }

    @Test
    void test_serialize_layerRejectedValue_doesNotThrow() {
        PacqSpec<MySpec> spec = threeFieldSpec();
        Message<MySpec> message = MessageBuilder.forSpec(mySpec())
                .withField(KEY_NUMERIC_2, "4A")
                .withField(KEY_ASCII_4, "ABCD")
                .withField(KEY_FIXED_3, new byte[] {0x01, 0x02, 0x03})
                .build();

        assertThatCode(() -> spec.serialize(message)).doesNotThrowAnyException();
    }

    // -----------------------------------------------------------------------
    // Empty spec
    // -----------------------------------------------------------------------

    @Test
    void test_serialize_emptySpec_returnsSuccessWithZeroLengthArray() {
        MySpec s = mySpec();
        PacqSpec<MySpec> emptySpec = PacqSpec.<MySpec>builder(s).build();
        Message<MySpec> emptyMessage = MessageBuilder.forSpec(mySpec()).build();

        Outcome<byte[]> result = emptySpec.serialize(emptyMessage);

        assertThat(result.isSuccess()).isTrue();
        assertThat(result.get()).isEmpty();
    }

    // -----------------------------------------------------------------------
    // Null message is rejected
    // -----------------------------------------------------------------------

    @Test
    void test_serialize_withNullMessage_throwsNullPointerException() {
        PacqSpec<MySpec> spec = threeFieldSpec();

        assertThatThrownBy(() -> spec.serialize(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("message");
    }

    // -----------------------------------------------------------------------
    // Thread safety: same PacqSpec serialized concurrently on N threads
    // -----------------------------------------------------------------------

    @Test
    void test_serialize_concurrentSerializesOnSameSpec_allThreadsProduceCorrectIndependentResults()
            throws Exception {
        PacqSpec<MySpec> spec = threeFieldSpec();
        int threadCount = 16;
        ExecutorService pool = Executors.newFixedThreadPool(threadCount);
        CountDownLatch startLatch = new CountDownLatch(1);
        java.util.List<Future<byte[]>> futures = new ArrayList<>(threadCount);
        java.util.List<byte[]> expectedPayloads = new ArrayList<>(threadCount);

        for (int t = 0; t < threadCount; t++) {
            byte[] payload = happyPayload();
            // Encode t (0..15) across both numeric digit positions so every thread's expected
            // payload is fully distinct (e.g. t=3 -> "03", t=13 -> "13") — a plain t % 10 would
            // collide for thread pairs 10 digits apart and hide a swapped-result cross-talk bug.
            payload[0] = (byte) ('0' + (t / 10));
            payload[1] = (byte) ('0' + (t % 10));
            expectedPayloads.add(payload);
            String numericValue = new String(payload, 0, 2, StandardCharsets.US_ASCII);
            Message<MySpec> message = MessageBuilder.forSpec(mySpec())
                    .withField(KEY_NUMERIC_2, numericValue)
                    .withField(KEY_ASCII_4, "ABCD")
                    .withField(KEY_FIXED_3, new byte[] {0x01, 0x02, 0x03})
                    .build();
            Future<byte[]> future = pool.submit(() -> {
                startLatch.await();
                Outcome<byte[]> result = spec.serialize(message);
                return result.get();
            });
            futures.add(future);
        }

        startLatch.countDown();
        pool.shutdown();

        for (int t = 0; t < threadCount; t++) {
            byte[] actual = futures.get(t).get();
            assertThat(actual)
                    .as("Thread %d should produce byte-identical result to its own input", t)
                    .isEqualTo(expectedPayloads.get(t));
        }
    }

    // -----------------------------------------------------------------------
    // A value the spec does not declare is an error, not left out
    // -----------------------------------------------------------------------

    private static final FieldKey<MySpec, String> KEY_OTHER = FieldKey.of(99);

    private static PacqSpec<MySpec> oneFieldSpec() {
        return PacqSpec.<MySpec>builder(mySpec()).withField(KEY_NUMERIC_2, Layers.numericText(2)).build();
    }

    private static String refused(PacqSpec<MySpec> spec, Message<MySpec> message) {
        Outcome<byte[]> outcome = spec.serialize(message);
        assertThat(outcome.isFailure()).isTrue();
        assertThat(outcome.causeOption().get()).isInstanceOf(SerializationError.class);
        return outcome.causeOption().get().message();
    }

    @Test
    void test_serialize_undeclaredField_isRefusedAndNamedWithoutTheValue() {
        Message<MySpec> message = MessageBuilder.forSpec(mySpec())
                .withField(KEY_NUMERIC_2, "42").withField(KEY_OTHER, "secret").build();

        assertThat(refused(oneFieldSpec(), message)).contains("field 99").contains("not declared")
                .doesNotContain("occurrence").doesNotContain("secret");
        assertThat(oneFieldSpec().serialize(message.without(KEY_OTHER)).isSuccess()).isTrue();
    }

    @Test
    void test_serialize_otherOccurrence_isRefusedAndNamed() {
        Message<MySpec> both = MessageBuilder.forSpec(mySpec())
                .withField(KEY_NUMERIC_2, "42").withField(KEY_NUMERIC_2.occurrence(2), "43").build();
        Message<MySpec> onlySecond = MessageBuilder.forSpec(mySpec())
                .withField(KEY_NUMERIC_2.occurrence(2), "43").build();

        assertThat(refused(oneFieldSpec(), both)).contains("field 1 (occurrence 2)").doesNotContain("43");
        assertThat(refused(oneFieldSpec(), onlySecond)).contains("field 1 (occurrence 2)").contains("not declared");
    }

    @Test
    void test_serialize_declaredRepeats_areWritten() {
        PacqSpec<MySpec> spec = PacqSpec.<MySpec>builder(mySpec()).allowRepeats()
                .withField(KEY_NUMERIC_2, Layers.numericText(2)).withField(KEY_NUMERIC_2, Layers.numericText(2)).build();
        Message<MySpec> two = MessageBuilder.forSpec(mySpec())
                .withField(KEY_NUMERIC_2, "42").withField(KEY_NUMERIC_2.occurrence(2), "43").build();

        assertThat(spec.serialize(two).get()).containsExactly('4', '2', '4', '3');
        assertThat(refused(spec, two.with(KEY_NUMERIC_2.occurrence(3), "44"))).contains("field 1 (occurrence 3)");
    }

    @Test
    void test_serialize_undeclaredLazyValue_isNotDecoded() {
        java.util.Map<FieldId, io.vavr.Lazy<Object>> fields = new java.util.LinkedHashMap<>();
        fields.put(KEY_NUMERIC_2.id(), io.vavr.Lazy.of(() -> "42"));
        fields.put(KEY_OTHER.id(), io.vavr.Lazy.of(() -> {
            throw new AssertionError("decoded");
        }));

        assertThat(refused(oneFieldSpec(), new Message<>(fields))).contains("field 99");
    }

    @Test
    void test_serialize_emptySpec_writesOnlyAnEmptyMessage() {
        PacqSpec<MySpec> empty = PacqSpec.<MySpec>builder(mySpec()).build();

        assertThat(empty.serialize(MessageBuilder.forSpec(mySpec()).build()).get()).isEmpty();
        assertThat(refused(empty, MessageBuilder.forSpec(mySpec()).withField(KEY_OTHER, "x").build()))
                .contains("field 99");
    }

    @Test
    void test_serialize_recomputeHooks_runBeforeTheCheck() {
        Message<MySpec> plain = MessageBuilder.forSpec(mySpec()).withField(KEY_NUMERIC_2, "42").build();
        PacqSpec<MySpec> adds = PacqSpec.<MySpec>builder(mySpec())
                .withField(KEY_NUMERIC_2, Layers.numericText(2))
                .withRecomputation(message -> message.with(KEY_OTHER, "secret")).build();
        PacqSpec<MySpec> removes = PacqSpec.<MySpec>builder(mySpec())
                .withField(KEY_NUMERIC_2, Layers.numericText(2))
                .withRecomputation(message -> message.without(KEY_OTHER)).build();

        assertThat(refused(adds, plain)).contains("field 99").doesNotContain("secret");
        assertThat(removes.serialize(plain.with(KEY_OTHER, "helper")).get()).containsExactly('4', '2');
    }
}
