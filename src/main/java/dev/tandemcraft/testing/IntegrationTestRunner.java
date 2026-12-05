package dev.tandemcraft.testing;

import dev.tandemcraft.TandemConfig;
import dev.tandemcraft.audio.SplitAudioEngine;
import dev.tandemcraft.context.ContextManager;
import dev.tandemcraft.input.ControlifyBridge;
import dev.tandemcraft.input.InputDevice;
import dev.tandemcraft.mixin.accessor.GameRendererAccessor;
import dev.tandemcraft.mixin.accessor.KeyMappingAccessor;
import dev.tandemcraft.mixin.accessor.MouseHandlerAccessor;
import dev.tandemcraft.mixin.accessor.PostChainAccessor;
import dev.tandemcraft.render.SplitRenderOrchestrator;
import dev.tandemcraft.render.backend.RendererRegistry;
import dev.tandemcraft.session.ConnectionState;
import dev.tandemcraft.session.PlayerSlot;
import dev.tandemcraft.session.SplitLayoutMode;
import dev.tandemcraft.session.SplitSessionManager;
import dev.tandemcraft.session.ViewportRect;
import dev.tandemcraft.ui.SplitScreenHubScreen;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.DeathScreen;
import net.minecraft.client.renderer.PostChain;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

/**
 * In-Minecraft automated integration test runner.
 * Activated only when {@code -Dtandemcraft.integrationTest=true} is passed.
 * Executes a full suite of real singleplayer + Sodium 0.8 + Controlify split-screen scenarios
 * inside a hidden, unfocused, muted GLFW window so the user's desktop is never disrupted.
 */
public final class IntegrationTestRunner {
    private static final Logger LOGGER = LoggerFactory.getLogger("TandemCraft/IntegrationTest");
    private static final IntegrationTestRunner INSTANCE = new IntegrationTestRunner();
    private static final String TEST_WORLD_NAME = "tandem_integration_test";
    private static final String DH_NORMAL_WORLD_NAME = "tandem_integration_test_dh_normal";
    private static final String VIRT_P2_UID = "tandem-virtual-p2";
    private static final String VIRT_P3_UID = "tandem-virtual-p3";
    private static final int MAX_TOTAL_TICKS = 3600; // 180s hard safety cap

    private enum Phase {
        WAIT_TITLE_SCREEN,
        WAIT_PRIMARY_WORLD,
        TEST_01_SODIUM_BACKEND,
        TEST_02_HOT_JOIN_WAIT,
        TEST_02_HOT_JOIN_VERIFY,
        TEST_03_VIEWPORT_AND_GUI_SETUP,
        TEST_03_VIEWPORT_AND_GUI_VERIFY,
        TEST_04_SMART_PAUSE,
        TEST_05_P2_PAUSE_CLOSE_PRESS,
        TEST_05_P2_PAUSE_CLOSE_VERIFY,
        TEST_05_P2_PAUSE_OPEN_PRESS,
        TEST_05_P2_PAUSE_OPEN_VERIFY,
        TEST_05_P2_PAUSE_RECLOSE_PRESS,
        TEST_05_P2_PAUSE_RECLOSE_VERIFY,
        TEST_05_P2_INV_OPEN_PRESS,
        TEST_05_P2_INV_OPEN_VERIFY,
        TEST_05_P2_INV_CLOSE_PRESS,
        TEST_05_P2_INV_CLOSE_VERIFY,
        TEST_05B_P2_PAUSE_OPEN_FOR_CLICK,
        TEST_05B_P2_PAUSE_CLICK_RESUME,
        TEST_05B_P2_PAUSE_CLICK_VERIFY,
        TEST_06_MOUSE_ISOLATION_OPEN_PRESS,
        TEST_06_MOUSE_ISOLATION_VERIFY,
        TEST_06_MOUSE_ISOLATION_CLOSE_PRESS,
        TEST_06_MOUSE_ISOLATION_CLEANUP,
        TEST_07_FOV_AND_HAND_SETUP,
        TEST_07_FOV_AND_HAND_VERIFY,
        TEST_07B_F5_AND_F1_ISOLATION,
        TEST_08_P2_MOVEMENT_START,
        TEST_08_P2_MOVEMENT_VERIFY,
        TEST_08_P1_MOVEMENT_START,
        TEST_08_P1_MOVEMENT_VERIFY,
        TEST_08C_P2_JUMP_ATTACK_START,
        TEST_08C_P2_JUMP_ATTACK_VERIFY,
        TEST_08D_GLOWING_AND_DEATH_START,
        TEST_08D_GLOWING_AND_DEATH_WAIT_RESPAWN,
        TEST_08E_FTB_QUESTS_OPEN,
        TEST_08E_FTB_QUESTS_VERIFY_AND_CLOSE,
        TEST_09_THREE_PLAYER_JOIN_WAIT,
        TEST_09_LAYOUT_CYCLE,
        TEST_09B_HUB_SCREEN_VERIFY,
        TEST_09C_3P_CROSS_ISOLATION_SETUP,
        TEST_09C_3P_CROSS_ISOLATION_P2_INPUT,
        TEST_09C_3P_CROSS_ISOLATION_P3_INPUT,
        TEST_09D_WORLD_TIME_SYNC_START,
        TEST_09D_WORLD_TIME_SYNC_VERIFY,
        TEST_09E_SOUND_DEDUP_AND_REMAP,
        TEST_10_SECONDARY_DISCONNECT_START,
        TEST_10_SECONDARY_DISCONNECT_VERIFY,
        TEST_11_HOT_LEAVE_START,
        TEST_11_HOT_LEAVE_VERIFY,
        TEST_11B_HOLD_START_DROP_IN,
        TEST_12_PRECONFIG_DISCONNECT,
        TEST_12_PRECONFIG_ON_TITLE,
        TEST_12_PRECONFIG_WAIT_WORLD,
        TEST_12_PRECONFIG_ISOLATION_VERIFY,
        TEST_13_DISTANT_HORIZONS_VERIFY,
        TEST_13_DISTANT_HORIZONS_POST_LEAVE,
        TEST_13B_DH_NORMAL_DISCONNECT,
        TEST_13B_DH_NORMAL_CREATE,
        TEST_13B_DH_NORMAL_WAIT_WORLD,
        TEST_13B_DH_NORMAL_CAPTURE,
        TEST_13C_DH_FAR_FACING_STABILITY,
        DISCONNECT_WORLD,
        WAIT_DISCONNECT_AND_EXIT,
        FINISHED
    }

    private record TestResult(String name, boolean passed, String detail) {}

    private final List<TestResult> results = new ArrayList<>();
    private Phase phase = Phase.WAIT_TITLE_SCREEN;
    private int totalTicks = 0;
    private int phaseTicks = 0;
    private boolean exitWithFailure = false;

    // Shared test state across multi-tick phases
    private PlayerSlot p2Slot;
    private PlayerSlot p3Slot;
    private double p1StartX, p1StartZ, p2StartX, p2StartZ, p3StartX, p3StartZ;
    private double p2StartY;
    private boolean p2ObservedJump;
    private boolean p2ObservedSwing;
    private boolean p1ObservedSwingDuringP2Attack;
    private boolean deathBothScreensObserved;
    private boolean deathP1EntityTargetReady;
    private boolean deathP2EntityTargetReady;
    private int deathErrorsBefore;
    private int deathLeaksBefore;
    private boolean ftbQuestsOpened;
    private boolean ftbQuestsVmouseEnabled;
    private double ftbQuestsCursorStartX;
    private double ftbQuestsCursorMovedX;
    private float p1StartYaw, p2StartYaw, p3StartYaw;
    private boolean p3TestP1PausedAfterP2Back;
    private boolean p3TestP3PausedAfterP2Back;
    private boolean preConfigMenuModeOffOnTitle;
    private boolean titleScreenRestoredFullWidth;
    private boolean dropInTapDidNotSpawn;
    private boolean dropInMidProgressSeen;
    private float dropInObservedMidProgress;
    private int dhPassesBeforeLeave;
    private boolean dhWorldAliveBeforeLeave;
    private boolean dhP2DistinctMeta;
    private boolean dhP3DistinctMeta;
    private boolean dhP2MetaSized;
    private boolean dhP3MetaSized;
    private int dhFarP1MaxDrift;
    private int dhFarP2MaxDrift;
    private int dhFarCenterSamples;
    private boolean dhFarDistinctQuadtrees;
    private final java.util.Set<Long> dhFarP1PrevSections = new java.util.HashSet<>();
    private final java.util.Set<Long> dhFarP1DisabledSections = new java.util.HashSet<>();
    private final java.util.Set<Long> dhFarP2PrevSections = new java.util.HashSet<>();
    private final java.util.Set<Long> dhFarP2DisabledSections = new java.util.HashSet<>();
    private int dhFarP1SectionFlickers;
    private int dhFarP2SectionFlickers;
    private int dhFarP1SectionCount;
    private int dhFarP2SectionCount;
    private long test03StartFrames;
    private int layoutCycleIndex = 0;
    private static final SplitLayoutMode[] LAYOUTS_TO_TEST = {
            SplitLayoutMode.AUTO,
            SplitLayoutMode.VERTICAL,
            SplitLayoutMode.HORIZONTAL,
            SplitLayoutMode.GRID_2X2
    };

    private IntegrationTestRunner() {}

    public static IntegrationTestRunner get() {
        return INSTANCE;
    }

    public boolean shouldExitWithFailure() {
        return exitWithFailure || phase != Phase.FINISHED;
    }

    public boolean isFinished() {
        return phase == Phase.FINISHED;
    }

    public void onClientTick(Minecraft mc) {
        if (phase == Phase.FINISHED) {
            return;
        }
        totalTicks++;
        phaseTicks++;

        if (totalTicks > MAX_TOTAL_TICKS) {
            recordResult("global_timeout", false, "Exceeded max test runtime (" + MAX_TOTAL_TICKS + " ticks) in phase " + phase);
            finishAndExit(mc);
            return;
        }

        try {
            tickStateMachine(mc);
        } catch (Throwable t) {
            LOGGER.error("[INTEGRATION ERROR] Uncaught exception in phase {}", phase, t);
            recordResult("phase_" + phase.name().toLowerCase(), false, "Uncaught exception: " + t);
            transitionTo(Phase.DISCONNECT_WORLD);
        }
    }

