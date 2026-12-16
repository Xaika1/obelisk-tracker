package com.xaika.freebie;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class PcReplyTest {
    @Test
    void acceptsOnlySafeIds() {
        assertTrue(PcReply.validId("pc-1734350000_a"));
        assertFalse(PcReply.validId(null));
        assertFalse(PcReply.validId(""));
        assertFalse(PcReply.validId("../x"));
        assertFalse(PcReply.validId("a b"));
        assertFalse(PcReply.validId("x".repeat(41)));
    }

    @Test
    void writesStatusJson() {
        assertEquals("{\"id\":\"a1\",\"kind\":\"cards\",\"state\":\"fail\",\"message\":\"нет \\\"игры\\\"\",\"at\":5}",
            PcReply.status("a1", PcReply.CARDS, PcReply.FAIL, "нет \"игры\"", 5));
        assertEquals("{\"id\":\"a1\",\"kind\":\"export\",\"state\":\"running\",\"message\":\"\",\"at\":0}",
            PcReply.status("a1", PcReply.EXPORT, PcReply.RUNNING, null, 0));
    }
}
