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
import dev.pacq.core.ParseResult;
import dev.pacq.core.outcome.ParseError;
import dev.pacq.core.sensitivity.FieldSensitivity;
import dev.pacq.core.sensitivity.SensitivityMasks;

/**
 * A ready ISO 8583 dialect of eight common fields, and an example of a {@link FieldTable}: {@link #parse(PacqBuf)}
 * and {@link #serialize(Message)} are those of the table. The class is also the marker that scopes the keys in
 * {@link Iso8583Fields}. A dialect with other fields declares its own table.
 *
 * <p><strong>Sensitivity.</strong> F002 PAN is displayed through {@link SensitivityMasks#pan()} and
 * F052 PIN block is hidden. The other fields are displayed in clear.
 *
 * <h2>Thread Safety</h2>
 * <p>Stateless — safe for concurrent use.</p>
 */
public final class Iso8583Spec {

    private static final Iso8583Spec MARKER = new Iso8583Spec();

    private static final FieldTable<Iso8583Spec> TABLE = FieldTable.builder(MARKER)
            .field(Iso8583Fields.F002_PAN, "Primary account number (PAN)", TextField.variable(2, 19).digits())
            .censor(FieldSensitivity.custom(SensitivityMasks.pan()))
            .field(Iso8583Fields.F003_PROC_CODE, "Processing code", TextField.fixed(6).digits())
            .censor(FieldSensitivity.none())
            .field(Iso8583Fields.F004_AMOUNT, "Transaction amount", TextField.fixed(12).digits())
            .censor(FieldSensitivity.none())
            .field(Iso8583Fields.F011_STAN, "System trace audit number (STAN)", TextField.fixed(6).digits())
            .censor(FieldSensitivity.none())
            .field(Iso8583Fields.F012_DATETIME, "Local transaction date and time", TextField.fixed(12).digits())
            .censor(FieldSensitivity.none())
            .field(Iso8583Fields.F041_TERMINAL_ID, "Card acceptor terminal ID", TextField.fixed(8))
            .censor(FieldSensitivity.none())
            .field(Iso8583Fields.F052_PIN_BLOCK, "PIN block", BinaryField.fixed(8))
            .censor(FieldSensitivity.hidden())
            .field(Iso8583Fields.F070_NETWORK_MGMT_INFO_CODE, "Network management information code",
                    TextField.fixed(3).digits())
            .censor(FieldSensitivity.none())
            .build();

    private Iso8583Spec() {
        // phantom marker / static entry points
    }

    /**
     * Returns the marker instance that scopes every {@link Iso8583Fields} {@link FieldKey}, for use as the
     * {@code spec} argument of {@link MessageBuilder#forSpec(Object)} when building a new message.
     *
     * @return the stable, immutable singleton marker instance; never {@code null}.
     */
    public static Iso8583Spec marker() {
        return MARKER;
    }

    /**
     * Parses an ISO 8583 message, see {@link FieldTable#parse(PacqBuf)}.
     *
     * <p>Never throws on malformed input: it is returned as a failure {@link ParseResult} at the absolute byte
     * offset, whose tree holds what was read before the error. The bytes after it are one {@code UNKNOWN} node.
     *
     * <p><strong>Undeclared field.</strong> The length of a field that the bitmap announces and
     * {@link Iso8583Fields} does not declare is not known. The fields before it are read; the error names its
     * number and carries the offset where it starts. The bytes from there on are one {@code UNKNOWN} node, and
     * so are the bytes after the last declared field, where the parse succeeds.
     *
     * <p>An {@code UNKNOWN} node displays stars, because its bytes can hold card data;
     * {@link dev.pacq.core.trace.UnknownBytes#SHOWN} shows them in a trace for a test environment.
     *
     * @param buf the input buffer; must not be {@code null}.
     * @return a {@link ParseResult} carrying the full tree + message on success, or the tree
     *         read so far + {@link ParseError} on failure. Never {@code null}; never throws on bad data.
     * @throws NullPointerException if {@code buf} is {@code null}.
     */
    public static ParseResult<Iso8583Spec> parse(PacqBuf buf) {
        return TABLE.parse(buf);
    }

    /**
     * Serializes an ISO 8583 message, see {@link FieldTable#serialize(Message)}. The bitmap is computed from the
     * fields the message holds.
     *
     * @param message the message to serialize; must not be {@code null}.
     * @return {@code Outcome.success(bytes)} with the wire bytes on success, or
     *         {@code Outcome.failure(serializationError)} on failure, also for a value under a key that
     *         {@link Iso8583Fields} does not declare. Never {@code null}; never throws on bad data.
     * @throws NullPointerException if {@code message} is {@code null}.
     */
    public static Outcome<byte[]> serialize(Message<Iso8583Spec> message) {
        return TABLE.serialize(message);
    }
}
