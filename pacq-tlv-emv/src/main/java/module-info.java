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
module dev.pacq.tlv.emv {
    exports dev.pacq.tlv.emv;

    requires dev.pacq.core;
    requires io.vavr;
    // Required because dev.pacq.core exports Layer<In,Out> methods returning cz.gil.outcome.Outcome
    // (e.g. Layer#parse/#serialize) but itself declares a non-transitive "requires cz.gil.outcome"
    // (pacq-core/module-info.java) — any module implementing Layer, like this one
    // (ConstructedTagParser's TlvItemLayer), must read cz.gil.outcome directly.
    // Not a new Maven dependency: outcome-core is already on this module's compile classpath
    // transitively via pacq-core's compile-scope dependency (pacq-core/pom.xml) — this line only
    // grants JPMS module readability.
    requires cz.gil.outcome;
    requires static org.jspecify;
}
