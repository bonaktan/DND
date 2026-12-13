package org.AngelosAura.app.game;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;
import java.util.Queue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import org.AngelosAura.app.game.Mob.Waypoint;
import org.AngelosAura.app.game.TileCollisions.MobCollisions;

/**
 * Finds routes on a map with the collision footprint supplied by each actor.
 *
 * <p>Searches an implicit eight-neighbor grid with a selectable frontier order. Search state is local to each call, and a concurrent map shares
 * immutable authored patrol legs between independently updated actors.
 *
 * <p>Time: O(n log n) average upper bound and worst case per search for n tiles, plus collision queries.<br>
 * Space: O(n) per search and O(l + w) for l cached legs containing w total waypoints.
 */
public final class Navigation {
    /** Selects the frontier order for collision-aware route searches in O(1) time and space per lookup. */
    public enum Search {
        DIJKSTRA,
        A_STAR,
        BREADTH_FIRST,
        GREEDY_BEST_FIRST
    }

    private static final double DIAGONAL_DISTANCE = Math.sqrt(2);

    private final int columns;
    private final int rows;
    private final ConcurrentHashMap<PatrolLeg, List<Waypoint>> patrolLegs = new ConcurrentHashMap<>();

    /**
     * Creates a navigator for the map's tile dimensions.
     *
     * <p>Time: O(1) average and worst case.<br>
     * Space: O(1) before any patrol legs are cached.
     */
    public Navigation(int columns, int rows) {
        this.columns = columns;
        this.rows = rows;
    }

    /**
     * Holds a queued tile index and its current path distance.
     *
     * <p>Time: O(1) average and worst case.<br>
     * Space: O(1) average and worst case.
     */
    private record Visit(int tile, double distance) {}

    /**
     * Identifies a directed patrol leg for a specific terrain and footprint.
     *
     * <p>Time: O(1) average and worst case for equality and hashing.<br>
     * Space: O(1) for the footprint and endpoints.
     */
    private record PatrolLeg(MobCollisions collisions, Waypoint start, Waypoint target) {}

    /**
     * Reuses or computes the immutable route between two authored checkpoints.
     *
     * <p>Time: Expected O(1) lookup, with up to O(l) worst case for l cache entries plus search time on a miss.<br>
     * Space: O(1) lookup state, plus up to O(n) for a new search and route on a map with n tiles.
     */
    List<Waypoint> patrolLeg(MobCollisions collisions, Waypoint start, Waypoint target) {
        return patrolLegs.computeIfAbsent(
                new PatrolLeg(collisions, start, target), leg -> findRoute(leg.collisions(), leg.start().x(), leg.start().y(), leg.target(), false));
    }

    /**
     * Finds an open grid origin near a continuous target.
     *
     * <p>Checks the nearest integer origin first, then nearby origins within one tile of it when the footprint does not fit there.
     *
     * <p>Time: O(1) average and worst-case origin checks, plus collision queries.<br>
     * Space: O(1) for the best candidate.
     */
    Waypoint nearTarget(MobCollisions collisions, float x, float y) {
        int centerX = Math.clamp(Math.round(x), 0, columns - 1);
        int centerY = Math.clamp(Math.round(y), 0, rows - 1);
        if (!collisions.blocks(centerX, centerY)) {
            return new Waypoint(centerX, centerY);
        }
        Waypoint nearest = null;
        double distance = Double.POSITIVE_INFINITY;
        for (int row = Math.max(0, centerY - 1); row <= Math.min(rows - 1, centerY + 1); row++) {
            for (int column = Math.max(0, centerX - 1); column <= Math.min(columns - 1, centerX + 1); column++) {
                double dx = column - (double) x;
                double dy = row - (double) y;
                double candidate = dx * dx + dy * dy;
                if (candidate < distance && !collisions.blocks(column, row)) {
                    nearest = new Waypoint(column, row);
                    distance = candidate;
                }
            }
        }
        return nearest;
    }

    /** Finds a route using the default Dijkstra search in O(n log n) time and O(n) space for n tiles, plus collision queries. */
    List<Waypoint> findRoute(MobCollisions collisions, float startX, float startY, Waypoint target, boolean allowRandomFallback) {
        return findRoute(collisions, startX, startY, target, allowRandomFallback, Search.DIJKSTRA);
    }

