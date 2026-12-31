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
module dev.pacq.core {
    exports dev.pacq.core;
    exports dev.pacq.core.field;
    exports dev.pacq.core.outcome;
    exports dev.pacq.core.layer;
    exports dev.pacq.core.sensitivity;
    exports dev.pacq.core.trace;

    requires io.vavr;
    requires cz.gil.outcome;
    requires org.slf4j;
    requires static org.jspecify;
}
