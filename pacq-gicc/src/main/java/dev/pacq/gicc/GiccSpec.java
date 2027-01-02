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

import cz.gil.outcome.Outcome;
import dev.pacq.core.FieldId;
import dev.pacq.core.FieldKey;
import dev.pacq.core.Message;
import dev.pacq.core.MessageBuilder;
import dev.pacq.core.NumericFieldId;
import dev.pacq.core.PacqBuf;
import dev.pacq.core.ParseResult;
import dev.pacq.core.layer.Layers;
import dev.pacq.core.sensitivity.FieldSensitivity;
import dev.pacq.iso8583.BcdField;
import dev.pacq.iso8583.BinaryField;
import dev.pacq.iso8583.FieldForm;
import dev.pacq.iso8583.FieldTable;
import dev.pacq.iso8583.LengthEncoding;
import dev.pacq.iso8583.MessageTypeEncoding;
import dev.pacq.iso8583.NestedField;
import dev.pacq.iso8583.TextField;
import io.vavr.control.Option;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Objects;
import java.util.Set;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.function.Consumer;

/**
 * Messages of GICC 4.3e, the German ISO 8583 dialect for card authorisation at the point of sale. The class has a key
 * for each of its 46 fields (BMPs) and is the marker of these keys.
 *
 * <pre>{@code
 * GiccSpec gicc = GiccSpec.standard();
 *
 * ParseResult<GiccSpec> result = gicc.parse(PacqBuf.wrap(received));
 * Option<String> indicator = result.message()
 *         .flatMap(message -> message.get(GiccSpec.ADDITIONAL_DATA))
 *         .flatMap(data -> data.get(AdditionalData.ECOMMERCE_INDICATOR));
 *
 * Outcome<byte[]> bytes = gicc.serialize(gicc.message("0800").withField(GiccSpec.STAN, "000001").build());
 * }</pre>
 *
 * <p><strong>Your own fields.</strong> What a partner adds to GICC is declared with {@link #extend()}: fields of the
 * message and subfields of BMP 55 and 60. The fields and subfields of 4.3e cannot be changed or left out.
 *
 * <p><strong>Nested fields.</strong> BMP 55 ({@link ChipData}), 57 ({@link SecuritySequence}), 60
 * ({@link AdditionalData}) and 97 ({@link NetAmount}) are messages in the message. BMP 55 has the EMV data under
 * subfield numbers, not in BER-TLV. A content of 55, 57 or 60 that cannot be read does not fail the message: its bytes
 * are under {@link NestedField#UNREADABLE}, they are not displayed, and they are written back.
 *
 * <p><strong>Not broken down.</strong> The terminal configuration in the subfields 61 to 95 of BMP 55 and the private
 * subfields of BMP 60 are masked bytes, and BMP 110 is one {@code byte[]}. BMP 43, 54 and 61 are one text each,
 * though the specification gives parts in them.
 *
 * <p><strong>Not checked.</strong> Which fields a message type must have, allowed values, and the exact lengths that
 * the specification gives for a variable field, such as 2 characters in BMP 46. MAC and PIN are not computed or
 * verified: BMP 52, 64 and 128 are bytes.
 *
 * <p><strong>Code page.</strong> The texts are EBCDIC in IBM1047; the specification does not say which EBCDIC.
 * {@link #withCharset(Charset)} takes another one. BMP 44 is always US-ASCII. Lengths and subfield numbers are EBCDIC
 * digits in any case. The EBCDIC code pages of Java can be in the module {@code jdk.charsets}, so a runtime image made
 * with {@code jlink} has to include it.
 *
 * <p><strong>Sensitivity.</strong> Of the card number (BMP 2) a trace shows the first 6 and the last 4 digits, of one
 * up to 10 digits only the last 4. The other digits are zeros, as with {@code SensitivityMasks.pan()}, so the number
 * displayed looks like a card number and is not the real one. Track 2 (BMP 35), the PIN block (BMP 52) and the CVV2
 * are hidden. The expiry date (BMP 14) and BMP 110 are masked, also everything that is not declared; for the
 * subfields see the classes of the nested fields. Masking goes by field number: in a message with a wrong bitmap or
 * length, card data can be read as another field and displayed.
 *
 * <h2>Thread Safety</h2>
 * <p>Immutable — safe for concurrent use. The {@link Builder} is not.</p>
 */
