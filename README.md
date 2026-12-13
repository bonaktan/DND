# DND

DND is a single-player Java desktop RPG. The [engine guide](docs/02-engine.md) covers the runtime, data structures, and algorithms, and the [asset guide](assets/README.md) explains how to edit game content.

## Play

Choose a map and select **Play** using the mouse or **Up/Down** and **Enter**. Press **Esc** to pause or resume; the pause menu also returns to map selection. Move with **WASD** or the **arrow keys**, use **1–8** to select an inventory slot, and press **Q** to drop the selected item if allowed. Step away and walk back over the drop to recover the stack when you have a free slot. **F11** switches between fullscreen and windowed mode.

Choose **Save Game** in the pause menu to write the current run to the single save slot. Choose **Continue** on the title screen to load it, including after restarting the app. The save file is `.dnd/save.json` inside your user home folder.

Press **Shift+F4** to toggle a map inset showing each mob's remaining route, current position, and destination.

### Tree maze

Enter the tree maze through the Village door at `(32, 4)` or `(33, 4)`. Read the target at the top of the screen and compare it with the number at each junction. Take the upper path for a smaller target and the lower path for a larger one. The matching number is at a dead end, four to ten turns from the entrance. Approach it to teleport to Pacman.

Take the correct path on your first try at a junction to spawn XP orbs on the approach to the next junction or target sign. Walk over them to collect them. The first correct choice drops **1 XP**, and each consecutive correct choice adds one more orb to the next drop. A wrong turn resets the streak. Finishing awards up to **10 bonus XP** based on your time. The benchmark adds one second per decision to the theoretical shortest traversal at the current movement settings. The timer pauses with the game, and saves keep the timer, streak, and uncollected orbs.

### Pacman

Start Pacman with **240 level XP**. Brushing an orb costs **1 XP**. Collect the **five Emerald Keys** marked in gold on the minimap to open the gate into the center box. The keys stack in an inventory slot and are used when you finish. If you die, the gate closes and the keys you were carrying respawn in random reachable locations. Keys still on the ground stay where they are. Step onto the center exit at `(25, 14)` to enter Memoization. Keep the XP you have left and earn up to **10 bonus XP** based on your time. The timer, keys, and orb history survive saves. The timer and orb history also carry through respawns.

Three skeletons patrol checkpoint trees built with Prim, chase and attack when they spot you nearby, and resume their patrols when you get away. Four skeletons start in the center and pursue you using Dijkstra, A*, breadth-first search, and greedy best-first search. Two aim ahead in your direction of travel and switch to direct pursuit up close. Defeated center chasers respawn after five seconds.

If you bought the Route Guide in the tree maze exit shop, press **G** to show a route to a remaining key or the unlocked exit. It updates as enemies move, prioritizes avoiding them, and favors keys within a four-tile walk before comparing XP. [Route Guide algorithm](docs/02-engine.md#pacman-route-guide)

### Memoization

Walk up to a numbered door and press **E** to read its scroll. One door has a standalone arithmetic clue. Every other clue uses answers from one or two other doors, so reuse passwords you've already solved. Use the scroll arrows to turn the six tumblers, or select one with **Up/Down** and turn it with **Left/Right**. Press **Enter** to unlock the door. Press **Esc** to close the scroll. The clues and unlocked doors persist when you save the run.

## Combat

The correct route through the tree maze is quiet. Wrong branches have one skeleton per level of depth, up to eight per fork. Press **2** to select the Guard Sword and **Space** to swing in a full circle. Terrain can block melee hits in either direction. If a skeleton defeats you, you return to the map entry with full health.

## Build

From the project root:

| Action | Linux | Windows PowerShell |
| --- | --- | --- |
| Build and prepare the app | `./run build` | `.\run.bat build` |
| Run tests | `./run test` | `.\run.bat test` |
| Build and launch the app | `./run` | `.\run.bat` |
| Run the built app | `./run run` | `.\run.bat run` |
| Show help | `./run --help` | `.\run.bat --help` |

Use JDK 25 to build and test. The repository launchers apply Spotless formatting before either command. To start an existing build, a Java 25 runtime is sufficient. Point `JAVA_HOME` at the runtime folder or make `java` available on `PATH`. `-h` also shows help.

Both wrappers pass arguments after `run` to the installed app.

## Pre-commit Java formatting

The first build or test through `./run` enables the repository’s pre-commit hook in that clone. The runner preserves a configured hooks path and any installed Git hooks. To enable the hook manually on a clone with no existing hooks, run `git config --local core.hooksPath .githooks`.

The hook runs Spotless on staged Java sources and stages any formatting fixes. If a file needs formatting and also contains unstaged edits, the hook stops the commit and leaves those edits in place. Commits without staged Java changes skip Spotless.

## CI and releases

GitHub Actions runs Java compiler linting, Spotless formatting checks, and JUnit tests on Ubuntu for pushes to `main`, pull requests, and release tags. After the Ubuntu job succeeds, the Windows and macOS jobs run the build and checks. Pushes to `main` also generate Javadoc and publish the Wiki's API Reference. Run the checks locally with `./gradlew :app:check`, apply Java formatting with `./gradlew :app:spotlessApply`, or generate HTML docs with `./gradlew :app:javadoc`. CI uses JDK 25.

To release, change the `version` assignment in `app/build.gradle.kts` to a newer SemVer 2.0.0 version and push the change to `main`. After all platform checks pass, CI compares the version against published GitHub releases, creates a matching tag on the verified commit, and publishes the distribution. Draft releases are excluded from the comparison. If a tag already exists, automatic publication stops rather than moving it.

For a tagged release, `./run release` or `.\run.bat release` can commit the version bump, create the tag, and push both. The helper requires Python 3, an authenticated GitHub CLI, and a local `main` that matches `origin/main` with no staged changes.

Manually pushed release tags must match the Gradle application version and point to a commit already reachable from `main`. If CI already passed on `main` for the exact tagged commit, the release reuses that result. Otherwise, the tag runs verification on all three platforms. Releases include `DND.zip`. A version such as `1.2.3-rc.1` publishes a prerelease. If publication fails after the tag is created, inspect the tag and workflow logs before completing the release manually.
