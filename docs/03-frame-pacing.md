# Village frame pacing investigation

On a 60 Hz Wayland desktop, the busy Village view reproduced the reported mismatch. With the performance panel open, world and HUD submission took **0.97 ms at p95**, while the interval between render callbacks reached **21.44 ms at p95**. Of 39 intervals above 18 ms, 34 spent over 17 ms between callbacks. The longest took 27.34 ms, including 0.55 ms in world and HUD drawing, 0.18 ms in bookkeeping and panels, and 26.03 ms between callbacks. Reducing tile submission alone would recover little of that particular frame.

The same symptom appeared at the game's default fullscreen settings. At 1920 × 1080, 27 of 37 long busy frames with the panel closed spent over 17 ms inside buffer swap. Keeping the cap at 60 FPS and requesting VSync off reduced the busy-view callback p95 from **20.56 to 17.48 ms** on this machine. This makes presentation pacing the first change to evaluate.

## What the game measures

LWJGL3 updates its delta clock immediately before invoking the game. The game polls input, advances the variable-timestep simulation, follows the player with the camera, clears the screen, submits visible tile layers, then draws drops, mobs, world health bars and the HUD. The displayed render timer covers camera follow through the end of the HUD. Timing collection, percentile calculation and drawing any open debug panels happen afterward. On callback return the backend swaps buffers, polls events, and applies its foreground limiter. The default configuration requests both VSync and 60 FPS. [Frame loop](../app/src/org/AngelosAura/app/runtime/GameApplication.java) · [Desktop configuration](../app/src/org/AngelosAura/app/runtime/DesktopWindow.java) · [World drawing](../app/src/org/AngelosAura/app/presentation/world/WorldRenderer.java)

An OpenGL draw can return while GPU work is queued. Time waiting for the driver, compositor or refresh can then appear during swap. At 60 Hz the nominal interval is 16.67 ms. An 18 ms callback interval measures scheduling jitter and does not establish that a particular refresh was missed. Movement and camera follow use the variable delta, so uneven updates can also produce uneven steps through a detailed scene. The overlay uses separate one-second distributions. At 60 samples p95 is the fourth-longest interval, and the different metrics' p95 values can belong to different frames. [Camera](../app/src/org/AngelosAura/app/presentation/world/WorldCamera.java) · [Timing window](../app/src/org/AngelosAura/app/runtime/TimingWindow.java)

## Desktop measurements

The probe ran the production game callback on the checked-in Village map at revision `f0a5e8e`, with frame instrumentation added. It used JDK 25, libGDX 1.14.2, Mesa Intel HD Graphics 4600, a 960 × 540 window, and a display reporting 60 Hz. Audio was disabled in the harness. Each configuration ran 450 frames at each of three stationary views or panel states in table order. The first 120 frames of each segment were discarded, leaving 330 per row. The player and camera were placed at the specified world coordinates. The cat and simulation workers were active. Times are milliseconds, and the threshold counts use individual frames.

| Camera and panel | FPS cap | Terrain draws | Interval p95 | Interval p99 | World + HUD p95 | Simulation p95 | Between callbacks p95 | Frames >18 ms |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| (50, 50), closed | 60 | 1 | 18.53 | 21.36 | 1.07 | 1.43 | 17.61 | 22/330 |
| (12, 9), closed | 60 | 6 | 19.81 | 22.86 | 1.33 | 1.49 | 19.05 | 34/330 |
| (12, 9), open | 60 | 6 | 21.44 | 26.50 | 0.97 | 1.08 | 20.50 | 39/330 |
| (50, 50), closed | 0 | 1 | 21.93 | 22.60 | 1.13 | 1.46 | 20.67 | 109/330 |
| (12, 9), closed | 0 | 6 | 23.12 | 26.74 | 1.26 | 2.10 | 21.61 | 118/330 |
| (12, 9), open | 0 | 6 | 21.74 | 23.11 | 0.92 | 0.92 | 20.80 | 97/330 |

Both runs requested VSync. A cap of zero disables the backend's separate sleep/yield limiter. Removing it failed to improve the tail here. With the cap on and panels closed, the worst busy frame took 27.71 ms including only 0.30 ms in world and HUD submission and 27.31 ms between callbacks. JFR recorded zero garbage collections within all six sample segments. These short, sequential runs locate elapsed time. They cannot isolate the effect of five extra draws from changes in system load, establish fullscreen behavior, or measure physical presentation times.

### Where the time between callbacks went

A second capped 960 × 540 run added elapsed-time probes immediately around GLFW buffer swap, event polling and libGDX's software limiter in a temporary copy of the pinned backend. With busy terrain and panels closed, 17/330 intervals exceeded 18 ms. **15 of those 17 spent over 17 ms inside swap alone**. One spent over 17 ms in the limiter. The longest interval was 21.94 ms, with 20.55 ms in swap, 0.48 ms polling events and 0.007 ms in the limiter. With the panel open, 10/14 long intervals spent over 17 ms in swap. The repeat's busy, closed-panel interval p95 was 18.21 ms versus 19.81 ms in the first run. A swap timer measures wall time on that call, including possible descheduling. Separating GPU completion, compositor scheduling and actual scanout requires driver or presentation timestamps.

### Fullscreen control

The same instrumented backend ran fullscreen at 1920 × 1080 on the same display with the software cap held at 60. Each condition used the same 330-frame steady-state samples. Long-frame counts and callback percentiles below come from the game events. Swap percentiles come from the backend timer.

