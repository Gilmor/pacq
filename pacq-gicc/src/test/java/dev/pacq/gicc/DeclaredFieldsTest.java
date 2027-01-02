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
import dev.pacq.core.NumericFieldId;
import dev.pacq.core.PacqBuf;
import dev.pacq.core.ParseResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

import static dev.pacq.gicc.DeclaredFieldsTest.Shown.CLEAR;
import static dev.pacq.gicc.DeclaredFieldsTest.Shown.HIDDEN;
import static dev.pacq.gicc.DeclaredFieldsTest.Shown.MASKED;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Each field and each subfield that GICC 4.3e declares: its number, bytes written by hand, the value in them, and
 * what a trace shows. Each is read and written.
 */
class DeclaredFieldsTest {

    private static final GiccSpec GICC = GiccSpec.standard();

    /** What a trace shows of a value: itself, stars, or nothing. */
    enum Shown {
        CLEAR, MASKED, HIDDEN
    }

    /**
     * One field.
     *
     * @param wire the bytes in hex, in a field of variable length with its prefix; in a subfield the data only.
     */
    record Case<S, T>(FieldKey<S, T> key, String wire, T value, Shown shown) {

        int number() {
            return ((NumericFieldId) key.id()).number();
        }

        MessageBuilder<S> in(MessageBuilder<S> message) {
            return message.withField(key, value);
        }

        void assertShown(ParseResult<?> result, byte[] bytes, int... path) {
            String displayed = Samples.displayed(result, bytes, path);
            switch (shown) {
                case CLEAR -> assertThat(displayed).isEqualTo(value instanceof byte[] octets
                        ? Samples.hex(octets).toUpperCase(Locale.ROOT) : value.toString());
                case MASKED -> assertThat(displayed).matches("\\*+");
                case HIDDEN -> assertThat(displayed).isEqualTo("[hidden]");
                default -> throw new AssertionError(shown);
            }
        }

        @Override
        public String toString() {
            return number() + " " + wire;
        }
    }

    private static <S, T> Case<S, T> row(FieldKey<S, T> key, String wire, T value, Shown shown) {
        return new Case<>(key, wire, value, shown);
    }

    private static <S> Case<S, byte[]> bytes(FieldKey<S, byte[]> key, String wire, Shown shown) {
        return new Case<>(key, wire, Samples.hex(wire), shown);
    }

    // --- the fields of the message ------------------------------------------------------------------------

