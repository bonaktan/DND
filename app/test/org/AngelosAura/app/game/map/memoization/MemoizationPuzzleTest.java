package org.AngelosAura.app.game.map.memoization;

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
import org.AngelosAura.app.game.GameSession;
import org.AngelosAura.app.game.Mob.Stats;
import org.AngelosAura.app.game.content.GameAssets;
import org.AngelosAura.app.game.content.GameAssets.MapDefinition;
import org.AngelosAura.app.game.map.MapGeometry;
import org.AngelosAura.app.game.map.MapTeleport;
import org.AngelosAura.app.game.map.MapTeleport.Tile;
import org.AngelosAura.app.game.map.TileCollisions;
import org.junit.jupiter.api.Test;

/** Checks independent solvability, six-digit passwords, and durable door progress. */
final class MemoizationPuzzleTest {
    private static final Pattern EQUATION = Pattern.compile("(\\[Door [IVXLCDM]+\\]|[0-9]+) ([+x/\\-]) (\\[Door [IVXLCDM]+\\]|[0-9]+)");
    private static final List<Tile> DOORS = IntStream.range(0, 12).mapToObj(index -> new Tile(2 + index * 3, 4)).toList();

    /** Solves printed expressions independent of the generator across many seeds and detects cyclic dependencies. */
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
            var finalDoor = puzzle.door(puzzle.finalDoorNumber());
            assertEquals("Sum of all other passwords", finalDoor.expression());
            var expectedReferences = new HashSet<>(IntStream.rangeClosed(1, DOORS.size()).boxed().toList());
            expectedReferences.remove(finalDoor.number());
            assertEquals(expectedReferences, new HashSet<>(finalDoor.references()));
            sawTwoReferences |= puzzle.doors().stream().anyMatch(door -> door != finalDoor && door.references().size() == 2);
            var answers = new HashMap<Integer, Integer>();
            while (answers.size() < DOORS.size()) {
                int before = answers.size();
                for (var door : puzzle.doors()) {
                    if (answers.containsKey(door.number()) || !answers.keySet().containsAll(door.references())) {
                        continue;
                    }
                    int answer = door == finalDoor ? answers.values().stream().mapToInt(Integer::intValue).sum() : solve(door, answers);
                    assertTrue(answer >= 0 && answer <= 999_999);
                    assertFalse(puzzle.isUnlocked(door.number()));
                    assertFalse(puzzle.submit(door.number(), answer == 999_999 ? answer - 1 : answer + 1));
                    assertTrue(puzzle.submit(door.number(), answer));
                    assertTrue(puzzle.isUnlocked(door.number()));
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
     * Checks that only the final sum unlocks the configured map exit.
     *
     * <p>Uses one door so the sum of its empty set of prerequisites is zero.
     */
    @Test
    void finalSumUnlocksTheConfiguredMapExit() {
        var path = Path.of("fixture");
        var doorTile = new Tile(2, 4);
        var destination = new Tile(4, 2);
        var exit = new MapTeleport(doorTile, "arena", destination);
        var map = new MapDefinition(path, false, 1, Map.of(), List.of(), null, List.of(), null, null, null, exit, false);
        var assets =
                new GameAssets(
                        "puzzle",
                        Map.of("puzzle", map),
                        path,
                        path,
                        Map.of(),
                        null,
                        Map.of(),
                        Stats.DEFAULT,
                        Stats.DEFAULT,
                        List.of(),
                        List.of(),
                        Map.of(),
                        Map.of());
        var session = new GameSession(new MapGeometry(8, 8, TileCollisions.EMPTY, List.of(doorTile)), new GameTuning(), assets, null, null);
        var puzzle = session.memoization();
        assertFalse(puzzle.submit(1, 1));
        assertNull(session.takeTeleport());
        assertTrue(puzzle.submit(1, 0));
        assertEquals(exit, session.takeTeleport());
        assertTrue(puzzle.restore(puzzle.snapshot()).isComplete());
        var legacy = new MemoizationPuzzle.Progress(puzzle.snapshot().seed(), List.of(doorTile), List.of(1), List.of(), false);
        assertFalse(puzzle.restore(legacy).isComplete());
    }

    /** Finds only nearby doors during gameplay and restores the same generated clues and unlocked password. */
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
        assertTrue(restored.memoization().isUnlocked(base.number()));
        assertEquals(base.number(), restored.nearbyMemoizationDoor());
    }

    /** Evaluates a bounded printed clue independently. */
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

    /** Resolves a printed operand using known passwords. */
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
