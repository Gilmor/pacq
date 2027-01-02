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
 * BER-TLV with the tags of your own format.
 */
@SuppressWarnings("module") // The EMV module is built after this one.
module dev.pacq.ber.tlv {
    exports dev.pacq.ber.tlv;
    // The EMV module reads and writes with the same code.
    exports dev.pacq.ber.tlv.internal to dev.pacq.tlv.emv;

    requires dev.pacq.core;
    requires io.vavr;
    requires cz.gil.outcome;
    requires static org.jspecify;
}
