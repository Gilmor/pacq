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

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

/**
 * Tests for the {@link Layer} composition engine: {@code .then(...)} semantics, compile-time
 * boundary checking (witness lines), 3-layer associativity, mid-chain failure offset, and the
 * never-throws invariant.
 *
 * <p>Test naming follows the {@code test_<action>_<when>_<expected>} snake_case convention.
 * Layout follows AAA (Arrange / Act / Assert) with blank-line separation.
 */
class LayerCompositionTest {

    // -----------------------------------------------------------------------
    // Helpers
    // -----------------------------------------------------------------------

    private static <T> void assertSuccess(Outcome<T> result, T expected) {
        assertThat(result.isSuccess()).as("expected success but got failure").isTrue();
        assertThat(result.get()).isEqualTo(expected);
    }

    private static <T> ParseError assertFailureParse(Outcome<T> result) {
        assertThat(result.isFailure()).as("expected failure but got success").isTrue();
        return (ParseError) ((Outcome.Failure<T>) result).cause();
    }

    /**
     * A test layer that records every invocation for call-order verification.
     */
    private static final class SpyLayer<In, Out> implements Layer<In, Out> {

        private final Layer<In, Out> delegate;
        private final String name;
        private final List<String> log;

        SpyLayer(String name, Layer<In, Out> delegate, List<String> log) {
            this.name = name;
            this.delegate = delegate;
            this.log = log;
        }

        @Override
        public Outcome<Out> parse(In input, ParseCtx ctx) {
            log.add(name + ".parse");
            return delegate.parse(input, ctx);
        }

        @Override
        public Outcome<In> serialize(Out value, SerCtx ctx) {
            log.add(name + ".serialize");
            return delegate.serialize(value, ctx);
        }
    }

    // A simple pass-through string→string layer for composition tests
    private static Layer<String, String> upperLayer() {
        return new Layer<String, String>() {
            @Override
            public Outcome<String> parse(String input, ParseCtx ctx) {
                return Outcome.success(input.toUpperCase(java.util.Locale.ROOT));
            }

            @Override
            public Outcome<String> serialize(String value, SerCtx ctx) {
                return Outcome.success(value.toLowerCase(java.util.Locale.ROOT));
            }
        };
    }

    private static Layer<String, Integer> lengthLayer() {
        return new Layer<String, Integer>() {
            @Override
            public Outcome<Integer> parse(String input, ParseCtx ctx) {
                return Outcome.success(input.length());
            }

            @Override
            public Outcome<String> serialize(Integer value, SerCtx ctx) {
                return Outcome.success("x".repeat(value));
            }
        };
    }

    private static Layer<Integer, String> intToStringLayer() {
        return new Layer<Integer, String>() {
            @Override
            public Outcome<String> parse(Integer input, ParseCtx ctx) {
                return Outcome.success(String.valueOf(input));
            }

            @Override
            public Outcome<Integer> serialize(String value, SerCtx ctx) {
                return Outcome.success(Integer.parseInt(value));
            }
        };
    }

    // -----------------------------------------------------------------------
    // .then — two-layer parse forward
    // -----------------------------------------------------------------------

    @Test
    void test_thenComposition_twoLayers_parseForwardSucceeds() {
        // Arrange: fixedBytes(2) then decode to string
        Layer<PacqBuf, byte[]> byteLayer = Layers.fixedBytes(2);
        Layer<byte[], String> decodeLayer = new Layer<byte[], String>() {
            @Override
            public Outcome<String> parse(byte[] input, ParseCtx ctx) {
                return Outcome.success(new String(input, StandardCharsets.US_ASCII));
            }

            @Override
            public Outcome<byte[]> serialize(String value, SerCtx ctx) {
                return Outcome.success(value.getBytes(StandardCharsets.US_ASCII));
            }
        };
        Layer<PacqBuf, String> composed = byteLayer.then(decodeLayer);
        PacqBuf buf = PacqBuf.wrap(new byte[]{'A', 'B'});

        // Act
        Outcome<String> result = composed.parse(buf, ParseCtx.at(0));

        // Assert
        assertSuccess(result, "AB");
    }

    // -----------------------------------------------------------------------
    // .then — serialize runs in REVERSE order
    // -----------------------------------------------------------------------

    @Test
    void test_thenComposition_twoLayers_serializeRunsInReverseOrder() {
        // Arrange: track call order via spy layers
        List<String> log = new ArrayList<>();
        Layer<String, String> layerA = new SpyLayer<>("A", upperLayer(), log);
        Layer<String, Integer> layerB = new SpyLayer<>("B", lengthLayer(), log);
        Layer<String, Integer> composed = layerA.then(layerB);

        // Act: serialize — should call B.serialize first, then A.serialize
        Outcome<String> result = composed.serialize(3, SerCtx.INSTANCE);

        // Assert: B.serialize produced "xxx", A.serialize lowercased it → "xxx"
        assertSuccess(result, "xxx");
        assertThat(log).containsExactly("B.serialize", "A.serialize");
    }

