# Decision Log

Every significant product, scope, and architectural decision in **Tandem Craft** is recorded here with clear attribution:

- **`[User Decision]`** — Decided by the human project owner. Agents must honor these and never silently override them.
- **`[Agent Decision]`** — Decided autonomously by an agent within user constraints. Agents may revise or supersede these as the codebase evolves, recording the update here.

---

## D-001 — Greenfield Single-JVM Mod (Do Not Fork Couchcraft)
- **Origin:** `[User Decision]`
- **Date:** 2026-11-27
- **Decision:** Build Tandem Craft as a greenfield codebase rather than forking `zortos293/Couchcraft`.
- **Rationale:** Couchcraft targets Fabric on MC 26.3 with native SDL3 and is early-stage; starting clean allows purposeful NeoForge-first architecture, pluggable renderers, and long-term ownership.

## D-002 — NeoForge 1.21.1 First, Fabric & Cross-Version Later
- **Origin:** `[User Decision]`
- **Date:** 2026-11-27
- **Decision:** Target **NeoForge 1.21.1** first (matching the user's active modpacks), while setting up multi-loader/multi-version tooling (**Stonecutter + Modstitch**) from Day 1 so Fabric and future/past MC versions can be added cleanly later.

## D-003 — Sodium 0.8 as Primary M1 Renderer (Pluggable Architecture)
- **Origin:** `[User Decision]`
- **Date:** 2026-11-27
- **Decision:** Focus Milestone 1 rendering support on **Sodium** (specifically `0.8.13+mc1.21.1` on NeoForge) rather than spending M1 effort polishing vanilla rendering, while architecting a pluggable renderer abstraction (`RendererBackend` + `RenderExtension`) so Vanilla, Distant Horizons, and eventually Iris can be added cleanly.

## D-004 — Per-Player `ClientLevel` for Milestone 1
- **Origin:** `[User Decision]`
- **Date:** 2026-11-27
- **Decision:** Each `PlayerContext` owns its own `ClientLevel` (and paired `LevelRenderer`) in Milestone 1 rather than sharing a single merged `ClientLevel` per dimension.
- **Rationale:** Simplifies chunk loading/unloading lifecycle, naturally supports players being in different dimensions (e.g., Overworld + Nether), and aligns cleanly with Sodium 0.8's per-`LevelRenderer` `SodiumWorldRenderer` and per-`ClientLevel` `ChunkTracker`.

## D-005 — Singleplayer + Offline Multiplayer Servers in Milestone 1
- **Origin:** `[User Decision]`
- **Date:** 2026-11-27
- **Decision:** Support both singleplayer (`IntegratedServer` in-memory connections) and external offline-mode multiplayer servers in Milestone 1. Multi-account Microsoft OAuth2 authentication is deferred to a later milestone behind an `AccountProvider` interface.

## D-006 — First-Class Multiplayer API in User's Controlify Fork
- **Origin:** `[User Decision]`
- **Date:** 2026-11-27
- **Decision:** Add a dedicated multiplayer integration API directly to the user's Controlify fork (`../Controlify`) rather than hacking into Controlify internals via mixins from Tandem Craft.

## D-007 — Drop-In / Drop-Out UX Priority
- **Origin:** `[User Decision]`
- **Date:** 2026-11-27
- **Decision:** Prioritize polished split-screen UX from Milestone 1, including easy drop-in/drop-out joining mid-world (e.g., pressing Start on an unassigned controller or using a Split-Screen Hub screen) and smart pause behavior.

## D-008 — Documentation Governance & Attribution (`AGENTS.md`)
- **Origin:** `[User Decision]`
- **Date:** 2026-11-27
- **Decision:** Maintain living markdown documentation (`docs/` + `AGENTS.md`) instructing all future agents to keep docs current and clearly separate `[User Decision]` from `[Agent Decision]`.

---

## D-009 — Stonecutter 0.8.2 + Modstitch 0.8.4 + Gradle 9.2.1 Build Stack
- **Origin:** `[Agent Decision]`
- **Date:** 2026-11-27
- **Decision:** Mirror the sibling Controlify fork's exact Gradle/Stonecutter/Modstitch plugin versions (`Gradle 9.2.1`, `Stonecutter 0.8.2`, `Modstitch 0.8.4`, `NeoForge ModDev 2.0.137`) with `1.21.1-neoforge` as the initial Stonecutter target.
- **Rationale:** Reuses already-cached Gradle plugins and JDK 21 toolchains on the machine, and ensures consistent multi-version conventions between Tandem Craft and Controlify.

## D-010 — Consume Controlify Fork via `mavenLocal()` Instead of Composite Build
- **Origin:** `[Agent Decision]`
- **Date:** 2026-11-27
- **Decision:** Publish Controlify's `:1.21.1-neoforge:publishToMavenLocal` artifact and depend on it in Tandem Craft via `mavenLocal()` (rather than Gradle `includeBuild("../Controlify")`).
- **Rationale:** Controlify's root Gradle build manages 14 Stonecutter targets; `includeBuild` would configure all 14 targets on every Tandem Craft sync and risk Stonecutter plugin classpath collisions.

## D-011 — Per-Player `LevelRenderer` Leverages Sodium 0.8's Instance-Scoped `SodiumWorldRenderer`
- **Origin:** `[Agent Decision]`
- **Date:** 2026-11-27
- **Decision:** Pair each secondary `PlayerContext`'s `ClientLevel` with its own `LevelRenderer` instance, and swap `Minecraft.levelRenderer` inside `ContextScope`.
- **Rationale:** Bytecode inspection of `sodium-neoforge-0.8.13+mc1.21.1` confirmed that:
  1. `SodiumWorldRenderer.instanceNullable()` resolves dynamically via `((LevelRendererExtension) Minecraft.getInstance().levelRenderer).sodium$getWorldRenderer()` (no static singleton!).
  2. `ChunkTrackerHolder.get(ClientLevel)` is attached per `ClientLevel`.
  3. Sodium's `MinecraftMixin` GPU fences run once per outer frame, not per `LevelRenderer`.
  Consequently, swapping `level` + `levelRenderer` gives every player an isolated `SodiumWorldRenderer`, `RenderSectionManager`, occlusion culler, and smooth `lastCameraPos/Yaw/Pitch` continuity without fighting Sodium's internals.

## D-012 — Controlify Session-Swap Architecture (`ControlifyMultiplayerApi`)
- **Origin:** `[Agent Decision]`
- **Date:** 2026-11-27
- **Decision:** Add a `ControlifyMultiplayerApi` package (`dev.isxander.controlify.api.multiplayer`) to the Controlify fork providing:
  1. `ControlifyPlayerSession` — holds per-player `ControllerEntity`, `InputMode`, `InGameInputHandler`, `InGameButtonGuide`, `VirtualMouseHandler`, and `KeyboardOverlayManager`.
  2. Controller claiming (`claimController` / `releaseController` / `isControllerClaimed`) so unclaimed controllers do not steal Player 1's active controller when split-screen or drop-in listening is enabled.
  3. `withSession(session, Runnable)` / `pushSession` / `popSession` so Tandem Craft swaps Controlify's active session alongside `Minecraft` context swaps.
  4. `tickSession(session, outOfFocus)` and `getUnclaimedControllers()` for drop-in detection (e.g., pressing `START` on an unassigned gamepad).
  5. Optional controller-only movement mode (`ControllerPlayerMovement` without `DualInput`'s `KeyboardInput`) so Player 1's WASD does not move controller-only secondary players.
- **Rationale:** Minimal, non-breaking extension to Controlify that preserves 100% of Controlify's single-player behavior when unused while enabling full stick, look, gyro, rumble, virtual mouse, screen processor, and button guide support per player slot.

## D-013 — Per-Player Offscreen FBOs (`TextureTarget`) + Pluggable `RenderOutput`
- **Origin:** `[Agent Decision]`
- **Date:** 2026-11-27
- **Decision:** Render each active player's world + HUD + Screen into a dedicated offscreen `TextureTarget` (sized to that player's viewport in physical pixels), while spoofing `Window` width/height/guiScaledWidth/guiScaledHeight during that player's render & input pass, then composite all player FBOs through a `RenderOutput` implementation (`SingleWindowSplitOutput` in M1).
- **Rationale:** Cleanly isolates scissor/viewport state, post-processing, HUD scaling, and inventories per player, and makes future multi-monitor support (`MultiMonitorBlitOutput` via shared-context GLFW windows) a pure `RenderOutput` addition.

## D-014 — Load Sodium 0.8 NeoForge via Inner Jar for Compile & `run/mods/` for Dev Runtime
- **Origin:** `[Agent Decision]`
- **Date:** 2026-11-27
- **Decision:** Extract `META-INF/jarjar/*sodium*-mod.jar` from `maven.modrinth:sodium` onto `compileOnly`, and sync the unmodified outer Sodium jar into `run/mods/` via `syncDevRuntimeMods` before `runClient`.
- **Rationale:** Sodium 0.8 NeoForge is a two-layer mod whose outer jar provides early-loading `SodiumServiceModLocator` and `Workarounds` while its inner jar provides `SodiumWorldRenderer` and mixins. Placing the outer jar in `run/mods/` lets NeoForge load both layers identically to production/PrismLauncher, verified live with `Active Tandem Craft renderer backend: Sodium 0.8 (sodium)`.

## D-015 — Per-Slot `MouseHandler`, `GameRenderer` FOV/Hand, and `VirtualMouseHandler` OS Isolation
- **Origin:** `[Agent Decision]`
- **Date:** 2026-11-27
- **Decision:** Swap `MouseHandler` fields (`xpos`, `ypos`, `mouseGrabbed`, `accumulatedDX`, `accumulatedDY`), `GameRenderer` per-player state (`fov`, `oldFov`, `darkenWorldAmount`, `confusionAnimationTick`, `itemActivation*`, `ItemInHandRenderer`), and guard `MouseHandler.grabMouse`/`releaseMouse` + Controlify's `VirtualMouseHandler` from calling OS GLFW cursor functions (`glfwSetInputMode`/`glfwSetCursorPos`) when in a controller-only secondary session.
- **Rationale:** Prevents Player 1's sprinting/punching from affecting Player 2's camera/hand, prevents Player 1's captured OS mouse from highlighting slots in Player 2's `InventoryScreen`, and prevents Player 2's virtual cursor from stealing or ungrabbing Player 1's OS mouse.

## D-016 — Session-Scoped Evaluation of Controlify `GuiPressOutput` & `KeyMappingEmulationOutput`
- **Origin:** `[Agent Decision]`
- **Date:** 2026-11-27
- **Decision:** In the Controlify fork, evaluate `BindContext` suppression lazily inside `GuiPressOutput.get()` (matching `JustPressedOutput`/`JustReleasedOutput`) instead of wiping `pressState` during global `pushState()`, and synchronize `KeyMappingEmulationOutput` inside `Controlify.tickSessionController(...)` after swapping the player's `KeyMapping` state and bind contexts.
- **Rationale:** Hardware controllers are polled during `Controlify.tick()` while Player 1's bind contexts (`IN_GAME`) are active. Evaluating suppression in `GuiPressOutput.push()` erased `GUI_BACK`/`GUI_PRESS` release events for secondary players on `PauseScreen`/`InventoryScreen`, and skipping `KeyMappingEmulationOutput` outside the active session prevented secondary players from attacking (`RT`) or using items (`LT`).

## D-017 — Non-Disruptive Hidden-Window In-Minecraft Integration Test Suite
- **Origin:** `[Agent Decision]`
- **Date:** 2026-11-27
- **Decision:** Add a dedicated `:1.21.1-neoforge:runIntegrationTest` Gradle task running a real Minecraft 1.21.1 + NeoForge + Sodium 0.8.13 + Controlify client in an isolated `run-test/` directory with `earlyWindowControl = false`, hidden unfocused GLFW window (`GLFW_VISIBLE = GLFW_FALSE`), muted audio, and virtual Controlify controllers executing 16 end-to-end scenarios.
- **Rationale:** Enables fast (~30s), deterministic, non-disruptive automated verification of rendering, networking, input isolation, GUI scaling, and controller UI flows inside the real game engine without requiring manual playtesting for every fix.

## D-018 — Whole-Engine Per-Player Isolation (`GameRenderer` + `MouseHandler`) & Real Vanilla `Minecraft.tick()` Per Slot
- **Origin:** `[Agent Decision]` *(supersedes field-by-field `GameRenderer`/`MouseHandler` copying in D-015)*
- **Date:** 2026-11-27
- **Decision:** Give every secondary `PlayerContext` its own dedicated `GameRenderer` (sharing Primary's compiled shaders and detaching them before `close()`) and `MouseHandler` instances, run vanilla's real `Minecraft.tick()` once per active player inside `ContextManager.push(slot)` (guarding only true global singletons), isolate remaining per-player `Options` flags (`cameraType` F5, `hideGui` F1, `smoothCamera`, `lastInputType`), rebind `GameRenderer.blurEffect` (`PostChain`) to the active slot's FBO in `GameRendererMixin`, allow controller continuous mining (`continueAttack`), and intercept secondary `PauseScreen.onDisconnect` / `Minecraft.disconnect` to cleanly remove only that secondary player.
- **Rationale:** Inspired by studying `zortos293/Couchcraft`'s context-switching design and auditing all `Minecraft`/`Options`/`GameRenderer` fields in 1.21.1. Eliminates field-by-field whack-a-mole isolation bugs (F5, F1, LightTexture, PauseScreen 2× blur stretching, continuous mining, secondary Save & Quit disconnecting Player 1, and host UUID clobbering) in one cohesive architecture.

## D-019 — Mixed Xbox & Steam Controller Discovery (Standalone & Through Steam)
- **Origin:** `[User Decision]` (requirement: mixed Xbox and Steam controllers must work smoothly whether Minecraft is launched through Steam or standalone) + `[Agent Decision]` (Controlify fork implementation)
- **Date:** 2026-11-27
- **Decision:** In the sibling Controlify fork (`SteamHelper` / `SteamKeeperMain`, `LoadedSDLNatives`, `SDL3Extra`, `SDLControllerManager`):
  1. On Windows when launched standalone (not through a Steam shortcut), run `SteamAPI_InitFlat(480)` in a tiny isolated child helper process (`SteamKeeperMain`, auto-exiting on parent stdin EOF and client stop) instead of inside Minecraft's JVM.
  2. Preserve `SDL_GAMECONTROLLER_ALLOW_STEAM_VIRTUAL_GAMEPAD` when set by Steam (stop unsetting it in `LoadedSDLNatives`) while keeping `SDL_GAMECONTROLLER_IGNORE_DEVICES` overridden to `""` so native HIDAPI hardware opens directly.
  3. Deduplicate Steam Virtual Gamepads (`SDL_GetGamepadSteamHandle(pad) != 0`) in `SDLControllerManager` whenever a matching native HIDAPI controller (including Valve Triton `0x28DE:0x1302..0x1305`) is connected, regardless of connection order, while keeping Steam Virtual Gamepads for Xbox/XInput controllers that lack a native HIDAPI counterpart.
- **Rationale:** Calling `SteamAPI_InitFlat(480)` in-process loaded `gameoverlayrenderer64.dll` into Minecraft's JVM and hooked XInput/GameInput/RawInput/DirectInput/WGI under Spacewar's `uses xinput : false` config, hiding all Xbox 360 / XInput controllers (`ERROR_DEVICE_NOT_CONNECTED`). Isolating `SteamAPI_InitFlat` in a helper process keeps Steam Desktop Mode suppressed for Steam Controllers while leaving Minecraft's XInput/GameInput completely unhooked, and preserving + deduplicating Steam Virtual Gamepads ensures mixed Xbox + Steam controllers also work cleanly when launched through Steam with Steam Input enabled.

## D-020 — Two-Phase Managed Input Ownership, NeoForge Payload Context Routing, and Split-Screen Sound Deduplication
- **Origin:** `[User Decision]` (approved architectural isolation refactor, world-time sync fix, and sound deduplication) + `[Agent Decision]` (implementation design)
- **Date:** 2026-11-27
- **Decision:**
  1. **Two-Phase Controlify Multiplayer Loop:** In the Controlify fork, when `multiplayerMode` is enabled, `Controlify.tick()` performs hardware polling only—suppressing global `tickActiveController`, `tickInactiveController`, `KeyMappingEmulationOutput.push()`, `MinecraftMixin.doPlayerLook()`, and `KeyboardHandlerMixin`/`MouseHandlerMixin` mode switching. All controller gameplay/UI/look processing runs symmetrically for every controller-bound slot (`P1–P4`) exclusively inside `ContextManager.push(slot)` + `ControlifyMultiplayerApi.pushSession(session)` (with `pushSession(null)` explicitly enforcing a neutral `KEYBOARD_MOUSE` scope for KB+M slots).
  2. **Managed Mode Invariant (`isManagedInWorld`):** Engage managed multiplayer mode as soon as `slots.size() > 1 && mc.level != null` (without waiting for `mc.player != null`), and re-sync every tick before `Minecraft.tick()` so pre-configuring players on the Title Screen and then loading a world never leaves Controlify's single-player auto-switcher active.
  3. **NeoForge Custom Payload Context Routing (`ClientPayloadContextMixin`):** Wrap `ClientPayloadContext.enqueueWork(Runnable/Supplier)` for secondary connections in `ContextManager.push(slot, false)` so `ClientboundCustomSetTimePayload` (world day/night time sync), `AuxiliaryLightDataPayload`, `SyncAttachmentsPayload`, and modded NeoForge payloads target the owning player's `ClientLevel`/`LocalPlayer`.
  4. **Split-Screen Sound Deduplication & Closest-Player Spatial Remapping (`SplitAudioEngine` + `SoundEngineMixin`):** Deduplicate identical positional world sounds by `(location, source, quantizedPos)` within a 75ms multi-client arrival window, deduplicate active/queued looping/ticking/ambient sounds, and remap positional sound coordinates relative to the closest local player anchored to the live OpenAL listener.
- **Rationale:** Eliminates cross-controller and controller-to-KB+M leakage (including Title Screen pre-setup -> world join), synchronizes world day/night time accurately across all local players (exact tick parity), and prevents OpenAL's 247-voice pool from overflowing with N× duplicate sounds in 2–4 player worlds.

## D-021 — In-Process `SteamAPI_InitFlat(480)` + Unhooked Windows XInput Bridge Helper
- **Origin:** `[Agent Decision]` *(supersedes the `SteamKeeperMain` out-of-process Steam init part of D-019; preserves the Steam Virtual Gamepad deduplication in D-019)*
- **Date:** 2026-11-27
- **Decision:** In the sibling Controlify fork (`SteamHelper`, `XInputBridgeMain`, `XInputBridgeClient`, `XInputBridgeDriver`, `SDLControllerManager`):
  1. Run `SteamAPI_InitFlat(480)` **in-process** inside Minecraft's JVM when launched standalone while Steam is running, and remove `SteamKeeperMain`.
  2. Whenever Spacewar (`480`) initializes in-process on Windows, spawn a tiny headless unhooked helper process (`XInputBridgeMain`, with all `Steam*` / `EnableConfiguratorSupport` / `SDL_GAMECONTROLLER_*` env vars stripped) that polls native `xinput1_4.dll` (`XInputGetState` + `XInputSetState` rumble) for slots `0..3`.
  3. Expose a bridged slot `i` in `SDLControllerManager` via `XInputBridgeDriver` **if and only if** the unhooked bridge reports slot `i` connected AND Minecraft's own in-process `XInputGetState(i)` returns disconnected (`ERROR_DEVICE_NOT_CONNECTED`), guaranteeing zero duplicates when Steam Input is disabled for Xbox controllers and full hot-plug + rumble support when `gameoverlayrenderer64.dll` hides Xbox controllers.
- **Rationale:** Steam Client decides whether to activate a game layout vs. Desktop Layout (`App ID 413080 / desktop_neptune.vdf`) by matching the foreground window's PID against running Steam apps. Running `SteamAPI_InitFlat(480)` in a headless child process caused Steam to keep the Steam Controller in Desktop Mode while Minecraft was focused—emitting Windows `SendInput` mouse events that moved Player 1's view. Inverting the helper architecture (Steam API in-process so Minecraft's window PID suppresses Desktop Mode; XInput reader out-of-process so `gameoverlayrenderer64.dll` never hooks it) achieves 100% Desktop Mode suppression for Steam Controllers AND full Xbox/XInput controller discovery, hot-plugging, and rumble in standalone launches.

## D-022 — Optional Distant Horizons 3.x Split-Screen Extension (`DistantHorizonsExtension`)
- **Origin:** `[User Decision]` (add optional Distant Horizons support after tagging `0.0.1`) + `[Agent Decision]` (implementation behind `RenderExtension` & optional `DistantHorizonsMixinPlugin`)
- **Date:** 2026-11-27
- **Decision:** Implement optional Distant Horizons 3.x compatibility in `dev.tandemcraft.render.extension.distanthorizons` and `dev.tandemcraft.mixin.compat.distanthorizons` (`tandemcraft-compat.distanthorizons.mixins.json`, gated by `DistantHorizonsMixinPlugin` via resource lookup so zero DH classes load when DH is absent):
  1. **Zero Hard Dependency:** `DistantHorizonsExtension` probes DH via `ClassLoader.getResource(...)` and isolates all DH-typed code inside `DistantHorizonsBridge`. Standard `runIntegrationTest` runs without DH; a dedicated `runIntegrationTestDH` task verifies real Distant Horizons 3.3.3 live in split-screen.
  2. **Per-Slot OpenGL Offscreen & Post-Processing Isolation:** Around every secondary viewport render (`beforeViewportWorldRender` / `afterViewportWorldRender` in a `try/finally`), stash Primary's live singleton fields and swap in each secondary slot's dedicated OpenGL FBOs/textures across `GlDhMetaRenderer`, `GlDhTaaRenderer` + `GlDhTaaShader` (including `previousDhProjMvmMatrix` and `previousCameraPos`), `GlDhSSAORenderer`, `GlDhFogRenderer`, `GlDhFarFadeRenderer`, and `GlVanillaFadeRenderer`, plus `ClientApi` camera-speed tracking (`lastCameraPosForSpeedCheck`, `msSinceLastSpeedCheck`). Destroy secondary GL resources cleanly on the render thread when a slot is disposed.
  3. **Lifecycle & Disconnect Guard (`DistantHorizonsClientApiMixin`):** Cancel `ClientApi.onClientOnlyConnected()` and `ClientApi.onClientOnlyDisconnected()` when `ContextManager.isInSecondaryContext()` so secondary players joining or disconnecting never tear down Player 1's active DH world. Register/unregister secondary `IClientLevelWrapper`s on `updateLevelInEngines` (`notifyExtensionsLevelChanged`) and `onPlayerDisposed` so cross-dimension secondary players automatically start/stop their dimension's DH renderer.
  4. **Race-Free Dimension-Aware QuadTree Ticking (`DistantHorizonsClientLevelModuleMixin` + `DistantHorizonsClientServerLevelMixin` / `DistantHorizonsClientLevelMixin`):** Route `ClientLevelModule.clientTick()` on DH's background `ClientTickTimer` thread per dimension using safe per-slot player references (immune to render-thread context swaps), centering on the same-dimension centroid for nearby players (zero extra VRAM) and automatically spinning up/releasing a per-slot `ClientRenderState` (sharing `FullDataSourceProviderV2`, zero duplicate worldgen) when a secondary player travels beyond 60% of DH's render diameter.
- **Rationale:** Preserves Tandem Craft's strict `RenderExtension` architecture, avoids per-frame GPU texture thrashing on asymmetric 3-player viewports (`638×720` vs `638×358`), eliminates cross-viewport TAA ghosting and camera-speed throttling spikes, supports both same-dimension (nearby or far apart) and cross-dimension split-screen, and keeps DH 100% optional at runtime.

## D-023 — Restore Forward-Z `glClearDepth`/VAO State After Distant Horizons Passes & Automated PNG Visual Regression Tests
- **Origin:** `[User Decision]` (rendering changes must be verified against actual captured game frames, not just Java-side diagnostics) + `[Agent Decision]` (OpenGL reverse-Z restoration + `NativeImage` visual regression harness)
- **Date:** 2026-11-27
- **Decision:**
  1. **Restore Forward-Z Depth & VAO Cache (`DistantHorizonsClientApiMixin`):** At the `RETURN` of `ClientApi.renderLods`, `renderDeferredLodsForShaders`, `renderFadeOpaque`, and `renderFadeTransparent`, explicitly restore `GlStateManager._clearDepth(1.0)` / `GL11.glClearDepth(1.0)`, `GlStateManager._depthFunc(GL_LEQUAL)` / `GL11.glDepthFunc(GL_LEQUAL)`, and `BufferUploader.reset()`. Also call `RenderSystem.clearDepth(1.0)` defensively before every FBO clear in `SplitRenderOrchestrator` and `SingleWindowSplitOutput`, and `BufferUploader.reset()` before slot badge rendering.
  2. **DH Handle Hygiene (`DistantHorizonsBridge`):** Keep `DhApiRenderProxy.activeOpenGlDhColorTextureId`/`activeOpenGlDhDepthTextureId` synchronized when swapping `GlDhMetaRenderer` state, and initialize unallocated secondary post-pass/TAA OpenGL IDs to `-1` (matching DH's own uninitialized sentinel checks).
  3. **Automated PNG Capture & Pixel Regression (`SplitRenderOrchestrator` + `IntegrationTestRunner`):** Add zero-overhead `requestFrameCapture(Path, boolean)` to `SplitRenderOrchestrator`, capture 2P flat (`test02_2p_flat.png`), 3P flat (`dh_3p_flat.png`), and 2P normal-world (`dh_normal_2p.png`) frames during integration runs, and assert per-viewport non-sky terrain pixels, top-left slot badges, bottom-center hotbars, and distinct camera views via `NativeImage` in scenario `13b_dh_normal_world_visual_and_pixel_regression` (supporting `-PdhVisualOnly=true` for rapid visual verification).
- **Rationale:** Distant Horizons 3.3.3 renders LODs in reverse-Z (`glClearDepth(0.0)`, `glDepthFunc(GL_GREATER)`), and its `GLState` wrapper neither saves/restores `GL_DEPTH_CLEAR_VALUE` nor resets Minecraft's `BufferUploader` VAO cache. In split-screen, that leaked `glClearDepth(0.0)` caused subsequent `RenderSystem.clear(GL_DEPTH_BUFFER_BIT)` calls (before secondary hand/HUD passes and before the next frame's Player 1 FBO pass) to clear depth to `0.0`, discarding all forward-Z Sodium terrain on Player 1 and all hand/HUD/badge geometry on Players 2–3. Automated PNG capture + pixel checks ensure visual regressions like blank terrain or missing HUDs can never silently pass integration tests again.

## D-024 — Dedicated Per-Slot Distant Horizons `LodQuadTree`s & Thread-Safe Position Snapshots
- **Origin:** `[User Decision]` (LODs must not flicker between quality levels and must work properly regardless of player separation or viewing direction) + `[Agent Decision]` *(supersedes the shared-centroid / 60%-threshold split policy of D-022)*
- **Date:** 2026-11-27
- **Decision:**
  1. **Always Per-Slot `ClientRenderState` (`DistantHorizonsBridge`):** Primary (Slot 0) always owns `ClientLevelModule.ClientRenderStateRef`, and each secondary slot (Slots 1..3) always owns its own dedicated `ClientLevelModule.ClientRenderState` (`LodQuadTree` + `RenderBufferHandler`) sharing the level's `FullDataSourceProviderV2` (zero duplicate worldgen or SQLite databases). Forward `ClientLevelModule` invalidation and lifecycle hooks (`OnDataSourceUpdated`, `reloadPos`, `clearRenderCache`, `onGeneratorPlanChanged`, `stopRenderer`, `close`) to all secondary quadtrees on that level.
  2. **Immutable Render-Thread `SlotWorldSnapshot`s:** Publish `(dimension, blockX, blockZ)` into a `ConcurrentHashMap` strictly on the render thread inside each slot's `ContextManager` scope. DH's 100ms background `ClientTickTimer` thread (`DistantHorizonsClientServerLevelMixin`, `DistantHorizonsClientLevelMixin`, `DistantHorizonsClientLevelModuleMixin`) reads only those immutable snapshots and `dhClientLevel.getLevelWrapper()`—never `Minecraft.getInstance().player/level` or non-volatile `ContextManager.STACK`.
  3. **Per-QuadTree Seam Detail Checks (`DistantHorizonsLodRenderSectionMixin`):** Replace `MC.getPlayerBlockPos()` in `LodRenderSection.isAdjacentPosSameDetailLevel(EDhDirection)` with `this.quadTree.getCenterBlockPos()` during split-screen so background mesh-builder threads compute adjacent detail seams thread-safely against each quadtree's own center.
  4. **Per-Slot `CameraZoom.INSTANCE` Isolation:** Save and restore `CameraZoom.INSTANCE`'s 4 fields alongside DH's per-viewport OpenGL/TAA state so zoom cones never leak across viewports.
  5. **Regression Coverage (`13c_dh_far_apart_facing_each_other_no_lod_flicker`):** Automated test places P1 and P2 400 blocks apart staring directly at each other, asserts distinct quadtrees with `<= 2` block center drift across 40 consecutive ticks (~20 DH timer cycles), and captures two split-screen PNGs 600ms apart verifying temporal pixel stability across the LOD band.
- **Rationale:** Reading `ContextManager.isInSecondaryContext()` (non-volatile `ArrayDeque`) + `mc.player` from DH's 100ms `ClientTickTimer` thread caused the shared quadtree center to jump irregularly between `P2` and `(P1 + P2) / 2` every few hundred milliseconds, making LODs between separated players flicker between higher- and lower-detail nodes; `LodRenderSection` also raced `MC.getPlayerBlockPos()` on worker threads; and sharing a single centroid quadtree degraded near-player LOD detail whenever players separated. Dedicated per-slot quadtrees driven by immutable render-thread snapshots eliminate both the race condition and midpoint quality compromises at every distance.

## D-025 — Use Unsplit Window Aspect Ratio for DH Near-Clip/Vanilla Fade & Isolate `cameraSpeedRollingAverage`
- **Origin:** `[User Decision]` (2P split-screen must smoothly fade vanilla chunks into DH LODs just like 1P rather than hard-popping) + `[Agent Decision]` (`DistantHorizonsRenderUtilMixin` + per-slot `RollingAverage` state swap)
- **Date:** 2026-11-27
- **Decision:**
  1. **Unsplit Aspect Ratio in `DistantHorizonsRenderUtilMixin`:** Redirect `getTargetFramebufferViewportWidth/Height()` inside `RenderUtil.getNearClipPlaneDistanceInBlocks(float)` to `SplitRenderOrchestrator.fullWindowWidth()/fullWindowHeight()` while split-screen is active.
  2. **Per-Slot `ClientApi.cameraSpeedRollingAverage` Isolation (`DistantHorizonsBridge`):** Save/restore `RollingAverage`'s internal buffer/index/size/sum/count per slot alongside `lastCameraPosForSpeedCheck`/`msSinceLastSpeedCheck`, and seed newly created secondary slots with their live player position and current timestamp on first render.
- **Rationale:** `RenderUtil.getNearClipPlaneDistanceInBlocks(float)` divides `renderDistance * overdraw` by `sqrt(1 + tan^2(fov/2) * (aspect^2 + 1))`, and `GlDhVanillaFadeShader` computes `uStartFadeBlockDistance = (nearClip + 16) * 1.5` tuned for a ~16:9 viewport. In 2P vertical split (`8:9`, aspect `0.89`), halving the aspect ratio inflated `nearClip` by +27% (`99.1 -> 126.1` blocks at RD 12), pushing `uStartFadeBlockDistance` to `213.2` blocks—beyond Minecraft's `192`-block render distance—so `vanilla_fade.frag`'s `smoothstep` stayed at `0.0` and vanilla chunks hard-popped into DH LODs instead of smoothly fading. Isolating `cameraSpeedRollingAverage` also prevents a secondary player's initial spawn or one player's fast flight from distorting the other player's `reduceOverdrawWithFastMovement` fade distance.

## D-026 — Per-Frame Virtual Mouse Cursor Interpolation in Managed Split-Screen
- **Origin:** `[User Decision]` (controller inventory cursor must move smoothly without lag) + `[Agent Decision]` (Controlify fork + `InputRouter` per-frame dispatch)
- **Date:** 2026-11-27
- **Decision:**
  1. **Controlify Fork:** Suppress `mixins/feature/virtualmouse/MinecraftMixin.onUpdateMouse` when `multiplayer().isMultiplayerMode()` is active, remove the 20-TPS `virtualMouseHandler.updateMouse()` call from `Controlify.tickSessionController(...)`, clamp `delta` in `VirtualMouseHandler.updateMouse()` to `[0, 1]`, and invoke `session.virtualMouseHandler().updateMouse()` every render frame inside `ControlifyMultiplayerImpl.processSessionLook(...)` when `Minecraft.getInstance().screen != null`.
  2. **Tandem Craft (`InputRouter.processControllerLook`):** Push `ContextManager.push(slot, hasScreen)` so per-frame `VirtualMouseHandler.updateMouse()` → `MouseHandler.onMove(...)` → `Screen.mouseMoved(...)` evaluates against the slot's split-pane viewport dimensions.
- **Rationale:** Previously, secondary slots only ran `VirtualMouseHandler.updateMouse()` once per client tick (20 FPS) while interpolating with `getRealtimeDeltaTicks()` (~0.16 at 120 FPS), causing both 20-FPS cursor stutter and 6×+ exponential lag at high frame rates. Running `updateMouse()` symmetrically for every controller-bound slot (`P1–P4`) on every render frame restores full-frame-rate cursor smoothness identical to single-player Controlify.

## D-027 — Per-Frame Controller Hardware Polling with 20 TPS Button Press Latching
- **Origin:** `[User Decision]` (upgrade the Controlify fork to poll controllers per render frame for lower latency across camera look, virtual mouse, and quick taps) + `[Agent Decision]` (split continuous live per-frame state from 20 TPS discrete edge latching)
- **Date:** 2026-11-27
- **Decision:**
  1. **Per-Frame Hardware Polling (`Controlify` Fork):** Add `Driver.pollFrame` / `ControllerManager.pollFrame` / `Controlify.pollFrame` / `ControlifyMultiplayerApi.pollFrame()`. On each render frame, `SDLControllerManager` calls `SDL_UpdateGamepads()` (updating HIDAPI/XInput/GameInput without touching GLFW window events), and `SDL3GamepadDriver` (with reusable native scratch buffers and 6 instead of 10 axis reads), `SDL3JoystickDriver`, `XInputBridgeDriver` (reading the 250 Hz `XInputBridgeMain` snapshot), and GLFW drivers push fresh live state into `InputComponent.pushFrameState(...)`, `GyroComponent.setFrameState(...)`, `Touchpads.Touchpad.pushFrameFingers(...)` (with residual-accumulating micro-deadzone filtering), and `CapSenseComponent`.
  2. **20 TPS Button & Trigger Press Latching (`InputComponent`):** Track digital buttons and analogue trigger peaks (`LEFT_TRIGGER_AXIS`, `RIGHT_TRIGGER_AXIS`) pressed during intermediate render frames and merge them into the next 20 TPS `pushState()` strictly when the input was not already held on the prior tick and was released before the tick snapshot—preventing dropped sub-50ms taps (Jump, Attack, Use, GUI clicks/back) without adding release latency to held inputs or altering Minecraft's 20 TPS `justPressed()`/`justReleased()`/`KeyMapping` semantics.
  3. **Direct Live Per-Frame Look & Virtual Mouse (`InGameInputHandler`, `VirtualMouseHandler`):** Move continuous stick/gyro/trackpad camera look into `InGameInputHandler.processPlayerLook(deltaTicks)` and stick/trackpad virtual cursor + scroll integration into `VirtualMouseHandler.updateMouse()`, advancing the cursor linearly by `velocity * deltaTicks` (and 1:1 trackpad displacement) with immediate stop and instant snap-on-stick-release—eliminating both 50ms 20-Hz input latency and exponential lerp overshoot/lag.
  4. **Tandem Craft Wiring & Regression Tests:** Call `ControlifyBridge.pollFrame()` once per render frame at the top of `InputRouter.processControllerLook(deltaTicks)` before iterating slots `P1–P4`, and verify both live per-frame cursor movement (`06_mouse_toast_and_kbm_primary_isolation`) and between-tick button press latching (`06b_between_tick_button_latch_closes_screen`) via `pushVirtualControllerFrameState` in `IntegrationTestRunner`.
- **Rationale:** Even with per-frame `VirtualMouseHandler.updateMouse()` (D-026), polling controllers only at 20 TPS (50ms) capped input responsiveness at 20 Hz, forced exponential lerp lag on the inventory cursor, added up to 50ms of camera look/gyro/trackpad latency, and could drop quick button/trigger taps shorter than 50ms. Separating high-rate continuous polling from 20 TPS discrete edge latching delivers native mouse-like responsiveness in both single-player and split-screen while preserving exact sensitivity curves, gyro calibration cadence, and Minecraft's tick-synchronized gameplay semantics.

## D-028 — Hold-START (1.5s) Drop-In Quick Join with Active P1 Controller Protection & HUD Progress Pill
- **Origin:** `[User Decision]` (prevent accidental Player 2 spawns when switching to a controller or pressing Start in solo play; use Hold-START ~1.5s with progress feedback) + `[Agent Decision]` (active P1 controller exclusion, automatic P1 controller preservation on 2nd-controller drop-in, `DropInOverlay`, and Split-Screen Hub toggle)
- **Date:** 2026-11-27
- **Decision:**
  1. **Active P1 Controller Exclusion (`InputRouter` + `ControlifyBridge`):** Track Controlify's active single-player controller (`primaryActiveControllerUid`) whenever `playerCount == 1` and no drop-in hold is active, and exclude it from Drop-In Quick Join so pressing or holding `START` on Player 1's own controller can never spawn Player 2. If a *second* controller completes Hold-START while Player 1 was actively using a different controller in 1P mode, automatically bind Slot 0 to Player 1's controller before joining Player 2 so Player 1 keeps their controller seamlessly.
  2. **1.5-Second Continuous Hold Requirement (`DROP_IN_HOLD_TICKS = 30`):** Replace single-tap `START` drop-in with continuous holding of the raw physical `GamepadInputs.START_BUTTON` (`rawStateNow()` / `rawLiveStateNow()` — never context-suppressed by `BindContext.IN_GAME` when a screen such as `PauseScreen` is open!) on an unclaimed non-primary controller, plus release cooldown so one hold never double-spawns. Complemented in Controlify's `tickInactiveController` by suppressing single-player auto-switch when an inactive controller is only holding `START_BUTTON`, so holding `START` on P2 never hijacks P1 or pauses P1's game.
  3. **HUD Progress Pill (`DropInOverlay`) & Hub Toggle (`SplitScreenHubScreen`):** Display a centered bottom progress pill (`Hold START on <Controller> to join Player <N>`) after a 0.25s (`5`-tick) delay so normal taps never flicker the HUD, rendered in both 1P (`RenderGuiEvent.Post` / `ScreenEvent.Render.Post`) and composite split-screen (`SplitRenderOrchestrator`). Expose `Drop-In: Hold Start` / `Drop-In: Off` in the Split-Screen Hub bottom bar.
  4. **Regression Test (`11b_drop_in_requires_hold_start_and_shows_progress`):** Verify in `IntegrationTestRunner` that a brief 3-tick `START` tap never spawns Player 2 or flashes the overlay, while holding `START` continuously (even with `PauseScreen` open on P1) displays mid-hold progress and joins Player 2 at 1.5s.
- **Rationale:** Previously, Slot 0 defaulted to `KeyboardMouse` without claiming Controlify's single-player `currentController`, so switching to a controller in solo play and tapping `START` to pause immediately spawned Player 2 and hijacked the controller. Requiring a 1.5s hold with visual progress feedback on an unclaimed non-primary controller eliminates accidental split-screen spawns while keeping intentional co-op drop-in effortless.

## D-029 — Optional Iris Shaders Split-Screen Extension (`IrisExtension`) & Modpack Hardening
- **Origin:** `[User Decision]` (review codebase for remaining bugs and verify compatibility with the 245-mod All of Create Aeronautics modpack including Iris 1.8.14, Complementary + Euphoria Patches, Distant Horizons 3.3.3, Sodium 0.8.13, Create/Flywheel/Colorwheel, Controlify, and PiP Camera) + `[Agent Decision]` (optional `IrisExtension` / `IrisBridge` / `IrisPipelineManagerMixin` + core slot/input/network/audio fixes)
- **Date:** 2026-12-04
- **Decision:**
  1. **Optional Iris Shaders Extension (`dev.tandemcraft.render.extension.iris` + `tandemcraft-compat.iris.mixins.json`):** Zero compile-time or runtime dependency on Iris (gated by `IrisMixinPlugin` via resource lookup and cached reflection in `IrisBridge`, registered after `DistantHorizonsExtension` in `RendererRegistry`):
     - **`IrisPipelineManagerMixin`:** Cancel `PipelineManager.destroyPipeline()` while `ContextManager.isInSecondaryContext()`, and restore Primary's `Iris.lastDimension` in `IrisBridge.onPlayerLevelChanged` so secondary joins, disconnects, and cross-dimension travel never trigger shader-pack recompiles.
     - **Per-Slot `RenderTargets` Depth-Buffer Sync:** Detect `RenderTargets.currentDepthTexture != slotTarget.getDepthTextureId()` before each viewport render (catching equal-sized split-screen `TextureTarget`s that share `iris$depthBufferVersion == 1`) and invalidate `cachedDepthBufferVersion` + `fullClearRequired` so Iris rebinds the exact slot depth texture (~5 GL calls, zero color-target reallocation) and clears stale `clear: false` G-buffers.
     - **Iris + Distant Horizons Asymmetric Viewport Isolation:** Primary retains ownership of `DHCompatInternal.depthTexNoTranslucent`; around every secondary viewport render, `IrisBridge` stashes Primary's live `DHCompatInternal` / `LodRendererEvents` fields, swaps in a dedicated per-slot `DepthTexture`, calls `reconnectDHTextures(activeSlotDhDepthTexId)`, and immediately restores Primary in `afterViewportWorldRender` so Iris never sees a half-width depth texture on wider panes or a disposed `GlResource` after hot-leave.
     - **Per-Slot `CapturedRenderingState` Isolation:** Capture/restore `CapturedRenderingState.INSTANCE` across secondary viewport passes.
  2. **Core Bug Fixes:**
     - `SplitSessionManager`: Allocate the lowest unused `slotIndex` in `1..maxPlayers-1` (and deduplicate default player names) so removing a middle player and re-adding never creates colliding `slotIndex`/`slotId` values across Controlify and Distant Horizons.
     - `MouseHandlerMixin` & `KeyboardHandlerMixin`: Gate `onScroll` and `charTyped` with `shouldAcceptPrimaryGlfwInput()` so physical scroll wheel and typing cannot leak into a controller-bound Player 1.
     - `ConnectionMixin`, `PacketUtilsMixin`, `ClientPayloadContextMixin`: Check `ContextManager.currentSlot() == targetSlot` (fixing cross-slot packets), support `ClientHandshakePacketListenerImpl` in `ConnectionMixin`, and verify the connection is still registered before running queued main-thread work after hot-leave.
     - `ContextManager.primaryPlayer()` & `SplitAudioEngine`: Read the root snapshot's Primary `LocalPlayer` when remapping positional audio from inside a secondary context.
- **Rationale:** Live testing on the full 245-mod All of Create Aeronautics modpack exposed full shader-pack reloads on every secondary join, a half-width vertical seam on Player 1's 3-player sky (`DHCompatInternal` / `LodRendererEvents` stuck at P2/P3's half width), pitch-black ground on Player 3 (`RenderTargets.resizeIfNeeded` skipping depth rebind when `iris$depthBufferVersion == 1` and dimensions matched P2), and temporal pixel instability (`~22%` frame diff -> reduced to `3.7% / 6.6%` after isolation). Verified 25/25 passing on All of Create Aeronautics + Iris + DH and 22/22 passing without Iris/DH.

## D-030 — Per-Viewport `LevelRenderer` Outline/Transparency `PostChain` Sync, `Matrix4fStack` Leak Guard & Secondary `DeathScreen` Safety
- **Origin:** `[User Decision]` (fix Craftoria crash occurring on simultaneous player death / `Matrix4fStack: max stack size of 16 reached` inside Xaero's Minimap and verify it cannot recur) + `[Agent Decision]` (per-viewport `LevelRenderer` post-chain lifecycle + defensive `RenderSystem.getModelViewStack()` unwinding + `DeathScreenMixin`)
- **Date:** 2026-12-05
- **Decision:**
  1. **Per-Viewport `LevelRenderer` PostChain Initialization & Rebinding (`LevelRendererAccessor` + `SplitRenderOrchestrator`):** Before each viewport's `GameRenderer.render(...)` (while `minecraft.getMainRenderTarget()` is bound to that slot's offscreen `RenderTarget` and `ViewportOverride` is active), ensure `LevelRenderer.entityEffect`/`entityTarget()` (and `transparencyChain` when `Minecraft.useShaderTransparency()` is enabled) are initialized, target the active slot's `RenderTarget`, and match its dimensions. Restore Primary's `LevelRenderer` post-chains back to the full-window `RenderTarget` in `restorePrimaryFullViewport(...)`, and call `levelRenderer.close()` in `PlayerContext.dispose(...)` so secondary post-chain FBOs never leak on hot-leave.
  2. **Defensive `RenderSystem.getModelViewStack()` Leak Recovery (`SplitRenderOrchestrator`):** Record the `Matrix4fStack` depth and top matrix before each viewport render and unwind any leaked pushes (plus reset scissor, shader color, and `BufferUploader`) in both `catch` and `finally`, exposing `matrixStackLeaksRecovered()` for diagnostics so a single-frame render exception from any mod can never accumulate to `Matrix4fStack`'s 16-entry cap and crash downstream mods (such as Xaero's Minimap).
  3. **Secondary `DeathScreen` Exit Isolation (`DeathScreenMixin`):** Intercept `DeathScreen.exitToTitleScreen()` when `ContextManager.isInSecondaryContext()` to cleanly drop out only that secondary slot via `SplitSessionManager.requestRemoveSlot(...)` without instantiating `TitleScreen`.
  4. **Regression Test (`08d_glowing_outline_and_simultaneous_death`):** Apply `MobEffects.GLOWING` to both P1 and P2, verify non-null `LevelRenderer.entityTarget()` on both slots, kill both players on the same server tick, render 25+ ticks of simultaneous `DeathScreen`s, respawn both players, and assert `renderErrorCount == 0` and `matrixStackLeaksRecovered == 0`.
- **Rationale:** Secondary `LevelRenderer` instances were created without calling `initOutline()`, leaving `entityTarget()` null. Whenever any glowing entity or modded outline batch (e.g. death/grave highlights or spectral arrows) triggered `OutlineBufferSource.endOutlineBatch()` in a secondary viewport, `RenderStateShard.OUTLINE_TARGET` threw a `NullPointerException` mid-`LevelRenderer.renderLevel()`, leaking 1 `Matrix4fStack` push per frame until hitting the 16-entry limit ~0.25s later and fatally crashing Xaero's Minimap.







