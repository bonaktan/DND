# Engine data structures and algorithms

DND runs a variable-timestep Java simulation and renders authored tile maps through libGDX and LWJGL3. This guide uses **engine layer** to mean the runtime, simulation, content loading, rendering, and diagnostics inside the single `app` Gradle subproject. The code is under `app/src/org/AngelosAura/app/`. The [architecture ADR](adr/0001-technical-architecture.md) records design decisions and proposals, and the [gameplay specification](01-core-gameplay.md) describes the broader game design.

## Core data structures

| Structure | Where it appears | Main operation |
| --- | --- | --- |
| [Array](#arrays) | Inventory slots, mob and drop lists, tile grid, vertex and pixel buffers | Index by position or scan in order. |
| [Queue](#queues) | Frame, simulation, and render timing windows | Append new samples and remove the oldest. |
| [Stack](#stacks) | libGDX JSON parser | Push an open container and pop it when it closes. |
| [Linked list](#linked-lists) | libGDX JSON siblings and the map registry's insertion order | Follow links in authored order. |
| [Tree](#trees) | Parsed JSON document | Traverse parent–child relationships. |
| [Graph](#graphs) | Planned dungeon navigation | Model legal connections between tiles. |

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

### Graphs

A navigation graph would treat walkable tiles as vertices and legal moves between them as edges. The running engine has rectangular map bounds and a renderable tile grid. The cat chooses a destination by index and moves there in a straight line. Dungeon navigation and shortest-path search belong to the gameplay design. For a future unit-cost grid, breadth-first search could use a FIFO frontier and generate neighboring tiles from coordinates, visiting each reachable tile and edge at most once. That would take O(`V + E`) time for `V` reachable vertices and `E` traversed edges and O(`V`) extra space for the frontier and visited state. [Cat](../app/src/org/AngelosAura/app/game/mob/Cat.java) · [Core gameplay](01-core-gameplay.md)

## Code and state ownership

| Area | Data it owns | Responsibility |
| --- | --- | --- |
| `Main`, `runtime` | Desktop window, application lifecycle, simulation worker pool, timing windows | Load configuration, poll input, advance simulation, and orchestrate drawing. |
| `game` | Player, ordered mob list, inventory, dropped items | Update authoritative positions and gameplay state. |
| `content`, `GameTuning` | Selected asset paths, item definitions, startup settings, live overrides | Validate authored definitions and provide runtime settings. |
| `presentation` | TMX map, camera, textures, shaders, vertex batches, HUD | Convert world state into screen output and manage graphics resources. |

The session receives map dimensions and tuning. Tile layers and textures live in presentation. Movement uses rectangular map bounds, so rendered scenery has no effect on walkability. Dungeon generation, shortest-path search, combat prioritization, and save snapshots remain part of the broader design. [GameSession](../app/src/org/AngelosAura/app/game/GameSession.java) · [MapRenderer](../app/src/org/AngelosAura/app/presentation/map/MapRenderer.java)

## Startup and frame order

1. `Main` accepts an optional `--map <id>`. It resolves assets from the `dnd.assets` JVM property or the installed `assets/` directory alongside `lib/` and `bin/`, then loads `GameAssets` and creates `GameTuning`.
2. `DesktopWindow` opens fullscreen with separately configured VSync and foreground FPS cap. VSync defaults to on and the cap defaults to 60 FPS. F11 posts a mode change to the application and remembers windowed dimensions. Wayland uses GLFW monitor calls for the switch.
3. `GameApplication.create` creates the world renderer and HUD, takes map dimensions from the loaded TMX, and creates the session. The player starts at `(columns / 2, rows / 2)` using integer division. It adds the configured starting item and spawns the cat if enabled, then creates the camera.
4. Each frame processes debug and inventory input, including a drop, before advancing movement. The camera follows the updated player position. The frame draws terrain, dropped items and mobs, then the HUD. It records frame timings and draws any open debug panels last.
5. The application shuts down its worker pool and disposes the world renderer, HUD, shared item textures and any allocated debug panels. [Main](../app/src/org/AngelosAura/app/Main.java) · [DesktopWindow](../app/src/org/AngelosAura/app/runtime/DesktopWindow.java) · [GameApplication](../app/src/org/AngelosAura/app/runtime/GameApplication.java)

## Simulation and movement

### Variable timestep

`GameSession` advances each mob once for every positive, finite frame duration. It uses the measured seconds up to a cap of 0.25 seconds and discards excess time after a long stall. Each `Mob` stores its current X/Y, which drawing and camera following read after the update. The drop action reads the player position before movement that frame. [GameSession](../app/src/org/AngelosAura/app/game/GameSession.java) · [Mob](../app/src/org/AngelosAura/app/game/Mob.java)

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
4. Clamp each axis to `[0, dimension - 1]` and zero the corresponding velocity component if it points out of the map at that edge.

The vector ramp retains momentum during a turn or reversal. The player can continue along one axis after reaching the other axis's boundary. The algorithm takes constant time and space per step. [Player](../app/src/org/AngelosAura/app/game/mob/Player.java) · [GameApplication](../app/src/org/AngelosAura/app/runtime/GameApplication.java)

### Cat spawn and waypoint sampling

The spawn region is a rectangle around the player's integer tile, with each dimension capped by the map and the origin clamped so the rectangle stays inside it. A rectangle of width `w` maps a local tile to `index = y * w + x`. Remainder and integer division recover X and Y. Index arithmetic uses `long`.

Given `n > 1` tiles and an excluded index `e`, draw a uniform integer `r` from `[0, n - 2]` and use `r` if `r < e`, otherwise `r + 1`. This maps each draw to a distinct allowed index in constant time and space, with no list of candidates. Spawning excludes the player tile. Wandering uses the same mapping across the whole map and excludes the current waypoint tile. A one-tile region returns index zero.

The cat stores one integer waypoint and moves along straight lines with a distance budget of `speed × stepSeconds`. On reaching a waypoint with distance left, it picks another and continues moving in the same update. A cat on a one-tile map stays in place. The random source is `ThreadLocalRandom`, so waypoint choices depend on runtime randomness. [Cat](../app/src/org/AngelosAura/app/game/mob/Cat.java)

## Inventory and world drops

`Inventory` uses a fixed `Item[8]`. A shared sentinel fills empty entries internally, and `itemAt` returns `null` for an empty slot. The selected index starts at zero, while public slot numbers run from 1 to 8. Selection, indexed reads, and removal take constant time.

Insertion performs one linear search. It remembers the first empty slot and continues looking for the **same item object** using reference equality. If it finds that object, it increments the object's quantity and returns immediately. Otherwise it fills the remembered slot or returns `false` if the array is full. Separate objects with the same string ID occupy separate slots. The cost is O(`n`) time for `n` slots and O(1) auxiliary space.

Number keys 1–8 select a slot. Q clears the selected slot and, if it contained an item, appends a `DroppedItem(item, x, y)` to a session-owned `ArrayList`. The record holds the whole item reference and a position snapshot taken before movement that frame. Selection stays on the emptied slot. Presentation reads drops through a live unmodifiable view, draws them in insertion order, and centers each image within the tile footprint at the recorded position. The current item flow covers initial placement, selection, and dropping. [Inventory](../app/src/org/AngelosAura/app/game/Inventory.java) · [Item](../app/src/org/AngelosAura/app/game/Item.java) · [GameSession](../app/src/org/AngelosAura/app/game/GameSession.java) · [WorldRenderer](../app/src/org/AngelosAura/app/presentation/world/WorldRenderer.java)

## Content and resource loading

### Definitions and tuning

`GameAssets` parses JSON objects with libGDX and indexes their fields in a `HashMap<String, JsonValue>`. A single pass rejects duplicate and unknown fields and validates numeric settings through the `Setting` enum. Typed reads validate strings, booleans, integer ranges, and asset paths. References must be relative and resolve lexically inside the normalized assets root to readable regular files.

An insertion-ordered `LinkedHashMap` indexes map definitions by ID and preserves authored order in available-map errors. Startup validates every registered map entry and the configured default ID before looking up the requested map. The legacy single-map configuration is represented as the `village` entry. The selected map can disable cat spawning or override the cat's speed and spawn area.

Item definitions are keyed by filename stem in a hash map, with a record holding the inventory and dropped texture paths. Startup validates the optional player starting-item ID against this registry. `GameAssets` copies the item and tuning maps into unmodifiable maps. The settings loader uses an `EnumMap` and merges selected-map speed overrides into the authored values. At runtime, `GameTuning.get` checks an `EnumMap` of live overrides first, then authored values and finally built-in defaults. Reset removes the override. [GameAssets](../app/src/org/AngelosAura/app/game/content/GameAssets.java) · [GameTuning](../app/src/org/AngelosAura/app/GameTuning.java) · [Asset formats](../assets/README.md)

### TMX, tilesets, and texture ownership

`MapRenderer` loads the orthogonal TMX through a customized libGDX `TmxMapLoader`. Its loader collects image dependencies into an `ObjectMap<String, Texture>` keyed by file path, so a repeated dependency shares a texture. The loader uses the external TSX file as the base for per-tile images in an external image-collection tileset. The resulting `TiledMap` owns those textures. The terrain renderer owns its batch and custom shader.

`WorldRenderer` maps the exact `Player` and `Cat` classes to textures. Equal paths share one texture, which the renderer disposes once. Adding a mob type that can appear on screen requires an entry for its class. `ItemTextures` resolves item IDs to artwork paths and lazily caches textures in a `HashMap<Path, Texture>` shared by the HUD and world renderer. The HUD owns its own batch and its two slot background textures. [MapRenderer](../app/src/org/AngelosAura/app/presentation/map/MapRenderer.java) · [TerrainRenderer](../app/src/org/AngelosAura/app/presentation/map/TerrainRenderer.java) · [WorldRenderer](../app/src/org/AngelosAura/app/presentation/world/WorldRenderer.java) · [ItemTextures](../app/src/org/AngelosAura/app/presentation/assets/ItemTextures.java) · [InventoryHud](../app/src/org/AngelosAura/app/presentation/ui/InventoryHud.java)

### Aseprite decoding

`TextureAssets` routes `.ase` and `.aseprite` files through `AsepriteDecoder`. Other extensions use libGDX's texture loader. The decoder performs a first-frame parse and composite.

1. Wrap file bytes in a little-endian `ByteBuffer`. Validate header magic, declared sizes, color depth, frame count, and dimensions. Use bounded buffer slices for the frame and chunks, so each parser reads within its block.
2. Store layer metadata and cel descriptors in two `ArrayList` instances. Cel descriptors retain slices of the input buffer. Sort cels by layer index for compositing.
3. For each visible supported cel, read a raw byte array or inflate a zlib stream. The decompression reads at most the expected size plus one byte and requires an exact output size. Both canvas and cel dimensions must be positive and each can contain at most `4096 × 4096` pixels.
4. Pack RGBA or grayscale-plus-alpha samples into an `int[]` of ARGB pixels. Draw each cel onto the output `BufferedImage` with source-over alpha at its signed X/Y offset. Cel opacity is multiplied by layer opacity when layer opacity is enabled in the file header.
5. Write the canvas pixels as RGBA bytes into a libGDX `Pixmap`, upload the texture, and dispose the temporary pixmap.

The supported subset is RGB and grayscale with flat normal image layers and raw or compressed cels. Later frames, indexed color, linked cels, layer group compositing, and custom blend modes are outside this loader's scope. With `c` cels, sorting takes O(`c log c`) time. Pixel work scales with decoded cel pixels and canvas area, in addition to parsing and decompression. Memory includes the source file, canvas, cel metadata and transient pixel buffers. [AsepriteDecoder](../app/src/org/AngelosAura/app/presentation/assets/AsepriteDecoder.java) · [TextureAssets](../app/src/org/AngelosAura/app/presentation/assets/TextureAssets.java)

## Camera and rendering

### Coordinates and viewport

Map metadata provides columns, rows, and tile width in pixels. The terrain renderer uses `unitScale = 1 / tileWidth`. World coordinates are measured in tiles, with positive X to the right and positive Y up. Mobs are drawn at their current positions with a width of 32 source pixels converted to world units and height derived from the texture aspect ratio. Dropped artwork uses both native pixel dimensions divided by tile width. The HUD switches to a screen-space projection and centers a bottom row of slots up to 64 pixels wide each. [MapRenderer](../app/src/org/AngelosAura/app/presentation/map/MapRenderer.java) · [WorldRenderer](../app/src/org/AngelosAura/app/presentation/world/WorldRenderer.java) · [InventoryHud](../app/src/org/AngelosAura/app/presentation/ui/InventoryHud.java)

`WorldCamera` stores the smoothed center, the target center, and one progress scalar. For screen aspect `a = width / height`, its view dimensions are `max(minColumns, minRows × a)` and `max(minRows, minColumns / a)`. The wider or taller axis expands to preserve aspect ratio and both minimums.

For each axis, the camera clamps its current center into the interval around the player with half-width `viewSize × deadzonePercent / 200`. This computes the smallest target shift needed to bring the player back to the deadzone edge. It then clamps that target to `[inset, mapSize - inset]`, where `inset = min(mapSize / 2, viewSize × (0.5 - paddingPercent / 100))`. This centers a map when both bounds coincide. Higher padding allows the camera closer to the map edge and can expose the cleared background.

A changed target resets progress to zero. Each frame increases progress by `frameSeconds / followDuration`, capped at one. With old and new progress `p` and `q`, the movement fraction along the remaining distance is `1 - ((1 - q) / (1 - p))^power`. For an unchanged target and settings, this gives polynomial ease-out. Optional pixel snapping rounds the final render center to the nearest `1 / tileWidth` increment while the follow calculations keep their unsnapped values. All camera calculations use constant time and space per frame. [WorldCamera](../app/src/org/AngelosAura/app/presentation/world/WorldCamera.java)

### Terrain batching and draw order

libGDX's orthogonal renderer traverses the map and supplies quads to `TerrainBatch`. The batch keeps a fixed eight-entry `Texture[]` for the current terrain textures and a reusable one-quad `float[]` for vertices.

1. Find a texture slot by linear identity search. Reuse an existing slot, append a new texture if there is room, or flush queued draws and restart the texture table when all eight slots are occupied and a new texture arrives.
2. Forward slot-zero vertices directly. For other slots, copy the quad's vertices and add `2 × slot` to each U coordinate. Each quad keeps ordinary U values in `[0, 1]` within its encoded slot range.
3. Pass slot zero's texture to `SpriteBatch` for every terrain quad in the table. This allows texture changes within the table to share a batch while preserving the renderer's submission order.
4. On flush, bind the extra textures to units 1–7 as needed and restore active unit zero before delegating to `SpriteBatch`. The vertex shader recovers the slot with `floor(encodedU / 2)` and subtracts its offset from U. The fragment shader samples the matching texture with constant sampler array indices for GL2 compatibility.

For `q` submitted quads and `k` slots, CPU slot lookup costs O(`q × k`) with `k = 8`, so it scales linearly in submitted quads. The custom scratch storage is fixed size. Draw calls still depend on texture working sets and batch capacity. Keeping the traversal order preserves overlap and layer compositing. After terrain, the renderer restores the ordinary shader, draws drops and mobs in their own passes, then the runtime draws the HUD and debug panels. Mob rendering uses registration order. [TerrainRenderer](../app/src/org/AngelosAura/app/presentation/map/TerrainRenderer.java) · [WorldRenderer](../app/src/org/AngelosAura/app/presentation/world/WorldRenderer.java)

## Diagnostics and verification

Shift+F1 opens performance diagnostics, Shift+F2 opens environment diagnostics, and Shift+F3 opens live tuning. In the tuning panel, Page Up and Page Down wrap through the setting list. The minus and equals keys adjust within bounds and Backspace restores the startup value. FPS cap and VSync changes take effect immediately. The performance panel refreshes its statistics and text layout at most four times per second while timing collection continues every frame.

Render time measures CPU elapsed time around camera, world and HUD rendering. Simulation time includes any wait for the worker pool. The displayed world draw-call counters are batch submissions for terrain, dropped items and mobs. Timing collection and debug panels run after the measured render section. [TimingWindow](../app/src/org/AngelosAura/app/runtime/TimingWindow.java) · [GameApplication](../app/src/org/AngelosAura/app/runtime/GameApplication.java) · [DebugPopups](../app/src/org/AngelosAura/app/runtime/DebugPopups.java)

The [Village frame pacing investigation](03-frame-pacing.md) compares callback intervals with terrain submission, simulation, and buffer swap timings and explains how to capture these intervals with Java Flight Recorder.

Run `./run test` from the repository root with JDK 25. The JUnit suites cover variable frame durations and stall capping, worker synchronization, inventory insertion and drops, movement invariants, camera bounds and easing behavior, configuration validation, Aseprite decoding against PNG exports, and timing-window eviction and percentile rank. The terrain shader and fullscreen behavior can be exercised through the desktop launcher. See the [test sources](../app/test/org/AngelosAura/app) and [build and launch commands](../README.md#build).
