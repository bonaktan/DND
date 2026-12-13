package org.AngelosAura.app.game.content;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.random.RandomGenerator;

/**
 * Holds one AVL tree and the search target shared across an entire maze run.
 *
 * <p>Nodes are immutable and cache their subtree heights for local balancing. A maze section is addressed by its sequence of left and right turns.
 *
 * <p>Time: O(d) average and worst case to resolve an address of length d.<br>
 * Space: O(n) average and worst case for n tree nodes.
 */
public record TreeMazePuzzle(Node root, int target) {
    private static final int MIN_TARGET_DEPTH = 4;
    private static final int MAX_TARGET_DEPTH = 10;
    private static final int KEY_COUNT = 2048;

    /** Stores one search key, both ordered subtrees, and the cached height in levels. */
    public record Node(int value, Node left, Node right, int height) {
        /** Creates a node and derives its height from its children. */
        private Node(int value, Node left, Node right) {
            this(value, left, right, 1 + Math.max(heightOf(left), heightOf(right)));
        }

        /** Returns this node's left subtree height minus its right subtree height. */
        private int balance() {
            return heightOf(left) - heightOf(right);
        }
    }

    /**
     * Describes the sign, available corridors, and encounter eligibility at one reachable node.
     *
     * <p>Time: O(1) average and worst case for section data and target proximity checks.<br>
     * Space: O(1) average and worst case for the section and its corridor layout.
     */
    public record Section(int value, int target, int depth, boolean onSearchPath, TreeMaze layout) {
        /** Reports whether the sign holds the puzzle's search target. */
        public boolean isTarget() {
            return value == target;
        }

        /**
         * Checks whether the player is close enough to find the target sign in this section.
         *
         * <p>Time: O(1) average and worst case for a two-axis distance check.<br>
         * Space: O(1) average and worst case for the offsets.
         */
        public boolean reachedTarget(float x, float y) {
            var sign = layout.sign();
            return isTarget() && Math.hypot(x - sign.x(), y - sign.y()) <= TreeMaze.TARGET_RADIUS;
        }
    }

    /**
     * Builds a balanced tree and selects one of its keys at a uniformly selected target depth.
     *
     * <p>Draws unique numbers using a partial Fisher–Yates shuffle. Stops inserting as soon as the tree reaches depth ten, then samples a target from
     * the nodes at the selected depth. Root depth is zero.
     *
     * <p>Time: O(k + n log n) average and worst case for a pool of k keys and n inserted nodes.<br>
     * Space: O(k + n) average and worst case for the shuffle pool, tree and eligible targets.
     */
    public static TreeMazePuzzle generate(RandomGenerator random) {
        int depth = random.nextInt(MIN_TARGET_DEPTH, MAX_TARGET_DEPTH + 1);
        int[] keys = new int[KEY_COUNT];
        for (int index = 0; index < keys.length; index++) {
            keys[index] = index + 1;
        }
        Node root = null;
        for (int front = 0; heightOf(root) <= MAX_TARGET_DEPTH; front++) {
            int pick = random.nextInt(front, keys.length);
            int value = keys[pick];
            keys[pick] = keys[front];
            // At most 2^MAX_TARGET_DEPTH - 1 nodes fit before reaching depth, so the key pool cannot run out.
            root = insert(root, value);
        }
        var eligible = new ArrayList<Integer>();
        collectAtDepth(root, depth, eligible);
        return new TreeMazePuzzle(root, eligible.get(random.nextInt(eligible.size())));
    }

    /**
     * Restores the exact search tree from a preorder list with null child markers.
     *
     * <p>Validates the search ordering and target and rebuilds cached heights from the children.
     *
     * <p>Time: O(n) average and worst case for n entries.<br>
     * Space: O(n) average and worst case for the tree and O(h) stack space for depth h.
     */
    public static TreeMazePuzzle fromPreorder(List<Integer> preorder, int target) {
        var entries = preorder.iterator();
        var root = readNode(entries, 0, KEY_COUNT + 1, 0);
        var node = root;
        while (node != null && node.value() != target) {
            node = target < node.value() ? node.left() : node.right();
        }
        if (node == null || entries.hasNext()) {
            throw new IllegalArgumentException("Invalid saved maze layout or target");
        }
        return new TreeMazePuzzle(root, target);
    }

