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

import dev.pacq.core.FieldKey;
import dev.pacq.core.MessageBuilder;
import dev.pacq.core.sensitivity.FieldSensitivity;

/**
 * Keys of the content of {@link AdditionalData#ADDITIONAL_CLEARING_DATA}, subfield 34 of BMP 60: the address of
 * the merchant in parts. The class is also the marker of these keys.
 *
 * <h2>Thread Safety</h2>
 * <p>Stateless — safe for concurrent use.</p>
 */
public final class AdditionalClearingData {

    private static final AdditionalClearingData MARKER = new AdditionalClearingData();

    /** Tag 01: street of the merchant, text up to 40 characters. */
    public static final FieldKey<AdditionalClearingData, String> MERCHANT_STREET = FieldKey.of(1);

    /** Tag 02: postcode of the merchant, text up to 10 characters. */
    public static final FieldKey<AdditionalClearingData, String> MERCHANT_POSTCODE = FieldKey.of(2);

    /** Tag 03: province or state of the merchant, text up to 3 characters. */
    public static final FieldKey<AdditionalClearingData, String> MERCHANT_STATE = FieldKey.of(3);

    /** Tag 04: telephone number of the merchant, text up to 15 characters. */
    public static final FieldKey<AdditionalClearingData, String> MERCHANT_TELEPHONE = FieldKey.of(4);

    private AdditionalClearingData() {
        // marker and constants: no public instances
    }

    /**
     * Returns the marker instance that scopes the keys of this class, for use as the {@code spec} argument of
     * {@link MessageBuilder#forSpec(Object)} when building the content of the subfield.
     *
     * @return the only instance; never {@code null}.
     */
    public static AdditionalClearingData marker() {
        return MARKER;
    }

    /** Returns a new builder that has all tags of this class. */
    static GiccSubfieldTable.Builder<AdditionalClearingData> declared() {
        return GiccSubfieldTable.<AdditionalClearingData>builder(MARKER)
                .text(MERCHANT_STREET, "Merchant street").censor(FieldSensitivity.none())
                .text(MERCHANT_POSTCODE, "Merchant postcode").censor(FieldSensitivity.none())
                .text(MERCHANT_STATE, "Merchant province or state").censor(FieldSensitivity.none())
                .text(MERCHANT_TELEPHONE, "Merchant telephone").censor(FieldSensitivity.none());
    }
}
