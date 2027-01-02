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
import dev.pacq.core.NumericFieldId;
import dev.pacq.core.PacqBuf;
import dev.pacq.core.PacqSpec;
import dev.pacq.core.ParseResult;
import dev.pacq.core.field.PrefixKind;
import dev.pacq.core.layer.Layer;
import dev.pacq.core.layer.Layers;
import dev.pacq.core.layer.ParseCtx;
import dev.pacq.core.layer.SerCtx;
import dev.pacq.core.outcome.ParseError;
import dev.pacq.core.outcome.SerializationError;
import dev.pacq.gicc.GiccSubfieldTable.Nested;
import dev.pacq.gicc.GiccSubfieldTable.Row;
import dev.pacq.gicc.GiccSubfieldTable.Text;
import io.vavr.control.Either;
import io.vavr.control.Option;

import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Reads and writes lists of subfields. Reading first walks the content without consuming it and then builds a
 * {@link PacqSpec} for exactly these subfields. A walk that fails keeps what it has read: the spec declares the
 * subfields before the error and then fails.
 *
 * <p>Nesting is as deep as the tables, which cannot contain themselves.
 *
 * <h2>Thread Safety</h2>
 * <p>Stateless static utility — safe for concurrent use.</p>
 */
final class SubfieldCodec {

    private static final int LENGTH_DIGITS = 3;
    private static final int NUMBER_DIGITS = 2;

    /** The length counts the number too. */
    private static final int LARGEST_DATA = 999 - NUMBER_DIGITS;

    /** The digit 0 in EBCDIC, in every code page of it; the others follow. */
    private static final int ZERO = 0xF0;

    private SubfieldCodec() {
        // static utility class: no instances
    }

    static <S> ParseResult<S> parse(PacqBuf buf, GiccSubfieldTable<S> table, Charset charset) {
        int base = Objects.requireNonNull(buf, "buf").readerIndex();
        Scan scan = scan(buf, base, buf.writerIndex(), table);
        ParseResult<S> result = reader(scan, base, table, charset).parse(buf);
        // The error of the scan has the absolute offset of the bad byte also inside a nested list.
        return scan.failure().isDefined()
                ? ParseResult.failure(result.rootNode(), scan.failure().get())
                : result;
    }

    static <S> PacqSpec<S> childSpec(PacqBuf content, GiccSubfieldTable<S> table, Charset charset) {
        int base = Objects.requireNonNull(content, "content").readerIndex();
        return reader(scan(content, base, content.writerIndex(), table), base, table, charset);
    }

    static <S> PacqSpec<S> childSpec(Message<S> message, GiccSubfieldTable<S> table, Charset charset) {
        PacqSpec.Builder<S> builder = newBuilder(table);
        for (FieldId id : Objects.requireNonNull(message, "message").fieldIds()) {
            Object value = message.navigate(id).get();
            if (GiccSubfieldTable.isSubfield(id)) {
                declare(builder, (NumericFieldId) id, value, table.row(((NumericFieldId) id).number()), charset);
            } else {
                refuse(builder, id, "field " + id.asText() + " is not a subfield number from 0 to 99");
            }
        }
        return builder.build();
    }

    // -----------------------------------------------------------------------
    // The walk through a content
    // -----------------------------------------------------------------------

    /**
     * The subfields of one list.
     *
     * @param items   the subfields read, in wire order. When the walk failed inside a nested list, that one is last.
     * @param failure the error that stopped the walk, with an absolute offset; none at the end of the list.
     */
    private record Scan(List<Item> items, Option<ParseError> failure) {
    }

    /**
     * One subfield.
     *
     * @param number the number.
     * @param start  the absolute offset of the data.
     * @param length the length of the data.
     * @param nested the content of a nested list; none for a value.
     */
    private record Item(int number, int start, int length, Option<Scan> nested) {
    }

