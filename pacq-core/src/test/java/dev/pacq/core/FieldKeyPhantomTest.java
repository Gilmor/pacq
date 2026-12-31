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

import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Type;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Reflective guard: {@link FieldKey} must stay phantom-typed.
 *
 * <p>This test mechanically asserts that {@code FieldKey} contains no reified type token:
 * <ul>
 *   <li>No declared field of type {@link Class}, assignable to {@link Type}, or whose
 *       simple class name ends in {@code "Token"}.</li>
 *   <li>No public method with a {@link Class} or {@link Type} parameter or return type.</li>
 * </ul>
 *
 * <p>A future accidental introduction of a {@code Class} field or parameter will
 * fail this test immediately, providing an automated guardrail against regressing the
 * phantom-typing guarantee.
 */
class FieldKeyPhantomTest {

    private static final String PHANTOM_VIOLATION_MSG =
            "FieldKey must stay phantom-typed, no Class<T> or Type fields/params.";

    @Test
    void test_fieldKey_declaredFields_containNoReifiedTypeToken() {
        Field[] fields = FieldKey.class.getDeclaredFields();

        for (Field field : fields) {
            if (field.isSynthetic()) {
                continue;
            }
            Class<?> fieldType = field.getType();
            // Unwrap arrays so that SomeToken[] (whose simple name ends with ']') is also caught.
            Class<?> elementType = fieldType.isArray() ? fieldType.getComponentType() : fieldType;

            assertThat(elementType).as(PHANTOM_VIOLATION_MSG + " (field: " + field.getName() + ")")
                    .isNotEqualTo(Class.class);

            assertThat(Type.class.isAssignableFrom(elementType))
                    .as(PHANTOM_VIOLATION_MSG + " (field: " + field.getName() + " is assignable to Type)")
                    .isFalse();

            assertThat(elementType.getSimpleName())
                    .as(PHANTOM_VIOLATION_MSG + " (field: " + field.getName() + " has Token-shaped type)")
                    .doesNotEndWith("Token");
        }
    }

    @Test
    void test_fieldKey_publicMethods_haveNoClassOrTypeParameters() {
        // Check only public, non-synthetic methods declared directly on FieldKey.
        // Synthetic methods (e.g. JaCoCo's $jacocoInit) and bridge methods are excluded
        // as they are implementation artifacts, not part of the FieldKey API contract.
        Method[] methods = FieldKey.class.getDeclaredMethods();

        for (Method method : methods) {
            if (method.isSynthetic() || method.isBridge()) {
                continue;
            }
            if (!Modifier.isPublic(method.getModifiers())) {
                continue;
            }
            // Check return type
            Class<?> returnType = method.getReturnType();
            assertThat(returnType)
                    .as(PHANTOM_VIOLATION_MSG + " (method: " + method.getName() + " return type)")
                    .isNotEqualTo(Class.class);
            assertThat(Type.class.isAssignableFrom(returnType))
                    .as(PHANTOM_VIOLATION_MSG + " (method: " + method.getName() + " return type is Type)")
                    .isFalse();

            // Check parameter types
            for (Class<?> paramType : method.getParameterTypes()) {
                assertThat(paramType)
                        .as(PHANTOM_VIOLATION_MSG + " (method: " + method.getName() + " param type)")
                        .isNotEqualTo(Class.class);
                assertThat(Type.class.isAssignableFrom(paramType))
                        .as(PHANTOM_VIOLATION_MSG + " (method: " + method.getName() + " param is Type)")
                        .isFalse();
            }
        }
    }
}