| Camera and panel | Requested VSync | Interval p95 | Interval p99 | Swap p95 | Frames >18 ms |
| --- | --- | ---: | ---: | ---: | ---: |
| (50, 50), closed | On | 17.86 | 21.15 | 16.54 | 15/330 |
| (12, 9), closed | On | 20.56 | 23.40 | 18.90 | 37/330 |
| (12, 9), open | On | 19.93 | 21.31 | 18.52 | 33/330 |
| (50, 50), closed | Off | 17.53 | 18.51 | 0.52 | 9/330 |
| (12, 9), closed | Off | 17.48 | 17.68 | 0.87 | 2/330 |
| (12, 9), open | Off | 17.42 | 17.80 | 0.98 | 1/330 |

On the worst fullscreen busy frame with panels closed and VSync on, the callback interval was **28.76 ms**, world and HUD drawing took **0.34 ms**, and swap took **27.87 ms**. Across the two fullscreen runs the game's draw count stayed at six for that view. Changing the swap interval shifted the wait to the software limiter and improved callback regularity here. Each setting was sampled in one process. Perceived smoothness, tearing and input-to-display latency still need comparison during movement on the intended display.

## How terrain density changes the work

The orthogonal renderer walks visible cells in layer and row order every frame. Each nonempty tile supplies a 20-float quad. The custom batch searches up to eight texture identities, copies the quad to scratch storage, encodes its slot in four U coordinates, then copies it into SpriteBatch's vertex buffer. A ninth distinct texture forces submission and resets the table. Buffer capacity can force submission independently. Blended overlay and house tiles also add pixels to shade, including overlaps from 32 × 64 artwork. The world draw counter excludes HUD, health-bar and debug draws. [Terrain batch and shader](../app/src/org/AngelosAura/app/presentation/map/TerrainRenderer.java) · [Village map](../assets/map/TheVillage.tmx)

Replaying the Village CSV in draw order at the default 16:9 zoom gives a 20 × 11.25 tile view. At integer camera centers the traversal includes 21 × 13 cells per layer. Across 7,040 unclipped centers (x = 10…89, y = 6…93), 6,627 fit in one terrain submission. The range was **273–385 quads and 1–6 draws**. At (50, 50) there are 273 quads and one draw, at (12, 9) there are 375 and six. The live counters matched both predictions. All these samples fit well inside SpriteBatch's 1,000-quad capacity. Increasing that capacity would save zero draws at those views.

## Changes in priority order

1. **Expose VSync separately from the FPS cap.** A 60 FPS cap with VSync off is the first candidate for this desktop. Verify it during a moving-camera route in fullscreen, checking for tearing and uneven presentation. Keep synchronized presentation selectable. Test VSync-only on displays where matching the refresh rate is preferable, including high-refresh and VRR configurations. Use the callback trace below and compositor presentation timestamps where available before choosing a cross-platform default.
2. **Run small simulations inline.** Even the one-player map submits a job and immediately joins it. The Village can fork another job to update its second mob. A paired CPU experiment with the same player/cat update code used two independent sessions, 5,000 warmup calls per path, then 900 pairs paced at 60 Hz, alternating execution order. Across two JVM runs, worker p95 was 0.67–0.74 ms and p99 was 2.17–2.66 ms. The existing inline path measured 0.005–0.007 ms and 0.009–0.016 ms respectively. Use it for the current one- and two-mob cases. Benchmark the crossover before extending parallel execution to larger populations, and preserve ordered updates for dependent mobs. This recovers CPU headroom on the critical path. Frame-interval gains still depend on the pacer. [Simulation dispatch](../app/src/org/AngelosAura/app/game/GameSession.java)
3. **Skip the scratch copy for terrain slot zero.** Once the slot lookup has selected zero, forward the original array, offset and count directly to SpriteBatch. Its ordinary UV values already decode to slot zero. This removes one 20-float copy and four additions per such quad, including the entire uniform center view. Benchmark CPU submission at both camera positions before further batching work.
4. **Scale terrain changes to the measured bottleneck.** If CPU submission becomes expensive at wider zooms, cache static geometry per layer in ordered row spans or padded visible regions. Rebuild on visibility-boundary or content changes, and keep animated tiles dynamic. Preserve layer order, offsets, flips and tall-tile overlap. Measure rebuild frames while moving the camera so cache misses do not introduce a larger hitch. If GPU time grows with resolution at the same tile count, investigate blended overdraw with asynchronous GPU timings before spending effort on CPU copies. Six small submissions alone do not justify a renderer rewrite.
5. **Reduce the diagnostic panel's own cost.** An open performance panel sorts three timing windows, lays out text, then submits a background and glyphs on every frame. On the capped busy view, bookkeeping plus panels took 0.31 ms at p95 and 1.59 ms at p99, versus 0.016 and 0.025 ms with the panel closed. Continue recording every frame, but refresh cached statistics and glyph layout a few times per second. Keep panels closed for baseline captures. [Debug panel](../app/src/org/AngelosAura/app/runtime/DebugPopups.java)

## Capture the same timings during play

Build once, then launch the installed game with Java Flight Recorder. Close the game normally after walking the route.

```sh
./run build
JAVA_OPTS='-XX:StartFlightRecording=filename=village.jfr,settings=profile,dumponexit=true' ./run run --map village
jfr print --events dnd.Frame village.jfr
```

Each `dnd.Frame` records the interval from one callback entry to the next, with input, simulation, world and HUD, panel/bookkeeping, and between-callback elapsed time assigned to that same interval. It also records terrain submissions and whether the performance panel was open. The final callback has no successor to close its interval. Outside a recording the game skips event allocation. For comparison, record the same route with the same zoom, resolution, refresh and panel state. Inspect individual intervals above 18 ms alongside GC pauses and execution samples. Compare p95, p99 and the fraction above 18 ms after warmup.
