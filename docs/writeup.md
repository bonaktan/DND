**Chapter I**

**Introduction**

*The King in Yellow* is a single-player desktop role-playing game (RPG) developed in Java 25. The project demonstrates how core Data Structures and Algorithms (DSA) concepts support practical game mechanics rather than existing solely as abstract exercises.

The game has a retro-inspired pixel-art aesthetic. Gameplay spans map exploration, collision handling, inventory management, enemy encounters, and combat.

To keep gameplay rules testable and decouple content authoring from Java compilation, the application is organized around a single Gradle subproject using libGDX 1.14.2, LWJGL 3.4.3, OpenGL, Gradle 9.7.1, and JUnit Jupiter 6.0.1, with Git and GitHub for version control.

**Chapter II**

**Problem Statement**

Building an interactive RPG requires coordinating spatial state, entity updates, asset loading, and player actions cleanly across frames. Relying on ad-hoc collections or unstructured loops makes inventory operations, obstacle collision, enemy routing, and runtime diagnostics harder to maintain and verify as gameplay grows.

Specifically, the project addresses the following technical problems:

- **Spatial and Map Representation.** How can tile maps, terrain collision rectangles, depth-sorted scenery, and multi-map transitions be represented and queried reliably during gameplay?

- **Inventory and World Drops.** How can a fixed-capacity player inventory and dynamic map-local dropped items be managed with clear ownership and predictable lookup and update behavior?

- **Navigation and Encounter Behavior.** How can non-player characters (NPCs) and mobs navigate terrain, follow patrol routes or pursue the player, and resolve combat interactions without tight coupling to rendering?

- **Configuration and Diagnostics.** How can the game validate external JSON, TMX/TSX, and Aseprite assets and expose live tuning and diagnostics?

**Chapter III**

Objectives

**General Objectives**

To develop a single-player Java 25 desktop RPG (*The King in Yellow*) that applies Data Structures and Algorithms to core gameplay systems while maintaining a clear architectural separation between authoritative simulation rules, asset validation, and OpenGL rendering.

**Specific Objectives**

- **Map Exploration and Session Transitions.** Support authored tile maps and the procedurally generated Tree Maze, along with tile collision geometry and teleport triggers. Preserve player inventory and health across map transitions.

- **Inventory and Drop Mechanics.** Implement an eight-slot player inventory and world drop subsystem with reference-based stacking, slot selection, drop permissions, and terrain footprint validation.

- **Pathfinding and Mob AI.** Apply implicit graph shortest-path routing alongside constrained random waypoint selection and checkpoint patrol loops for wandering/patrolling mobs and pursuing skeletons.

- **Data-Driven Content and Runtime Diagnostics.** Validate external JSON definitions through content registries and TMX/TSX maps and Aseprite files through their loaders. Provide live runtime tuning and diagnostic overlays.

- **Modular Architecture and Automated Verification.** Organize the app subproject so gameplay logic executes independently of the desktop graphics backend and can be verified with JUnit Jupiter tests.

**Chapter IV**

Scope and Limitations

**Scope**

Based on the objectives of the system, it has:

- **Graphical User Interface:** The game uses the libGDX library and OpenGL rendering.

- **Campaign Flow:** The campaign visits five map entries in order. It starts in the Village, then proceeds through the generated Tree Maze, Pacman, Memoization, and the boss arena.

- **Movement, Inventory, and Combat:** Eight-directional player movement with velocity ramping, an eight-slot inventory for items, tools and powerups, and melee combat with hostile mobs.

**Limitations**

- **Single-Player and Offline Only.** The game runs locally as a single-player experience.

- **Target Play Duration.** The design targets 2–3 minutes per map during normal play and 10–15 minutes for a fast full-game playthrough.

**Chapter V**

**Data Structures Used**

Data structures are the main highlight of this project. The engine selects between multiple linear and non-linear data structures to match access patterns across simulation, content parsing, collisions, and rendering.

