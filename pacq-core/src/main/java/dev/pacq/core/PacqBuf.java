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
package dev.pacq.core;

import org.jspecify.annotations.NullMarked;

import java.util.Arrays;
import java.util.Objects;

/**
 * A heap-only byte buffer with reader and writer indexes, mark/reset, and zero-copy slicing.
 *
 * <p>Instances are created exclusively via static factory methods:
 * {@link #wrap(byte[])}, {@link #copyOf(byte[])}, and {@link #allocate(int)}.
 * No public constructor is provided.
 *
 * <p>All multi-byte accessors use big-endian byte order, matching network/payment-protocol
 * conventions.
 *
 * <h2>Thread Safety</h2>
 * <p>Instances are not thread-safe; do not share a {@code PacqBuf} across threads
 * without external synchronization.</p>
 */
@NullMarked
public final class PacqBuf {

    private final byte[] array;
    private final int offset;
    private final int capacity;
    private int readerIndex;
    private int writerIndex;
    private int markedReaderIndex;

    /**
     * Private constructor — callers use the static factory methods.
     *
     * @param array       the backing byte array.
     * @param offset      the base offset into {@code array} for this buffer.
     * @param capacity    the number of bytes visible through this buffer.
     * @param writerIndex the initial writer index.
     */
    private PacqBuf(byte[] array, int offset, int capacity, int writerIndex) {
        this.array = array;
        this.offset = offset;
        this.capacity = capacity;
        this.readerIndex = 0;
        this.markedReaderIndex = 0;
        this.writerIndex = writerIndex;
    }

    // -----------------------------------------------------------------------
    // Static factories
    // -----------------------------------------------------------------------

    /**
     * Wraps the given array directly without copying (zero-copy, ownership-transfer).
     *
     * <p><strong>Ownership transfer:</strong> the caller must not read or mutate the
     * supplied array after invoking this method. Any subsequent access through the
     * original reference produces undefined behaviour. For safe isolation use
     * {@link #copyOf(byte[])} instead.
     *
     * @param bytes the array to wrap; must not be {@code null}.
     * @return a new {@code PacqBuf} backed directly by {@code bytes}, with
     *         {@code readerIndex == 0} and {@code writerIndex == bytes.length}.
     * @throws NullPointerException if {@code bytes} is {@code null}.
     */
    public static PacqBuf wrap(byte[] bytes) {
        Objects.requireNonNull(bytes, "bytes");
        return new PacqBuf(bytes, 0, bytes.length, bytes.length);
    }

    /**
     * Creates a new buffer containing a defensive copy of the given array.
     *
     * <p>The returned buffer is isolated from the caller; subsequent mutations of
     * {@code bytes} are not visible through the buffer.
     *
     * @param bytes the array to copy; must not be {@code null}.
     * @return a new {@code PacqBuf} backed by a fresh copy of {@code bytes}, with
     *         {@code readerIndex == 0} and {@code writerIndex == bytes.length}.
     * @throws NullPointerException if {@code bytes} is {@code null}.
     */
    public static PacqBuf copyOf(byte[] bytes) {
        Objects.requireNonNull(bytes, "bytes");
        byte[] copy = Arrays.copyOf(bytes, bytes.length);
        return new PacqBuf(copy, 0, copy.length, copy.length);
    }

    /**
     * Allocates a new buffer backed by a zero-filled array of the given capacity.
     *
     * <p>The returned buffer starts with {@code readerIndex == 0} and
     * {@code writerIndex == 0}; all bytes are available for writing.
     *
     * @param capacity the number of bytes to allocate; must be &ge; 0.
     * @return a new writable {@code PacqBuf} with the given capacity.
     * @throws IllegalArgumentException if {@code capacity} is negative.
     */
    public static PacqBuf allocate(int capacity) {
        if (capacity < 0) {
            throw new IllegalArgumentException("capacity must be >= 0, got: " + capacity);
        }
        return new PacqBuf(new byte[capacity], 0, capacity, 0);
    }

    // -----------------------------------------------------------------------
    // Index management
    // -----------------------------------------------------------------------

    /**
     * Returns the current reader index.
     *
     * @return the reader index, in {@code [0, writerIndex]}.
     */
    public int readerIndex() {
        return readerIndex;
    }

    /**
     * Sets the reader index to the given value.
     *
     * <p>The new reader index must satisfy {@code 0 <= newReaderIndex <= writerIndex}
     * so that {@code readableBytes()} is never negative.
     *
     * @param newReaderIndex the new reader index.
     * @throws IndexOutOfBoundsException if {@code newReaderIndex} is outside
     *         {@code [0, writerIndex]}.
     */
    public void readerIndex(int newReaderIndex) {
        if (newReaderIndex < 0 || newReaderIndex > writerIndex) {
            throw new IndexOutOfBoundsException(
                    "readerIndex " + newReaderIndex + " out of range [0, writerIndex(" + writerIndex + ")]");
        }
        this.readerIndex = newReaderIndex;
    }

