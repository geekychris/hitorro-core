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

import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;
import org.openjdk.jmh.runner.RunnerException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

import java.util.concurrent.TimeUnit;

/**
 * JMH benchmarks comparing the old engine ({@code getSetOld}, run both with and without the
 * {@code JVS.cachedPropaccess}-style defensive copy) against the new engine ({@code getSetNew}),
 * for parse, get, set and cached-vs-uncached access, on three representative documents (plan §5
 * / ticket "Required deliverable" §1). Numbers are not a pass/fail CI gate (sandbox CPU is not
 * representative of production) — see {@code hitorro-core/docs/path-engine-report.md} for the
 * methodology and recorded results.
 * <p>
 * Named {@code *Benchmarks}, not {@code *Test}/{@code *Tests}, so surefire's default include
 * pattern never runs this under {@code mvn test}. Run explicitly:
 * {@code mvn test-compile dependency:build-classpath -Dmdep.outputFile=target/cp.txt &&
 * java -cp target/test-classes:target/classes:$(cat target/cp.txt)
 * com.hitorro.util.json.keys.propaccess.PropaccessBenchmarks}
 */
public class PropaccessBenchmarks {

    private static final JsonNodeFactory F = JsonNodeFactory.instance;

    public static void main(String[] args) throws RunnerException, java.io.IOException {
        // Delegates to JMH's own CLI entry point so command-line overrides (-wi, -i, -f, -e, ...)
        // actually take effect, instead of a hardcoded OptionsBuilder that would ignore them.
        org.openjdk.jmh.Main.main(args);
    }

    /** The three representative document shapes from the plan: small flat, MLS-nested, deep/array-heavy. */
    public enum DocShape {
        SMALL_FLAT("a.b.c", () -> {
            ObjectNode root = F.objectNode();
            root.putObject("a").putObject("b").put("c", "value");
            return root;
        }),
        MLS_NESTED("title.mls[0].text", () -> {
            ObjectNode root = F.objectNode();
            root.putObject("title").putArray("mls").addObject().put("text", "hello world");
            return root;
        }),
        // Non-numeric indices (e.g. "mls[en]") need an IndexSeeker (hitorro-jsontypesystem's
        // PAContextTyped) to resolve under `set`; the plain PAContext this module has throws
        // (ArrayNode.set(-1, ...)) without one -- see path-engine-report.md's scope note. This
        // shape stays numeric throughout so it benchmarks cleanly at the core-engine level while
        // still exercising a 4-segment, 2-array path.
        DEEP_ARRAY_HEAVY("a.b[3].c[2].d", () -> {
            ObjectNode root = F.objectNode();
            ObjectNode a = root.putObject("a");
            var b = a.putArray("b");
            for (int i = 0; i < 5; i++) {
                b.addObject();
            }
            ObjectNode b3 = (ObjectNode) b.get(3);
            var c = b3.putArray("c");
            for (int i = 0; i < 4; i++) {
                c.addObject();
            }
            ((ObjectNode) c.get(2)).put("d", "placeholder");
            return root;
        });

        final String path;
        final java.util.function.Supplier<ObjectNode> docSupplier;

        DocShape(String path, java.util.function.Supplier<ObjectNode> docSupplier) {
            this.path = path;
            this.docSupplier = docSupplier;
        }
    }

    @State(Scope.Benchmark)
    public static class EngineState {
        @Param({"SMALL_FLAT", "MLS_NESTED", "DEEP_ARRAY_HEAVY"})
        public DocShape shape;

        Propaccess cachedPath;
        ObjectNode doc;
        JsonNode setValue;

        @Setup(Level.Trial)
        public void setup() {
            cachedPath = new Propaccess(shape.path);
            doc = shape.docSupplier.get();
            setValue = F.stringNode("benchmark-value");
            // Pre-warm the compiled form, exactly like a cache hit would have it.
            cachedPath.compiled();
        }
    }

    // --- parse: shared by both engines since HITORRO-2 unified the tokenizer (see
    // path-engine-report.md "where the gains come from") -- included for completeness, not a
    // point of comparison. ---

    @Benchmark
    @BenchmarkMode(Mode.Throughput)
    @OutputTimeUnit(TimeUnit.MICROSECONDS)
    @Warmup(iterations = 2, time = 1)
    @Measurement(iterations = 3, time = 1)
    @Fork(1)
    public Propaccess parse(EngineState state) {
        return new Propaccess(state.shape.path);
    }

    // --- get: uncached (fresh Propaccess each call is out of scope here -- parse is measured
    // separately; this isolates get/set walk cost on an already-parsed path) ---

    @Benchmark
    @BenchmarkMode(Mode.Throughput)
    @OutputTimeUnit(TimeUnit.MICROSECONDS)
    @Warmup(iterations = 2, time = 1)
    @Measurement(iterations = 3, time = 1)
    @Fork(1)
    public JsonNode getOld(EngineState state) throws PropaccessError {
        return state.cachedPath.getSetOld(null, Propaccess.SetMode.No, state.doc, PAContext.NeverCreate, null,
                state.cachedPath.length(), false);
    }