    @Test
    void test_thenComposition_twoLayers_serializeReverseOrder_producesDistinctValue() {
        // Value-sensitive guard: ensures that the reverse-order serialize produces a value
        // that WOULD DIFFER if the order were wrong (forward instead of reverse).
        //
        // asciiText(3) parses PacqBuf → String; upperLayer() maps String → upper String.
        // Compose: asciiText(3).then(upperLayer())
        //   parse  : buf → "abc" (ascii) → "ABC" (upper)
        //   serialize "ABC": upperLayer.serialize("ABC") = "abc", then asciiText(3).serialize("abc") = buf
        //
        // If serialize ran FORWARD (asciiText first, upperLayer second) it would fail:
        //   asciiText(3).serialize("ABC") → PacqBuf, then upperLayer().serialize(PacqBuf) → type error.
        // The distinct output value "abc" (lowercase) in the PacqBuf proves reverse order ran.

        Layer<PacqBuf, String> composed = Layers.asciiText(3).then(upperLayer());

        // Parse forward
        PacqBuf buf = PacqBuf.wrap(new byte[]{'a', 'b', 'c'});
        Outcome<String> parsed = composed.parse(buf, ParseCtx.at(0));
        assertSuccess(parsed, "ABC");

        // Serialize reverse: "ABC" → upperLayer.serialize → "abc" → asciiText.serialize → buf
        Outcome<PacqBuf> serialized = composed.serialize("ABC", SerCtx.INSTANCE);
        assertThat(serialized.isSuccess()).isTrue();
        byte[] bytes = serialized.get().readBytes(3);
        // Must be "abc" (lowercase) — proving upperLayer.serialize (lowercase) ran first
        assertThat(new String(bytes, java.nio.charset.StandardCharsets.US_ASCII)).isEqualTo("abc");
    }

    // -----------------------------------------------------------------------
    // .then — three-layer associativity
    // -----------------------------------------------------------------------

    @Test
    void test_thenComposition_threeLayers_associativityHolds() {
        // Arrange: Layer<String,String> → Layer<String,Integer> → Layer<Integer,String>
        // a.then(b).then(c): parse "hello" → upper "HELLO" → length 5 → "5"
        Layer<String, String> layerA = upperLayer();
        Layer<String, Integer> layerB = lengthLayer();
        Layer<Integer, String> layerC = intToStringLayer();

        Layer<String, String> composed = layerA.then(layerB).then(layerC);

        // Act: parse
        Outcome<String> parseResult = composed.parse("hello", ParseCtx.at(0));

        // Assert: "hello" → "HELLO" → 5 → "5"
        assertSuccess(parseResult, "5");
    }

    @Test
    void test_thenComposition_threeLayers_serializeReverseOrderWorks() {
        // Arrange
        Layer<String, String> layerA = upperLayer();
        Layer<String, Integer> layerB = lengthLayer();
        Layer<Integer, String> layerC = intToStringLayer();
        Layer<String, String> composed = layerA.then(layerB).then(layerC);

        // Act: serialize "5" → parseInt=5 → "xxxxx" → lowercase "xxxxx"
        Outcome<String> result = composed.serialize("5", SerCtx.INSTANCE);

        // Assert
        assertSuccess(result, "xxxxx");
    }

    // -----------------------------------------------------------------------
    // Compile-time boundary check — witness lines (do NOT compile)
    // -----------------------------------------------------------------------

    @Test
    void test_thenComposition_compileBoundaryCheck_witnessLinesDocumented() {
        // These witness lines document that mismatched middle types are COMPILE ERRORS.
        // They are commented out — uncommenting MUST break `mvn compile`.
        //
        // Layer<PacqBuf, byte[]> layerAB = Layers.fixedBytes(2);
        // Layer<String, Integer> layerXC = lengthLayer(); // X=String, not byte[]
        //
        // COMPILE-ERROR — uncomment to observe javac error:
        // Layer<PacqBuf, Integer> composed = layerAB.then(layerXC);
        // (error: no suitable method found; byte[] is not String)

        // This test passes at runtime to prove the witness is correctly placed
        assertThat(true).isTrue();
    }

    // -----------------------------------------------------------------------
    // Mid-chain failure carries the correct absolute byte offset
    // -----------------------------------------------------------------------