| **Data Structure** | **Documented Implementation / Location** | **Primary Operation and Architectural Rationale** |
| --- | --- | --- |
| **Array** | Eight-element Item array in Inventory, long arrays in TimingWindow, a two-dimensional Cell array in libGDX's TiledMapTileLayer accessed by MapRenderer, a float array in TerrainBatch, and pixel and byte buffers in AsepriteDecoder | Provides $O(1)$ indexed slot access, bounded linear scans over fixed capacities, and contiguous primitive storage without wrapper object overhead. |
| **ArrayList** | Mob and DroppedItem lists in GameSession, and layer and cel lists in AsepriteDecoder | Supports dynamic entity counts with $O(1)$ indexed access, amortized $O(1)$ appends, and contiguous index ranges for optional parallel mob updates. |
| **Queue (Circular Buffer)** | Two libGDX LongQueue instances backed by long arrays with wrapping head and tail indices in TimingWindow | Maintains a sliding 1-second window of timestamp-duration pairs with $O(1)$ FIFO eviction per expired entry and amortized $O(1)$ insertion. |
| **Stack** | libGDX JsonReader container stack (JsonValue) during GameAssets parsing | Tracks nested JSON objects and arrays in LIFO order so closing delimiters restore the enclosing parent container cleanly. |
| **Linked List / Linked Map** | JsonValue sibling pointers (next and prev) and the LinkedHashMap map registry in GameAssets | Enables $O(1)$ neighbor traversal across parsed JSON fields and preserves authored insertion order in the map catalog. |
| **Tree** | Rooted JsonValue document hierarchy in GameAssets | Represents parent-child nesting across configuration levels (e.g., root -> maps -> individual map definitions) while sibling links traverse each level. |
| **Hash Table / Map** | HashMap for JSON fields, LinkedHashMap for the map catalog, LongMap for packed collision bucket coordinates, ObjectMap for texture caching, and EnumMap for live tuning overrides | Hash maps provide expected $O(1)$ lookup. EnumMap uses an array indexed by enum ordinal for $O(1)$ lookup. |
| **Graph (Implicit)** | Tile/origin grid in Navigation and Mob, with a flattened tile index and a FIFO queue or min-heap according to the search mode | Generates collision-free cardinal and diagonal neighbor edges on demand without allocating a full adjacency list. |
*Table* *1.* *Data Structures used and the documented applications*

**Chapter VI**

**Algorithms Used**

| **Algorithm** | **Usage** |
| :---: | :---: |
| Array | Inventory slots  |
| Linked Lists | JsonValue sibling links used when reading JSON definitions |
| Stacks | The libGDX JSON parser uses a stack to track nested containers |
| Queue | FIFO frontier for Pacman reachability and breadth-first mob routing |
| Recursion | Procedural map generation in *Tree Maze* level |
| Searching | Linear scan for a matching item instance or the first empty inventory slot |
| Sorting | Timing percentiles, back-to-front world rendering, and Aseprite cel ordering |
| Hashing | Asset setting management |
| Trees | Procedural map generation in *Tree* *Maze* level |
| Heaps | Priority queue for mob path |
| Graphs | Collision-checked movement grids and Memoization door dependencies |
| Breadth-First Search | Finds reachable tiles for Pacman key respawns and routes one Pacman chaser |
| Depth First Search | Collects target candidates at a chosen Tree Maze depth and walks the rover's patrol tree |
| Bellman–Ford | Pathfinding for the *Route Guide* power up |
| Dijkstra | Weighted shortest-path routing for mobs, including one Pacman chaser |
| Minimum Spanning Tree | Prim's algorithm builds Pacman rover patrol trees over reachable checkpoints |
| Greedy Algorithms | Roman numeral formatting for *Memoization* level |
*Table 2. Algorithm Usage*

**Chapter** **VII**

**Pseudocode**

The following pseudocode traces how the game reads content, updates the world, finds routes, generates puzzles, and renders a frame.

