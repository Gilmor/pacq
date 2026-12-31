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

import java.util.Collection;
import java.util.Map;
import java.util.Optional;

import static com.tngtech.archunit.core.domain.JavaClass.Predicates.assignableTo;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noMethods;

/**
 * ArchUnit rule enforcing that the {@code pacq-core} public API never returns a raw JDK
 * collection or {@link Optional} type.
 *
 * <p>Analysis is scoped to {@code dev.pacq.core} <strong>production</strong> classes only
 * ({@link ImportOption.DoNotIncludeTests}).
 *
 * <p>Fails the build if any {@code public} method declared in a {@code public} type in
 * {@code dev.pacq.core..} has a raw return type assignable to {@link Collection}, {@link Map},
 * or {@link Optional}. The public API surface returns Vavr {@code io.vavr.collection.*}
 * collections and Vavr {@code Option} instead — neither is assignable to any JDK
 * {@link Collection}/{@link Map}/{@link Optional}, so they pass this rule unaffected.
 */
@AnalyzeClasses(packages = "dev.pacq.core", importOptions = ImportOption.DoNotIncludeTests.class)
class PublicApiVavrTest {

    private static final DescribedPredicate<JavaClass> JDK_COLLECTION_OR_OPTIONAL_RETURN_TYPE =
            assignableTo(Collection.class)
                    .or(assignableTo(Map.class))
                    .or(assignableTo(Optional.class))
                    .as("a JDK Collection, Map, or Optional type");

    @ArchTest
    static final ArchRule public_methods_must_not_return_jdk_collections_or_optional =
            noMethods().that().arePublic()
                    .and().areDeclaredInClassesThat().arePublic()
                    .and().areDeclaredInClassesThat().resideInAPackage("dev.pacq.core..")
                    .should().haveRawReturnType(JDK_COLLECTION_OR_OPTIONAL_RETURN_TYPE)
                    .because("public API returns Vavr collections + Option, never JDK collections");
}
