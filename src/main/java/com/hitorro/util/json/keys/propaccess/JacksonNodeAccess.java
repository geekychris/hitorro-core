/*
 * Copyright (c) 2006-2025 Chris Collins
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 */
package com.hitorro.util.json.keys.propaccess;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * The {@link NodeAccess} backend for Jackson's {@code JsonNode} tree — today's (and the old
 * engine's) only backend. Every operation here is the exact Jackson call the old engine's
 * {@code Propaccess.getSet} makes inline; moving them behind this interface is what makes a
 * non-Jackson backend possible (see the extensibility proof test) without touching
 * {@link PathEngine}.
 */
public final class JacksonNodeAccess implements NodeAccess<JsonNode> {

    public static final JacksonNodeAccess INSTANCE = new JacksonNodeAccess();

    private JacksonNodeAccess() {
    }

    @Override
    public boolean isObject(JsonNode node) {
        return node.isObject();
    }

    @Override
    public boolean isArray(JsonNode node) {
        return node.isArray();
    }

    @Override
    public JsonNode getField(JsonNode node, String name) {
        return node.get(name);
    }

    @Override
    public JsonNode getIndex(JsonNode node, int index) {
        return node.get(index);
    }

    @Override
    public int size(JsonNode node) {
        return node.size();
    }

    @Override
    public JsonNode setField(JsonNode parent, String name, JsonNode value) {
        return ((ObjectNode) parent).set(name, value);
    }

    @Override
    public JsonNode removeField(JsonNode parent, String name) {
        return ((ObjectNode) parent).remove(name);
    }

    @Override
    public JsonNode appendToArray(JsonNode parent, JsonNode value) {
        return ((ArrayNode) parent).add(value);
    }

    @Override
    public JsonNode setIndexPadded(JsonNode parent, int index, JsonNode value) {
        ArrayNode array = (ArrayNode) parent;
        if (array.size() - 1 < index) {
            int s = array.size();
            for (int j = s - 1; j < index; j++) {
                array.add(JsonNodeFactory.instance.nullNode());
            }
        }
        return array.set(index, value);
    }

    @Override
    public JsonNode nullValue() {
        return JsonNodeFactory.instance.nullNode();
    }
}
