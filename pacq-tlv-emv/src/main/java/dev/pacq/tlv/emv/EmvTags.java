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
package dev.pacq.tlv.emv;

import dev.pacq.core.FieldKey;
import io.vavr.collection.HashMap;
import io.vavr.collection.Map;
import io.vavr.control.Option;

import java.util.Locale;
import java.util.Objects;

/**
 * Public {@link FieldKey} constants for the well-known EMV BER-TLV data-element tags covered by
 * this module, scoped to the phantom {@link EmvBerTlvSpec} marker.
 *
 * <p>Constants are named {@code TAG_<HEX>_<NAME>} in {@code ALL_CAPS}, e.g.
 * {@link #TAG_9F26_APP_CRYPTOGRAM}, {@link #TAG_5F2A_TXN_CURRENCY_CODE}. Each wraps a
 * {@link FieldKey#of(String)} (a {@code StringFieldId}, purpose-built for TLV tag hex strings —
 * see {@code FieldId#string(String)}) with value type {@code byte[]}: this module's job is
 * structural TLV decomposition into a typed tree, not per-tag semantic typing — heterogeneous
 * EMV values (BCD dates, binary cryptograms, ASCII text) are all modeled as the raw value octets.
 *
 * <p>The keys of this class and of every parsed message are in upper case, also for tags not covered
 * by this catalog ({@link #toHex(byte[])}). Use upper case in a key you make yourself;
 * {@link #byHex(String)} takes any case.
 */
public final class EmvTags {

    private EmvTags() {
        // constants-only class — no instances
    }

    // -----------------------------------------------------------------------
    // Single-byte tags
    // -----------------------------------------------------------------------

    /** Tag {@code 82} — Application Interchange Profile. */
    public static final FieldKey<EmvBerTlvSpec, byte[]> TAG_82_APP_INTERCHANGE_PROFILE = FieldKey.of("82");

    /** Tag {@code 84} — Dedicated File (DF) Name. */
    public static final FieldKey<EmvBerTlvSpec, byte[]> TAG_84_DF_NAME = FieldKey.of("84");

    /** Tag {@code 8C} — Card Risk Management Data Object List 1 (CDOL1). */
    public static final FieldKey<EmvBerTlvSpec, byte[]> TAG_8C_CDOL1 = FieldKey.of("8C");

    /** Tag {@code 95} — Terminal Verification Results. */
    public static final FieldKey<EmvBerTlvSpec, byte[]> TAG_95_TERMINAL_VERIFICATION_RESULTS = FieldKey.of("95");

    /** Tag {@code 9A} — Transaction Date. */
    public static final FieldKey<EmvBerTlvSpec, byte[]> TAG_9A_TRANSACTION_DATE = FieldKey.of("9A");

    /** Tag {@code 9C} — Transaction Type. */
    public static final FieldKey<EmvBerTlvSpec, byte[]> TAG_9C_TRANSACTION_TYPE = FieldKey.of("9C");

    /**
     * Tag {@code 57} — Track 2 Equivalent Data. Sensitive: declared {@code HIDDEN} by
     * {@code ConstructedTagParser} whenever this tag appears in a parsed stream.
     */
    public static final FieldKey<EmvBerTlvSpec, byte[]> TAG_57_TRACK2_EQUIVALENT_DATA = FieldKey.of("57");

    // -----------------------------------------------------------------------
    // Two-byte tags
    // -----------------------------------------------------------------------

    /** Tag {@code 5F2A} — Transaction Currency Code. */
    public static final FieldKey<EmvBerTlvSpec, byte[]> TAG_5F2A_TXN_CURRENCY_CODE = FieldKey.of("5F2A");

    /** Tag {@code 5F36} — Transaction Currency Exponent. */
    public static final FieldKey<EmvBerTlvSpec, byte[]> TAG_5F36_TXN_CURRENCY_EXPONENT = FieldKey.of("5F36");

    /** Tag {@code 9F02} — Amount, Authorised (Numeric). */
    public static final FieldKey<EmvBerTlvSpec, byte[]> TAG_9F02_AMOUNT_AUTHORISED = FieldKey.of("9F02");

