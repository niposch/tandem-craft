# Tandem Craft — Architecture

## High-Level Overview

Tandem Craft runs 2 to 4 simultaneous local players inside a **single JVM / single Minecraft client process** using a **Scoped Context-Switching Architecture** paired with **pluggable rendering, output, input, and account subsystems**.

```mermaid
flowchart TD
    Hub["Split-Screen Hub & Drop-In Listener (UX)"] --> Manager["SplitSessionManager (PlayerSlots 1..4)"]
    Manager --> Context["ContextManager / ContextScope (Minecraft Singleton Swap)"]
    Manager --> Net["SessionConnector (IntegratedServer Local & TCP Offline/Online)"]
    Manager --> Input["InputRouter (KB+M + Controlify API + Future RawInput)"]
    Manager --> Audio["SplitAudioEngine (Min-Distance OpenAL Attenuation)"]

    Context --> RenderOrch["SplitRenderOrchestrator"]
    RenderOrch --> Backend["RendererBackend (Sodium 0.8 Primary / Vanilla Fallback)"]
    RenderOrch --> Ext["RenderExtension[] (Future: Distant Horizons, Iris)"]
    RenderOrch --> FBO["Per-Player TextureTarget (Offscreen FBO)"]
    FBO --> Output["RenderOutput (SingleWindowSplitOutput / Future: MultiMonitor)"]
```

---

## Core Subsystems

### 1. Player Lifecycle & Sessions (`dev.tandemcraft.session`)
- **`PlayerSlot`**: Represents a local player seat (`slotIndex` 0..3, `slotId`, profile name, offline/online `AccountSession`, assigned `InputDevice`, `ViewportRect`, `PlayerContext`, connection state).
  - **Slot 0 (Primary):** Bound to Minecraft's native primary player when a world is loaded.
  - **Slots 1..3 (Secondary):** Can be added or removed dynamically **at any time**—from the Title Screen before joining, or **hot-joined mid-world** without reloading!
