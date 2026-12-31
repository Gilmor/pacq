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
package dev.pacq.core.sensitivity;

import dev.pacq.core.FieldKey;
import dev.pacq.core.Message;
import dev.pacq.core.PacqBuf;
import dev.pacq.core.PacqSpec;
import dev.pacq.core.ParseResult;
import dev.pacq.core.field.FieldNode;
import dev.pacq.core.layer.Layers;
import dev.pacq.core.outcome.ParseError;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Behavioral tests for the {@link FieldNode} display/raw accessors and the {@link
 * SensitivityProjection} tiers they delegate to.
 *
 * <p>Conventions: JUnit 5 + AssertJ; {@code test_<action>_<when>_<expected>} snake_case; AAA
 * layout. In-code byte fixtures only — no {@code .bin} files.
 */
class DisplaySurfaceTest {

    // -----------------------------------------------------------------------
    // Flat spec fixture — single field, no nesting
    // -----------------------------------------------------------------------

    interface FlatSpec {}

    private static FlatSpec flatSpecInstance() {
        return new FlatSpec() {};
    }

    private static final FieldKey<FlatSpec, String> FLAT_FIELD = FieldKey.of(1);

    // -----------------------------------------------------------------------
    // Two-level fixture: EnvelopeSpec --childFormat(2)--> InnerSpec (parent-wins case)
    // -----------------------------------------------------------------------

    interface InnerSpec {}

    private static InnerSpec innerSpecInstance() {
        return new InnerSpec() {};
    }

    private static final FieldKey<InnerSpec, String> INNER_FIELD = FieldKey.of(1);

    interface EnvelopeSpec {}

    private static EnvelopeSpec envelopeSpecInstance() {
        return new EnvelopeSpec() {};
    }

    private static final FieldKey<EnvelopeSpec, Message<InnerSpec>> ENVELOPE_CHILD = FieldKey.of(1);

    // -----------------------------------------------------------------------
    // NONE tier
    // -----------------------------------------------------------------------

    @Test
    void test_displayBytesAndDisplayValue_noneTier_equalRawUnmasked() {
        PacqSpec<FlatSpec> spec = PacqSpec.<FlatSpec>builder(flatSpecInstance())
                .withField(FLAT_FIELD, Layers.asciiText(4))
                .build();
        byte[] payload = "TEST".getBytes(StandardCharsets.US_ASCII);
        PacqBuf source = PacqBuf.wrap(payload);

        ParseResult<FlatSpec> result = spec.parse(source);
        FieldNode field = result.rootNode().children().get(0);

        PacqBuf displayBytes = field.displayBytes(source);
        PacqBuf rawBytes = field.rawBytes(source);

        assertThat(displayBytes.getBytes(0, displayBytes.readableBytes()))
                .isEqualTo(rawBytes.getBytes(0, rawBytes.readableBytes()));
        assertThat(field.displayValue(source)).isEqualTo(hexOf(payload));
        assertThat(field.rawValue(source)).isEqualTo(field.displayValue(source));
    }

    // -----------------------------------------------------------------------
    // MASKED tier
    // -----------------------------------------------------------------------

    @Test
    void test_displayBytesAndDisplayValue_maskedTier_lengthPreservingAsteriskMask() {
        PacqSpec<FlatSpec> spec = PacqSpec.<FlatSpec>builder(flatSpecInstance())
                .withField(FLAT_FIELD, Layers.numericText(4))
                .censor(FieldSensitivity.masked())
                .build();
        byte[] payload = "1234".getBytes(StandardCharsets.US_ASCII);
        PacqBuf source = PacqBuf.wrap(payload);

        ParseResult<FlatSpec> result = spec.parse(source);
        FieldNode field = result.rootNode().children().get(0);

        PacqBuf displayBytes = field.displayBytes(source);
        byte[] maskedBytes = displayBytes.getBytes(0, displayBytes.readableBytes());
        PacqBuf rawBytesBuf = field.rawBytes(source);
        byte[] rawBytes = rawBytesBuf.getBytes(0, rawBytesBuf.readableBytes());

        assertThat(maskedBytes).hasSize(payload.length);
        for (byte maskedByte : maskedBytes) {
            assertThat(maskedByte).isEqualTo((byte) 0x2A);
        }
        for (int i = 0; i < payload.length; i++) {
            assertThat(rawBytes[i]).isNotEqualTo((byte) 0x2A);
            assertThat(maskedBytes[i]).isNotEqualTo(rawBytes[i]);
        }
        assertThat(field.displayValue(source)).isEqualTo("*".repeat(payload.length));
    }

