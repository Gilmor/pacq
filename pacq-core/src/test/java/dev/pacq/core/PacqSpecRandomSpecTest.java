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
import dev.pacq.core.field.FieldNode;
import dev.pacq.core.field.NodeKind;
import dev.pacq.core.field.Prefix;
import dev.pacq.core.field.PrefixKind;
import dev.pacq.core.layer.Layers;
import dev.pacq.core.layer.ParseCtx;
import dev.pacq.core.layer.PrefixPart;
import dev.pacq.core.layer.PrefixWriter;
import dev.pacq.core.layer.PrefixedLayer;
import dev.pacq.core.layer.SerCtx;
import dev.pacq.core.outcome.ParseError;
import dev.pacq.core.sensitivity.FieldSensitivity;
import dev.pacq.core.trace.AsciiArtExporter;
import dev.pacq.core.trace.Trace;
import io.vavr.collection.List;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Properties that hold for every spec the builder can declare and every input: parsing never throws,
 * and the leaves plus the prefixes cover each byte exactly once. Specs, valid messages, cuts and byte
 * changes come from fixed seeds, so a failure names the seed that repeats it.
 */
class PacqSpecRandomSpecTest {

    interface Spec {}

    private static final int SPECS = 400;
    private static final int CHANGES_PER_SPEC = 40;
    private static final String PAN = "4111111111111111";

    /** A spec with a message it can parse; {@code failsAlways} when the scan end is an error. */
    private record Sample(PacqSpec<Spec> spec, byte[] valid, boolean failsAlways, boolean readOnly) {
    }

    // --- generator ---------------------------------------------------------------------------

    private static Sample randomSample(Random random, int depth) {
        PacqSpec.Builder<Spec> builder = PacqSpec.builder(new Spec() {});
        ByteArrayOutputStream valid = new ByteArrayOutputStream();
        boolean repeats = random.nextBoolean();
        if (repeats) {
            builder.allowRepeats();
        }
        boolean readOnly = false;
        boolean fails = false;
        int calls = random.nextInt(7);
        for (int i = 0; i < calls; i++) {
            int id = repeats ? random.nextInt(3) : i;
            switch (random.nextInt(depth < 3 ? 7 : 6)) {
                case 0 -> {
                    int length = random.nextInt(4);
                    valid.writeBytes(prefixes(builder.withField(key(id), Layers.asciiText(length)), random, length));
                    valid.writeBytes("wxyz".substring(0, length).getBytes(StandardCharsets.US_ASCII));
                    modify(builder, random);
                }
                case 1 -> {
                    valid.writeBytes(prefixes(builder.withField(key(id), Layers.numericText(2)), random, 2));
                    valid.writeBytes("07".getBytes(StandardCharsets.US_ASCII));
                    modify(builder, random);
                }
                case 2 -> {
                    int length = random.nextInt(3) + 1;
                    FieldKey<Spec, byte[]> key = FieldKey.of(id);
                    valid.writeBytes(prefixes(builder.withField(key, Layers.fixedBytes(length)), random, length));
                    valid.writeBytes(new byte[length]);
                    modify(builder, random);
                }
                case 3 -> {
                    builder.withField(key(id), oneDigitPrefixed());
                    valid.writeBytes("3uvw".getBytes(StandardCharsets.US_ASCII));
                    modify(builder, random);
                }
                case 4 -> {
                    int length = random.nextInt(3);
                    builder.withUnknown(length);
                    valid.writeBytes(new byte[length]);
                    readOnly |= length > 0;
                }
                case 5 -> {
                    valid.writeBytes(prefixes(builder.withField(key(id), Layers.numericText(16)), random, 16));
                    builder.censor(random.nextBoolean() ? FieldSensitivity.masked() : FieldSensitivity.hidden());
                    valid.writeBytes(PAN.getBytes(StandardCharsets.US_ASCII));
                }
                default -> {
                    Sample child = randomSample(random, depth + 1);
                    FieldKey<Spec, Message<Spec>> key = FieldKey.of(id);
                    valid.writeBytes(prefixes(
                            builder.withChildFormat(key, child.valid().length, child.spec()), random,
                            child.valid().length));
                    valid.writeBytes(child.valid());
                    readOnly |= child.readOnly();
                    fails |= child.failsAlways();
                }
            }
        }
        switch (random.nextInt(8)) {
            case 0 -> {
                builder.failWith(ParseError.of(valid.size(), "scan", "end"));
                valid.writeBytes(PAN.getBytes(StandardCharsets.US_ASCII));
                fails = true;
            }
            case 1 -> {
                builder.failAtUnknown("a declared field", "another one");
                valid.writeBytes("rest".getBytes(StandardCharsets.US_ASCII));
                fails = true;
            }
            default -> {
            }
        }
        return new Sample(builder.build(), valid.toByteArray(), fails, readOnly || fails);
    }