    /** All but 2, which has its own mask and {@link PanMaskTest}, and 55, 57, 60 and 97, which are nested. */
    static List<Case<GiccSpec, ?>> fields() {
        return List.of(
                row(GiccSpec.PROCESSING_CODE, "012345", "012345", CLEAR),
                row(GiccSpec.TRANSACTION_AMOUNT, "012345678901", "012345678901", CLEAR),
                row(GiccSpec.STAN, "654321", "654321", CLEAR),
                row(GiccSpec.LOCAL_TIME, "235958", "235958", CLEAR),
                row(GiccSpec.LOCAL_DATE, "1231", "1231", CLEAR),
                row(GiccSpec.EXPIRY_DATE, "3012", "3012", MASKED),
                row(GiccSpec.SETTLEMENT_DATE, "0102", "0102", CLEAR),
                row(GiccSpec.CAPTURE_REFERENCE, "0007", "0007", CLEAR),
                row(GiccSpec.POS_ENTRY_MODE, "0071", "071", CLEAR),
                row(GiccSpec.CARD_SEQUENCE_NUMBER, "0002", "002", CLEAR),
                row(GiccSpec.POS_CONDITION_CODE, "59", "59", CLEAR),
                row(GiccSpec.PIN_CAPTURE_CODE, "12", "12", CLEAR),
                row(GiccSpec.ACQUIRING_INSTITUTION_ID, "F0F6" + "12345678901F", "12345678901", CLEAR),
                row(GiccSpec.TRACK2, "F0F8" + "12345678D301220F", "12345678D301220", HIDDEN),
                row(GiccSpec.RETRIEVAL_REFERENCE_NUMBER, "F1F2F3F4F5F6F7F8F9F0C1C2", "1234567890AB", CLEAR),
                row(GiccSpec.AUTHORIZATION_CODE, "C1F1F2F3F440", "A1234 ", CLEAR),
                row(GiccSpec.RESPONSE_CODE, "F9F1", "91", CLEAR),
                row(GiccSpec.TERMINAL_ID, "F1F2F3F4F5F6F7F8", "12345678", CLEAR),
                row(GiccSpec.CARD_ACCEPTOR_ID, "C1C2C3F1F2F3F4F5F6F7F8F9F0F1F2", "ABC123456789012", CLEAR),
                row(GiccSpec.CARD_ACCEPTOR_NAME_LOCATION, "F0F4" + "E2C8D6D7", "SHOP", CLEAR),
                // the only text in ASCII; its length is in EBCDIC like the others
                row(GiccSpec.ADDITIONAL_RESPONSE_DATA, "F0F2" + "4F4B", "OK", CLEAR),
                row(GiccSpec.CCTI_ID, "F0F0F2" + "F0F1", "01", CLEAR),
                row(GiccSpec.CURRENCY_CODE, "0978", "978", CLEAR),
                bytes(GiccSpec.PIN_BLOCK, "1122334455667788", HIDDEN),
                row(GiccSpec.SECURITY_CONTROL, "1234567890123456", "1234567890123456", CLEAR),
                row(GiccSpec.ADDITIONAL_AMOUNTS, "F0F2F0" + "F0F0F4F0F9F7F8C3F0F0F0F0F0F0F0F0F1F0F0F0",
                        "0040978C000000001000", CLEAR),
                row(GiccSpec.AUTHORIZATION_IDENTIFIER, "F0F0F6" + "C1C2C3F1F2F3", "ABC123", CLEAR),
                row(GiccSpec.TRANSACTION_STAMP, "F0F0F3" + "D4C3C3", "MCC", CLEAR),
                row(GiccSpec.MESSAGE_FORMAT_VERSION, "040300", "040300", CLEAR),
                bytes(GiccSpec.MAC_64, "A1A2A3A4A5A6A7A8", CLEAR),
                row(GiccSpec.SETTLEMENT_CODE, "02", "2", CLEAR),
                row(GiccSpec.CREDITS_NUMBER, "1234567890", "1234567890", CLEAR),
                row(GiccSpec.CREDIT_REVERSALS_NUMBER, "1234567891", "1234567891", CLEAR),
                row(GiccSpec.DEBITS_NUMBER, "1234567892", "1234567892", CLEAR),
                row(GiccSpec.DEBIT_REVERSALS_NUMBER, "1234567893", "1234567893", CLEAR),
                row(GiccSpec.CREDITS_AMOUNT, "0000000000000086", "0000000000000086", CLEAR),
                row(GiccSpec.CREDIT_REVERSALS_AMOUNT, "0000000000000087", "0000000000000087", CLEAR),
                row(GiccSpec.DEBITS_AMOUNT, "0000000000000088", "0000000000000088", CLEAR),
                row(GiccSpec.DEBIT_REVERSALS_AMOUNT, "0000000000000089", "0000000000000089", CLEAR),
                row(GiccSpec.ENCRYPTION_DATA, "F0F0F0F3" + "010203", Samples.hex("010203"), MASKED),
                bytes(GiccSpec.MAC_128, "B1B2B3B4B5B6B7B8", CLEAR));
    }

    @ParameterizedTest
    @MethodSource("fields")
    <T> void test_field_ofTheMessage_isReadAndWritten(Case<GiccSpec, T> field) {
        String wire = Samples.message(field.wire(), field.number());
        byte[] bytes = Samples.hex(wire);

        assertThat(Samples.text(Samples.parsed(GICC, wire).get(field.key()).get()))
                .isEqualTo(Samples.text(field.value()));
        assertThat(Samples.written(GICC.serialize(field.in(GICC.message("0800")).build())))
                .isEqualToIgnoringCase(wire);
        field.assertShown(GICC.parse(PacqBuf.wrap(bytes)), bytes, field.number());
    }

