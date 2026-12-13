package org.AngelosAura.app.game;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import org.AngelosAura.app.GameTuning;
import org.AngelosAura.app.game.MapTeleport.Tile;
import org.AngelosAura.app.game.content.GameAssets;
import org.junit.jupiter.api.Test;

/** Checks independent solvability, six-digit passwords, and durable door progress. */
final class MemoizationPuzzleTest {
    private static final Pattern EQUATION = Pattern.compile("(\\[Door [IVXLCDM]+\\]|[0-9]+) ([+x/\\-]) (\\[Door [IVXLCDM]+\\]|[0-9]+)");
    private static final List<Tile> DOORS = IntStream.range(0, 12).mapToObj(index -> new Tile(2 + index * 3, 4)).toList();

    /**
     * Solves printed expressions independent of the generator across many seeds and detects cyclic dependencies.
     *
     * <p>Time: O(s * d²) average and worst-case upper bound for s seeds and d doors with bounded clue lengths.<br>
     * Space: O(d) for one puzzle and its verified answers.
     */
    @Test
    void everyGeneratedClueResolvesToAnExactNonnegativePasswordOfAtMostSixDigits() {
        var roots = new HashSet<Integer>();
        boolean sawTwoReferences = false;
        for (long seed = 0; seed < 256; seed++) {
            var puzzle = new MemoizationPuzzle(DOORS.reversed(), seed);
            assertEquals(DOORS, puzzle.doors().stream().map(MemoizationPuzzle.Door::tile).toList());
            var base = puzzle.doors().stream().filter(door -> door.references().isEmpty()).toList();
            assertEquals(1, base.size());
            roots.add(base.getFirst().number());
            sawTwoReferences |= puzzle.doors().stream().anyMatch(door -> door.references().size() == 2);
            var answers = new HashMap<Integer, Integer>();
            while (answers.size() < DOORS.size()) {
                int before = answers.size();
                for (var door : puzzle.doors()) {
                    if (answers.containsKey(door.number()) || !answers.keySet().containsAll(door.references())) {
                        continue;
                    }
                    int answer = solve(door, answers);
                    assertTrue(answer >= 0 && answer <= 999_999);
                    assertNull(puzzle.rememberedAnswer(door.number()));
                    assertFalse(puzzle.submit(door.number(), answer == 999_999 ? answer - 1 : answer + 1));
                    assertTrue(puzzle.submit(door.number(), answer));
                    assertEquals(answer, puzzle.rememberedAnswer(door.number()));
                    answers.put(door.number(), answer);
                }
                assertNotEquals(before, answers.size(), "Each pass must solve a remaining door");
            }
            assertEquals(DOORS.size(), puzzle.unlockedCount());
        }
        assertTrue(roots.size() > 1);
        assertTrue(sawTwoReferences);
    }

    /**
     * Finds only nearby doors during gameplay and restores the same generated clues and unlocked password.
     *
     * <p>Time: O(d log d) average and worst case for d test doors, plus collision and session setup.<br>
     * Space: O(d) average and worst case for the layouts and saved state.
     */
    @Test
    void sessionKeepsDoorAssignmentsAndRememberedPasswordsAcrossLoad() {
        var path = Path.of("fixture");
        var assets = new GameAssets(path, path, path, false, 1, Map.of(), null, Map.of());
        var geometry = new MapGeometry(40, 8, TileCollisions.EMPTY, DOORS);
        var session = new GameSession(geometry, new GameTuning(), assets, null, new Tile(0, 0));
        assertEquals(0, session.nearbyMemoizationDoor());
        var puzzle = session.memoization();
        var base = puzzle.doors().stream().filter(door -> door.references().isEmpty()).findFirst().orElseThrow();
        session.arriveAt(new Tile(base.tile().x(), base.tile().y() - 1));
        assertEquals(base.number(), session.nearbyMemoizationDoor());

        int answer = solve(base, Map.of());
        assertTrue(puzzle.submit(base.number(), answer));
        var restored = new GameSession(geometry, new GameTuning(), assets, null, null);
        restored.restoreMap(session.saveMap(), assets);
        restored.restorePlayer(session.savePlayer("village"));
        assertEquals(puzzle.doors(), restored.memoization().doors());
        assertEquals(1, restored.memoization().unlockedCount());
        assertEquals(answer, restored.memoization().rememberedAnswer(base.number()));
        assertEquals(base.number(), restored.nearbyMemoizationDoor());
    }

    /** Evaluates a bounded printed clue independently in O(1) time and space, plus lookups of referenced answers. */
    private static int solve(MemoizationPuzzle.Door door, Map<Integer, Integer> answers) {
        var equation = EQUATION.matcher(door.expression());
        assertTrue(equation.matches());
        int left = operand(equation.group(1), answers);
        int right = operand(equation.group(3), answers);
        return switch (equation.group(2)) {
            case "+" -> left + right;
            case "-" -> left - right;
            case "x" -> left * right;
            case "/" -> {
                assertEquals(0, left % right);
                yield left / right;
            }
            default -> throw new AssertionError("Unknown operator");
        };
    }

    /** Resolves a printed operand using known passwords in O(1) average time and O(1) space, with bounded text parsing. */
    private static int operand(String operand, Map<Integer, Integer> answers) {
        if (!operand.startsWith("[")) {
            return Integer.parseInt(operand);
        }
        String numeral = operand.substring(6, operand.length() - 1);
        return answers.entrySet().stream()
                .filter(entry -> MemoizationPuzzle.romanNumber(entry.getKey()).equals(numeral))
                .findFirst()
                .orElseThrow()
                .getValue();
    }
}
