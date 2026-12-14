# ADR-0001 — Technical Architecture and Technology Stack

**Status:** Partially accepted
**Date:** November 26, 2026
**Scope:** Application architecture, development infrastructure, runtime execution, rendering, and game content.
**Use of AI Declaration:** AI was used to create this ADR with guidance from the Project Lead and to revise it against the repository.

## 1. Context

The King in Yellow is a Java desktop RPG. Its entry point loads authored assets and launches a libGDX window. The playable build progresses from the Village through the generated tree maze, Pacman, Memoization, and Dove's boss arena.

The game needs dungeon generation, inventory, shortest paths, enemy prioritization, and save/load. Asset designers and gameplay balancers must be able to change art, text, encounters, and game balance without editing Java or recompiling. [Core gameplay requirements](../01-core-gameplay.md)

## 2. Technology Stack

| Technology | Role in the project | Status |
|---|---|---|
| Java | Primary programming language | Required |
| libGDX 1.14.2 | Desktop GUI and rendering framework | Accepted |
| LWJGL3 with LWJGL 3.4.3 | Desktop backend for libGDX | Accepted |
| OpenGL | Graphics API used by the desktop backend | Accepted |
| Gradle 9.7.1 | Wrapper, build, dependency management, and application distribution | Configured |
| Git and GitHub | Version control and the configured `origin` remote | In use |
| JUnit Jupiter 6.0.1 | Automated tests run on the JUnit Platform | Configured |
| Java 25 LTS | Build toolchain and application runtime baseline | Configured |
| Tiled | TMX maps, TSX tilesets, collision rectangles, and render depth | In use |
| Aseprite format | Still textures and sprite animation timelines | In use |
| LibreSprite | Graphical asset creation | Proposed |

The repository was scaffolded with `gradle init`. The build uses Kotlin DSL and resolves application dependencies from Maven Central. The application build pins its Java toolchain to JDK 25, and CI also uses JDK 25. Gradle settings configure the Foojay resolver to provision the toolchain if needed. The installed application uses the Java 25 runtime baseline.

## 3. Application Architecture

The King in Yellow currently has one Gradle subproject, `app`. Keep one subproject and give each part of the game its own Java package as it is introduced.

| Package | Responsibility |
|---|---|
| `runtime` | Handles desktop startup, menus, input, frame timing, map sessions, and save files. |
| `game` | Owns simulation state, collision queries, combat, inventory, and drops. The session can run without a graphics context. |
| `game.map` | Owns terrain geometry, map triggers, and rules for Tree Maze, Pacman, and Memoization. |
| `game.content` | Validates map, mob, and item definitions and resolves authored asset references. |
| `presentation` | Loads and draws tile maps and textures, follows the player with the camera, and draws the HUD. |

The runtime translates input into movement, attack, and inventory actions. The session owns the rules and presentation draws the resulting state. The generated maze uses an AVL tree. The simulation uses footprint-aware pathfinding and prioritizes nearby ready attackers. The desktop save subsystem stores versioned progress in the player's home directory. [Engine guide](../02-engine.md) · [Core gameplay](../01-core-gameplay.md)

## 4. Runtime Architecture

Advance active gameplay once per rendered frame using the measured frame duration. Cap movement and combat at 250 ms. Puzzle scoring timers use the full active frame duration. Latch movement input until a simulation step can consume it. A level transition pauses gameplay while the destination opens. Adjoining maze rooms support continuous crossings, and the runtime caches visited sessions with durable map state. The player carries inventory, health, and upgrades between them.

## 5. Threading and State Management

The desktop runtime can split mob updates across two workers when a session has at least three mobs and all registrations are independent and unique. Each task updates its own range against stable settings, and the render thread waits for completion before reading world state. Other sessions update mobs serially. The session resolves the sword swing before updating movement, then resolves boss attacks and skeleton pursuit and attacks after movement.

## 6. Rendering Architecture