    @Test
    void test_fields_areThe46OfTheSpecificationAndEachHasOneKey() {
        List<Integer> numbers = List.of(2, 3, 4, 11, 12, 13, 14, 15, 17, 22, 23, 25, 26, 32, 35, 37, 38, 39, 41, 42, 43,
                44, 46, 49, 52, 53, 54, 55, 57, 59, 60, 61, 63, 64, 66, 74, 75, 76, 77, 86, 87, 88, 89, 97, 110, 128);

        assertThat(numbers).hasSize(46);
        assertThat(GICC.fieldNumbers()).containsExactlyElementsOf(numbers);
        assertThat(keyNumbers(GiccSpec.class)).containsExactlyElementsOf(numbers);
        assertThat(Stream.concat(numbersOf(fields()), Stream.of(2, 55, 57, 60, 97)).sorted())
                .containsExactlyElementsOf(numbers);
    }

    private static Stream<Integer> numbersOf(Collection<? extends Case<?, ?>> cases) {
        return cases.stream().map(Case::number);
    }

    /** Returns the numbers of the public keys of a class, ascending. */
    private static List<Integer> keyNumbers(Class<?> type) {
        return Arrays.stream(type.getFields())
                .filter(field -> Modifier.isStatic(field.getModifiers()) && field.getType() == FieldKey.class)
                .map(field -> {
                    try {
                        return ((NumericFieldId) ((FieldKey<?, ?>) field.get(null)).id()).number();
                    } catch (IllegalAccessException e) {
                        throw new AssertionError(e);
                    }
                })
                .sorted()
                .toList();
    }

    // --- subfields ----------------------------------------------------------------------------------------

    static List<Case<ChipData, ?>> chipData() {
        return List.of(
                bytes(ChipData.APPLICATION_CRYPTOGRAM, "1122334455667788", MASKED),
                bytes(ChipData.CRYPTOGRAM_INFORMATION_DATA, "80", CLEAR),
                bytes(ChipData.ISSUER_APPLICATION_DATA, "0110A00003220000", CLEAR),
                bytes(ChipData.UNPREDICTABLE_NUMBER, "DEADBEEF", CLEAR),
                bytes(ChipData.APPLICATION_TRANSACTION_COUNTER, "0042", CLEAR),
                bytes(ChipData.TERMINAL_VERIFICATION_RESULTS, "0000008000", CLEAR),
                bytes(ChipData.TRANSACTION_DATE, "301231", CLEAR),
                bytes(ChipData.TRANSACTION_TYPE, "00", CLEAR),
                bytes(ChipData.TRANSACTION_AMOUNT, "000000012300", CLEAR),
                bytes(ChipData.TRANSACTION_CURRENCY_CODE, "0978", CLEAR),
                bytes(ChipData.APPLICATION_INTERCHANGE_PROFILE, "1980", CLEAR),
                bytes(ChipData.TERMINAL_COUNTRY_CODE, "0276", CLEAR),
                bytes(ChipData.AMOUNT_OTHER, "000000000000", CLEAR),
                bytes(ChipData.TERMINAL_CAPABILITIES, "E0B8C8", CLEAR),
                bytes(ChipData.CVM_RESULTS, "020300", CLEAR),
                bytes(ChipData.TERMINAL_TYPE, "22", CLEAR),
                bytes(ChipData.IFD_SERIAL_NUMBER, "3132333435363738", CLEAR),
                bytes(ChipData.TRANSACTION_CATEGORY_CODE, "52", CLEAR),
                bytes(ChipData.DEDICATED_FILE_NAME, "A0000000041010", CLEAR),
                bytes(ChipData.TERMINAL_APPLICATION_VERSION_NUMBER, "0002", CLEAR),
                bytes(ChipData.TRANSACTION_SEQUENCE_COUNTER, "00000042", CLEAR),
                bytes(ChipData.ISSUER_SCRIPT_RESULTS, "2000000000", CLEAR),
                bytes(ChipData.ADDITIONAL_TERMINAL_CAPABILITIES, "6000F0A001", CLEAR),
                bytes(ChipData.ERROR_DETECTION, "000102030405060708090A0B0C0D0E", CLEAR),
                bytes(ChipData.CUSTOMER_EXCLUSIVE_DATA, "0102", MASKED),
                bytes(ChipData.FORM_FACTOR_INDICATOR, "20700000", MASKED),
                bytes(ChipData.APPLICATION_USAGE_CONTROL, "FF00", CLEAR),
                bytes(ChipData.APPLICATION_VERSION_NUMBER, "0002", CLEAR),
                bytes(ChipData.TRANSACTION_TIME, "235958", CLEAR),
                bytes(ChipData.PRODUCT_IDENTIFICATION_INFORMATION, "0102030405", CLEAR),
                bytes(ChipData.SPECIFIC_TERMINAL_CAPABILITIES, "0100", CLEAR),
                bytes(ChipData.PAYMENT_ACCOUNT_REFERENCE,
                        "3530303143594B3837533041425A4435545257353042325A3144414638", CLEAR),
                bytes(ChipData.ISSUER_AUTHENTICATION_DATA, "11223344556677883030", CLEAR),
                bytes(ChipData.ISSUER_SCRIPT_TEMPLATE_1, "860784240000021122", MASKED),
                bytes(ChipData.ISSUER_SCRIPT_TEMPLATE_2, "860784240000023344", MASKED),
                bytes(ChipData.ISSUER_AUTHORIZATION_RESPONSE_CODE, "3030", CLEAR),
                row(ChipData.MESSAGE_CONTROL, "F0F1", "01", CLEAR));
    }