public final class GiccSpec {

    /** BMP 2: card number, up to 19 digits; displayed with the first 6 and the last 4, up to 10 digits the last 4. */
    public static final FieldKey<GiccSpec, String> PAN = FieldKey.of(2);

    /** BMP 3: processing code, 6 digits. */
    public static final FieldKey<GiccSpec, String> PROCESSING_CODE = FieldKey.of(3);

    /** BMP 4: amount of the transaction, 12 digits. */
    public static final FieldKey<GiccSpec, String> TRANSACTION_AMOUNT = FieldKey.of(4);

    /** BMP 11: trace number of the message (STAN), 6 digits. */
    public static final FieldKey<GiccSpec, String> STAN = FieldKey.of(11);

    /** BMP 12: local time, hhmmss. */
    public static final FieldKey<GiccSpec, String> LOCAL_TIME = FieldKey.of(12);

    /** BMP 13: local date, MMDD. */
    public static final FieldKey<GiccSpec, String> LOCAL_DATE = FieldKey.of(13);

    /** BMP 14: expiry date of the card, YYMM; masked. */
    public static final FieldKey<GiccSpec, String> EXPIRY_DATE = FieldKey.of(14);

    /** BMP 15: settlement date, MMDD. */
    public static final FieldKey<GiccSpec, String> SETTLEMENT_DATE = FieldKey.of(15);

    /** BMP 17: capture reference, 4 digits. */
    public static final FieldKey<GiccSpec, String> CAPTURE_REFERENCE = FieldKey.of(17);

    /** BMP 22: how the card was read and what the terminal can do, 3 digits. */
    public static final FieldKey<GiccSpec, String> POS_ENTRY_MODE = FieldKey.of(22);

    /** BMP 23: sequence number of the card, 3 digits. */
    public static final FieldKey<GiccSpec, String> CARD_SEQUENCE_NUMBER = FieldKey.of(23);

    /** BMP 25: condition code of the transaction, 2 digits. */
    public static final FieldKey<GiccSpec, String> POS_CONDITION_CODE = FieldKey.of(25);

    /** BMP 26: number of PIN digits the terminal takes, 2 digits. */
    public static final FieldKey<GiccSpec, String> PIN_CAPTURE_CODE = FieldKey.of(26);

    /** BMP 32: network provider, up to 11 digits. */
    public static final FieldKey<GiccSpec, String> ACQUIRING_INSTITUTION_ID = FieldKey.of(32);

    /** BMP 35: track 2, up to 37 digits with the separator {@code D}; hidden. */
    public static final FieldKey<GiccSpec, String> TRACK2 = FieldKey.of(35);

    /** BMP 37: reference to the original transaction, 12 characters. */
    public static final FieldKey<GiccSpec, String> RETRIEVAL_REFERENCE_NUMBER = FieldKey.of(37);

    /** BMP 38: authorisation code, 6 characters. */
    public static final FieldKey<GiccSpec, String> AUTHORIZATION_CODE = FieldKey.of(38);

    /** BMP 39: response code, 2 characters. */
    public static final FieldKey<GiccSpec, String> RESPONSE_CODE = FieldKey.of(39);

    /** BMP 41: terminal ID, 8 characters. */
    public static final FieldKey<GiccSpec, String> TERMINAL_ID = FieldKey.of(41);

    /** BMP 42: merchant ID, 15 characters. */
    public static final FieldKey<GiccSpec, String> CARD_ACCEPTOR_ID = FieldKey.of(42);

    /** BMP 43: name, city and country of the merchant as one text, up to 99 characters. */
    public static final FieldKey<GiccSpec, String> CARD_ACCEPTOR_NAME_LOCATION = FieldKey.of(43);

