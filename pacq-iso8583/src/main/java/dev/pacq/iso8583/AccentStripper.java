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

import java.nio.charset.Charset;
import java.nio.charset.CharsetEncoder;
import java.text.Normalizer;
import java.util.Map;

/**
 * Replaces the characters a code page does not have, see {@link TextField#stripAccents()}.
 *
 * <h2>Thread Safety</h2>
 * <p>Stateless static utility — safe for concurrent use.</p>
 */
final class AccentStripper {

    private static final String REPLACEMENT = "?";

    /** Letters that Unicode does not decompose into a plain letter and an accent. */
    private static final Map<Integer, String> LETTERS = Map.ofEntries(
            Map.entry((int) 'ß', "ss"), Map.entry((int) 'ẞ', "SS"),
            Map.entry((int) 'Ł', "L"), Map.entry((int) 'ł', "l"),
            Map.entry((int) 'Æ', "AE"), Map.entry((int) 'æ', "ae"),
            Map.entry((int) 'Ø', "O"), Map.entry((int) 'ø', "o"),
            Map.entry((int) 'Œ', "OE"), Map.entry((int) 'œ', "oe"),
            Map.entry((int) 'Đ', "D"), Map.entry((int) 'đ', "d"),
            Map.entry((int) 'Ð', "D"), Map.entry((int) 'ð', "d"),
            Map.entry((int) 'Þ', "TH"), Map.entry((int) 'þ', "th"),
            Map.entry((int) 'ı', "i"),
            Map.entry((int) 'Ħ', "H"), Map.entry((int) 'ħ', "h"),
            Map.entry((int) 'Ŧ', "T"), Map.entry((int) 'ŧ', "t"));

    private AccentStripper() {
        // static utility class — no instances
    }

    /**
     * Returns {@code text} with every character that {@code codePage} does not have replaced.
     *
     * @param text     the text.
     * @param codePage the code page the text is written in.
     * @return a text that {@code codePage} can write.
     */
    static String strip(String text, Charset codePage) {
        CharsetEncoder encoder = codePage.newEncoder();
        StringBuilder result = new StringBuilder(text.length());
        // Composed first: a letter and a separate accent are then the one letter the code page may have.
        Normalizer.normalize(text, Normalizer.Form.NFC).codePoints()
                .forEach(codePoint -> result.append(replace(codePoint, encoder)));
        return result.toString();
    }

    private static String replace(int codePoint, CharsetEncoder encoder) {
        String character = Character.toString(codePoint);
        if (encoder.canEncode(character)) {
            return character;
        }
        String decomposed = Normalizer.normalize(character, Normalizer.Form.NFD);
        int base = decomposed.codePointAt(0);
        // A sign without its stroke is another sign: "not equal" would become "equal".
        if (!Character.isLetter(base) && !isCombiningMark(base)) {
            return REPLACEMENT;
        }
        StringBuilder plain = new StringBuilder();
        decomposed.codePoints()
                .filter(part -> !isCombiningMark(part))
                .forEach(part -> plain.append(encoder.canEncode(Character.toString(part))
                        ? Character.toString(part)
                        : LETTERS.getOrDefault(part, REPLACEMENT)));
        // One replacement for the whole character, whatever it decomposes into.
        return plain.indexOf(REPLACEMENT) < 0 ? plain.toString() : REPLACEMENT;
    }

    private static boolean isCombiningMark(int codePoint) {
        int type = Character.getType(codePoint);
        return type == Character.NON_SPACING_MARK || type == Character.COMBINING_SPACING_MARK
                || type == Character.ENCLOSING_MARK;
    }
}
