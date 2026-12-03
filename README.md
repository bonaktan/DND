# DND

The [engine guide](docs/02-engine.md) explains the runtime, data structures, and algorithms. See the [asset guide](assets/README.md) for editable game content.

## Build
From the project root:

| Action | Linux | Windows PowerShell |
| --- | --- | --- |
| Build and prepare the app | `./run build` | `.\run.bat build` |
| Release a version | `./run release` | — |
| Run tests | `./run test` | `.\run.bat test` |
| Build and launch the app | `./run` | — |
| Run the built app | `./run run` | `.\run.bat` or `.\run.bat run` |
| Show help | `./run --help` | `.\run.bat --help` |

Use JDK 25 to build and test. The repository launchers apply Spotless formatting before either command. To start an existing build, a Java 25 runtime is sufficient. Point `JAVA_HOME` at the runtime folder or make `java` available on `PATH`. Use `./run` to build and launch on Linux. On Windows, run `build` before launching from a fresh checkout or after changing the source. `-h` also shows help.

On Linux, arguments after `./run run` are passed to the app. On Windows, pass application arguments directly to `app\build\install\app\bin\app.bat`.

## Pre-commit Java formatting

The first build or test through `./run` enables the repository’s pre-commit hook in that clone. The runner preserves a configured hooks path and any installed Git hooks. To enable the hook manually on a clone with no existing hooks, run `git config --local core.hooksPath .githooks`.

The hook runs Spotless on staged Java sources and stages any formatting fixes. If a file needs formatting and also contains unstaged edits, the hook stops the commit and leaves those edits in place. Commits without staged Java changes skip Spotless.

## CI and releases

GitHub Actions runs Java compiler linting, Spotless formatting checks, and JUnit tests on Ubuntu for pushes to `main`, pull requests, and release tags. After the Ubuntu job succeeds, the Windows and macOS jobs run the same checks and build the desktop distribution. Run the checks locally with `./gradlew :app:check` and apply Java formatting with `./gradlew :app:spotlessApply`. CI uses JDK 25.

To release, update only the `version` assignment in `app/build.gradle.kts` to a newer SemVer 2.0.0 version, then run `./run release` on `main` (requires Python 3). The command checks local and remote tags, requires local `main` to match `origin/main` and no staged changes, commits the version with `Bump version number`, and pushes `main` before pushing an annotated matching tag. This ordering lets CI verify that the tagged commit is reachable from remote `main`. Other unstaged files are left out of the commit.

If a push fails after the commit or tag is created, inspect `git status` and `git log` and finish pushing `main` and then the tag manually. CI rejects tags that do not match the Gradle version.

If CI already passed on `main` for the exact tagged commit, the release reuses that result. Otherwise, the tag runs verification on all three platforms. Actions packages and publishes the desktop distribution as `DND.zip` on the GitHub release. A tag such as `1.2.3-rc.1` publishes a prerelease.
