# Milestone 1 (MVP) — Scope & Implementation Status

**Target:** Playable 2–4 player split-screen in **NeoForge 1.21.1** with **Sodium 0.8.13** and **Controlify (fork)**, supporting Singleplayer + Offline Multiplayer servers, smooth drop-in/drop-out UX, and pluggable renderer/output/input boundaries.

## Checklist

- [x] **Project & Governance Setup**
  - [x] `AGENTS.md`, `README.md`, `docs/architecture.md`, `docs/decisions.md`, `docs/milestone-1.md`
  - [ ] Git repository initialized with clean commit history
  - [ ] Stonecutter + Modstitch Gradle project (`1.21.1-neoforge`)
- [ ] **Controlify Fork Multiplayer API (`../Controlify`)**
  - [ ] `ControlifyMultiplayerApi` & `ControlifyPlayerSession`
  - [ ] Controller claiming / unclaimed controller polling (preventing controller stealing)
  - [ ] Controller-only movement mode (no shared `KeyboardInput` bleed to secondary players)
  - [ ] Publish `:1.21.1-neoforge:publishToMavenLocal`
- [ ] **Core Player Lifecycle & Context Switching**
  - [ ] `PlayerSlot`, `PlayerContext`, `SplitSessionManager`
  - [ ] `ContextManager` + `ContextScope` (stack-safe singleton swap + `Minecraft`/`Window` accessors)
  - [ ] Isolated `PlayerKeyState` (`KeyMapping` state swap)
  - [ ] Smart Pause logic (no server freeze unless all players pause)
- [ ] **Networking & Accounts**
  - [ ] `AccountProvider` / `OfflineAccountSession`
  - [ ] `IntegratedServer` local Netty address capture + in-memory secondary joins
  - [ ] Offline multiplayer server secondary TCP connections
  - [ ] Mid-world hot-join & clean disconnect
- [ ] **Pluggable Rendering & Sodium 0.8 Backend**
  - [ ] `RendererBackend`, `RenderExtension`, `RenderOutput` abstractions
  - [ ] `SodiumRendererBackend` (per-player `LevelRenderer` / `SodiumWorldRenderer` lifecycle & reload propagation)
  - [ ] Per-player offscreen `TextureTarget` FBO rendering + per-viewport `Window` scaling
  - [ ] `SingleWindowSplitOutput` compositor (Vertical / Horizontal / 2×2 Grid + clean dividers)
- [ ] **Input Routing & Audio**
  - [ ] `InputDevice` / `InputRouter` (1× KB+M + N× Controlify controllers)
  - [ ] Drop-in controller `START` listener
  - [ ] `SplitAudioEngine` (closest-player OpenAL spatial remapping)
- [ ] **UX & Screens**
  - [ ] `SplitScreenHubScreen` (Title Screen button, Pause Menu button, `F8` hotkey)
  - [ ] Add/remove players, edit names, assign devices, switch split layouts
  - [ ] Drop-in toast & HUD slot indicators
- [ ] **Verification**
  - [ ] Controlify fork compiles & publishes `:1.21.1-neoforge:publishToMavenLocal`
  - [ ] Tandem Craft compiles cleanly (`:1.21.1-neoforge:build`) with zero warnings/errors
  - [ ] Unit tests for layout math, context stack nesting, and key/session state isolation pass

## Explicitly Deferred to Future Milestones
- **Milestone 2:** Distant Horizons `RenderExtension`, Microsoft OAuth2 multi-account `AccountProvider`, Vanilla renderer polish.
- **Milestone 3:** Windows Raw Input (`WM_INPUT`) multi-keyboard & multi-mouse `InputDevice`, `MultiMonitorBlitOutput` secondary GLFW windows.
- **Milestone 4:** Heavy modpack compatibility pass (Create/Flywheel, Xaero, Jade, EMI/JEI), Fabric target & newer MC versions.
