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

import dev.pacq.ber.tlv.internal.BerTlvCodec;
import dev.pacq.core.FieldKey;
import dev.pacq.core.Message;
import io.vavr.collection.HashMap;
import io.vavr.collection.Map;
import io.vavr.control.Option;

import java.util.Objects;

/**
 * Public {@link FieldKey} constants for the constructed-template tags {@code 6F}, {@code A5}, and
 * {@code 70}, plus the shared primitive/constructed bit-classification helper every BER-TLV
 * tag decode relies on.
 *
 * <p>Each constant is typed {@code FieldKey<EmvBerTlvSpec, Message<EmvBerTlvSpec>>}: a
 * {@code childFormat} graft always yields a {@code STRUCTURE} node whose value is the nested
 * template's own {@code Message<EmvBerTlvSpec>} (the <em>same</em> phantom type recursively — see
 * {@link EmvBerTlvSpec}'s class Javadoc), so every {@link EmvTags} constant resolves identically
 * whether looked up at the top level or inside any depth of constructed-template nesting.
 *
 * <p>{@link #isConstructedTag(int)} is the single authoritative primitive/constructed
 * classification (bit 6, {@code 0x20}, of a tag's first byte) — the named constants below are only
 * the <em>named</em> subset; an unrecognized vendor tag whose first byte also carries this bit
 * recurses identically.
 */
public final class EmvTemplates {

    private EmvTemplates() {
        // constants-only class — no instances
    }

    /** Tag {@code 6F} — File Control Information (FCI) Template. */
    public static final FieldKey<EmvBerTlvSpec, Message<EmvBerTlvSpec>> TAG_6F_FCI_TEMPLATE = FieldKey.of("6F");

    /** Tag {@code A5} — File Control Information (FCI) Proprietary Template. */
    public static final FieldKey<EmvBerTlvSpec, Message<EmvBerTlvSpec>> TAG_A5_FCI_PROPRIETARY_TEMPLATE =
            FieldKey.of("A5");

    /** Tag {@code 70} — READ RECORD Response Message Template. */
    public static final FieldKey<EmvBerTlvSpec, Message<EmvBerTlvSpec>> TAG_70_RESPONSE_MESSAGE_TEMPLATE =
            FieldKey.of("70");

    private static final Map<String, FieldKey<EmvBerTlvSpec, Message<EmvBerTlvSpec>>> BY_HEX = buildCatalog();

    private static Map<String, FieldKey<EmvBerTlvSpec, Message<EmvBerTlvSpec>>> buildCatalog() {
        Map<String, FieldKey<EmvBerTlvSpec, Message<EmvBerTlvSpec>>> map = HashMap.empty();
        map = map.put("6F", TAG_6F_FCI_TEMPLATE);
        map = map.put("A5", TAG_A5_FCI_PROPRIETARY_TEMPLATE);
        map = map.put("70", TAG_70_RESPONSE_MESSAGE_TEMPLATE);
        return map;
    }

    /**
     * Returns the well-known constructed-template {@link FieldKey} constant registered for
     * {@code tagHex}, or {@link Option#none()} for an unnamed (vendor/proprietary) constructed tag.
     *
     * @param tagHex the tag hex string in any case; must not be {@code null}.
     * @return the matching named template constant, or {@link Option#none()}.
     * @throws NullPointerException if {@code tagHex} is {@code null}.
     */
    public static Option<FieldKey<EmvBerTlvSpec, Message<EmvBerTlvSpec>>> byHex(String tagHex) {
        Objects.requireNonNull(tagHex, "tagHex");
        return BY_HEX.get(EmvTags.normalizeHex(tagHex));
    }

    /**
     * Returns {@code true} iff bit 6 ({@code 0x20}) of a BER-TLV tag's first byte is set — the
     * authoritative primitive/constructed classification (ISO 7816-4 / EMV Book 3): {@code 0} means
     * primitive, {@code 1} means constructed. This is the SAME rule applied to every tag, named or
     * not — an unrecognized vendor tag whose first byte carries this bit still recurses as a
     * constructed template.
     *
     * @param firstTagByte the tag's first byte, as an unsigned value in {@code [0, 255]}.
     * @return {@code true} iff the tag is constructed.
     */
    public static boolean isConstructedTag(int firstTagByte) {
        return BerTlvCodec.isConstructed(firstTagByte);
    }
}