**JSON Nesting and Configuration Lookup**

    PARSE_JSON(tokens):
        stack = []
        root = None
        for token in tokens:
            if token.closes_container:
                stack.pop()
                continue

            value = the JSON value represented by token
            if stack:
                attach value to the parent at the top of the stack and link it to its siblings
            else:
                root = value
            if token.opens_container:
                stack.append(value)
        return root

    INDEX_CONFIG(object):
        fields = {}
        child = the object's first child
        while child is not None:
            if child.name in fields:
                report a duplicate field and stop parsing this object
            fields[child.name] = child.value
            check that the field name and any tuning value are valid
            child = child.next
        return fields

**Inventory and World Drops**

The inventory keeps eight numbered slots. Empty slots stay in place so the same number always addresses the same slot. Ordinary insertion compares item instances, while potion purchases and quest updates find stacks by item ID.

    INSERT_ITEM(item):
        first_empty = None
        for each index and slot in inventory order:
            if slot holds the same item instance:
                slot.quantity = slot.quantity + 1
                return True
            if slot is None and first_empty is None:
                first_empty = index

        if first_empty is None:
            return False
        slots[first_empty] = item
        return True

    ACCESS_SLOT(number, action):
        if number is outside 1 through 8:
            report an invalid slot number
            return
        index = number - 1
        if action == "select":
            selected_slot = index
        elif action == "clear":
            slots[index] = None
        else:
            return slots[index]

    ADD_POTION(item_id):
        for each slot in inventory order:
            if slot holds that potion ID and can accept another unit:
                slot.quantity = slot.quantity + 1
                return True
        return INSERT_ITEM(a new stack containing one potion)

    UPDATE_QUEST_STACK(item_id, count):
        for each slot in inventory order:
            if slot holds item_id:
                if count == 0:
                    clear that slot
                else:
                    slot.quantity = count
                return True
        if count == 0:
            return True
        return INSERT_ITEM(a new non-droppable stack containing count items)

    CONSUME_SELECTED_ITEM():
        stack = the selected stack after the game approves its use
        stack.quantity = stack.quantity - 1
        if stack.quantity == 0:
            clear the selected slot and keep its number selected

    DROP_SELECTED_STACK(player_position, artwork_size):
        stack = the selected slot's contents
        if stack is empty or dropping is disabled for this item:
            return
        footprint = the artwork rectangle centered on the player's tile
        if footprint overlaps solid terrain:
            return
        clear the selected slot and keep its number selected
        try to restore purchased tools now that a slot has opened
        append the whole stack and player_position to this map's drop list

    RECOVER_DROPPED_STACKS(segment):
        for each drop in the current map:
            if segment starts within half a tile of the drop:
                continue
            nearest = the point on segment closest to the drop
            if nearest is within half a tile and terrain leaves a clear path to the drop:
                if INSERT_ITEM(drop.stack):
                    mark the drop for removal
        remove the marked drops together

**Variable Timestep Simulation Step**

    STEP_SIMULATION(frame_seconds, movement, attack, workers):
        remember the movement and attack input for this step
        if frame_seconds is zero, negative, or nonfinite:
            return

        elapsed = min(frame_seconds, 0.25)
        advance simulation timers by elapsed and remove expired damage impacts
        if pacman_active:
            advance the Pacman clock by frame_seconds and check for pickups

        resolve the pending player attack if it is ready
        if workers and independent_mobs_only and len(mobs) >= 3:
            split the mob list into two ranges and wait for both updates to finish
        else:
            update the mobs in one pass using elapsed

        check the Pacman gate and edge warps when that level is active
        advance boss or hostile behavior using elapsed
        if tree_maze_active:
            advance the maze clock by frame_seconds and collect any experience pickups