    @Benchmark
    @BenchmarkMode(Mode.Throughput)
    @OutputTimeUnit(TimeUnit.MICROSECONDS)
    @Warmup(iterations = 2, time = 1)
    @Measurement(iterations = 3, time = 1)
    @Fork(1)
    public JsonNode getNew(EngineState state) throws PropaccessError {
        return state.cachedPath.getSetNew(null, Propaccess.SetMode.No, state.doc, PAContext.NeverCreate, null,
                state.cachedPath.length(), false);
    }

    @Benchmark
    @BenchmarkMode(Mode.Throughput)
    @OutputTimeUnit(TimeUnit.MICROSECONDS)
    @Warmup(iterations = 2, time = 1)
    @Measurement(iterations = 3, time = 1)
    @Fork(1)
    public JsonNode setOld(EngineState state) throws PropaccessError {
        ObjectNode fresh = (ObjectNode) state.doc.deepCopy();
        return state.cachedPath.getSetOld(null, Propaccess.SetMode.Set, fresh, PAContext.AlwaysCreate, state.setValue,
                state.cachedPath.length(), false);
    }

    @Benchmark
    @BenchmarkMode(Mode.Throughput)
    @OutputTimeUnit(TimeUnit.MICROSECONDS)
    @Warmup(iterations = 2, time = 1)
    @Measurement(iterations = 3, time = 1)
    @Fork(1)
    public JsonNode setNew(EngineState state) throws PropaccessError {
        ObjectNode fresh = (ObjectNode) state.doc.deepCopy();
        return state.cachedPath.getSetNew(null, Propaccess.SetMode.Set, fresh, PAContext.AlwaysCreate, state.setValue,
                state.cachedPath.length(), false);
    }

    // --- cached vs uncached: mirrors JVS.cachedPropaccess's three code paths directly ---

    @Benchmark
    @BenchmarkMode(Mode.Throughput)
    @OutputTimeUnit(TimeUnit.MICROSECONDS)
    @Warmup(iterations = 2, time = 1)
    @Measurement(iterations = 3, time = 1)
    @Fork(1)
    public JsonNode uncachedConstructAndGet(EngineState state) throws PropaccessError {
        // Simulates a cache MISS: parse every time, then get -- same for both engines (shared parser).
        Propaccess fresh = new Propaccess(state.shape.path);
        return fresh.getSetNew(null, Propaccess.SetMode.No, state.doc, PAContext.NeverCreate, null, fresh.length(), false);
    }

    @Benchmark
    @BenchmarkMode(Mode.Throughput)
    @OutputTimeUnit(TimeUnit.MICROSECONDS)
    @Warmup(iterations = 2, time = 1)
    @Measurement(iterations = 3, time = 1)
    @Fork(1)
    public JsonNode cachedHitLegacyDefensiveCopy(EngineState state) throws PropaccessError {
        // Simulates a cache HIT under Strategy.LEGACY: JVS.cachedPropaccess returns a full deep
        // copy of the cached instance on every hit (Propaccess.java's copyToDepth), then gets.
        Propaccess copy = new Propaccess(state.cachedPath);
        return copy.getSetOld(null, Propaccess.SetMode.No, state.doc, PAContext.NeverCreate, null, copy.length(), false);
    }

    @Benchmark
    @BenchmarkMode(Mode.Throughput)
    @OutputTimeUnit(TimeUnit.MICROSECONDS)
    @Warmup(iterations = 2, time = 1)
    @Measurement(iterations = 3, time = 1)
    @Fork(1)
    public JsonNode cachedHitOptimizedNoCopy(EngineState state) throws PropaccessError {
        // Simulates a cache HIT under Strategy.OPTIMIZED: returns the shared instance directly,
        // no copy -- but still walks Part[] with Part/IndexedPart virtual dispatch.
        return state.cachedPath.getSetOld(null, Propaccess.SetMode.No, state.doc, PAContext.NeverCreate, null,
                state.cachedPath.length(), false);
    }

    @Benchmark
    @BenchmarkMode(Mode.Throughput)
    @OutputTimeUnit(TimeUnit.MICROSECONDS)
    @Warmup(iterations = 2, time = 1)
    @Measurement(iterations = 3, time = 1)
    @Fork(1)
    public JsonNode cachedHitNew(EngineState state) throws PropaccessError {
        // Simulates a cache HIT under Strategy.NEW: returns the shared instance directly (no
        // copy, same as OPTIMIZED) AND walks the precomputed, monomorphic Segment[] instead of
        // re-dispatching on Part/IndexedPart.
        return state.cachedPath.getSetNew(null, Propaccess.SetMode.No, state.doc, PAContext.NeverCreate, null,
                state.cachedPath.length(), false);
    }
}
