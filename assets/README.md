# Game assets

Edit the JSON files in the assets folder used by your launcher, then restart
the game to apply your changes. For an installed build, this is the `assets/`
folder alongside `bin/` and `lib/`. Gradle's `:app:run` uses the repository
copy. Backspace in the Shift+F3 tuning panel clears the live override and
restores the current map's authored value or the built-in default.

| File | Editable properties |
| --- | --- |
| `game.json` | `startMap` and `maps`, camera follow time (50–2000 ms), easing power (1–8), deadzone and edge padding (0–50 percent each), pixel snapping (0 or 1), minimum view columns and rows (1–120 each), `renderFps` (0–240, with 0 disabling the software cap), and `renderVsync` (0 or 1, defaults to 1). |
| `mobs/player.json` | `texture`, `startingItem`, `speed` (1–30 tiles/s), `acceleration` and `deceleration` (1–100 tiles/s² each). |
| `mobs/cat.json` | `texture`, `speed` (1–30 tiles/s), and `spawnAreaSize` (side length in tiles, a positive integer capped to the map dimensions at spawn). |

## Tiled tilesets

Open [TheVillage2.tmx](map/TheVillage2.tmx) in Tiled 1.12.2 with its bundled
Aseprite image plugin. The map references external tilesets under [tilesets/](tilesets/).
Use Tiled's **Map → Add External Tileset** to add another palette.

| Folder | Artwork |
| --- | --- |
| `terrain/`, `scenery/` | 24-pixel ground, paths, water, cliffs, trees, flowers, doors, houses, fences and street furniture. |
| `legacy/` | 32-pixel tiles used by the original Village, Pacman, and Memoi. |
| `buildings/` | Individually numbered palettes for the piece-by-piece house designs. |
| `characters/`, `items/`, `effects/`, `interface/` | Character sprites and sheets, loot, effects and UI artwork. |
| `prototypes/`, `reference/` | Prototype artwork, complete source sheets, archived terrain, and test textures. |

The palettes reference the existing PNG, GIF, and Aseprite files in place.
Vendor design originals, license files, and package metadata stay with their
source packs. If you move an image or a tileset, update its relative reference
in every TSX, TMX, or JSON file that uses it.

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

Register a map in `game.json` under `maps` with a unique lowercase ID and a
`tmx` path. Set `startMap` to the default ID. The shipped default is
`village`, which loads [TheVillage2.tmx](map/TheVillage2.tmx).
Older files with a single top-level `map` path still load as `village`.

Set `playerSpawn` on a map entry to a position such as `{ "x": 8.25, "y": 17.5 }`
for direct starts. Coordinates accept whole or fractional tile units and start at
`(0, 0)` in the bottom-left. If the spawn is omitted, the game starts from the
map center. If the position is obstructed, the game uses the nearest tile where
the player fits.

Each map can set `spawnCat` to `false`, or override the cat's movement speed
with `catSpeed` and spawn area side length with `catSpawnAreaSize`. Maps that
omit these fields spawn a cat using the defaults from `mobs/cat.json`.

A map config can define `catPatrols`, an array of ordered checkpoint arrays.
Each patrol spawns one cat at its first `{ "x": ..., "y": ... }` checkpoint
and repeats from the start after its last checkpoint. Supply at least two
walkable checkpoints, with each consecutive pair distinct and connected by
walkable terrain. A nonempty patrol list replaces the default wandering cat
when `spawnCat` is enabled. See [pacman.json](map/pacman.json).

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
Pacman's center tile at `(25, 14)` leads to Memoization.
[Village triggers](map/village-teleports.json) · [Maze exit](game.json) · [Pacman trigger](map/pacman.json)

The same map config can set a `skeleton` with `x` and `y` tile coordinates
and a `texture` path for its idle sheet.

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
direction, including ping-pong. The supported sprites use RGB or grayscale
with flat, normal image layers.

A Tiled `<animation>` on a `.tsx` tile takes precedence over embedded sprite
animation. The game uses the listed tile IDs and durations for map tiles and
mobs configured with `tileset` and `tileId`. Each explicit animation frame
uses the first image of its referenced file. In an external collection of
images, image paths resolve relative to the TSX.

## Tree maze templates

Open [fork.tmx](map/tree-maze/fork.tmx) or [dead-end.tmx](map/tree-maze/dead-end.tmx)
in Tiled. Both use [tree-maze.tsx](map/tree-maze/tree-maze.tsx), which references
the existing terrain and sign sprites. The game loads these templates and draws
the generated node value above the sign.

Paint shared ground and water on `Terrain`. In the fork template, paint each
optional corridor on its `Left path` or `Right path` layer. The game applies
these layers only where the AVL node has the corresponding child. Toggle them
in Tiled to preview single-arm layouts. The hidden `Entrance cap` layer closes
the south opening at the root.

Keep the 37 × 38 grid, the 32 × 32 tile size, and the named terrain layers.
The puzzle coordinates are measured from the bottom-left. Preserve the sign at
`(18, 19)`, the three-tile-wide approach at columns 17–19, and the north
corridors at columns 8–10 and 26–28. Keep the corridor stretches around rows 9
and 28 aligned across the two templates so the crossings stay hidden. Rebuild
the installed game to pick up changes made in the repository's assets folder.

## Items

Each JSON file in `data/items/` defines one item. Its filename without `.json`
is the stable item ID. Set `inventoryTexture` and `droppedTexture` to paths
relative to the assets folder. Set `droppable` to `true` to allow dropping.
It defaults to `false`.
See [necklace.json](data/items/necklace.json) for an example.
The optional `startingItem` in `mobs/player.json` refers to an item ID.
The player also starts with the Guard Sword when `guard-sword.json` is present.
