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
            var children =
                    source.teleports(parent).stream()
                            .filter(exit -> !exit.targetMap().equals(parent) && exit.targetMap().startsWith(prefix))
                            .toList();
            assertEquals(Set.of(prefix + 'L', prefix + 'R'), Set.copyOf(children.stream().map(MapTeleport::targetMap).toList()));
            assertEquals(8, children.size());
            for (var exit : children) {
                assertEquals(prefix + (exit.tile().y() > source.sign().y() ? 'L' : 'R'), exit.targetMap());
                var child = new TreeMaze(true, false, false);
                assertTrue(source.isFloor(exit.tile().x(), exit.tile().y()));
                assertTrue(child.isFloor(exit.arrival().x(), exit.arrival().y()));
                var back =
                        child.teleports(exit.targetMap()).stream()
                                .filter(link -> link.tile().x() == exit.arrival().x() - 1 && link.tile().y() == exit.arrival().y())
                                .findFirst()
                                .orElseThrow();
                assertEquals(parent, back.targetMap());
                assertEquals(exit.tile().x() - 1, back.arrival().x());
                assertEquals(exit.tile().y(), back.arrival().y());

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
        assertEquals(8, entrance.teleports("maze").size());
        assertTrue(entrance.isFloor(TreeMaze.ENTRY.x(), TreeMaze.ENTRY.y()));
        assertFalse(entrance.isFloor(0, TreeMaze.ENTRY.y()));
        for (var exit : entrance.teleports("maze")) {
            var closed = new TreeMaze(false, exit.targetMap().endsWith("R"), exit.targetMap().endsWith("L"));
            assertFalse(closed.isFloor(exit.tile().x(), exit.tile().y()));
        }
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
                    assertTrue(TreeMaze.inEncounterArea(spawn.x(), spawn.y()));
                    assertTrue(maze.teleports("maze/L").stream().noneMatch(exit -> exit.tile().equals(spawn)));
                }
            }
        }
    }
}
