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
import dev.pacq.core.Message;
import dev.pacq.core.MessageBuilder;
import dev.pacq.core.PacqBuf;
import dev.pacq.core.ParseResult;
import dev.pacq.core.trace.AsciiArtExporter;
import dev.pacq.core.trace.Trace;
import dev.pacq.tlv.emv.EmvBerTlvSpec;
import dev.pacq.tlv.emv.EmvTags;
import io.vavr.control.Option;

import java.util.HexFormat;

/** The code of the README. {@link ReadmeExampleTest} runs it and compares it with the README. */
final class ChipDataExample {

    private ChipDataExample() {
    }

    static Message<MyBank> request() {
        HexFormat hex = HexFormat.of();
        Message<EmvBerTlvSpec> chip = MessageBuilder.forSpec(EmvBerTlvSpec.marker())
                .withField(EmvTags.TAG_9F02_AMOUNT_AUTHORISED, hex.parseHex("000000012300"))
                .withField(EmvTags.TAG_9F36_APP_TRANSACTION_COUNTER, hex.parseHex("0042"))
                .withField(EmvTags.TAG_57_TRACK2_EQUIVALENT_DATA, hex.parseHex("4111111111111111d30122010000000000"))
                .build();

        Message<MyBank> request = MyBank.TABLE.message("0200")
                .withField(MyBank.PAN, "4111111111111111")
                .withField(MyBank.AMOUNT, "000000012300")
                .withField(MyBank.CHIP, chip)
                .build();
        return request;
    }

    static Outcome<byte[]> write(Message<MyBank> request) {
        Outcome<byte[]> wire = MyBank.TABLE.serialize(request);
        return wire;
    }

    static Option<byte[]> counter(byte[] received) {
        ParseResult<MyBank> result = MyBank.TABLE.parse(PacqBuf.wrap(received));

        Option<byte[]> counter = result.message()
                .flatMap(message -> message.get(MyBank.CHIP))
                .flatMap(chip -> chip.get(EmvTags.TAG_9F36_APP_TRANSACTION_COUNTER));
        return counter;
    }

    static String print(byte[] received) {
        PacqBuf source = PacqBuf.wrap(received);
        String tree = new AsciiArtExporter().render(Trace.of(MyBank.TABLE.parse(source), source));
        return tree;
    }

    static Outcome<byte[]> writeWrongAmount(Message<MyBank> request) {
        Outcome<byte[]> refused = MyBank.TABLE.serialize(request.with(MyBank.AMOUNT, "123.00"));
        return refused;
    }
}
