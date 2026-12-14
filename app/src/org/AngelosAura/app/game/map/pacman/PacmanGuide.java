package org.AngelosAura.app.game.map.pacman;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Comparator;
import java.util.List;
import java.util.function.IntPredicate;
import org.AngelosAura.app.game.GroundItem;
import org.AngelosAura.app.game.map.MapTeleport.Tile;
import org.AngelosAura.app.game.map.TileCollisions;
import org.AngelosAura.app.game.map.TileCollisions.MobCollisions;
import org.AngelosAura.app.game.mob.Skeleton;

/**
 * Finds the Route Guide's path through the current Pacman maze.
 *
 * <p>The graph's legal moves depend on terrain and the player's footprint. The guide retains the latest set of moves while refreshing their scores
 * from enemy positions and available orbs before each Bellman–Ford search.
 *
 * <p>Time: O(n + m + e(m + p)) average and worst case per refresh for n tiles, e legal moves, m enemies, and p relaxation passes, plus collision
 * queries.<br>
 * Space: O(n) average and worst case for the graph and search state on the bounded-degree grid.
 */
final class PacmanGuide {
    private static final double GUIDE_THREAT_RANGE = Skeleton.REACH + 0.65;
    private static final double GUIDE_NEARBY_KEY_DISTANCE = 4.0;
    private static final Comparator<GuideReturn> GUIDE_SAFETY = Comparator.comparingLong(GuideReturn::melee).thenComparingLong(GuideReturn::nearby);
    private static final Comparator<GuideReturn> GUIDE_ORDER =
            GUIDE_SAFETY.thenComparingLong(GuideReturn::xp).thenComparingDouble(GuideReturn::distance);
    private static final Comparator<GuideReturn> NEARBY_KEY_ORDER =
            GUIDE_SAFETY.thenComparingDouble(GuideReturn::distance).thenComparingLong(GuideReturn::xp);

    private final int columns;
    private final int rows;
    private final BitSet reachableCells;
    private final int reachableCount;
    private final double orbReach;
    private final IntPredicate hasOrb;
    private Topology topology;

    /**
     * Binds the guide to a fixed reachable grid and a live orb lookup.
     *
     * <p>The run owns the grid and keeps it fixed for its lifetime.
     *
     * <p>Time: O(1) average and worst case.<br>
     * Space: O(1) average and worst case before the first search.
     */
    PacmanGuide(int columns, int rows, BitSet reachableCells, int reachableCount, double orbReach, IntPredicate hasOrb) {
        this.columns = columns;
        this.rows = rows;
        this.reachableCells = reachableCells;
        this.reachableCount = reachableCount;
        this.orbReach = orbReach;
        this.hasOrb = hasOrb;
    }

    /** Identifies a legal directed move by its start and end tile indices in O(1) space. */
    private record Move(int from, int to) {}

    /** Pairs the immutable footprint with an ordered list of legal moves in O(e) space for e moves. */
    private record Topology(MobCollisions footprint, List<Move> moves) {}

    /** Stores signed combat exposure, XP, and distance scores in O(1) space. */
    private record GuideReturn(long melee, long nearby, long xp, double distance) {
        /** Adds a movement segment's scores in O(1) average and worst-case time and space. */
        GuideReturn plus(GuideReturn segment) {
            return new GuideReturn(melee + segment.melee(), nearby + segment.nearby(), xp + segment.xp(), distance + segment.distance());
        }
    }

    /** Stores one directed cardinal move and its signed return in O(1) space. */
    private record GuideEdge(int from, int to, GuideReturn value) {}

