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

/**
 * A minimal serialize context threaded through the {@link Layer#serialize(Object, SerCtx)}
 * call chain.
 *
 * <p>The serialize context carries no state — it is a stateless singleton marker.
 *
 * <h2>Thread Safety</h2>
 * <p>{@code SerCtx} is immutable and safe for concurrent use. The singleton
 * {@link #INSTANCE} may be shared freely.</p>
 */
public final class SerCtx {

    /**
     * The shared, stateless singleton instance.
     *
     * <p>All serialize calls pass this instance; layers MUST
     * NOT use this reference for identity comparison.
     */
    public static final SerCtx INSTANCE = new SerCtx();

    private SerCtx() {
        // utility — no public constructor
    }
}
