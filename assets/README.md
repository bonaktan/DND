# Game assets

Edit the JSON files in the assets folder used by your launcher, then restart
the game to apply your changes. For an installed build, this is the `assets/`
folder alongside `bin/` and `lib/`. Gradle's `:app:run` uses the repository
copy. Backspace in the Shift+F3 tuning panel clears the live override and
restores the current map's authored value or the built-in default.

| File | Editable properties |
| --- | --- |
| `game.json` | `startMap` and `maps`, `cameraFollowMillis` (50–2000), `cameraEasingPower` (1–8), `cameraDeadzonePercent` and `cameraPaddingPercent` (0–50 each), `cameraPixelSnap` (0 or 1), `cameraViewColumns` and `cameraViewRows` (1–120 each), `cameraZoomPercent` (25–400), `renderFps` (0–240, with 0 disabling the software cap), and `renderVsync` (0 or 1, defaults to 1). |
| `mobs/player.json` | `texture`, `startingItem`, `speed` (1–30 tiles/s), `acceleration` and `deceleration` (1–100 tiles/s² each). |
| `mobs/cat.json` | Chicken artwork and tuning. `texture`, optional `leftTexture`, `speed` (1–30 tiles/s), and `spawnAreaSize` (side length in tiles, a positive integer capped to the map dimensions at spawn). |

## Asset layout

| Path | Contents |
| --- | --- |
| `maps/<level>/` | TMX maps, level configuration, and tilesets specific to the level. |
| `tilesets/` | Shared Tiled palettes for terrain, scenery, the dungeon, and Raven. |
| `mobs/` and `data/items/` | Actor and item definitions. |
| `textures/` | Artwork grouped by use under `mobs`, `items`, `effects`, `ui`, `terrain`, and `scenery`. |
| `licenses/` | Vendor license notices. |

Use lowercase names with hyphens between words for asset files and directories.
Keep map IDs and item definition filenames stable because saves refer to them.
When moving artwork, update the relative references in the JSON, TMX, TSX, and
Java files that load it.

## Tiled tilesets

Open [village.tmx](maps/village/village.tmx) in Tiled 1.12.2 with its bundled
Aseprite image plugin. The map uses [shared tilesets](tilesets/) and its own
[Village tilesets](maps/village/tilesets/).
Use Tiled's **Map → Add External Tileset** to add another palette.

| Folder | Artwork |
| --- | --- |
| `terrain/`, `scenery/` | 24-pixel ground, paths, water, cliffs, trees, flowers, doors, houses, fences and street furniture. |
| `dungeon/` | Shared 32-pixel ground, wall, and water tiles for Pacman and Memoization. |
| `characters/` | Raven's sprite variants and collision rectangles. |

TMX references are relative to the map, and images in an external tileset are
relative to the TSX file. JSON paths use the assets root.

## Game configuration

JSON asset paths are relative to the assets root. Numeric values are
integers. Optional settings use their defaults when omitted, and required
asset references must resolve to readable files. Both mob files accept optional
`health` and `xp` fields for the mob's starting values. Each accepts a
nonnegative 32-bit integer. Health defaults to 100 and XP defaults to 0.
Both mob files also accept a positive integer `level`, which defaults to 1.

Either mob can use `tileset` and a nonnegative `tileId` in place of `texture`.
Choose a tile from a Tiled Collection of Images tileset. The game uses that
tile's image and its unrotated rectangles from the Tile Collision Editor.
A mob with no rectangles uses a one-tile collision box. See
[player.json](mobs/player.json) for the Raven tileset example.

On the player's base tile, the optional integer properties `player.walkLeft`,
`player.walkRight`, `player.walkBack`, `player.walkFront`, `player.idleLeft`,
`player.idleRight`, and `player.idleBack` point to image tile IDs in the same
tileset. Back corresponds to moving up and front corresponds to moving down.
Variants play their embedded animations. The base tile supplies front-facing
idle artwork and collision rectangles, and serves as the fallback for omitted
variants.