    private static Scan scan(PacqBuf buf, int start, int end, GiccSubfieldTable<?> table) {
        List<Item> items = new ArrayList<>();
        int offset = start;
        while (offset < end) {
            Either<ParseError, Integer> length = length(buf, offset, end);
            if (length.isLeft()) {
                return new Scan(items, Option.some(length.getLeft()));
            }
            int numberStart = offset + LENGTH_DIGITS;
            Either<ParseError, Integer> number = digits(buf, numberStart, NUMBER_DIGITS, "the subfield number");
            if (number.isLeft()) {
                return new Scan(items, Option.some(number.getLeft()));
            }
            int dataStart = numberStart + NUMBER_DIGITS;
            int next = numberStart + length.get();
            Option<Scan> nested = table.row(number.get()).content() instanceof Nested content
                    ? Option.some(scan(buf, dataStart, next, content.table()))
                    : Option.none();
            items.add(new Item(number.get(), dataStart, next - dataStart, nested));
            Option<ParseError> failure = nested.flatMap(Scan::failure);
            if (failure.isDefined()) {
                return new Scan(items, failure);
            }
            offset = next;
        }
        return new Scan(items, Option.none());
    }

    /** Returns the length of the number and the data, which the content has. */
    private static Either<ParseError, Integer> length(PacqBuf buf, int offset, int end) {
        int readable = end - offset;
        if (readable < LENGTH_DIGITS) {
            return Either.left(ParseError.of(offset, LENGTH_DIGITS + " digits of a subfield length",
                    readable + " bytes"));
        }
        // No error has the length that was read: in a wrong content it can be a part of a card number.
        return digits(buf, offset, LENGTH_DIGITS, "a subfield length").flatMap(length -> {
            if (length < NUMBER_DIGITS) {
                return Either.left(ParseError.of(offset, "a subfield length of at least " + NUMBER_DIGITS,
                        "a smaller one"));
            }
            int rest = readable - LENGTH_DIGITS;
            return length > rest
                    ? Either.left(ParseError.of(offset, "a subfield length up to the " + rest + " bytes behind it",
                            "a larger one"))
                    : Either.right(length);
        });
    }

    /** Returns the number that {@code count} EBCDIC digits give; the buffer has these bytes. */
    private static Either<ParseError, Integer> digits(PacqBuf buf, int offset, int count, String what) {
        int value = 0;
        for (int i = 0; i < count; i++) {
            int digit = buf.getUnsignedByte(offset + i) - ZERO;
            if (digit < 0 || digit > 9) {
                return Either.left(ParseError.of(offset + i, "an EBCDIC digit of " + what, "another byte"));
            }
            value = 10 * value + digit;
        }
        return Either.right(value);
    }

    // -----------------------------------------------------------------------
    // The spec of one content
    // -----------------------------------------------------------------------

    private static <S> PacqSpec.Builder<S> newBuilder(GiccSubfieldTable<S> table) {
        return PacqSpec.builder(table.marker()).allowRepeats();
    }

    /**
     * Returns the spec that reads the subfields and then fails as the walk did.
     *
     * @param base the absolute offset at which the content starts.
     */
    private static <S> PacqSpec<S> reader(Scan scan, int base, GiccSubfieldTable<S> table, Charset charset) {
        PacqSpec.Builder<S> builder = newBuilder(table);
        for (Item item : scan.items()) {
            NumericFieldId id = new NumericFieldId(item.number());
            Row row = table.row(item.number());
            if (row.content() instanceof Nested nested) {
                declareNested(builder, id, row, item.length(),
                        nestedReader(item.nested().get(), item.start(), nested.table(), charset));
            } else if (row.content() instanceof Text) {
                declareText(builder, id, row, item.length(), charset);
            } else {
                declareBytes(builder, id, row, item.length());
            }
        }
        scan.failure().forEach(error -> builder.failWith(
                ParseError.of(error.byteOffset() - base, error.expected(), error.observed())));
        return builder.build();
    }

    private static <C> PacqSpec<C> nestedReader(Scan scan, int base, GiccSubfieldTable<C> table, Charset inherited) {
        return reader(scan, base, table, table.charsetWithin(inherited));
    }

