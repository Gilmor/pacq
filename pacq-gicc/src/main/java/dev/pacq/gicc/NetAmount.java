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

import cz.gil.outcome.Outcome;
import dev.pacq.core.FieldKey;
import dev.pacq.core.MessageBuilder;
import dev.pacq.core.PacqSpec;
import dev.pacq.core.layer.Layer;
import dev.pacq.core.layer.Layers;
import dev.pacq.core.layer.ParseCtx;
import dev.pacq.core.layer.SerCtx;
import dev.pacq.core.outcome.SerializationError;

import java.nio.charset.Charset;

/**
 * Keys of the two parts of BMP 97, the net settlement amount. The class is also the marker of these keys. The parts
 * have no numbers in the message; the keys count them from 1. Both are displayed, and a message needs both.
 *
 * <h2>Thread Safety</h2>
 * <p>Stateless — safe for concurrent use.</p>
 */
public final class NetAmount {

    private static final NetAmount MARKER = new NetAmount();

    /**
     * Part 1: who gets the amount, 1 character of text: {@code "D"} when it is due to the merchant, {@code "C"}
     * when the merchant owes it. Another character is not refused.
     */
    public static final FieldKey<NetAmount, String> SIGN = FieldKey.of(1);

    /** Part 2: the amount, exactly 16 digits. */
    public static final FieldKey<NetAmount, String> AMOUNT = FieldKey.of(2);

    /** Bytes of the content: the sign and two digits in each other byte. */
    static final int LENGTH = 9;

    private static final int DIGITS = 16;

    private NetAmount() {
        // marker and constants: no public instances
    }

    /**
     * Returns the marker instance that scopes the keys of this class, for use as the {@code spec} argument of
     * {@link MessageBuilder#forSpec(Object)} when building the content of BMP 97.
     *
     * @return the only instance; never {@code null}.
     */
    public static NetAmount marker() {
        return MARKER;
    }

    /** Returns the spec that reads and writes the content. */
    static PacqSpec<NetAmount> spec(Charset codePage) {
        return PacqSpec.builder(MARKER)
                .withField(SIGN, new PartLayer<>("part 1 (Sign)", String.class, Layers.text(1, codePage)))
                .name("Sign")
                .withField(AMOUNT, new PartLayer<>("part 2 (Amount)", String.class,
                        Layers.bcd(DIGITS / 2).then(new ExactDigits())))
                .name("Amount")
                .build();
    }

    /**
     * Refuses a shorter value to write, which the BCD layer would fill with a zero.
     *
     * <h2>Thread Safety</h2>
     * <p>Stateless — safe for concurrent use.</p>
     */
    private record ExactDigits() implements Layer<String, String> {

        @Override
        public Outcome<String> parse(String input, ParseCtx ctx) {
            return Outcome.success(input);
        }

        @Override
        public Outcome<String> serialize(String value, SerCtx ctx) {
            return value.length() == DIGITS
                    ? Outcome.success(value)
                    : Outcome.failure(SerializationError.of(
                            "expected " + DIGITS + " digits, got " + value.length()));
        }
    }
}
