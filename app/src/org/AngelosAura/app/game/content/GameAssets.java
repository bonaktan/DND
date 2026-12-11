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
import java.util.Random;
import java.util.Set;
import org.AngelosAura.app.GameTuning.Setting;
import org.AngelosAura.app.game.MapTeleport;
import org.AngelosAura.app.game.Mob.Stats;
import org.AngelosAura.app.game.Mob.Waypoint;
import org.AngelosAura.app.game.TileCollisions.Hitbox;
import org.AngelosAura.app.game.mob.Cat;
import org.AngelosAura.app.game.mob.Player.Animation;

/**
 * Holds validated content for the selected map.
 *
 * <p>An insertion-ordered hash map indexes maps by ID so unknown-map errors preserve authored order. Separate registries index items, settings, and
 * animation paths.
 *
 * <p>Time: O(1) average and O(n) worst-case map lookup for n registered maps.<br>
 * Space: O(n) for the map registry, plus the other registries and lists.
 */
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
        Map<String, List<TextureFrame>> mobAnimations,
        Map<String, Path> playerAnimationTextures) {
    /**
     * Builds a single-map asset selection with the supplied textures, items, and tuning.
     *
     * <p>Time: O(n) average and O(n^2) worst-case bound to copy n items and settings.<br>
     * Space: O(n) average and worst case for the copies.
     */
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
                Map.of("village", new MapDefinition(map, spawnCat, catSpawnAreaSize, Map.of(), List.of(), null, List.of(), null)),
                playerTexture,
                catTexture,
                items,
                startingItem,
                tuning,
                Stats.DEFAULT,
                Stats.DEFAULT,
                List.of(),
                List.of(),
                Map.of(),
                Map.of());
    }

    /**
     * Snapshots the asset registries and hitbox lists.
     *
     * <p>An insertion-ordered hash map preserves authored map order. Immutable maps and lists hold the other data.
     *
     * <p>Time: O(n) average and O(n^2) worst-case copying bound for n entries if hash keys collide. <br>
     * Space: O(n) for the snapshots.
     */
    public GameAssets {
        maps = Collections.unmodifiableMap(new LinkedHashMap<>(maps));
        items = Map.copyOf(items);
        baseTuning = Map.copyOf(baseTuning);
        playerHitboxes = List.copyOf(playerHitboxes);
        catHitboxes = List.copyOf(catHitboxes);
        mobAnimations = Map.copyOf(mobAnimations);
        playerAnimationTextures = Map.copyOf(playerAnimationTextures);
    }

    /**
     * Selects an authored map or a generated section of a registered maze.
     *
     * <p>Looks up the ID in the insertion-ordered hash map and creates a new asset record with that selection. The ordered registry supplies valid
     * IDs for errors.
     *
     * <p>Time: O(n + d) average and O(n^2 + d) worst case for copying n entries and validating d ID characters.<br>
     * Space: O(n + d) for the copied collections and map root lookup.
     */
    public GameAssets forMap(String id) {
        if (findMap(maps, id) == null) {
            throw new IllegalArgumentException("Unknown map '" + id + "'; available maps: " + maps.keySet());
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
                mobAnimations,
                playerAnimationTextures);
    }

    /** Returns the selected map's TMX path, or {@code null} for a generated maze. */
    public Path map() {
        return selectedMap().path();
    }

    /**
     * Resolves a map ID, sharing the registered maze root definition across its generated sections.
     *
     * <p>Validates the suffix one character at a time, allowing only left and right branches of a generated map.
     *
     * <p>Time: O(d) average and O(d + n) worst case for d ID characters and n registered maps.<br>
     * Space: O(d) average and worst case for the extracted root ID.
     */
    private static MapDefinition findMap(Map<String, MapDefinition> maps, String id) {
        if (id == null) {
            return null;
        }
        int separator = id.indexOf('/');
        if (separator < 0) {
            return maps.get(id);
        }
        var root = maps.get(id.substring(0, separator));
        if (root == null || root.mazePuzzle() == null || separator == id.length() - 1) {
            return null;
        }
        return root.mazePuzzle().section(id.substring(separator + 1)) == null ? null : root;
    }

    /**
     * Resolves the current section of the generated puzzle, or returns null for an authored map.
     *
     * <p>Time: O(d) average and O(d + n) worst case for d address characters and n registered maps.<br>
     * Space: O(d) for the address suffix and O(1) traversal state.
     */
    public TreeMazePuzzle.Section mazeSection() {
        return mazeSection(selectedMap(), mapId);
    }

    /**
     * Resolves a generated section against its registered puzzle.
     *
     * <p>Time: O(d) average and worst case for d address characters.<br>
     * Space: O(d) average and worst case for the address suffix.
     */
    private static TreeMazePuzzle.Section mazeSection(MapDefinition definition, String id) {
        var puzzle = definition.mazePuzzle();
        int separator = id.indexOf('/');
        return puzzle == null ? null : puzzle.section(separator < 0 ? "" : id.substring(separator + 1));
    }

    /**
     * Retrieves the already validated selection's map or maze root definition.
     *
     * <p>Time: O(d) average and O(d + n) worst case for d ID characters and n registered maps.<br>
     * Space: O(d) average and worst case for the maze root substring.
     */
    private MapDefinition selectedMap() {
        int separator = mapId.indexOf('/');
        return maps.get(separator < 0 ? mapId : mapId.substring(0, separator));
    }

    /**
     * Returns the selected map's default player spawn position, or {@code null} when omitted.
     *
     * <p>Time: O(d) average and O(d + n) worst case for d ID characters and n registered maps.<br>
     * Space: O(d) average and worst case for the maze root lookup.
     */
    public PlayerSpawn playerSpawn() {
        return selectedMap().playerSpawn();
    }

    /**
     * Holds the player's starting position in tile units.
     *
     * <p>Time: O(1) average and worst case for construction and field access.<br>
     * Space: O(1) average and worst case for two coordinates.
     */
    public record PlayerSpawn(float x, float y) {}

    /** Reports whether the selected map enables cat spawning. */
    public boolean spawnCat() {
        return selectedMap().spawnCat();
    }

    /** Returns the selected map's cat spawn-window size in tiles. */
    public int catSpawnAreaSize() {
        return selectedMap().spawnAreaSize();
    }

    /**
     * Returns the selected map's immutable cat patrol loops in spawn order.
     *
     * <p>Time: O(d) average and O(d + n) worst case for d ID characters and n registered maps.<br>
     * Space: O(d) average and worst case for the maze root lookup.
     */
    public List<List<Waypoint>> catPatrols() {
        return selectedMap().catPatrols();
    }

    /**
     * Returns the authored triggers or constructs the selected maze section's exits.
     *
     * <p>Time: O(d) average and O(d + n) worst case for d ID characters and n registered maps.<br>
     * Space: O(d) average and worst case for the maze root lookup and generated destination IDs.
     */
    public List<MapTeleport> teleports() {
        var selected = selectedMap();
        var section = mazeSection(selected, mapId);
        return section == null ? selected.teleports() : section.layout().teleports(mapId);
    }

    /**
     * Returns the selected map's effective authored tuning.
     *
     * <p>Copies base tuning into an array-backed EnumMap, applies map values by enum key, and freezes the result.
     *
     * <p>Time: O(n + d) average and O(n^2 + d + m) worst case for n settings, d ID characters, and m registered maps.<br>
     * Space: O(n + d) for the merged settings and map lookup.
     */
    public Map<Setting, Integer> tuning() {
        var tuning = new EnumMap<Setting, Integer>(Setting.class);
        tuning.putAll(baseTuning);
        tuning.putAll(selectedMap().tuning());
        return Map.copyOf(tuning);
    }

    /**
     * Returns the selected map's mob artwork paths by texture key.
     *
     * <p>Starts with the optional directional player artwork, then adds the base player and cat artwork and the map's skeleton artwork if present.
     *
     * <p>Time: O(1) average and worst case for up to ten entries, plus map registry lookup.<br>
     * Space: O(1) for the returned map.
     */
    public Map<String, Path> mobTextures() {
        var textures = new HashMap<>(playerAnimationTextures);
        textures.put("player", playerTexture);
        textures.put("cat", catTexture);
        var definition = selectedMap();
        if (definition.mazeSkeletonTexture() != null) {
            textures.put("skeleton", definition.mazeSkeletonTexture());
        } else if (definition.skeleton() != null) {
            textures.put("skeleton", definition.skeleton().texture());
        }
        return Map.copyOf(textures);
    }

    /** Returns the selected map's skeleton definition, or {@code null} when absent. */
    public SkeletonSpawn skeletonSpawn() {
        return selectedMap().skeleton();
    }

    /**
     * Returns the authored skeleton position or the depth-dependent encounter for a wrong maze branch.
     *
     * <p>Time: O(d) average and O(d + n) worst case for d address characters and n registered maps.<br>
     * Space: O(d) for the map lookup and O(1) for the position list with a fixed encounter limit.
     */
    public List<MapTeleport.Tile> skeletonPositions() {
        var definition = selectedMap();
        if (definition.mazeSkeletonTexture() != null) {
            var section = mazeSection(definition, mapId);
            return section.onSearchPath() ? List.of() : section.layout().hostilePositions(section.depth());
        }
        return definition.skeleton() == null ? List.of() : List.of(definition.skeleton().tile());
    }

    /** Associates a skeleton spawn tile with its sprite sheet. */
    public record SkeletonSpawn(MapTeleport.Tile tile, Path texture) {}

    /** Holds the two artwork paths and the world-drop permission for an item ID. */
    public record ItemArtwork(Path inventory, Path dropped, boolean droppable) {}

    /** Holds an authored animation image and its playback duration. */
    public record TextureFrame(Path image, int durationMillis) {
        /** Rejects a duration that would prevent an animation frame from occupying time. */
        public TextureFrame {
            if (durationMillis <= 0) {
                throw new IllegalArgumentException("Animation frame duration must be positive");
            }
        }
    }

    /** Groups a mob's base sprite, collision hitboxes, and optional animations. */
    private record MobArtwork(Path texture, List<Hitbox> hitboxes, List<TextureFrame> animation, Map<String, Path> directionalTextures) {}

    /** Loads and validates content using the configured starting map. */
    public static GameAssets load(Path assetsRoot) {
        return load(assetsRoot, null);
    }

    /**
     * Loads and validates assets for the requested or default map.
     *
     * <p>Parses game and actor definitions, builds map and item registries, validates references, and resolves artwork, hitboxes, and tuning. Counts
     * repeated reads of a TMX for tile validation separately.
     *
     * <p>Time: O(n) average and O(n^2) worst-case hash bound for n input characters, fields, and entries actually processed, excluding filesystem
     * latency.<br>
     * Space: O(n) upper bound for parsed data and returned definitions.
     */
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
                        Set.of("texture", "tileset", "tileId", "startingItem", "health", "xp", "level"),
                        Map.of("speed", PLAYER_SPEED, "acceleration", PLAYER_ACCELERATION, "deceleration", PLAYER_DECELERATION),
                        tuning);
        var cat =
                new Config(
                        root.resolve("mobs/cat.json"),
                        Set.of("texture", "tileset", "tileId", "spawnAreaSize", "health", "xp", "level"),
                        Map.of("speed", CAT_SPEED),
                        tuning);
        int spawnAreaSize = cat.positiveInt("spawnAreaSize", Cat.DEFAULT_SPAWN_AREA_SIZE);
        var maps = loadMaps(root, game, spawnAreaSize);
        String startMap = game.string("startMap", "village");
        if (findMap(maps, startMap) == null) {
            throw game.invalid("startMap", "unknown map '" + startMap + "'; available maps: " + maps.keySet());
        }
        String selectedMap = mapId == null ? startMap : mapId;
        if (findMap(maps, selectedMap) == null) {
            throw new IllegalArgumentException("Unknown map '" + selectedMap + "'; available maps: " + maps.keySet());
        }
        var items = loadItems(root);
        String startingItem = player.fields.containsKey("startingItem") ? player.string("startingItem", null) : null;
        if (startingItem != null && !items.containsKey(startingItem)) {
            throw player.invalid("startingItem", "unknown item '" + startingItem + "'");
        }
        var playerArtwork = loadMobArtwork(root, player, true);
        var catArtwork = loadMobArtwork(root, cat, false);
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
                Map.of("player", playerArtwork.animation(), "cat", catArtwork.animation()),
                playerArtwork.directionalTextures());
    }

    /**
     * Loads the sprite image and associated metadata for a mob.
     *
     * <p>Uses a direct texture when configured, or indexes the parsed TSX tiles by ID before resolving hitboxes and animations.
     *
     * <p>Time: O(n) average and O(n^2) worst-case hash bound for n tiles, plus XML parsing and metadata work.<br>
     * Space: O(n) for the collected tile elements, plus the parsed tree and output.
     */
    private static MobArtwork loadMobArtwork(Path root, Config mob, boolean player) {
        if (!mob.fields.containsKey("tileset")) {
            if (mob.fields.containsKey("tileId")) {
                throw mob.invalid("tileId", "requires a tileset");
            }
            return new MobArtwork(mob.reference(root, "texture", "textures/mobs/cat.png"), List.of(), List.of(), Map.of());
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
            var tiles = new HashMap<Integer, XmlReader.Element>();
            for (var entry : tileset.getChildrenByName("tile")) {
                tiles.putIfAbsent(entry.getIntAttribute("id", -1), entry);
            }
            var tile = tiles.get(tileId);
            if (tile != null) {
                var image = tile.getChildByName("image");
                if (image == null) {
                    throw mob.invalid("tileset", "expected a Collection of Images tile");
                }
                var texture = mob.assetPath(root, tilesetPath.getParent(), "tileset", image.getAttribute("source"));
                var directional = player ? loadPlayerAnimationTextures(root, mob, tilesetPath, tiles, tile) : Map.<String, Path>of();
                return new MobArtwork(texture, loadHitboxes(tile, image), loadMobAnimation(root, mob, tilesetPath, tiles, tile), directional);
            }
        } catch (RuntimeException exception) {
            throw new IllegalArgumentException(mob.location + ": " + tilesetPath + ": " + exception.getMessage(), exception);
        }
        throw mob.invalid("tileId", "tile " + tileId + " is missing from " + tilesetPath);
    }

    /**
     * Resolves optional directional artwork references from the player's base tile properties.
     *
     * <p>Looks up each recognized direction's image by tile ID in the shared tile index.
     *
     * <p>Time: O(p) average and O(p + n) worst case for p properties and n indexed tiles, excluding filesystem checks.<br>
     * Space: O(p) for the property scan and O(1) for up to seven resolved paths.
     */
    private static Map<String, Path> loadPlayerAnimationTextures(
            Path root, Config mob, Path tilesetPath, Map<Integer, XmlReader.Element> tiles, XmlReader.Element baseTile) {
        var properties = baseTile.getChildByName("properties");
        if (properties == null) {
            return Map.of();
        }
        var entries = properties.getChildrenByName("property");
        var textures = new HashMap<String, Path>();
        for (var animation : Animation.values()) {
            if (animation == Animation.IDLE) {
                continue;
            }
            String key = animation.textureId();
            for (var property : entries) {
                if (key.equals(property.getAttribute("name", ""))) {
                    int id = property.getIntAttribute("value");
                    var tile = tiles.get(id);
                    var image = tile == null ? null : tile.getChildByName("image");
                    if (image == null) {
                        throw mob.invalid("tileset", key + " tile " + id + " has no image");
                    }
                    textures.put(key, mob.assetPath(root, tilesetPath.getParent(), "tileset", image.getAttribute("source")));
                    break;
                }
            }
        }
        return textures;
    }

    /**
     * Resolves a mob's authored animation frames in playback order.
     *
     * <p>Uses the shared tile index to build an ordered frame list in one pass over the frame references.
     *
     * <p>Time: O(f) average and O(fn) worst-case hash bound for f frames and n indexed tiles.<br>
     * Space: O(f) for the frame list.
     */
    private static List<TextureFrame> loadMobAnimation(
            Path root, Config mob, Path tilesetPath, Map<Integer, XmlReader.Element> tiles, XmlReader.Element tile) {
        var animation = tile.getChildByName("animation");
        if (animation == null) {
            return List.of();
        }
        var frames = new ArrayList<TextureFrame>();
        for (var frame : animation.getChildrenByName("frame")) {
            int id = frame.getIntAttribute("tileid");
            var frameTile = tiles.get(id);
            var image = frameTile == null ? null : frameTile.getChildByName("image");
            if (image == null) {
                throw mob.invalid("tileset", "animation tile " + id + " has no image");
            }
            var path = mob.assetPath(root, tilesetPath.getParent(), "tileset", image.getAttribute("source"));
            frames.add(new TextureFrame(path, frame.getIntAttribute("duration")));
        }
        if (frames.isEmpty()) {
            throw mob.invalid("tileset", "animation has no frames");
        }
        return List.copyOf(frames);
    }

    /**
     * Loads usable sprite hitboxes from the authored tile.
     *
     * <p>Scans the tile objects into an ordered list, accepting unrotated rectangles and converting them to bottom-left coordinates measured in
     * sprite widths.
     *
     * <p>Time: O(n) average and worst case for n tile objects after XML parsing.<br>
     * Space: O(n) for the hitbox list.
     */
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
                        "expected an unrotated rectangle with finite coordinates and positive dimensions" + " on a tile with image dimensions");
            }
            // Tiled measures from the top-left. Rendering uses the bottom-left and a fixed width.
            hitboxes.add(
                    new Hitbox(x / imageWidth, (imageHeight - y - height) / imageWidth, (x + width) / imageWidth, (imageHeight - y) / imageWidth));
        }
        return hitboxes;
    }

    /**
     * Builds the item registry from individual definition files.
     *
     * <p>Uses filename stems as hash keys and validates both artwork paths and the drop permission before adding each record.
     *
     * <p>Time: O(n) average and O(n^2) worst-case hash bound for n items and fields combined, plus file reads and path operations.<br>
     * Space: O(n) for the registry and validation data.
     */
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
                var item = new Config(file, Set.of("inventoryTexture", "droppedTexture", "droppable"), Map.of(), Map.of());
                items.put(
                        id,
                        new ItemArtwork(
                                item.reference(root, "inventoryTexture", null),
                                item.reference(root, "droppedTexture", null),
                                item.flag("droppable", false)));
            }
        } catch (IOException exception) {
            throw new IllegalArgumentException("Cannot read item definitions in " + directory, exception);
        }
        return items;
    }

    /**
     * Holds a map's spawn, mobs, tuning, transitions, and TMX path, which is absent for a generated maze.
     *
     * <p>Time: O(1) average and worst case for field access.<br>
     * Space: O(n) average and worst case for n authored settings, triggers, and patrol checkpoints.
     */
    public record MapDefinition(
            Path path,
            boolean spawnCat,
            int spawnAreaSize,
            Map<Setting, Integer> tuning,
            List<MapTeleport> teleports,
            SkeletonSpawn skeleton,
            List<List<Waypoint>> catPatrols,
            PlayerSpawn playerSpawn,
            Path mazeSkeletonTexture,
            TreeMazePuzzle mazePuzzle) {
        /** Creates an authored map definition with no generated encounter artwork. */
        public MapDefinition(
                Path path,
                boolean spawnCat,
                int spawnAreaSize,
                Map<Setting, Integer> tuning,
                List<MapTeleport> teleports,
                SkeletonSpawn skeleton,
                List<List<Waypoint>> catPatrols,
                PlayerSpawn playerSpawn) {
            this(path, spawnCat, spawnAreaSize, tuning, teleports, skeleton, catPatrols, playerSpawn, null, null);
        }

        /**
         * Snapshots a map definition's tuning, teleports, and cat patrols.
         *
         * <p>Uses an immutable map for tuning and immutable lists to retain trigger and checkpoint order.
         *
         * <p>Time: O(n) average and O(n^2) worst-case hash bound for copying n entries.<br>
         * Space: O(n) for the copies.
         */
        public MapDefinition {
            tuning = Map.copyOf(tuning);
            teleports = List.copyOf(teleports);
            catPatrols = catPatrols.stream().map(List::copyOf).toList();
        }
    }

    /**
     * Builds the map registry and validates spawn, transition, and patrol coordinates.
     *
     * <p>Loads each definition into an insertion-ordered hash map, then walks each teleport list, resolves its target by ID, and checks both tiles
     * against the relevant TMX dimensions or generated maze floor. Checks the optional player spawn against authored bounds and loads ordered cat
     * patrols from the map config.
     *
     * <p>Time: O(n) average and O(n^2) worst-case hash bound for n map, teleport, and checkpoint definitions. Config reads and TMX parsing add their
     * own costs. <br>
     * Space: O(n) for the registry, triggers, and checkpoints, plus XML and config parsing storage.
     */
    private static Map<String, MapDefinition> loadMaps(Path root, Config game, int spawnAreaSize) {
        var entries = game.fields.get("maps");
        var maps = new LinkedHashMap<String, MapDefinition>();
        if (entries == null) {
            maps.put(
                    "village",
                    new MapDefinition(
                            game.reference(root, "map", "map/TheVillage.tmx"), true, spawnAreaSize, Map.of(), List.of(), null, List.of(), null));
        } else {
            if (!entries.isObject() || entries.size == 0 || game.fields.containsKey("map")) {
                throw game.invalid("maps", "expected a nonempty map registry with no top-level map field");
            }
            for (JsonValue entry : entries) {
                String id = entry.name;
                String field = "maps." + id;
                if (!id.matches("[a-z0-9][a-z0-9-]*")) {
                    throw game.invalid(field, "expected a lowercase map ID using letters, digits, or hyphens");
                }
                if (maps.containsKey(id)) {
                    throw game.invalid(field, "duplicate map ID");
                }
                var tuning = new EnumMap<Setting, Integer>(Setting.class);
                var map =
                        new Config(
                                game.location + ": " + field,
                                entry,
                                Set.of("tmx", "spawnCat", "catSpawnAreaSize", "config", "playerSpawn", "generator", "skeletonTexture"),
                                Map.of("catSpeed", CAT_SPEED),
                                tuning);
                if (map.fields.containsKey("generator")) {
                    if (!"tree-maze".equals(map.string("generator", null))
                            || !tuning.isEmpty()
                            || !Set.of("generator", "skeletonTexture").containsAll(map.fields.keySet())) {
                        throw map.invalid("generator", "expected a tree-maze generator with optional skeletonTexture");
                    }
                    var mazeSkeletonTexture = map.fields.containsKey("skeletonTexture") ? map.reference(root, "skeletonTexture", null) : null;
                    var entryTile = TreeMaze.ENTRY;
                    maps.put(
                            id,
                            new MapDefinition(
                                    null,
                                    false,
                                    spawnAreaSize,
                                    Map.of(),
                                    List.of(),
                                    null,
                                    List.of(),
                                    new PlayerSpawn(entryTile.x(), entryTile.y()),
                                    mazeSkeletonTexture,
                                    TreeMazePuzzle.generate(new Random())));
                    continue;
                }
                if (map.fields.containsKey("skeletonTexture")) {
                    throw map.invalid("skeletonTexture", "requires a tree-maze generator");
                }
                var config = map.fields.containsKey("config") ? map.reference(root, "config", null) : null;
                var details = config == null ? null : new Config(config, Set.of("teleports", "skeleton", "catPatrols"), Map.of(), Map.of());
                var skeleton = details == null ? null : loadSkeleton(root, details);
                var tmx = map.reference(root, "tmx", null);
                if (skeleton != null) {
                    validateTile(tmx, skeleton.tile());
                }
                PlayerSpawn playerSpawn = null;
                var spawn = map.fields.get("playerSpawn");
                if (spawn != null) {
                    var point = new Config(map.location + ": playerSpawn", spawn, Set.of("x", "y"), Map.of(), Map.of());
                    double x = point.decimalCoordinate("x");
                    double y = point.decimalCoordinate("y");
                    validatePosition(tmx, x, y);
                    playerSpawn = new PlayerSpawn((float) x, (float) y);
                }
                maps.put(
                        id,
                        new MapDefinition(
                                tmx,
                                map.flag("spawnCat", true),
                                map.positiveInt("catSpawnAreaSize", spawnAreaSize),
                                tuning,
                                details == null ? List.of() : loadTeleports(details),
                                skeleton,
                                details == null ? List.of() : loadCatPatrols(details, tmx),
                                playerSpawn));
            }
        }
        for (var entry : maps.entrySet()) {
            var source = entry.getValue();
            for (var teleport : source.teleports()) {
                var target = findMap(maps, teleport.targetMap());
                if (target == null) {
                    throw game.invalid(
                            "maps." + entry.getKey(), "teleport at " + teleport.tile() + " references unknown map '" + teleport.targetMap() + "'");
                }
                validateTile(source.path(), teleport.tile());
                if (target.path() == null) {
                    var arrival = teleport.arrival();
                    if (arrival.x() >= TreeMaze.COLUMNS
                            || arrival.y() >= TreeMaze.ROWS
                            || !mazeSection(target, teleport.targetMap()).layout().isFloor(arrival.x(), arrival.y())) {
                        throw game.invalid("maps." + entry.getKey(), "teleport arrival is outside the maze's walkable area");
                    }
                } else {
                    validateTile(target.path(), teleport.arrival());
                }
            }
        }
        return maps;
    }

    /**
     * Reads the map's ordered cat patrol checkpoints and validates them against the tile grid.
     *
     * <p>Parses the TMX dimensions once, then checks each JSON waypoint before appending it to its patrol list.
     *
     * <p>Time: O(n + p) average and worst case for n TMX characters and p checkpoints.<br>
     * Space: O(n + p) average and worst case for the XML tree and checkpoint lists.
     */
    private static List<List<Waypoint>> loadCatPatrols(Config map, Path path) {
        var entries = map.fields.get("catPatrols");
        if (entries == null) {
            return List.of();
        }
        if (!entries.isArray()) {
            throw map.invalid("catPatrols", "expected an array of patrols");
        }
        var tmx = new XmlReader().parse(new FileHandle(path.toFile()));
        int columns = tmx.getIntAttribute("width", 0);
        int rows = tmx.getIntAttribute("height", 0);
        var patrols = new ArrayList<List<Waypoint>>();
        for (var entry : entries) {
            String field = "catPatrols[" + patrols.size() + "]";
            if (!entry.isArray() || entry.size < 2) {
                throw map.invalid(field, "expected at least two checkpoints");
            }
            var patrol = new ArrayList<Waypoint>();
            for (var checkpoint : entry) {
                String location = field + "[" + patrol.size() + "]";
                var config = new Config(map.location + ": " + location, checkpoint, Set.of("x", "y"), Map.of(), Map.of());
                int x = config.coordinate("x");
                int y = config.coordinate("y");
                if (x >= columns || y >= rows) {
                    throw map.invalid(location, "checkpoint is outside the map");
                }
                patrol.add(new Waypoint(x, y));
            }
            patrols.add(patrol);
        }
        return patrols;
    }

    /** Validates the optional skeleton definition and resolves its tile and texture. */
    private static SkeletonSpawn loadSkeleton(Path root, Config map) {
        var entry = map.fields.get("skeleton");
        if (entry == null) {
            return null;
        }
        var config = new Config(map.location + ": skeleton", entry, Set.of("x", "y", "texture"), Map.of(), Map.of());
        return new SkeletonSpawn(new MapTeleport.Tile(config.coordinate("x"), config.coordinate("y")), config.reference(root, "texture", null));
    }

    /**
     * Reads a map's teleport triggers in authored order.
     *
     * <p>Uses an insertion-ordered hash map keyed by source tile to detect duplicates, then copies the values into a list.
     *
     * <p>Time: O(n) average and O(n^2) worst-case hash bound for n triggers.<br>
     * Space: O(n) for the index and result.
     */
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
            var arrival = new MapTeleport.Tile(config.coordinate("targetX"), config.coordinate("targetY"));
            if (teleports.putIfAbsent(tile, new MapTeleport(tile, config.string("targetMap", null), arrival)) != null) {
                throw map.invalid("teleports", "duplicate source tile " + tile);
            }
        }
        return List.copyOf(teleports.values());
    }

    /**
     * Checks that a tile falls inside its map.
     *
     * <p>Parses the TMX tree and reads the root width and height before comparing the tile coordinates.
     *
     * <p>Time: O(n) average and worst-case parse work for n XML input characters, plus a constant-time bounds check.<br>
     * Space: O(n) for the parsed XML tree.
     */
    private static void validateTile(Path path, MapTeleport.Tile tile) {
        validatePosition(path, tile.x(), tile.y());
    }

    /**
     * Checks that a position falls within the map's tile origins.
     *
     * <p>Parses the TMX dimensions and compares the coordinates to the movement bounds.
     *
     * <p>Time: O(n) average and worst case for n XML characters.<br>
     * Space: O(n) average and worst case for the XML tree.
     */
    private static void validatePosition(Path path, double x, double y) {
        var map = new XmlReader().parse(new FileHandle(path.toFile()));
        if (x < 0 || y < 0 || x > map.getIntAttribute("width", 0) - 1d || y > map.getIntAttribute("height", 0) - 1d) {
            throw new IllegalArgumentException(path + ": position (" + x + ", " + y + ") is outside the map");
        }
    }

    /**
     * Provides validated access to an authored JSON object.
     *
     * <p>Indexes the object's linked children by field name in a hash map to support schema checks and typed reads.
     *
     * <p>Time: O(1) average and O(n) worst-case keyed reads for n fields with bounded key lengths. <br>
     * Space: O(n) for the index.
     */
    private static final class Config {
        private final String location;
        private final Map<String, JsonValue> fields = new HashMap<>();

        /** Reads a JSON file, then indexes and validates the root object. */
        Config(Path file, Set<String> properties, Map<String, Setting> settings, Map<Setting, Integer> tuning) {
            this(file.toString(), read(file), properties, settings, tuning);
        }

        /**
         * Validates and indexes the fields of a parsed configuration object.
         *
         * <p>Walks the JSON sibling list once, indexing each name in a hash map and rejecting duplicates, unknown names, and out-of-range tuning
         * values.
         *
         * <p>Time: O(n) average and O(n^2) worst-case hash bound for n fields with bounded key lengths.<br>
         * Space: O(n) for the field index.
         */
        Config(String location, JsonValue object, Set<String> properties, Map<String, Setting> settings, Map<Setting, Integer> tuning) {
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

        /**
         * Reads a configuration file into a JSON object tree.
         *
         * <p>libGDX tracks open containers on a stack and links each parsed value into the tree. An absent optional file yields an empty object.
         *
         * <p>Time: O(n) average and worst-case parse work for n input characters.<br>
         * Space: O(n) for the tree and parser state.
         */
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

        /** Reads a nonblank string field or returns its fallback, rejecting missing required values. */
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

        /** Reads an optional boolean field or returns the fallback value. */
        boolean flag(String field, boolean fallback) {
            JsonValue value = fields.get(field);
            if (value != null && !value.isBoolean()) {
                throw invalid(field, "expected true or false");
            }
            return value == null ? fallback : value.asBoolean();
        }

        /** Resolves an authored asset reference relative to the asset root. */
        Path reference(Path root, String field, String fallback) {
            return assetPath(root, root, field, string(field, fallback));
        }

        /** Normalizes a relative path, checks that it stays lexically within the asset root, and verifies that it names a readable file. */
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

        /** Reads the authored health, experience, and level, defaulting each absent stat. */
        Stats mobStats() {
            return new Stats(
                    boundedInt("health", Stats.DEFAULT.health(), 0),
                    boundedInt("xp", Stats.DEFAULT.xp(), 0),
                    positiveInt("level", Stats.DEFAULT.level()));
        }

        /** Reads a positive integer or uses the supplied fallback. */
        int positiveInt(String field, int fallback) {
            return boundedInt(field, fallback, 1);
        }

        /** Reads a required nonnegative tile coordinate. */
        int coordinate(String field) {
            if (!fields.containsKey(field)) {
                throw invalid(field, "required field");
            }
            return boundedInt(field, -1, 0);
        }

        /**
         * Reads a required finite, nonnegative JSON coordinate in tile units.
         *
         * <p>Time: O(1) average and O(n) worst case for n indexed fields.<br>
         * Space: O(1) average and worst case for the coordinate.
         */
        double decimalCoordinate(String field) {
            var value = fields.get(field);
            if (value == null || !value.isNumber()) {
                throw invalid(field, "expected a number");
            }
            double coordinate = value.asDouble();
            if (!Double.isFinite(coordinate) || coordinate < 0) {
                throw invalid(field, "expected a finite nonnegative coordinate");
            }
            return coordinate;
        }

        /** Reads an optional integer and checks the inclusive range before narrowing it to an int. */
        private int boundedInt(String field, int fallback, int minimum) {
            JsonValue value = fields.get(field);
            if (value == null) {
                return fallback;
            }
            long number = integer(field, value);
            if (number < minimum || number > Integer.MAX_VALUE) {
                throw invalid(field, "expected an integer from " + minimum + " to " + Integer.MAX_VALUE);
            }
            return (int) number;
        }

        /** Requires a JSON integer and returns its long value without coercing another type. */
        private long integer(String field, JsonValue value) {
            if (!value.isLong()) {
                throw invalid(field, "expected an integer");
            }
            return value.asLong();
        }

        /** Builds a validation error that identifies the source configuration and field. */
        private IllegalArgumentException invalid(String field, String message) {
            return new IllegalArgumentException(location + ": " + field + ": " + message);
        }
    }
}
