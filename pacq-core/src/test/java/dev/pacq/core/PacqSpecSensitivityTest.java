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

import dev.pacq.core.field.DataNode;
import dev.pacq.core.field.FieldNode;
import dev.pacq.core.field.StructureNode;
import dev.pacq.core.field.UnknownNode;
import dev.pacq.core.layer.Layers;
import dev.pacq.core.sensitivity.FieldSensitivity;
import io.vavr.collection.List;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Unit tests for {@code .censor(...)} builder integration and declared-sensitivity propagation
 * through the parse pipeline and {@code with*} message transforms.
 *
 * <p>Conventions: JUnit 5 + AssertJ; {@code test_<action>_<when>_<expected>} snake_case;
 * AAA layout.
 */
class PacqSpecSensitivityTest {

    interface MySpec {}

    private static MySpec mySpec() {
        return new MySpec() {};
    }

    // -----------------------------------------------------------------------
    // Builder .censor(...) guards
    // -----------------------------------------------------------------------

    @Test
    void test_censor_afterFieldDeclaration_setsLastDeclaredFieldLevel() {
        MySpec spec = mySpec();
        FieldKey<MySpec, String> key = FieldKey.of(1);

        PacqSpec<MySpec> pacqSpec = PacqSpec.<MySpec>builder(spec)
                .withField(key, Layers.numericText(2))
                .censor(FieldSensitivity.masked())
                .build();

        byte[] payload = {'4', '2'};
        ParseResult<MySpec> result = pacqSpec.parse(PacqBuf.wrap(payload));

        assertThat(result.isSuccess()).isTrue();
        assertThat(result.rootNode().children().get(0).sensitivity()).isEqualTo(FieldSensitivity.masked());
    }

    @Test
    void test_noCensorCall_fieldDefaultsToNone() {
        MySpec spec = mySpec();
        FieldKey<MySpec, String> key = FieldKey.of(1);

        PacqSpec<MySpec> pacqSpec = PacqSpec.<MySpec>builder(spec)
                .withField(key, Layers.numericText(2))
                .build();

        ParseResult<MySpec> result = pacqSpec.parse(PacqBuf.wrap(new byte[] {'4', '2'}));

        assertThat(result.rootNode().children().get(0).sensitivity()).isEqualTo(FieldSensitivity.none());
    }