- **`PlayerContext`**: Holds every piece of per-player Minecraft client state that is normally stored on the `Minecraft` singleton:
  - `LocalPlayer player`
  - `ClientLevel level`
  - `MultiPlayerGameMode gameMode`
  - `Entity cameraEntity`
  - `HitResult hitResult` + `Entity crosshairPickEntity`
  - `ClientPacketListener` / `Connection` (plus pending handshake/login `Connection` while connecting)
  - `LevelRenderer levelRenderer` (which in Sodium 0.8 automatically owns an isolated `SodiumWorldRenderer` + `RenderSectionManager`)
  - `Camera mainCamera`, per-slot `ItemInHandRenderer`, and `GameRenderer` per-player FOV / darken / confusion / totem-activation state
  - `Gui gui` (per-player HUD, chat, bossbar, subtitles, actionbar)
  - `Screen screen` (independent inventory, crafting, chest, pause, and Split-Screen Hub screens, auto-resized to each slot's split GUI dimensions)
  - `MouseHandler` state (`mouseX`, `mouseY`, `mouseGrabbed`, `accumulatedDX`, `accumulatedDY` — defaulted offscreen at `(-1000, -1000)` for controller-only secondary slots so Player 1's captured OS cursor never highlights secondary inventory slots)
  - `ParticleEngine particleEngine` (shared with Primary's reloaded sprite engine)
  - `PlayerKeyState` (isolated `KeyMapping` down/click counts so players never collide on keybinds)
  - `ControlifyPlayerSession` (when bound to a controller via Controlify's multiplayer API)
  - `TextureTarget renderTarget` (offscreen FBO for this player's viewport)
- **`SplitSessionManager`**: Owns the ordered list of active `PlayerSlot`s, current `SplitLayoutMode` (Horizontal, Vertical, Grid 2×2, Primary+Sidebars), and lifecycle transitions (`addSecondaryPlayer`, `removePlayer`, `onPrimaryWorldJoined`, `onPrimaryWorldLeft`).

### 2. Scoped Context Switching (`dev.tandemcraft.context`)
- **`ContextManager`** & **`ContextScope`** (`AutoCloseable`):
  - Enters a `PlayerSlot`'s context via `try (ContextScope scope = ContextManager.push(slot)) { ... }`.
  - Supports nesting (stack-based) and guarantees restoration in `close()` even if a tick or render exception occurs.
  - Captures/restores all per-player fields on `Minecraft`, `GameRenderer`, and `MouseHandler` (via thin Mixin accessors), swaps `Window` virtual viewport metrics (`width`, `height`, `screenWidth`, `screenHeight`, `guiScaledWidth`, `guiScaledHeight`, `guiScale` with a 260×200 split-pane scale floor), swaps `KeyMapping` states, and activates the slot's `ControlifyPlayerSession` if present.
  - `PacketUtilsMixin` wraps Netty -> Render thread packet execution in `ContextManager.push(slot, false)` whenever a packet belongs to a secondary slot's `Connection`, and `ContextManager.saveMinecraftIntoContext` immediately records `mc.player.connection` so `SessionConnector` never drops a newly logged-in slot.

### 3. Networking & Accounts (`dev.tandemcraft.network`)
- **`AccountProvider` / `AccountSession`**:
  - M1 implements `OfflineAccountSession` (deterministic offline UUID `UUIDUtil.createOfflinePlayerUUID(name)` + username).
  - Cleanly extensible for M2 `MicrosoftAccountProvider` (OAuth2 Device Code -> XBL -> XSTS -> MC `User` + `MinecraftSessionService` + `ProfileKeyPairManager`).
- **`SessionConnector`**:
  - **Singleplayer (`IntegratedServer`):** Uses `Connection.connectToLocalServer(integratedServerLocalAddress)` (captured from `ServerConnectionListener` when the integrated server starts its local channel). The integrated server natively handles each secondary player's entity, chunk tickets, dimension changes, inventory, and `playerdata/<uuid>.dat` persistence—no LAN opening required!
  - **Offline Multiplayer Servers:** Opens a fresh Netty TCP `Connection.connectToServer(address, useNativeTransport, null)` using the same target `ServerAddress` / `ServerData` as Player 1, driving a dedicated `ClientHandshakePacketListenerImpl` -> `ClientLoginPacketListenerImpl` -> `ClientPacketListener` inside that slot's `ContextScope`.
  - **Auto-Join & Hot-Join:** Players queued before entering a world auto-connect as soon as Player 1 finishes joining; players added mid-world connect immediately in the background while Player 1 keeps playing.

### 4. Pluggable Rendering & Output (`dev.tandemcraft.render`)
Designed around three clean extension points:

1. **`RendererBackend`** (`dev.tandemcraft.render.backend`):
   - `SodiumRendererBackend` *(M1 primary, auto-selected when Sodium is loaded)*:
     - Verified against **Sodium 0.8.13**: `SodiumWorldRenderer` is stored per `LevelRenderer` (`LevelRendererExtension.sodium$getWorldRenderer()`) and `ChunkTracker` is stored per `ClientLevel`.
     - Initializes/attaches per-player `LevelRenderer` cleanly, propagates render distance / graphics option reloads across all active `SodiumWorldRenderer`s, and cleanly destroys GPU chunk buffers (`SodiumWorldRenderer.setLevel(null)`) when a secondary player disconnects.
   - `VanillaRendererBackend` *(minimal fallback stub in M1, full polish deferred)*.
2. **`RenderExtension`** (`dev.tandemcraft.render.extension`):
   - Lifecycle hooks invoked around every viewport's world render pass (`beforeViewportRender`, `afterViewportRender`, `onPlayerLevelChanged`, `onPlayerRemoved`).
   - Reserved for **Distant Horizons** (`DistantHorizonsExtension`) and **Iris** (`IrisExtension`) without modifying `SplitRenderOrchestrator`.
3. **`RenderOutput`** (`dev.tandemcraft.render.output`):
   - `SingleWindowSplitOutput` *(M1)*: Computes `ViewportRect` layout for 1..4 players, renders each active player into their offscreen `TextureTarget` FBO, then blits all viewports onto the main window framebuffer with crisp divider lines, subtle active-focus/drop-in badges, and zero bleed between viewports.
   - Reserved for `MultiMonitorBlitOutput` *(future)*: Blits secondary FBO textures to shared-context secondary GLFW windows.

### 5. Input Routing & Controlify Bridge (`dev.tandemcraft.input`)
- **`InputDevice`** hierarchy:
  - `KeyboardMouseDevice` (standard GLFW keyboard+mouse, assignable to any single slot—default Slot 0).
  - `ControlifyControllerDevice` (wraps a claimed `ControllerEntity` UID from our Controlify fork).
  - *(Future)* `RawInputKeyboardMouseDevice` (Windows `WM_INPUT` device-ID routed KB+M).
- **`InputRouter`**:
  - Ensures Slot 0's GLFW keyboard/mouse events only apply to the slot that owns `KeyboardMouseDevice`.
  - Prevents secondary controller-only players from receiving Slot 0's `KeyboardInput` WASD movement.
  - Polls unclaimed Controlify controllers each tick for the **Drop-In Quick Join** trigger (e.g., pressing `START` / `+` / `Options` while in-world).

### 6. Split-Screen Audio (`dev.tandemcraft.audio`)
- **`SplitAudioEngine`**:
  - OpenAL supports a single listener per audio context.
  - Before a sound is played or its spatial position updated, Tandem Craft computes distances to all active local players in the same dimension and remaps the sound's effective listener-relative position to match the **closest local player** (classic console split-screen technique).

### 7. UX & Drop-In / Drop-Out (`dev.tandemcraft.ui`)
- **Split-Screen Hub (`SplitScreenHubScreen`)**:
  - Accessible from the **Title Screen**, **Pause Menu**, or via a configurable hotkey (`F8` default).
  - Displays all active player cards (Slot 1–4): avatar/name, editable offline username, assigned input device selector (KB+M or any connected Controlify controller), connection status badge, and Remove/Disconnect button.
  - Layout switcher (Vertical Split / Horizontal Split / 2×2 Grid / Auto) + per-viewport GUI scale override + smart-pause toggle.
  - One-click **"Add Player"** button (works both before entering a world and live in-world!).
- **Drop-In Quick Join Toast & Banner**:
  - When an unassigned controller is connected in-world, pressing `START` immediately adds a new player slot bound to that controller and connects them into the current singleplayer or offline server world, with a clean toast notification.
- **Smart Pause**:
  - In singleplayer with 2+ local players, one player opening `PauseScreen` or a container does **not** freeze the `IntegratedServer`—the world pauses only when *every* active local player is on a pause screen (configurable).

### 8. Non-Disruptive Automated Integration Testing (`dev.tandemcraft.testing`)
- **`IntegrationTestMode` & `IntegrationTestRunner`**:
  - Activated exclusively by `-Dtandemcraft.integrationTest=true` via the `:1.21.1-neoforge:runIntegrationTest` Gradle task in an isolated `run-test/` game directory.
  - Disables NeoForge's early splash window (`earlyWindowControl = false`), creates a hidden unfocused GLFW window (`GLFW_VISIBLE = GLFW_FALSE`, `GLFW_FOCUSED = GLFW_FALSE`, `GLFW_FOCUS_ON_SHOW = GLFW_FALSE`), mutes audio (`soundCategory_master:0.0`), and disables OS cursor grabbing so full OpenGL 4.6 + Sodium 0.8 + Controlify tests run in the background without disrupting the user's desktop.
  - Drives virtual Controlify controllers (`ControlifyMultiplayerApi.registerVirtualController` / `pushVirtualControllerState`) through 14 end-to-end scenarios covering Sodium 0.8 dual renderers, hot-join/hot-leave, split viewport auto-resizing, Smart Pause, controller Pause/Inventory open/close + button clicking, mouse cursor & grab isolation, FOV/hand/key isolation, independent movement/look/jump/attack, 3-player layout cycling, and `SplitScreenHubScreen`.

---

## Multi-Loader & Multi-Version Strategy

Tandem Craft uses **Stonecutter + Modstitch** (`versions/versions.json`):
- Loader-agnostic core logic lives in `dev.tandemcraft.*`.
- Thin loader hooks live behind `PlatformBridge` (`NeoForge` in M1; `Fabric` added later).
- Mixins in `dev.tandemcraft.mixin.*` are kept minimal and delegate directly to Java services so MC version upgrades (`1.21.1 -> 1.21.4 -> 1.21.11+`) only adjust thin adapter hooks.