    /** All but 34, 47 and 52, which are nested. */
    static List<Case<AdditionalData, ?>> additionalData() {
        return List.of(
                row(AdditionalData.CVV2, "F1F2F340", "123 ", HIDDEN),
                row(AdditionalData.ADDRESS_VERIFICATION_REQUEST, "F1F2F3F4F540C1", "12345 A", MASKED),
                row(AdditionalData.ADDRESS_VERIFICATION_RESULT, "F1E8", "1Y", CLEAR),
                row(AdditionalData.ADDITIONAL_MERCHANT_DATA, "D6D9C4C5D9", "ORDER", CLEAR),
                row(AdditionalData.ADDITIONAL_CARDHOLDER_DATA, "D1C1D5C5", "JANE", MASKED),
                row(AdditionalData.DYNAMIC_CURRENCY_CONVERSION, "F1F8F4F0", "1840", CLEAR),
                row(AdditionalData.ECOMMERCE_INDICATOR, "F0F7", "07", CLEAR),
                row(AdditionalData.STANDING_ORDER_INDICATOR, "F0F2", "02", CLEAR),
                row(AdditionalData.UNATTENDED_TERMINAL_TYPE, "F0F3", "03", CLEAR),
                row(AdditionalData.INSTALLMENT_PAYMENT_DATA, "F0F1F2", "012", CLEAR),
                row(AdditionalData.PARTIAL_APPROVAL_INDICATOR, "F1", "1", CLEAR),
                row(AdditionalData.SUSPECTED_FRAUD_INDICATOR, "F0", "0", CLEAR),
                row(AdditionalData.WALLET_PROGRAM_DATA, "F1F0F3", "103", CLEAR),
                row(AdditionalData.MASTERPASS_ENABLED_FLAG, "F1", "1", CLEAR),
                row(AdditionalData.INDUSTRY_INDICATOR, "F0F4", "04", CLEAR),
                bytes(AdditionalData.DUPLICATE_DATA, "00FF80", MASKED),
                row(AdditionalData.FUNDING_PAN_LAST_DIGITS, "F4F3F2F1", "4321", CLEAR),
                bytes(AdditionalData.XID, "000102030405060708090A0B0C0D0E0F10111213", MASKED),
                bytes(AdditionalData.CAVV, "100102030405060708090A0B0C0D0E0F10111213", MASKED),
                row(AdditionalData.UCAF, "D1C1F0", "JA0", MASKED),
                row(AdditionalData.AMEX_ADDITIONAL_DATA_NATIONAL, "C1E7C3D7", "AXCP", MASKED),
                bytes(AdditionalData.AMEX_PRIVATE_DATA, "C1E70102", MASKED),
                row(AdditionalData.AMEX_VERIFICATION_DATA, "C1E7C1C4", "AXAD", MASKED),
                row(AdditionalData.MASTERCARD_ASSIGNED_ID, "F1F2F3C1C2C3", "123ABC", CLEAR),
                bytes(AdditionalData.DINERS_DISCOVER_CAVV, "200102030405060708090A0B0C0D0E0F10111213", MASKED),
                row(AdditionalData.VISA_RECIPIENT_DATA, "F1F9F8F0", "1980", MASKED));
    }

