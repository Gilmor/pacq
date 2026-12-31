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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.pacq.testfixtures.release.FixtureScrubber.AllowlistEntry;
import dev.pacq.testfixtures.release.FixtureScrubber.Finding;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Proves on in-memory inputs that every scrub rule fires (positive), that allowlist suppression works
 * and that benign noise does not fire (negative), so the repository scan cannot pass vacuously.
 */
class FixtureScrubberTest {

    private static final String MASTERCARD_TEST_PAN = "5555555555554444";
    private static final String AMEX_TEST_PAN = "378282246310005";

    private static FixtureScrubber scrubber() {
        return new FixtureScrubber(List.of(), List.of());
    }

    private static List<String> rules(List<Finding> findings) {
        return findings.stream().map(Finding::rule).toList();
    }

    private static byte[] ascii(String text) {
        return text.getBytes(StandardCharsets.ISO_8859_1);
    }

    private static byte[] bytes(int... values) {
        byte[] result = new byte[values.length];
        for (int i = 0; i < values.length; i++) {
            result[i] = (byte) values[i];
        }
        return result;
    }

    @Test
    void test_scan_panShapedDigitRun_firesRuleA() {
        byte[] data = ascii("card " + MASTERCARD_TEST_PAN + " end");

        List<Finding> findings = scrubber().scan("a.txt", data);

        assertThat(findings).extracting(Finding::rule).contains(FixtureScrubber.RULE_A);
        assertThat(findings).anyMatch(f -> f.offset() == 5 && f.match().equals(MASTERCARD_TEST_PAN));
    }

    @Test
    void test_scan_twelveDigitRun_doesNotFire() {
        byte[] data = ascii("amount 000000012550 end");

        List<Finding> findings = scrubber().scan("a.txt", data);

        assertThat(findings).isEmpty();
    }

    @Test
    void test_scan_longRunOfZeros_doesNotFire() {
        byte[] text = ascii("0".repeat(16));
        byte[] binary = new byte[16];

        List<Finding> textFindings = scrubber().scan("a.txt", text);
        List<Finding> binaryFindings = scrubber().scan("a.bin", binary);

        assertThat(textFindings).isEmpty();
        assertThat(binaryFindings).isEmpty();
    }

    @Test
    void test_scan_concatenatedAsciiNumericFieldsWithoutLengthPrefixedPan_doesNotFire() {
        byte[] data = ascii("TERM" + "000000" + "000000012550" + "000417" + "0001");

        List<Finding> findings = scrubber().scan("a.bin", data);

        assertThat(findings).isEmpty();
    }

    @Test
    void test_scan_asciiLengthPrefixedPanGluedToNeighbours_firesRuleB() {
        byte[] data = ascii("AB16" + MASTERCARD_TEST_PAN + "99CD");

        List<Finding> findings = scrubber().scan("a.bin", data);

        assertThat(rules(findings)).contains(FixtureScrubber.RULE_B);
        assertThat(findings).anyMatch(f -> f.rule().equals(FixtureScrubber.RULE_B)
                && f.offset() == 2 && f.match().equals("16" + MASTERCARD_TEST_PAN));
    }

    @Test
    void test_scan_asciiLengthPrefixedNumberFailingLuhn_doesNotFireRuleB() {
        byte[] data = ascii("AB16" + "5555555555554445" + "CD");

        List<Finding> findings = scrubber().scan("a.txt", data);

        assertThat(rules(findings)).doesNotContain(FixtureScrubber.RULE_B);
    }

    @Test
    void test_scan_bcdLengthPrefixedEvenLengthPan_firesRuleB() {
        byte[] data = bytes(0xFF, 0x16, 0x55, 0x55, 0x55, 0x55, 0x55, 0x55, 0x44, 0x44, 0xFF);

        List<Finding> findings = scrubber().scan("a.bin", data);

        assertThat(rules(findings)).contains(FixtureScrubber.RULE_B + "(bcd)");
    }

