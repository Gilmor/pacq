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
 * Keys of the subfields of BMP 55, the data of a chip card. Each EMV data object has a subfield number of its
 * own, its EMV tag is not sent. The class is also the marker of these keys.
 *
 * <p><strong>Values.</strong> The value of an EMV data object is its {@code byte[]}, also where the bytes are
 * characters. Only {@link #MESSAGE_CONTROL} is text.
 *
 * <p><strong>Terminal configuration.</strong> Subfields 61 to 95 have no key here. They are read as masked bytes
 * under their number and written back.
 *
 * <p><strong>Sensitivity.</strong> Masked are the application cryptogram, the customer exclusive data, the form
 * factor indicator and the two issuer script templates. The others are displayed, also the issuer application data
 * and the payment account reference.
 *
 * <h2>Thread Safety</h2>
 * <p>Stateless — safe for concurrent use.</p>
 */
public final class ChipData {

    private static final ChipData MARKER = new ChipData();

    /** Subfield 01, tag {@code 9F26}: cryptogram the card computed for the transaction, 8 bytes; masked. */
    public static final FieldKey<ChipData, byte[]> APPLICATION_CRYPTOGRAM = FieldKey.of(1);

    /** Subfield 02, tag {@code 9F27}: type of the cryptogram, 1 byte. */
    public static final FieldKey<ChipData, byte[]> CRYPTOGRAM_INFORMATION_DATA = FieldKey.of(2);

    /** Subfield 03, tag {@code 9F10}: data of the card application for the issuer, up to 32 bytes. */
    public static final FieldKey<ChipData, byte[]> ISSUER_APPLICATION_DATA = FieldKey.of(3);

    /** Subfield 04, tag {@code 9F37}: random number of the terminal, 4 bytes. */
    public static final FieldKey<ChipData, byte[]> UNPREDICTABLE_NUMBER = FieldKey.of(4);

    /** Subfield 05, tag {@code 9F36}: transaction counter of the card (ATC), 2 bytes. */
    public static final FieldKey<ChipData, byte[]> APPLICATION_TRANSACTION_COUNTER = FieldKey.of(5);

    /** Subfield 06, tag {@code 95}: results of the checks of the terminal (TVR), 5 bytes. */
    public static final FieldKey<ChipData, byte[]> TERMINAL_VERIFICATION_RESULTS = FieldKey.of(6);

    /** Subfield 07, tag {@code 9A}: local date, YYMMDD in 3 bytes of packed BCD. */
    public static final FieldKey<ChipData, byte[]> TRANSACTION_DATE = FieldKey.of(7);

    /** Subfield 08, tag {@code 9C}: first two digits of the processing code, 1 byte of packed BCD. */
    public static final FieldKey<ChipData, byte[]> TRANSACTION_TYPE = FieldKey.of(8);

    /** Subfield 09, tag {@code 9F02}: amount the terminal gave to the card, 6 bytes of packed BCD. */
    public static final FieldKey<ChipData, byte[]> TRANSACTION_AMOUNT = FieldKey.of(9);

    /** Subfield 10, tag {@code 5F2A}: numeric ISO 4217 code, 2 bytes of packed BCD. */
    public static final FieldKey<ChipData, byte[]> TRANSACTION_CURRENCY_CODE = FieldKey.of(10);

    /** Subfield 11, tag {@code 82}: functions the card application supports (AIP), 2 bytes. */
    public static final FieldKey<ChipData, byte[]> APPLICATION_INTERCHANGE_PROFILE = FieldKey.of(11);

    /** Subfield 12, tag {@code 9F1A}: country of the terminal, 2 bytes of packed BCD. */
    public static final FieldKey<ChipData, byte[]> TERMINAL_COUNTRY_CODE = FieldKey.of(12);

    /** Subfield 13, tag {@code 9F03}: second amount the terminal gave to the card, 6 bytes of packed BCD. */
    public static final FieldKey<ChipData, byte[]> AMOUNT_OTHER = FieldKey.of(13);

    /** Subfield 14, tag {@code 9F33}: card input, cardholder verification and security of the terminal, 3 bytes. */
    public static final FieldKey<ChipData, byte[]> TERMINAL_CAPABILITIES = FieldKey.of(14);

    /** Subfield 15, tag {@code 9F34}: result of the cardholder verification, 3 bytes. */
    public static final FieldKey<ChipData, byte[]> CVM_RESULTS = FieldKey.of(15);

    /** Subfield 16, tag {@code 9F35}: environment and operation of the terminal, 1 byte of packed BCD. */
    public static final FieldKey<ChipData, byte[]> TERMINAL_TYPE = FieldKey.of(16);

    /** Subfield 17, tag {@code 9F1E}: serial number of the card reader, 8 characters as bytes. */
    public static final FieldKey<ChipData, byte[]> IFD_SERIAL_NUMBER = FieldKey.of(17);

    /** Subfield 18, tag {@code 9F53}: kind of transaction by MasterCard, 1 ASCII character as a byte. */
    public static final FieldKey<ChipData, byte[]> TRANSACTION_CATEGORY_CODE = FieldKey.of(18);

    /** Subfield 19, tag {@code 84}: identifier of the selected card application, 5 to 16 bytes. */
    public static final FieldKey<ChipData, byte[]> DEDICATED_FILE_NAME = FieldKey.of(19);

    /** Subfield 20, tag {@code 9F09}: version of the application in the terminal, 2 bytes. */
    public static final FieldKey<ChipData, byte[]> TERMINAL_APPLICATION_VERSION_NUMBER = FieldKey.of(20);

    /** Subfield 21, tag {@code 9F41}: transaction counter of the terminal, up to 4 bytes of packed BCD. */
    public static final FieldKey<ChipData, byte[]> TRANSACTION_SEQUENCE_COUNTER = FieldKey.of(21);

    /** Subfield 22, tag {@code DF01}: results of the issuer scripts, 5 to 20 bytes. */
    public static final FieldKey<ChipData, byte[]> ISSUER_SCRIPT_RESULTS = FieldKey.of(22);

    /** Subfield 23, tag {@code 9F40}: further capabilities of the terminal, 5 bytes. */
    public static final FieldKey<ChipData, byte[]> ADDITIONAL_TERMINAL_CAPABILITIES = FieldKey.of(23);

    /** Subfield 24, tag {@code DF02}: where and why the chip processing ended early, 15 bytes. */
    public static final FieldKey<ChipData, byte[]> ERROR_DETECTION = FieldKey.of(24);

    /** Subfield 25, tag {@code 9F7E} or {@code 9F7C}: card data for the issuer, up to 32 bytes; masked. */
    public static final FieldKey<ChipData, byte[]> CUSTOMER_EXCLUSIVE_DATA = FieldKey.of(25);

    /** Subfield 26, tag {@code 9F6E}: Visa form factor or MasterCard third party data, 4 to 32 bytes; masked. */
    public static final FieldKey<ChipData, byte[]> FORM_FACTOR_INDICATOR = FieldKey.of(26);

    /** Subfield 27, tag {@code 9F07}: where and for what the issuer allows the card, 2 bytes. */
    public static final FieldKey<ChipData, byte[]> APPLICATION_USAGE_CONTROL = FieldKey.of(27);

    /** Subfield 28, tag {@code 9F08}: version of the application in the card, 2 bytes. */
    public static final FieldKey<ChipData, byte[]> APPLICATION_VERSION_NUMBER = FieldKey.of(28);

    /** Subfield 29, tag {@code 9F21}: local time, 6 digits. */
    public static final FieldKey<ChipData, byte[]> TRANSACTION_TIME = FieldKey.of(29);

    /** Subfield 30, tag {@code 9F63}: product identification of the card, up to 16 bytes. */
    public static final FieldKey<ChipData, byte[]> PRODUCT_IDENTIFICATION_INFORMATION = FieldKey.of(30);

    /** Subfield 31, tag {@code DF49}: configuration of the contactless kernel, 2 bytes. */
    public static final FieldKey<ChipData, byte[]> SPECIFIC_TERMINAL_CAPABILITIES = FieldKey.of(31);

    /** Subfield 32, tag {@code 9F24}: reference of the account behind a token (PAR), 29 characters as bytes. */
    public static final FieldKey<ChipData, byte[]> PAYMENT_ACCOUNT_REFERENCE = FieldKey.of(32);

    /** Subfield 51, tag {@code 91}: data by which the card authenticates the issuer, 8 to 16 bytes. */
    public static final FieldKey<ChipData, byte[]> ISSUER_AUTHENTICATION_DATA = FieldKey.of(51);

    /** Subfield 52, tag {@code 71}: script for the card before its second cryptogram, 9 to 126 bytes; masked. */
    public static final FieldKey<ChipData, byte[]> ISSUER_SCRIPT_TEMPLATE_1 = FieldKey.of(52);

    /** Subfield 53, tag {@code 72}: script for the card after its second cryptogram, 9 to 126 bytes; masked. */
    public static final FieldKey<ChipData, byte[]> ISSUER_SCRIPT_TEMPLATE_2 = FieldKey.of(53);

    /** Subfield 54, tag {@code 8A}: response code of the issuer, 2 ASCII characters as bytes. */
    public static final FieldKey<ChipData, byte[]> ISSUER_AUTHORIZATION_RESPONSE_CODE = FieldKey.of(54);

    /** Subfield 99, tag {@code DF4F}: requested or next part of the terminal configuration, 2 characters of text. */
    public static final FieldKey<ChipData, String> MESSAGE_CONTROL = FieldKey.of(99);

    private ChipData() {
        // marker and constants: no public instances
    }

    /**
     * Returns the marker instance that scopes the keys of this class, for use as the {@code spec} argument of
     * {@link MessageBuilder#forSpec(Object)} when building the content of BMP 55.
     *
     * @return the only instance; never {@code null}.
     */
    public static ChipData marker() {
        return MARKER;
    }

    /** Returns a new builder that has all subfields of this class. */
    static GiccSubfieldTable.Builder<ChipData> declared() {
        return GiccSubfieldTable.<ChipData>builder(MARKER)
                .bytes(APPLICATION_CRYPTOGRAM, "Application Cryptogram").censor(FieldSensitivity.masked())
                .bytes(CRYPTOGRAM_INFORMATION_DATA, "Cryptogram Information Data").censor(FieldSensitivity.none())
                .bytes(ISSUER_APPLICATION_DATA, "Issuer Application Data").censor(FieldSensitivity.none())
                .bytes(UNPREDICTABLE_NUMBER, "Unpredictable Number").censor(FieldSensitivity.none())
                .bytes(APPLICATION_TRANSACTION_COUNTER, "Application Transaction Counter")
                        .censor(FieldSensitivity.none())
                .bytes(TERMINAL_VERIFICATION_RESULTS, "Terminal Verification Results")
                        .censor(FieldSensitivity.none())
                .bytes(TRANSACTION_DATE, "Transaction Date").censor(FieldSensitivity.none())
                .bytes(TRANSACTION_TYPE, "Transaction Type").censor(FieldSensitivity.none())
                .bytes(TRANSACTION_AMOUNT, "Transaction Amount").censor(FieldSensitivity.none())
                .bytes(TRANSACTION_CURRENCY_CODE, "Transaction Currency Code").censor(FieldSensitivity.none())
                .bytes(APPLICATION_INTERCHANGE_PROFILE, "Application Interchange Profile")
                        .censor(FieldSensitivity.none())
                .bytes(TERMINAL_COUNTRY_CODE, "Terminal Country Code").censor(FieldSensitivity.none())
                .bytes(AMOUNT_OTHER, "Amount, Other").censor(FieldSensitivity.none())
                .bytes(TERMINAL_CAPABILITIES, "Terminal Capabilities").censor(FieldSensitivity.none())
                .bytes(CVM_RESULTS, "CVM Results").censor(FieldSensitivity.none())
                .bytes(TERMINAL_TYPE, "Terminal Type").censor(FieldSensitivity.none())
                .bytes(IFD_SERIAL_NUMBER, "IFD Serial Number").censor(FieldSensitivity.none())
                .bytes(TRANSACTION_CATEGORY_CODE, "Transaction Category Code").censor(FieldSensitivity.none())
                .bytes(DEDICATED_FILE_NAME, "Dedicated File Name").censor(FieldSensitivity.none())
                .bytes(TERMINAL_APPLICATION_VERSION_NUMBER, "Terminal Application Version Number")
                        .censor(FieldSensitivity.none())
                .bytes(TRANSACTION_SEQUENCE_COUNTER, "Transaction Sequence Counter")
                        .censor(FieldSensitivity.none())
                .bytes(ISSUER_SCRIPT_RESULTS, "Issuer Script Results").censor(FieldSensitivity.none())
                .bytes(ADDITIONAL_TERMINAL_CAPABILITIES, "Additional Terminal Capabilities")
                        .censor(FieldSensitivity.none())
                .bytes(ERROR_DETECTION, "Error Detection").censor(FieldSensitivity.none())
                .bytes(CUSTOMER_EXCLUSIVE_DATA, "Customer Exclusive Data").censor(FieldSensitivity.masked())
                .bytes(FORM_FACTOR_INDICATOR, "Form Factor Indicator").censor(FieldSensitivity.masked())
                .bytes(APPLICATION_USAGE_CONTROL, "Application Usage Control").censor(FieldSensitivity.none())
                .bytes(APPLICATION_VERSION_NUMBER, "Application Version Number").censor(FieldSensitivity.none())
                .bytes(TRANSACTION_TIME, "Transaction Time").censor(FieldSensitivity.none())
                .bytes(PRODUCT_IDENTIFICATION_INFORMATION, "Product Identification Information")
                        .censor(FieldSensitivity.none())
                .bytes(SPECIFIC_TERMINAL_CAPABILITIES, "Specific Terminal Capabilities")
                        .censor(FieldSensitivity.none())
                .bytes(PAYMENT_ACCOUNT_REFERENCE, "Payment Account Reference").censor(FieldSensitivity.none())
                .bytes(ISSUER_AUTHENTICATION_DATA, "Issuer Authentication Data").censor(FieldSensitivity.none())
                .bytes(ISSUER_SCRIPT_TEMPLATE_1, "Issuer Script Template 1").censor(FieldSensitivity.masked())
                .bytes(ISSUER_SCRIPT_TEMPLATE_2, "Issuer Script Template 2").censor(FieldSensitivity.masked())
                .bytes(ISSUER_AUTHORIZATION_RESPONSE_CODE, "Issuer Authorization Response Code")
                        .censor(FieldSensitivity.none())
                .text(MESSAGE_CONTROL, "Message Control").censor(FieldSensitivity.none());
    }
}
