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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("JacksonNodeAccess")
class JacksonNodeAccessTest {

    private static final JsonNodeFactory F = JsonNodeFactory.instance;
    private final JacksonNodeAccess access = JacksonNodeAccess.INSTANCE;

    @Test
    @DisplayName("isObject/isArray report correctly")
    void isObjectIsArray() {
        assertThat(access.isObject(F.objectNode())).isTrue();
        assertThat(access.isObject(F.arrayNode())).isFalse();
        assertThat(access.isArray(F.arrayNode())).isTrue();
        assertThat(access.isArray(F.objectNode())).isFalse();
    }

    @Test
    @DisplayName("getField/setField/removeField round-trip")
    void fieldAccess() {
        ObjectNode obj = F.objectNode();
        access.setField(obj, "k", F.stringNode("v"));
        assertThat(access.getField(obj, "k").stringValue()).isEqualTo("v");

        tools.jackson.databind.JsonNode removed = access.removeField(obj, "k");
        assertThat(removed.stringValue()).isEqualTo("v");
        assertThat(access.getField(obj, "k")).isNull();
    }

    @Test
    @DisplayName("getIndex/appendToArray/size round-trip")
    void arrayAccess() {
        ArrayNode arr = F.arrayNode();
        access.appendToArray(arr, F.stringNode("x"));
        access.appendToArray(arr, F.stringNode("y"));
        assertThat(access.size(arr)).isEqualTo(2);
        assertThat(access.getIndex(arr, 0).stringValue()).isEqualTo("x");
        assertThat(access.getIndex(arr, 1).stringValue()).isEqualTo("y");
    }

    @Test
    @DisplayName("setIndexPadded grows the array with nullValue() up to the target index")
    void setIndexPaddedGrows() {
        ArrayNode arr = F.arrayNode();
        access.setIndexPadded(arr, 2, F.stringNode("v"));
        assertThat(access.size(arr)).isEqualTo(3);
        assertThat(arr.get(0).isNull()).isTrue();
        assertThat(arr.get(1).isNull()).isTrue();
        assertThat(arr.get(2).stringValue()).isEqualTo("v");
    }

    @Test
    @DisplayName("setIndexPadded overwrites in place without growth when index already exists")
    void setIndexPaddedOverwritesInPlace() {
        ArrayNode arr = F.arrayNode();
        arr.add("a").add("b");
        access.setIndexPadded(arr, 0, F.stringNode("z"));
        assertThat(access.size(arr)).isEqualTo(2);
        assertThat(arr.get(0).stringValue()).isEqualTo("z");
    }

    @Test
    @DisplayName("nullValue() is a Jackson NullNode")
    void nullValueIsNullNode() {
        assertThat(access.nullValue().isNull()).isTrue();
    }
}
