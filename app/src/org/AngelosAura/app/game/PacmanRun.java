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
 * <p>Bit sets index the reachable cells and the cells already collected. Five authored cells hold mandatory keys.
 *
 * <p>Time: O(n) grid work at setup for n map tiles, plus collision queries. Collection takes O(s) average and worst case for s cells in the swept
 * bounds.<br>
 * Space: O(n) average and worst case for the grid.
 */
public final class PacmanRun {
    private static final int MAX_BONUS = 10;
    private static final int STARTING_XP = 240;
    private static final double ORB_REACH = 0.76;
    private static final double KEY_REACH = 0.5;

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
    private final BitSet keyCells = new BitSet();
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
        orbCount = orbCells.cardinality() - rules.checkpoints().size();
        if (!hasOrb(exit.x(), exit.y()) || rules.checkpoints().stream().anyMatch(point -> !hasOrb(point.x(), point.y()))) {
            throw new IllegalArgumentException("Pacman keys and exit must be reachable from the entrance");
        }
        for (Tile key : rules.checkpoints()) {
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
     * Collects pickups near the swept player center using map-local radii.
     *
     * <p>Checks cells inside the segment bounds, projects each pickup onto the segment, and uses terrain visibility to prevent pickups through walls.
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
                if (!orbCells.get(index) || collected.get(index)) {
                    continue;
                }
                double t = lengthSquared == 0 ? 0 : Math.clamp(((x - startX) * dx + (y - startY) * dy) / lengthSquared, 0, 1);
                double nearX = startX + t * dx;
                double nearY = startY + t * dy;
                double reach = keyCells.get(index) ? KEY_REACH : ORB_REACH;
                if (Math.hypot(x - nearX, y - nearY) <= reach
                        && terrain.clearPath((float) (nearX + 0.5), (float) (nearY + 0.5), x + 0.5f, y + 0.5f)) {
                    collected.set(index);
                    collectedCount++;
                }
            }
        }
    }

    /** Reports whether an ordinary orb remains at the cell in O(1) time and space. */
    public boolean hasOrb(int x, int y) {
        return hasPickup(x, y) && !keyCells.get(y * columns + x);
    }

    /** Reports whether a required key remains at its authored cell in O(1) time and space. */
    public boolean hasKey(Tile tile) {
        return hasPickup(tile.x(), tile.y()) && keyCells.get(tile.y() * columns + tile.x());
    }

    /** Checks the reachable and collected grids in O(1) time and space. */
    private boolean hasPickup(int x, int y) {
        if (x < 0 || x >= columns || y < 0 || y >= rows) {
            return false;
        }
        int index = y * columns + x;
        return orbCells.get(index) && !collected.get(index);
    }

    /** Returns the remaining level XP in O(1) time and space for the fixed key count. */
    public int remainingXp() {
        return Math.max(0, STARTING_XP - collectedOrbs());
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
        return collectedCount - reachedCheckpoints();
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
            if (hasPickup(tile.x(), tile.y())) {
                collected.set(tile.y() * columns + tile.x());
                collectedCount++;
            }
        }
        elapsedSeconds = progress.elapsedSeconds();
        completed = progress.completed();
    }
}
