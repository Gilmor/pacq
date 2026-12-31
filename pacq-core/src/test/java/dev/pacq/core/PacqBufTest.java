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

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Unit tests for {@link PacqBuf}.
 */
class PacqBufTest {

    // -----------------------------------------------------------------------
    // Factory: wrap
    // -----------------------------------------------------------------------

    @Test
    void test_wrap_withByteArray_initialIndexesAreCorrect() {
        byte[] bytes = {1, 2, 3};

        PacqBuf buf = PacqBuf.wrap(bytes);

        assertThat(buf.capacity()).isEqualTo(3);
        assertThat(buf.readerIndex()).isEqualTo(0);
        assertThat(buf.writerIndex()).isEqualTo(3);
        assertThat(buf.readableBytes()).isEqualTo(3);
    }

    @Test
    void test_wrap_withNull_throwsNullPointerException() {
        assertThatThrownBy(() -> PacqBuf.wrap(null))
                .isInstanceOf(NullPointerException.class);
    }

    // -----------------------------------------------------------------------
    // Factory: copyOf
    // -----------------------------------------------------------------------

    @Test
    void test_copyOf_withByteArray_isIsolatedFromOriginal() {
        byte[] bytes = {10, 20, 30};

        PacqBuf buf = PacqBuf.copyOf(bytes);
        bytes[0] = 99;

        assertThat(buf.getByte(0)).isEqualTo((byte) 10);
    }

    @Test
    void test_copyOf_withByteArray_initialIndexesAreCorrect() {
        byte[] bytes = {1, 2};

        PacqBuf buf = PacqBuf.copyOf(bytes);

        assertThat(buf.capacity()).isEqualTo(2);
        assertThat(buf.readerIndex()).isEqualTo(0);
        assertThat(buf.writerIndex()).isEqualTo(2);
    }

    @Test
    void test_copyOf_withNull_throwsNullPointerException() {
        assertThatThrownBy(() -> PacqBuf.copyOf(null))
                .isInstanceOf(NullPointerException.class);
    }

    // -----------------------------------------------------------------------
    // Factory: allocate
    // -----------------------------------------------------------------------

    @Test
    void test_allocate_withPositiveCapacity_initialIndexesAreCorrect() {
        PacqBuf buf = PacqBuf.allocate(8);

        assertThat(buf.capacity()).isEqualTo(8);
        assertThat(buf.readerIndex()).isEqualTo(0);
        assertThat(buf.writerIndex()).isEqualTo(0);
        assertThat(buf.readableBytes()).isEqualTo(0);
    }

    @Test
    void test_allocate_withZeroCapacity_returnsEmptyBuffer() {
        PacqBuf buf = PacqBuf.allocate(0);

        assertThat(buf.capacity()).isEqualTo(0);
    }

