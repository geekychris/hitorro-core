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
import tools.jackson.databind.node.JsonNodeFactory;

import java.util.concurrent.Callable;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Shared old-vs-new comparison plumbing for {@link PropaccessEngineDifferentialTest} (fixed
 * caller-derived corpus) and {@link PropaccessEnginePropertyTest} (jqwik-generated corpus), so
 * both run the exact same comparison, not two subtly different ones.
 */
final class EngineComparisonSupport {

    static final JsonNodeFactory F = JsonNodeFactory.instance;
    static final PAContext[] POLICIES = {PAContext.AlwaysCreate, PAContext.NeverCreate};

    private EngineComparisonSupport() {
    }

    interface Seed {
        JsonNode apply(JsonNode root);
    }

    interface Op {
        JsonNode run(Propaccess pa, JsonNode root, PAContext context) throws PropaccessError;
    }

    /** Builds two independently-seeded trees, runs {@code oldOp}/{@code newOp} on each, and asserts identical outcomes. */
    static void compare(String path, PAContext context, Seed seed, Op oldOp, Op newOp) {
        Propaccess paOld = new Propaccess(path);
        Propaccess paNew = new Propaccess(path);
        JsonNode oldRoot = seed.apply(F.objectNode());
        JsonNode newRoot = seed.apply(F.objectNode());
        assertThat(newRoot.toString()).as("seed for %s", path).isEqualTo(oldRoot.toString());

        Object oldOutcome = runCapturing(() -> oldOp.run(paOld, oldRoot, context));
        Object newOutcome = runCapturing(() -> newOp.run(paNew, newRoot, context));

        String label = "path=[" + path + "] policy=" + describe(context);
        assertThat(describeOutcome(newOutcome)).as(label).isEqualTo(describeOutcome(oldOutcome));
        assertThat(newRoot.toString()).as(label + " resulting tree").isEqualTo(oldRoot.toString());
    }

    static JsonNode sizeOf(JsonNode leaf) {
        return F.numberNode(leaf == null ? 0 : leaf.size());
    }

    static JsonNode seedOld(String path, JsonNode root, JsonNode value) {
        if (path.isEmpty()) {
            return root;
        }
        try {
            new Propaccess(path).getSetOld(null, Propaccess.SetMode.Set, root, PAContext.AlwaysCreate, value,
                    new Propaccess(path).length(), false);
        } catch (RuntimeException ignored) {
            // A few paths (e.g. "a..b", "key[]") can't be seeded under AlwaysCreate either --
            // either way both engines then compare against the same unseeded (but non-null) root.
        }
        return root;
    }

    static Object runCapturing(Callable<JsonNode> s) {
        try {
            return s.call();
        } catch (Throwable t) {
            return t;
        }
    }

    static String describeOutcome(Object result) {
        if (result instanceof Throwable t) {
            return t.getClass().getName() + ": " + t.getMessage();
        }
        return String.valueOf(result);
    }

    static String describe(PAContext context) {
        return context == PAContext.AlwaysCreate ? "AlwaysCreate" : "NeverCreate";
    }
}
