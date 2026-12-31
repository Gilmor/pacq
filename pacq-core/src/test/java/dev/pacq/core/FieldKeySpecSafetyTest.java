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

import io.vavr.collection.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.File;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.spi.ToolProvider;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The compiler decides which {@link FieldKey} fits a message: a key of the message's own spec or of a spec it
 * extends does, any other key does not. The {@code test_compile_} tests run {@code javac} on a small class
 * that sets, reads and removes a field by one key.
 */
class FieldKeySpecSafetyTest {

    /** The message is of the spec {@code Invoice}; {@code KEY_SPEC} stands for the spec of the key. */
    private static final String SOURCE = """
            import dev.pacq.core.FieldKey;
            import dev.pacq.core.Message;
            import dev.pacq.core.MessageBuilder;

            interface Document {}
            interface DatedDocument extends Document {}
            interface Invoice extends DatedDocument {}
            interface CreditInvoice extends Invoice {}
            interface Receipt extends DatedDocument {}
            interface Weather {}

            class Usage {
                void use(MessageBuilder<Invoice> builder, Message<Invoice> message, FieldKey<KEY_SPEC, String> key) {
                    builder.withField(key, "value");
                    message.get(key);
                    message.getAll(key);
                    message.with(key, "value");
                    message.without(key);
                }
            }
            """;
    private static final int USES_OF_THE_KEY = 5;

    @TempDir
    private Path dir;

    /** Compiles {@link #SOURCE} and returns the error lines of the compiler, in its language-neutral form. */
    private List<String> compileErrors(String keySpec) throws IOException, URISyntaxException {
        Path source = Files.writeString(dir.resolve("Usage.java"), SOURCE.replace("KEY_SPEC", keySpec));
        String classPath = locationOf(FieldKey.class) + File.pathSeparator + locationOf(List.class);
        StringWriter output = new StringWriter();
        PrintWriter writer = new PrintWriter(output, true);
        ToolProvider javac = ToolProvider.findFirst("javac")
                .orElseThrow(() -> new AssertionError("the tests need a JDK, no javac found"));

        int exitCode = javac.run(writer, writer, "-XDrawDiagnostics", "-proc:none",
                "-classpath", classPath, "-d", dir.toString(), source.toString());

        List<String> errors = List.ofAll(output.toString().lines()).filter(line -> line.contains(": compiler.err."));
        assertThat(exitCode == 0).as("exit code %d, output:%n%s", exitCode, output).isEqualTo(errors.isEmpty());
        return errors;
    }

    private static Path locationOf(Class<?> type) throws URISyntaxException {
        return Path.of(type.getProtectionDomain().getCodeSource().getLocation().toURI());
    }

    @ParameterizedTest
    @ValueSource(strings = {"Invoice", "DatedDocument", "Document"})
    void test_compile_keyOfTheSpecOrOfOneItExtends_isAccepted(String keySpec) throws Exception {
        assertThat(compileErrors(keySpec)).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"CreditInvoice", "Receipt", "Weather"})
    void test_compile_keyOfAnyOtherSpec_isRejectedInEveryUse(String keySpec) throws Exception {
        List<String> errors = compileErrors(keySpec);

        assertThat(errors).hasSize(USES_OF_THE_KEY)
                .allSatisfy(error -> assertThat(error).contains("compiler.err.cant.apply.symbol"));
    }

    private interface Vehicle {
    }

    private interface Truck extends Vehicle {
    }

    @Test
    void test_get_keyOfAnExtendedSpec_returnsTheValueSetWithIt() {
        FieldKey<Vehicle, String> plate = FieldKey.of("PLATE");
        FieldKey<Truck, Integer> axles = FieldKey.of(7);

        Message<Truck> message = MessageBuilder.<Truck>forSpec(new Truck() { })
                .withField(plate, "PACQ 1")
                .withField(axles, 3)
                .build();

        assertThat(message.get(plate).get()).isEqualTo("PACQ 1");
        assertThat(message.get(axles).get()).isEqualTo(3);
    }
}
