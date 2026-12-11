package org.AngelosAura.app.content;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.AngelosAura.app.game.MapTeleport;
import org.AngelosAura.app.game.content.TreeMaze;
import org.junit.jupiter.api.Test;

/** Checks the repeated forks, their overlapping corridors, and depth-based encounters. */
final class TreeMazeTest {
    /**
     * Checks that child links repeat and preserve the terrain around each crossing in both directions.
     *
     * <p>Time: O(d + n) average and worst case for d address characters and n tiles checked across the fixed number of lanes.<br>
     * Space: O(d) average and worst case for the generated destination IDs.
     */
    @Test
    void childAndParentCrossingsAgreeOnTheSurroundingTerrain() {
        for (String parent : List.of("maze", "maze/LRR", "maze/" + "RL".repeat(256))) {
            String prefix = parent.contains("/") ? parent : parent + "/";
            var source = new TreeMaze(parent.contains("/"), true, true);
            var children = source.teleports(parent).stream().filter(exit -> exit.tile().y() > TreeMaze.SIGN.y()).toList();
            assertEquals(Set.of(prefix + 'L', prefix + 'R'), Set.copyOf(children.stream().map(MapTeleport::targetMap).toList()));
            assertEquals(6, children.size());
            for (var exit : children) {
                assertEquals(prefix + (exit.tile().x() < TreeMaze.ENTRY.x() ? 'L' : 'R'), exit.targetMap());
                var child = new TreeMaze(true, false, false);
                assertTrue(source.isFloor(exit.tile().x(), exit.tile().y()));
                assertTrue(child.isFloor(exit.arrival().x(), exit.arrival().y()));
                var back =
                        child.teleports(exit.targetMap()).stream()
                                .filter(link -> link.tile().x() == exit.arrival().x() && link.tile().y() == exit.arrival().y() - 1)
                                .findFirst()
                                .orElseThrow();
                assertEquals(parent, back.targetMap());
                assertEquals(exit.tile().x(), back.arrival().x());
                assertEquals(exit.tile().y() - 1, back.arrival().y());

                // Compare the corridor in both local coordinate systems around the seam.
                for (int dy = -6; dy <= 6; dy++) {
                    for (int dx = -8; dx <= 8; dx++) {
                        assertEquals(
                                source.isFloor(exit.tile().x() + dx, exit.tile().y() + dy),
                                child.isFloor(exit.arrival().x() + dx, exit.arrival().y() + dy));
                    }
                }
            }
        }
        var entrance = new TreeMaze(false, true, true);
        assertEquals(6, entrance.teleports("maze").size());
        assertFalse(entrance.isFloor(TreeMaze.ENTRY.x(), 0));
    }

    /**
     * Checks that depth adds enemies on distinct walkable tiles away from crossings until the available positions are filled.
     *
     * <p>Time: O(d) average and worst case for d tested depths with a fixed number of layouts and positions.<br>
     * Space: O(1) average and worst case for a fixed-size encounter.
     */
    @Test
    void deeperForksAddSkeletonsUpToTheEncounterLimit() {
        for (int mask = 0; mask < 4; mask++) {
            var maze = new TreeMaze(true, (mask & 1) != 0, (mask & 2) != 0);
            for (int depth = 0; depth <= 10; depth++) {
                var spawns = maze.hostilePositions(depth);
                assertEquals(Math.min(depth, 8), spawns.size());
                assertEquals(spawns.size(), new HashSet<>(spawns).size());
                for (var spawn : spawns) {
                    assertTrue(maze.isFloor(spawn.x(), spawn.y()));
                    assertTrue(TreeMaze.inEncounterArea(spawn.y()));
                    assertTrue(maze.teleports("maze/L").stream().noneMatch(exit -> exit.tile().equals(spawn)));
                }
            }
        }
    }
}
