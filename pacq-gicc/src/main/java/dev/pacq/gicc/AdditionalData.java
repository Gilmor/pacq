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
import dev.pacq.core.Message;
import dev.pacq.core.MessageBuilder;
import dev.pacq.core.sensitivity.FieldSensitivity;

/**
 * Keys of the subfields of BMP 60, the additional data. The class is also the marker of these keys.
 *
 * <p><strong>Private subfields.</strong> The numbers 80 to 99 are for private use and have no key here. They are
 * read as masked bytes under their number and written back.
 *
 * <p><strong>Sensitivity.</strong> {@link #CVV2} is hidden. Masked are the data on the cardholder or on a
 * recipient, the values that authenticate a cardholder, the {@link #XID}, the American Express data and
 * {@link #DUPLICATE_DATA}. The others are displayed.
 *
 * <h2>Thread Safety</h2>
 * <p>Stateless — safe for concurrent use.</p>
 */
public final class AdditionalData {

    private static final AdditionalData MARKER = new AdditionalData();

    /** Subfield 30: security code printed on the card, 4 characters: 4 digits, or 3 digits and a space; hidden. */
    public static final FieldKey<AdditionalData, String> CVV2 = FieldKey.of(30);

    /** Subfield 31: postcode and address of the cardholder to verify, 49 characters of text; masked. */
    public static final FieldKey<AdditionalData, String> ADDRESS_VERIFICATION_REQUEST = FieldKey.of(31);

    /** Subfield 32: who verified the address and the result, 2 characters of text. */
    public static final FieldKey<AdditionalData, String> ADDRESS_VERIFICATION_RESULT = FieldKey.of(32);

    /** Subfield 34: address of the merchant, nested. */
    public static final FieldKey<AdditionalData, Message<AdditionalClearingData>> ADDITIONAL_CLEARING_DATA =
            FieldKey.of(34);

    /** Subfield 35: reference of the merchant, text up to 30 characters. */
    public static final FieldKey<AdditionalData, String> ADDITIONAL_MERCHANT_DATA = FieldKey.of(35);

    /** Subfield 36: reference of the cardholder, text up to 30 characters; masked. */
    public static final FieldKey<AdditionalData, String> ADDITIONAL_CARDHOLDER_DATA = FieldKey.of(36);

    /** Subfield 37: status, currency, amount and rate of a dynamic currency conversion, 24 characters of text. */
    public static final FieldKey<AdditionalData, String> DYNAMIC_CURRENCY_CONVERSION = FieldKey.of(37);

    /** Subfield 40: security level of an e-commerce transaction, 2 characters of text. */
    public static final FieldKey<AdditionalData, String> ECOMMERCE_INDICATOR = FieldKey.of(40);

    /** Subfield 41: recurring, instalment or other use of stored card data, 2 characters of text. */
    public static final FieldKey<AdditionalData, String> STANDING_ORDER_INDICATOR = FieldKey.of(41);

    /** Subfield 42: kind of unattended or mobile terminal, 2 characters of text. */
    public static final FieldKey<AdditionalData, String> UNATTENDED_TERMINAL_TYPE = FieldKey.of(42);

    /** Subfield 43: amounts, currency, count and frequency of instalments, 34 characters of text. */
    public static final FieldKey<AdditionalData, String> INSTALLMENT_PAYMENT_DATA = FieldKey.of(43);

    /** Subfield 44: whether the terminal supports partial approval, 1 character of text. */
    public static final FieldKey<AdditionalData, String> PARTIAL_APPROVAL_INDICATOR = FieldKey.of(44);

    /** Subfield 45: whether the merchant reverses because of suspected fraud, 1 character of text. */
    public static final FieldKey<AdditionalData, String> SUSPECTED_FRAUD_INDICATOR = FieldKey.of(45);

    /** Subfield 46: MasterCard wallet identifier of older implementations, text. */
    public static final FieldKey<AdditionalData, String> WALLET_PROGRAM_DATA = FieldKey.of(46);

    /** Subfield 47: wallet that holds the card, nested. */
    public static final FieldKey<AdditionalData, Message<DigitalWalletData>> DIGITAL_WALLET_DATA = FieldKey.of(47);

    /** Subfield 48: whether the merchant accepts MasterPass, 1 character of text. */
    public static final FieldKey<AdditionalData, String> MASTERPASS_ENABLED_FLAG = FieldKey.of(48);

    /** Subfield 49: industry practice such as a delayed charge or a no show, 2 characters of text. */
    public static final FieldKey<AdditionalData, String> INDUSTRY_INDICATOR = FieldKey.of(49);

    /** Subfield 50: data of the sender that the response returns unchanged, bytes; masked. */
    public static final FieldKey<AdditionalData, byte[]> DUPLICATE_DATA = FieldKey.of(50);

    /** Subfield 51: last 4 digits of the card number behind a token, text. */
    public static final FieldKey<AdditionalData, String> FUNDING_PAN_LAST_DIGITS = FieldKey.of(51);

    /** Subfield 52: place of the terminal and presence of the cardholder, nested. */
    public static final FieldKey<AdditionalData, Message<PointOfServiceData>> POINT_OF_SERVICE_DATA = FieldKey.of(52);

    /** Subfield 61: identifier of a 3-D Secure transaction (XID), 20 bytes; masked. */
    public static final FieldKey<AdditionalData, byte[]> XID = FieldKey.of(61);

    /** Subfield 62: proof of the cardholder authentication (CAVV, AEVV), 20 bytes; masked. */
    public static final FieldKey<AdditionalData, byte[]> CAVV = FieldKey.of(62);