    private void tickStateMachine(Minecraft mc) {
        switch (phase) {
            case WAIT_TITLE_SCREEN -> {
                if (mc.getOverlay() == null && mc.screen != null && !(mc.screen instanceof TitleScreen) && phaseTicks >= 10) {
                    LOGGER.info("[IntegrationTest] Dismissing startup/onboarding screen {} to reach TitleScreen", mc.screen.getClass().getName());
                    mc.setScreen(new TitleScreen());
                    phaseTicks = 0;
                    return;
                }
                if (mc.getOverlay() == null && mc.screen instanceof TitleScreen && phaseTicks >= 5) {
                    LOGGER.info("=== STARTING TANDEM CRAFT AUTOMATED INTEGRATION TEST SUITE ===");
                    deleteWorldDirIfExists(mc, TEST_WORLD_NAME);
                    deleteWorldDirIfExists(mc, DH_NORMAL_WORLD_NAME);
                    if (Boolean.getBoolean("tandemcraft.integrationTest.dhVisualOnly")) {
                        transitionTo(Phase.TEST_13B_DH_NORMAL_CREATE);
                        return;
                    }
                    LevelSettings settings = new LevelSettings(
                            TEST_WORLD_NAME,
                            GameType.SURVIVAL,
                            false,
                            Difficulty.PEACEFUL,
                            true,
                            new GameRules(),
                            WorldDataConfiguration.DEFAULT
                    );
                    WorldOptions options = new WorldOptions(424242L, false, false);
                    mc.createWorldOpenFlows().createFreshLevel(
                            TEST_WORLD_NAME,
                            settings,
                            options,
                            registryAccess -> registryAccess.registryOrThrow(Registries.WORLD_PRESET)
                                    .getHolderOrThrow(WorldPresets.FLAT)
                                    .value()
                                    .createWorldDimensions(),
                            mc.screen
                    );
                    transitionTo(Phase.WAIT_PRIMARY_WORLD);
                }
            }

            case WAIT_PRIMARY_WORLD -> {
                if (mc.level != null && mc.player != null && mc.getSingleplayerServer() != null && mc.screen == null) {
                    if (phaseTicks >= 20) {
                        transitionTo(Phase.TEST_01_SODIUM_BACKEND);
                    }
                } else if (phaseTicks > 600) {
                    recordResult("primary_world_load", false, "Timed out waiting for Primary player to enter flat world");
                    finishAndExit(mc);
                }
            }

            case TEST_01_SODIUM_BACKEND -> {
                String backendId = RendererRegistry.get().activeBackend().id();
                Object primarySodium = getSodiumWorldRenderer(mc.levelRenderer);
                boolean ok = "sodium".equals(backendId) && primarySodium != null;
                recordResult(
                        "01_renderer_backend_is_sodium_08",
                        ok,
                        "backend=" + backendId + ", primarySodiumWorldRenderer=" + (primarySodium != null ? primarySodium.getClass().getSimpleName() : "null")
                );

                // Kick off Test 02: register virtual controller and hot-join P2 mid-world
                SplitRenderOrchestrator.get().resetDiagnostics();
                InputDevice.ControlifyController virtP2 = ControlifyBridge.registerVirtualController(VIRT_P2_UID, "Virtual Gamepad P2");
                if (virtP2 == null) {
                    recordResult("02_singleplayer_hot_join_and_dual_sodium_renderers", false, "Controlify virtual controller registration returned null");
                    transitionTo(Phase.DISCONNECT_WORLD);
                    return;
                }
                Optional<PlayerSlot> added = SplitSessionManager.get().addSecondaryPlayer("Player2", virtP2);
                if (added.isEmpty()) {
                    recordResult("02_singleplayer_hot_join_and_dual_sodium_renderers", false, "SplitSessionManager.addSecondaryPlayer returned empty");
                    transitionTo(Phase.DISCONNECT_WORLD);
                    return;
                }
                p2Slot = added.get();
                transitionTo(Phase.TEST_02_HOT_JOIN_WAIT);
            }

            case TEST_02_HOT_JOIN_WAIT -> {
                if (p2Slot.connectionState() == ConnectionState.CONNECTED && p2Slot.isInWorld()) {
                    transitionTo(Phase.TEST_02_HOT_JOIN_VERIFY);
                } else if (phaseTicks > 200) {
                    recordResult("02_singleplayer_hot_join_and_dual_sodium_renderers", false,
                            "Timed out waiting for P2 connection: state=" + p2Slot.connectionState() + ", inWorld=" + p2Slot.isInWorld());
                    transitionTo(Phase.DISCONNECT_WORLD);
                }
            }

            case TEST_02_HOT_JOIN_VERIFY -> {
                if (phaseTicks == 8) {
                    Path shot2p = mc.gameDirectory.toPath().resolve("screenshots").resolve("test02_2p_flat.png");
                    SplitRenderOrchestrator.get().requestFrameCapture(shot2p, false);
                }
                if (phaseTicks < 12) return; // let ticks & frames render cleanly
                IntegratedServer server = mc.getSingleplayerServer();
                int serverPlayers = server != null ? server.getPlayerList().getPlayerCount() : -1;
                Object p1Sodium = getSodiumWorldRenderer(mc.levelRenderer);
                Object p2Sodium = getSodiumWorldRenderer(p2Slot.context().levelRenderer());
                int renderErrors = SplitRenderOrchestrator.get().renderErrorCount();
                long frames = SplitRenderOrchestrator.get().splitFramesRendered();

                boolean distinctContexts = mc.level != p2Slot.context().level()
                        && mc.player != p2Slot.context().player()
                        && mc.levelRenderer != p2Slot.context().levelRenderer()
                        && p1Sodium != null && p2Sodium != null && p1Sodium != p2Sodium;
                boolean ok = SplitSessionManager.get().isSplitScreenActive()
                        && serverPlayers == 2
                        && distinctContexts
                        && renderErrors == 0
                        && frames >= 3;
                recordResult(
                        "02_singleplayer_hot_join_and_dual_sodium_renderers",
                        ok,
                        String.format("serverPlayers=%d, distinctContexts=%s, p1Sodium!=p2Sodium=%s, renderErrors=%d, frames=%d",
                                serverPlayers, distinctContexts, (p1Sodium != null && p1Sodium != p2Sodium), renderErrors, frames)
                );
                transitionTo(Phase.TEST_03_VIEWPORT_AND_GUI_SETUP);
            }

            case TEST_03_VIEWPORT_AND_GUI_SETUP -> {
                mc.setScreen(new PauseScreen(true));
                try (ContextManager.Scope ignored = ContextManager.push(p2Slot, true)) {
                    mc.setScreen(new PauseScreen(true));
                }
                test03StartFrames = SplitRenderOrchestrator.get().splitFramesRendered();
                transitionTo(Phase.TEST_03_VIEWPORT_AND_GUI_VERIFY);
            }

            case TEST_03_VIEWPORT_AND_GUI_VERIFY -> {
                if (phaseTicks < 5 || SplitRenderOrchestrator.get().splitFramesRendered() < test03StartFrames + 2) return;
                PlayerSlot p1Slot = SplitSessionManager.get().primarySlot();
                ViewportRect p1Rect = p1Slot.viewportRect();
                ViewportRect p2Rect = p2Slot.viewportRect();
                int fullWidth = mc.getWindow().getWidth();
                int fullGuiW = mc.getWindow().getGuiScaledWidth();
                int p1ScreenW = mc.screen != null ? mc.screen.width : -1;
                int p2ScreenW = p2Slot.context().screen() != null ? p2Slot.context().screen().width : -1;
                int postRenderVpW = SplitRenderOrchestrator.get().lastPostRenderViewportWidth();
                int renderErrors = SplitRenderOrchestrator.get().renderErrorCount();

                PostChain p1Blur = ((GameRendererAccessor) mc.gameRenderer).tandem$getBlurEffect();
                PostChain p2Blur = ((GameRendererAccessor) p2Slot.context().gameRenderer()).tandem$getBlurEffect();
                boolean p1BlurMatchesSlot = p1Blur != null
                        && ((PostChainAccessor) p1Blur).tandem$getScreenTarget() == p1Slot.context().renderTarget()
                        && ((PostChainAccessor) p1Blur).tandem$getScreenWidth() == p1Rect.width();
                boolean p2BlurMatchesSlot = p2Blur != null
                        && ((PostChainAccessor) p2Blur).tandem$getScreenTarget() == p2Slot.context().renderTarget()
                        && ((PostChainAccessor) p2Blur).tandem$getScreenWidth() == p2Rect.width();

                boolean viewportsHalf = p1Rect != null && p2Rect != null
                        && p1Rect.width() < fullWidth && p2Rect.width() < fullWidth
                        && Math.abs(p1Rect.width() - p2Rect.width()) <= 2;
                boolean screensSizedToHalf = p1ScreenW > 0 && p1ScreenW < fullGuiW
                        && p2ScreenW > 0 && p2ScreenW < fullGuiW
                        && Math.abs(p1ScreenW - p2ScreenW) <= 2;
                boolean viewportMatchesPostBlur = p2Rect != null && postRenderVpW == p2Rect.width();

                boolean ok = viewportsHalf && screensSizedToHalf && viewportMatchesPostBlur
                        && p1BlurMatchesSlot && p2BlurMatchesSlot && renderErrors == 0;
                recordResult(
                        "03_viewport_layout_and_pause_blur_integrity",
                        ok,
                        String.format("fullW=%d, p1Rect=%s, p2Rect=%s, p1ScreenW=%d, p2ScreenW=%d, postBlurVpW=%d, blurTargetsMatch=(%s,%s), renderErrors=%d",
                                fullWidth, p1Rect, p2Rect, p1ScreenW, p2ScreenW, postRenderVpW, p1BlurMatchesSlot, p2BlurMatchesSlot, renderErrors)
                );
                // Switch P1 to InventoryScreen for Test 04 (Smart Pause) while P2 stays on PauseScreen
                mc.setScreen(new InventoryScreen(mc.player));
                transitionTo(Phase.TEST_04_SMART_PAUSE);
            }

            case TEST_04_SMART_PAUSE -> {
                // Currently P1 has InventoryScreen (not PauseScreen), P2 has PauseScreen
                boolean notPausedWhenOnlyP2Paused = !mc.isPaused()
                        && !SplitSessionManager.get().shouldPauseIntegratedServer(false);
                // If P1 also wants pause while P2 has PauseScreen, Smart Pause SHOULD allow pausing
                boolean pausesWhenBothPaused = SplitSessionManager.get().shouldPauseIntegratedServer(true);
                // Close P1's InventoryScreen so P1 is cleanly in-world
                mc.setScreen(null);
                boolean ok = notPausedWhenOnlyP2Paused && pausesWhenBothPaused;
                recordResult(
                        "04_smart_pause_keeps_server_running",
                        ok,
                        String.format("notPausedWhenOnlyP2Paused=%s, pausesWhenBothPaused=%s",
                                notPausedWhenOnlyP2Paused, pausesWhenBothPaused)
                );
                // Keep P2's PauseScreen open for Test 05!
                transitionTo(Phase.TEST_05_P2_PAUSE_CLOSE_PRESS);
            }

            // --- TEST 05: P2 PauseScreen & InventoryScreen open/close via virtual controller ---
            case TEST_05_P2_PAUSE_CLOSE_PRESS -> {
                if (phaseTicks == 1) {
                    pushVirt(VIRT_P2_UID, Set.of("east"), Map.of()); // B / GUI_BACK press
                } else if (phaseTicks == 2) {
                    pushVirt(VIRT_P2_UID, Set.of("east"), Map.of()); // hold 1 tick
                } else if (phaseTicks >= 3) {
                    pushVirt(VIRT_P2_UID, Set.of(), Map.of()); // release -> JUST_RELEASED
                    transitionTo(Phase.TEST_05_P2_PAUSE_CLOSE_VERIFY);
                }
            }
            case TEST_05_P2_PAUSE_CLOSE_VERIFY -> {
                if (phaseTicks == 1) {
                    pushVirt(VIRT_P2_UID, Set.of(), Map.of());
                    return;
                }
                if (p2Slot.context().screen() != null) {
                    recordResult("05_p2_pause_and_inventory_open_close_via_controller", false,
                            "Step 1 failed: pressing B (east) did not close P2 PauseScreen; screen=" + p2Slot.context().screen().getClass().getSimpleName());
                    clearP2Screen(mc);
                    transitionTo(Phase.TEST_06_MOUSE_ISOLATION_OPEN_PRESS);
                    return;
                }
                transitionTo(Phase.TEST_05_P2_PAUSE_OPEN_PRESS);
            }
            case TEST_05_P2_PAUSE_OPEN_PRESS -> {
                if (phaseTicks == 1) {
                    pushVirt(VIRT_P2_UID, Set.of("start"), Map.of()); // PAUSE
                } else if (phaseTicks == 2) {
                    pushVirt(VIRT_P2_UID, Set.of("start"), Map.of());
                } else if (phaseTicks >= 3) {
                    pushVirt(VIRT_P2_UID, Set.of(), Map.of());
                    transitionTo(Phase.TEST_05_P2_PAUSE_OPEN_VERIFY);
                }
            }
            case TEST_05_P2_PAUSE_OPEN_VERIFY -> {
                if (phaseTicks == 1) {
                    pushVirt(VIRT_P2_UID, Set.of(), Map.of());
                    return;
                }
                if (!(p2Slot.context().screen() instanceof PauseScreen)) {
                    recordResult("05_p2_pause_and_inventory_open_close_via_controller", false,
                            "Step 2 failed: pressing Start did not open P2 PauseScreen; screen=" + p2Slot.context().screen());
                    clearP2Screen(mc);
                    transitionTo(Phase.TEST_06_MOUSE_ISOLATION_OPEN_PRESS);
                    return;
                }
                transitionTo(Phase.TEST_05_P2_PAUSE_RECLOSE_PRESS);
            }
            case TEST_05_P2_PAUSE_RECLOSE_PRESS -> {
                if (phaseTicks == 1) {
                    pushVirt(VIRT_P2_UID, Set.of("east"), Map.of()); // B / GUI_BACK
                } else if (phaseTicks == 2) {
                    pushVirt(VIRT_P2_UID, Set.of("east"), Map.of());
                } else if (phaseTicks >= 3) {
                    pushVirt(VIRT_P2_UID, Set.of(), Map.of());
                    transitionTo(Phase.TEST_05_P2_PAUSE_RECLOSE_VERIFY);
                }
            }
            case TEST_05_P2_PAUSE_RECLOSE_VERIFY -> {
                if (phaseTicks == 1) {
                    pushVirt(VIRT_P2_UID, Set.of(), Map.of());
                    return;
                }
                if (p2Slot.context().screen() != null) {
                    recordResult("05_p2_pause_and_inventory_open_close_via_controller", false,
                            "Step 3 failed: pressing B did not close controller-opened P2 PauseScreen; screen=" + p2Slot.context().screen());
                    clearP2Screen(mc);
                    transitionTo(Phase.TEST_06_MOUSE_ISOLATION_OPEN_PRESS);
                    return;
                }
                transitionTo(Phase.TEST_05_P2_INV_OPEN_PRESS);
            }
            case TEST_05_P2_INV_OPEN_PRESS -> {
                if (phaseTicks == 1) {
                    pushVirt(VIRT_P2_UID, Set.of("north"), Map.of()); // Y / INVENTORY
                } else if (phaseTicks == 2) {
                    pushVirt(VIRT_P2_UID, Set.of("north"), Map.of());
                } else if (phaseTicks >= 3) {
                    pushVirt(VIRT_P2_UID, Set.of(), Map.of());
                    transitionTo(Phase.TEST_05_P2_INV_OPEN_VERIFY);
                }
            }
            case TEST_05_P2_INV_OPEN_VERIFY -> {
                if (phaseTicks == 1) {
                    pushVirt(VIRT_P2_UID, Set.of(), Map.of());
                    return;
                }
                if (phaseTicks < 3) return;
                boolean isInv = p2Slot.context().screen() instanceof InventoryScreen;
                boolean vmouseOn = ControlifyBridge.isVirtualMouseEnabled(p2Slot.context().controlifySession());
                if (!isInv || !vmouseOn) {
                    recordResult("05_p2_pause_and_inventory_open_close_via_controller", false,
                            "Step 4 failed: pressing Y (north) open inventory -> isInv=" + isInv + ", vmouseEnabled=" + vmouseOn
                                    + ", screen=" + p2Slot.context().screen());
                    clearP2Screen(mc);
                    transitionTo(Phase.TEST_06_MOUSE_ISOLATION_OPEN_PRESS);
                    return;
                }
                transitionTo(Phase.TEST_05_P2_INV_CLOSE_PRESS);
            }
            case TEST_05_P2_INV_CLOSE_PRESS -> {
                if (phaseTicks == 1) {
                    pushVirt(VIRT_P2_UID, Set.of("east"), Map.of()); // B / GUI_BACK
                } else if (phaseTicks == 2) {
                    pushVirt(VIRT_P2_UID, Set.of("east"), Map.of());
                } else if (phaseTicks >= 3) {
                    pushVirt(VIRT_P2_UID, Set.of(), Map.of());
                    transitionTo(Phase.TEST_05_P2_INV_CLOSE_VERIFY);
                }
            }
            case TEST_05_P2_INV_CLOSE_VERIFY -> {
                if (phaseTicks == 1) {
                    pushVirt(VIRT_P2_UID, Set.of(), Map.of());
                    return;
                }
                boolean closed = p2Slot.context().screen() == null;
                boolean vmouseOff = !ControlifyBridge.isVirtualMouseEnabled(p2Slot.context().controlifySession());
                recordResult(
                        "05_p2_pause_and_inventory_open_close_via_controller",
                        closed && vmouseOff,
                        String.format("Pause close->open->close + Inventory open->vmouse->close: closed=%s, vmouseOff=%s, screen=%s",
                                closed, vmouseOff, p2Slot.context().screen())
                );
                clearP2Screen(mc);
                // Kick off Test 05b: Open PauseScreen on P2 and click focused "Back to Game" button with A (south / GUI_PRESS)
                transitionTo(Phase.TEST_05B_P2_PAUSE_OPEN_FOR_CLICK);
            }

            case TEST_05B_P2_PAUSE_OPEN_FOR_CLICK -> {
                if (phaseTicks == 1) {
                    pushVirt(VIRT_P2_UID, Set.of("start"), Map.of());
                } else if (phaseTicks == 2) {
                    pushVirt(VIRT_P2_UID, Set.of("start"), Map.of());
                } else if (phaseTicks == 3) {
                    pushVirt(VIRT_P2_UID, Set.of(), Map.of());
                } else if (phaseTicks == 4) {
                    pushVirt(VIRT_P2_UID, Set.of(), Map.of());
                } else if (phaseTicks >= 5) {
                    if (!(p2Slot.context().screen() instanceof PauseScreen)) {
                        recordResult("05b_p2_pause_screen_button_click_via_controller", false,
                                "Failed to open PauseScreen before A-button click; screen=" + p2Slot.context().screen());
                        clearP2Screen(mc);
                        transitionTo(Phase.TEST_06_MOUSE_ISOLATION_OPEN_PRESS);
                        return;
                    }
                    transitionTo(Phase.TEST_05B_P2_PAUSE_CLICK_RESUME);
                }
            }
            case TEST_05B_P2_PAUSE_CLICK_RESUME -> {
                if (phaseTicks == 1) {
                    pushVirt(VIRT_P2_UID, Set.of("south"), Map.of()); // A / GUI_PRESS on focused Back to Game
                } else if (phaseTicks == 2) {
                    pushVirt(VIRT_P2_UID, Set.of("south"), Map.of());
                } else if (phaseTicks >= 3) {
                    pushVirt(VIRT_P2_UID, Set.of(), Map.of()); // release -> JUST_RELEASED triggers button press
                    transitionTo(Phase.TEST_05B_P2_PAUSE_CLICK_VERIFY);
                }
            }
            case TEST_05B_P2_PAUSE_CLICK_VERIFY -> {
                if (phaseTicks == 1) {
                    pushVirt(VIRT_P2_UID, Set.of(), Map.of());
                    return;
                }
                boolean closed = p2Slot.context().screen() == null;
                recordResult(
                        "05b_p2_pause_screen_button_click_via_controller",
                        closed,
                        "Pressing A (south) on PauseScreen 'Back to Game' -> screen=" + p2Slot.context().screen()
                );
                clearP2Screen(mc);
                transitionTo(Phase.TEST_06_MOUSE_ISOLATION_OPEN_PRESS);
            }

            // --- TEST 06: Mouse cursor & grab isolation between P1 and P2 InventoryScreen ---
            case TEST_06_MOUSE_ISOLATION_OPEN_PRESS -> {
                if (phaseTicks == 1) {
                    MouseHandlerAccessor mh = (MouseHandlerAccessor) mc.mouseHandler;
                    mh.tandem$setMouseGrabbed(true);
                    mh.tandem$setXpos(222.0);
                    mh.tandem$setYpos(188.0);
                    pushVirt(VIRT_P2_UID, Set.of("north"), Map.of()); // Open P2 inventory via controller
                } else if (phaseTicks == 3) {
                    pushVirt(VIRT_P2_UID, Set.of(), Map.of());
                } else if (phaseTicks == 5) {
                    // Move P2's virtual mouse cursor right via live per-frame stick state (without advancing 20 TPS stateNow)
                    pushVirtFrame(VIRT_P2_UID, Set.of(), Map.of("left_stick_right", 1.0f));
                } else if (phaseTicks >= 8) {
                    pushVirtFrame(VIRT_P2_UID, Set.of(), Map.of());
                    transitionTo(Phase.TEST_06_MOUSE_ISOLATION_VERIFY);
                }
            }
            case TEST_06_MOUSE_ISOLATION_VERIFY -> {
                if (phaseTicks < 4) return;
                MouseHandlerAccessor p1Mh = (MouseHandlerAccessor) mc.mouseHandler;
                boolean p1StillGrabbed = p1Mh.tandem$isMouseGrabbed();
                double p1X = p1Mh.tandem$getXpos();
                double p1Y = p1Mh.tandem$getYpos();
                boolean distinctMouseHandlers = mc.mouseHandler != p2Slot.context().mouseHandler();

                double p2X, p2Y;
                boolean p2Grabbed;
                try (ContextManager.Scope ignored = ContextManager.push(p2Slot, true)) {
                    MouseHandlerAccessor p2Mh = (MouseHandlerAccessor) mc.mouseHandler;
                    p2X = p2Mh.tandem$getXpos();
                    p2Y = p2Mh.tandem$getYpos();
                    p2Grabbed = p2Mh.tandem$isMouseGrabbed();
                }

                boolean p1Unchanged = p1StillGrabbed && Math.abs(p1X - 222.0) < 0.01 && Math.abs(p1Y - 188.0) < 0.01;
                boolean p2MovedSmoothlyRight = p2X > 345.0; // started at ~319 (center of 638w split pane), pushed right for 3 ticks
                boolean p2Isolated = p2MovedSmoothlyRight && (Math.abs(p2X - 222.0) > 1.0 || Math.abs(p2Y - 188.0) > 1.0) && !p2Grabbed;
                boolean p2HasInv = p2Slot.context().screen() instanceof InventoryScreen;
                boolean distinctToasts = mc.getToasts() != p2Slot.context().toast();
                boolean primaryKbOnly = ControlifyBridge.isPrimaryInKeyboardMouseMode();
                boolean ok = distinctMouseHandlers && distinctToasts && primaryKbOnly && p1Unchanged && p2Isolated && p2HasInv;
                recordResult(
                        "06_mouse_toast_and_kbm_primary_isolation",
                        ok,
                        String.format("distinctMH=%s, distinctToasts=%s, primaryKbOnly=%s, p1=(grab=%s, %.1f, %.1f), p2=(grab=%s, %.1f, %.1f, inv=%s)",
                                distinctMouseHandlers, distinctToasts, primaryKbOnly, p1StillGrabbed, p1X, p1Y, p2Grabbed, p2X, p2Y, p2HasInv)
                );
                transitionTo(Phase.TEST_06_MOUSE_ISOLATION_CLOSE_PRESS);
            }
            case TEST_06_MOUSE_ISOLATION_CLOSE_PRESS -> {
                if (phaseTicks == 1) {
                    // Simulate a quick between-tick tap of B (east): pressed and released on render frames
                    // before the 20 TPS tick snapshot arrives, verifying button press latching never drops taps.
                    pushVirtFrame(VIRT_P2_UID, Set.of("east"), Map.of());
                    pushVirtFrame(VIRT_P2_UID, Set.of(), Map.of());
                    pushVirt(VIRT_P2_UID, Set.of(), Map.of());
                } else if (phaseTicks == 2) {
                    pushVirt(VIRT_P2_UID, Set.of(), Map.of());
                } else if (phaseTicks >= 3) {
                    pushVirt(VIRT_P2_UID, Set.of(), Map.of());
                    transitionTo(Phase.TEST_06_MOUSE_ISOLATION_CLEANUP);
                }
            }
            case TEST_06_MOUSE_ISOLATION_CLEANUP -> {
                if (phaseTicks < 2) return;
                boolean closedByLatchedTap = p2Slot.context().screen() == null;
                recordResult(
                        "06b_between_tick_button_latch_closes_screen",
                        closedByLatchedTap,
                        "p2ScreenAfterLatchedEastTap=" + (p2Slot.context().screen() == null ? "null" : p2Slot.context().screen().getClass().getSimpleName())
                );
                clearP2Screen(mc);
                transitionTo(Phase.TEST_07_FOV_AND_HAND_SETUP);
            }

            // --- TEST 07: FOV, hand swing, and key state isolation ---
            case TEST_07_FOV_AND_HAND_SETUP -> {
                if (phaseTicks == 1) {
                    mc.player.setSprinting(true);
                    mc.player.swing(InteractionHand.MAIN_HAND);
                    mc.options.keyAttack.setDown(true);
                    ((KeyMappingAccessor) mc.options.keyAttack).tandem$setClickCount(1);
                    mc.options.keyUp.setDown(true);
                } else if (phaseTicks >= 8) {
                    transitionTo(Phase.TEST_07_FOV_AND_HAND_VERIFY);
                }
            }
            case TEST_07_FOV_AND_HAND_VERIFY -> {
                GameRendererAccessor p1Gr = (GameRendererAccessor) mc.gameRenderer;
                GameRendererAccessor p2Gr = (GameRendererAccessor) p2Slot.context().gameRenderer();
                float p1Fov = p1Gr.tandem$getFov();
                float p2Fov = p2Gr.tandem$getFov();
                boolean p2Swinging = p2Slot.context().player().swinging;
                boolean distinctGameRenderers = mc.gameRenderer != p2Slot.context().gameRenderer();
                boolean distinctHandRenderers = p1Gr.tandem$getItemInHandRenderer() != p2Gr.tandem$getItemInHandRenderer();

                boolean p2KeyAttackIsolated;
                boolean p2KeyUpIsolated;
                try (ContextManager.Scope ignored = ContextManager.push(p2Slot, false)) {
                    p2KeyAttackIsolated = !mc.options.keyAttack.isDown()
                            && ((KeyMappingAccessor) mc.options.keyAttack).tandem$getClickCount() == 0;
                    p2KeyUpIsolated = !mc.options.keyUp.isDown();
                }

                // Release P1 inputs
                mc.player.setSprinting(false);
                mc.options.keyAttack.setDown(false);
                ((KeyMappingAccessor) mc.options.keyAttack).tandem$setClickCount(0);
                mc.options.keyUp.setDown(false);

                boolean ok = distinctGameRenderers
                        && p1Fov > 1.005f
                        && Math.abs(p2Fov - 1.0f) < 0.005f
                        && !p2Swinging
                        && distinctHandRenderers
                        && p2KeyAttackIsolated
                        && p2KeyUpIsolated;
                recordResult(
                        "07_fov_hand_and_key_state_isolation",
                        ok,
                        String.format("distinctGR=%s, p1Fov=%.4f, p2Fov=%.4f, p2Swinging=%s, distinctHand=%s, p2KeysIsolated=(%s,%s)",
                                distinctGameRenderers, p1Fov, p2Fov, p2Swinging, distinctHandRenderers, p2KeyAttackIsolated, p2KeyUpIsolated)
                );
                transitionTo(Phase.TEST_07B_F5_AND_F1_ISOLATION);
            }

            // --- TEST 07b: F5 perspective, F1 HUD hide, and Smooth Camera isolation ---
            case TEST_07B_F5_AND_F1_ISOLATION -> {
                if (phaseTicks == 1) {
                    // P1 hides HUD (F1) while staying FIRST_PERSON
                    mc.options.hideGui = true;
                    mc.options.setCameraType(CameraType.FIRST_PERSON);
                    mc.options.smoothCamera = false;
                    // P2 toggles perspective (F5 -> THIRD_PERSON_BACK) and smoothCamera via P2's context
                    try (ContextManager.Scope ignored = ContextManager.push(p2Slot, true)) {
                        mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
                        mc.options.smoothCamera = true;
                    }
                } else if (phaseTicks >= 4) {
                    CameraType p1Cam = mc.options.getCameraType();
                    boolean p1HideGui = mc.options.hideGui;
                    boolean p1Smooth = mc.options.smoothCamera;

                    CameraType p2Cam;
                    boolean p2HideGui;
                    boolean p2Smooth;
                    try (ContextManager.Scope ignored = ContextManager.push(p2Slot, true)) {
                        p2Cam = mc.options.getCameraType();
                        p2HideGui = mc.options.hideGui;
                        p2Smooth = mc.options.smoothCamera;
                    }

                    // Restore defaults
                    mc.options.hideGui = false;
                    try (ContextManager.Scope ignored = ContextManager.push(p2Slot, true)) {
                        mc.options.setCameraType(CameraType.FIRST_PERSON);
                        mc.options.smoothCamera = false;
                    }

                    boolean ok = p1Cam == CameraType.FIRST_PERSON
                            && p2Cam == CameraType.THIRD_PERSON_BACK
                            && p1HideGui
                            && !p2HideGui
                            && !p1Smooth
                            && p2Smooth;
                    recordResult(
                            "07b_f5_perspective_f1_hud_and_smooth_camera_isolation",
                            ok,
                            String.format("p1=(cam=%s, hideGui=%s, smooth=%s), p2=(cam=%s, hideGui=%s, smooth=%s)",
                                    p1Cam, p1HideGui, p1Smooth, p2Cam, p2HideGui, p2Smooth)
                    );
                    transitionTo(Phase.TEST_08_P2_MOVEMENT_START);
                }
            }

            // --- TEST 08: P2 virtual controller movement & look isolation ---
            case TEST_08_P2_MOVEMENT_START -> {
                if (phaseTicks == 1) {
                    // Wait a tick for P1 velocity to settle, record starting poses
                    mc.player.setDeltaMovement(0, mc.player.getDeltaMovement().y, 0);
                    p2Slot.context().player().setDeltaMovement(0, p2Slot.context().player().getDeltaMovement().y, 0);
                } else if (phaseTicks == 3) {
                    p1StartX = mc.player.getX();
                    p1StartZ = mc.player.getZ();
                    p1StartYaw = mc.player.getYRot();
                    p2StartX = p2Slot.context().player().getX();
                    p2StartZ = p2Slot.context().player().getZ();
                    p2StartYaw = p2Slot.context().player().getYRot();
                    pushVirt(VIRT_P2_UID, Set.of(), Map.of(
                            "left_stick_up", 1.0f,
                            "right_stick_right", 1.0f
                    ));
                } else if (phaseTicks >= 18) {
                    pushVirt(VIRT_P2_UID, Set.of(), Map.of());
                    transitionTo(Phase.TEST_08_P2_MOVEMENT_VERIFY);
                }
            }
            case TEST_08_P2_MOVEMENT_VERIFY -> {
                double p1Dist = Math.hypot(mc.player.getX() - p1StartX, mc.player.getZ() - p1StartZ);
                float p1DeltaYaw = Math.abs(mc.player.getYRot() - p1StartYaw);
                double p2Dist = Math.hypot(p2Slot.context().player().getX() - p2StartX, p2Slot.context().player().getZ() - p2StartZ);
                float p2DeltaYaw = Math.abs(p2Slot.context().player().getYRot() - p2StartYaw);

                boolean ok = p2Dist > 0.2 && p2DeltaYaw > 5.0f && p1Dist < 0.05 && p1DeltaYaw < 0.05f;
                recordResult(
                        "08_p2_movement_and_look_isolation",
                        ok,
                        String.format("p2Moved=%.3f, p2DeltaYaw=%.2f, p1Moved=%.3f, p1DeltaYaw=%.2f",
                                p2Dist, p2DeltaYaw, p1Dist, p1DeltaYaw)
                );
                transitionTo(Phase.TEST_08_P1_MOVEMENT_START);
            }
            case TEST_08_P1_MOVEMENT_START -> {
                if (phaseTicks == 1) {
                    // Push another empty controller frame and face P1 away from P2 so P1 cannot physically bump P2
                    pushVirt(VIRT_P2_UID, Set.of(), Map.of());
                    mc.player.setYRot(180.0f);
                    p2Slot.context().player().setDeltaMovement(0, p2Slot.context().player().getDeltaMovement().y, 0);
                } else if (phaseTicks == 6) {
                    p1StartX = mc.player.getX();
                    p1StartZ = mc.player.getZ();
                    p2StartX = p2Slot.context().player().getX();
                    p2StartZ = p2Slot.context().player().getZ();
                    mc.options.keyUp.setDown(true);
                } else if (phaseTicks >= 18) {
                    mc.options.keyUp.setDown(false);
                    transitionTo(Phase.TEST_08_P1_MOVEMENT_VERIFY);
                }
            }
            case TEST_08_P1_MOVEMENT_VERIFY -> {
                double p1Dist = Math.hypot(mc.player.getX() - p1StartX, mc.player.getZ() - p1StartZ);
                double p2Dist = Math.hypot(p2Slot.context().player().getX() - p2StartX, p2Slot.context().player().getZ() - p2StartZ);
                float p2ForwardImpulse = p2Slot.context().player().input.forwardImpulse;
                boolean ok = p1Dist > 0.2 && p2Dist < 0.05 && Math.abs(p2ForwardImpulse) < 0.001f;
                recordResult(
                        "08b_p1_keyboard_movement_does_not_move_p2",
                        ok,
                        String.format("p1Moved=%.3f, p2Moved=%.3f, p2ForwardImpulse=%.3f", p1Dist, p2Dist, p2ForwardImpulse)
                );

                transitionTo(Phase.TEST_08C_P2_JUMP_ATTACK_START);
            }

            case TEST_08C_P2_JUMP_ATTACK_START -> {
                if (phaseTicks == 1) {
                    p2StartY = p2Slot.context().player().getY();
                    p2ObservedJump = false;
                    p2ObservedSwing = false;
                    p1ObservedSwingDuringP2Attack = false;
                    pushVirt(VIRT_P2_UID, Set.of("south"), Map.of("right_trigger", 1.0f)); // A (Jump) + RT (Attack)
                } else if (phaseTicks <= 4) {
                    pushVirt(VIRT_P2_UID, Set.of("south"), Map.of("right_trigger", 1.0f));
                } else if (phaseTicks == 5) {
                    pushVirt(VIRT_P2_UID, Set.of(), Map.of());
                } else {
                    pushVirt(VIRT_P2_UID, Set.of(), Map.of());
                }

                if (p2Slot.context().player().getY() - p2StartY > 0.15) {
                    p2ObservedJump = true;
                }
                if (p2Slot.context().player().swinging) {
                    p2ObservedSwing = true;
                }
                if (mc.player.swinging) {
                    p1ObservedSwingDuringP2Attack = true;
                }

                if (phaseTicks >= 8) {
                    transitionTo(Phase.TEST_08C_P2_JUMP_ATTACK_VERIFY);
                }
            }
            case TEST_08C_P2_JUMP_ATTACK_VERIFY -> {
                boolean p1OnGround = mc.player.onGround();
                boolean ok = p2ObservedJump && p2ObservedSwing && !p1ObservedSwingDuringP2Attack && p1OnGround;
                recordResult(
                        "08c_p2_jump_and_attack_isolation",
                        ok,
                        String.format("p2Jumped=%s, p2Swung=%s, p1Swung=%s, p1OnGround=%s",
                                p2ObservedJump, p2ObservedSwing, p1ObservedSwingDuringP2Attack, p1OnGround)
                );

                transitionTo(Phase.TEST_08D_GLOWING_AND_DEATH_START);
            }

            // --- TEST 08d: Glowing entity outline targets & simultaneous P1+P2 death / DeathScreen / respawn ---
            case TEST_08D_GLOWING_AND_DEATH_START -> {
                if (phaseTicks == 1) {
                    deathBothScreensObserved = false;
                    deathP1EntityTargetReady = false;
                    deathP2EntityTargetReady = false;
                    deathErrorsBefore = SplitRenderOrchestrator.get().renderErrorCount();
                    deathLeaksBefore = SplitRenderOrchestrator.get().matrixStackLeaksRecovered();

                    IntegratedServer server = mc.getSingleplayerServer();
                    if (server != null) {
                        server.execute(() -> {
                            List<ServerPlayer> players = server.getPlayerList().getPlayers();
                            if (players.size() >= 2) {
                                ServerPlayer sp1 = players.get(0);
                                ServerPlayer sp2 = players.get(1);
                                // Place P1 and P2 facing each other 3 blocks apart and apply GLOWING to both
                                // so both LevelRenderers exercise OutlineBufferSource + entityTarget()!
                                double baseY = sp1.getY();
                                sp1.teleportTo(sp1.serverLevel(), 0.5, baseY, 0.5, 0.0f, 0.0f);
                                sp2.teleportTo(sp2.serverLevel(), 0.5, baseY, 3.5, 180.0f, 0.0f);
                                sp1.addEffect(new MobEffectInstance(MobEffects.GLOWING, 200, 0, false, false));
                                sp2.addEffect(new MobEffectInstance(MobEffects.GLOWING, 200, 0, false, false));
                            }
                        });
                    }
                } else if (phaseTicks == 8) {
                    deathP1EntityTargetReady = mc.levelRenderer != null && mc.levelRenderer.entityTarget() != null;
                    deathP2EntityTargetReady = p2Slot.context().levelRenderer() != null
                            && p2Slot.context().levelRenderer().entityTarget() != null;
                    // Kill both players on the exact same server tick!
                    IntegratedServer server = mc.getSingleplayerServer();
                    if (server != null) {
                        server.execute(() -> {
                            for (ServerPlayer sp : server.getPlayerList().getPlayers()) {
                                sp.kill();
                            }
                        });
                    }
                } else if (phaseTicks >= 12 && phaseTicks < 34) {
                    if (mc.screen instanceof DeathScreen && p2Slot.context().screen() instanceof DeathScreen) {
                        deathBothScreensObserved = true;
                    }
                } else if (phaseTicks >= 34) {
                    if (mc.screen instanceof DeathScreen && p2Slot.context().screen() instanceof DeathScreen) {
                        deathBothScreensObserved = true;
                    }
                    // Respawn both players simultaneously
                    if (mc.player != null) {
                        mc.player.respawn();
                    }
                    try (ContextManager.Scope ignored = ContextManager.push(p2Slot, true)) {
                        if (mc.player != null) {
                            mc.player.respawn();
                        }
                    }
                    transitionTo(Phase.TEST_08D_GLOWING_AND_DEATH_WAIT_RESPAWN);
                }
            }
            case TEST_08D_GLOWING_AND_DEATH_WAIT_RESPAWN -> {
                boolean p1Alive = mc.player != null && !mc.player.isDeadOrDying() && mc.screen == null;
                boolean p2Alive = p2Slot.context().player() != null
                        && !p2Slot.context().player().isDeadOrDying()
                        && p2Slot.context().screen() == null;
                if ((p1Alive && p2Alive && phaseTicks >= 8) || phaseTicks >= 60) {
                    int newRenderErrors = SplitRenderOrchestrator.get().renderErrorCount() - deathErrorsBefore;
                    int newMatrixLeaks = SplitRenderOrchestrator.get().matrixStackLeaksRecovered() - deathLeaksBefore;
                    IntegratedServer server = mc.getSingleplayerServer();
                    if (server != null) {
                        server.execute(() -> {
                            for (ServerPlayer sp : server.getPlayerList().getPlayers()) {
                                sp.removeEffect(MobEffects.GLOWING);
                            }
                        });
                    }
                    boolean ok = deathP1EntityTargetReady
                            && deathP2EntityTargetReady
                            && deathBothScreensObserved
                            && p1Alive
                            && p2Alive
                            && newRenderErrors == 0
                            && newMatrixLeaks == 0;
                    recordResult(
                            "08d_glowing_outline_and_simultaneous_death",
                            ok,
                            String.format("entityTarget=(p1=%s,p2=%s), bothDeathScreens=%s, respawned=(p1=%s,p2=%s), renderErrors=%d, matrixLeaks=%d",
                                    deathP1EntityTargetReady, deathP2EntityTargetReady, deathBothScreensObserved,
                                    p1Alive, p2Alive, newRenderErrors, newMatrixLeaks)
                    );
                    transitionTo(Phase.TEST_08E_FTB_QUESTS_OPEN);
                }
            }

            // --- TEST 08e (optional): FTB Quests controller Virtual Mouse navigation & B-back close ---
            case TEST_08E_FTB_QUESTS_OPEN -> {
                if (phaseTicks == 1) {
                    if (!isFtbQuestsLoaded()) {
                        startThreePlayerJoinTest();
                        return;
                    }
                    ftbQuestsOpened = false;
                    ftbQuestsVmouseEnabled = false;
                    ftbQuestsCursorStartX = -1.0;
                    ftbQuestsCursorMovedX = -1.0;
                    try (ContextManager.Scope ignored = ContextManager.push(p2Slot, true)) {
                        ftbQuestsOpened = tryOpenFtbQuestScreen();
                        if (ftbQuestsOpened && mc.screen != null) {
                            ftbQuestsCursorStartX = ((MouseHandlerAccessor) mc.mouseHandler).tandem$getXpos();
                            ftbQuestsVmouseEnabled = isControlifyVmouseEnabled();
                        }
                    }
                } else if (phaseTicks == 3) {
                    pushVirtFrame(VIRT_P2_UID, Set.of(), Map.of("left_stick_right", 1.0f));
                } else if (phaseTicks >= 7) {
                    pushVirtFrame(VIRT_P2_UID, Set.of(), Map.of());
                    try (ContextManager.Scope ignored = ContextManager.push(p2Slot, true)) {
                        ftbQuestsCursorMovedX = ((MouseHandlerAccessor) mc.mouseHandler).tandem$getXpos();
                        ftbQuestsVmouseEnabled = ftbQuestsVmouseEnabled || isControlifyVmouseEnabled();
                    }
                    // Press B (east) to close via FtbLibraryScreenProcessor.onVirtualMouseBack
                    pushVirt(VIRT_P2_UID, Set.of("east"), Map.of());
                    transitionTo(Phase.TEST_08E_FTB_QUESTS_VERIFY_AND_CLOSE);
                }
            }
            case TEST_08E_FTB_QUESTS_VERIFY_AND_CLOSE -> {
                if (phaseTicks == 2) {
                    pushVirt(VIRT_P2_UID, Set.of(), Map.of());
                } else if (phaseTicks >= 6) {
                    boolean closedByBack = p2Slot.context().screen() == null;
                    boolean cursorMoved = ftbQuestsCursorMovedX > ftbQuestsCursorStartX + 10.0;
                    boolean ok = ftbQuestsOpened && ftbQuestsVmouseEnabled && cursorMoved && closedByBack;
                    recordResult(
                            "08e_ftb_quests_controller_navigation",
                            ok,
                            String.format("opened=%s, vmouseEnabled=%s, cursorX=(%.1f->%.1f), closedByBack=%s",
                                    ftbQuestsOpened, ftbQuestsVmouseEnabled, ftbQuestsCursorStartX, ftbQuestsCursorMovedX, closedByBack)
                    );
                    clearP2Screen(mc);
                    startThreePlayerJoinTest();
                }
            }

            // --- TEST 09: 3-player hot-join & layout cycling ---
            case TEST_09_THREE_PLAYER_JOIN_WAIT -> {
                if (p3Slot.connectionState() == ConnectionState.CONNECTED && p3Slot.isInWorld()) {
                    layoutCycleIndex = 0;
                    TandemConfig.get().setLayoutMode(LAYOUTS_TO_TEST[0]);
                    SplitSessionManager.get().recomputeLayout();
                    transitionTo(Phase.TEST_09_LAYOUT_CYCLE);
                } else if (phaseTicks > 200) {
                    recordResult("09_three_player_hot_join_and_layout_cycling", false,
                            "Timed out waiting for P3 to connect: state=" + p3Slot.connectionState());
                    transitionTo(Phase.TEST_11_HOT_LEAVE_START);
                }
            }
            case TEST_09_LAYOUT_CYCLE -> {
                if (phaseTicks % 4 == 0) {
                    layoutCycleIndex++;
                    if (layoutCycleIndex < LAYOUTS_TO_TEST.length) {
                        TandemConfig.get().setLayoutMode(LAYOUTS_TO_TEST[layoutCycleIndex]);
                        SplitSessionManager.get().recomputeLayout();
                    } else {
                        IntegratedServer server = mc.getSingleplayerServer();
                        int serverPlayers = server != null ? server.getPlayerList().getPlayerCount() : -1;
                        int renderErrors = SplitRenderOrchestrator.get().renderErrorCount();
                        boolean allValidRects = SplitSessionManager.get().renderableSlots().stream()
                                .allMatch(s -> s.viewportRect() != null && s.viewportRect().width() > 0 && s.viewportRect().height() > 0);
                        TandemConfig.get().setLayoutMode(SplitLayoutMode.AUTO);
                        SplitSessionManager.get().recomputeLayout();

                        boolean ok = serverPlayers == 3 && renderErrors == 0 && allValidRects;
                        recordResult(
                                "09_three_player_hot_join_and_layout_cycling",
                                ok,
                                String.format("serverPlayers=%d, allValidRects=%s, renderErrors=%d",
                                        serverPlayers, allValidRects, renderErrors)
                        );
                        // Open PauseScreen on P1 in 3-player GRID_2X2 so Test 09b verifies BOTH
                        // Smart Pause (mc.isPaused() == false!) AND clicking the Split-Screen button with P1's OS mouse!
                        mc.setScreen(new PauseScreen(true));
                        transitionTo(Phase.TEST_09B_HUB_SCREEN_VERIFY);
                    }
                }
            }

            case TEST_09B_HUB_SCREEN_VERIFY -> {
                if (phaseTicks == 2 && mc.screen instanceof PauseScreen pauseScreen) {
                    // Find the Split-Screen button on P1's PauseScreen and click its exact screen pixel via MouseHandler.onPress!
                    net.minecraft.client.gui.components.Button splitBtn = null;
                    for (var child : pauseScreen.children()) {
                        if (child instanceof net.minecraft.client.gui.components.Button btn
                                && btn.getMessage().getString().contains("Split-Screen")) {
                            splitBtn = btn;
                            break;
                        }
                    }
                    if (splitBtn != null) {
                        PlayerSlot p1Slot = SplitSessionManager.get().primarySlot();
                        ViewportRect r = p1Slot.viewportRect();
                        double guiScale = dev.tandemcraft.context.ViewportOverride.computeEffectiveGuiScale(
                                r.width(), r.height(), mc.getWindow().getGuiScale(), p1Slot.guiScaleOverride());
                        double clickX = (splitBtn.getX() + splitBtn.getWidth() / 2.0) * guiScale;
                        double clickY = (splitBtn.getY() + splitBtn.getHeight() / 2.0) * guiScale;
                        MouseHandlerAccessor mh = (MouseHandlerAccessor) mc.mouseHandler;
                        mh.tandem$setMouseGrabbed(false);
                        mh.tandem$setXpos(clickX);
                        mh.tandem$setYpos(clickY);
                        long win = mc.getWindow().getWindow();
                        mh.tandem$invokeOnPress(win, 0, 1, 0);
                        mh.tandem$invokeOnPress(win, 0, 0, 0);
                    }
                    return;
                }
                if (phaseTicks < 5) return;
                boolean isHubOpen = mc.screen instanceof SplitScreenHubScreen;
                boolean notPausedDuringP1Menu = !mc.isPaused();
                int renderErrors = SplitRenderOrchestrator.get().renderErrorCount();
                mc.setScreen(null);
                recordResult(
                        "09b_3p_p1_esc_mouse_click_opens_hub_without_pausing",
                        isHubOpen && notPausedDuringP1Menu && renderErrors == 0,
                        String.format("hubOpenedByMouseClick=%s, mcNotPaused=%s, renderErrors=%d",
                                isHubOpen, notPausedDuringP1Menu, renderErrors)
                );
                transitionTo(Phase.TEST_09C_3P_CROSS_ISOLATION_SETUP);
            }

            // --- TEST 09c: 3-player cross-controller + Esc/B menu isolation ---
            case TEST_09C_3P_CROSS_ISOLATION_SETUP -> {
                if (phaseTicks == 1) {
                    // Separate players on the server so player-to-player collision cannot bump idle players.
                    IntegratedServer server = mc.getSingleplayerServer();
                    if (server != null) {
                        server.execute(() -> {
                            var list = server.getPlayerList().getPlayers();
                            for (int i = 0; i < list.size(); i++) {
                                var sp = list.get(i);
                                sp.teleportTo(i * 12.0, -60.0, 0.0);
                            }
                        });
                    }
                    // Open PauseScreen on P1 AND PauseScreen on P3 while P2 is in-world
                    mc.setScreen(new PauseScreen(true));
                    try (ContextManager.Scope ignored = ContextManager.push(p3Slot, true)) {
                        mc.setScreen(new PauseScreen(true));
                    }
                    mc.player.setDeltaMovement(0, mc.player.getDeltaMovement().y, 0);
                    p2Slot.context().player().setDeltaMovement(0, p2Slot.context().player().getDeltaMovement().y, 0);
                    p3Slot.context().player().setDeltaMovement(0, p3Slot.context().player().getDeltaMovement().y, 0);
                    pushVirt(VIRT_P2_UID, Set.of(), Map.of());
                    pushVirt(VIRT_P3_UID, Set.of(), Map.of());
                } else if (phaseTicks >= 8) {
                    p1StartX = mc.player.getX();
                    p1StartZ = mc.player.getZ();
                    p1StartYaw = mc.player.getYRot();
                    p2StartX = p2Slot.context().player().getX();
                    p2StartZ = p2Slot.context().player().getZ();
                    p2StartYaw = p2Slot.context().player().getYRot();
                    p3StartX = p3Slot.context().player().getX();
                    p3StartZ = p3Slot.context().player().getZ();
                    p3StartYaw = p3Slot.context().player().getYRot();
                    transitionTo(Phase.TEST_09C_3P_CROSS_ISOLATION_P2_INPUT);
                }
            }
            case TEST_09C_3P_CROSS_ISOLATION_P2_INPUT -> {
                // Press B (east / GUI_BACK) + move & look on P2 while P1 and P3 have PauseScreen open
                if (phaseTicks <= 3) {
                    pushVirt(VIRT_P2_UID, Set.of("east"), Map.of("left_stick_up", 1.0f, "right_stick_right", 1.0f));
                } else if (phaseTicks <= 12) {
                    pushVirt(VIRT_P2_UID, Set.of(), Map.of("left_stick_up", 1.0f, "right_stick_right", 1.0f));
                } else if (phaseTicks == 13) {
                    pushVirt(VIRT_P2_UID, Set.of(), Map.of());
                } else if (phaseTicks >= 15) {
                    p3TestP1PausedAfterP2Back = mc.screen instanceof PauseScreen;
                    p3TestP3PausedAfterP2Back = p3Slot.context().screen() instanceof PauseScreen;

                    double p1Dist = Math.hypot(mc.player.getX() - p1StartX, mc.player.getZ() - p1StartZ);
                    float p1Yaw = Math.abs(mc.player.getYRot() - p1StartYaw);
                    double p2Dist = Math.hypot(p2Slot.context().player().getX() - p2StartX, p2Slot.context().player().getZ() - p2StartZ);
                    float p2Yaw = Math.abs(p2Slot.context().player().getYRot() - p2StartYaw);
                    double p3Dist = Math.hypot(p3Slot.context().player().getX() - p3StartX, p3Slot.context().player().getZ() - p3StartZ);
                    float p3Yaw = Math.abs(p3Slot.context().player().getYRot() - p3StartYaw);

                    if (!(p3TestP1PausedAfterP2Back && p3TestP3PausedAfterP2Back
                            && p2Dist > 0.15 && p2Yaw > 3.0f
                            && p1Dist < 0.05 && p1Yaw < 0.05f
                            && p3Dist < 0.05 && p3Yaw < 0.05f)) {
                        recordResult("09c_3p_cross_controller_and_esc_isolation", false,
                                String.format("P2 phase failed: p1Paused=%s, p3Paused=%s, p1=(%.3f,%.2f), p2=(%.3f,%.2f), p3=(%.3f,%.2f)",
                                        p3TestP1PausedAfterP2Back, p3TestP3PausedAfterP2Back,
                                        p1Dist, p1Yaw, p2Dist, p2Yaw, p3Dist, p3Yaw));
                        mc.setScreen(null);
                        try (ContextManager.Scope ignored = ContextManager.push(p3Slot, true)) { mc.setScreen(null); }
                        transitionTo(Phase.TEST_09D_WORLD_TIME_SYNC_START);
                        return;
                    }

                    // Now close P1 & P3 PauseScreens and drive P3's controller; verify P1 & P2 stay still!
                    mc.setScreen(null);
                    try (ContextManager.Scope ignored = ContextManager.push(p3Slot, true)) { mc.setScreen(null); }
                    p2Slot.context().player().setDeltaMovement(0, p2Slot.context().player().getDeltaMovement().y, 0);
                    transitionTo(Phase.TEST_09C_3P_CROSS_ISOLATION_P3_INPUT);
                }
            }
            case TEST_09C_3P_CROSS_ISOLATION_P3_INPUT -> {
                if (phaseTicks == 3) {
                    p1StartX = mc.player.getX();
                    p1StartZ = mc.player.getZ();
                    p1StartYaw = mc.player.getYRot();
                    p2StartX = p2Slot.context().player().getX();
                    p2StartZ = p2Slot.context().player().getZ();
                    p2StartYaw = p2Slot.context().player().getYRot();
                    p3StartX = p3Slot.context().player().getX();
                    p3StartZ = p3Slot.context().player().getZ();
                    p3StartYaw = p3Slot.context().player().getYRot();
                } else if (phaseTicks >= 4 && phaseTicks <= 15) {
                    pushVirt(VIRT_P3_UID, Set.of(), Map.of("left_stick_up", 1.0f, "right_stick_left", 1.0f));
                } else if (phaseTicks == 16) {
                    pushVirt(VIRT_P3_UID, Set.of(), Map.of());
                } else if (phaseTicks >= 18) {
                    double p1Dist = Math.hypot(mc.player.getX() - p1StartX, mc.player.getZ() - p1StartZ);
                    float p1Yaw = Math.abs(mc.player.getYRot() - p1StartYaw);
                    double p2Dist = Math.hypot(p2Slot.context().player().getX() - p2StartX, p2Slot.context().player().getZ() - p2StartZ);
                    float p2Yaw = Math.abs(p2Slot.context().player().getYRot() - p2StartYaw);
                    double p3Dist = Math.hypot(p3Slot.context().player().getX() - p3StartX, p3Slot.context().player().getZ() - p3StartZ);
                    float p3Yaw = Math.abs(p3Slot.context().player().getYRot() - p3StartYaw);
                    boolean p1PlainKb = mc.player.input != null && mc.player.input.getClass() == net.minecraft.client.player.KeyboardInput.class;

                    boolean ok = p3TestP1PausedAfterP2Back && p3TestP3PausedAfterP2Back
                            && p1PlainKb
                            && p3Dist > 0.15 && p3Yaw > 3.0f
                            && p1Dist < 0.05 && p1Yaw < 0.05f
                            && p2Dist < 0.05 && p2Yaw < 0.05f;
                    recordResult(
                            "09c_3p_cross_controller_and_esc_isolation",
                            ok,
                            String.format("p1PausedKept=%s, p3PausedKept=%s, p1PlainKb=%s, p3=(%.3f,%.2f), p1=(%.3f,%.2f), p2=(%.3f,%.2f)",
                                    p3TestP1PausedAfterP2Back, p3TestP3PausedAfterP2Back, p1PlainKb,
                                    p3Dist, p3Yaw, p1Dist, p1Yaw, p2Dist, p2Yaw)
                    );
                    transitionTo(Phase.TEST_09D_WORLD_TIME_SYNC_START);
                }
            }

            // --- TEST 09d: World time sync across P1, P2, P3 (NeoForge ClientboundCustomSetTimePayload) ---
            case TEST_09D_WORLD_TIME_SYNC_START -> {
                if (phaseTicks == 1) {
                    IntegratedServer server = mc.getSingleplayerServer();
                    if (server != null) {
                        server.execute(() -> {
                            var overworld = server.overworld();
                            overworld.setDayTime(18000L); // Midnight!
                        });
                    }
                    transitionTo(Phase.TEST_09D_WORLD_TIME_SYNC_VERIFY);
                }
            }
            case TEST_09D_WORLD_TIME_SYNC_VERIFY -> {
                if (phaseTicks < 28) return; // allow server 20-tick time sync packet to arrive & process on all clients
                long p1Time = mc.level.getDayTime();
                long p2Time = p2Slot.context().level().getDayTime();
                long p3Time = p3Slot.context().level().getDayTime();
                boolean p1Night = p1Time >= 18000L && p1Time < 18200L;
                boolean p2Synced = Math.abs(p2Time - p1Time) <= 5L;
                boolean p3Synced = Math.abs(p3Time - p1Time) <= 5L;
                boolean ok = p1Night && p2Synced && p3Synced;
                recordResult(
                        "09d_world_time_synced_across_all_players",
                        ok,
                        String.format("p1DayTime=%d, p2DayTime=%d, p3DayTime=%d", p1Time, p2Time, p3Time)
                );
                transitionTo(Phase.TEST_09E_SOUND_DEDUP_AND_REMAP);
            }

            // --- TEST 09e: Split-screen sound deduplication & closest-player spatial remapping ---
            case TEST_09E_SOUND_DEDUP_AND_REMAP -> {
                SplitAudioEngine audio = SplitAudioEngine.get();
                audio.resetDiagnostics();
                var sound1 = new net.minecraft.client.resources.sounds.SimpleSoundInstance(
                        net.minecraft.sounds.SoundEvents.STONE_BREAK,
                        net.minecraft.sounds.SoundSource.BLOCKS,
                        1.0f, 1.0f,
                        net.minecraft.util.RandomSource.create(),
                        12.0, -60.0, 12.0
                );
                var sound2 = new net.minecraft.client.resources.sounds.SimpleSoundInstance(
                        net.minecraft.sounds.SoundEvents.STONE_BREAK,
                        net.minecraft.sounds.SoundSource.BLOCKS,
                        1.0f, 1.0f,
                        net.minecraft.util.RandomSource.create(),
                        12.0, -60.0, 12.0
                );
                var sound3 = new net.minecraft.client.resources.sounds.SimpleSoundInstance(
                        net.minecraft.sounds.SoundEvents.STONE_BREAK,
                        net.minecraft.sounds.SoundSource.BLOCKS,
                        1.0f, 1.0f,
                        net.minecraft.util.RandomSource.create(),
                        12.0, -60.0, 12.0
                );
                mc.getSoundManager().play(sound1);
                mc.getSoundManager().play(sound2);
                mc.getSoundManager().play(sound3);

                long allowed = audio.allowedCount();
                long suppressed = audio.suppressedCount();

                // Verify spatial remap brings a sound right at P2's feet closer to the Primary OpenAL listener
                net.minecraft.world.phys.Vec3 p1Eye = mc.player.getEyePosition();
                net.minecraft.world.phys.Vec3 p2Eye = p2Slot.context().player().getEyePosition();
                net.minecraft.world.phys.Vec3 remapped = audio.remapSoundPosition(p2Eye, p1Eye);
                boolean remappedToListener = remapped.distanceTo(p1Eye) < 0.05;

                boolean ok = allowed >= 1 && suppressed >= 2 && remappedToListener;
                recordResult(
                        "09e_sound_deduplication_and_spatial_remap",
                        ok,
                        String.format("allowed=%d, suppressed=%d, remappedDistToListener=%.4f",
                                allowed, suppressed, remapped.distanceTo(p1Eye))
                );
                transitionTo(Phase.TEST_10_SECONDARY_DISCONNECT_START);
            }

            // --- TEST 10: Secondary player clicking Save & Quit / Disconnect leaves ONLY that player ---
            case TEST_10_SECONDARY_DISCONNECT_START -> {
                if (phaseTicks == 1 && p3Slot != null) {
                    try (ContextManager.Scope ignored = ContextManager.push(p3Slot, true)) {
                        mc.disconnect();
                    }
                    ControlifyBridge.unregisterVirtualController(VIRT_P3_UID);
                    p3Slot = null;
                } else if (phaseTicks >= 10) {
                    transitionTo(Phase.TEST_10_SECONDARY_DISCONNECT_VERIFY);
                }
            }
            case TEST_10_SECONDARY_DISCONNECT_VERIFY -> {
                IntegratedServer server = mc.getSingleplayerServer();
                int serverPlayers = server != null ? server.getPlayerList().getPlayerCount() : -1;
                int slotCount = SplitSessionManager.get().playerCount();
                boolean p1StillInWorld = mc.level != null && mc.player != null && mc.screen == null;
                boolean p2StillConnected = p2Slot != null && p2Slot.connectionState() == ConnectionState.CONNECTED && p2Slot.isInWorld();
                int renderErrors = SplitRenderOrchestrator.get().renderErrorCount();
                boolean ok = p1StillInWorld && p2StillConnected && slotCount == 2 && serverPlayers == 2 && renderErrors == 0;
                recordResult(
                        "10_secondary_save_and_quit_keeps_primary_in_world",
                        ok,
                        String.format("p1InWorld=%s, p2Connected=%s, slotCount=%d, serverPlayers=%d, renderErrors=%d",
                                p1StillInWorld, p2StillConnected, slotCount, serverPlayers, renderErrors)
                );
                transitionTo(Phase.TEST_11_HOT_LEAVE_START);
            }

            // --- TEST 11: Hot-leave & clean Sodium disposal ---
            case TEST_11_HOT_LEAVE_START -> {
                if (phaseTicks == 1) {
                    while (SplitSessionManager.get().playerCount() > 1) {
                        SplitSessionManager.get().removeSecondaryPlayer(SplitSessionManager.get().playerCount() - 1);
                    }
                    ControlifyBridge.unregisterVirtualController(VIRT_P3_UID);
                    ControlifyBridge.unregisterVirtualController(VIRT_P2_UID);
                    p2Slot = null;
                    p3Slot = null;
                } else if (phaseTicks >= 15) {
                    transitionTo(Phase.TEST_11_HOT_LEAVE_VERIFY);
                }
            }
            case TEST_11_HOT_LEAVE_VERIFY -> {
                IntegratedServer server = mc.getSingleplayerServer();
                int serverPlayers = server != null ? server.getPlayerList().getPlayerCount() : -1;
                boolean inactive = !SplitSessionManager.get().isSplitScreenActive();
                int slotCount = SplitSessionManager.get().playerCount();
                int renderErrors = SplitRenderOrchestrator.get().renderErrorCount();
                boolean ok = inactive && slotCount == 1 && serverPlayers == 1 && renderErrors == 0 && mc.level != null && mc.player != null;
                recordResult(
                        "11_hot_leave_and_clean_sodium_disposal",
                        ok,
                        String.format("splitActive=%s, slotCount=%d, serverPlayers=%d, renderErrors=%d",
                                !inactive, slotCount, serverPlayers, renderErrors)
                );
                transitionTo(Phase.TEST_11B_HOLD_START_DROP_IN);
            }

            // --- TEST 11b: Drop-In requires Hold-START (1.5s) with HUD progress; brief tap never spawns P2 ---
            case TEST_11B_HOLD_START_DROP_IN -> {
                if (phaseTicks == 1) {
                    ControlifyBridge.registerVirtualController(VIRT_P2_UID, "Virtual Gamepad P2");
                    dropInTapDidNotSpawn = false;
                    dropInMidProgressSeen = false;
                    dropInObservedMidProgress = 0f;
                    pushVirt(VIRT_P2_UID, Set.of("start"), Map.of());
                } else if (phaseTicks == 4) {
                    // Release after a brief 3-tick tap: must NOT spawn P2 or flash the HUD overlay
                    pushVirt(VIRT_P2_UID, Set.of(), Map.of());
                    dropInTapDidNotSpawn = SplitSessionManager.get().playerCount() == 1
                            && dev.tandemcraft.input.InputRouter.get().activeDropInProgress() == null;
                } else if (phaseTicks == 7) {
                    // Open PauseScreen on P1 to verify Hold-START drop-in STILL works even when a screen is open
                    // (regression check: raw START_BUTTON must not be suppressed by BindContext.IN_GAME)
                    mc.setScreen(new PauseScreen(true));
                    pushVirt(VIRT_P2_UID, Set.of("start"), Map.of());
                } else if (phaseTicks == 18) {
                    // ~11 ticks held: progress bar should be active and partway filled
                    var prog = dev.tandemcraft.input.InputRouter.get().activeDropInProgress();
                    if (prog != null && prog.targetPlayerNumber() == 2) {
                        dropInObservedMidProgress = prog.progress();
                        dropInMidProgressSeen = prog.progress() >= 0.2f && prog.progress() < 0.85f;
                    }
                } else if (phaseTicks == 40) {
                    // ~33 ticks held (>= 30 ticks): P2 must have joined cleanly
                    pushVirt(VIRT_P2_UID, Set.of(), Map.of());
                    mc.setScreen(null);
                    boolean joinedAfterHold = SplitSessionManager.get().playerCount() == 2
                            && dev.tandemcraft.input.InputRouter.get().activeDropInProgress() == null;
                    boolean ok = dropInTapDidNotSpawn && dropInMidProgressSeen && joinedAfterHold;
                    recordResult(
                            "11b_drop_in_requires_hold_start_and_shows_progress",
                            ok,
                            String.format("tapIgnored=%s, midProgressSeen=%s (%.2f), joinedAfterHold=%s, slotCount=%d",
                                    dropInTapDidNotSpawn, dropInMidProgressSeen, dropInObservedMidProgress,
                                    joinedAfterHold, SplitSessionManager.get().playerCount())
                    );
                    while (SplitSessionManager.get().playerCount() > 1) {
                        SplitSessionManager.get().removeSecondaryPlayer(SplitSessionManager.get().playerCount() - 1);
                    }
                    ControlifyBridge.unregisterVirtualController(VIRT_P2_UID);
                    transitionTo(Phase.TEST_12_PRECONFIG_DISCONNECT);
                }
            }

            // --- TEST 12: Pre-configuring P2 & P3 on Title Screen BEFORE loading a world ---
            case TEST_12_PRECONFIG_DISCONNECT -> {
                if (phaseTicks == 1) {
                    if (mc.level != null) {
                        mc.level.disconnect();
                        mc.disconnect();
                        mc.setScreen(new TitleScreen());
                    }
                } else if ((mc.level == null && mc.getSingleplayerServer() == null && mc.screen instanceof TitleScreen && phaseTicks >= 5) || phaseTicks >= 100) {
                    transitionTo(Phase.TEST_12_PRECONFIG_ON_TITLE);
                }
            }
            case TEST_12_PRECONFIG_ON_TITLE -> {
                if (phaseTicks == 1) {
                    // Regression check: returning to TitleScreen after split-screen must restore full-window GUI dimensions.
                    titleScreenRestoredFullWidth = mc.screen instanceof TitleScreen
                            && mc.screen.width == mc.getWindow().getGuiScaledWidth()
                            && mc.screen.height == mc.getWindow().getGuiScaledHeight();
                    InputDevice.ControlifyController virtP2 = ControlifyBridge.registerVirtualController(VIRT_P2_UID, "Virtual Gamepad P2");
                    InputDevice.ControlifyController virtP3 = ControlifyBridge.registerVirtualController(VIRT_P3_UID, "Virtual Gamepad P3");
                    p2Slot = SplitSessionManager.get().addSecondaryPlayer("Player2", virtP2).orElse(null);
                    p3Slot = SplitSessionManager.get().addSecondaryPlayer("Player3", virtP3).orElse(null);
                    // On Title Screen (mc.level == null), managed multiplayer mode MUST stay off so controllers can navigate menus!
                    preConfigMenuModeOffOnTitle = !ControlifyBridge.isMultiplayerMode();
                    mc.createWorldOpenFlows().openWorld(TEST_WORLD_NAME, () -> mc.setScreen(new TitleScreen()));
                    transitionTo(Phase.TEST_12_PRECONFIG_WAIT_WORLD);
                }
            }
            case TEST_12_PRECONFIG_WAIT_WORLD -> {
                if (mc.level != null && mc.player != null && mc.screen == null
                        && p2Slot != null && p2Slot.connectionState() == ConnectionState.CONNECTED && p2Slot.isInWorld()
                        && p2Slot.context().screen() == null
                        && p3Slot != null && p3Slot.connectionState() == ConnectionState.CONNECTED && p3Slot.isInWorld()
                        && p3Slot.context().screen() == null) {
                    if (phaseTicks >= 10) {
                        mc.player.setDeltaMovement(0, mc.player.getDeltaMovement().y, 0);
                        p2Slot.context().player().setDeltaMovement(0, p2Slot.context().player().getDeltaMovement().y, 0);
                        p3Slot.context().player().setDeltaMovement(0, p3Slot.context().player().getDeltaMovement().y, 0);
                        p1StartX = mc.player.getX();
                        p1StartZ = mc.player.getZ();
                        p1StartYaw = mc.player.getYRot();
                        p2StartX = p2Slot.context().player().getX();
                        p2StartZ = p2Slot.context().player().getZ();
                        p2StartYaw = p2Slot.context().player().getYRot();
                        p3StartX = p3Slot.context().player().getX();
                        p3StartZ = p3Slot.context().player().getZ();
                        p3StartYaw = p3Slot.context().player().getYRot();
                        transitionTo(Phase.TEST_12_PRECONFIG_ISOLATION_VERIFY);
                    }
                } else if (phaseTicks > 300) {
                    recordResult("12_title_screen_pre_config_world_join_isolation", false,
                            "Timed out waiting for pre-configured 3P world load");
                    transitionTo(Phase.DISCONNECT_WORLD);
                }
            }
            case TEST_12_PRECONFIG_ISOLATION_VERIFY -> {
                if (phaseTicks <= 12) {
                    // Drive BOTH P2 and P3 controllers simultaneously right after Title-Screen world join!
                    pushVirt(VIRT_P2_UID, Set.of(), Map.of("left_stick_up", 1.0f, "right_stick_right", 1.0f));
                    pushVirt(VIRT_P3_UID, Set.of(), Map.of("left_stick_up", 1.0f, "right_stick_left", 1.0f));
                } else if (phaseTicks == 13) {
                    pushVirt(VIRT_P2_UID, Set.of(), Map.of());
                    pushVirt(VIRT_P3_UID, Set.of(), Map.of());
                } else if (phaseTicks >= 15) {
                    boolean multiplayerEngaged = ControlifyBridge.isMultiplayerMode();
                    boolean primaryKbOnly = ControlifyBridge.isPrimaryInKeyboardMouseMode();
                    boolean p1PlainKb = mc.player.input != null && mc.player.input.getClass() == net.minecraft.client.player.KeyboardInput.class;
                    double p1Dist = Math.hypot(mc.player.getX() - p1StartX, mc.player.getZ() - p1StartZ);
                    float p1Yaw = Math.abs(mc.player.getYRot() - p1StartYaw);
                    double p2Dist = Math.hypot(p2Slot.context().player().getX() - p2StartX, p2Slot.context().player().getZ() - p2StartZ);
                    float p2Yaw = Math.abs(p2Slot.context().player().getYRot() - p2StartYaw);
                    double p3Dist = Math.hypot(p3Slot.context().player().getX() - p3StartX, p3Slot.context().player().getZ() - p3StartZ);
                    float p3Yaw = Math.abs(p3Slot.context().player().getYRot() - p3StartYaw);

                    boolean ok = titleScreenRestoredFullWidth
                            && preConfigMenuModeOffOnTitle
                            && multiplayerEngaged
                            && primaryKbOnly
                            && p1PlainKb
                            && p1Dist < 0.05 && p1Yaw < 0.05f
                            && p2Dist > 0.15 && p2Yaw > 3.0f
                            && p3Dist > 0.15 && p3Yaw > 3.0f;
                    recordResult(
                            "12_title_screen_pre_config_world_join_isolation",
                            ok,
                            String.format("titleFullW=%s, menuOffOnTitle=%s, mpEngaged=%s, p1KbOnly=%s, p1PlainKb=%s, p1=(%.3f,%.2f), p2=(%.3f,%.2f), p3=(%.3f,%.2f)",
                                    titleScreenRestoredFullWidth, preConfigMenuModeOffOnTitle, multiplayerEngaged, primaryKbOnly, p1PlainKb,
                                    p1Dist, p1Yaw, p2Dist, p2Yaw, p3Dist, p3Yaw)
                    );
                    boolean dhExtPresent = RendererRegistry.get().extensions().stream()
                            .anyMatch(ext -> "distant_horizons".equals(ext.id()));
                    boolean dhRequired = Boolean.getBoolean("tandemcraft.integrationTest.dh");
                    if (dhExtPresent || dhRequired) {
                        transitionTo(Phase.TEST_13_DISTANT_HORIZONS_VERIFY);
                    } else {
                        while (SplitSessionManager.get().playerCount() > 1) {
                            SplitSessionManager.get().removeSecondaryPlayer(SplitSessionManager.get().playerCount() - 1);
                        }
                        p2Slot = null;
                        p3Slot = null;
                        transitionTo(Phase.DISCONNECT_WORLD);
                    }
                }
            }

            // --- TEST 13: Optional Distant Horizons 3.x split-screen isolation & survival ---
            case TEST_13_DISTANT_HORIZONS_VERIFY -> {
                if (phaseTicks < 10) return;
                boolean dhExtRegistered = RendererRegistry.get().extensions().stream()
                        .anyMatch(ext -> "distant_horizons".equals(ext.id()));
                if (!dhExtRegistered) {
                    recordResult("13_distant_horizons_split_screen_isolation", false,
                            "DistantHorizonsExtension was not registered despite tandemcraft.integrationTest.dh=true");
                    while (SplitSessionManager.get().playerCount() > 1) {
                        SplitSessionManager.get().removeSecondaryPlayer(SplitSessionManager.get().playerCount() - 1);
                    }
                    p2Slot = null;
                    p3Slot = null;
                    transitionTo(Phase.DISCONNECT_WORLD);
                    return;
                }

                // Query DistantHorizonsBridge reflectively so IntegrationTestRunner never hard-links DH classes.
                if (phaseTicks == 10) {
                    Path shot3p = mc.gameDirectory.toPath().resolve("screenshots").resolve("dh_3p_flat.png");
                    SplitRenderOrchestrator.get().requestFrameCapture(shot3p, false);
                    return;
                }
                if (phaseTicks < 13) return;
                dhPassesBeforeLeave = invokeDhInt("isolatedRenderPasses");
                dhWorldAliveBeforeLeave = invokeDhBool("hasActiveDhWorld");
                dhP2DistinctMeta = p2Slot != null && invokeDhBoolInt("isSecondaryMetaStateDistinctFromPrimary", p2Slot.slotIndex());
                dhP3DistinctMeta = p3Slot != null && invokeDhBoolInt("isSecondaryMetaStateDistinctFromPrimary", p3Slot.slotIndex());
                dhP2MetaSized = p2Slot != null && p2Slot.viewportRect() != null
                        && invokeDhBoolIntIntInt("isSecondaryMetaSizedFor",
                                p2Slot.slotIndex(), p2Slot.viewportRect().width(), p2Slot.viewportRect().height());
                dhP3MetaSized = p3Slot != null && p3Slot.viewportRect() != null
                        && invokeDhBoolIntIntInt("isSecondaryMetaSizedFor",
                                p3Slot.slotIndex(), p3Slot.viewportRect().width(), p3Slot.viewportRect().height());

                // Verify secondary ClientApi.onClientOnlyDisconnected() (e.g. remote server kick/close on P2)
                // is intercepted by DistantHorizonsClientApiMixin and never closes Primary's active DH world.
                if (p2Slot != null) {
                    try (ContextManager.Scope ignored = ContextManager.push(p2Slot, false)) {
                        invokeDhVoid("simulateSecondaryClientApiDisconnect");
                    }
                }

                while (SplitSessionManager.get().playerCount() > 1) {
                    SplitSessionManager.get().removeSecondaryPlayer(SplitSessionManager.get().playerCount() - 1);
                }
                p2Slot = null;
                p3Slot = null;
                transitionTo(Phase.TEST_13_DISTANT_HORIZONS_POST_LEAVE);
            }
            case TEST_13_DISTANT_HORIZONS_POST_LEAVE -> {
                if (phaseTicks < 10) return;
                boolean dhWorldAliveAfterLeave = invokeDhBool("hasActiveDhWorld");
                int remainingSecondaryStates = invokeDhInt("trackedSecondaryStateCount");
                int guardedDisconnects = dev.tandemcraft.render.extension.distanthorizons.DistantHorizonsExtension.guardedSecondaryDisconnects();
                int renderErrors = SplitRenderOrchestrator.get().renderErrorCount();
                boolean ok = dhWorldAliveBeforeLeave
                        && dhPassesBeforeLeave > 0
                        && dhP2DistinctMeta
                        && dhP3DistinctMeta
                        && dhP2MetaSized
                        && dhP3MetaSized
                        && dhWorldAliveAfterLeave
                        && remainingSecondaryStates == 0
                        && guardedDisconnects >= 1
                        && renderErrors == 0;
                recordResult(
                        "13_distant_horizons_split_screen_isolation",
                        ok,
                        String.format("dhWorldBefore=%s, passes=%d, distinctMeta=(%s,%s), metaSized=(%s,%s), dhWorldAfterLeave=%s, remainingStates=%d, guardedDisconnects=%d, renderErrors=%d",
                                dhWorldAliveBeforeLeave, dhPassesBeforeLeave, dhP2DistinctMeta, dhP3DistinctMeta,
                                dhP2MetaSized, dhP3MetaSized, dhWorldAliveAfterLeave, remainingSecondaryStates,
                                guardedDisconnects, renderErrors)
                );
                transitionTo(Phase.TEST_13B_DH_NORMAL_DISCONNECT);
            }

            case TEST_13B_DH_NORMAL_DISCONNECT -> {
                if (phaseTicks == 1) {
                    if (mc.level != null) {
                        mc.level.disconnect();
                        mc.disconnect();
                        mc.setScreen(new TitleScreen());
                    }
                } else if ((mc.level == null && mc.getSingleplayerServer() == null && mc.screen instanceof TitleScreen && phaseTicks >= 5) || phaseTicks >= 100) {
                    transitionTo(Phase.TEST_13B_DH_NORMAL_CREATE);
                }
            }

            case TEST_13B_DH_NORMAL_CREATE -> {
                if (phaseTicks == 1) {
                    InputDevice.ControlifyController virtP2 = ControlifyBridge.registerVirtualController(VIRT_P2_UID, "Virtual Gamepad P2");
                    if (virtP2 != null) {
                        p2Slot = SplitSessionManager.get().addSecondaryPlayer("Player2", virtP2).orElse(null);
                    }
                    LevelSettings settings = new LevelSettings(
                            DH_NORMAL_WORLD_NAME,
                            GameType.SURVIVAL,
                            false,
                            Difficulty.PEACEFUL,
                            true,
                            new GameRules(),
                            WorldDataConfiguration.DEFAULT
                    );
                    WorldOptions options = new WorldOptions(424242L, false, false);
                    mc.createWorldOpenFlows().createFreshLevel(
                            DH_NORMAL_WORLD_NAME,
                            settings,
                            options,
                            registryAccess -> registryAccess.registryOrThrow(Registries.WORLD_PRESET)
                                    .getHolderOrThrow(WorldPresets.NORMAL)
                                    .value()
                                    .createWorldDimensions(),
                            mc.screen
                    );
                    transitionTo(Phase.TEST_13B_DH_NORMAL_WAIT_WORLD);
                }
            }

            case TEST_13B_DH_NORMAL_WAIT_WORLD -> {
                if (mc.level != null && mc.player != null && mc.screen == null
                        && p2Slot != null && p2Slot.connectionState() == ConnectionState.CONNECTED && p2Slot.isInWorld()) {
                    transitionTo(Phase.TEST_13B_DH_NORMAL_CAPTURE);
                } else if (phaseTicks > 600) {
                    recordResult("13b_dh_normal_world_visual_capture", false, "Timed out loading normal world with DH");
                    transitionTo(Phase.DISCONNECT_WORLD);
                }
            }

            case TEST_13B_DH_NORMAL_CAPTURE -> {
                // Place both players in creative flight well above the surface so both viewports
                // have an unobstructed panoramic view of near vanilla chunks + far DH LOD horizon.
                if (phaseTicks == 5) {
                    IntegratedServer server = mc.getSingleplayerServer();
                    if (server != null) {
                        java.util.UUID p1Uuid = mc.player.getUUID();
                        java.util.UUID p2Uuid = p2Slot.context().player().getUUID();
                        server.execute(() -> {
                            var p1Srv = server.getPlayerList().getPlayer(p1Uuid);
                            var p2Srv = server.getPlayerList().getPlayer(p2Uuid);
                            if (p1Srv != null) {
                                int topY = p1Srv.serverLevel().getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, 0, 0);
                                double y = Math.max(125.0, topY + 26.0);
                                p1Srv.setGameMode(GameType.CREATIVE);
                                p1Srv.getAbilities().flying = true;
                                p1Srv.onUpdateAbilities();
                                p1Srv.teleportTo(p1Srv.serverLevel(), 0.5, y, 0.5, 0.0f, 18.0f);
                            }
                            if (p2Srv != null) {
                                int topY = p2Srv.serverLevel().getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, 16, 0);
                                double y = Math.max(125.0, topY + 26.0);
                                p2Srv.setGameMode(GameType.CREATIVE);
                                p2Srv.getAbilities().flying = true;
                                p2Srv.onUpdateAbilities();
                                p2Srv.teleportTo(p2Srv.serverLevel(), 16.5, y, 0.5, 35.0f, 18.0f);
                            }
                        });
                    }
                }
                // Wait ~10s (200 ticks) so both vanilla Sodium chunks and DH LODs generate & render out to horizon
                if (phaseTicks == 200) {
                    Path shot = mc.gameDirectory.toPath().resolve("screenshots").resolve("dh_normal_2p.png");
                    SplitRenderOrchestrator.get().requestFrameCapture(shot, true);
                } else if (phaseTicks >= 206) {
                    Path shot = mc.gameDirectory.toPath().resolve("screenshots").resolve("dh_normal_2p.png");
                    int renderErrors = SplitRenderOrchestrator.get().renderErrorCount();
                    String visualSummary = verifySplitFramePixels(shot);
                    boolean pixelsOk = visualSummary.startsWith("OK:");
                    // Verify DistantHorizonsRenderUtilMixin kept nearClip at the unsplit 16:9 value (~11.01 at rd=4)
                    // instead of the distorted 8:9 split-pane value (~14.02), keeping uStartFadeBlockDistance inside vanilla RD.
                    float p1NearClip = invokeDhFloat("lastPrimaryNearClipBlocks");
                    float p2NearClip = invokeDhFloat("lastSecondaryNearClipBlocks");
                    int rdBlocks = mc.options.getEffectiveRenderDistance() * 16;
                    float p1StartFade = (p1NearClip + 16.0f) * 1.5f;
                    float p2StartFade = (p2NearClip + 16.0f) * 1.5f;
                    boolean fadeUnbroken = p1NearClip > 1.0f && p1NearClip < 12.2f
                            && p2NearClip > 1.0f && p2NearClip < 12.2f
                            && Math.abs(p1NearClip - p2NearClip) < 0.5f
                            && p1StartFade < rdBlocks && p2StartFade < rdBlocks;
                    recordResult("13b_dh_normal_world_visual_and_pixel_regression",
                            pixelsOk && fadeUnbroken && renderErrors == 0,
                            String.format("%s, nearClip=(%.2f,%.2f), startFade=(%.1f,%.1f)<rd=%d, renderErrors=%d",
                                    visualSummary, p1NearClip, p2NearClip, p1StartFade, p2StartFade, rdBlocks, renderErrors));
                    dhFarP1MaxDrift = 0;
                    dhFarP2MaxDrift = 0;
                    dhFarCenterSamples = 0;
                    dhFarDistinctQuadtrees = false;
                    dhFarP1PrevSections.clear();
                    dhFarP1DisabledSections.clear();
                    dhFarP2PrevSections.clear();
                    dhFarP2DisabledSections.clear();
                    dhFarP1SectionFlickers = 0;
                    dhFarP2SectionFlickers = 0;
                    dhFarP1SectionCount = 0;
                    dhFarP2SectionCount = 0;
                    transitionTo(Phase.TEST_13C_DH_FAR_FACING_STABILITY);
                }
            }

