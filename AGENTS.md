# AGENTS.md

## Repository basics

- The King in Yellow is a Java 25 desktop game. Java sources live in `app/src/` and tests in `app/test/`.
- From the repo root, use `./run build` to build and `./run test` to test. See [README.md](README.md) for launch and formatting commands.
- Game content and media live in `assets/`. See [assets/README.md](assets/README.md) for formats and validation.

## Testing

- Test code behavior and invariants. The test suite must pass without the production `assets/` directory.
- Use test-owned configuration, in-memory geometry, and existing fixtures in `app/test/resources/` as inputs. Keep expected results independent of editable content such as map layouts, item names, sprite frame counts, and frame timings.
- Set tuning explicitly when a scenario requires particular values, or derive expectations from the active settings. For example, a camera test should exercise its edge-clamping behavior across padding settings.

## Java documentation

- Give new or changed Java types and methods a one-sentence Javadoc purpose, then explain substantive data structures and algorithms in a `<p>` block with separate `Time:` and `Space:` lines giving average- and worst-case Big-O bounds in terms of the input size. Use inline comments for non-obvious decisions.

## Mandatory media rule

Never generate media under any circumstances, including temporary assets and placeholders. If the task requires media that is missing from the repository, immediately interrupt the turn, ask the user to provide the specific missing media, and wait for it before resuming.
