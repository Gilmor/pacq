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
package dev.pacq.testfixtures.release;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Heuristic fixture scrub: looks for PAN-shaped data in file contents. Pure
 * functions over bytes; no file access. Rules: A = PAN-shaped maximal digit run (13-19), B = length-prefixed
 * PAN (Luhn-valid), C = track-2-shaped sequence, D = private denylist term. Rules A-C run on an
 * ISO-8859-1 text view and, for non-text files, on a packed-BCD view. Allowlisted synthetic values are
 * masked before rules A-C run.
 *
 * <p>Rule A in the packed-BCD view reports a 13-19 digit all-decimal byte run that is
 * not all zero and not pure ASCII digits; there is no Luhn condition. Rules B and C in the BCD view
 * additionally skip sequences whose even nibbles are all {@code 3} (ASCII digits, which the text view
 * already covers); Rule C reports the last 19 digits before the {@code D} nibble, so the EMV tag-57 layout
 * (20 digits before {@code D}) is caught. Rule D runs on the unmasked text and nibble views, and
 * non-ASCII terms are also searched in the UTF-8 decoding (reported as {@code D:denylist(utf8)}, char
 * offset in the decoded string).
 */
final class FixtureScrubber {

    static final String RULE_A = "A:pan-shaped-run";
    static final String RULE_B = "B:length-prefixed-pan";
    static final String RULE_C = "C:track2-shaped";
    static final String RULE_D = "D:denylist";

    private static final int MIN_PAN = 13;
    private static final int MAX_PAN = 19;
    private static final int MASKED = 16;
    private static final int NIBBLE_D = 13;
    private static final Pattern TRACK2 = Pattern.compile("(?<![0-9])[0-9]{13,19}[=D][0-9]{4}");
    private static final Set<String> TEXT_SUFFIXES = Set.of(".md", ".properties", ".txt", ".json");

    /** One suspicious spot: file, byte offset, rule id and the matched text. */
    record Finding(String file, int offset, String rule, String match) {
        @Override
        public String toString() {
            return file + " @" + offset + " [" + rule + "] " + match;
        }
    }

    /** One allowlist line: a synthetic digit string and its mandatory reason (possibly blank = invalid). */
    record AllowlistEntry(String value, String reason) {
    }

    private final List<String> allowValues;
    private final List<String> denyTerms;
    private final Set<String> used = new LinkedHashSet<>();

    FixtureScrubber(Collection<String> allowlistValues, Collection<String> denylistTerms) {
        List<String> sorted = new ArrayList<>(allowlistValues);
        sorted.sort(Comparator.comparingInt(String::length).reversed().thenComparing(Comparator.naturalOrder()));
        this.allowValues = sorted;
        this.denyTerms = List.copyOf(denylistTerms);
    }

    /** Allowlist values that masked nothing in every scan so far (stale entries). */
    Set<String> unusedAllowlistValues() {
        Set<String> unused = new LinkedHashSet<>(allowValues);
        unused.removeAll(used);
        return unused;
    }

    static List<AllowlistEntry> parseAllowlist(List<String> lines) {
        List<AllowlistEntry> entries = new ArrayList<>();
        for (String raw : lines) {
            String line = raw.strip();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            int hash = line.indexOf('#');
            String value = (hash < 0 ? line : line.substring(0, hash)).strip();
            String reason = hash < 0 ? "" : line.substring(hash + 1).strip();
            if (!value.matches("[0-9]+")) {
                throw new IllegalArgumentException("allowlist value must be digits only: '" + line + "'");
            }
            entries.add(new AllowlistEntry(value, reason));
        }
        return entries;
    }

    static List<String> parseDenylist(List<String> lines) {
        List<String> terms = new ArrayList<>();
        for (String raw : lines) {
            String line = raw.strip();
            if (!line.isEmpty() && !line.startsWith("#")) {
                terms.add(line);
            }
        }
        return terms;
    }

    static boolean luhnValid(String digits) {
        if (digits.isEmpty()) {
            return false;
        }
        int sum = 0;
        boolean doubleIt = false;
        for (int i = digits.length() - 1; i >= 0; i--) {
            int d = digits.charAt(i) - '0';
            if (d < 0 || d > 9) {
                return false;
            }
            if (doubleIt) {
                d *= 2;
                if (d > 9) {
                    d -= 9;
                }
            }
            sum += d;
            doubleIt = !doubleIt;
        }
        return sum % 10 == 0;
    }

