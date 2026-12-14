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
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import org.AngelosAura.app.GameTuning.Setting;
import org.AngelosAura.app.game.Mob.Stats;
import org.AngelosAura.app.game.Mob.Waypoint;
import org.AngelosAura.app.game.map.MapTeleport;
import org.AngelosAura.app.game.map.TileCollisions.Hitbox;
import org.AngelosAura.app.game.map.pacman.PacmanRun;
import org.AngelosAura.app.game.map.tree.TreeMaze;
import org.AngelosAura.app.game.map.tree.TreeMazePuzzle;
import org.AngelosAura.app.game.mob.Chicken;
import org.AngelosAura.app.game.mob.Player.Animation;

/**
 * Selects one authored map or generated maze section from a shared asset catalog.
 *
 * <p>The catalog snapshots its registries once. A selection holds the resolved definition and section so their accessors can read them directly.
 *
 * <p>Time: Expected O(d) to resolve a map ID of length d, with up to O(n + d) worst case for n registered maps.<br>
 * Space: O(n) for the catalog entries and O(d) per selection including its ID.
 */
public final class GameAssets {
    private final Catalog catalog;
    private final Selection selection;

    /**
     * Holds the immutable registries and actor definitions shared by every map selection.
     *
     * <p>Time: O(n) average and O(n²) worst case to snapshot n entries.<br>
     * Space: O(n) for the snapshots.
     */
    private record Catalog(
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
            Map<String, Path> directionalMobTextures) {
        private Catalog {
            maps = Collections.unmodifiableMap(new LinkedHashMap<>(maps));
            items = Map.copyOf(items);
            baseTuning = Map.copyOf(baseTuning);
            playerHitboxes = List.copyOf(playerHitboxes);
            catHitboxes = List.copyOf(catHitboxes);
            var animations = new HashMap<String, List<TextureFrame>>();
            mobAnimations.forEach((actor, frames) -> animations.put(actor, List.copyOf(frames)));
            mobAnimations = Map.copyOf(animations);
            directionalMobTextures = Map.copyOf(directionalMobTextures);
        }
    }

    /** Holds the resolved map ID, authored definition, and optional generated section. */
    private record Selection(String id, MapDefinition definition, TreeMazePuzzle.Section section) {}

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
     * Creates a catalog snapshot and resolves its initial map.
     *
     * <p>Time: O(n + d) average and O(n² + d) worst case for n catalog entries and an ID of length d.<br>
     * Space: O(n + d) for the catalog snapshots and selection lookup.
     */
    public GameAssets(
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
            Map<String, Path> directionalMobTextures) {
        this(
                new Catalog(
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
                        directionalMobTextures),
                mapId);
    }

    /**
     * Resolves a map against an existing catalog.
     *
     * <p>Time: O(d) average and O(n + d) worst case for d ID characters and n maps, including reporting valid IDs on failure.<br>
     * Space: O(d) for the lookup or O(n + d) when formatting an error.
     */
    private GameAssets(Catalog catalog, String id) {
        this.catalog = catalog;
        selection = resolveMap(catalog.maps(), id);
        if (selection == null) {
            throw new IllegalArgumentException("Unknown map '" + id + "'; available maps: " + catalog.maps().keySet());
        }
    }

    /** Creates a view of a map already resolved against this catalog. */
    private GameAssets(Catalog catalog, Selection selection) {
        this.catalog = catalog;
        this.selection = selection;
    }

    /**
     * Selects another map or maze section using the same immutable catalog.
     *
     * <p>Time: O(d) average and O(n + d) worst case for an ID of length d and n registered maps.<br>
     * Space: O(d) for the lookup, plus an O(n) error message on failure.
     */
    public GameAssets forMap(String id) {
        return selection.id().equals(id) ? this : new GameAssets(catalog, id);
    }

    /**
     * Returns the registered root ID for the current generated section.
     *
     * <p>Time: O(d) average and worst case for an ID of length d.<br>
     * Space: O(d) average and worst case for a root ID copied from a section address.
     */
    public String mazeRootId() {
        String id = selection.id();
        int separator = id.indexOf('/');
        return separator < 0 ? id : id.substring(0, separator);
    }

