package org.AngelosAura.app.game.map.pacman;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Comparator;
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
    private static final double GUIDE_THREAT_RANGE = Skeleton.REACH + 0.65;
    private static final double GUIDE_NEARBY_KEY_DISTANCE = 4.0;
    private static final Comparator<GuideReturn> GUIDE_SAFETY = Comparator.comparingLong(GuideReturn::melee).thenComparingLong(GuideReturn::nearby);
    private static final Comparator<GuideReturn> GUIDE_ORDER =
            GUIDE_SAFETY.thenComparingLong(GuideReturn::xp).thenComparingDouble(GuideReturn::distance);
    private static final Comparator<GuideReturn> NEARBY_KEY_ORDER =
            GUIDE_SAFETY.thenComparingDouble(GuideReturn::distance).thenComparingLong(GuideReturn::xp);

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

    /** Reads the ground item in a cell without allocating a stack for every reachable tile. */
    public Pickup pickupAt(int x, int y) {
        if (!isReachable(x, y)) return null;
        int index = y * columns + x;
        if (keyCells.get(index)) return carriedKeys.get(index) ? null : Pickup.KEY;
        return collectedOrbs.get(index) ? null : Pickup.XP;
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

    /** Stores the signed returns for combat exposure, XP, and distance in priority order. */
    private record GuideReturn(long melee, long nearby, long xp, double distance) {
        /** Adds a movement segment's signed returns to the return accumulated so far. */
        GuideReturn plus(GuideReturn segment) {
            return new GuideReturn(melee + segment.melee(), nearby + segment.nearby(), xp + segment.xp(), distance + segment.distance());
        }
    }

    /** Stores one directed, traversable cardinal move and its signed return for this search. */
    private record GuideEdge(int from, int to, GuideReturn value) {}

    /** Holds the best known return and predecessor indexed by tile. */
    private record GuidePaths(GuideReturn[] returns, int[] parents) {}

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
     * Finds a safe route to an outstanding key or the unlocked exit and favors keys within short walking distance.
     *
     * <p>Bellman–Ford relaxes traversable cardinal edges from the seeded origins around the player. Return components are compared in order: melee
     * exposure, nearby exposure, XP, and distance. A fresh orb earns -1 XP. Every cardinal step subtracts from distance, so every cycle strictly
     * lowers the return and an optimal route uses at most one visit per tile. A second search for nearby keys compares distance before XP while
     * preserving the best attainable safety. Both searches reuse edge scores and store returns and predecessors in flat arrays.
     *
     * <p>Time: O(n + m + e(m + p)) per refresh for n map tiles, e edges, m living hostiles, and p passes, plus collision queries. The average upper
     * bound and worst case are O(n² + n m), since e is at most 4n and each search uses at most n - 1 passes.<br>
     * Space: O(n) average and worst case for the edges, search state, and returned route.
     */
    public List<Tile> guideRoute(MobCollisions collisions, float startX, float startY, List<Skeleton> hostiles) {
        if (completed) return List.of();
        boolean unlocked = exitUnlocked();
        var terrain = terrain();
        int size = Math.multiplyExact(columns, rows);
        var seeds = new GuideReturn[size];
        for (int y = Math.max(0, (int) Math.floor(startY)); y <= Math.min(rows - 1, (int) Math.ceil(startY)); y++) {
            for (int x = Math.max(0, (int) Math.floor(startX)); x <= Math.min(columns - 1, (int) Math.ceil(startX)); x++) {
                if (isReachable(x, y) && collisions.clearPath(startX, startY, x, y)) {
                    int cell = y * columns + x;
                    double distance = Math.hypot(startX - x, startY - y);
                    seeds[cell] = guideSegmentReturn(startX, startY, x, y, entryXpReturn(startX, startY, x, y), 0.0 - distance, hostiles, terrain);
                }
            }
        }

        var goals = unlocked ? List.of(exit) : keySpawns.stream().filter(this::hasKey).toList();
        var edges = guideEdges(collisions, hostiles, terrain);
        var paths = guidePaths(seeds, edges, GUIDE_ORDER);
        int goal = guideGoal(goals, paths, GUIDE_ORDER, Double.POSITIVE_INFINITY);
        if (goal < 0) return List.of();

        if (!unlocked) {
            // A straight-line distance is only a lower bound. The route itself must fit the limit.
            var nearbyKeys = goals.stream().filter(key -> Math.hypot(startX - key.x(), startY - key.y()) <= GUIDE_NEARBY_KEY_DISTANCE).toList();
            if (!nearbyKeys.isEmpty()) {
                var nearbyPaths = guidePaths(seeds, edges, NEARBY_KEY_ORDER);
                int nearbyGoal = guideGoal(nearbyKeys, nearbyPaths, NEARBY_KEY_ORDER, GUIDE_NEARBY_KEY_DISTANCE);
                if (nearbyGoal >= 0 && GUIDE_SAFETY.compare(nearbyPaths.returns()[nearbyGoal], paths.returns()[goal]) >= 0) {
                    goal = nearbyGoal;
                    paths = nearbyPaths;
                }
            }
        }
        var route = new ArrayList<Tile>();
        for (int cell = goal; cell >= 0; cell = paths.parents()[cell]) {
            route.add(new Tile(cell % columns, cell / columns));
        }
        return List.copyOf(route.reversed());
    }

    /**
     * Relaxes the shared grid edges with the requested ordering of signed returns.
     *
     * <p>Time: O(n + e p) average upper bound and worst case for n tiles, e edges, and p passes.<br>
     * Space: O(n) average and worst case for the return and predecessor arrays.
     */
    private GuidePaths guidePaths(GuideReturn[] seeds, List<GuideEdge> edges, Comparator<GuideReturn> order) {
        var best = seeds.clone();
        var parents = new int[seeds.length];
        Arrays.fill(parents, -1);
        for (int pass = 1; pass < reachableCount; pass++) {
            boolean improved = false;
            for (var edge : edges) {
                var from = best[edge.from()];
                if (from == null) continue;
                var candidate = from.plus(edge.value());
                var current = best[edge.to()];
                if (current == null || order.compare(candidate, current) > 0) {
                    best[edge.to()] = candidate;
                    parents[edge.to()] = edge.from();
                    improved = true;
                }
            }
            if (!improved) break;
        }

        return new GuidePaths(best, parents);
    }

    /**
     * Selects the highest-ranked reachable objective within the allowed walking distance.
     *
     * <p>Time: O(k) average and worst case for k candidate objectives.<br>
     * Space: O(1) average and worst case.
     */
    private int guideGoal(List<Tile> goals, GuidePaths paths, Comparator<GuideReturn> ranking, double maxDistance) {
        int goal = -1;
        var best = paths.returns();
        for (Tile tile : goals) {
            int cell = tile.y() * columns + tile.x();
            if (best[cell] == null || -best[cell].distance() > maxDistance) continue;
            int order = goal < 0 ? 1 : ranking.compare(best[cell], best[goal]);
            if (order > 0 || (order == 0 && cell < goal)) goal = cell;
        }
        return goal;
    }

    /**
     * Builds and scores legal cardinal moves once for the current gate and hostile positions.
     *
     * <p>Time: O(n + e + e m) average and worst case for n tiles, e edges, and m living hostiles, plus collision queries.<br>
     * Space: O(e) average and worst case for the directed edges.
     */
    private List<GuideEdge> guideEdges(MobCollisions collisions, List<Skeleton> hostiles, TileCollisions terrain) {
        var edges = new ArrayList<GuideEdge>();
        for (int cell = orbCells.nextSetBit(0); cell >= 0; cell = orbCells.nextSetBit(cell + 1)) {
            int x = cell % columns;
            int y = cell / columns;
            for (int direction = 0; direction < 4; direction++) {
                int nx = x + (direction == 0 ? -1 : direction == 1 ? 1 : 0);
                int ny = y + (direction == 2 ? -1 : direction == 3 ? 1 : 0);
                if (!isReachable(nx, ny) || !collisions.clearPath(x, y, nx, ny)) continue;
                int xp = pickupAt(nx, ny) == Pickup.XP ? -1 : 0;
                edges.add(new GuideEdge(cell, ny * columns + nx, guideSegmentReturn(x, y, nx, ny, xp, -1, hostiles, terrain)));
            }
        }
        return edges;
    }

    /**
     * Calculates one segment's signed return using swept exposure checks.
     *
     * <p>Uses the same center-to-center sight check as melee. A clear segment within reach reduces the primary return, and a clear segment within the
     * surrounding buffer reduces the secondary return. Distance is the length of the segment in tiles.
     *
     * <p>Time: O(m) average and worst case for m living hostiles, plus visibility queries.<br>
     * Space: O(1) average and worst case beyond collision scratch.
     */
    private static GuideReturn guideSegmentReturn(
            float x, float y, int nx, int ny, int xp, double distance, List<Skeleton> hostiles, TileCollisions terrain) {
        long melee = 0;
        long nearby = 0;
        if (x != nx || y != ny) {
            for (Skeleton hostile : hostiles) {
                if (GroundItem.touches(hostile.x(), hostile.y(), Skeleton.REACH, x, y, nx, ny, terrain)) {
                    melee--;
                } else if (GroundItem.touches(hostile.x(), hostile.y(), GUIDE_THREAT_RANGE, x, y, nx, ny, terrain)) {
                    nearby--;
                }
            }
        }
        return new GuideReturn(melee, nearby, xp, distance);
    }

    /**
     * Scores the short connection from the player's fractional position with the normal orb pickup test.
     *
     * <p>Time: O(1) average and worst case for the bounded neighborhood, plus visibility queries.<br>
     * Space: O(1) average and worst case beyond collision scratch.
     */
    private int entryXpReturn(float startX, float startY, int endX, int endY) {
        int xp = 0;
        var terrain = terrain();
        for (int y = (int) Math.ceil(Math.min(startY, endY) - ORB_REACH); y <= Math.floor(Math.max(startY, endY) + ORB_REACH); y++) {
            for (int x = (int) Math.ceil(Math.min(startX, endX) - ORB_REACH); x <= Math.floor(Math.max(startX, endX) + ORB_REACH); x++) {
                if (pickupAt(x, y) == Pickup.XP && GroundItem.touches(x, y, ORB_REACH, startX, startY, endX, endY, terrain)) {
                    xp--;
                }
            }
        }
        return xp;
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
