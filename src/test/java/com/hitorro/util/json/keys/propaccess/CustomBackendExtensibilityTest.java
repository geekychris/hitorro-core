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

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Proves the HITORRO-2 extension points by walking a plain {@code Map}/{@code List} tree — not
 * Jackson's {@code JsonNode} — through {@link PathEngine}, using a test-only
 * {@link NodeAccess}{@code <Object>} and {@link CreationPolicy}{@code <Object>}. Neither
 * {@link PathEngine} nor any other core class changes to support this: the only things built
 * here are an implementation of the two public interfaces and, for comparison, the existing
 * {@link Segment}/{@link CompiledPath} types used exactly as shipped.
 * <p>
 * This is deliberately independent of {@link PAContext}/{@link PAContextCreationPolicy} — it
 * shows a backend that was never Jackson-shaped in the first place, which
 * {@code PAContextCreationPolicy} (built specifically to adapt {@code PAContext}) doesn't cover.
 */
@DisplayName("Extensibility: a non-Jackson NodeAccess/CreationPolicy backend")
class CustomBackendExtensibilityTest {

    /** A tiny backend over plain {@code Map<String,Object>}/{@code List<Object>} trees. */
    private static final class MapListNodeAccess implements NodeAccess<Object> {
        @Override
        public boolean isObject(Object node) {
            return node instanceof Map;
        }

        @Override
        public boolean isArray(Object node) {
            return node instanceof List;
        }

        @Override
        @SuppressWarnings("unchecked")
        public Object getField(Object node, String name) {
            return ((Map<String, Object>) node).get(name);
        }

        @Override
        @SuppressWarnings("unchecked")
        public Object getIndex(Object node, int index) {
            List<Object> list = (List<Object>) node;
            return index >= 0 && index < list.size() ? list.get(index) : null;
        }

        @Override
        public int size(Object node) {
            if (node instanceof List<?> l) {
                return l.size();
            }
            if (node instanceof Map<?, ?> m) {
                return m.size();
            }
            return 0;
        }

        @Override
        @SuppressWarnings("unchecked")
        public Object setField(Object parent, String name, Object value) {
            // Mirrors Jackson's ObjectNode.set(), which returns the newly-set value -- not
            // java.util.Map.put()'s "previous value" contract. PathEngine relies on this
            // return value for the final-segment set() result.
            ((Map<String, Object>) parent).put(name, value);
            return value;
        }

        @Override
        @SuppressWarnings("unchecked")
        public Object removeField(Object parent, String name) {
            return ((Map<String, Object>) parent).remove(name);
        }

        @Override
        @SuppressWarnings("unchecked")
        public Object appendToArray(Object parent, Object value) {
            // Mirrors Jackson's ArrayNode.add(), which returns the array itself (for fluent
            // chaining) -- the same contract JacksonNodeAccess.appendToArray relies on.
            ((List<Object>) parent).add(value);
            return parent;
        }

        @Override
        @SuppressWarnings("unchecked")
        public Object setIndexPadded(Object parent, int index, Object value) {
            List<Object> list = (List<Object>) parent;
            while (list.size() <= index) {
                list.add(nullValue());
            }
            return list.set(index, value);
        }

        @Override
        public Object nullValue() {
            return null;
        }
    }

    /** Always-create policy for the Map/List backend, independent of {@link PAContext}. */
    private static final class MapListAlwaysCreatePolicy implements CreationPolicy<Object> {
        @Override
        public int translateIndexPos(VS jvs, Object arrayNode, Propaccess pa, int depth) {
            return -1;
        }

        @Override
        @SuppressWarnings("unchecked")
        public Object getObjectOrArrayIfMissing(VS jvs, Object parent, Object node, Propaccess pa, int index,
                                                 boolean secondStage, Propaccess.SetMode setMode) {
            if (node != null || setMode == Propaccess.SetMode.No) {
                return node;
            }
            int getIndex = secondStage ? index + 1 : index;
            boolean indexed = getIndex < pa.length() && pa.get(getIndex).isIndexed();
            Object created = indexed ? new ArrayList<>() : new HashMap<String, Object>();
            if (parent instanceof Map) {
                ((Map<String, Object>) parent).put(pa.get(index).name(), created);
            } else {
                List<Object> list = (List<Object>) parent;
                int pos = pa.get(index).getIndexPosition();
                while (list.size() <= pos) {
                    list.add(null);
                }
                list.set(pos, created);
            }
            return created;
        }
    }

    @Test
    @DisplayName("set() then get() through PathEngine over a plain Map/List tree, using only public extension points")
    void customBackendSetThenGet() throws PropaccessError {
        Propaccess pa = new Propaccess("a.b.c");
        NodeAccess<Object> access = new MapListNodeAccess();
        CreationPolicy<Object> policy = new MapListAlwaysCreatePolicy();

        Map<String, Object> root = new HashMap<>();
        Object setResult = PathEngine.getSet(null, Propaccess.SetMode.Set, root, pa.compiled(), pa, policy, access,
                "hello", pa.length(), false);
        assertThat(setResult).isEqualTo("hello");

        @SuppressWarnings("unchecked")
        Map<String, Object> a = (Map<String, Object>) root.get("a");
        @SuppressWarnings("unchecked")
        Map<String, Object> b = (Map<String, Object>) a.get("b");
        assertThat(b.get("c")).isEqualTo("hello");

        Object getResult = PathEngine.getSet(null, Propaccess.SetMode.No, root, pa.compiled(), pa, policy, access,
                null, pa.length(), false);
        assertThat(getResult).isEqualTo("hello");
    }

    @Test
    @DisplayName("Array segment grows a List backend the same way JacksonNodeAccess grows an ArrayNode")
    void customBackendArrayGrowth() throws PropaccessError {
        Propaccess pa = new Propaccess("items[2]");
        CompiledPath compiled = CompiledPath.of(new Segment[]{Segment.numericIndex("items", 2)}, false);
        NodeAccess<Object> access = new MapListNodeAccess();
        CreationPolicy<Object> policy = new MapListAlwaysCreatePolicy();

        Map<String, Object> root = new HashMap<>();
        PathEngine.getSet(null, Propaccess.SetMode.Set, root, compiled, pa, policy, access, "v", pa.length(), false);

        @SuppressWarnings("unchecked")
        List<Object> items = (List<Object>) root.get("items");
        assertThat(items).hasSize(3);
        assertThat(items.get(0)).isNull();
        assertThat(items.get(1)).isNull();
        assertThat(items.get(2)).isEqualTo("v");
    }
}
