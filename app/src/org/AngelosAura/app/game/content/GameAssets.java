package org.AngelosAura.app.game.content;

import static org.AngelosAura.app.GameTuning.Setting.*;

import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import com.badlogic.gdx.utils.SerializationException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import org.AngelosAura.app.GameTuning.Setting;
import org.AngelosAura.app.game.Mob.Stats;
import org.AngelosAura.app.game.mob.Cat;

public record GameAssets(
        Path map,
        Path playerTexture,
        Path catTexture,
        boolean spawnCat,
        int catSpawnAreaSize,
        Map<String, ItemArtwork> items,
        String startingItem,
        Map<Setting, Integer> tuning,
        Stats playerStats,
        Stats catStats) {
    public GameAssets(
            Path map,
            Path playerTexture,
            Path catTexture,
            boolean spawnCat,
            int catSpawnAreaSize,
            Map<String, ItemArtwork> items,
            String startingItem,
            Map<Setting, Integer> tuning) {
        this(
                map,
                playerTexture,
                catTexture,
                spawnCat,
                catSpawnAreaSize,
                items,
                startingItem,
                tuning,
                Stats.DEFAULT,
                Stats.DEFAULT);
    }

    public GameAssets {
        items = Map.copyOf(items);
        tuning = Map.copyOf(tuning);
    }

    public Map<String, Path> mobTextures() {
        return Map.of("player", playerTexture, "cat", catTexture);
    }

    public record ItemArtwork(Path inventory, Path dropped, boolean droppable) {}

    public static GameAssets load(Path assetsRoot) {
        return load(assetsRoot, null);
    }

    public static GameAssets load(Path assetsRoot, String mapId) {
        Path root = assetsRoot.toAbsolutePath().normalize();
        var tuning = new EnumMap<Setting, Integer>(Setting.class);
        var game =
                new Config(
                        root.resolve("game.json"),
                        Set.of("map", "maps", "startMap"),
                        Map.of(
                                "cameraFollowMillis",
                                CAMERA_FOLLOW_MILLIS,
                                "cameraEasingPower",
                                CAMERA_EASING_POWER,
                                "cameraDeadzonePercent",
                                CAMERA_DEADZONE_PERCENT,
                                "cameraPaddingPercent",
                                CAMERA_PADDING_PERCENT,
                                "cameraPixelSnap",
                                CAMERA_PIXEL_SNAP,
                                "cameraViewColumns",
                                CAMERA_VIEW_COLUMNS,
                                "cameraViewRows",
                                CAMERA_VIEW_ROWS,
                                "renderFps",
                                RENDER_FPS,
                                "renderVsync",
                                RENDER_VSYNC),
                        tuning);
        var player =
                new Config(
                        root.resolve("mobs/player.json"),
                        Set.of("texture", "startingItem", "health", "xp", "level"),
                        Map.of(
                                "speed",
                                PLAYER_SPEED,
                                "acceleration",
                                PLAYER_ACCELERATION,
                                "deceleration",
                                PLAYER_DECELERATION),
                        tuning);
        var cat =
                new Config(
                        root.resolve("mobs/cat.json"),
                        Set.of("texture", "spawnAreaSize", "health", "xp", "level"),
                        Map.of("speed", CAT_SPEED),
                        tuning);
        int spawnAreaSize = cat.positiveInt("spawnAreaSize", Cat.DEFAULT_SPAWN_AREA_SIZE);
        var map = selectMap(root, game, mapId, spawnAreaSize);
        var items = loadItems(root);
        String startingItem =
                player.fields.containsKey("startingItem")
                        ? player.string("startingItem", null)
                        : null;
        if (startingItem != null && !items.containsKey(startingItem)) {
            throw player.invalid("startingItem", "unknown item '" + startingItem + "'");
        }
        tuning.putAll(map.tuning());
        return new GameAssets(
                map.path(),
                player.reference(root, "texture", "textures/mobs/cat.png"),
                cat.reference(root, "texture", "textures/mobs/cat.png"),
                map.spawnCat(),
                map.spawnAreaSize(),
                items,
                startingItem,
                tuning,
                player.mobStats(),
                cat.mobStats());
    }

    private static Map<String, ItemArtwork> loadItems(Path root) {
        Path directory = root.resolve("data/items");
        var items = new HashMap<String, ItemArtwork>();
        if (Files.notExists(directory)) {
            return items;
        }
        try (var files = Files.newDirectoryStream(directory, "*.json")) {
            for (Path file : files) {
                String name = file.getFileName().toString();
                String id = name.substring(0, name.length() - ".json".length());
                if (!id.matches("[a-z0-9][a-z0-9-]*")) {
                    throw new IllegalArgumentException(file + ": invalid item ID '" + id + "'");
                }
                var item =
                        new Config(
                                file,
                                Set.of("inventoryTexture", "droppedTexture", "droppable"),
                                Map.of(),
                                Map.of());
                items.put(
                        id,
                        new ItemArtwork(
                                item.reference(root, "inventoryTexture", null),
                                item.reference(root, "droppedTexture", null),
                                item.flag("droppable", false)));
            }
        } catch (IOException exception) {
            throw new IllegalArgumentException(
                    "Cannot read item definitions in " + directory, exception);
        }
        return items;
    }

    private record MapDefinition(
            Path path, boolean spawnCat, int spawnAreaSize, Map<Setting, Integer> tuning) {}

    private static MapDefinition selectMap(
            Path root, Config game, String mapId, int spawnAreaSize) {
        var entries = game.fields.get("maps");
        String startMap = game.string("startMap", "village");
        var maps = new LinkedHashMap<String, MapDefinition>();
        if (entries == null) {
            maps.put(
                    "village",
                    new MapDefinition(
                            game.reference(root, "map", "map/TheVillage.tmx"),
                            true,
                            spawnAreaSize,
                            Map.of()));
        } else {
            if (!entries.isObject() || entries.size == 0 || game.fields.containsKey("map")) {
                throw game.invalid(
                        "maps", "expected a nonempty map registry with no top-level map field");
            }
            for (JsonValue entry : entries) {
                String id = entry.name;
                String field = "maps." + id;
                if (!id.matches("[a-z0-9][a-z0-9-]*")) {
                    throw game.invalid(
                            field, "expected a lowercase map ID using letters, digits, or hyphens");
                }
                if (maps.containsKey(id)) {
                    throw game.invalid(field, "duplicate map ID");
                }
                var tuning = new EnumMap<Setting, Integer>(Setting.class);
                var map =
                        new Config(
                                game.location + ": " + field,
                                entry,
                                Set.of("tmx", "spawnCat", "catSpawnAreaSize"),
                                Map.of("catSpeed", CAT_SPEED),
                                tuning);
                maps.put(
                        id,
                        new MapDefinition(
                                map.reference(root, "tmx", null),
                                map.flag("spawnCat", true),
                                map.positiveInt("catSpawnAreaSize", spawnAreaSize),
                                tuning));
            }
        }
        if (!maps.containsKey(startMap)) {
            throw game.invalid(
                    "startMap", "unknown map '" + startMap + "'; available maps: " + maps.keySet());
        }
        var selected = maps.get(mapId == null ? startMap : mapId);
        if (selected == null) {
            throw new IllegalArgumentException(
                    "Unknown map '" + mapId + "'; available maps: " + maps.keySet());
        }
        return selected;
    }

    private static final class Config {
        private final String location;
        private final Map<String, JsonValue> fields = new HashMap<>();

        Config(
                Path file,
                Set<String> properties,
                Map<String, Setting> settings,
                Map<Setting, Integer> tuning) {
            this(file.toString(), read(file), properties, settings, tuning);
        }

        Config(
                String location,
                JsonValue object,
                Set<String> properties,
                Map<String, Setting> settings,
                Map<Setting, Integer> tuning) {
            this.location = location;
            if (object == null || !object.isObject()) {
                throw new IllegalArgumentException(location + ": expected an object");
            }
            for (JsonValue value : object) {
                String name = value.name;
                if (fields.putIfAbsent(name, value) != null) {
                    throw invalid(name, "duplicate field");
                }
                Setting setting = settings.get(name);
                if (setting != null) {
                    long number = integer(name, value);
                    try {
                        tuning.put(setting, setting.validate(number));
                    } catch (IllegalArgumentException exception) {
                        throw invalid(name, exception.getMessage());
                    }
                } else if (!properties.contains(name)) {
                    throw invalid(name, "unknown field");
                }
            }
        }

        private static JsonValue read(Path file) {
            if (Files.notExists(file)) {
                return new JsonValue(JsonValue.ValueType.object);
            }
            try (var reader = Files.newBufferedReader(file)) {
                return new JsonReader().parse(reader);
            } catch (IOException | SerializationException exception) {
                throw new IllegalArgumentException(file + ": " + exception.getMessage(), exception);
            }
        }

        String string(String field, String fallback) {
            JsonValue value = fields.get(field);
            if (value == null && fallback == null) {
                throw invalid(field, "required field");
            }
            if (value != null && (!value.isString() || value.asString().isBlank())) {
                throw invalid(field, "expected a nonempty string");
            }
            return value == null ? fallback : value.asString();
        }

        boolean flag(String field, boolean fallback) {
            JsonValue value = fields.get(field);
            if (value != null && !value.isBoolean()) {
                throw invalid(field, "expected true or false");
            }
            return value == null ? fallback : value.asBoolean();
        }

        Path reference(Path root, String field, String fallback) {
            String path = string(field, fallback);
            Path relative;
            try {
                relative = Path.of(path);
            } catch (InvalidPathException exception) {
                throw invalid(field, "invalid path");
            }
            Path resolved = root.resolve(relative).normalize();
            if (relative.isAbsolute() || !resolved.startsWith(root)) {
                throw invalid(field, "expected a relative path inside assets");
            }
            if (!Files.isRegularFile(resolved) || !Files.isReadable(resolved)) {
                throw invalid(field, "expected a readable file at " + resolved);
            }
            return resolved;
        }

        Stats mobStats() {
            return new Stats(
                    boundedInt("health", Stats.DEFAULT.health(), 0),
                    boundedInt("xp", Stats.DEFAULT.xp(), 0),
                    positiveInt("level", Stats.DEFAULT.level()));
        }

        int positiveInt(String field, int fallback) {
            return boundedInt(field, fallback, 1);
        }

        private int boundedInt(String field, int fallback, int minimum) {
            JsonValue value = fields.get(field);
            if (value == null) {
                return fallback;
            }
            long number = integer(field, value);
            if (number < minimum || number > Integer.MAX_VALUE) {
                throw invalid(
                        field, "expected an integer from " + minimum + " to " + Integer.MAX_VALUE);
            }
            return (int) number;
        }

        private long integer(String field, JsonValue value) {
            if (!value.isLong()) {
                throw invalid(field, "expected an integer");
            }
            return value.asLong();
        }

        private IllegalArgumentException invalid(String field, String message) {
            return new IllegalArgumentException(location + ": " + field + ": " + message);
        }
    }
}
