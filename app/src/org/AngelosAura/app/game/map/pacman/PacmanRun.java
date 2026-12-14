package org.AngelosAura.app.game.map.pacman;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.BiConsumer;
import org.AngelosAura.app.game.GroundItem;
import org.AngelosAura.app.game.GroundItem.Pickup;
import org.AngelosAura.app.game.Inventory;
import org.AngelosAura.app.game.Mob.Waypoint;
import org.AngelosAura.app.game.map.MapGeometry;
import org.AngelosAura.app.game.map.MapTeleport.Tile;
import org.AngelosAura.app.game.map.TileCollisions;
import org.AngelosAura.app.game.map.TileCollisions.Hitbox;
import org.AngelosAura.app.game.map.TileCollisions.MobCollisions;
import org.AngelosAura.app.game.mob.Skeleton;

/**
 * Tracks timed maze objectives, collectable XP, and edge teleports on the player's reachable tile grid.
 *
 * <p>Bit sets index reachable cells, touched orbs, and carried keys. Five locations start at authored cells and move when carried keys are lost.
 *
 * <p>Time: O(n) grid work at setup for n map tiles, plus collision queries. Collection takes O(s) average and worst case for s cells in the swept
 * bounds.<br>
 * Space: O(n) average and worst case for the grid.
 */
public final class PacmanRun {
    private static final int MAX_BONUS = 10;
    private static final int STARTING_XP = 250;
    public static final String KEY_ITEM_ID = "emerald-key";
    private static final double ORB_RADIUS = 0.68;
    private static final double PLAYER_ORB_RADIUS = 0.12;
    private static final double ORB_REACH = ORB_RADIUS + PLAYER_ORB_RADIUS;

    /** Holds the five keys, four chaser homes, gate location, and time benchmark for a maze. */
    public record Rules(List<Tile> checkpoints, List<Tile> chaserSpawns, Path skeletonTexture, int parSeconds, Tile gate) {
        /** Uses the exit tile as the gate when no entrance tile is authored. */
        public Rules(List<Tile> checkpoints, List<Tile> chaserSpawns, Path skeletonTexture, int parSeconds) {
            this(checkpoints, chaserSpawns, skeletonTexture, parSeconds, null);
        }

        /** Snapshots and validates the fixed-size point lists. */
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

    private final TileCollisions openTerrain;
    private final TileCollisions lockedTerrain;
    private final int columns;
    private final int rows;
    private final Rules rules;
    private final Tile exit;
    private final Inventory inventory;
    private final BitSet orbCells;
    private final List<Tile> openEdges;
    private List<Tile> lockedEdges;
    private boolean edgeWarpBlocked;
    private final BitSet keyCells = new BitSet();
    private final BitSet collectedOrbs = new BitSet();
    private final BitSet carriedKeys = new BitSet();
    private final int reachableCount;
    private final PacmanGuide guide;
    private List<Tile> keySpawns;
    private int collectedOrbCount;
    private double elapsedSeconds;
    private boolean completed;

    /**
     * Finds the entrance's connected component, including its edges, and checks that all objectives are reachable.
     *
     * <p>Uses the same footprint and swept edges as normal movement. The entrance itself is collected during the first gameplay frame.
     *
     * <p>Time: O(n) average and worst case for n map tiles, plus collision queries.<br>
     * Space: O(n) average and worst case for the bit sets and temporary queue.
     */
    public PacmanRun(MapGeometry geometry, MobCollisions collisions, float x, float y, Rules rules, Tile exit, Inventory inventory) {
        columns = geometry.columns();
        rows = geometry.rows();
        this.rules = rules;
        this.exit = exit;
        openTerrain = geometry.collisions();
        lockedTerrain = openTerrain.withSolidTile(gate());
        this.inventory = inventory;
        orbCells = reachableCells(collisions, x, y);
        openEdges = edgeTiles(orbCells);
        reachableCount = orbCells.cardinality();
        guide = new PacmanGuide(columns, rows, orbCells, reachableCount, ORB_REACH, cell -> pickupAt(cell) == Pickup.XP);
        if (!isReachable(exit.x(), exit.y())) {
            throw new IllegalArgumentException("Pacman exit must be reachable from the entrance");
        }
        setKeySpawns(rules.checkpoints());
    }