    static List<Case<AdditionalClearingData, ?>> clearingData() {
        return List.of(
                row(AdditionalClearingData.MERCHANT_STREET, "D4C1C9D540F1", "MAIN 1", CLEAR),
                row(AdditionalClearingData.MERCHANT_POSTCODE, "F1F0F1F1F5", "10115", CLEAR),
                row(AdditionalClearingData.MERCHANT_STATE, "C2C5", "BE", CLEAR),
                row(AdditionalClearingData.MERCHANT_TELEPHONE, "F0F3F0", "030", CLEAR));
    }

    static List<Case<DigitalWalletData, ?>> walletData() {
        return List.of(
                row(DigitalWalletData.WALLET_PROGRAM, "F1F0F3", "103", CLEAR),
                row(DigitalWalletData.ADDITIONAL_AUTHENTICATION_METHOD, "F0F1", "01", CLEAR),
                row(DigitalWalletData.ADDITIONAL_AUTHENTICATION_REASON, "F0F2", "02", CLEAR),
                row(DigitalWalletData.AGENT_ID, "F1F2F3F4F5", "12345", CLEAR));
    }

    static List<Case<PointOfServiceData, ?>> placeData() {
        return List.of(
                row(PointOfServiceData.OPERATING_ENVIRONMENT, "F4", "4", CLEAR),
                row(PointOfServiceData.CARDHOLDER_PRESENCE, "F5", "5", CLEAR));
    }

    @ParameterizedTest
    @MethodSource("chipData")
    <T> void test_subfield_ofChipData_isReadAndWritten(Case<ChipData, T> subfield) {
        assertSubfield(GiccSpec.CHIP_DATA, ChipData.marker(), subfield);
    }

    @ParameterizedTest
    @MethodSource("additionalData")
    <T> void test_subfield_ofAdditionalData_isReadAndWritten(Case<AdditionalData, T> subfield) {
        assertSubfield(GiccSpec.ADDITIONAL_DATA, AdditionalData.marker(), subfield);
    }

    @ParameterizedTest
    @MethodSource("clearingData")
    <T> void test_subfield_ofClearingData_isReadAndWritten(Case<AdditionalClearingData, T> subfield) {
        assertNested(AdditionalData.ADDITIONAL_CLEARING_DATA, AdditionalClearingData.marker(), subfield);
    }

    @ParameterizedTest
    @MethodSource("walletData")
    <T> void test_subfield_ofWalletData_isReadAndWritten(Case<DigitalWalletData, T> subfield) {
        assertNested(AdditionalData.DIGITAL_WALLET_DATA, DigitalWalletData.marker(), subfield);
    }

    @ParameterizedTest
    @MethodSource("placeData")
    <T> void test_subfield_ofPlaceData_isReadAndWritten(Case<PointOfServiceData, T> subfield) {
        assertNested(AdditionalData.POINT_OF_SERVICE_DATA, PointOfServiceData.marker(), subfield);
    }

