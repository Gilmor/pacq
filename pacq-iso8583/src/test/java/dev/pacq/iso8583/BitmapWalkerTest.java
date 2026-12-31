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

import dev.pacq.core.FieldKey;
import dev.pacq.core.PacqBuf;
import dev.pacq.core.PacqSpec;
import dev.pacq.core.ParseResult;
import dev.pacq.core.layer.Layers;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** The walk over headers, bitmap and announced fields, on a small invented format. */
class BitmapWalkerTest {

    private static final class Format {
    }

    private static final Format FORMAT = new Format();
    private static final FieldKey<Format, String> HEAD = FieldKey.of("HEAD");
    private static final FieldKey<Format, byte[]> BITMAP = FieldKey.of("BITMAP");

    private static byte[] ascii(String text) {
        return text.getBytes(StandardCharsets.US_ASCII);
    }

    private static byte[] cat(byte[]... parts) {
        PacqBuf all = PacqBuf.allocate(1024);
        for (byte[] part : parts) {
            all.writeBytes(part);
        }
        return all.getBytes(0, all.writerIndex());
    }

    /** Fields 2 to 70 hold one character each; every other number is not declared. */
    private static PacqSpec<Format> spec(BitmapWalker<Format> walker, BitmapEncoding encoding, boolean secondary) {
        return walker.header(HEAD, 3, "head", "HD")
                .bitmap(encoding, secondary, (builder, length) -> builder.withField(BITMAP, Layers.fixedBytes(length)))
                .fields("a declared field", "bit of field ", (builder, number) -> {
                    if (number <= 70) {
                        builder.withField(FieldKey.of(number), Layers.asciiText(1));
                    }
                    return number <= 70;
                });
    }

    private static ParseResult<Format> parse(String wire) {
        PacqBuf buf = PacqBuf.wrap(ascii(wire));
        return spec(BitmapWalker.of(FORMAT, buf), BitmapEncoding.HEX_TEXT, true).parse(buf);
    }

    private static List<String> ids(ParseResult<?> result) {
        List<String> ids = new ArrayList<>();
        result.rootNode().children().forEach(node -> ids.add(node.id().map(id -> id.asText()).getOrElse("?")));
        return ids;
    }

    private static void assertFailure(ParseResult<?> result, int offset, String... ids) {
        assertThat(result.isFailure()).isTrue();
        assertThat(result.error().get().byteOffset()).isEqualTo(offset);
        assertThat(ids(result)).containsExactly(ids);
        assertThat(result.rootNode().isCoverageComplete()).isTrue();
    }

    @Test
    void test_hexText_readsBothCasesLikeTheSameBinaryBitmap() {
        byte[] bitmap = HexFormat.of().parseHex("F000000000000000" + "0C00000000000000");
        PacqBuf binary = PacqBuf.wrap(cat(ascii("HD1"), bitmap, ascii("abcde")));

        ParseResult<Format> expected = spec(BitmapWalker.of(FORMAT, binary), BitmapEncoding.BINARY, true).parse(binary);

        assertThat(ids(expected)).containsExactly("HEAD", "BITMAP", "2", "3", "4", "69", "70");
        for (String text : List.of("F0000000000000000C00000000000000", "f0000000000000000c00000000000000")) {
            ParseResult<Format> result = parse("HD1" + text + "abcde");

            assertThat(result.isSuccess()).isTrue();
            assertThat(ids(result)).isEqualTo(ids(expected));
            assertThat(result.message().get().get(FieldKey.<Format, String>of(69)).get()).isEqualTo("d");
        }
    }

    @Test
    void test_secondaryNotAllowed_ignoresBitOne() {
        PacqBuf buf = PacqBuf.wrap(ascii("HD1" + "C000000000000000" + "a"));

        ParseResult<Format> result = spec(BitmapWalker.of(FORMAT, buf), BitmapEncoding.HEX_TEXT, false).parse(buf);

        assertThat(ids(result)).containsExactly("HEAD", "BITMAP", "2");
    }

