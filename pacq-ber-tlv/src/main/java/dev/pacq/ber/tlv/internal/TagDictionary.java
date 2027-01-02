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
package dev.pacq.ber.tlv.internal;

import dev.pacq.core.sensitivity.FieldSensitivity;
import io.vavr.control.Option;

/**
 * What the tags of one nesting level mean. {@link BerTlvCodec} asks it for every tag it reads or writes, so a
 * dictionary answers for tags it does not know too.
 *
 * <h2>Thread Safety</h2>
 * <p>Implementations must be immutable.</p>
 *
 * @param <S> the marker type that scopes the keys of this level.
 */
public interface TagDictionary<S> {

    /**
     * Returns the marker of this level.
     *
     * @return the marker; never {@code null}.
     */
    S marker();

    /**
     * Returns the meaning of a primitive tag.
     *
     * @param tag the tag in upper-case hex.
     * @return the meaning; never {@code null}.
     */
    Primitive<?> primitive(String tag);

    /**
     * Returns the meaning of a constructed tag.
     *
     * @param tag the tag in upper-case hex.
     * @return the meaning; never {@code null}.
     */
    Template<?> template(String tag);

    /**
     * The meaning of a primitive tag.
     *
     * @param name        the name for people who read the tree, if it has one.
     * @param sensitivity the sensitivity; a custom one gets the octets of the value.
     * @param form        the type of the value.
     * @param <T>         the type of the value.
     */
    record Primitive<T>(Option<String> name, FieldSensitivity sensitivity, ValueForm<T> form) {
    }

    /**
     * The meaning of a constructed tag.
     *
     * @param name        the name for people who read the tree, if it has one.
     * @param sensitivity the sensitivity; must not be a custom one, which would replace the masks inside.
     * @param content     the dictionary of the tags inside.
     * @param <C>         the marker type of the content.
     */
    record Template<C>(Option<String> name, FieldSensitivity sensitivity, TagDictionary<C> content) {
    }
}