    private static <S, T> void assertSubfield(FieldKey<GiccSpec, Message<S>> field, S marker, Case<S, T> subfield) {
        int number = ((NumericFieldId) field.id()).number();
        String content = Samples.subfield(subfield.number(), subfield.wire());
        String wire = Samples.message(Samples.ebcdic(threeDigits(content)) + content, number);
        byte[] bytes = Samples.hex(wire);

        Message<S> read = Samples.parsed(GICC, wire).get(field).get();

        assertThat(Samples.text(read.get(subfield.key()).get())).isEqualTo(Samples.text(subfield.value()));
        assertThat(Samples.written(GICC.serialize(GICC.message("0800")
                .withField(field, subfield.in(MessageBuilder.forSpec(marker)).build()).build())))
                .isEqualToIgnoringCase(wire);
        subfield.assertShown(GICC.parse(PacqBuf.wrap(bytes)), bytes, number, subfield.number());
    }

    private static <C, T> void assertNested(FieldKey<AdditionalData, Message<C>> outer, C marker, Case<C, T> subfield) {
        int outerNumber = ((NumericFieldId) outer.id()).number();
        String content = Samples.subfield(outerNumber, Samples.subfield(subfield.number(), subfield.wire()));
        String wire = Samples.message(Samples.ebcdic(threeDigits(content)) + content, 60);
        byte[] bytes = Samples.hex(wire);

        Message<C> read = Samples.parsed(GICC, wire).get(GiccSpec.ADDITIONAL_DATA).get().get(outer).get();

        assertThat(Samples.text(read.get(subfield.key()).get())).isEqualTo(Samples.text(subfield.value()));
        Message<AdditionalData> additional = MessageBuilder.forSpec(AdditionalData.marker())
                .withField(outer, subfield.in(MessageBuilder.forSpec(marker)).build()).build();
        assertThat(Samples.written(GICC.serialize(
                GICC.message("0800").withField(GiccSpec.ADDITIONAL_DATA, additional).build())))
                .isEqualToIgnoringCase(wire);
        subfield.assertShown(GICC.parse(PacqBuf.wrap(bytes)), bytes, 60, outerNumber, subfield.number());
    }

    private static String threeDigits(String contentHex) {
        return String.format(Locale.ROOT, "%03d", contentHex.length() / 2);
    }

    @Test
    void test_subfields_testedAreAllThatHaveAKeyAndADeclaration() {
        assertThat(numbersOf(chipData())).hasSize(37).containsExactlyElementsOf(keyNumbers(ChipData.class));
        assertThat(Stream.concat(numbersOf(additionalData()), Stream.of(34, 47, 52)).sorted())
                .hasSize(29).containsExactlyElementsOf(keyNumbers(AdditionalData.class));
        assertThat(numbersOf(clearingData())).containsExactlyElementsOf(keyNumbers(AdditionalClearingData.class));
        assertThat(numbersOf(walletData())).containsExactlyElementsOf(keyNumbers(DigitalWalletData.class));
        assertThat(numbersOf(placeData())).containsExactlyElementsOf(keyNumbers(PointOfServiceData.class));

        assertThat(declaredNumbers(ChipData.declared().build())).isEqualTo(keyNumbers(ChipData.class));
        assertThat(declaredNumbers(AdditionalData.declared().build())).isEqualTo(keyNumbers(AdditionalData.class));
        assertThat(declaredNumbers(AdditionalClearingData.declared().build()))
                .isEqualTo(keyNumbers(AdditionalClearingData.class));
        assertThat(declaredNumbers(DigitalWalletData.declared().build()))
                .isEqualTo(keyNumbers(DigitalWalletData.class));
        assertThat(declaredNumbers(PointOfServiceData.declared().build()))
                .isEqualTo(keyNumbers(PointOfServiceData.class));
    }

    private static List<Integer> declaredNumbers(GiccSubfieldTable<?> table) {
        return Stream.iterate(0, number -> number + 1).limit(100)
                .filter(number -> table.row(number).name().isDefined()).toList();
    }

    // --- fields with parts --------------------------------------------------------------------------------

