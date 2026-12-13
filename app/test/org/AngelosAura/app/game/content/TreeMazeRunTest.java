package org.AngelosAura.app.game.content;

import static org.AngelosAura.app.GameTuning.Setting.PLAYER_ACCELERATION;
import static org.AngelosAura.app.GameTuning.Setting.PLAYER_SPEED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.Map;
import org.AngelosAura.app.GameTuning;
import org.AngelosAura.app.game.content.TreeMazeRun.Progress;
import org.junit.jupiter.api.Test;

/** Exercises reward scaling and first-try eligibility with in-memory maze layouts. */
class TreeMazeRunTest {
    private final GameTuning tuning = new GameTuning(Map.of(PLAYER_SPEED, 8, PLAYER_ACCELERATION, 60));

    /** Checks that travel time tracks the generated route and active movement tuning. */
    @Test
    void estimatesTravelByRouteAndMovementSettings() {
        var alternating = puzzle(3);
        var sameDirection = puzzle(1);
        assertTrue(TreeMazeRun.minimumSeconds(alternating, tuning) > TreeMazeRun.minimumSeconds(puzzle(2), tuning));
        assertTrue(TreeMazeRun.minimumSeconds(sameDirection, tuning) > TreeMazeRun.minimumSeconds(alternating, tuning));

        var faster = new GameTuning(Map.of(PLAYER_SPEED, 12, PLAYER_ACCELERATION, 60));
        var slowerRamp = new GameTuning(Map.of(PLAYER_SPEED, 8, PLAYER_ACCELERATION, 2));
        assertTrue(TreeMazeRun.minimumSeconds(alternating, faster) < TreeMazeRun.minimumSeconds(alternating, tuning));
        assertTrue(TreeMazeRun.minimumSeconds(alternating, slowerRamp) > TreeMazeRun.minimumSeconds(alternating, tuning));
    }

    /** Checks that frozen time, speed, and one-time credit survive restoring a clean run. */
    @Test
    void rewardsFastFinishesAndOnlyPaysOnce() {
        var puzzle = puzzle(3);
        double ideal = TreeMazeRun.minimumSeconds(puzzle, tuning);
        var fast = new TreeMazeRun(new Progress(false, true, ideal));
        assertEquals(10, fast.complete(puzzle, tuning));
        var restored = new TreeMazeRun(fast.snapshot());
        assertEquals(0, restored.complete(puzzle, tuning));
        var target = puzzle.section("LR");
        restored.advance(target, target.layout().sign().x(), target.layout().sign().y(), 10f);
        assertEquals(ideal, restored.snapshot().elapsedSeconds());
        assertEquals(5, new TreeMazeRun(new Progress(false, true, ideal * 2)).complete(puzzle, tuning));
        assertEquals(1, new TreeMazeRun(new Progress(false, true, ideal * 100)).complete(puzzle, tuning));
    }

    /** Checks that entering a wrong arm disqualifies both turn directions even before crossing to another room. */
    @Test
    void wrongArmForfeitsRewardAcrossBacktrackingAndRestore() {
        for (int target : new int[] {3, 5}) {
            var puzzle = puzzle(target);
            var root = puzzle.section("");
            var wrong = target < root.value() ? "maze/R" : "maze/L";
            var arm = root.layout().teleports("maze").stream().filter(exit -> exit.targetMap().equals(wrong)).findFirst().orElseThrow();
            var run = new TreeMazeRun(Progress.NEW);
            run.advance(root, TreeMaze.ENTRY.x(), TreeMaze.ENTRY.y(), 1f);
            assertTrue(run.snapshot().clean());
            run.advance(root, arm.tile().x() - 1, arm.tile().y(), 0.5f);
            assertFalse(run.snapshot().clean());
            var restored = new TreeMazeRun(run.snapshot());
            restored.advance(root, TreeMaze.ENTRY.x(), TreeMaze.ENTRY.y(), 1f);
            assertEquals(2.5, restored.snapshot().elapsedSeconds());
            assertEquals(0, restored.complete(puzzle, tuning));
            assertTrue(restored.snapshot().solved());
        }
    }

    /** Builds a fixed search tree in O(1) time and space with no production assets. */
    private static TreeMazePuzzle puzzle(int target) {
        return TreeMazePuzzle.fromPreorder(Arrays.asList(4, 2, 1, null, null, 3, null, null, 6, 5, null, null, 7, null, null), target);
    }
}
