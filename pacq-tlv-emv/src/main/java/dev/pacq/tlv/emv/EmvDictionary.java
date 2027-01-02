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
import dev.pacq.ber.tlv.internal.TagDictionary;
import dev.pacq.ber.tlv.internal.ValueForm;
import dev.pacq.core.FieldId;
import dev.pacq.core.sensitivity.FieldSensitivity;
import io.vavr.control.Option;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/**
 * What the tags of EMV data mean, the same at every nesting level: a primitive tag is its octets, a constructed
 * one a template of EMV tags. Only the sensitivity depends on the tag.
 *
 * <h2>Thread Safety</h2>
 * <p>Immutable — safe for concurrent use.</p>
 */
final class EmvDictionary implements TagDictionary<EmvBerTlvSpec> {

    /** The dictionary without further sensitivities. */
    static final EmvDictionary DEFAULT = new EmvDictionary(Map.of());

    /** The checked sensitivities of the caller under upper-case tags. */
    private final Map<String, FieldSensitivity> sensitivities;

    private EmvDictionary(Map<String, FieldSensitivity> sensitivities) {
        this.sensitivities = sensitivities;
    }

    /**
     * Returns the dictionary with the sensitivities of the caller, after checking that none of them
     * can make card data readable: a tag this class protects itself is refused, and so is a custom
     * transform of a template, because it would replace the masks of the tags inside.
     *
     * @param tagSensitivities the sensitivity by the hex form of the tag.
     * @throws NullPointerException     if the map, a key or a value is {@code null}.
     * @throws IllegalArgumentException if {@code tagSensitivities} names a tag that cannot be set.
     */
    static EmvDictionary with(Map<String, FieldSensitivity> tagSensitivities) {
        Objects.requireNonNull(tagSensitivities, "tagSensitivities");
        Map<String, FieldSensitivity> result = new HashMap<>();
        tagSensitivities.forEach((tagHex, sensitivity) -> {
            String normalized = EmvTags.normalizeHex(tagHex);
            Objects.requireNonNull(sensitivity, "sensitivity of tag " + normalized);
            if (normalized.isEmpty() || !BerTlvCodec.isTag(FieldId.string(normalized))) {
                throw new IllegalArgumentException("'" + tagHex + "' is not the hex form of one BER-TLV tag");
            }
            if (fixedSensitivity(normalized).isDefined()) {
                throw new IllegalArgumentException("the sensitivity of tag " + normalized + " is fixed");
            }
            if (BerTlvCodec.isConstructed(FieldId.string(normalized))
                    && sensitivity instanceof FieldSensitivity.Custom) {
                throw new IllegalArgumentException("template " + normalized + " can be masked or hidden only");
            }
            if (result.put(normalized, sensitivity) != null) {
                throw new IllegalArgumentException("tag " + normalized + " is given twice");
            }
        });
        return new EmvDictionary(result);
    }

    @Override
    public EmvBerTlvSpec marker() {
        return EmvBerTlvSpec.marker();
    }

    @Override
    public Primitive<?> primitive(String tag) {
        return new Primitive<>(Option.none(), sensitivity(tag), ValueForm.bytes());
    }

    @Override
    public Template<?> template(String tag) {
        return new Template<>(Option.none(), sensitivity(tag), this);
    }

    private FieldSensitivity sensitivity(String tag) {
        return fixedSensitivity(tag)
                .orElse(() -> Option.of(sensitivities.get(tag)))
                .getOrElse(FieldSensitivity.none());
    }

    private static Option<FieldSensitivity> fixedSensitivity(String tag) {
        return switch (tag) {
            // Track data: 57 = track 2 equivalent, 56 = track 1, 9F6B = track 2 of contactless mag-stripe mode.
            case "57", "56", "9F6B" -> Option.some(FieldSensitivity.hidden());
            // 5A is the PAN in packed BCD: SensitivityMasks.pan() counts bytes as digits and would leave
            // most of it readable, so the whole item is masked.
            case "5A", "9F26" -> Option.some(FieldSensitivity.masked());
            default -> Option.none();
        };
    }
}