The desktop GUI uses libGDX and its LWJGL3 backend to render through OpenGL. The orthogonal camera follows the player with a deadzone, easing, and map bounds. Terrain uses a multi-texture batch and a dedicated shader. The world renderer draws background and drops first, then interleaves scenery and actors by world Y before drawing health bars. [Camera and rendering](../02-engine.md#camera-and-rendering)

## 7. Coordinate System

Map cells, hostile spawn tiles, and teleport triggers use integer tile coordinates. Player spawn points, simulation positions, and collider bounds can use fractional tile units with X increasing rightward and Y upward. Presentation uses the TMX tile width to convert source pixels to world units. Navigation connects a fractional starting position to an integer tile grid and sweeps actor footprints along candidate segments.

## 8. Game Content and Assets

The `assets/` schema defines map selection and camera and display tuning in `game.json`, player and chicken settings in `mobs/`, and item artwork and drop permissions in `data/items/`. Map configs define teleports, actor spawns, patrol and puzzle settings, Dove's dialogue, and boss encounter artwork and summon positions. TMX and TSX files provide authored maps, hitboxes, depth markers, interactive doors, and animation frames. Files can reference ordinary image textures or Aseprite still images and animations. [Asset guide](../../assets/README.md)

The proposed content model adds enemy definitions, abilities, dungeon settings, encounter weights, and a catalog of names, dialogue, and UI labels. Stable content IDs allow art, text, and balance values to change independently.

Java defines what a rule does. For example, a balancer can create a new ability from supported damage and poison effects and set the poison duration in data. Adding an effect that rewinds a turn requires a new rule in Java. For the first release, support the behaviors and effects needed by the game's actual encounters.

A future enemy definition such as `assets/data/enemies/crypt-golem.json` could look like this.

```json
{
  "id": "crypt-golem",
  "nameKey": "enemy.crypt_golem.name",
  "spriteId": "crypt-golem",
  "maxHp": 36,
  "behavior": "pursue",
  "abilities": ["slam"]
}
```

A balancer can copy that file, give the copy a new ID, tune its stats, and add it to a dungeon's encounter pool. An artist can replace the image or update the sprite mapping. Renaming the golem only requires editing its text entry. Keep existing IDs stable when changing a display name, stat, or filename.

## 9. Project Organization

The current repository uses the `app/src` and `app/test` source sets and the `org.AngelosAura.app.Main` entry point.

```text
app/
  src/org/AngelosAura/app/
    Main.java
    runtime/
    game/
      content/         authored definitions and validation
      map/             geometry, teleports, and puzzle rules
      mob/             player, chicken, Dove, and skeleton behavior
    presentation/
  test/                JUnit tests
assets/
  game.json            registered maps and tuning
  maps/                TMX maps, map-specific JSON, and local palettes
  mobs/                actor configs and sprite definitions
  data/
    items/
  tilesets/            shared Tiled palettes
  textures/            terrain, actor, and interface artwork
```

## 10. Editing Content and Loading Saves

The installed app and release ZIP include the editable `assets/` folder. The app resolves it relative to the installation by default. Designers can edit the installed files, restart to try their changes, and bring accepted edits back into the repository's `assets/` folder. [Asset guide](../../assets/README.md)

Startup and the asset validation tests under `:app:check` use the same `GameAssets` loader. It rejects unknown or duplicate fields, invalid values, and missing referenced files, with source and field context for configuration errors. The tests use test-owned inputs and can run independently of production assets.

Persistent saves store player progress, inventory, and generated layouts separately from authored definitions. The five versioned JSON slots use stable content IDs and atomic file replacement. Save loading resolves map and item references against the current definitions. A load error is reported in the slot picker and the slot file remains available. [Save and load](../02-engine.md#save-and-load)

## 11. Performance and Resource Management

Load resources at startup or when entering a map and reuse them during play. Measure gameplay update time and resource use before adding optimizations. Check performance on the lowest-specification supported machine once the hardware target is defined.

## 12. Testing and Observability

Gradle runs JUnit tests from `app/test`, including content validation, movement, collision, combat, inventory, teleports, animation decoding, maze generation, navigation, enemy priority, puzzle progression, and save loading.

For a future generated encounter, verify in the installed build that a designer can edit health, replace the sprite, change the displayed name, and add another enemy to the encounter pool. An invalid sprite reference should identify the file and field to fix.

The runtime exposes frame, simulation, and rendering timings, world batch submission counts, environment information, and live tuning. JFR records phase durations and the gap between callbacks when the `dnd.Frame` event is enabled. Diagnostics stay separate from authoritative gameplay logic. [Diagnostics](../02-engine.md#diagnostics-and-verification)

## 13. Alternatives and Deferred Technologies

| Technology or approach | Disposition |
|---|---|
| External ECS framework | Deferred |
| Box2D physics engine | Deferred |
| Dependency injection framework | Not required |
| Microservice architecture | Not required |
| Multithreaded rendering | Not required |
| Custom terrain shader | In use for multi-texture terrain batching |
| Advanced asset streaming | Deferred |
| Object pooling | Subject to profiling |

Deferred technologies may be reconsidered if subsequent technical requirements justify their adoption.

## 14. Architectural Principles

1. **Separation of concerns.** Give each component a clearly defined responsibility.
2. **Composition over inheritance.** Prefer composable capabilities over extensive class hierarchies.
3. **Single source of truth.** Give authoritative application state a clear owner.
4. **Predictable execution order.** Define the order of simulation operations when gameplay is introduced.
5. **Resource reuse.** Share resources where practical and dispose of them when their owner shuts down.
6. **Reuse.** Prefer existing libraries when they meet the project's needs.
7. **Incremental complexity.** Introduce abstractions and subsystems when a concrete requirement calls for them.
8. **Measurement-driven optimization.** Base performance changes on observable evidence.
9. **Maintainability.** Favor readable implementations.
10. **Testability.** Keep application logic independently verifiable wherever practical.

## 15. Consequences

One Gradle subproject keeps the build and release process together. The package boundaries let gameplay rules run independently of the desktop backend. Editable content adds a file format and an ID convention that code and content authors share. Validation catches mistakes before they reach a playtest or release.

Gameplay advances in frame-sized increments. The cap bounds the time advanced after a stall, and movement rules must handle any duration up to that cap. The world renderer owns draw order and graphics resources. Shared assets trade startup or map-entry work and memory for reuse during play.

## 16. Decision Status

Java is required. The implemented baseline uses one Gradle app, variable-timestep simulation, an editable asset directory, a desktop GUI using libGDX, LWJGL3, and OpenGL, and JUnit tests.

The shipped maps supply their tile dimensions, the world uses a fixed source width for player and chicken sprites, and the camera adapts its viewport to the display aspect ratio and authored minimums. Generated dungeons, shortest paths, enemy prioritization, and persistent saves are implemented. The broader content model and hardware validation remain deferred.
