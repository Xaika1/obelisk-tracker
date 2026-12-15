package com.xaika.freebie;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class CollectorTest {
    private static final long ONE_CYCLE = Collector.START_DELAY_MS + 30_000;

    @Test
    void opensStoreAndClaimsAllBanked() throws Exception {
        FakeGame g = new FakeGame();
        g.banked = 3;
        g.collector();
        g.runFor(ONE_CYCLE);
        assertEquals(0, g.banked);
        assertEquals(3, g.claimed());
        assertTrue(g.log.contains("открыл магазин"), g.log.toString());
        assertTrue(g.log.contains("нажал Claim 3 раз, всего 3"), g.log.toString());
    }

    @Test
    void nothingToClaimTapsOnlyStoreButton() throws Exception {
        FakeGame g = new FakeGame();
        g.collector();
        g.runFor(ONE_CYCLE);
        assertEquals(1, g.taps.size());
        assertEquals(0, g.claimed());
        assertTrue(g.status.contains("Freebie не готов"), g.status);
    }

    @Test
    void stopsAtTwelveClaimsPerCycle() throws Exception {
        FakeGame g = new FakeGame();
        g.banked = 15;
        g.collector();
        g.runFor(ONE_CYCLE + 20_000);
        assertEquals(3, g.banked);
        assertTrue(g.log.contains("Claim всё ещё зелёная — продолжу в следующий раз"), g.log.toString());
    }

    @Test
    void scrollsDownToFindFreebieRow() throws Exception {
        FakeGame g = new FakeGame();
        g.banked = 1;
        g.rowY = 4100;
        g.collector();
        g.runFor(ONE_CYCLE + 120_000);
        assertEquals(0, g.banked);
        assertTrue(!g.swipes.isEmpty());
    }

    @Test
    void scrollsUpWhenRowIsAbove() throws Exception {
        FakeGame g = new FakeGame();
        g.banked = 1;
        g.inStore = true;
        g.scroll = 3000;
        g.collector();
        g.runFor(ONE_CYCLE + 60_000);
        assertEquals(0, g.banked);
    }

    @Test
    void centersRowBeforeClaiming() throws Exception {
        FakeGame g = new FakeGame();
        g.banked = 1;
        g.inStore = true;
        g.rowY = 2150;
        g.collector();
        g.runFor(ONE_CYCLE);
        assertEquals(0, g.banked);
        assertEquals(1, g.swipes.size());
        assertEquals(Collector.ROW_CENTER_Y, g.swipes.get(0)[3]);
    }

    @Test
    void waitsWhenGameNotInFront() throws Exception {
        FakeGame g = new FakeGame();
        g.pkg = "com.android.launcher";
        g.banked = 2;
        g.collector();
        g.runFor(ONE_CYCLE);
        assertTrue(g.taps.isEmpty());
        assertTrue(g.status.contains("откройте игру"), g.status);
    }

    @Test
    void waitsWhenScreenOff() throws Exception {
        FakeGame g = new FakeGame();
        g.screen = false;
        g.collector();
        g.runFor(ONE_CYCLE);
        assertTrue(g.taps.isEmpty());
        assertTrue(g.status.contains("экран выключен"), g.status);
    }

    @Test
    void startResetsCounterOnlyWhenOff() throws Exception {
        FakeGame g = new FakeGame();
        g.claimed(7);
        g.on(true);
        Collector c = g.collector();
        g.stopAt = 0;
        c.start();
        c.worker().join(10_000);
        assertEquals(7, g.claimed());
        c.stop("тест");
        g.stopAt = 0;
        c.start();
        c.worker().join(10_000);
        assertEquals(0, g.claimed());
    }

    @Test
    void stopTurnsOffAndLogsReason() {
        FakeGame g = new FakeGame();
        Collector c = g.collector();
        g.stopAt = Long.MAX_VALUE;
        c.start();
        c.stop("остановлено");
        assertTrue(!c.isRunning());
        assertTrue(!g.on());
        assertTrue(g.log.contains("стоп: остановлено"), g.log.toString());
    }
}