    @Test
    void test_malformedStart_failsAtItsOffsetAndKeepsWhatWasRead() {
        assertFailure(parse(""), 0);
        assertFailure(parse("HD"), 0, "?");
        assertFailure(parse("HX1" + "4000000000000000" + "a"), 0, "?");
        assertFailure(parse("HD1" + "400000000000000"), 3, "HEAD", "?");
        assertFailure(parse("HD1" + "40000G0000000000" + "a"), 3 + 5, "HEAD", "?");
        assertFailure(parse("HD1" + "C000000000000000" + "000000000000000"), 3, "HEAD", "?");
        assertFailure(parse("HD1" + "C000000000000000" + "000000000000000 "), 3 + 31, "HEAD", "?");
    }

    @Test
    void test_undeclaredField_failsWhereItStarts() {
        ParseResult<Format> result = parse("HD1" + "C000000000000000" + "0200000000000000" + "ab");

        assertFailure(result, 3 + 32 + 1, "HEAD", "BITMAP", "2", "?");
        assertThat(result.error().get().observed()).isEqualTo("bit of field 71");
    }

    @Test
    void test_readerIndex_countsInAMessageAndNotInAContent() {
        PacqBuf message = PacqBuf.wrap(ascii("....HX1"));
        message.readerIndex(4);

        assertThat(spec(BitmapWalker.of(FORMAT, message), BitmapEncoding.HEX_TEXT, true).parse(message)
                .error().get().byteOffset()).isEqualTo(4);
        assertThat(message.readerIndex()).isEqualTo(4);
        assertThat(spec(BitmapWalker.ofContent(FORMAT, message), BitmapEncoding.HEX_TEXT, true)
                .parse(PacqBuf.wrap(ascii("HX1"))).error().get().byteOffset()).isZero();
    }

    @Test
    void test_offsetStep_getsTheStartOfEachFieldAndStops() {
        PacqBuf buf = PacqBuf.wrap(ascii("HD1" + "7000000000000000" + "abc"));
        List<Integer> starts = new ArrayList<>();

        ParseResult<Format> result = BitmapWalker.of(FORMAT, buf).header(HEAD, 3, "head")
                .bitmap(BitmapEncoding.HEX_TEXT, true,
                        (builder, length) -> builder.withField(BITMAP, Layers.fixedBytes(length)))
                .fieldsAt("a declared field", "bit of field ", (builder, number, offset) -> {
                    starts.add(offset);
                    builder.withField(FieldKey.of(number), Layers.asciiText(1));
                    return number == 3 ? BitmapWalker.STOP : offset + 1;
                }).parse(buf);

        assertThat(starts).containsExactly(19, 20);
        assertThat(ids(result)).containsExactly("HEAD", "BITMAP", "2", "3", "?");
        assertThat(result.isSuccess()).as("STOP itself is no error").isTrue();
    }

    @Test
    void test_offsetBehind_fixedAndPrefixedFields() {
        PacqBuf buf = PacqBuf.wrap(ascii(".03abcd"));

        assertThat(BitmapWalker.offsetBehind(buf, 1, 0, 6)).isEqualTo(7);
        assertThat(BitmapWalker.offsetBehind(buf, 1, 0, 7)).isEqualTo(BitmapWalker.STOP);
        assertThat(BitmapWalker.offsetBehind(buf, 1, 2, 3)).isEqualTo(6);
        assertThat(BitmapWalker.offsetBehind(buf, 1, 2, 2)).as("longer than allowed").isEqualTo(BitmapWalker.STOP);
        assertThat(BitmapWalker.offsetBehind(buf, 2, 2, 99)).as("not a digit").isEqualTo(BitmapWalker.STOP);
        assertThat(BitmapWalker.offsetBehind(buf, 6, 2, 99)).as("prefix cut").isEqualTo(BitmapWalker.STOP);
        assertThat(BitmapWalker.offsetBehind(PacqBuf.wrap(ascii("999999999")), 0, 9, 999_999_999)).as("value cut")
                .isEqualTo(BitmapWalker.STOP);
        assertThat(BitmapWalker.offsetBehind(PacqBuf.wrap(ascii("00")), 0, 2, 99)).as("empty value").isEqualTo(2);
    }
}
