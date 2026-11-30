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

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

import static com.hitorro.util.json.keys.propaccess.EngineComparisonSupport.F;
import static com.hitorro.util.json.keys.propaccess.EngineComparisonSupport.compare;
import static com.hitorro.util.json.keys.propaccess.EngineComparisonSupport.seedOld;
import static com.hitorro.util.json.keys.propaccess.EngineComparisonSupport.sizeOf;

/**
 * jqwik property-based old-vs-new differential testing: generates random paths (random segment
 * counts, mixes of numeric/string/empty indices, dots inside brackets) and runs the same
 * {@link EngineComparisonSupport#compare} comparison {@link PropaccessEngineDifferentialTest}
 * uses on its fixed caller-derived corpus. Any mismatch is a new candidate for the
 * Chris-approved-deviations table per the ticket's standing rule — see path-engine-report.md.
 * <p>
 * The generated grammar deliberately stays within what the caller inventory found in production
 * (field names, numeric indices, string/MLS-style indices, dots inside brackets, empty segments,
 * a leading relative dot) — wildcards/filters/negative indices/escaping are explicitly out of
 * scope (plan §"Out of scope"), so the generator never produces them.
 */
class PropaccessEnginePropertyTest {

    @Provide
    Arbitrary<String> fieldName() {
        return Arbitraries.of("a", "b", "c", "x", "y", "mls", "text", "items", "", "id");
    }

    @Provide
    Arbitrary<Integer> numericIndex() {
        return Arbitraries.integers().between(0, 4);
    }

    @Provide
    Arbitrary<String> stringIndexValue() {
        return Arbitraries.of("en", "fr", "en.US", "en-US", "", "de.AT");
    }

    @Provide
    Arbitrary<String> segment() {
        Arbitrary<String> plainField = fieldName();
        Arbitrary<String> numericIndexSegment = Combinators.combine(fieldName(), numericIndex())
                .as((name, idx) -> name + "[" + idx + "]");
        Arbitrary<String> stringIndexSegment = Combinators.combine(fieldName(), stringIndexValue())
                .as((name, val) -> name + "[" + val + "]");
        return Arbitraries.oneOf(plainField, numericIndexSegment, stringIndexSegment);
    }

    @Provide
    Arbitrary<String> path() {
        Arbitrary<String> joined = segment().list().ofMinSize(1).ofMaxSize(4)
                .map(segments -> String.join(".", segments));
        Arbitrary<Boolean> relative = Arbitraries.of(true, false);
        return Combinators.combine(joined, relative).as((p, rel) -> rel ? "." + p : p);
    }

    @Provide
    Arbitrary<PAContext> policy() {
        return Arbitraries.of(PAContext.AlwaysCreate, PAContext.NeverCreate);
    }

    @Property(tries = 300)
    void getAgrees(@ForAll("path") String path, @ForAll("policy") PAContext context) {
        assumeParses(path);
        compare(path, context,
                root -> seedOld(path, root, F.stringNode("seed")),
                (pa, root, ctx) -> pa.getSetOld(null, Propaccess.SetMode.No, root, ctx, null, pa.length(), false),
                (pa, root, ctx) -> pa.getSetNew(null, Propaccess.SetMode.No, root, ctx, null, pa.length(), false));
    }

    @Property(tries = 300)
    void setAgrees(@ForAll("path") String path, @ForAll("policy") PAContext context) {
        assumeParses(path);
        compare(path, context,
                root -> root,
                (pa, root, ctx) -> pa.getSetOld(null, Propaccess.SetMode.Set, root, ctx, F.stringNode("v"), pa.length(), false),
                (pa, root, ctx) -> pa.getSetNew(null, Propaccess.SetMode.Set, root, ctx, F.stringNode("v"), pa.length(), false));
    }

    @Property(tries = 300)
    void appendAgrees(@ForAll("path") String path, @ForAll("policy") PAContext context) {
        assumeParses(path);
        compare(path, context,
                root -> root,
                (pa, root, ctx) -> pa.getSetOld(null, Propaccess.SetMode.Append, root, ctx, F.stringNode("v"), pa.length(), false),
                (pa, root, ctx) -> pa.getSetNew(null, Propaccess.SetMode.Append, root, ctx, F.stringNode("v"), pa.length(), false));
    }

    @Property(tries = 300)
    void sizeAgrees(@ForAll("path") String path, @ForAll("policy") PAContext context) {
        assumeParses(path);
        compare(path, context,
                root -> seedOld(path, root, F.stringNode("seed")),
                (pa, root, ctx) -> sizeOf(pa.getSetOld(null, Propaccess.SetMode.No, root, ctx, null, pa.length(), true)),
                (pa, root, ctx) -> sizeOf(pa.getSetNew(null, Propaccess.SetMode.No, root, ctx, null, pa.length(), true)));
    }

    /**
     * The generator can produce a string ending in "]" that is immediately followed by a "."
     * forming another "[...]" later with no dot between brackets etc. -- all such outputs are
     * still well-formed by the grammar (brackets always balanced by construction). This guard
     * exists only in case a future generator change produces something {@code new Propaccess}
     * can't parse; today it never trips, kept as a safety net rather than a precondition that
     * silently hides a generator bug.
     */
    private static void assumeParses(String path) {
        new Propaccess(path);
    }
}
