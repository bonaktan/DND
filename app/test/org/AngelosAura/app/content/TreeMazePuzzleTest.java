package org.AngelosAura.app.content;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Random;
import java.util.Set;
import org.AngelosAura.app.game.content.TreeMazePuzzle;
import org.AngelosAura.app.game.content.TreeMazePuzzle.Node;
import org.junit.jupiter.api.Test;

/** Checks AVL ordering and balance, target selection, and the player's search decisions. */
final class TreeMazePuzzleTest {
    /**
     * Checks the tree invariants and follows the correct path across seeded runs with varying target depths.
     *
     * <p>Time: O(n + d²) average and worst case per run for n tree nodes and target depth d, plus generation.<br>
     * Space: O(d) average and worst case for the current route and traversal, plus the generated tree.
     */
    @Test
    void generatesBalancedTreesWithReachableTargetsAtEveryAllowedDepth() {
        var depths = new HashSet<Integer>();
        boolean closedInternalNode = false;
        for (int seed = 0; seed < 100; seed++) {
            var puzzle = TreeMazePuzzle.generate(new Random(seed));
            assertEquals(11, verifySubtree(puzzle.root(), Integer.MIN_VALUE, Integer.MAX_VALUE));
            Node node = puzzle.root();
            String turns = "";
            while (true) {
                var section = puzzle.section(turns);
                assertNotNull(section);
                assertTrue(section.onSearchPath());
                assertEquals(node.value(), section.value());
                assertEquals(puzzle.target(), section.target());
                if (section.isTarget()) {
                    assertFalse(section.layout().hasLeft());
                    assertFalse(section.layout().hasRight());
                    assertNull(puzzle.section(turns + 'L'));
                    assertNull(puzzle.section(turns + 'R'));
                    closedInternalNode |= node.left() != null || node.right() != null;
                    depths.add(section.depth());
                    break;
                }
                assertEquals(node.left() != null, section.layout().hasLeft());
                assertEquals(node.right() != null, section.layout().hasRight());
                boolean goLeft = puzzle.target() < section.value();
                var wrong = puzzle.section(turns + (goLeft ? 'R' : 'L'));
                if (wrong != null) {
                    assertFalse(wrong.onSearchPath());
                }
                if (turns.length() == 10) {
                    throw new AssertionError("The target should be reachable by depth 10");
                }
                turns += goLeft ? 'L' : 'R';
                node = goLeft ? node.left() : node.right();
            }
        }
        assertEquals(Set.of(4, 5, 6, 7, 8, 9, 10), depths);
        assertTrue(closedInternalNode);
    }

    /**
     * Verifies strict key ordering, cached heights, and AVL balance recursively.
     *
     * <p>Time: O(n) average and worst case for n nodes.<br>
     * Space: O(h) average and worst case for h levels of recursion.
     */
    private static int verifySubtree(Node node, int lower, int upper) {
        if (node == null) {
            return 0;
        }
        assertTrue(node.value() > lower && node.value() < upper);
        int leftHeight = verifySubtree(node.left(), lower, node.value());
        int rightHeight = verifySubtree(node.right(), node.value(), upper);
        assertTrue(Math.abs(leftHeight - rightHeight) <= 1);
        assertEquals(1 + Math.max(leftHeight, rightHeight), node.height());
        return node.height();
    }
}