    private static FieldKey<Spec, String> key(int id) {
        return FieldKey.of(id);
    }

    /** Adds up to two prefixes to the last field and returns their bytes for a value of {@code length}. */
    private static byte[] prefixes(PacqSpec.Builder<Spec> builder, Random random, int length) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        int parts = random.nextInt(3);
        for (int i = 0; i < parts; i++) {
            boolean tag = random.nextBoolean();
            PrefixWriter writer = value -> Outcome.success(
                    tag ? new byte[] {'T', 'G'} : new byte[] {(byte) (value >> 8), (byte) value});
            builder.prefix(tag ? PrefixKind.TAG : PrefixKind.LENGTH, 2, writer);
            bytes.writeBytes(writer.write(length).get());
        }
        return bytes.toByteArray();
    }

    private static void modify(PacqSpec.Builder<Spec> builder, Random random) {
        if (random.nextBoolean()) {
            builder.name("field");
        }
        if (random.nextBoolean()) {
            builder.kind(List.of(NodeKind.values()).get(random.nextInt(NodeKind.values().length)));
        }
    }

    /** One digit with the length, then so many ASCII characters. */
    private static PrefixedLayer<String> oneDigitPrefixed() {
        return new PrefixedLayer<>() {
            @Override
            public Outcome<String> parse(PacqBuf input, ParseCtx ctx) {
                int start = input.readerIndex();
                int length = input.readableBytes() == 0 ? -1 : input.getUnsignedByte(start) - '0';
                if (length < 0 || length > 9 || length >= input.readableBytes()) {
                    return Outcome.failure(ParseError.of(start, "a one-digit prefix and its value", "other bytes"));
                }
                input.readerIndex(start + 1);
                return Layers.asciiText(length).parse(input, ctx);
            }

            @Override
            public Outcome<PacqBuf> serialize(String value, SerCtx ctx) {
                return Outcome.success(PacqBuf.wrap(
                        (value.length() + value).getBytes(StandardCharsets.US_ASCII)));
            }

            @Override
            public List<PrefixPart> prefixes(PacqBuf field) {
                return List.of(new PrefixPart(PrefixKind.LENGTH, 1));
            }
        };
    }

    // --- checks ------------------------------------------------------------------------------

    /** Parses {@code input} behind {@code start} foreign bytes and checks the tree and the trace. */
    private static ParseResult<Spec> parseAndCheck(PacqSpec<Spec> spec, byte[] input, int start, String seed) {
        byte[] whole = new byte[start + input.length];
        System.arraycopy(input, 0, whole, start, input.length);
        PacqBuf buf = PacqBuf.wrap(whole);
        buf.readerIndex(start);

        ParseResult<Spec> result = spec.parse(buf);

        FieldNode root = result.rootNode();
        int[] covered = new int[whole.length];
        cover(root, covered);
        for (int i = 0; i < covered.length; i++) {
            assertThat(covered[i]).as("%s: times byte %d is covered", seed, i).isEqualTo(i < start ? 0 : 1);
        }
        assertThat(root.offset()).as(seed).isEqualTo(start);
        assertThat(root.length()).as(seed).isEqualTo(input.length);
        assertContiguous(root, seed);
        assertThat(Trace.of(result, PacqBuf.wrap(whole)).isComplete()).as(seed).isEqualTo(result.isSuccess());
        result.error().forEach(
                error -> assertThat(error.deepest().byteOffset()).as(seed).isBetween(0, whole.length));
        return result;
    }

    private static void cover(FieldNode node, int[] covered) {
        for (Prefix part : node.prefixes()) {
            for (int i = part.offset(); i < part.offset() + part.length(); i++) {
                covered[i]++;
            }
        }
        if (node.isLeaf()) {
            for (int i = node.valueOffset(); i < node.endExclusive(); i++) {
                covered[i]++;
            }
        }
        node.children().forEach(child -> cover(child, covered));
    }

    private static void assertContiguous(FieldNode node, String seed) {
        int offset = node.valueOffset();
        for (FieldNode child : node.children()) {
            assertThat(child.offset()).as(seed).isEqualTo(offset);
            offset = child.endExclusive();
            assertContiguous(child, seed);
        }
        if (node.hasChildren()) {
            assertThat(offset).as(seed).isEqualTo(node.endExclusive());
        }
    }

    // --- properties --------------------------------------------------------------------------

    @Test
    void test_parse_validMessageOfRandomSpec_succeedsAndSerializesBack() {
        int serialized = 0;
        for (int seed = 0; seed < SPECS; seed++) {
            Random random = new Random(seed);
            Sample sample = randomSample(random, 0);

            ParseResult<Spec> result =
                    parseAndCheck(sample.spec(), sample.valid(), random.nextInt(3), "seed " + seed);

            assertThat(result.isFailure()).as("seed %d", seed).isEqualTo(sample.failsAlways());
            if (!sample.readOnly()) {
                assertThat(sample.spec().serialize(result.message().get()).get())
                        .as("seed %d", seed).isEqualTo(sample.valid());
                serialized++;
            }
        }
        assertThat(serialized).as("specs that serialize").isGreaterThan(SPECS / 10);
    }

    @Test
    void test_parse_changedMessageOfRandomSpec_neverThrowsAndCoversEachByteOnce() {
        for (int seed = 0; seed < SPECS; seed++) {
            Random random = new Random(seed);
            Sample sample = randomSample(random, 0);
            for (int change = 0; change < CHANGES_PER_SPEC; change++) {
                byte[] input = Arrays.copyOf(
                        sample.valid(), Math.max(0, sample.valid().length + random.nextInt(8) - 4));
                for (int i = random.nextInt(4); i > 0 && input.length > 0; i--) {
                    input[random.nextInt(input.length)] = (byte) random.nextInt(256);
                }

                parseAndCheck(sample.spec(), input, random.nextInt(3), "seed " + seed + ", change " + change);
            }
        }
    }

    @Test
    void test_parse_messageCutAtEveryLength_coversEachByteAndNeverShowsThePan() {
        int withPan = 0;
        for (int seed = 0; seed < SPECS; seed++) {
            Sample sample = randomSample(new Random(seed), 0);
            if (new String(sample.valid(), StandardCharsets.US_ASCII).contains(PAN)) {
                withPan++;
            }
            for (int length = 0; length <= sample.valid().length; length++) {
                byte[] input = Arrays.copyOf(sample.valid(), length);
                String at = "seed " + seed + ", length " + length;

                ParseResult<Spec> result = parseAndCheck(sample.spec(), input, 0, at);

                Trace trace = Trace.of(result, PacqBuf.wrap(input));
                assertNoPan(new AsciiArtExporter().render(trace), at);
                assertNoPan(trace.toString(), at);
                assertNoPan(result.toString(), at);
                assertNoDisplayedPan(result.rootNode(), PacqBuf.wrap(input), at);
            }
        }
        assertThat(withPan).as("specs with a PAN").isGreaterThan(SPECS / 4);
    }

    private static void assertNoDisplayedPan(FieldNode node, PacqBuf source, String seed) {
        assertNoPan(node.displayValue(source), seed);
        node.children().forEach(child -> assertNoDisplayedPan(child, source, seed));
    }

    /** Four digits are enough to tell: no other sample byte is a {@code 1}. */
    private static void assertNoPan(String text, String seed) {
        String start = PAN.substring(0, 4);
        assertThat(text).as(seed).doesNotContain(start)
                .doesNotContain(HexFormat.of().formatHex(start.getBytes(StandardCharsets.US_ASCII)));
    }
}
