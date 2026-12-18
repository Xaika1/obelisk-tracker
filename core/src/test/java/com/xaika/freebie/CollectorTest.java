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
        assertTrue(g.log.contains("закрыл магазин"), g.log.toString());
        assertTrue(!g.inStore);
    }

    @Test
    void nothingToClaimOpensAndClosesStore() throws Exception {
        FakeGame g = new FakeGame();
        g.collector();
        g.runFor(ONE_CYCLE);
        assertEquals(2, g.taps.size());
        assertEquals(1, g.storeCloses);
        assertEquals(0, g.claimed());
        assertTrue(g.status.contains("Freebie не готов"), g.status);
    }

    @Test
    void claimsWholeBankInOneVisit() throws Exception {
        FakeGame g = new FakeGame();
        g.banked = 57;
        g.collector();
        g.runFor(ONE_CYCLE + 200_000);
        assertEquals(0, g.banked);
        assertEquals(1, g.storeOpens);
        assertTrue(g.log.contains("нажал Claim 57 раз, всего 57"), g.log.toString());
    }

    @Test
    void visitsStoreByFreebieTimer() throws Exception {
        FakeGame g = new FakeGame();
        g.cooldownMs = 474_000;
        g.bankCap = 57;
        g.collector();
        g.runFor(Collector.START_DELAY_MS + 65 * 60_000);
        assertEquals(3, g.storeOpens);
        assertEquals(3, g.storeCloses);
        assertTrue(g.status.contains("следующий заход через 30 мин"), g.status);
    }

    @Test
    void smallBankIsVisitedEveryCooldown() throws Exception {
        FakeGame g = new FakeGame();
        g.cooldownMs = 474_000;
        g.bankCap = 2;
        Collector c = g.collector();
        assertEquals(474_000, c.visitEvery());
        g.bankCap = 0;
        g.cooldownMs = 0;
        assertEquals(Collector.DEFAULT_COOLDOWN_MS, c.visitEvery());
    }

    @Test
    void leavesStoreOpenWhenPlayerOpenedIt() throws Exception {
        FakeGame g = new FakeGame();
        g.inStore = true;
        g.banked = 1;
        g.collector();
        g.runFor(ONE_CYCLE);
        assertEquals(0, g.banked);
        assertEquals(0, g.storeCloses);
        assertTrue(g.inStore);
    }

    @Test
    void unknownScreenIsRetriedEveryMinuteWithoutTaps() throws Exception {
        FakeGame g = new FakeGame();
        g.pkg = "com.android.launcher";
        g.collector();
        g.runFor(Collector.START_DELAY_MS + 5 * 60_000 + 1_000);
        g.pkg = Collector.GAME;
        assertTrue(g.cycles >= 5, "cycles " + g.cycles);
        assertTrue(g.taps.isEmpty());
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
