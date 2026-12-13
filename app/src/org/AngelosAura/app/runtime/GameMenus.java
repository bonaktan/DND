package org.AngelosAura.app.runtime;

import java.util.ArrayList;
import java.util.List;

/**
 * Tracks menu navigation and whether the game simulation may advance.
 *
 * <p>The main menu lists registered maps and the saved run. The pause menu provides actions for the active run.
 *
 * <p>Time: O(n) average and worst case to copy n map IDs; navigation is O(1).<br>
 * Space: O(n) for the map IDs.
 */
final class GameMenus {
    /** Identifies the visible menu or active gameplay. */
    enum Screen {
        MAIN,
        PLAYING,
        PAUSED
    }

    /** Identifies commands that the desktop runtime executes. */
    enum Action {
        NONE,
        PLAY,
        CONTINUE,
        SAVE
    }

    private static final List<String> PAUSE_ENTRIES = List.of("Resume", "Save Game", "Main menu");
    private final List<String> maps;
    private Screen screen = Screen.MAIN;
    private int selected;
    private int selectedMap;
    private boolean saveAvailable;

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

    /** Returns the map ID selected for the next game in O(1) time and space. */
    String selectedMapId() {
        return maps.get(selectedMap);
    }

    /** Updates Continue availability and keeps the highlighted row valid in O(1) time and space. */
    void setSaveAvailable(boolean available) {
        saveAvailable = available;
        if (screen == Screen.MAIN) {
            selected = Math.min(selected, entryCount() - 1);
        }
    }

    /** Returns the row count for navigation and mouse hit testing in O(1) time and space. */
    int entryCount() {
        return screen == Screen.MAIN ? maps.size() + (saveAvailable ? 2 : 1) : PAUSE_ENTRIES.size();
    }

    /**
     * Builds the visible rows with a marker on the chosen map.
     *
     * <p>Time: O(n + c) average and worst case for n rows with c characters in the main menu.<br>
     * Space: O(n + c) average and worst case for the main menu rows.
     */
    List<String> entries() {
        if (screen != Screen.MAIN) {
            return PAUSE_ENTRIES;
        }
        var entries = new ArrayList<String>(entryCount());
        for (int i = 0; i < maps.size(); i++) {
            entries.add((i == selectedMap ? "[x] " : "[ ] ") + maps.get(i));
        }
        entries.add("Play");
        if (saveAvailable) {
            entries.add("Continue");
        }
        return entries;
    }

    /** Selects a menu entry by index. */
    void select(int index) {
        if (index >= 0 && index < entryCount()) selected = index;
    }

    /** Moves the selection, wrapping around the current menu. */
    void move(int delta) {
        selected = Math.floorMod(selected + delta, entryCount());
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

    /** Enters gameplay after the runtime has successfully opened a run in O(1) time and space. */
    void startPlaying() {
        screen = Screen.PLAYING;
    }

    /**
     * Handles menu navigation or returns the command associated with the selected row.
     *
     * <p>Time: O(1) average and worst case using the map count and selected index.<br>
     * Space: O(1) average and worst case.
     */
    Action activate() {
        if (screen == Screen.MAIN) {
            if (selected < maps.size()) {
                selectedMap = selected;
                return Action.NONE;
            }
            return selected == maps.size() ? Action.PLAY : Action.CONTINUE;
        }
        if (screen == Screen.PAUSED) {
            if (selected == 1) {
                return Action.SAVE;
            }
            screen = selected == 0 ? Screen.PLAYING : Screen.MAIN;
            selected = 0;
        }
        return Action.NONE;
    }
}
