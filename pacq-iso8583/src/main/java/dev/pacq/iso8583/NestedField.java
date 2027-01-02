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

import cz.gil.outcome.Outcome;
import dev.pacq.core.FieldKey;
import dev.pacq.core.Message;
import dev.pacq.core.MessageBuilder;
import dev.pacq.core.PacqBuf;
import dev.pacq.core.PacqSpec;
import dev.pacq.core.field.PrefixKind;
import dev.pacq.core.layer.Layer;
import dev.pacq.core.layer.Layers;
import dev.pacq.core.layer.ParseCtx;
import dev.pacq.core.outcome.ParseError;
import dev.pacq.core.outcome.SerializationError;
import dev.pacq.core.sensitivity.FieldSensitivity;

import java.util.Objects;
import java.util.function.Function;

/**
 * A field whose content is a message of another format, for example EMV data in field 55. Its value is the
 * nested {@link Message}, and its fields are nodes below the field in the tree.
 *
 * <pre>{@code
 * FieldKey<MyDialect, Message<EmvBerTlvSpec>> CHIP = FieldKey.of(55);
 * builder.field(CHIP, "Chip data", NestedField.variable(3, 255, EmvBerTlvSpec::childSpec, EmvBerTlvSpec::childSpec))
 * }</pre>
 *
 * <p>The nested format gives two functions. The one for reading gets the content, with the reader index at 0,
 * and returns the spec that reads it; error offsets of that spec count from the start of the content. The one
 * for writing gets the nested message and returns the spec that writes it. Neither may return {@code null}. An
 * exception of a function passes through to the caller, so it must not throw on bad content.
 *
 * <p><strong>Error in the content.</strong> The parse fails with an error at the start of the content, and
 * {@link ParseError#deepest()} has the absolute offset of the bad byte. The tree keeps what was read of the
 * content. A content that the end of the message cuts is not read in part.
 *
 * <p>With {@link #keepUnreadable()} such a content does not fail the message. The value of the field is then a
 * nested message with the one field {@link #UNREADABLE}, which holds all bytes of the content, and the tree
 * shows one node over them instead of what was read before the error. The next fields are read, and the block
 * is written back with the same bytes. A wrong or cut length of the field itself is still an error.
 *
 * <p><strong>Code page.</strong> The one of the {@link FieldTable} is not passed to the nested format. Set it
 * there too, in the spec that the two functions return.
 *
 * <p><strong>Nesting.</strong> The message is level 1 and the content of the field level 2 of the depth limit
 * ({@link PacqSpec.Builder#withDepthLimit(int)}, 100 by default), for reading and for writing. So 98 EMV
 * templates fit inside each other in a field. A deeper content is an error in the content.
 *
 * <p><strong>Sensitivity.</strong> The one of the field holds for everything nested in it, unless the nested
 * field declares a stronger one: {@code NONE < MASKED < CUSTOM < HIDDEN}. So a field without
 * {@link FieldTable.Builder#censor} shows stars for every nested value that its format does not hide or put
 * through its own mask. {@code censor(FieldSensitivity.none())} leaves the decision to the nested format. A
 * custom mask gets each nested value alone and replaces the stars of the nested format, so it can show more
 * than {@code none()} does: {@code SensitivityMasks.pan()} over EMV data shows the last 8 digits of the PAN in
 * tag 5A. Of a content in hex text it gets the characters of the value, not the octets. Use {@code masked()},
 * {@code hidden()} or {@code none()} here. A block under {@link #UNREADABLE} is
 * never shown: it is masked, also with {@code none()}, and hidden when the field is hidden or has a custom mask,
 * which does not get these bytes.
 *
 * <h2>Thread Safety</h2>
 * <p>Immutable — safe for concurrent use if the two functions are.</p>
 *
 * @param <C> the marker type of the nested format.
 */
public final class NestedField<C> extends FieldForm<Message<C>> {

    /**
     * The key of the whole content of a field that its format could not read, in the nested message that
     * {@link #keepUnreadable()} gives for it. The nested format must not have a field of this id.
     */
    public static final FieldKey<Object, byte[]> UNREADABLE = FieldKey.of("UNREADABLE");

    /** Digits of the length prefix, 0 for a fixed length. */
    private final int prefixDigits;

    /** The fixed or the largest length of the content in bytes. */
    private final int length;