    // -----------------------------------------------------------------------
    // HIDDEN tier
    // -----------------------------------------------------------------------

    @Test
    void test_displayBytesAndDisplayValue_hiddenTier_contentFreePlaceholder() {
        PacqSpec<FlatSpec> spec = PacqSpec.<FlatSpec>builder(flatSpecInstance())
                .withField(FLAT_FIELD, Layers.asciiText(4))
                .censor(FieldSensitivity.hidden())
                .build();
        byte[] payload = "SECR".getBytes(StandardCharsets.US_ASCII);
        PacqBuf source = PacqBuf.wrap(payload);

        ParseResult<FlatSpec> result = spec.parse(source);
        FieldNode field = result.rootNode().children().get(0);

        assertThat(field.displayBytes(source).readableBytes()).isZero();
        assertThat(field.displayValue(source)).isEqualTo("[hidden]");
    }

    // -----------------------------------------------------------------------
    // Parent-wins integration — the leak-proof heart
    // -----------------------------------------------------------------------

    @Test
    void test_displayBytesAndDisplayValue_parentWinsHiddenEnvelope_overridesOwnNoneDeclaration() {
        PacqSpec<InnerSpec> inner = PacqSpec.<InnerSpec>builder(innerSpecInstance())
                .withField(INNER_FIELD, Layers.numericText(2))
                .build();
        PacqSpec<EnvelopeSpec> envelope = PacqSpec.<EnvelopeSpec>builder(envelopeSpecInstance())
                .withChildFormat(ENVELOPE_CHILD, 2, inner)
                .censor(FieldSensitivity.hidden())
                .build();
        byte[] payload = "42".getBytes(StandardCharsets.US_ASCII);
        PacqBuf source = PacqBuf.wrap(payload);

        ParseResult<EnvelopeSpec> result = envelope.parse(source);
        FieldNode envelopeNode = result.rootNode().children().get(0);
        FieldNode nestedField = envelopeNode.children().get(0);

        assertThat(nestedField.sensitivity()).isEqualTo(FieldSensitivity.none());
        assertThat(nestedField.effectiveSensitivity()).isEqualTo(FieldSensitivity.hidden());
        assertThat(nestedField.displayBytes(source).readableBytes()).isZero();
        assertThat(nestedField.displayValue(source)).isEqualTo("[hidden]");
    }

    // -----------------------------------------------------------------------
    // CUSTOM tier — handler applied
    // -----------------------------------------------------------------------

    @Test
    void test_displayBytesAndDisplayValue_customTier_appliesHandlerAndRendersItsHexResult() {
        // The caller-supplied handler is invoked and its (masked)
        // bytes are returned/rendered as-is; see CensorshipRoundTripTest for the fuller
        // round-trip coverage of this behavior.
        PacqSpec<FlatSpec> spec = PacqSpec.<FlatSpec>builder(flatSpecInstance())
                .withField(FLAT_FIELD, Layers.asciiText(4))
                .censor(FieldSensitivity.custom(buf -> PacqBuf.wrap(new byte[] {'*', '*', '*', '*'})))
                .build();
        byte[] payload = "SECR".getBytes(StandardCharsets.US_ASCII);
        PacqBuf source = PacqBuf.wrap(payload);

        ParseResult<FlatSpec> result = spec.parse(source);
        FieldNode field = result.rootNode().children().get(0);

        PacqBuf displayed = field.displayBytes(source);
        assertThat(displayed.readableBytes()).isEqualTo(4);
        assertThat(displayed.getBytes(0, 4)).isEqualTo(new byte[] {'*', '*', '*', '*'});
        assertThat(field.displayValue(source)).isEqualTo("2A2A2A2A");
    }

    // -----------------------------------------------------------------------
    // Container nodes — never the raw bytes of their children
    // -----------------------------------------------------------------------

    @Test
    void test_displaySurfaces_containerNode_areEmpty() {
        PacqSpec<FlatSpec> spec = PacqSpec.<FlatSpec>builder(flatSpecInstance())
                .withField(FLAT_FIELD, Layers.asciiText(4))
                .censor(FieldSensitivity.hidden())
                .build();
        PacqBuf source = PacqBuf.wrap("SECR".getBytes(StandardCharsets.US_ASCII));

        FieldNode root = spec.parse(source).rootNode();

        assertThat(root.hasChildren()).isTrue();
        assertThat(root.displayValue(source)).isEmpty();
        assertThat(root.displayBytes(source).readableBytes()).isZero();
        assertThat(root.rawValue(source)).isEqualTo("53454352");
        assertThatThrownBy(() -> root.displayValue(null)).isInstanceOf(NullPointerException.class);
    }