    /**
     * BMP 44: text of the host for the receipt or the display, up to 99 characters. The only field in US-ASCII. The
     * specification means the German variant of ASCII, in which some national letters take the place of brackets
     * and other characters; they are not translated.
     */
    public static final FieldKey<GiccSpec, String> ADDITIONAL_RESPONSE_DATA = FieldKey.of(44);

    /** BMP 46: kind of card and its processor (CCTI ID), 2 characters in the specification. */
    public static final FieldKey<GiccSpec, String> CCTI_ID = FieldKey.of(46);

    /** BMP 49: numeric currency code, 3 digits. */
    public static final FieldKey<GiccSpec, String> CURRENCY_CODE = FieldKey.of(49);

    /** BMP 52: encrypted PIN block, 8 bytes; hidden. */
    public static final FieldKey<GiccSpec, byte[]> PIN_BLOCK = FieldKey.of(52);

    /** BMP 53: how the PIN and the MAC are made, 16 digits. */
    public static final FieldKey<GiccSpec, String> SECURITY_CONTROL = FieldKey.of(53);

    /** BMP 54: additional amounts as one text, up to 120 characters, 20 for an amount. */
    public static final FieldKey<GiccSpec, String> ADDITIONAL_AMOUNTS = FieldKey.of(54);

    /** BMP 55: chip data. */
    public static final FieldKey<GiccSpec, Message<ChipData>> CHIP_DATA = FieldKey.of(55);

    /** BMP 57: sequence and generation number. */
    public static final FieldKey<GiccSpec, Message<SecuritySequence>> SECURITY_SEQUENCE = FieldKey.of(57);

    /** BMP 59: additional authorisation code for the receipt, 6 characters in the specification. */
    public static final FieldKey<GiccSpec, String> AUTHORIZATION_IDENTIFIER = FieldKey.of(59);

    /** BMP 60: additional data. */
    public static final FieldKey<GiccSpec, Message<AdditionalData>> ADDITIONAL_DATA = FieldKey.of(60);

    /** BMP 61: reference data of the card scheme as one text, up to 999 characters. */
    public static final FieldKey<GiccSpec, String> TRANSACTION_STAMP = FieldKey.of(61);

    /** BMP 63: version of the message format, 6 digits. */
    public static final FieldKey<GiccSpec, String> MESSAGE_FORMAT_VERSION = FieldKey.of(63);

    /** BMP 64: MAC of a message without a secondary bitmap, 8 bytes. */
    public static final FieldKey<GiccSpec, byte[]> MAC_64 = FieldKey.of(64);

    /** BMP 66: result of the reconciliation, 1 digit. */
    public static final FieldKey<GiccSpec, String> SETTLEMENT_CODE = FieldKey.of(66);

    /** BMP 74: number of credits, 10 digits. */
    public static final FieldKey<GiccSpec, String> CREDITS_NUMBER = FieldKey.of(74);

    /** BMP 75: number of reversed credits, 10 digits. */
    public static final FieldKey<GiccSpec, String> CREDIT_REVERSALS_NUMBER = FieldKey.of(75);

    /** BMP 76: number of debits, 10 digits. */
    public static final FieldKey<GiccSpec, String> DEBITS_NUMBER = FieldKey.of(76);

    /** BMP 77: number of reversed debits, 10 digits. */
    public static final FieldKey<GiccSpec, String> DEBIT_REVERSALS_NUMBER = FieldKey.of(77);

    /** BMP 86: sum of credits, 16 digits. */
    public static final FieldKey<GiccSpec, String> CREDITS_AMOUNT = FieldKey.of(86);

    /** BMP 87: sum of reversed credits, 16 digits. */
    public static final FieldKey<GiccSpec, String> CREDIT_REVERSALS_AMOUNT = FieldKey.of(87);

    /** BMP 88: sum of debits, 16 digits. */
    public static final FieldKey<GiccSpec, String> DEBITS_AMOUNT = FieldKey.of(88);

