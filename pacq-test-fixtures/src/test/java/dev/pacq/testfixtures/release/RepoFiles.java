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

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Repository file access for the release guard tests. Only reactor modules, {@code README.md} and
 * {@code docs/} are ever listed; the repository root is never walked recursively, so local ignored
 * directories are never read.
 */
final class RepoFiles {

    private static final Pattern MODULE = Pattern.compile("<module>([^<]+)</module>");

    private RepoFiles() {
    }

    /** First ancestor of {@code user.dir} that contains both {@code mvnw} and {@code pom.xml}. */
    static Path repoRoot() {
        Path candidate = Path.of(System.getProperty("user.dir")).toAbsolutePath();
        while (candidate != null
                && !(Files.exists(candidate.resolve("mvnw")) && Files.exists(candidate.resolve("pom.xml")))) {
            candidate = candidate.getParent();
        }
        if (candidate == null) {
            throw new IllegalStateException(
                    "repository root (mvnw + pom.xml) not found above " + System.getProperty("user.dir"));
        }
        return candidate;
    }

    /** Module directory names from the root {@code pom.xml} {@code <modules>} block. */
    static List<String> moduleNames(Path root) {
        String pom = readString(root.resolve("pom.xml"));
        int from = pom.indexOf("<modules>");
        int to = pom.indexOf("</modules>");
        if (from < 0 || to < from) {
            throw new IllegalStateException("no <modules> block in " + root.resolve("pom.xml"));
        }
        List<String> modules = new ArrayList<>();
        Matcher matcher = MODULE.matcher(pom.substring(from, to));
        while (matcher.find()) {
            modules.add(matcher.group(1).strip());
        }
        return modules;
    }

    /** All regular files under {@code dir} (sorted), skipping any {@code target/} directory. */
    static List<Path> filesUnder(Path dir) {
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        try (Stream<Path> walk = Files.walk(dir)) {
            return walk.filter(Files::isRegularFile)
                    .filter(p -> !hasSegment(dir.relativize(p), "target"))
                    .sorted()
                    .toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Files the scrub check inspects: module resources, {@code README.md}, {@code docs/**}/*.md. */
    static List<Path> scrubTargets(Path root) {
        List<Path> targets = new ArrayList<>();
        for (String module : moduleNames(root)) {
            targets.addAll(filesUnder(root.resolve(module).resolve("src/main/resources")));
            targets.addAll(filesUnder(root.resolve(module).resolve("src/test/resources")));
        }
        Path readme = root.resolve("README.md");
        if (Files.isRegularFile(readme)) {
            targets.add(readme);
        }
        for (Path doc : filesUnder(root.resolve("docs"))) {
            if (doc.getFileName().toString().endsWith(".md")) {
                targets.add(doc);
            }
        }
        return targets;
    }

    static String relative(Path root, Path file) {
        return root.relativize(file).toString().replace('\\', '/');
    }

    static String readString(Path file) {
        try {
            return Files.readString(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static byte[] readBytes(Path file) {
        try {
            return Files.readAllBytes(file);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static boolean hasSegment(Path relative, String name) {
        for (Path segment : relative) {
            if (segment.toString().equals(name)) {
                return true;
            }
        }
        return false;
    }
}
