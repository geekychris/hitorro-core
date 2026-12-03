package com.hitorro.util.json.keys.propaccess;

import org.junit.jupiter.api.RepeatedTest;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * HITORRO-8: Propaccess.compiled() re-validates/rebuilds from the plain parts[]/length while
 * another thread runs append/pop, so a reader can see a null-name Part (NPE in Segment.matches).
 * Readers only call compiled(); the single mutator does append+pop pairs (net zero).
 */
class PropaccessCompiledRaceReproTest {
    @RepeatedTest(20)
    void compiledNeverThrowsUnderConcurrentAppendPop() throws Exception {
        Propaccess shared = new Propaccess("a.b.c");
        shared.compiled();
        List<Throwable> failures = new CopyOnWriteArrayList<>();
        AtomicBoolean stop = new AtomicBoolean();
        Thread[] readers = new Thread[6];
        for (int t = 0; t < readers.length; t++) {
            readers[t] = new Thread(() -> {
                try {
                    while (!stop.get()) {
                        shared.compiled();
                    }
                } catch (Throwable e) {
                    failures.add(e);
                    stop.set(true);
                }
            });
            readers[t].start();
        }
        long end = System.nanoTime() + 1_000_000_000L;
        try {
            for (int i = 0; !stop.get() && System.nanoTime() < end; i++) {
                shared.append("extra");
                shared.pop();
            }
        } catch (Throwable e) {
            failures.add(e);
        }
        stop.set(true);
        for (Thread r : readers) r.join();
        assertThat(failures).as("concurrent compiled() must never throw").isEmpty();
    }
}
