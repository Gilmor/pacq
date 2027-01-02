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
package dev.pacq.tlv.emv;

import cz.gil.outcome.Outcome;
import dev.pacq.ber.tlv.internal.BerTlvCodec;
import dev.pacq.ber.tlv.internal.OctetForm;
import dev.pacq.core.Message;
import dev.pacq.core.PacqBuf;
import dev.pacq.core.PacqSpec;
import dev.pacq.core.ParseResult;
import dev.pacq.core.sensitivity.FieldSensitivity;

import java.util.Map;
import java.util.Objects;

/**
 * EMV data in hex text, from {@link EmvBerTlvSpec#asHexText()}: each octet of a tag, a length or a value is two hex
 * characters in ASCII, in the templates too.
 *
 * <pre>{@code
 * EmvHexText hex = EmvBerTlvSpec.asHexText();
 * ParseResult<EmvBerTlvSpec> result = hex.parse(PacqBuf.wrap(received)); // the characters 9C0100
 * }</pre>
 *
 * <p>Keys, values and sensitivities are the same as in binary, a {@code byte[]} holds the octets and not the
 * characters. So a message read in one form can be written in the other.
 *
 * <p>Both letter cases are read and upper case is written, so <strong>data with lower-case characters is not
 * written back byte for byte</strong>.
 *
 * <p>Offsets and lengths, in the tree and in errors, are those of the wire: the tag {@code 9F02} takes 4 bytes. A
 * character that is no hex digit, and the unpaired last one of an odd number, is an error at its offset unless
 * another error before it stops the read. The error does not contain the character. A trace shows a value that is
 * not sensitive as the hex on the wire, in upper case.
 *
 * <h2>Thread Safety</h2>
 * <p>Immutable — safe for concurrent use.</p>
 */
public final class EmvHexText {

    static final EmvHexText INSTANCE = new EmvHexText();

    private EmvHexText() {
        // the only instance comes from EmvBerTlvSpec.asHexText()
    }

    /**
     * Parses hex text as {@link EmvBerTlvSpec#parse(PacqBuf)} parses binary data.
     *
     * @param buf the input buffer; must not be {@code null}.
     * @return the tree with the message, or with the error. Never {@code null}; never throws on bad data.
     * @throws NullPointerException if {@code buf} is {@code null}.
     */
    public ParseResult<EmvBerTlvSpec> parse(PacqBuf buf) {
        return BerTlvCodec.parse(buf, EmvDictionary.DEFAULT, OctetForm.HEX_TEXT);
    }

    /**
     * Parses as {@link #parse(PacqBuf)} does and applies the sensitivity the caller gives to further tags, under
     * the rules of {@link EmvBerTlvSpec#parse(PacqBuf, Map)}. A custom transform gets the octets of the value, as
     * in binary.
     *
     * @param buf              the input buffer; must not be {@code null}.
     * @param tagSensitivities the sensitivity by the hex form of the tag, in upper or lower case; must
     *                         not be {@code null}.
     * @return the result, as {@link #parse(PacqBuf)} returns it.
     * @throws NullPointerException     if an argument, a key or a value is {@code null}.
     * @throws IllegalArgumentException if a key is not one BER-TLV tag, is given twice in different
     *                                  case, or cannot be set.
     */
    public ParseResult<EmvBerTlvSpec> parse(PacqBuf buf, Map<String, FieldSensitivity> tagSensitivities) {
        Objects.requireNonNull(buf, "buf");
        return BerTlvCodec.parse(buf, EmvDictionary.with(tagSensitivities), OctetForm.HEX_TEXT);
    }

    /**
     * Writes a message as upper-case hex text, otherwise as {@link EmvBerTlvSpec#serialize(Message)} does.
     *
     * @param message the message to write; must not be {@code null}.
     * @return the characters in ASCII, or a {@code SerializationError}. Never {@code null}; never throws on bad
     *         data.
     * @throws NullPointerException if {@code message} is {@code null}.
     */
    public Outcome<byte[]> serialize(Message<EmvBerTlvSpec> message) {
        return BerTlvCodec.serialize(message, EmvDictionary.DEFAULT, OctetForm.HEX_TEXT);
    }

    /**
     * Returns the spec that reads hex text in a field of another format, see
     * {@link EmvBerTlvSpec#childSpec(PacqBuf)}.
     *
     * @param content the characters the spec will later parse; must not be {@code null}.
     * @return a freshly assembled spec; never {@code null}.
     * @throws NullPointerException if {@code content} is {@code null}.
     */
    public PacqSpec<EmvBerTlvSpec> childSpec(PacqBuf content) {
        return BerTlvCodec.childSpec(content, EmvDictionary.DEFAULT, OctetForm.HEX_TEXT);
    }

    /**
     * Returns the spec of {@link #childSpec(PacqBuf)} with the sensitivity the caller gives to further
     * tags, under the rules of {@link #parse(PacqBuf, Map)}.
     *
     * @param content          the characters the spec will later parse; must not be {@code null}.
     * @param tagSensitivities the sensitivity by the hex form of the tag, in upper or lower case; must
     *                         not be {@code null}.
     * @return a freshly assembled spec; never {@code null}.
     * @throws NullPointerException     if an argument, a key or a value is {@code null}.
     * @throws IllegalArgumentException if a key is not one BER-TLV tag, is given twice in different
     *                                  case, or cannot be set.
     */
    public PacqSpec<EmvBerTlvSpec> childSpec(PacqBuf content, Map<String, FieldSensitivity> tagSensitivities) {
        Objects.requireNonNull(content, "content");
        return BerTlvCodec.childSpec(content, EmvDictionary.with(tagSensitivities), OctetForm.HEX_TEXT);
    }

    /**
     * Returns the spec that writes {@code message} as hex text in a field of another format, see
     * {@link EmvBerTlvSpec#childSpec(Message)}.
     *
     * @param message the EMV message the spec will later write; must not be {@code null}.
     * @return a freshly assembled spec; never {@code null}.
     * @throws NullPointerException if {@code message} is {@code null}.
     */
    public PacqSpec<EmvBerTlvSpec> childSpec(Message<EmvBerTlvSpec> message) {
        return BerTlvCodec.childSpec(message, EmvDictionary.DEFAULT, OctetForm.HEX_TEXT);
    }
}
