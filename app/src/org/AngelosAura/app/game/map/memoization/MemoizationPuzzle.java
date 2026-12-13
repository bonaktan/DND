package org.AngelosAura.app.game.map.memoization;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import org.AngelosAura.app.game.map.MapTeleport.Tile;
import org.AngelosAura.app.game.map.TileCollisions;

/**
 * Generates arithmetic passwords and remembers which dungeon doors the player has unlocked.
 *
 * <p>Door numbers follow the map's coordinates. Generation shuffles those numbers and only references earlier entries in the shuffled order, so a
 * dependency can never lead back to its source. An array caches each computed answer and a bit set records solved doors separately.
 *
 * <p>Time: O(n log n) average and worst case to sort and generate n doors.<br>
 * Space: O(n) average and worst case for clues, answers, and progress.
 */
public final class MemoizationPuzzle {
    public static final int MAX_DIGITS = 6;
    private static final int MAX_NOTE_LENGTH = 40;
    private static final int MAX_ANSWER = 999_999;
    private static final int[] ROMAN_VALUES = {1000, 900, 500, 400, 100, 90, 50, 40, 10, 9, 5, 4, 1};
    private static final String[] ROMAN_SYMBOLS = {"M", "CM", "D", "CD", "C", "XC", "L", "XL", "X", "IX", "V", "IV", "I"};
    private static final float REACH = 1.65f;

    /** Holds a numbered tile, its clue, and up to two prerequisite door numbers. */
    public record Door(int number, Tile tile, String expression, List<Integer> references) {}

    /** Stores the generator seed, numbered door locations, unlocked passwords, and optional player notes. */
    public record Progress(long seed, List<Tile> doorTiles, List<Integer> unlocked, List<String> notes) {
        /** Creates progress for an empty notebook. */
        public Progress(long seed, List<Tile> doorTiles, List<Integer> unlocked) {
            this(seed, doorTiles, unlocked, List.of());
        }

        /** Copies and validates n doors and notes in O(n) average time and space, and O(n²) worst-case time for duplicate checks. */
        public Progress {
            doorTiles = List.copyOf(doorTiles);
            unlocked = List.copyOf(unlocked);
            notes = List.copyOf(notes);
            int doorCount = doorTiles.size();
            if (doorCount == 0
                    || unlocked.stream().anyMatch(number -> number < 1 || number > doorCount)
                    || new HashSet<>(unlocked).size() != unlocked.size()
                    || (!notes.isEmpty() && notes.size() != doorCount)
                    || notes.stream().anyMatch(note -> note.length() > MAX_NOTE_LENGTH || note.chars().anyMatch(c -> c < ' ' || c > '~'))) {
                throw new IllegalArgumentException("Invalid saved door progress");
            }
        }
    }

    /** Pairs a printed operand with its cached value and optional door reference. */
    private record Term(String text, int value, int door) {
        /** Creates a literal. */
        private Term(int value) {
            this(Integer.toString(value), value, 0);
        }
    }

    /** Keeps each arithmetic operation together with its printed symbol. */
    private enum Operator {
        ADD("+"),
        SUBTRACT("-"),
        MULTIPLY("x"),
        DIVIDE("/");

        private final String symbol;

        /** Associates an operation with its glyph. */
        Operator(String symbol) {
            this.symbol = symbol;
        }

        /** Evaluates one bounded operation. */
        int apply(int left, int right) {
            return switch (this) {
                case ADD -> left + right;
                case SUBTRACT -> left - right;
                case MULTIPLY -> left * right;
                case DIVIDE -> left / right;
            };
        }
    }

    private final long seed;
    private final List<Tile> doorTiles;
    private final List<Door> doors;
    private final int[] answers;
    private final BitSet unlocked;
    private final List<String> notes;

