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
package dev.pacq.gicc;

import cz.gil.outcome.Outcome;
import dev.pacq.core.FieldId;
import dev.pacq.core.Message;
import dev.pacq.core.PacqBuf;
import dev.pacq.core.ParseResult;
import dev.pacq.core.field.FieldNode;
import dev.pacq.core.field.Prefix;
import dev.pacq.core.outcome.PacqError;
import dev.pacq.core.outcome.ParseError;
import dev.pacq.core.outcome.SerializationError;
import dev.pacq.core.trace.AsciiArtExporter;
import dev.pacq.core.trace.Trace;
import dev.pacq.core.trace.TraceNode;

import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.Locale;
import java.util.TreeSet;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Messages written by hand from the rules of GICC 4.3e, and helpers of the tests. The specification has no message in
 * hex, so the comments say which rule gives which bytes.
 *
 * <p>Rules for all of them: the message type is 4 digits in packed BCD; the bitmap is binary, its first bit says that a
 * second one follows; a length is EBCDIC digits ({@code F0} to {@code F9}) and counts bytes; an odd number of digits
 * has a zero in front in a fixed field and an {@code F} behind in a variable one; a text is EBCDIC.
 */
final class Samples {

    /** Invented, 19 digits, does not pass the Luhn check. */
    static final String PAN = "9081726354453627189";

    /** 37 characters: the PAN, the separator, expiry date, service code and the rest. */
    static final String TRACK2 = PAN + "D30122010000000000";

    static final String CVV2 = "739";
    static final String PIN_BLOCK = "a1b2c3d4e5f60718";

    /** Of BMP 2 to 60: 2, 3, 4, 11, 22, 25, 35, 41, 49, 52, 55, 57, 60. */
    static final String AUTHORIZATION = "0200" + "7020048020809290"
            + "F1F0" + PAN + "F"                      // 2: 19 digits and F are 10 bytes
            + "000000"                                // 3
            + "000000012300"                          // 4
            + "000042"                                // 11
            + "0051"                                  // 22: 3 digits, a zero in front
            + "00"                                    // 25
            + "F1F9" + TRACK2 + "F"                   // 35: 37 digits and F are 19 bytes
            + "E3C5D9D4F0F0F0F1"                      // 41: TERM0001
            + "0978"                                  // 49: 3 digits, a zero in front
            + PIN_BLOCK                               // 52
            + "F0F3F1"                                // 55: 31 bytes
            + "F0F1F0" + "F0F1" + "1122334455667788"  //     01: number and 8 bytes are 10
            + "F0F0F4" + "F0F5" + "0042"              //     05: number and 2 bytes are 4
            + "F0F0F8" + "F0F9" + "000000012300"      //     09: number and 6 bytes are 8
            + "F0F0F9" + "F0F0F0F0F0F0F0F1" + "F0"    // 57: 8 characters and the generation, 9 bytes
            + "F0F3F3"                                // 60: 33 bytes
            + "F0F0F6" + "F3F0" + "F7F3F940"          //     30: 3 digits and a space
            + "F0F0F4" + "F4F0" + "F0F5"              //     40
            + "F0F1F4" + "F5F2"                       //     52: number and 12 bytes are 14
            + "F0F0F3" + "F0F1" + "F1"                //         01
            + "F0F0F3" + "F0F2" + "F0";               //         02

    /** BMP 3, 4, 11, 38, 39, 41, 44. */
    static final String RESPONSE = "0210" + "3020000006900000"
            + "000000"                                // 3
            + "000000012300"                          // 4
            + "000042"                                // 11
            + "C1F1F2F3F4F5"                          // 38: A12345
            + "F0F0"                                  // 39
            + "E3C5D9D4F0F0F0F1"                      // 41: TERM0001
            + "F0F9" + "47454E45484D494754";          // 44: GENEHMIGT, the length in EBCDIC, the text in ASCII

