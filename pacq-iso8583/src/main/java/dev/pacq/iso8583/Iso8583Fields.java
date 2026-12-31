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
package dev.pacq.iso8583;

import dev.pacq.core.FieldKey;

/**
 * The keys of the fields of {@link Iso8583Spec}: the message type, the bitmap and eight data elements, named
 * {@code F<number>_<NAME>}. Their forms and sensitivity are in the field table of {@link Iso8583Spec}.
 *
 * <p>The numbers and names are those of ISO 8583. F012 has the twelve-digit form of the 1993 edition, and
 * F070 is the network management code of the 1987 edition, so the set is an example, not one edition.
 */
public final class Iso8583Fields {

    private Iso8583Fields() {
        // constants only
    }

    /**
     * The message type, 4 ASCII characters (e.g. {@code "1200"}), always first in the message. Its key is a
     * text, so it cannot collide with a field number.
     */
    public static final FieldKey<Iso8583Spec, String> MTI = FieldKey.of("MTI");

    /**
     * The bitmap as raw bytes: 8, or 16 when bit 1 announces a secondary bitmap. It is computed when a message
     * is written, so there is no need to set it.
     */
    public static final FieldKey<Iso8583Spec, byte[]> BITMAP = FieldKey.of("BITMAP");

    /** F002 — Primary Account Number, up to 19 digits behind a two-digit length. */
    public static final FieldKey<Iso8583Spec, String> F002_PAN = FieldKey.of(2);

    /** F003 — Processing Code, 6 digits. */
    public static final FieldKey<Iso8583Spec, String> F003_PROC_CODE = FieldKey.of(3);

    /** F004 — Amount (transaction), 12 digits. */
    public static final FieldKey<Iso8583Spec, String> F004_AMOUNT = FieldKey.of(4);

    /** F011 — System Trace Audit Number (STAN), 6 digits. */
    public static final FieldKey<Iso8583Spec, String> F011_STAN = FieldKey.of(11);

    /** F012 — Date/time, local transaction, 12 digits ({@code yyMMddHHmmss}). */
    public static final FieldKey<Iso8583Spec, String> F012_DATETIME = FieldKey.of(12);

    /**
     * F041 — Card Acceptor Terminal ID, 8 characters. Any byte is read, as ISO 8859-1; only US-ASCII is
     * written.
     */
    public static final FieldKey<Iso8583Spec, String> F041_TERMINAL_ID = FieldKey.of(41);

    /** F052 — PIN Data (PIN block), 8 raw bytes. */
    public static final FieldKey<Iso8583Spec, byte[]> F052_PIN_BLOCK = FieldKey.of(52);

    /** F070 — Network Management Information Code, 3 digits. A message with it has a secondary bitmap. */
    public static final FieldKey<Iso8583Spec, String> F070_NETWORK_MGMT_INFO_CODE = FieldKey.of(70);
}
