package org.AngelosAura.app.presentation.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.AngelosAura.app.presentation.ui.MemoizationHud.TumblerClick;
import org.junit.jupiter.api.Test;

/** Verifies scroll controls without opening a graphics context. */
final class MemoizationHudTest {
    /** Checks both arrows and the digit on the first and last rows at two viewport sizes in O(1) time and space. */
    @Test
    void mapsPointerToTheAuthoredTumblerRows() {
        assertEquals(new TumblerClick(0, -1), MemoizationHud.tumblerAt(784, 235, 1000, 600));
        assertEquals(new TumblerClick(0, 0), MemoizationHud.tumblerAt(810, 235, 1000, 600));
        assertEquals(new TumblerClick(0, 1), MemoizationHud.tumblerAt(836, 235, 1000, 600));
        assertEquals(new TumblerClick(5, -1), MemoizationHud.tumblerAt(1321, 622, 1920, 1080));
        assertEquals(new TumblerClick(5, 0), MemoizationHud.tumblerAt(1353, 622, 1920, 1080));
        assertEquals(new TumblerClick(5, 1), MemoizationHud.tumblerAt(1386, 622, 1920, 1080));
        assertNull(MemoizationHud.tumblerAt(400, 240, 1000, 600));
    }
}