    /**
     * Consumes a subtree and checks each key against the range set by its ancestors.
     *
     * <p>Time: O(n) average and worst case for n entries in the subtree.<br>
     * Space: O(n) for the nodes and O(h) stack space for depth h, bounded by the generator.
     */
    private static Node readNode(Iterator<Integer> entries, int min, int max, int depth) {
        if (!entries.hasNext()) {
            throw new IllegalArgumentException("Incomplete saved maze layout");
        }
        Integer value = entries.next();
        if (value == null) {
            return null;
        }
        if (depth > MAX_TARGET_DEPTH || value <= min || value >= max) {
            throw new IllegalArgumentException("Invalid saved maze node");
        }
        return new Node(value, readNode(entries, min, value, depth + 1), readNode(entries, value, max, depth + 1));
    }

    /**
     * Resolves an address relative to the maze root, with no playable descendants past the target.
     *
     * <p>Follows each requested child while comparing the target against each ancestor. Once a turn disagrees with that comparison, the remaining
     * path is outside the target's search route.
     *
     * <p>Time: O(d) average and worst case for d turns.<br>
     * Space: O(1) average and worst case for the traversal and result.
     */
    public Section section(String turns) {
        Node node = root;
        boolean onSearchPath = true;
        for (int index = 0; index < turns.length(); index++) {
            char turn = turns.charAt(index);
            if (node == null || node.value() == target || (turn != 'L' && turn != 'R')) {
                return null;
            }
            boolean left = turn == 'L';
            onSearchPath &= left == (target < node.value());
            node = left ? node.left() : node.right();
        }
        if (node == null) {
            return null;
        }
        boolean canContinue = node.value() != target;
        var layout = new TreeMaze(!turns.isEmpty(), canContinue && node.left() != null, canContinue && node.right() != null);
        return new Section(node.value(), target, turns.length(), onSearchPath, layout);
    }

    /**
     * Returns the ordered turns on the unique path to the target.
     *
     * <p>Follows the search comparisons to collect one direction per ancestor.
     *
     * <p>Time: O(d) average and worst case for d turns.<br>
     * Space: O(d) average and worst case for the direction sequence.
     */
    String targetTurns() {
        var turns = new StringBuilder();
        Node node = root;
        while (node.value() != target) {
            boolean left = target < node.value();
            turns.append(left ? 'L' : 'R');
            node = left ? node.left() : node.right();
        }
        return turns.toString();
    }

    /**
     * Inserts a unique key and restores balance along its search path.
     *
     * <p>Rebuilds the changed ancestor chain. A leaning child is rotated first when necessary, then the ancestor rotates in the opposite direction.
     *
     * <p>Time: O(log n) average and worst case in an AVL tree with n nodes.<br>
     * Space: O(log n) average and worst case for new ancestors and recursion.
     */
    private static Node insert(Node node, int value) {
        if (node == null) {
            return new Node(value, null, null);
        }
        Node updated =
                value < node.value()
                        ? new Node(node.value(), insert(node.left(), value), node.right())
                        : new Node(node.value(), node.left(), insert(node.right(), value));
        if (updated.balance() > 1) {
            if (updated.left().balance() < 0) {
                updated = new Node(updated.value(), rotateLeft(updated.left()), updated.right());
            }
            return rotateRight(updated);
        }
        if (updated.balance() < -1) {
            if (updated.right().balance() > 0) {
                updated = new Node(updated.value(), updated.left(), rotateRight(updated.right()));
            }
            return rotateLeft(updated);
        }
        return updated;
    }

    /** Promotes the right child while preserving the in-order sequence. */
    private static Node rotateLeft(Node node) {
        Node pivot = node.right();
        return new Node(pivot.value(), new Node(node.value(), node.left(), pivot.left()), pivot.right());
    }

    /** Promotes the left child while preserving the in-order sequence. */
    private static Node rotateRight(Node node) {
        Node pivot = node.left();
        return new Node(pivot.value(), pivot.left(), new Node(node.value(), pivot.right(), node.right()));
    }

    /** Reads a cached height or zero for an empty subtree. */
    private static int heightOf(Node node) {
        return node == null ? 0 : node.height();
    }

    /**
     * Collects only values at the requested distance below the current node.
     *
     * <p>Time: O(n) average and worst case for n visited nodes.<br>
     * Space: O(h + m) average and worst case for h recursion levels and m collected keys.
     */
    private static void collectAtDepth(Node node, int depth, ArrayList<Integer> values) {
        if (node == null) {
            return;
        }
        if (depth == 0) {
            values.add(node.value());
            return;
        }
        collectAtDepth(node.left(), depth - 1, values);
        collectAtDepth(node.right(), depth - 1, values);
    }
}
