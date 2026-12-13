package org.AngelosAura.app.game.map.tree;

import static org.AngelosAura.app.GameTuning.Setting.PLAYER_ACCELERATION;
import static org.AngelosAura.app.GameTuning.Setting.PLAYER_SPEED;

import java.util.ArrayList;
import java.util.List;
import org.AngelosAura.app.GameTuning;
import org.AngelosAura.app.game.content.GameAssets;
import org.AngelosAura.app.game.map.MapTeleport;
import org.AngelosAura.app.game.map.tree.TreeMazePuzzle.Section;

/**
 * Tracks the tree maze's timer, first choices, and XP pickups.
 *
 * <p>The correct route is unique, so the list index identifies the depth of each decided fork. Each entry holds the XP still on the ground in its
 * correct child room, with zero marking a failed or already collected reward.
 *
 * <p>Time: O(1) amortized average and O(d) worst case to observe a turn for d decided forks.<br>
 * Space: O(d) average and worst case for the reward history.
 */
public final class TreeMazeRun {
    private static final int MAX_BONUS = 10;
    private static final double DECISION_SECONDS = 1.0;

    private final List<Integer> pickups;
    private boolean solved;
    private double elapsedSeconds;
    private int streak;

    /** Links a room's local objectives to progress shared by all sections of the same puzzle. */
    public record Room(TreeMazeRun run, Section section, TreeMazePuzzle puzzle, GameTuning tuning, MapTeleport exit) {
        /** Resolves the puzzle once when the player enters a section. */
        public Room(TreeMazeRun run, GameAssets assets, GameTuning tuning) {
            this(run, assets.mazeSection(), assets.maps().get(assets.mazeRootId()).mazePuzzle(), tuning, assets.mazeCompletionTeleport());
        }

        /** Awards the speed bonus once when the player reaches the target sign. */
        public int finish() {
            return run.complete(puzzle, tuning);
        }
    }

    /**
     * Stores the timer, completion, streak, and uncollected rewards indexed by the fork that earned them.
     *
     * <p>Time: O(d) average and worst case for d decided forks.<br>
     * Space: O(d) average and worst case for the immutable list.
     */
    public record Progress(boolean solved, double elapsedSeconds, int streak, List<Integer> pickups) {
        public static final Progress NEW = new Progress(false, 0, 0, List.of());

        /**
         * Copies and validates the saved maze progress.
         *
         * <p>Time: O(d) average and worst case for d decided forks.<br>
         * Space: O(d) average and worst case for the immutable copy.
         */
        public Progress {
            if (!Double.isFinite(elapsedSeconds) || elapsedSeconds < 0 || streak < 0 || streak > pickups.size()) {
                throw new IllegalArgumentException("Invalid maze progress");
            }
            pickups = List.copyOf(pickups);
            for (int depth = 0; depth < pickups.size(); depth++) {
                int xp = pickups.get(depth);
                if (xp < 0 || xp > depth + 1) {
                    throw new IllegalArgumentException("Invalid maze XP pickup");
                }
            }
        }
    }

    /**
     * Starts or restores a maze run.
     *
     * <p>Time: O(d) average and worst case for d decided forks.<br>
     * Space: O(d) average and worst case for the mutable reward history.
     */
    public TreeMazeRun(Progress progress) {
        solved = progress.solved();
        elapsedSeconds = progress.elapsedSeconds();
        streak = progress.streak();
        pickups = new ArrayList<>(progress.pickups());
    }

    /**
     * Observes the player's turn and returns any XP picked up at their current position.
     *
     * <p>A wrong arm resets the streak even before the player crosses into its room. The first committed turn determines whether a fork can award XP.
     * Older saves can enter a deeper room with no reward history, so its ancestors count as decided without spawning retroactive pickups.
     *
     * <p>Time: O(1) amortized average and O(d) worst case for d decided forks.<br>
     * Space: O(1) average and worst case beyond the reward history.
     */
    public int advance(Section section, float previousX, float x, float y, float seconds) {
        int depth = section.depth();
        if (!solved) {
            if (seconds > 0 && Float.isFinite(seconds)) {
                elapsedSeconds += seconds;
            }
            if (!section.onSearchPath()) {
                streak = 0;
            } else {
                while (pickups.size() < depth) {
                    pickups.add(0);
                }
                boolean targetLeft = section.target() < section.value();
                if (section.layout().tookArm(x, y, !targetLeft)) {
                    streak = 0;
                    if (pickups.size() == depth) {
                        pickups.add(0);
                    }
                } else if (pickups.size() == depth && section.layout().tookArm(x, y, targetLeft)) {
                    pickups.add(++streak);
                }
            }
        }
        return TreeMaze.touchesXp(previousX, x) && pendingXp(section) > 0 ? pickups.set(depth - 1, 0) : 0;
    }

    /** Returns the XP currently on the ground in the given room. */
    public int pendingXp(Section section) {
        int depth = section.depth();
        return section.onSearchPath() && depth > 0 && depth <= pickups.size() ? pickups.get(depth - 1) : 0;
    }

    /** Reports whether the player has found the target. */
    public boolean solved() {
        return solved;
    }

    /** Returns active play time in seconds. */
    public double elapsedSeconds() {
        return elapsedSeconds;
    }

    /**
     * Captures the current run state.
     *
     * <p>Time: O(d) average and worst case for d decided forks.<br>
     * Space: O(d) average and worst case for the snapshot.
     */
    public Progress snapshot() {
        return new Progress(solved, elapsedSeconds, streak, pickups);
    }

    /**
     * Freezes the timer at the target and returns the one-time speed bonus.
     *
     * <p>Full credit allows the theoretical traversal time plus a decision allowance per fork. Slower runs earn a proportional bonus rounded up.
     *
     * <p>Time: O(d) average and worst case for a target at depth d, plus tuning lookups.<br>
     * Space: O(d) average and worst case for the route.
     */
    public int complete(TreeMazePuzzle puzzle, GameTuning tuning) {
        if (solved) {
            return 0;
        }
        solved = true;
        double parSeconds = parSeconds(puzzle, tuning);
        return (int) Math.ceil(MAX_BONUS * (parSeconds / Math.max(parSeconds, elapsedSeconds)));
    }

    /**
     * Estimates traversal time from rest and adds a decision allowance for the search depth.
     *
     * <p>Integrates acceleration up to cruising speed and uses cruising speed for any remaining distance.
     *
     * <p>Time: O(d) average and worst case for d turns, plus tuning lookups.<br>
     * Space: O(d) average and worst case for the route.
     */
    static double parSeconds(TreeMazePuzzle puzzle, GameTuning tuning) {
        String turns = puzzle.targetTurns();
        double distance = TreeMaze.minimumTravelDistance(turns);
        double speed = tuning.get(PLAYER_SPEED);
        double acceleration = tuning.get(PLAYER_ACCELERATION);
        double rampDistance = speed * speed / (2 * acceleration);
        double travelSeconds = distance <= rampDistance ? Math.sqrt(2 * distance / acceleration) : (distance + rampDistance) / speed;
        return travelSeconds + turns.length() * DECISION_SECONDS;
    }
}
