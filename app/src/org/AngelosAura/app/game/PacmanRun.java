package org.AngelosAura.app.game;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ThreadLocalRandom;
import org.AngelosAura.app.game.MapTeleport.Tile;
import org.AngelosAura.app.game.TileCollisions.MobCollisions;

/**
 * Tracks timed maze objectives and collectable XP on the player's reachable tile grid.
 *
 * <p>Bit sets index reachable cells, touched orbs, and carried keys. Five locations start at authored cells and move when carried keys are lost.
 *
 * <p>Time: O(n) grid work at setup for n map tiles, plus collision queries. Collection takes O(s) average and worst case for s cells in the swept
 * bounds.<br>
 * Space: O(n) average and worst case for the grid.
 */
public final class PacmanRun {
    private static final int MAX_BONUS = 10;
    private static final int STARTING_XP = 240;
    public static final String KEY_ITEM_ID = "emerald-key";
    private static final double ORB_RADIUS = 0.68;
    private static final double PLAYER_ORB_RADIUS = 0.12;
    private static final double ORB_REACH = ORB_RADIUS + PLAYER_ORB_RADIUS;
    private static final double KEY_REACH = 0.5;

    /** Holds the five keys, four chaser homes, gate location, and time benchmark for a maze. */
    public record Rules(List<Tile> checkpoints, List<Tile> chaserSpawns, Path skeletonTexture, int parSeconds, Tile gate) {
        /** Uses the exit tile as the gate when no entrance tile is authored in O(1) time for the fixed point lists. */
        public Rules(List<Tile> checkpoints, List<Tile> chaserSpawns, Path skeletonTexture, int parSeconds) {
            this(checkpoints, chaserSpawns, skeletonTexture, parSeconds, null);
        }

        /** Snapshots and validates the fixed-size point lists in O(1) average and worst-case time and space. */
        public Rules {
            checkpoints = List.copyOf(checkpoints);
            chaserSpawns = List.copyOf(chaserSpawns);
            Objects.requireNonNull(skeletonTexture);
            if (checkpoints.size() != 5
                    || new HashSet<>(checkpoints).size() != 5
                    || chaserSpawns.size() != 4
                    || new HashSet<>(chaserSpawns).size() != 4
                    || parSeconds <= 0) {
                throw new IllegalArgumentException("Pacman requires five distinct checkpoints, four distinct chaser spawns, and a positive par time");
            }
        }
    }

    /**
     * Stores touched orbs, current key locations, carried keys, and timed maze progress.
     *
     * <p>Time: O(n) average and worst case for n touched orbs and a fixed number of keys.<br>
     * Space: O(n) average and worst case for the immutable snapshots.
     */
    public record Progress(List<Tile> collected, List<Tile> keySpawns, List<Tile> carriedKeys, double elapsedSeconds, boolean completed) {
        /**
         * Copies and validates the saved pickup state.
         *
         * <p>Time: O(n) average and worst case for n touched orbs and a fixed number of keys.<br>
         * Space: O(n) average and worst case for the immutable snapshots.
         */
        public Progress {
            collected = List.copyOf(collected);
            keySpawns = List.copyOf(keySpawns);
            carriedKeys = List.copyOf(carriedKeys);
            if (keySpawns.size() != 5
                    || new HashSet<>(keySpawns).size() != 5
                    || carriedKeys.size() > 5
                    || new HashSet<>(carriedKeys).size() != carriedKeys.size()
                    || !keySpawns.containsAll(carriedKeys)
                    || !Double.isFinite(elapsedSeconds)
                    || elapsedSeconds < 0) {
                throw new IllegalArgumentException("Invalid Pacman progress");
            }
        }
    }

    private final int columns;
    private final int rows;
    private final Rules rules;
    private final Tile exit;
    private final Inventory inventory;
    private final BitSet orbCells;
    private final BitSet keyCells = new BitSet();
    private final BitSet collectedOrbs = new BitSet();
    private final BitSet carriedKeys = new BitSet();
    private final int reachableCount;
    private List<Tile> keySpawns;
    private int collectedOrbCount;
    private double elapsedSeconds;
    private boolean completed;