    @Test
    void test_scan_bcdLengthPrefixedOddLengthPanWithPadNibble_firesRuleB() {
        byte[] data = bytes(0xFF, 0x15, 0x37, 0x82, 0x82, 0x24, 0x63, 0x10, 0x00, 0x5F, 0xFF);

        List<Finding> findings = scrubber().scan("a.bin", data);

        assertThat(rules(findings)).contains(FixtureScrubber.RULE_B + "(bcd)");
        assertThat(findings).extracting(Finding::match).contains("15" + AMEX_TEST_PAN);
    }

    @Test
    void test_scan_packedBcdRunFailingLuhn_firesRuleA() {
        byte[] data = bytes(0xFF, 0x12, 0x34, 0x56, 0x78, 0x90, 0x12, 0x34, 0x56, 0xFF);

        List<Finding> findings = scrubber().scan("a.bin", data);

        assertThat(rules(findings)).contains(FixtureScrubber.RULE_A + "(bcd)");
    }

    @Test
    void test_scan_emvTag57LayoutWithTwentyDigitsBeforeD_firesRuleC() {
        byte[] data = bytes(0x57, 0x13, 0x55, 0x55, 0x55, 0x55, 0x55, 0x55, 0x44, 0x44, 0xD2, 0x51, 0xFF);

        List<Finding> findings = scrubber().scan("a.bin", data);

        assertThat(findings).extracting(Finding::rule).contains(FixtureScrubber.RULE_C + "(bcd)");
        assertThat(findings).extracting(Finding::match).contains("713" + MASTERCARD_TEST_PAN + "D");
    }

    @Test
    void test_scan_denylistPrefixInsideAllowlistedValue_stillFiresRuleDOnTextAndBcd() {
        FixtureScrubber scrubber = new FixtureScrubber(List.of("5413330089010434"), List.of("541333"));
        byte[] text = ascii("pan 5413330089010434 end");
        byte[] bcd = bytes(0xFF, 0x54, 0x13, 0x33, 0x00, 0x89, 0x01, 0x04, 0x34, 0xFF);

        List<Finding> textFindings = scrubber.scan("a.txt", text);
        List<Finding> bcdFindings = scrubber.scan("a.bin", bcd);

        assertThat(rules(textFindings)).contains(FixtureScrubber.RULE_D);
        assertThat(rules(bcdFindings)).contains(FixtureScrubber.RULE_D + "(bcd)");
    }

    @Test
    void test_scan_denylistTermWithDiacritics_matchesUtf8Content() {
        FixtureScrubber scrubber = new FixtureScrubber(List.of(), List.of("Ředkev Šípek"));
        byte[] data = "issued by ředkev šÍPEK a.s.".getBytes(StandardCharsets.UTF_8);

        List<Finding> findings = scrubber.scan("a.txt", data);

        assertThat(rules(findings)).contains(FixtureScrubber.RULE_D + "(utf8)");
        assertThat(findings).anyMatch(f -> f.offset() == 10);
    }

    @Test
    void test_scan_packedBcdPanRun_firesRuleA() {
        byte[] data = bytes(0xFF, 0x55, 0x55, 0x55, 0x55, 0x55, 0x55, 0x44, 0x44, 0xFF);

        List<Finding> findings = scrubber().scan("a.bin", data);

        assertThat(rules(findings)).contains(FixtureScrubber.RULE_A + "(bcd)");
    }

    @Test
    void test_scan_textTrack2WithEqualsSeparator_firesRuleC() {
        byte[] data = ascii("t2:" + MASTERCARD_TEST_PAN + "=2912" + "xx");

        List<Finding> findings = scrubber().scan("a.txt", data);

        assertThat(rules(findings)).contains(FixtureScrubber.RULE_C);
    }

    @Test
    void test_scan_textTrack2WithDSeparator_firesRuleC() {
        byte[] data = ascii("t2:" + MASTERCARD_TEST_PAN + "D2912" + "xx");

        List<Finding> findings = scrubber().scan("a.txt", data);

        assertThat(rules(findings)).contains(FixtureScrubber.RULE_C);
    }

