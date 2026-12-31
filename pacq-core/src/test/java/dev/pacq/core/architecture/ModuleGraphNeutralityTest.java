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

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

/**
 * ArchUnit rule enforcing the {@code pacq-core} module-graph neutrality invariant:
 * {@code pacq-core} production classes must never depend on a format/payment-domain package.
 *
 * <p>Analysis is scoped to {@code dev.pacq.core} <strong>production</strong> classes only
 * ({@link ImportOption.DoNotIncludeTests}) — this excludes the {@code architecture} test
 * package itself, the {@code dev.pacq.core.reference} reference-format harness, and any other
 * test-scope code, so the rule cannot self-trigger on its own analysis machinery.
 *
 * <p>Encoded as a positive whitelist: a class in {@code dev.pacq.core..} may depend only on
 * {@code dev.pacq.core..}, {@code java..}, {@code io.vavr..}, {@code cz.gil.outcome..},
 * {@code org.slf4j..}, and {@code org.jspecify..}. Any dependency on another package, such as
 * the payment format packages or any other non-core {@code dev.pacq..} package, fails the build.
 */
@AnalyzeClasses(packages = "dev.pacq.core", importOptions = ImportOption.DoNotIncludeTests.class)
class ModuleGraphNeutralityTest {

    @ArchTest
    static final ArchRule core_classes_must_only_depend_on_allowed_neutral_packages =
            classes().that().resideInAPackage("dev.pacq.core..")
                    .should().onlyDependOnClassesThat().resideInAnyPackage(
                            "dev.pacq.core..",
                            "java..",
                            "io.vavr..",
                            "cz.gil.outcome..",
                            "org.slf4j..",
                            "org.jspecify..")
                    .because("pacq-core must stay payment-domain-neutral");
}