**Swept Terrain Collision and Teleport Triggers**

    SWEEP_MOVEMENT(position, velocity, movement, elapsed, terrain):
        velocity = the current velocity adjusted toward the movement input over elapsed
        target = position + velocity * elapsed
        while position != target:
            candidates = rectangles from nearby terrain buckets, plus oversized rectangles
            remove duplicate candidates
            contact = the earliest intersection with a candidate along the movement segment
            if contact is None:
                report the clear segment from position to target
                return target
            report the segment from position to the contact point
            position = contact.position
            target = the current target clamped at the contact point on the blocked axes
        return position

    CHECK_TELEPORTS(segments, triggers):
        for segment in segments:
            first = None
            for trigger in triggers:
                if trigger.contains(segment.start):
                    continue
                entry = the point where the segment first enters the trigger
                if entry is not None and (first is None or entry.time < first.time):
                    first = entry
            if first is not None:
                queue the trigger with the earliest entry
                return

**Breadth-First Search for Pacman Reachability and Pursuit**

    SEARCH_BREADTH_FIRST(start, footprint, target, terrain):
        if target is not None and clear_path(start, target, footprint, terrain):
            return [target]

        queue = reachable origins next to start, in a first-in, first-out queue
        seen = the set of origins already in the queue
        previous = {}
        while queue:
            origin = remove the oldest entry from the queue
            if origin == target:
                return the route traced back through previous
            for each neighboring tile inside the grid:
                if neighbor is unseen and the footprint can move there from origin:
                    seen.add(neighbor)
                    previous[neighbor] = origin
                    queue.append(neighbor)

        if target is None:
            return seen
        return route_fallback_if_enabled(seen, previous, start)

    RESPAWN_KEYS(start, footprint, carried_keys, surviving_keys, locked_terrain):
        reachable = SEARCH_BREADTH_FIRST(start, footprint, None, locked_terrain)
        candidates = reachable tiles excluding the spawn, exit, gate, and surviving keys
        for key in carried_keys:
            if not candidates:
                break
            index = a random index in candidates
            move key to candidates[index]
            candidates[index] = candidates[-1]
            candidates.pop()

**Heap-Based Mob Routing**

Dijkstra orders entries by traveled distance. A* adds straight-line distance to the goal. Greedy best-first search uses straight-line distance alone and retains the first visit to each tile.

    FIND_MOB_ROUTE(start, target, footprint, mode, allow_fallback):
        if start == target:
            return []
        if clear_path(start, target, footprint):
            return [target]

        distance, previous, heap = initialize the search from reachable origins near start
        count = 0
        fallback = None
        while heap:
            origin, cost = remove the lowest-priority entry from the heap
            if cost != distance[origin]:
                continue
            if origin == target:
                return the route traced back through previous
            if allow_fallback and origin != start:
                count += 1
                if randint(1, count) == 1:
                    fallback = origin

            for each cardinal or diagonal neighbor inside the grid:
                step_cost = sqrt(2) if is_diagonal(origin, neighbor) else 1
                candidate = cost + step_cost
                old_cost = distance.get(neighbor, infinity)
                if mode == "greedy":
                    improves = neighbor has never been reached
                else:
                    improves = candidate < old_cost
                if improves and clear_path(origin, neighbor, footprint):
                    distance[neighbor] = candidate
                    previous[neighbor] = origin
                    priority = the score for the selected search mode
                    add the new entry to the heap

        if fallback is not None:
            return the route traced back from fallback
        return []

**Tree Maze Generation with AVL Insertion and Depth-First Search**

    GENERATE_TREE_MAZE(key_pool):
        target_depth = randint(4, 10)
        root = None
        first_unused = 0
        while height(root) <= 10:
            index = a random index in the unused part of key_pool
            swap key_pool[index] with the first unused entry
            root = AVL_INSERT(root, key_pool[first_unused])
            first_unused += 1
        candidates = []
        COLLECT_AT_DEPTH(root, target_depth, candidates)
        return root and a randomly chosen candidate

    AVL_INSERT(node, key):
        if node is None:
            return a new leaf with this key

        if key < node.key:
            node = rebuild(node, left=AVL_INSERT(node.left, key))
        else:
            node = rebuild(node, right=AVL_INSERT(node.right, key))

        if balance(node) > 1:
            if balance(node.left) < 0:
                node = rebuild(node, left=rotate_left(node.left))
            return rotate_right(node)
        if balance(node) < -1:
            if balance(node.right) > 0:
                node = rebuild(node, right=rotate_right(node.right))
            return rotate_left(node)
        return node

    COLLECT_AT_DEPTH(node, depth, candidates):
        if node is None:
            return
        if depth == 0:
            candidates.append(node.key)
            return
        COLLECT_AT_DEPTH(node.left, depth - 1, candidates)
        COLLECT_AT_DEPTH(node.right, depth - 1, candidates)

