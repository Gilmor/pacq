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

import org.junit.jupiter.api.Test;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Unit tests for {@link Bitmap}.
 *
 * <p>Conventions: JUnit 5 + AssertJ; {@code test_<action>_<when>_<expected>} snake_case; AAA
 * layout, blank-line separated, no inline comments.
 */
class BitmapTest {

    @Test
    void test_decode_knownPrimaryBlock_returnsExpectedFieldNumbers() {
        byte[] block = {0x70, 0x30, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00};

        SortedSet<Integer> present = Bitmap.decode(block, 1);

        assertThat(present).containsExactly(2, 3, 4, 11, 12);
    }

    @Test
    void test_encode_knownFieldSet_reproducesExpectedPrimaryBlock() {
        Set<Integer> fields = new LinkedHashSet<>(Set.of(2, 3, 4, 11, 12));

        byte[] block = Bitmap.encode(fields, 1);

        assertThat(block).containsExactly(0x70, 0x30, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00);
    }

    @Test
    void test_decodeThenEncode_roundTrips_forArbitraryFieldSet() {
        byte[] original = {(byte) 0xFA, 0x00, 0x00, 0x00, 0x00, 0x00, 0x10, 0x01};

        SortedSet<Integer> decoded = Bitmap.decode(original, 1);
        byte[] reEncoded = Bitmap.encode(decoded, 1);

        assertThat(reEncoded).isEqualTo(original);
    }

    @Test
    void test_decode_fieldToggledOn_thenOff_changesOnlyThatBit() {
        Set<Integer> withoutField41 = Set.of(2, 3, 4, 11, 12);
        Set<Integer> withField41 = Set.of(2, 3, 4, 11, 12, 41);

        byte[] blockWithout = Bitmap.encode(withoutField41, 1);
        byte[] blockWith = Bitmap.encode(withField41, 1);

        assertThat(Bitmap.decode(blockWithout, 1)).doesNotContain(41);
        assertThat(Bitmap.decode(blockWith, 1)).contains(41);
        assertThat(blockWith).isNotEqualTo(blockWithout);
    }

    @Test
    void test_hasSecondaryIndicator_bit1Clear_returnsFalse() {
        byte[] block = {0x70, 0x30, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00};

        boolean hasSecondary = Bitmap.hasSecondaryIndicator(block);

        assertThat(hasSecondary).isFalse();
    }

    @Test
    void test_setSecondaryIndicator_setsOnlyBit1() {
        byte[] block = {0x70, 0x30, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00};

        byte[] result = Bitmap.setSecondaryIndicator(block);

        assertThat(Bitmap.hasSecondaryIndicator(result)).isTrue();
        assertThat(result).containsExactly(0xF0, 0x30, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00);
        assertThat(block[0]).isEqualTo((byte) 0x70);
    }

    @Test
    void test_decode_secondaryBlockWithFieldBase65_returnsFieldsAtCorrectOffset() {
        byte[] secondaryBlock = {0x04, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00};

        SortedSet<Integer> present = Bitmap.decode(secondaryBlock, 65);

        assertThat(present).containsExactly(70);
    }

    @Test
    void test_encode_secondaryFieldSet_reproducesExpectedSecondaryBlock() {
        Set<Integer> fields = Set.of(70);

        byte[] block = Bitmap.encode(fields, 65);

        assertThat(block).containsExactly(0x04, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00);
    }

    @Test
    void test_decode_nullBlock_throwsNullPointerException() {
        assertThatThrownBy(() -> Bitmap.decode(null, 1)).isInstanceOf(NullPointerException.class);
    }

    @Test
    void test_decode_wrongLengthBlock_throwsIllegalArgumentException() {
        byte[] tooShort = {0x00, 0x01};

        assertThatThrownBy(() -> Bitmap.decode(tooShort, 1)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void test_encode_fieldNumberOutOfRange_throwsIllegalArgumentException() {
        Set<Integer> outOfRange = Set.of(200);

        assertThatThrownBy(() -> Bitmap.encode(outOfRange, 1)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void test_encode_emptyFieldSet_returnsAllZeroBlock() {
        byte[] block = Bitmap.encode(new TreeSet<>(), 1);

        assertThat(block).containsOnly(0x00);
        assertThat(block).hasSize(Bitmap.PRIMARY_BYTES);
    }

    @Test
    void test_encode_setContainingNullElement_throwsNullPointerException() {
        Set<Integer> withNull = new LinkedHashSet<>();
        withNull.add(2);
        withNull.add(null);

        assertThatThrownBy(() -> Bitmap.encode(withNull, 1)).isInstanceOf(NullPointerException.class);
    }

    @Test
    void test_hasSecondaryIndicator_nullBlock_throwsNullPointerException() {
        assertThatThrownBy(() -> Bitmap.hasSecondaryIndicator(null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    void test_hasSecondaryIndicator_wrongLengthBlock_throwsIllegalArgumentException() {
        byte[] tooShort = {0x70};

        assertThatThrownBy(() -> Bitmap.hasSecondaryIndicator(tooShort)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void test_hasSecondaryIndicator_tooLongBlock_throwsIllegalArgumentException() {
        byte[] tooLong = {0x70, 0x30, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00};

        assertThatThrownBy(() -> Bitmap.hasSecondaryIndicator(tooLong)).isInstanceOf(IllegalArgumentException.class);
    }
}
