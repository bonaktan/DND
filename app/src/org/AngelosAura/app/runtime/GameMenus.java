package org.AngelosAura.app.runtime;

import java.util.ArrayList;
import java.util.List;

/**
 * Tracks menu navigation and whether the game simulation may advance.
 *
 * <p>The main and pause menus open slot pickers that share a fixed array of file-presence flags.
 *
 * <p>Time: O(n) average and worst case to build the main menu for n maps, with constant-time navigation.<br>
 * Space: O(n) average and worst case for the map list and main menu rows.
 */
final class GameMenus {
    /** Identifies the active play, menu, or end-of-run screen. */
    enum Screen {
        MAIN("Choose a map", ""),
        PLAYING("", ""),
        PAUSED("Paused", "resume"),
        DEFEATED("You Died", ""),
        VICTORY("You Win", ""),
        LOAD_SLOTS("Load Game", "back"),
        SAVE_SLOTS("Save Game", "back");

        final String title;
        final String escapeAction;

        /** Associates a menu title and Escape action label with the screen. */
        Screen(String title, String escapeAction) {
            this.title = title;
            this.escapeAction = escapeAction;
        }
    }

    /** Identifies commands that the desktop runtime executes. */
    enum Action {
        NONE,
        PLAY,
        LOAD,
        SAVE,
        SHOP
    }

    private static final List<String> PAUSE_ENTRIES = List.of("Resume", "Save Game", "Main menu");
    private static final List<String> DEFEAT_ENTRIES = List.of("Continue", "Shop");
    private static final List<String> VICTORY_ENTRIES = List.of("New Game");
    private final List<String> maps;
    private final boolean[] occupied = new boolean[SaveStore.SLOT_COUNT];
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

    /** Returns the map ID selected for the next game. */
    String selectedMapId() {
        return maps.get(selectedMap);
    }

    /** Updates the file-presence flag for a numbered save slot. */
    void setSlotOccupied(int slot, boolean available) {
        occupied[slot - 1] = available;
    }

    /** Returns the highlighted slot number when a slot action is issued. */
    int selectedSlot() {
        return selected + 1;
    }

    /** Returns the current row count in O(1) average and worst-case time and space. */
    int entryCount() {
        return switch (screen) {
            case MAIN -> maps.size() + 2;
            case LOAD_SLOTS, SAVE_SLOTS -> occupied.length + 1;
            case DEFEATED -> DEFEAT_ENTRIES.size();
            case VICTORY -> VICTORY_ENTRIES.size();
            case PLAYING, PAUSED -> PAUSE_ENTRIES.size();
        };
    }

    /**
     * Builds the visible rows for the active menu.
     *
     * <p>Time: O(n) average and worst case for n visible rows.<br>
     * Space: O(n) average and worst case for the generated labels.
     */
    List<String> entries() {
        if (screen == Screen.MAIN) {
            var entries = new ArrayList<String>(entryCount());
            for (int i = 0; i < maps.size(); i++) {
                entries.add((i == selectedMap ? "[x] " : "[ ] ") + maps.get(i));
            }
            entries.add("Play");
            entries.add("Load Game");
            return entries;
        }
        if (screen == Screen.LOAD_SLOTS || screen == Screen.SAVE_SLOTS) {
            var entries = new ArrayList<String>(entryCount());
            for (int i = 0; i < occupied.length; i++) {
                String status = !occupied[i] ? "Empty" : screen == Screen.SAVE_SLOTS ? "Overwrite" : "Saved";
                entries.add("Slot " + (i + 1) + " - " + status);
            }
            entries.add("Back");
            return entries;
        }
        return switch (screen) {
            case DEFEATED -> DEFEAT_ENTRIES;
            case VICTORY -> VICTORY_ENTRIES;
            default -> PAUSE_ENTRIES;
        };
    }

    /** Selects a menu entry by index. */
    void select(int index) {
        if (index >= 0 && index < entryCount()) selected = index;
    }

    /** Moves the selection, wrapping around the current menu. */
    void move(int delta) {
        selected = Math.floorMod(selected + delta, entryCount());
    }

    /** Opens or closes the pause menu or backs out of the active slot picker. */
    void escape() {
        if (screen == Screen.PLAYING) {
            screen = Screen.PAUSED;
            selected = 0;
        } else if (screen == Screen.PAUSED) {
            screen = Screen.PLAYING;
        } else if (screen == Screen.LOAD_SLOTS || screen == Screen.SAVE_SLOTS) {
            closeSlotPicker();
        }
    }

    /** Returns to the parent menu and highlights the command that opened the slot picker. */
    void closeSlotPicker() {
        if (screen == Screen.LOAD_SLOTS) {
            screen = Screen.MAIN;
            selected = maps.size() + 1;
        } else if (screen == Screen.SAVE_SLOTS) {
            screen = Screen.PAUSED;
            selected = 1;
        }
    }

    /** Enters gameplay after the runtime has successfully opened a run. */
    void startPlaying() {
        screen = Screen.PLAYING;
    }

    /** Pauses the run on the defeat screen in O(1) average and worst-case time and space. */
    void showDefeat() {
        screen = Screen.DEFEATED;
        selected = 0;
    }

    /** Ends gameplay on the victory screen in O(1) average and worst-case time and space. */
    void showVictory() {
        screen = Screen.VICTORY;
        selected = 0;
    }

    /** Handles menu navigation and returns the selected command in O(1) average and worst-case time and space. */
    Action activate() {
        if (screen == Screen.MAIN) {
            if (selected < maps.size()) {
                selectedMap = selected;
                return Action.NONE;
            }
            if (selected == maps.size()) return Action.PLAY;
            screen = Screen.LOAD_SLOTS;
            selected = 0;
        } else if (screen == Screen.DEFEATED) {
            if (selected == 1) return Action.SHOP;
            startPlaying();
        } else if (screen == Screen.VICTORY) {
            screen = Screen.MAIN;
            selected = selectedMap;
        } else if (screen == Screen.PAUSED) {
            if (selected == 1) {
                screen = Screen.SAVE_SLOTS;
            } else {
                screen = selected == 0 ? Screen.PLAYING : Screen.MAIN;
            }
            selected = 0;
        } else if (screen == Screen.LOAD_SLOTS || screen == Screen.SAVE_SLOTS) {
            if (selected == occupied.length) {
                closeSlotPicker();
            } else if (screen == Screen.SAVE_SLOTS) {
                return Action.SAVE;
            } else if (occupied[selected]) {
                return Action.LOAD;
            }
        }
        return Action.NONE;
    }
}
