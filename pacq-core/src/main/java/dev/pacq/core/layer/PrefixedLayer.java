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
package dev.pacq.core.layer;

import cz.gil.outcome.Outcome;
import dev.pacq.core.PacqBuf;
import io.vavr.collection.List;
import io.vavr.control.Option;

/**
 * A {@link Layer} that reads and writes the prefixes of its field itself, such as a length,
 * and reports where the value starts.
 *
 * <p>A field uses either such a layer or {@code PacqSpec.Builder.prefix(...)}, not both.
 *
 * <h2>Thread Safety</h2>
 * <p>The rules of {@link Layer} apply: implementations should be stateless and immutable.</p>
 *
 * @param <Out> the decoded value type.
 */
public interface PrefixedLayer<Out> extends Layer<PacqBuf, Out> {

    /**
     * Returns the prefixes at the start of a field this layer has parsed successfully.
     *
     * @param field exactly the bytes the layer consumed, with the reader index at 0; must not be
     *              {@code null}.
     * @return the parts in wire order; together at most as long as {@code field}; never
     *         {@code null}.
     */
    List<PrefixPart> prefixes(PacqBuf field);

    /**
     * Composes this layer with {@code next} as {@link Layer#then(Layer)} does. The result reports
     * the prefixes of this layer.
     *
     * @param <C>  the output type of the composed layer.
     * @param next the next layer; must not be {@code null}.
     * @return the composed layer.
     * @throws NullPointerException if {@code next} is {@code null}.
     */
    @Override
    default <C> PrefixedLayer<C> then(Layer<Out, C> next) {
        PrefixedLayer<Out> self = this;
        Layer<PacqBuf, C> composed = Layer.super.then(next);
        return new PrefixedLayer<C>() {
            @Override
            public Outcome<C> parse(PacqBuf input, ParseCtx ctx) {
                return composed.parse(input, ctx);
            }

            @Override
            public Outcome<PacqBuf> serialize(C value, SerCtx ctx) {
                return composed.serialize(value, ctx);
            }

            @Override
            public List<PrefixPart> prefixes(PacqBuf field) {
                return self.prefixes(field);
            }

            @Override
            public Option<String> displayText(C value) {
                return composed.displayText(value);
            }
        };
    }
}
