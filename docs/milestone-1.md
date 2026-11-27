# Milestone 1 (MVP) — Scope & Implementation Status

**Target:** Playable 2–4 player split-screen in **NeoForge 1.21.1** with **Sodium 0.8.13** and **Controlify (fork)**, supporting Singleplayer + Offline Multiplayer servers, smooth drop-in/drop-out UX, and pluggable renderer/output/input boundaries.

## Checklist

- [x] **Project & Governance Setup**
  - [x] `AGENTS.md`, `README.md`, `docs/architecture.md`, `docs/decisions.md`, `docs/milestone-1.md`
  - [x] Git repository initialized with clean commit history
  - [x] Stonecutter + Modstitch Gradle project (`1.21.1-neoforge`)
- [x] **Controlify Fork Multiplayer API (`../Controlify`)**
  - [x] `ControlifyMultiplayerApi` & `ControlifyPlayerSession`
  - [x] Controller claiming / unclaimed controller polling (preventing controller stealing)
  - [x] Controller-only movement mode (no shared `KeyboardInput` bleed to secondary players)
  - [x] Publish `:1.21.1-neoforge:publishToMavenLocal`
- [x] **Core Player Lifecycle & Context Switching**
  - [x] `PlayerSlot`, `PlayerContext`, `SplitSessionManager`
  - [x] `ContextManager` + `ContextScope` (stack-safe singleton swap + `Minecraft`/`Window` accessors)
  - [x] Isolated `PlayerKeyState` (`KeyMapping` state swap)
  - [x] Smart Pause logic (no server freeze unless all players pause)
- [x] **Networking & Accounts**
  - [x] `AccountProvider` / `OfflineAccountSession`
  - [x] `IntegratedServer` local Netty address capture + in-memory secondary joins
  - [x] Offline multiplayer server secondary TCP connections
  - [x] Mid-world hot-join & clean disconnect
- [x] **Pluggable Rendering & Sodium 0.8 Backend**
  - [x] `RendererBackend`, `RenderExtension`, `RenderOutput` abstractions
  - [x] `SodiumRendererBackend` (per-player `LevelRenderer` / `SodiumWorldRenderer` lifecycle & reload propagation)
  - [x] Per-player offscreen `TextureTarget` FBO rendering + per-viewport `Window` scaling
  - [x] `SingleWindowSplitOutput` compositor (Vertical / Horizontal / 2×2 Grid + clean dividers)
- [x] **Input Routing & Audio**
  - [x] `InputDevice` / `InputRouter` (1× KB+M + N× Controlify controllers)
  - [x] Drop-in controller `START` listener
  - [x] `SplitAudioEngine` (closest-player OpenAL spatial remapping)
- [x] **UX & Screens**
  - [x] `SplitScreenHubScreen` (Title Screen button, Pause Menu button, `F8` hotkey, `F9` layout cycle)
  - [x] Add/remove players, edit names, assign devices, switch split layouts
  - [x] Drop-in toast & HUD slot indicators
- [x] **Build, Unit & Automated In-Minecraft Integration Verification**
  - [x] Controlify fork compiles & publishes `:1.21.1-neoforge:publishToMavenLocal`
  - [x] Tandem Craft compiles cleanly (`:1.21.1-neoforge:build`) with Sodium 0.8.13 + Controlify
  - [x] Unit tests (`SplitLayoutModeTest`, `ViewportOverrideTest`) pass
  - [x] Non-disruptive in-Minecraft integration suite (`:1.21.1-neoforge:runIntegrationTest`) — **16/16 passing**:
    - Sodium 0.8 dual `SodiumWorldRenderer` isolation & clean GPU buffer disposal
    - Whole-engine per-player `GameRenderer`, `MouseHandler`, `LevelRenderer`, `Gui` & real vanilla `Minecraft.tick()` per slot
    - Mid-world 2P and 3P hot-join, layout cycling (`AUTO`/`VERTICAL`/`HORIZONTAL`/`GRID_2X2`), and hot-leave
    - Split viewport auto-resizing & `PauseScreen` `PostChain` blur/viewport integrity (zero 2× horizontal stretching)
    - Smart Pause (server keeps ticking while only P2 is paused; pauses when all pause)
    - P2 controller `PauseScreen` open/close (`Start`/`B`) + button click (`A`) & `InventoryScreen` open/virtual-mouse/close (`Y`/`B`)
    - P1 OS mouse cursor & grab isolation while P2 opens/uses InventoryScreen
    - F5 perspective (`cameraType`), F1 HUD visibility (`hideGui`), smooth camera, FOV, hand swing, key state, movement, look, jump, and attack (`RT`) isolation between P1 and P2
    - Secondary player "Save and Quit / Disconnect" cleanly drops only that player while P1 remains in-world
    - `SplitScreenHubScreen` live rendering during active split-screen
- [ ] **Remaining Live Polish / QA**
  - [ ] External offline-mode multiplayer server live test (2P TCP connection to dedicated server)

## Explicitly Deferred to Future Milestones
- **Milestone 2:** Distant Horizons `RenderExtension`, Microsoft OAuth2 multi-account `AccountProvider`, Vanilla renderer polish.
- **Milestone 3:** Windows Raw Input (`WM_INPUT`) multi-keyboard & multi-mouse `InputDevice`, `MultiMonitorBlitOutput` secondary GLFW windows.
- **Milestone 4:** Heavy modpack compatibility pass (Create/Flywheel, Xaero, Jade, EMI/JEI), Fabric target & newer MC versions.
