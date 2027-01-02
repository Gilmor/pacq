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
package dev.pacq.ber.tlv;

import dev.pacq.ber.tlv.Samples.Order;
import dev.pacq.core.FieldKey;
import dev.pacq.core.Message;
import dev.pacq.core.PacqBuf;
import dev.pacq.core.PacqSpec;
import dev.pacq.core.ParseResult;
import dev.pacq.core.field.FieldNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

import static dev.pacq.ber.tlv.Samples.ORDER_TABLE;
import static dev.pacq.ber.tlv.Samples.ascii;
import static dev.pacq.ber.tlv.Samples.assertCoversEachByteOnce;
import static dev.pacq.ber.tlv.Samples.in;
import static dev.pacq.ber.tlv.Samples.item;
import static dev.pacq.ber.tlv.Samples.shape;
import static dev.pacq.ber.tlv.Samples.wire;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Malformed content is an error inside the input, keeps what was read before it and never throws. Random
 * inputs come from fixed seeds, so a failure names the seed that repeats it.
 */
class BerTlvMalformedDataTest {

    private interface Host {
    }

    private static ParseResult<Order> parse(byte[] input, boolean hexText, String description) {
        BerTlvTable<Order> table = in(ORDER_TABLE, hexText);
        ParseResult<Order> result = table.parse(PacqBuf.wrap(input));
        assertCoversEachByteOnce(result, input.length, description);
        result.error().forEach(error ->
                assertThat(error.byteOffset()).as(description).isBetween(0, input.length));

        PacqSpec<Host> host = PacqSpec.<Host>builder(new Host() {
        }).withChildFormat(FieldKey.<Host, Message<Order>>of(1), input.length,
                table.childSpec(PacqBuf.wrap(input))).build();
        ParseResult<Host> grafted = host.parse(PacqBuf.wrap(input));
        assertCoversEachByteOnce(grafted, input.length, description);
        assertThat(grafted.isSuccess()).as(description).isEqualTo(result.isSuccess());
        return result;
    }

    /** Adds the primitive items; a template cut behind its length is a leaf too and starts with {@code E}. */
    private static void addComplete(FieldNode node, int end, List<String> items) {
        for (FieldNode child : node.children()) {
            String tag = child.id().map(id -> id.asText()).getOrElse("E");
            if (!tag.startsWith("E") && child.endExclusive() <= end) {
                items.add(tag + "@" + child.offset() + "+" + child.length());
            }
            addComplete(child, end, items);
        }
    }

    private static List<String> completeItems(FieldNode root, int end) {
        List<String> items = new ArrayList<>();
        addComplete(root, end, items);
        return items;
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void test_parse_nestedMessageCutAtEveryByte_keepsTheItemsBeforeTheCut(boolean hexText) {
        String content = item("81", "3432") + item("E1", item("81", "523137") + item("82", "C1C2C3"))
                + item("E3", item("E1", item("DF01", "0A0B") + item("81", "4B".repeat(130))) + item("C5", ""))
                + item("DF01", "0A0B");
        byte[] whole = wire(content, hexText);
        FieldNode wholeTree = parse(whole, hexText, "whole").rootNode();
        int width = hexText ? 2 : 1;
        // The content is complete only between two items at the top level.
        List<Integer> ends = new ArrayList<>(List.of(0));
        wholeTree.children().forEach(child -> ends.add(child.endExclusive()));

        for (int length = 0; length <= whole.length; length++) {
            String description = "cut at " + length;
            ParseResult<Order> result = parse(Arrays.copyOf(whole, length), hexText, description);

            assertThat(result.isSuccess()).as(description).isEqualTo(ends.contains(length));
            assertThat(completeItems(result.rootNode(), length)).as(description)
                    .isEqualTo(completeItems(wholeTree, length));
        }
        assertThat(whole.length).isGreaterThan(150 * width);
    }

    @Test
    void test_parse_templateLongerThanTheData_reportsItsLengthInWireBytes() {
        ParseResult<Order> binary = parse(wire("E120" + "810131" + "8202C1", false), false, "");
        ParseResult<Order> hexText = parse(wire("E120" + "810131" + "8202C1", true), true, "");

        assertThat(binary.error().get().byteOffset()).isEqualTo(2);
        assertThat(binary.error().get().expected()).isEqualTo("32 value bytes");
        assertThat(hexText.error().get().byteOffset()).isEqualTo(4);
        assertThat(hexText.error().get().expected()).isEqualTo("64 value bytes");
        assertThat(hexText.error().get().observed()).isEqualTo("12 remaining");
        assertThat(shape(hexText.rootNode())).isEqualTo("?(E1(81 ?))").isEqualTo(shape(binary.rootNode()));
    }

    /** An odd number of characters in a template that is cut: the error is the one of the template. */
    @Test
    void test_parse_templateCutInsideAnOctet_isTheErrorOfTheTemplate() {
        ParseResult<Order> result = parse(ascii("E1208101318"), true, "");

        assertThat(result.error().get().byteOffset()).isEqualTo(4);
        assertThat(result.error().get().observed()).isEqualTo("7 remaining");
        assertThat(shape(result.rootNode())).isEqualTo("?(E1(81 ?))");
    }

    @Test
    void test_parse_lengthsNearTheIntegerLimit_areErrorsAndDoNotOverflow() {
        for (String tag : new String[] {"82", "E1"}) {
            for (String length : new String[] {"847FFFFFFF", "8440000000", "843FFFFFFF", "8480000000", "88FFFFFFFFFFFFFFFF"}) {
                for (boolean hexText : new boolean[] {false, true}) {
                    assertThat(parse(wire(tag + length + "00", hexText), hexText, tag + length).isFailure()).isTrue();
                }
            }
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void test_parse_randomInput_neverThrowsAndCoversEachByteOnce(boolean hexText) {
        String valid = item("81", "3432") + item("E1", item("81", "523137") + item("E3", item("82", "C1C2C3")))
                + item("E2", item("81", "07D0"));
        int failed = 0;
        for (int seed = 0; seed < 5_000; seed++) {
            Random random = new Random(seed);
            byte[] input = wire(valid, hexText);
            input = Arrays.copyOf(input, random.nextInt(input.length + 3));
            for (int i = random.nextInt(3); i > 0 && input.length > 0; i--) {
                input[random.nextInt(input.length)] = (byte) (hexText && random.nextInt(4) > 0
                        ? "0123456789abcdefABCDEF".charAt(random.nextInt(22)) : random.nextInt(256));
            }
            failed += parse(input, hexText, "seed " + seed).isFailure() ? 1 : 0;
        }
        assertThat(failed).isBetween(1_000, 4_990);
    }
}
