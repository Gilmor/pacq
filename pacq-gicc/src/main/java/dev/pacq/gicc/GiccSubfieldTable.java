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
import dev.pacq.core.PacqSpec;
import dev.pacq.core.ParseResult;
import dev.pacq.core.layer.Layers;
import dev.pacq.core.sensitivity.FieldSensitivity;
import io.vavr.control.Option;

import java.nio.charset.Charset;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/**
 * The content of a GICC field that is a list of subfields, as a table of these subfields: number, name, type of the
 * value and sensitivity. BMP 55 and 60 have such a content, and so have some subfields of BMP 60.
 *
 * <pre>{@code
 * FieldKey<Loyalty, String> CARD_LEVEL = FieldKey.of(1);
 * FieldKey<Loyalty, byte[]> SEAL = FieldKey.of(2);
 *
 * GiccSubfieldTable<Loyalty> loyalty = GiccSubfieldTable.<Loyalty>builder(Loyalty.MARKER)
 *         .text(CARD_LEVEL, "Card level").censor(FieldSensitivity.none())
 *         .bytes(SEAL, "Seal")
 *         .build();
 * }</pre>
 *
 * <p><strong>Form.</strong> One subfield after another: a length of 3 digits, a number of 2 digits and the data. The
 * length counts the number too, so a subfield with 4 bytes of data has the length 006. Both are EBCDIC digits
 * whatever the code page of the texts is.
 *
 * <p><strong>Keys.</strong> The number, 0 to 99: {@code FieldKey.of(1)} is the subfield 01. The value is a
 * {@code String} for a text, a {@code byte[]} for bytes and a {@link Message} for a nested list. A number that comes
 * again is the next occurrence of its subfield: {@link Message#get} returns the first value, {@link Message#getAll}
 * all of them.
 *
 * <p><strong>Undeclared subfields</strong> are read and written too, as a masked {@code byte[]} under their number.
 *
 * <p><strong>Sensitivity.</strong> A subfield without {@link Builder#censor} is masked, so a forgotten declaration
 * hides the value; a nested list without it masks the subfields in it, except one with its own custom transform,
 * which is displayed as the transform returns it. Masking goes by number: in a content with a wrong length, card
 * data can be read as another subfield and displayed. The number of a subfield is always displayed.
 *
 * <p><strong>In a field of a message.</strong> {@link GiccSpec.Builder#additionalData} and
 * {@link GiccSpec.Builder#chipData} add to the tables of GICC. For a field of your own,
 * {@code NestedField.variable(3, 999, table::childSpec, table::childSpec)} takes a table. The code page of the
 * message does not get there; set it with {@link #withCharset(Charset)}.
 *
 * <h2>Thread Safety</h2>
 * <p>Immutable — safe for concurrent use. The {@link Builder} is not.</p>
 *
 * @param <S> the marker type of the content.
 */
public final class GiccSubfieldTable<S> {

    private static final int LAST_NUMBER = 99;

    private final S marker;
    private final Map<Integer, Row> rows;
    private final Option<Charset> charset;

    private GiccSubfieldTable(S marker, Map<Integer, Row> rows, Option<Charset> charset) {
        this.marker = marker;
        this.rows = rows;
        this.charset = charset;
    }

    /**
     * Starts a table.
     *
     * @param marker the marker instance that scopes the keys of the content; must not be {@code null}.
     * @param <S>    the marker type.
     * @return an empty builder.
     * @throws NullPointerException if {@code marker} is {@code null}.
     */
    public static <S> Builder<S> builder(S marker) {
        return new Builder<>(Objects.requireNonNull(marker, "marker"), Map.of());
    }

    /**
     * Returns this table with a code page for its texts and those of its nested tables; a nested table that has its
     * own code page keeps that one. Without this call the texts have the code page of the table or the
     * {@link GiccSpec} around this one, and IBM1047 in a table used alone.
     *
     * @param codePage a code page that {@link Layers#text(int, Charset)} supports; must not be {@code null}.
     * @return the table with the code page; this one does not change.
     * @throws IllegalArgumentException if {@code codePage} is not supported.
     * @throws NullPointerException     if {@code codePage} is {@code null}.
     */
    public GiccSubfieldTable<S> withCharset(Charset codePage) {
        Layers.text(0, codePage);
        return new GiccSubfieldTable<>(marker, rows, Option.some(codePage));
    }

    /**
     * Parses a list of subfields up to the end of the buffer.
     *
     * <p>Never throws on malformed input: it is returned as a failure at the absolute offset of the bad byte, also
     * inside a nested list. For a length that is too small or goes beyond the end this is its first digit. The tree
     * holds the subfields before the error and masked nodes with the bytes after them. More than 100 lists inside each
     * other, this one counted, are an error too; where the limit was reached is only in its
     * {@code ParseError.deepest()}.
     *
     * @param buf the input buffer; must not be {@code null}.
     * @return the tree with the message, or with the error; never {@code null}.
     * @throws NullPointerException                            if {@code buf} is {@code null}.
     * @throws java.nio.charset.UnsupportedCharsetException if the table has no code page and the Java runtime has no
     *                                                      IBM1047, see {@link GiccSpec}.
     */
    public ParseResult<S> parse(PacqBuf buf) {
        return SubfieldCodec.parse(buf, this, ownCharset());
    }

