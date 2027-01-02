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

import dev.pacq.core.PacqBuf;
import dev.pacq.core.ParseResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

/** What a trace shows of a card number in BMP 2. */
class PanMaskTest {

    private static final GiccSpec GICC = GiccSpec.standard();

    /** The digits 123...; the specification wants an {@code F} behind an odd number of them. */
    @ParameterizedTest
    @CsvSource({
        "'',                  ''",
        "1F,                  1F",
        "1234,                1234",
        "12345F,              02345F",
        "1234567890,          0000007890",
        "12345678901F,        12345608901F",
        "123456789012,        123456009012",
        "1234567890123F,      1234560000123F",
        "1234567890123456,    1234560000003456",
        "123456789012345678,  123456000000005678",
        "1234567890123456789F, 1234560000000006789F"})
    void test_trace_cardNumber_showsSixAndFourDigits(String packed, String shown) {
        byte[] wire = Samples.hex(Samples.message(
                Samples.ebcdic(String.format("%02d", packed.length() / 2)) + packed, 2));

        ParseResult<GiccSpec> result = GICC.parse(PacqBuf.wrap(wire));

        assertThat(result.isSuccess()).isTrue();
        assertThat(Samples.displayed(result, wire, 2)).isEqualTo(shown);
        assertThat(result.message().get().get(GiccSpec.PAN).get()).isEqualTo(packed.replace("F", ""));
    }

    @Test
    void test_mask_partOfABuffer_isNotConsumed() {
        PacqBuf buf = PacqBuf.wrap(Samples.hex("FFFF123456789012FF")).slice(2, 6);

        PacqBuf masked = PanMask.mask(buf);

        assertThat(Samples.hex(masked.getBytes(0, masked.readableBytes()))).isEqualTo("123456009012");
        assertThat(buf.readableBytes()).isEqualTo(6);
    }
}
