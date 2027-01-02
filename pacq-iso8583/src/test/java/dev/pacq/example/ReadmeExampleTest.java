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
package dev.pacq.example;

import cz.gil.outcome.Outcome;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Keeps the README true: each of its {@code java} blocks is a part of {@link MyBank} or
 * {@link ChipDataExample}, except those of the section on GICC, and its {@code text} blocks are what that code returns.
 */
class ReadmeExampleTest {

    private static final int CUT = 5;
    private static final int EXAMPLE_BLOCKS = 6;

    /** The last {@code java} blocks; {@code GiccReadmeTest} of {@code pacq-gicc} compares them and their number. */
    private static final int GICC_BLOCKS = 3;

    /** Surefire runs in the directory of the module. */
    private static final Path ROOT = Path.of("..");
    private static final Path SOURCES = Path.of("src", "test", "java", "dev", "pacq", "example");

    private static byte[] wire() {
        return ChipDataExample.write(ChipDataExample.request())
                .fold(cause -> new byte[0], bytes -> bytes);
    }

    private static String read(Path file) throws IOException {
        return Files.readString(file, StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    private static List<String> readmeBlocks(String language) throws IOException {
        Matcher blocks = Pattern.compile("^```" + language + "\n(.*?)\n```$", Pattern.DOTALL | Pattern.MULTILINE)
                .matcher(read(ROOT.resolve("README.md")));
        return blocks.results().map(block -> block.group(1)).toList();
    }

    /** The lines without indentation: the README shows the body of a method, not the method. */
    private static String withoutIndentation(String code) {
        return code.lines().map(String::strip).collect(Collectors.joining("\n"));
    }

    @Test
    void test_readmeBlocks_areTheExpectedOnesInOrder() throws IOException {
        List<String> fences = read(ROOT.resolve("README.md")).lines()
                .filter(line -> line.stripLeading().startsWith("```") || line.stripLeading().startsWith("~~~"))
                .filter(line -> !line.equals("```"))
                .toList();

        assertThat(fences).containsExactly("```text", "```xml", "```groovy", "```java", "```java", "```java",
                "```java", "```java", "```text", "```java", "```text", "```java", "```java", "```java");
    }

    @Test
    void test_readmeCode_isPartOfTheCompiledExample() throws IOException {
        String compiled = withoutIndentation(read(SOURCES.resolve("MyBank.java")))
                + withoutIndentation(read(SOURCES.resolve("ChipDataExample.java")));

        List<String> all = readmeBlocks("java");

        assertThat(all).hasSize(EXAMPLE_BLOCKS + GICC_BLOCKS);
        List<String> blocks = all.subList(0, EXAMPLE_BLOCKS);
        assertThat(blocks).allSatisfy(block -> assertThat(compiled).contains(withoutIndentation(block)));
        assertThat(blocks.stream().map(block -> compiled.indexOf(withoutIndentation(block))).toList())
                .as("places of the blocks in the example").isSorted().doesNotHaveDuplicates();
    }

    @Test
    void test_readmeOutput_isWhatTheExampleReturns() throws IOException {
        byte[] wire = wire();
        Outcome<byte[]> refused = ChipDataExample.writeWrongAmount(ChipDataExample.request());

        assertThat(readmeBlocks("text")).containsExactly(
                ChipDataExample.print(wire),
                ChipDataExample.print(Arrays.copyOf(wire, wire.length - CUT)),
                refused.fold(cause -> cause.message(), bytes -> "written"));
    }

    @Test
    void test_counter_isReadBackFromTheWrittenMessage() {
        assertThat(ChipDataExample.counter(wire()).get()).containsExactly(0x00, 0x42);
    }
}