    /** Subfield 63: proof of the cardholder authentication of MasterCard, text up to 32 characters; masked. */
    public static final FieldKey<AdditionalData, String> UCAF = FieldKey.of(63);

    /** Subfield 64: American Express data on an order or a flight, text of 74 to 304 characters; masked. */
    public static final FieldKey<AdditionalData, String> AMEX_ADDITIONAL_DATA_NATIONAL = FieldKey.of(64);

    /** Subfield 65: American Express private data, 4 to 63 bytes of text, BCD or binary; masked. */
    public static final FieldKey<AdditionalData, byte[]> AMEX_PRIVATE_DATA = FieldKey.of(65);

    /** Subfield 66: American Express data to verify the cardholder, text of 4 to 208 characters; masked. */
    public static final FieldKey<AdditionalData, String> AMEX_VERIFICATION_DATA = FieldKey.of(66);

    /** Subfield 67: merchant number assigned by MasterCard, 6 characters of text. */
    public static final FieldKey<AdditionalData, String> MASTERCARD_ASSIGNED_ID = FieldKey.of(67);

    /** Subfield 68: proof of the cardholder authentication of Diners and Discover, 20 bytes; masked. */
    public static final FieldKey<AdditionalData, byte[]> DINERS_DISCOVER_CAVV = FieldKey.of(68);

    /** Subfield 69: birth date, account, postcode and name of a Visa recipient, 30 characters of text; masked. */
    public static final FieldKey<AdditionalData, String> VISA_RECIPIENT_DATA = FieldKey.of(69);

    private AdditionalData() {
        // marker and constants: no public instances
    }

    /**
     * Returns the marker instance that scopes the keys of this class, for use as the {@code spec} argument of
     * {@link MessageBuilder#forSpec(Object)} when building the content of BMP 60.
     *
     * @return the only instance; never {@code null}.
     */
    public static AdditionalData marker() {
        return MARKER;
    }

    /** Returns a new builder that has all subfields of this class. */
    static GiccSubfieldTable.Builder<AdditionalData> declared() {
        return GiccSubfieldTable.<AdditionalData>builder(MARKER)
                .text(CVV2, "CVV2").censor(FieldSensitivity.hidden())
                .text(ADDRESS_VERIFICATION_REQUEST, "Address verification request")
                        .censor(FieldSensitivity.masked())
                .text(ADDRESS_VERIFICATION_RESULT, "Address verification result").censor(FieldSensitivity.none())
                .nested(ADDITIONAL_CLEARING_DATA, "Additional clearing data",
                        AdditionalClearingData.declared().build()).censor(FieldSensitivity.none())
                .text(ADDITIONAL_MERCHANT_DATA, "Additional merchant data").censor(FieldSensitivity.none())
                .text(ADDITIONAL_CARDHOLDER_DATA, "Additional cardholder data").censor(FieldSensitivity.masked())
                .text(DYNAMIC_CURRENCY_CONVERSION, "Dynamic currency conversion").censor(FieldSensitivity.none())
                .text(ECOMMERCE_INDICATOR, "E-commerce indicator").censor(FieldSensitivity.none())
                .text(STANDING_ORDER_INDICATOR, "Standing order indicator").censor(FieldSensitivity.none())
                .text(UNATTENDED_TERMINAL_TYPE, "Unattended terminal type").censor(FieldSensitivity.none())
                .text(INSTALLMENT_PAYMENT_DATA, "Installment payment data").censor(FieldSensitivity.none())
                .text(PARTIAL_APPROVAL_INDICATOR, "Partial approval indicator").censor(FieldSensitivity.none())
                .text(SUSPECTED_FRAUD_INDICATOR, "Suspected fraud indicator").censor(FieldSensitivity.none())
                .text(WALLET_PROGRAM_DATA, "Wallet program data").censor(FieldSensitivity.none())
                .nested(DIGITAL_WALLET_DATA, "Digital wallet data",
                        DigitalWalletData.declared().build()).censor(FieldSensitivity.none())
                .text(MASTERPASS_ENABLED_FLAG, "MasterPass enabled flag").censor(FieldSensitivity.none())
                .text(INDUSTRY_INDICATOR, "Industry indicator").censor(FieldSensitivity.none())
                .bytes(DUPLICATE_DATA, "Duplicate data").censor(FieldSensitivity.masked())
                .text(FUNDING_PAN_LAST_DIGITS, "Funding PAN last digits").censor(FieldSensitivity.none())
                .nested(POINT_OF_SERVICE_DATA, "Point of service data",
                        PointOfServiceData.declared().build()).censor(FieldSensitivity.none())
                .bytes(XID, "XID").censor(FieldSensitivity.masked())
                .bytes(CAVV, "CAVV").censor(FieldSensitivity.masked())
                .text(UCAF, "UCAF").censor(FieldSensitivity.masked())
                .text(AMEX_ADDITIONAL_DATA_NATIONAL, "American Express additional data national")
                        .censor(FieldSensitivity.masked())
                .bytes(AMEX_PRIVATE_DATA, "American Express private data").censor(FieldSensitivity.masked())
                .text(AMEX_VERIFICATION_DATA, "American Express verification data")
                        .censor(FieldSensitivity.masked())
                .text(MASTERCARD_ASSIGNED_ID, "MasterCard assigned ID").censor(FieldSensitivity.none())
                .bytes(DINERS_DISCOVER_CAVV, "Diners and Discover CAVV").censor(FieldSensitivity.masked())
                .text(VISA_RECIPIENT_DATA, "Visa recipient data").censor(FieldSensitivity.masked());
    }
}
