package org.AngelosAura.app.runtime;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.AngelosAura.app.runtime.GameMenus.Action;
import org.junit.jupiter.api.Test;

/** Checks navigation and the commands for starting and saving runs. */
class GameMenusTest {
    /** Verifies that victory returns to the default start flow. */
    @Test
    void startsAnotherRunAfterVictory() {
        var menus = new GameMenus(List.of("village", "boss"));
        menus.startPlaying();
        menus.showVictory();
        assertEquals(GameMenus.Screen.VICTORY, menus.screen());
        assertEquals("You Win", menus.screen().title);
        assertEquals(List.of("New Game"), menus.entries());
        assertEquals(1, menus.entryCount());

        assertEquals(Action.NONE, menus.activate());
        assertEquals(GameMenus.Screen.MAIN, menus.screen());
        assertEquals(List.of("Play", "Load Game"), menus.entries());
        assertEquals(Action.PLAY, menus.activate());
    }

    /** Verifies that the defeat shop opens without resuming the run and Continue resumes it. */
    @Test
    void acknowledgesDefeatWithoutStartingAnotherRun() {
        var menus = new GameMenus(List.of("boss"));
        menus.startPlaying();
        menus.showDefeat();
        assertEquals(GameMenus.Screen.DEFEATED, menus.screen());
        assertEquals("You Died", menus.screen().title);
        assertEquals(List.of("Continue", "Shop"), menus.entries());
        assertEquals(2, menus.entryCount());
        menus.escape();
        assertEquals(GameMenus.Screen.DEFEATED, menus.screen());
        menus.select(1);
        assertEquals(Action.SHOP, menus.activate());
        assertEquals(GameMenus.Screen.DEFEATED, menus.screen());
        menus.select(0);
        assertEquals(Action.NONE, menus.activate());
        assertEquals(GameMenus.Screen.PLAYING, menus.screen());
    }

    /** Checks that debug map selection is entered from the title and can be dismissed. */
    @Test
    void opensAndDismissesDebugMapPicker() {
        var menus = new GameMenus(List.of("one", "two"));
        assertEquals(List.of("Play", "Load Game"), menus.entries());
        assertEquals(Action.PLAY, menus.activate());

        menus.toggleDebugMaps();
        assertEquals(GameMenus.Screen.DEBUG_MAPS, menus.screen());
        assertEquals(List.of("one", "two", "Back"), menus.entries());
        menus.move(1);
        assertEquals(Action.DEBUG_PLAY, menus.activate());
        assertEquals("two", menus.debugMapId());

        menus.escape();
        assertEquals(GameMenus.Screen.MAIN, menus.screen());
        assertEquals(Action.PLAY, menus.activate());
        menus.toggleDebugMaps();
        menus.move(-1);
        assertEquals(Action.NONE, menus.activate());
        assertEquals(GameMenus.Screen.MAIN, menus.screen());

        menus.startPlaying();
        menus.toggleDebugMaps();
        assertEquals(GameMenus.Screen.PLAYING, menus.screen());
        menus.escape();
        assertEquals(GameMenus.Screen.PAUSED, menus.screen());
        menus.move(-1);
        assertEquals(Action.NONE, menus.activate());
        assertEquals(GameMenus.Screen.MAIN, menus.screen());
    }

    /** Checks that the title picker shows five numbered slots and only loads occupied slots. */
    @Test
    void loadsOnlyOccupiedSlotsFromTheTitleMenu() {
        var menus = new GameMenus(List.of("one"));
        assertEquals(List.of("Play", "Load Game"), menus.entries());
        menus.setSlotOccupied(5, true);
        menus.move(-1);
        assertEquals(Action.NONE, menus.activate());
        assertEquals(GameMenus.Screen.LOAD_SLOTS, menus.screen());
        assertEquals(List.of("Slot 1 - Empty", "Slot 2 - Empty", "Slot 3 - Empty", "Slot 4 - Empty", "Slot 5 - Saved", "Back"), menus.entries());
        assertEquals(menus.entries().size(), menus.entryCount());
        assertEquals(Action.NONE, menus.activate());
        menus.select(4);
        assertEquals(Action.LOAD, menus.activate());
        assertEquals(5, menus.selectedSlot());
        menus.select(5);
        assertEquals(Action.NONE, menus.activate());
        assertEquals(GameMenus.Screen.MAIN, menus.screen());
        assertEquals(1, menus.selected());
    }

    /** Checks that the save picker offers every slot and returns to the pause menu on Escape. */
    @Test
    void selectsSaveSlotsWithoutResumingTheRun() {
        var menus = new GameMenus(List.of("one"));
        menus.startPlaying();
        menus.escape();
        menus.setSlotOccupied(1, true);
        assertEquals(List.of("Resume", "Save Game", "Main menu"), menus.entries());
        menus.select(1);
        assertEquals(Action.NONE, menus.activate());
        assertEquals(GameMenus.Screen.SAVE_SLOTS, menus.screen());
        assertEquals(List.of("Slot 1 - Overwrite", "Slot 2 - Empty", "Slot 3 - Empty", "Slot 4 - Empty", "Slot 5 - Empty", "Back"), menus.entries());
        assertEquals(Action.SAVE, menus.activate());
        assertEquals(1, menus.selectedSlot());
        menus.select(4);
        assertEquals(Action.SAVE, menus.activate());
        assertEquals(5, menus.selectedSlot());
        menus.escape();
        assertEquals(GameMenus.Screen.PAUSED, menus.screen());
        assertEquals(1, menus.selected());
    }
}
