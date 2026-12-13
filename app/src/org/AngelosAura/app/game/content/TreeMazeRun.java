package org.AngelosAura.app.game.content;

import static org.AngelosAura.app.GameTuning.Setting.PLAYER_ACCELERATION;
import static org.AngelosAura.app.GameTuning.Setting.PLAYER_SPEED;

import org.AngelosAura.app.GameTuning;
import org.AngelosAura.app.game.content.TreeMazePuzzle.Section;

/**
 * Tracks one generated maze's active play time and eligibility for its one-time XP reward.
 *
 * <p>A wrong turn permanently forfeits the reward. At completion, the ratio of ideal travel time to actual play time scales the orb count.
 *
 * <p>Time: O(1) average and worst case per frame, with O(d) work at completion for a route of d turns.<br>
 * Space: O(1) for the run and O(d) for the temporary route at completion.
 */
public final class TreeMazeRun {
    private static final int MAX_ORBS = 10;

    private boolean solved;
    private boolean clean;
    private double elapsedSeconds;

    /** Stores the maze's completion, eligibility, and active play time in O(1) average and worst-case space. */
    public record Progress(boolean solved, boolean clean, double elapsedSeconds) {
        public static final Progress NEW = new Progress(false, true, 0);

        /** Validates the elapsed time in O(1) average and worst-case time and space. */
        public Progress {
            if (!Double.isFinite(elapsedSeconds) || elapsedSeconds < 0) {
                throw new IllegalArgumentException("Invalid maze elapsed time");
            }
        }
    }

    /** Starts or restores a run in O(1) average and worst-case time and space. */
    public TreeMazeRun(Progress progress) {
        solved = progress.solved();
        clean = progress.clean();
        elapsedSeconds = progress.elapsedSeconds();
    }

    /**
     * Advances the timer and checks the player's position for a wrong turn.
     *
     * <p>A zero-duration observation checks a room upon entry or restore, before its first simulation frame.
     *
     * <p>Time: O(1) average and worst case.<br>
     * Space: O(1) average and worst case.
     */
    public void advance(Section section, float x, float y, float seconds) {
        if (solved) {
            return;
        }
        if (seconds > 0 && Float.isFinite(seconds)) {
            elapsedSeconds += seconds;
        }
        clean = clean && section.onSearchPath() && !section.layout().tookWrongArm(x, y, section.target() < section.value());
    }

    /** Captures the timer and eligibility in O(1) average and worst-case time and space. */
    public Progress snapshot() {
        return new Progress(solved, clean, elapsedSeconds);
    }

    /**
     * Marks the maze solved and returns its one-time reward after the target is reached.
     *
     * <p>Rounds fractional orbs up so clean finishes always award at least one orb and leave a small margin for a perfect score.
     *
     * <p>Time: O(d) average and worst case for a clean route of d turns, otherwise O(1).<br>
     * Space: O(d) for the temporary route.
     */
    public int complete(TreeMazePuzzle puzzle, GameTuning tuning) {
        if (solved) {
            return 0;
        }
        solved = true;
        if (!clean) {
            return 0;
        }
        double idealSeconds = minimumSeconds(puzzle, tuning);
        double pace = idealSeconds / Math.max(idealSeconds, elapsedSeconds);
        return (int) Math.ceil(MAX_ORBS * pace);
    }

    /**
     * Estimates the fastest traversal from rest with the current speed and acceleration.
     *
     * <p>Integrates the initial acceleration ramp up to cruising speed, then applies that speed to the remaining route.
     *
     * <p>Time: O(d) average and worst case for a route of d turns, plus the tuning lookups.<br>
     * Space: O(d) average and worst case for the turn sequence.
     */
    static double minimumSeconds(TreeMazePuzzle puzzle, GameTuning tuning) {
        double distance = TreeMaze.minimumTravelDistance(puzzle.targetTurns());
        double speed = tuning.get(PLAYER_SPEED);
        double acceleration = tuning.get(PLAYER_ACCELERATION);
        double rampDistance = speed * speed / (2 * acceleration);
        return distance <= rampDistance ? Math.sqrt(2 * distance / acceleration) : (distance + rampDistance) / speed;
    }
}