    /**
     * Builds a reproducible puzzle for the supplied door tiles.
     *
     * <p>Sorts by horizontal position for stable labels, shuffles the solution order, and computes each answer once as it adds its clue.
     *
     * <p>Time: O(n log n) average and worst case for n tiles.<br>
     * Space: O(n) average and worst case for the ordered tiles and puzzle state.
     */
    public MemoizationPuzzle(List<Tile> tiles, long seed) {
        if (tiles.isEmpty()) {
            throw new IllegalArgumentException("A door puzzle needs at least one door");
        }
        this.seed = seed;
        doorTiles = tiles.stream().sorted(Comparator.comparingInt(Tile::x).thenComparingInt(Tile::y)).toList();
        for (int index = 1; index < doorTiles.size(); index++) {
            if (doorTiles.get(index).equals(doorTiles.get(index - 1))) {
                throw new IllegalArgumentException("Duplicate puzzle door at " + doorTiles.get(index));
            }
        }
        answers = new int[doorTiles.size()];
        unlocked = new BitSet(doorTiles.size());
        notes = new ArrayList<>(Collections.nCopies(doorTiles.size(), ""));
        doors = generate(new Random(seed));
    }

    /**
     * Generates one independent expression followed by clues referencing one or two already-computed answers.
     *
     * <p>Stored clues are laid out by door number, independent of their evaluation order.
     *
     * <p>Time: O(n) average and worst case for n doors, apart from bounded random draws.<br>
     * Space: O(n) average and worst case for the shuffled order and generated clues.
     */
    private List<Door> generate(Random random) {
        var order = new ArrayList<Integer>(doorTiles.size());
        for (int number = 1; number <= doorTiles.size(); number++) {
            order.add(number);
        }
        Collections.shuffle(order, random);
        var generated = new Door[order.size()];
        int base = random.nextInt(100, 2_000);
        int other = random.nextInt(2, 100);
        var operator = Operator.values()[random.nextInt(4)];
        int left = operator == Operator.DIVIDE ? base * other : base;
        addDoor(generated, order.getFirst(), new Term(left), operator, new Term(other));

        for (int index = 1; index < order.size(); index++) {
            int first = random.nextInt(index);
            Term a = reference(order.get(first));
            int number = order.get(index);
            if (index >= 2 && random.nextBoolean()) {
                int second = random.nextInt(index - 1);
                Term b = reference(order.get(second < first ? second : second + 1));
                if (a.value() + b.value() <= MAX_ANSWER && random.nextBoolean()) {
                    addDoor(generated, number, a, Operator.ADD, b);
                } else {
                    boolean ascending = a.value() < b.value();
                    addDoor(generated, number, ascending ? b : a, Operator.SUBTRACT, ascending ? a : b);
                }
            } else {
                addSingleReferenceDoor(generated, number, a, random);
            }
        }
        return List.of(generated);
    }

    /**
     * Chooses a small literal that keeps a one-reference equation in the valid numeric range.
     *
     * <p>Caps the multiplier by the referenced value and bounds additions or subtractions by their available headroom.
     */
    private void addSingleReferenceDoor(Door[] generated, int number, Term reference, Random random) {
        int value = reference.value();
        int maxFactor = value == 0 ? 0 : Math.min(9, MAX_ANSWER / value);
        int choice = random.nextInt(3);
        if (choice == 0 && maxFactor >= 2) {
            addDoor(generated, number, reference, Operator.MULTIPLY, new Term(random.nextInt(2, maxFactor + 1)));
        } else if ((choice == 1 && value > 0) || value == MAX_ANSWER) {
            addDoor(generated, number, reference, Operator.SUBTRACT, new Term(random.nextInt(1, Math.min(value, 9_999) + 1)));
        } else {
            addDoor(generated, number, reference, Operator.ADD, new Term(random.nextInt(1, Math.min(MAX_ANSWER - value, 9_999) + 1)));
        }
    }