    private final Function<PacqBuf, PacqSpec<C>> forReading;
    private final Function<Message<C>, PacqSpec<C>> forWriting;

    /** Whether a content that cannot be read is kept under {@link #UNREADABLE}. */
    private final boolean keepsUnreadable;

    private NestedField(int prefixDigits, int length,
                        Function<PacqBuf, PacqSpec<C>> forReading, Function<Message<C>, PacqSpec<C>> forWriting,
                        boolean keepsUnreadable) {
        super(Message.class);
        this.keepsUnreadable = keepsUnreadable;
        this.prefixDigits = prefixDigits;
        this.length = length;
        // Refuses a wrong argument here, not at the first message.
        envelope(FieldTable.Settings.DEFAULT);
        this.forReading = Objects.requireNonNull(forReading, "forReading");
        this.forWriting = Objects.requireNonNull(forWriting, "forWriting");
    }

    /**
     * Returns a nested format whose content has a fixed length.
     *
     * @param length     the length of the content in bytes; must be &ge; 0.
     * @param forReading returns the spec that reads the given content; must not be {@code null}.
     * @param forWriting returns the spec that writes the given message; must not be {@code null}.
     * @param <C>        the marker type of the nested format.
     * @return the form.
     * @throws IllegalArgumentException if {@code length} is negative.
     * @throws NullPointerException     if a function is {@code null}.
     */
    public static <C> NestedField<C> fixed(int length, Function<PacqBuf, PacqSpec<C>> forReading,
                                           Function<Message<C>, PacqSpec<C>> forWriting) {
        return new NestedField<>(0, length, forReading, forWriting, false);
    }

    /**
     * Returns a nested format behind the length of its content in decimal digits, in ASCII unless the table says
     * otherwise, see {@link FieldTable.Builder#lengthPrefixes(LengthEncoding)}. The lengths inside the content are
     * up to its format.
     *
     * @param prefixDigits the number of prefix digits; must be in {@code [1, 9]}.
     * @param maxLength    the largest length of the content in bytes, for reading and for writing; must not
     *                     be negative or exceed what the prefix can encode.
     * @param forReading   returns the spec that reads the given content; must not be {@code null}.
     * @param forWriting   returns the spec that writes the given message; must not be {@code null}.
     * @param <C>          the marker type of the nested format.
     * @return the form.
     * @throws IllegalArgumentException if a number is out of its range.
     * @throws NullPointerException     if a function is {@code null}.
     */
    public static <C> NestedField<C> variable(int prefixDigits, int maxLength,
                                              Function<PacqBuf, PacqSpec<C>> forReading,
                                              Function<Message<C>, PacqSpec<C>> forWriting) {
        if (prefixDigits < 1) {
            throw new IllegalArgumentException("prefixDigits must be in [1, 9], got: " + prefixDigits);
        }
        return new NestedField<>(prefixDigits, maxLength, forReading, forWriting, false);
    }

    /**
     * Returns this form with one change: a content that its format cannot read, or that is nested too deep, does
     * not fail the message. All its bytes are kept under {@link #UNREADABLE} and written back unchanged. The
     * reason why it could not be read is not reported.
     *
     * <pre>{@code
     * NestedField.variable(3, 255, EmvBerTlvSpec::childSpec, EmvBerTlvSpec::childSpec).keepUnreadable()
     * }</pre>
     *
     * <p>A nested message that holds only {@code UNREADABLE} is written as its bytes, with the length checks of
     * the field and without the function for writing. {@code UNREADABLE} together with another field is an error.
     *
     * <p>Each content is read twice: to find out whether it can be read, and with the message.
     *
     * @return the form; this one does not change.
     */
    public NestedField<C> keepUnreadable() {
        return new NestedField<>(prefixDigits, length, forReading, forWriting, true);
    }

    /** Returns the layer that reads and writes the content as bytes with its length prefix, and checks its length. */
    private Layer<PacqBuf, byte[]> envelope(FieldTable.Settings settings) {
        return BinaryField.layer(prefixDigits, length, settings);
    }

