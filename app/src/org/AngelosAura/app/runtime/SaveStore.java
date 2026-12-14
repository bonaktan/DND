package org.AngelosAura.app.runtime;

import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import com.badlogic.gdx.utils.JsonWriter;
import com.badlogic.gdx.utils.SerializationException;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.AngelosAura.app.game.Economy;
import org.AngelosAura.app.game.SaveGame;
import org.AngelosAura.app.game.SaveGame.BossState;
import org.AngelosAura.app.game.SaveGame.Drop;
import org.AngelosAura.app.game.SaveGame.InventoryState;
import org.AngelosAura.app.game.SaveGame.MapState;
import org.AngelosAura.app.game.SaveGame.MazeState;
import org.AngelosAura.app.game.SaveGame.PlayerState;
import org.AngelosAura.app.game.SaveGame.Stack;
import org.AngelosAura.app.game.SaveGame.SummonState;
import org.AngelosAura.app.game.content.GameAssets.PlayerSpawn;
import org.AngelosAura.app.game.map.MapTeleport.Tile;
import org.AngelosAura.app.game.map.memoization.MemoizationPuzzle;
import org.AngelosAura.app.game.map.pacman.PacmanRun;
import org.AngelosAura.app.game.map.tree.TreeMazePuzzle;
import org.AngelosAura.app.game.map.tree.TreeMazePuzzle.Node;
import org.AngelosAura.app.game.map.tree.TreeMazeRun.Progress;
import org.AngelosAura.app.game.mob.DoveBoss;

/**
 * Reads and atomically replaces a desktop game save slot.
 *
 * <p>The versioned JSON format stores content IDs, scalar values, and a preorder stream for each maze.
 *
 * <p>Time: O(n) average and O(n²) worst case for n bytes of ordinary save data, plus filesystem I/O.<br>
 * Space: O(n) average and worst case for parsed values and the decoded snapshot.
 */
final class SaveStore {
    static final int SLOT_COUNT = 5;
    private static final int VERSION = 7;
    private final Path path;

    /** Uses the supplied save file within its own directory in O(n) time and space for a path of length n. */
    SaveStore(Path path) {
        this.path = path.toAbsolutePath().normalize();
    }

    /**
     * Opens the file location for a numbered save slot.
     *
     * <p>Slot 1 uses the original filename so existing saves can be opened in place.
     *
     * <p>Time: O(n) average and worst case for a directory path of length n.<br>
     * Space: O(n) average and worst case for the resolved path.
     */
    static SaveStore forSlot(Path directory, int slot) {
        if (slot < 1 || slot > SLOT_COUNT) throw new IllegalArgumentException("Invalid save slot " + slot);
        return new SaveStore(directory.resolve(slot == 1 ? "save.json" : "save-" + slot + ".json"));
    }

    /** Reports whether the slot has a file. */
    boolean exists() {
        return Files.isRegularFile(path);
    }

