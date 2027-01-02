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
import dev.pacq.core.FieldKey;
import dev.pacq.core.Message;
import dev.pacq.core.PacqBuf;
import dev.pacq.core.ParseResult;
import dev.pacq.core.sensitivity.FieldSensitivity;
import dev.pacq.gicc.AdditionalData;
import dev.pacq.gicc.ChipData;
import dev.pacq.gicc.GiccSpec;
import dev.pacq.gicc.GiccSubfieldTable;
import dev.pacq.iso8583.TextField;
import io.vavr.control.Option;

/** The GICC code of the README, for an invented partner. {@link GiccReadmeTest} runs it and compares it with the README. */
final class PartnerGicc {

    private static final GiccSpec GICC = GiccSpec.standard();

    private PartnerGicc() {
    }

    static Outcome<byte[]> write() {
        Outcome<byte[]> wire = GICC.serialize(GICC.message("0800").withField(GiccSpec.STAN, "000001").build());
        return wire;
    }

    static Option<String> indicator(byte[] received) {
        ParseResult<GiccSpec> result = GICC.parse(PacqBuf.wrap(received));

        Option<String> indicator = result.message()
                .flatMap(message -> message.get(GiccSpec.ADDITIONAL_DATA))
                .flatMap(additional -> additional.get(AdditionalData.ECOMMERCE_INDICATOR));
        return indicator;
    }

    static final class Loyalty {
        static final FieldKey<Loyalty, String> CARD_LEVEL = FieldKey.of(1);

        static final GiccSubfieldTable<Loyalty> TABLE = GiccSubfieldTable.<Loyalty>builder(new Loyalty())
                .text(CARD_LEVEL, "Card level").censor(FieldSensitivity.none())
                .build();
    }

    static final class Partner {
        static final FieldKey<GiccSpec, String> PARTNER_DATA = FieldKey.of(112);
        static final FieldKey<ChipData, byte[]> PARTNER_TAG = FieldKey.of(60);
        static final FieldKey<AdditionalData, String> PARTNER_FLAG = FieldKey.of(81);
        static final FieldKey<AdditionalData, Message<Loyalty>> LOYALTY = FieldKey.of(82);

        static final GiccSpec SPEC = GiccSpec.extend()
                .field(PARTNER_DATA, "Partner data", TextField.variable(3, 999)).censor(FieldSensitivity.none())
                .chipData(table -> table.bytes(PARTNER_TAG, "Partner tag"))
                .additionalData(table -> table
                        .text(PARTNER_FLAG, "Partner flag").censor(FieldSensitivity.none())
                        .nested(LOYALTY, "Loyalty", Loyalty.TABLE).censor(FieldSensitivity.none()))
                .build();
    }
}