    /**
     * Finds a collision-free route from the actor's current origin to an in-bounds waypoint.
     *
     * <p>A clear straight segment needs no search. Otherwise a FIFO queue gives breadth-first search, and a min-heap gives Dijkstra, A*, or greedy
     * best-first search by ranking the distance traveled, estimated remaining distance, or both. Each edge must pass the same footprint sweep as
     * movement, including diagonals. A fractional start connects to the corners of its enclosing grid cell that it can reach directly. Distances and
     * predecessors are indexed by flattened tile coordinates. The returned route excludes the start. If the target is unreachable and random fallback
     * is enabled, reservoir sampling picks uniformly from the reachable tiles other than the start. The route is empty when no destination is found
     * or the mob is already at the target.
     *
     * <p>Time: O(n log n) average and worst-case search bound for n map tiles, with O(n) collision queries. A direct route needs just one query.<br>
     * Space: O(n) average and worst-case search bound, plus collision-query scratch.
     */
    List<Waypoint> findRoute(MobCollisions collisions, float startX, float startY, Waypoint target, boolean allowRandomFallback, Search search) {
        if (target.x() < 0 || target.x() >= columns || target.y() < 0 || target.y() >= rows) {
            throw new IllegalArgumentException("Target waypoint is outside the map");
        }
        if (target.x() == startX && target.y() == startY) {
            return List.of();
        }
        if (collisions.clearPath(startX, startY, target.x(), target.y())) {
            return List.of(target);
        }

        int tileCount = Math.multiplyExact(columns, rows);
        var distances = new double[tileCount];
        Arrays.fill(distances, Double.POSITIVE_INFINITY);
        var previous = new int[tileCount];
        boolean firstVisitWins = search == Search.BREADTH_FIRST || search == Search.GREEDY_BEST_FIRST;
        Queue<Visit> frontier =
                switch (search) {
                    case BREADTH_FIRST -> new ArrayDeque<>();
                    case DIJKSTRA -> new PriorityQueue<>(Comparator.comparingDouble(Visit::distance));
                    case A_STAR -> new PriorityQueue<>(Comparator.comparingDouble(visit -> visit.distance() + remainingDistance(visit, target)));
                    case GREEDY_BEST_FIRST -> new PriorityQueue<>(Comparator.comparingDouble(visit -> remainingDistance(visit, target)));
                };
        for (int y = Math.max(0, (int) Math.floor(startY)); y <= Math.min(rows - 1, (int) Math.ceil(startY)); y++) {
            for (int x = Math.max(0, (int) Math.floor(startX)); x <= Math.min(columns - 1, (int) Math.ceil(startX)); x++) {
                if (collisions.clearPath(startX, startY, x, y)) {
                    int tile = y * columns + x;
                    double distance = Math.hypot(x - (double) startX, y - (double) startY);
                    distances[tile] = distance;
                    previous[tile] = -1;
                    frontier.add(new Visit(tile, distance));
                }
            }
        }

        int destination = -1;
        int reachable = 0;
        var random = ThreadLocalRandom.current();
        while (!frontier.isEmpty()) {
            var visit = frontier.remove();
            if (visit.distance() != distances[visit.tile()]) {
                continue;
            }
            int x = visit.tile() % columns;
            int y = visit.tile() / columns;
            if (x != startX || y != startY) {
                if (x == target.x() && y == target.y()) {
                    destination = visit.tile();
                    break;
                }
                if (allowRandomFallback && random.nextInt(++reachable) == 0) {
                    destination = visit.tile();
                }
            }
            for (int nextY = Math.max(0, y - 1); nextY <= Math.min(rows - 1, y + 1); nextY++) {
                for (int nextX = Math.max(0, x - 1); nextX <= Math.min(columns - 1, x + 1); nextX++) {
                    int next = nextY * columns + nextX;
                    double distance = visit.distance() + (nextX != x && nextY != y ? DIAGONAL_DISTANCE : 1);
                    boolean improves = firstVisitWins ? distances[next] == Double.POSITIVE_INFINITY : distance < distances[next];
                    if (improves && collisions.clearPath(x, y, nextX, nextY)) {
                        distances[next] = distance;
                        previous[next] = visit.tile();
                        frontier.add(new Visit(next, distance));
                    }
                }
            }
        }

        var path = new ArrayList<Waypoint>();
        for (int tile = destination; tile != -1; tile = previous[tile]) {
            int x = tile % columns;
            int y = tile / columns;
            if (x != startX || y != startY) {
                path.add(new Waypoint(x, y));
            }
        }
        return List.copyOf(path.reversed());
    }

    /** Estimates remaining travel by Euclidean distance in O(1) average and worst-case time and space. */
    private double remainingDistance(Visit visit, Waypoint target) {
        return Math.hypot(visit.tile() % columns - target.x(), visit.tile() / columns - target.y());
    }
}