    /** BMP 89: sum of reversed debits, 16 digits. */
    public static final FieldKey<GiccSpec, String> DEBIT_REVERSALS_AMOUNT = FieldKey.of(89);

    /** BMP 97: net settlement amount with its sign. */
    public static final FieldKey<GiccSpec, Message<NetAmount>> NET_AMOUNT = FieldKey.of(97);

    /** BMP 110: data of the AES encryption, up to 9999 bytes; masked. */
    public static final FieldKey<GiccSpec, byte[]> ENCRYPTION_DATA = FieldKey.of(110);

    /** BMP 128: MAC of a message with a secondary bitmap, 8 bytes. */
    public static final FieldKey<GiccSpec, byte[]> MAC_128 = FieldKey.of(128);

    private static final int FIRST_NUMBER = 2;
    private static final int LAST_NUMBER = 128;

    /** The numbers that 4.3e has. ASCII, because a code page that the runtime lacks must not fail this class. */
    private static final Set<Integer> STANDARD_NUMBERS = Set.copyOf(standardRows(
            ChipData.declared().build(), AdditionalData.declared().build(), StandardCharsets.US_ASCII).keySet());

    private final GiccSubfieldTable<ChipData> chipData;
    private final GiccSubfieldTable<AdditionalData> additionalData;
    private final SortedMap<Integer, Row> added;
    private final FieldTable<GiccSpec> table;

    private GiccSpec(GiccSubfieldTable<ChipData> chipData, GiccSubfieldTable<AdditionalData> additionalData,
                     SortedMap<Integer, Row> added, Charset charset) {
        this.chipData = chipData;
        this.additionalData = additionalData;
        this.added = added;
        SortedMap<Integer, Row> rows = standardRows(chipData, additionalData, charset);
        rows.putAll(added);
        FieldTable.Builder<GiccSpec> builder = FieldTable.builder(this)
                .messageType(MessageTypeEncoding.BCD)
                .lengthPrefixes(LengthEncoding.EBCDIC)
                .charset(charset);
        rows.forEach((number, row) -> builder.field(number, row.name(), row.form()).censor(row.sensitivity()));
        this.table = builder.build();
    }

    /** One field of the message. */
    private record Row(String name, FieldForm<?> form, FieldSensitivity sensitivity) {
    }

    /** Collects the fields of 4.3e; the compiler checks each form against the key. */
    private static final class Rows {

        private final SortedMap<Integer, Row> byNumber = new TreeMap<>();

        <T> Rows shown(FieldKey<GiccSpec, T> key, String name, FieldForm<T> form) {
            return add(key, name, form, FieldSensitivity.none());
        }

        <T> Rows add(FieldKey<GiccSpec, T> key, String name, FieldForm<T> form, FieldSensitivity sensitivity) {
            byNumber.put(((NumericFieldId) key.id()).number(), new Row(name, form, sensitivity));
            return this;
        }
    }