    /** Holds best-known returns and predecessors in arrays using O(n) space for n tiles. */
    private record GuidePaths(GuideReturn[] returns, int[] parents) {}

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
    List<Tile> findRoute(
            MobCollisions collisions,
            TileCollisions terrain,
            float startX,
            float startY,
            List<Skeleton> hostiles,
            List<Tile> goals,
            boolean preferNearbyKeys) {
        int size = Math.multiplyExact(columns, rows);
        var seeds = new GuideReturn[size];
        for (int y = Math.max(0, (int) Math.floor(startY)); y <= Math.min(rows - 1, (int) Math.ceil(startY)); y++) {
            for (int x = Math.max(0, (int) Math.floor(startX)); x <= Math.min(columns - 1, (int) Math.ceil(startX)); x++) {
                if (isReachable(x, y) && collisions.clearPath(startX, startY, x, y)) {
                    int cell = y * columns + x;
                    double distance = Math.hypot(startX - x, startY - y);
                    seeds[cell] =
                            guideSegmentReturn(startX, startY, x, y, entryXpReturn(startX, startY, x, y, terrain), 0.0 - distance, hostiles, terrain);
                }
            }
        }

        var edges = scoreMoves(legalMoves(collisions), hostiles, terrain);
        var paths = guidePaths(seeds, edges, GUIDE_ORDER);
        int goal = guideGoal(goals, paths, GUIDE_ORDER, Double.POSITIVE_INFINITY);
        if (goal < 0) return List.of();

        if (preferNearbyKeys) {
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
     * Returns legal cardinal moves for the supplied terrain and actor footprint.
     *
     * <p>Footprint identity includes the gate snapshot and the actor's hitboxes. The moves keep row-major tile order and the same neighbor order as
     * the search, so cache reuse preserves equal-score routes.
     *
     * <p>Time: O(1) on a cache hit, and O(n) average and worst case plus collision sweeps when building the graph over n tiles.<br>
     * Space: O(e) average and worst case for e moves.
     */
    private List<Move> legalMoves(MobCollisions collisions) {
        var cached = topology;
        if (cached != null && cached.footprint() == collisions) return cached.moves();

        var moves = new ArrayList<Move>();
        for (int cell = reachableCells.nextSetBit(0); cell >= 0; cell = reachableCells.nextSetBit(cell + 1)) {
            int x = cell % columns;
            int y = cell / columns;
            for (int direction = 0; direction < 4; direction++) {
                int nx = x + (direction == 0 ? -1 : direction == 1 ? 1 : 0);
                int ny = y + (direction == 2 ? -1 : direction == 3 ? 1 : 0);
                if (isReachable(nx, ny) && collisions.clearPath(x, y, nx, ny)) {
                    moves.add(new Move(cell, ny * columns + nx));
                }
            }
        }
        var immutableMoves = List.copyOf(moves);
        topology = new Topology(collisions, immutableMoves);
        return immutableMoves;
    }

    /**
     * Scores the cached moves using the current orb availability and enemy positions.
     *
     * <p>Time: O(e(m + 1)) average and worst case for e moves and m enemies, plus visibility queries.<br>
     * Space: O(e) average and worst case for the scored edges.
     */
    private List<GuideEdge> scoreMoves(List<Move> moves, List<Skeleton> hostiles, TileCollisions terrain) {
        var edges = new ArrayList<GuideEdge>(moves.size());
        for (var move : moves) {
            int from = move.from();
            int to = move.to();
            int xp = hasOrb.test(to) ? -1 : 0;
            var score = guideSegmentReturn(from % columns, from / columns, to % columns, to / columns, xp, -1, hostiles, terrain);
            edges.add(new GuideEdge(from, to, score));
        }
        return edges;
    }

    /** Checks bounds and reachability in O(1) average and worst-case time and space. */
    private boolean isReachable(int x, int y) {
        return x >= 0 && x < columns && y >= 0 && y < rows && reachableCells.get(y * columns + x);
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
    private int entryXpReturn(float startX, float startY, int endX, int endY, TileCollisions terrain) {
        int xp = 0;
        for (int y = (int) Math.ceil(Math.min(startY, endY) - orbReach); y <= Math.floor(Math.max(startY, endY) + orbReach); y++) {
            for (int x = (int) Math.ceil(Math.min(startX, endX) - orbReach); x <= Math.floor(Math.max(startX, endX) + orbReach); x++) {
                if (isReachable(x, y) && hasOrb.test(y * columns + x) && GroundItem.touches(x, y, orbReach, startX, startY, endX, endY, terrain)) {
                    xp--;
                }
            }
        }
        return xp;
    }
}
