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

/**
 * The tree backend {@link PathEngine} walks: everything it needs to know about reading and
 * writing one node type {@code N}. {@link JacksonNodeAccess} is the only implementation shipped
 * (Jackson's {@code JsonNode}), but the interface has no Jackson type anywhere in its signature
 * — a new backend (a plain {@code Map}/{@code List} tree, a protobuf message, ...) plugs in by
 * implementing this interface, with no change to {@link PathEngine} or any other core class.
 * See the extensibility proof test for a worked, test-only example.
 * <p>
 * {@code NodeAccess} owns <em>reading and writing an existing shape</em>; deciding
 * <em>whether/what to create</em> when a node is missing is {@link CreationPolicy}'s job —
 * splitting the two is what let {@link PAContextCreationPolicy} reuse {@link PAContext} (and
 * therefore {@code PAContextTyped}) completely unchanged.
 */
public interface NodeAccess<N> {

    boolean isObject(N node);

    boolean isArray(N node);

    N getField(N node, String name);

    N getIndex(N node, int index);

    int size(N node);

    /** Mirrors {@code ObjectNode.set}: installs {@code value} under {@code name} and returns {@code value} itself (not any previous value). */
    N setField(N parent, String name, N value);

    /** Mirrors {@code ObjectNode.remove}: removes the key and returns the value that was there. */
    N removeField(N parent, String name);

    /** Mirrors {@code ArrayNode.add}: appends {@code value} and returns {@code parent} itself (Jackson's fluent-chaining contract), not {@code value}. */
    N appendToArray(N parent, N value);

    /**
     * Mirrors the old engine's set-with-growth: if {@code index} is past the current end, pads
     * with {@link #nullValue()} up to it first, then sets. Returns the previous value at that
     * index (or {@code null} if the array was just grown into it).
     */
    N setIndexPadded(N parent, int index, N value);

    /** The backend's representation of a JSON/tree "null" (used to pad arrays, never absent). */
    N nullValue();
}
