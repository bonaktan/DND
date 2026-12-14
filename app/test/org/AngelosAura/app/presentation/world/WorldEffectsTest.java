package org.AngelosAura.app.presentation.world;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Verifies that the screen warning scales with the fraction of health remaining. */
class WorldEffectsTest {
    /** Checks the threshold, proportional scaling, and maximum intensity. */
    @Test
    void healthWarningIntensifiesBelowTheThreshold() {
        assertEquals(0f, WorldEffects.lowHealthIntensity(35, 100));
        assertTrue(WorldEffects.lowHealthIntensity(34, 100) > 0f);
        assertTrue(WorldEffects.lowHealthIntensity(10, 100) > WorldEffects.lowHealthIntensity(34, 100));
        assertEquals(WorldEffects.lowHealthIntensity(10, 100), WorldEffects.lowHealthIntensity(20, 200));
        assertEquals(1f, WorldEffects.lowHealthIntensity(0, 100));
        assertEquals(0f, WorldEffects.lowHealthIntensity(0, 0));
    }
}