    /**
     * Replaces generated layouts for a restored run before resolving its active room.
     *
     * <p>The new catalog retains authored definitions and contains the saved tree for each supplied maze root.
     *
     * <p>Time: O(n + d) average and O(n² + d) worst case for n catalog entries and an address of length d.<br>
     * Space: O(n + d) average and worst case for the new catalog and active address.
     */
    public GameAssets withMazePuzzles(Map<String, TreeMazePuzzle> puzzles, String activeMapId) {
        if (puzzles.isEmpty()) {
            return forMap(activeMapId);
        }
        var maps = new LinkedHashMap<>(catalog.maps());
        puzzles.forEach((id, puzzle) -> {
            var map = maps.get(id);
            if (map == null || map.mazePuzzle() == null) {
                throw new IllegalArgumentException("Missing generated maze: " + id);
            }
            maps.put(
                    id,
                    new MapDefinition(
                            map.path(),
                            map.spawnCat(),
                            map.spawnAreaSize(),
                            map.tuning(),
                            map.teleports(),
                            map.skeleton(),
                            map.catPatrols(),
                            map.playerSpawn(),
                            map.mazeSkeletonTexture(),
                            puzzle,
                            map.completionTeleport(),
                            map.showMinimap(),
                            map.pacman(),
                            map.dove()));
        });
        return new GameAssets(
                activeMapId,
                maps,
                catalog.playerTexture(),
                catalog.catTexture(),
                catalog.items(),
                catalog.startingItem(),
                catalog.baseTuning(),
                catalog.playerStats(),
                catalog.catStats(),
                catalog.playerHitboxes(),
                catalog.catHitboxes(),
                catalog.mobAnimations(),
                catalog.directionalMobTextures());
    }

    /**
     * Resolves a map ID and follows a maze address just once.
     *
     * <p>Time: O(d) average and O(n + d) worst case for d ID characters and n registered maps.<br>
     * Space: O(d) for the extracted address and O(1) for traversal state.
     */
    private static Selection resolveMap(Map<String, MapDefinition> maps, String id) {
        if (id == null) {
            return null;
        }
        int separator = id.indexOf('/');
        if (separator < 0) {
            var definition = maps.get(id);
            if (definition == null) {
                return null;
            }
            var puzzle = definition.mazePuzzle();
            return new Selection(id, definition, puzzle == null ? null : puzzle.section(""));
        }
        var root = maps.get(id.substring(0, separator));
        if (root == null || root.mazePuzzle() == null || separator == id.length() - 1) {
            return null;
        }
        var section = root.mazePuzzle().section(id.substring(separator + 1));
        return section == null ? null : new Selection(id, root, section);
    }

    /** Returns the selected map or maze section's ID. */
    public String mapId() {
        return selection.id();
    }

    /** Returns the shared ordered map registry. */
    public Map<String, MapDefinition> maps() {
        return catalog.maps();
    }

    /** Returns the selected map's TMX path, or {@code null} for a generated maze. */
    public Path map() {
        return selection.definition().path();
    }

    /** Returns the resolved maze section, or {@code null} for an authored map. */
    public TreeMazePuzzle.Section mazeSection() {
        return selection.section();
    }

    /** Returns the selected map's default player spawn, or {@code null} when omitted. */
    public PlayerSpawn playerSpawn() {
        return selection.definition().playerSpawn();
    }

    /** Holds the player's starting position in tile units. */
    public record PlayerSpawn(float x, float y) {}

    /** Reports whether the selected map enables cat spawning. */
    public boolean spawnCat() {
        return selection.definition().spawnCat();
    }

    /** Reports whether the selected map or generated room displays the minimap. */
    public boolean showsMinimap() {
        return selection.definition().showMinimap();
    }

    /** Returns the selected map's cat spawn-window size in tiles. */
    public int catSpawnAreaSize() {
        return selection.definition().spawnAreaSize();
    }

    /** Returns the selected map's immutable cat patrol loops in spawn order. */
    public List<List<Waypoint>> catPatrols() {
        return selection.definition().catPatrols();
    }

    /**
     * Returns the authored triggers or constructs the selected maze section's exits.
     *
     * <p>Time: O(d) average and worst case for d ID characters in a generated maze, and O(1) for an authored map.<br>
     * Space: O(d) for generated destination IDs.
     */
    public List<MapTeleport> teleports() {
        var section = selection.section();
        return section == null ? selection.definition().teleports() : section.layout().teleports(selection.id());
    }

    /** Returns the configured puzzle completion exit, if present. */
    public MapTeleport completionTeleport() {
        return selection.definition().completionTeleport();
    }

    /**
     * Returns the selected map's effective authored tuning.
     *
     * <p>Copies base tuning into an array-backed EnumMap, applies map values by enum key, and freezes the result.
     *
     * <p>Time: O(n) average and O(n²) worst case to copy and freeze n settings.<br>
     * Space: O(n) for the merged settings.
     */
    public Map<Setting, Integer> tuning() {
        var tuning = new EnumMap<Setting, Integer>(Setting.class);
        tuning.putAll(catalog.baseTuning());
        tuning.putAll(selection.definition().tuning());
        return Map.copyOf(tuning);
    }