    /**
     * Chooses a reachable landing on the opposite side when the player presses outward from the map boundary.
     *
     * <p>The first warp with a locked gate caches the perimeter of the player's connected component. Reservoir sampling gives every eligible tile the
     * same chance. Holding outward at the landing is suppressed until the player stops pressing against the edge.
     *
     * <p>Time: O(e) average and worst case for e reachable edge tiles after caching, plus O(n) grid work and collision queries on the first
     * locked-gate warp for n map tiles.<br>
     * Space: O(e) for cached edges and O(n) transient space for the initial reachability search.
     */
    public Tile tryEdgeWarp(float x, float y, int dx, int dy, MobCollisions collisions) {
        boolean throughVerticalEdge = columns > 1 && ((dx < 0 && x == 0f) || (dx > 0 && x == columns - 1f));
        boolean throughHorizontalEdge = rows > 1 && ((dy < 0 && y == 0f) || (dy > 0 && y == rows - 1f));
        if (!throughVerticalEdge && !throughHorizontalEdge) {
            edgeWarpBlocked = false;
            return null;
        }
        if (edgeWarpBlocked) return null;

        // A diagonal push at a corner uses the vertical side as its departure edge.
        int oppositeEdge = throughVerticalEdge ? (dx < 0 ? columns - 1 : 0) : (dy < 0 ? rows - 1 : 0);
        List<Tile> edges = openEdges;
        if (!exitUnlocked()) {
            if (lockedEdges == null) lockedEdges = edgeTiles(reachableCells(collisions, x, y));
            edges = lockedEdges;
        }
        var random = ThreadLocalRandom.current();
        Tile destination = null;
        int eligible = 0;
        for (var tile : edges) {
            if ((throughVerticalEdge ? tile.x() : tile.y()) == oppositeEdge && random.nextInt(++eligible) == 0) {
                destination = tile;
            }
        }
        edgeWarpBlocked = destination != null;
        return destination;
    }

    /**
     * Collects reachable perimeter tiles, including each corner only once.
     *
     * <p>Time: O(n) average and worst case for n grid cells.<br>
     * Space: O(e) average and worst case for e reachable edge tiles.
     */
    private List<Tile> edgeTiles(BitSet reachable) {
        var edges = new ArrayList<Tile>();
        for (int index = reachable.nextSetBit(0); index >= 0; index = reachable.nextSetBit(index + 1)) {
            int x = index % columns;
            int y = index / columns;
            if (x == 0 || y == 0 || x == columns - 1 || y == rows - 1) edges.add(new Tile(x, y));
        }
        return edges;
    }