    private static SortedMap<Integer, Row> standardRows(
            GiccSubfieldTable<ChipData> chipData, GiccSubfieldTable<AdditionalData> additionalData, Charset charset) {
        GiccSubfieldTable<ChipData> chip = chipData.withCharset(charset);
        GiccSubfieldTable<AdditionalData> additional = additionalData.withCharset(charset);
        return new Rows()
                .add(PAN, "PAN", BcdField.variable(2, 19), FieldSensitivity.custom(PanMask::mask))
                .shown(PROCESSING_CODE, "Processing code", BcdField.fixed(6))
                .shown(TRANSACTION_AMOUNT, "Transaction amount", BcdField.fixed(12))
                .shown(STAN, "STAN", BcdField.fixed(6))
                .shown(LOCAL_TIME, "Local time", BcdField.fixed(6))
                .shown(LOCAL_DATE, "Local date", BcdField.fixed(4))
                .add(EXPIRY_DATE, "Expiry date", BcdField.fixed(4), FieldSensitivity.masked())
                .shown(SETTLEMENT_DATE, "Settlement date", BcdField.fixed(4))
                .shown(CAPTURE_REFERENCE, "Capture reference", BcdField.fixed(4))
                .shown(POS_ENTRY_MODE, "POS entry mode", BcdField.fixed(3))
                .shown(CARD_SEQUENCE_NUMBER, "Card sequence number", BcdField.fixed(3))
                .shown(POS_CONDITION_CODE, "POS condition code", BcdField.fixed(2))
                .shown(PIN_CAPTURE_CODE, "PIN capture code", BcdField.fixed(2))
                .shown(ACQUIRING_INSTITUTION_ID, "Acquiring institution ID", BcdField.variable(2, 11))
                .add(TRACK2, "Track 2", BcdField.track2(2, 37), FieldSensitivity.hidden())
                .shown(RETRIEVAL_REFERENCE_NUMBER, "Retrieval reference number", TextField.fixed(12))
                .shown(AUTHORIZATION_CODE, "Authorization code", TextField.fixed(6))
                .shown(RESPONSE_CODE, "Response code", TextField.fixed(2))
                .shown(TERMINAL_ID, "Terminal ID", TextField.fixed(8))
                .shown(CARD_ACCEPTOR_ID, "Card acceptor ID", TextField.fixed(15))
                .shown(CARD_ACCEPTOR_NAME_LOCATION, "Card acceptor name and location", TextField.variable(2, 99))
                .shown(ADDITIONAL_RESPONSE_DATA, "Additional response data",
                        TextField.variable(2, 99).charset(StandardCharsets.US_ASCII))
                .shown(CCTI_ID, "CCTI ID", TextField.variable(3, 999))
                .shown(CURRENCY_CODE, "Currency code", BcdField.fixed(3))
                .add(PIN_BLOCK, "PIN block", BinaryField.fixed(8), FieldSensitivity.hidden())
                .shown(SECURITY_CONTROL, "Security control", BcdField.fixed(16))
                .shown(ADDITIONAL_AMOUNTS, "Additional amounts", TextField.variable(3, 120))
                .shown(CHIP_DATA, "Chip data",
                        NestedField.variable(3, 999, chip::childSpec, chip::childSpec).keepUnreadable())
                .shown(SECURITY_SEQUENCE, "Security sequence", NestedField.<SecuritySequence>variable(3, 999,
                        content -> SecuritySequence.childSpec(content, charset),
                        message -> SecuritySequence.childSpec(message, charset)).keepUnreadable())
                .shown(AUTHORIZATION_IDENTIFIER, "Authorization identifier", TextField.variable(3, 999))
                .shown(ADDITIONAL_DATA, "Additional data",
                        NestedField.variable(3, 999, additional::childSpec, additional::childSpec).keepUnreadable())
                .shown(TRANSACTION_STAMP, "Transaction stamp", TextField.variable(3, 999))
                .shown(MESSAGE_FORMAT_VERSION, "Message format version", BcdField.fixed(6))
                .shown(MAC_64, "MAC", BinaryField.fixed(8))
                .shown(SETTLEMENT_CODE, "Settlement code", BcdField.fixed(1))
                .shown(CREDITS_NUMBER, "Credits, number", BcdField.fixed(10))
                .shown(CREDIT_REVERSALS_NUMBER, "Credit reversals, number", BcdField.fixed(10))
                .shown(DEBITS_NUMBER, "Debits, number", BcdField.fixed(10))
                .shown(DEBIT_REVERSALS_NUMBER, "Debit reversals, number", BcdField.fixed(10))
                .shown(CREDITS_AMOUNT, "Credits, amount", BcdField.fixed(16))
                .shown(CREDIT_REVERSALS_AMOUNT, "Credit reversals, amount", BcdField.fixed(16))
                .shown(DEBITS_AMOUNT, "Debits, amount", BcdField.fixed(16))
                .shown(DEBIT_REVERSALS_AMOUNT, "Debit reversals, amount", BcdField.fixed(16))
                .shown(NET_AMOUNT, "Net amount", NestedField.<NetAmount>fixed(NetAmount.LENGTH,
                        content -> NetAmount.spec(charset), message -> NetAmount.spec(charset)))
                .add(ENCRYPTION_DATA, "Encryption data", BinaryField.variable(4, 9999), FieldSensitivity.masked())
                .shown(MAC_128, "MAC", BinaryField.fixed(8))
                .byNumber;
    }