    /**
     * Returns the selected map's mob artwork paths by texture key.
     *
     * <p>Starts with optional directional artwork, then adds the base player and chicken artwork and the map's skeleton and Dove artwork.
     *
     * <p>Time: O(n) average and O(n²) worst case for n texture entries.<br>
     * Space: O(n) average and worst case for the map snapshot.
     */
    public Map<String, Path> mobTextures() {
        var textures = new HashMap<>(catalog.directionalMobTextures());
        textures.put("player", catalog.playerTexture());
        textures.put("chicken", catalog.catTexture());
        var definition = selection.definition();
        if (definition.mazeSkeletonTexture() != null) {
            textures.put("skeleton", definition.mazeSkeletonTexture());
        } else if (definition.pacman() != null) {
            textures.put("skeleton", definition.pacman().skeletonTexture());
        } else if (definition.skeleton() != null) {
            textures.put("skeleton", definition.skeleton().texture());
        }
        if (definition.dove() != null) {
            textures.put("dove", definition.dove().texture());
        }
        var boss = definition.boss();
        if (boss != null) {
            textures.put("dove-boss", boss.texture());
            textures.put("skeleton", boss.skeletonTexture());
            textures.put("boss-projectile", boss.projectileTexture());
            textures.put("boss-ring", boss.ringTexture());
            if (boss.impactTexture() != null) textures.put("boss-impact", boss.impactTexture());
        }
        return Map.copyOf(textures);
    }

    /** Returns the selected map's optional boss encounter in O(1) average and worst-case time and space. */
    public BossSpawn bossSpawn() {
        return selection.definition().boss();
    }

    /** Returns the selected map’s optional Dove spawn in O(1) average and worst-case time and space. */
    public DoveSpawn doveSpawn() {
        return selection.definition().dove();
    }

    /** Returns the selected map's skeleton definition, or {@code null} when absent. */
    public SkeletonSpawn skeletonSpawn() {
        return selection.definition().skeleton();
    }

    /** Returns the authored skeleton position or the depth-dependent encounter for a wrong maze branch. */
    public List<MapTeleport.Tile> skeletonPositions() {
        var definition = selection.definition();
        if (definition.mazeSkeletonTexture() != null) {
            var section = selection.section();
            return section.onSearchPath() ? List.of() : section.layout().hostilePositions(section.depth());
        }
        return definition.skeleton() == null ? List.of() : List.of(definition.skeleton().tile());
    }

    /** Returns the selected map's optional timed maze rules. */
    public PacmanRun.Rules pacman() {
        return selection.definition().pacman();
    }

    /**
     * Lists the home tiles used as durable IDs for hostile mobs on the selected map.
     *
     * <p>Pacman's rovers are identified by the first tile in their unchanged patrol loop.
     *
     * <p>Time: O(n) average and worst case for n patrols and chasers.<br>
     * Space: O(n) average and worst case for their home tiles.
     */
    public List<MapTeleport.Tile> hostilePositions() {
        var rules = pacman();
        if (rules == null) {
            return skeletonPositions();
        }
        var homes = new ArrayList<>(rules.chaserSpawns());
        for (var patrol : catPatrols()) {
            var start = patrol.getFirst();
            homes.add(new MapTeleport.Tile(start.x(), start.y()));
        }
        return List.copyOf(homes);
    }

    /** Returns the base player artwork path. */
    public Path playerTexture() {
        return catalog.playerTexture();
    }

    /** Returns the base cat artwork path. */
    public Path catTexture() {
        return catalog.catTexture();
    }

    /** Returns the shared item artwork registry. */
    public Map<String, ItemArtwork> items() {
        return catalog.items();
    }

    /** Returns the configured starting item ID. */
    public String startingItem() {
        return catalog.startingItem();
    }

    /** Returns the authored player stats. */
    public Stats playerStats() {
        return catalog.playerStats();
    }

    /** Returns the authored cat stats. */
    public Stats catStats() {
        return catalog.catStats();
    }

    /** Returns the authored player hitboxes. */
    public List<Hitbox> playerHitboxes() {
        return catalog.playerHitboxes();
    }

    /** Returns the authored cat hitboxes. */
    public List<Hitbox> catHitboxes() {
        return catalog.catHitboxes();
    }

    /** Returns the shared authored actor animations. */
    public Map<String, List<TextureFrame>> mobAnimations() {
        return catalog.mobAnimations();
    }

