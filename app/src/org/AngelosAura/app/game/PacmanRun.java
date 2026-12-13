package org.AngelosAura.app.game;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import org.AngelosAura.app.game.MapTeleport.Tile;
import org.AngelosAura.app.game.TileCollisions.MobCollisions;

/**
 * Tracks timed maze objectives and collectable XP on the player's reachable tile grid.
 *
 * <p>Bit sets index the reachable cells and the cells already collected. Five authored cells double as mandatory checkpoints.
 *
 * <p>Time: O(n) grid work at setup for n map tiles, plus collision queries. Collection takes O(s) average and worst case for s crossed cells.<br>
 * Space: O(n) average and worst case for the grid.
 */
public final class PacmanRun {
    private static final int MAX_BONUS = 10;

    /** Holds the five checkpoints, four chaser homes, and the time benchmark for a maze. */
    public record Rules(List<Tile> checkpoints, List<Tile> chaserSpawns, Path skeletonTexture, int parSeconds) {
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

    /** Stores visited cells by coordinate, active play time, and whether the completion bonus was paid. */
    public record Progress(List<Tile> collected, double elapsedSeconds, boolean completed) {
        /** Copies the collected cells in O(n) time and space for n visits and validates the elapsed time. */
        public Progress {
            collected = List.copyOf(collected);
            if (!Double.isFinite(elapsedSeconds) || elapsedSeconds < 0) {
                throw new IllegalArgumentException("Invalid Pacman elapsed time");
            }
        }
    }

    private final int columns;
    private final int rows;
    private final Rules rules;
    private final Tile exit;
    private final BitSet orbCells;
    private final BitSet collected;
    private final int orbCount;
    private int collectedCount;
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
    PacmanRun(int columns, int rows, MobCollisions collisions, float x, float y, Rules rules, Tile exit) {
        this.columns = columns;
        this.rows = rows;
        this.rules = rules;
        this.exit = exit;
        orbCells = findOrbCells(collisions, x, y);
        collected = new BitSet(Math.multiplyExact(columns, rows));
        orbCount = orbCells.cardinality();
        if (!hasOrb(exit.x(), exit.y()) || rules.checkpoints().stream().anyMatch(point -> !hasOrb(point.x(), point.y()))) {
            throw new IllegalArgumentException("Pacman checkpoints and exit must be reachable from the entrance");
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
    private BitSet findOrbCells(MobCollisions collisions, float startX, float startY) {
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
     * Collects each orb touched by the anchor center along a resolved movement segment.
     *
     * <p>Walks intersections with integer grid lines in segment order. At a grid corner, both axes advance together so side cells aren't collected.
     *
     * <p>Time: O(n) average and worst case for n crossed cells.<br>
     * Space: O(1) average and worst case.
     */
    int collectAlong(float startX, float startY, float endX, float endY) {
        double x0 = startX + 0.5d;
        double y0 = startY + 0.5d;
        double dx = endX - (double) startX;
        double dy = endY - (double) startY;
        int x = (int) Math.floor(x0);
        int y = (int) Math.floor(y0);
        int lastX = (int) Math.floor(endX + 0.5d);
        int lastY = (int) Math.floor(endY + 0.5d);
        int stepX = Integer.compare(lastX, x);
        int stepY = Integer.compare(lastY, y);
        int before = collectedCount;
        for (; ; ) {
            if (hasOrb(x, y)) {
                collected.set(y * columns + x);
                collectedCount++;
            }
            if (x == lastX && y == lastY) {
                return collectedCount - before;
            }
            double nextX = x == lastX ? Double.POSITIVE_INFINITY : (x + (stepX > 0 ? 1 : 0) - x0) / dx;
            double nextY = y == lastY ? Double.POSITIVE_INFINITY : (y + (stepY > 0 ? 1 : 0) - y0) / dy;
            if (nextX <= nextY) {
                x += stepX;
            }
            if (nextY <= nextX) {
                y += stepY;
            }
        }
    }

    /** Returns whether a cell has an uncollected orb in O(1) average and worst-case time and space. */
    public boolean hasOrb(int x, int y) {
        if (x < 0 || x >= columns || y < 0 || y >= rows) {
            return false;
        }
        int index = y * columns + x;
        return orbCells.get(index) && !collected.get(index);
    }

    /** Returns the five checkpoint cells in O(1) time and space. */
    public List<Tile> checkpoints() {
        return rules.checkpoints();
    }

    /** Returns the center exit tile in O(1) time and space. */
    public Tile exit() {
        return exit;
    }

    /** Counts reached checkpoints in O(1) average and worst-case time and space for the fixed list of five. */
    public int reachedCheckpoints() {
        int count = 0;
        for (Tile point : checkpoints()) {
            if (collected.get(point.y() * columns + point.x())) {
                count++;
            }
        }
        return count;
    }

    /** Reports whether the player can leave in O(1) average and worst-case time and space. */
    public boolean exitUnlocked() {
        return completed || reachedCheckpoints() == checkpoints().size();
    }

    /** Returns collected and total orb counts in O(1) average and worst-case time and space. */
    public int collectedOrbs() {
        return collectedCount;
    }

    /** Returns the number of reachable orb cells in O(1) average and worst-case time and space. */
    public int totalOrbs() {
        return orbCount;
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

    /** Freezes the timer and returns the one-time bonus in O(1) average and worst-case time and space. */
    int finish() {
        if (completed || !exitUnlocked()) {
            return 0;
        }
        completed = true;
        return timeBonus();
    }

    /** Stores visited coordinates in O(n) worst-case time for n tiles and O(c) space for c collected cells. */
    Progress snapshot() {
        var tiles = new ArrayList<Tile>(collectedCount);
        for (int tile = collected.nextSetBit(0); tile >= 0; tile = collected.nextSetBit(tile + 1)) {
            tiles.add(new Tile(tile % columns, tile / columns));
        }
        return new Progress(tiles, elapsedSeconds, completed);
    }

    /** Restores orb and objective progress in O(c) time for c saved visits and O(1) additional space. */
    void restore(Progress progress) {
        collected.clear();
        collectedCount = 0;
        for (Tile tile : progress.collected()) {
            if (hasOrb(tile.x(), tile.y())) {
                collected.set(tile.y() * columns + tile.x());
                collectedCount++;
            }
        }
        elapsedSeconds = progress.elapsedSeconds();
        completed = progress.completed();
    }
}
