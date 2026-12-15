package com.xaika.freebie;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ReleaseTest {
    @Test
    void parsesCodeAndName() {
        Release r = Release.parse("6\n1.5\n");
        assertEquals(6, r.code);
        assertEquals("1.5", r.name);
    }

    @Test
    void acceptsWindowsLineEndings() {
        assertEquals(7, Release.parse("7\r\n1.6\r\n").code);
    }

    @Test
    void rejectsBrokenText() {
        assertNull(Release.parse(null));
        assertNull(Release.parse(""));
        assertNull(Release.parse("5"));
        assertNull(Release.parse("abc\n1.4"));
        assertNull(Release.parse("0\n1.4"));
        assertNull(Release.parse("<html>Not Found</html>"));
    }

    @Test
    void comparesWithInstalledCode() {
        Release r = Release.parse("6\n1.5");
        assertTrue(r.newerThan(5));
        assertFalse(r.newerThan(6));
        assertFalse(r.newerThan(7));
    }
}