    /** Returns the code page of GICC texts unless somebody sets another one. */
    static Charset defaultCharset() {
        return Charset.forName("IBM1047");
    }

    /**
     * Returns the spec with what GICC 4.3e has. Each call builds a new one, so keep it.
     *
     * @return the spec; never {@code null}.
     * @throws java.nio.charset.UnsupportedCharsetException if the Java runtime has no IBM1047: a runtime image made
     *                                                      with {@code jlink} needs the module
     *                                                      {@code jdk.charsets}.
     */
    public static GiccSpec standard() {
        return extend().build();
    }

    /**
     * Starts a spec that has all of GICC 4.3e and takes more fields and subfields.
     *
     * <pre>{@code
     * FieldKey<GiccSpec, String> PARTNER_DATA = FieldKey.of(112);
     * FieldKey<AdditionalData, String> PARTNER_FLAG = FieldKey.of(81);
     *
     * GiccSpec partner = GiccSpec.extend()
     *         .field(PARTNER_DATA, "Partner data", TextField.variable(3, 999)).censor(FieldSensitivity.none())
     *         .additionalData(table -> table
     *                 .text(PARTNER_FLAG, "Partner flag").censor(FieldSensitivity.none()))
     *         .build();
     * }</pre>
     *
     * @return the builder; never {@code null}.
     * @throws java.nio.charset.UnsupportedCharsetException as {@link #standard()}.
     */
    public static Builder extend() {
        return new Builder(defaultCharset());
    }

    /**
     * Returns this spec with another code page, for a partner that writes its texts in it. It holds for the texts of
     * the message and for those in BMP 55, 57, 60 and 97 at every depth, except a text that has its own code page:
     * BMP 44, and what you declared with one. A {@link NestedField} of your own does not get it. Lengths and subfield
     * numbers stay EBCDIC digits.
     *
     * @param codePage a code page that {@link Layers#text(int, Charset)} supports; must not be {@code null}.
     * @return the spec with the code page; this one does not change.
     * @throws IllegalArgumentException if {@code codePage} is not supported.
     * @throws NullPointerException     if {@code codePage} is {@code null}.
     */
    public GiccSpec withCharset(Charset codePage) {
        return new GiccSpec(chipData, additionalData, added, codePage);
    }

    /**
     * Parses one message, which starts with the message type: a length or a header in front of it has to be taken off
     * before.
     *
     * <p>Never throws on malformed input: it is returned as a failure at the absolute byte offset, and the tree holds
     * what was read before the error. A field that the bitmap announces and the spec does not have is an error, since
     * its length is not known. Bytes after the last field are an {@code UNKNOWN} node, and the parse succeeds. For
     * BMP 55, 57 and 60 see the class description.
     *
     * <p>An error can contain the length that was read, or one byte that is not allowed. In a message with a wrong
     * bitmap or length these can be digits of a card number, or a whole CVV2, which has the same digits as a length.
     *
     * @param buf the input buffer; must not be {@code null}.
     * @return the tree with the message, or with the error; never {@code null}.
     * @throws NullPointerException if {@code buf} is {@code null}.
     */
    public ParseResult<GiccSpec> parse(PacqBuf buf) {
        return table.parse(buf);
    }

    /**
     * Starts a message. The fields can be added in any order. The content of a nested field is built with
     * {@code MessageBuilder.forSpec} and the marker of its class, such as {@link AdditionalData#marker()}.
     *
     * @param mti the message type, for example {@code "0200"}; must not be {@code null}. That it has 4 digits is
     *            checked by {@link #serialize(Message)}.
     * @return the builder.
     * @throws NullPointerException if {@code mti} is {@code null}.
     */
    public MessageBuilder<GiccSpec> message(String mti) {
        return table.message(mti);
    }

