package org.AngelosAura.app.runtime;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

class GameMenusTest {
    @Test
    void selectsMapsAndReturnsThroughPauseMenu() {
        var menus = new GameMenus(List.of("one", "two"), "two");
        assertEquals(GameMenus.Screen.MAIN, menus.screen());
        assertNull(menus.activate());
        assertEquals(GameMenus.Screen.MAIN, menus.screen());
        menus.move(1);
        assertEquals("two", menus.activate());
        assertEquals(GameMenus.Screen.PLAYING, menus.screen());
        menus.togglePause();
        assertEquals(GameMenus.Screen.PAUSED, menus.screen());
        menus.move(-1);
        assertNull(menus.activate());
        assertEquals(GameMenus.Screen.MAIN, menus.screen());
        menus.select(0);
        assertNull(menus.activate());
        menus.select(2);
        assertEquals("one", menus.activate());
        menus.togglePause();
        menus.togglePause();
        assertEquals(GameMenus.Screen.PLAYING, menus.screen());
    }
}
