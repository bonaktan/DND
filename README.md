# The King in Yellow

The King in Yellow is a single-player Java desktop RPG.

- [Core gameplay](docs/01-core-gameplay.md) covers the course requirements, story treatment, and playable maps.
- The [engine guide](docs/02-engine.md) explains the runtime, and the [data structures and algorithms guide](docs/03-data-structures-and-algorithms.md) connects the implementation to the course rubric.
- The [asset guide](assets/README.md) explains how to edit game content. The [architecture decision record](docs/adr/0001-technical-architecture.md) records the project's technical decisions.

## Play

Select **Play** using the mouse or **Up/Down** and **Enter** to start in the Village. Press **Esc** to pause or resume. The pause menu also lets you return to the title screen. Move with **WASD** or the **arrow keys**, click an inventory slot or press **1–8** to hold its item, and press **Q** to drop it if allowed. Step away and walk back over the drop to recover the stack when you have room in your inventory. **F11** switches between fullscreen and windowed mode.

Choose **Save Game** in the pause menu and select one of five slots. Selecting an occupied slot replaces its save. Choose **Load Game** on the title screen and select a saved slot to resume that run after restarting the app.

Each slot has its own JSON file in the `.dnd` folder inside your user home folder. Slot 1 uses the existing `save.json` file. Slots 2–5 use `save-2.json` through `save-5.json`. If you pause during a map fade, resume and finish the transition before saving.

Approach Dove in the Village and press **E** to read her story. Press **E** or **Esc** to close it.

Press **Shift+F4** to toggle a map inset showing each mob's remaining route, current position, and destination. **Shift+F1**, **Shift+F2**, and **Shift+F3** open performance diagnostics, environment diagnostics, and live tuning.

For economy debugging, press **Shift+F5** to add **50 spendable XP** or **Shift+F6** to toggle the full shop on any map during play. You can add XP while the shop is open.

Press **Shift+F7** on the title screen to open the debug map picker and start directly on a selected map.

### Tree maze

Enter the tree maze through the Village door at `(32, 4)` or `(33, 4)`. Read the target at the top of the screen and compare it with the number at each junction. Take the upper path for a smaller target and the lower path for a larger one. The matching number is at a dead end, four to ten turns from the entrance. Approach it to teleport to Pacman.

Take the correct path on your first try at a junction to spawn XP orbs on the approach to the next junction or target sign. Walk over them to collect them. The first correct choice drops **1 XP**, and each consecutive correct choice adds one more orb to the next drop. A wrong turn resets the streak. Finishing awards up to **10 bonus XP** based on your time. The benchmark adds one second per decision to the theoretical shortest traversal at the current movement settings. The timer pauses with the game, and saves keep the timer, streak, and uncollected orbs.

In the XP shop, click an offer or press its number to buy it. Puzzle tools each need one free inventory slot. The Route Guide costs **8 XP** in the shop after the tree maze. Select **Continue** or press **Esc** to leave.

### Pacman

Start Pacman with **250 level XP**. Brushing an orb costs **1 XP**. Collect the **five Emerald Keys** marked in gold on the minimap to open the gate into the center box. The keys stack in an inventory slot and are used when you finish. If you die, the gate closes and the keys you were carrying respawn in random reachable locations. Keys still on the ground stay where they are. Step onto the center exit at `(25, 14)` to enter Memoization. Keep the XP you have left and earn up to **10 bonus XP** based on your time. The timer, keys, and orb history survive saves. The timer and orb history also carry through respawns.

Three skeletons patrol checkpoint trees built with Prim, chase and attack when they spot you nearby, and resume their patrols when you get away. Four skeletons start in the center and pursue you using Dijkstra, A*, breadth-first search, and greedy best-first search. Two aim ahead in your direction of travel and switch to direct pursuit up close. Defeated center chasers respawn after five seconds.

Walk outward through an opening at the map’s edge to teleport to a random reachable opening on the opposite side. Keep holding the same direction to continue into the maze as the camera pans to follow you.

