package org.AngelosAura.app.game.content;

import static org.AngelosAura.app.GameTuning.Setting.*;

import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import com.badlogic.gdx.utils.SerializationException;
import com.badlogic.gdx.utils.XmlReader;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.AngelosAura.app.GameTuning.Setting;
import org.AngelosAura.app.game.MapTeleport;
import org.AngelosAura.app.game.Mob.Stats;
import org.AngelosAura.app.game.TileCollisions.Hitbox;
import org.AngelosAura.app.game.mob.Cat;

public record GameAssets(
        String mapId,
        Map<String, MapDefinition> maps,
        Path playerTexture,
        Path catTexture,
        Map<String, ItemArtwork> items,
        String startingItem,
        Map<Setting, Integer> baseTuning,
        Stats playerStats,
        Stats catStats,
        List<Hitbox> playerHitboxes,
        List<Hitbox> catHitboxes,
        Map<String, List<TextureFrame>> mobAnimations) {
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
                "village",
                Map.of(
                        "village",
                        new MapDefinition(
                                map, spawnCat, catSpawnAreaSize, Map.of(), List.of(), null)),
                playerTexture,
                catTexture,
                items,
                startingItem,
                tuning,
                Stats.DEFAULT,
                Stats.DEFAULT,
                List.of(),
                List.of(),
                Map.of());
    }

    public GameAssets {
        maps = Collections.unmodifiableMap(new LinkedHashMap<>(maps));
        items = Map.copyOf(items);
        baseTuning = Map.copyOf(baseTuning);
        playerHitboxes = List.copyOf(playerHitboxes);
        catHitboxes = List.copyOf(catHitboxes);
        mobAnimations = Map.copyOf(mobAnimations);
    }

    public GameAssets forMap(String id) {
        if (!maps.containsKey(id)) {
            throw new IllegalArgumentException(
                    "Unknown map '" + id + "'; available maps: " + maps.keySet());
        }
        return new GameAssets(
                id,
                maps,
                playerTexture,
                catTexture,
                items,
                startingItem,
                baseTuning,
                playerStats,
                catStats,
                playerHitboxes,
                catHitboxes,
                mobAnimations);
    }

    public Path map() {
        return maps.get(mapId).path();
    }

    public boolean spawnCat() {
        return maps.get(mapId).spawnCat();
    }

    public int catSpawnAreaSize() {
        return maps.get(mapId).spawnAreaSize();
    }

    public List<MapTeleport> teleports() {
        return maps.get(mapId).teleports();
    }

    public Map<Setting, Integer> tuning() {
        var tuning = new EnumMap<Setting, Integer>(Setting.class);
        tuning.putAll(baseTuning);
        tuning.putAll(maps.get(mapId).tuning());
        return Map.copyOf(tuning);
    }

    public Map<String, Path> mobTextures() {
        var skeleton = skeletonSpawn();
        return skeleton == null
                ? Map.of("player", playerTexture, "cat", catTexture)
                : Map.of(
                        "player", playerTexture, "cat", catTexture, "skeleton", skeleton.texture());
    }

    public SkeletonSpawn skeletonSpawn() {
        return maps.get(mapId).skeleton();
    }

    public record SkeletonSpawn(MapTeleport.Tile tile, Path texture) {}

    public record ItemArtwork(Path inventory, Path dropped, boolean droppable) {}

    public record TextureFrame(Path image, int durationMillis) {
        public TextureFrame {
            if (durationMillis <= 0) {
                throw new IllegalArgumentException("Animation frame duration must be positive");
            }
        }
    }

    private record MobArtwork(Path texture, List<Hitbox> hitboxes, List<TextureFrame> animation) {}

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
                        Set.of(
                                "texture",
                                "tileset",
                                "tileId",
                                "startingItem",
                                "health",
                                "xp",
                                "level"),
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
                        Set.of(
                                "texture",
                                "tileset",
                                "tileId",
                                "spawnAreaSize",
                                "health",
                                "xp",
                                "level"),
                        Map.of("speed", CAT_SPEED),
                        tuning);
        int spawnAreaSize = cat.positiveInt("spawnAreaSize", Cat.DEFAULT_SPAWN_AREA_SIZE);
        var maps = loadMaps(root, game, spawnAreaSize);
        String startMap = game.string("startMap", "village");
        if (!maps.containsKey(startMap)) {
            throw game.invalid(
                    "startMap", "unknown map '" + startMap + "'; available maps: " + maps.keySet());
        }
        String selectedMap = mapId == null ? startMap : mapId;
        if (!maps.containsKey(selectedMap)) {
            throw new IllegalArgumentException(
                    "Unknown map '" + selectedMap + "'; available maps: " + maps.keySet());
        }
        var items = loadItems(root);
        String startingItem =
                player.fields.containsKey("startingItem")
                        ? player.string("startingItem", null)
                        : null;
        if (startingItem != null && !items.containsKey(startingItem)) {
            throw player.invalid("startingItem", "unknown item '" + startingItem + "'");
        }
        var playerArtwork = loadMobArtwork(root, player);
        var catArtwork = loadMobArtwork(root, cat);
        return new GameAssets(
                selectedMap,
                maps,
                playerArtwork.texture(),
                catArtwork.texture(),
                items,
                startingItem,
                tuning,
                player.mobStats(),
                cat.mobStats(),
                playerArtwork.hitboxes(),
                catArtwork.hitboxes(),
                Map.of("player", playerArtwork.animation(), "cat", catArtwork.animation()));
    }

    private static MobArtwork loadMobArtwork(Path root, Config mob) {
        if (!mob.fields.containsKey("tileset")) {
            if (mob.fields.containsKey("tileId")) {
                throw mob.invalid("tileId", "requires a tileset");
            }
            return new MobArtwork(
                    mob.reference(root, "texture", "textures/mobs/cat.png"), List.of(), List.of());
        }
        if (mob.fields.containsKey("texture")) {
            throw mob.invalid("tileset", "choose either a tileset tile or a texture");
        }
        Path tilesetPath = mob.reference(root, "tileset", null);
        int tileId = mob.boundedInt("tileId", -1, 0);
        if (tileId < 0) {
            throw mob.invalid("tileId", "required with a tileset");
        }
        try {
            var tileset = new XmlReader().parse(new FileHandle(tilesetPath.toFile()));
            for (var tile : tileset.getChildrenByName("tile")) {
                if (tile.getIntAttribute("id", -1) == tileId) {
                    var image = tile.getChildByName("image");
                    if (image == null) {
                        throw mob.invalid("tileset", "expected a Collection of Images tile");
                    }
                    var texture =
                            mob.assetPath(
                                    root,
                                    tilesetPath.getParent(),
                                    "tileset",
                                    image.getAttribute("source"));
                    return new MobArtwork(
                            texture,
                            loadHitboxes(tile, image),
                            loadMobAnimation(root, mob, tilesetPath, tileset, tile));
                }
            }
        } catch (RuntimeException exception) {
            throw new IllegalArgumentException(
                    mob.location + ": " + tilesetPath + ": " + exception.getMessage(), exception);
        }
        throw mob.invalid("tileId", "tile " + tileId + " is missing from " + tilesetPath);
    }

    private static List<TextureFrame> loadMobAnimation(
            Path root,
            Config mob,
            Path tilesetPath,
            XmlReader.Element tileset,
            XmlReader.Element tile) {
        var animation = tile.getChildByName("animation");
        if (animation == null) {
            return List.of();
        }
        var images = new HashMap<Integer, XmlReader.Element>();
        for (var entry : tileset.getChildrenByName("tile")) {
            images.put(entry.getIntAttribute("id"), entry.getChildByName("image"));
        }
        var frames = new ArrayList<TextureFrame>();
        for (var frame : animation.getChildrenByName("frame")) {
            int id = frame.getIntAttribute("tileid");
            var image = images.get(id);
            if (image == null) {
                throw mob.invalid("tileset", "animation tile " + id + " has no image");
            }
            var path =
                    mob.assetPath(
                            root, tilesetPath.getParent(), "tileset", image.getAttribute("source"));
            frames.add(new TextureFrame(path, frame.getIntAttribute("duration")));
        }
        if (frames.isEmpty()) {
            throw mob.invalid("tileset", "animation has no frames");
        }
        return List.copyOf(frames);
    }

    private static List<Hitbox> loadHitboxes(XmlReader.Element tile, XmlReader.Element image) {
        var group = tile.getChildByName("objectgroup");
        if (group == null) {
            return List.of();
        }
        float imageWidth = image.getIntAttribute("width", 0);
        float imageHeight = image.getIntAttribute("height", 0);
        var hitboxes = new ArrayList<Hitbox>();
        for (var object : group.getChildrenByName("object")) {
            float x = object.getFloatAttribute("x", 0f);
            float y = object.getFloatAttribute("y", 0f);
            float width = object.getFloatAttribute("width", 0f);
            float height = object.getFloatAttribute("height", 0f);
            if (object.getFloatAttribute("rotation", 0f) != 0f
                    || object.hasAttribute("gid")
                    || object.getChildByName("ellipse") != null
                    || object.getChildByName("polygon") != null
                    || object.getChildByName("polyline") != null
                    || object.getChildByName("point") != null
                    || object.getChildByName("text") != null
                    || !(imageWidth > 0
                            && imageHeight > 0
                            && width > 0
                            && height > 0
                            && Float.isFinite(x)
                            && Float.isFinite(y)
                            && Float.isFinite(x + width)
                            && Float.isFinite(y + height))) {
                throw new IllegalArgumentException(
                        "expected an unrotated rectangle with finite coordinates and positive dimensions"
                                + " on a tile with image dimensions");
            }
            // Tiled measures from the top-left. Rendering uses the bottom-left and a fixed width.
            hitboxes.add(
                    new Hitbox(
                            x / imageWidth,
                            (imageHeight - y - height) / imageWidth,
                            (x + width) / imageWidth,
                            (imageHeight - y) / imageWidth));
        }
        return hitboxes;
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

    public record MapDefinition(
            Path path,
            boolean spawnCat,
            int spawnAreaSize,
            Map<Setting, Integer> tuning,
            List<MapTeleport> teleports,
            SkeletonSpawn skeleton) {
        public MapDefinition {
            tuning = Map.copyOf(tuning);
            teleports = List.copyOf(teleports);
        }
    }

    private static Map<String, MapDefinition> loadMaps(Path root, Config game, int spawnAreaSize) {
        var entries = game.fields.get("maps");
        var maps = new LinkedHashMap<String, MapDefinition>();
        if (entries == null) {
            maps.put(
                    "village",
                    new MapDefinition(
                            game.reference(root, "map", "map/TheVillage.tmx"),
                            true,
                            spawnAreaSize,
                            Map.of(),
                            List.of(),
                            null));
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
                                Set.of("tmx", "spawnCat", "catSpawnAreaSize", "config"),
                                Map.of("catSpeed", CAT_SPEED),
                                tuning);
                var config =
                        map.fields.containsKey("config")
                                ? map.reference(root, "config", null)
                                : null;
                var details =
                        config == null
                                ? null
                                : new Config(
                                        config,
                                        Set.of("teleports", "skeleton"),
                                        Map.of(),
                                        Map.of());
                var skeleton = details == null ? null : loadSkeleton(root, details);
                var tmx = map.reference(root, "tmx", null);
                if (skeleton != null) {
                    validateTile(tmx, skeleton.tile());
                }
                maps.put(
                        id,
                        new MapDefinition(
                                tmx,
                                map.flag("spawnCat", true),
                                map.positiveInt("catSpawnAreaSize", spawnAreaSize),
                                tuning,
                                details == null ? List.of() : loadTeleports(details),
                                skeleton));
            }
        }
        for (var entry : maps.entrySet()) {
            var source = entry.getValue();
            for (var teleport : source.teleports()) {
                var target = maps.get(teleport.targetMap());
                if (target == null) {
                    throw game.invalid(
                            "maps." + entry.getKey(),
                            "teleport at "
                                    + teleport.tile()
                                    + " references unknown map '"
                                    + teleport.targetMap()
                                    + "'");
                }
                validateTile(source.path(), teleport.tile());
                validateTile(target.path(), teleport.arrival());
            }
        }
        return maps;
    }

    private static SkeletonSpawn loadSkeleton(Path root, Config map) {
        var entry = map.fields.get("skeleton");
        if (entry == null) {
            return null;
        }
        var config =
                new Config(
                        map.location + ": skeleton",
                        entry,
                        Set.of("x", "y", "texture"),
                        Map.of(),
                        Map.of());
        return new SkeletonSpawn(
                new MapTeleport.Tile(config.coordinate("x"), config.coordinate("y")),
                config.reference(root, "texture", null));
    }

    private static List<MapTeleport> loadTeleports(Config map) {
        var entries = map.fields.get("teleports");
        if (entries == null) {
            return List.of();
        }
        if (!entries.isArray()) {
            throw map.invalid("teleports", "expected an array");
        }
        var teleports = new LinkedHashMap<MapTeleport.Tile, MapTeleport>();
        for (var entry : entries) {
            var config =
                    new Config(
                            map.location + ": teleports[" + teleports.size() + "]",
                            entry,
                            Set.of("x", "y", "targetMap", "targetX", "targetY"),
                            Map.of(),
                            Map.of());
            var tile = new MapTeleport.Tile(config.coordinate("x"), config.coordinate("y"));
            var arrival =
                    new MapTeleport.Tile(
                            config.coordinate("targetX"), config.coordinate("targetY"));
            if (teleports.putIfAbsent(
                            tile, new MapTeleport(tile, config.string("targetMap", null), arrival))
                    != null) {
                throw map.invalid("teleports", "duplicate source tile " + tile);
            }
        }
        return List.copyOf(teleports.values());
    }

    private static void validateTile(Path path, MapTeleport.Tile tile) {
        var map = new XmlReader().parse(new FileHandle(path.toFile()));
        if (tile.x() >= map.getIntAttribute("width", 0)
                || tile.y() >= map.getIntAttribute("height", 0)) {
            throw new IllegalArgumentException(path + ": tile " + tile + " is outside the map");
        }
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
            return assetPath(root, root, field, string(field, fallback));
        }

        Path assetPath(Path root, Path base, String field, String path) {
            Path relative;
            try {
                relative = Path.of(path);
            } catch (InvalidPathException exception) {
                throw invalid(field, "invalid path");
            }
            Path resolved = base.resolve(relative).normalize();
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

        int coordinate(String field) {
            if (!fields.containsKey(field)) {
                throw invalid(field, "required field");
            }
            return boundedInt(field, -1, 0);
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