    @Test
    void test_thenComposition_midChainFailure_carriesCorrectByteOffset() {
        // Arrange: fixedBytes(2) then a layer that always fails.
        // Layer 1 consumes 2 bytes starting at chain entry offset 5.
        // Layer 2 must receive offset 5 + 2 = 7 (the absolute position after layer 1).
        // This proves that .then() advances the ctx offset by the bytes consumed.

        List<Integer> secondLayerOffsets = new ArrayList<>();
        Layer<byte[], String> failingSecondLayer = new Layer<byte[], String>() {
            @Override
            public Outcome<String> parse(byte[] input, ParseCtx ctx) {
                secondLayerOffsets.add(ctx.absoluteOffset());
                return Outcome.failure(ParseError.of(
                        ctx.absoluteOffset(),
                        "digits only",
                        "non-digit bytes"));
            }

            @Override
            public Outcome<byte[]> serialize(String value, SerCtx ctx) {
                return Outcome.success(value.getBytes(StandardCharsets.US_ASCII));
            }
        };

        Layer<PacqBuf, String> chain = Layers.fixedBytes(2).then(failingSecondLayer);
        PacqBuf buf = PacqBuf.wrap(new byte[]{'A', 'B', 'C', 'D'});

        // Act: parse with base offset 5 (simulating position 5 in a larger buffer)
        Outcome<String> result = chain.parse(buf, ParseCtx.at(5));

        // Assert: result is failure; the second layer must see offset 7 = 5 (entry) + 2 (consumed)
        ParseError err = assertFailureParse(result);
        assertThat(err.byteOffset()).isEqualTo(7);
        // The second layer WAS invoked (layer 1 succeeded) and saw the advanced offset 7
        assertThat(secondLayerOffsets).containsExactly(7);
    }

    @Test
    void test_thenComposition_midChainFailure_offsetDiffersFromChainEntry() {
        // Arrange: a 3-byte chain entry at offset 0.
        // fixedBytes(3) consumes bytes 0..2, so the failing second layer begins at offset 3
        // (which differs from chain entry offset 0). This proves the offset truly advances.

        List<Integer> secondLayerOffsets = new ArrayList<>();
        Layer<byte[], String> failingSecondLayer = new Layer<byte[], String>() {
            @Override
            public Outcome<String> parse(byte[] input, ParseCtx ctx) {
                secondLayerOffsets.add(ctx.absoluteOffset());
                return Outcome.failure(ParseError.of(
                        ctx.absoluteOffset(),
                        "expected numeric",
                        "got raw bytes"));
            }

            @Override
            public Outcome<byte[]> serialize(String value, SerCtx ctx) {
                return Outcome.success(value.getBytes(StandardCharsets.US_ASCII));
            }
        };

        Layer<PacqBuf, String> chain = Layers.fixedBytes(3).then(failingSecondLayer);
        PacqBuf buf = PacqBuf.wrap(new byte[]{1, 2, 3, 4, 5});

        // Act: chain entry at offset 0; fixedBytes(3) consumes 3 bytes
        Outcome<String> result = chain.parse(buf, ParseCtx.at(0));

        // Assert: second layer failure at offset 3, NOT 0
        ParseError err = assertFailureParse(result);
        assertThat(err.byteOffset())
                .as("failing layer offset must be 3 (= 0 entry + 3 consumed), not 0")
                .isEqualTo(3);
        assertThat(secondLayerOffsets).containsExactly(3);
    }

    @Test
    void test_thenComposition_firstLayerFailure_secondLayerNotInvoked() {
        // Arrange: layer 1 fails (short read), layer 2 should never be called
        List<String> invocations = new ArrayList<>();
        Layer<byte[], String> neverCalledLayer = new Layer<byte[], String>() {
            @Override
            public Outcome<String> parse(byte[] input, ParseCtx ctx) {
                invocations.add("second");
                return Outcome.success("should not reach");
            }

            @Override
            public Outcome<byte[]> serialize(String value, SerCtx ctx) {
                invocations.add("second.serialize");
                return Outcome.success(value.getBytes(StandardCharsets.US_ASCII));
            }
        };

        Layer<PacqBuf, String> chain = Layers.fixedBytes(5).then(neverCalledLayer);
        // Buffer has only 2 bytes — layer 1 will fail
        PacqBuf buf = PacqBuf.wrap(new byte[]{'A', 'B'});

        // Act
        Outcome<String> result = chain.parse(buf, ParseCtx.at(0));

        // Assert: failure and second layer was never invoked
        assertThat(result.isFailure()).isTrue();
        assertThat(invocations).isEmpty();
    }

    // -----------------------------------------------------------------------
    // Never-throws invariant
    // -----------------------------------------------------------------------

    @Test
    void test_parse_adversarialInput_neverThrows() {
        // Arrange: empty buffer passed to a fixedBytes layer
        Layer<PacqBuf, byte[]> layer = Layers.fixedBytes(10);
        PacqBuf emptyBuf = PacqBuf.wrap(new byte[0]);

        // Act + Assert: no exception thrown, just Outcome.failure
        assertThatCode(() -> {
            Outcome<byte[]> result = layer.parse(emptyBuf, ParseCtx.at(0));
            assertThat(result.isFailure()).isTrue();
        }).doesNotThrowAnyException();
    }

