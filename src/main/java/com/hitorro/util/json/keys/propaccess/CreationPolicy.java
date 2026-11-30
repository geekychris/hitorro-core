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
 * Decides what (if anything) to materialize when {@link PathEngine} finds a missing node, for
 * backend node type {@code N}. This is the HITORRO-2 extension point for creation behavior,
 * mirroring {@link PAContext}'s hook surface but generic over the backend instead of hardcoded
 * to Jackson's {@code JsonNode}/{@code ArrayNode}.
 * <p>
 * For the Jackson backend, {@link PAContextCreationPolicy} adapts an existing {@link PAContext}
 * (so {@code PAContext.AlwaysCreate}, {@code PAContext.NeverCreate}, and hitorro-jsontypesystem's
 * {@code PAContextTyped} all drive the new engine with zero code changes of their own). A
 * backend that is not Jackson implements this interface directly instead — see the
 * extensibility proof test.
 */
public interface CreationPolicy<N> {

    /**
     * Resolves a non-numeric index value (e.g. a language code) to a position in {@code arrayNode},
     * or {@code -1} if it can't. Mirrors {@link PAContext#translateIndexPos}.
     */
    int translateIndexPos(VS jvs, N arrayNode, Propaccess pa, int depth);

    /**
     * If {@code node} is missing/null and {@code setMode} allows creation, materializes and
     * installs the appropriate object/array/typed value into {@code parent} at {@code index} and
     * returns it; otherwise returns {@code node} unchanged. Mirrors
     * {@link PAContext#getObjectOrArrayIfMissing}.
     */
    N getObjectOrArrayIfMissing(VS jvs, N parent, N node, Propaccess pa, int index, boolean secondStage,
                                 Propaccess.SetMode setMode) throws PropaccessError;
}
