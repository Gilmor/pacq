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
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Source-scanning convention test locking in the thread-safety Javadoc marker: every
 * {@code public} top-level type declared under {@code src/main/java} must be preceded
 * by a Javadoc block containing the literal {@code Thread Safety}.
 *
 * <p>This is a conservative line-scan over the raw {@code .java} source text — not a full Java
 * parser, because it is only a smoke test of the convention. A type declaration is
 * considered top-level when its declaration line starts at column 0 (no leading whitespace);
 * nested types (e.g. a builder or record helper declared inside another class) are always
 * indented in this codebase and are therefore excluded by construction.
 *
 * <p>Surefire runs with the current working directory set to the module basedir, so
 * {@code src/main/java} resolves relative to {@code pacq-core/}.
 *
 * <p>The scan is annotation-aware: a same-line leading annotation (e.g. {@code @Deprecated
 * public final class Foo}) does not hide the declaration from the {@code public} gate, and a
 * multi-line annotation immediately preceding the declaration (its continuation lines do not
 * start with {@code @}) does not abort the backward search for the Javadoc block.
 */
class ThreadSafetyMarkerTest {

    private static final Path SOURCE_ROOT = Path.of("src/main/java");

    private static final String THREAD_SAFETY_MARKER = "Thread Safety";

    private static final Pattern PUBLIC_TOP_LEVEL_TYPE_DECLARATION = Pattern.compile(
            "^public\\s+(?:final\\s+|abstract\\s+|sealed\\s+|non-sealed\\s+|static\\s+)*"
            + "(?:class|interface|record|enum)\\s+\\w+");

    private static final Pattern LEADING_ANNOTATION = Pattern.compile("^@\\w+(?:\\([^)]*\\))?\\s+");

    @Test
    void test_everyPublicTopLevelType_isPrecededByThreadSafetyJavadocMarker() {
        assertThat(Files.isDirectory(SOURCE_ROOT))
                .as("module source root must exist at %s (resolved from cwd %s)",
                        SOURCE_ROOT.toAbsolutePath(), Path.of("").toAbsolutePath())
                .isTrue();

        List<String> violations = new ArrayList<>();

        try (Stream<Path> files = Files.walk(SOURCE_ROOT)) {
            files.filter(path -> path.toString().endsWith(".java"))
                    .filter(path -> !isInfoFile(path))
                    .forEach(path -> collectViolations(path, violations));
        } catch (IOException e) {
            throw new UncheckedIOException("failed to walk " + SOURCE_ROOT.toAbsolutePath(), e);
        }

        assertThat(violations)
                .as("public top-level types missing the <h2>Thread Safety</h2> Javadoc marker")
                .isEmpty();
    }

    private static boolean isInfoFile(Path path) {
        String fileName = path.getFileName().toString();
        return fileName.equals("package-info.java") || fileName.equals("module-info.java");
    }

    private static void collectViolations(Path file, List<String> violations) {
        List<String> lines;
        try {
            lines = Files.readAllLines(file);
        } catch (IOException e) {
            throw new UncheckedIOException("failed to read " + file, e);
        }

        for (int i = 0; i < lines.size(); i++) {
            String rawLine = lines.get(i);
            if (!isTopLevelDeclarationLine(rawLine)) {
                continue;
            }
            String declarationCandidate = stripLeadingAnnotations(rawLine.strip());
            Matcher matcher = PUBLIC_TOP_LEVEL_TYPE_DECLARATION.matcher(declarationCandidate);
            if (!matcher.find()) {
                continue;
            }
            if (!precedingJavadocContainsThreadSafetyMarker(lines, i)) {
                violations.add(file + ":" + (i + 1) + " — " + rawLine.strip());
            }
        }
    }

    private static boolean isTopLevelDeclarationLine(String rawLine) {
        return !rawLine.isEmpty() && !Character.isWhitespace(rawLine.charAt(0));
    }

    /**
     * Strips leading same-line annotations (e.g. {@code @Deprecated public final class Foo})
     * so the {@code ^public} gate matches declarations preceded by inline annotations.
     */
    private static String stripLeadingAnnotations(String declarationLine) {
        String remaining = declarationLine;
        Matcher matcher = LEADING_ANNOTATION.matcher(remaining);
        while (matcher.find()) {
            remaining = remaining.substring(matcher.end());
            matcher = LEADING_ANNOTATION.matcher(remaining);
        }
        return remaining;
    }

    private static boolean precedingJavadocContainsThreadSafetyMarker(List<String> lines, int typeLineIndex) {
        int cursor = typeLineIndex - 1;
        int pendingBracketBalance = 0;
        while (cursor >= 0) {
            String trimmed = lines.get(cursor).strip();
            if (trimmed.isEmpty()) {
                cursor--;
                continue;
            }
            pendingBracketBalance += bracketBalance(trimmed);
            if (pendingBracketBalance > 0) {
                cursor--;
                continue;
            }
            if (trimmed.startsWith("@")) {
                pendingBracketBalance = 0;
                cursor--;
                continue;
            }
            break;
        }
        if (cursor < 0 || !lines.get(cursor).strip().endsWith("*/")) {
            return false;
        }

        StringBuilder javadocBlock = new StringBuilder();
        while (cursor >= 0) {
            javadocBlock.append(lines.get(cursor)).append('\n');
            if (lines.get(cursor).strip().startsWith("/**")) {
                break;
            }
            cursor--;
        }

        return javadocBlock.toString().contains(THREAD_SAFETY_MARKER);
    }

    /**
     * Counts unmatched closing brackets minus opening brackets ({@code (}/{@code )} and
     * {@code {}/{@code }}) in a single line, used to walk backward over a multi-line
     * annotation invocation (e.g. {@code @SuppressWarnings({"a", "b"})} split across lines)
     * without prematurely treating a continuation line as the end of the annotation region.
     */
    private static int bracketBalance(String line) {
        int opens = 0;
        int closes = 0;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '(' || c == '{') {
                opens++;
            } else if (c == ')' || c == '}') {
                closes++;
            }
        }
        return closes - opens;
    }
}