    @Override
    <S> int declare(PacqSpec.Builder<S> spec, FieldTable.Row<Message<C>> row, PacqBuf message, int offset,
                    FieldTable.Settings settings) {
        PacqBuf rest = message.slice(offset, message.writerIndex() - offset);
        Outcome<byte[]> content = envelope(settings).parse(rest, ParseCtx.at(offset));
        if (content.isFailure()) {
            spec.failWith(named((ParseError) content.causeOption().get(), row.label()));
            return BitmapWalker.STOP;
        }
        FieldKey<S, Message<C>> key = FieldKey.of(row.number());
        int contentLength = content.get().length;
        PacqSpec<C> nested = Objects.requireNonNull(forReading.apply(PacqBuf.wrap(content.get())),
                () -> "forReading returned null for " + row.label());
        PacqSpec<C> reader = keepsUnreadable && !canReadAsChild(nested, content.get())
                ? blockSpec(contentLength, row.sensitivity())
                : nested;
        spec.withChildFormat(key, contentLength, reader)
                .name(row.name())
                .censor(row.sensitivity());
        if (prefixDigits > 0) {
            spec.prefix(PrefixKind.LENGTH, prefixDigits);
        }
        return offset + prefixDigits + contentLength;
    }

    /**
     * Returns whether {@code nested} reads the content at the level of the field. It is read as the field of a
     * one-field message, which is the level it has in the message: a {@link FieldTable} is always the outermost
     * format of a parse, with the default depth limit.
     */
    private boolean canReadAsChild(PacqSpec<C> nested, byte[] content) {
        return PacqSpec.<NestedField<C>>builder(this)
                .withChildFormat(FieldKey.<NestedField<C>, Message<C>>of("content"), content.length, nested).build()
                .parse(PacqBuf.wrap(content)).isSuccess();
    }

    /** Returns the spec that reads a content of {@code length} bytes as one block that is never shown. */
    private static <C> PacqSpec<C> blockSpec(int length, FieldSensitivity field) {
        // A custom mask of the field is stronger than masked and would get the bytes of the block.
        boolean strongerThanMasked = FieldSensitivity.severityRank(field)
                > FieldSensitivity.severityRank(FieldSensitivity.masked());
        PacqSpec<?> block = PacqSpec.<Object>builder(UNREADABLE)
                .withField(UNREADABLE, Layers.fixedBytes(length)).name("Unreadable content")
                .censor(strongerThanMasked ? FieldSensitivity.hidden() : FieldSensitivity.masked())
                .build();
        // The marker type exists only at compile time, and a key of Object is a key of every format.
        @SuppressWarnings("unchecked")
        PacqSpec<C> typed = (PacqSpec<C>) block;
        return typed;
    }

    /** Returns the bytes of the field for a message with {@link #UNREADABLE}. */
    private Outcome<byte[]> writeBlock(Message<C> value, FieldTable.Settings settings) {
        int fields = value.fieldIds().size();
        if (fields > 1) {
            return Outcome.failure(SerializationError.of(
                    "UNREADABLE must be the only field of its message, got " + fields + " fields"));
        }
        // A caller can put a value of another type under another key of the same id.
        return value.navigate(UNREADABLE.id()).get() instanceof byte[] content
                ? encode(envelope(settings), content)
                : Outcome.failure(SerializationError.of("expected a byte[] under UNREADABLE"));
    }

    @Override
    Outcome<byte[]> write(Message<C> value, FieldTable.Settings settings) {
        if (keepsUnreadable && value.fieldIds().contains(UNREADABLE.id())) {
            return writeBlock(value, settings);
        }
        PacqSpec<C> nested = Objects.requireNonNull(forWriting.apply(value), "forWriting returned null");
        Outcome<byte[]> content = writeAsChild(nested, value);
        if (content.isFailure()) {
            // The error of the content alone is shorter. It has none when only the level of the field is too much.
            Outcome<byte[]> alone = nested.serialize(value);
            return alone.isFailure() ? alone : content;
        }
        return encode(envelope(settings), content.get());
    }

    /**
     * Writes the content as the field of a one-field message, so that the field takes a nesting level as it
     * does in {@link #declare}.
     */
    private Outcome<byte[]> writeAsChild(PacqSpec<C> nested, Message<C> value) {
        FieldKey<NestedField<C>, Message<C>> content = FieldKey.of("content");
        // The length is for reading only.
        return PacqSpec.<NestedField<C>>builder(this).withChildFormat(content, 0, nested).build()
                .serialize(MessageBuilder.<NestedField<C>>forSpec(this).withField(content, value).build());
    }
}