    /** BMP 3, 11, 41, 66, 74 to 77, 86 to 89, 97, 128, so with the second bitmap. */
    static final String SETTLEMENT = "0500" + "A020000000800000" + "4078078080000001"
            + "920000"                                // 3
            + "000043"                                // 11
            + "E3C5D9D4F0F0F0F1"                      // 41: TERM0001
            + "01"                                    // 66: 1 digit, a zero in front
            + "0000000002"                            // 74
            + "0000000000"                            // 75
            + "0000000015"                            // 76
            + "0000000001"                            // 77
            + "0000000000004500"                      // 86
            + "0000000000000000"                      // 87
            + "0000000000123400"                      // 88
            + "0000000000000700"                      // 89
            + "C4" + "0000000000118200"               // 97: D and 16 digits
            + "0102030405060708";                     // 128

    private static final HexFormat HEX = HexFormat.of();

    private Samples() {
    }

    static byte[] hex(String digits) {
        return HEX.parseHex(digits);
    }

    static String hex(byte[] octets) {
        return HEX.formatHex(octets);
    }

    /** Returns decimal digits as EBCDIC bytes in hex. */
    static String ebcdic(String digits) {
        return digits.chars().mapToObj(digit -> "F" + (char) digit).collect(Collectors.joining());
    }

    /** Returns one subfield in hex: the length counts the two digits of the number too. */
    static String subfield(int number, String dataHex) {
        return ebcdic(String.format(Locale.ROOT, "%03d%02d", 2 + dataHex.length() / 2, number)) + dataHex;
    }

    /** Returns a message 0800 with these fields in hex: type, bitmap and the contents, which are in hex too. */
    static String message(String contents, int... numbers) {
        TreeSet<Integer> set = new TreeSet<>();
        for (int number : numbers) {
            set.add(number);
        }
        byte[] bitmap = new byte[set.last() > 64 ? 16 : 8];
        if (bitmap.length > 8) {
            set.add(1);
        }
        set.forEach(number -> bitmap[(number - 1) / 8] |= (byte) (0x80 >> (number - 1) % 8));
        return "0800" + hex(bitmap) + contents;
    }

    /** Parses {@code wireHex}, which has to succeed and to cover each byte once, and returns the message. */
    static Message<GiccSpec> parsed(GiccSpec spec, String wireHex) {
        ParseResult<GiccSpec> result = spec.parse(PacqBuf.wrap(hex(wireHex)));
        assertThat(result.isSuccess()).as("%s", result.error()).isTrue();
        assertCoversEachByteOnce(result, wireHex.length() / 2, wireHex);
        return result.message().get();
    }

    static ParseError errorOf(ParseResult<?> result) {
        assertThat(result.isFailure()).isTrue();
        return result.error().get();
    }

    static String errorOf(Outcome<byte[]> outcome) {
        assertThat(outcome.isFailure()).isTrue();
        assertThat(outcome.causeOption().get()).isInstanceOf(SerializationError.class);
        return outcome.causeOption().get().message();
    }

    static String written(Outcome<byte[]> outcome) {
        return outcome.fold(cause -> "error: " + cause.message(), Samples::hex);
    }

    /** Returns a value to compare: bytes in hex, a nested message as {@code {id=value, ...}}, a text as it is. */
    static String text(Object value) {
        if (value instanceof byte[] bytes) {
            return hex(bytes);
        }
        if (value instanceof Message<?> message) {
            return message.fieldIds().map(id -> name(id) + "=" + text(message.navigate(id).get()))
                    .mkString("{", ", ", "}");
        }
        return value.toString();
    }

    private static String name(FieldId id) {
        return id.occurrence() == 1 ? id.asText() : id.asText() + "/" + id.occurrence();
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

    /** Returns what the trace shows for the node at {@code path}, which has to be there. */
    static String displayed(ParseResult<?> result, byte[] wire, int... path) {
        TraceNode node = Trace.of(result, PacqBuf.wrap(wire)).root();
        for (int number : path) {
            node = node.children().find(child -> child.fieldId().contains(String.valueOf(number)))
                    .getOrElseThrow(() -> new AssertionError("no node " + number));
        }
        return node.displayValue();
    }

    /**
     * Returns all a caller can print of {@code result} in upper case: display values of the tree and the trace, both
     * as they are and in {@code toString()}, the drawing, the message and the error with all causes.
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
