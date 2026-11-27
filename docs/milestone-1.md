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
- [x] **Build & Unit Verification**
  - [x] Controlify fork compiles & publishes `:1.21.1-neoforge:publishToMavenLocal`
  - [x] Tandem Craft compiles cleanly (`:1.21.1-neoforge:build`) with Sodium 0.8.13 + Controlify
  - [x] Unit tests (`SplitLayoutModeTest`, `ViewportOverrideTest`) pass
- [ ] **In-Game Runtime QA (Next Step)**
  - [ ] Launch `:1.21.1-neoforge:runClient` and test 2P hot-join in singleplayer + offline server
  - [ ] Verify Sodium 0.8 chunk loading, occlusion culling, and controller virtual mouse across both viewports

## Explicitly Deferred to Future Milestones
- **Milestone 2:** Distant Horizons `RenderExtension`, Microsoft OAuth2 multi-account `AccountProvider`, Vanilla renderer polish.
- **Milestone 3:** Windows Raw Input (`WM_INPUT`) multi-keyboard & multi-mouse `InputDevice`, `MultiMonitorBlitOutput` secondary GLFW windows.
- **Milestone 4:** Heavy modpack compatibility pass (Create/Flywheel, Xaero, Jade, EMI/JEI), Fabric target & newer MC versions.
