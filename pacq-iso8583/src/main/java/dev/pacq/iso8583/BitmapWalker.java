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

import dev.pacq.core.FieldKey;
import dev.pacq.core.PacqBuf;
import dev.pacq.core.PacqSpec;
import dev.pacq.core.layer.Layers;
import dev.pacq.core.outcome.ParseError;

import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.SortedSet;
import java.util.TreeSet;

/**
 * Assembles the {@link PacqSpec} of one message of a bitmap format: the headers in front of the
 * bitmap, the bitmap, and the fields it announces in ascending order. The message is only peeked,
 * its reader index does not move. How a field is declared is up to the caller, so every format keeps
 * its own field table.
 *
 * <pre>{@code
 * PacqSpec<Iso8583Spec> spec = BitmapWalker.of(MARKER, buf)
 *         .header(MTI, 4, "MTI")
 *         .bitmap(BitmapEncoding.BINARY, true, (builder, length) -> addBitmap(builder, length))
 *         .fields("a declared field number", "bitmap bit set for undeclared field ", (builder, number) -> ...);
 * }</pre>
 *
 * <p><strong>Malformed input</strong> never throws. A header that is cut or begins with other characters,
 * a bitmap that is cut or is not hexadecimal, and a bit set for an undeclared field end the assembly: the
 * spec then fails with the error at the byte offset, and its tree holds everything declared before it.
 *
 * <h2>Thread Safety</h2>
 * <p>Mutable and for one message — not safe for concurrent use.</p>
 *
 * @param <S> the format's marker type.
 */
public final class BitmapWalker<S> {

    /**
     * Returned by an {@link OffsetStep}: the end of this field cannot be told, so the walk ends with it.
     * The walker adds no error; the step has to declare a field that fails there.
     */
    public static final int STOP = -1;

    /** Returned by an {@link OffsetStep}: the format does not declare this field number. */
    public static final int UNDECLARED = -2;

    private static final int SECONDARY_BASE = 65;

    private final PacqBuf message;
    private final PacqSpec.Builder<S> builder;

    /** What an absolute offset is reduced by in an error: 0, or the reader index of a content. */
    private final int errorOrigin;

    private final SortedSet<Integer> present = new TreeSet<>();
    private int offset;
    private boolean ended;

    private BitmapWalker(S marker, PacqBuf message, int errorOrigin) {
        this.message = message;
        this.builder = PacqSpec.builder(marker);
        this.errorOrigin = errorOrigin;
        this.offset = message.readerIndex();
    }

    /** Declares the bitmap in the spec of the message. */
    @FunctionalInterface
    public interface BitmapStep<S> {

        /**
         * Declares the bitmap.
         *
         * @param builder the spec under assembly.
         * @param length  the bytes the whole bitmap takes in the message.
         */
        void declare(PacqSpec.Builder<S> builder, int length);
    }

    /** Declares one field of a format whose fields do not depend on their position. */
    @FunctionalInterface
    public interface FieldStep<S> {

        /**
         * Declares one field.
         *
         * @param builder the spec under assembly.
         * @param number  the field number.
         * @return {@code false} when the format does not declare this number.
         */
        boolean declare(PacqSpec.Builder<S> builder, int number);
    }

    /** Declares one field of a format that has to know where the field starts, to look into it. */
    @FunctionalInterface
    public interface OffsetStep<S> {

        /**
         * Declares one field.
         *
         * @param builder the spec under assembly.
         * @param number  the field number.
         * @param offset  the absolute offset where the field starts.
         * @return the absolute offset behind the field, {@link #STOP} or {@link #UNDECLARED}.
         */
        int declare(PacqSpec.Builder<S> builder, int number, int offset);
    }

    /**
     * Starts a walk over a whole message.
     *
     * @param marker  the format's marker; must not be {@code null}.
     * @param message the message from its reader index on; must not be {@code null}.
     * @param <S>     the format's marker type.
     * @return the walker.
     */
    public static <S> BitmapWalker<S> of(S marker, PacqBuf message) {
        return new BitmapWalker<>(Objects.requireNonNull(marker, "marker"),
                Objects.requireNonNull(message, "message"), 0);
    }

    /**
     * Starts a walk over the content of a field, for a child spec. Its errors count from the start of
     * the content, as a child spec needs it.
     *
     * @param marker  the content's marker; must not be {@code null}.
     * @param content the content from its reader index on; must not be {@code null}.
     * @param <S>     the content's marker type.
     * @return the walker.
     */
    public static <S> BitmapWalker<S> ofContent(S marker, PacqBuf content) {
        return new BitmapWalker<>(Objects.requireNonNull(marker, "marker"),
                Objects.requireNonNull(content, "content"), content.readerIndex());
    }

    /**
     * Declares a fixed-length ASCII text in front of the bitmap.
     *
     * @param key    the key of the text; must not be {@code null}.
     * @param length its length in bytes.
     * @param name   what an error calls it; must not be {@code null}.
     * @return this walker.
     */
    public BitmapWalker<S> header(FieldKey<S, String> key, int length, String name) {
        return header(key, length, name, "");
    }

