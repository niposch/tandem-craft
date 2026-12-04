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
    RenderOrch --> Ext["RenderExtension[] (Optional: Distant Horizons, Iris Shaders)"]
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
  - `GameRenderer gameRenderer` (dedicated whole engine per secondary slot—isolated `Camera`, `ItemInHandRenderer`, `LightTexture`, `OverlayTexture`, FOV, zoom, nausea, totem activation, and `PostChain` blur/spectator effects, sharing Primary's compiled shaders for 0ms hot-join)
  - `LevelRenderer levelRenderer` (which in Sodium 0.8 automatically owns an isolated `SodiumWorldRenderer` + `RenderSectionManager`)
  - `Gui gui` (per-player HUD, chat, bossbar, subtitles, actionbar, F3 debug overlay) and `ToastComponent toast` (per-player advancements, recipe unlocks, and virtual mouse notifications so secondary toasts render inside their own viewport)
  - `MouseHandler mouseHandler` (dedicated whole engine per secondary slot—initialized offscreen at `(-1000, -1000)`, never touches OS GLFW cursor APIs, ignores window focus for virtual mouse input; Primary's `MouseHandler` callbacks wrap in Primary's `ViewportOverride` while split-screen is active so OS mouse clicks/hovers align 1:1 in 2P, 3P, and 4P layouts)
  - `Screen screen` (independent inventory, crafting, chest, pause, and Split-Screen Hub screens, auto-resized to each slot's split GUI dimensions)
  - Per-player `Options` & `Minecraft` state: `cameraType` (`F5`), `hideGui` (`F1`), `smoothCamera`, `lastInputType`
  - `ParticleEngine particleEngine` (shared with Primary's reloaded sprite engine)
  - `PlayerKeyState` (isolated `KeyMapping` down/click counts so players never collide on keybinds)
  - `ControlifyPlayerSession` (when bound to a controller via Controlify's multiplayer API)
  - `TextureTarget renderTarget` (offscreen FBO for this player's viewport)
- **`SplitSessionManager`**: Owns the ordered list of active `PlayerSlot`s, current `SplitLayoutMode` (Horizontal, Vertical, Grid 2×2, Primary+Sidebars), and lifecycle transitions (`addSecondaryPlayer`, `removePlayer`, `onPrimaryWorldJoined`, `onPrimaryWorldLeft`).

### 2. Scoped Context Switching (`dev.tandemcraft.context`)
- **`ContextManager`** & **`ContextScope`** (`AutoCloseable`):
  - Enters a `PlayerSlot`'s context via `try (ContextScope scope = ContextManager.push(slot)) { ... }`.
  - Supports nesting (stack-based) and guarantees restoration in `close()` even if a tick or render exception occurs.
  - Captures/restores whole per-player engine instances (`GameRenderer`, `LevelRenderer`, `MouseHandler`, `Gui`) plus per-player `Minecraft`/`Options` fields (`cameraType`, `hideGui`, `smoothCamera`, `lastInputType`, `player`, `level`, `gameMode`, `screen`, `user`, `hitResult`, `missTime`, `rightClickDelay`), swaps `Window` virtual viewport metrics (`width`, `height`, `screenWidth`, `screenHeight`, `guiScaledWidth`, `guiScaledHeight`, `guiScale` with a 260×200 split-pane scale floor), swaps `KeyMapping` states, and activates the slot's `ControlifyPlayerSession` if present.
  - `MinecraftMixin` wraps `Minecraft.tick()` inside `runTick()` so every active player runs vanilla's full `Minecraft.tick()` inside their `ContextManager` scope (skipping only true global singletons such as `SoundManager`, `MusicManager`, `TextureManager`, `KeyboardHandler`, `ParticleEngine`, `ChatListener`, `Tutorial`, and NeoForge global client tick events on secondary slots).
  - `GameRendererMixin` dynamically ensures `GameRenderer.blurEffect` (`PostChain`) targets the active viewport FBO (`slotTarget` in split-screen, main FBO in single-screen) so `PauseScreen` blur passes never rebind the full-window framebuffer or stretch buttons horizontally.
  - `PauseScreenMixin` & `MinecraftMixin.disconnect` intercept secondary disconnects ("Save and Quit") and schedule safe deferred removal of only that secondary slot via `SplitSessionManager.requestRemoveSlot(...)`, keeping Player 1 undisturbed in-world.
  - `PacketUtilsMixin` wraps Netty -> Render thread packet execution in `ContextManager.push(slot, false)` whenever a packet belongs to a secondary slot's `Connection`, `ClientPacketListenerMixin` protects `IntegratedServer.setUUID` and host music, and `ContextManager.saveMinecraftIntoContext` immediately records `mc.player.connection` so `SessionConnector` never drops a newly logged-in slot.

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
   - Lifecycle hooks invoked around every viewport's world render pass (`beforeViewportWorldRender`, `afterViewportWorldRender` inside `try/finally`, `onPlayerLevelChanged`, `onPlayerDisposed`).
   - **`DistantHorizonsExtension`** *(optional, auto-registered when Distant Horizons 3.x is installed; zero hard runtime dependency)*:
     - Uses `DistantHorizonsMixinPlugin` + `tandemcraft-compat.distanthorizons.mixins.json` so zero DH mixins or classes load when DH is absent.
     - Isolates DH's OpenGL offscreen FBOs/textures (`GlDhMetaRenderer` + `DhApiRenderProxy` active texture IDs, `GlDhTaaRenderer` + `GlDhTaaShader` history/matrices, `GlDhSSAORenderer`, `GlDhFogRenderer`, `GlDhFarFadeRenderer`, `GlVanillaFadeRenderer`), `CameraZoom.INSTANCE`, and `ClientApi` camera-speed state (`lastCameraPosForSpeedCheck`, `msSinceLastSpeedCheck`, and `cameraSpeedRollingAverage`, seeded cleanly on secondary first render) per secondary viewport, destroying GPU resources cleanly on slot disposal.
     - Preserves smooth vanilla-to-DH fading across narrow/wide split-screen viewports via `DistantHorizonsRenderUtilMixin`, which supplies the unsplit full-window dimensions (`SplitRenderOrchestrator.fullWindowWidth/Height`) to `RenderUtil.getNearClipPlaneDistanceInBlocks(float)` so split-pane aspect ratios (e.g., 8:9 vertical split or 32:9 horizontal split) never inflate `uStartFadeBlockDistance` past Minecraft's vanilla render distance.
     - Restores forward-Z OpenGL depth clear/test state (`glClearDepth(1.0)`, `glDepthFunc(GL_LEQUAL)`) and resets Minecraft's `BufferUploader` VAO cache at the end of DH's reverse-Z passes (`renderLods`, `renderDeferredLodsForShaders`, `renderFadeOpaque`, `renderFadeTransparent`), complemented by defensive `RenderSystem.clearDepth(1.0)` clears in `SplitRenderOrchestrator` and `SingleWindowSplitOutput` so reverse-Z passes never cause subsequent viewports' Sodium chunks, hands, HUDs, or badges to fail `GL_LEQUAL`.
     - Guards `ClientApi.onClientOnlyConnected`/`onClientOnlyDisconnected` so secondary joins/disconnects never close Primary's DH world, registers secondary `IClientLevelWrapper`s across dimensions, and eliminates all cross-thread `Minecraft.getInstance().player/level` races via immutable render-thread `SlotWorldSnapshot`s.
     - Maintains a dedicated per-slot `ClientLevelModule.ClientRenderState` (`LodQuadTree` + `RenderBufferHandler`, sharing `FullDataSourceProviderV2` with zero duplicate worldgen/DBs) for every secondary slot at all distances while Primary owns `ClientRenderStateRef`, forwards `ClientLevelModule` invalidation/teardown hooks (`OnDataSourceUpdated`, `reloadPos`, `clearRenderCache`, `onGeneratorPlanChanged`, `stopRenderer`, `close`), routes `DhClientServerLevel`/`DhClientLevel.clientTick()` per dimension, and patches `LodRenderSection.isAdjacentPosSameDetailLevel` to query `this.quadTree.getCenterBlockPos()` instead of `MC.getPlayerBlockPos()` so LOD detail never flickers regardless of player distance or viewing direction.
   - Reserved for future **Iris** (`IrisExtension`) without modifying `SplitRenderOrchestrator`.
3. **`RenderOutput`** (`dev.tandemcraft.render.output`):
   - `SingleWindowSplitOutput` *(M1)*: Computes `ViewportRect` layout for 1..4 players, renders each active player into their offscreen `TextureTarget` FBO, then blits all viewports onto the main window framebuffer with crisp divider lines, subtle active-focus/drop-in badges, and zero bleed between viewports.
   - Reserved for `MultiMonitorBlitOutput` *(future)*: Blits secondary FBO textures to shared-context secondary GLFW windows.

### 5. Input Routing & Controlify Bridge (`dev.tandemcraft.input`)
- **`InputDevice`** hierarchy:
  - `KeyboardMouseDevice` (standard GLFW keyboard+mouse, assignable to any single slot—default Slot 0).
  - `ControlifyControllerDevice` (wraps a claimed `ControllerEntity` UID from our Controlify fork).
  - *(Future)* `RawInputKeyboardMouseDevice` (Windows `WM_INPUT` device-ID routed KB+M).
- **`InputRouter`**:
  - Enforces Controlify's two-phase managed multiplayer invariant (`isManagedInWorld()`, active whenever `slots.size() > 1 && mc.level != null`) every tick so Controlify's single-player auto-switcher never runs in-world (even when players are pre-configured on the Title Screen before joining a world).
  - Routes GLFW keyboard/mouse events strictly to the slot owning `KeyboardMouseDevice`, and enforces plain `KeyboardInput` + an explicit `KEYBOARD_MOUSE` Controlify scope (`pushSession(null)`) for KB+M slots.
  - Dispatches controller ticks (`tickSession`) and per-frame hardware polling (`ControlifyBridge.pollFrame()`) + live smooth look & linear virtual mouse cursor movement (`processControllerLook` -> `processSessionLook`, with split-pane `ViewportOverride` enabled whenever the slot has an open `Screen`) symmetrically for **all** controller-bound slots (`P1–P4`) exclusively inside each slot's `ContextManager` scope.
  - Polls unclaimed non-primary Controlify controllers each tick for the **Hold-`START` (1.5s) Drop-In Quick Join** trigger, excluding Player 1's active single-player controller (preventing accidental P2 spawns when switching to a controller or pausing solo), auto-preserving Player 1's controller on Slot 0 if a second player drops in, and exposing live progress to `DropInOverlay`.
- **Per-Frame Controller Polling & 20 TPS Button Latching (Controlify Fork)**:
  - `Driver.pollFrame` / `ControllerManager.pollFrame` (`SDL_UpdateGamepads()`, `XInputBridgeClient` 250 Hz snapshot, GLFW) polls hardware every render frame into `InputComponent.liveStateNow()`, `Touchpads.Touchpad.framePrimaryDelta()` / `frameTwoFingerDelta()` (with residual micro-deadzone filtering), `GyroComponent.setFrameState()`, and `CapSenseComponent`.
  - Continuous camera look (`InGameInputHandler.processPlayerLook`) and virtual mouse cursor + scroll (`VirtualMouseHandler.updateMouse`) consume live per-frame stick, gyro, and trackpad deltas directly with zero 50ms tick-stepping or exponential lerp lag.
  - Digital button and trigger (`LT`/`RT`) presses observed on intermediate render frames are latched in `InputComponent` and merged into the next 20 TPS `pushState()` only when the input was not already held on the prior tick—eliminating dropped sub-50ms taps while keeping `justPressed()` / `justReleased()` / `KeyMapping` emulation strictly synchronized to Minecraft's 20 TPS tick with zero added release latency.
- **NeoForge Custom Payload Context Isolation (`ClientPayloadContextMixin`)**:
  - Wraps NeoForge `ClientPayloadContext.enqueueWork(...)` tasks for secondary connections inside `ContextManager.push(slot, false)`, ensuring `ClientboundCustomSetTimePayload` (world day/night time sync), chunk auxiliary lighting, data attachments, and modded NeoForge payloads apply to the owning player's `ClientLevel`/`LocalPlayer`.
- **Mixed Steam + Xbox Controller Support (Controlify Fork)**:
  - On Windows standalone launches, Controlify's `SteamHelper` initializes `SteamAPI_InitFlat(480)` in-process so Steam recognizes Minecraft's foreground window PID and suppresses Desktop Mode (mouse/keyboard emulation) on Steam Controllers. Whenever Spacewar (`480`) initializes in-process on Windows, Controlify launches a tiny unhooked `XInputBridgeMain` subprocess (with Steam env vars stripped) and exposes hidden Xbox/XInput slots via `XInputBridgeDriver` (with rumble and hot-plugging) only when in-process `XInputGetState` is hidden by `gameoverlayrenderer64.dll`.
  - When launched through Steam with Steam Input enabled, Controlify preserves `SDL_GAMECONTROLLER_ALLOW_STEAM_VIRTUAL_GAMEPAD` for Xbox/generic controllers while opening Steam Controllers natively via HIDAPI and deduplicating redundant Steam Virtual Gamepads in `SDLControllerManager`.

### 6. Split-Screen Audio (`dev.tandemcraft.audio`)
- **`SplitAudioEngine` & `SoundEngineMixin`**:
  - **Deduplication:** Suppresses duplicate one-shot positional world sounds received by multiple local clients within a 75ms window (keyed by `(location, source, quantizedPos)`) as well as duplicate active/queued looping, ticking, and ambient/music/weather sounds—preventing OpenAL's 247-voice pool from overflowing in 2–4 player worlds while preserving distinct UI sounds.
  - **Closest-Player Spatial Remapping:** OpenAL supports a single listener per audio context; before a positional sound is played or ticked, `SoundEngineMixin` remaps its coordinate so its offset from the live OpenAL listener matches its offset from the **closest active local player** in the same dimension.

### 7. UX & Drop-In / Drop-Out (`dev.tandemcraft.ui`)
- **Split-Screen Hub (`SplitScreenHubScreen`)**:
  - Accessible from the **Title Screen**, **Pause Menu**, or via a configurable hotkey (`F8` default).
  - Displays all active player cards (Slot 1–4): avatar/name, editable offline username, assigned input device selector (KB+M or any connected Controlify controller), connection status badge, and Remove/Disconnect button.
  - Layout switcher (Vertical Split / Horizontal Split / 2×2 Grid / Auto) + per-viewport GUI scale override + smart-pause toggle.
  - One-click **"Add Player"** button (works both before entering a world and live in-world!).
- **Drop-In Quick Join Progress Pill & Toast (`DropInOverlay`, `SplitScreenToast`)**:
  - Holding `START` for 1.5s on an unclaimed non-primary controller displays a sleek centered bottom progress pill (after a 0.25s delay so brief taps never flash the HUD) in both 1-player mode (`RenderGuiEvent.Post` / `ScreenEvent.Render.Post`) and composite split-screen (`SplitRenderOrchestrator`), then hot-joins the new player with a toast notification. Can be toggled (`Drop-In: Hold Start` / `Drop-In: Off`) directly from the Split-Screen Hub.
- **Smart Pause**:
  - In singleplayer with 2+ local players, one player opening `PauseScreen` or a container does **not** freeze the `IntegratedServer` or `DeltaTracker` interpolation (`MinecraftMixin` intercepts `IntegratedServer.isPublished()` inside `runTick()`)—the world pauses only when *every* active local player is on a pause screen (configurable).
- **Controlify Primary KB+M & Menu Navigation**:
  - Controlify's multiplayer isolation engages only while split-screen is active in-world (`SplitSessionManager.syncControlifyMultiplayerState`), keeping controllers usable on the Title Screen even after assigning them to secondary slots. In-world, when Player 1 uses `KeyboardMouse`, Controlify locks Primary to `KEYBOARD_MOUSE` mode (`setPrimaryUsesKeyboardMouse(true)`) so controller glyphs never appear on the non-controller player.

### 8. Non-Disruptive Automated Integration Testing (`dev.tandemcraft.testing`)
- **`IntegrationTestMode` & `IntegrationTestRunner`**:
  - Activated exclusively by `-Dtandemcraft.integrationTest=true` via `:1.21.1-neoforge:runIntegrationTest` (isolated `run-test/`, without Distant Horizons) and `:1.21.1-neoforge:runIntegrationTestDH` (isolated `run-test-dh/`, with Distant Horizons 3.3.3).
  - Disables NeoForge's early splash window (`earlyWindowControl = false`), creates a hidden unfocused GLFW window (`GLFW_VISIBLE = GLFW_FALSE`, `GLFW_FOCUSED = GLFW_FALSE`, `GLFW_FOCUS_ON_SHOW = GLFW_FALSE`), mutes audio (`soundCategory_master:0.0`), and disables OS cursor grabbing so full OpenGL 4.6 + Sodium 0.8 + Controlify (+ optional Distant Horizons 3.3.3) tests run in the background without disrupting the user's desktop.
  - Drives virtual Controlify controllers (`ControlifyMultiplayerApi.registerVirtualController` / `pushVirtualControllerState` / `pushVirtualControllerFrameState`) through 22 core scenarios (+ scenarios `13`, `13b`, and `13c` when Distant Horizons is loaded) covering Sodium 0.8 dual renderers, hot-join/hot-leave, Hold-`START` drop-in protection & HUD progress (`11b`), Title-Screen pre-configuration -> world join isolation, 3-player cross-controller and Pause/B isolation, world-time sync across all players, sound deduplication & spatial remapping, split viewport auto-resizing and PauseScreen blur FBO integrity, Smart Pause, controller Pause/Inventory open/close + button clicking, mouse cursor/toast/KB+M primary isolation, live per-frame virtual cursor movement and between-tick button press latching, FOV/hand/key/F5/F1/smoothCamera isolation, independent movement/look/jump/attack, 3-player layout cycling, real mouse clicks on P1's Pause menu, secondary Save & Quit removal, Distant Horizons per-viewport FBO/TAA isolation + secondary disconnect survival, automated PNG frame capture (`SplitRenderOrchestrator.requestFrameCapture`) + `NativeImage` pixel-level visual regression assertions (`test02_2p_flat.png`, `dh_3p_flat.png`, `dh_normal_2p.png`), and 400-block-apart facing-each-other per-slot quadtree center & temporal LOD stability verification (`dh_far_facing_t1.png` / `dh_far_facing_t2.png`, with `-PdhVisualOnly=true` available for fast visual iteration).

---

## Multi-Loader & Multi-Version Strategy

Tandem Craft uses **Stonecutter + Modstitch** (`versions/versions.json`):
- Loader-agnostic core logic lives in `dev.tandemcraft.*`.
- Thin loader hooks live behind `PlatformBridge` (`NeoForge` in M1; `Fabric` added later).
- Mixins in `dev.tandemcraft.mixin.*` are kept minimal and delegate directly to Java services so MC version upgrades (`1.21.1 -> 1.21.4 -> 1.21.11+`) only adjust thin adapter hooks.
