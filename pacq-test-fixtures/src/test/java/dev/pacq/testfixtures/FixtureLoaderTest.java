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
package dev.pacq.testfixtures;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Unit tests for {@link FixtureLoader}: loads an existing {@code .bin} fixture, throws on a
 * missing resource, never returns {@code null}.
 *
 * <p>Conventions: JUnit 5 + AssertJ; {@code test_<action>_<when>_<expected>} snake_case;
 * AAA layout; no inline comments.
 */
class FixtureLoaderTest {

    @Test
    void test_load_existingResource_returnsExactFileBytes() {
        byte[] loaded = FixtureLoader.load("sample.bin");

        assertThat(loaded).isEqualTo(new byte[] {0x01, 0x02, 0x03, 0x04});
    }

    @Test
    void test_load_missingResource_throwsIllegalArgumentException() {
        assertThatThrownBy(() -> FixtureLoader.load("does-not-exist.bin"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("does-not-exist.bin");
    }

    @Test
    void test_load_existingResource_neverReturnsNull() {
        byte[] loaded = FixtureLoader.load("sample.bin");

        assertThat(loaded).isNotNull();
    }

    @Test
    void test_load_nullResourcePath_throwsNullPointerException() {
        assertThatThrownBy(() -> FixtureLoader.load(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("resourcePath");
    }

    @Test
    void test_load_resourceThatFailsMidRead_throwsUncheckedIOException() {
        ClassLoader throwingLoader = new ClassLoader() {
            @Override
            public InputStream getResourceAsStream(String name) {
                return new InputStream() {
                    @Override
                    public int read() throws IOException {
                        throw new IOException("simulated I/O failure");
                    }
                };
            }
        };

        assertThatThrownBy(() -> FixtureLoader.load("anything.bin", throwingLoader))
                .isInstanceOf(UncheckedIOException.class)
                .hasMessageContaining("anything.bin");
    }
}
