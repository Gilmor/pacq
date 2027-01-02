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
import dev.pacq.core.FieldKey;
import dev.pacq.core.PacqBuf;
import dev.pacq.core.outcome.SerializationError;
import org.junit.jupiter.api.Test;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** {@link TextField#stripAccents()}: what is replaced, for which code page, and the length afterwards. */
class StripAccentsTest {

    private static final class Toy {
    }

    private static final FieldKey<Toy, String> NAME = FieldKey.of(43);
    private static final Charset WINDOWS_1250 = Charset.forName("windows-1250");
    private static final List<Charset> CODE_PAGES = List.of(StandardCharsets.US_ASCII, StandardCharsets.ISO_8859_1,
            Charset.forName("ISO-8859-2"), Charset.forName("ISO-8859-15"), WINDOWS_1250,
            Charset.forName("windows-1252"), Charset.forName("IBM037"), Charset.forName("IBM273"),
            Charset.forName("IBM500"), Charset.forName("IBM1047"));

    private static FieldTable<Toy> table(TextField form) {
        return FieldTable.<Toy>builder(new Toy()).field(NAME, "Name", form).build();
    }

    private static Outcome<byte[]> write(FieldTable<Toy> table, String name) {
        return table.serialize(table.message("0200").withField(NAME, name).build());
    }

    /** The text the receiver reads in {@code codePage}, behind the message type, the bitmap and the length. */
    private static String received(FieldTable<Toy> table, String name, Charset codePage) {
        Outcome<byte[]> wire = write(table, name);
        assertThat(wire.isSuccess()).as("%s", wire.causeOption()).isTrue();
        byte[] bytes = wire.get();
        assertThat(new String(bytes, 12, 2, StandardCharsets.US_ASCII)).isEqualTo("%02d".formatted(bytes.length - 14));
        return new String(bytes, 14, bytes.length - 14, codePage);
    }

    private static String ascii(String name) {
        return received(table(TextField.variable(2, 99).stripAccents()), name, StandardCharsets.US_ASCII);
    }

    private static String refused(FieldTable<Toy> table, String name) {
        Outcome<byte[]> outcome = write(table, name);
        assertThat(outcome.isFailure()).isTrue();
        assertThat(outcome.causeOption().get()).isInstanceOf(SerializationError.class);
        return outcome.causeOption().get().message();
    }

    // --- what is replaced --------------------------------------------------------------------

    @Test
    void test_stripAccents_lettersWithAccents_becomePlainLetters() {
        assertThat(ascii("Příliš žluťoučký kůň")).isEqualTo("Prilis zlutoucky kun");
        assertThat(ascii("ÁČĎÉĚÍŇÓŘŠŤÚŮÝŽ")).isEqualTo("ACDEEINORSTUUYZ");
        assertThat(ascii("Öäü Ñ ç Ő ą ệ")).isEqualTo("Oau N c O a e");
    }

    @Test
    void test_stripAccents_lettersWithoutADecomposition_comeFromTheTable() {
        assertThat(ascii("ßẞŁłÆæØøŒœ")).isEqualTo("ssSSLlAEaeOoOEoe");
        assertThat(ascii("ĐđÐðÞþıĦħŦŧ")).isEqualTo("DdDdTHthiHhTt");
        assertThat(ascii("Ǿǽ")).as("an accent on such a letter").isEqualTo("Oae");
    }

    @Test
    void test_stripAccents_characterWithoutAConversion_isOneQuestionMark() {
        assertThat(ascii("a\u20ACb")).isEqualTo("a?b");
        assertThat(ascii("\u0416\u03A9\u4E2D")).isEqualTo("???");
        assertThat(ascii("x\uD83D\uDE00y")).as("a surrogate pair").isEqualTo("x?y");
        assertThat(ascii("x\uD83Dy")).as("half of a pair").isEqualTo("x?y");
        assertThat(ascii("\uD55C")).as("a letter of three parts").isEqualTo("?");
        assertThat(ascii("\uFFFD")).isEqualTo("?");
        assertThat(ascii("a\u2260b")).as("not equal does not become equal").isEqualTo("a?b");
        assertThat(ascii("\u226E\u226F")).as("not less, not greater").isEqualTo("??");
    }

    @Test
    void test_stripAccents_separateCombiningMark_givesTheSameAsTheComposedLetter() {
        for (String name : List.of("Příliš", "Ñandú", "Ǿ", "ệ", "한")) {
            String decomposed = Normalizer.normalize(name, Normalizer.Form.NFD);
            assertThat(decomposed).isNotEqualTo(name);
            for (Charset codePage : CODE_PAGES) {
                FieldTable<Toy> table = table(TextField.variable(2, 99).stripAccents().charset(codePage));
                assertThat(received(table, decomposed, codePage)).as("%s in %s", name, codePage)
                        .isEqualTo(received(table, name, codePage));
            }
        }
        assertThat(ascii("x\u030C")).as("no composed letter exists").isEqualTo("x");
        assertThat(ascii("\u0301")).as("a mark alone").isEmpty();
    }

    @Test
    void test_stripAccents_emptyText_isWritten() {
        assertThat(ascii("")).isEmpty();
    }

    // --- code page ---------------------------------------------------------------------------

    @Test
    void test_stripAccents_everyCharacterOfTheCodePage_isKept() {
        for (Charset codePage : CODE_PAGES) {
            FieldTable<Toy> table = table(TextField.fixed(1).charset(codePage).stripAccents());
            int kept = 0;
            for (int value = 0; value < 256; value++) {
                String character = new String(new byte[] {(byte) value}, codePage);
                if (!character.equals("\uFFFD")) {
                    // Java reads 0x15 and 0x25 as a line feed in these three code pages.
                    boolean secondLineFeed =
                            value == 0x25 && List.of("IBM037", "IBM273", "IBM500").contains(codePage.name());
                    assertThat(write(table, character).get()[12]).as("0x%x in %s", value, codePage)
                            .isEqualTo((byte) (secondLineFeed ? 0x15 : value));
                    kept++;
                }
            }
            assertThat(kept).as("%s", codePage).isGreaterThanOrEqualTo(128);
        }
    }

    @Test
    void test_stripAccents_decomposedLetterTheCodePageHas_isWrittenComposed() {
        FieldTable<Toy> table = table(TextField.variable(2, 99).charset(WINDOWS_1250).stripAccents());

        assertThat(received(table, "c\u030Cg\u030C", WINDOWS_1250)).isEqualTo("\u010Dg");
    }

    @Test
    void test_stripAccents_ownCodePage_winsOverTheTableAndTheTableOverAscii() {
        FieldTable<Toy> plain = table(TextField.variable(2, 99).stripAccents());
        FieldTable<Toy> own = table(TextField.variable(2, 99).stripAccents().charset(StandardCharsets.ISO_8859_1));

        assertThat(received(plain, "é\u010D", StandardCharsets.US_ASCII)).isEqualTo("ec");
        assertThat(received(plain.withCharset(WINDOWS_1250), "é\u010D", WINDOWS_1250)).isEqualTo("é\u010D");
        assertThat(received(own.withCharset(WINDOWS_1250), "é\u010D", StandardCharsets.ISO_8859_1)).isEqualTo("éc");
    }

    // --- length ------------------------------------------------------------------------------

    @Test
    void test_stripAccents_length_isCheckedAfterTheConversionAndNothingIsCut() {
        FieldTable<Toy> table = table(TextField.variable(2, 5).stripAccents());

        assertThat(received(table, "Weiß", StandardCharsets.US_ASCII)).isEqualTo("Weiss");
        assertThat(refused(table, "Weißt")).contains("field 43 (Name)").contains("6")
                .doesNotContain("Wei").doesNotContain("ß");
        assertThat(received(table, "e\u0301e\u0301e\u0301e\u0301e\u0301", StandardCharsets.US_ASCII))
                .as("ten characters, five letters").isEqualTo("eeeee");
    }

    @Test
    void test_stripAccents_fixedLength_countsTheWrittenCharacters() {
        FieldTable<Toy> table = table(TextField.fixed(3).stripAccents());

        assertThat(new String(write(table, "aß").get(), 12, 3, StandardCharsets.US_ASCII)).isEqualTo("ass");
        assertThat(new String(write(table, "a\uD83D\uDE00\u010D").get(), 12, 3, StandardCharsets.US_ASCII)).isEqualTo("a?c");
        assertThat(refused(table, "aßb")).contains("got 4").doesNotContain("ß").doesNotContain("ass");
        assertThat(refused(table, "\u010D")).contains("got 1").doesNotContain("\u010D");
    }

    // --- the form ----------------------------------------------------------------------------

    @Test
    void test_withoutStripAccents_accentedLetter_isStillRefused() {
        assertThat(refused(table(TextField.variable(2, 99)), "ab\u010D")).contains("index 2").doesNotContain("\u010D");
    }

    @Test
    void test_stripAccents_reading_doesNotChange() {
        byte[] wire = write(table(TextField.variable(2, 99).charset(WINDOWS_1250)), "\u010D\u00E1p").get();

        for (Charset codePage : CODE_PAGES) {
            TextField form = TextField.variable(2, 99).charset(codePage);
            assertThat(table(form.stripAccents()).parse(PacqBuf.wrap(wire)).message().get().get(NAME))
                    .isEqualTo(table(form).parse(PacqBuf.wrap(wire)).message().get().get(NAME));
        }
        assertThat(table(TextField.variable(2, 99).stripAccents()).parse(PacqBuf.wrap(wire)).message().get().get(NAME)
                .get()).isEqualTo("\u00E8\u00E1p");
    }

    @Test
    void test_stripAccents_withDigitsInEitherOrder_throwsIllegalStateException() {
        assertThatThrownBy(() -> TextField.fixed(3).digits().stripAccents()).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("digits()");
        assertThatThrownBy(() -> TextField.variable(2, 3).stripAccents().digits())
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("stripAccents()");
        assertThatThrownBy(() -> TextField.fixed(3).stripAccents().charset(WINDOWS_1250).digits())
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> TextField.fixed(3).digits().charset(WINDOWS_1250).stripAccents())
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void test_stripAccents_doesNotChangeTheFormItIsCalledOn() {
        TextField form = TextField.variable(2, 99);
        form.stripAccents();

        assertThat(refused(table(form), "\u010D")).contains("index 0");
    }
}