    /** Tag {@code 9F09} — Application Version Number (terminal). */
    public static final FieldKey<EmvBerTlvSpec, byte[]> TAG_9F09_APP_VERSION_NUMBER = FieldKey.of("9F09");

    /** Tag {@code 9F0A} — Application Selection Registered Proprietary Data. */
    public static final FieldKey<EmvBerTlvSpec, byte[]> TAG_9F0A_APP_SELECTION_REGISTERED_PROPRIETARY_DATA =
            FieldKey.of("9F0A");

    /** Tag {@code 9F10} — Issuer Application Data. */
    public static final FieldKey<EmvBerTlvSpec, byte[]> TAG_9F10_ISSUER_APPLICATION_DATA = FieldKey.of("9F10");

    /** Tag {@code 9F1A} — Terminal Country Code. */
    public static final FieldKey<EmvBerTlvSpec, byte[]> TAG_9F1A_TERMINAL_COUNTRY_CODE = FieldKey.of("9F1A");

    /** Tag {@code 9F1E} — Interface Device (IFD) Serial Number. */
    public static final FieldKey<EmvBerTlvSpec, byte[]> TAG_9F1E_IFD_SERIAL_NUMBER = FieldKey.of("9F1E");

    /**
     * Tag {@code 9F26} — Application Cryptogram. Sensitive: declared {@code MASKED} by
     * {@code ConstructedTagParser} whenever this tag appears in a parsed stream.
     */
    public static final FieldKey<EmvBerTlvSpec, byte[]> TAG_9F26_APP_CRYPTOGRAM = FieldKey.of("9F26");

    /** Tag {@code 9F27} — Cryptogram Information Data. */
    public static final FieldKey<EmvBerTlvSpec, byte[]> TAG_9F27_CRYPTOGRAM_INFO_DATA = FieldKey.of("9F27");

    /** Tag {@code 9F33} — Terminal Capabilities. */
    public static final FieldKey<EmvBerTlvSpec, byte[]> TAG_9F33_TERMINAL_CAPABILITIES = FieldKey.of("9F33");

    /** Tag {@code 9F34} — Cardholder Verification Method (CVM) Results. */
    public static final FieldKey<EmvBerTlvSpec, byte[]> TAG_9F34_CVM_RESULTS = FieldKey.of("9F34");

    /** Tag {@code 9F35} — Terminal Type. */
    public static final FieldKey<EmvBerTlvSpec, byte[]> TAG_9F35_TERMINAL_TYPE = FieldKey.of("9F35");

    /** Tag {@code 9F36} — Application Transaction Counter (ATC). */
    public static final FieldKey<EmvBerTlvSpec, byte[]> TAG_9F36_APP_TRANSACTION_COUNTER = FieldKey.of("9F36");

    /** Tag {@code 9F37} — Unpredictable Number. */
    public static final FieldKey<EmvBerTlvSpec, byte[]> TAG_9F37_UNPREDICTABLE_NUMBER = FieldKey.of("9F37");

    // -----------------------------------------------------------------------
    // Lookup by tag
    // -----------------------------------------------------------------------

    private static final Map<String, FieldKey<EmvBerTlvSpec, byte[]>> BY_HEX = buildCatalog();

