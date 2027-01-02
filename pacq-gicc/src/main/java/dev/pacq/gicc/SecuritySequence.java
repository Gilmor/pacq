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

import dev.pacq.core.FieldKey;
import dev.pacq.core.Message;
import dev.pacq.core.MessageBuilder;
import dev.pacq.core.PacqBuf;
import dev.pacq.core.PacqSpec;
import dev.pacq.core.layer.Layer;
import dev.pacq.core.layer.Layers;
import dev.pacq.core.outcome.ParseError;
import dev.pacq.core.sensitivity.FieldSensitivity;

import java.nio.charset.Charset;

/**
 * Keys of the parts of BMP 57: the sequence number of the terminal and the data from which the Triple-DES session
 * keys are derived. The class is also the marker of these keys. The parts have no numbers in the message; the keys
 * count them from 1.
 *
 * <p><strong>Two lengths.</strong> The content has 9 bytes, {@link #SEQUENCE_NUMBER} and
 * {@link #GENERATION_NUMBER}, or 58 bytes with all six parts. Another length is unreadable content, see
 * {@link GiccSpec}. To write the short form, give the first two parts only; any other part asks for the long form,
 * which needs all six.
 *
 * <p><strong>Sensitivity.</strong> The sequence number is displayed, the other parts are masked.
 *
 * <h2>Thread Safety</h2>
 * <p>Stateless — safe for concurrent use.</p>
 */
public final class SecuritySequence {

    private static final SecuritySequence MARKER = new SecuritySequence();

    /** Part 1: the sequence number, 8 digits as text. That the characters are digits is not checked. */
    public static final FieldKey<SecuritySequence, String> SEQUENCE_NUMBER = FieldKey.of(1);

    /**
     * Part 2: generation of the key, 1 byte; masked. A {@code byte[]}, because the value that stands for no
     * Triple-DES is {@code F0}, which is no pair of BCD digits.
     */
    public static final FieldKey<SecuritySequence, byte[]> GENERATION_NUMBER = FieldKey.of(2);

    /** Part 3: version of the key, 1 byte; masked. */
    public static final FieldKey<SecuritySequence, byte[]> VERSION_NUMBER = FieldKey.of(3);

    /** Part 4: random value from which the session key of the MAC is derived, 16 bytes; masked. */
    public static final FieldKey<SecuritySequence, byte[]> MAC_RANDOM_VALUE = FieldKey.of(4);

    /** Part 5: random value from which the session key of the PIN block is derived, 16 bytes; masked. */
    public static final FieldKey<SecuritySequence, byte[]> PIN_RANDOM_VALUE = FieldKey.of(5);

    /**
     * Part 6: who sent the message, 16 bytes; masked. A network operator puts its operator ID here, filled with
     * {@code 00} on the right. A terminal puts the ID of the hardware vendor into the first 6 bytes and the serial
     * number of the device into the other 10. The message does not say which of the two it is, so the bytes are
     * not split.
     */
    public static final FieldKey<SecuritySequence, byte[]> IDENTIFICATION = FieldKey.of(6);

    private static final int SHORT_LENGTH = 9;
    private static final int LONG_LENGTH = 58;

    private SecuritySequence() {
        // marker and constants: no public instances
    }

    /**
     * Returns the marker instance that scopes the keys of this class, for use as the {@code spec} argument of
     * {@link MessageBuilder#forSpec(Object)} when building the content of BMP 57.
     *
     * @return the only instance; never {@code null}.
     */
    public static SecuritySequence marker() {
        return MARKER;
    }

    /** Returns the spec that reads {@code content}, which fails for another length than the two allowed ones. */
    static PacqSpec<SecuritySequence> childSpec(PacqBuf content, Charset codePage) {
        int length = content.readableBytes();
        return switch (length) {
            case SHORT_LENGTH -> spec(false, codePage);
            case LONG_LENGTH -> spec(true, codePage);
            default -> PacqSpec.builder(MARKER)
                    .failWith(ParseError.of(0, SHORT_LENGTH + " or " + LONG_LENGTH + " bytes", length + " bytes"))
                    .build();
        };
    }

    /** Returns the spec that writes {@code message}. */
    static PacqSpec<SecuritySequence> childSpec(Message<SecuritySequence> message, Charset codePage) {
        return spec(message.fieldIds().exists(
                id -> !id.equals(SEQUENCE_NUMBER.id()) && !id.equals(GENERATION_NUMBER.id())), codePage);
    }

    private static PacqSpec<SecuritySequence> spec(boolean longForm, Charset codePage) {
        PacqSpec.Builder<SecuritySequence> builder = PacqSpec.builder(MARKER);
        part(builder, SEQUENCE_NUMBER, "Sequence number", String.class, Layers.text(8, codePage),
                FieldSensitivity.none());
        masked(builder, GENERATION_NUMBER, "Generation number", 1);
        if (longForm) {
            masked(builder, VERSION_NUMBER, "Version number", 1);
            masked(builder, MAC_RANDOM_VALUE, "MAC random value", 16);
            masked(builder, PIN_RANDOM_VALUE, "PIN random value", 16);
            masked(builder, IDENTIFICATION, "Identification", 16);
        }
        return builder.build();
    }

    private static void masked(PacqSpec.Builder<SecuritySequence> builder, FieldKey<SecuritySequence, byte[]> key,
                               String name, int length) {
        part(builder, key, name, byte[].class, Layers.fixedBytes(length), FieldSensitivity.masked());
    }

    private static <T> void part(PacqSpec.Builder<SecuritySequence> builder, FieldKey<SecuritySequence, T> key,
                                 String name, Class<T> type, Layer<PacqBuf, T> layer, FieldSensitivity sensitivity) {
        builder.withField(key, new PartLayer<>("part " + key.id().asText() + " (" + name + ")", type, layer))
                .name(name).censor(sensitivity);
    }
}
