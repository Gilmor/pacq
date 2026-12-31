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
import io.vavr.control.Option;

import java.nio.charset.Charset;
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
 * <p><strong>Nesting.</strong> The message is level 1 and the content of the field level 2 of the depth limit
 * ({@link PacqSpec.Builder#withDepthLimit(int)}, 100 by default), for reading and for writing. So 98 EMV
 * templates fit inside each other in a field. A deeper content is an error.
 *
 * <p><strong>Sensitivity.</strong> The one of the field holds for everything nested in it, unless the nested
 * field declares a stronger one: {@code NONE < MASKED < CUSTOM < HIDDEN}. So a field without
 * {@link FieldTable.Builder#censor} shows stars for every nested value that its format does not hide or put
 * through its own mask. {@code censor(FieldSensitivity.none())} leaves the decision to the nested format. A
 * custom mask gets each nested value alone and replaces the stars of the nested format, so it can show more
 * than {@code none()} does: {@code SensitivityMasks.pan()} over EMV data shows the last 8 digits of the PAN in
 * tag 5A. Use {@code masked()}, {@code hidden()} or {@code none()} here.
 *
 * <h2>Thread Safety</h2>
 * <p>Immutable — safe for concurrent use if the two functions are.</p>
 *
 * @param <C> the marker type of the nested format.
 */
public final class NestedField<C> extends FieldForm<Message<C>> {

    private static final int MAX_PREFIX_DIGITS = 9;

    /** Digits of the length prefix, 0 for a fixed length. */
    private final int prefixDigits;

    /** Reads and writes the content as bytes with its length prefix, and checks its length. */
    private final Layer<PacqBuf, byte[]> envelope;

    private final Function<PacqBuf, PacqSpec<C>> forReading;
    private final Function<Message<C>, PacqSpec<C>> forWriting;

    private NestedField(int prefixDigits, Layer<PacqBuf, byte[]> envelope,
                        Function<PacqBuf, PacqSpec<C>> forReading, Function<Message<C>, PacqSpec<C>> forWriting) {
        super(Message.class);
        this.prefixDigits = prefixDigits;
        this.envelope = envelope;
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
        return new NestedField<>(0, Layers.fixedBytes(length), forReading, forWriting);
    }

    /**
     * Returns a nested format behind the length of its content in ASCII decimal digits.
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
        if (prefixDigits < 1 || prefixDigits > MAX_PREFIX_DIGITS) {
            throw new IllegalArgumentException("prefixDigits must be in [1, 9], got: " + prefixDigits);
        }
        return new NestedField<>(prefixDigits, new LlvarBinaryCodec.VarLenBinaryLayer(prefixDigits, maxLength),
                forReading, forWriting);
    }

    @Override
    <S> int declare(PacqSpec.Builder<S> spec, FieldTable.Row<Message<C>> row, PacqBuf message, int offset,
                    Option<Charset> tableCharset) {
        PacqBuf rest = message.slice(offset, message.writerIndex() - offset);
        Outcome<byte[]> content = envelope.parse(rest, ParseCtx.at(offset));
        if (content.isFailure()) {
            spec.failWith(named((ParseError) content.causeOption().get(), row.label()));
            return BitmapWalker.STOP;
        }
        FieldKey<S, Message<C>> key = FieldKey.of(row.number());
        int length = content.get().length;
        PacqSpec<C> nested = Objects.requireNonNull(forReading.apply(PacqBuf.wrap(content.get())),
                () -> "forReading returned null for " + row.label());
        spec.withChildFormat(key, length, nested)
                .name(row.name())
                .censor(row.sensitivity());
        if (prefixDigits > 0) {
            spec.prefix(PrefixKind.LENGTH, prefixDigits);
        }
        return offset + prefixDigits + length;
    }

    @Override
    Outcome<byte[]> write(Message<C> value, Option<Charset> tableCharset) {
        PacqSpec<C> nested = Objects.requireNonNull(forWriting.apply(value), "forWriting returned null");
        Outcome<byte[]> content = writeAsChild(nested, value);
        if (content.isFailure()) {
            // The error of the content alone is shorter. It has none when only the level of the field is too much.
            Outcome<byte[]> alone = nested.serialize(value);
            return alone.isFailure() ? alone : content;
        }
        return encode(envelope, content.get());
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