**Prim’s Minimum Spanning Tree and Rover Patrol**

    PLAN_ROVER_PATROL(checkpoints, footprint):
        points = checkpoints with duplicates removed in their original order
        if len(points) < 2:
            return points

        home = points[0]
        included = set()
        weight = {point: infinity for point in points}
        parent = {}
        weight[home] = 0
        while True:
            point = the reachable checkpoint outside the tree with the lightest connection
            if point is None:
                break
            included.add(point)
            for neighbor in points:
                if neighbor in included:
                    continue
                route = FIND_MOB_ROUTE(point, neighbor, footprint, "dijkstra", False)
                if not route:
                    continue
                length = the total length of the route
                if length < weight[neighbor]:
                    weight[neighbor] = length
                    parent[neighbor] = point

        patrol = a depth-first walk that records checkpoints when descending and backtracking
        if len(patrol) > 1:
            remove the final return home because the patrol loops back to it
        return patrol

**Bellman–Ford for the Route Guide**

    FIND_GUIDE_ROUTE(player, keys, gate, enemies, terrain, uncollected_orbs):
        goals = the exit if the gate is unlocked, otherwise the remaining keys
        seeds = the scores of reachable origins near the player
        edges = legal cardinal moves scored using enemy exposure, orb cost, and distance
        reachable_tile_count = count_reachable_tiles(terrain)
        normal_order = ("melee", "nearby", "xp", "distance")
        best, previous = RELAX(seeds, edges, normal_order, reachable_tile_count)
        goal = best_reachable_goal(goals, best, normal_order)
        if goal is None:
            return []

        nearby_keys = outstanding keys within four tiles in a straight line
        if not gate.unlocked and nearby_keys:
            near_order = ("melee", "nearby", "distance", "xp")
            near_best, near_previous = RELAX(seeds, edges, near_order, reachable_tile_count)
            candidate = the best nearby key with a walking distance of at most four tiles
            if candidate is not None and safety(near_best[candidate]) >= safety(best[goal]):
                goal, previous = candidate, near_previous
        return trace_route(previous, goal)

    RELAX(seeds, edges, order, reachable_tile_count):
        best = seeds.copy()
        previous = {}
        for _ in range(reachable_tile_count - 1):
            changed = False
            for source, destination, score in edges:
                if source not in best:
                    continue
                candidate = the source's best score plus this edge's score, component by component
                if destination not in best or ranks_higher(candidate, best[destination], order):
                    best[destination] = candidate
                    previous[destination] = source
                    changed = True
            if not changed:
                break
        return best, previous

**Memoization Door Answers and Uniform Index Selection**

    GENERATE_DOOR_ANSWERS(door_positions):
        order = assign door numbers by position, then shuffle their evaluation order
        answers = [0] * len(order)
        total = 0
        for index, door in enumerate(order[:-1]):
            if index == 0:
                clue = an arithmetic expression using literal numbers
            else:
                first = random_index(index)
                references = [order[first]]
                if index >= 2 and coin_flip():
                    second = CHOOSE_OTHER_INDEX(index, first)
                    references.append(order[second])
                clue = an arithmetic expression that uses the selected earlier answers
            answer = the result of the clue, adjusted if needed to keep the running sum within its limit
            answers[door - 1] = answer
            total += answer

        answers[order[-1] - 1] = total
        return answers

    CHOOSE_OTHER_INDEX(n, excluded):
        assert n >= 2 and 0 <= excluded < n
        index = a uniform random integer from 0 through n - 2
        if index >= excluded:
            index += 1
        return index

