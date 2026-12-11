package org.AngelosAura.app.runtime;

import java.util.List;

/**
 * Tracks menu navigation and whether the game simulation may advance.
 *
 * <p>The main menu lists registered map IDs and the pause menu offers resume and return to the main menu.
 *
 * <p>Time: O(n) average and worst case to copy n map IDs; navigation is O(1).<br>
 * Space: O(n) for the map IDs.
 */
final class GameMenus {
    enum Screen {
        MAIN,
        PLAYING,
        PAUSED
    }

    private final List<String> maps;
    private Screen screen = Screen.MAIN;
    private int selected;
    private int selectedMap;

    /** Creates a menu with the selected startup map highlighted. */
    GameMenus(List<String> maps, String initialMap) {
        this.maps = List.copyOf(maps);
        if (maps.isEmpty()) throw new IllegalArgumentException("At least one map is required");
        selectedMap = Math.max(0, maps.indexOf(initialMap));
        selected = selectedMap;
    }

    /** Returns the current screen. */
    Screen screen() {
        return screen;
    }

    /** Returns the highlighted entry. */
    int selected() {
        return selected;
    }

    /** Returns the available map IDs. */
    List<String> maps() {
        return maps;
    }

    /** Returns the map selected for the next game. */
    int selectedMap() {
        return selectedMap;
    }

    /** Selects a menu entry by index. */
    void select(int index) {
        int count = screen == Screen.MAIN ? maps.size() + 1 : 2;
        if (index >= 0 && index < count) selected = index;
    }

    /** Moves the selection, wrapping around the current menu. */
    void move(int delta) {
        selected = Math.floorMod(selected + delta, screen == Screen.MAIN ? maps.size() + 1 : 2);
    }

    /** Opens or closes the pause menu. */
    void togglePause() {
        if (screen == Screen.PLAYING) {
            screen = Screen.PAUSED;
            selected = 0;
        } else if (screen == Screen.PAUSED) {
            screen = Screen.PLAYING;
        }
    }

    /** Activates the selection and returns a map ID when starting a new game. */
    String activate() {
        if (screen == Screen.MAIN) {
            if (selected < maps.size()) {
                selectedMap = selected;
                return null;
            }
            screen = Screen.PLAYING;
            return maps.get(selectedMap);
        }
        if (screen == Screen.PAUSED) {
            screen = selected == 0 ? Screen.PLAYING : Screen.MAIN;
            selected = 0;
        }
        return null;
    }
}