    /**
     * Spawns rovers with their planned tree patrols before the four chasers using the ungated terrain.
     *
     * <p>Time: O(n) average and worst case for n patrol points plus placement and registration.<br>
     * Space: O(n) average and worst case for the retained patrols.
     */
    public void spawnEnemies(List<List<Waypoint>> patrols, MobCollisions terrain, BiConsumer<Skeleton, Tile> register) {
        for (var patrol : patrols) {
            var start = patrol.getFirst();
            register.accept(new PacmanRover(patrol), new Tile(start.x(), start.y()));
        }
        for (int i = 0; i < rules.chaserSpawns().size(); i++) {
            var home = rules.chaserSpawns().get(i);
            register.accept(new PacmanChaser(home, i, terrain), home);
        }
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

    /** Advances the active gameplay clock. */
    public void advance(float seconds) {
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
    public void collectAlong(float startX, float startY, float endX, float endY, TileCollisions terrain) {
        int bottom = Math.max(0, (int) Math.ceil(Math.min(startY, endY) - ORB_REACH));
        int top = Math.min(rows - 1, (int) Math.floor(Math.max(startY, endY) + ORB_REACH));
        int left = Math.max(0, (int) Math.ceil(Math.min(startX, endX) - ORB_REACH));
        int right = Math.min(columns - 1, (int) Math.floor(Math.max(startX, endX) + ORB_REACH));
        for (int y = bottom; y <= top; y++) {
            for (int x = left; x <= right; x++) {
                int index = y * columns + x;
                var pickup = pickupAt(x, y);
                if (pickup == null || !GroundItem.touches(x, y, pickup == Pickup.KEY ? 0.5 : ORB_REACH, startX, startY, endX, endY, terrain)) {
                    continue;
                }
                if (pickup == Pickup.XP) {
                    collectedOrbs.set(index);
                    collectedOrbCount++;
                } else if (inventory.setQuestItemCount(KEY_ITEM_ID, reachedCheckpoints() + 1)) {
                    carriedKeys.set(index);
                }
            }
        }
    }

    /** Reads the ground item at a coordinate in O(1) average and worst-case time and space. */
    public Pickup pickupAt(int x, int y) {
        return isReachable(x, y) ? pickupAt(y * columns + x) : null;
    }

    /** Reads an item from the pickup bit sets at a reachable index in O(1) average and worst-case time and space. */
    private Pickup pickupAt(int cell) {
        if (keyCells.get(cell)) return carriedKeys.get(cell) ? null : Pickup.KEY;
        return collectedOrbs.get(cell) ? null : Pickup.XP;
    }

    /** Reports whether a checkpoint still holds a key. */
    public boolean hasKey(Tile tile) {
        return pickupAt(tile.x(), tile.y()) == Pickup.KEY;
    }

    /** Checks bounds before indexing the connected component. */
    private boolean isReachable(int x, int y) {
        return x >= 0 && x < columns && y >= 0 && y < rows && orbCells.get(y * columns + x);
    }

    /** Selects the collision snapshot for the current gate state. */
    public TileCollisions terrain() {
        return exitUnlocked() ? openTerrain : lockedTerrain;
    }

    /**
     * Finds a route that prioritizes nearby keys and then XP when there are no enemy positions to score.
     *
     * <p>Time: O(n²) average upper bound and worst case for n map tiles, plus collision queries.<br>
     * Space: O(n) average and worst case.
     */
    public List<Tile> guideRoute(MobCollisions collisions, float startX, float startY) {
        return guideRoute(collisions, startX, startY, List.of());
    }

    /**
     * Routes to a remaining key or the unlocked exit using the current pickups and enemy positions.
     *
     * <p>The guide reuses the legal grid moves for the current footprint and scores them anew for each request.
     *
     * <p>Time: O(n + m + e(m + p)) average and worst case for n map tiles, m enemies, e legal moves, and p relaxation passes, plus collision queries.
     * <br>
     * Space: O(n) average and worst case for the grid and path search.
     */
    public List<Tile> guideRoute(MobCollisions collisions, float startX, float startY, List<Skeleton> hostiles) {
        if (completed) return List.of();
        boolean unlocked = exitUnlocked();
        var goals = unlocked ? List.of(exit) : keySpawns.stream().filter(this::hasKey).toList();
        return guide.findRoute(collisions, terrain(), startX, startY, hostiles, goals, !unlocked);
    }

    /** Returns the remaining level XP. */
    public int remainingXp() {
        return Math.max(0, STARTING_XP - collectedOrbs());
    }

    /** Returns the five current checkpoint locations. */
    public List<Tile> checkpoints() {
        return keySpawns;
    }

    /** Returns the center exit tile. */
    public Tile exit() {
        return exit;
    }

    /** Returns the tile that blocks entry to the center enclosure. */
    public Tile gate() {
        return rules.gate() == null ? exit : rules.gate();
    }

    /** Counts reached checkpoints. */
    public int reachedCheckpoints() {
        int count = 0;
        for (Tile point : checkpoints()) {
            if (carriedKeys.get(point.y() * columns + point.x())) {
                count++;
            }
        }
        return count;
    }

    /** Reports whether the player can leave. */
    public boolean exitUnlocked() {
        return completed || reachedCheckpoints() == checkpoints().size();
    }

    /** Returns the number of orbs touched during this run. */
    public int collectedOrbs() {
        return collectedOrbCount;
    }

    /** Counts touched and available orbs, excluding untouched orbs displaced by the current keys. */
    public int totalOrbs() {
        int count = reachableCount;
        for (Tile key : keySpawns) {
            if (!collectedOrbs.get(key.y() * columns + key.x())) {
                count--;
            }
        }
        return count;
    }

    /** Returns the current or finished time. */
    public double elapsedSeconds() {
        return elapsedSeconds;
    }

    /** Reports whether the timed exit bonus was paid. */
    public boolean completed() {
        return completed;
    }

    /** Computes the rounded time bonus. */
    public int timeBonus() {
        return (int) Math.ceil(MAX_BONUS * (rules.parSeconds() / Math.max(rules.parSeconds(), elapsedSeconds)));
    }

    /**
     * Uses the keys to finish the maze and returns its one-time bonus.
     *
     * <p>Time: O(k + n) average and worst case for k key locations and n inventory slots.<br>
     * Space: O(1) average and worst case.
     */
    public int finish() {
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
    public void resetKeys(List<Hitbox> hitboxes, float respawnX, float respawnY) {
        if (completed || carriedKeys.isEmpty()) {
            return;
        }
        var reachable = reachableCells(lockedTerrain.forMob(hitboxes), respawnX, respawnY);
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
    public Progress snapshot() {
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
    public void restore(Progress progress) {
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