    /**
     * Returns the current writer index.
     *
     * @return the writer index, in {@code [0, capacity]}.
     */
    public int writerIndex() {
        return writerIndex;
    }

    /**
     * Sets the writer index to the given value.
     *
     * <p>The new writer index must satisfy {@code readerIndex <= newWriterIndex <= capacity}
     * so that {@code readableBytes()} is never negative.
     *
     * @param newWriterIndex the new writer index.
     * @throws IndexOutOfBoundsException if {@code newWriterIndex} is outside
     *         {@code [readerIndex, capacity]}.
     */
    public void writerIndex(int newWriterIndex) {
        if (newWriterIndex < readerIndex || newWriterIndex > capacity) {
            throw new IndexOutOfBoundsException(
                    "writerIndex " + newWriterIndex + " out of range [readerIndex(" + readerIndex + "), " + capacity + "]");
        }
        this.writerIndex = newWriterIndex;
    }

    /**
     * Returns the number of bytes available for reading ({@code writerIndex - readerIndex}).
     *
     * @return the number of readable bytes.
     */
    public int readableBytes() {
        return writerIndex - readerIndex;
    }

    /**
     * Returns the total capacity of this buffer in bytes.
     *
     * @return the capacity.
     */
    public int capacity() {
        return capacity;
    }

    // -----------------------------------------------------------------------
    // Mark / reset
    // -----------------------------------------------------------------------

    /**
     * Records the current reader index so that it can be restored later via {@link #reset()}.
     */
    public void mark() {
        markedReaderIndex = readerIndex;
    }

    /**
     * Restores the reader index to the value recorded by the last {@link #mark()} call.
     *
     * <p>If {@link #mark()} has never been called the reader index is restored to {@code 0}.
     * The restoration is performed through the guarded {@link #readerIndex(int)} setter.
     * If the marked position now lies above the current writer index (for example, because
     * the writer index was lowered after the mark was taken), this method throws
     * {@code IndexOutOfBoundsException} rather than producing an invalid state.
     *
     * @throws IndexOutOfBoundsException if the marked reader index is greater than the
     *         current writer index.
     */
    public void reset() {
        readerIndex(markedReaderIndex);
    }

    // -----------------------------------------------------------------------
    // Zero-copy slice
    // -----------------------------------------------------------------------

    /**
     * Returns a new {@code PacqBuf} view sharing the same backing array, starting at the
     * given offset relative to this buffer, with the given length as its capacity.
     *
     * <p>No array copy occurs. Writes through either view are visible through the other
     * where the byte ranges overlap — this is the defined contract (shared array).
     *
     * <p>The returned slice has independent reader, writer, and mark indexes:
     * {@code readerIndex == 0}, {@code writerIndex == length}, and the implicit mark at
     * {@code 0} (the default, not inherited from the parent). Calling {@link #reset()} on
     * the slice before any {@link #mark()} will therefore restore the reader index to
     * {@code 0}, not to any position in the parent.
     *
     * @param sliceOffset the offset within this buffer at which the slice begins.
     * @param length      the number of bytes in the slice; must be &ge; 0.
     * @return a new {@code PacqBuf} view.
     * @throws IndexOutOfBoundsException if {@code [sliceOffset, sliceOffset + length)} exceeds
     *         this buffer's {@code [0, capacity)}.
     * @throws IllegalArgumentException  if {@code length} is negative.
     */
    public PacqBuf slice(int sliceOffset, int length) {
        if (length < 0) {
            throw new IllegalArgumentException("length must be >= 0, got: " + length);
        }
        checkBounds(sliceOffset, length);
        return new PacqBuf(this.array, this.offset + sliceOffset, length, length);
    }

    // -----------------------------------------------------------------------
    // Central bounds helper
    // -----------------------------------------------------------------------

    /**
     * Checks that the range {@code [index, index + width)} lies within {@code [0, capacity)}.
     *
     * @param index the starting index (relative to this buffer's view).
     * @param width the number of bytes in the access.
     * @throws IndexOutOfBoundsException if the range exceeds this buffer's capacity.
     */
    private void checkBounds(int index, int width) {
        if (index < 0 || width < 0 || (long) index + width > capacity) {
            throw new IndexOutOfBoundsException(
                    "index " + index + ", width " + width
                            + " out of bounds for capacity " + capacity);
        }
    }

    // -----------------------------------------------------------------------
    // Absolute-offset read accessors
    // -----------------------------------------------------------------------

