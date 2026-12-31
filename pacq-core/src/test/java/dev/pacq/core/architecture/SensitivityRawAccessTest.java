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
package dev.pacq.core.architecture;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import dev.pacq.core.PacqBuf;
import dev.pacq.core.field.DecodedText;
import dev.pacq.core.trace.Trace;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noMethods;

/**
 * ArchUnit rule enforcing the {@code raw}/{@code display} naming convention:
 * any {@code public} method declared on a type in {@code dev.pacq.core.field..} that
 * returns a byte-carrying type ({@link PacqBuf} or {@code byte[]}) must be named with a {@code
 * raw} or {@code display} prefix.
 *
 * <p>This is a <strong>naming-convention</strong> rule — ArchUnit cannot judge "sensitive"
 * semantically, so it enforces the syntactic convention instead: {@code rawBytes}/{@code
 * rawValue} are the sanctioned unmasked escape hatch (their {@code @apiNote} carries the safety
 * warning), {@code displayBytes} is allowlisted as a masking projection (it always routes through
 * {@link dev.pacq.core.sensitivity.SensitivityProjection}), and no other public method in the
 * sensitivity-aware node model may return raw bytes under an innocuous, non-{@code raw}-prefixed
 * name.
 *
 * <p>Analysis is scoped broadly to {@code dev.pacq.core} <strong>production</strong> classes
 * (matching the {@code PublicApiVavrTest} model), but the rule predicate itself is narrowed to
 * {@code dev.pacq.core.field..} — {@link PacqBuf} (declared in {@code dev.pacq.core}, not {@code
 * .field}) is deliberately out of scope: it is the raw primitive below the sensitivity layer and
 * its {@code getBytes}/{@code readBytes}/{@code slice} methods are legitimately unprefixed.
 *
 * <p>This rule PASSES on the current tree: {@code FieldNode.rawBytes}/{@code rawValueBytes}/{@code rawValue} are
 * {@code raw}-prefixed, {@code FieldNode.displayBytes} is {@code display}-prefixed (explicitly
 * allowlisted), and no other method in {@code dev.pacq.core.field..} returns {@link PacqBuf} or
 * {@code byte[]}. It is a guardrail locking the invariant: if a future method were
 * added returning {@code PacqBuf}/{@code byte[]} under any other public name (e.g. a hypothetical
 * {@code bytes()} accessor), this rule would fail the build.
 */
@AnalyzeClasses(packages = "dev.pacq.core", importOptions = ImportOption.DoNotIncludeTests.class)
class SensitivityRawAccessTest {

    private static final DescribedPredicate<JavaClass> BYTE_CARRYING_RETURN_TYPE =
            DescribedPredicate.describe(
                    "PacqBuf or byte[]",
                    javaClass -> javaClass.isEquivalentTo(PacqBuf.class)
                            || javaClass.isEquivalentTo(byte[].class));

    @ArchTest
    static final ArchRule byte_returning_public_methods_in_field_model_must_be_raw_or_display_prefixed =
            noMethods().that().arePublic()
                    .and().areDeclaredInClassesThat().resideInAPackage("dev.pacq.core.field..")
                    .and().haveNameNotStartingWith("raw")
                    .and().haveNameNotStartingWith("display")
                    .should().haveRawReturnType(BYTE_CARRYING_RETURN_TYPE)
                    .because("any byte-returning public method on the sensitivity-aware "
                            + "node model must be raw- or display-prefixed, so unmasked bytes are "
                            + "never silently exposed under an innocuous name");

    /** The text of a decoded value is as sensitive as its bytes, so its accessor is named like theirs. */
    @ArchTest
    static final ArchRule text_returning_methods_of_decoded_text_must_be_raw_prefixed =
            noMethods().that().arePublic()
                    .and().areDeclaredIn(DecodedText.class)
                    .and().haveNameNotStartingWith("raw")
                    .and().doNotHaveName("toString")
                    .should().haveRawReturnType(String.class);

    /** {@link Trace} masks the text by the sensitivity of the field; nothing else may read it. */
    @ArchTest
    static final ArchRule only_trace_may_read_the_decoded_text =
            noClasses().that().doNotBelongToAnyOf(Trace.class, DecodedText.class)
                    .should().callMethod(DecodedText.class, "rawText");
}
