package org.AngelosAura.app.game;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.PriorityQueue;
import java.util.Queue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import org.AngelosAura.app.game.Mob.Waypoint;
import org.AngelosAura.app.game.map.TileCollisions.MobCollisions;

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
    /** Selects the frontier order for collision-aware route searches. */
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

    /** Creates a navigator for the map's tile dimensions. */
    public Navigation(int columns, int rows) {
        this.columns = columns;
        this.rows = rows;
    }

    /** Holds a queued tile, path distance, and precomputed priority in O(1) time and space. */
    private record Visit(int tile, double distance, double priority) {}

    /** Identifies a directed patrol leg for a specific terrain and footprint. */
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
     * Builds a closed patrol of the reachable checkpoints using Prim's minimum spanning tree.
     *
     * <p>Collapses duplicate coordinates while retaining the first checkpoint as home. Each unselected checkpoint stores its cheapest known edge to
     * the tree. Edge weights are the lengths of collision-free routes from the existing navigator. A depth-first walk crosses each selected edge in
     * both directions, with the final return home implicit in the rover's wraparound.
     *
     * <p>Time: O(k²) tree work and up to O(k² n log n) routing time in the average upper bound and worst case for k checkpoints and n map tiles, plus
     * collision queries.<br>
     * Space: O(k + n) average and worst case for the tree, patrol, and one temporary route search.
     */
    List<Waypoint> minimumSpanningPatrol(MobCollisions collisions, List<Waypoint> checkpoints) {
        var points = List.copyOf(new LinkedHashSet<>(checkpoints));
        int count = points.size();
        if (count < 2) return points;

        var included = new boolean[count];
        var weight = new double[count];
        var parent = new int[count];
        var children = new ArrayList<List<Integer>>(count);
        Arrays.fill(weight, Double.POSITIVE_INFINITY);
        Arrays.fill(parent, -1);
        weight[0] = 0;
        for (int index = 0; index < count; index++) {
            children.add(new ArrayList<>());
        }

        for (int step = 0; step < count; step++) {
            int selected = -1;
            double lightest = Double.POSITIVE_INFINITY;
            for (int index = 0; index < count; index++) {
                if (!included[index] && weight[index] < lightest) {
                    lightest = weight[index];
                    selected = index;
                }
            }
            // An unreachable checkpoint has no finite edge to the home component.
            if (selected < 0) break;
            included[selected] = true;
            if (parent[selected] >= 0) {
                children.get(parent[selected]).add(selected);
            }
            var from = points.get(selected);
            for (int next = 0; next < count; next++) {
                if (included[next]) continue;
                var route = findRoute(collisions, from.x(), from.y(), points.get(next), false);
                if (route.isEmpty()) continue;
                double distance = routeLength(from, route);
                if (distance < weight[next]) {
                    weight[next] = distance;
                    parent[next] = selected;
                }
            }
        }

        var patrol = new ArrayList<Waypoint>();
        var nextChild = new int[count];
        int vertex = 0;
        while (true) {
            patrol.add(points.get(vertex));
            var branches = children.get(vertex);
            if (nextChild[vertex] < branches.size()) {
                vertex = branches.get(nextChild[vertex]++);
            } else if (vertex != 0) {
                vertex = parent[vertex];
            } else {
                break;
            }
        }
        if (patrol.size() > 1) patrol.removeLast();
        return List.copyOf(patrol);
    }

    /**
     * Measures the distance the actor travels along a collision-checked route.
     *
     * <p>Time: O(s) average and worst case for s segments.<br>
     * Space: O(1) average and worst case.
     */
    private static double routeLength(Waypoint origin, List<Waypoint> route) {
        double distance = 0;
        Waypoint previous = origin;
        for (var point : route) {
            distance += Math.hypot(point.x() - previous.x(), point.y() - previous.y());
            previous = point;
        }
        return distance;
    }

    /**
     * Finds an open grid origin near a continuous target.
     *
     * <p>Checks the nearest integer origin first, then nearby origins within one tile of it when the footprint does not fit there.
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
     * predecessors are indexed by flattened tile coordinates. Heap visits store their priority so comparisons do not recalculate the heuristic. The
     * returned route excludes the start. If the target is unreachable and random fallback is enabled, reservoir sampling picks uniformly from the
     * reachable tiles other than the start. The route is empty when no destination is found or the mob is already at the target.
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
                search == Search.BREADTH_FIRST ? new ArrayDeque<>() : new PriorityQueue<>(Comparator.comparingDouble(Visit::priority));
        for (int y = Math.max(0, (int) Math.floor(startY)); y <= Math.min(rows - 1, (int) Math.ceil(startY)); y++) {
            for (int x = Math.max(0, (int) Math.floor(startX)); x <= Math.min(columns - 1, (int) Math.ceil(startX)); x++) {
                if (collisions.clearPath(startX, startY, x, y)) {
                    int tile = y * columns + x;
                    double distance = Math.hypot(x - (double) startX, y - (double) startY);
                    distances[tile] = distance;
                    previous[tile] = -1;
                    frontier.add(visit(tile, distance, search, target));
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
                        frontier.add(visit(next, distance, search, target));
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

    /** Assigns a queued tile's search priority in O(1) average and worst-case time and space. */
    private Visit visit(int tile, double distance, Search search, Waypoint target) {
        double priority =
                switch (search) {
                    case BREADTH_FIRST, DIJKSTRA -> distance;
                    case A_STAR -> distance + remainingDistance(tile, target);
                    case GREEDY_BEST_FIRST -> remainingDistance(tile, target);
                };
        return new Visit(tile, distance, priority);
    }

    /** Estimates remaining travel by Euclidean distance in O(1) average and worst-case time and space. */
    private double remainingDistance(int tile, Waypoint target) {
        return Math.hypot(tile % columns - target.x(), tile / columns - target.y());
    }
}
