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

import com.hitorro.util.json.keys.PropertyException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Proves the LEGACY and OPTIMIZED {@link Propaccess.Strategy} parsers are behaviorally
 * interchangeable (the A/B correctness half of the comparison; {@link PropaccessStrategyBenchTest}
 * covers throughput). Both strategies are invoked directly via their package-private
 * {@code parseLegacy}/{@code parseOptimized} methods so the comparison doesn't depend on which
 * one the {@code hitorro.propaccess.strategy} system property happens to select for this JVM.
 */
@DisplayName("Propaccess strategy equivalence")
class PropaccessStrategyEquivalenceTest {

    private static final JsonNodeFactory F = JsonNodeFactory.instance;

    private static final String[] PATH_CORPUS = {
            "a",
            "a.b.c",
            "a[2].b",
            "mls[en].text",
            "mls[en.US].text",
            ".a.b",
            "items[0]",
            "a.b[3].c[en-US].d",
    };

    private static Propaccess parseWith(String path, Propaccess.Strategy strategy) throws PropertyException {
        Propaccess pa = new Propaccess("");
        String body = path;
        if (!body.isEmpty() && body.charAt(0) == '.') {
            pa.setRelative();
            body = body.substring(1);
        }
        if (body.isEmpty()) {
            return pa;
        }
        if (strategy == Propaccess.Strategy.OPTIMIZED) {
            pa.parseOptimized(body);
        } else {
            pa.parseLegacy(body);
        }
        return pa;
    }

    @Test
    @DisplayName("Both strategies produce identical parsing for the path corpus")
    void bothStrategiesProduceIdenticalParsing() {
        for (String path : PATH_CORPUS) {
            Propaccess legacy = parseWith(path, Propaccess.Strategy.LEGACY);
            Propaccess optimized = parseWith(path, Propaccess.Strategy.OPTIMIZED);

            assertThat(optimized.length()).as("length for %s", path).isEqualTo(legacy.length());
            assertThat(optimized.getPath()).as("getPath for %s", path).isEqualTo(legacy.getPath());
            assertThat(optimized.getPathSansIndex()).as("getPathSansIndex for %s", path)
                    .isEqualTo(legacy.getPathSansIndex());
            assertThat(optimized.isRelative()).as("isRelative for %s", path).isEqualTo(legacy.isRelative());

            for (int i = 0; i < legacy.length(); i++) {
                Part lp = legacy.get(i);
                Part op = optimized.get(i);
                assertThat(op.isIndexed()).as("isIndexed[%d] for %s", i, path).isEqualTo(lp.isIndexed());
                assertThat(op.isNumeric()).as("isNumeric[%d] for %s", i, path).isEqualTo(lp.isNumeric());
                assertThat(op.getIndexAsValue()).as("getIndexAsValue[%d] for %s", i, path).isEqualTo(lp.getIndexAsValue());
                assertThat(op.getIndexPosition()).as("getIndexPosition[%d] for %s", i, path).isEqualTo(lp.getIndexPosition());
                assertThat(op.name()).as("name[%d] for %s", i, path).isEqualTo(lp.name());
            }
        }
    }

    @Test
    @DisplayName("Both strategies agree on get/set results against the same JsonNode tree")
    void bothStrategiesAgreeOnGetSetResults() throws PropaccessError {
        for (String path : PATH_CORPUS) {
            ObjectNode legacyRoot = F.objectNode();
            ObjectNode optimizedRoot = F.objectNode();

            Propaccess legacy = parseWith(path, Propaccess.Strategy.LEGACY);
            Propaccess optimized = parseWith(path, Propaccess.Strategy.OPTIMIZED);

            JsonNode value = F.stringNode("v-" + path);
            legacy.set(null, legacyRoot, PAContext.AlwaysCreate, value);
            optimized.set(null, optimizedRoot, PAContext.AlwaysCreate, value);

            assertThat((JsonNode) optimizedRoot).as("resulting tree for %s", path).isEqualTo(legacyRoot);

            // Some paths (e.g. non-numeric indices with no IndexSeeker available under the plain
            // base PAContext) legitimately resolve to null on both sides; that's the behavior
            // being compared here, not asserted away.
            JsonNode legacyGet = legacy.get(null, legacyRoot, PAContext.AlwaysCreate);
            JsonNode optimizedGet = optimized.get(null, optimizedRoot, PAContext.AlwaysCreate);
            assertThat(optimizedGet).as("get result for %s", path).isEqualTo(legacyGet);
        }
    }
}