    private static Map<String, FieldKey<EmvBerTlvSpec, byte[]>> buildCatalog() {
        Map<String, FieldKey<EmvBerTlvSpec, byte[]>> map = HashMap.empty();
        map = map.put("82", TAG_82_APP_INTERCHANGE_PROFILE);
        map = map.put("84", TAG_84_DF_NAME);
        map = map.put("8C", TAG_8C_CDOL1);
        map = map.put("95", TAG_95_TERMINAL_VERIFICATION_RESULTS);
        map = map.put("9A", TAG_9A_TRANSACTION_DATE);
        map = map.put("9C", TAG_9C_TRANSACTION_TYPE);
        map = map.put("57", TAG_57_TRACK2_EQUIVALENT_DATA);
        map = map.put("5F2A", TAG_5F2A_TXN_CURRENCY_CODE);
        map = map.put("5F36", TAG_5F36_TXN_CURRENCY_EXPONENT);
        map = map.put("9F02", TAG_9F02_AMOUNT_AUTHORISED);
        map = map.put("9F09", TAG_9F09_APP_VERSION_NUMBER);
        map = map.put("9F0A", TAG_9F0A_APP_SELECTION_REGISTERED_PROPRIETARY_DATA);
        map = map.put("9F10", TAG_9F10_ISSUER_APPLICATION_DATA);
        map = map.put("9F1A", TAG_9F1A_TERMINAL_COUNTRY_CODE);
        map = map.put("9F1E", TAG_9F1E_IFD_SERIAL_NUMBER);
        map = map.put("9F26", TAG_9F26_APP_CRYPTOGRAM);
        map = map.put("9F27", TAG_9F27_CRYPTOGRAM_INFO_DATA);
        map = map.put("9F33", TAG_9F33_TERMINAL_CAPABILITIES);
        map = map.put("9F34", TAG_9F34_CVM_RESULTS);
        map = map.put("9F35", TAG_9F35_TERMINAL_TYPE);
        map = map.put("9F36", TAG_9F36_APP_TRANSACTION_COUNTER);
        map = map.put("9F37", TAG_9F37_UNPREDICTABLE_NUMBER);
        return map;
    }

    /**
     * Returns every well-known tag hex string this class declares, in ascending order. Returns a
     * freshly built {@link io.vavr.collection.List} (not an alias of any internal field) on every
     * call.
     *
     * @return the ascending, immutable list of every declared tag hex string.
     */
    public static io.vavr.collection.List<String> sortedHex() {
        return io.vavr.collection.List.ofAll(BY_HEX.keySet()).sorted();
    }

    /**
     * Returns the well-known {@link FieldKey} constant registered for {@code tagHex}, or
     * {@link Option#none()} when {@code tagHex} names an unrecognized/vendor tag (an
     * unrecognized tag is still declared and parsed, just not resolved to a named constant — see
     * {@code ConstructedTagParser}).
     *
     * @param tagHex the tag hex string in any case; must not be {@code null}.
     * @return the matching well-known constant, or {@link Option#none()}.
     * @throws NullPointerException if {@code tagHex} is {@code null}.
     */
    public static Option<FieldKey<EmvBerTlvSpec, byte[]>> byHex(String tagHex) {
        Objects.requireNonNull(tagHex, "tagHex");
        return BY_HEX.get(normalizeHex(tagHex));
    }

    /**
     * Normalizes a tag hex string to a single canonical case (upper), so that tag comparisons and
     * key lookups are case-insensitive.
     *
     * @param tagHex the tag hex string; must not be {@code null}.
     * @return the upper-cased tag hex string.
     * @throws NullPointerException if {@code tagHex} is {@code null}.
     */
    public static String normalizeHex(String tagHex) {
        Objects.requireNonNull(tagHex, "tagHex");
        return tagHex.toUpperCase(Locale.ROOT);
    }

    /**
     * Renders {@code tagBytes} as an upper-case hex string with no separators — the canonical tag
     * hex representation used to key every {@link FieldKey} this module declares.
     *
     * @param tagBytes the raw tag octets; must not be {@code null} or empty.
     * @return the upper-case hex rendering.
     * @throws NullPointerException     if {@code tagBytes} is {@code null}.
     * @throws IllegalArgumentException if {@code tagBytes} is empty.
     */
    public static String toHex(byte[] tagBytes) {
        Objects.requireNonNull(tagBytes, "tagBytes");
        if (tagBytes.length == 0) {
            throw new IllegalArgumentException("tagBytes must not be empty");
        }
        StringBuilder hex = new StringBuilder(tagBytes.length * 2);
        for (byte b : tagBytes) {
            hex.append(String.format(Locale.ROOT, "%02X", b));
        }
        return hex.toString();
    }
}
