package com.xaika.freebie;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class MemoryTest {
    private static final int CYCLES = 150;
    private static final int WARMUP = 10;
    private static final long MB = 1024 * 1024;

    private static long retainedHeap() {
        Runtime rt = Runtime.getRuntime();
        for (int i = 0; i < 3; i++) {
            System.gc();
            try {
                Thread.sleep(20);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        return rt.totalMemory() - rt.freeMemory();
    }

    private static long allocated(Thread t) {
        com.sun.management.ThreadMXBean bean = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        return bean.getThreadAllocatedBytes(t.getId());
    }

    @Test
    void heapDoesNotGrowOverManyCycles() throws Exception {
        FakeGame g = new FakeGame();
        g.cooldownMs = Collector.CHECK_EVERY_MS;
        g.collector();
        List<Long> heap = new ArrayList<>();
        long[] alloc = new long[2];
        g.everyCycle = () -> {
            g.banked = 1;
            if (g.cycles == WARMUP) {
                heap.add(retainedHeap());
                alloc[0] = allocated(Thread.currentThread());
            }
            if (g.cycles == CYCLES) {
                heap.add(retainedHeap());
                alloc[1] = allocated(Thread.currentThread());
            }
        };
        g.runFor(Collector.START_DELAY_MS + (CYCLES + 1) * (Collector.CHECK_EVERY_MS + 20_000));

        assertTrue(g.cycles > CYCLES, "cycles " + g.cycles);
        assertEquals(2, heap.size());
        assertTrue(g.claimed() >= CYCLES, "claimed " + g.claimed());
        long growth = heap.get(1) - heap.get(0);
        long perCycle = (alloc[1] - alloc[0]) / (CYCLES - WARMUP);
        System.out.printf("heap after %d cycles: %d MB, after %d: %d MB, growth %d KB, allocated per cycle %d MB%n",
                WARMUP, heap.get(0) / MB, CYCLES, heap.get(1) / MB, growth / 1024, perCycle / MB);
        assertTrue(growth < 4 * MB, "heap grew by " + growth / MB + " MB");
        assertTrue(perCycle < 40 * MB, "allocated per cycle " + perCycle / MB + " MB");
    }

    @Test
    void stopReleasesScreenshotBuffers() throws Exception {
        FakeGame g = new FakeGame();
        Collector c = g.collector();
        g.banked = 2;
        g.runFor(Collector.START_DELAY_MS + 30_000);
        long running = retainedHeap();
        c.stop("тест");
        long stopped = retainedHeap();
        System.out.printf("heap with buffers %d MB, after stop %d MB%n", running / MB, stopped / MB);
        assertTrue(running - stopped > 15 * MB, "freed only " + (running - stopped) / MB + " MB");
    }
}
