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
import java.util.Map;
import java.util.function.Function;
import org.AngelosAura.app.game.MapTeleport.Tile;
import org.AngelosAura.app.game.SaveGame;
import org.AngelosAura.app.game.SaveGame.Drop;
import org.AngelosAura.app.game.SaveGame.InventoryState;
import org.AngelosAura.app.game.SaveGame.MapState;
import org.AngelosAura.app.game.SaveGame.MazeState;
import org.AngelosAura.app.game.SaveGame.PlayerState;
import org.AngelosAura.app.game.SaveGame.Stack;
import org.AngelosAura.app.game.content.GameAssets.PlayerSpawn;
import org.AngelosAura.app.game.content.TreeMazePuzzle;
import org.AngelosAura.app.game.content.TreeMazePuzzle.Node;

/**
 * Reads and atomically replaces the desktop game's single save slot.
 *
 * <p>The versioned JSON format stores content IDs, scalar values, and a preorder stream for each maze.
 *
 * <p>Time: O(n) average and O(n²) worst case for n bytes of ordinary save data, plus filesystem I/O.<br>
 * Space: O(n) average and worst case for parsed values and the decoded snapshot.
 */
final class SaveStore {
    private static final int VERSION = 1;
    private final Path path;

    /** Uses the supplied save file within its own directory in O(n) time and space for a path of length n. */
    SaveStore(Path path) {
        this.path = path.toAbsolutePath().normalize();
    }

    /** Reports whether the slot has a file in O(1) time and space apart from filesystem lookup. */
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
     * <p>Checks field types and duplicate identifiers before the snapshot reaches the running game.
     *
     * <p>Time: O(n) average and O(n²) worst case for n save bytes including hash lookups.<br>
     * Space: O(n) average and worst case for the parser and snapshot.
     */
    SaveGame read() throws IOException {
        try {
            var root = new JsonReader().parse(Files.readString(path));
            int version = integer(field(root, "version"));
            if (version != VERSION) {
                throw new IOException("Unsupported save version " + version);
            }
            var player = field(root, "player");
            return new SaveGame(
                    new PlayerState(
                            string(field(player, "mapId")),
                            position(field(player, "position")),
                            position(field(player, "respawn")),
                            integer(field(player, "health"))),
                    readInventory(field(root, "inventory")),
                    readRegistry(field(root, "maps"), SaveStore::readMap),
                    readRegistry(field(root, "mazes"), SaveStore::readMaze));
        } catch (SerializationException | IllegalArgumentException exception) {
            throw new IOException("Invalid save file", exception);
        }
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
        json.object("player").set("mapId", player.mapId()).set("health", player.health());
        writePosition(json, "position", player.position());
        writePosition(json, "respawn", player.respawn());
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
            json.pop().pop();
        }
        json.pop().object("mazes");
        for (var entry : save.mazes().entrySet()) {
            var maze = entry.getValue();
            json.object(entry.getKey()).set("solved", maze.solved()).set("target", maze.puzzle().target()).array("preorder");
            writeNode(json, maze.puzzle().root());
            json.pop().pop();
        }
        json.pop().pop();
    }

    /** Writes one stack's fields in linear time in the length of the item ID and constant auxiliary space. */
    private static JsonWriter writeStack(JsonWriter json, Stack stack) throws IOException {
        return json.set("itemId", stack.itemId()).set("quantity", stack.quantity());
    }

    /** Writes a named coordinate pair in O(1) time and space. */
    private static void writePosition(JsonWriter json, String name, PlayerSpawn position) throws IOException {
        json.array(name).value(position.x()).value(position.y()).pop();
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
     * Reads ordered drops and associates skeleton health with spawn tiles.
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
        return new MapState(drops, skeletons);
    }

    /**
     * Rebuilds a maze layout and reads its completion flag.
     *
     * <p>Time: O(n) average and worst case for n tree entries.<br>
     * Space: O(n) average and worst case for the tree and temporary preorder list.
     */
    private static MazeState readMaze(JsonValue maze) {
        var preorder = new ArrayList<Integer>();
        for (var node : array(field(maze, "preorder"))) {
            preorder.add(node.isNull() ? null : integer(node));
        }
        var solved = field(maze, "solved");
        if (!solved.isBoolean()) {
            throw new IllegalArgumentException("Expected boolean maze state");
        }
        return new MazeState(TreeMazePuzzle.fromPreorder(preorder, integer(field(maze, "target"))), solved.asBoolean());
    }

    /** Reads the two fields of a stack in O(n) time for n object fields and O(1) auxiliary space. */
    private static Stack readStack(JsonValue stack) {
        return new Stack(string(field(stack, "itemId")), integer(field(stack, "quantity")));
    }

    /** Reads an exact two-element coordinate pair in O(1) time and space. */
    private static PlayerSpawn position(JsonValue value) {
        if (!value.isArray() || value.size != 2 || !value.child.isNumber() || !value.last.isNumber()) {
            throw new IllegalArgumentException("Expected coordinate pair");
        }
        return new PlayerSpawn(value.child.asFloat(), value.last.asFloat());
    }

    /** Finds a required, unique field in O(n) time for n object fields and O(1) auxiliary space. */
    private static JsonValue field(JsonValue object, String name) {
        if (object.isObject()) {
            JsonValue result = null;
            for (var child : object) {
                if (name.equals(child.name())) {
                    if (result != null) {
                        throw new IllegalArgumentException("Duplicate save field " + name);
                    }
                    result = child;
                }
            }
            if (result != null) {
                return result;
            }
        }
        throw new IllegalArgumentException("Missing save field " + name);
    }

    /** Requires an array in O(1) time and space. */
    private static JsonValue array(JsonValue value) {
        if (!value.isArray()) {
            throw new IllegalArgumentException("Expected array");
        }
        return value;
    }

    /** Requires a string in O(1) time and space. */
    private static String string(JsonValue value) {
        if (!value.isString()) {
            throw new IllegalArgumentException("Expected string");
        }
        return value.asString();
    }

    /** Requires a signed 32-bit integer in O(1) time and space. */
    private static int integer(JsonValue value) {
        if (!value.isLong() || value.asLong() < Integer.MIN_VALUE || value.asLong() > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("Expected integer");
        }
        return value.asInt();
    }
}
