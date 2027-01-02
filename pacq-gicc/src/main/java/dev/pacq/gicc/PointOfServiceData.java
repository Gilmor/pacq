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
 * Keys of the content of {@link AdditionalData#POINT_OF_SERVICE_DATA}, subfield 52 of BMP 60: where the terminal
 * is and whether the cardholder is there. The class is also the marker of these keys.
 *
 * <h2>Thread Safety</h2>
 * <p>Stateless — safe for concurrent use.</p>
 */
public final class PointOfServiceData {

    private static final PointOfServiceData MARKER = new PointOfServiceData();

    /** Tag 01: place and kind of the terminal, 1 character of text. */
    public static final FieldKey<PointOfServiceData, String> OPERATING_ENVIRONMENT = FieldKey.of(1);

    /** Tag 02: whether the cardholder is present, 1 character of text. */
    public static final FieldKey<PointOfServiceData, String> CARDHOLDER_PRESENCE = FieldKey.of(2);

    private PointOfServiceData() {
        // marker and constants: no public instances
    }

    /**
     * Returns the marker instance that scopes the keys of this class, for use as the {@code spec} argument of
     * {@link MessageBuilder#forSpec(Object)} when building the content of the subfield.
     *
     * @return the only instance; never {@code null}.
     */
    public static PointOfServiceData marker() {
        return MARKER;
    }

    /** Returns a new builder that has all tags of this class. */
    static GiccSubfieldTable.Builder<PointOfServiceData> declared() {
        return GiccSubfieldTable.<PointOfServiceData>builder(MARKER)
                .text(OPERATING_ENVIRONMENT, "Operating environment").censor(FieldSensitivity.none())
                .text(CARDHOLDER_PRESENCE, "Cardholder presence").censor(FieldSensitivity.none());
    }
}