    @Test
    void test_scan_bcdTrack2WithDNibble_firesRuleC() {
        byte[] data = bytes(0xFF, 0x55, 0x55, 0x55, 0x55, 0x55, 0x55, 0x44, 0x44, 0xD2, 0x91, 0xFF);

        List<Finding> findings = scrubber().scan("a.bin", data);

        assertThat(rules(findings)).contains(FixtureScrubber.RULE_C + "(bcd)");
    }

    @Test
    void test_scan_asciiDigitsFollowedByEquals_doesNotFireBcdRuleC() {
        byte[] data = ascii("t2:" + "1234567890123" + "=");

        List<Finding> findings = scrubber().scan("a.bin", data);

        assertThat(rules(findings)).doesNotContain(FixtureScrubber.RULE_C + "(bcd)");
    }

    @Test
    void test_scan_allowlistedValue_isMaskedAndMarkedUsed() {
        FixtureScrubber scrubber = new FixtureScrubber(List.of(MASTERCARD_TEST_PAN), List.of());
        byte[] data = ascii("card " + MASTERCARD_TEST_PAN + "=2912 end");

        List<Finding> findings = scrubber.scan("a.txt", data);

        assertThat(findings).isEmpty();
        assertThat(scrubber.unusedAllowlistValues()).isEmpty();
    }

    @Test
    void test_unusedAllowlistValues_entryMatchingNothing_isReportedStale() {
        FixtureScrubber scrubber = new FixtureScrubber(List.of("9999999999999999"), List.of());

        List<Finding> findings = scrubber.scan("a.txt", ascii("nothing here"));

        assertThat(findings).isEmpty();
        assertThat(scrubber.unusedAllowlistValues()).containsExactly("9999999999999999");
    }

    @Test
    void test_scan_digitOnlyDenylistTerm_matchesAsSubstring() {
        FixtureScrubber scrubber = new FixtureScrubber(List.of(), List.of("411111"));

        List<Finding> findings = scrubber.scan("a.txt", ascii("bin 411111 end"));

        assertThat(rules(findings)).containsExactly(FixtureScrubber.RULE_D);
    }

    @Test
    void test_scan_wordDenylistTerm_matchesCaseInsensitively() {
        FixtureScrubber scrubber = new FixtureScrubber(List.of(), List.of("acmebank"));

        List<Finding> findings = scrubber.scan("a.txt", ascii("issued by AcmeBank Ltd"));

        assertThat(rules(findings)).containsExactly(FixtureScrubber.RULE_D);
    }

    @Test
    void test_scan_emptyDenylist_reportsNoRuleD() {
        List<Finding> findings = scrubber().scan("a.txt", ascii("issued by AcmeBank Ltd"));

        assertThat(findings).isEmpty();
    }

    @Test
    void test_luhnValid_knownNumbers_acceptsValidAndRejectsOneDigitOff() {
        boolean valid = FixtureScrubber.luhnValid(MASTERCARD_TEST_PAN);
        boolean validAmex = FixtureScrubber.luhnValid(AMEX_TEST_PAN);
        boolean oneOff = FixtureScrubber.luhnValid("5555555555554445");

        assertThat(valid).isTrue();
        assertThat(validAmex).isTrue();
        assertThat(oneOff).isFalse();
    }

    @Test
    void test_parseAllowlist_commentsAndReasons_areParsed() {
        List<String> lines = List.of("# header", "", "4111111111111111  # synthetic", "123456789012345678");

        List<AllowlistEntry> entries = FixtureScrubber.parseAllowlist(lines);

        assertThat(entries).containsExactly(
                new AllowlistEntry("4111111111111111", "synthetic"),
                new AllowlistEntry("123456789012345678", ""));
    }

    @Test
    void test_parseAllowlist_nonDigitValue_isRejected() {
        List<String> lines = List.of("41111x  # bad");

        assertThatThrownBy(() -> FixtureScrubber.parseAllowlist(lines))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("digits only");
    }
}