    static boolean isTextFile(String file) {
        String lower = file.toLowerCase(Locale.ROOT);
        return TEXT_SUFFIXES.stream().anyMatch(lower::endsWith);
    }

    /** Runs rules A-C (and D when terms are configured) over one file and returns all findings. */
    List<Finding> scan(String file, byte[] data) {
        List<Finding> findings = new ArrayList<>();
        String rawText = new String(data, StandardCharsets.ISO_8859_1);
        scanText(file, maskText(rawText), findings);
        int[] rawNibbles = null;
        if (!isTextFile(file)) {
            rawNibbles = toNibbles(data);
            scanNibbles(file, data, maskNibbles(rawNibbles), findings);
        }
        // Rule D works on the unmasked views so the allowlist can never hide a denylisted prefix.
        scanDenylist(file, data, rawText, rawNibbles, findings);
        return findings;
    }

    private static int[] toNibbles(byte[] data) {
        int[] nibbles = new int[data.length * 2];
        for (int i = 0; i < data.length; i++) {
            nibbles[2 * i] = (data[i] >> 4) & 0xF;
            nibbles[2 * i + 1] = data[i] & 0xF;
        }
        return nibbles;
    }

    private String maskText(String text) {
        StringBuilder masked = new StringBuilder(text);
        for (String value : allowValues) {
            int from = masked.indexOf(value);
            while (from >= 0) {
                used.add(value);
                masked.replace(from, from + value.length(), "#".repeat(value.length()));
                from = masked.indexOf(value, from + value.length());
            }
        }
        return masked.toString();
    }

    private int[] maskNibbles(int[] raw) {
        int[] nibbles = raw.clone();
        for (String value : allowValues) {
            int len = value.length();
            for (int pos = 0; pos + len <= nibbles.length; pos++) {
                if (nibbleMatch(nibbles, pos, value)) {
                    used.add(value);
                    for (int k = 0; k < len; k++) {
                        nibbles[pos + k] = MASKED;
                    }
                    pos += len - 1;
                }
            }
        }
        return nibbles;
    }

    private static boolean nibbleMatch(int[] nibbles, int pos, String digits) {
        for (int k = 0; k < digits.length(); k++) {
            if (nibbles[pos + k] != digits.charAt(k) - '0') {
                return false;
            }
        }
        return true;
    }

    private static boolean isDigit(char c) {
        return c >= '0' && c <= '9';
    }

    private static boolean allZero(CharSequence digits) {
        for (int i = 0; i < digits.length(); i++) {
            if (digits.charAt(i) != '0') {
                return false;
            }
        }
        return true;
    }

    private static void scanText(String file, String text, List<Finding> findings) {
        int n = text.length();
        int i = 0;
        while (i < n) {
            if (isDigit(text.charAt(i))) {
                int j = i;
                while (j < n && isDigit(text.charAt(j))) {
                    j++;
                }
                int len = j - i;
                String run = text.substring(i, j);
                if (len >= MIN_PAN && len <= MAX_PAN && !allZero(run)) {
                    findings.add(new Finding(file, i, RULE_A, run));
                }
                i = j;
            } else {
                i++;
            }
        }
        for (int p = 0; p + 2 <= n; p++) {
            if (!isDigit(text.charAt(p)) || !isDigit(text.charAt(p + 1))) {
                continue;
            }
            int nn = (text.charAt(p) - '0') * 10 + (text.charAt(p + 1) - '0');
            if (nn < MIN_PAN || nn > MAX_PAN || p + 2 + nn > n) {
                continue;
            }
            String pan = text.substring(p + 2, p + 2 + nn);
            if (pan.chars().allMatch(c -> c >= '0' && c <= '9') && pan.charAt(0) >= '2' && pan.charAt(0) <= '6'
                    && luhnValid(pan)) {
                findings.add(new Finding(file, p, RULE_B, text.substring(p, p + 2 + nn)));
            }
        }
        Matcher track = TRACK2.matcher(text);
        while (track.find()) {
            findings.add(new Finding(file, track.start(), RULE_C, track.group()));
        }
    }

    private static boolean bcdByte(int[] nibbles, int index) {
        return nibbles[2 * index] <= 9 && nibbles[2 * index + 1] <= 9;
    }

    private static String digitString(int[] nibbles, int from, int toExclusive) {
        StringBuilder sb = new StringBuilder(toExclusive - from);
        for (int k = from; k < toExclusive; k++) {
            sb.append((char) ('0' + nibbles[k]));
        }
        return sb.toString();
    }

