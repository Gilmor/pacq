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

import dev.pacq.core.FieldKey;
import dev.pacq.core.Message;
import dev.pacq.core.PacqBuf;
import dev.pacq.core.ParseResult;
import dev.pacq.core.field.FieldNode;
import dev.pacq.core.field.Prefix;
import dev.pacq.core.outcome.PacqError;
import dev.pacq.core.outcome.ParseError;
import dev.pacq.core.outcome.SerializationError;
import dev.pacq.core.sensitivity.FieldSensitivity;
import dev.pacq.core.trace.AsciiArtExporter;
import dev.pacq.core.trace.Trace;
import dev.pacq.core.trace.TraceNode;

import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;

/** The invented format of an order with a receipt and a parcel, and checks shared by the tests. */
final class Samples {

    enum Order { MARKER }

    enum Receipt { MARKER }

    enum Parcel { MARKER }

    static final FieldKey<Order, String> ORDER_NUMBER = FieldKey.of("81");
    static final FieldKey<Order, byte[]> ORDER_STATE = FieldKey.of("DF01");
    static final FieldKey<Order, Message<Receipt>> RECEIPT = FieldKey.of("E1");
    static final FieldKey<Order, Message<Parcel>> PARCEL = FieldKey.of("E2");

    /** The same tag as {@link #ORDER_NUMBER} and {@link #WEIGHT}. */
    static final FieldKey<Receipt, String> RECEIPT_NUMBER = FieldKey.of("81");
    static final FieldKey<Receipt, byte[]> SEAL = FieldKey.of("82");

    static final FieldKey<Parcel, byte[]> WEIGHT = FieldKey.of("81");

    static final BerTlvTable<Receipt> RECEIPT_TABLE = BerTlvTable.<Receipt>builder(Receipt.MARKER)
            .text(RECEIPT_NUMBER, "Receipt number").censor(FieldSensitivity.none())
            .bytes(SEAL, "Seal")
            .build();

    static final BerTlvTable<Parcel> PARCEL_TABLE = BerTlvTable.<Parcel>builder(Parcel.MARKER)
            .bytes(WEIGHT, "Weight").censor(FieldSensitivity.hidden())
            .build();

    static final BerTlvTable<Order> ORDER_TABLE = BerTlvTable.<Order>builder(Order.MARKER)
            .text(ORDER_NUMBER, "Order number")
            .bytes(ORDER_STATE, "State").censor(FieldSensitivity.none())
            .template(RECEIPT, "Receipt", RECEIPT_TABLE).censor(FieldSensitivity.none())
            .template(PARCEL, "Parcel", PARCEL_TABLE).censor(FieldSensitivity.none())
            .build();

    private static final HexFormat HEX = HexFormat.of().withUpperCase();

    private Samples() {
    }

    static byte[] hex(String digits) {
        return HEX.parseHex(digits);
    }

    static String hex(byte[] octets) {
        return HEX.formatHex(octets);
    }

    static byte[] ascii(String text) {
        return text.getBytes(StandardCharsets.US_ASCII);
    }

    /** Returns the wire bytes of octets given in hex: themselves, or their characters. */
    static byte[] wire(String digits, boolean hexText) {
        return hexText ? ascii(digits) : hex(digits);
    }

    static <S> BerTlvTable<S> in(BerTlvTable<S> table, boolean hexText) {
        return hexText ? table.asHexText() : table;
    }

    /** Returns one item in hex with the shortest form of its length. */
    static String item(String tag, String valueDigits) {
        int length = valueDigits.length() / 2;
        String prefix = length < 128 ? "" : length < 256 ? "81" : "82";
        return tag + prefix + String.format(Locale.ROOT, length < 256 ? "%02X" : "%04X", length) + valueDigits;
    }

    static <S> ParseResult<S> parsed(BerTlvTable<S> table, byte[] wire) {
        ParseResult<S> result = table.parse(PacqBuf.wrap(wire));
        assertThat(result.isSuccess()).as("%s", result.error()).isTrue();
        assertCoversEachByteOnce(result, wire.length, "");
        return result;
    }

    static String errorOf(cz.gil.outcome.Outcome<byte[]> outcome) {
        assertThat(outcome.isFailure()).isTrue();
        assertThat(outcome.causeOption().get()).isInstanceOf(SerializationError.class);
        return outcome.causeOption().get().message();
    }

    /** Asserts that leaves and prefixes cover each of the {@code size} bytes exactly once. */
    static void assertCoversEachByteOnce(ParseResult<?> result, int size, String description) {
        int[] covered = new int[size];
        cover(result.rootNode(), covered);
        for (int i = 0; i < size; i++) {
            assertThat(covered[i]).as("%s: times byte %d is covered", description, i).isEqualTo(1);
        }
        assertThat(result.rootNode().isCoverageComplete()).as(description).isTrue();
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

    /** Returns the drawn trace, one line per node. */
    static String drawn(ParseResult<?> result, byte[] wire) {
        return new AsciiArtExporter().render(Trace.of(result, PacqBuf.wrap(wire)));
    }

    /** Returns the ids of a tree with its nesting, {@code ?} for a node without one. */
    static String shape(FieldNode node) {
        String name = node.id().map(id -> id.asText()).getOrElse("?");
        return node.hasChildren() ? name + node.children().map(Samples::shape).mkString("(", " ", ")") : name;
    }

    /**
     * Returns all a caller can print of {@code result} in upper case: display values of the tree and the trace,
     * both as they are and in {@code toString()}, the drawing, the message and the error with all causes.
     */
    static String everythingPrinted(ParseResult<?> result, byte[] wire) {
        PacqBuf source = PacqBuf.wrap(wire);
        StringBuilder text = new StringBuilder(result.toString()).append('\n');
        addTree(result.rootNode(), source, text);
        Trace trace = Trace.of(result, source);
        addTrace(trace.root(), text);
        text.append(trace).append('\n').append(new AsciiArtExporter().render(trace)).append('\n');
        result.message().forEach(message -> text.append(message).append('\n'));
        result.error().forEach(error -> addError(error, text));
        return text.toString().toUpperCase(Locale.ROOT);
    }

    private static void addTree(FieldNode node, PacqBuf source, StringBuilder text) {
        PacqBuf shown = node.displayBytes(source);
        text.append(node.displayValue(source)).append('\n')
                .append(new String(shown.getBytes(0, shown.readableBytes()), StandardCharsets.ISO_8859_1)).append('\n')
                .append(node).append('\n');
        node.children().forEach(child -> addTree(child, source, text));
    }

    private static void addTrace(TraceNode node, StringBuilder text) {
        text.append(node.displayValue()).append('\n');
        node.children().forEach(child -> addTrace(child, text));
    }

    private static void addError(PacqError error, StringBuilder text) {
        text.append(error).append('\n').append(error.message()).append('\n');
        if (error instanceof ParseError parseError) {
            parseError.causes().forEach(cause -> addError(cause, text));
        }
    }
}
