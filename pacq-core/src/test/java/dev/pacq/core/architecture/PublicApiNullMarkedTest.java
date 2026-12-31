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

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import org.jspecify.annotations.NullMarked;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

/**
 * ArchUnit rule enforcing that every {@code public} top-level type in {@code dev.pacq.core..}
 * is JSpecify null-marked.
 *
 * <p>Analysis is scoped to {@code dev.pacq.core} <strong>production</strong> classes only
 * ({@link ImportOption.DoNotIncludeTests}).
 *
 * <p>A class satisfies this rule if EITHER it carries a class-level
 * {@link org.jspecify.annotations.NullMarked} annotation, OR it resides in a package whose
 * {@code package-info} is {@code @NullMarked}.
 */
@AnalyzeClasses(packages = "dev.pacq.core", importOptions = ImportOption.DoNotIncludeTests.class)
class PublicApiNullMarkedTest {

    @ArchTest
    static final ArchRule public_top_level_types_must_be_null_marked_or_reside_in_null_marked_package =
            classes().that().arePublic()
                    .and().areTopLevelClasses()
                    .and().resideInAPackage("dev.pacq.core..")
                    .should(beNullMarkedOrResideInNullMarkedPackage())
                    .because("public API is null-marked");

    private static ArchCondition<JavaClass> beNullMarkedOrResideInNullMarkedPackage() {
        return new ArchCondition<JavaClass>("be @NullMarked or reside in an @NullMarked package") {
            @Override
            public void check(JavaClass javaClass, ConditionEvents events) {
                boolean classAnnotated = javaClass.isAnnotatedWith(NullMarked.class);
                boolean packageAnnotated = javaClass.getPackage().isAnnotatedWith(NullMarked.class);
                boolean satisfied = classAnnotated || packageAnnotated;
                String message = javaClass.getFullName()
                        + (satisfied
                                ? " is null-marked"
                                : " is NOT null-marked (missing @NullMarked on the class or its package-info)");
                events.add(new SimpleConditionEvent(javaClass, satisfied, message));
            }
        };
    }
}