    /**
     * Finds the entrance's connected component and checks that all objectives are reachable.
     *
     * <p>Uses the same footprint and swept edges as normal movement. The entrance itself is collected during the first gameplay frame.
     *
     * <p>Time: O(n) average and worst case for n map tiles, plus collision queries.<br>
     * Space: O(n) average and worst case for the bit sets and temporary queue.
     */
    PacmanRun(int columns, int rows, MobCollisions collisions, float x, float y, Rules rules, Tile exit, Inventory inventory) {
        this.columns = columns;
        this.rows = rows;
        this.rules = rules;
        this.exit = exit;
        this.inventory = inventory;
        orbCells = reachableCells(collisions, x, y);
        reachableCount = orbCells.cardinality();
        if (!isReachable(exit.x(), exit.y())) {
            throw new IllegalArgumentException("Pacman exit must be reachable from the entrance");
        }
        setKeySpawns(rules.checkpoints());
    }

    /**
     * Installs the current key locations and rebuilds their lookup grid.
     *
     * <p>Time: O(n) average and worst case to clear the grid for n tiles, plus the fixed number of keys.<br>
     * Space: O(n) average and worst case for the lookup grid.
     */
    private void setKeySpawns(List<Tile> locations) {
        for (Tile key : locations) {
            if (key.equals(exit) || key.equals(gate()) || !isReachable(key.x(), key.y())) {
                throw new IllegalArgumentException("Pacman key location is blocked: " + key);
            }
        }
        keySpawns = List.copyOf(locations);
        keyCells.clear();
        for (Tile key : keySpawns) {
            keyCells.set(key.y() * columns + key.x());
        }
    }

    /**
     * Labels the reachable tile origins by breadth-first traversal.
     *
     * <p>A flat queue starts at any grid origins touching the entrance that its footprint can reach. Diagonal edges are accepted only when the
     * footprint can sweep directly between both origins.
     *
     * <p>Time: O(n) average and worst case for n map tiles, plus collision queries.<br>
     * Space: O(n) average and worst case.
     */
    private BitSet reachableCells(MobCollisions collisions, float startX, float startY) {
        int size = Math.multiplyExact(columns, rows);
        var reachable = new BitSet(size);
        var queue = new int[size];
        int first = 0;
        int end = 0;
        for (int y = Math.max(0, (int) Math.floor(startY)); y <= Math.min(rows - 1, (int) Math.ceil(startY)); y++) {
            for (int x = Math.max(0, (int) Math.floor(startX)); x <= Math.min(columns - 1, (int) Math.ceil(startX)); x++) {
                if (collisions.clearPath(startX, startY, x, y)) {
                    int tile = y * columns + x;
                    reachable.set(tile);
                    queue[end++] = tile;
                }
            }
        }
        while (first < end) {
            int current = queue[first++];
            int x = current % columns;
            int y = current / columns;
            for (int ny = Math.max(0, y - 1); ny <= Math.min(rows - 1, y + 1); ny++) {
                for (int nx = Math.max(0, x - 1); nx <= Math.min(columns - 1, x + 1); nx++) {
                    int next = ny * columns + nx;
                    if (!reachable.get(next) && collisions.clearPath(x, y, nx, ny)) {
                        reachable.set(next);
                        queue[end++] = next;
                    }
                }
            }
        }
        return reachable;
    }

    /** Advances the active gameplay clock in O(1) average and worst-case time and space. */
    void advance(float seconds) {
        if (!completed) {
            elapsedSeconds += seconds;
        }
    }

