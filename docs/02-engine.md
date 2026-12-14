# Engine guide
**Use of AI Declaration:** AI was **used** to draft this document, under the supervision of the Project Lead.

The King in Yellow runs a variable-timestep Java simulation and renders authored tile maps through libGDX and LWJGL3. This guide uses **engine layer** to mean the runtime, simulation, content loading, rendering, and diagnostics inside the single `app` Gradle subproject. The code is under `app/src/org/AngelosAura/app/`. The [architecture ADR](adr/0001-technical-architecture.md) records design decisions and proposals, and the [gameplay specification](01-core-gameplay.md) describes the broader game design.

## Core data structures

| Structure | Where it appears | Main operation |
| --- | --- | --- |
| [Array](#arrays) | Inventory slots, mob and drop lists, tile grid, vertex and pixel buffers | Index by position or scan in order. |
| [Queue](#queues) | Frame, simulation, and render timing windows | Append new samples and remove the oldest. |
| [Stack](#stacks) | libGDX JSON parser | Push an open container and pop it when it closes. |
| [Linked list](#linked-lists) | libGDX JSON siblings and the map registry's insertion order | Follow links in authored order. |
| [Tree](#trees) | Parsed JSON document | Traverse parent–child relationships. |
| [Hash table](#hash-tables) | Map and item registries, visited map sessions, texture caches, collision grid | Find a definition, resource, or bucket by key. |
| [Graph](#graphs) | Shared mob routing | Generate legal connections between tile origins as needed. |

### Arrays

A fixed array gives constant-time access to a known index. The inventory uses an `Item[8]` array, so a public slot number maps directly to `items[slot - 1]`. Adding an item uses a linear search for the same object and remembers the first empty slot during the same pass. The terrain batch applies the same bounded-scan idea to its eight texture slots and writes into a reusable `float[]` for the quad vertices. Other primitive arrays carry image bytes, packed pixels, and timing samples. See [inventory and world drops](#inventory-and-world-drops), [terrain batching](#terrain-batching-and-draw-order), and [Aseprite decoding](#aseprite-decoding).

The session's `ArrayList<Mob>` and `ArrayList<DroppedItem>` are growable arrays. They provide O(1) indexed access and amortized O(1) appends, with occasional copying when their backing arrays grow. Contiguous index ranges let the simulation hand each worker a portion of the mob list. Separately, libGDX stores each `TiledMapTileLayer` as a two-dimensional `Cell[][]` indexed by `[x][y]`, so a renderer can address a tile by column and row. [GameSession](../app/src/org/AngelosAura/app/game/GameSession.java) · [MapRenderer](../app/src/org/AngelosAura/app/presentation/map/MapRenderer.java)

### Queues

A FIFO queue removes entries in arrival order. In `TimingWindow`, this means the oldest timestamp is always at the head. The two libGDX `LongQueue` instances act as one logical queue of timestamp-duration pairs. The timestamp and duration enter and leave together. Each `LongQueue` is a circular `long[]` with head and tail indices that wrap at the array boundary. Removing a head entry takes O(1) and requires no shifting. Appending takes amortized O(1), including occasional array growth.

The application records frame interval, simulation duration and render duration in separate one-second `TimingWindow` instances. A new sample evicts entries whose timestamps are at least one second older, then appends the timestamp and duration and updates the running sum. A frame that follows a stall can evict many entries at once. Across multiple calls each sample enters and leaves once, giving amortized O(1) recording. The performance panel reads the average from the sum, copies durations into a reusable `long[]`, sorts the live range, and uses nearest-rank percentiles at index `ceil(percent × n / 100) - 1`. An empty window returns zeros. Statistics use O(`n log n`) sorting time and O(`n`) scratch storage for `n` live samples. [TimingWindow](../app/src/org/AngelosAura/app/runtime/TimingWindow.java)

### Stacks

A LIFO stack lets the parser close the most recently opened object or array first. During content loading, libGDX's `JsonReader` uses an array-backed stack of open `JsonValue` containers. It pushes a container on an opening brace or bracket, pops it on the matching closing delimiter, and peeks at the new top to resume building the enclosing container. For example, when the parser closes the object for `maps.village`, `maps` becomes the active container again. Push takes amortized O(1), pop and peek take O(1), and active stack storage grows with maximum nesting depth. [GameAssets](../app/src/org/AngelosAura/app/game/content/GameAssets.java)

### Linked lists

The parsed children of each JSON object or array are linked siblings. Each libGDX `JsonValue` has `next` and `prev` references, so moving to a neighbor takes O(1) and visiting all `k` siblings takes O(`k`). `GameAssets.Config` walks those links once to validate the fields and build its field-name hash map for lookup. The separate `LinkedHashMap` of map definitions uses hash-based keyed access and linked insertion order so available-map errors list IDs in authored order. [GameAssets](../app/src/org/AngelosAura/app/game/content/GameAssets.java)

### Trees

The JSON document is a rooted tree. A `JsonValue` object or array points to its children, children link back to their parent, and scalar values are leaves. In `game.json`, for example, the root contains `maps`, which contains map definitions, which in turn contain fields such as `tmx` and `spawnCat`. The loader visits the children at each level it validates and converts the selected definition into typed paths and settings. Trees represent the nesting across levels, while the sibling lists provide ordered traversal within a level. [GameAssets](../app/src/org/AngelosAura/app/game/content/GameAssets.java)

### Hash tables

The runtime looks up visited sessions by map ID, and asset loaders index definitions and textures by ID or path. With well-distributed keys, these lookups take expected O(1) time. The collision index uses a libGDX `LongMap` whose keys pack a bucket's X and Y coordinates. It allocates arrays of rectangle IDs only for occupied buckets. [GameApplication](../app/src/org/AngelosAura/app/runtime/GameApplication.java) · [GameAssets](../app/src/org/AngelosAura/app/game/content/GameAssets.java) · [TileCollisions](../app/src/org/AngelosAura/app/game/map/TileCollisions.java)

### Graphs

Mob routing uses an implicit graph. Integer sprite origins are vertices, and collision-free moves between neighboring origins are weighted edges. The search generates edges as it visits each origin and stores distances and predecessors in arrays indexed by `y * columns + x`. Breadth-first search uses a FIFO frontier. The other searches use a min-heap ordered by each algorithm's priority. [Mob pathfinding](#mob-pathfinding)

## Code and state ownership

| Area | Data it owns | Responsibility |
| --- | --- | --- |
| `Main`, `runtime` | Desktop window, menus, visited sessions, save files, worker pool, timing windows | Load configuration, poll input, manage map transitions and saves, and orchestrate updates and drawing. |
| `game` | Player, ordered mob list, collision geometry, shared inventory, map-local drops and combat state | Resolve movement and update authoritative gameplay state. |
| `game.map` | Map geometry, teleports, tree maze, Pacman and Memoization | Track objectives, rewards and map-specific enemies. |
| `game.content`, `GameTuning` | Asset paths, map and item registries, authored settings, live overrides | Validate authored definitions and provide runtime settings. |
| `presentation` | TMX map, camera, textures, shaders, vertex batches, HUD | Convert world state into screen output and manage graphics resources. |

The session receives tuning and a detached snapshot of the map dimensions and terrain collision. The snapshot survives disposal of the renderer. All registered mobs can plan routes through the session navigator using their own collision footprints. [GameSession](../app/src/org/AngelosAura/app/game/GameSession.java) · [MapRenderer](../app/src/org/AngelosAura/app/presentation/map/MapRenderer.java) · [Core gameplay](01-core-gameplay.md)

## Startup and frame order

1. `Main` resolves assets from the `dnd.assets` JVM property or the installed `assets/` directory alongside `lib/` and `bin/`, then loads the configured startup map and creates `GameTuning`. The shipped configuration starts on `village`.
2. `DesktopWindow` opens fullscreen with separately configured VSync and foreground FPS cap. VSync defaults to on and the cap defaults to 60 FPS. F11 posts a mode change to the application and remembers windowed dimensions. Wayland uses GLFW monitor calls for the switch.
3. `GameApplication.create` initializes the title menu, shared graphics, and input. **Play** opens the configured start map. The debug map picker opens a chosen map, and **Load Game** restores the saved map. A new session uses the authored spawn or the map center, finds the nearest open tile if needed, grants starting items, and spawns the configured actors.
4. Each world frame processes menus, fades, puzzle tools, and gameplay input before simulation. The simulation advances during active gameplay. The camera follows the player, then the renderer draws the world and HUD. The runtime records timings and draws debug panels and overlays.
5. The application shuts down its worker pool and disposes the world renderer, HUD, transition overlay, shared actor and item textures, and any allocated debug panels. [Main](../app/src/org/AngelosAura/app/Main.java) · [DesktopWindow](../app/src/org/AngelosAura/app/runtime/DesktopWindow.java) · [GameApplication](../app/src/org/AngelosAura/app/runtime/GameApplication.java)

## Simulation and movement

### Variable timestep

`GameSession` advances the simulation for each positive, finite gameplay frame duration. Movement and combat cap the measured duration at 0.25 seconds. Tree maze and Pacman scoring timers use the full active frame duration. Each `Mob` stores its current X/Y, which drawing and camera following read after the update. The drop action reads the player position before movement that frame. [GameSession](../app/src/org/AngelosAura/app/game/GameSession.java) · [Mob](../app/src/org/AngelosAura/app/game/Mob.java)

A 120 ms frame advances the simulation by 120 ms in one pass over the mob list. A two-second stall advances it by 250 ms on the first frame back. The following frame uses its own measured duration, so the stall adds no catch-up work to later frames.

### Mob storage and parallel updates

The session stores mobs in an `ArrayList<Mob>` and exposes a live, unmodifiable view. Indexed traversal is constant time per element. Each step captures the list size before traversing it, so a mob appended during a serial update first runs on the following step.

`addIndependentMob` promises that a mob updates only its own state and reads stable settings. The session checks for duplicate registration with a linear `contains` lookup while all registrations remain independent. A duplicate or a call to `addMob` disables the parallel branch for the session. One- and two-mob sessions and dependent updates run inline. When the desktop supplies its two-worker `ForkJoinPool`, an eligible step with three or more mobs splits the list into two contiguous ranges. It forks the second range, handles the first range in the submitted task, and joins the fork before advancing again. The application joins the submitted update before accessing state for rendering.

For `m` mobs, traversal performs Θ(`m`) mob visits per simulation update. Splitting distributes those visits across two ranges and adds a fork and join per eligible update. Parallel updates rely on stable membership and tuning during the step, with the render thread applying tuning changes before it submits the simulation. [GameSession](../app/src/org/AngelosAura/app/game/GameSession.java) · [GameApplication](../app/src/org/AngelosAura/app/runtime/GameApplication.java)

### Player input and velocity integration

WASD and the arrow keys produce signed X/Y input, with opposing directions cancelling. The player keeps the current input and one pending nonzero vector. Each new nonzero sample overwrites the pending vector. The next simulation update consumes it once, which preserves a tap sampled on a frame where no simulation time elapsed. Subsequent updates use the held input.

For each step, `Player` calculates the target velocity and integrates the movement in two phases.

1. Divide the configured speed by `max(1, hypot(dx, dy))` and multiply by the input vector. A diagonal at full input has the same speed as a cardinal direction.
2. Compute the time it would take to reach the target as `|targetVelocity - velocity| / rate`. Use acceleration for nonzero input and deceleration for zero input.
3. Ramp toward the target for the smaller of that time and the step duration. The displacement during the ramp is average velocity times ramp duration. If time remains, add target velocity times the remaining time.
4. Clamp the target position on each axis to `[0, dimension - 1]`, then sweep the player's hitbox toward it. Clear velocity on axes blocked by terrain or pointing out of the map at a boundary.

The vector ramp retains momentum during a turn or reversal. Velocity integration takes O(1) time and space per step, with separate costs for collision and teleport queries. [Player](../app/src/org/AngelosAura/app/game/mob/Player.java) · [GameApplication](../app/src/org/AngelosAura/app/runtime/GameApplication.java)

### Terrain collision

`TileCollisions` converts unrotated rectangle objects attached to placed tiles into world coordinates using the placement, flips, quarter turns, and render offsets. A mob uses its authored hitboxes or a one-tile box. For each hitbox, the engine expands the terrain rectangles so that movement can sweep the mob's origin as a point.

The broad phase groups rectangle IDs into four-tile buckets. Oversized rectangles stay in a separate list that is included alongside the local buckets. The broad phase sorts and deduplicates combined IDs in thread-local scratch space to preserve authored order. Oversized queries can still scan the full rectangle list. The narrow phase intersects the segment's X and Y entry and exit intervals and chooses the earliest contact. This stops a long step from tunneling through terrain. A blocked axis stops at contact while the remaining movement can slide along the wall. The narrow phase takes O(`c`) time for `c` candidates and runs at most twice per move. [TileCollisions](../app/src/org/AngelosAura/app/game/map/TileCollisions.java)

### Mob pathfinding

`Mob.findRoute` delegates to the session’s `Navigation` service with the mob’s current position and footprint. A clear straight segment returns the destination immediately. The default graph search is Dijkstra's algorithm, which expands up to eight neighbors per origin. Cardinal moves cost one tile and diagonals cost √2 tiles. The same terrain sweep used for movement must clear the whole segment, including diagonals. A fractional start seeds the search with any corners of its enclosing grid cell that it can reach directly. [Mob](../app/src/org/AngelosAura/app/game/Mob.java) · [TileCollisions](../app/src/org/AngelosAura/app/game/map/TileCollisions.java)

The search pops the lowest distance from the heap, skips superseded entries, and updates a neighbor's distance and predecessor when it finds a shorter route. Once the destination is selected, following the predecessors backward yields the route, which is returned in traversal order without the start. If the target is unreachable, a caller can enable reservoir sampling to choose a uniformly random reachable alternative. With fallback disabled, the route is empty. For `n` map tiles, search work is O(`n log n`) time and O(`n`) space, with O(`n`) collision queries whose cost depends on the terrain index. [Navigation](../app/src/org/AngelosAura/app/game/Navigation.java)

### Pacman Route Guide

The purchased Route Guide uses **Bellman–Ford** to find a route from the player's current position to an uncollected Emerald Key. With all five keys in hand, the center exit becomes the goal. The game refreshes the displayed route after simulation while the guide is visible, at most five times per second. Each search uses the live positions of chasers and rovers. A defeated enemy stops influencing routes until it respawns. [GameApplication](../app/src/org/AngelosAura/app/runtime/GameApplication.java) · [GameSession](../app/src/org/AngelosAura/app/game/GameSession.java)

**What the search can move through**

Each node is a tile origin, stored at index `y * columns + x`. The player's actual location can be between tiles, so the search starts by linking that location to the surrounding floor and ceiling tile coordinates. After that first short connection, it searches cardinal steps. Each edge must pass a collision sweep with the player's footprint and the current gate state. This prevents the line from cutting through walls, passing through a closed gate, or using a corridor too narrow for the player. [PacmanRun](../app/src/org/AngelosAura/app/game/map/pacman/PacmanRun.java) · [TileCollisions](../app/src/org/AngelosAura/app/game/map/TileCollisions.java)

**How the guide scores a route**

Each route earns four signed returns. Bellman–Ford maximizes them in priority order, comparing the next component only when the preceding ones tie. A return of −1 is better than −2.

| Priority | Return | What gets subtracted |
| --- | --- | --- |
| 1 | Melee exposure | One for each enemy within melee range of the segment with a clear terrain line at its nearest point. Skeleton melee reach is 0.85 tiles. |
| 2 | Nearby exposure | One for each enemy with a clear terrain line to the nearest point outside melee reach, within the extra 0.65-tile buffer. |
| 3 | XP | One per fresh orb touched. The starting connection uses the swept pickup test. Each later cardinal step counts a fresh orb on its destination tile. |
| 4 | Distance | The length of the starting connection in tiles, then one per cardinal step. |

To score enemy exposure, project the enemy's position onto the movement segment and clamp the projection to the segment's endpoints. Test the distance to that nearest point, then check the terrain line between the two anchor centers. This uses the same swept-contact geometry as item pickups and accounts for walls between adjacent corridors. An edge can incur penalties from several enemies, and a route incurs another penalty if a later edge again comes close to the same enemy. The score measures exposure along the route, independent of the enemy's current attack cooldown. [GroundItem](../app/src/org/AngelosAura/app/game/GroundItem.java) · [Skeleton](../app/src/org/AngelosAura/app/game/mob/Skeleton.java)

**When a nearby key takes priority**

A key counts as nearby if the player can reach it in **four tiles of walkable distance** with the same best attainable mob exposure. Distance includes the initial connection from the player's fractional position. A wall can make a key that looks close take a much longer walk. Among nearby keys with equal safety, the guide chooses the shortest walk, then the route that preserves more XP.

For example, if two routes are equally safe, a key three tiles away that costs two orbs beats a key six tiles away that costs one. Outside the four-tile range, a six-tile walk worth −1 XP beats a five-tile walk worth −2 XP. A nearby route through melee range yields to a farther route that avoids it. The exit uses the regular XP-first comparison after safety.

**How Bellman–Ford finds the highest return**

1. Seed the legal starting tiles with the signed returns of their connections from the player's current position. Every other tile starts unreachable.
2. Reuse the legal directed edges when the player footprint and gate state match the previous refresh, or rebuild them with collision sweeps. Score each edge once using the current orb and enemy positions. A move can have a different XP return in the reverse direction because it enters a different tile.
3. Scan the edges. For each reachable source tile, add the edge return to the source tile's best known return. If that improves the destination tile's return, replace its return and predecessor. This update is called *relaxation*. Repeat until a full pass changes nothing, or until there have been `v - 1` passes for `v` eligible grid tiles.
4. Compare the reachable objectives in safety, XP, and distance order. If an uncollected key is within four tiles by straight-line distance, run Bellman–Ford again on the same edges with distance ahead of XP. The straight-line check only identifies candidates. The second search measures the actual walk, and its winning key takes priority only if the walk is within four tiles and has the same best safety score.
5. Equal returns go to the lower tile index. Walk the chosen predecessor chain backward, then reverse it to draw the route. If no objective is reachable, the guide has no route to draw.

Every cardinal step subtracts one from distance, and all higher-priority components either decrease or stay the same. A loop therefore strictly lowers the return, even if it touches zero fresh orbs. An optimal route has no repeated tile, so it takes at most `v - 1` edges after the starting connection. Each complete pass can extend the best known routes by at least one edge. These properties give Bellman–Ford its pass bound and allow early exit when the labels stop changing.

For `n` map tiles, `e` directed edges, `m` living enemies, and `p` total relaxation passes, a refresh uses O(`n + m + e(m + p)`) time plus terrain queries. The worst case is O(`n² + n m`) because there are at most four outgoing steps per tile and each of the at most two searches uses at most `n - 1` passes. Edge returns, the best-return and predecessor arrays, and the resulting path use O(`n`) space. The guide checks grid movement when it builds the cached graph. It scores exposure and XP before relaxation, so later passes reuse the edge returns.

The result is optimal for the modeled tile moves, current enemy positions, and the next objective. Enemies react to the player's actual movement, so the guide recalculates frequently. The route score makes no prediction about enemy positions when the player reaches a later segment, and the guide plans one objective at a time. [PacmanGuide](../app/src/org/AngelosAura/app/game/map/pacman/PacmanGuide.java) · [Guide tests](../app/test/org/AngelosAura/app/game/PacmanRunTest.java)

### Chicken spawning, wandering, and patrols

The wandering chicken's spawn region is a rectangle around the player's integer tile, with each dimension capped by the map and the origin clamped so the rectangle stays inside it. A rectangle of width `w` maps a local tile to `index = y * w + x`. Remainder and integer division recover X and Y. Index arithmetic uses `long`.

Given `n > 1` tiles and an excluded index `e`, draw a uniform integer `r` from `[0, n - 2]` and use `r` if `r < e`, otherwise `r + 1`. This maps each draw to an allowed index in constant time and space. Spawning excludes the player tile when alternatives exist. A cyclic scan from the random index checks up to O(`n`) tiles for a collision-free origin. The chicken spawns only if it finds one.

A wandering chicken uses the same random index mapping across the map and allows a reachable fallback when planning. On maps with chicken spawning enabled, a nonempty `catPatrols` list spawns a chicken at the first checkpoint of each loop. Each patrol chicken plans to its next checkpoint with fallback disabled, advances on arrival, and wraps to the first checkpoint after the last. The navigator caches immutable routes by footprint and directed checkpoint pair so chickens reuse planned legs. [Chicken](../app/src/org/AngelosAura/app/game/mob/Chicken.java) · [Asset formats](../assets/README.md)

Both behaviors keep a route cursor and spend `speed × stepSeconds` distance per update. A chicken can use any remaining budget on the next segment or destination. An unexpected collision discards the route and the next update replans. When planning returns an empty route for an unreachable destination, the chicken stays in place until its collision footprint changes.

### Teleports and map sessions

For each resolved movement segment, the player tests the center of its anchor tile against the trigger list. Crossing a tile can activate it between frames. The earliest entry along the segment wins in O(`t`) time for `t` triggers, and a player already inside a trigger must leave and re-enter to activate it.

After movement in a generated maze, the session checks whether the player's origin is within 1.5 tiles of the matching sign. Reaching it records the solved state and starts the configured completion teleport. [Maze puzzle](../app/src/org/AngelosAura/app/game/map/tree/TreeMazePuzzle.java) · [Maze configuration](../assets/game.json)

For transitions between levels, the runtime presents a fully black frame, opens the destination synchronously, and fades back in. Gameplay pauses during the fade. Within a generated maze, the runtime can prepare adjoining sections and shift the player and camera by the same tile offset for a continuous crossing. A hash map caches visited sessions. The runtime can evict a maze section with no persistent map state. The player carries shared inventory, health, facing, and purchased upgrades across maps, and authored tuning is reapplied on entry. Pacman edge warps reposition the player within the current session. [MapTeleport](../app/src/org/AngelosAura/app/game/map/MapTeleport.java) · [TeleportFade](../app/src/org/AngelosAura/app/runtime/TeleportFade.java) · [GameApplication](../app/src/org/AngelosAura/app/runtime/GameApplication.java)

### Melee combat

With the Guard Sword selected, Space starts a swing if the cooldown has elapsed. The session scans the mob list for skeletons and Dove within circular reach and tests the terrain path between anchor-tile centers. It compacts defeated targets out of the array and retains survivor order. The scan and compaction take O(`m`) time for `m` mobs, plus terrain queries and damage bookkeeping.

After the mob step, ordinary skeletons pursue the player within their notice radius. They steer directly when the approach is clear and use Dijkstra to detour around obstacles. Among skeletons in reach with a ready cooldown and clear terrain, the closest attacks first. Ties and remaining attacks use encounter order. Player defeat restores the player and surviving skeletons at their respective entry and spawn points. [GameSession](../app/src/org/AngelosAura/app/game/GameSession.java) · [Skeleton](../app/src/org/AngelosAura/app/game/mob/Skeleton.java)

Pacman chasers choose Dijkstra, A*, breadth-first or greedy best-first search by spawn index. Two predict the player’s path. Rovers switch between patrol and pursuit. Both use the shared skeleton movement code.

Pacman builds rover patrols once at map setup using Prim’s minimum spanning tree. For each configured checkpoint group, the first point is the rover’s home. The navigator weights edges by collision-free travel distance, and Prim connects the reachable checkpoints with minimum total edge weight. A depth-first walk follows the branches and backtracks to home. Pursuit interrupts that walk, and the rover rejoins at its pending checkpoint afterward. [Minimum spanning trees](03-data-structures-and-algorithms.md#prims-minimum-spanning-tree-and-rover-patrol) · [Pacman patrols](../assets/maps/pacman/pacman.json)

### Dove encounter

`DoveBoss` tracks her opening delay, attack timing, projectiles, and skeleton wave timing. She uses line-of-sight melee in close range. Her ranged cycle fires two five-shot fans aimed at the player, then a ten-shot radial ring. Projectiles test relative motion against the player's swept path and check terrain before dealing damage. The boss compacts surviving projectiles in place in O(`p`) time for `p` live shots, plus terrain queries.

The session spawns a wave from the authored summon positions, starts the next wave's timer after the last summon dies, and dismisses the remaining summons when the boss is defeated. The runtime opens the victory menu once Dove's health reaches zero. [DoveBoss](../app/src/org/AngelosAura/app/game/mob/DoveBoss.java) · [Boss configuration](../assets/maps/boss/boss.json)

## Inventory and world drops

`Inventory` uses a fixed `Item[8]`. Empty slots contain `null`. The selected index starts at zero, while public slot numbers run from 1 to 8. Selection, indexed reads, and removal take constant time.

Insertion performs one linear search. It remembers the first empty slot and continues looking for the **same item object** using reference equality. If it finds that object, it increments the object's quantity and returns immediately. Otherwise it fills the remembered slot or returns `false` if the array is full. Separate objects with the same string ID occupy separate slots. The cost is O(`n`) time for `n` slots and O(1) auxiliary space.

Number keys 1–8 select a slot. Q drops a stack only if its definition permits it and the centered artwork footprint fits without overlapping terrain. A successful drop clears the slot while retaining selection and appends a `DroppedItem(item, x, y)` to a session-owned `ArrayList`. The record holds the whole stack and the player's position before movement for that frame. Presentation reads drops through a live unmodifiable view, draws them in insertion order, and centers each image within the recorded tile footprint. [Inventory](../app/src/org/AngelosAura/app/game/Inventory.java) · [GameSession](../app/src/org/AngelosAura/app/game/GameSession.java) · [WorldRenderer](../app/src/org/AngelosAura/app/presentation/world/WorldRenderer.java)

A stack returns to inventory when the player leaves its half-tile radius and walks back through it with room for the item. Stacks, Pacman keys and orbs use a swept contact test with a terrain visibility check. Pacman tracks orb history and key flags in bit sets and keeps the current key locations in a list. Tree maze rewards use the approach crossing and the shared fork history.

## Save and load

`GameApplication` merges live session snapshots with saved room states that have yet to be visited. `SaveGame` records player position and respawn point, health, XP, inventory, upgrades and effect timers, map-local drops and hostile progress, and maze layouts. Pacman stores objective and timing state. Memoization regenerates its clues from the saved seed and layout and restores unlocks and notes. The boss snapshot stores health, opening and wave respawn timing, and living summons.

`SaveStore` writes version 7 JSON to five local slots. It reads versions 1–7 and defaults newer fields when loading older formats. The writer syncs a temporary file before atomically replacing the slot. On load, content IDs and the saved map are resolved against the current catalog before the run opens. Remaining room snapshots are applied as those rooms open. [SaveGame](../app/src/org/AngelosAura/app/game/SaveGame.java) · [SaveStore](../app/src/org/AngelosAura/app/runtime/SaveStore.java) · [Save controls](../README.md#play)

## Content and resource loading

### Definitions and tuning

`GameAssets` parses JSON objects with libGDX and indexes their fields in a `HashMap<String, JsonValue>`. A single pass rejects duplicate and unknown fields and validates numeric settings through the `Setting` enum. Typed reads validate strings, booleans, integer ranges, and asset paths. References must be relative and resolve lexically inside the normalized assets root to readable regular files.

An insertion-ordered `LinkedHashMap` indexes map definitions by ID and preserves authored order in available-map errors. Startup validates every registered map entry and the configured default ID before looking up the requested map. Coordinate validation caches bounds by TMX path. Map selection reuses the immutable catalog and resolves the selected definition and maze section once. The legacy single-map configuration is represented as the `village` entry. A map can disable chicken spawning or override chicken speed and spawn area.

Item definitions are keyed by filename stem, with inventory and dropped texture paths and a drop permission. Startup validates the optional starting-item ID. Per-map configs can declare teleports, a skeleton, chicken patrols or Pacman rover checkpoints, Pacman rules, dialogue for Dove, and the boss encounter's positions and artwork. The loader validates map IDs and authored coordinates. When patrol chickens spawn, the session checks that their footprints fit at every checkpoint. At runtime, `GameTuning.get` checks live overrides in an `EnumMap` before the current map's authored and built-in values. Reset removes the override. [GameAssets](../app/src/org/AngelosAura/app/game/content/GameAssets.java) · [GameTuning](../app/src/org/AngelosAura/app/GameTuning.java) · [Asset formats](../assets/README.md)

### TMX, tilesets, and texture ownership

`MapRenderer` loads the orthogonal TMX through a customized libGDX `TmxMapLoader`. Its loader collects image dependencies into an `ObjectMap<String, TextureAssets>` keyed by path. External image-collection tilesets resolve per-tile images relative to their TSX. The `TiledMap` owns these assets, and the terrain renderer owns its batch and custom shader.

`GameTextures` owns actor, inventory, and drop artwork across world renderers. It caches standalone artwork by path and explicit animations by their ordered frame lists. `WorldRenderer` binds the current map’s mob IDs to shared assets, and `TextureAssets` owns the uploads for each asset. [MapRenderer](../app/src/org/AngelosAura/app/presentation/map/MapRenderer.java) · [WorldRenderer](../app/src/org/AngelosAura/app/presentation/world/WorldRenderer.java) · [GameTextures](../app/src/org/AngelosAura/app/presentation/assets/GameTextures.java)

### Aseprite decoding

`TextureAssets` routes `.ase` and `.aseprite` files through `AsepriteDecoder`. Direct Aseprite textures load the embedded timeline, while explicit TSX animation frames use the first image of each referenced file. Other image formats use libGDX's texture loader.

1. Wrap file bytes in a little-endian `ByteBuffer`. Validate header magic, declared sizes, color depth, frame count, and dimensions. Use bounded buffer slices for the frame and chunks, so each parser reads within its block.
2. Store layer metadata and the current frame's cel descriptors in growable arrays. Sort cels by layer index. Per-frame hash maps retain source byte slices keyed by layer so linked cels can reuse a previous frame's data.
3. For each visible supported cel, read a raw byte array or inflate a zlib stream. The decompression reads at most the expected size plus one byte and requires an exact output size. Both canvas and cel dimensions must be positive and each can contain at most `4096 × 4096` pixels.
4. Pack RGBA, grayscale-plus-alpha, or indexed samples into an `int[]` of ARGB pixels. Indexed sprites use a 256-entry palette and the header's transparent index for non-background layers. Draw each cel onto the output `BufferedImage` with source-over alpha at its signed X/Y offset. Cel opacity is multiplied by layer opacity when layer opacity is enabled in the file header.
5. Write each composited canvas as RGBA bytes into a libGDX `Pixmap`, upload the texture, and dispose the temporary pixmap. Use authored frame durations and the direction from the selected tag. Ordinary textures use a full-timeline tag if present. The title menu requests a named range and supplies a transparent RGB color for its header matte. Ping-pong playback reuses frame textures and visits each endpoint once per turn.

The supported subset includes RGB, grayscale, or indexed color, flat normal image layers, and raw, zlib-compressed, or linked cels. The decoder limits total canvas pixels across the frames it reads. For `c` cels in a frame, sorting takes up to O(`c log c`) time. Pixel work scales with the decoded cel and canvas areas. Memory includes the source file, composited frames, cel metadata, and temporary pixel buffers. [AsepriteDecoder](../app/src/org/AngelosAura/app/presentation/assets/AsepriteDecoder.java) · [TextureAssets](../app/src/org/AngelosAura/app/presentation/assets/TextureAssets.java)

## Camera and rendering

### Coordinates and viewport

Map metadata provides columns, rows, and tile width in pixels. The terrain renderer uses `unitScale = 1 / tileWidth`. World coordinates are measured in tiles, with positive X to the right and positive Y up. Player and chicken sprites are drawn 32 source pixels wide in world units, with height derived from the source aspect ratio. Dove uses a larger display scale, and skeletons use cropped frames from the idle sheet. Dropped artwork uses its native pixel dimensions divided by tile width. The HUD draws a bottom-centered row of inventory slots. [MapRenderer](../app/src/org/AngelosAura/app/presentation/map/MapRenderer.java) · [WorldRenderer](../app/src/org/AngelosAura/app/presentation/world/WorldRenderer.java) · [InventoryHud](../app/src/org/AngelosAura/app/presentation/ui/InventoryHud.java)

`WorldCamera` stores the smoothed center, the target center, and one progress scalar. For screen aspect `a = width / height`, it fits the base view to `max(minColumns, minRows × a)` by `max(minRows, minColumns / a)` tiles. It then scales both dimensions by `100 / cameraZoomPercent`. Each map can override the global zoom, and generated rooms inherit their maze entry's setting.

For each axis, the camera clamps its current center into the interval around the player with half-width `viewSize × deadzonePercent / 200`. This computes the smallest target shift needed to bring the player back to the deadzone edge. It then clamps that target to `[inset, mapSize - inset]`, where `inset = min(mapSize / 2, viewSize × (0.5 - paddingPercent / 100))`. This centers a map when both bounds coincide. Higher padding allows the camera closer to the map edge and can expose the cleared background.

A changed target resets progress to zero. Each frame increases progress by `frameSeconds / followDuration`, capped at one. With old and new progress `p` and `q`, the movement fraction along the remaining distance is `1 - ((1 - q) / (1 - p))^power`. For an unchanged target and settings, this gives polynomial ease-out. Optional pixel snapping rounds the final render center to the nearest `1 / tileWidth` increment while the follow calculations keep their unsnapped values. All camera calculations use constant time and space per frame. [WorldCamera](../app/src/org/AngelosAura/app/presentation/world/WorldCamera.java)

### Terrain batching and draw order

libGDX's orthogonal renderer traverses the map and supplies quads to `TerrainBatch`. The batch keeps a fixed eight-entry `Texture[]` for the current terrain textures and a reusable one-quad `float[]` for vertices.

1. Find a texture slot by linear identity search. Reuse an existing slot, append a new texture if there is room, or flush queued draws and restart the texture table when all eight slots are occupied and a new texture arrives.
2. Forward slot-zero vertices directly. For other slots, copy the quad's vertices and add `2 × slot` to each U coordinate. Each quad keeps ordinary U values in `[0, 1]` within its encoded slot range.
3. Pass slot zero's texture to `SpriteBatch` for every terrain quad in the table. This allows texture changes within the table to share a batch while preserving the renderer's submission order.
4. On flush, bind the extra textures to units 1–7 as needed and restore active unit zero before delegating to `SpriteBatch`. The vertex shader recovers the slot with `floor(encodedU / 2)` and subtracts its offset from U. The fragment shader samples the matching texture with constant sampler array indices for GL2 compatibility.

For `q` submitted quads and `k` slots, CPU slot lookup costs O(`q × k`) with `k = 8`. The custom scratch storage is fixed size. Draw calls depend on texture working sets and batch capacity.

The background pass draws layers without `depthY`, followed by drops. At map load, `MapRenderer` sorts tagged scenery by descending world Y and calculates conservative bounds for static layers from artwork dimensions and offsets. Each frame, the renderer filters scenery and mobs against the viewport, then stably sorts the visible mobs by descending Y. The renderer interleaves the two ordered lists from back to front, drawing scenery first at equal depths so mobs appear in front. Sorting costs up to O(`v log v`) for `v` visible mobs, and merging costs O(`v + l`) for `l` visible depth layers. Visible health bars are drawn after the world sprites. [TerrainRenderer](../app/src/org/AngelosAura/app/presentation/map/TerrainRenderer.java) · [MapRenderer](../app/src/org/AngelosAura/app/presentation/map/MapRenderer.java) · [WorldRenderer](../app/src/org/AngelosAura/app/presentation/world/WorldRenderer.java)

## Diagnostics and verification

Shift+F1 opens performance diagnostics, Shift+F2 opens environment diagnostics, and Shift+F3 opens live tuning. In the tuning panel, Page Up and Page Down wrap through the list. Minus and equals adjust the setting, and Backspace removes its override so the current authored or built-in value applies. FPS cap and VSync changes take effect immediately. The performance panel refreshes its statistics and text layout at most four times per second while timing collection continues every frame.

Shift+F4 toggles the **Mob paths** inset. After simulation, it reads each mob's remaining waypoints through `plannedRoute()` and draws the route from the mob's live position. Green marks the current position and orange marks the leg's destination. For a patrol chicken or a patrolling rover, that destination is its next checkpoint. Shift+F5 grants spendable XP, Shift+F6 opens or closes the debug shop, and Shift+F7 opens the debug map picker from the title screen. [DebugPopups](../app/src/org/AngelosAura/app/runtime/DebugPopups.java) · [Chicken](../app/src/org/AngelosAura/app/game/mob/Chicken.java)

Render time measures CPU elapsed time around camera follow, world drawing, and the HUD. The simulation timer also covers gameplay input and waiting for worker tasks, or transition processing on a fade frame. The displayed world draw-call counters are batch submissions for terrain, drops, and mobs. Timing collection, debug panels, and the fade overlay run after the measured render section. [TimingWindow](../app/src/org/AngelosAura/app/runtime/TimingWindow.java) · [GameApplication](../app/src/org/AngelosAura/app/runtime/GameApplication.java) · [DebugPopups](../app/src/org/AngelosAura/app/runtime/DebugPopups.java)

Java Flight Recorder can capture the `dnd.Frame` event for world frames. Enable the event in the recording settings to capture callback intervals, input, simulation, world and HUD rendering, panel work, terrain draw calls, and the time until the next callback. [FrameEvent](../app/src/org/AngelosAura/app/runtime/FrameEvent.java)

Run `./run test` from the repository root with JDK 25. Routing tests use geometry fixtures to check a shortest detour, unreachable destinations, patrol loops, and skeleton pursuit. JUnit also covers frame-duration capping, worker synchronization, inventory drops, combat, hitboxes and collision sweeps, teleports, depth ordering, camera behavior, configuration validation, Aseprite decoding and playback, and timing-window statistics. The terrain shader and fullscreen behavior can be exercised through the desktop launcher. [Test sources](../app/test/org/AngelosAura/app) · [Build and launch commands](../README.md#build)