    /**
     * Compares assets by their catalog contents and selected map ID.
     *
     * <p>Time: O(1) for identical selections, up to O(n² + d) for n catalog entries and d ID characters.<br>
     * Space: O(1) for the comparison beyond the catalog values.
     */
    @Override
    public boolean equals(Object other) {
        return this == other || other instanceof GameAssets assets && selection.id().equals(assets.selection.id()) && catalog.equals(assets.catalog);
    }

    /**
     * Hashes the shared catalog contents and selected map ID.
     *
     * <p>Time: O(n + d) average and worst case for n nested catalog values and d ID characters.<br>
     * Space: O(1) auxiliary space beyond traversal of the catalog values.
     */
    @Override
    public int hashCode() {
        return 31 * catalog.hashCode() + selection.id().hashCode();
    }

    /** Associates Dove’s spawn tile with idle artwork and story text. */
    public record DoveSpawn(MapTeleport.Tile tile, Path texture, String story) {}

    /**
     * Defines Dove's boss encounter artwork and ordered summon positions.
     *
     * <p>Time: O(n) average and worst case to copy n summon positions.<br>
     * Space: O(n) average and worst case for the immutable list.
     */
    public record BossSpawn(
            MapTeleport.Tile tile,
            Path texture,
            Path skeletonTexture,
            Path projectileTexture,
            Path ringTexture,
            Path impactTexture,
            List<MapTeleport.Tile> summonSpawns) {
        /** Copies the summon positions and requires at least one position. */
        public BossSpawn {
            summonSpawns = List.copyOf(summonSpawns);
            if (summonSpawns.isEmpty()) throw new IllegalArgumentException("Boss requires at least one summon spawn");
        }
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
     * shared TMX bounds once per file during coordinate validation.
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
                                "cameraZoomPercent",
                                CAMERA_ZOOM_PERCENT,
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
                        Set.of("texture", "leftTexture", "tileset", "tileId", "spawnAreaSize", "health", "xp", "level"),
                        Map.of("speed", CAT_SPEED),
                        tuning);
        int spawnAreaSize = cat.positiveInt("spawnAreaSize", Chicken.DEFAULT_SPAWN_AREA_SIZE);
        var maps = loadMaps(root, game, spawnAreaSize);
        String startMap = game.string("startMap", "village");
        var start = resolveMap(maps, startMap);
        if (start == null) {
            throw game.invalid("startMap", "unknown map '" + startMap + "'; available maps: " + maps.keySet());
        }
        var selected = mapId == null || mapId.equals(startMap) ? start : resolveMap(maps, mapId);
        if (selected == null) {
            throw new IllegalArgumentException("Unknown map '" + mapId + "'; available maps: " + maps.keySet());
        }
        var items = loadItems(root);
        String startingItem = player.fields.containsKey("startingItem") ? player.string("startingItem", null) : null;
        if (startingItem != null && !items.containsKey(startingItem)) {
            throw player.invalid("startingItem", "unknown item '" + startingItem + "'");
        }
        var playerArtwork = loadMobArtwork(root, player, true);
        var catArtwork = loadMobArtwork(root, cat, false);
        var directionalArtwork = new HashMap<>(playerArtwork.directionalTextures());
        if (cat.fields.containsKey("leftTexture")) {
            directionalArtwork.put("chicken-left", cat.reference(root, "leftTexture", null));
        }
        var catalog =
                new Catalog(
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
                        Map.of("player", playerArtwork.animation(), "chicken", catArtwork.animation()),
                        directionalArtwork);
        return new GameAssets(catalog, selected);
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

