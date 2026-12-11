package org.AngelosAura.app.game.content;

import java.util.ArrayList;
import java.util.List;
import org.AngelosAura.app.game.MapTeleport;
import org.AngelosAura.app.game.MapTeleport.Tile;

/**
 * Defines the walkable corridors at one node of the tree maze.
 *
 * <p>Each available north arm overlaps its child's approach, keeping the terrain aligned around hidden crossings.
 *
 * <p>Time: O(1) average and worst case per tile lookup.<br>
 * Space: O(1) average and worst case for the section geometry.
 */
public record TreeMaze(boolean hasParent, boolean hasLeft, boolean hasRight) {
    public static final int COLUMNS = 37;
    public static final int ROWS = 38;
    public static final Tile ENTRY = new Tile(COLUMNS / 2, 1);
    public static final Tile SIGN = new Tile(ENTRY.x(), 19);

    private static final int HALF_PATH_WIDTH = 1;
    private static final int LEFT_ARM_X = 9;
    private static final int RIGHT_ARM_X = COLUMNS - 1 - LEFT_ARM_X;
    private static final int JUNCTION_BOTTOM = SIGN.y() - 2;
    private static final int NORTH_CROSSING = 28;
    private static final int SOUTH_CROSSING = 9;
    private static final List<Tile> HOSTILE_POSITIONS =
            List.of(
                    new Tile(ENTRY.x(), JUNCTION_BOTTOM),
                    new Tile(ENTRY.x() - 4, JUNCTION_BOTTOM + 1),
                    new Tile(ENTRY.x() + 4, JUNCTION_BOTTOM + 1),
                    new Tile(ENTRY.x() - 7, JUNCTION_BOTTOM),
                    new Tile(ENTRY.x() + 7, JUNCTION_BOTTOM),
                    new Tile(ENTRY.x() - 2, JUNCTION_BOTTOM + 2),
                    new Tile(ENTRY.x() + 2, JUNCTION_BOTTOM + 2),
                    new Tile(ENTRY.x(), JUNCTION_BOTTOM + 1),
                    new Tile(ENTRY.x() - 1, JUNCTION_BOTTOM),
                    new Tile(ENTRY.x() + 1, JUNCTION_BOTTOM),
                    new Tile(ENTRY.x() - 1, JUNCTION_BOTTOM + 1),
                    new Tile(ENTRY.x() + 1, JUNCTION_BOTTOM + 1),
                    new Tile(ENTRY.x() - 1, JUNCTION_BOTTOM + 2),
                    new Tile(ENTRY.x() + 1, JUNCTION_BOTTOM + 2),
                    new Tile(ENTRY.x(), JUNCTION_BOTTOM + 2));

    private static final int MAX_HOSTILES = 8;

    /** Returns whether an in-bounds tile belongs to the approach, junction, or either upward arm. */
    public boolean isFloor(int x, int y) {
        if (y < JUNCTION_BOTTOM) {
            return (y > 0 || hasParent) && Math.abs(x - ENTRY.x()) <= HALF_PATH_WIDTH;
        }
        if (y <= SIGN.y()) {
            int left = hasLeft ? LEFT_ARM_X : ENTRY.x();
            int right = hasRight ? RIGHT_ARM_X : ENTRY.x();
            return x >= left - HALF_PATH_WIDTH && x <= right + HALF_PATH_WIDTH;
        }
        return (hasLeft && Math.abs(x - LEFT_ARM_X) <= HALF_PATH_WIDTH) || (hasRight && Math.abs(x - RIGHT_ARM_X) <= HALF_PATH_WIDTH);
    }

    /** Returns whether skeletons can pursue a player at this distance along the fork, away from either crossing. */
    public static boolean inEncounterArea(float y) {
        return y >= JUNCTION_BOTTOM && y <= SIGN.y() + 2;
    }

    /**
     * Selects distinct walkable spawn positions for the encounter at this depth.
     *
     * <p>Scans a fixed set of positions, favoring the junction and using the center of the corridor when one or both arms are closed.
     *
     * <p>Time: O(1) average and worst case for a fixed number of positions.<br>
     * Space: O(1) average and worst case for up to eight spawns.
     */
    public List<Tile> hostilePositions(int depth) {
        return HOSTILE_POSITIONS.stream().filter(tile -> isFloor(tile.x(), tile.y())).limit(Math.min(depth, MAX_HOSTILES)).toList();
    }

    /**
     * Creates the available northbound child crossings and the optional southbound parent crossing.
     *
     * <p>Appends a direction for a child and removes the last direction for a parent. Arrival tiles retain the lane and lie just past the reverse
     * trigger. Opposite trips apply inverse translations so the player's sub-tile position and camera can be carried through the same corridor.
     *
     * <p>Time: O(d) average and worst case to copy d address characters with a fixed corridor width.<br>
     * Space: O(d) average and worst case for destination IDs and a fixed-size trigger list.
     */
    public List<MapTeleport> teleports(String id) {
        int separator = id.indexOf('/');
        String children = separator < 0 ? id + '/' : id;
        String left = children + 'L';
        String right = children + 'R';
        var exits = new ArrayList<MapTeleport>(9);
        for (int offset = -HALF_PATH_WIDTH; offset <= HALF_PATH_WIDTH; offset++) {
            var arrival = new Tile(ENTRY.x() + offset, SOUTH_CROSSING + 1);
            if (hasLeft) {
                exits.add(new MapTeleport(new Tile(LEFT_ARM_X + offset, NORTH_CROSSING), left, arrival));
            }
            if (hasRight) {
                exits.add(new MapTeleport(new Tile(RIGHT_ARM_X + offset, NORTH_CROSSING), right, arrival));
            }
        }
        if (hasParent) {
            int last = id.length() - 1;
            String parent = id.substring(0, last == separator + 1 ? separator : last);
            int armX = id.charAt(last) == 'L' ? LEFT_ARM_X : RIGHT_ARM_X;
            for (int offset = -HALF_PATH_WIDTH; offset <= HALF_PATH_WIDTH; offset++) {
                exits.add(new MapTeleport(new Tile(ENTRY.x() + offset, SOUTH_CROSSING), parent, new Tile(armX + offset, NORTH_CROSSING - 1)));
            }
        }
        return List.copyOf(exits);
    }
}
