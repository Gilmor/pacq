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
/**
 * GICC, the German ISO 8583 dialect for card authorisation at the point of sale.
 */
module dev.pacq.gicc {
    exports dev.pacq.gicc;

    requires dev.pacq.core;
    requires dev.pacq.iso8583;
    requires io.vavr;
    requires cz.gil.outcome;
    requires static org.jspecify;
}