**Greedy Roman Numeral Formatting**

    FORMAT_ROMAN_NUMERAL(number):
        output = []
        for value, symbol in roman_values_descending:
            while number >= value:
                output.append(symbol)
                number -= value
        return the symbols joined into one string

**Timing Window and Percentiles**

    RECORD(timestamp, duration):
        while timestamps and timestamp - timestamps[0] >= one_second:
            remove the oldest timestamp
            oldest_duration = remove the oldest duration
            total = total - oldest_duration
        timestamps.append(timestamp)
        durations.append(duration)
        total += duration

    SNAPSHOT():
        n = len(durations)
        if n == 0:
            return 0, 0, 0
        ordered = a sorted copy of the live durations
        p95 = ordered[ceil(0.95 * n) - 1]
        p99 = ordered[ceil(0.99 * n) - 1]
        return total // n, p95, p99

**Depth Ordering, Cel Sorting, and Terrain Texture Slots**

    DRAW_DEPTH_ORDER(visible_actors, visible_scenery):
        actors = visible actors sorted by world Y, from back to front
        for each entry in the merged actor and scenery order, with scenery first on ties:
            draw(entry)

    COMPOSITE_FRAME(cels):
        for each cel in layer order:
            if cel.visible:
                image = the cel's image, resolving linked data if needed
                blend image onto the canvas

    SUBMIT_TERRAIN_QUAD(texture, vertices):
        slot = the slot holding this texture, or None
        if slot is None:
            if len(texture_slots) == 8:
                flush the batch and clear the occupied slots
            slot = len(texture_slots)
            texture_slots.append(texture)
        encode slot in the quad's texture coordinates and submit the quad

**Chapter VIII**

**Complexity Analysis**

Space includes working storage and any result listed. Average upper bounds are used when costs depend on the input layout.