    /**
     * Collects pickups near the swept player center using map-local radii.
     *
     * <p>Projects each pickup onto the swept center segment and checks terrain visibility. Orb contact uses the sum of the orb and player pickup
     * radii. A key moves into inventory only when its stack fits.
     *
     * <p>Time: O(n) average and worst case for n cells in the expanded bounds, plus terrain queries.<br>
     * Space: O(1) beyond collision scratch.
     */
    void collectAlong(float startX, float startY, float endX, float endY, TileCollisions terrain) {
        double dx = (double) endX - startX;
        double dy = (double) endY - startY;
        double lengthSquared = dx * dx + dy * dy;
        int bottom = Math.max(0, (int) Math.ceil(Math.min(startY, endY) - ORB_REACH));
        int top = Math.min(rows - 1, (int) Math.floor(Math.max(startY, endY) + ORB_REACH));
        int left = Math.max(0, (int) Math.ceil(Math.min(startX, endX) - ORB_REACH));
        int right = Math.min(columns - 1, (int) Math.floor(Math.max(startX, endX) + ORB_REACH));
        for (int y = bottom; y <= top; y++) {
            for (int x = left; x <= right; x++) {
                int index = y * columns + x;
                boolean key = keyCells.get(index);
                if (!orbCells.get(index) || (key ? carriedKeys.get(index) : collectedOrbs.get(index))) {
                    continue;
                }
                double t = lengthSquared == 0 ? 0 : Math.clamp(((x - startX) * dx + (y - startY) * dy) / lengthSquared, 0, 1);
                double nearX = startX + t * dx;
                double nearY = startY + t * dy;
                double reach = key ? KEY_REACH : ORB_REACH;
                if (Math.hypot(x - nearX, y - nearY) <= reach
                        && terrain.clearPath((float) (nearX + 0.5), (float) (nearY + 0.5), x + 0.5f, y + 0.5f)
                        && (!key || inventory.setQuestItemCount(KEY_ITEM_ID, reachedCheckpoints() + 1))) {
                    if (key) {
                        carriedKeys.set(index);
                    } else {
                        collectedOrbs.set(index);
                        collectedOrbCount++;
                    }
                }
            }
        }
    }

    /**
     * Reports whether an untouched orb occupies the cell.
     *
     * <p>Time: O(1) average and worst case.<br>
     * Space: O(1) average and worst case.
     */
    public boolean hasOrb(int x, int y) {
        int index = y * columns + x;
        return isReachable(x, y) && !keyCells.get(index) && !collectedOrbs.get(index);
    }

    /**
     * Reports whether the key at a current spawn location remains on the ground.
     *
     * <p>Time: O(1) average and worst case.<br>
     * Space: O(1) average and worst case.
     */
    public boolean hasKey(Tile tile) {
        int index = tile.y() * columns + tile.x();
        return isReachable(tile.x(), tile.y()) && keyCells.get(index) && !carriedKeys.get(index);
    }

    /**
     * Checks whether a tile is within the reachable maze grid.
     *
     * <p>Time: O(1) average and worst case.<br>
     * Space: O(1) average and worst case.
     */
    private boolean isReachable(int x, int y) {
        return x >= 0 && x < columns && y >= 0 && y < rows && orbCells.get(y * columns + x);
    }

    /** Returns the remaining level XP in O(1) time and space for the fixed key count. */
    public int remainingXp() {
        return Math.max(0, STARTING_XP - collectedOrbs());
    }

    /**
     * Returns the five current checkpoint locations.
     *
     * <p>Time: O(1) average and worst case.<br>
     * Space: O(1) average and worst case.
     */
    public List<Tile> checkpoints() {
        return keySpawns;
    }

    /** Returns the center exit tile in O(1) time and space. */
    public Tile exit() {
        return exit;
    }

    /** Returns the tile that blocks entry to the center enclosure in O(1) time and space. */
    public Tile gate() {
        return rules.gate() == null ? exit : rules.gate();
    }

    /** Counts reached checkpoints in O(1) average and worst-case time and space for the fixed list of five. */
    public int reachedCheckpoints() {
        int count = 0;
        for (Tile point : checkpoints()) {
            if (carriedKeys.get(point.y() * columns + point.x())) {
                count++;
            }
        }
        return count;
    }

    /** Reports whether the player can leave in O(1) average and worst-case time and space. */
    public boolean exitUnlocked() {
        return completed || reachedCheckpoints() == checkpoints().size();
    }

    /**
     * Returns the number of orbs touched during this run.
     *
     * <p>Time: O(1) average and worst case.<br>
     * Space: O(1) average and worst case.
     */
    public int collectedOrbs() {
        return collectedOrbCount;
    }

    /**
     * Counts touched and available orbs, excluding untouched orbs displaced by the current keys.
     *
     * <p>Time: O(1) average and worst case for the fixed number of keys.<br>
     * Space: O(1) average and worst case.
     */
    public int totalOrbs() {
        int count = reachableCount;
        for (Tile key : keySpawns) {
            if (!collectedOrbs.get(key.y() * columns + key.x())) {
                count--;
            }
        }
        return count;
    }

    /** Returns the current or finished time in O(1) average and worst-case time and space. */
    public double elapsedSeconds() {
        return elapsedSeconds;
    }

    /** Reports whether the timed exit bonus was paid in O(1) average and worst-case time and space. */
    public boolean completed() {
        return completed;
    }