    // -----------------------------------------------------------------------
    // ParseError hygiene
    // -----------------------------------------------------------------------

    @Test
    void test_parseError_truncatedHiddenField_containsNoRawSensitiveByteContent() {
        PacqSpec<FlatSpec> spec = PacqSpec.<FlatSpec>builder(flatSpecInstance())
                .withField(FLAT_FIELD, Layers.asciiText(4))
                .censor(FieldSensitivity.hidden())
                .build();
        byte[] payload = "AB".getBytes(StandardCharsets.US_ASCII);

        ParseResult<FlatSpec> result = spec.parse(PacqBuf.wrap(payload));

        assertThat(result.isFailure()).isTrue();
        ParseError error = result.error().get();
        String rawPayloadText = new String(payload, StandardCharsets.US_ASCII);
        String rawPayloadHex = hexOf(payload);

        assertThat(error.message()).doesNotContain(rawPayloadText).doesNotContain(rawPayloadHex);
        assertThat(error.expected()).doesNotContain(rawPayloadText).doesNotContain(rawPayloadHex);
        assertThat(error.observed()).doesNotContain(rawPayloadText).doesNotContain(rawPayloadHex);
    }

    @Test
    void test_parseError_truncatedMaskedField_containsNoRawSensitiveByteContent() {
        PacqSpec<FlatSpec> spec = PacqSpec.<FlatSpec>builder(flatSpecInstance())
                .withField(FLAT_FIELD, Layers.numericText(4))
                .censor(FieldSensitivity.masked())
                .build();
        byte[] payload = "12".getBytes(StandardCharsets.US_ASCII);

        ParseResult<FlatSpec> result = spec.parse(PacqBuf.wrap(payload));

        assertThat(result.isFailure()).isTrue();
        ParseError error = result.error().get();
        String rawPayloadText = new String(payload, StandardCharsets.US_ASCII);
        String rawPayloadHex = hexOf(payload);

        assertThat(error.message()).doesNotContain(rawPayloadText).doesNotContain(rawPayloadHex);
        assertThat(error.expected()).doesNotContain(rawPayloadText).doesNotContain(rawPayloadHex);
        assertThat(error.observed()).doesNotContain(rawPayloadText).doesNotContain(rawPayloadHex);
    }

    // -----------------------------------------------------------------------
    // Null-guard tests
    // -----------------------------------------------------------------------

    @Test
    void test_rawBytes_nullSource_throwsNullPointerException() {
        FieldNode field = flatNoneFieldNode();

        assertThatThrownBy(() -> field.rawBytes(null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    void test_displayBytes_nullSource_throwsNullPointerException() {
        FieldNode field = flatNoneFieldNode();

        assertThatThrownBy(() -> field.displayBytes(null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    void test_rawValue_nullSource_throwsNullPointerException() {
        FieldNode field = flatNoneFieldNode();

        assertThatThrownBy(() -> field.rawValue(null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    void test_displayValue_nullSource_throwsNullPointerException() {
        FieldNode field = flatNoneFieldNode();

        assertThatThrownBy(() -> field.displayValue(null)).isInstanceOf(NullPointerException.class);
    }

    // -----------------------------------------------------------------------
    // Fixtures
    // -----------------------------------------------------------------------

    private static FieldNode flatNoneFieldNode() {
        PacqSpec<FlatSpec> spec = PacqSpec.<FlatSpec>builder(flatSpecInstance())
                .withField(FLAT_FIELD, Layers.asciiText(4))
                .build();
        ParseResult<FlatSpec> result = spec.parse(PacqBuf.wrap("TEST".getBytes(StandardCharsets.US_ASCII)));
        return result.rootNode().children().get(0);
    }

    private static String hexOf(byte[] bytes) {
        StringBuilder hex = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            String byteHex = Integer.toHexString(b & 0xFF).toUpperCase(Locale.ROOT);
            if (byteHex.length() < 2) {
                hex.append('0');
            }
            hex.append(byteHex);
        }
        return hex.toString();
    }
}