| **Algorithm or Operation** | **Time** | **Space** |
| --- | --- | --- |
| JSON Nesting and Configuration Lookup | Average O(n + f), worst O(n + f²) for n characters and f fields with bounded key lengths. Hash collisions can slow indexing. | O(n + f + h) in both cases for parsed nodes, indexed fields, and nesting depth h. |
| Inventory insertion and stack updates | O(s) in both cases. Finding a matching stack or free slot can scan all s slots. The game uses eight. | O(1) extra in both cases for scan indices. The inventory stores O(s) slots. |
| Inventory slot access and item consumption | O(1) in both cases. Each operation addresses one slot directly. | O(1) extra in both cases for the index and stack reference. |
| Dropping the selected stack | Average O(s) with amortized O(1) append, worst O(s + d), plus one terrain overlap query. Restoring tools scans s slots. Resizing can copy d drops. | O(1) per drop, with O(d) allocation on resize, plus collision scratch. |
| Recovering dropped stacks | O(d s) in both cases per movement segment, plus visibility queries. Each of d drops may scan s slots. With eight slots, this is O(d). | O(d) in both cases for removal marks, plus collision scratch. |
| Variable Timestep Simulation Step | O(m + h) in both cases to visit m mobs and h prior impacts, plus movement, combat, and map-specific work. | O(1) orchestration space in both cases for up to two worker ranges. |
| Swept Terrain Collision and Teleport Triggers | O(1) integration. A bounded single-bucket query averages O(1), plus O(c) to check c candidates. Merging or hash collisions give a conservative O(b²) worst-case lookup for b rectangles. Scanning t triggers costs O(t) per segment in both cases. | O(1) local state in both cases. Merging buckets can use O(b) scratch. |
| Breadth-First Search and Key Respawns | O(V + E) in both cases for V origins and E candidate edges, plus collision queries. Each origin enters the queue once. Respawning adds an O(V) scan. | O(V) in both cases for marks, the queue, and candidate or predecessor arrays. |
| Heap-Based Mob Routing | O(V log V) in both cases plus O(V) collision queries on a V-origin grid. Heap updates cost O(log V). A direct route uses one sweep. | O(V) in both cases for search state and the route, plus collision scratch. Fallback sampling adds O(1). |
| Tree Maze Generation with AVL Insertion and Depth-First Search | O(k + n log n) in both cases. Initialize k keys, insert n nodes along balanced paths, then scan for target candidates. | O(k + n) in both cases for the pool, tree, and candidates. Recursion uses O(log n) frames. |
| Prim’s Minimum Spanning Tree and Rover Patrol | O(k²) in both cases for k checkpoints, plus up to O(k² V log V) and collision queries for measuring routes on V origins. The tree walk costs O(k). | O(k + V) in both cases for the tree, patrol, and one route search, plus collision scratch. |
| Bellman–Ford for the Route Guide | O(V + m + E(m + p)) plus collision and visibility queries for V origins, m enemies, E edges, and p passes. Both upper bounds are O(V² + Vm). Edge scoring checks every enemy, and relaxation scans all edges per pass. | O(V) in both cases because each origin has at most four outgoing edges. |
| Memoization Door Answers and Uniform Index Selection | O(d log d) in both cases for sorting d doors. Shuffling and tabulation take O(d). Selecting a distinct index takes O(1) arithmetic and one random draw. | O(d) in both cases for door order, clues, and answers. Index selection adds O(1). |
| Greedy Roman Numeral Formatting | O(r + 1) in both cases for r output characters. Each subtraction appends a symbol. | O(r + 1) in both cases for the output and its builder. |
| Timing Window and Percentiles | Recording is amortized O(1), worst O(n) for n queued samples because expiration or resizing can process them all. Copying and sorting for percentiles typically costs O(n log n), with a conservative O(n²) bound. | O(N) in both cases for queues and sort buffers at peak capacity N. |
| Depth Ordering and Cel Sorting | O(v log v + v + l) in both cases to sort v visible actors and merge l scenery layers. Sorting c cels costs O(c log c) in both cases, or O(c) when ordered. Drawing and pixel work add separate costs. | O(v) for actor sorting and O(c) for cel sorting in both cases, plus image buffers. |
| Terrain Texture Slots | O(qk) in both cases because each of q quads may scan k slots. With k fixed at eight, this is O(q) apart from batch drawing. | O(1) in both cases for eight slots and one quad buffer. |

**9. Program Implementation**

**Technology Stack and Build Configuration**

**Table 3**

*Verified Project Technology Stack and Build Configuration*

| **Technology / Tool** | **Verified Version / Configuration** | **Role in the System** |
| :---: | :---: | :---: |
| Java | Java 25 toolchain  | Primary implementation language and desktop runtime baseline |
| libGDX | 1.14.2 | Application lifecycle, rendering, math, collections, and JSON/TMX loaders |
| LWJGL 3 | 3.4.3 | Desktop windowing, GLFW input handling, and native OpenGL bindings |
| OpenGL | Desktop graphics API | Hardware-accelerated 2D tile and sprite rendering |
| Gradle | 9.7.1 | Dependency resolution, compilation, Spotless checks, and ZIP packaging |
| JUnit Jupiter | 6.0.1 | Automated unit and integration testing on the JUnit Platform |
| Git & GitHub | Repository & CI workflow | Version control, pre-commit formatting hook, and multi-OS CI checks |
**Package Architecture and Responsibilities**

Source files reside under app/src/org/AngelosAura/app/ and tests under app/test/org/AngelosAura/app/. Table 4 summarizes the core packages and the application entry point.

**Table 4**

*Package Architecture and Component Responsibilities*