Register an authored map in `game.json` under `maps` with a unique lowercase ID and a
`tmx` path. Use `"generator": "tree-maze"` for the generated maze entry.
Set `startMap` to the map opened by **Play**. The shipped default is
`village`, which loads [village.tmx](maps/village/village.tmx).
Older files with a single top-level `map` path still load as `village`.

Set `cameraZoomPercent` on a map entry to customize its camera zoom. Use an
integer from `25` to `400`. At `100` the camera uses its base view, `200` shows
half as many tiles on each axis, and `50` shows twice as many. Maps without a
value inherit the top-level `cameraZoomPercent`, which defaults to `100`.
Generated maze rooms use the zoom configured on their `tree-maze` entry.

Set `showMinimap` to `false` on a map entry to hide its minimap. The default is
`true`. A generated maze applies its setting to every room.

Set `playerSpawn` on a map entry to a position such as `{ "x": 8.25, "y": 17.5 }`
for direct starts. Coordinates accept whole or fractional tile units and start at
`(0, 0)` in the bottom-left. If the spawn is omitted, the game starts from the
map center. If the position is obstructed, the game uses the nearest tile where
the player fits.

An authored map without Pacman rules can set `spawnCat` to `false`, or override
the chicken's movement speed with `catSpeed` and spawn area side length with
`catSpawnAreaSize`. By default such a map enables chicken spawning and uses
the settings from `mobs/cat.json`. Use `leftTexture` there to supply separate
artwork for left-facing movement.

A map config can define `catPatrols`, an array of checkpoint arrays.
Each patrol spawns one chicken at its first `{ "x": ..., "y": ... }` checkpoint
and repeats from the start after its last checkpoint. Supply at least two
walkable checkpoints, with each consecutive pair distinct and connected by
walkable terrain. A nonempty patrol list replaces the default wandering chicken
when `spawnCat` is enabled.

