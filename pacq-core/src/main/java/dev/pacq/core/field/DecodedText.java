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
package dev.pacq.core.field;

import java.util.Objects;

/**
 * The decoded value of a field as text, kept on its node so that {@link dev.pacq.core.trace.Trace} can
 * show it without decoding again.
 *
 * <p>The text is not masked. Nodes and parse results are records that print their components, so
 * {@link #toString()} shows only the length.
 *
 * <h2>Thread Safety</h2>
 * <p>This class is immutable and safe for concurrent use.</p>
 */
public final class DecodedText {

    private final String text;

    private DecodedText(String text) {
        this.text = text;
    }

    /**
     * Wraps a decoded text.
     *
     * @param text the decoded text; must not be {@code null}.
     * @return the holder.
     * @throws NullPointerException if {@code text} is {@code null}.
     */
    public static DecodedText of(String text) {
        return new DecodedText(Objects.requireNonNull(text, "text"));
    }

    /**
     * Returns the decoded text, unmasked.
     *
     * @return the text; never {@code null}.
     * @apiNote returns a raw value bypassing sensitivity masking — do NOT use in log or display
     *          output.
     */
    public String rawText() {
        return text;
    }

    @Override
    public boolean equals(Object obj) {
        return obj instanceof DecodedText other && text.equals(other.text);
    }

    @Override
    public int hashCode() {
        return text.hashCode();
    }

    /**
     * Returns the length of the text, never the text itself.
     *
     * @return a string of the form {@code DecodedText[length=16]}.
     */
    @Override
    public String toString() {
        return "DecodedText[length=" + text.length() + "]";
    }
}
