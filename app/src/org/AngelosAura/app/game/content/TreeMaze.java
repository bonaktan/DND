package org.AngelosAura.app.game.content;

import java.util.ArrayList;
import java.util.List;
import org.AngelosAura.app.game.MapTeleport;
import org.AngelosAura.app.game.MapTeleport.Tile;

/**
 * Defines the walkable corridors at one node of the tree maze.
 *
 * <p>Each eastbound arm overlaps the next room's west approach. Heading east, the upper arm is the left turn in the search tree.
 *
 * <p>Time: O(1) average and worst case per tile lookup.<br>
 * Space: O(1) average and worst case for the section geometry.
 */
public record TreeMaze(boolean hasParent, boolean hasLeft, boolean hasRight) {
    public static final int COLUMNS = 50;
    public static final int ROWS = 50;
    public static final int TILE_SIZE = 24;
    public static final Tile ENTRY = new Tile(11, 24);
    public static final Tile END_SIGN = new Tile(27, 25);

    private static final int APPROACH_BOTTOM = 23;
    private static final int PATH_WIDTH = 4;
    private static final int LEFT_BOTTOM = 37;
    private static final int RIGHT_BOTTOM = 9;
    private static final int WEST_CROSSING = 10;
    private static final int EAST_CROSSING = 38;
    private static final Tile FORK_SIGN = new Tile(22, 25);
    private static final List<Tile> HOSTILE_POSITIONS =
            List.of(
                    new Tile(20, 24),
                    new Tile(16, 25),
                    new Tile(22, 25),
                    new Tile(18, 24),
                    new Tile(21, 25),
                    new Tile(17, 24),
                    new Tile(19, 25),
                    new Tile(23, 24));

    private static final List<Tile> PREVIOUS_HOSTILE_POSITIONS =
            List.of(
                    new Tile(18, 17),
                    new Tile(14, 18),
                    new Tile(22, 18),
                    new Tile(11, 17),
                    new Tile(25, 17),
                    new Tile(16, 19),
                    new Tile(20, 19),
                    new Tile(18, 18),
                    new Tile(17, 17),
                    new Tile(19, 17),
                    new Tile(17, 18),
                    new Tile(19, 18),
                    new Tile(17, 19),
                    new Tile(19, 19),
                    new Tile(18, 19));

    /** Returns whether this section has any child corridors. */
    public boolean hasChildren() {
        return hasLeft || hasRight;
    }

    /** Returns the world tile used for the room's number and sign. */
    public Tile sign() {
        return hasChildren() ? FORK_SIGN : END_SIGN;
    }

    /**
     * Returns whether a tile is on an open corridor in the selected forest template.
     *
     * <p>Checks the horizontal bands and connecting stem using bounds measured from the bottom-left of the maps.
     *
     * <p>Time: O(1) average and worst case.<br>
     * Space: O(1) average and worst case.
     */
    public boolean isFloor(int x, int y) {
        if (x < (hasParent ? 0 : 8) || x >= COLUMNS) {
            return false;
        }
        if (y >= APPROACH_BOTTOM && y < APPROACH_BOTTOM + PATH_WIDTH) {
            return x <= (hasChildren() ? 24 : 28);
        }
        if (hasLeft && y >= APPROACH_BOTTOM + PATH_WIDTH && y < LEFT_BOTTOM) {
            return x >= 20 && x <= 24;
        }
        if (hasRight && y >= RIGHT_BOTTOM + PATH_WIDTH && y < APPROACH_BOTTOM) {
            return x >= 20 && x <= 24;
        }
        return x >= 20
                && ((hasLeft && y >= LEFT_BOTTOM && y < LEFT_BOTTOM + PATH_WIDTH)
                        || (hasRight && y >= RIGHT_BOTTOM && y < RIGHT_BOTTOM + PATH_WIDTH));
    }

    /** Returns whether the player is near the junction where skeletons can pursue. */
    public static boolean inEncounterArea(float x, float y) {
        return x >= 14 && x <= 26 && y >= APPROACH_BOTTOM - 1 && y <= APPROACH_BOTTOM + PATH_WIDTH + 1;
    }

    /**
     * Selects distinct walkable spawn positions for the encounter at this depth.
     *
     * <p>Uses the west approach shared by forks and dead ends.
     *
     * <p>Time: O(1) average and worst case for up to eight spawns.<br>
     * Space: O(1) average and worst case for the list view.
     */
    public List<Tile> hostilePositions(int depth) {
        return HOSTILE_POSITIONS.subList(0, Math.min(depth, HOSTILE_POSITIONS.size()));
    }

    /**
     * Returns the previous spawn tiles in encounter order for restoring saves from the northbound maze.
     *
     * <p>Filters the old placement list by the old junction width for this section's child links.
     *
     * <p>Time: O(1) average and worst case for the fixed spawn list.<br>
     * Space: O(1) average and worst case for the result.
     */
    public List<Tile> previousHostilePositions() {
        int left = hasLeft ? 8 : 17;
        int right = hasRight ? 28 : 19;
        return PREVIOUS_HOSTILE_POSITIONS.stream().filter(tile -> tile.x() >= left && tile.x() <= right).toList();
    }

    /**
     * Creates eastbound child crossings and the optional westbound parent crossing.
     *
     * <p>Arrivals preserve the player's lane and lie one tile past the reverse trigger. Opposite trips apply inverse translations to the player's
     * sub-tile position and camera.
     *
     * <p>Time: O(d) average and worst case for d address characters with a fixed corridor width.<br>
     * Space: O(d) average and worst case for destination IDs and a fixed-size trigger list.
     */
    public List<MapTeleport> teleports(String id) {
        int separator = id.indexOf('/');
        String children = separator < 0 ? id + '/' : id;
        String left = children + 'L';
        String right = children + 'R';
        var exits = new ArrayList<MapTeleport>(3 * PATH_WIDTH);
        for (int lane = 0; lane < PATH_WIDTH; lane++) {
            var arrival = new Tile(WEST_CROSSING + 1, APPROACH_BOTTOM + lane);
            if (hasLeft) {
                exits.add(new MapTeleport(new Tile(EAST_CROSSING, LEFT_BOTTOM + lane), left, arrival));
            }
            if (hasRight) {
                exits.add(new MapTeleport(new Tile(EAST_CROSSING, RIGHT_BOTTOM + lane), right, arrival));
            }
        }
        if (hasParent) {
            int last = id.length() - 1;
            String parent = id.substring(0, last == separator + 1 ? separator : last);
            int armBottom = id.charAt(last) == 'L' ? LEFT_BOTTOM : RIGHT_BOTTOM;
            for (int lane = 0; lane < PATH_WIDTH; lane++) {
                exits.add(new MapTeleport(new Tile(WEST_CROSSING, APPROACH_BOTTOM + lane), parent, new Tile(EAST_CROSSING - 1, armBottom + lane)));
            }
        }
        return List.copyOf(exits);
    }
}
