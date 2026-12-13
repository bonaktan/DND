package org.AngelosAura.app.runtime;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.AngelosAura.app.runtime.GameMenus.Action;
import org.junit.jupiter.api.Test;

/** Checks navigation and the commands for starting and saving runs. */
class GameMenusTest {
    /** Checks that map selection, resume, and returning to the main menu work. */
    @Test
    void selectsMapsAndReturnsThroughPauseMenu() {
        var menus = new GameMenus(List.of("one", "two"), "two");
        assertEquals(GameMenus.Screen.MAIN, menus.screen());
        assertEquals(Action.NONE, menus.activate());
        assertEquals(GameMenus.Screen.MAIN, menus.screen());
        menus.move(1);
        assertEquals(Action.PLAY, menus.activate());
        assertEquals("two", menus.selectedMapId());
        menus.startPlaying();
        assertEquals(GameMenus.Screen.PLAYING, menus.screen());
        menus.togglePause();
        assertEquals(GameMenus.Screen.PAUSED, menus.screen());
        menus.move(-1);
        assertEquals(Action.NONE, menus.activate());
        assertEquals(GameMenus.Screen.MAIN, menus.screen());
        menus.select(0);
        assertEquals(Action.NONE, menus.activate());
        menus.select(2);
        assertEquals(Action.PLAY, menus.activate());
        assertEquals("one", menus.selectedMapId());
        menus.startPlaying();
        menus.togglePause();
        menus.togglePause();
        assertEquals(GameMenus.Screen.PLAYING, menus.screen());
    }

    /** Checks that Continue appears with a save and Save Game keeps the run paused. */
    @Test
    void exposesSaveAndContinueCommands() {
        var menus = new GameMenus(List.of("one"), "one");
        assertEquals(List.of("[x] one", "Play"), menus.entries());
        menus.setSaveAvailable(true);
        assertEquals(List.of("[x] one", "Play", "Continue"), menus.entries());
        menus.move(-1);
        assertEquals(Action.CONTINUE, menus.activate());
        assertEquals(GameMenus.Screen.MAIN, menus.screen());
        menus.setSaveAvailable(false);
        assertEquals(Action.PLAY, menus.activate());
        menus.startPlaying();
        menus.togglePause();
        assertEquals(List.of("Resume", "Save Game", "Main menu"), menus.entries());
        menus.select(1);
        assertEquals(Action.SAVE, menus.activate());
        assertEquals(GameMenus.Screen.PAUSED, menus.screen());
    }
}
