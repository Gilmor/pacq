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

import cz.gil.outcome.Cause;
import cz.gil.outcome.Outcome;
import dev.pacq.core.FieldId;
import dev.pacq.core.FieldKey;
import dev.pacq.core.Message;
import dev.pacq.core.MessageBuilder;
import dev.pacq.core.NumericFieldId;
import dev.pacq.core.PacqBuf;
import dev.pacq.core.PacqSpec;
import dev.pacq.core.ParseResult;
import dev.pacq.core.layer.Layers;
import dev.pacq.core.outcome.PacqError;
import dev.pacq.core.outcome.SerializationError;
import dev.pacq.core.sensitivity.FieldSensitivity;
import io.vavr.collection.List;
import io.vavr.control.Option;

import java.io.ByteArrayOutputStream;
import java.nio.charset.Charset;
import java.util.Collections;
import java.util.Objects;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * One ISO 8583 dialect as a table of its fields: number, name, form and sensitivity of each field.
 * {@link #parse(PacqBuf)} reads a message with it and {@link #serialize(Message)} writes one.
 *
 * <pre>{@code
 * FieldKey<MyDialect, String> PAN = FieldKey.of(2);
 * FieldKey<MyDialect, String> PROCESSING_CODE = FieldKey.of(3);
 * FieldKey<MyDialect, byte[]> PIN_BLOCK = FieldKey.of(52);
 *
 * FieldTable<MyDialect> table = FieldTable.<MyDialect>builder(MARKER)
 *         .field(PAN, "PAN", TextField.variable(2, 19).digits())
 *         .censor(FieldSensitivity.custom(SensitivityMasks.pan()))
 *         .field(PROCESSING_CODE, "Processing code", TextField.fixed(6).digits()).censor(FieldSensitivity.none())
 *         .field(PIN_BLOCK, "PIN block", BinaryField.fixed(8)).censor(FieldSensitivity.hidden())
 *         .build();
 *
 * Outcome<byte[]> bytes = table.serialize(table.message("0200").withField(PROCESSING_CODE, "000000").build());
 * ParseResult<MyDialect> result = table.parse(PacqBuf.wrap(received));
 * }</pre>
 *
 * <p><strong>Message.</strong> The message type (4 ASCII characters, or 4 digits in packed BCD, see
 * {@link Builder#messageType(MessageTypeEncoding)}), a binary bitmap of 8 bytes, 16 when bit 1 announces the
 * secondary one, and the announced fields in ascending order. The digits of a length in front of a field are
 * ASCII, or EBCDIC, see {@link Builder#lengthPrefixes(LengthEncoding)}.
 *
 * <p><strong>Keys.</strong> {@code FieldKey.of("MTI")} with a {@code String}, {@code FieldKey.of("BITMAP")}
 * with a {@code byte[]}, and every field under its number, with a {@code String} for a {@link TextField}
 * and a {@link BcdField}, a {@code byte[]} for a {@link BinaryField} and a {@link Message} for a
 * {@link NestedField}.
 *
 * <p><strong>Sensitivity.</strong> A field without {@link Builder#censor} is masked, so a forgotten
 * declaration hides the value; for a {@link NestedField} this holds for all values in it. Masking goes by
 * field number: in a message with a wrong bitmap or length, card data can be read as another field and
 * displayed in clear. A custom mask gets the bytes of the field: {@code SensitivityMasks.track2()} knows the
 * separator of an ASCII text only. Over an EBCDIC code page or packed BCD it leaves the end of the track 2 data
 * readable; use {@link FieldSensitivity#hidden()} there. For card numbers in packed BCD see {@link BcdField}.
 *
 * <h2>Thread Safety</h2>
 * <p>Immutable — safe for concurrent use. The {@link Builder} is not.</p>
 *
 * @param <S> the marker type of the dialect.
 */
public final class FieldTable<S> {

    /** Characters of the message type, which are digits when it is sent in BCD. */
    private static final int MTI_LENGTH = 4;
    private static final String MTI = "MTI";
    private static final String BITMAP = "BITMAP";
    private static final FieldId MTI_ID = FieldId.string(MTI);
    private static final FieldId BITMAP_ID = FieldId.string(BITMAP);

    /** Bit 1 of the bitmap announces the secondary bitmap, it is not a field. */
    private static final int FIRST_NUMBER = 2;

    /** The first field of the secondary bitmap. */
    private static final int SECONDARY_NUMBER = 65;

    private static final int LAST_NUMBER = 128;

    private final S marker;
    private final SortedMap<Integer, Row<?>> rows;
    private final Settings settings;

    private FieldTable(S marker, SortedMap<Integer, Row<?>> rows, Settings settings) {
        this.marker = marker;
        this.rows = rows;
        this.settings = settings;
    }

    /**
     * What a table sets for all its fields.
     *
     * @param charset     the code page of a text without its own.
     * @param lengths     how the lengths in front of the fields are written.
     * @param messageType how the message type is written.
     */
    record Settings(Option<Charset> charset, LengthEncoding lengths, MessageTypeEncoding messageType) {

        static final Settings DEFAULT =
                new Settings(Option.none(), LengthEncoding.ASCII, MessageTypeEncoding.ASCII);

        Settings withCharset(Charset codePage) {
            return new Settings(Option.some(requireSupported(codePage)), lengths, messageType);
        }
    }

    /** One field of the table. */
    record Row<T>(int number, String name, FieldForm<T> form, FieldSensitivity sensitivity) {

        /** Returns what an error calls the field. */
        String label() {
            return "field " + number + " (" + name + ")";
        }

        <S> int declare(PacqSpec.Builder<S> builder, PacqBuf message, int offset, Settings settings) {
            return form.declare(builder, this, message, offset, settings);
        }

        Row<T> withSensitivity(FieldSensitivity replacement) {
            return new Row<>(number, name, form, replacement);
        }
    }

    /**
     * Starts a table.
     *
     * @param marker the marker instance that scopes the keys of the dialect; must not be {@code null}.
     * @param <S>    the marker type.
     * @return an empty builder.
     * @throws NullPointerException if {@code marker} is {@code null}.
     */
    public static <S> Builder<S> builder(S marker) {
        return new Builder<>(Objects.requireNonNull(marker, "marker"));
    }

    /**
     * Returns the declared field numbers.
     *
     * @return an unmodifiable ascending set; never {@code null}.
     */
    public SortedSet<Integer> fieldNumbers() {
        return Collections.unmodifiableSortedSet(new TreeSet<>(rows.keySet()));
    }

    /**
     * Returns this table with another code page, for a partner that writes its texts in it. A field that
     * declares its own code page keeps it. The texts inside a {@link NestedField} do not get it: their format
     * needs its own code page. The message type and the lengths stay as this table writes them. With an EBCDIC
     * code page {@code SensitivityMasks.track2()} no longer hides the end of track 2 data, see the class
     * description.
     *
     * @param codePage a code page that {@link Layers#text(int, Charset)} supports; must not be {@code null}.
     * @return the table with the code page; this one does not change.
     * @throws IllegalArgumentException if {@code codePage} is not supported.
     * @throws NullPointerException     if {@code codePage} is {@code null}.
     */
    public FieldTable<S> withCharset(Charset codePage) {
        return new FieldTable<>(marker, rows, settings.withCharset(codePage));
    }

    /**
     * Parses one message.
     *
     * <p>Never throws on malformed input: it is returned as a failure at the absolute byte offset, whose
     * tree holds what was read before the error and one {@code UNKNOWN} node with the bytes after it. The
     * same holds for a field that the bitmap announces and this table does not declare, since its length is
     * not known. Bytes after the last field are such a node too, and the parse succeeds. The error of a field
     * names it; for one inside a {@link NestedField} see there.
     *
     * @param buf the input buffer; must not be {@code null}.
     * @return the tree with the message, or with the error; never {@code null}.
     * @throws NullPointerException if {@code buf} is {@code null}.
     */
    public ParseResult<S> parse(PacqBuf buf) {
        Objects.requireNonNull(buf, "buf");
        FieldKey<S, String> mti = FieldKey.of(MTI_ID);
        FieldKey<S, byte[]> bitmap = FieldKey.of(BITMAP_ID);
        BitmapWalker<S> walker = BitmapWalker.of(marker, buf);
        return (settings.messageType() == MessageTypeEncoding.BCD
                ? walker.header(mti, MTI_LENGTH / 2, MTI, FieldForm.named(BcdField.fixedLayer(MTI_LENGTH), MTI))
                : walker.header(mti, MTI_LENGTH, MTI))
                .bitmap(BitmapEncoding.BINARY, true,
                        (builder, length) -> builder.withField(bitmap, Layers.fixedBytes(length)))
                .fieldsAt("a field number declared in the field table", "bitmap bit set for undeclared field ",
                        (builder, number, offset) -> declare(builder, number, buf, offset))
                .parse(buf);
    }

    private int declare(PacqSpec.Builder<S> builder, int number, PacqBuf message, int offset) {
        Option<Row<?>> row = Option.of(rows.get(number));
        return row.isDefined() ? row.get().declare(builder, message, offset, settings) : BitmapWalker.UNDECLARED;
    }

    /**
     * Starts a message of this dialect. The fields can be added in any order. The builder already holds the
     * message type; a value under the key {@code MTI} overwrites it.
     *
     * @param mti the message type, for example {@code "0200"}; must not be {@code null}. Whether it has 4
     *            ASCII characters, or 4 digits for BCD, is checked by {@link #serialize(Message)}.
     * @return the builder.
     * @throws NullPointerException if {@code mti} is {@code null}.
     */
    public MessageBuilder<S> message(String mti) {
        Objects.requireNonNull(mti, "mti");
        return MessageBuilder.forSpec(marker).withField(FieldKey.of(MTI_ID), mti);
    }

    /**
     * Writes one message: the message type, the bitmap and the fields in ascending order. The bitmap is
     * computed from the fields the message holds, with a secondary one when a field above 64 is among them;
     * a value under {@code BITMAP} is ignored.
     *
     * <p>Never throws on bad data. The error names the field and does not contain its value. For the values
     * inside a {@link NestedField} both are up to its format. The error of the refused value is in
     * {@link SerializationError#causes()}. An error is returned for
     * <ul>
     *   <li>a missing message type, or one that has not 4 ASCII characters, or 4 digits for BCD;</li>
     *   <li>a value under a key that this table does not declare, another occurrence of a declared field
     *       included: nothing is left out silently;</li>
     *   <li>a value the form of its field refuses, for example a longer one or one of another type;</li>
     *   <li>a {@link NestedField} whose content is nested deeper than can be read, see there.</li>
     * </ul>
     *
     * <p>A message written from a parsed one has the same bytes, with these exceptions:
     * <ul>
     *   <li>the bytes of {@code UNKNOWN} nodes, which a message does not hold;</li>
     *   <li>a secondary bitmap that announced no field;</li>
     *   <li>the content of a {@link NestedField}, which is written as its format writes it (EMV writes a length
     *       in its shortest form);</li>
     *   <li>a text byte above {@code 0x7F} in a field without a code page, or one the code page does not define,
     *       which is an error;</li>
     *   <li>the text byte {@code 0x25} in IBM037, IBM273 or IBM500, which is written as {@code 0x15}, see
     *       {@link Layers#text(int, Charset)};</li>
     *   <li>the padding of {@link BcdField#track2(int, int)}: {@code FF} bytes behind the data are not
     *       written.</li>
     * </ul>
     *
     * @param message the message to write; must not be {@code null}.
     * @return the bytes, or a {@link SerializationError}; never {@code null}.
     * @throws NullPointerException if {@code message} is {@code null}.
     */
    public Outcome<byte[]> serialize(Message<S> message) {
        Objects.requireNonNull(message, "message");
        SortedSet<Integer> present = new TreeSet<>();
        for (FieldId id : message.fieldIds()) {
            if (id instanceof NumericFieldId field && field.occurrence() == 1 && rows.containsKey(field.number())) {
                present.add(field.number());
            } else if (!id.equals(MTI_ID) && !id.equals(BITMAP_ID)) {
                return failed(describe(id), "not declared in the field table");
            }
        }

        Option<Object> mti = message.navigate(MTI_ID);
        if (mti.isEmpty()) {
            return failed(MTI, "the message has none");
        }
        FieldForm<String> mtiForm = settings.messageType() == MessageTypeEncoding.BCD
                ? BcdField.fixed(MTI_LENGTH)
                : TextField.fixed(MTI_LENGTH);
        // Not the settings of the table: its code page does not hold for the message type.
        Outcome<byte[]> header = mtiForm.writeAny(mti.get(), Settings.DEFAULT);
        if (header.isFailure()) {
            return failed(MTI, header.causeOption().get());
        }

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(header.get());
        out.writeBytes(bitmap(present));
        for (int number : present) {
            Row<?> row = rows.get(number);
            Outcome<byte[]> field = row.form().writeAny(message.navigate(FieldId.numeric(number)).get(), settings);
            if (field.isFailure()) {
                return failed(row.label(), field.causeOption().get());
            }
            out.writeBytes(field.get());
        }
        return Outcome.success(out.toByteArray());
    }

    private static Outcome<byte[]> failed(String what, String reason) {
        return Outcome.failure(SerializationError.of("serialize: " + what + ": " + reason));
    }

    private static Outcome<byte[]> failed(String what, Cause cause) {
        return Outcome.failure(new SerializationError("serialize: " + what + ": " + cause.message(),
                cause instanceof PacqError error ? List.of(error) : List.empty()));
    }

    private static String describe(FieldId id) {
        String name = id instanceof NumericFieldId ? id.asText() : '"' + id.asText() + '"';
        return "field " + name + (id.occurrence() == 1 ? "" : " (occurrence " + id.occurrence() + ")");
    }

    /** Returns the primary bitmap of the fields, followed by the secondary one if there is a field for it. */
    private static byte[] bitmap(SortedSet<Integer> numbers) {
        byte[] primary = Bitmap.encode(numbers.headSet(SECONDARY_NUMBER), 1);
        SortedSet<Integer> above = numbers.tailSet(SECONDARY_NUMBER);
        if (above.isEmpty()) {
            return primary;
        }
        ByteArrayOutputStream both = new ByteArrayOutputStream();
        both.writeBytes(Bitmap.setSecondaryIndicator(primary));
        both.writeBytes(Bitmap.encode(above, SECONDARY_NUMBER));
        return both.toByteArray();
    }

    private static Charset requireSupported(Charset codePage) {
        Layers.text(0, codePage);
        return codePage;
    }

    /**
     * Collects the fields of a {@link FieldTable}.
     *
     * <h2>Thread Safety</h2>
     * <p>Mutable — not safe for concurrent use.</p>
     *
     * @param <S> the marker type of the dialect.
     */
    public static final class Builder<S> {

        private final S marker;
        private final SortedMap<Integer, Row<?>> rows = new TreeMap<>();
        private Settings settings = Settings.DEFAULT;
        private Option<Integer> last = Option.none();

        private Builder(S marker) {
            this.marker = marker;
        }

        /**
         * Declares a field under the key that reads and writes its value, so the compiler checks the type of
         * the key against the form. The field is masked until {@link #censor} says otherwise.
         *
         * @param key  the key, numeric, 2 to 128; each number once.
         * @param name the name for people who read the tree; must not be {@code null}.
         * @param form how the message carries it; must not be {@code null}.
         * @param <T>  the type of the value.
         * @return this builder.
         * @throws IllegalArgumentException if {@code key} is not numeric, its number is out of the range or
         *                                  already declared, or it is the key of a later occurrence.
         * @throws NullPointerException     if an argument is {@code null}.
         */
        public <T> Builder<S> field(FieldKey<? super S, T> key, String name, FieldForm<T> form) {
            FieldId id = Objects.requireNonNull(key, "key").id();
            if (!(id instanceof NumericFieldId field) || id.occurrence() != 1) {
                throw new IllegalArgumentException("the key must be a field number, got: " + key);
            }
            return field(field.number(), name, form);
        }

        /**
         * Declares a field by its number; it is masked until {@link #censor} says otherwise. The type of the
         * key used for it later is not checked; {@link #field(FieldKey, String, FieldForm)} checks it.
         *
         * @param number the field number, 2 to 128; each once.
         * @param name   the name for people who read the tree; must not be {@code null}.
         * @param form   how the message carries it; must not be {@code null}.
         * @return this builder.
         * @throws IllegalArgumentException if {@code number} is out of its range or already declared.
         * @throws NullPointerException     if {@code name} or {@code form} is {@code null}.
         */
        public Builder<S> field(int number, String name, FieldForm<?> form) {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(form, "form");
            if (number < FIRST_NUMBER || number > LAST_NUMBER) {
                throw new IllegalArgumentException("field number must be in [" + FIRST_NUMBER + ", " + LAST_NUMBER
                        + "], got: " + number);
            }
            if (rows.containsKey(number)) {
                throw new IllegalArgumentException("field " + number + " is already declared");
            }
            rows.put(number, new Row<>(number, name, form, FieldSensitivity.masked()));
            last = Option.some(number);
            return this;
        }

        /**
         * Sets the sensitivity of the most recently declared field.
         *
         * @param sensitivity the sensitivity, {@link FieldSensitivity#none()} for a field that may be
         *                    displayed; must not be {@code null}. In a {@link NestedField} it holds for all
         *                    values in it, see there.
         * @return this builder.
         * @throws IllegalStateException if no field is declared yet.
         * @throws NullPointerException  if {@code sensitivity} is {@code null}.
         */
        public Builder<S> censor(FieldSensitivity sensitivity) {
            Objects.requireNonNull(sensitivity, "sensitivity");
            int number = last.getOrElseThrow(() -> new IllegalStateException("censor called without a field"));
            rows.computeIfPresent(number, (key, row) -> row.withSensitivity(sensitivity));
            return this;
        }

        /**
         * Sets the code page of every text field that does not declare its own. Without this call such a
         * field is read as ISO 8859-1 and written as US-ASCII, see {@link Layers#text(int)}. The texts inside
         * a {@link NestedField} do not get it: their format needs its own code page. An EBCDIC code page changes
         * neither the lengths nor the message type, see {@link #lengthPrefixes(LengthEncoding)} and
         * {@link #messageType(MessageTypeEncoding)}.
         *
         * @param codePage a code page that {@link Layers#text(int, Charset)} supports; must not be
         *                 {@code null}.
         * @return this builder.
         * @throws IllegalArgumentException if {@code codePage} is not supported.
         * @throws NullPointerException     if {@code codePage} is {@code null}.
         */
        public Builder<S> charset(Charset codePage) {
            settings = settings.withCharset(codePage);
            return this;
        }

        /**
         * Sets how the message type is written; ASCII without this call. Its value under the key {@code MTI} is a
         * text of 4 characters in both cases.
         *
         * @param encoding {@link MessageTypeEncoding#BCD} for 4 digits in 2 bytes; must not be {@code null}.
         * @return this builder.
         * @throws NullPointerException if {@code encoding} is {@code null}.
         */
        public Builder<S> messageType(MessageTypeEncoding encoding) {
            settings = new Settings(settings.charset(), settings.lengths(),
                    Objects.requireNonNull(encoding, "encoding"));
            return this;
        }

        /**
         * Sets how the digits of the length in front of every variable field are written; ASCII without this call.
         * It holds for a field of any form and does not depend on a code page: with
         * {@link LengthEncoding#EBCDIC} an ASCII text has an EBCDIC length too. The lengths inside a
         * {@link NestedField} are up to its format.
         *
         * @param encoding how the digits are written; must not be {@code null}.
         * @return this builder.
         * @throws NullPointerException if {@code encoding} is {@code null}.
         */
        public Builder<S> lengthPrefixes(LengthEncoding encoding) {
            settings = new Settings(settings.charset(), Objects.requireNonNull(encoding, "encoding"),
                    settings.messageType());
            return this;
        }

        /**
         * Builds the table. The builder can be used on; it does not change the table.
         *
         * @return the table.
         */
        public FieldTable<S> build() {
            return new FieldTable<>(marker, Collections.unmodifiableSortedMap(new TreeMap<>(rows)), settings);
        }
    }
}