    /** Holds a map's spawn, mobs, display settings, transitions, and either a TMX path or a generated maze. */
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
            TreeMazePuzzle mazePuzzle,
            MapTeleport completionTeleport,
            boolean showMinimap,
            PacmanRun.Rules pacman,
            DoveSpawn dove,
            BossSpawn boss) {
        /**
         * Creates a map with optional friendly Dove artwork and no boss.
         *
         * <p>Time: O(n) average and O(n²) worst case for n authored entries.<br>
         * Space: O(n) average and worst case for the copies.
         */
        public MapDefinition(
                Path path,
                boolean spawnCat,
                int spawnAreaSize,
                Map<Setting, Integer> tuning,
                List<MapTeleport> teleports,
                SkeletonSpawn skeleton,
                List<List<Waypoint>> catPatrols,
                PlayerSpawn playerSpawn,
                Path mazeSkeletonTexture,
                TreeMazePuzzle mazePuzzle,
                MapTeleport completionTeleport,
                boolean showMinimap,
                PacmanRun.Rules pacman,
                DoveSpawn dove) {
            this(
                    path,
                    spawnCat,
                    spawnAreaSize,
                    tuning,
                    teleports,
                    skeleton,
                    catPatrols,
                    playerSpawn,
                    mazeSkeletonTexture,
                    mazePuzzle,
                    completionTeleport,
                    showMinimap,
                    pacman,
                    dove,
                    null);
        }

        /**
         * Creates a map without Dove.
         *
         * <p>Time: O(n) average and O(n²) worst case for n tuning, teleport, and patrol entries.<br>
         * Space: O(n) average and worst case for the copies.
         */
        public MapDefinition(
                Path path,
                boolean spawnCat,
                int spawnAreaSize,
                Map<Setting, Integer> tuning,
                List<MapTeleport> teleports,
                SkeletonSpawn skeleton,
                List<List<Waypoint>> catPatrols,
                PlayerSpawn playerSpawn,
                Path mazeSkeletonTexture,
                TreeMazePuzzle mazePuzzle,
                MapTeleport completionTeleport,
                boolean showMinimap,
                PacmanRun.Rules pacman) {
            this(
                    path,
                    spawnCat,
                    spawnAreaSize,
                    tuning,
                    teleports,
                    skeleton,
                    catPatrols,
                    playerSpawn,
                    mazeSkeletonTexture,
                    mazePuzzle,
                    completionTeleport,
                    showMinimap,
                    pacman,
                    null);
        }

        /** Creates a map without timed maze rules in O(n) time and space for n authored entries, plus hash collision costs. */
        public MapDefinition(
                Path path,
                boolean spawnCat,
                int spawnAreaSize,
                Map<Setting, Integer> tuning,
                List<MapTeleport> teleports,
                SkeletonSpawn skeleton,
                List<List<Waypoint>> catPatrols,
                PlayerSpawn playerSpawn,
                Path mazeSkeletonTexture,
                TreeMazePuzzle mazePuzzle,
                MapTeleport completionTeleport,
                boolean showMinimap) {
            this(
                    path,
                    spawnCat,
                    spawnAreaSize,
                    tuning,
                    teleports,
                    skeleton,
                    catPatrols,
                    playerSpawn,
                    mazeSkeletonTexture,
                    mazePuzzle,
                    completionTeleport,
                    showMinimap,
                    null);
        }

        /**
         * Creates an authored map definition.
         *
         * <p>Time: O(n) average and O(n²) worst case for n tuning entries, triggers, and checkpoints.<br>
         * Space: O(n) average and worst case for the copies.
         */
        public MapDefinition(
                Path path,
                boolean spawnCat,
                int spawnAreaSize,
                Map<Setting, Integer> tuning,
                List<MapTeleport> teleports,
                SkeletonSpawn skeleton,
                List<List<Waypoint>> catPatrols,
                PlayerSpawn playerSpawn) {
            this(path, spawnCat, spawnAreaSize, tuning, teleports, skeleton, catPatrols, playerSpawn, null, null, null);
        }

        /**
         * Creates a map definition without a completion teleport.
         *
         * <p>Time: O(n) average and O(n²) worst case for n tuning entries, triggers, and checkpoints.<br>
         * Space: O(n) average and worst case for the copies.
         */
        public MapDefinition(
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
            this(path, spawnCat, spawnAreaSize, tuning, teleports, skeleton, catPatrols, playerSpawn, mazeSkeletonTexture, mazePuzzle, null);
        }

        /**
         * Creates a map definition with the default minimap visibility.
         *
         * <p>Time: O(n) average and O(n²) worst case for n tuning entries, triggers, and checkpoints.<br>
         * Space: O(n) average and worst case for the copies.
         */
        public MapDefinition(
                Path path,
                boolean spawnCat,
                int spawnAreaSize,
                Map<Setting, Integer> tuning,
                List<MapTeleport> teleports,
                SkeletonSpawn skeleton,
                List<List<Waypoint>> catPatrols,
                PlayerSpawn playerSpawn,
                Path mazeSkeletonTexture,
                TreeMazePuzzle mazePuzzle,
                MapTeleport completionTeleport) {
            this(
                    path,
                    spawnCat,
                    spawnAreaSize,
                    tuning,
                    teleports,
                    skeleton,
                    catPatrols,
                    playerSpawn,
                    mazeSkeletonTexture,
                    mazePuzzle,
                    completionTeleport,
                    true);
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
            if (boss != null && (path == null || pacman != null || skeleton != null)) {
                throw new IllegalArgumentException("Boss requires an authored map without Pacman or a standalone skeleton");
            }
            if (pacman != null) {
                if (path == null || skeleton != null || teleports.size() != 1 || pacman.checkpoints().contains(teleports.getFirst().tile())) {
                    throw new IllegalArgumentException(
                            "Pacman requires an authored map with one exit separate from its checkpoints and no extra skeleton");
                }
                var homes = new HashSet<>(pacman.chaserSpawns());
                for (var route : catPatrols) {
                    var start = route.getFirst();
                    if (!homes.add(new MapTeleport.Tile(start.x(), start.y()))) {
                        throw new IllegalArgumentException("Pacman hostiles must have distinct spawn tiles");
                    }
                }
            }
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
        var bounds = new HashMap<Path, MapBounds>();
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
                                Set.of(
                                        "tmx",
                                        "spawnCat",
                                        "catSpawnAreaSize",
                                        "config",
                                        "playerSpawn",
                                        "showMinimap",
                                        "generator",
                                        "skeletonTexture",
                                        "completionTeleport"),
                                Map.of("catSpeed", CAT_SPEED, "cameraZoomPercent", CAMERA_ZOOM_PERCENT),
                                tuning);
                boolean showMinimap = map.flag("showMinimap", true);
                if (map.fields.containsKey("generator")) {
                    if (!"tree-maze".equals(map.string("generator", null))
                            || !Set.of("generator", "skeletonTexture", "completionTeleport", "cameraZoomPercent", "showMinimap")
                                    .containsAll(map.fields.keySet())) {
                        throw map.invalid(
                                "generator",
                                "expected a tree-maze generator with optional skeletonTexture, completionTeleport, cameraZoomPercent, and showMinimap");
                    }
                    var mazeSkeletonTexture = map.fields.containsKey("skeletonTexture") ? map.reference(root, "skeletonTexture", null) : null;
                    var entryTile = TreeMaze.ENTRY;
                    maps.put(
                            id,
                            new MapDefinition(
                                    null,
                                    false,
                                    spawnAreaSize,
                                    tuning,
                                    List.of(),
                                    null,
                                    List.of(),
                                    new PlayerSpawn(entryTile.x(), entryTile.y()),
                                    mazeSkeletonTexture,
                                    TreeMazePuzzle.generate(new Random()),
                                    loadCompletionTeleport(map, TreeMaze.END_SIGN),
                                    showMinimap));
                    continue;
                }
                if (map.fields.containsKey("skeletonTexture")) {
                    throw map.invalid("skeletonTexture", "requires a tree-maze generator");
                }
                var config = map.fields.containsKey("config") ? map.reference(root, "config", null) : null;
                var details =
                        config == null
                                ? null
                                : new Config(config, Set.of("teleports", "skeleton", "catPatrols", "pacman", "dove", "boss"), Map.of(), Map.of());
                var skeleton = details == null ? null : loadSkeleton(root, details);
                var tmx = map.reference(root, "tmx", null);
                if (skeleton != null) {
                    validatePosition(bounds, tmx, skeleton.tile().x(), skeleton.tile().y());
                }
                var dove = details == null ? null : loadDove(root, details);
                if (dove != null) {
                    validatePosition(bounds, tmx, dove.tile().x(), dove.tile().y());
                }
                PlayerSpawn playerSpawn = null;
                var spawn = map.fields.get("playerSpawn");
                if (spawn != null) {
                    var point = new Config(map.location + ": playerSpawn", spawn, Set.of("x", "y"), Map.of(), Map.of());
                    double x = point.decimalCoordinate("x");
                    double y = point.decimalCoordinate("y");
                    validatePosition(bounds, tmx, x, y);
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
                                details == null ? List.of() : loadCatPatrols(details, tmx, bounds),
                                playerSpawn,
                                null,
                                null,
                                loadCompletionTeleport(map, null),
                                showMinimap,
                                details == null ? null : loadPacman(root, details, tmx, bounds),
                                dove,
                                details == null ? null : loadBoss(root, details, tmx, bounds)));
            }
        }
        for (var entry : maps.entrySet()) {
            var source = entry.getValue();
            String field = "maps." + entry.getKey();
            for (var teleport : source.teleports()) {
                validatePosition(bounds, source.path(), teleport.tile().x(), teleport.tile().y());
                validateTeleportArrival(game, field, maps, bounds, teleport);
            }
            if (source.completionTeleport() != null) {
                validateTeleportArrival(game, field + ".completionTeleport", maps, bounds, source.completionTeleport());
            }
        }
        return maps;
    }

    /**
     * Resolves a teleport destination and verifies that its arrival tile falls inside the destination.
     *
     * <p>Time: O(d) average and O(n + d) worst case for an ID of length d and n cached definitions, plus uncached TMX parsing.<br>
     * Space: O(d) average and worst case for the resolved address, plus the shared bounds cache.
     */
    private static void validateTeleportArrival(
            Config game, String field, Map<String, MapDefinition> maps, Map<Path, MapBounds> bounds, MapTeleport teleport) {
        var target = resolveMap(maps, teleport.targetMap());
        if (target == null) {
            throw game.invalid(field, "teleport at " + teleport.tile() + " references unknown map '" + teleport.targetMap() + "'");
        }
        var arrival = teleport.arrival();
        if (target.section() == null) {
            validatePosition(bounds, target.definition().path(), arrival.x(), arrival.y());
        } else if (arrival.x() >= TreeMaze.COLUMNS || arrival.y() >= TreeMaze.ROWS || !target.section().layout().isFloor(arrival.x(), arrival.y())) {
            throw game.invalid(field, "teleport arrival is outside the maze's walkable area");
        }
    }

    /**
     * Reads an optional teleport destination for a completed puzzle.
     *
     * <p>Time: O(n) average and O(n²) worst case for n configuration fields.<br>
     * Space: O(n) average and worst case for the indexed fields.
     */
    private static MapTeleport loadCompletionTeleport(Config map, MapTeleport.Tile trigger) {
        var entry = map.fields.get("completionTeleport");
        if (entry == null) {
            return null;
        }
        var config = new Config(map.location + ": completionTeleport", entry, Set.of("targetMap", "targetX", "targetY"), Map.of(), Map.of());
        return readTeleportDestination(config, trigger);
    }

    /**
     * Reads the map's ordered cat patrol checkpoints and validates them against the tile grid.
     *
     * <p>Checks each JSON waypoint against shared TMX bounds before adding it to its patrol list.
     *
     * <p>Time: O(p) average and worst case for p checkpoints with bounded fields, plus the shared bounds lookup.<br>
     * Space: O(p) for the patrol lists, plus XML parsing on a bounds cache miss.
     */
    private static List<List<Waypoint>> loadCatPatrols(Config map, Path path, Map<Path, MapBounds> bounds) {
        var entries = map.fields.get("catPatrols");
        if (entries == null) {
            return List.of();
        }
        if (!entries.isArray()) {
            throw map.invalid("catPatrols", "expected an array of patrols");
        }
        var dimensions = bounds.computeIfAbsent(path, MapBounds::read);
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
                if (!dimensions.contains(x, y)) {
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
     * Reads Dove’s optional map position, asset reference, and story.
     *
     * <p>Time: O(n) average and worst case for n authored characters, plus asset reference validation.<br>
     * Space: O(n) average and worst case for normalized paths and configuration input.
     */
    private static DoveSpawn loadDove(Path root, Config map) {
        var entry = map.fields.get("dove");
        if (entry == null) {
            return null;
        }
        var config = new Config(map.location + ": dove", entry, Set.of("x", "y", "texture", "story"), Map.of(), Map.of());
        return new DoveSpawn(
                new MapTeleport.Tile(config.coordinate("x"), config.coordinate("y")),
                config.reference(root, "texture", null),
                config.string("story", null));
    }

    /**
     * Loads an optional boss definition and validates its artwork and positions.
     *
     * <p>Time: O(n) average and worst case for n spawn entries, plus artwork checks and uncached TMX parsing.<br>
     * Space: O(n) average and worst case for the position list, plus file parsing.
     */
    private static BossSpawn loadBoss(Path root, Config map, Path tmx, Map<Path, MapBounds> bounds) {
        var entry = map.fields.get("boss");
        if (entry == null) return null;
        var config =
                new Config(
                        map.location + ": boss",
                        entry,
                        Set.of("x", "y", "texture", "skeletonTexture", "projectileTexture", "ringTexture", "impactTexture", "summonSpawns"),
                        Map.of(),
                        Map.of());
        var tile = new MapTeleport.Tile(config.coordinate("x"), config.coordinate("y"));
        validatePosition(bounds, tmx, tile.x(), tile.y());
        var spawns = config.fields.get("summonSpawns");
        if (spawns == null || !spawns.isArray() || spawns.isEmpty()) {
            throw config.invalid("summonSpawns", "expected a nonempty array of positions");
        }
        var positions = new ArrayList<MapTeleport.Tile>();
        for (var spawn : spawns) {
            var point = new Config(config.location + ": summonSpawns", spawn, Set.of("x", "y"), Map.of(), Map.of());
            var position = new MapTeleport.Tile(point.coordinate("x"), point.coordinate("y"));
            validatePosition(bounds, tmx, position.x(), position.y());
            positions.add(position);
        }
        var projectile = config.reference(root, "projectileTexture", null);
        return new BossSpawn(
                tile,
                config.reference(root, "texture", null),
                config.reference(root, "skeletonTexture", null),
                projectile,
                config.fields.containsKey("ringTexture") ? config.reference(root, "ringTexture", null) : projectile,
                config.fields.containsKey("impactTexture") ? config.reference(root, "impactTexture", null) : null,
                positions);
    }

    /** Reads the optional Pacman rules. */
    private static PacmanRun.Rules loadPacman(Path root, Config map, Path tmx, Map<Path, MapBounds> bounds) {
        var entry = map.fields.get("pacman");
        if (entry == null) {
            return null;
        }
        var config =
                new Config(
                        map.location + ": pacman",
                        entry,
                        Set.of("checkpoints", "chaserSpawns", "skeletonTexture", "parSeconds", "gate"),
                        Map.of(),
                        Map.of());
        var dimensions = bounds.computeIfAbsent(tmx, MapBounds::read);
        var gateEntry = config.fields.get("gate");
        MapTeleport.Tile gate = null;
        if (gateEntry != null) {
            var point = new Config(config.location + ": gate", gateEntry, Set.of("x", "y"), Map.of(), Map.of());
            gate = new MapTeleport.Tile(point.coordinate("x"), point.coordinate("y"));
            if (!dimensions.contains(gate.x(), gate.y())) {
                throw config.invalid("gate", "tile is outside the map");
            }
        }
        return new PacmanRun.Rules(
                loadPacmanTiles(config, "checkpoints", 5, dimensions),
                loadPacmanTiles(config, "chaserSpawns", 4, dimensions),
                config.reference(root, "skeletonTexture", null),
                config.positiveInt("parSeconds", 50),
                gate);
    }

    /** Parses a bounded list of in-map points in O(n) average and worst-case time and space for n points. */
    private static List<MapTeleport.Tile> loadPacmanTiles(Config config, String name, int count, MapBounds dimensions) {
        var entries = config.fields.get(name);
        if (entries == null || !entries.isArray() || entries.size != count) {
            throw config.invalid(name, "expected " + count + " tiles");
        }
        var tiles = new ArrayList<MapTeleport.Tile>(count);
        for (var entry : entries) {
            var point = new Config(config.location + ": " + name + "[" + tiles.size() + "]", entry, Set.of("x", "y"), Map.of(), Map.of());
            int x = point.coordinate("x");
            int y = point.coordinate("y");
            if (!dimensions.contains(x, y)) {
                throw config.invalid(name, "tile is outside the map");
            }
            tiles.add(new MapTeleport.Tile(x, y));
        }
        return tiles;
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
            if (teleports.putIfAbsent(tile, readTeleportDestination(config, tile)) != null) {
                throw map.invalid("teleports", "duplicate source tile " + tile);
            }
        }
        return List.copyOf(teleports.values());
    }

    /**
     * Combines a source tile with the configured destination ID and arrival coordinates.
     *
     * <p>Time: O(d) average and O(n + d) worst case for n indexed fields and an ID of length d.<br>
     * Space: O(1) average and worst case for the transition and arrival.
     */
    private static MapTeleport readTeleportDestination(Config config, MapTeleport.Tile source) {
        var arrival = new MapTeleport.Tile(config.coordinate("targetX"), config.coordinate("targetY"));
        return new MapTeleport(source, config.string("targetMap", null), arrival);
    }

    /**
     * Checks that a position falls within the map's tile origins using cached TMX bounds.
     *
     * <p>Time: Expected O(1) lookup and O(m) worst case for m cached paths, plus XML parsing on a miss.<br>
     * Space: O(1) lookup state, plus one bounds record per distinct file.
     */
    private static void validatePosition(Map<Path, MapBounds> bounds, Path path, double x, double y) {
        if (!bounds.computeIfAbsent(path, MapBounds::read).contains(x, y)) {
            throw new IllegalArgumentException(path + ": position (" + x + ", " + y + ") is outside the map");
        }
    }

    /** Stores a TMX file's dimensions for coordinate validation. */
    private record MapBounds(int columns, int rows) {
        /**
         * Reads the tile dimensions from the TMX root.
         *
         * <p>Time: O(n) average and worst case for n XML characters.<br>
         * Space: O(n) for the temporary parsed document.
         */
        private static MapBounds read(Path path) {
            var map = new XmlReader().parse(new FileHandle(path.toFile()));
            return new MapBounds(map.getIntAttribute("width", 0), map.getIntAttribute("height", 0));
        }

        /** Checks the inclusive tile-origin bounds. */
        private boolean contains(double x, double y) {
            return x >= 0 && y >= 0 && x <= columns - 1d && y <= rows - 1d;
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