    /**
     * Returns the byte at the given absolute index without moving the reader index.
     *
     * @param index the absolute index within this buffer.
     * @return the byte value at {@code index}.
     * @throws IndexOutOfBoundsException if {@code index} is outside {@code [0, capacity)}.
     */
    public byte getByte(int index) {
        checkBounds(index, 1);
        return array[offset + index];
    }

    /**
     * Returns the unsigned byte value ({@code 0..255}) at the given absolute index without
     * moving the reader index.
     *
     * @param index the absolute index within this buffer.
     * @return the unsigned byte value at {@code index}.
     * @throws IndexOutOfBoundsException if {@code index} is outside {@code [0, capacity)}.
     */
    public int getUnsignedByte(int index) {
        checkBounds(index, 1);
        return array[offset + index] & 0xFF;
    }

    /**
     * Returns the big-endian {@code short} at the given absolute index without moving the
     * reader index.
     *
     * @param index the absolute index of the first byte.
     * @return the big-endian 16-bit value.
     * @throws IndexOutOfBoundsException if {@code [index, index+2)} exceeds this buffer's range.
     */
    public short getShort(int index) {
        checkBounds(index, 2);
        return (short) ((array[offset + index] & 0xFF) << 8
                | (array[offset + index + 1] & 0xFF));
    }

    /**
     * Returns the big-endian unsigned short value ({@code 0..65535}) at the given absolute index
     * without moving the reader index.
     *
     * @param index the absolute index of the first byte.
     * @return the unsigned 16-bit value.
     * @throws IndexOutOfBoundsException if {@code [index, index+2)} exceeds this buffer's range.
     */
    public int getUnsignedShort(int index) {
        return getShort(index) & 0xFFFF;
    }

    /**
     * Returns the big-endian {@code int} at the given absolute index without moving the
     * reader index.
     *
     * @param index the absolute index of the first byte.
     * @return the big-endian 32-bit value.
     * @throws IndexOutOfBoundsException if {@code [index, index+4)} exceeds this buffer's range.
     */
    public int getInt(int index) {
        checkBounds(index, 4);
        return (array[offset + index] & 0xFF) << 24
                | (array[offset + index + 1] & 0xFF) << 16
                | (array[offset + index + 2] & 0xFF) << 8
                | (array[offset + index + 3] & 0xFF);
    }

    /**
     * Returns a newly allocated {@code byte[]} containing a copy of {@code length} bytes
     * starting at the given absolute index, without moving the reader index.
     *
     * @param index  the absolute starting index within this buffer.
     * @param length the number of bytes to copy; must be &ge; 0.
     * @return a new {@code byte[length]} copy.
     * @throws IndexOutOfBoundsException if {@code [index, index+length)} exceeds this buffer's range.
     * @throws IllegalArgumentException  if {@code length} is negative.
     */
    public byte[] getBytes(int index, int length) {
        if (length < 0) {
            throw new IllegalArgumentException("length must be >= 0, got: " + length);
        }
        checkBounds(index, length);
        return Arrays.copyOfRange(array, offset + index, offset + index + length);
    }

    // -----------------------------------------------------------------------
    // Reader-index relative read accessors
    // -----------------------------------------------------------------------

    /**
     * Reads and returns the byte at the current reader index, then advances the reader index by 1.
     *
     * @return the byte value.
     * @throws IndexOutOfBoundsException if fewer than 1 byte is readable.
     */
    public byte readByte() {
        checkReadable(1);
        return array[offset + readerIndex++];
    }

    /**
     * Reads and returns the unsigned byte ({@code 0..255}) at the current reader index, then
     * advances the reader index by 1.
     *
     * @return the unsigned byte value.
     * @throws IndexOutOfBoundsException if fewer than 1 byte is readable.
     */
    public int readUnsignedByte() {
        checkReadable(1);
        return array[offset + readerIndex++] & 0xFF;
    }

    /**
     * Reads and returns the big-endian {@code short} at the current reader index, then advances
     * the reader index by 2.
     *
     * @return the big-endian 16-bit value.
     * @throws IndexOutOfBoundsException if fewer than 2 bytes are readable.
     */
    public short readShort() {
        checkReadable(2);
        short value = (short) ((array[offset + readerIndex] & 0xFF) << 8
                | (array[offset + readerIndex + 1] & 0xFF));
        readerIndex += 2;
        return value;
    }

    /**
     * Reads and returns the big-endian unsigned short ({@code 0..65535}) at the current reader
     * index, then advances the reader index by 2.
     *
     * @return the unsigned 16-bit value.
     * @throws IndexOutOfBoundsException if fewer than 2 bytes are readable.
     */
    public int readUnsignedShort() {
        return readShort() & 0xFFFF;
    }

