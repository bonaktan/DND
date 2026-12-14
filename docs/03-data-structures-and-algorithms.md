# Data structures and algorithms

**Use of AI Declaration**: AI was **used** to draft this guide.

The rubric assigns **25%** to the application of DSA concepts. Its highest band calls for **eight or more topics used correctly and meaningfully**. The lower bands describe six to seven topics with good justification, four to five correctly applied topics, and two to three topics with limited depth.

For an eight-topic defense, show [arrays](#arrays-and-bit-sets), [hashing](#hash-maps-and-ordered-hash-collections), [sorting](#sorting-and-merging), [AVL trees](#avl-binary-search-tree), [breadth-first search](#breadth-first-search), [Dijkstra](#dijkstra-a-and-greedy-best-first-search), [dynamic programming](#bottom-up-password-tabulation), and [greedy formatting](#greedy-roman-numeral-formatting). [Prim's rover patrol](#prims-minimum-spanning-tree-and-rover-patrol) provides another example. Explain how the queue gives BFS its visit order and how the heap gives Dijkstra its priority order.

## Rubric coverage

The topic list gives examples. For each one you show, explain the problem it solves, how the implementation works, and why it fits.

| Topic on the rubric | Where to explain it in DND |
| --- | --- |
| Arrays | [Inventory slots and flattened tile indices](#arrays-and-bit-sets) |
| Linked lists | [libGDX JSON siblings](#linked-lists-and-stacks) and [ordered map definitions](#hash-maps-and-ordered-hash-collections) |
| Stacks | [libGDX parser stack and the Java call stack in the maze](#linked-lists-and-stacks) |
| Queues | [Pacman reachability and the route frontier](#fifo-queues) |
| Recursion | [Maze insertion](#avl-insertion-and-binary-search-tree-lookup) and [traversal and save reconstruction](#depth-first-traversal-and-preorder-reconstruction) |
| Searching | [Inventory linear search](#linear-search-and-nearest-placement) and [binary search tree navigation](#avl-insertion-and-binary-search-tree-lookup) |
| Sorting | [Back-to-front rendering and timing percentiles](#sorting-and-merging) |
| Hashing | [Configuration lookup and map-session reuse](#hash-maps-and-ordered-hash-collections) |
| Trees | [Generated AVL maze](#avl-binary-search-tree) |
| Heaps | [Priority queues for mob routes](#min-heaps) |
| Graphs | [Movement grids and puzzle dependencies](#graphs) |
| BFS / DFS | [Reachable tiles](#breadth-first-search) and [depth-first maze traversal](#depth-first-traversal-and-preorder-reconstruction) |
| Dijkstra | [Shortest weighted mob detours](#dijkstra-a-and-greedy-best-first-search) |
| MST (Prim / Kruskal) | [Prim on Pacman rover checkpoints](#prims-minimum-spanning-tree-and-rover-patrol) |
| Dynamic programming | [Password tabulation](#bottom-up-password-tabulation) and [Bellman–Ford relaxation](#bellmanford-for-the-route-guide) |
| Greedy algorithms | [Greedy best-first pursuit](#dijkstra-a-and-greedy-best-first-search) and [Roman numeral formatting](#greedy-roman-numeral-formatting) |

### Additional applications

These examples are also implemented in DND and go beyond the examples named in the table.

| Topic | Where to explain it in DND |
| --- | --- |
| Bit sets | [Reachability, collected orbs, and key flags](#arrays-and-bit-sets) |
| Rolling window | [FIFO expiry and a running sum for frame timings](#fifo-queues) |
| Spatial indexing | [Terrain rectangle buckets](#spatial-buckets) |
| Nearest open position | [Placement by minimum squared distance](#linear-search-and-nearest-placement) |
| A* | [Weighted mob detours guided by Euclidean distance](#dijkstra-a-and-greedy-best-first-search) |
| Reservoir sampling | [Uniform fallback for an unreachable destination](#reservoir-sampling-for-unreachable-destinations) |
| Sampling without replacement and shuffling | [Unique maze keys and randomized door dependency order](#sampling-without-replacement-and-shuffling) |
| Swept collision detection | [Earliest terrain contact and sliding](#swept-collision-detection) |

## Data structures used

### Arrays and bit sets

- **Inventory slots.** An `Item[]` holds eight numbered slots. All UI actions use the same offset, `slot - 1`, and a drop leaves a `null` entry so the other slot numbers stay stable. A fixed array matches the fixed set of hotkeys. Access and replacement take O(1), a full scan takes O(s), and storage is O(s) for s slots. [`Inventory.itemAt`](../app/src/org/AngelosAura/app/game/Inventory.java#L67)
- **Tile and door indices.** Navigation flattens coordinates to `y * columns + x` and uses that index in distance and predecessor arrays. Pacman uses the same indexing for reachable cells, collected orbs, and key flags in `BitSet` fields. Door answers also have a direct index, `doorNumber - 1`, independent of generation order. Dense integer IDs give O(1) indexed access without a lookup table. Grid arrays take O(V) entries for V tiles, bit sets pack V flags into O(V) bits, and door answers take O(d) entries for d doors. [`Navigation.findRoute`](../app/src/org/AngelosAura/app/game/Navigation.java#L197) · [`PacmanRun` grid fields](../app/src/org/AngelosAura/app/game/map/pacman/PacmanRun.java#L106) · [`MemoizationPuzzle.addDoor`](../app/src/org/AngelosAura/app/game/map/memoization/MemoizationPuzzle.java#L198)

### Linked lists and stacks

- **Linked siblings.** libGDX's `JsonValue` connects children through `next` and `prev`. `Config` walks those links once before indexing fields by name. The sibling list fits a sequential pass over an object's children. Following a link takes O(1) and traversing k siblings takes O(k) time with O(1) traversal state and O(k) stored nodes. [`GameAssets.Config` constructor](../app/src/org/AngelosAura/app/game/content/GameAssets.java#L1292) · [GameAssets tests](../app/test/org/AngelosAura/app/content/GameAssetsTest.java)
- **Stacks.** The libGDX JSON reader tracks opened objects and arrays in nesting order. The last container opened is the first one closed, and the top of the stack identifies the container receiving the next value. The Java call stack serves the same last-in, first-out role for pending tree visits and AVL insertion. The parser's growable array takes amortized O(1) per push, O(1) per pop or peek, and O(h) space at nesting depth h. An inventory item stack represents a quantity in one slot. Tree recursion uses O(h) frames for height h. [`GameAssets.Config` parser entry point](../app/src/org/AngelosAura/app/game/content/GameAssets.java#L1324) · [`TreeMazePuzzle.insert`](../app/src/org/AngelosAura/app/game/map/tree/TreeMazePuzzle.java#L173) · [`SaveStore.writeNode`](../app/src/org/AngelosAura/app/runtime/SaveStore.java#L238)

### FIFO queues

- **Search frontiers.** Pacman reachability appends tile IDs to an integer array and reads them with a separate cursor. Each tile enters at most once, so a capacity of V covers the whole search with O(1) operations and O(V) space. Mob BFS uses a growable `ArrayDeque` with amortized O(1) enqueue, O(1) dequeue, and O(V) space. Both preserve discovery order, so the search finishes one layer of grid moves before the next. [`PacmanRun.reachableCells`](../app/src/org/AngelosAura/app/game/map/pacman/PacmanRun.java#L185) · [`Navigation.findRoute`](../app/src/org/AngelosAura/app/game/Navigation.java#L197)
- **Timing window.** Two synchronized libGDX `LongQueue` instances hold completion times and durations. The earliest sample is at the front, so expiry removes old samples without searching the entire window. Recording and eviction also update the running sum, so a timing snapshot can compute the mean in O(1). Each sample enters and leaves once, giving amortized O(1) work per recording and O(n) peak storage. A single recording can take O(n) when many samples expire or the buffers grow. [`TimingWindow.record`](../app/src/org/AngelosAura/app/runtime/TimingWindow.java#L26)

### Hash maps and ordered hash collections

- **Lookups by ID.** `GameAssets.Config` indexes fields by name and uses `putIfAbsent` to detect duplicates. `GameApplication` caches room sessions by map ID so revisits recover simulation state, and `Navigation` caches patrol legs by footprint and endpoint pair. Hashing fits IDs and compound keys that have no natural array position. For k entries and bounded keys, lookup is expected O(1), with O(k) as a conservative worst-case bound. Storage for the entries is O(k), in addition to the referenced sessions or routes. Indexing k config fields takes expected O(k), with a conservative O(k²) hash bound. [`GameAssets.Config` constructor](../app/src/org/AngelosAura/app/game/content/GameAssets.java#L1292) · [`GameApplication` session lookup](../app/src/org/AngelosAura/app/runtime/GameApplication.java#L169) · [`Navigation.patrolLeg`](../app/src/org/AngelosAura/app/game/Navigation.java#L58)
- **Authored order.** The map catalog uses `LinkedHashMap` to preserve authored insertion order in available-map listings while supporting lookup by ID. Patrol setup uses `LinkedHashSet` to collapse duplicate checkpoints while retaining the first point as home. These collections combine hash membership with an insertion-order list. They store O(k) entries, support expected O(1) lookup, and walk the entries in O(k) time. [`GameAssets.Catalog`](../app/src/org/AngelosAura/app/game/content/GameAssets.java#L53) · [Available-map listing](../app/src/org/AngelosAura/app/game/content/GameAssets.java#L160) · [`Navigation.minimumSpanningPatrol`](../app/src/org/AngelosAura/app/game/Navigation.java#L74)

### Min-heaps

A Java `PriorityQueue` stores the pending origins for Dijkstra, A*, and greedy best-first search. Each mode supplies its own comparator so the lowest-priority value comes out first. The heap avoids scanning the whole frontier every time an origin is selected. Reading the minimum takes O(1), restoring heap order after insertion or removal takes O(log q) for q queued entries, and the heap uses O(q) space. An insertion that grows the backing array can also copy O(q) entries. [`Navigation.findRoute` frontier selection](../app/src/org/AngelosAura/app/game/Navigation.java#L213)

### AVL binary search tree

Each maze node holds a key, two child references, and a cached height. Smaller keys lie in the left subtree and larger keys in the right. The children map directly to the room's two choices, and the balance bound keeps even an unlucky insertion order from creating a long chain of rooms. Cached heights let insertion check a node's balance in O(1). The tree stores O(n) nodes and its O(log n) height bounds the insertion and search paths. [`TreeMazePuzzle.Node`](../app/src/org/AngelosAura/app/game/map/tree/TreeMazePuzzle.java#L22) · [`TreeMazePuzzle.section`](../app/src/org/AngelosAura/app/game/map/tree/TreeMazePuzzle.java#L126)

### Graphs

- **Movement graph.** Vertices are integer sprite origins, and each edge clears a collision sweep with the actor's footprint. Mob navigation generates up to eight neighbors on demand so it can use the current footprint without storing a separate adjacency list. The Route Guide builds up to four directed edges per tile once per refresh because repeated passes reuse the same collision and risk scores. This gives O(V) search storage with generated neighbors or O(V + E) storage including the guide's explicit E edges, where E ≤ 4V for the guide. [`Navigation.findRoute`](../app/src/org/AngelosAura/app/game/Navigation.java#L197) · [`PacmanRun.guideEdges`](../app/src/org/AngelosAura/app/game/map/pacman/PacmanRun.java#L408)
- **Door dependency graph.** A prerequisite door points to a dependent door through a reference in the dependent clue. Each clue has up to two references and can refer only to doors already generated. This makes the graph acyclic and gives the generator a dependency order up front. The clues store O(d) vertices and edges for d doors. [`MemoizationPuzzle.generate`](../app/src/org/AngelosAura/app/game/map/memoization/MemoizationPuzzle.java#L129)
- **Rover checkpoint graph.** Each vertex is an authored checkpoint. The weight of a candidate connection is its collision-free route length. Prim keeps one best weight and parent per checkpoint and measures edges as needed, avoiding a full matrix of routes. The selected edges are stored as child lists with O(k) total tree state for k checkpoints, plus one temporary route search. [`Navigation.minimumSpanningPatrol`](../app/src/org/AngelosAura/app/game/Navigation.java#L74)

### Spatial buckets

Collision detection hashes four-tile bucket coordinates to arrays of rectangle IDs. A local query can inspect nearby candidates instead of visiting the full terrain list. Oversized rectangles have a separate list, which keeps each rectangle's bucket memberships bounded. The index uses O(b) space for b rectangles. A single bucket lookup takes expected O(1) plus the candidate scan. Multi-bucket queries gather, sort, and deduplicate IDs or fall back to the full list. The source gives a conservative O(b²) worst-case bound for broad-phase work and O(b) reusable scratch. [`TileCollisions.SpatialBuckets`](../app/src/org/AngelosAura/app/game/map/TileCollisions.java#L358) · [`SpatialBuckets.candidates`](../app/src/org/AngelosAura/app/game/map/TileCollisions.java#L413)

## Algorithms used

For grid searches, **V** is the number of tile origins and **E** is the number of candidate edges unless the section specifies otherwise. The grid has bounded degree, so E = O(V). Collision and visibility queries are counted separately where their cost depends on the terrain index.

### Linear search and nearest placement

Inventory pickup scans all slots for an existing stack of the identical item instance and remembers the first empty slot for a new stack. It keeps scanning after a gap because the matching stack may be farther along. Placement uses a related scan when the requested origin is blocked. It keeps the open origin with the smallest squared distance to the request, avoiding square roots and storing one candidate. [`Inventory.addItem`](../app/src/org/AngelosAura/app/game/Inventory.java#L85) · [`GameSession.nearestOpenPosition`](../app/src/org/AngelosAura/app/game/GameSession.java#L628)

```mermaid
flowchart TD
    A["Start with no candidate"] --> B["Read the next slot or tile"]
    B --> C["Keep the first free slot or the closest open tile"]
    C --> D{"Found a matching inventory stack, or finished scanning?"}
    D -- No --> B
    D -- Yes --> E["Use the match or remembered candidate, or report failure"]
```

**Time.** Pickup visits up to s slots in O(s), with s fixed at eight. Placement checks up to V origins in O(V) scan time plus at most V collision queries. **Space.** Both use O(1) local state, plus collision-query scratch for placement.

### Sorting and merging

The renderer sorts visible actors by descending Y so closer objects can overlap farther ones. It merges that order with already sorted scenery and draws scenery first on a tie. The timing window sorts a copy of durations because percentile ranks need value order while expiry still needs timestamp order. The percentile uses the rounded-up rank and reads one array element. [`WorldRenderer.renderScene`](../app/src/org/AngelosAura/app/presentation/world/WorldRenderer.java#L156) · [`TimingWindow.statistics`](../app/src/org/AngelosAura/app/runtime/TimingWindow.java#L48) · [`TimingWindow.percentile`](../app/src/org/AngelosAura/app/runtime/TimingWindow.java#L68) · [`MapRenderer.visibleDepthLayers`](../app/src/org/AngelosAura/app/presentation/map/MapRenderer.java#L270) · [Percentile tests](../app/test/org/AngelosAura/app/runtime/TimingWindowTest.java)

```mermaid
flowchart TD
    A["Choose data to order"] --> B["Collect visible actors"]
    A --> C["Copy live durations"]
    B --> D["Sort actors by descending Y"]
    D --> E["Merge by Y with ordered scenery and draw"]
    C --> F["Sort durations by value"]
    F --> G["Read the 95th and 99th percentile ranks"]
```

**Time.** For n scene entries visited, v visible actors, and l visible scenery layers, collection and filtering cost O(n), actor sorting costs O(v log v) worst case, and the merge costs O(v + l), plus drawing. A timing snapshot copies t samples in O(t), sorts them in typically O(t log t) time, and reads ranks in O(1). The timing Javadoc uses a conservative O(t²) upper bound for the snapshot. **Space.** Actor sorting uses O(v) auxiliary space beyond the collected scenery. Timing uses O(t) for the copy and sort scratch, with the reusable array sized for peak occupancy.

### Breadth-first search

Pacman flood-fills from collision-free tile origins adjacent to the spawn to find where orbs may appear. With the gate closed, another flood fill limits where carried keys may respawn after defeat. The BFS chaser uses the same FIFO visit order and stores predecessors to recover a route with the fewest grid moves from the seeded origins. Diagonal moves count as one move each and cover more distance than cardinal moves. [`PacmanRun.reachableCells`](../app/src/org/AngelosAura/app/game/map/pacman/PacmanRun.java#L185) · [`PacmanRun.resetKeys`](../app/src/org/AngelosAura/app/game/map/pacman/PacmanRun.java#L559) · [Pacman reachability tests](../app/test/org/AngelosAura/app/game/PacmanRunTest.java) · [`Navigation.findRoute`](../app/src/org/AngelosAura/app/game/Navigation.java#L197)

```mermaid
flowchart TD
    A["Mark and enqueue legal start origins"] --> B{"Queue empty?"}
    B -- Yes --> E["Return reachable cells or finish pursuit search"]
    B -- No --> C["Dequeue oldest origin"]
    C --> F{"Pursuit target reached?"}
    F -- Yes --> G["Reconstruct the route"]
    F -- No --> D["Mark and enqueue each legal unseen neighbor"]
    D --> B
```

**Time.** Each origin is marked when enqueued, so the search visits at most V origins and inspects E neighbors in O(V + E) time, plus collision checks. **Space.** Marks or distances, the queue, and any predecessor array use O(V).

### Dijkstra, A*, and greedy best-first search

Mob pursuit first tests a direct segment and searches the movement grid when terrain blocks it. Cardinal moves cost 1 and diagonal moves cost √2. The four Pacman chasers select these three heap strategies or BFS by spawn index. [`Navigation.findRoute`](../app/src/org/AngelosAura/app/game/Navigation.java#L197) · [`Navigation.remainingDistance`](../app/src/org/AngelosAura/app/game/Navigation.java#L277) · [`PacmanChaser` strategies](../app/src/org/AngelosAura/app/game/map/pacman/PacmanChaser.java#L18) · [Mob pathfinding tests](../app/test/org/AngelosAura/app/game/MobPathfindingTest.java)

| Algorithm | Heap priority | Problem it solves and update rule |
| --- | --- | --- |
| Dijkstra | Smallest traveled distance `g` | Finds a shortest weighted grid detour. Relax a neighboring tile when the new cost is lower. Nonnegative weights make the goal's cost final when its current entry is popped. |
| BFS | FIFO discovery order | Expands in layers of grid moves. See [breadth-first search](#breadth-first-search). |
| A* | Smallest `g + h` | Finds a shortest weighted grid detour while using the goal to guide expansion. It uses the same relaxation rule with Euclidean distance `h` to the goal. Straight-line distance is a lower bound on the remaining cost and is consistent by the triangle inequality. |
| Greedy best-first | Smallest `h` | Pursues whichever frontier origin looks closest by straight-line distance. This can guide pursuit quickly on some layouts. The first legal visit sets a tile's predecessor. A wall can make these local choices produce a longer detour. |

```mermaid
flowchart TD
    A{"Direct segment clear?"}
    A -- Yes --> B["Return target waypoint"]
    A -- No --> C["Seed legal nearby origins in the strategy's heap"]
    C --> D{"Heap empty?"}
    D -- Yes --> E["Use fallback if available"]
    D -- No --> F["Pop minimum"]
    F --> J{"Entry stale?"}
    J -- Yes --> D
    J -- No --> G{"Current entry is the goal?"}
    G -- Yes --> H["Trace predecessors and reverse the path"]
    G -- No --> I["Enqueue legal neighbors on improvement or first visit"]
    I --> D
    E --> H
```

**Time.** A clear route needs one sweep. For a detour, array setup is O(V), there are at most O(E) successful neighbor updates, and each heap insertion or removal costs O(log V) on this bounded-degree grid. The upper bound is O(V log V) with O(V) collision queries. **Space.** Distances, predecessors, heap entries (including stale entries), and the output route use O(V), plus collision-query scratch.

### Reservoir sampling for unreachable destinations

When an unreachable target permits fallback, navigation picks one uniformly random reachable origin without collecting a separate list. After seeing the kth eligible origin, it replaces the current sample with probability 1/k. Every previous origin had probability 1/(k − 1) and survives with probability (k − 1)/k, so all k origins have probability 1/k. The start itself is excluded, and an actual goal takes priority over the sample. [`Navigation.findRoute` fallback loop](../app/src/org/AngelosAura/app/game/Navigation.java#L231)

```mermaid
flowchart TD
    A["Visit an eligible origin with fallback enabled"] --> B["Increment count k"]
    B --> C{"Random draw from 0 through k minus 1 equals 0?"}
    C -- Yes --> D["Replace the saved fallback"]
    C -- No --> E["Keep the saved fallback"]
    D --> F["Continue searching for the target"]
    E --> F
```

**Time.** O(r) expected additional work for r eligible origins, with one bounded random draw per origin. **Space.** O(1) additional space for the count and chosen index. Path reconstruction still uses the search's predecessor array.

### Sampling without replacement and shuffling

The AVL generator draws unique keys until the maze reaches the required height. It picks uniformly from the unused suffix of a key array, then fills the chosen position with the old front value and advances the front. This is the selection step of a partial Fisher–Yates shuffle. The door puzzle uses `Collections.shuffle` on an array-backed list to randomize dependency order independently of physical room numbering. [`TreeMazePuzzle.generate`](../app/src/org/AngelosAura/app/game/map/tree/TreeMazePuzzle.java#L57) · [`MemoizationPuzzle.generate`](../app/src/org/AngelosAura/app/game/map/memoization/MemoizationPuzzle.java#L129)

```mermaid
flowchart TD
    A["Prepare the keys or door numbers"] --> B{"Which puzzle?"}
    B -- Maze --> C["Draw from the unused suffix and remove the chosen key"]
    C --> D["Insert key into the AVL tree"]
    D --> E{"Required height reached?"}
    E -- No --> C
    E -- Yes --> F["Choose a target from the requested depth"]
    B -- Doors --> G["Shuffle the door numbers"]
    G --> H["Use their order to generate clues"]
```

**Time.** For a pool of k keys and n inserted nodes, initialization and selection cost O(k + n) apart from bounded random draws. Including insertion and target traversal, maze setup takes O(k + n log n). Shuffling d door numbers on the array-backed list takes O(d) swaps. **Space.** Maze setup uses O(k + n) for the pool, tree, and target candidates. The shuffle uses O(1) extra swap state beyond the O(d) list.

### AVL insertion and binary search tree lookup

The maze must provide a target-search route with manageable depth. Insertion recursively descends to the vacant child for a new key. Each call restores the same search ordering and balance invariant for its own subtree. As calls return, each ancestor is rebuilt with the new height. Balance is left height minus right height. A value outside −1 through 1 triggers a rotation. In a zigzag case the child rotates first. Rotations preserve the in-order key sequence and reduce the height imbalance. At a maze sign, compare the target with the current key. Equality ends the search. A smaller target goes left through the upper corridor and a larger target goes right through the lower one. Each comparison rules out the opposite subtree. For example, inserting 30, 20, 10 rotates right around 30 and puts 20 at the root. [`TreeMazePuzzle.insert`](../app/src/org/AngelosAura/app/game/map/tree/TreeMazePuzzle.java#L173) · [`rotateLeft`](../app/src/org/AngelosAura/app/game/map/tree/TreeMazePuzzle.java#L197) · [`rotateRight`](../app/src/org/AngelosAura/app/game/map/tree/TreeMazePuzzle.java#L203) · [`targetTurns`](../app/src/org/AngelosAura/app/game/map/tree/TreeMazePuzzle.java#L154) · [`TreeMaze.teleports`](../app/src/org/AngelosAura/app/game/map/tree/TreeMaze.java#L170) · [AVL and target-depth tests](../app/test/org/AngelosAura/app/game/map/tree/TreeMazePuzzleTest.java)

```mermaid
flowchart TD
    A["Start at the root"] --> B{"Inserting or looking up?"}
    B -- Insert --> C["Compare and recurse into the chosen child"]
    C --> D["Create a leaf at the empty position"]
    D --> E["Rebuild each ancestor and update its height"]
    E --> F{"Subtree unbalanced?"}
    F -- Yes --> G["Rotate child if needed, then rotate ancestor"]
    F -- No --> H["Return rebuilt subtree"]
    G --> H
    B -- Lookup --> I{"Target equals current key?"}
    I -- Yes --> J["Return the recorded turns"]
    I -- No --> K["Record left for smaller or right for larger, then move"]
    K --> I
```

**Time.** Insertion takes O(log n) for n AVL nodes because it touches one ancestor chain and each balance check and rotation takes O(1). Lookup takes O(d) for d turns, at most O(log n) in the generated tree. **Space.** Insertion takes O(log n) frames and rebuilt nodes. Lookup uses O(1) traversal state and O(d) to return the turns.

### Depth-first traversal and preorder reconstruction

The maze generator needs only the keys at a chosen depth. It visits the left and right subtrees and stops descending whenever it collects a key at that depth. Saving needs the exact room topology, so preorder traversal writes each key before its children and includes null markers. Loading consumes that same stream recursively and checks each key against bounds from its ancestors, recovering the shape of the original maze. [`TreeMazePuzzle.collectAtDepth`](../app/src/org/AngelosAura/app/game/map/tree/TreeMazePuzzle.java#L219) · [`SaveStore.writeNode`](../app/src/org/AngelosAura/app/runtime/SaveStore.java#L238) · [`TreeMazePuzzle.readNode`](../app/src/org/AngelosAura/app/game/map/tree/TreeMazePuzzle.java#L103) · [`fromPreorder`](../app/src/org/AngelosAura/app/game/map/tree/TreeMazePuzzle.java#L84) · [Save round-trip tests](../app/test/org/AngelosAura/app/runtime/SaveStoreTest.java)

```mermaid
flowchart TD
    A{"Traverse or restore?"}
    A -- Collect at depth --> B{"At the requested depth?"}
    B -- Yes --> J["Collect key and stop this branch"]
    B -- No --> C["For an existing node, recurse left then right"]
    A -- Save --> D["Write node key or null marker"]
    D --> E["For a key, recurse left then right"]
    A -- Load --> F["Read next value"]
    F --> G{"Null marker?"}
    G -- Yes --> H["Return empty child"]
    G -- No --> I["Validate bounds, read left and right, rebuild node"]
```

**Time.** For n visited nodes or preorder entries, traversal or reconstruction takes O(n). Each entry is handled once, and the final target check follows a single branch. **Space.** Up to O(h) frames for tree height h, plus the collected keys, serialized output, or O(n) reconstructed tree.

### Bottom-up password tabulation

The Memoization puzzle needs consistent passwords for clues that reuse other doors' answers. The first clue is literal. Each later clue reads one or two answers from earlier in the shuffled order and applies its arithmetic operator and immediately stores its own result at `answers[doorNumber - 1]`. Physical door numbers can differ from dependency order. If Door II holds 18, a clue using `[Door II] × 3` reads 18 and caches 54. Future references reuse that answer. [`MemoizationPuzzle.generate`](../app/src/org/AngelosAura/app/game/map/memoization/MemoizationPuzzle.java#L129) · [`reference`](../app/src/org/AngelosAura/app/game/map/memoization/MemoizationPuzzle.java#L193) · [`addDoor`](../app/src/org/AngelosAura/app/game/map/memoization/MemoizationPuzzle.java#L198) · [`submit`](../app/src/org/AngelosAura/app/game/map/memoization/MemoizationPuzzle.java#L233) · [Password tests](../app/test/org/AngelosAura/app/game/map/memoization/MemoizationPuzzleTest.java)

```mermaid
flowchart TD
    A["Evaluate and store the first literal clue"] --> B{"More doors in shuffled order?"}
    B -- Yes --> C["Read one or two stored prerequisite answers"]
    C --> D["Evaluate the new clue"]
    D --> E["Store the answer at its physical door index"]
    E --> B
    B -- No --> F["Validate future submissions by direct index"]
```

**Time.** O(d) for d doors with bounded operands and at most two references each. Sorting door locations during setup adds O(d log d). Each submission checks one answer in O(1). **Space.** O(d) for the answer table, generated clues, and generation order. [`MemoizationPuzzle` constructor](../app/src/org/AngelosAura/app/game/map/memoization/MemoizationPuzzle.java#L104)

### Bellman–Ford for the Route Guide

The purchased Route Guide finds a route to an outstanding key or the unlocked exit. Edge returns rank melee exposure first, then nearby enemy exposure, XP, and distance. Entering a fresh orb costs **−1 XP**. Each relaxation adds the edge return to its source tile's best known return and updates the destination and predecessor if the new return ranks higher. Repeated passes propagate improvements. Every cardinal step worsens distance, and the other components never improve on a cycle, so the best route can be simple. For a nearby key, a second relaxation run reuses the same edges and ranks distance ahead of XP after safety. The key wins only if the walk is within four tiles and preserves the best safety. [`PacmanRun.guideRoute`](../app/src/org/AngelosAura/app/game/map/pacman/PacmanRun.java#L314) · [`guidePaths`](../app/src/org/AngelosAura/app/game/map/pacman/PacmanRun.java#L361) · [`guideGoal`](../app/src/org/AngelosAura/app/game/map/pacman/PacmanRun.java#L390) · [Detailed Route Guide scoring](02-engine.md#pacman-route-guide) · [Pacman guide tests](../app/test/org/AngelosAura/app/game/PacmanRunTest.java)

```mermaid
flowchart TD
    A["Seed legal starts and score legal cardinal edges"] --> B["Scan edges from reachable sources"]
    B --> C["Replace a better destination return and predecessor"]
    C --> D{"Any improvement and passes still available?"}
    D -- Yes --> B
    D -- No --> E{"Any reachable objective?"}
    E -- No --> J["Return an empty route"]
    E -- Yes --> K["Choose the best reachable key or exit"]
    K --> F{"Candidate nearby key?"}
    F -- Yes --> G["Repeat relaxation with distance ahead of XP"]
    G --> H["Use nearby key if within four walking tiles and equally safe"]
    H --> I["Trace the chosen predecessor chain"]
    F -- No --> I
```

**Time.** For V tiles, E legal directed edges, m living enemies and P total relaxation passes, refresh costs O(V + m + E(m + P)), plus collision and visibility queries. Edge scoring checks each enemy once per edge, then each pass scans the same edge list. Since E ≤ 4V and each search runs at most V − 1 passes, the upper bound is O(V² + Vm). **Space.** O(V) for the bounded edge list, labels, predecessors, and returned route.

### Greedy Roman numeral formatting

Door labels use a descending table of Roman numeral values and tokens, including subtractive pairs. The formatter repeatedly takes the largest value that fits the remaining number. For 49 it takes `XL`, then `IX`, yielding `XLIX`. [`MemoizationPuzzle.romanNumber`](../app/src/org/AngelosAura/app/game/map/memoization/MemoizationPuzzle.java#L181)

```mermaid
flowchart TD
    A["Start at largest table entry"] --> B{"Value fits the remainder?"}
    B -- Yes --> C["Append token and subtract value"]
    C --> B
    B -- No --> D{"More table entries?"}
    D -- Yes --> E["Advance to the next smaller token"]
    E --> B
    D -- No --> F["Return formatted label"]
```

**Time.** O(r) for r output characters because the numeral table is fixed and each accepted token adds output. **Space.** O(r) for the builder and result, with O(1) other state.

### Prim's minimum spanning tree and rover patrol

Rovers need a closed patrol through the checkpoints reachable from home. Prim starts at the first checkpoint in the rover's `catPatrols` group and grows the cheapest connected set by selecting the lightest known edge from the current tree to an outside checkpoint. The navigator measures a clear direct leg or a Dijkstra detour that fits the rover's footprint. A checkpoint on the near side of a wall can be selected ahead of one that is closer in a straight line. Prim's cut property guarantees that a lightest edge across the chosen and outside checkpoints can belong to a minimum spanning tree. Authored order breaks ties.

The implementation then walks the tree in depth-first order, crossing each selected edge out and back at the checkpoint level. Backtracking can revisit checkpoints, and the final return home comes from the rover's wraparound. After a chase, the rover replans to its pending checkpoint. A rover with no other reachable checkpoint keeps home as its only patrol destination. [`Navigation.minimumSpanningPatrol`](../app/src/org/AngelosAura/app/game/Navigation.java#L74) · [`Navigation.routeLength`](../app/src/org/AngelosAura/app/game/Navigation.java#L142) · [`PacmanRover.patrol`](../app/src/org/AngelosAura/app/game/map/pacman/PacmanRover.java#L82) · [Patrol configuration](../assets/map/pacman.json) · [Patrol tree tests](../app/test/org/AngelosAura/app/game/MobPathfindingTest.java)

```mermaid
flowchart TD
    A["Deduplicate checkpoints and start at home"] --> B{"Outside checkpoint with finite best edge?"}
    B -- Yes --> C["Add the checkpoint with the cheapest edge"]
    C --> D["Measure routes from it to outside checkpoints"]
    D --> E["Update cheaper edge weights and parents"]
    E --> B
    B -- No --> F["Walk selected tree depth-first and backtrack"]
    F --> G["Return checkpoint order for the looping patrol"]
```

**Time.** For k checkpoints, repeated array scans and updates take O(k²). Up to O(k²) route searches give an O(k² V log V) upper bound for planning plus collision queries. Summing segment lengths is linear in the found route, and walking the final tree takes O(k). **Space.** O(k + V) for the tree, tour, and one temporary route search, plus collision-query scratch.

Kruskal solves the same spanning-tree problem by sorting edges globally and joining components. Prim grows from the rover's home and can discard each candidate route after measuring it.

### Swept collision detection

A character can cross a wall in one frame if collision is checked only at the destination. The engine expands terrain rectangles by the character hitbox and sweeps the character origin as a point. It tests intersection by finding when the segment is inside each rectangle's X and Y intervals simultaneously. The earliest contact clips movement on the blocked axis, and any remaining movement slides along the free axis. Navigation uses the same sweep to check route segments. [`TileCollisions.expandFor`](../app/src/org/AngelosAura/app/game/map/TileCollisions.java#L189) · [`MobCollisions.move`](../app/src/org/AngelosAura/app/game/map/TileCollisions.java#L282) · [`MobCollisions.clearPath`](../app/src/org/AngelosAura/app/game/map/TileCollisions.java#L242)

```mermaid
flowchart TD
    A["Look up rectangles near the swept segment"] --> B["Intersect each candidate's X and Y time intervals"]
    B --> C{"Any contact along the segment?"}
    C -- No --> D["Move to the destination"]
    C -- Yes --> E["Move to earliest contact and clip blocked axes"]
    E --> F{"Motion left on a free axis?"}
    F -- Yes --> A
    F -- No --> G["Return contact position"]
```

**Time.** O(c) narrow-phase work for c candidates examined across at most two sweeps, plus bucket lookup and any movement observer work. The source bounds the worst-case lookup by O(b²) for b indexed rectangles. **Space.** O(1) local sweep state plus O(b) worst-case reusable broad-phase scratch.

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
