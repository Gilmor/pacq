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
 * Keys of the content of {@link AdditionalData#DIGITAL_WALLET_DATA}, subfield 47 of BMP 60: the wallet that holds
 * the card and how it was used. The class is also the marker of these keys.
 *
 * <h2>Thread Safety</h2>
 * <p>Stateless — safe for concurrent use.</p>
 */
public final class DigitalWalletData {

    private static final DigitalWalletData MARKER = new DigitalWalletData();

    /** Tag 01: identifier of the wallet, text of at least 3 characters. */
    public static final FieldKey<DigitalWalletData, String> WALLET_PROGRAM = FieldKey.of(1);

    /** Tag 02: further way the V.me wallet authenticated the cardholder, 2 characters of text. */
    public static final FieldKey<DigitalWalletData, String> ADDITIONAL_AUTHENTICATION_METHOD = FieldKey.of(2);

    /** Tag 03: why the V.me wallet used the further authentication, 2 characters of text. */
    public static final FieldKey<DigitalWalletData, String> ADDITIONAL_AUTHENTICATION_REASON = FieldKey.of(3);

    /** Tag 04: identifier of the V.me agent, 5 characters of text. */
    public static final FieldKey<DigitalWalletData, String> AGENT_ID = FieldKey.of(4);

    private DigitalWalletData() {
        // marker and constants: no public instances
    }

    /**
     * Returns the marker instance that scopes the keys of this class, for use as the {@code spec} argument of
     * {@link MessageBuilder#forSpec(Object)} when building the content of the subfield.
     *
     * @return the only instance; never {@code null}.
     */
    public static DigitalWalletData marker() {
        return MARKER;
    }

    /** Returns a new builder that has all tags of this class. */
    static GiccSubfieldTable.Builder<DigitalWalletData> declared() {
        return GiccSubfieldTable.<DigitalWalletData>builder(MARKER)
                .text(WALLET_PROGRAM, "Wallet program").censor(FieldSensitivity.none())
                .text(ADDITIONAL_AUTHENTICATION_METHOD, "Additional authentication method")
                        .censor(FieldSensitivity.none())
                .text(ADDITIONAL_AUTHENTICATION_REASON, "Additional authentication reason")
                        .censor(FieldSensitivity.none())
                .text(AGENT_ID, "Agent ID").censor(FieldSensitivity.none());
    }
}