    /**
     * Writes and syncs a temporary file, then atomically replaces the save slot.
     *
     * <p>Keeping both files in the same directory lets the filesystem publish the complete save in one move.
     *
     * <p>Time: O(n) average and worst case for n bytes written, plus filesystem operations.<br>
     * Space: O(n) temporary disk space and O(h) working memory for h maze levels, plus I/O buffers.
     */
    void write(SaveGame save) throws IOException {
        Path directory = path.getParent();
        Files.createDirectories(directory);
        Path temp = Files.createTempFile(directory, "save-", ".tmp");
        try {
            try (var json = new JsonWriter(Files.newBufferedWriter(temp))) {
                json.setOutputType(JsonWriter.OutputType.json);
                writeSnapshot(json, save);
            }
            try (var channel = FileChannel.open(temp, StandardOpenOption.WRITE)) {
                channel.force(true);
            }
            Files.move(temp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    /**
     * Reads the slot, validates the format version, and constructs an immutable snapshot.
     *
     * <p>Checks field types and duplicate identifiers before the snapshot reaches the running game. Older saves start with an empty pickup history.
     *
     * <p>Time: O(n) average and O(n²) worst case for n save bytes including hash lookups.<br>
     * Space: O(n) average and worst case for the parser and snapshot.
     */
    SaveGame read() throws IOException {
        try {
            var root = new JsonReader().parse(Files.readString(path));
            int version = integer(field(root, "version"));
            boolean legacy = version == 1;
            if (version < 1 || version > VERSION) {
                throw new IOException("Unsupported save version " + version);
            }
            var player = field(root, "player");
            var necklaceDefense = optionalField(player, "necklaceDefenseSeconds");
            if (necklaceDefense == null) necklaceDefense = optionalField(player, "necklaceImmunitySeconds");
            var maps = readRegistry(field(root, "maps"), SaveStore::readMap);
            return new SaveGame(
                    new PlayerState(
                            string(field(player, "mapId")),
                            position(field(player, "position")),
                            position(field(player, "respawn")),
                            integer(field(player, "health")),
                            legacy ? 0 : integer(field(player, "earnedXp")),
                            version >= 5 ? readEconomy(field(player, "economy"), version) : Economy.EMPTY,
                            version >= 7 ? effectSeconds(field(player, "strengthPotionSeconds")) : 0f,
                            version >= 7 ? effectSeconds(field(player, "speedPotionSeconds")) : 0f,
                            effectSeconds(necklaceDefense),
                            effectSeconds(optionalField(player, "necklaceCooldownSeconds"))),
                    readInventory(field(root, "inventory")),
                    maps,
                    readRegistry(field(root, "mazes"), maze -> readMaze(maze, version)));
        } catch (SerializationException | IllegalArgumentException exception) {
            throw new IOException("Invalid save file", exception);
        }
    }

    /**
     * Reads purchase totals, defaulting newer fields for saves written before they were introduced.
     *
     * <p>Time: O(n) average and worst case for n fields in the economy object.<br>
     * Space: O(1) average and worst case.
     */
    private static Economy readEconomy(JsonValue economy, int version) {
        return new Economy(
                integer(field(economy, "strength")),
                integer(field(economy, "speed")),
                bool(field(economy, "routeGuide")),
                bool(field(economy, "notebook")),
                version >= 6 && bool(field(economy, "calculator")),
                version >= 7 ? integer(field(economy, "potionXp")) : 0);
    }

    /** Reads an effect duration, defaulting missing values to zero, in O(1) average and worst-case time and space. */
    private static float effectSeconds(JsonValue value) {
        if (value == null) return 0f;
        if (!value.isNumber()) throw new IllegalArgumentException("Expected an effect duration");
        return value.asFloat();
    }

    /**
     * Streams player, inventory, room, and maze records into the file.
     *
     * <p>Time: O(n) average and worst case for n bytes written.<br>
     * Space: O(h) average and worst case for h levels of maze recursion, plus I/O buffers.
     */
    private static void writeSnapshot(JsonWriter json, SaveGame save) throws IOException {
        json.object().set("version", VERSION);
        var player = save.player();
        json.object("player")
                .set("mapId", player.mapId())
                .set("health", player.health())
                .set("earnedXp", player.earnedXp())
                .set("strengthPotionSeconds", player.strengthPotionSeconds())
                .set("speedPotionSeconds", player.speedPotionSeconds());
        if (player.necklaceDefenseSeconds() > 0f || player.necklaceCooldownSeconds() > 0f) {
            json.set("necklaceDefenseSeconds", player.necklaceDefenseSeconds()).set("necklaceCooldownSeconds", player.necklaceCooldownSeconds());
        }
        writePosition(json, "position", player.position());
        writePosition(json, "respawn", player.respawn());
        var economy = player.economy();
        json.object("economy")
                .set("strength", economy.strength())
                .set("speed", economy.speed())
                .set("routeGuide", economy.routeGuide())
                .set("notebook", economy.notebook())
                .set("calculator", economy.calculator())
                .set("potionXp", economy.potionXp())
                .pop();
        json.pop();
        json.object("inventory").set("selectedSlot", save.inventory().selectedSlot()).array("slots");
        for (var stack : save.inventory().slots()) {
            if (stack == null) {
                json.value((String) null);
            } else {
                writeStack(json.object(), stack).pop();
            }
        }
        json.pop().pop().object("maps");
        for (var entry : save.maps().entrySet()) {
            json.object(entry.getKey()).array("drops");
            for (var drop : entry.getValue().drops()) {
                writeStack(json.object(), drop.stack());
                writePosition(json, "position", drop.position());
                json.pop();
            }
            json.pop().array("skeletons");
            for (var skeleton : entry.getValue().skeletonHealth().entrySet()) {
                json.object().set("x", skeleton.getKey().x()).set("y", skeleton.getKey().y()).set("health", skeleton.getValue()).pop();
            }
            json.pop();
            var pacman = entry.getValue().pacman();
            if (pacman != null) {
                json.object("pacman").set("elapsedSeconds", pacman.elapsedSeconds()).set("completed", pacman.completed());
                writeTiles(json, "collected", pacman.collected());
                writeTiles(json, "keySpawns", pacman.keySpawns());
                writeTiles(json, "carriedKeys", pacman.carriedKeys());
                json.pop();
            }
            var memoization = entry.getValue().memoization();
            if (memoization != null) {
                json.object("memoization").set("seed", memoization.seed()).set("hasFinalSum", memoization.hasFinalSum());
                writeTiles(json, "doors", memoization.doorTiles());
                json.array("unlocked");
                for (int number : memoization.unlocked()) {
                    json.value(number);
                }
                json.pop();
                if (!memoization.notes().isEmpty()) {
                    json.array("notes");
                    for (String note : memoization.notes()) {
                        json.value(note);
                    }
                    json.pop();
                }
                json.pop();
            }
            var boss = entry.getValue().boss();
            if (boss != null) {
                json.object("boss")
                        .set("health", boss.health())
                        .set("warmupRemaining", boss.warmupRemaining())
                        .set("waveRespawnRemaining", boss.waveRespawnRemaining())
                        .array("summons");
                for (var summon : boss.summons()) {
                    json.object().set("x", summon.home().x()).set("y", summon.home().y()).set("health", summon.health()).pop();
                }
                json.pop().pop();
            }
            json.pop();
        }
        json.pop().object("mazes");
        for (var entry : save.mazes().entrySet()) {
            var maze = entry.getValue();
            json.object(entry.getKey())
                    .set("solved", maze.solved())
                    .set("elapsedSeconds", maze.progress().elapsedSeconds())
                    .set("streak", maze.progress().streak())
                    .set("target", maze.puzzle().target())
                    .array("preorder");
            writeNode(json, maze.puzzle().root());
            json.pop().array("pickups");
            for (int xp : maze.progress().pickups()) {
                json.value(xp);
            }
            json.pop().pop();
        }
        json.pop().pop();
    }

    /** Writes one stack's fields in linear time in the length of the item ID and constant auxiliary space. */
    private static JsonWriter writeStack(JsonWriter json, Stack stack) throws IOException {
        return json.set("itemId", stack.itemId()).set("quantity", stack.quantity());
    }

    /** Writes a named coordinate pair. */
    private static void writePosition(JsonWriter json, String name, PlayerSpawn position) throws IOException {
        json.array(name).value(position.x()).value(position.y()).pop();
    }

    /** Writes n tile pairs in O(n) average and worst-case time and O(1) auxiliary space. */
    private static void writeTiles(JsonWriter json, String name, List<Tile> tiles) throws IOException {
        json.array(name);
        for (Tile tile : tiles) {
            json.array().value(tile.x()).value(tile.y()).pop();
        }
        json.pop();
    }

    /**
     * Encodes a subtree with a null marker for each missing child.
     *
     * <p>Time: O(n) average and worst case for n nodes.<br>
     * Space: O(h) average and worst case for h levels of recursion.
     */
    private static void writeNode(JsonWriter json, Node node) throws IOException {
        if (node == null) {
            json.value((String) null);
            return;
        }
        json.value(node.value());
        writeNode(json, node.left());
        writeNode(json, node.right());
    }

    /**
     * Reads a registry keyed by the exact JSON member names.
     *
     * <p>Time: O(n) average and O(n²) worst case for n entries, plus entry decoding.<br>
     * Space: O(n) average and worst case for the map, plus decoded values.
     */
    private static <T> Map<String, T> readRegistry(JsonValue object, Function<JsonValue, T> readEntry) {
        if (!object.isObject()) {
            throw new IllegalArgumentException("Expected object");
        }
        var values = new HashMap<String, T>();
        for (var entry : object) {
            if (values.putIfAbsent(entry.name(), readEntry.apply(entry)) != null) {
                throw new IllegalArgumentException("Duplicate save entry " + entry.name());
            }
        }
        return values;
    }

    /**
     * Reads inventory slots in their original order, including gaps.
     *
     * <p>Time: O(n) average and worst case for n slots and their fields.<br>
     * Space: O(n) average and worst case for the decoded stacks.
     */
    private static InventoryState readInventory(JsonValue inventory) {
        var slots = new ArrayList<Stack>();
        for (var slot : array(field(inventory, "slots"))) {
            slots.add(slot.isNull() ? null : readStack(slot));
        }
        return new InventoryState(slots, integer(field(inventory, "selectedSlot")));
    }

    /**
     * Reads ordered drops, hostile health by spawn tile, and optional puzzle progress.
     *
     * <p>Time: O(n) average and O(n²) worst case for n drops and skeletons.<br>
     * Space: O(n) average and worst case for both collections.
     */
    private static MapState readMap(JsonValue map) {
        var drops = new ArrayList<Drop>();
        for (var drop : array(field(map, "drops"))) {
            drops.add(new Drop(readStack(drop), position(field(drop, "position"))));
        }
        var skeletons = new HashMap<Tile, Integer>();
        for (var skeleton : array(field(map, "skeletons"))) {
            var tile = new Tile(integer(field(skeleton, "x")), integer(field(skeleton, "y")));
            if (skeletons.putIfAbsent(tile, integer(field(skeleton, "health"))) != null) {
                throw new IllegalArgumentException("Duplicate saved skeleton spawn");
            }
        }
        var pacman = optionalField(map, "pacman");
        var memoization = optionalField(map, "memoization");
        var boss = optionalField(map, "boss");
        return new MapState(
                drops,
                skeletons,
                pacman == null ? null : readPacman(pacman),
                memoization == null ? null : readMemoization(memoization),
                boss == null ? null : readBoss(boss));
    }

    /**
     * Reads boss health, opening timing, and summons, starting a fresh wave delay when loading an older save.
     *
     * <p>Time: O(n) average and worst case for n saved summons.<br>
     * Space: O(n) average and worst case for the summon list.
     */
    private static BossState readBoss(JsonValue boss) {
        var remaining = optionalField(boss, "waveRespawnRemaining");
        var warmup = optionalField(boss, "warmupRemaining");
        if (remaining != null && !remaining.isNumber()) throw new IllegalArgumentException("Expected numeric wave respawn time");
        if (warmup != null && !warmup.isNumber()) throw new IllegalArgumentException("Expected numeric boss warmup");
        var summons = new ArrayList<SummonState>();
        for (var entry : array(field(boss, "summons"))) {
            var home = new Tile(integer(field(entry, "x")), integer(field(entry, "y")));
            summons.add(new SummonState(home, integer(field(entry, "health"))));
        }
        return new BossState(
                integer(field(boss, "health")),
                warmup == null ? 0d : warmup.asDouble(),
                remaining == null ? DoveBoss.WAVE_RESPAWN_SECONDS : remaining.asDouble(),
                summons);
    }

    /**
     * Reads timed maze progress and the current key positions.
     *
     * <p>Time: O(n) average and worst case for n visited tiles and a fixed number of keys.<br>
     * Space: O(n) average and worst case.
     */
    private static PacmanRun.Progress readPacman(JsonValue state) {
        var collected = readTiles(field(state, "collected"));
        var elapsed = field(state, "elapsedSeconds");
        if (!elapsed.isNumber()) {
            throw new IllegalArgumentException("Expected numeric Pacman elapsed time");
        }
        return new PacmanRun.Progress(
                collected,
                readTiles(field(state, "keySpawns")),
                readTiles(field(state, "carriedKeys")),
                elapsed.asDouble(),
                bool(field(state, "completed")));
    }

    /**
     * Reads door puzzle progress, treating saves without a clue format flag as legacy progress.
     *
     * <p>Time: O(n) average and O(n²) worst case for n tiles, notes, and unlocks.<br>
     * Space: O(n) average and worst case for the saved progress.
     */
    private static MemoizationPuzzle.Progress readMemoization(JsonValue state) {
        var seed = field(state, "seed");
        if (!seed.isLong()) {
            throw new IllegalArgumentException("Expected an integer door puzzle seed");
        }
        var unlocked = new ArrayList<Integer>();
        for (var number : array(field(state, "unlocked"))) {
            unlocked.add(integer(number));
        }
        var notes = new ArrayList<String>();
        var savedNotes = optionalField(state, "notes");
        if (savedNotes != null) {
            for (var note : array(savedNotes)) {
                // Empty rows are meaningful and are allowed here.
                if (!note.isString()) throw new IllegalArgumentException("Expected a door note");
                notes.add(note.asString());
            }
        }
        var hasFinalSum = optionalField(state, "hasFinalSum");
        return new MemoizationPuzzle.Progress(
                seed.asLong(), readTiles(field(state, "doors")), unlocked, notes, hasFinalSum != null && bool(hasFinalSum));
    }

    /** Reads n integer tile pairs in O(n) average and worst-case time and space. */
    private static List<Tile> readTiles(JsonValue values) {
        var tiles = new ArrayList<Tile>();
        for (var tile : array(values)) {
            if (!tile.isArray() || tile.size != 2) {
                throw new IllegalArgumentException("Expected a tile coordinate pair");
            }
            tiles.add(new Tile(integer(tile.child), integer(tile.last)));
        }
        return tiles;
    }

    /**
     * Rebuilds a maze layout and reads its timer, streak, and remaining XP.
     *
     * <p>Time: O(n + d) average and worst case for n tree entries and d decided forks.<br>
     * Space: O(n + d) average and worst case for the tree, preorder list, and reward history.
     */
    private static MazeState readMaze(JsonValue maze, int version) {
        var preorder = new ArrayList<Integer>();
        for (var node : array(field(maze, "preorder"))) {
            preorder.add(node.isNull() ? null : integer(node));
        }
        boolean solved = bool(field(maze, "solved"));
        var puzzle = TreeMazePuzzle.fromPreorder(preorder, integer(field(maze, "target")));
        if (version == 1) {
            return new MazeState(puzzle, new Progress(solved, 0, 0, List.of()));
        }
        var elapsed = field(maze, "elapsedSeconds");
        if (!elapsed.isNumber()) {
            throw new IllegalArgumentException("Expected numeric maze elapsed time");
        }
        if (version == 2) {
            return new MazeState(puzzle, new Progress(solved, elapsed.asDouble(), 0, List.of()));
        }
        var pickups = new ArrayList<Integer>();
        for (var pickup : array(field(maze, "pickups"))) {
            pickups.add(integer(pickup));
        }
        return new MazeState(puzzle, new Progress(solved, elapsed.asDouble(), integer(field(maze, "streak")), pickups));
    }

    /** Requires a boolean field. */
    private static boolean bool(JsonValue value) {
        if (!value.isBoolean()) {
            throw new IllegalArgumentException("Expected a boolean save field");
        }
        return value.asBoolean();
    }

    /** Reads the two fields of a stack in O(n) time for n object fields and O(1) auxiliary space. */
    private static Stack readStack(JsonValue stack) {
        return new Stack(string(field(stack, "itemId")), integer(field(stack, "quantity")));
    }

    /** Reads an exact two-element coordinate pair. */
    private static PlayerSpawn position(JsonValue value) {
        if (!value.isArray() || value.size != 2 || !value.child.isNumber() || !value.last.isNumber()) {
            throw new IllegalArgumentException("Expected coordinate pair");
        }
        return new PlayerSpawn(value.child.asFloat(), value.last.asFloat());
    }

    /** Finds a required, unique field in O(n) time for n object fields and O(1) auxiliary space. */
    private static JsonValue field(JsonValue object, String name) {
        var result = optionalField(object, name);
        if (result == null) {
            throw new IllegalArgumentException("Missing save field " + name);
        }
        return result;
    }

    /** Finds an optional, unique field in O(n) time for n object fields and O(1) auxiliary space. */
    private static JsonValue optionalField(JsonValue object, String name) {
        JsonValue result = null;
        if (object.isObject()) {
            for (var child : object) {
                if (name.equals(child.name())) {
                    if (result != null) {
                        throw new IllegalArgumentException("Duplicate save field " + name);
                    }
                    result = child;
                }
            }
        }
        return result;
    }

    /** Requires an array. */
    private static JsonValue array(JsonValue value) {
        if (!value.isArray()) {
            throw new IllegalArgumentException("Expected array");
        }
        return value;
    }

    /** Requires a string. */
    private static String string(JsonValue value) {
        if (!value.isString()) {
            throw new IllegalArgumentException("Expected string");
        }
        return value.asString();
    }

    /** Requires a signed 32-bit integer. */
    private static int integer(JsonValue value) {
        if (!value.isLong() || value.asLong() < Integer.MIN_VALUE || value.asLong() > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("Expected integer");
        }
        return value.asInt();
    }
}