In Pacman, each `catPatrols` group spawns one skeleton rover at its first checkpoint.
Prim’s algorithm connects its reachable checkpoints by walkable distance,
and the rover patrols the resulting tree. The listed order breaks ties
between equally weighted candidates. [Pacman config](maps/pacman/pacman.json) ·
[Patrol algorithm](../docs/03-data-structures-and-algorithms.md#prims-minimum-spanning-tree-and-rover-patrol)

To make terrain solid, add unrotated rectangles to the tile definition in
Tiled's Tile Collision Editor, then place the tile on a map layer. The
collision geometry follows the tile placement, cell transforms, and render
offsets. These rectangles also block melee paths and can prevent an item drop
whose artwork footprint overlaps them.
For decorative artwork that reuses solid tiles, set the Boolean custom
property `collision` to `false` on the layer or group in Tiled. The artwork
stays visible, and the property applies to all layers inside a group.

To add teleports, set `config` on the source map's entry in `game.json` to a
JSON file under `assets/`. Its `teleports` array lists a walkable source tile
(`x`, `y`), a destination map ID (`targetMap`), and an arrival tile (`targetX`,
`targetY`). Coordinates start at `(0, 0)` in the bottom-left corner of each map.
The player activates a trigger when the center of their anchor tile enters
it. A player who arrives inside a trigger can walk off and back on to activate
it. If the arrival is obstructed, the game uses the nearest tile where the
player fits. Inventory, current health, and facing carry between maps. Drops and mobs
belong to the map where they appeared.

The Village door uses tiles `(32, 4)` and `(33, 4)` to enter the tree maze. The
maze's optional `completionTeleport` in `game.json` uses `targetMap`, `targetX`,
and `targetY` to send the player to Pacman when they approach the matching sign.
Pacman's center tile at `(25, 14)` leads to Memoization after the player collects all five Emerald Keys.
Its `pacman` config sets five `checkpoints`, four ordered `chaserSpawns`, the
`skeletonTexture`, and `parSeconds` for the time bonus. The chaser spawn order
assigns Dijkstra, A*, breadth-first search, and greedy best-first search. The
configured patrol routes spawn hostile skeletons on maps with these rules. The
optional `gate` tile blocks player access until the five keys are collected.
Checkpoints and the exit must be reachable from the player spawn.

In Memoization, mark the visible tile layer containing the puzzle doors with
the Boolean `memoizationDoors` property. Occupied cells on the layer become
interactive doors, numbered left to right. The scroll artwork is
[`scroll.ase`](textures/ui/memoization/scroll.ase). Set the Memoization map entry's
`completionTeleport` to the boss arena. Unlocking the randomly assigned final
sum door triggers it.
[Village triggers](maps/village/village.json) · [Maze exit](game.json) · [Pacman trigger](maps/pacman/pacman.json)

The same map config can set a `skeleton` with `x` and `y` tile coordinates
and a `texture` path for its idle sheet.
Set `dove` with `x` and `y` tile coordinates, an idle `texture` path, and
a short `story` string to place Dove on a map. Press E within two tiles
to read the story when the path to Dove is clear.

Use a `boss` object in the map config to start the Dove encounter. Set integer
`x` and `y` tile coordinates, `texture` for Dove, `skeletonTexture` for her
summons, and `projectileTexture` for her fan attack. Set `summonSpawns` to a
nonempty array of in-map `{ "x": ..., "y": ... }` positions. Optional
`ringTexture` defaults to `projectileTexture`. Optional `impactTexture` plays
on a damaging projectile hit. The encounter's health, attack timings, and
damage rules live in Java. [Boss configuration](maps/boss/boss.json)

To let scenery hide mobs, place a tree or building on a top-level Tiled layer
with an integer `depthY` property. Set it to the ground contact at the trunk or
foundation, measured in pixels down from the top of the map before any layer
offset. Scenery at the same depth can share a layer when its tiles fit without
overlap. The game compares that depth with the bottom of each mob sprite.
Give trunks and foundations collision rectangles and leave canopies and roof
overhangs walkable so mobs can pass behind them.

Map images and sprite textures can point directly to `.ase` or `.aseprite`
files. The game loops multi-frame sprites automatically using the frame
durations in the file. A tag spanning the entire timeline sets the playback
direction, including ping-pong. The supported sprites use RGB, grayscale, or indexed color
with flat, normal image layers.

A Tiled `<animation>` on a `.tsx` tile takes precedence over embedded sprite
animation. The game uses the listed tile IDs and durations for map tiles and
mobs configured with `tileset` and `tileId`. Each explicit animation frame
uses the first image of its referenced file. In an external collection of
images, image paths resolve relative to the TSX.

## Tree maze templates

Open [fork.tmx](maps/tree-maze/fork.tmx) or
[dead-end.tmx](maps/tree-maze/dead-end.tmx) in Tiled. Keep the
50 × 50 grid, 24 × 24 tiles, and the `Ground` layer. The solid ground tile at
`(0, 0)` fills paths that the current node cannot use. Place all 25 tiles of each
forest tree on the same trunk-depth layer. Keep each tree within the map and on
one side of each room seam at tile edges `x = 11`, `x = 38`, `y = 10`, and `y = 38`.

Measure puzzle coordinates from the bottom-left. Keep the west approach at
rows 23–26 and the east corridors at rows 37–40 for smaller values and 9–12
for larger values. The game crosses between column 38 of a fork and column 10
of the next room. It draws the room number at `(22, 25)` in a fork or
`(27, 25)` at a dead end. Rebuild the installed game to pick up changes in
the repository's assets folder.

## Items

Each JSON file in `data/items/` defines one item. Its filename without `.json`
is the stable item ID. Set `inventoryTexture` and `droppedTexture` to paths
relative to the assets folder. Set `droppable` to `true` to allow dropping.
It defaults to `false`.
See [necklace.json](data/items/necklace.json) for an example.
The optional `startingItem` in `mobs/player.json` refers to an item ID.
The player also starts with the Guard Sword when `guard-sword.json` is present.
