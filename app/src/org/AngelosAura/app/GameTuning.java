package org.AngelosAura.app;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/** Resolves simulation and display settings from live overrides, authored values, and built-in defaults, in that order. */
public final class GameTuning {
    /** Defines the range, default, and adjustment step for each setting. */
    public enum Setting {
        PLAYER_SPEED("Player speed (tiles/s)", 8, 1, 30, 1),
        PLAYER_ACCELERATION("Player acceleration (tiles/s^2)", 60, 1, 100, 5),
        PLAYER_DECELERATION("Player deceleration (tiles/s^2)", 75, 1, 100, 5),
        CAT_SPEED("Chicken speed (tiles/s)", 4, 1, 30, 1),
        CAMERA_FOLLOW_MILLIS("Camera follow time (ms)", 750, 50, 2000, 50),
        CAMERA_EASING_POWER("Camera easing power", 6, 1, 8, 1),
        CAMERA_DEADZONE_PERCENT("Camera deadzone (% of view)", 10, 0, 50, 1),
        CAMERA_PADDING_PERCENT("Camera edge padding (%)", 0, 0, 50, 1),
        CAMERA_PIXEL_SNAP("Camera pixel snapping (0=off)", 0, 0, 1, 1),
        CAMERA_VIEW_COLUMNS("Minimum camera view columns", 40, 1, 120, 1),
        CAMERA_VIEW_ROWS("Minimum camera view rows", 25, 1, 120, 1),
        CAMERA_ZOOM_PERCENT("Camera zoom (%)", 100, 25, 400, 5),
        RENDER_FPS("Render FPS cap (0=off)", 60, 0, 240, 1),
        RENDER_VSYNC("VSync (0=off)", 1, 0, 1, 1);

        private final String label;
        private final int defaultValue;
        private final int minimum;
        private final int maximum;
        private final int step;

        /** Defines the label and numeric rules for one setting. */
        Setting(String label, int defaultValue, int minimum, int maximum, int step) {
            this.label = label;
            this.defaultValue = defaultValue;
            this.minimum = minimum;
            this.maximum = maximum;
            this.step = step;
        }

        /** Returns the label shown in the tuning panel. */
        public String label() {
            return label;
        }

        /** Returns the built-in value used when no authored value or override applies. */
        public int defaultValue() {
            return defaultValue;
        }

        /** Checks whether an authored value is in range before narrowing it to an integer. */
        public int validate(long value) {
            if (value < minimum || value > maximum) {
                throw new IllegalArgumentException("expected an integer from " + minimum + " to " + maximum);
            }
            return (int) value;
        }
    }

    public static final List<Setting> SETTINGS = List.of(Setting.values());

    private Map<Setting, Integer> authoredValues;
    private final EnumMap<Setting, Integer> overrides = new EnumMap<>(Setting.class);

    /** Starts with the built-in defaults. */
    public GameTuning() {
        this(Map.of());
    }

    /** Starts with a validated set of authored values. */
    public GameTuning(Map<Setting, Integer> authoredValues) {
        setAuthoredValues(authoredValues);
    }

    /**
     * Installs the authored settings while retaining live overrides.
     *
     * <p>Copies the input to an immutable map and validates every setting against its declared range before publishing the copy.
     */
    public void setAuthoredValues(Map<Setting, Integer> values) {
        var authored = Map.copyOf(values);
        authored.forEach(Setting::validate);
        authoredValues = authored;
    }

    /**
     * Returns the effective value of a setting.
     *
     * <p>An array-backed EnumMap holds live overrides by enum ordinal. The authored values are in an immutable map, and the enum supplies the
     * built-in defaults.
     */
    public int get(Setting setting) {
        return overrides.getOrDefault(setting, authoredValues.getOrDefault(setting, setting.defaultValue));
    }

    /**
     * Adjusts a live setting by one configured step.
     *
     * <p>Reads the effective value, applies the direction and range clamp, then writes to the array-backed EnumMap of overrides.
     */
    public void adjust(Setting setting, int direction) {
        int value = get(setting) + Integer.signum(direction) * setting.step;
        overrides.put(setting, Math.clamp(value, setting.minimum, setting.maximum));
    }

    /** Removes a live override. */
    public void reset(Setting setting) {
        overrides.remove(setting);
    }
}