    @Test
    void test_censor_beforeAnyFieldDeclared_throwsIllegalStateException() {
        MySpec spec = mySpec();
        PacqSpec.Builder<MySpec> builder = PacqSpec.builder(spec);

        assertThatThrownBy(() -> builder.censor(FieldSensitivity.masked()))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void test_censor_afterBuild_throwsIllegalStateException() {
        MySpec spec = mySpec();
        FieldKey<MySpec, String> key = FieldKey.of(1);
        PacqSpec.Builder<MySpec> builder = PacqSpec.<MySpec>builder(spec)
                .withField(key, Layers.numericText(2));
        builder.build();

        assertThatThrownBy(() -> builder.censor(FieldSensitivity.masked()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("already consumed");
    }

    @Test
    void test_censor_withNullSensitivity_throwsNullPointerException() {
        MySpec spec = mySpec();
        FieldKey<MySpec, String> key = FieldKey.of(1);
        PacqSpec.Builder<MySpec> builder = PacqSpec.<MySpec>builder(spec)
                .withField(key, Layers.numericText(2));

        assertThatThrownBy(() -> builder.censor(null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void test_censor_afterRedeclaringEarlierField_appliesToReDeclaredFieldNotListTail() {
        // withField(A).withField(B).censor(X).withField(A').censor(Y)
        // addOrReplaceDescriptor replaces A in place at index 0 (last-wins), so descriptors
        // end up [A', B] — A' is NOT the list tail. censor(Y) after re-declaring A must land
        // on A' (index 0), not on B (the list tail).
        MySpec spec = mySpec();
        FieldKey<MySpec, String> keyA = FieldKey.of(1);
        FieldKey<MySpec, String> keyB = FieldKey.of(2);

        PacqSpec<MySpec> pacqSpec = PacqSpec.<MySpec>builder(spec)
                .withField(keyA, Layers.numericText(2))
                .withField(keyB, Layers.numericText(2))
                .censor(FieldSensitivity.masked())
                .withField(keyA, Layers.numericText(2))
                .censor(FieldSensitivity.hidden())
                .build();

        ParseResult<MySpec> result = pacqSpec.parse(PacqBuf.wrap(new byte[] {'1', '1', '2', '2'}));

        assertThat(result.isSuccess()).isTrue();
        List<FieldNode> children = result.rootNode().children();
        FieldNode fieldA = children.find(c -> c.id().equals(io.vavr.control.Option.some(keyA.id()))).get();
        FieldNode fieldB = children.find(c -> c.id().equals(io.vavr.control.Option.some(keyB.id()))).get();

        assertThat(fieldA.sensitivity()).isEqualTo(FieldSensitivity.hidden());
        assertThat(fieldB.sensitivity()).isEqualTo(FieldSensitivity.masked());
    }

    @Test
    void test_censor_thenRedeclareSameKeyWithoutRecensoring_preservesPreviousLevel() {
        // censor(MASKED) then re-declare the SAME field (no further censor call) must NOT
        // silently reset the level to NONE — addOrReplaceDescriptor must carry the previously
        // declared sensitivity over onto the replacement descriptor.
        MySpec spec = mySpec();
        FieldKey<MySpec, String> key = FieldKey.of(1);

        PacqSpec<MySpec> pacqSpec = PacqSpec.<MySpec>builder(spec)
                .withField(key, Layers.numericText(2))
                .censor(FieldSensitivity.masked())
                .withField(key, Layers.numericText(2))
                .build();

        ParseResult<MySpec> result = pacqSpec.parse(PacqBuf.wrap(new byte[] {'4', '2'}));

        assertThat(result.isSuccess()).isTrue();
        assertThat(result.rootNode().children().get(0).sensitivity()).isEqualTo(FieldSensitivity.masked());
    }

    @Test
    void test_censor_thenRedeclareThenExplicitCensorNone_clearsPreviousLevel() {
        // After re-declaring, an explicit .censor(FieldSensitivity.none()) call must still be
        // able to clear a previously-preserved level.
        MySpec spec = mySpec();
        FieldKey<MySpec, String> key = FieldKey.of(1);

        PacqSpec<MySpec> pacqSpec = PacqSpec.<MySpec>builder(spec)
                .withField(key, Layers.numericText(2))
                .censor(FieldSensitivity.masked())
                .withField(key, Layers.numericText(2))
                .censor(FieldSensitivity.none())
                .build();

        ParseResult<MySpec> result = pacqSpec.parse(PacqBuf.wrap(new byte[] {'4', '2'}));

        assertThat(result.isSuccess()).isTrue();
        assertThat(result.rootNode().children().get(0).sensitivity()).isEqualTo(FieldSensitivity.none());
    }

    // -----------------------------------------------------------------------
    // Parse pipeline carries the declared level
    // -----------------------------------------------------------------------

    @Test
    void test_parse_censoredFlatField_dataNodeReportsDeclaredLevel() {
        MySpec spec = mySpec();
        FieldKey<MySpec, String> key = FieldKey.of(1);

        PacqSpec<MySpec> pacqSpec = PacqSpec.<MySpec>builder(spec)
                .withField(key, Layers.asciiText(4))
                .censor(FieldSensitivity.masked())
                .build();

        ParseResult<MySpec> result = pacqSpec.parse(PacqBuf.wrap("TEST".getBytes(StandardCharsets.US_ASCII)));

        assertThat(result.rootNode().children().get(0)).isInstanceOf(DataNode.class);
        assertThat(result.rootNode().children().get(0).sensitivity()).isEqualTo(FieldSensitivity.masked());
    }

    @Test
    void test_parse_undeclaredTrailingBytes_unknownNodeReportsNone() {
        MySpec spec = mySpec();
        FieldKey<MySpec, String> key = FieldKey.of(1);

        PacqSpec<MySpec> pacqSpec = PacqSpec.<MySpec>builder(spec)
                .withField(key, Layers.asciiText(2))
                .censor(FieldSensitivity.hidden())
                .build();

        byte[] payload = "ABXY".getBytes(StandardCharsets.US_ASCII);
        ParseResult<MySpec> result = pacqSpec.parse(PacqBuf.wrap(payload));

        FieldNode last = result.rootNode().children().last();
        assertThat(last).isInstanceOf(UnknownNode.class);
        assertThat(last.sensitivity()).isEqualTo(FieldSensitivity.none());
    }

    @Test
    void test_parse_rootStructureNode_alwaysReportsNone() {
        MySpec spec = mySpec();
        FieldKey<MySpec, String> key = FieldKey.of(1);

        PacqSpec<MySpec> pacqSpec = PacqSpec.<MySpec>builder(spec)
                .withField(key, Layers.asciiText(2))
                .censor(FieldSensitivity.hidden())
                .build();

        ParseResult<MySpec> result = pacqSpec.parse(PacqBuf.wrap("AB".getBytes(StandardCharsets.US_ASCII)));

        assertThat(result.rootNode().sensitivity()).isEqualTo(FieldSensitivity.none());
    }

    // -----------------------------------------------------------------------
    // childFormat graft carries the declared level, also after rebase/wireParent
    // -----------------------------------------------------------------------

    interface ChildSpec {}

    private static ChildSpec childSpecInstance() {
        return new ChildSpec() {};
    }

    @Test
    void test_parse_censoredChildFormatField_graftedStructureNodeReportsDeclaredLevel() {
        FieldKey<ChildSpec, String> childKey = FieldKey.of(1);
        PacqSpec<ChildSpec> childSpec = PacqSpec.<ChildSpec>builder(childSpecInstance())
                .withField(childKey, Layers.numericText(2))
                .build();

        MySpec parentSpec = mySpec();
        FieldKey<MySpec, Message<ChildSpec>> childFormatKey = FieldKey.of(1);
        PacqSpec<MySpec> pacqSpec = PacqSpec.<MySpec>builder(parentSpec)
                .withChildFormat(childFormatKey, 2, childSpec)
                .censor(FieldSensitivity.hidden())
                .build();

        ParseResult<MySpec> result = pacqSpec.parse(PacqBuf.wrap(new byte[] {'4', '2'}));

        assertThat(result.isSuccess()).isTrue();
        FieldNode grafted = result.rootNode().children().get(0);
        assertThat(grafted).isInstanceOf(StructureNode.class);
        assertThat(grafted.sensitivity()).isEqualTo(FieldSensitivity.hidden());
    }

    @Test
    void test_parse_censoredNestedFieldUnderChildFormat_graftedChildRetainsOwnDeclaredLevel() {
        // A field censored INSIDE the child spec must retain its own declared sensitivity after
        // being re-based across the childFormat graft boundary: it must NOT be reset to NONE,
        // and must NOT be overwritten by the parent childFormat field's own level.
        FieldKey<ChildSpec, String> childKey = FieldKey.of(1);
        PacqSpec<ChildSpec> childSpec = PacqSpec.<ChildSpec>builder(childSpecInstance())
                .withField(childKey, Layers.numericText(2))
                .censor(FieldSensitivity.masked())
                .build();

        MySpec parentSpec = mySpec();
        FieldKey<MySpec, Message<ChildSpec>> childFormatKey = FieldKey.of(1);
        PacqSpec<MySpec> pacqSpec = PacqSpec.<MySpec>builder(parentSpec)
                .withChildFormat(childFormatKey, 2, childSpec)
                .censor(FieldSensitivity.hidden())
                .build();

        ParseResult<MySpec> result = pacqSpec.parse(PacqBuf.wrap(new byte[] {'4', '2'}));

        assertThat(result.isSuccess()).isTrue();
        FieldNode grafted = result.rootNode().children().get(0);
        assertThat(grafted.sensitivity()).isEqualTo(FieldSensitivity.hidden());

        FieldNode nestedChild = grafted.children().get(0);
        assertThat(nestedChild.sensitivity())
                .as("the child spec's own MASKED declaration must survive the rebase/graft, "
                        + "not be dropped to NONE or overwritten by the parent's HIDDEN level")
                .isEqualTo(FieldSensitivity.masked());
    }

    @Test
    void test_parse_censoredNestedFieldUnderFailedChildFormat_partialGraftRetainsOwnDeclaredLevel() {
        // The same on the FAILURE path (the child parse fails): the partial child subtree must also
        // retain its declared sensitivity.
        FieldKey<ChildSpec, String> childKeyA = FieldKey.of(1);
        FieldKey<ChildSpec, String> childKeyB = FieldKey.of(2);
        PacqSpec<ChildSpec> childSpec = PacqSpec.<ChildSpec>builder(childSpecInstance())
                .withField(childKeyA, Layers.numericText(2))
                .censor(FieldSensitivity.masked())
                .withField(childKeyB, Layers.numericText(2))
                .build();

        MySpec parentSpec = mySpec();
        FieldKey<MySpec, Message<ChildSpec>> childFormatKey = FieldKey.of(1);
        PacqSpec<MySpec> pacqSpec = PacqSpec.<MySpec>builder(parentSpec)
                .withChildFormat(childFormatKey, 4, childSpec)
                .build();

        // First 2 bytes valid numeric (field A succeeds), next 2 bytes non-numeric (field B fails).
        ParseResult<MySpec> result = pacqSpec.parse(PacqBuf.wrap(new byte[] {'4', '2', 'X', 'Y'}));

        assertThat(result.isFailure()).isTrue();
        FieldNode grafted = result.rootNode().children().get(0);
        assertThat(grafted).isInstanceOf(StructureNode.class);
        FieldNode partialChild = grafted.children().get(0);
        assertThat(partialChild.sensitivity()).isEqualTo(FieldSensitivity.masked());
    }

    // -----------------------------------------------------------------------
    // Declaration survives with*/withFieldTransform
    // -----------------------------------------------------------------------

    @Test
    void test_declaredSensitivity_survivesMessageWithTransform() {
        MySpec spec = mySpec();
        FieldKey<MySpec, String> key = FieldKey.of(1);
        PacqSpec<MySpec> pacqSpec = PacqSpec.<MySpec>builder(spec)
                .withField(key, Layers.asciiText(4))
                .censor(FieldSensitivity.masked())
                .build();

        byte[] payload = "TEST".getBytes(StandardCharsets.US_ASCII);
        ParseResult<MySpec> firstResult = pacqSpec.parse(PacqBuf.wrap(payload));
        Message<MySpec> original = firstResult.message().get();

        Message<MySpec> transformed = original.with(key, "CHANGED");
        Message<MySpec> transformedAgain =
                transformed.withFieldTransform(key, v -> v + "!");

        assertThat(transformedAgain.get(key)).contains("CHANGED!");

        // The spec itself is immutable and untouched by with()/withFieldTransform() — re-parsing
        // the same bytes with the same spec still yields the identical declared sensitivity.
        ParseResult<MySpec> secondResult = pacqSpec.parse(PacqBuf.wrap(payload));
        assertThat(secondResult.rootNode().children().get(0).sensitivity())
                .isEqualTo(firstResult.rootNode().children().get(0).sensitivity())
                .isEqualTo(FieldSensitivity.masked());
    }

    @Test
    void test_declaredSensitivity_unaffectedByAbsentKeyWithFieldTransformNoOp() {
        MySpec spec = mySpec();
        FieldKey<MySpec, String> key = FieldKey.of(1);
        FieldKey<MySpec, String> absentKey = FieldKey.of(99);
        PacqSpec<MySpec> pacqSpec = PacqSpec.<MySpec>builder(spec)
                .withField(key, Layers.asciiText(4))
                .censor(FieldSensitivity.hidden())
                .build();

        byte[] payload = "TEST".getBytes(StandardCharsets.US_ASCII);
        ParseResult<MySpec> result = pacqSpec.parse(PacqBuf.wrap(payload));
        Message<MySpec> original = result.message().get();

        Message<MySpec> afterNoOpTransform =
                original.withFieldTransform(absentKey, v -> v + "?");

        assertThat(afterNoOpTransform.get(absentKey)).isEmpty();
        ParseResult<MySpec> reparsed = pacqSpec.parse(PacqBuf.wrap(payload));
        assertThat(reparsed.rootNode().children().get(0).sensitivity()).isEqualTo(FieldSensitivity.hidden());
    }
}
