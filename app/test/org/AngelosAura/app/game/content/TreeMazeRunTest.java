package org.AngelosAura.app.game.content;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.List;
import org.AngelosAura.app.GameTuning;
import org.AngelosAura.app.game.content.TreeMazePuzzle.Section;
import org.AngelosAura.app.game.content.TreeMazeRun.Progress;
import org.junit.jupiter.api.Test;

/** Exercises tree maze choices and ground XP with in-memory layouts. */
class TreeMazeRunTest {
    /** Checks that successive first choices spawn increasing pickups, including in the target room. */
    @Test
    void spawnsAndCollectsIncreasingXpOnTheCorrectRoute() {
        for (boolean left : new boolean[] {true, false}) {
            var puzzle = puzzle(left ? 1 : 15);
            String arm = left ? "L" : "R";
            var run = new TreeMazeRun(Progress.NEW);
            for (int depth = 0; depth < 3; depth++) {
                var parent = puzzle.section(arm.repeat(depth));
                var child = puzzle.section(arm.repeat(depth + 1));
                assertEquals(0, run.pendingXp(child));
                takeArm(run, parent, left);
                assertEquals(depth + 1, run.pendingXp(child));
                var restored = new TreeMazeRun(run.snapshot());
                assertEquals(0, restored.advance(child, TreeMaze.ENTRY.x(), TreeMaze.ENTRY.x(), TreeMaze.ENTRY.y(), 1f));
                assertTrue(child.layout().isFloor(TreeMaze.XP_PICKUP.x(), TreeMaze.XP_PICKUP.y()));
                assertEquals(depth + 1, restored.advance(child, TreeMaze.XP_PICKUP.x() - 1, TreeMaze.XP_PICKUP.x() + 1, TreeMaze.XP_PICKUP.y(), 1f));
                run = new TreeMazeRun(restored.snapshot());
                assertEquals(0, run.pendingXp(child));
                takeArm(run, parent, left);
                assertEquals(0, run.pendingXp(child));
            }
            var target = puzzle.section(arm.repeat(3));
            assertEquals(10, run.complete(puzzle, new GameTuning()));
            run.advance(target, target.layout().sign().x(), target.layout().sign().x(), target.layout().sign().y(), 10f);
            assertTrue(run.solved());
            assertEquals(6, run.elapsedSeconds());
        }
    }

    /** Checks that a wrong first choice resets the streak and that retrying the fork yields no reward. */
    @Test
    void wrongFirstChoiceResetsStreakWithoutRemovingExistingXp() {
        var puzzle = puzzle(1);
        var run = new TreeMazeRun(Progress.NEW);
        var root = puzzle.section("");
        var second = puzzle.section("L");
        var third = puzzle.section("LL");
        takeArm(run, root, true);
        takeArm(run, second, false);
        assertEquals(0, run.snapshot().streak());
        var restored = new TreeMazeRun(run.snapshot());
        assertEquals(1, restored.pendingXp(second));
        assertEquals(0, restored.pendingXp(puzzle.section("R")));
        takeArm(restored, second, true);
        assertEquals(0, restored.pendingXp(third));
        takeArm(restored, third, true);
        assertEquals(1, restored.pendingXp(puzzle.section("LLL")));
    }

    /** Checks that taking a wrong arm while backtracking resets the streak without replacing the original drop. */
    @Test
    void wrongTurnAtPreviouslyDecidedForkResetsStreak() {
        var puzzle = puzzle(1);
        var run = new TreeMazeRun(Progress.NEW);
        var root = puzzle.section("");
        takeArm(run, root, true);
        takeArm(run, root, false);
        takeArm(run, root, true);
        takeArm(run, puzzle.section("L"), true);
        assertEquals(1, run.pendingXp(puzzle.section("L")));
        assertEquals(1, run.pendingXp(puzzle.section("LL")));
    }

    /** Checks the finish bonus at par and slower times, including saved progress after a wrong turn. */
    @Test
    void paysTheTimedBonusOnceAndAdjustsParForTargetDepth() {
        var puzzle = puzzle(1);
        var tuning = new GameTuning();
        double par = TreeMazeRun.parSeconds(puzzle, tuning);
        assertTrue(par > TreeMazeRun.parSeconds(puzzle(2), tuning));
        var fast = new TreeMazeRun(new Progress(false, par, 0, List.of()));
        assertEquals(10, fast.complete(puzzle, tuning));
        var slow = new TreeMazeRun(new Progress(false, par * 2, 0, List.of(0)));
        assertEquals(5, slow.complete(puzzle, tuning));
        assertEquals(0, new TreeMazeRun(slow.snapshot()).complete(puzzle, tuning));
    }

    /** Observes a committed turn within a room in O(1) time and space for its fixed set of crossings. */
    private static void takeArm(TreeMazeRun run, Section section, boolean left) {
        String target = left ? "maze/L" : "maze/R";
        var arm = section.layout().teleports("maze").stream().filter(exit -> exit.targetMap().equals(target)).findFirst().orElseThrow();
        assertEquals(0, run.advance(section, arm.tile().x() - 1, arm.tile().x() - 1, arm.tile().y(), 0f));
    }

    /** Builds a fixed search tree in O(1) time and space with no production assets. */
    private static TreeMazePuzzle puzzle(int target) {
        return TreeMazePuzzle.fromPreorder(
                Arrays.asList(
                        8, 4, 2, 1, null, null, 3, null, null, 6, 5, null, null, 7, null, null, 12, 10, 9, null, null, 11, null, null, 14, 13, null,
                        null, 15, null, null),
                target);
    }
}