    /**
     * Writes a message. The subfields are in the order of {@link Message#fieldIds()}: the wire order for a parsed
     * message, the order of the builder calls for a hand-built one. The lengths are computed.
     *
     * <p>A message that was parsed and not changed is written with the same bytes, undeclared subfields included,
     * except for the text byte {@code 0x25} in three EBCDIC code pages, see {@link Layers#text(int, Charset)}. A text
     * that was read from a byte the code page does not define cannot be written: that is an error.
     *
     * <p>Never throws on bad data. An error is returned for an id that is not a number from 0 to 99, for a value of
     * another type than the subfield has, for a text with a character that is not in the code page, and for data
     * longer than 997 bytes. It names the subfield and does not contain the value. More than 100 lists inside each
     * other, this one counted, are an error too.
     *
     * @param message the message to write; must not be {@code null}.
     * @return the bytes, or a {@link dev.pacq.core.outcome.SerializationError}; never {@code null}.
     * @throws NullPointerException                            if {@code message} is {@code null}.
     * @throws java.nio.charset.UnsupportedCharsetException as {@link #parse(PacqBuf)}.
     */
    public Outcome<byte[]> serialize(Message<S> message) {
        return childSpec(message).serialize(message);
    }

    /**
     * Returns the spec that reads {@code content}, so another format can have it in one of its fields. It reads what
     * {@link #parse(PacqBuf)} reads from the same bytes.
     *
     * <p>{@code content} is looked at and not consumed. Never throws on malformed content: the returned spec reads
     * the subfields before the error and then fails. Its error offsets count from the reader index of
     * {@code content}. An error inside a nested list is wrapped once per level; {@code ParseError.deepest()} is the
     * original one.
     *
     * @param content the bytes the spec will later parse; must not be {@code null}.
     * @return a spec for this content; never {@code null}.
     * @throws NullPointerException                            if {@code content} is {@code null}.
     * @throws java.nio.charset.UnsupportedCharsetException as {@link #parse(PacqBuf)}.
     */
    public PacqSpec<S> childSpec(PacqBuf content) {
        return SubfieldCodec.childSpec(content, this, ownCharset());
    }

    /**
     * Returns the spec that writes {@code message} as {@link #serialize(Message)} does, for a field of another
     * format.
     *
     * @param message the message the spec will later write; must not be {@code null}.
     * @return a spec for this message; never {@code null}.
     * @throws NullPointerException                            if {@code message} is {@code null}.
     * @throws java.nio.charset.UnsupportedCharsetException as {@link #parse(PacqBuf)}.
     */
    public PacqSpec<S> childSpec(Message<S> message) {
        return SubfieldCodec.childSpec(message, this, ownCharset());
    }

    /**
     * Starts a message of this table.
     *
     * @return an empty builder.
     */
    public MessageBuilder<S> message() {
        return MessageBuilder.forSpec(marker);
    }

    private Charset ownCharset() {
        return charset.getOrElse(GiccSpec::defaultCharset);
    }

    // -----------------------------------------------------------------------
    // What the codec asks
    // -----------------------------------------------------------------------

    S marker() {
        return marker;
    }

    /** Returns the code page of this table inside something with the code page {@code inherited}. */
    Charset charsetWithin(Charset inherited) {
        return charset.getOrElse(inherited);
    }

    /** Returns what the number means, also for an undeclared one. */
    Row row(int number) {
        return rows.getOrDefault(number, Row.UNDECLARED);
    }

    /** Returns whether {@code id} can be the id of a subfield, declared or not. */
    static boolean isSubfield(FieldId id) {
        return id instanceof NumericFieldId field && field.number() <= LAST_NUMBER;
    }

    /** What a row declares: a text, bytes, or a nested list. */
    sealed interface Content permits Text, Bytes, Nested {
    }

    /** A text in the code page of its table. */
    record Text() implements Content {
    }

    /** The bytes as they are. */
    record Bytes() implements Content {
    }

    /** A list of subfields with its own table. */
    record Nested(GiccSubfieldTable<?> table) implements Content {
    }

    /** One subfield of the table. */
    record Row(Option<String> name, Content content, FieldSensitivity sensitivity) {

        static final Row UNDECLARED = new Row(Option.none(), new Bytes(), FieldSensitivity.masked());
    }

    /**
     * Collects the subfields of a {@link GiccSubfieldTable}.
     *
     * <h2>Thread Safety</h2>
     * <p>Mutable — not safe for concurrent use.</p>
     *
     * @param <S> the marker type of the content.
     */
    public static final class Builder<S> {

        private final S marker;
        private final Map<Integer, Row> rows;
        private Option<Integer> last = Option.none();

