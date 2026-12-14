# Data structures and algorithms

**Use of AI Declaration**: AI was **used** to draft this guide.

The rubric assigns **25%** to the application of DSA concepts. Its highest band calls for **eight or more topics used correctly and meaningfully**. The lower bands describe six to seven topics with good justification, four to five correctly applied topics, and two to three topics with limited depth.

For an eight-topic defense, show [arrays](#arrays-and-bit-sets), [hashing](#hash-maps-and-ordered-hash-collections), [sorting](#sorting-and-merging), [AVL trees](#avl-binary-search-tree), [breadth-first search](#breadth-first-search), [Dijkstra](#dijkstra-a-and-greedy-best-first-search), [dynamic programming](#bottom-up-password-tabulation), and [greedy formatting](#greedy-roman-numeral-formatting). [Prim's rover patrol](#prims-minimum-spanning-tree-and-rover-patrol) provides another example. Explain how the queue gives BFS its visit order and how the heap gives Dijkstra its priority order.

## Rubric coverage

The topic list gives examples. For each one you show, explain the problem it solves, how the implementation works, and why it fits.

| Topic on the rubric | Where to explain it in The King in Yellow | Reporter
| --- | --- | --- |
| Arrays | [Inventory slots and flattened tile indices](#arrays-and-bit-sets) | aki (Inventory)
| Linked lists | [libGDX JSON siblings](#linked-lists-and-stacks) and [ordered map definitions](#hash-maps-and-ordered-hash-collections) | Bonny (low prio!!!)
| Stacks | [libGDX parser stack and the Java call stack in the maze](#linked-lists-and-stacks) | bonny (low prio!!!)
| Queues | [Pacman reachability and the route frontier](#fifo-queues) | bonny
| Recursion | [Maze insertion](#avl-insertion-and-binary-search-tree-lookup) and [traversal and save reconstruction](#depth-first-traversal-and-preorder-reconstruction) | karasu (maze)
| Searching | [Inventory linear search](#linear-search-and-nearest-placement) and [binary search tree navigation](#avl-insertion-and-binary-search-tree-lookup) | aki (inventory)
| Sorting | [Back-to-front rendering and timing percentiles](#sorting-and-merging) | aki (low prio)
| Hashing | [Configuration lookup and map-session reuse](#hash-maps-and-ordered-hash-collections) | malgapo (low prio)
| Trees | [Generated AVL maze](#avl-binary-search-tree) | krasu
| Heaps | [Priority queues for mob routes](#min-heaps) | bon
| Graphs | [Movement grids and puzzle dependencies](#graphs) | aki
| BFS / DFS | [Reachable tiles](#breadth-first-search) and [depth-first maze traversal](#depth-first-traversal-and-preorder-reconstruction) | aki
| Dijkstra | [Shortest weighted mob detours](#dijkstra-a-and-greedy-best-first-search) | bon
| MST (Prim / Kruskal) | [Prim on Pacman rover checkpoints](#prims-minimum-spanning-tree-and-rover-patrol) | bon
| Dynamic programming | [Password tabulation](#bottom-up-password-tabulation) and [Bellman–Ford relaxation](#bellmanford-for-the-route-guide) | christian
| Greedy algorithms | [Greedy best-first pursuit](#dijkstra-a-and-greedy-best-first-search) and [Roman numeral formatting](#greedy-roman-numeral-formatting) | christian

### Additional applications

These examples are also implemented in The King in Yellow and go beyond the examples named in the table.

| Topic | Where to explain it in The King in Yellow |
| --- | --- |
| Bit sets | [Reachability, collected orbs, and key flags](#arrays-and-bit-sets) |
| Rolling window | [FIFO expiry and a running sum for frame timings](#fifo-queues) |
| Spatial indexing | [Terrain rectangle buckets](#spatial-buckets) |
| Nearest open position | [Placement by minimum squared distance](#linear-search-and-nearest-placement) |
| A* | [Weighted mob detours guided by Euclidean distance](#dijkstra-a-and-greedy-best-first-search) |
| Reservoir sampling | [Uniform fallback for an unreachable destination](#reservoir-sampling-for-unreachable-destinations) |
| Sampling without replacement and shuffling | [Unique maze keys and randomized door dependency order](#sampling-without-replacement-and-shuffling) |
| Swept collision detection | [Earliest terrain contact and sliding](#swept-collision-detection) |

## Runtime architecture

### Startup and frame loop

`GameApplication` coordinates the frame. `GameSession` updates gameplay state, which the world renderer and HUD read. The frame loop calls navigation and collision through the session's actors when they need to move. [`Main.main`](../app/src/org/AngelosAura/app/Main.java#L12) · [`GameApplication.render`](../app/src/org/AngelosAura/app/runtime/GameApplication.java#L377) · [`GameSession.update`](../app/src/org/AngelosAura/app/game/GameSession.java#L930)

```mermaid
flowchart TD
    launch["Load content and tuning, then open the desktop window"] --> create["Initialize graphics, input, and menus"]
    create --> frame["Poll menus, opening a new or saved run on selection"]
    frame --> title{"Title screen or load picker?"}
    title -- Yes --> menu["Draw the menu"]
    menu --> frame
    title -- No --> paused{"Gameplay paused by menu?"}
    paused -- Yes --> draw
    paused -- No --> fade{"Map fade active?"}
    fade -- Yes --> transition["Advance the fade and open the destination when ready"]
    fade -- No --> controls["Handle UI and gameplay input"]
    controls --> simulate{"Gameplay input branch reached?"}
    simulate -- Yes --> session["Step GameSession and refresh the Route Guide when applicable"]
    simulate -- No --> camera
    session --> camera["Follow the player with the camera"]
    transition --> camera
    camera --> draw["Draw world, HUD, and active overlays"]
    draw --> frame
```

### Map and room transitions

The runtime uses the destination ID to find a cached session and creates one from map geometry and run state as needed. Generated maze crossings can also use a prepared adjoining room. [`GameApplication.updateSimulation`](../app/src/org/AngelosAura/app/runtime/GameApplication.java#L1071) · [`GameApplication.openMap`](../app/src/org/AngelosAura/app/runtime/GameApplication.java#L184) · [`TeleportFade.advance`](../app/src/org/AngelosAura/app/runtime/TeleportFade.java#L40)

```mermaid
flowchart TD
    pending["GameSession emits a pending teleport"] --> maze{"Crossing within the same generated maze?"}
    maze -- Yes --> lookup
    maze -- No --> black["Fade out and present a fully black frame"]
    black --> lookup{"Cached session or prepared adjoining room available?"}
    lookup -- Yes --> reuse["Reuse the session at the arrival point"]
    lookup -- No --> build["Create the session with shared inventory and any saved room state"]
    reuse --> carry["Carry player state into the destination"]
    build --> carry
    carry --> activate["Apply map tuning and activate the session and renderer"]
    activate --> continuous{"Continuous maze crossing?"}
    continuous -- Yes --> camera["Continue with the existing camera shifted into the next room"]
    continuous -- No --> appear["Fade in with a camera initialized at the destination"]
    camera --> resume["Resume normal gameplay"]
    appear --> resume
```

## Data structures used

### Arrays and bit sets

- **Inventory slots.** An `Item[]` holds eight numbered slots. All UI actions use the same offset, `slot - 1`, and a drop leaves a `null` entry so the other slot numbers stay stable. A fixed array matches the fixed set of hotkeys. Access and replacement take O(1), a full scan takes O(s), and storage is O(s) for s slots. [`Inventory.itemAt`](../app/src/org/AngelosAura/app/game/Inventory.java#L121)
- **Tile and door indices.** Navigation flattens coordinates to `y * columns + x` and uses that index in distance and predecessor arrays. Pacman uses the same indexing for reachable cells, collected orbs, and key flags in `BitSet` fields. Door answers also have a direct index, `doorNumber - 1`, independent of generation order. Dense integer IDs give O(1) indexed access without a lookup table. Grid arrays take O(V) entries for V tiles, bit sets pack V flags into O(V) bits, and door answers take O(d) entries for d doors. [`Navigation.findRoute`](../app/src/org/AngelosAura/app/game/Navigation.java#L197) · [`PacmanRun` grid fields](../app/src/org/AngelosAura/app/game/map/pacman/PacmanRun.java#L97) · [`MemoizationPuzzle.addDoor`](../app/src/org/AngelosAura/app/game/map/memoization/MemoizationPuzzle.java#L233)

The inventory hotkey and the tile coordinates each give a direct index into their respective storage. The values here are illustrative.

```mermaid
flowchart LR
    key["Hotkey 3"] --> slot["items[2]"]
    slot --> item["Item stack or null"]
    tile["Tile (2, 1) in a 4-column grid"] --> id["Tile ID 6"]
    id --> distance["distance[6]"]
    id --> predecessor["previous[6]"]
    id --> bits["reachable bit 6"]
```

### Linked lists and stacks

- **Linked siblings.** libGDX's `JsonValue` connects children through `next` and `prev`. `Config` walks those links once before indexing fields by name. The sibling list fits a sequential pass over an object's children. Following a link takes O(1) and traversing k siblings takes O(k) time with O(1) traversal state and O(k) stored nodes. [`GameAssets.Config` constructor](../app/src/org/AngelosAura/app/game/content/GameAssets.java#L1491) · [GameAssets tests](../app/test/org/AngelosAura/app/content/GameAssetsTest.java)
- **Stacks.** The libGDX JSON reader tracks opened objects and arrays in nesting order. The last container opened is the first one closed, and the top of the stack identifies the container receiving the next value. The Java call stack serves the same last-in, first-out role for pending tree visits and AVL insertion. The parser's growable array takes amortized O(1) per push, O(1) per pop or peek, and O(h) space at nesting depth h. An inventory item stack represents a quantity in one slot. Tree recursion uses O(h) frames for height h. [`GameAssets.Config` parser entry point](../app/src/org/AngelosAura/app/game/content/GameAssets.java#L1478) · [`TreeMazePuzzle.insert`](../app/src/org/AngelosAura/app/game/map/tree/TreeMazePuzzle.java#L173) · [`SaveStore.writeNode`](../app/src/org/AngelosAura/app/runtime/SaveStore.java#L297)

JSON siblings are linked in file order. The parser's stack tracks nesting while it builds that tree.

```mermaid
flowchart LR
    subgraph siblings["One object's children"]
        parent["Parent"] -- first child --> first["Field A"]
        first -- next --> second["Field B"]
        second -- prev --> first
        second -- next --> third["Field C"]
        third -- prev --> second
    end
    subgraph stack["Open containers"]
        top["Top · current array"] --> bottom["Below · enclosing object"]
    end
```

### FIFO queues

- **Search frontiers.** Pacman reachability appends tile IDs to an integer array and reads them with a separate cursor. Each tile enters at most once, so a capacity of V covers the whole search with O(1) operations and O(V) space. Mob BFS uses a growable `ArrayDeque` with amortized O(1) enqueue, O(1) dequeue, and O(V) space. Both preserve discovery order, so the search finishes one layer of grid moves before the next. [`PacmanRun.reachableCells`](../app/src/org/AngelosAura/app/game/map/pacman/PacmanRun.java#L236) · [`Navigation.findRoute`](../app/src/org/AngelosAura/app/game/Navigation.java#L197)
- **Timing window.** Two synchronized libGDX `LongQueue` instances hold completion times and durations. The earliest sample is at the front, so expiry removes old samples without searching the entire window. Recording and eviction also update the running sum, so a timing snapshot can compute the mean in O(1). Each sample enters and leaves once, giving amortized O(1) work per recording and O(n) peak storage. A single recording can take O(n) when many samples expire or the buffers grow. [`TimingWindow.record`](../app/src/org/AngelosAura/app/runtime/TimingWindow.java#L26)

The reachability queue stores tile IDs between its read cursor and append cursor. The timing window keeps corresponding entries at the same logical position in its two queues.

```mermaid
flowchart LR
    subgraph frontier["Reachability queue"]
        head["Read cursor"] --> current["Tile 6"] --> next["Tile 7"] --> tail["Append cursor"]
    end
    subgraph timing["Timing queues · oldest to newest"]
        t1["Completion time A"] --> t2["Completion time B"]
        d1["Duration A"] --> d2["Duration B"]
        t1 -.- d1
        t2 -.- d2
    end
```

### Hash maps and ordered hash collections

- **Lookups by ID.** `GameAssets.Config` indexes fields by name and uses `putIfAbsent` to detect duplicates. `GameApplication` caches room sessions by map ID so revisits recover simulation state, and `Navigation` caches patrol legs by footprint and endpoint pair. Hashing fits IDs and compound keys that have no natural array position. For k entries and bounded keys, lookup is expected O(1), with O(k) as a conservative worst-case bound. Storage for the entries is O(k), in addition to the referenced sessions or routes. Indexing k config fields takes expected O(k), with a conservative O(k²) hash bound. [`GameAssets.Config` constructor](../app/src/org/AngelosAura/app/game/content/GameAssets.java#L1491) · [`GameApplication` session lookup](../app/src/org/AngelosAura/app/runtime/GameApplication.java#L198) · [`Navigation.patrolLeg`](../app/src/org/AngelosAura/app/game/Navigation.java#L58)
- **Authored order.** The map catalog uses `LinkedHashMap` to preserve authored insertion order in available-map listings while supporting lookup by ID. Patrol setup uses `LinkedHashSet` to collapse duplicate checkpoints while retaining the first point as home. These collections combine hash membership with an insertion-order list. They store O(k) entries, support expected O(1) lookup, and walk the entries in O(k) time. [`GameAssets.Catalog`](../app/src/org/AngelosAura/app/game/content/GameAssets.java#L53) · [Available-map listing](../app/src/org/AngelosAura/app/game/content/GameAssets.java#L160) · [`Navigation.minimumSpanningPatrol`](../app/src/org/AngelosAura/app/game/Navigation.java#L74)

A session lookup follows the map ID to the session. The ordered map catalog also keeps links between entries to preserve listing order.

```mermaid
flowchart LR
    id["Map ID"] -- hash lookup --> session["GameSession"]
    subgraph catalog["Ordered map catalog"]
        first["First authored entry"] -- order link --> second["Second authored entry"]
        second -- order link --> third["Third authored entry"]
    end
    catalogId["Catalog ID"] -- hash lookup --> second
```

### Min-heaps

A Java `PriorityQueue` stores the pending origins for Dijkstra, A*, and greedy best-first search. Each visit stores the priority computed for its search mode, and the heap pops the lowest value first. The heap avoids scanning the whole frontier every time an origin is selected. Reading the minimum takes O(1), restoring heap order after insertion or removal takes O(log q) for q queued entries, and the heap uses O(q) space. An insertion that grows the backing array can also copy O(q) entries. [`Navigation.findRoute` frontier selection](../app/src/org/AngelosAura/app/game/Navigation.java#L213)

The root of this example heap holds the next entry to pop. A parent's priority is at most either child's priority. Siblings can appear in either order.

```mermaid
flowchart TD
    root["Tile 6 · priority 2"] --> left["Tile 9 · priority 7"]
    root --> right["Tile 7 · priority 4"]
    left --> leaf["Tile 13 · priority 9"]
```

### AVL binary search tree

Each maze node holds a key, two child references, and a cached height. Smaller keys lie in the left subtree and larger keys in the right. The children map directly to the room's two choices, and the balance bound keeps even an unlucky insertion order from creating a long chain of rooms. Cached heights let insertion check a node's balance in O(1). The tree stores O(n) nodes and its O(log n) height bounds the insertion and search paths. [`TreeMazePuzzle.Node`](../app/src/org/AngelosAura/app/game/map/tree/TreeMazePuzzle.java#L22) · [`TreeMazePuzzle.section`](../app/src/org/AngelosAura/app/game/map/tree/TreeMazePuzzle.java#L126)

This three-room example shows the search ordering and cached subtree heights.

```mermaid
flowchart TD
    root["Key 20 · height 2"] -- left / upper corridor --> left["Key 10 · height 1"]
    root -- right / lower corridor --> right["Key 30 · height 1"]
```

### Graphs

- **Movement graph.** Vertices are integer sprite origins, and each edge clears a collision sweep with the actor's footprint. Mob navigation generates up to eight neighbors on demand so it can use the current footprint without storing a separate adjacency list. The Route Guide caches up to four legal directed moves per tile for the current footprint, then computes fresh scores once per refresh for all relaxation passes. This gives O(V) search storage with generated neighbors or O(V + E) storage including the guide's explicit E edges, where E ≤ 4V for the guide. [`Navigation.findRoute`](../app/src/org/AngelosAura/app/game/Navigation.java#L197) · [`PacmanGuide.legalMoves`](../app/src/org/AngelosAura/app/game/map/pacman/PacmanGuide.java#L192)
- **Door dependency graph.** A prerequisite door points to a dependent door through a reference in the dependent clue. Each arithmetic clue has up to two references to earlier doors. The final clue references every earlier door. This makes the graph acyclic and gives the generator a dependency order up front. The clues store O(d) vertices and edges for d doors. [`MemoizationPuzzle.generate`](../app/src/org/AngelosAura/app/game/map/memoization/MemoizationPuzzle.java#L152)
- **Rover checkpoint graph.** Each vertex is an authored checkpoint. The weight of a candidate connection is its collision-free route length. Prim keeps one best weight and parent per checkpoint and measures edges as needed, avoiding a full matrix of routes. The selected edges are stored as child lists with O(k) total tree state for k checkpoints, plus one temporary route search. [`Navigation.minimumSpanningPatrol`](../app/src/org/AngelosAura/app/game/Navigation.java#L74)

Movement edges connect origins the footprint can traverse. Door edges point from prerequisites to the door whose clue uses those answers.

```mermaid
flowchart LR
    subgraph movement["Movement grid fragment"]
        a["Tile (1, 1)"] <-->|"clear sweep"| b["Tile (2, 1)"]
        b <-->|"clear sweep"| c["Tile (2, 2)"]
    end
    subgraph doors["Door dependencies"]
        one["Door II"] --> dependent["Door I"]
        two["Door III"] --> dependent
    end
```

### Spatial buckets

Collision detection hashes four-tile bucket coordinates to arrays of rectangle IDs. A local query can inspect nearby candidates instead of visiting the full terrain list. Oversized rectangles have a separate list, which keeps each rectangle's bucket memberships bounded. The index uses O(b) space for b rectangles. A single bucket lookup takes expected O(1) plus the candidate scan. Multi-bucket queries gather, sort, and deduplicate IDs or fall back to the full list. The source gives a conservative O(b²) worst-case bound for broad-phase work and O(b) reusable scratch. [`TileCollisions.SpatialBuckets`](../app/src/org/AngelosAura/app/game/map/TileCollisions.java#L358) · [`SpatialBuckets.candidates`](../app/src/org/AngelosAura/app/game/map/TileCollisions.java#L413)

A rectangle overlapping two buckets contributes the same ID to both. Oversized rectangles are stored in a separate list.

```mermaid
flowchart LR
    a["Bucket (0, 0)"] --> first["Rectangle 2"]
    a --> shared["Rectangle 5"]
    b["Bucket (1, 0)"] --> shared
    large["Oversized list"] --> big["Rectangle 8"]
```

## Algorithms used

For grid searches, **V** is the number of tile origins and **E** is the number of candidate edges unless the section specifies otherwise. The grid has bounded degree, so E = O(V). Collision and visibility queries are counted separately where their cost depends on the terrain index. In the pseudocode, `id` flattens an origin to its tile index, `CLEAR_PATH` tests a footprint sweep, and random integer ranges include both endpoints.

### Linear search and nearest placement

Inventory pickup scans all slots for an existing stack of the identical item instance and remembers the first empty slot for a new stack. It keeps scanning after a gap because the matching stack may be farther along. Placement uses a related scan when the requested origin is blocked. It keeps the open origin with the smallest squared distance to the request, avoiding square roots and storing one candidate. [`Inventory.addItem`](../app/src/org/AngelosAura/app/game/Inventory.java#L139) · [`GameSession.nearestOpenPosition`](../app/src/org/AngelosAura/app/game/GameSession.java#L881)

```text
ADD_ITEM(item):
    firstEmpty ← NONE
    for i from 0 to slots.length - 1:
        if slots[i] is the same object as item:
            slots[i].quantity ← slots[i].quantity + 1
            return true
        if slots[i] is null and firstEmpty is NONE:
            firstEmpty ← i
    if firstEmpty is NONE:
        return false
    slots[firstEmpty] ← item
    return true

NEAREST_OPEN_ORIGIN(request, footprint):
    closest ← NONE
    bestDistance ← infinity
    for each origin in row-major order:
        distance ← (origin.x - request.x)² + (origin.y - request.y)²
        if distance < bestDistance and footprint fits at origin:
            closest ← origin
            bestDistance ← distance
    if closest is NONE:
        raise "Map has no open tile for the footprint"
    return closest
```

**Time.** Pickup visits up to s slots in O(s), with s fixed at eight. Placement checks up to V origins in O(V) scan time plus at most V collision queries. **Space.** Both use O(1) local state, plus collision-query scratch for placement.

### Sorting and merging

The renderer sorts visible actors by descending Y so closer objects can overlap farther ones. It merges that order with already sorted scenery and draws scenery first on a tie. The timing window sorts a copy of durations because percentile ranks need value order while expiry still needs timestamp order. The percentile uses the rounded-up rank and reads one array element. [`WorldRenderer.renderScene`](../app/src/org/AngelosAura/app/presentation/world/WorldRenderer.java#L164) · [`TimingWindow.statistics`](../app/src/org/AngelosAura/app/runtime/TimingWindow.java#L48) · [`TimingWindow.percentile`](../app/src/org/AngelosAura/app/runtime/TimingWindow.java#L68) · [`MapRenderer.visibleDepthLayers`](../app/src/org/AngelosAura/app/presentation/map/MapRenderer.java#L270) · [Percentile tests](../app/test/org/AngelosAura/app/runtime/TimingWindowTest.java)

```text
DRAW_DEPTH_PASS(visibleActors, visibleScenery):
    stably sort visibleActors by descending world Y
    layer ← 0
    for each actor in visibleActors:
        while layer < visibleScenery.length and visibleScenery[layer].y >= actor.y:
            draw visibleScenery[layer]
            layer ← layer + 1
        draw actor
    draw the remaining visibleScenery layers in order

RECORD_TIMING(completion, duration):
    while completionTimes is not empty and completion - completionTimes.front >= window:
        remove the oldest completion time
        totalNanos ← totalNanos - remove the oldest duration
    append completion and duration to their respective queues
    totalNanos ← totalNanos + duration

TIMING_STATISTICS(durations, totalNanos):
    n ← durations.length
    if n = 0:
        return (0, 0, 0)
    sorted ← copy of live durations
    sort sorted in ascending order
    return (totalNanos DIV n, sorted[ceil(0.95 × n) - 1], sorted[ceil(0.99 × n) - 1])
```

**Time.** For n scene entries visited, v visible actors, and l visible scenery layers, collection and filtering cost O(n), actor sorting costs O(v log v) worst case, and the merge costs O(v + l), plus drawing. A timing snapshot copies t samples in O(t), sorts them in typically O(t log t) time, and reads ranks in O(1). The timing Javadoc uses a conservative O(t²) upper bound for the snapshot. **Space.** Actor sorting uses O(v) auxiliary space beyond the collected scenery. Timing uses O(t) for the copy and sort scratch, with the reusable array sized for peak occupancy.

### Breadth-first search

Pacman flood-fills from collision-free tile origins adjacent to the spawn to find where orbs may appear. With the gate closed, another flood fill limits where carried keys may respawn after defeat. The BFS chaser uses the same FIFO visit order and stores predecessors to recover a route with the fewest grid moves from the seeded origins. Diagonal moves count as one move each and cover more distance than cardinal moves. [`PacmanRun.reachableCells`](../app/src/org/AngelosAura/app/game/map/pacman/PacmanRun.java#L236) · [`PacmanRun.resetKeys`](../app/src/org/AngelosAura/app/game/map/pacman/PacmanRun.java#L449) · [Pacman reachability tests](../app/test/org/AngelosAura/app/game/PacmanRunTest.java) · [`Navigation.findRoute`](../app/src/org/AngelosAura/app/game/Navigation.java#L197)

```text
REACHABLE_CELLS(start, footprint):
    seen ← empty bit set
    queue ← integer array with one entry per tile
    head, tail ← 0, 0
    for each in-bounds floor/ceiling corner of start:
        if CLEAR_PATH(start, corner, footprint):
            set seen[id(corner)]
            queue[tail] ← id(corner)
            tail ← tail + 1
    while head < tail:
        current ← queue[head]
        head ← head + 1
        for each in-bounds neighboring origin, including diagonals:
            if seen[id(neighbor)] is clear and CLEAR_PATH(current, neighbor, footprint):
                set seen[id(neighbor)]
                queue[tail] ← id(neighbor)
                tail ← tail + 1
    return seen
```

**Time.** Each origin is marked when enqueued, so the search visits at most V origins and inspects E neighbors in O(V + E) time, plus collision checks. **Space.** Marks or distances, the queue, and any predecessor array use O(V).

### Dijkstra, A*, and greedy best-first search

Mob pursuit first tests a direct segment and searches the movement grid when terrain blocks it. Cardinal moves cost 1 and diagonal moves cost √2. The four Pacman chasers select these three heap strategies or BFS by spawn index. [`Navigation.findRoute`](../app/src/org/AngelosAura/app/game/Navigation.java#L197) · [`Navigation.remainingDistance`](../app/src/org/AngelosAura/app/game/Navigation.java#L283) · [`PacmanChaser` strategies](../app/src/org/AngelosAura/app/game/map/pacman/PacmanChaser.java#L20) · [Mob pathfinding tests](../app/test/org/AngelosAura/app/game/MobPathfindingTest.java)

| Algorithm | Heap priority | Problem it solves and update rule |
| --- | --- | --- |
| Dijkstra | Smallest traveled distance `g` | Finds a shortest weighted grid detour. Relax a neighboring tile when the new cost is lower. Nonnegative weights make the goal's cost final when its current entry is popped. |
| BFS | FIFO discovery order | Expands in layers of grid moves. See [breadth-first search](#breadth-first-search). |
| A* | Smallest `g + h` | Finds a shortest weighted grid detour while using the goal to guide expansion. It uses the same relaxation rule with Euclidean distance `h` to the goal. Straight-line distance is a lower bound on the remaining cost and is consistent by the triangle inequality. |
| Greedy best-first | Smallest `h` | Pursues whichever frontier origin looks closest by straight-line distance. This can guide pursuit quickly on some layouts. The first legal visit sets a tile's predecessor. A wall can make these local choices produce a longer detour. |

```text
FIND_ROUTE(start, target, footprint, mode, allowFallback):
    require target inside the grid
    if start = target:
        return []
    if CLEAR_PATH(start, target, footprint):
        return [target]

    g ← array filled with infinity
    previous ← predecessor array
    frontier ← queue or min-heap according to mode
    firstVisitWins ← mode is BFS or greedy best-first
    for each in-bounds floor/ceiling corner of start:
        if CLEAR_PATH(start, corner, footprint):
            g[id(corner)] ← Euclidean distance from start to corner
            previous[id(corner)] ← NONE
            push (id(corner), g[id(corner)]) onto frontier

    destination, eligibleCount ← NONE, 0
    while frontier is not empty:
        (tile, recordedCost) ← remove next entry from frontier
        if recordedCost ≠ g[tile]:
            continue
        if position(tile) ≠ start:
            if position(tile) = target:
                destination ← tile
                break
            if allowFallback:
                (destination, eligibleCount) ← SAMPLE_FALLBACK(tile, destination, eligibleCount)

        for each in-bounds neighbor in row-major order, including diagonals:
            next ← id(neighbor)
            candidate ← recordedCost + (√2 for a diagonal, otherwise 1)
            if firstVisitWins:
                improves ← g[next] = infinity
            else:
                improves ← candidate < g[next]
            if improves and CLEAR_PATH(tile, next, footprint):
                g[next] ← candidate
                previous[next] ← tile
                push (next, candidate) onto frontier

    path ← follow previous from destination to NONE, omitting the exact start
    return reverse(path)
```

**Time.** A clear route needs one sweep. For a detour, array setup is O(V), there are at most O(E) successful neighbor updates, and each heap insertion or removal costs O(log V) on this bounded-degree grid. The upper bound is O(V log V) with O(V) collision queries. **Space.** Distances, predecessors, heap entries (including stale entries), and the output route use O(V), plus collision-query scratch.

### Reservoir sampling for unreachable destinations

When an unreachable target permits fallback, navigation picks one uniformly random reachable origin without collecting a separate list. After seeing the kth eligible origin, it replaces the current sample with probability 1/k. Every previous origin had probability 1/(k − 1) and survives with probability (k − 1)/k, so all k origins have probability 1/k. The start itself is excluded, and an actual goal takes priority over the sample. [`Navigation.findRoute` fallback loop](../app/src/org/AngelosAura/app/game/Navigation.java#L229)

```text
SAMPLE_FALLBACK(tile, chosen, count):
    count ← count + 1
    if uniformInteger(0, count - 1) = 0:
        chosen ← tile
    return (chosen, count)
```

**Time.** O(r) expected additional work for r eligible origins, with one bounded random draw per origin. **Space.** O(1) additional space for the count and chosen index. Path reconstruction still uses the search's predecessor array.

### Sampling without replacement and shuffling

The AVL generator draws unique keys until the maze reaches the required height. It picks uniformly from the unused suffix of a key array, then fills the chosen position with the old front value and advances the front. This is the selection step of a partial Fisher–Yates shuffle. The door puzzle uses `Collections.shuffle` on an array-backed list to randomize dependency order independently of physical room numbering. [`TreeMazePuzzle.generate`](../app/src/org/AngelosAura/app/game/map/tree/TreeMazePuzzle.java#L57) · [Door order shuffle](../app/src/org/AngelosAura/app/game/map/memoization/MemoizationPuzzle.java#L139)

```text
GENERATE_MAZE(random):
    targetDepth ← uniformInteger(MIN_TARGET_DEPTH, MAX_TARGET_DEPTH)
    unused ← array of all allowed keys in ascending order
    root, front ← null, 0
    while HEIGHT(root) <= MAX_TARGET_DEPTH:
        pick ← uniformInteger(front, unused.length - 1)
        key ← unused[pick]
        unused[pick] ← unused[front]
        front ← front + 1
        root ← INSERT_AVL(root, key)
    candidates ← keys collected at targetDepth
    return (root, uniformChoice(candidates))

SHUFFLED_DOOR_ORDER(doorCount):
    doors ← [1, 2, ..., doorCount]
    for i from doors.length - 1 down to 1:
        j ← uniformInteger(0, i)
        swap doors[i] and doors[j]
    return doors
```

**Time.** For a pool of k keys and n inserted nodes, initialization and selection cost O(k + n) apart from bounded random draws. Including insertion and target traversal, maze setup takes O(k + n log n). Shuffling d door numbers on the array-backed list takes O(d) swaps. **Space.** Maze setup uses O(k + n) for the pool, tree, and target candidates. The shuffle uses O(1) extra swap state beyond the O(d) list.

### AVL insertion and binary search tree lookup

The maze must provide a target-search route with manageable depth. Insertion recursively descends to the vacant child for a new key. Each call restores the same search ordering and balance invariant for its own subtree. As calls return, each ancestor is rebuilt with the new height. Balance is left height minus right height. A value outside −1 through 1 triggers a rotation. In a zigzag case the child rotates first. Rotations preserve the in-order key sequence and reduce the height imbalance. At a maze sign, compare the target with the current key. Equality ends the search. A smaller target goes left through the upper corridor and a larger target goes right through the lower one. Each comparison rules out the opposite subtree. For example, inserting 30, 20, 10 rotates right around 30 and puts 20 at the root. [`TreeMazePuzzle.insert`](../app/src/org/AngelosAura/app/game/map/tree/TreeMazePuzzle.java#L173) · [`rotateLeft`](../app/src/org/AngelosAura/app/game/map/tree/TreeMazePuzzle.java#L197) · [`rotateRight`](../app/src/org/AngelosAura/app/game/map/tree/TreeMazePuzzle.java#L203) · [`targetTurns`](../app/src/org/AngelosAura/app/game/map/tree/TreeMazePuzzle.java#L154) · [`TreeMaze.teleports`](../app/src/org/AngelosAura/app/game/map/tree/TreeMaze.java#L170) · [AVL and target-depth tests](../app/test/org/AngelosAura/app/game/map/tree/TreeMazePuzzleTest.java)

`NODE(key, left, right)` constructs a node and caches one plus the larger child height. Empty children have height zero. `BALANCE` subtracts the right height from the left. The generator supplies unique keys and a target present in the tree.

```text
INSERT_AVL(node, key):
    if node is null:
        return NODE(key, null, null)
    if key < node.key:
        node ← NODE(node.key, INSERT_AVL(node.left, key), node.right)
    else:
        node ← NODE(node.key, node.left, INSERT_AVL(node.right, key))

    if BALANCE(node) > 1:
        if BALANCE(node.left) < 0:
            node ← NODE(node.key, ROTATE_LEFT(node.left), node.right)
        return ROTATE_RIGHT(node)
    if BALANCE(node) < -1:
        if BALANCE(node.right) > 0:
            node ← NODE(node.key, node.left, ROTATE_RIGHT(node.right))
        return ROTATE_LEFT(node)
    return node

ROTATE_LEFT(node):
    pivot ← node.right
    return NODE(pivot.key, NODE(node.key, node.left, pivot.left), pivot.right)

ROTATE_RIGHT(node):
    pivot ← node.left
    return NODE(pivot.key, pivot.left, NODE(node.key, pivot.right, node.right))

TARGET_TURNS(root, target):
    node, turns ← root, []
    while node.key ≠ target:
        if target < node.key:
            append "L" to turns
            node ← node.left
        else:
            append "R" to turns
            node ← node.right
    return turns
```

**Time.** Insertion takes O(log n) for n AVL nodes because it touches one ancestor chain and each balance check and rotation takes O(1). Lookup takes O(d) for d turns, at most O(log n) in the generated tree. **Space.** Insertion takes O(log n) frames and rebuilt nodes. Lookup uses O(1) traversal state and O(d) to return the turns.

### Depth-first traversal and preorder reconstruction

The maze generator needs only the keys at a chosen depth. It visits the left and right subtrees and stops descending whenever it collects a key at that depth. Saving needs the exact room topology, so preorder traversal writes each key before its children and includes null markers. Loading consumes that same stream recursively and checks each key against bounds from its ancestors, recovering the shape of the original maze. [`TreeMazePuzzle.collectAtDepth`](../app/src/org/AngelosAura/app/game/map/tree/TreeMazePuzzle.java#L219) · [`SaveStore.writeNode`](../app/src/org/AngelosAura/app/runtime/SaveStore.java#L297) · [`TreeMazePuzzle.readNode`](../app/src/org/AngelosAura/app/game/map/tree/TreeMazePuzzle.java#L103) · [`fromPreorder`](../app/src/org/AngelosAura/app/game/map/tree/TreeMazePuzzle.java#L84) · [Save round-trip tests](../app/test/org/AngelosAura/app/runtime/SaveStoreTest.java)

```text
COLLECT_AT_DEPTH(node, depth, keys):
    if node is null:
        return
    if depth = 0:
        append node.key to keys
        return
    COLLECT_AT_DEPTH(node.left, depth - 1, keys)
    COLLECT_AT_DEPTH(node.right, depth - 1, keys)

WRITE_PREORDER(node, output):
    if node is null:
        write null to output
        return
    write node.key to output
    WRITE_PREORDER(node.left, output)
    WRITE_PREORDER(node.right, output)

READ_PREORDER(input, lower, upper, depth):
    require input has another entry
    key ← read next entry from input
    if key is null:
        return null
    require lower < key < upper and depth <= MAX_TARGET_DEPTH
    left ← READ_PREORDER(input, lower, key, depth + 1)
    right ← READ_PREORDER(input, key, upper, depth + 1)
    return NODE(key, left, right)

RESTORE_MAZE(input, target):
    root ← READ_PREORDER(input, 0, KEY_COUNT + 1, 0)
    require target exists in root by binary search tree lookup
    require input is exhausted
    return (root, target)
```

**Time.** For n visited nodes or preorder entries, traversal or reconstruction takes O(n). Each entry is handled once, and the final target check follows a single branch. **Space.** Up to O(h) frames for tree height h, plus the collected keys, serialized output, or O(n) reconstructed tree.

### Bottom-up password tabulation

The Memoization puzzle needs consistent passwords for clues that reuse other doors' answers. The first clue uses literal operands. Each subsequent arithmetic clue reads one or two answers from earlier in the shuffled order. The generator stores each result at `answers[doorNumber - 1]` and limits their running sum to 999,999. The last door in evaluation order asks for that sum. Physical door numbers can differ from dependency order. If Door II holds 18, a clue using `[Door II] × 3` reads 18 and caches 54. Future references reuse that answer. [`MemoizationPuzzle.generate`](../app/src/org/AngelosAura/app/game/map/memoization/MemoizationPuzzle.java#L152) · [`reference`](../app/src/org/AngelosAura/app/game/map/memoization/MemoizationPuzzle.java#L228) · [`addDoor`](../app/src/org/AngelosAura/app/game/map/memoization/MemoizationPuzzle.java#L233) · [`submit`](../app/src/org/AngelosAura/app/game/map/memoization/MemoizationPuzzle.java#L278) · [Password tests](../app/test/org/AngelosAura/app/game/map/memoization/MemoizationPuzzleTest.java)

```text
GENERATE_DOORS(doorCount):
    order ← SHUFFLED_DOOR_ORDER(doorCount)
    total ← 0
    for i from 0 to doorCount - 2:
        door ← order[i]
        if i = 0:
            (left, operator, right) ← random literal equation with an integer answer
        else:
            first ← choose a door uniformly from order[0 .. i - 1]
            left ← reference to first with value answers[first - 1]
            if i >= 2 and coin flip succeeds:
                second ← choose uniformly from the same prefix excluding first
                right ← reference to second with value answers[second - 1]
                if left.value + right.value <= MAX_ANSWER and coin flip succeeds:
                    operator ← add
                else:
                    place the larger-valued term on the left
                    operator ← subtract
            else:
                (operator, right) ← choose bounded literal arithmetic for left.value
        answer ← apply operator to left.value and right.value
        if total + answer > MAX_ANSWER:
            answer ← min(first referenced password, floor((MAX_ANSWER - total) / 2))
            replace the clue with first referenced password minus
                (first referenced password - answer)
        answers[door - 1] ← answer
        clues[door - 1] ← format expression and record referenced door numbers
        total ← total + answer
    finalDoor ← order[doorCount - 1]
    clues[finalDoor - 1] ← "Sum of all other passwords"
    answers[finalDoor - 1] ← total

SUBMIT(door, guess):
    if guess ≠ answers[door - 1]:
        return false
    set unlocked[door - 1]
    return true
```

**Time.** O(d) for d doors with bounded operands and O(d) total references. Sorting door locations during setup adds O(d log d). Each submission checks one answer in O(1). **Space.** O(d) for the answer table, generated clues, and generation order. [`MemoizationPuzzle` constructor](../app/src/org/AngelosAura/app/game/map/memoization/MemoizationPuzzle.java#L120)

### Bellman–Ford for the Route Guide

The purchased Route Guide finds a route to an outstanding key or the unlocked exit. Edge returns rank melee exposure first, then nearby enemy exposure, XP, and distance. Entering a fresh orb costs **−1 XP**. Each relaxation adds the edge return to its source tile's best known return and updates the destination and predecessor if the new return ranks higher. Repeated passes propagate improvements. Every cardinal step worsens distance, and the other components never improve on a cycle, so the best route can be simple. For a nearby key, a second relaxation run reuses the same edges and ranks distance ahead of XP after safety. The key wins only if the walk is within four tiles and is at least as safe as the default route. [`PacmanRun.guideRoute`](../app/src/org/AngelosAura/app/game/map/pacman/PacmanRun.java#L351) · [`guidePaths`](../app/src/org/AngelosAura/app/game/map/pacman/PacmanGuide.java#L142) · [`guideGoal`](../app/src/org/AngelosAura/app/game/map/pacman/PacmanGuide.java#L171) · [Detailed Route Guide scoring](02-engine.md#pacman-route-guide) · [Pacman guide tests](../app/test/org/AngelosAura/app/game/PacmanRunTest.java)

```text
GUIDE_ROUTE(start, currentTerrain, hostiles):
    if puzzle is complete:
        return []
    goals ← [exit] if the gate is unlocked, otherwise the outstanding key locations
    seeds ← scored start segments to reachable corners with a clear sweep
    edges ← cached legal cardinal moves for this footprint with fresh signed returns
    normalOrder ← (melee, nearby, XP, distance)
    nearOrder ← (melee, nearby, distance, XP)

    paths ← RELAX_GUIDE(seeds, edges, normalOrder)
    goal ← highest-ranked reachable goal in paths, breaking ties by smaller tile ID
    if goal is NONE:
        return []
    if exit is locked:
        nearbyKeys ← goals at most four tiles away by Euclidean distance
        if nearbyKeys is not empty:
            alternatives ← RELAX_GUIDE(seeds, edges, nearOrder)
            nearGoal ← best reachable nearby key in alternatives with walking distance <= 4,
                       breaking ties by smaller tile ID
            if nearGoal exists and its safety rank >= safety rank of goal:
                goal, paths ← nearGoal, alternatives
    return reverse of the predecessor chain from goal to NONE

RELAX_GUIDE(seeds, edges, order):
    best ← copy of seeds
    parent ← array filled with NONE
    repeat at most reachableTileCount - 1 times:
        improved ← false
        for each (from, to, signedReturn) in edges:
            if best[from] is absent:
                continue
            candidate ← best[from] + signedReturn
            if best[to] is absent or candidate ranks higher than best[to] under order:
                best[to] ← candidate
                parent[to] ← from
                improved ← true
        if not improved:
            break
    return (best, parent)
```

**Time.** For V tiles, E legal directed edges, m living enemies and P total relaxation passes, refresh costs O(V + m + E(m + P)), plus collision and visibility queries. Edge scoring checks each enemy once per edge, then each pass scans the same edge list. Since E ≤ 4V and each search runs at most V − 1 passes, the upper bound is O(V² + Vm). **Space.** O(V) for the bounded edge list, labels, predecessors, and returned route.

### Greedy Roman numeral formatting

Door labels use a descending table of Roman numeral values and tokens, including subtractive pairs. The formatter repeatedly takes the largest value that fits the remaining number. For 49 it takes `XL`, then `IX`, yielding `XLIX`. [`MemoizationPuzzle.romanNumber`](../app/src/org/AngelosAura/app/game/map/memoization/MemoizationPuzzle.java#L216)

```text
ROMAN_NUMBER(number):
    output ← empty string builder
    for each (value, token) in descending numeral table:
        while number >= value:
            append token to output
            number ← number - value
    return output as a string
```

**Time.** O(r) for r output characters because the numeral table is fixed and each accepted token adds output. **Space.** O(r) for the builder and result, with O(1) other state.

### Prim's minimum spanning tree and rover patrol

Rovers need a closed patrol through the checkpoints reachable from home. Prim starts at the first checkpoint in the rover's `catPatrols` group and grows the cheapest connected set by selecting the lightest known edge from the current tree to an outside checkpoint. The navigator measures a clear direct leg or a Dijkstra detour that fits the rover's footprint. A checkpoint on the near side of a wall can be selected ahead of one that is closer in a straight line. Prim's cut property guarantees that a lightest edge across the chosen and outside checkpoints can belong to a minimum spanning tree. Authored order breaks ties.

The implementation then walks the tree in depth-first order, crossing each selected edge out and back at the checkpoint level. Backtracking can revisit checkpoints, and the final return home comes from the rover's wraparound. After a chase, the rover replans to its pending checkpoint. A rover with no other reachable checkpoint keeps home as its only patrol destination. [`Navigation.minimumSpanningPatrol`](../app/src/org/AngelosAura/app/game/Navigation.java#L74) · [`Navigation.routeLength`](../app/src/org/AngelosAura/app/game/Navigation.java#L142) · [`PacmanRover.patrol`](../app/src/org/AngelosAura/app/game/map/pacman/PacmanRover.java#L82) · [Patrol configuration](../assets/maps/pacman/pacman.json) · [Patrol tree tests](../app/test/org/AngelosAura/app/game/MobPathfindingTest.java)

```text
PLAN_PATROL(checkpoints, footprint):
    points ← deduplicate checkpoints, keeping first occurrence
    if points.length < 2:
        return points
    included ← array filled with false
    weight ← array filled with infinity
    parent ← array filled with NONE
    children ← empty child list for each point
    weight[0] ← 0

    repeat at most points.length times:
        vertex ← first excluded checkpoint with minimum finite weight
        if vertex is NONE:
            break
        included[vertex] ← true
        if parent[vertex] exists:
            append vertex to children[parent[vertex]]
        for each excluded checkpoint next in authored order:
            route ← FIND_ROUTE(points[vertex], points[next], footprint, Dijkstra, false)
            if route exists and its length from points[vertex] < weight[next]:
                weight[next] ← length of route from points[vertex]
                parent[next] ← vertex

    tour ← []
    nextChild ← array filled with 0
    vertex ← 0
    loop:
        append points[vertex] to tour
        if nextChild[vertex] < children[vertex].length:
            child ← children[vertex][nextChild[vertex]]
            nextChild[vertex] ← nextChild[vertex] + 1
            vertex ← child
        else if vertex ≠ 0:
            vertex ← parent[vertex]
        else:
            break
    if tour.length > 1:
        remove the final home entry so wraparound supplies that leg
    return tour
```

**Time.** For k checkpoints, repeated array scans and updates take O(k²). Up to O(k²) route searches give an O(k² V log V) upper bound for planning plus collision queries. Summing segment lengths is linear in the found route, and walking the final tree takes O(k). **Space.** O(k + V) for the tree, tour, and one temporary route search, plus collision-query scratch.

Kruskal solves the same spanning-tree problem by sorting edges globally and joining components. Prim grows from the rover's home and can discard each candidate route after measuring it.

### Swept collision detection

A character can cross a wall in one frame if collision is checked only at the destination. The engine expands terrain rectangles by the character hitbox and sweeps the character origin as a point. It tests intersection by finding when the segment is inside each rectangle's X and Y intervals simultaneously. The earliest contact clips movement on the blocked axis, and any remaining movement slides along the free axis. Navigation uses the same sweep to check route segments. [`TileCollisions.expandFor`](../app/src/org/AngelosAura/app/game/map/TileCollisions.java#L189) · [`MobCollisions.move`](../app/src/org/AngelosAura/app/game/map/TileCollisions.java#L282) · [`MobCollisions.clearPath`](../app/src/org/AngelosAura/app/game/map/TileCollisions.java#L242)

Slab times come from dividing the distances to the near and far faces by the movement component on that axis. A stationary axis strictly inside the slab spans all times.

```text
MOVE(start, target, expandedTerrain, observer):
    while start ≠ target:
        delta ← target - start
        firstContact ← 1
        stop ← target
        blockedAxes ← empty set
        for each rectangle in spatial bucket candidates for segment start → target:
            if a stationary axis lies on or outside that rectangle's slab:
                continue
            (entryX, exitX, nearX) ← slab times and near face for X
            (entryY, exitY, nearY) ← slab times and near face for Y
            entry ← max(entryX, entryY)
            if entry < 0 or entry > firstContact or entry >= min(exitX, exitY):
                continue
            if entry < firstContact:
                firstContact ← entry
                stop ← target
                clear blockedAxes
            for each axis whose entry time equals entry:
                add axis to blockedAxes
                stop[axis] ← near face on that axis

        if blockedAxes is empty:
            report segment start → target to observer if present
            return target
        contact ← start + firstContact × delta
        for each axis in blockedAxes:
            contact[axis] ← stop[axis]
        report segment start → contact to observer if present
        start, target ← contact, stop
    return start

BUCKET_CANDIDATES(start, target):
    range ← inclusive bucket bounds of the segment's bounding box
    if index is empty, range is invalid, or range exceeds the rectangle-count budget:
        return all rectangle IDs
    if range is one bucket and oversized is empty:
        return that bucket's IDs
    merged ← oversized rectangle IDs followed by the IDs in each bucket in range
    sort merged by rectangle ID
    compact consecutive duplicate IDs in place
    return merged
```

**Time.** O(c) narrow-phase work for c candidates examined across at most two sweeps, plus bucket lookup and any movement observer work. The source bounds the worst-case lookup by O(b²) for b indexed rectangles. **Space.** O(1) local sweep state plus O(b) worst-case reusable broad-phase scratch.

## Demonstration and defense

| What to show | What to explain aloud | Code or test to open |
| --- | --- | --- |
| Select, drop, and recover an inventory item | The key maps directly to an array index. A drop clears that index, and pickup scans for an existing stack or an empty slot. | [GameSession tests](../app/test/org/AngelosAura/app/game/GameSessionTest.java) |
| Follow the target through two tree maze forks and save the run | Each comparison discards one subtree. AVL rotations keep the tree shallow. Preorder DFS and null markers preserve the same layout on load. | [AVL generation tests](../app/test/org/AngelosAura/app/game/map/tree/TreeMazePuzzleTest.java) · [Save tests](../app/test/org/AngelosAura/app/runtime/SaveStoreTest.java) |
| Enter Pacman and use **Shift+F4** to view mob paths | A legal edge needs a clear footprint sweep. Contrast the chasers’ frontier priorities with Prim’s choice of the cheapest connection from a rover’s existing tree. | [Mob pathfinding tests](../app/test/org/AngelosAura/app/game/MobPathfindingTest.java) · [Pacman rover tests](../app/test/org/AngelosAura/app/game/PacmanRunTest.java) |
| Buy Route Guide at the tree maze exit, then hold it in Pacman | Explain a fresh orb’s signed return, the higher priority for enemy avoidance, and why walking distance around a wall decides which keys qualify as nearby. | [Pacman tests](../app/test/org/AngelosAura/app/game/PacmanRunTest.java) |
| Read a Memoization clue that refers to an earlier password | The reference points to a prerequisite. A dependency-ordered pass fills the answer array once and later clues read existing entries. | [Memoization tests](../app/test/org/AngelosAura/app/game/map/memoization/MemoizationPuzzleTest.java) |
| Move behind scenery or toggle **Shift+F1** | Rendering sorts visible actors by depth. Timing sorts a copy of the durations while its queue retains arrival order. | [WorldRenderer](../app/src/org/AngelosAura/app/presentation/world/WorldRenderer.java) · [Timing tests](../app/test/org/AngelosAura/app/runtime/TimingWindowTest.java) |

Run the automated examples from the repository root with `./run test`. See the [engine guide](02-engine.md) for runtime behavior beyond the rubric.
