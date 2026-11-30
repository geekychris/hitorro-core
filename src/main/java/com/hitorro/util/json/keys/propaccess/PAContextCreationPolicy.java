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

/**
 * Adapts an existing {@link PAContext} to {@link CreationPolicy}{@code <JsonNode>} by forwarding
 * both methods verbatim. This is the whole reason {@code PAContext.AlwaysCreate},
 * {@code PAContext.NeverCreate} and hitorro-jsontypesystem's {@code PAContextTyped} work under
 * the NEW engine with no changes anywhere in their class hierarchy: {@link PathEngine} only ever
 * talks to a {@code CreationPolicy<JsonNode>}, and whatever that policy does with the
 * {@link Propaccess}/{@code index} it's handed is exactly what the wrapped {@code PAContext}
 * would have done under the old engine, because it's the same object making the same calls.
 */
public final class PAContextCreationPolicy implements CreationPolicy<JsonNode> {

    private final PAContext context;

    public PAContextCreationPolicy(PAContext context) {
        this.context = context;
    }

    @Override
    public int translateIndexPos(VS jvs, JsonNode arrayNode, Propaccess pa, int depth) {
        return context.translateIndexPos(jvs, (ArrayNode) arrayNode, pa, depth);
    }

    @Override
    public JsonNode getObjectOrArrayIfMissing(VS jvs, JsonNode parent, JsonNode node, Propaccess pa, int index,
                                               boolean secondStage, Propaccess.SetMode setMode) throws PropaccessError {
        return context.getObjectOrArrayIfMissing(jvs, parent, node, pa, index, secondStage, setMode);
    }
}
