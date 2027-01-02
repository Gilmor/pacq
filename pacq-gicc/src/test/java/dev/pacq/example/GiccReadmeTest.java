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

import dev.pacq.core.Message;
import dev.pacq.core.MessageBuilder;
import dev.pacq.core.PacqBuf;
import dev.pacq.gicc.AdditionalData;
import dev.pacq.gicc.ChipData;
import dev.pacq.gicc.GiccSpec;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HexFormat;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/** Keeps the GICC section of the README true: each of its code blocks is a part of {@link PartnerGicc}, which runs here. */
class GiccReadmeTest {

    /** Surefire runs in the directory of the module. */
    private static final Path ROOT = Path.of("..");
    private static final Path SOURCE = Path.of("src", "test", "java", "dev", "pacq", "example", "PartnerGicc.java");

    private static String read(Path file) throws IOException {
        return Files.readString(file, StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    private static String withoutIndentation(String code) {
        return code.lines().map(String::strip).collect(Collectors.joining("\n"));
    }

    /** Returns the {@code java} blocks of the section {@code ## GICC}. */
    private static List<String> blocks() throws IOException {
        String readme = read(ROOT.resolve("README.md"));
        int start = readme.indexOf("\n## GICC\n");
        assertThat(start).isPositive();
        String section = readme.substring(start + 1, readme.indexOf("\n## ", start + 1));
        return Pattern.compile("^```java\n(.*?)\n```$", Pattern.DOTALL | Pattern.MULTILINE).matcher(section).results()
                .map(block -> withoutIndentation(block.group(1))).toList();
    }

    @Test
    void test_readmeBlocks_areInOrderInTheCompiledExample() throws IOException {
        String compiled = withoutIndentation(read(SOURCE));

        List<String> blocks = blocks();

        assertThat(blocks).hasSize(3).allSatisfy(block -> assertThat(compiled).contains(block));
        assertThat(blocks.stream().map(compiled::indexOf).toList()).isSorted().doesNotHaveDuplicates();
    }

    @Test
    void test_example_writesAndReads() {
        // type 0800, bitmap with field 11, the number in packed BCD
        String written = PartnerGicc.write().fold(cause -> cause.message(), bytes -> HexFormat.of().formatHex(bytes));
        assertThat(written).isEqualTo("0800" + "0020000000000000" + "000001");
        // field 60 with 7 bytes: subfield 40 with the data 05
        assertThat(PartnerGicc.indicator(HexFormat.of().parseHex(
                "0200" + "0000000000000010" + "F0F0F7" + "F0F0F4F4F0F0F5"))).containsExactly("05");
    }

    @Test
    void test_partnerSpec_writesAndReadsWhatItAdds() {
        Message<PartnerGicc.Loyalty> loyalty = PartnerGicc.Loyalty.TABLE.message()
                .withField(PartnerGicc.Loyalty.CARD_LEVEL, "GOLD").build();
        Message<AdditionalData> additional = MessageBuilder.forSpec(AdditionalData.marker())
                .withField(PartnerGicc.Partner.PARTNER_FLAG, "1")
                .withField(PartnerGicc.Partner.LOYALTY, loyalty).build();
        Message<ChipData> chip = MessageBuilder.forSpec(ChipData.marker())
                .withField(PartnerGicc.Partner.PARTNER_TAG, new byte[] {1, 2}).build();

        byte[] wire = PartnerGicc.Partner.SPEC.serialize(PartnerGicc.Partner.SPEC.message("0200")
                .withField(GiccSpec.CHIP_DATA, chip)
                .withField(GiccSpec.ADDITIONAL_DATA, additional)
                .withField(PartnerGicc.Partner.PARTNER_DATA, "ABC").build()).fold(cause -> new byte[0], bytes -> bytes);

        Message<GiccSpec> read = PartnerGicc.Partner.SPEC.parse(PacqBuf.wrap(wire)).message().get();
        assertThat(read.get(PartnerGicc.Partner.PARTNER_DATA)).containsExactly("ABC");
        assertThat(read.get(GiccSpec.CHIP_DATA).get().get(PartnerGicc.Partner.PARTNER_TAG).get())
                .containsExactly(1, 2);
        assertThat(read.get(GiccSpec.ADDITIONAL_DATA).get().get(PartnerGicc.Partner.LOYALTY).get()
                .get(PartnerGicc.Loyalty.CARD_LEVEL)).containsExactly("GOLD");
    }
}
