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
    static final double TARGET_RADIUS = 1.5;

    private static final int APPROACH_BOTTOM = 23;
    private static final int PATH_WIDTH = 4;
    private static final int LEFT_BOTTOM = 37;
    private static final int RIGHT_BOTTOM = 9;
    private static final int STEM_START = 20;
    private static final int STEM_END = 25;
    public static final Tile XP_PICKUP = new Tile(STEM_START - 3, APPROACH_BOTTOM + PATH_WIDTH / 2);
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
            return x < (hasChildren() ? STEM_END : 29);
        }
        if (hasLeft && y >= APPROACH_BOTTOM + PATH_WIDTH && y < LEFT_BOTTOM) {
            return x >= STEM_START && x < STEM_END;
        }
        if (hasRight && y >= RIGHT_BOTTOM + PATH_WIDTH && y < APPROACH_BOTTOM) {
            return x >= STEM_START && x < STEM_END;
        }
        return x >= STEM_START
                && ((hasLeft && y >= LEFT_BOTTOM && y < LEFT_BOTTOM + PATH_WIDTH)
                        || (hasRight && y >= RIGHT_BOTTOM && y < RIGHT_BOTTOM + PATH_WIDTH));
    }

    /**
     * Reports whether the player's center has moved a tile into the selected arm.
     *
     * <p>The tile of clearance keeps adjustments on the shared approach from counting as a turn.
     *
     * <p>Time: O(1) average and worst case.<br>
     * Space: O(1) average and worst case.
     */
    boolean tookArm(float x, float y, boolean left) {
        float centerY = y + 0.5f;
        return x + 0.5f >= STEM_START && (left ? hasLeft && centerY >= APPROACH_BOTTOM + PATH_WIDTH + 1 : hasRight && centerY <= APPROACH_BOTTOM - 1);
    }

    /**
     * Checks whether the player crosses the pickup area during a movement step.
     *
     * <p>The area spans the only walkable corridor at this X coordinate. Checking both endpoints catches steps that pass over the pickup.
     *
     * <p>Time: O(1) average and worst case.<br>
     * Space: O(1) average and worst case.
     */
    static boolean touchesXp(float previousX, float x) {
        return Math.min(previousX, x) <= XP_PICKUP.x() + 0.85f && Math.max(previousX, x) >= XP_PICKUP.x() - 0.85f;
    }

    /**
     * Estimates the shortest point-player distance from the standard entrance to the target's reach radius.
     *
     * <p>The route cuts each bend at the two inside corners of the stem. Across a seam, the previous arm and next approach form a single straight
     * corridor, so consecutive turns can share a lane or need a diagonal across it. The estimate ignores the collision footprint and turning inertia.
     *
     * <p>Time: O(d) average and worst case for d turns.<br>
     * Space: O(1) average and worst case beyond the turn sequence.
     */
    static double minimumTravelDistance(String turns) {
        double x = ENTRY.x() + 0.5;
        double y = ENTRY.y() + 0.5;
        double distance = 0;
        for (int index = 0; index < turns.length(); index++) {
            boolean left = turns.charAt(index) == 'L';
            int approachEdge = left ? APPROACH_BOTTOM + PATH_WIDTH : APPROACH_BOTTOM;
            int armEdge = left ? LEFT_BOTTOM : RIGHT_BOTTOM + PATH_WIDTH;
            distance += Math.hypot(STEM_START - x, approachEdge - y) + Math.hypot(STEM_END - STEM_START, armEdge - approachEdge);
            x = STEM_END + (WEST_CROSSING + 1 - EAST_CROSSING);
            y = left ? APPROACH_BOTTOM : APPROACH_BOTTOM + PATH_WIDTH;
        }
        return Math.hypot(END_SIGN.x() + 0.5 - x, END_SIGN.y() + 0.5 - y) + distance - TARGET_RADIUS;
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
