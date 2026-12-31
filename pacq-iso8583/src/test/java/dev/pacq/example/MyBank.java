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

import dev.pacq.core.FieldKey;
import dev.pacq.core.Message;
import dev.pacq.core.sensitivity.FieldSensitivity;
import dev.pacq.core.sensitivity.SensitivityMasks;
import dev.pacq.iso8583.FieldTable;
import dev.pacq.iso8583.NestedField;
import dev.pacq.iso8583.TextField;
import dev.pacq.tlv.emv.EmvBerTlvSpec;

/** The invented dialect of the README. {@link ReadmeExampleTest} keeps both the same. */
final class MyBank {
    static final FieldKey<MyBank, String> PAN = FieldKey.of(2);
    static final FieldKey<MyBank, String> AMOUNT = FieldKey.of(4);
    static final FieldKey<MyBank, Message<EmvBerTlvSpec>> CHIP = FieldKey.of(55);

    static final FieldTable<MyBank> TABLE = FieldTable.<MyBank>builder(new MyBank())
            .field(PAN, "PAN", TextField.variable(2, 19).digits())
            .censor(FieldSensitivity.custom(SensitivityMasks.pan()))
            .field(AMOUNT, "Amount", TextField.fixed(12).digits())
            .censor(FieldSensitivity.none())
            .field(CHIP, "Chip data", NestedField.variable(3, 255, EmvBerTlvSpec::childSpec, EmvBerTlvSpec::childSpec))
            .censor(FieldSensitivity.none())
            .build();
}
