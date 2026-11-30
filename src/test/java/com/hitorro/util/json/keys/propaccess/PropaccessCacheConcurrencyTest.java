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

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pins defect catalogue row 5: under the old engine, {@code JVS.cachedPropaccess} hands out the
 * same shared {@code Propaccess} instance to every caller and relies on the convention that
 * nobody calls {@code append}/{@code pop}/{@code setLength} on it — true today only because
 * nothing in the 6-repo caller inventory does, not because anything stops it. Under the NEW
 * engine this is a structural guarantee instead: {@link Propaccess#compiled()} always hands out
 * an immutable {@link CompiledPath}, and every mutator replaces the cached reference rather than
 * changing it in place, so a reader never observes a torn/partially-updated path no matter what
 * another thread is doing to the same {@code Propaccess} concurrently.
 * <p>
 * This test reproduces the {@code JVS.cachedPropaccess} sharing pattern directly (one
 * {@code Propaccess} instance, many threads) rather than depending on hitorro-jsontypesystem.
 */
@DisplayName("Propaccess cache sharing under concurrent get/set + mutation (NEW engine)")
class PropaccessCacheConcurrencyTest {

    private static final JsonNodeFactory F = JsonNodeFactory.instance;

    @Test
    @DisplayName("Concurrent getSetNew reads never see a corrupted CompiledPath while another thread mutates the same instance")
    void concurrentReadsSurviveConcurrentMutation() throws InterruptedException {
        Propaccess shared = new Propaccess("a.b.c");
        // Force the CompiledPath to be built once, up front, exactly like a cache hit would.
        assertThat(shared.compiled().length()).isEqualTo(3);
        // Fixed, not read live from `shared.length()`: `length` is a plain (non-volatile) field,
        // and reading it from a reader thread while the mutator thread below is concurrently
        // writing it has no JMM happens-before guarantee -- `compiled()`'s volatile `compiled`
        // field is the only part of this class with a proven safe-publication story (see its
        // javadoc). Every append+pop pair nets to zero, so the depth is always 3 once the mutator
        // has run a whole number of pairs; using that known constant keeps this test inside the
        // guarantee it's actually proving instead of exercising an unrelated, unguaranteed read.
        final int depth = 3;

        int readerCount = 8;
        int readsPerThread = 2_000;
        // Fixed, not condition-driven: the mutator always runs exactly this many complete
        // append+pop pairs, so the net effect on `shared` is zero by construction regardless of
        // how the threads interleave -- no shared "stop" flag to reason about mid-pair timing on.
        int mutatorPairs = 50_000;
        ExecutorService pool = Executors.newFixedThreadPool(readerCount + 1);
        CountDownLatch start = new CountDownLatch(1);
        List<Throwable> failures = new CopyOnWriteArrayList<>();

        // Reader threads: each gets its own tree, runs get/set through the shared Propaccess
        // instance, and must always see a well-formed Segment sequence (never throw), no matter
        // what length the mutator has it at when a read lands.
        for (int t = 0; t < readerCount; t++) {
            pool.submit(() -> {
                try {
                    start.await();
                    for (int i = 0; i < readsPerThread; i++) {
                        ObjectNode root = F.objectNode();
                        shared.getSetNew(null, Propaccess.SetMode.Set, root, PAContext.AlwaysCreate,
                                F.stringNode("v"), depth, false);
                        CompiledPath path = shared.compiled();
                        for (int s = 0; s < path.length(); s++) {
                            // touching every segment's accessors is what would surface a
                            // half-constructed Segment if the array were ever mutated in place
                            path.get(s).name();
                            path.get(s).isIndexed();
                        }
                    }
                } catch (Throwable t2) {
                    failures.add(t2);
                }
            });
        }

        // One mutator thread: repeatedly appends and pops a segment on the SAME shared instance
        // while readers are running -- the scenario the old engine's "no caller mutates it"
        // comment explicitly says never happens today, exercised here on purpose.
        pool.submit(() -> {
            try {
                start.await();
                for (int i = 0; i < mutatorPairs; i++) {
                    shared.append("extra");
                    shared.pop();
                }
            } catch (Throwable t2) {
                failures.add(t2);
            }
        });

        start.countDown();
        pool.shutdown();
        assertThat(pool.awaitTermination(30, TimeUnit.SECONDS)).isTrue();

        assertThat(failures).isEmpty();
        // Every append is paired with a pop, so the shared instance's own shape is unchanged
        // once every thread has stopped, regardless of how the mutator and readers interleaved.
        assertThat(shared.length()).isEqualTo(3);
        assertThat(shared.compiled().length()).isEqualTo(3);
    }

    @Test
    @DisplayName("A mutation on one Propaccess never affects a CompiledPath another thread already captured")
    void capturedCompiledPathIsNeverRetroactivelyChanged() throws PropaccessError {
        Propaccess pa = new Propaccess("a.b.c");
        CompiledPath before = pa.compiled();
        assertThat(before.length()).isEqualTo(3);

        pa.append("d");
        CompiledPath after = pa.compiled();

        // `before` is a snapshot: appending to `pa` produced a new CompiledPath instance and
        // never touched the one a concurrent reader might still be holding.
        assertThat(before.length()).isEqualTo(3);
        assertThat(after.length()).isEqualTo(4);
        assertThat(before).isNotSameAs(after);
    }
}