    /** Declares a subfield for writing {@code value}, whose type is checked when it is written. */
    private static <S> void declare(PacqSpec.Builder<S> builder, NumericFieldId id, Object value, Row row,
                                    Charset charset) {
        if (row.content() instanceof Nested nested) {
            if (value instanceof Message<?> content) {
                declareNested(builder, id, row, 0, nestedWriter(content, nested.table(), charset));
            } else {
                refuse(builder, id, label(id, row) + ": expected a nested message, got "
                        + value.getClass().getSimpleName());
            }
        } else if (row.content() instanceof Text) {
            declareText(builder, id, row, value instanceof String text ? text.length() : 0, charset);
        } else {
            declareBytes(builder, id, row, value instanceof byte[] bytes ? bytes.length : 0);
        }
    }

    private static <C> PacqSpec<C> nestedWriter(Message<?> content, GiccSubfieldTable<C> table, Charset inherited) {
        // The marker type is not known at run time. A key of another format is refused as any other wrong one.
        @SuppressWarnings("unchecked")
        Message<C> typed = (Message<C>) content;
        return childSpec(typed, table, table.charsetWithin(inherited));
    }

    private static <S> void declareText(PacqSpec.Builder<S> builder, NumericFieldId id, Row row, int length,
                                        Charset charset) {
        builder.withField(FieldKey.<S, String>of(id),
                new PartLayer<>(label(id, row), String.class, Layers.text(length, charset)));
        finish(builder, id, row);
    }

    private static <S> void declareBytes(PacqSpec.Builder<S> builder, NumericFieldId id, Row row, int length) {
        builder.withField(FieldKey.<S, byte[]>of(id),
                new PartLayer<>(label(id, row), byte[].class, Layers.fixedBytes(length)));
        finish(builder, id, row);
    }

    private static <S, C> void declareNested(PacqSpec.Builder<S> builder, NumericFieldId id, Row row, int length,
                                             PacqSpec<C> content) {
        builder.withChildFormat(FieldKey.<S, Message<C>>of(id), length, content);
        finish(builder, id, row);
    }

    /** Adds to the subfield declared last what does not depend on the type of its value. */
    private static <S> void finish(PacqSpec.Builder<S> builder, NumericFieldId id, Row row) {
        builder.prefix(PrefixKind.LENGTH, LENGTH_DIGITS, SubfieldCodec::writeLength)
                .prefix(PrefixKind.TAG, NUMBER_DIGITS,
                        length -> Outcome.success(ebcdic(id.number(), NUMBER_DIGITS)))
                .censor(row.sensitivity());
        row.name().forEach(builder::name);
    }

    private static Outcome<byte[]> writeLength(int dataLength) {
        return dataLength <= LARGEST_DATA
                ? Outcome.success(ebcdic(dataLength + NUMBER_DIGITS, LENGTH_DIGITS))
                : Outcome.failure(SerializationError.of(
                        "expected at most " + LARGEST_DATA + " bytes of data, got " + dataLength));
    }

    private static byte[] ebcdic(int value, int count) {
        byte[] digits = new byte[count];
        int rest = value;
        for (int i = count - 1; i >= 0; i--) {
            digits[i] = (byte) (ZERO + rest % 10);
            rest /= 10;
        }
        return digits;
    }

    private static String label(NumericFieldId id, Row row) {
        return "subfield " + id.asText() + row.name().map(name -> " (" + name + ")").getOrElse("");
    }

    private static <S> void refuse(PacqSpec.Builder<S> builder, FieldId id, String reason) {
        builder.withField(FieldKey.<S, Object>of(id), new Refused(reason));
    }

    /**
     * Stands for a value that cannot be a subfield, so that it is reported when the spec writes.
     *
     * <h2>Thread Safety</h2>
     * <p>Immutable — safe for concurrent use.</p>
     */
    private record Refused(String reason) implements Layer<PacqBuf, Object> {

        @Override
        public Outcome<Object> parse(PacqBuf input, ParseCtx ctx) {
            return Outcome.failure(ParseError.of(ctx.absoluteOffset(), "a subfield", reason));
        }

        @Override
        public Outcome<PacqBuf> serialize(Object value, SerCtx ctx) {
            return Outcome.failure(SerializationError.of("serialize: " + reason));
        }
    }
}