    /**
     * Declares a fixed-length ASCII text in front of the bitmap that has to begin with given
     * characters.
     *
     * @param key     the key of the text; must not be {@code null}.
     * @param length  its length in bytes.
     * @param name    what an error calls it; must not be {@code null}.
     * @param opening the characters it begins with; must not be {@code null}.
     * @return this walker.
     */
    public BitmapWalker<S> header(FieldKey<S, String> key, int length, String name, String opening) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(opening, "opening");
        if (ended || isCut(length, name)) {
            return this;
        }
        String start = new String(message.getBytes(offset, opening.length()), StandardCharsets.ISO_8859_1);
        if (!start.equals(opening)) {
            return end(offset, '"' + opening + "\" (" + name + ")", "other characters");
        }
        builder.withField(key, Layers.asciiText(length));
        offset += length;
        return this;
    }

    /**
     * Reads the bitmap and declares it.
     *
     * @param encoding  how the message carries it; must not be {@code null}.
     * @param secondary whether bit 1 announces a second block; when {@code false}, bit 1 is ignored.
     * @param step      declares the bitmap; must not be {@code null}.
     * @return this walker.
     */
    public BitmapWalker<S> bitmap(BitmapEncoding encoding, boolean secondary, BitmapStep<S> step) {
        Objects.requireNonNull(encoding, "encoding");
        Objects.requireNonNull(step, "step");
        int blockLength = encoding.blockLength();
        if (ended || isCut(blockLength, secondary ? "primary bitmap" : "bitmap") || isInvalid(encoding, offset)) {
            return this;
        }
        byte[] primary = encoding.decode(message.getBytes(offset, blockLength));
        present.addAll(Bitmap.decode(primary, 1));
        present.remove(1);
        int length = blockLength;
        if (secondary && Bitmap.hasSecondaryIndicator(primary)) {
            length = 2 * blockLength;
            if (isCut(length, "bitmap") || isInvalid(encoding, offset + blockLength)) {
                return this;
            }
            present.addAll(Bitmap.decode(
                    encoding.decode(message.getBytes(offset + blockLength, blockLength)), SECONDARY_BASE));
        }
        step.declare(builder, length);
        offset += length;
        return this;
    }

    /**
     * Declares the announced fields in ascending order and builds the spec.
     *
     * @param expected what the error of an undeclared field expects; must not be {@code null}.
     * @param observed what that error observed, followed by the field number; must not be {@code null}.
     * @param step     declares one field; must not be {@code null}.
     * @return the spec of this message.
     */
    public PacqSpec<S> fields(String expected, String observed, FieldStep<S> step) {
        Objects.requireNonNull(step, "step");
        return fieldsAt(expected, observed, (spec, number, start) -> step.declare(spec, number) ? start : UNDECLARED);
    }

    /**
     * Declares the announced fields in ascending order, each with the offset where it starts, and
     * builds the spec.
     *
     * @param expected what the error of an undeclared field expects; must not be {@code null}.
     * @param observed what that error observed, followed by the field number; must not be {@code null}.
     * @param step     declares one field; must not be {@code null}.
     * @return the spec of this message.
     */
    public PacqSpec<S> fieldsAt(String expected, String observed, OffsetStep<S> step) {
        Objects.requireNonNull(expected, "expected");
        Objects.requireNonNull(observed, "observed");
        Objects.requireNonNull(step, "step");
        if (!ended) {
            for (int number : present) {
                offset = step.declare(builder, number, offset);
                if (offset == UNDECLARED) {
                    builder.failAtUnknown(expected, observed + number);
                }
                if (offset < 0) {
                    break;
                }
            }
        }
        return builder.build();
    }

    /**
     * Returns the offset behind a field with ASCII length digits or of a fixed length, for an
     * {@link OffsetStep}.
     *
     * @param message      the message; must not be {@code null}.
     * @param offset       the absolute offset where the field starts.
     * @param prefixDigits the number of length digits, 0 for a fixed length; at most 9.
     * @param length       the largest length of the value, or the fixed one.
     * @return the absolute offset behind the field, or {@link #STOP} when the message is too short, the
     *         prefix is not a number or the value is longer than {@code length}: the layer of the field
     *         fails there.
     */
    public static int offsetBehind(PacqBuf message, int offset, int prefixDigits, int length) {
        Objects.requireNonNull(message, "message");
        long end = message.writerIndex();
        long valueStart = (long) offset + prefixDigits;
        if (valueStart > end) {
            return STOP;
        }
        int valueLength = length;
        if (prefixDigits > 0) {
            valueLength = 0;
            for (byte digit : message.getBytes(offset, prefixDigits)) {
                if (digit < '0' || digit > '9') {
                    return STOP;
                }
                valueLength = 10 * valueLength + digit - '0';
            }
        }
        return valueLength <= length && valueStart + valueLength <= end ? (int) valueStart + valueLength : STOP;
    }

    private boolean isCut(int length, String name) {
        int readable = message.writerIndex() - offset;
        if (readable < length) {
            end(offset, length + " bytes (" + name + ")", readable + " readable");
        }
        return ended;
    }

    private boolean isInvalid(BitmapEncoding encoding, int start) {
        int invalid = encoding.firstInvalid(message.getBytes(start, encoding.blockLength()));
        if (invalid >= 0) {
            end(start + invalid, "a hexadecimal character (bitmap)", "another character");
        }
        return ended;
    }

    private BitmapWalker<S> end(int at, String expected, String observed) {
        builder.failWith(ParseError.of(at - errorOrigin, expected, observed));
        ended = true;
        return this;
    }
}
