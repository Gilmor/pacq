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
package dev.pacq.gicc;

import cz.gil.outcome.Outcome;
import dev.pacq.core.Message;
import dev.pacq.core.PacqBuf;
import dev.pacq.core.ParseResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Arrays;
import java.util.Random;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;

/** Random bytes: reading and printing never throw, every byte is in the tree once, and what was read can be written. */
class GiccMalformedMessageTest {

    private static final GiccSpec GICC = GiccSpec.standard();
    private static final int INPUTS = 20_000;

    @ParameterizedTest
    @ValueSource(strings = {Samples.AUTHORIZATION, Samples.RESPONSE, Samples.SETTLEMENT})
    void test_parse_randomChangesOfAMessage_neverThrow(String wire) {
        int read = randomChanges(Samples.hex(wire), GICC::parse, GICC::serialize);

        assertThat(read).isBetween(INPUTS / 10, INPUTS - INPUTS / 10);
    }

    @Test
    void test_parse_randomChangesOfAListOfSubfields_neverThrow() {
        String content = Samples.subfield(30, "F7F3F940") + Samples.subfield(40, "F0F5")
                + Samples.subfield(52, Samples.subfield(1, "F1") + Samples.subfield(2, "F0"))
                + Samples.subfield(85, "0102");
        GiccSubfieldTable<AdditionalData> table = AdditionalData.declared().build();

        int read = randomChanges(Samples.hex(content), table::parse, table::serialize);

        assertThat(read).isBetween(INPUTS / 10, INPUTS - INPUTS / 10);
    }

    /** Returns how many of the inputs were read without an error. */
    private static <S> int randomChanges(byte[] valid, Function<PacqBuf, ParseResult<S>> parse,
                                         Function<Message<S>, Outcome<byte[]>> serialize) {
        Random random = new Random(43);
        int read = 0;
        for (int i = 0; i < INPUTS; i++) {
            byte[] input = Arrays.copyOf(valid, random.nextInt(4) == 0 ? random.nextInt(valid.length + 3) : valid.length);
            for (int change = random.nextInt(4); change > 0 && input.length > 0; change--) {
                input[random.nextInt(input.length)] = (byte) random.nextInt(256);
            }
            String description = "input " + Samples.hex(input);

            ParseResult<S> result = parse.apply(PacqBuf.wrap(input));

            Samples.assertCoversEachByteOnce(result, input.length, description);
            assertThat(Samples.everythingPrinted(result, input)).as(description).isNotEmpty();
            if (result.isFailure()) {
                assertThat(result.error().get().byteOffset()).as(description).isBetween(0, input.length);
            } else {
                read++;
                assertWritten(result.message().get(), parse, serialize, description);
            }
        }
        return read;
    }

    /** What is written has the same values; a byte that US-ASCII does not have in BMP 44 is the only error. */
    private static <S> void assertWritten(Message<S> message, Function<PacqBuf, ParseResult<S>> parse,
                                          Function<Message<S>, Outcome<byte[]>> serialize, String description) {
        Outcome<byte[]> written = serialize.apply(message);
        if (Samples.text(message).contains("\uFFFD")) {
            assertThat(Samples.errorOf(written)).as(description).contains("field 44");
            return;
        }
        assertThat(written.isSuccess()).as("%s: %s", description, Samples.written(written)).isTrue();
        byte[] bytes = Samples.hex(Samples.written(written));
        assertThat(Samples.text(parse.apply(PacqBuf.wrap(bytes)).message().get())).as(description)
                .isEqualTo(Samples.text(message));
    }
}