        private Builder(S marker, Map<Integer, Row> rows) {
            this.marker = marker;
            this.rows = new HashMap<>(rows);
        }

        /**
         * Returns a builder that has the rows of this one and none of them as the last declared, so
         * {@link #censor} cannot change them.
         */
        Builder<S> closed() {
            return new Builder<>(marker, rows);
        }

        /**
         * Declares a subfield whose data is text, one byte per character. It is masked until {@link #censor} says
         * otherwise.
         *
         * @param key  the key, a number from 0 to 99; each number once.
         * @param name the name for people who read the tree; must not be {@code null}.
         * @return this builder.
         * @throws IllegalArgumentException if {@code key} is not such a number, is the key of a later occurrence, or
         *                                  if the number is already declared.
         * @throws NullPointerException     if an argument is {@code null}.
         */
        public Builder<S> text(FieldKey<? super S, String> key, String name) {
            return add(key, name, new Text());
        }

        /**
         * Declares a subfield whose value is its data as bytes. It is masked until {@link #censor} says otherwise.
         *
         * @param key  the key, a number from 0 to 99; each number once.
         * @param name the name for people who read the tree; must not be {@code null}.
         * @return this builder.
         * @throws IllegalArgumentException if {@code key} is not such a number, is the key of a later occurrence, or
         *                                  if the number is already declared.
         * @throws NullPointerException     if an argument is {@code null}.
         */
        public Builder<S> bytes(FieldKey<? super S, byte[]> key, String name) {
            return add(key, name, new Bytes());
        }

        /**
         * Declares a subfield whose data is again a list of subfields. Everything in it is masked until
         * {@link #censor} says otherwise, except a subfield with its own custom transform; with
         * {@link FieldSensitivity#none()} the sensitivity of the subfields in {@code table} holds.
         *
         * <p>Data that is no such list makes the whole content unreadable, not only this subfield:
         * {@link GiccSubfieldTable#parse} fails, and in BMP 55 or 60 the bytes of all subfields are under
         * {@code NestedField.UNREADABLE}. If you are not sure of the format, declare the subfield with {@link #bytes}.
         *
         * @param key   the key, a number from 0 to 99; each number once.
         * @param name  the name for people who read the tree; must not be {@code null}.
         * @param table the table of the data; must not be {@code null}.
         * @param <C>   the marker type of the data.
         * @return this builder.
         * @throws IllegalArgumentException if {@code key} is not such a number, is the key of a later occurrence, or
         *                                  if the number is already declared.
         * @throws NullPointerException     if an argument is {@code null}.
         */
        public <C> Builder<S> nested(FieldKey<? super S, Message<C>> key, String name, GiccSubfieldTable<C> table) {
            return add(key, name, new Nested(Objects.requireNonNull(table, "table")));
        }

        private Builder<S> add(FieldKey<? super S, ?> key, String name, Content content) {
            FieldId id = Objects.requireNonNull(key, "key").id();
            Objects.requireNonNull(name, "name");
            if (!isSubfield(id) || id.occurrence() != 1) {
                throw new IllegalArgumentException("the key must be a subfield number from 0 to 99, got: " + key);
            }
            int number = ((NumericFieldId) id).number();
            if (rows.containsKey(number)) {
                throw new IllegalArgumentException("subfield " + number + " is already declared");
            }
            rows.put(number, new Row(Option.some(name), content, FieldSensitivity.masked()));
            last = Option.some(number);
            return this;
        }

        /**
         * Sets the sensitivity of the subfield this builder declared last.
         *
         * @param sensitivity the sensitivity, {@link FieldSensitivity#none()} for a subfield that may be displayed;
         *                    must not be {@code null}. A custom one gets the data of the subfield as it is in the
         *                    message, so a text is in EBCDIC.
         * @return this builder.
         * @throws IllegalArgumentException if the subfield is a nested list and {@code sensitivity} is a custom one:
         *                                  it would replace the masks of the subfields inside.
         * @throws IllegalStateException    if no subfield is declared yet. Those of GICC do not count.
         * @throws NullPointerException     if {@code sensitivity} is {@code null}.
         */
        public Builder<S> censor(FieldSensitivity sensitivity) {
            Objects.requireNonNull(sensitivity, "sensitivity");
            int number = last.getOrElseThrow(() -> new IllegalStateException("censor called without a subfield"));
            Row row = rows.get(number);
            if (row.content() instanceof Nested && sensitivity instanceof FieldSensitivity.Custom) {
                throw new IllegalArgumentException("nested subfield " + number + " can be masked or hidden only");
            }
            rows.put(number, new Row(row.name(), row.content(), sensitivity));
            return this;
        }

        /**
         * Builds the table. The builder can be used on; it does not change the table.
         *
         * @return the table.
         */
        public GiccSubfieldTable<S> build() {
            return new GiccSubfieldTable<>(marker, Map.copyOf(rows), Option.none());
        }
    }
}