    /** Computes the rounded time bonus in O(1) average and worst-case time and space. */
    public int timeBonus() {
        return (int) Math.ceil(MAX_BONUS * (rules.parSeconds() / Math.max(rules.parSeconds(), elapsedSeconds)));
    }

    /**
     * Uses the keys to finish the maze and returns its one-time bonus.
     *
     * <p>Time: O(k + n) average and worst case for k key locations and n inventory slots.<br>
     * Space: O(1) average and worst case.
     */
    int finish() {
        if (completed || !exitUnlocked()) {
            return 0;
        }
        completed = true;
        inventory.setQuestItemCount(KEY_ITEM_ID, 0);
        return timeBonus();
    }

    /**
     * Rerolls only carried keys after defeat and removes them from inventory.
     *
     * <p>Samples distinct tiles reachable from the respawn point with the gate shut. A carried key keeps its last location if there are too few
     * alternatives. Untouched keys and the orb visit history stay in place.
     *
     * <p>Time: O(n) average and worst case for n map tiles, plus collision queries and inventory lookup.<br>
     * Space: O(n) average and worst case for reachability and candidate cells.
     */
    void resetKeys(MobCollisions lockedCollisions, float respawnX, float respawnY) {
        if (completed || carriedKeys.isEmpty()) {
            return;
        }
        var reachable = reachableCells(lockedCollisions, respawnX, respawnY);
        reachable.and(orbCells);
        reachable.andNot(keyCells);
        reachable.clear(exit.y() * columns + exit.x());
        reachable.clear(gate().y() * columns + gate().x());
        reachable.clear(Math.round(respawnY) * columns + Math.round(respawnX));

        var candidates = new ArrayList<Integer>();
        for (int cell = reachable.nextSetBit(0); cell >= 0; cell = reachable.nextSetBit(cell + 1)) {
            candidates.add(cell);
        }
        var random = ThreadLocalRandom.current();
        var locations = new ArrayList<>(keySpawns);
        for (int index = 0; index < locations.size() && !candidates.isEmpty(); index++) {
            Tile key = locations.get(index);
            if (carriedKeys.get(key.y() * columns + key.x())) {
                int choice = random.nextInt(candidates.size());
                int cell = candidates.get(choice);
                int last = candidates.removeLast();
                if (choice < candidates.size()) {
                    candidates.set(choice, last);
                }
                locations.set(index, new Tile(cell % columns, cell / columns));
            }
        }
        setKeySpawns(locations);
        carriedKeys.clear();
        inventory.setQuestItemCount(KEY_ITEM_ID, 0);
    }

    /**
     * Captures orb visits, key locations, and the clock for saving.
     *
     * <p>Time: O(n) average and worst case for n map tiles.<br>
     * Space: O(c) average and worst case for c touched orbs and the fixed number of keys.
     */
    Progress snapshot() {
        var orbs = new ArrayList<Tile>(collectedOrbCount);
        for (int tile = collectedOrbs.nextSetBit(0); tile >= 0; tile = collectedOrbs.nextSetBit(tile + 1)) {
            orbs.add(new Tile(tile % columns, tile / columns));
        }
        var keys = keySpawns.stream().filter(key -> carriedKeys.get(key.y() * columns + key.x())).toList();
        return new Progress(orbs, keySpawns, keys, elapsedSeconds, completed);
    }

    /**
     * Restores current spawn locations and pickup history alongside the separately restored inventory.
     *
     * <p>Time: O(n + c) average and worst case for n map tiles and c saved visits.<br>
     * Space: O(n) average and worst case for the pickup grids.
     */
    void restore(Progress progress) {
        setKeySpawns(progress.keySpawns());
        collectedOrbs.clear();
        collectedOrbCount = 0;
        for (Tile tile : progress.collected()) {
            if (isReachable(tile.x(), tile.y())) {
                int index = tile.y() * columns + tile.x();
                if (!collectedOrbs.get(index)) {
                    collectedOrbs.set(index);
                    collectedOrbCount++;
                }
            }
        }
        carriedKeys.clear();
        for (Tile key : progress.carriedKeys()) {
            carriedKeys.set(key.y() * columns + key.x());
        }
        elapsedSeconds = progress.elapsedSeconds();
        completed = progress.completed();
    }
}