    /**
     * Writes one message: the message type, the bitmap and the fields in ascending order. Bitmap and lengths are
     * computed. The subfields of BMP 55 and 60 are in the order of the nested message.
     *
     * <p>Never throws on bad data. The error names the field, and the subfield in a nested one, and does not contain
     * the value. A value with fewer characters than a fixed text field has is an error too: add the spaces.
     *
     * <p>A message written from a parsed one has the same bytes, except for those that
     * {@link FieldTable#serialize(Message)} lists, such as padding behind the data of track 2.
     *
     * @param message the message to write; must not be {@code null}.
     * @return the bytes, or a {@link dev.pacq.core.outcome.SerializationError}; never {@code null}.
     * @throws NullPointerException if {@code message} is {@code null}.
     */
    public Outcome<byte[]> serialize(Message<GiccSpec> message) {
        return table.serialize(message);
    }

    /**
     * Returns the numbers of the fields, those of GICC and the added ones.
     *
     * @return an unmodifiable ascending set; never {@code null}.
     */
    public SortedSet<Integer> fieldNumbers() {
        return table.fieldNumbers();
    }

    /**
     * Adds fields and subfields to GICC 4.3e, see {@link GiccSpec#extend()}.
     *
     * <h2>Thread Safety</h2>
     * <p>Mutable — not safe for concurrent use.</p>
     */
    public static final class Builder {

        private final SortedMap<Integer, Row> added = new TreeMap<>();
        private GiccSubfieldTable.Builder<ChipData> chipData = ChipData.declared();
        private GiccSubfieldTable.Builder<AdditionalData> additionalData = AdditionalData.declared();
        private Option<Integer> last = Option.none();
        private Charset charset;

        private Builder(Charset charset) {
            this.charset = charset;
        }

        /**
         * Adds a field under the key that reads and writes its value, so the compiler checks the type of the key
         * against the form. The field is masked until {@link #censor} says otherwise. Its length prefix, if it has
         * one, is in EBCDIC digits; a text without its own code page has the one of the spec.
         *
         * @param key  the key, numeric, 2 to 128, not a number that GICC 4.3e has; each number once.
         * @param name the name for people who read the tree; must not be {@code null}.
         * @param form how the message carries it; must not be {@code null}.
         * @param <T>  the type of the value.
         * @return this builder.
         * @throws IllegalArgumentException if {@code key} is not numeric or is the key of a later occurrence, or if
         *                                  its number is out of the range, in GICC 4.3e or already added.
         * @throws NullPointerException     if an argument is {@code null}.
         */
        public <T> Builder field(FieldKey<? super GiccSpec, T> key, String name, FieldForm<T> form) {
            FieldId id = Objects.requireNonNull(key, "key").id();
            if (!(id instanceof NumericFieldId field) || id.occurrence() != 1) {
                throw new IllegalArgumentException("the key must be a field number, got: " + key);
            }
            return field(field.number(), name, form);
        }

        /**
         * Adds a field by its number; it is masked until {@link #censor} says otherwise. The type of the key used for
         * it later is not checked; {@link #field(FieldKey, String, FieldForm)} checks it.
         *
         * @param number the number, 2 to 128, not one that GICC 4.3e has; each once.
         * @param name   the name for people who read the tree; must not be {@code null}.
         * @param form   how the message carries it; must not be {@code null}.
         * @return this builder.
         * @throws IllegalArgumentException if {@code number} is out of the range, in GICC 4.3e or already added.
         * @throws NullPointerException     if {@code name} or {@code form} is {@code null}.
         */
        public Builder field(int number, String name, FieldForm<?> form) {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(form, "form");
            if (number < FIRST_NUMBER || number > LAST_NUMBER) {
                throw new IllegalArgumentException("field number must be in [" + FIRST_NUMBER + ", " + LAST_NUMBER
                        + "], got: " + number);
            }
            if (STANDARD_NUMBERS.contains(number)) {
                throw new IllegalArgumentException("field " + number + " is in GICC 4.3e and cannot be changed");
            }
            if (added.containsKey(number)) {
                throw new IllegalArgumentException("field " + number + " is already added");
            }
            added.put(number, new Row(name, form, FieldSensitivity.masked()));
            last = Option.some(number);
            return this;
        }