    /**
     * Reads and returns the big-endian {@code int} at the current reader index, then advances the
     * reader index by 4.
     *
     * @return the big-endian 32-bit value.
     * @throws IndexOutOfBoundsException if fewer than 4 bytes are readable.
     */
    public int readInt() {
        checkReadable(4);
        int value = (array[offset + readerIndex] & 0xFF) << 24
                | (array[offset + readerIndex + 1] & 0xFF) << 16
                | (array[offset + readerIndex + 2] & 0xFF) << 8
                | (array[offset + readerIndex + 3] & 0xFF);
        readerIndex += 4;
        return value;
    }

    /**
     * Reads and returns a newly allocated {@code byte[]} containing {@code length} bytes starting
     * at the current reader index, then advances the reader index by {@code length}.
     *
     * @param length the number of bytes to read; must be &ge; 0.
     * @return a new {@code byte[length]} copy.
     * @throws IndexOutOfBoundsException if fewer than {@code length} bytes are readable.
     * @throws IllegalArgumentException  if {@code length} is negative.
     */
    public byte[] readBytes(int length) {
        if (length < 0) {
            throw new IllegalArgumentException("length must be >= 0, got: " + length);
        }
        checkReadable(length);
        byte[] dst = Arrays.copyOfRange(array, offset + readerIndex, offset + readerIndex + length);
        readerIndex += length;
        return dst;
    }

    // -----------------------------------------------------------------------
    // Writer-index relative write accessors
    // -----------------------------------------------------------------------

    /**
     * Writes a single byte at the current writer index and advances the writer index by 1.
     *
     * <p>Only the low 8 bits of {@code value} are written.
     *
     * @param value the byte value to write.
     * @throws IndexOutOfBoundsException if the write would exceed this buffer's capacity.
     */
    public void writeByte(int value) {
        checkWritable(1);
        array[offset + writerIndex++] = (byte) value;
    }

    /**
     * Writes a big-endian {@code short} at the current writer index and advances the writer index
     * by 2.
     *
     * <p>Only the low 16 bits of {@code value} are written.
     *
     * @param value the 16-bit value to write.
     * @throws IndexOutOfBoundsException if the write would exceed this buffer's capacity.
     */
    public void writeShort(int value) {
        checkWritable(2);
        array[offset + writerIndex]     = (byte) (value >>> 8);
        array[offset + writerIndex + 1] = (byte) value;
        writerIndex += 2;
    }

    /**
     * Writes a big-endian {@code int} at the current writer index and advances the writer index
     * by 4.
     *
     * @param value the 32-bit value to write.
     * @throws IndexOutOfBoundsException if the write would exceed this buffer's capacity.
     */
    public void writeInt(int value) {
        checkWritable(4);
        array[offset + writerIndex]     = (byte) (value >>> 24);
        array[offset + writerIndex + 1] = (byte) (value >>> 16);
        array[offset + writerIndex + 2] = (byte) (value >>> 8);
        array[offset + writerIndex + 3] = (byte) value;
        writerIndex += 4;
    }

    /**
     * Writes all bytes from {@code src} at the current writer index and advances the writer index
     * by {@code src.length}.
     *
     * @param src the source byte array; must not be {@code null}.
     * @throws IndexOutOfBoundsException if the write would exceed this buffer's capacity.
     * @throws NullPointerException      if {@code src} is {@code null}.
     */
    public void writeBytes(byte[] src) {
        Objects.requireNonNull(src, "src");
        checkWritable(src.length);
        System.arraycopy(src, 0, array, offset + writerIndex, src.length);
        writerIndex += src.length;
    }

    // -----------------------------------------------------------------------
    // Internal helpers
    // -----------------------------------------------------------------------

    /**
     * Checks that at least {@code needed} bytes are available for reading.
     *
     * @param needed the number of bytes required.
     * @throws IndexOutOfBoundsException if {@code readableBytes() < needed}.
     */
    private void checkReadable(int needed) {
        int readable = writerIndex - readerIndex;
        if (readable < needed) {
            throw new IndexOutOfBoundsException(
                    "need " + needed + " readable bytes but only " + readable + " available");
        }
    }

    /**
     * Checks that at least {@code needed} bytes are available for writing.
     *
     * @param needed the number of bytes required.
     * @throws IndexOutOfBoundsException if writing {@code needed} bytes would exceed capacity.
     */
    private void checkWritable(int needed) {
        int writable = capacity - writerIndex;
        if (writable < needed) {
            throw new IndexOutOfBoundsException(
                    "need " + needed + " writable bytes but only " + writable + " available");
        }
    }
}
