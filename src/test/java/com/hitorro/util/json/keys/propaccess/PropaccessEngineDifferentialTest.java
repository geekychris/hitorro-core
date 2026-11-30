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

import static com.hitorro.util.json.keys.propaccess.EngineComparisonSupport.F;
import static com.hitorro.util.json.keys.propaccess.EngineComparisonSupport.POLICIES;
import static com.hitorro.util.json.keys.propaccess.EngineComparisonSupport.compare;
import static com.hitorro.util.json.keys.propaccess.EngineComparisonSupport.seedOld;
import static com.hitorro.util.json.keys.propaccess.EngineComparisonSupport.sizeOf;

/**
 * Old engine ({@code Propaccess.getSetOld}, selected by {@code Strategy.LEGACY}/{@code OPTIMIZED})
 * vs new engine ({@code Propaccess.getSetNew}, {@code Strategy.NEW}) over the caller-derived path
 * corpus (plan §2: every literal path shape found across the 6-repo inventory) plus the grammar
 * edge cases from the defect catalogue (plan §3). Both engines run directly via the
 * package-visible {@code getSetOld}/{@code getSetNew} methods so the comparison doesn't depend on
 * which one the {@code hitorro.propaccess.strategy} system property happens to select for this
 * JVM — the same seam {@code parseLegacy}/{@code parseOptimized} used before parsing was unified
 * (see path-engine-report.md). This test supersedes the retired
 * {@code PropaccessStrategyEquivalenceTest} (which asked the now-moot
 * parseLegacy == parseOptimized question) and {@code PropaccessStrategyBenchTest} (superseded by
 * the JMH benchmark suite). {@link PropaccessEnginePropertyTest} runs the same comparison
 * ({@link EngineComparisonSupport}) over a jqwik-generated corpus instead of this fixed one.
 * <p>
 * 100% match is required for every path under every policy; see
 * {@code hitorro-core/docs/path-engine-report.md} for the full corpus size and result, and the
 * (currently empty) Chris-approved-deviations table this would feed if a mismatch were found.
 */
@DisplayName("Propaccess engine differential (old vs new)")
class PropaccessEngineDifferentialTest {

    /**
     * Caller-derived + grammar corpus: every unique literal path shape from the plan's §2
     * caller inventory (empty path, plain dotted paths, numeric/non-numeric bracket indices,
     * the dot-inside-bracket case, a leading-dot relative path, single-segment fields, combined
     * object+array paths, the well-known JVS keys) plus the catalogue's edge cases (empty
     * segment, empty bracket index, consecutive indexed segments).
     */
    static final String[] PATH_CORPUS = {
            "",
            "a",
            "doc",
            "items",
            "payload",
            "return_channel",
            "a.b.c",
            "id.did",
            "id.id",
            "id.domain",
            "times.created",
            "times.modified",
            "title.mls",
            "body.mls",
            "a[2].b",
            "a[0]",
            "a[1]",
            "a[2]",
            "items[0]",
            "mls[en].text",
            "mls[en.US].text",
            "title.mls[0].text",
            "body.mls[0].clean",
            "a.b[3].c[en-US].d",
            ".a.b",
            "a..b",
            "key[]",
            "a[0].b[1]",
    };

    @Test
    @DisplayName("get() agrees for every corpus path, both policies, empty and pre-seeded trees")
    void getAgrees() {
        for (String path : PATH_CORPUS) {
            for (PAContext context : POLICIES) {
                compare(path, context,
                        oldRoot -> oldRoot,
                        (pa, root, ctx) -> pa.getSetOld(null, Propaccess.SetMode.No, root, ctx, null, pa.length(), false),
                        (pa, root, ctx) -> pa.getSetNew(null, Propaccess.SetMode.No, root, ctx, null, pa.length(), false));

                compare(path, context,
                        root -> seedOld(path, root, F.stringNode("seed")),
                        (pa, root, ctx) -> pa.getSetOld(null, Propaccess.SetMode.No, root, ctx, null, pa.length(), false),
                        (pa, root, ctx) -> pa.getSetNew(null, Propaccess.SetMode.No, root, ctx, null, pa.length(), false));
            }
        }
    }

    @Test
    @DisplayName("set() agrees for every corpus path, both policies, including resulting tree shape")
    void setAgrees() {
        for (String path : PATH_CORPUS) {
            for (PAContext context : POLICIES) {
                compare(path, context,
                        root -> root,
                        (pa, root, ctx) -> pa.getSetOld(null, Propaccess.SetMode.Set, root, ctx, F.stringNode("v"), pa.length(), false),
                        (pa, root, ctx) -> pa.getSetNew(null, Propaccess.SetMode.Set, root, ctx, F.stringNode("v"), pa.length(), false));
            }
        }
    }

    @Test
    @DisplayName("set(null) (removal) agrees for every corpus path, both policies")
    void setNullAgrees() {
        for (String path : PATH_CORPUS) {
            for (PAContext context : POLICIES) {
                compare(path, context,
                        root -> seedOld(path, root, F.stringNode("seed")),
                        (pa, root, ctx) -> pa.getSetOld(null, Propaccess.SetMode.Set, root, ctx, null, pa.length(), false),
                        (pa, root, ctx) -> pa.getSetNew(null, Propaccess.SetMode.Set, root, ctx, null, pa.length(), false));
            }
        }
    }

    @Test
    @DisplayName("append() agrees for every corpus path, both policies")
    void appendAgrees() {
        for (String path : PATH_CORPUS) {
            for (PAContext context : POLICIES) {
                compare(path, context,
                        root -> root,
                        (pa, root, ctx) -> pa.getSetOld(null, Propaccess.SetMode.Append, root, ctx, F.stringNode("v"), pa.length(), false),
                        (pa, root, ctx) -> pa.getSetNew(null, Propaccess.SetMode.Append, root, ctx, F.stringNode("v"), pa.length(), false));
            }
        }
    }

    @Test
    @DisplayName("size() (via retLeaf fetch, mirroring Propaccess.getSize) agrees for every corpus path, both policies")
    void sizeAgrees() {
        for (String path : PATH_CORPUS) {
            for (PAContext context : POLICIES) {
                compare(path, context,
                        root -> seedOld(path, root, F.stringNode("seed")),
                        (pa, root, ctx) -> sizeOf(pa.getSetOld(null, Propaccess.SetMode.No, root, ctx, null, pa.length(), true)),
                        (pa, root, ctx) -> sizeOf(pa.getSetNew(null, Propaccess.SetMode.No, root, ctx, null, pa.length(), true)));
            }
        }
    }
}