            case TEST_13C_DH_FAR_FACING_STABILITY -> {
                // Place P1 at (0, y, 0) looking East (-90 yaw) and P2 at (400, y, 0) looking West (+90 yaw),
                // 400 blocks apart and staring straight at each other's terrain/LODs.
                if (phaseTicks == 1) {
                    IntegratedServer server = mc.getSingleplayerServer();
                    if (server != null) {
                        java.util.UUID p1Uuid = mc.player.getUUID();
                        java.util.UUID p2Uuid = p2Slot.context().player().getUUID();
                        server.execute(() -> {
                            var p1Srv = server.getPlayerList().getPlayer(p1Uuid);
                            var p2Srv = server.getPlayerList().getPlayer(p2Uuid);
                            if (p1Srv != null) {
                                int topY = p1Srv.serverLevel().getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, 0, 0);
                                double y = Math.max(132.0, topY + 30.0);
                                p1Srv.setGameMode(GameType.CREATIVE);
                                p1Srv.getAbilities().flying = true;
                                p1Srv.onUpdateAbilities();
                                p1Srv.teleportTo(p1Srv.serverLevel(), 0.5, y, 0.5, -90.0f, 16.0f);
                            }
                            if (p2Srv != null) {
                                int topY = p2Srv.serverLevel().getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, 400, 0);
                                double y = Math.max(132.0, topY + 30.0);
                                p2Srv.setGameMode(GameType.CREATIVE);
                                p2Srv.getAbilities().flying = true;
                                p2Srv.onUpdateAbilities();
                                p2Srv.teleportTo(p2Srv.serverLevel(), 400.5, y, 0.5, 90.0f, 16.0f);
                            }
                        });
                    }
                }
                // After letting chunks + DH LODs stabilize (~10s = 200 ticks), sample quadtree centers
                // over 40 ticks (2 seconds / ~20 DH 100ms ClientTickTimer cycles) and capture two frames
                // 600ms (12 ticks) apart to assert zero center jumping and zero LOD quality flickering.
                if (phaseTicks >= 200 && phaseTicks < 240 && p2Slot != null) {
                    boolean distinct = invokeDhBoolInt("hasDistinctSecondaryQuadtree", p2Slot.slotIndex());
                    int[] p1Center = invokeDhIntArrayInt("getQuadtreeCenter", 0);
                    int[] p2Center = invokeDhIntArrayInt("getQuadtreeCenter", p2Slot.slotIndex());
                    long[] p1Sections = invokeDhLongArrayInt("getEnabledSectionPositions", 0);
                    long[] p2Sections = invokeDhLongArrayInt("getEnabledSectionPositions", p2Slot.slotIndex());
                    if (distinct && p1Center != null && p2Center != null) {
                        dhFarDistinctQuadtrees = true;
                        int p1Drift = (int) Math.round(Math.hypot(p1Center[0] - 0, p1Center[1] - 0));
                        int p2Drift = (int) Math.round(Math.hypot(p2Center[0] - 400, p2Center[1] - 0));
                        dhFarP1MaxDrift = Math.max(dhFarP1MaxDrift, p1Drift);
                        dhFarP2MaxDrift = Math.max(dhFarP2MaxDrift, p2Drift);
                        dhFarCenterSamples++;
                    }
                    if (p1Sections != null) {
                        dhFarP1SectionCount = Math.max(dhFarP1SectionCount, p1Sections.length);
                        dhFarP1SectionFlickers += trackSectionFlickers(p1Sections, dhFarP1PrevSections, dhFarP1DisabledSections);
                    }
                    if (p2Sections != null) {
                        dhFarP2SectionCount = Math.max(dhFarP2SectionCount, p2Sections.length);
                        dhFarP2SectionFlickers += trackSectionFlickers(p2Sections, dhFarP2PrevSections, dhFarP2DisabledSections);
                    }
                }
                if (phaseTicks == 225) {
                    Path shot1 = mc.gameDirectory.toPath().resolve("screenshots").resolve("dh_far_facing_t1.png");
                    SplitRenderOrchestrator.get().requestFrameCapture(shot1, false);
                } else if (phaseTicks == 237) {
                    Path shot2 = mc.gameDirectory.toPath().resolve("screenshots").resolve("dh_far_facing_t2.png");
                    SplitRenderOrchestrator.get().requestFrameCapture(shot2, false);
                } else if (phaseTicks >= 242) {
                    Path shot1 = mc.gameDirectory.toPath().resolve("screenshots").resolve("dh_far_facing_t1.png");
                    Path shot2 = mc.gameDirectory.toPath().resolve("screenshots").resolve("dh_far_facing_t2.png");
                    int renderErrors = SplitRenderOrchestrator.get().renderErrorCount();
                    String frame1Check = verifySplitFramePixels(shot1);
                    String frame2Check = verifySplitFramePixels(shot2);
                    String stabilityCheck = verifyTemporalLodStability(shot1, shot2);
                    boolean ok = dhFarDistinctQuadtrees
                            && dhFarCenterSamples >= 35
                            && dhFarP1MaxDrift <= 2
                            && dhFarP2MaxDrift <= 2
                            && dhFarP1SectionCount > 0
                            && dhFarP2SectionCount > 0
                            && dhFarP1SectionFlickers == 0
                            && dhFarP2SectionFlickers == 0
                            && frame1Check.startsWith("OK:")
                            && frame2Check.startsWith("OK:")
                            && stabilityCheck.startsWith("OK:")
                            && renderErrors == 0;
                    recordResult(
                            "13c_dh_far_apart_facing_each_other_no_lod_flicker",
                            ok,
                            String.format("distinctQT=%s, samples=%d, maxDrift=(%d,%d), sections=(%d,%d), sectionFlickers=(%d,%d), stability=[%s], f1=[%s], renderErrors=%d",
                                    dhFarDistinctQuadtrees, dhFarCenterSamples, dhFarP1MaxDrift, dhFarP2MaxDrift,
                                    dhFarP1SectionCount, dhFarP2SectionCount, dhFarP1SectionFlickers, dhFarP2SectionFlickers,
                                    stabilityCheck, frame1Check, renderErrors)
                    );
                    while (SplitSessionManager.get().playerCount() > 1) {
                        SplitSessionManager.get().removeSecondaryPlayer(SplitSessionManager.get().playerCount() - 1);
                    }
                    p2Slot = null;
                    p3Slot = null;
                    transitionTo(Phase.DISCONNECT_WORLD);
                }
            }

            case DISCONNECT_WORLD -> {
                ControlifyBridge.unregisterVirtualController(VIRT_P3_UID);
                ControlifyBridge.unregisterVirtualController(VIRT_P2_UID);
                if (mc.level != null) {
                    mc.level.disconnect();
                    mc.disconnect();
                }
                transitionTo(Phase.WAIT_DISCONNECT_AND_EXIT);
            }

            case WAIT_DISCONNECT_AND_EXIT -> {
                if ((mc.level == null && mc.getSingleplayerServer() == null && phaseTicks >= 5) || phaseTicks >= 80) {
                    deleteWorldDirIfExists(mc, TEST_WORLD_NAME);
                    deleteWorldDirIfExists(mc, DH_NORMAL_WORLD_NAME);
                    finishAndExit(mc);
                }
            }

            case FINISHED -> {}
        }
    }

    private void transitionTo(Phase next) {
        this.phase = next;
        this.phaseTicks = 0;
    }

    private void recordResult(String name, boolean passed, String detail) {
        results.add(new TestResult(name, passed, detail));
        if (passed) {
            LOGGER.info("[INTEGRATION PASS] {} — {}", name, detail);
        } else {
            LOGGER.error("[INTEGRATION FAIL] {} — {}", name, detail);
        }
    }

    private void pushVirt(String uid, Set<String> buttons, Map<String, Float> axes) {
        ControlifyBridge.pushVirtualControllerState(uid, buttons, axes);
    }

    private void pushVirtFrame(String uid, Set<String> buttons, Map<String, Float> axes) {
        ControlifyBridge.pushVirtualControllerFrameState(uid, buttons, axes);
    }

    private void clearP2Screen(Minecraft mc) {
        if (p2Slot == null) return;
        try (ContextManager.Scope ignored = ContextManager.push(p2Slot, true)) {
            mc.setScreen(null);
        }
    }

    private void startThreePlayerJoinTest() {
        InputDevice.ControlifyController virtP3 = ControlifyBridge.registerVirtualController(VIRT_P3_UID, "Virtual Gamepad P3");
        Optional<PlayerSlot> added3 = SplitSessionManager.get().addSecondaryPlayer("Player3", virtP3);
        if (added3.isEmpty()) {
            recordResult("09_three_player_hot_join_and_layout_cycling", false, "Failed to add P3 slot");
            transitionTo(Phase.TEST_11_HOT_LEAVE_START);
            return;
        }
        p3Slot = added3.get();
        transitionTo(Phase.TEST_09_THREE_PLAYER_JOIN_WAIT);
    }

    private static boolean isFtbQuestsLoaded() {
        try {
            Class.forName("dev.ftb.mods.ftbquests.client.FTBQuestsClient");
            Class.forName("dev.ftb.mods.ftblibrary.ui.ScreenWrapper");
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean tryOpenFtbQuestScreen() {
        try {
            Class<?> cls = Class.forName("dev.ftb.mods.ftbquests.client.FTBQuestsClient");
            cls.getMethod("openGui").invoke(null);
            Minecraft mc = Minecraft.getInstance();
            return mc.screen != null
                    && "dev.ftb.mods.ftblibrary.ui.ScreenWrapper".equals(mc.screen.getClass().getName());
        } catch (Throwable t) {
            LOGGER.warn("Failed to open FTB Quests screen during integration test", t);
            return false;
        }
    }

    private static boolean isControlifyVmouseEnabled() {
        try {
            Class<?> c = Class.forName("dev.isxander.controlify.Controlify");
            Object inst = c.getMethod("instance").invoke(null);
            Object vmouse = inst.getClass().getMethod("virtualMouseHandler").invoke(inst);
            return (boolean) vmouse.getClass().getMethod("isVirtualMouseEnabled").invoke(vmouse);
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static Object getSodiumWorldRenderer(Object levelRenderer) {
        if (levelRenderer == null) return null;
        try {
            Method m = levelRenderer.getClass().getMethod("sodium$getWorldRenderer");
            return m.invoke(levelRenderer);
        } catch (Throwable t) {
            return null;
        }
    }

    private static void invokeDhVoid(String methodName) {
        try {
            Class<?> cls = Class.forName("dev.tandemcraft.render.extension.distanthorizons.DistantHorizonsBridge");
            cls.getMethod(methodName).invoke(null);
        } catch (Throwable ignored) {
        }
    }

    private static float invokeDhFloat(String methodName) {
        try {
            Class<?> cls = Class.forName("dev.tandemcraft.render.extension.distanthorizons.DistantHorizonsBridge");
            return (float) cls.getMethod(methodName).invoke(null);
        } catch (Throwable t) {
            return -1.0f;
        }
    }

    private static int invokeDhInt(String methodName) {
        try {
            Class<?> cls = Class.forName("dev.tandemcraft.render.extension.distanthorizons.DistantHorizonsBridge");
            return (int) cls.getMethod(methodName).invoke(null);
        } catch (Throwable t) {
            return -1;
        }
    }

    private static boolean invokeDhBool(String methodName) {
        try {
            Class<?> cls = Class.forName("dev.tandemcraft.render.extension.distanthorizons.DistantHorizonsBridge");
            return (boolean) cls.getMethod(methodName).invoke(null);
        } catch (Throwable t) {
            return false;
        }
    }

    private static boolean invokeDhBoolInt(String methodName, int arg) {
        try {
            Class<?> cls = Class.forName("dev.tandemcraft.render.extension.distanthorizons.DistantHorizonsBridge");
            return (boolean) cls.getMethod(methodName, int.class).invoke(null, arg);
        } catch (Throwable t) {
            return false;
        }
    }

    private static boolean invokeDhBoolIntIntInt(String methodName, int a, int b, int c) {
        try {
            Class<?> cls = Class.forName("dev.tandemcraft.render.extension.distanthorizons.DistantHorizonsBridge");
            return (boolean) cls.getMethod(methodName, int.class, int.class, int.class).invoke(null, a, b, c);
        } catch (Throwable t) {
            return false;
        }
    }

    private static int[] invokeDhIntArrayInt(String methodName, int arg) {
        try {
            Class<?> cls = Class.forName("dev.tandemcraft.render.extension.distanthorizons.DistantHorizonsBridge");
            return (int[]) cls.getMethod(methodName, int.class).invoke(null, arg);
        } catch (Throwable t) {
            return null;
        }
    }

    private static long[] invokeDhLongArrayInt(String methodName, int arg) {
        try {
            Class<?> cls = Class.forName("dev.tandemcraft.render.extension.distanthorizons.DistantHorizonsBridge");
            return (long[]) cls.getMethod(methodName, int.class).invoke(null, arg);
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * Counts any LOD section that was enabled, later disabled, and then re-enabled again while
     * the player is stationary. One-way initial worldgen refinement produces 0 re-enables, whereas
     * LOD quality flickering (toggling between coarser and finer nodes) produces repeated re-enables.
     */
    private static int trackSectionFlickers(
            long[] currentSections,
            java.util.Set<Long> prevEnabled,
            java.util.Set<Long> everDisabled
    ) {
        java.util.Set<Long> currentSet = new java.util.HashSet<>(currentSections.length * 2);
        int flickers = 0;
        for (long pos : currentSections) {
            if (pos == Long.MIN_VALUE) continue;
            currentSet.add(pos);
            if (!prevEnabled.isEmpty() && !prevEnabled.contains(pos) && everDisabled.contains(pos)) {
                flickers++;
            }
        }
        if (!prevEnabled.isEmpty()) {
            for (long oldPos : prevEnabled) {
                if (!currentSet.contains(oldPos)) {
                    everDisabled.add(oldPos);
                }
            }
        }
        prevEnabled.clear();
        prevEnabled.addAll(currentSet);
        return flickers;
    }

    /**
     * Compares two consecutive split-screen PNG captures (~600ms apart) of stationary players facing
     * each other across a 400-block valley and verifies that the lower/horizon terrain + DH LOD band
     * remains visually stable (allowing a small fraction for ongoing fresh-world chunk generation).
     */
    private static String verifyTemporalLodStability(Path pngA, Path pngB) {
        if (!Files.exists(pngA) || !Files.exists(pngB)) {
            return "FAIL: missing screenshot(s)";
        }
        try (var inA = Files.newInputStream(pngA);
             var inB = Files.newInputStream(pngB);
             var imgA = com.mojang.blaze3d.platform.NativeImage.read(inA);
             var imgB = com.mojang.blaze3d.platform.NativeImage.read(inB)) {
            if (imgA.getWidth() != imgB.getWidth() || imgA.getHeight() != imgB.getHeight()) {
                return "FAIL: size mismatch";
            }
            int w = imgA.getWidth();
            int h = imgA.getHeight();
            int halfW = w / 2;
            int y0 = (int) (h * 0.45);
            int y1 = (int) (h * 0.82);

            double p1DiffRatio = computeBandDiffRatio(imgA, imgB, 20, halfW - 20, y0, y1);
            double p2DiffRatio = computeBandDiffRatio(imgA, imgB, halfW + 20, w - 20, y0, y1);
            // Animated shaderpacks (waving foliage, drifting volumetric clouds) shift more pixels across ~600ms.
            double maxDiff = isIrisShaderPackActive() ? 0.30 : 0.08;
            boolean ok = p1DiffRatio < maxDiff && p2DiffRatio < maxDiff;
            return String.format("%s: p1Diff=%.4f, p2Diff=%.4f", ok ? "OK" : "FAIL", p1DiffRatio, p2DiffRatio);
        } catch (Throwable t) {
            return "FAIL: exception comparing screenshots: " + t;
        }
    }

    private static double computeBandDiffRatio(
            com.mojang.blaze3d.platform.NativeImage a,
            com.mojang.blaze3d.platform.NativeImage b,
            int x0, int x1, int y0, int y1
    ) {
        int total = 0;
        int changed = 0;
        for (int y = y0; y < y1; y += 2) {
            for (int x = x0; x < x1; x += 2) {
                total++;
                int pa = a.getPixelRGBA(x, y);
                int pb = b.getPixelRGBA(x, y);
                if (pa != pb) {
                    int dr = Math.abs((pa & 0xFF) - (pb & 0xFF));
                    int dg = Math.abs(((pa >> 8) & 0xFF) - ((pb >> 8) & 0xFF));
                    int db = Math.abs(((pa >> 16) & 0xFF) - ((pb >> 16) & 0xFF));
                    if (dr + dg + db > 18) {
                        changed++;
                    }
                }
            }
        }
        return total > 0 ? (double) changed / total : 1.0;
    }

    /**
     * Verifies pixel-level visual invariants on a captured 2P split-screen PNG:
     * both viewports must contain rendered non-sky terrain, visible top-left slot badges,
     * and visible bottom-center HUD hotbars, with distinct camera views between P1 and P2.
     */
    private static String verifySplitFramePixels(Path pngPath) {
        if (!Files.exists(pngPath)) {
            return "FAIL: missing screenshot " + pngPath;
        }
        try (var in = Files.newInputStream(pngPath);
             var img = com.mojang.blaze3d.platform.NativeImage.read(in)) {
            int w = img.getWidth();
            int h = img.getHeight();
            if (w < 640 || h < 360) {
                return "FAIL: unexpected image size " + w + "x" + h;
            }
            int halfW = w / 2;
            // Count greenish/earthy non-sky terrain pixels in lower world band (y = 55%..82%) of each pane
            int p1Terrain = countTerrainPixels(img, 20, halfW - 20, (int) (h * 0.55), (int) (h * 0.82));
            int p2Terrain = countTerrainPixels(img, halfW + 20, w - 20, (int) (h * 0.55), (int) (h * 0.82));
            // Verify top-left slot badge (scale=2 -> x=8..80, y=8..32) has translucent dark pill pixels (even over white clouds)
            int p1BadgeDark = countBadgePixels(img, 8, 80, 8, 32);
            int p2BadgeDark = countBadgePixels(img, halfW + 10, halfW + 82, 8, 32);
            // Verify bottom-center HUD hotbar (y = h-42..h-4, center +/- 140px) has visible UI pixels
            // (matches vanilla dark frames as well as custom resource-pack themed hotbars)
            int p1Hotbar = countHotbarPixels(img, halfW / 2 - 140, halfW / 2 + 140, h - 42, h - 4);
            int p2Hotbar = countHotbarPixels(img, halfW + halfW / 2 - 140, halfW + halfW / 2 + 140, h - 42, h - 4);
            // Verify P1 and P2 viewports are distinct scenes
            int diffPixels = 0;
            for (int y = (int) (h * 0.55); y < (int) (h * 0.80); y += 8) {
                for (int x = 20; x < halfW - 20; x += 8) {
                    if (img.getPixelRGBA(x, y) != img.getPixelRGBA(halfW + 4 + x, y)) {
                        diffPixels++;
                    }
                }
            }

            boolean ok = p1Terrain >= 500 && p2Terrain >= 500
                    && p1BadgeDark >= 200 && p2BadgeDark >= 200
                    && p1Hotbar >= 500 && p2Hotbar >= 500
                    && diffPixels >= 200;
            return String.format("%s: size=%dx%d, terrain=(%d,%d), badgeDark=(%d,%d), hotbarDark=(%d,%d), diff=%d",
                    ok ? "OK" : "FAIL", w, h, p1Terrain, p2Terrain, p1BadgeDark, p2BadgeDark, p1Hotbar, p2Hotbar, diffPixels);
        } catch (Throwable t) {
            return "FAIL: exception reading screenshot: " + t;
        }
    }

    private static int countTerrainPixels(com.mojang.blaze3d.platform.NativeImage img, int x0, int x1, int y0, int y1) {
        int count = 0;
        for (int y = y0; y < y1; y += 2) {
            for (int x = x0; x < x1; x += 2) {
                int abgr = img.getPixelRGBA(x, y);
                int r = abgr & 0xFF;
                int g = (abgr >> 8) & 0xFF;
                int b = (abgr >> 16) & 0xFF;
                // Exclude bright blue/gray sky (b > 160 && b > g) and pure black voids (r+g+b < 15)
                if (!(b > 160 && b > g) && (r + g + b) >= 15) {
                    count++;
                }
            }
        }
        return count;
    }

    private static int countBadgePixels(com.mojang.blaze3d.platform.NativeImage img, int x0, int x1, int y0, int y1) {
        int count = 0;
        for (int y = Math.max(0, y0); y < Math.min(img.getHeight(), y1); y++) {
            for (int x = Math.max(0, x0); x < Math.min(img.getWidth(), x1); x++) {
                int abgr = img.getPixelRGBA(x, y);
                int r = abgr & 0xFF;
                int g = (abgr >> 8) & 0xFF;
                int b = (abgr >> 16) & 0xFF;
                // 0x90000000 pill over sky or white clouds sits around <= 145 gray; reject raw blue sky and white clouds
                if (r < 145 && g < 145 && b < 155) {
                    count++;
                }
            }
        }
        return count;
    }

    private static int countHotbarPixels(com.mojang.blaze3d.platform.NativeImage img, int x0, int x1, int y0, int y1) {
        int count = 0;
        for (int y = Math.max(0, y0); y < Math.min(img.getHeight(), y1); y++) {
            for (int x = Math.max(0, x0); x < Math.min(img.getWidth(), x1); x++) {
                int abgr = img.getPixelRGBA(x, y);
                int r = abgr & 0xFF;
                int g = (abgr >> 8) & 0xFF;
                int b = (abgr >> 16) & 0xFF;
                // Count vanilla dark hotbar pixels OR themed non-terrain/non-white HUD pixels (e.g. blue/metallic pack hotbars)
                boolean darkFrame = r < 120 && g < 120 && b < 130;
                boolean blueOrThemedHud = b > 140 && b - g > 30 && b - r > 50;
                if (darkFrame || blueOrThemedHud) {
                    count++;
                }
            }
        }
        return count;
    }

    private static boolean isIrisShaderPackActive() {
        try {
            Class<?> iris = Class.forName("net.irisshaders.iris.Iris");
            return (boolean) iris.getMethod("isPackInUseQuick").invoke(null);
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void deleteWorldDirIfExists(Minecraft mc, String worldName) {
        Path worldDir = mc.gameDirectory.toPath().resolve("saves").resolve(worldName);
        if (!Files.exists(worldDir)) return;
        try (Stream<Path> walk = Files.walk(worldDir)) {
            walk.sorted(Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException ignored) {}
            });
        } catch (IOException ignored) {}
    }

    private void finishAndExit(Minecraft mc) {
        phase = Phase.FINISHED;
        long passed = results.stream().filter(TestResult::passed).count();
        long failed = results.size() - passed;

        LOGGER.info("==============================================================");
        LOGGER.info("TANDEM CRAFT INTEGRATION TEST SUMMARY: {}/{} PASSED ({} FAILED)", passed, results.size(), failed);
        for (TestResult r : results) {
            LOGGER.info("  [{}] {} — {}", r.passed() ? "PASS" : "FAIL", r.name(), r.detail());
        }
        LOGGER.info("==============================================================");

        this.exitWithFailure = !(failed == 0 && passed > 0);
        // Stop Minecraft cleanly so OpenGL, GLFW, OpenAL, and SDL3 tear down on the main thread
        // and return exit code 0 on pass (or exit(1) from MinecraftMixin.destroy TAIL on failure).
        mc.stop();
    }
}