| **Package / Entry Point** | **Classes** | **Architectural Responsibility** |
| :---: | :---: | :---: |
| org.AngelosAura.app | Main, GameTuning | Resolves the dnd.assets JVM property or installed assets directory, loads GameAssets, initializes live tuning, and launches the desktop window. The title screen's Shift+F7 shortcut opens the debug map picker. |
| runtime | DesktopWindow, GameApplication, TimingWindow, TeleportFade, DebugPopups, SaveStore | Manages windowing/fullscreen (F11), input polling, visited map sessions, optional two-worker ForkJoinPool mob updates, map transition fades, local save slots, and debugging controls (Shift+F1–Shift+F4). |
| game (including its mob and map subpackages) | GameSession, Mob, Player, Chicken, Skeleton, Inventory, TileCollisions, Navigation, MapTeleport | Owns authoritative simulation state, terrain collision sweeps, mob pathfinding, melee combat, inventory, and drops independently of OpenGL. |
| game.content | GameAssets | Parses and validates game.json, map configs, mob definitions, and item definitions, enforcing relative paths and valid coordinate bounds. |
| presentation | MapRenderer, TerrainRenderer, WorldRenderer, WorldCamera, InventoryHud, GameTextures, TextureAssets, AsepriteDecoder | Loads TMX/TSX maps and Aseprite/PNG sprites, updates smoothed deadzone camera bounds, batches multi-texture terrain, interleaves depth-sorted sprites, and renders the HUD. |
**System Execution Flow**

During execution, GameApplication orchestrates four distinct lifecycle phases.

- **1. Initialization:** Main loads validated definitions via GameAssets and initializes GameTuning. DesktopWindow opens fullscreen with VSync enabled and a 60 FPS cap in the shipped configuration. GameApplication.create initializes the title menu, shared graphics, and input. Selecting Play opens the Village by default and initializes the camera and map session, including starting items and mobs.

- **2. Input and Simulation Update:** Active frames handle debug hotkeys, inventory slot selection (1–8), and item drops (Q) before stepping GameSession. The simulation caps movement and combat at 0.25 seconds per frame. When a worker pool is available and at least three registered mobs can update independently, it splits the list into two ranges and waits for both to finish. Player movement checks teleport triggers, and the runtime processes pending transitions after the simulation step. Sessions can be cached by map, and inventory and health carry across transitions.

- **3. Camera and World Rendering:** WorldCamera applies deadzone clamping and polynomial ease-out. MapRenderer and WorldRenderer draw background terrain layers via TerrainBatch and its custom shader, draw dropped items, interleave visible scenery and mobs by depthY and world Y, and render mob health bars and InventoryHud. GameApplication records timing samples in TimingWindow and draws active DebugPopups.

- **4. Resource Disposal:** On shutdown, GameApplication terminates its worker pool and disposes renderers, HUD elements, transition overlays, cached textures, and debug panels.

**10. Testing and Results**

Automated verification is implemented under app/test/org/AngelosAura/app/ using **JUnit Jupiter 6.0.1**. Run the tests with ./run test or ./gradlew :app:check. Tests use test-owned configurations, in-memory geometry, and fixtures in app/test/resources/ so the suite runs headlessly without the production assets folder.

- **Tests Written:** JUnit covers routing (shortest detour, unreachable fallback, patrol loops, skeleton pursuit), frame-duration capping, worker synchronization, inventory drops, melee combat, hitboxes and collision sweeps, teleports, depth ordering, camera clamping and easing, configuration validation, Aseprite decoding and playback, timing-window percentile statistics, generated maze layouts, and persistent save/load.

- **Tests Executed, Passed, and Failed:** The verification run executed **172 tests across 24 suites**. All 172 passed, with zero failures, errors, or skips. A separate run in a project copy without the production assets directory produced the same result.

- **Implemented Features:** The Tree Maze is procedurally generated, the nearest ready hostile attacks first, and players can save and load runs through five local slots.

- **Verification Evidence:** Gradle produces an HTML report at app/build/reports/tests/test/index.html and per-suite XML reports under app/build/test-results/test/.