Hold the Route Guide from the tree maze exit shop to show a route to a remaining key or the unlocked exit. It updates as enemies move, prioritizes avoiding them, and favors keys within a four-tile walk before comparing XP. [Route Guide algorithm](docs/02-engine.md#pacman-route-guide)

### Memoization

Walk up to a numbered door and press **E** to read its scroll. One door has a standalone arithmetic clue, and the other arithmetic clues use one or two earlier passwords. The final clue asks for the sum of all the other passwords. Solve it to enter the boss arena and open the combat shop. Use the scroll arrows to turn the six tumblers, or select one with **Up/Down** and turn it with **Left/Right**. Press **Enter** to unlock the door. Press **Esc** to close the scroll. The clues and unlocked doors persist when you save the run.

Open a scroll to see your purchased **Pen and Paper** below it on the left and your **Calculator** on the right. Click a tool to type into it, or press **Tab** for notes and **C** for the calculator from the scroll. Click the scroll or press **Esc** to return to the tumblers. Away from a door, select either tool in the inventory to open it.

In the shop after Pacman, **Pen and Paper** costs **12 XP** and the **Calculator** costs **10 XP**. In the calculator, type two or more whole numbers joined by **+**, **-**, **\***, or **/**, then press **Enter**. Multiplication and division are evaluated before addition and subtraction. Press **Delete** to clear.

## Combat

Enter the boss arena to fight Dove, who has **650 HP** and takes **40% less damage**. Four skeletons spawn at the back of the room after **3 seconds** and pursue you. Five seconds after the last skeleton dies, the entire group returns. Dove starts attacking after **5 seconds**. Dodge the 5-shot purple fans and 10-shot blue rings or use the bed and walls for cover. Dove strikes in melee when you get close. Defeating Dove dismisses the remaining skeletons and opens **You Win**. Select **New Game** to return to the title screen for another run.

During the boss fight, carrying the Necklace adds **5 sword damage**. Select it and press **F** to take **50% less attack damage** for **15 seconds**. The **60-second cooldown** starts when you activate it. You can switch back to your sword while the effect is active.

The correct route through the tree maze is quiet. Wrong branches have one skeleton per level of depth, up to eight per fork. Press **2** to select the Guard Sword and **Space** to swing in a full circle. Terrain can block melee hits in either direction. On the **You Died** screen, select **Shop** to spend XP before retrying. Choose **Back** or press **Esc** to return to the death screen, then select **Continue** to resume at your last entry point with full health.

The shop sells permanent Strength and Speed upgrades for **5 XP** each. Each Strength purchase adds **10 max HP** and **5 sword damage**. Each Speed purchase adds **15% of base movement speed**. The shop also sells potions. Select a potion and press **F** to drink one.

| Potion | Cost | Effect |
| --- | --- | --- |
| Strength | 4 XP | +15 sword damage for 20 seconds |
| Speed | 4 XP | +30% movement speed for 20 seconds |
| Health | 3 XP | Restores up to 40 HP. At full health you keep the potion. |

Drinking another Strength or Speed Potion refreshes that effect’s timer. Active effects carry across maps and saves.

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

The installed app currently accepts zero command-line arguments.

## Pre-commit Java formatting

The first build or test through `./run` enables the repository’s pre-commit hook in that clone. The runner preserves a configured hooks path and any installed Git hooks. To enable the hook manually on a clone with no existing hooks, run `git config --local core.hooksPath .githooks`.

The hook runs Spotless on staged Java sources and stages any formatting fixes. If a file needs formatting and also contains unstaged edits, the hook stops the commit and leaves those edits in place. Commits without staged Java changes skip Spotless.

## CI and releases

GitHub Actions runs Java compiler linting, Spotless formatting checks, and JUnit tests on Ubuntu for pushes to `main`, pull requests, and release tags. After the Ubuntu job succeeds, the Windows and macOS jobs run the build and checks. Pushes to `main` also generate Javadoc and publish the Wiki's API Reference. Run the checks locally with `./gradlew :app:check`, apply Java formatting with `./gradlew :app:spotlessApply`, or generate HTML docs with `./gradlew :app:javadoc`. CI uses JDK 25.

To release, change the `version` assignment in `app/build.gradle.kts` to a newer SemVer 2.0.0 version and push the change to `main`. After all platform checks pass, CI compares the version against published GitHub releases, creates a matching tag on the verified commit, and publishes the distribution. Draft releases are excluded from the comparison. If a tag already exists, automatic publication stops rather than moving it.

For a tagged release, `./run release` or `.\run.bat release` can commit the version bump, create the tag, and push both. The helper requires Python 3, an authenticated GitHub CLI, and a local `main` that matches `origin/main` with no staged changes.

Manually pushed release tags must match the Gradle application version and point to a commit already reachable from `main`. If CI already passed on `main` for the exact tagged commit, the release reuses that result. Otherwise, the tag runs verification on all three platforms. Releases include `The-King-in-Yellow.zip`. A version such as `1.2.3-rc.1` publishes a prerelease. If publication fails after the tag is created, inspect the tag and workflow logs before completing the release manually.
