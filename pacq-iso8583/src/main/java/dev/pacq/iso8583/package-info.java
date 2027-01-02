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
 * ISO 8583: {@link dev.pacq.iso8583.FieldTable} reads and writes a dialect declared as a table of fields, with
 * text in ASCII, EBCDIC and other single-byte code pages, digits in packed BCD, raw bytes and nested formats.
 * {@link dev.pacq.iso8583.BitmapWalker} is the lower level for reading other layouts.
 */
package dev.pacq.iso8583;