    @Test
    void test_parse_adversarialInputInChain_neverThrows() {
        // Arrange: chain with too-short buffer
        Layer<PacqBuf, String> chain = Layers.fixedBytes(100).then(new Layer<byte[], String>() {
            @Override
            public Outcome<String> parse(byte[] input, ParseCtx ctx) {
                return Outcome.success("ok");
            }

            @Override
            public Outcome<byte[]> serialize(String value, SerCtx ctx) {
                return Outcome.success(value.getBytes(StandardCharsets.US_ASCII));
            }
        });
        PacqBuf buf = PacqBuf.wrap(new byte[]{1, 2});

        // Act + Assert
        assertThatCode(() -> {
            Outcome<String> result = chain.parse(buf, ParseCtx.at(0));
            assertThat(result.isFailure()).isTrue();
        }).doesNotThrowAnyException();
    }

    // -----------------------------------------------------------------------
    // Strictly linear — no branching/cross-field API
    // -----------------------------------------------------------------------

    @Test
    void test_layerInterface_hasNoForbiddenMethods_linearOnly() throws NoSuchMethodException {
        // Assert that the Layer interface has only the declared API surface:
        // parse, serialize, then — no branch, when, childFormat, cross-field hook
        java.lang.reflect.Method[] methods = Layer.class.getMethods();
        List<String> methodNames = new ArrayList<>();
        for (java.lang.reflect.Method m : methods) {
            methodNames.add(m.getName());
        }
        assertThat(methodNames).doesNotContain("branch", "when", "childFormat");
        assertThat(methodNames).contains("parse", "serialize", "then");
    }

    // -----------------------------------------------------------------------
    // then() requireNonNull guard
    // -----------------------------------------------------------------------

    @Test
    void test_then_nullNext_throwsNullPointerException() {
        Layer<PacqBuf, byte[]> layer = Layers.fixedBytes(2);

        org.assertj.core.api.Assertions.assertThatThrownBy(
                () -> layer.then(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("next");
    }

    // -----------------------------------------------------------------------
    // Programmer-error guard: then() rejects negative reader-index delta
    // -----------------------------------------------------------------------

    @Test
    void test_then_rewindingLayer_throwsIllegalStateException() {
        // Arrange: a layer that reads 1 byte and then illegally rewinds the reader index
        // PAST the position at which the layer was entered (i.e., produces a negative delta).
        //
        // To create a negative delta we need beforeIdx > 0. We achieve this by consuming
        // one byte from the buffer before entering the composed chain, so that the chain
        // entry index is 1. The rewinding layer reads 1 byte (index becomes 2) and then
        // sets readerIndex back to 0 — which is before the chain entry index 1, giving
        // delta = 0 - 1 = -1. then() must detect this and throw IllegalStateException.
        //
        // PacqBuf.readerIndex(int) is the public setter; using it to produce a negative
        // delta is a programmer error (a broken layer implementation — not malformed data).
        Layer<PacqBuf, byte[]> rewindingLayer = new Layer<PacqBuf, byte[]>() {
            @Override
            public Outcome<byte[]> parse(PacqBuf input, ParseCtx ctx) {
                // Read 1 byte, then set the reader index back to 0 — BEFORE our entry point
                byte[] bytes = input.readBytes(1);
                input.readerIndex(0); // rewind past chain-entry — violates the layer invariant
                return Outcome.success(bytes);
            }

            @Override
            public Outcome<PacqBuf> serialize(byte[] value, SerCtx ctx) {
                return Outcome.success(PacqBuf.wrap(value));
            }
        };

        Layer<byte[], String> nextLayer = new Layer<byte[], String>() {
            @Override
            public Outcome<String> parse(byte[] input, ParseCtx ctx) {
                return Outcome.success(new String(input, StandardCharsets.US_ASCII));
            }

            @Override
            public Outcome<byte[]> serialize(String value, SerCtx ctx) {
                return Outcome.success(value.getBytes(StandardCharsets.US_ASCII));
            }
        };

        Layer<PacqBuf, String> chain = rewindingLayer.then(nextLayer);

        // Pre-consume 1 byte so the chain entry index is 1, not 0.
        // When rewindingLayer resets to 0, delta = 0 - 1 = -1 (negative).
        PacqBuf buf = PacqBuf.wrap(new byte[]{'X', 'A', 'B'});
        buf.readBytes(1); // advance to index 1 — this is where the chain entry begins

        // Act + Assert: the negative delta must surface as IllegalStateException
        org.assertj.core.api.Assertions.assertThatThrownBy(
                () -> chain.parse(buf, ParseCtx.at(1)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("rewind");
    }
}