    @Test
    void test_securitySequence_longForm_isReadAndWritten() {
        String mac = "000102030405060708090A0B0C0D0E0F";
        String pin = "101112131415161718191A1B1C1D1E1F";
        String identification = "C1C2C3C4C5C600000000000000000000";
        // 8 characters + 1 + 1 + 16 + 16 + 16 = 58 bytes
        String wire = Samples.message("F0F5F8" + "F1F2F3F4F5F6F7F8" + "01" + "02" + mac + pin + identification, 57);
        byte[] bytes = Samples.hex(wire);

        Message<SecuritySequence> read = Samples.parsed(GICC, wire).get(GiccSpec.SECURITY_SEQUENCE).get();

        assertThat(read.get(SecuritySequence.SEQUENCE_NUMBER).get()).isEqualTo("12345678");
        assertThat(read.get(SecuritySequence.GENERATION_NUMBER).get()).containsExactly(1);
        assertThat(read.get(SecuritySequence.VERSION_NUMBER).get()).containsExactly(2);
        assertThat(read.get(SecuritySequence.MAC_RANDOM_VALUE).get()).isEqualTo(Samples.hex(mac));
        assertThat(read.get(SecuritySequence.PIN_RANDOM_VALUE).get()).isEqualTo(Samples.hex(pin));
        assertThat(read.get(SecuritySequence.IDENTIFICATION).get()).isEqualTo(Samples.hex(identification));
        Message<SecuritySequence> built = MessageBuilder.forSpec(SecuritySequence.marker())
                .withField(SecuritySequence.SEQUENCE_NUMBER, "12345678")
                .withField(SecuritySequence.GENERATION_NUMBER, Samples.hex("01"))
                .withField(SecuritySequence.VERSION_NUMBER, Samples.hex("02"))
                .withField(SecuritySequence.MAC_RANDOM_VALUE, Samples.hex(mac))
                .withField(SecuritySequence.PIN_RANDOM_VALUE, Samples.hex(pin))
                .withField(SecuritySequence.IDENTIFICATION, Samples.hex(identification))
                .build();
        assertThat(Samples.written(GICC.serialize(
                GICC.message("0800").withField(GiccSpec.SECURITY_SEQUENCE, built).build())))
                .isEqualToIgnoringCase(wire);
        ParseResult<GiccSpec> result = GICC.parse(PacqBuf.wrap(bytes));
        assertThat(Samples.displayed(result, bytes, 57, 1)).isEqualTo("12345678");
        assertThat(List.of(2, 3, 4, 5, 6))
                .allSatisfy(part -> assertThat(Samples.displayed(result, bytes, 57, part)).matches("\\*+"));
        assertThat(keyNumbers(SecuritySequence.class)).containsExactly(1, 2, 3, 4, 5, 6);
    }

    @Test
    void test_netAmount_isReadAndWritten() {
        String wire = Samples.message("C3" + "1234567890123456", 97);
        byte[] bytes = Samples.hex(wire);

        Message<NetAmount> read = Samples.parsed(GICC, wire).get(GiccSpec.NET_AMOUNT).get();

        assertThat(read.get(NetAmount.SIGN).get()).isEqualTo("C");
        assertThat(read.get(NetAmount.AMOUNT).get()).isEqualTo("1234567890123456");
        assertThat(Samples.written(GICC.serialize(GICC.message("0800")
                .withField(GiccSpec.NET_AMOUNT, MessageBuilder.forSpec(NetAmount.marker())
                        .withField(NetAmount.SIGN, "C")
                        .withField(NetAmount.AMOUNT, "1234567890123456").build())
                .build()))).isEqualToIgnoringCase(wire);
        ParseResult<GiccSpec> result = GICC.parse(PacqBuf.wrap(bytes));
        assertThat(Samples.displayed(result, bytes, 97, 1)).isEqualTo("C");
        assertThat(Samples.displayed(result, bytes, 97, 2)).isEqualTo("1234567890123456");
        assertThat(keyNumbers(NetAmount.class)).containsExactly(1, 2);
    }
}
