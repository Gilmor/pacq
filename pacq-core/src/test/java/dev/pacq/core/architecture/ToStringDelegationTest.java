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
package dev.pacq.core.architecture;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Source-scanning convention tests locking two adjacent leak-proof invariants:
 * <ol>
 *   <li>No {@code toString()} method body in {@code src/main/java} references a raw byte surface
 *       ({@code rawBytes}, {@code rawValue}, {@code getBytes}, {@code readBytes}, or a bare
 *       backing-array access token {@code .array}) — {@code toString()} must render any field
 *       content, if at all, exclusively through the masking {@code displayValue(...)}/{@code
 *       displayBytes(...)} projection (or omit field content altogether, as {@link
 *       dev.pacq.core.Message#toString()} and every default record {@code toString()} in {@code
 *       dev.pacq.core.field} currently do).</li>
 *   <li>No SLF4J logging call site exists in {@code pacq-core} main sources — there are
 *       currently zero, and this guard forces a deliberate review the moment one is introduced,
 *       so a future field-value log statement cannot slip in unnoticed.</li>
 * </ol>
 *
 * <p>Both checks are conservative line-scans over the raw {@code .java} source text — not a full
 * Java parser — matching the established convention-test scope set by {@code
 * ThreadSafetyMarkerTest}. The {@code toString()} scan locates each {@code toString()} method
 * declaration, then walks its body (brace-balanced) looking for the forbidden tokens.
 *
 * <p><strong>Negative-reasoning check</strong> (both PASS on the current tree, as guardrails
 * locking the invariant, not because the scan is a no-op): if a future {@code
 * toString()} override called {@code rawBytes(...)}/{@code rawValue(...)} directly instead of
 * routing through {@code displayValue(...)}, the raw-accessor token would appear literally in the
 * scanned method body and this test would fail; likewise, the moment a single {@code
 * LoggerFactory.getLogger(...)} or {@code LOG.<level>(...)} call site is added anywhere under
 * {@code src/main/java}, the logging scan fails the build.
 *
 * <p>Surefire runs with the current working directory set to the module basedir, so {@code
 * src/main/java} resolves relative to {@code pacq-core/}.
 */
class ToStringDelegationTest {

    private static final Path SOURCE_ROOT = Path.of("src/main/java");

    private static final Pattern TO_STRING_DECLARATION_LINE =
            Pattern.compile("(^|\\s)(public|protected)(\\s+\\w+)*\\s+String\\s+toString\\s*\\(\\s*\\)");

    private static final List<String> FORBIDDEN_RAW_SURFACE_TOKENS =
            List.of("rawBytes", "rawValue", "getBytes", "readBytes", ".array");

    private static final String LOGGER_FACTORY_TOKEN = "LoggerFactory.getLogger";

    private static final String BARE_GET_LOGGER_TOKEN = "getLogger(";

    private static final Pattern LOG_CALL_SITE =
            Pattern.compile("\\b(LOG|log|logger|LOGGER)\\.(trace|debug|info|warn|error)\\s*\\(");

    @Test
    void test_everyToStringMethodBody_neverReferencesRawByteSurface() {
        assertThat(Files.isDirectory(SOURCE_ROOT))
                .as("module source root must exist at %s (resolved from cwd %s)",
                        SOURCE_ROOT.toAbsolutePath(), Path.of("").toAbsolutePath())
                .isTrue();

        List<String> violations = new ArrayList<>();

        try (Stream<Path> files = Files.walk(SOURCE_ROOT)) {
            files.filter(path -> path.toString().endsWith(".java"))
                    .forEach(path -> collectToStringViolations(path, violations));
        } catch (IOException e) {
            throw new UncheckedIOException("failed to walk " + SOURCE_ROOT.toAbsolutePath(), e);
        }

        assertThat(violations)
                .as("toString() method bodies referencing a raw byte surface — "
                        + "toString() must route text through displayValue(...)/displayBytes(...), "
                        + "never call a raw* accessor")
                .isEmpty();
    }

    @Test
    void test_pacqCoreMainSources_containNoSlf4jLoggingCallSites() {
        assertThat(Files.isDirectory(SOURCE_ROOT))
                .as("module source root must exist at %s (resolved from cwd %s)",
                        SOURCE_ROOT.toAbsolutePath(), Path.of("").toAbsolutePath())
                .isTrue();

        List<String> violations = new ArrayList<>();

        try (Stream<Path> files = Files.walk(SOURCE_ROOT)) {
            files.filter(path -> path.toString().endsWith(".java"))
                    .forEach(path -> collectLoggingViolations(path, violations));
        } catch (IOException e) {
            throw new UncheckedIOException("failed to walk " + SOURCE_ROOT.toAbsolutePath(), e);
        }

        assertThat(violations)
                .as("SLF4J logging call sites found in pacq-core main sources — "
                        + "pacq-core currently logs nothing; introducing a logger requires a "
                        + "deliberate review that no field value is ever passed to it")
                .isEmpty();
    }

    private static void collectToStringViolations(Path file, List<String> violations) {
        List<String> lines = readAllLines(file);
        for (int i = 0; i < lines.size(); i++) {
            if (TO_STRING_DECLARATION_LINE.matcher(lines.get(i)).find()) {
                scanToStringBody(file, lines, i, violations);
            }
        }
    }

    private static void scanToStringBody(Path file, List<String> lines, int declarationIndex, List<String> violations) {
        // Scan the declaration line itself — covers one-line bodies
        // (e.g. `public String toString() { return rawValue(source); }`).
        scanLineForRawSurfaceTokens(file, lines.get(declarationIndex), declarationIndex, violations);

        int depth = bracketDepth(lines.get(declarationIndex));
        int i = declarationIndex;
        // Brace-on-next-line style: the declaration line carries no '{' yet — advance until the
        // opening brace is found before starting the brace-balanced body walk.
        while (depth == 0 && i + 1 < lines.size() && !lines.get(i).contains("{")) {
            i++;
            scanLineForRawSurfaceTokens(file, lines.get(i), i, violations);
            depth += bracketDepth(lines.get(i));
        }
        while (depth > 0 && i + 1 < lines.size()) {
            i++;
            String line = lines.get(i);
            scanLineForRawSurfaceTokens(file, line, i, violations);
            depth += bracketDepth(line);
        }
    }

    private static void scanLineForRawSurfaceTokens(Path file, String line, int lineIndex, List<String> violations) {
        for (String token : FORBIDDEN_RAW_SURFACE_TOKENS) {
            if (line.contains(token)) {
                violations.add(file + ":" + (lineIndex + 1)
                        + " — toString() body references raw byte surface token '" + token
                        + "': " + line.strip());
            }
        }
    }

    private static void collectLoggingViolations(Path file, List<String> violations) {
        List<String> lines = readAllLines(file);
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            if (line.contains(LOGGER_FACTORY_TOKEN)
                    || line.contains(BARE_GET_LOGGER_TOKEN)
                    || LOG_CALL_SITE.matcher(line).find()) {
                violations.add(file + ":" + (i + 1) + " — SLF4J logging call site: " + line.strip());
            }
        }
    }

    private static List<String> readAllLines(Path file) {
        try {
            return Files.readAllLines(file);
        } catch (IOException e) {
            throw new UncheckedIOException("failed to read " + file, e);
        }
    }

    private static int bracketDepth(String line) {
        int depth = 0;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
            }
        }
        return depth;
    }
}
