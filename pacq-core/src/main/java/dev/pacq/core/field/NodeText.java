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

/**
 * The {@code toString()} of every {@link FieldNode} record: all its components, but only the id of
 * the parent. The parent holds all siblings of the node, so printing it would make the text of a tree
 * grow with the square of the number of nodes.
 *
 * <h2>Thread Safety</h2>
 * <p>This class is stateless and safe for concurrent use.</p>
 */
final class NodeText {

    private NodeText() {
        // utility class — no instances
    }

    /**
     * Returns the text of {@code node} and its descendants. It holds no bytes of the message; a
     * decoded text shows only its length.
     */
    static String of(FieldNode node) {
        StringBuilder text = new StringBuilder(node.getClass().getSimpleName())
                .append("[id=").append(node.id())
                .append(", offset=").append(node.offset())
                .append(", length=").append(node.length())
                .append(", parentId=").append(node.parent().flatMap(FieldNode::id))
                .append(", children=").append(node.children())
                .append(", sensitivity=").append(node.sensitivity())
                .append(", name=").append(node.name())
                .append(", prefixes=").append(node.prefixes());
        node.rawText().forEach(decoded -> text.append(", rawText=").append(decoded));
        return text.append(']').toString();
    }
}
