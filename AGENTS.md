# AGENTS.md — Tandem Craft Agent Guidelines

> **Ownership Model:** Autonomous agents own this codebase. Human decisions set direction and constraints; agents own architecture refinement, implementation, testing, documentation, and refactoring within those constraints.

---

## Mandatory Documentation Rules

1. **Keep docs synchronized with code on every meaningful change:**
   - `docs/architecture.md` — update whenever subsystems, interfaces, mixin targets, or rendering/input/networking flows change.
   - `docs/decisions.md` — append a new decision entry for every non-trivial technical or product choice.
   - `docs/milestone-1.md` (and subsequent milestone docs) — keep task statuses accurate as work lands.
   - `README.md` — keep setup, build, and developer workflow instructions current.
2. **Strict Attribution of Decisions:**
   Every decision in `docs/decisions.md` MUST be explicitly tagged with its origin:
   - **`[User Decision]`** — Explicit requirement, scope choice, or preference stated by the human user. **Never override, weaken, or silently reverse a `[User Decision]` without asking the user first.**
   - **`[Agent Decision]`** — Autonomous engineering, library, API, or architectural choice made by an agent to satisfy user goals. Future agents MAY revise an `[Agent Decision]` if better evidence emerges, provided they supersede it cleanly in `docs/decisions.md` with rationale.
3. **Commit Hygiene:**
   - Make small, logical, atomic commits (e.g., `docs: ...`, `build: ...`, `feat(context): ...`, `feat(render): ...`, `feat(input): ...`, `feat(ux): ...`).
   - Do not commit build artifacts, `.gradle/`, `run/`, `run-test/`, IDE caches, or local secrets.
4. **Automated Verification First:**
   - Always run both unit tests (`.\gradlew.bat :1.21.1-neoforge:build`) and the non-disruptive hidden-window in-Minecraft integration test suite (`.\gradlew.bat :1.21.1-neoforge:runIntegrationTest`) after making gameplay, context, rendering, networking, or input changes, and expand `IntegrationTestRunner` with regression coverage whenever fixing a bug.

---

## Project Layout & Tooling

- **Multi-version / Multi-loader:** Managed by **Stonecutter** + **Modstitch** (matching the sibling Controlify fork).
  - Active version pointer: `versions/current` (currently `1.21.1-neoforge`).
  - Version list: `versions/versions.json`.
  - Per-version properties: `versions/<version>/gradle.properties`.
- **Sibling Dependency (`Controlify` fork):**
  - Located at `../Controlify`.
  - Tandem Craft consumes Controlify's multiplayer API via `mavenLocal()`.
  - Gradle requires **JDK 25** to run Modstitch `0.8.4` (Minecraft compilation uses JDK 21 toolchain automatically).
  - Whenever modifying the Controlify multiplayer API in `../Controlify`, commit your changes in Controlify first, then republish the single `1.21.1-neoforge` target and restore the Stonecutter VCS tree:
    ```powershell
    $env:JAVA_HOME = "C:\Program Files\Java\jdk-25.0.2"
    $env:CI_SINGLE_BUILD = "1.21.1-neoforge:1.21.1"
    [System.IO.File]::WriteAllText("$PWD\versions\current", "1.21.1-neoforge")
    .\gradlew.bat "Refresh active project"
    .\gradlew.bat :1.21.1-neoforge:publishToMavenLocal
    git checkout -- .
    ```
- **Target Runtime (Milestone 1):**
  - Minecraft `1.21.1`, NeoForge `21.1.x`
  - Sodium `0.8.13+mc1.21.1` (NeoForge)
  - Controlify `3.0.2+lts-sc2+1.21.1-neoforge` (local fork with `ControlifyMultiplayerApi`)

---

## Architectural Invariants

Agents modifying this codebase MUST preserve these core invariants:

1. **Pluggable Renderers:** Rendering integrations (`SodiumRendererBackend`, future `VanillaRendererBackend`, `DistantHorizonsExtension`, `IrisExtension`) MUST sit behind `dev.tandemcraft.render.backend` interfaces rather than scattering renderer-specific checks across core viewport/context logic.
2. **Pluggable Render Output:** Viewport compositing MUST go through `RenderOutput` (`SingleWindowSplitOutput` in M1; future `MultiMonitorBlitOutput`) so multi-monitor support never requires rewriting world rendering.
3. **Pluggable Input Sources:** Gameplay and UI MUST consume player-scoped inputs through `InputRouter` / `InputDevice` (Controlify controllers & KB+M in M1; future Win32 Raw Input multi-KB/M) rather than assuming global `Minecraft.getInstance()` input state.
4. **Scoped Context Swapping:** Always enter/exit a `PlayerContext` via try-with-resources (`try (var scope = ContextManager.push(player)) { ... }`) so exceptions never leave `Minecraft.getInstance()` pointing at a secondary player.
5. **Clean Isolation of Mixins:** Keep mixin classes thin—delegate all logic to plain Java services in `dev.tandemcraft.*` to minimize version-porting friction across future Stonecutter targets.
