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

import org.jspecify.annotations.NullMarked;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Objects;

/**
 * Loads raw {@code .bin} byte fixtures from the test classpath.
 *
 * <p>Golden/malformed/edge-case wire-format fixtures are committed as raw binary resources
 * (e.g. under a module's {@code src/test/resources/} tree) rather than as hex-string literals
 * scattered through test code. {@link #load(String)} reads the named classpath resource in
 * full and returns it as a fresh {@code byte[]}.
 *
 * <p>A missing or unreadable resource is a programmer error (a typo'd path or a fixture that
 * was never committed) — not a data error — so it is signalled with an unchecked exception
 * rather than a {@code null} return or a checked {@link IOException}.
 *
 * <h2>Thread Safety</h2>
 * <p>This class is a stateless static-only utility — safe for concurrent use.</p>
 */
@NullMarked
public final class FixtureLoader {

    private FixtureLoader() {
        // utility class — no instances
    }

    /**
     * Reads the named classpath resource in full and returns its bytes.
     *
     * @param resourcePath the classpath-relative resource path (no leading {@code /}), e.g.
     *                      {@code "reference/golden.bin"}; must not be {@code null}.
     * @return a fresh {@code byte[]} containing the resource's full contents; never {@code null}.
     * @throws NullPointerException    if {@code resourcePath} is {@code null}.
     * @throws IllegalArgumentException if no resource exists on the classpath at
     *                                  {@code resourcePath}.
     * @throws UncheckedIOException     if the resource exists but cannot be fully read.
     */
    public static byte[] load(String resourcePath) {
        Objects.requireNonNull(resourcePath, "resourcePath");
        return load(resourcePath, FixtureLoader.class.getClassLoader());
    }

    /**
     * Package-private overload accepting an explicit {@link ClassLoader}, so tests can inject a
     * classloader whose stream fails mid-read to exercise the {@link UncheckedIOException} path
     * without relying on a genuinely broken classpath resource.
     *
     * @param resourcePath the classpath-relative resource path; must not be {@code null}.
     * @param classLoader  the classloader to resolve {@code resourcePath} against; must not be
     *                     {@code null}.
     * @return a fresh {@code byte[]} containing the resource's full contents; never {@code null}.
     * @throws IllegalArgumentException if no resource exists at {@code resourcePath}.
     * @throws UncheckedIOException     if the resource exists but cannot be fully read.
     */
    static byte[] load(String resourcePath, ClassLoader classLoader) {
        try (InputStream in = classLoader.getResourceAsStream(resourcePath)) {
            if (in == null) {
                throw new IllegalArgumentException(
                        "fixture resource not found on classpath: " + resourcePath);
            }
            return in.readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(
                    "failed to read fixture resource: " + resourcePath, e);
        }
    }
}
