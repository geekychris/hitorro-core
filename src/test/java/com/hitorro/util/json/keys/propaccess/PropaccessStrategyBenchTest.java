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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A/B throughput signal for {@link Propaccess.Strategy#LEGACY} vs {@link Propaccess.Strategy#OPTIMIZED}.
 * This is not a pass/fail performance gate — sandbox CPU is not representative of production —
 * it just times parse+get+set under each strategy and logs elapsed-ns/op so a human can compare.
 * Correctness equivalence is covered separately by {@link PropaccessStrategyEquivalenceTest}.
 */
@DisplayName("Propaccess strategy bench (A/B signal, not a gate)")
class PropaccessStrategyBenchTest {

    private static final JsonNodeFactory F = JsonNodeFactory.instance;
    private static final String PATH = "a.b[2].mls[en].text.c[3].d";
    private static final int ITERATIONS = 20_000;

    @Test
    @DisplayName("Both strategies run parse+get+set to completion under load; logs ns/op for both")
    void bothStrategiesRunToCompletion() throws PropaccessError {
        long legacyNanos = runStrategy(Propaccess.Strategy.LEGACY);
        long optimizedNanos = runStrategy(Propaccess.Strategy.OPTIMIZED);

        System.out.printf(
                "PropaccessStrategyBenchTest: LEGACY=%.1f ns/op OPTIMIZED=%.1f ns/op (iterations=%d, path=%s)%n",
                legacyNanos / (double) ITERATIONS, optimizedNanos / (double) ITERATIONS, ITERATIONS, PATH);

        assertThat(legacyNanos).isGreaterThan(0);
        assertThat(optimizedNanos).isGreaterThan(0);
    }

    private long runStrategy(Propaccess.Strategy strategy) throws PropaccessError {
        // Warm up the JIT before timing so the measurement reflects steady-state cost.
        for (int i = 0; i < 2_000; i++) {
            timeOneOp(strategy);
        }
        long start = System.nanoTime();
        for (int i = 0; i < ITERATIONS; i++) {
            timeOneOp(strategy);
        }
        return System.nanoTime() - start;
    }

    private void timeOneOp(Propaccess.Strategy strategy) throws PropaccessError {
        Propaccess pa = new Propaccess("");
        if (strategy == Propaccess.Strategy.OPTIMIZED) {
            pa.parseOptimized(PATH);
        } else {
            pa.parseLegacy(PATH);
        }
        ObjectNode root = F.objectNode();
        JsonNode value = F.stringNode("value");
        pa.set(null, root, PAContext.AlwaysCreate, value);
        pa.get(null, root, PAContext.AlwaysCreate);
    }
}
