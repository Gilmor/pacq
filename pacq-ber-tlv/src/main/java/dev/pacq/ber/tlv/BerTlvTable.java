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
package dev.pacq.ber.tlv;

import cz.gil.outcome.Outcome;
import dev.pacq.ber.tlv.internal.BerTlvCodec;
import dev.pacq.ber.tlv.internal.OctetForm;
import dev.pacq.ber.tlv.internal.TagDictionary;
import dev.pacq.ber.tlv.internal.ValueForm;
import dev.pacq.core.FieldId;
import dev.pacq.core.FieldKey;
import dev.pacq.core.Message;
import dev.pacq.core.MessageBuilder;
import dev.pacq.core.PacqBuf;
import dev.pacq.core.PacqSpec;
import dev.pacq.core.ParseResult;
import dev.pacq.core.layer.Layers;
import dev.pacq.core.sensitivity.FieldSensitivity;
import io.vavr.control.Option;

import java.nio.charset.Charset;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * BER-TLV content as a table of its tags: tag, name, type of the value and sensitivity.
 * {@link #parse(PacqBuf)} reads the content with it and {@link #serialize(Message)} writes it.
 *
 * <pre>{@code
 * FieldKey<Receipt, String> NUMBER = FieldKey.of("81");
 * FieldKey<Receipt, byte[]> SEAL = FieldKey.of("82");
 * FieldKey<Order, Message<Receipt>> RECEIPT = FieldKey.of("E1");
 *
 * BerTlvTable<Receipt> receipt = BerTlvTable.<Receipt>builder(Receipt.MARKER)
 *         .text(NUMBER, "Receipt number").censor(FieldSensitivity.none())
 *         .bytes(SEAL, "Seal")
 *         .build();
 * BerTlvTable<Order> order = BerTlvTable.<Order>builder(Order.MARKER)
 *         .template(RECEIPT, "Receipt", receipt).censor(FieldSensitivity.none())
 *         .build();
 *
 * ParseResult<Order> result = order.parse(PacqBuf.wrap(received));
 * Outcome<byte[]> bytes = order.serialize(result.message().get());
 * }</pre>
 *
 * <p><strong>Keys.</strong> The tag in upper-case hex, with a {@code String} for a text, a {@code byte[]} for
 * bytes and a {@link Message} for a template. A tag that comes again at the same level is the next occurrence of
 * its field: {@link Message#get} returns the first value, {@link Message#getAll} all of them.
 *
 * <p><strong>Templates.</strong> What a tag means comes only from the table of the template it is in. The same
 * tag can be something else in another template.
 *
 * <p><strong>Undeclared tags</strong> are read and written too. A primitive one is a masked {@code byte[]}. A
 * constructed one is read as a template in which no tag is declared, so all its values are masked; take it with
 * a key of a {@code Message<S>}.
 *
 * <p><strong>Sensitivity.</strong> A tag without {@link Builder#censor} is masked, so a forgotten declaration
 * hides the value; a template without it masks the tags in it, except a tag with its own custom transform,
 * which is displayed as the transform returns it. Masking goes by tag: in content that is not valid BER-TLV,
 * card data can be read as a tag or as another value and displayed.
 *
 * <p><strong>Hex text.</strong> {@link #asHexText()} gives the table for content that comes as hex characters.
 *
 * <p><strong>In a field of another format.</strong> {@code table::childSpec} fits both functions that
 * {@code NestedField} of {@code pacq-iso8583} takes.
 *
 * <h2>Thread Safety</h2>
 * <p>Immutable — safe for concurrent use. The {@link Builder} is not.</p>
 *
 * @param <S> the marker type of the content.
 */
public final class BerTlvTable<S> {

    private final S marker;
    private final Map<String, Row> rows;
    private final Option<Charset> charset;
    private final OctetForm form;
    private final TagDictionary<S> dictionary;

    private BerTlvTable(S marker, Map<String, Row> rows, Option<Charset> charset, OctetForm form) {
        this.marker = marker;
        this.rows = rows;
        this.charset = charset;
        this.form = form;
        this.dictionary = dictionary(Option.none());
    }

    /** Returns the dictionary of this table below a table with the code page {@code inherited}. */
    private TagDictionary<S> dictionary(Option<Charset> inherited) {
        return new Declared<>(marker, rows, charset.orElse(inherited));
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
        return new Builder<>(Objects.requireNonNull(marker, "marker"));
    }

    /**
     * Returns this table with another code page. It holds for the texts of this table and of its templates; a
     * template whose table has its own code page keeps that one.
     *
     * @param codePage a code page that {@link Layers#text(int, Charset)} supports; must not be {@code null}.
     * @return the table with the code page; this one does not change.
     * @throws IllegalArgumentException if {@code codePage} is not supported.
     * @throws NullPointerException     if {@code codePage} is {@code null}.
     */
    public BerTlvTable<S> withCharset(Charset codePage) {
        return new BerTlvTable<>(marker, rows, Option.some(requireSupported(codePage)), form);
    }

    /**
     * Returns this table for content in hex text: each octet of a tag, a length or a value is two hex characters
     * in ASCII, in the templates too. Keys and values are the same as in binary, a {@code byte[]} holds the
     * octets and not the characters.
     *
     * <p>Both letter cases are read and upper case is written, so <strong>content with lower-case characters is
     * not written back byte for byte</strong>.
     *
     * <p>Offsets and lengths, in the tree and in errors, are those of the wire: the tag {@code 9F02} takes 4
     * bytes. A character that is no hex digit, and the unpaired last one of an odd number, is an error at its
     * offset unless another error before it stops the read. The error does not contain the character.
     *
     * <p>A trace shows a {@code byte[]} as the hex on the wire, in upper case. A custom transform gets the octets
     * of the value, and a trace shows its result as in binary.
     *
     * @return the table for hex text; this one does not change.
     */
    public BerTlvTable<S> asHexText() {
        return new BerTlvTable<>(marker, rows, charset, OctetForm.HEX_TEXT);
    }

    /**
     * Parses BER-TLV content: items one after another up to the end of the buffer.
     *
     * <p>Never throws on malformed input: it is returned as a failure at the absolute offset of the bad byte,
     * also inside a template. Its tree holds the items before the error, also those inside an unfinished
     * template, and masked nodes with the bytes after them. Up to 99 templates inside each other are read; one
     * more is an error. The time grows with the size times the nesting depth; limit the size of input you do not
     * trust.
     *
     * @param buf the input buffer; must not be {@code null}.
     * @return the tree with the message, or with the error; never {@code null}.
     * @throws NullPointerException if {@code buf} is {@code null}.
     */
    public ParseResult<S> parse(PacqBuf buf) {
        return BerTlvCodec.parse(buf, dictionary, form);
    }

    /**
     * Writes a message. The items are in the order of {@link Message#fieldIds()}: the wire order for a parsed
     * message, the order of the builder calls for a hand-built one. Every length is computed and written in its
     * shortest form.
     *
     * <p>A message that was parsed and not changed is written with the same bytes, undeclared tags included,
     * except for a length that was not in its shortest form, lower-case hex text, and the text byte {@code 0x25}
     * in three EBCDIC code pages, see {@link Layers#text(int, Charset)}. A text that was read from a
     * byte above {@code 0x7F} without a code page, or from a byte the code page does not define, cannot be
     * written: that is an error.
     *
     * <p>Never throws on bad data. An error is returned for an id that is not the hex form of one BER-TLV tag,
     * for a value of another type than the tag has, for a text with a character that is not in the code page,
     * and for more than 99 templates inside each other. It names the tag and does not contain the value.
     *
     * @param message the message to write; must not be {@code null}.
     * @return the bytes, or a {@link dev.pacq.core.outcome.SerializationError}; never {@code null}.
     * @throws NullPointerException if {@code message} is {@code null}.
     */
    public Outcome<byte[]> serialize(Message<S> message) {
        return BerTlvCodec.serialize(message, dictionary, form);
    }

    /**
     * Returns the spec that reads {@code content}, so another format can have it in one of its fields, see
     * {@link PacqSpec.Builder#withChildFormat(FieldKey, int, PacqSpec)}. It reads what {@link #parse(PacqBuf)}
     * reads from the same bytes.
     *
     * <p>{@code content} is looked at and not consumed. Never throws on malformed content: the returned spec
     * reads the items before the error and then fails. Its error offsets count from the reader index of
     * {@code content}. An error inside a template is wrapped once per level;
     * {@code ParseError.deepest()} is the original one.
     *
     * <p>The host field takes one nesting level, so in a field of a host message 98 templates fit inside each
     * other, for reading and for writing.
     *
     * @param content the bytes the spec will later parse; must not be {@code null}.
     * @return a spec for this content; never {@code null}.
     * @throws NullPointerException if {@code content} is {@code null}.
     */
    public PacqSpec<S> childSpec(PacqBuf content) {
        return BerTlvCodec.childSpec(content, dictionary, form);
    }

    /**
     * Returns the spec that writes {@code message} as {@link #serialize(Message)} does, for a field of another
     * format. The nesting limit is the one of {@link #childSpec(PacqBuf)}.
     *
     * @param message the message the spec will later write; must not be {@code null}.
     * @return a spec for this message; never {@code null}.
     * @throws NullPointerException if {@code message} is {@code null}.
     */
    public PacqSpec<S> childSpec(Message<S> message) {
        return BerTlvCodec.childSpec(message, dictionary, form);
    }

    /**
     * Starts a message of this table, or of a template that has this table.
     *
     * @return an empty builder.
     */
    public MessageBuilder<S> message() {
        return MessageBuilder.forSpec(marker);
    }

    private static Charset requireSupported(Charset codePage) {
        Layers.text(0, codePage);
        return codePage;
    }

    // -----------------------------------------------------------------------
    // Rows and the dictionaries made of them
    // -----------------------------------------------------------------------

    /** What a row declares: a text, bytes, or a template. */
    private sealed interface Content permits Text, Bytes, Nested {
    }

    private record Text() implements Content {
    }

    private record Bytes() implements Content {
    }

    private record Nested(BerTlvTable<?> table) implements Content {
    }

    /** One tag of the table. */
    private record Row(String name, Content content, FieldSensitivity sensitivity) {
    }

    /** The tags of a table, and the undeclared ones in it. */
    private static final class Declared<S> implements TagDictionary<S> {

        private final S marker;
        private final Map<String, Row> rows;
        private final Option<Charset> charset;
        private final Undeclared<S> undeclared;

        Declared(S marker, Map<String, Row> rows, Option<Charset> charset) {
            this.marker = marker;
            this.rows = rows;
            this.charset = charset;
            this.undeclared = new Undeclared<>(marker);
        }

        @Override
        public S marker() {
            return marker;
        }

        @Override
        public Primitive<?> primitive(String tag) {
            Row row = rows.get(tag);
            if (row == null) {
                return undeclared.primitive(tag);
            }
            ValueForm<?> value = row.content() instanceof Text ? ValueForm.text(charset) : ValueForm.bytes();
            return new Primitive<>(Option.some(row.name()), row.sensitivity(), value);
        }

        @Override
        public Template<?> template(String tag) {
            Row row = rows.get(tag);
            return row != null && row.content() instanceof Nested nested
                    ? new Template<>(Option.some(row.name()), row.sensitivity(), nested.table().dictionary(charset))
                    : undeclared.template(tag);
        }
    }

    /** Knows no tag: everything is masked. The content of an undeclared template has it at every depth. */
    private record Undeclared<S>(S marker) implements TagDictionary<S> {

        @Override
        public Primitive<?> primitive(String tag) {
            return new Primitive<>(Option.none(), FieldSensitivity.masked(), ValueForm.bytes());
        }

        @Override
        public Template<?> template(String tag) {
            return new Template<>(Option.none(), FieldSensitivity.masked(), this);
        }
    }

    /**
     * Collects the tags of a {@link BerTlvTable}.
     *
     * <h2>Thread Safety</h2>
     * <p>Mutable — not safe for concurrent use.</p>
     *
     * @param <S> the marker type of the content.
     */
    public static final class Builder<S> {

        private final S marker;
        private final Map<String, Row> rows = new HashMap<>();
        private Option<Charset> charset = Option.none();
        private Option<String> last = Option.none();

        private Builder(S marker) {
            this.marker = marker;
        }

        /**
         * Declares a tag whose value is text, one octet per character. It is masked until {@link #censor} says
         * otherwise.
         *
         * @param key  the key, the tag in upper-case hex; each tag once.
         * @param name the name for people who read the tree; must not be {@code null}.
         * @return this builder.
         * @throws IllegalArgumentException if {@code key} is not the upper-case hex form of one BER-TLV tag or
         *                                  is the key of a later occurrence, or if the tag is constructed or
         *                                  already declared.
         * @throws NullPointerException     if an argument is {@code null}.
         */
        public Builder<S> text(FieldKey<? super S, String> key, String name) {
            return primitive(key, name, new Text());
        }

        /**
         * Declares a tag whose value is its octets. It is masked until {@link #censor} says otherwise.
         *
         * @param key  the key, the tag in upper-case hex; each tag once.
         * @param name the name for people who read the tree; must not be {@code null}.
         * @return this builder.
         * @throws IllegalArgumentException if {@code key} is not the upper-case hex form of one BER-TLV tag or
         *                                  is the key of a later occurrence, or if the tag is constructed or
         *                                  already declared.
         * @throws NullPointerException     if an argument is {@code null}.
         */
        public Builder<S> bytes(FieldKey<? super S, byte[]> key, String name) {
            return primitive(key, name, new Bytes());
        }

        /**
         * Declares a template, a constructed tag whose content has its own table. Everything in it is masked until
         * {@link #censor} says otherwise, except a tag with its own custom transform; with
         * {@link FieldSensitivity#none()} the sensitivity of the tags in {@code table} holds.
         *
         * @param key   the key, the tag in upper-case hex; each tag once.
         * @param name  the name for people who read the tree; must not be {@code null}.
         * @param table the table of the content; must not be {@code null}.
         * @param <C>   the marker type of the content.
         * @return this builder.
         * @throws IllegalArgumentException if {@code key} is not the upper-case hex form of one BER-TLV tag or
         *                                  is the key of a later occurrence, if the tag is primitive or already
         *                                  declared, or if {@code table} is one of {@link #asHexText()}: call
         *                                  that on the outermost table.
         * @throws NullPointerException     if an argument is {@code null}.
         */
        public <C> Builder<S> template(FieldKey<? super S, Message<C>> key, String name, BerTlvTable<C> table) {
            String tag = tagOf(key);
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(table, "table");
            if (!BerTlvCodec.isConstructed(key.id())) {
                throw new IllegalArgumentException("tag " + tag + " is primitive, so it cannot be a template");
            }
            if (table.form != OctetForm.BINARY) {
                throw new IllegalArgumentException("the table of template " + tag
                        + " is for hex text; call asHexText() on the outermost table only");
            }
            return add(tag, new Row(name, new Nested(table), FieldSensitivity.masked()));
        }

        private Builder<S> primitive(FieldKey<? super S, ?> key, String name, Content content) {
            String tag = tagOf(key);
            Objects.requireNonNull(name, "name");
            if (BerTlvCodec.isConstructed(key.id())) {
                throw new IllegalArgumentException("tag " + tag + " is constructed, so it must be a template");
            }
            return add(tag, new Row(name, content, FieldSensitivity.masked()));
        }

        private static String tagOf(FieldKey<?, ?> key) {
            FieldId id = Objects.requireNonNull(key, "key").id();
            String tag = id.asText();
            if (!BerTlvCodec.isTag(id) || id.occurrence() != 1 || !tag.equals(tag.toUpperCase(Locale.ROOT))) {
                throw new IllegalArgumentException(
                        "the key must be one BER-TLV tag in upper-case hex, got: " + key);
            }
            return tag;
        }

        private Builder<S> add(String tag, Row row) {
            if (rows.containsKey(tag)) {
                throw new IllegalArgumentException("tag " + tag + " is already declared");
            }
            rows.put(tag, row);
            last = Option.some(tag);
            return this;
        }

        /**
         * Sets the sensitivity of the most recently declared tag.
         *
         * @param sensitivity the sensitivity, {@link FieldSensitivity#none()} for a tag that may be displayed;
         *                    must not be {@code null}. A custom one gets the octets of the value.
         * @return this builder.
         * @throws IllegalArgumentException if the tag is a template and {@code sensitivity} is a custom one: it
         *                                  would replace the masks of the tags inside.
         * @throws IllegalStateException    if no tag is declared yet.
         * @throws NullPointerException     if {@code sensitivity} is {@code null}.
         */
        public Builder<S> censor(FieldSensitivity sensitivity) {
            Objects.requireNonNull(sensitivity, "sensitivity");
            String tag = last.getOrElseThrow(() -> new IllegalStateException("censor called without a tag"));
            Row row = rows.get(tag);
            if (row.content() instanceof Nested && sensitivity instanceof FieldSensitivity.Custom) {
                throw new IllegalArgumentException("template " + tag + " can be masked or hidden only");
            }
            rows.put(tag, new Row(row.name(), row.content(), sensitivity));
            return this;
        }

        /**
         * Sets the code page of the texts of this table and of its templates; a template whose table has its own
         * code page keeps that one. Without a code page a text is read as ISO 8859-1 and written as US-ASCII, see
         * {@link Layers#text(int)}.
         *
         * @param codePage a code page that {@link Layers#text(int, Charset)} supports; must not be
         *                 {@code null}.
         * @return this builder.
         * @throws IllegalArgumentException if {@code codePage} is not supported.
         * @throws NullPointerException     if {@code codePage} is {@code null}.
         */
        public Builder<S> charset(Charset codePage) {
            charset = Option.some(requireSupported(codePage));
            return this;
        }

        /**
         * Builds the table. The builder can be used on; it does not change the table.
         *
         * @return the table.
         */
        public BerTlvTable<S> build() {
            return new BerTlvTable<>(marker, Map.copyOf(rows), charset, OctetForm.BINARY);
        }
    }
}