        /**
         * Sets the sensitivity of the field added last. After {@link #chipData} or {@link #additionalData} there is
         * none: a subfield gets its sensitivity in the table, by {@link GiccSubfieldTable.Builder#censor}.
         *
         * @param sensitivity the sensitivity, {@link FieldSensitivity#none()} for a field that may be displayed; must
         *                    not be {@code null}. A custom one gets the bytes of the value as they are in the message;
         *                    the masks of {@code SensitivityMasks} for card numbers and track 2 are for ASCII text.
         * @return this builder.
         * @throws IllegalStateException if no field is added yet, or subfields were added after it. The fields of
         *                               GICC do not count.
         * @throws NullPointerException  if {@code sensitivity} is {@code null}.
         */
        public Builder censor(FieldSensitivity sensitivity) {
            Objects.requireNonNull(sensitivity, "sensitivity");
            int number = last.getOrElseThrow(() -> new IllegalStateException(
                    "censor called without an added field directly before it"));
            added.computeIfPresent(number, (key, row) -> new Row(row.name(), row.form(), sensitivity));
            return this;
        }

        /**
         * Adds subfields to BMP 55. A number that GICC 4.3e has is refused. The numbers 61 to 95, which are for the
         * terminal configuration, are free here, because {@link ChipData} has no keys for them. Another call adds to
         * the earlier one.
         *
         * @param additions declares the subfields in the table it gets; must not be {@code null}.
         * @return this builder.
         * @throws IllegalArgumentException if {@code additions} declares a number twice or one of GICC 4.3e.
         * @throws NullPointerException     if {@code additions} is {@code null}.
         */
        public Builder chipData(Consumer<GiccSubfieldTable.Builder<ChipData>> additions) {
            chipData = extended(chipData, additions);
            last = Option.none();
            return this;
        }

        /**
         * Adds subfields to BMP 60. A number that GICC 4.3e has is refused; 80 to 99 are for private use. Another
         * call adds to the earlier one.
         *
         * @param additions declares the subfields in the table it gets; must not be {@code null}.
         * @return this builder.
         * @throws IllegalArgumentException if {@code additions} declares a number twice or one of GICC 4.3e.
         * @throws NullPointerException     if {@code additions} is {@code null}.
         */
        public Builder additionalData(Consumer<GiccSubfieldTable.Builder<AdditionalData>> additions) {
            additionalData = extended(additionalData, additions);
            last = Option.none();
            return this;
        }

        /**
         * Returns a copy with the additions. {@code additions} gets another copy, so it cannot censor the subfields
         * declared before, and changes nothing when it keeps the builder and uses it later.
         */
        private static <S> GiccSubfieldTable.Builder<S> extended(GiccSubfieldTable.Builder<S> table,
                                                             Consumer<GiccSubfieldTable.Builder<S>> additions) {
            Objects.requireNonNull(additions, "additions");
            GiccSubfieldTable.Builder<S> copy = table.closed();
            additions.accept(copy);
            return copy.closed();
        }

        /**
         * Sets the code page of the texts; IBM1047 without this call. See {@link GiccSpec#withCharset(Charset)}.
         *
         * @param codePage a code page that {@link Layers#text(int, Charset)} supports; must not be {@code null}.
         * @return this builder.
         * @throws IllegalArgumentException if {@code codePage} is not supported.
         * @throws NullPointerException     if {@code codePage} is {@code null}.
         */
        public Builder charset(Charset codePage) {
            Layers.text(0, codePage);
            charset = codePage;
            return this;
        }

        /**
         * Builds the spec. The builder can be used on; it does not change the spec.
         *
         * @return the spec.
         */
        public GiccSpec build() {
            return new GiccSpec(chipData.build(), additionalData.build(),
                    Collections.unmodifiableSortedMap(new TreeMap<>(added)), charset);
        }
    }
}