    @Test
    void test_allocate_withNegativeCapacity_throwsIllegalArgumentException() {
        assertThatThrownBy(() -> PacqBuf.allocate(-1))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // -----------------------------------------------------------------------
    // Absolute getters
    // -----------------------------------------------------------------------

    @Test
    void test_getByte_atValidIndex_returnsCorrectValue() {
        // 0x80 = -128 as signed byte
        PacqBuf buf = PacqBuf.wrap(new byte[]{(byte) 0x80, 0x01});

        assertThat(buf.getByte(0)).isEqualTo((byte) 0x80);
        assertThat(buf.getByte(1)).isEqualTo((byte) 0x01);
    }

    @Test
    void test_getByte_atOutOfBoundsIndex_throwsIndexOutOfBoundsException() {
        PacqBuf buf = PacqBuf.wrap(new byte[]{1, 2});

        assertThatThrownBy(() -> buf.getByte(2))
                .isInstanceOf(IndexOutOfBoundsException.class);
    }

    @Test
    void test_getUnsignedByte_atValidIndex_returnsUnsignedValue() {
        PacqBuf buf = PacqBuf.wrap(new byte[]{(byte) 0xFF, 0x00});

        assertThat(buf.getUnsignedByte(0)).isEqualTo(255);
        assertThat(buf.getUnsignedByte(1)).isEqualTo(0);
    }

    @Test
    void test_getUnsignedByte_atOutOfBoundsIndex_throwsIndexOutOfBoundsException() {
        PacqBuf buf = PacqBuf.wrap(new byte[]{1});

        assertThatThrownBy(() -> buf.getUnsignedByte(1))
                .isInstanceOf(IndexOutOfBoundsException.class);
    }

    @Test
    void test_getShort_atValidIndex_returnsBigEndianShort() {
        // 0x01, 0x02 → big-endian 0x0102 = 258
        PacqBuf buf = PacqBuf.wrap(new byte[]{0x01, 0x02});

        assertThat(buf.getShort(0)).isEqualTo((short) 0x0102);
    }

    @Test
    void test_getShort_highBitSet_handlesSignedCorrectly() {
        // 0xFF, 0x00 → (short) 0xFF00 = -256
        PacqBuf buf = PacqBuf.wrap(new byte[]{(byte) 0xFF, 0x00});

        assertThat(buf.getShort(0)).isEqualTo((short) 0xFF00);
    }

    @Test
    void test_getShort_atOutOfBoundsIndex_throwsIndexOutOfBoundsException() {
        PacqBuf buf = PacqBuf.wrap(new byte[]{1});

        assertThatThrownBy(() -> buf.getShort(0))
                .isInstanceOf(IndexOutOfBoundsException.class);
    }

    @Test
    void test_getUnsignedShort_atValidIndex_returnsPositiveValue() {
        // 0xFF, 0xFF → unsigned 65535
        PacqBuf buf = PacqBuf.wrap(new byte[]{(byte) 0xFF, (byte) 0xFF});

        assertThat(buf.getUnsignedShort(0)).isEqualTo(65535);
    }

    @Test
    void test_getUnsignedShort_atOutOfBoundsIndex_throwsIndexOutOfBoundsException() {
        PacqBuf buf = PacqBuf.wrap(new byte[]{1});

        assertThatThrownBy(() -> buf.getUnsignedShort(0))
                .isInstanceOf(IndexOutOfBoundsException.class);
    }

    @Test
    void test_getInt_atValidIndex_returnsBigEndianInt() {
        // 0x01020304 = 16909060
        PacqBuf buf = PacqBuf.wrap(new byte[]{0x01, 0x02, 0x03, 0x04});

        assertThat(buf.getInt(0)).isEqualTo(0x01020304);
    }

    @Test
    void test_getInt_atOutOfBoundsIndex_throwsIndexOutOfBoundsException() {
        PacqBuf buf = PacqBuf.wrap(new byte[]{1, 2, 3});

        assertThatThrownBy(() -> buf.getInt(0))
                .isInstanceOf(IndexOutOfBoundsException.class);
    }

    @Test
    void test_getBytes_atValidRange_returnsCorrectCopy() {
        PacqBuf buf = PacqBuf.wrap(new byte[]{0x0A, 0x0B, 0x0C, 0x0D});

        byte[] result = buf.getBytes(1, 2);

        assertThat(result).containsExactly(0x0B, 0x0C);
    }

    @Test
    void test_getBytes_returnsCopy_notView() {
        byte[] original = {1, 2, 3};
        PacqBuf buf = PacqBuf.wrap(original);

        byte[] result = buf.getBytes(0, 3);
        result[0] = 99;

        assertThat(buf.getByte(0)).isEqualTo((byte) 1);
    }

    @Test
    void test_getBytes_atOutOfBoundsRange_throwsIndexOutOfBoundsException() {
        PacqBuf buf = PacqBuf.wrap(new byte[]{1, 2});

        assertThatThrownBy(() -> buf.getBytes(1, 2))
                .isInstanceOf(IndexOutOfBoundsException.class);
    }

    @Test
    void test_getBytes_withNegativeLength_throwsIllegalArgumentException() {
        PacqBuf buf = PacqBuf.wrap(new byte[]{1, 2});

        assertThatThrownBy(() -> buf.getBytes(0, -1))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // -----------------------------------------------------------------------
    // Relative readers
    // -----------------------------------------------------------------------

    @Test
    void test_readByte_advancesReaderIndex() {
        PacqBuf buf = PacqBuf.wrap(new byte[]{0x0A, 0x0B});

        byte first = buf.readByte();
        byte second = buf.readByte();

        assertThat(first).isEqualTo((byte) 0x0A);
        assertThat(second).isEqualTo((byte) 0x0B);
        assertThat(buf.readerIndex()).isEqualTo(2);
        assertThat(buf.readableBytes()).isEqualTo(0);
    }

    @Test
    void test_readByte_whenNoBytes_throwsIndexOutOfBoundsException() {
        PacqBuf buf = PacqBuf.allocate(0);

        assertThatThrownBy(buf::readByte)
                .isInstanceOf(IndexOutOfBoundsException.class);
    }

    @Test
    void test_readUnsignedByte_returnsUnsignedAndAdvances() {
        PacqBuf buf = PacqBuf.wrap(new byte[]{(byte) 0xFF});

        int value = buf.readUnsignedByte();

        assertThat(value).isEqualTo(255);
        assertThat(buf.readerIndex()).isEqualTo(1);
    }

    @Test
    void test_readUnsignedByte_whenNoBytes_throwsIndexOutOfBoundsException() {
        PacqBuf buf = PacqBuf.allocate(0);

        assertThatThrownBy(buf::readUnsignedByte)
                .isInstanceOf(IndexOutOfBoundsException.class);
    }

    @Test
    void test_readShort_returnsBigEndianAndAdvances() {
        PacqBuf buf = PacqBuf.wrap(new byte[]{0x12, 0x34});

        short value = buf.readShort();

        assertThat(value).isEqualTo((short) 0x1234);
        assertThat(buf.readerIndex()).isEqualTo(2);
    }

    @Test
    void test_readShort_whenInsufficientBytes_throwsIndexOutOfBoundsException() {
        PacqBuf buf = PacqBuf.wrap(new byte[]{0x01});

        assertThatThrownBy(buf::readShort)
                .isInstanceOf(IndexOutOfBoundsException.class);
    }

    @Test
    void test_readUnsignedShort_returnsPositiveAndAdvances() {
        PacqBuf buf = PacqBuf.wrap(new byte[]{(byte) 0xFF, (byte) 0xFE});

        int value = buf.readUnsignedShort();

        assertThat(value).isEqualTo(0xFFFE);
        assertThat(buf.readerIndex()).isEqualTo(2);
    }

    @Test
    void test_readUnsignedShort_whenInsufficientBytes_throwsIndexOutOfBoundsException() {
        PacqBuf buf = PacqBuf.wrap(new byte[]{0x01});

        assertThatThrownBy(buf::readUnsignedShort)
                .isInstanceOf(IndexOutOfBoundsException.class);
    }

    @Test
    void test_readInt_returnsBigEndianAndAdvances() {
        PacqBuf buf = PacqBuf.wrap(new byte[]{0x11, 0x22, 0x33, 0x44});

        int value = buf.readInt();

        assertThat(value).isEqualTo(0x11223344);
        assertThat(buf.readerIndex()).isEqualTo(4);
    }

    @Test
    void test_readInt_whenInsufficientBytes_throwsIndexOutOfBoundsException() {
        PacqBuf buf = PacqBuf.wrap(new byte[]{1, 2, 3});

        assertThatThrownBy(buf::readInt)
                .isInstanceOf(IndexOutOfBoundsException.class);
    }

    @Test
    void test_readBytes_returnsCorrectBytesAndAdvances() {
        PacqBuf buf = PacqBuf.wrap(new byte[]{0xA, 0xB, 0xC, 0xD});

        byte[] result = buf.readBytes(2);

        assertThat(result).containsExactly(0xA, 0xB);
        assertThat(buf.readerIndex()).isEqualTo(2);
    }

    @Test
    void test_readBytes_whenInsufficientBytes_throwsIndexOutOfBoundsException() {
        PacqBuf buf = PacqBuf.wrap(new byte[]{1});

        assertThatThrownBy(() -> buf.readBytes(2))
                .isInstanceOf(IndexOutOfBoundsException.class);
    }

    @Test
    void test_readBytes_withNegativeLength_throwsIllegalArgumentException() {
        PacqBuf buf = PacqBuf.wrap(new byte[]{1, 2});

        assertThatThrownBy(() -> buf.readBytes(-1))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // -----------------------------------------------------------------------
    // Relative writers
    // -----------------------------------------------------------------------

    @Test
    void test_writeByte_writesValueAndAdvancesWriterIndex() {
        PacqBuf buf = PacqBuf.allocate(3);

        buf.writeByte(0xAB);
        buf.writeByte(0xCD);

        assertThat(buf.writerIndex()).isEqualTo(2);
        assertThat(buf.getByte(0)).isEqualTo((byte) 0xAB);
        assertThat(buf.getByte(1)).isEqualTo((byte) 0xCD);
    }

    @Test
    void test_writeByte_whenAtCapacity_throwsIndexOutOfBoundsException() {
        PacqBuf buf = PacqBuf.allocate(1);
        buf.writeByte(1);

        assertThatThrownBy(() -> buf.writeByte(2))
                .isInstanceOf(IndexOutOfBoundsException.class);
    }

    @Test
    void test_writeShort_writesBigEndianAndAdvancesWriterIndex() {
        PacqBuf buf = PacqBuf.allocate(2);

        buf.writeShort(0x1234);

        assertThat(buf.writerIndex()).isEqualTo(2);
        assertThat(buf.getByte(0)).isEqualTo((byte) 0x12);
        assertThat(buf.getByte(1)).isEqualTo((byte) 0x34);
    }

    @Test
    void test_writeShort_whenInsufficientSpace_throwsIndexOutOfBoundsException() {
        PacqBuf buf = PacqBuf.allocate(1);

        assertThatThrownBy(() -> buf.writeShort(0x1234))
                .isInstanceOf(IndexOutOfBoundsException.class);
    }

    @Test
    void test_writeInt_writesBigEndianAndAdvancesWriterIndex() {
        PacqBuf buf = PacqBuf.allocate(4);

        buf.writeInt(0x11223344);

        assertThat(buf.writerIndex()).isEqualTo(4);
        assertThat(buf.getByte(0)).isEqualTo((byte) 0x11);
        assertThat(buf.getByte(1)).isEqualTo((byte) 0x22);
        assertThat(buf.getByte(2)).isEqualTo((byte) 0x33);
        assertThat(buf.getByte(3)).isEqualTo((byte) 0x44);
    }

    @Test
    void test_writeInt_whenInsufficientSpace_throwsIndexOutOfBoundsException() {
        PacqBuf buf = PacqBuf.allocate(3);

        assertThatThrownBy(() -> buf.writeInt(1))
                .isInstanceOf(IndexOutOfBoundsException.class);
    }

    @Test
    void test_writeBytes_writesSrcAndAdvancesWriterIndex() {
        PacqBuf buf = PacqBuf.allocate(4);

        buf.writeBytes(new byte[]{0x01, 0x02, 0x03});

        assertThat(buf.writerIndex()).isEqualTo(3);
        assertThat(buf.getByte(0)).isEqualTo((byte) 0x01);
        assertThat(buf.getByte(2)).isEqualTo((byte) 0x03);
    }

    @Test
    void test_writeBytes_whenInsufficientSpace_throwsIndexOutOfBoundsException() {
        PacqBuf buf = PacqBuf.allocate(1);

        assertThatThrownBy(() -> buf.writeBytes(new byte[]{1, 2}))
                .isInstanceOf(IndexOutOfBoundsException.class);
    }

    @Test
    void test_writeBytes_withNullSrc_throwsNullPointerException() {
        PacqBuf buf = PacqBuf.allocate(4);

        assertThatThrownBy(() -> buf.writeBytes(null))
                .isInstanceOf(NullPointerException.class);
    }

    // -----------------------------------------------------------------------
    // Index management
    // -----------------------------------------------------------------------

    @Test
    void test_readerIndex_setValid_updatesIndex() {
        PacqBuf buf = PacqBuf.wrap(new byte[]{1, 2, 3});

        buf.readerIndex(2);

        assertThat(buf.readerIndex()).isEqualTo(2);
        assertThat(buf.readableBytes()).isEqualTo(1);
    }

    @Test
    void test_readerIndex_setNegative_throwsIndexOutOfBoundsException() {
        PacqBuf buf = PacqBuf.wrap(new byte[]{1, 2});

        assertThatThrownBy(() -> buf.readerIndex(-1))
                .isInstanceOf(IndexOutOfBoundsException.class);
    }

    @Test
    void test_readerIndex_setBeyondCapacity_throwsIndexOutOfBoundsException() {
        PacqBuf buf = PacqBuf.wrap(new byte[]{1, 2});

        assertThatThrownBy(() -> buf.readerIndex(3))
                .isInstanceOf(IndexOutOfBoundsException.class);
    }

    @Test
    void test_writerIndex_setValid_updatesIndex() {
        PacqBuf buf = PacqBuf.allocate(4);

        buf.writerIndex(3);

        assertThat(buf.writerIndex()).isEqualTo(3);
    }

    @Test
    void test_writerIndex_setNegative_throwsIndexOutOfBoundsException() {
        PacqBuf buf = PacqBuf.allocate(4);

        assertThatThrownBy(() -> buf.writerIndex(-1))
                .isInstanceOf(IndexOutOfBoundsException.class);
    }

    @Test
    void test_writerIndex_setBeyondCapacity_throwsIndexOutOfBoundsException() {
        PacqBuf buf = PacqBuf.allocate(2);

        assertThatThrownBy(() -> buf.writerIndex(3))
                .isInstanceOf(IndexOutOfBoundsException.class);
    }

    @Test
    void test_readerIndex_setBeyondWriterIndex_throwsIndexOutOfBoundsException() {
        PacqBuf buf = PacqBuf.allocate(8);

        buf.writerIndex(4);

        assertThatThrownBy(() -> buf.readerIndex(5))
                .isInstanceOf(IndexOutOfBoundsException.class);
    }

    @Test
    void test_writerIndex_setBelowReaderIndex_throwsIndexOutOfBoundsException() {
        PacqBuf buf = PacqBuf.wrap(new byte[]{1, 2, 3, 4, 5, 6, 7, 8});

        buf.readerIndex(4);

        assertThatThrownBy(() -> buf.writerIndex(3))
                .isInstanceOf(IndexOutOfBoundsException.class);
    }

    @Test
    void test_readableBytes_whenEqualIndexes_returnsZero() {
        PacqBuf buf = PacqBuf.allocate(8);

        buf.writerIndex(4);
        buf.readerIndex(4);

        assertThat(buf.readableBytes()).isEqualTo(0);
    }

    @Test
    void test_markReaderForwardWriterDown_reset_restoresValidState() {
        PacqBuf buf = PacqBuf.wrap(new byte[]{1, 2, 3, 4, 5, 6, 7, 8});

        buf.readerIndex(3);
        buf.mark();
        buf.readerIndex(5);

        assertThatThrownBy(() -> buf.writerIndex(2))
                .isInstanceOf(IndexOutOfBoundsException.class);

        buf.reset();

        assertThat(buf.readerIndex()).isEqualTo(3);
        assertThat(buf.readableBytes()).isEqualTo(5);
    }

    @Test
    void test_reset_withStaleMarkAboveWriterIndex_throwsIndexOutOfBoundsException() {
        PacqBuf buf = PacqBuf.wrap(new byte[]{1, 2, 3, 4, 5, 6, 7, 8});

        buf.readerIndex(6);
        buf.mark();
        buf.readerIndex(4);
        buf.writerIndex(5);

        assertThatThrownBy(buf::reset)
                .isInstanceOf(IndexOutOfBoundsException.class);
    }

    // -----------------------------------------------------------------------
    // Integer overflow guard in checkBounds
    // -----------------------------------------------------------------------

    @Test
    void test_getByte_withIntegerMaxValueIndex_throwsIndexOutOfBoundsException() {
        PacqBuf buf = PacqBuf.wrap(new byte[]{1, 2, 3});

        assertThatThrownBy(() -> buf.getByte(Integer.MAX_VALUE))
                .isInstanceOf(IndexOutOfBoundsException.class);
    }

    @Test
    void test_getBytes_withIntegerMaxValueLength_throwsIndexOutOfBoundsException() {
        PacqBuf buf = PacqBuf.wrap(new byte[]{1, 2, 3});

        assertThatThrownBy(() -> buf.getBytes(0, Integer.MAX_VALUE))
                .isInstanceOf(IndexOutOfBoundsException.class);
    }

    @Test
    void test_slice_withIntegerMaxValueOffset_throwsIndexOutOfBoundsException() {
        PacqBuf buf = PacqBuf.wrap(new byte[]{1, 2, 3});

        assertThatThrownBy(() -> buf.slice(Integer.MAX_VALUE, 1))
                .isInstanceOf(IndexOutOfBoundsException.class);
    }

    @Test
    void test_slice_ofSlice_correctCompoundOffsetArithmetic() {
        byte[] data = {10, 20, 30, 40, 50, 60, 70, 80};
        PacqBuf parent = PacqBuf.wrap(data);

        PacqBuf slice1 = parent.slice(2, 4);
        PacqBuf slice2 = slice1.slice(1, 2);

        assertThat(slice2.getByte(0)).isEqualTo((byte) 40);
        assertThat(slice2.getByte(1)).isEqualTo((byte) 50);
        assertThat(slice2.capacity()).isEqualTo(2);
    }

    // -----------------------------------------------------------------------
    // Mark / reset
    // -----------------------------------------------------------------------

    @Test
    void test_markAndReset_roundTrip_restoresReaderIndex() {
        PacqBuf buf = PacqBuf.wrap(new byte[]{1, 2, 3, 4});
        buf.readByte();

        buf.mark();
        buf.readByte();
        buf.readByte();

        buf.reset();

        assertThat(buf.readerIndex()).isEqualTo(1);
    }

    @Test
    void test_reset_withoutMark_restoresToZero() {
        PacqBuf buf = PacqBuf.wrap(new byte[]{1, 2, 3});
        buf.readByte();
        buf.readByte();

        buf.reset();

        assertThat(buf.readerIndex()).isEqualTo(0);
    }

    // -----------------------------------------------------------------------
    // Zero-copy slice
    // -----------------------------------------------------------------------

    @Test
    void test_slice_sharesBytesWithParent() {
        byte[] data = {0x0A, 0x0B, 0x0C, 0x0D};
        PacqBuf parent = PacqBuf.wrap(data);

        PacqBuf slice = parent.slice(1, 2);

        assertThat(slice.getByte(0)).isEqualTo((byte) 0x0B);
        assertThat(slice.getByte(1)).isEqualTo((byte) 0x0C);
    }

    @Test
    void test_slice_initialIndexes_areCorrect() {
        PacqBuf parent = PacqBuf.wrap(new byte[]{1, 2, 3, 4});

        PacqBuf slice = parent.slice(0, 4);

        assertThat(slice.readerIndex()).isEqualTo(0);
        assertThat(slice.writerIndex()).isEqualTo(4);
        assertThat(slice.capacity()).isEqualTo(4);
    }

    @Test
    void test_slice_mutateParent_visibleInSlice() {
        byte[] data = {1, 2, 3, 4};
        PacqBuf parent = PacqBuf.wrap(data);
        PacqBuf slice = parent.slice(1, 2);

        parent.writerIndex(1);
        parent.writeByte(0x42);

        assertThat(slice.getByte(0)).isEqualTo((byte) 0x42);
    }

    @Test
    void test_slice_mutateSlice_visibleInParent() {
        byte[] data = {1, 2, 3, 4};
        PacqBuf parent = PacqBuf.wrap(data);
        PacqBuf slice = parent.slice(1, 2);

        slice.writerIndex(0);
        slice.writeByte(0x77);

        assertThat(parent.getByte(1)).isEqualTo((byte) 0x77);
    }

    @Test
    void test_slice_independentIndexes_fromParent() {
        PacqBuf parent = PacqBuf.wrap(new byte[]{1, 2, 3, 4});
        PacqBuf slice = parent.slice(0, 2);

        parent.readByte();

        assertThat(slice.readerIndex()).isEqualTo(0);
    }

    @Test
    void test_slice_outOfBounds_throwsIndexOutOfBoundsException() {
        PacqBuf buf = PacqBuf.wrap(new byte[]{1, 2, 3});

        assertThatThrownBy(() -> buf.slice(2, 2))
                .isInstanceOf(IndexOutOfBoundsException.class);
    }

    @Test
    void test_slice_withNegativeLength_throwsIllegalArgumentException() {
        PacqBuf buf = PacqBuf.wrap(new byte[]{1, 2, 3});

        assertThatThrownBy(() -> buf.slice(0, -1))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void test_slice_markResetBehavior_defaultMarkIsZeroNotInheritedFromParent() {
        byte[] data = {1, 2, 3, 4, 5};
        PacqBuf parent = PacqBuf.wrap(data);

        parent.readerIndex(2);
        parent.mark();

        PacqBuf slice = parent.slice(1, 3);
        slice.readByte();
        slice.readByte();

        slice.reset();

        assertThat(slice.readerIndex()).isEqualTo(0);
    }

    // -----------------------------------------------------------------------
    // writeByte / writeShort high-bit truncation
    // -----------------------------------------------------------------------

    @Test
    void test_writeByte_withValueExceedingByte_storesOnlyLowEightBits() {
        PacqBuf buf = PacqBuf.allocate(1);

        buf.writeByte(0x1FF);

        assertThat(buf.getByte(0)).isEqualTo((byte) 0xFF);
    }

    @Test
    void test_writeShort_withValueExceedingShort_storesOnlyLowSixteenBits() {
        PacqBuf buf = PacqBuf.allocate(2);

        buf.writeShort(0x1FFFF);

        assertThat(buf.getShort(0)).isEqualTo((short) 0xFFFF);
    }

    // -----------------------------------------------------------------------
    // Bounds: getByte does not advance reader index
    // -----------------------------------------------------------------------

    @Test
    void test_getByte_doesNotAdvanceReaderIndex() {
        PacqBuf buf = PacqBuf.wrap(new byte[]{10, 20});

        buf.getByte(0);
        buf.getByte(1);

        assertThat(buf.readerIndex()).isEqualTo(0);
    }

    // -----------------------------------------------------------------------
    // Edge cases: negative index on getters
    // -----------------------------------------------------------------------

    @Test
    void test_getByte_withNegativeIndex_throwsIndexOutOfBoundsException() {
        PacqBuf buf = PacqBuf.wrap(new byte[]{1, 2});

        assertThatThrownBy(() -> buf.getByte(-1))
                .isInstanceOf(IndexOutOfBoundsException.class);
    }

    @Test
    void test_getInt_atBoundary_returnsCorrectValue() {
        // 4-byte buffer, exact fit
        PacqBuf buf = PacqBuf.wrap(new byte[]{(byte) 0xFF, 0x00, 0x00, 0x01});

        assertThat(buf.getInt(0)).isEqualTo(0xFF000001);
    }

    // -----------------------------------------------------------------------
    // Combination: write then read round-trip
    // -----------------------------------------------------------------------

    @Test
    void test_writeAndReadInt_roundTrip_returnsOriginalValue() {
        PacqBuf buf = PacqBuf.allocate(4);

        buf.writeInt(0xDEADBEEF);
        buf.readerIndex(0);

        assertThat(buf.readInt()).isEqualTo(0xDEADBEEF);
    }

    @Test
    void test_writeAndReadShort_roundTrip_returnsOriginalValue() {
        PacqBuf buf = PacqBuf.allocate(2);

        buf.writeShort(0xCAFE);
        buf.readerIndex(0);

        assertThat(buf.readShort()).isEqualTo((short) 0xCAFE);
    }
}