    private static boolean looksLikeAsciiDigits(int[] nibbles, int from, int toExclusive) {
        int firstEven = from % 2 == 0 ? from : from + 1;
        for (int k = firstEven; k < toExclusive; k += 2) {
            if (nibbles[k] != 3) {
                return false;
            }
        }
        return firstEven < toExclusive;
    }

    private static void scanNibbles(String file, byte[] data, int[] nibbles, List<Finding> findings) {
        int bytes = data.length;
        int i = 0;
        while (i < bytes) {
            if (!bcdByte(nibbles, i)) {
                i++;
                continue;
            }
            int j = i;
            boolean nonAscii = false;
            while (j < bytes && bcdByte(nibbles, j)) {
                int v = data[j] & 0xFF;
                nonAscii |= v < 0x30 || v > 0x39;
                j++;
            }
            int digits = 2 * (j - i);
            if (nonAscii && digits >= MIN_PAN && digits <= MAX_PAN) {
                String run = digitString(nibbles, 2 * i, 2 * j);
                if (!allZero(run)) {
                    findings.add(new Finding(file, i, RULE_A + "(bcd)", run));
                }
            }
            i = j;
        }
        for (int b = 0; b < bytes; b++) {
            int v = data[b] & 0xFF;
            if ((v >> 4) != 1 || (v & 0xF) < 3) {
                continue;
            }
            int nn = 10 + (v & 0xF);
            int start = 2 * (b + 1);
            int end = start + nn;
            if (nn > MAX_PAN || end > nibbles.length || (nn % 2 == 1 && end >= nibbles.length)) {
                continue;
            }
            boolean digitsOnly = true;
            for (int k = start; k < end; k++) {
                digitsOnly &= nibbles[k] <= 9;
            }
            if (digitsOnly && nibbles[start] >= 2 && nibbles[start] <= 6
                    && !looksLikeAsciiDigits(nibbles, start, end)) {
                String pan = digitString(nibbles, start, end);
                if (luhnValid(pan)) {
                    findings.add(new Finding(file, b, RULE_B + "(bcd)", String.format(Locale.ROOT, "%02X", v) + pan));
                }
            }
        }
        for (int j = 0; j < nibbles.length; j++) {
            if (nibbles[j] != NIBBLE_D) {
                continue;
            }
            int from = j;
            while (from > 0 && nibbles[from - 1] <= 9) {
                from--;
            }
            int count = j - from;
            int windowStart = Math.max(from, j - MAX_PAN);
            if (count >= MIN_PAN && !looksLikeAsciiDigits(nibbles, windowStart, j)) {
                findings.add(new Finding(file, windowStart / 2, RULE_C + "(bcd)",
                        digitString(nibbles, windowStart, j) + "D"));
            }
        }
    }

    private void scanDenylist(String file, byte[] data, String text, int[] nibbles, List<Finding> findings) {
        String lowerText = text.toLowerCase(Locale.ROOT);
        String lowerUtf8 = new String(data, StandardCharsets.UTF_8).toLowerCase(Locale.ROOT);
        for (String term : denyTerms) {
            if (term.matches("[0-9]+")) {
                int at = text.indexOf(term);
                while (at >= 0) {
                    findings.add(new Finding(file, at, RULE_D, term));
                    at = text.indexOf(term, at + 1);
                }
                if (nibbles != null) {
                    for (int pos = 0; pos + term.length() <= nibbles.length; pos++) {
                        if (nibbleMatch(nibbles, pos, term)) {
                            findings.add(new Finding(file, pos / 2, RULE_D + "(bcd)", term));
                        }
                    }
                }
            } else {
                String lowerTerm = term.toLowerCase(Locale.ROOT);
                int at = lowerText.indexOf(lowerTerm);
                while (at >= 0) {
                    findings.add(new Finding(file, at, RULE_D, term));
                    at = lowerText.indexOf(lowerTerm, at + 1);
                }
                if (!StandardCharsets.US_ASCII.newEncoder().canEncode(lowerTerm)) {
                    at = lowerUtf8.indexOf(lowerTerm);
                    while (at >= 0) {
                        findings.add(new Finding(file, at, RULE_D + "(utf8)", term));
                        at = lowerUtf8.indexOf(lowerTerm, at + 1);
                    }
                }
            }
        }
    }
}
