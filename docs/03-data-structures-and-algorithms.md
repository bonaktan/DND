# Data structures and algorithms

AI was used to draft this guide.

The rubric assigns **25%** to the application of DSA concepts. Its highest band calls for **eight or more topics used correctly and meaningfully**. In the defense, be ready to explain the problem each topic solves, how the implementation works, and why it fits the problem. The lower bands describe six to seven topics with good justification, four to five correctly applied topics, and two to three topics with limited depth. The topic list gives examples, so an implementation does not need to include every item to reach the top band.

## Rubric coverage

| Topic on the rubric | Where to explain it in DND |
| --- | --- |
| Arrays | [Inventory slots and flattened tile indices](#arrays) |
| Linked lists | [libGDX JSON siblings and ordered map definitions](#linked-lists-and-stacks) |
| Stacks | [libGDX parser stack and the Java call stack in the maze](#linked-lists-and-stacks) |
| Queues | [Pacman reachability and the route frontier](#queues-bfs-and-dfs) |
| Recursion | [Maze insertion, traversal, and save reconstruction](#recursion) |
| Searching | [Inventory linear search and binary search tree navigation](#searching) |
| Sorting | [Back-to-front rendering and timing percentiles](#sorting) |
| Hashing | [Configuration lookup and map-session reuse](#hashing) |
| Trees | [Generated AVL maze](#trees) |
| Heaps | [Priority queues for mob routes](#heaps-and-weighted-search) |
| Graphs | [Movement grids and puzzle dependencies](#graphs) |
| BFS / DFS | [Reachable tiles and depth-first maze traversal](#queues-bfs-and-dfs) |
| Dijkstra | [Shortest weighted mob detours](#heaps-and-weighted-search) |
| MST (Prim / Kruskal) | [Prim on Pacman rover checkpoints](#minimum-spanning-trees) |
| Dynamic programming | [Password tabulation and Bellman–Ford relaxation](#dynamic-programming) |
| Greedy algorithms | [Greedy best-first pursuit and Roman numeral formatting](#greedy-algorithms) |

For a defense with eight distinct topics, cover arrays, hashing, sorting, AVL trees, BFS/DFS, Dijkstra, dynamic programming, and greedy algorithms. The rover patrol offers an additional Prim demonstration. Each has a separate behavior to show. Explain the queue as part of BFS and the heap as part of Dijkstra to make the relationship between the structures and algorithms clear.

## Arrays

**Application.** `Inventory` stores eight slots in an `Item[]`. UI slot `s` addresses `items[s - 1]`, and an empty slot contains `null`. Slot numbers remain stable when items are dropped. The navigation code also flattens a tile’s coordinates to `y * columns + x`. It uses that index to read and update arrays of distances and predecessors. A bounded grid or fixed set of slots gives every entry a predictable index. [Inventory](../app/src/org/AngelosAura/app/game/Inventory.java) · [Navigation](../app/src/org/AngelosAura/app/game/Navigation.java)

**Cost.** Access or replacement at a known index takes O(1). Scanning `s` inventory slots takes O(s), with `s = 8` in the game. A full grid array occupies O(V) for V tiles.

## Linked lists and stacks

**Linked lists.** libGDX represents the children of a parsed JSON object or array as linked siblings. Its `JsonValue` nodes expose `next` and `prev`. The project’s `Config` constructor iterates those siblings once before looking up fields by name. The map-definition registry also uses Java’s `LinkedHashMap` to carry authored insertion order into available-map listings. Advancing one sibling takes O(1), and a complete traversal over k siblings takes O(k). These examples use library-provided structures. [GameAssets](../app/src/org/AngelosAura/app/game/content/GameAssets.java) · [GameAssets tests](../app/test/org/AngelosAura/app/content/GameAssetsTest.java)

**Stacks.** The libGDX JSON reader pushes an object or array when it opens. When the container closes, the reader pops it and peeks at the enclosing container. Last-in, first-out order matches nested delimiters. Push on the backing growable array is amortized O(1), pop and peek are O(1), and the active stack uses O(h) entries for nesting depth h. The maze’s recursive calls likewise keep pending work on the Java call stack. An inventory item stack represents a quantity in one slot. [GameAssets parser entry point](../app/src/org/AngelosAura/app/game/content/GameAssets.java) · [Maze save traversal](../app/src/org/AngelosAura/app/runtime/SaveStore.java)

## Queues, BFS, and DFS

**FIFO queue and breadth-first search.** Pacman’s `reachableCells` starts with the collision-free tile origins adjacent to the spawn. It keeps integer tile IDs in an array with separate read and write indices. Each iteration removes the oldest origin, checks its legal neighbors, marks each new origin when enqueueing it, and advances the write index. Marking on enqueue prevents duplicate work. Once the queue empties, the marked tiles form the reachable region. The same traversal with the gate closed limits where carried keys can respawn after defeat. `Navigation` also uses an `ArrayDeque` for BFS pursuit. [PacmanRun](../app/src/org/AngelosAura/app/game/map/pacman/PacmanRun.java) · [Navigation](../app/src/org/AngelosAura/app/game/Navigation.java) · [Pacman tests](../app/test/org/AngelosAura/app/game/PacmanRunTest.java)

**Depth-first search.** `TreeMazePuzzle.collectAtDepth` explores the left subtree before the right and stops descending when it reaches the requested depth. It supplies the candidates for the target room. Saving the maze uses a second DFS, preorder traversal, which writes a node before its children and writes a null marker for missing children. The loader reads that order to recover the shape of the original tree. [TreeMazePuzzle](../app/src/org/AngelosAura/app/game/map/tree/TreeMazePuzzle.java) · [SaveStore](../app/src/org/AngelosAura/app/runtime/SaveStore.java)

**Cost.** BFS takes O(V + E) time for V vertices and E candidate edges, plus collision checks, and O(V) space. Each tile has at most eight neighboring candidates, so the grid traversal is linear in map size. The tree traversals take O(n) time for n visited nodes and O(h) call-stack space for tree height h, plus the collected values or saved output. For the BFS chaser, FIFO expands by grid moves. Minimum move count and minimum travel distance can differ because diagonal moves cover more ground.

## Recursion

AVL insertion recurses into exactly one child according to the inserted key. The null-child case creates a leaf. As calls return, each parent is rebuilt, its height is recomputed, and any required rotation restores balance. This structure lets each call handle one subtree with the same invariant. Loading follows the recursive shape of the preorder save and validates each node against bounds inherited from its ancestors. Each AVL insertion takes O(log n) time and call-stack space for n nodes. Loading takes O(n) time and O(h) call-stack space, plus O(n) for the rebuilt tree. [TreeMazePuzzle](../app/src/org/AngelosAura/app/game/map/tree/TreeMazePuzzle.java) · [Save round-trip tests](../app/test/org/AngelosAura/app/runtime/SaveStoreTest.java)

## Searching

- **Linear search.** Adding inventory items scans the slots for the same item instance while remembering the first empty slot. Finding a gap does not end the scan because the instance may already be stored in a later slot. The scan handles the inventory’s small fixed capacity in O(s) time and O(1) extra space for s slots. [Inventory](../app/src/org/AngelosAura/app/game/Inventory.java)
- **Binary search tree lookup.** At a maze sign, compare the target with the current value. A smaller target belongs in the left subtree, a larger target belongs in the right subtree, and equality finishes the search. The room’s signs map left to the upper path and right to the lower path. Each comparison eliminates the opposite subtree. The generated AVL tree keeps the path length O(log n) for n nodes. [TreeMazePuzzle](../app/src/org/AngelosAura/app/game/map/tree/TreeMazePuzzle.java) · [Tree maze geometry](../app/src/org/AngelosAura/app/game/map/tree/TreeMaze.java)

## Sorting

The world renderer sorts visible actors by descending Y and merges them with sorted scenery layers. Drawing objects in this order allows foreground scenery to overlap actors correctly. At equal depth the scenery draws first. Sorting v actors uses O(v log v) worst-case time, followed by an O(v + l) merge for l visible scenery layers. The ordering and sort buffers use O(v) auxiliary space, apart from scenery already collected by the map renderer. [WorldRenderer](../app/src/org/AngelosAura/app/presentation/world/WorldRenderer.java) · [MapRenderer](../app/src/org/AngelosAura/app/presentation/map/MapRenderer.java)

`TimingWindow` gives a second application. It sorts a copy of the live durations and calculates a nearest-rank percentile by reading the corresponding array index. It leaves the queue in timestamp order for eviction. For n retained samples, the sort costs O(n log n) time and uses O(n) space for the copy. [TimingWindow](../app/src/org/AngelosAura/app/runtime/TimingWindow.java) · [Percentile tests](../app/test/org/AngelosAura/app/runtime/TimingWindowTest.java)

## Hashing

`GameAssets.Config` indexes configuration fields in a hash map. A call to `putIfAbsent` detects a duplicate name during that scan. Later callers query a field by its name. `GameApplication` also maps room IDs to existing sessions so a revisit can recover the corresponding simulation state. Hash maps fit these lookups because the keys are identifiers with no relationship to a numeric array position. A lookup takes expected O(1) with well-distributed keys, and storing k entries takes O(k) space. The initial field scan takes expected O(k) for k fields with bounded key lengths. [GameAssets](../app/src/org/AngelosAura/app/game/content/GameAssets.java) · [GameApplication](../app/src/org/AngelosAura/app/runtime/GameApplication.java)

## Trees

The tree maze is a **binary search tree with AVL balancing**. Every node stores a key, two child links, and cached height. Left descendants have smaller keys and right descendants have larger keys. Balance uses left height minus right height. If insertion leaves a node outside the range −1 to 1, the generator rotates the subtree, sometimes first rotating its child. Rotations preserve the in-order sequence and reduce the height difference. For example, inserting 30, 20, and 10 calls for a right rotation, leaving 20 above 10 and 30. The tree uses O(n) space for n nodes. The height bound makes lookups and insertions O(log n). [TreeMazePuzzle](../app/src/org/AngelosAura/app/game/map/tree/TreeMazePuzzle.java) · [AVL and target-depth tests](../app/test/org/AngelosAura/app/game/map/tree/TreeMazePuzzleTest.java)

## Graphs

- **Movement graph.** A vertex is an integer sprite origin. An edge is a move between neighboring origins that clears a collision sweep with the actor’s footprint. `Navigation` generates up to eight neighbors on demand, keeping O(V) search space on the grid. Pacman’s Route Guide uses cardinal movement and builds directed edges once per refresh so each relaxation pass can reuse the collision and risk scores. [Navigation](../app/src/org/AngelosAura/app/game/Navigation.java) · [PacmanRun](../app/src/org/AngelosAura/app/game/map/pacman/PacmanRun.java)
- **Door dependency graph.** A door is a vertex, and a referenced password is a prerequisite. An edge from prerequisite to dependent always points forward in the shuffled generation order. Each door has at most two prerequisites, and the resulting directed acyclic graph has O(d) vertices and edges for d doors. The order ensures the generator can compute each password as it creates the clue. [MemoizationPuzzle](../app/src/org/AngelosAura/app/game/map/memoization/MemoizationPuzzle.java)

## Heaps and weighted search

When a straight path is blocked, mob routing keeps candidate tiles in a Java `PriorityQueue`, which is a min-heap under the supplied comparator. Push and remove take O(log q) for q queued entries. The heap supports the order the next algorithm needs while keeping the whole frontier available.

| Mob search | Frontier priority | What to explain |
| --- | --- | --- |
| Dijkstra | Lowest traveled distance `g` | A smaller accumulated distance replaces the old distance and predecessor. When the goal is removed at its current best distance, nonnegative edge weights make that distance optimal. |
| A* | Lowest `g + h` | Adds Euclidean distance to the target as a lower bound on the remaining travel. |
| Greedy best-first | Lowest `h` | Expands whichever origin looks closest to the target. This can find a longer route when walls force a detour. |
| BFS | FIFO order | Expands the frontier in layers of grid moves. |

For Dijkstra, cardinal edges cost 1 and diagonal edges cost √2. The search discards outdated heap entries, then follows predecessor indices backward to recover the route. The weighted grid detour has an O(V log V) worst-case search bound and O(V) space because each origin has a bounded number of neighbors. Collision queries add their own cost. An unobstructed direct route takes one sweep. The four Pacman chasers select these four search modes by spawn index. [Navigation](../app/src/org/AngelosAura/app/game/Navigation.java) · [PacmanChaser](../app/src/org/AngelosAura/app/game/map/pacman/PacmanChaser.java) · [Mob pathfinding tests](../app/test/org/AngelosAura/app/game/MobPathfindingTest.java)

## Dynamic programming

**Password tabulation.** The Memoization puzzle uses bottom-up evaluation. The generator starts with a literal equation. Each later clue reads one or two cached answers from earlier in the shuffled order, applies its arithmetic operator, and stores the result at `answers[doorNumber - 1]`. Door numbers identify physical locations and can differ from dependency order. For example, if Door II evaluates to 18, a clue written as `[Door II] × 3` reads the stored 18 and caches 54. When multiple clues reference Door II, they reuse its result. The tabulation itself takes O(d) time and space for d doors with bounded operands. Sorting door locations during setup takes O(d log d). Validating a submitted answer takes O(1) indexed access. [MemoizationPuzzle](../app/src/org/AngelosAura/app/game/map/memoization/MemoizationPuzzle.java) · [Password tests](../app/test/org/AngelosAura/app/game/map/memoization/MemoizationPuzzleTest.java)

**Bellman–Ford.** The purchased Pacman Route Guide stores the best known signed return per tile. A relaxation adds an edge’s return to its source label and updates the destination when the candidate ranks higher. Edge return accounts for melee exposure, proximity to enemies, fresh orbs at **−1 XP each**, and walking distance. Repeated passes propagate improvements. With equal mob exposure, keys within four tiles of legal walking distance take priority over XP. A distance-first pass evaluates those keys using the same legal edges. The regular pass prioritizes the XP return after safety. Any cycle lowers the return because every cardinal step makes the distance component worse and the other components never improve it. The worst-case refresh uses O(V² + V m) time for V grid tiles and m living enemies, plus collision queries, and O(V) space. [Detailed Route Guide algorithm](02-engine.md#pacman-route-guide) · [Pacman guide tests](../app/test/org/AngelosAura/app/game/PacmanRunTest.java)

## Greedy algorithms

The greedy best-first chaser makes a local choice at each expansion. It picks the queued tile with the smallest straight-line distance to its target, independent of how far it has already traveled. The heuristic guides pursuit toward a target quickly on some layouts. Walls can make the locally attractive choice lead to a longer detour. Dijkstra’s accumulated distance gives the defense a concrete comparison. [Navigation](../app/src/org/AngelosAura/app/game/Navigation.java) · [PacmanChaser](../app/src/org/AngelosAura/app/game/map/pacman/PacmanChaser.java)

Door labels offer another example. `romanNumber` consumes the largest remaining Roman numeral value that fits, using a descending table that includes subtractive pairs such as `IX` and `IV`. For 49 it takes `XL`, then `IX`, yielding `XLIX`. With the fixed table, formatting takes O(r) time and output space for r characters. [MemoizationPuzzle](../app/src/org/AngelosAura/app/game/map/memoization/MemoizationPuzzle.java)

## Minimum spanning trees

Pacman rovers use **Prim’s algorithm** to choose a minimum-weight set of connections between reachable checkpoints. Each rover starts at the first point of its `catPatrols` group. An edge’s weight is the length of a route that clears the rover’s footprint. The navigator measures a direct leg when it is clear and a Dijkstra detour around terrain. This is why a checkpoint on the near side of a wall can be selected before a checkpoint that is closer in a straight line. [Pacman patrol config](../assets/map/pacman.json) · [Navigation](../app/src/org/AngelosAura/app/game/Navigation.java)

1. Put the home checkpoint in the tree. For each outside checkpoint, store the lightest edge found from the tree and the parent that supplied it.
2. Add the outside checkpoint with the lightest stored edge. Test connections from it to the remaining outside checkpoints and update their entries when a cheaper connection is found. Prim’s cut property guarantees that a lightest edge crossing from the current tree to the outside can belong to a minimum spanning tree. Authored order breaks ties.
3. Stop when there is no reachable checkpoint left to add. Walk the tree in depth-first order and return to home. Each tree edge is used once out and once back at the checkpoint level. After a chase, the rover rejoins at the pending checkpoint. A rover isolated from its other checkpoints returns to home. [Rover patrol](../app/src/org/AngelosAura/app/game/map/pacman/PacmanRover.java) · [Patrol tree tests](../app/test/org/AngelosAura/app/game/MobPathfindingTest.java)

Prim uses O(k²) time for tree selection and O(k) storage for k checkpoints. With up to O(k²) route queries on a map of V tiles, planning has an O(k² V log V) worst-case time bound plus collision queries and uses O(k + V) temporary space. Each rover’s route covers the cheapest set of connections from home. Its walking tour can revisit a checkpoint while backtracking. Kruskal solves the same tree problem by sorting global edges and joining components. Prim grows directly from the rover’s home and can discard a candidate route after measuring it.

## Demonstration and defense

| What to show | What to explain aloud | Code or test to open |
| --- | --- | --- |
| Select, drop, and recover an inventory item | The key maps directly to an array index. A drop clears that index, and pickup scans for an existing stack or an empty slot. | [GameSession tests](../app/test/org/AngelosAura/app/game/GameSessionTest.java) |
| Follow the target through two tree maze forks and save the run | Each comparison discards one subtree. AVL rotations keep the tree shallow. Preorder DFS and null markers preserve the same layout on load. | [AVL generation tests](../app/test/org/AngelosAura/app/game/map/tree/TreeMazePuzzleTest.java) · [Save tests](../app/test/org/AngelosAura/app/runtime/SaveStoreTest.java) |
| Enter Pacman and use **Shift+F4** to view mob paths | A legal edge needs a clear footprint sweep. Contrast the chasers’ frontier priorities with Prim’s choice of the cheapest connection from a rover’s existing tree. | [Mob pathfinding tests](../app/test/org/AngelosAura/app/game/MobPathfindingTest.java) · [Pacman rover tests](../app/test/org/AngelosAura/app/game/PacmanRunTest.java) |
| Buy Route Guide at the tree maze exit, then press **G** in Pacman | Explain a fresh orb’s signed return, the higher priority for enemy avoidance, and why walking distance around a wall decides which keys qualify as nearby. | [Pacman tests](../app/test/org/AngelosAura/app/game/PacmanRunTest.java) |
| Read a Memoization clue that refers to an earlier password | The reference points to a prerequisite. A dependency-ordered pass fills the answer array once and later clues read existing entries. | [Memoization tests](../app/test/org/AngelosAura/app/game/map/memoization/MemoizationPuzzleTest.java) |
| Move behind scenery or toggle **Shift+F1** | Rendering sorts visible actors by depth. Timing sorts a copy of the durations while its queue retains arrival order. | [WorldRenderer](../app/src/org/AngelosAura/app/presentation/world/WorldRenderer.java) · [Timing tests](../app/test/org/AngelosAura/app/runtime/TimingWindowTest.java) |

Run the automated examples from the repository root with `./run test`. See the [engine guide](02-engine.md) for runtime behavior beyond the rubric.
