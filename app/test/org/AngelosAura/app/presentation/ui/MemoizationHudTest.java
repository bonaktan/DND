package org.AngelosAura.app.presentation.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.AngelosAura.app.game.Economy.Offer;
import org.AngelosAura.app.presentation.ui.MemoizationHud.TumblerClick;
import org.junit.jupiter.api.Test;

/** Verifies scroll controls without opening a graphics context. */
final class MemoizationHudTest {
    /** Checks both arrows and the digit on the first and last rows at two viewport sizes. */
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

    /**
     * Checks that the upper scroll and lower tools have separate click targets.
     *
     * <p>Time: O(1) average and worst case.<br>
     * Space: O(1) average and worst case.
     */
    @Test
    void mapsClicksInTheSharedWorkspace() {
        assertEquals(new TumblerClick(0, 1), MemoizationHud.tumblerAt(695, 93, 1000, 600, true));
        assertNull(MemoizationHud.tumblerAt(836, 235, 1000, 600, true));
        assertEquals(Offer.NOTEBOOK, MemoizationHud.toolAt(380, 400, 1000, 600, true, true, true));
        assertEquals(Offer.CALCULATOR, MemoizationHud.toolAt(620, 400, 1000, 600, true, true, true));
        assertNull(MemoizationHud.toolAt(500, 400, 1000, 600, true, true, true));
        assertNull(MemoizationHud.toolAt(620, 400, 1000, 600, true, true, false));
    }
}