    /** Formats a positive door number in O(n) time and space for n Roman numeral characters. */
    public static String romanNumber(int number) {
        var result = new StringBuilder();
        for (int index = 0; index < ROMAN_VALUES.length; index++) {
            while (number >= ROMAN_VALUES[index]) {
                result.append(ROMAN_SYMBOLS[index]);
                number -= ROMAN_VALUES[index];
            }
        }
        return result.toString();
    }

    /** Reads a cached answer and makes a reference. */
    private Term reference(int number) {
        return new Term("[Door " + romanNumber(number) + "]", answers[number - 1], number);
    }

    /** Stores a formatted clue and caches its answer. */
    private void addDoor(Door[] generated, int number, Term left, Operator operator, Term right) {
        List<Integer> references = left.door() == 0 ? List.of() : right.door() == 0 ? List.of(left.door()) : List.of(left.door(), right.door());
        answers[number - 1] = operator.apply(left.value(), right.value());
        generated[number - 1] = new Door(number, doorTiles.get(number - 1), left.text() + " " + operator.symbol + " " + right.text(), references);
    }

    /** Finds the nearest reachable door in O(n) average and worst-case checks for n doors, plus terrain queries. */
    public int nearbyDoor(float x, float y, TileCollisions collisions) {
        int number = 0;
        float closest = REACH * REACH;
        for (Door door : doors) {
            var tile = door.tile();
            float dx = tile.x() + 0.5f - x;
            float dy = tile.y() + 0.5f - y;
            float distance = dx * dx + dy * dy;
            // The handle is above the corridor. Test sight to the front of the door, just before its solid tile.
            if (distance < closest && collisions.clearPath(x, y, tile.x() + 0.5f, tile.y() - 0.05f)) {
                number = door.number();
                closest = distance;
            }
        }
        return number;
    }

    /** Returns all numbered clues. */
    public List<Door> doors() {
        return doors;
    }

    /** Returns one numbered door. */
    public Door door(int number) {
        return doors.get(number - 1);
    }

    /** Unlocks the door for its correct password. */
    public boolean submit(int number, int answer) {
        if (answers[number - 1] != answer) {
            return false;
        }
        unlocked.set(number - 1);
        return true;
    }

    /** Reports whether the door is unlocked. */
    public boolean isUnlocked(int number) {
        return unlocked.get(number - 1);
    }

    /** Returns the solved count in O(n) worst-case time for n doors and O(1) space. */
    public int unlockedCount() {
        return unlocked.cardinality();
    }

    /** Returns the scratch work recorded for a numbered door. */
    public String note(int number) {
        return notes.get(number - 1);
    }

    /**
     * Appends a printable character or erases the last character in a door's notes.
     *
     * <p>Time: O(c) average upper bound and worst case for c characters in the bounded note.<br>
     * Space: O(c) average upper bound and worst case for the replacement string.
     */
    public void editNote(int number, char key) {
        String note = note(number);
        if (key == '\b' && !note.isEmpty()) {
            notes.set(number - 1, note.substring(0, note.length() - 1));
        } else if (key >= ' ' && key <= '~' && note.length() < MAX_NOTE_LENGTH) {
            notes.set(number - 1, note + key);
        }
    }

    /** Stores the seed, layout, unlocks, and notes in O(n) average and O(n²) worst-case time and O(n) space for n doors. */
    public Progress snapshot() {
        return new Progress(
                seed,
                doorTiles,
                unlocked.stream().map(index -> index + 1).boxed().toList(),
                notes.stream().allMatch(String::isEmpty) ? List.of() : notes);
    }

    /** Regenerates an unchanged saved layout in O(n log n) average and worst-case time and O(n) space for n doors. */
    public MemoizationPuzzle restore(Progress progress) {
        if (!doorTiles.equals(progress.doorTiles())) {
            return this;
        }
        var restored = new MemoizationPuzzle(doorTiles, progress.seed());
        for (int number : progress.unlocked()) {
            restored.unlocked.set(number - 1);
        }
        if (!progress.notes().isEmpty()) {
            Collections.copy(restored.notes, progress.notes());
        }
        return restored;
    }
}
