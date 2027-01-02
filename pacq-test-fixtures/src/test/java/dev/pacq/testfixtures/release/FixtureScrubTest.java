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

import dev.pacq.testfixtures.release.FixtureScrubber.AllowlistEntry;
import dev.pacq.testfixtures.release.FixtureScrubber.Finding;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * Release check: scans every module resource, the README and the docs for PAN-shaped
 * data. The private denylist is never committed; it is read from the file named by the environment
 * variable {@code PACQ_SCRUB_DENYLIST}.
 */
class FixtureScrubTest {

    private static final String ALLOWLIST = "pacq-test-fixtures/src/test/resources/scrub/synthetic-allowlist.txt";
    private static final String DENYLIST_ENV = "PACQ_SCRUB_DENYLIST";
    private static final int TRACKED_BIN_FIXTURES = 24;
    private static final List<String> PRODUCTION_MODULES =
            List.of("pacq-core", "pacq-iso8583", "pacq-ber-tlv", "pacq-tlv-emv", "pacq-gicc");

    private record ScanResult(List<Finding> findings, Set<String> unusedAllowlist, int filesRead, int binFiles,
            List<String> readFiles) {
    }

    private static List<AllowlistEntry> allowlist(Path root) {
        return FixtureScrubber.parseAllowlist(RepoFiles.readString(root.resolve(ALLOWLIST)).lines().toList());
    }

    private static ScanResult scanRepository(List<String> denylist) {
        Path root = RepoFiles.repoRoot();
        List<String> values = new ArrayList<>();
        for (AllowlistEntry entry : allowlist(root)) {
            values.add(entry.value());
        }
        FixtureScrubber scrubber = new FixtureScrubber(values, denylist);
        List<Finding> findings = new ArrayList<>();
        List<String> readFiles = new ArrayList<>();
        int bins = 0;
        for (Path file : RepoFiles.scrubTargets(root)) {
            String name = RepoFiles.relative(root, file);
            if (name.equals(ALLOWLIST)) {
                continue;
            }
            readFiles.add(name);
            if (name.endsWith(".bin")) {
                bins++;
            }
            findings.addAll(scrubber.scan(name, RepoFiles.readBytes(file)));
        }
        return new ScanResult(findings, scrubber.unusedAllowlistValues(), readFiles.size(), bins, readFiles);
    }

    @Test
    void test_repository_hasNoScrubFindings() {
        ScanResult result = scanRepository(List.of());

        assertThat(result.findings())
                .as("scrub findings (file @offset [rule] match):%n%s", describe(result.findings()))
                .isEmpty();
    }

    @Test
    void test_allowlist_everyEntryHasAReason() {
        List<AllowlistEntry> entries = allowlist(RepoFiles.repoRoot());

        List<String> withoutReason = entries.stream()
                .filter(e -> e.reason().isBlank())
                .map(AllowlistEntry::value)
                .toList();

        assertThat(entries).isNotEmpty();
        assertThat(withoutReason).as("allowlist entries without '# reason'").isEmpty();
    }

    @Test
    void test_allowlist_everyEntryMasksSomething() {
        ScanResult result = scanRepository(List.of());

        assertThat(result.unusedAllowlist()).as("stale allowlist entries (masked nothing)").isEmpty();
    }

    @Test
    void test_scan_isNonVacuous() {
        ScanResult result = scanRepository(List.of());

        assertThat(result.binFiles()).as("tracked .bin fixtures read").isGreaterThanOrEqualTo(TRACKED_BIN_FIXTURES);
        for (String module : PRODUCTION_MODULES) {
            assertThat(result.readFiles()).as("files read from " + module)
                    .anyMatch(name -> name.startsWith(module + "/"));
        }
        assertThat(result.readFiles()).contains("README.md");
        assertThat(result.filesRead()).isGreaterThan(TRACKED_BIN_FIXTURES);
    }

    @Test
    void test_denylist_noPrivateTermMatches() {
        String file = System.getenv(DENYLIST_ENV);
        Assumptions.assumeTrue(file != null && !file.isBlank(),
                DENYLIST_ENV + " is not set; private denylist rule skipped");
        Path path = Path.of(file);
        assertThat(Files.isReadable(path)).as(DENYLIST_ENV + " must point to a readable file").isTrue();
        List<String> terms = FixtureScrubber.parseDenylist(RepoFiles.readString(path).lines().toList());

        ScanResult result = scanRepository(terms);

        assertThat(terms).as("denylist terms read from " + DENYLIST_ENV).isNotEmpty();
        assertThat(result.findings()).as("scrub findings with denylist:%n%s", describe(result.findings())).isEmpty();
    }

    private static String describe(List<Finding> findings) {
        StringBuilder sb = new StringBuilder();
        for (Finding finding : findings) {
            sb.append("  ").append(finding).append('\n');
        }
        return sb.toString();
    }
}
