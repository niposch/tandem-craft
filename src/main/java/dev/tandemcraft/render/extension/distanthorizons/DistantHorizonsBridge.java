package dev.tandemcraft.render.extension.distanthorizons;

import com.seibel.distanthorizons.api.interfaces.override.rendering.IDhApiFramebuffer;
import com.seibel.distanthorizons.core.api.internal.ClientApi;
import com.seibel.distanthorizons.core.api.internal.SharedApi;
import com.seibel.distanthorizons.core.dependencyInjection.SingletonInjector;
import com.seibel.distanthorizons.core.level.ClientLevelModule;
import com.seibel.distanthorizons.core.level.DhClientLevel;
import com.seibel.distanthorizons.core.level.DhClientServerLevel;
import com.seibel.distanthorizons.core.level.IDhClientLevel;
import com.seibel.distanthorizons.core.pos.blockPos.DhBlockPos2D;
import com.seibel.distanthorizons.core.render.CameraZoom;
import com.seibel.distanthorizons.core.render.RenderBufferHandler;
import com.seibel.distanthorizons.core.util.RenderUtil;
import com.seibel.distanthorizons.core.util.math.DhMat4f;
import com.seibel.distanthorizons.core.util.math.DhVec3d;
import com.seibel.distanthorizons.core.util.objects.RollingAverage;
import com.seibel.distanthorizons.core.world.AbstractDhWorld;
import com.seibel.distanthorizons.core.world.IDhClientWorld;
import com.seibel.distanthorizons.core.wrapperInterfaces.minecraft.IMinecraftClientWrapper;
import com.seibel.distanthorizons.core.wrapperInterfaces.render.renderPass.IDhAntiAliasRenderer;
import com.seibel.distanthorizons.core.wrapperInterfaces.render.renderPass.IDhFarFadeRenderer;
import com.seibel.distanthorizons.core.wrapperInterfaces.render.renderPass.IDhFogRenderer;
import com.seibel.distanthorizons.core.wrapperInterfaces.render.renderPass.IDhMetaRenderer;
import com.seibel.distanthorizons.core.wrapperInterfaces.render.renderPass.IDhSsaoRenderer;
import com.seibel.distanthorizons.core.wrapperInterfaces.render.renderPass.IDhVanillaFadeRenderer;
import com.seibel.distanthorizons.core.wrapperInterfaces.world.IClientLevelWrapper;
import com.seibel.distanthorizons.core.wrapperInterfaces.world.ILevelWrapper;
import dev.tandemcraft.context.ContextManager;
import dev.tandemcraft.session.PlayerSlot;
import dev.tandemcraft.session.SplitSessionManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Isolated Distant Horizons 3.x runtime bridge.
 * <p>
 * Loaded strictly on demand when {@link DistantHorizonsExtension#isAvailable()} is true so
 * Tandem Craft retains zero hard runtime dependency on Distant Horizons.
 * <p>
 * Responsibilities:
 * <ol>
 *     <li>Swap DH's OpenGL offscreen FBO/texture sets ({@code GlDhMetaRenderer}, {@code GlDhTaaRenderer},
 *         {@code GlDhTaaShader}, {@code GlDhSSAORenderer}, {@code GlDhFogRenderer},
 *         {@code GlDhFarFadeRenderer}, {@code GlVanillaFadeRenderer}), {@link CameraZoom}, and
 *         {@link ClientApi}'s camera speed tracker per secondary viewport so asymmetric viewports
 *         never reallocate GPU textures every frame, TAA never ghosts across players, and zoom
 *         cones never leak across viewports.</li>
 *     <li>Publish immutable thread-safe {@link SlotWorldSnapshot}s strictly on the render thread
 *         so DH's 100ms background {@code ClientTickTimer} thread never races render-thread
 *         {@code Minecraft.getInstance().player/level} context swaps.</li>
 *     <li>Maintain an independent {@link ClientLevelModule.ClientRenderState} ({@code LodQuadTree} +
 *         {@code RenderBufferHandler}, sharing the level's {@code FullDataSourceProviderV2}) for
 *         each active secondary slot while Primary owns {@code ClientLevelModule.ClientRenderStateRef}.
 *         Every player's quadtree stays centered at their own exact position regardless of separation
 *         or viewing direction, eliminating LOD quality flickering and midpoint detail degradation.</li>
 *     <li>Manage secondary {@link IClientLevelWrapper} registration and cleanup across dimension
 *         changes and hot-leave without tearing down Player 1's active DH world.</li>
 * </ol>
 */
public final class DistantHorizonsBridge {
    private static final Logger LOGGER = LoggerFactory.getLogger("TandemCraft/DH");

    /**
     * Immutable per-slot world position snapshot published strictly on the render thread while
     * that slot's {@link ContextManager} scope is active, and read lock-free on DH's background
     * {@code ClientTickTimer} thread.
     */
    private record SlotWorldSnapshot(ResourceKey<Level> dimension, int blockX, int blockZ) {}

    private static final Map<Integer, SlotWorldSnapshot> SLOT_SNAPSHOTS = new ConcurrentHashMap<>();
    private static final Map<Integer, SlotDhState> SECONDARY_STATES = new ConcurrentHashMap<>();
    private static final SlotDhState PRIMARY_STASH = new SlotDhState();

    private static volatile @Nullable DhHandles handles;
    private static volatile boolean handlesResolved = false;

    private static @Nullable SlotDhState activeSwappedSecondary = null;
    private static @Nullable PlayerSlot activeRenderingSlot = null;

    private static final AtomicInteger ISOLATED_RENDER_PASSES = new AtomicInteger();
    private static final AtomicInteger CROSS_DIM_LEVELS_LOADED = new AtomicInteger();
    private static final AtomicInteger SECONDARY_QUADTREES_CREATED = new AtomicInteger();
    private static volatile float lastPrimaryNearClipBlocks = -1.0f;
    private static volatile float lastSecondaryNearClipBlocks = -1.0f;

    private DistantHorizonsBridge() {}

    public static void beforeViewportWorldRender(PlayerSlot slot) {
        activeRenderingSlot = slot;
        publishSlotSnapshotFromCurrentContext(slot, false);
        if (slot.isPrimary()) {
            return;
        }
        DhHandles h = resolveHandles();
        if (h == null) {
            return;
        }
        SlotDhState secondary = SECONDARY_STATES.computeIfAbsent(slot.slotIndex(), k -> new SlotDhState());
        try {
            // Save Primary's live singleton fields and load this secondary slot's dedicated fields.
            captureInto(h, PRIMARY_STASH);
            applyFrom(h, secondary);
            activeSwappedSecondary = secondary;
            ISOLATED_RENDER_PASSES.incrementAndGet();
        } catch (Throwable t) {
            LOGGER.warn("Failed to swap Distant Horizons render state before rendering slot {}", slot.playerNumber(), t);
        }
    }

    public static void afterViewportWorldRender(PlayerSlot slot) {
        try {
            // Refresh snapshot with the slot's freshly updated camera position before restoring Primary.
            publishSlotSnapshotFromCurrentContext(slot, true);
            float nearClip = RenderUtil.getNearClipPlaneInBlocks();
            if (slot.isPrimary()) {
                lastPrimaryNearClipBlocks = nearClip;
            } else {
                lastSecondaryNearClipBlocks = nearClip;
            }
            if (!slot.isPrimary() && activeSwappedSecondary != null) {
                DhHandles h = handles;
                if (h != null) {
                    try {
                        // Persist updated secondary GPU/TAA/camera/zoom state and immediately restore Primary.
                        captureInto(h, activeSwappedSecondary);
                        applyFrom(h, PRIMARY_STASH);
                    } catch (Throwable t) {
                        LOGGER.warn("Failed to restore Distant Horizons render state after rendering slot {}", slot.playerNumber(), t);
                    }
                }
                activeSwappedSecondary = null;
            }
        } finally {
            activeRenderingSlot = null;
        }
    }

    public static void onPlayerLevelChanged(PlayerSlot slot, @Nullable ClientLevel newLevel) {
        if (newLevel == null) {
            SLOT_SNAPSHOTS.remove(slot.slotIndex());
        } else {
            LocalPlayer p = slot.isPrimary() ? Minecraft.getInstance().player : slot.context().player();
            if (p != null) {
                SLOT_SNAPSHOTS.put(slot.slotIndex(),
                        new SlotWorldSnapshot(newLevel.dimension(), (int) Math.floor(p.getX()), (int) Math.floor(p.getZ())));
            }
        }
        if (slot.isPrimary()) {
            return;
        }
        SlotDhState state = SECONDARY_STATES.computeIfAbsent(slot.slotIndex(), k -> new SlotDhState());
        state.closeSlotRenderState();

        AbstractDhWorld world = SharedApi.getAbstractDhWorld();
        if (!(world instanceof IDhClientWorld clientWorld)) {
            state.trackedLevelWrapper = null;
            return;
        }

        // Unload previous secondary ClientLevelWrapper (ref-counted by DH; Primary's level stays alive).
        IClientLevelWrapper prevWrapper = state.trackedLevelWrapper;
        if (prevWrapper != null && (newLevel == null || prevWrapper.getWrappedMcObject() != newLevel)) {
            try {
                clientWorld.unloadLevel(prevWrapper);
            } catch (Throwable t) {
                LOGGER.debug("Ignoring DH unloadLevel error for secondary slot {}: {}", slot.playerNumber(), t.getMessage());
            }
            state.trackedLevelWrapper = null;
        }

        if (newLevel != null) {
            try (ContextManager.Scope ignored = ContextManager.push(slot, false)) {
                IMinecraftClientWrapper mcClient = SingletonInjector.INSTANCE.get(IMinecraftClientWrapper.class);
                if (mcClient != null) {
                    IClientLevelWrapper wrapper = mcClient.getWrappedClientLevel();
                    if (wrapper != null) {
                        state.trackedLevelWrapper = wrapper;
                        var dhLevel = clientWorld.getOrLoadLevel(wrapper);
                        if (dhLevel instanceof DhClientServerLevel csLevel && !csLevel.isRendering()) {
                            csLevel.startRenderer();
                            CROSS_DIM_LEVELS_LOADED.incrementAndGet();
                            LOGGER.info("Started Distant Horizons renderer for secondary slot {} in dimension {}",
                                    slot.playerNumber(), newLevel.dimension().location());
                        } else if (dhLevel instanceof DhClientLevel cLevel && !cLevel.isRendering()) {
                            cLevel.clientside.startRenderer();
                            CROSS_DIM_LEVELS_LOADED.incrementAndGet();
                            LOGGER.info("Started Distant Horizons client renderer for secondary slot {} in dimension {}",
                                    slot.playerNumber(), newLevel.dimension().location());
                        }
                    }
                }
            } catch (Throwable t) {
                LOGGER.warn("Failed to register Distant Horizons level for secondary slot {}", slot.playerNumber(), t);
            }
        }
    }

    public static void onPlayerDisposed(PlayerSlot slot) {
        SLOT_SNAPSHOTS.remove(slot.slotIndex());
        if (slot.isPrimary()) {
            return;
        }
        SlotDhState state = SECONDARY_STATES.remove(slot.slotIndex());
        if (state == null) {
            return;
        }

        state.closeSlotRenderState();

        IClientLevelWrapper prevWrapper = state.trackedLevelWrapper;
        state.trackedLevelWrapper = null;
        if (prevWrapper != null) {
            AbstractDhWorld world = SharedApi.getAbstractDhWorld();
            if (world instanceof IDhClientWorld clientWorld) {
                try {
                    clientWorld.unloadLevel(prevWrapper);
                } catch (Throwable t) {
                    LOGGER.debug("Ignoring DH unloadLevel error on dispose for slot {}: {}", slot.playerNumber(), t.getMessage());
                }
            }
        }

        // Free GL framebuffers & textures on the render thread.
        Minecraft mc = Minecraft.getInstance();
        if (mc != null) {
            if (mc.isSameThread()) {
                state.destroyGpuResources();
            } else {
                mc.execute(state::destroyGpuResources);
            }
        }
    }

    /**
     * Thread-safe check used by {@link DhClientServerLevel#clientTick()} and {@link DhClientLevel#clientTick()}
     * to determine whether any active split-screen player currently occupies {@code dhClientLevel}'s dimension.
     */
    public static boolean hasAnySlotInDhLevel(IDhClientLevel dhClientLevel) {
        ResourceKey<Level> targetDim = resolveDimensionKey(dhClientLevel);
        if (targetDim == null) {
            return false;
        }
        for (PlayerSlot slot : SplitSessionManager.get().slots()) {
            SlotWorldSnapshot snap = SLOT_SNAPSHOTS.get(slot.slotIndex());
            if (snap != null && targetDim.equals(snap.dimension())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Thread-safe lookup for a player's block position inside {@code dhClientLevel}'s dimension
     * (preferring Primary when present), used for dedicated-server {@code SyncOnLoadRequestQueue}.
     */
    public static @Nullable DhBlockPos2D getPrimaryOrFirstSlotPosInDhLevel(IDhClientLevel dhClientLevel) {
        ResourceKey<Level> targetDim = resolveDimensionKey(dhClientLevel);
        if (targetDim == null) {
            return null;
        }
        DhBlockPos2D fallback = null;
        for (PlayerSlot slot : SplitSessionManager.get().slots()) {
            SlotWorldSnapshot snap = SLOT_SNAPSHOTS.get(slot.slotIndex());
            if (snap != null && targetDim.equals(snap.dimension())) {
                DhBlockPos2D pos = new DhBlockPos2D(snap.blockX(), snap.blockZ());
                if (slot.isPrimary()) {
                    return pos;
                }
                if (fallback == null) {
                    fallback = pos;
                }
            }
        }
        return fallback;
    }

    /**
     * Called from {@link dev.tandemcraft.mixin.compat.distanthorizons.DistantHorizonsClientLevelModuleMixin}
     * on DH's background {@code ClientTickTimer} thread.
     * <p>
     * Primary (Slot 0) exclusively ticks {@code ClientRenderStateRef} at Primary's exact position,
     * while each secondary slot in {@code dhClientLevel}'s dimension maintains and ticks its own
     * dedicated {@link ClientLevelModule.ClientRenderState} (sharing {@code FullDataSourceProviderV2})
     * at that secondary player's exact position.
     *
     * @return {@code true} if split-screen handled this tick; {@code false} to let vanilla DH run.
     */
    public static boolean handleClientLevelTick(
            IDhClientLevel dhClientLevel,
            AtomicReference<ClientLevelModule.ClientRenderState> renderStateRef
    ) {
        SplitSessionManager manager = SplitSessionManager.get();
        if (!manager.isSplitScreenActive()) {
            return false;
        }

        ClientLevelModule.ClientRenderState primaryRenderState = renderStateRef.get();
        if (primaryRenderState == null) {
            return true;
        }

        int expectedDiameter = ClientLevelModule.ClientRenderState.getViewDiameterInBlocks();
        if (primaryRenderState.viewDiameterInBlocks != expectedDiameter) {
            primaryRenderState.close();
            renderStateRef.set(null);
            primaryRenderState = new ClientLevelModule.ClientRenderState(dhClientLevel, dhClientLevel.getFullDataProvider());
            renderStateRef.set(primaryRenderState);
        }

        ResourceKey<Level> targetDim = resolveDimensionKey(dhClientLevel);
        if (targetDim == null) {
            return true;
        }

        for (PlayerSlot slot : manager.slots()) {
            SlotWorldSnapshot snap = SLOT_SNAPSHOTS.get(slot.slotIndex());
            if (snap == null || !targetDim.equals(snap.dimension())) {
                continue;
            }
            DhBlockPos2D slotPos = new DhBlockPos2D(snap.blockX(), snap.blockZ());

            if (slot.isPrimary()) {
                primaryRenderState.quadtree.tryTick(slotPos);
            } else {
                SlotDhState slotState = SECONDARY_STATES.computeIfAbsent(slot.slotIndex(), k -> new SlotDhState());
                ClientLevelModule.ClientRenderState secRenderState = slotState.getOrCreateRenderState(dhClientLevel, expectedDiameter);
                if (secRenderState != null) {
                    secRenderState.quadtree.tryTick(slotPos);
                }
            }
        }
        return true;
    }

    /**
     * Forwards {@code ClientLevelModule.OnDataSourceUpdated} / {@code reloadPos} to all secondary
     * per-slot quadtrees attached to {@code dhClientLevel} so newly generated or modified chunks
     * update cleanly on every player's viewport.
     */
    public static void onDataSourceUpdated(IDhClientLevel dhClientLevel, long sectionPos) {
        for (SlotDhState state : SECONDARY_STATES.values()) {
            ClientLevelModule.ClientRenderState sec = state.slotRenderState;
            if (sec != null && state.slotRenderStateLevel == dhClientLevel && sec.quadtree != null) {
                sec.quadtree.queuePosToReload(sectionPos);
            }
        }
    }

    /**
     * Forwards {@code ClientLevelModule.clearRenderCache()} to all secondary per-slot quadtrees
     * attached to {@code dhClientLevel}.
     */
    public static void onClearRenderCache(IDhClientLevel dhClientLevel) {
        for (SlotDhState state : SECONDARY_STATES.values()) {
            ClientLevelModule.ClientRenderState sec = state.slotRenderState;
            if (sec != null && state.slotRenderStateLevel == dhClientLevel && sec.quadtree != null) {
                sec.quadtree.clearRenderDataCache();
            }
        }
    }

    /**
     * Forwards {@code ClientLevelModule.onGeneratorPlanChanged()} to all secondary per-slot quadtrees
     * attached to {@code dhClientLevel}.
     */
    public static void onGeneratorPlanChanged(IDhClientLevel dhClientLevel) {
        for (SlotDhState state : SECONDARY_STATES.values()) {
            ClientLevelModule.ClientRenderState sec = state.slotRenderState;
            if (sec != null && state.slotRenderStateLevel == dhClientLevel && sec.quadtree != null) {
                sec.quadtree.onConfigValueSet();
            }
        }
    }

    /**
     * Closes any secondary per-slot {@link ClientLevelModule.ClientRenderState} attached to
     * {@code dhClientLevel} when DH stops or closes that level's renderer.
     */
    public static void onLevelRendererStopped(IDhClientLevel dhClientLevel) {
        for (SlotDhState state : SECONDARY_STATES.values()) {
            if (state.slotRenderStateLevel == dhClientLevel) {
                state.closeSlotRenderState();
            }
        }
    }

    /**
     * Returns a secondary slot's dedicated {@link RenderBufferHandler} if the currently rendering
     * secondary player has one active for {@code dhClientLevel}, or {@code null} to use the level's
     * primary {@link RenderBufferHandler}.
     */
    public static @Nullable RenderBufferHandler getActiveSlotOverrideBufferHandler(IDhClientLevel dhClientLevel) {
        PlayerSlot slot = activeRenderingSlot;
        if (slot == null || slot.isPrimary()) {
            return null;
        }
        SlotDhState state = SECONDARY_STATES.get(slot.slotIndex());
        if (state == null) {
            return null;
        }
        ClientLevelModule.ClientRenderState sec = state.slotRenderState;
        if (sec != null && state.slotRenderStateLevel == dhClientLevel) {
            return sec.renderBufferHandler;
        }
        return null;
    }

    // --- Diagnostics for integration tests ---

    public static int isolatedRenderPasses() {
        return ISOLATED_RENDER_PASSES.get();
    }

    public static int crossDimensionLevelsLoaded() {
        return CROSS_DIM_LEVELS_LOADED.get();
    }

    public static int secondaryQuadtreesCreated() {
        return SECONDARY_QUADTREES_CREATED.get();
    }

    public static int trackedSecondaryStateCount() {
        return SECONDARY_STATES.size();
    }

    public static boolean hasActiveDhWorld() {
        return SharedApi.getAbstractDhWorld() != null;
    }

    public static void simulateSecondaryClientApiDisconnect() {
        ClientApi.INSTANCE.onClientOnlyDisconnected();
    }

    public static boolean isSecondaryMetaStateDistinctFromPrimary(int slotIndex) {
        SlotDhState sec = SECONDARY_STATES.get(slotIndex);
        DhHandles h = handles;
        if (sec == null || h == null || !sec.metaInitialized) {
            return false;
        }
        try {
            Object primaryFb = h.metaFramebuffer != null ? h.metaFramebuffer.get(h.metaRenderer) : null;
            return sec.metaFramebuffer != null && sec.metaFramebuffer != primaryFb;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean isSecondaryMetaSizedFor(int slotIndex, int expectedWidth, int expectedHeight) {
        SlotDhState sec = SECONDARY_STATES.get(slotIndex);
        return sec != null && sec.metaInitialized
                && sec.metaTextureWidth == expectedWidth
                && sec.metaTextureHeight == expectedHeight;
    }

    public static boolean hasDistinctSecondaryQuadtree(int slotIndex) {
        SlotDhState sec = SECONDARY_STATES.get(slotIndex);
        if (sec == null || sec.slotRenderState == null || sec.slotRenderStateLevel == null) {
            return false;
        }
        RenderBufferHandler primaryHandler = sec.slotRenderStateLevel.getRenderBufferHandler();
        return sec.slotRenderState.renderBufferHandler != null
                && sec.slotRenderState.renderBufferHandler != primaryHandler;
    }

    /**
     * Returns {@code int[]{centerX, centerZ}} for the primary (slot 0) or secondary (slotIndex > 0)
     * active {@code LodQuadTree}, or {@code null} if not initialized yet.
     */
    public static int @Nullable [] getQuadtreeCenter(int slotIndex) {
        var qt = resolveQuadTreeForDiagnostics(slotIndex);
        if (qt == null) {
            return null;
        }
        DhBlockPos2D c = qt.getCenterBlockPos();
        return c != null ? new int[]{c.x, c.z} : null;
    }

    /**
     * Returns all currently enabled {@code LodRenderSection.pos} keys for the given slot's
     * {@code LodQuadTree}, used by integration tests to verify zero LOD section flickering.
     */
    public static long @Nullable [] getEnabledSectionPositions(int slotIndex) {
        var qt = resolveQuadTreeForDiagnostics(slotIndex);
        if (qt == null) {
            return null;
        }
        java.util.ArrayList<com.seibel.distanthorizons.core.render.QuadTree.LodRenderSection> sections = new java.util.ArrayList<>();
        qt.populateListWithEnabledRenderSections(sections);
        long[] positions = new long[sections.size()];
        for (int i = 0; i < sections.size(); i++) {
            var s = sections.get(i);
            positions[i] = s != null ? s.pos : Long.MIN_VALUE;
        }
        return positions;
    }

    private static @Nullable com.seibel.distanthorizons.core.render.QuadTree.LodQuadTree resolveQuadTreeForDiagnostics(int slotIndex) {
        if (slotIndex > 0) {
            SlotDhState sec = SECONDARY_STATES.get(slotIndex);
            return (sec != null && sec.slotRenderState != null) ? sec.slotRenderState.quadtree : null;
        }
        for (SlotDhState sec : SECONDARY_STATES.values()) {
            if (sec.slotRenderStateLevel != null) {
                RenderBufferHandler primaryHandler = sec.slotRenderStateLevel.getRenderBufferHandler();
                if (primaryHandler != null && primaryHandler.lodQuadTree != null) {
                    return primaryHandler.lodQuadTree;
                }
            }
        }
        return null;
    }

    public static float lastPrimaryNearClipBlocks() {
        return lastPrimaryNearClipBlocks;
    }

    public static float lastSecondaryNearClipBlocks() {
        return lastSecondaryNearClipBlocks;
    }

    public static double avgCameraSpeed() {
        return ClientApi.INSTANCE.getAvgCameraSpeed();
    }

    public static void resetDiagnostics() {
        ISOLATED_RENDER_PASSES.set(0);
        CROSS_DIM_LEVELS_LOADED.set(0);
        SECONDARY_QUADTREES_CREATED.set(0);
    }

    // --- Internals ---

    private static void publishSlotSnapshotFromCurrentContext(PlayerSlot slot, boolean preferCamera) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.level == null || mc.player == null) {
            return;
        }
        double x = mc.player.getX();
        double z = mc.player.getZ();
        if (preferCamera && mc.gameRenderer != null) {
            var cam = mc.gameRenderer.getMainCamera();
            if (cam != null && cam.isInitialized()) {
                Vec3 camPos = cam.getPosition();
                x = camPos.x;
                z = camPos.z;
            }
        }
        SLOT_SNAPSHOTS.put(slot.slotIndex(),
                new SlotWorldSnapshot(mc.level.dimension(), (int) Math.floor(x), (int) Math.floor(z)));
    }

    private static @Nullable ResourceKey<Level> resolveDimensionKey(IDhClientLevel dhClientLevel) {
        try {
            // Prefer getLevelWrapper() first: on DhClientServerLevel this returns the immutable
            // IServerLevelWrapper (wrapping ServerLevel) without ever reading MC_CLIENT.getWrappedClientLevel().
            ILevelWrapper levelWrapper = dhClientLevel.getLevelWrapper();
            if (levelWrapper != null && levelWrapper.getWrappedMcObject() instanceof Level lvl) {
                return lvl.dimension();
            }
            IClientLevelWrapper clientWrapper = dhClientLevel.getClientLevelWrapper();
            if (clientWrapper != null && clientWrapper.getWrappedMcObject() instanceof Level lvl) {
                return lvl.dimension();
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static @Nullable DhHandles resolveHandles() {
        if (handlesResolved) {
            return handles;
        }
        handlesResolved = true;
        try {
            DhHandles h = new DhHandles();
            handles = h;
            return h;
        } catch (Throwable t) {
            LOGGER.warn("Could not resolve Distant Horizons OpenGL renderer handles; running with lifecycle guards only", t);
            handles = null;
            return null;
        }
    }

    private static void captureInto(DhHandles h, SlotDhState dst) throws IllegalAccessException {
        if (h.metaRenderer != null && h.metaRenderObjectsCreated != null) {
            dst.metaActiveFramebufferId = h.metaActiveFramebufferId.getInt(h.metaRenderer);
            dst.metaActiveColorTextureId = h.metaActiveColorTextureId.getInt(h.metaRenderer);
            dst.metaActiveDepthTextureId = h.metaActiveDepthTextureId.getInt(h.metaRenderer);
            dst.metaTextureWidth = h.metaTextureWidth.getInt(h.metaRenderer);
            dst.metaTextureHeight = h.metaTextureHeight.getInt(h.metaRenderer);
            dst.metaFramebuffer = h.metaFramebuffer.get(h.metaRenderer);
            dst.metaNullableColorTexture = h.metaNullableColorTexture.get(h.metaRenderer);
            dst.metaDepthTexture = h.metaDepthTexture.get(h.metaRenderer);
            dst.metaUsingMcFramebuffer = h.metaUsingMcFramebuffer.getBoolean(h.metaRenderer);
            dst.metaRenderObjectsCreated = h.metaRenderObjectsCreated.getBoolean(h.metaRenderer);
            dst.metaInitialized = true;
        }

        if (h.taaRenderer != null && h.taaFramebufferA != null) {
            dst.taaWidth = h.taaWidth.getInt(h.taaRenderer);
            dst.taaHeight = h.taaHeight.getInt(h.taaRenderer);
            dst.taaFramebufferA = h.taaFramebufferA.getInt(h.taaRenderer);
            dst.taaFramebufferB = h.taaFramebufferB.getInt(h.taaRenderer);
            dst.taaColorTextureA = h.taaColorTextureA.getInt(h.taaRenderer);
            dst.taaColorTextureB = h.taaColorTextureB.getInt(h.taaRenderer);
            dst.taaTextureAIsHistory = h.taaTextureAIsHistory.getBoolean(h.taaRenderer);
        }

        if (h.taaShader != null && h.taaShaderPrevMatrix != null && h.taaShaderPrevCameraPos != null) {
            DhMat4f liveMat = (DhMat4f) h.taaShaderPrevMatrix.get(h.taaShader);
            if (liveMat != null) dst.taaPrevProjMvm.set(liveMat);
            DhVec3d livePos = (DhVec3d) h.taaShaderPrevCameraPos.get(h.taaShader);
            if (livePos != null) dst.taaPrevCameraPos.set(livePos);
        }

        capturePostPass(h.ssao, dst.ssao);
        capturePostPass(h.fog, dst.fog);
        capturePostPass(h.farFade, dst.farFade);
        capturePostPass(h.vanillaFade, dst.vanillaFade);

        if (h.clientApiLastCameraPos != null && h.clientApiMsSinceSpeedCheck != null) {
            DhVec3d camPos = (DhVec3d) h.clientApiLastCameraPos.get(ClientApi.INSTANCE);
            if (camPos != null) dst.lastCameraPosForSpeedCheck.set(camPos);
            dst.msSinceLastSpeedCheck = h.clientApiMsSinceSpeedCheck.getLong(ClientApi.INSTANCE);
            dst.cameraSpeedInitialized = true;
        }
        captureRollingAverage(h, dst);

        CameraZoom zoom = CameraZoom.INSTANCE;
        if (zoom != null) {
            dst.zoomMagnification = zoom.magnification;
            dst.zoomConeTanHalfAngle = zoom.coneTanHalfAngle;
            dst.zoomLookDirectionX = zoom.lookDirectionX;
            dst.zoomLookDirectionZ = zoom.lookDirectionZ;
        }
    }

    private static void applyFrom(DhHandles h, SlotDhState src) throws IllegalAccessException {
        if (h.metaRenderer != null && h.metaRenderObjectsCreated != null) {
            h.metaActiveFramebufferId.setInt(h.metaRenderer, src.metaActiveFramebufferId);
            h.metaActiveColorTextureId.setInt(h.metaRenderer, src.metaActiveColorTextureId);
            h.metaActiveDepthTextureId.setInt(h.metaRenderer, src.metaActiveDepthTextureId);
            com.seibel.distanthorizons.core.render.DhApiRenderProxy.activeOpenGlDhColorTextureId = src.metaActiveColorTextureId;
            com.seibel.distanthorizons.core.render.DhApiRenderProxy.activeOpenGlDhDepthTextureId = src.metaActiveDepthTextureId;
            h.metaTextureWidth.setInt(h.metaRenderer, src.metaTextureWidth);
            h.metaTextureHeight.setInt(h.metaRenderer, src.metaTextureHeight);
            h.metaFramebuffer.set(h.metaRenderer, src.metaFramebuffer);
            h.metaNullableColorTexture.set(h.metaRenderer, src.metaNullableColorTexture);
            h.metaDepthTexture.set(h.metaRenderer, src.metaDepthTexture);
            h.metaUsingMcFramebuffer.setBoolean(h.metaRenderer, src.metaUsingMcFramebuffer);
            h.metaRenderObjectsCreated.setBoolean(h.metaRenderer, src.metaRenderObjectsCreated);
        }

        if (h.taaRenderer != null && h.taaFramebufferA != null) {
            h.taaWidth.setInt(h.taaRenderer, src.taaWidth);
            h.taaHeight.setInt(h.taaRenderer, src.taaHeight);
            h.taaFramebufferA.setInt(h.taaRenderer, src.taaFramebufferA);
            h.taaFramebufferB.setInt(h.taaRenderer, src.taaFramebufferB);
            h.taaColorTextureA.setInt(h.taaRenderer, src.taaColorTextureA);
            h.taaColorTextureB.setInt(h.taaRenderer, src.taaColorTextureB);
            h.taaTextureAIsHistory.setBoolean(h.taaRenderer, src.taaTextureAIsHistory);
        }

        if (h.taaShader != null && h.taaShaderPrevMatrix != null && h.taaShaderPrevCameraPos != null) {
            DhMat4f liveMat = (DhMat4f) h.taaShaderPrevMatrix.get(h.taaShader);
            if (liveMat != null) liveMat.set(src.taaPrevProjMvm);
            DhVec3d livePos = (DhVec3d) h.taaShaderPrevCameraPos.get(h.taaShader);
            if (livePos != null) livePos.set(src.taaPrevCameraPos);
        }

        applyPostPass(h.ssao, src.ssao);
        applyPostPass(h.fog, src.fog);
        applyPostPass(h.farFade, src.farFade);
        applyPostPass(h.vanillaFade, src.vanillaFade);

        if (h.clientApiLastCameraPos != null && h.clientApiMsSinceSpeedCheck != null) {
            if (!src.cameraSpeedInitialized) {
                // Seed newly created secondary slot with its live position & current timestamp so
                // joining far from (0,0,0) never injects a bogus teleport speed spike into overdraw prevention.
                Minecraft mc = Minecraft.getInstance();
                if (mc != null && mc.player != null) {
                    src.lastCameraPosForSpeedCheck.set(mc.player.getX(), mc.player.getY(), mc.player.getZ());
                }
                src.msSinceLastSpeedCheck = System.currentTimeMillis();
                src.cameraSpeedInitialized = true;
            }
            h.clientApiLastCameraPos.set(ClientApi.INSTANCE, src.lastCameraPosForSpeedCheck.copy());
            h.clientApiMsSinceSpeedCheck.setLong(ClientApi.INSTANCE, src.msSinceLastSpeedCheck);
        }
        applyRollingAverage(h, src);

        CameraZoom zoom = CameraZoom.INSTANCE;
        if (zoom != null) {
            zoom.magnification = src.zoomMagnification;
            zoom.coneTanHalfAngle = src.zoomConeTanHalfAngle;
            zoom.lookDirectionX = src.zoomLookDirectionX;
            zoom.lookDirectionZ = src.zoomLookDirectionZ;
        }
    }

    private static void captureRollingAverage(DhHandles h, SlotDhState dst) throws IllegalAccessException {
        if (h.cameraSpeedRollingAvg == null || h.rollingAvgValues == null) return;
        double[] live = (double[]) h.rollingAvgValues.get(h.cameraSpeedRollingAvg);
        if (live != null) {
            if (dst.speedValues == null || dst.speedValues.length != live.length) {
                dst.speedValues = new double[live.length];
            }
            System.arraycopy(live, 0, dst.speedValues, 0, live.length);
        }
        dst.speedCurrentSize = h.rollingAvgCurrentSize.getInt(h.cameraSpeedRollingAvg);
        dst.speedIndex = h.rollingAvgIndex.getInt(h.cameraSpeedRollingAvg);
        dst.speedSum = h.rollingAvgSum.getDouble(h.cameraSpeedRollingAvg);
        dst.speedLifetimeCount = h.rollingAvgLifetimeCount.getLong(h.cameraSpeedRollingAvg);
    }

    private static void applyRollingAverage(DhHandles h, SlotDhState src) throws IllegalAccessException {
        if (h.cameraSpeedRollingAvg == null || h.rollingAvgValues == null) return;
        double[] live = (double[]) h.rollingAvgValues.get(h.cameraSpeedRollingAvg);
        if (live != null) {
            if (src.speedValues != null && src.speedValues.length == live.length) {
                System.arraycopy(src.speedValues, 0, live, 0, live.length);
            } else {
                java.util.Arrays.fill(live, 0.0);
            }
        }
        h.rollingAvgCurrentSize.setInt(h.cameraSpeedRollingAvg, src.speedCurrentSize);
        h.rollingAvgIndex.setInt(h.cameraSpeedRollingAvg, src.speedIndex);
        h.rollingAvgSum.setDouble(h.cameraSpeedRollingAvg, src.speedSum);
        h.rollingAvgLifetimeCount.setLong(h.cameraSpeedRollingAvg, src.speedLifetimeCount);
    }

    private static void capturePostPass(@Nullable PostPassHandle h, PostPassState dst) throws IllegalAccessException {
        if (h == null) return;
        dst.width = h.width.getInt(h.instance);
        dst.height = h.height.getInt(h.instance);
        dst.framebuffer = h.framebuffer.getInt(h.instance);
        dst.texture = h.texture.getInt(h.instance);
    }

    private static void applyPostPass(@Nullable PostPassHandle h, PostPassState src) throws IllegalAccessException {
        if (h == null) return;
        h.width.setInt(h.instance, src.width);
        h.height.setInt(h.instance, src.height);
        h.framebuffer.setInt(h.instance, src.framebuffer);
        h.texture.setInt(h.instance, src.texture);
    }

    private static @Nullable Field findField(Class<?> cls, String name) {
        Class<?> cur = cls;
        while (cur != null && cur != Object.class) {
            try {
                Field f = cur.getDeclaredField(name);
                f.setAccessible(true);
                return f;
            } catch (NoSuchFieldException ignored) {
                cur = cur.getSuperclass();
            }
        }
        return null;
    }

    private static void invokeDestroyQuietly(@Nullable Object obj) {
        if (obj == null) return;
        try {
            Method m = obj.getClass().getMethod("destroy");
            m.invoke(obj);
        } catch (Throwable ignored) {
        }
    }

    private static void deleteFboQuietly(int id) {
        if (id > 0) {
            try {
                GL30.glDeleteFramebuffers(id);
            } catch (Throwable ignored) {
            }
        }
    }

    private static void deleteTextureQuietly(int id) {
        if (id > 0) {
            try {
                GL11.glDeleteTextures(id);
            } catch (Throwable ignored) {
            }
        }
    }

    private static final class PostPassHandle {
        final Object instance;
        final Field width;
        final Field height;
        final Field framebuffer;
        final Field texture;

        private PostPassHandle(Object instance, Field width, Field height, Field framebuffer, Field texture) {
            this.instance = instance;
            this.width = width;
            this.height = height;
            this.framebuffer = framebuffer;
            this.texture = texture;
        }

        static @Nullable PostPassHandle resolve(@Nullable Object instance, String fboField, String texField) {
            if (instance == null) return null;
            Class<?> cls = instance.getClass();
            Field w = findField(cls, "width");
            Field h = findField(cls, "height");
            Field fbo = findField(cls, fboField);
            Field tex = findField(cls, texField);
            if (w == null || h == null || fbo == null || tex == null) return null;
            return new PostPassHandle(instance, w, h, fbo, tex);
        }
    }

    private static final class PostPassState {
        int width = -1;
        int height = -1;
        int framebuffer = -1;
        int texture = -1;

        void destroy() {
            deleteFboQuietly(framebuffer);
            deleteTextureQuietly(texture);
            framebuffer = -1;
            texture = -1;
            width = -1;
            height = -1;
        }
    }

    private static final class DhHandles {
        final @Nullable Object metaRenderer;
        final @Nullable Field metaActiveFramebufferId;
        final @Nullable Field metaActiveColorTextureId;
        final @Nullable Field metaActiveDepthTextureId;
        final @Nullable Field metaTextureWidth;
        final @Nullable Field metaTextureHeight;
        final @Nullable Field metaFramebuffer;
        final @Nullable Field metaNullableColorTexture;
        final @Nullable Field metaDepthTexture;
        final @Nullable Field metaUsingMcFramebuffer;
        final @Nullable Field metaRenderObjectsCreated;

        final @Nullable Object taaRenderer;
        final @Nullable Field taaWidth;
        final @Nullable Field taaHeight;
        final @Nullable Field taaFramebufferA;
        final @Nullable Field taaFramebufferB;
        final @Nullable Field taaColorTextureA;
        final @Nullable Field taaColorTextureB;
        final @Nullable Field taaTextureAIsHistory;

        final @Nullable Object taaShader;
        final @Nullable Field taaShaderPrevMatrix;
        final @Nullable Field taaShaderPrevCameraPos;

        final @Nullable PostPassHandle ssao;
        final @Nullable PostPassHandle fog;
        final @Nullable PostPassHandle farFade;
        final @Nullable PostPassHandle vanillaFade;

        final @Nullable Field clientApiLastCameraPos;
        final @Nullable Field clientApiMsSinceSpeedCheck;
        final @Nullable RollingAverage cameraSpeedRollingAvg;
        final @Nullable Field rollingAvgValues;
        final @Nullable Field rollingAvgCurrentSize;
        final @Nullable Field rollingAvgIndex;
        final @Nullable Field rollingAvgSum;
        final @Nullable Field rollingAvgLifetimeCount;

        DhHandles() {
            Object meta = SingletonInjector.INSTANCE.get(IDhMetaRenderer.class);
            if (meta != null && findField(meta.getClass(), "renderObjectsCreated") != null) {
                this.metaRenderer = meta;
                Class<?> mc = meta.getClass();
                this.metaActiveFramebufferId = findField(mc, "activeFramebufferId");
                this.metaActiveColorTextureId = findField(mc, "activeColorTextureId");
                this.metaActiveDepthTextureId = findField(mc, "activeDepthTextureId");
                this.metaTextureWidth = findField(mc, "textureWidth");
                this.metaTextureHeight = findField(mc, "textureHeight");
                this.metaFramebuffer = findField(mc, "framebuffer");
                this.metaNullableColorTexture = findField(mc, "nullableColorTexture");
                this.metaDepthTexture = findField(mc, "depthTexture");
                this.metaUsingMcFramebuffer = findField(mc, "usingMcFramebuffer");
                this.metaRenderObjectsCreated = findField(mc, "renderObjectsCreated");
            } else {
                this.metaRenderer = null;
                this.metaActiveFramebufferId = null;
                this.metaActiveColorTextureId = null;
                this.metaActiveDepthTextureId = null;
                this.metaTextureWidth = null;
                this.metaTextureHeight = null;
                this.metaFramebuffer = null;
                this.metaNullableColorTexture = null;
                this.metaDepthTexture = null;
                this.metaUsingMcFramebuffer = null;
                this.metaRenderObjectsCreated = null;
            }

            Object taa = SingletonInjector.INSTANCE.get(IDhAntiAliasRenderer.class);
            if (taa != null && findField(taa.getClass(), "framebufferA") != null) {
                this.taaRenderer = taa;
                Class<?> tc = taa.getClass();
                this.taaWidth = findField(tc, "width");
                this.taaHeight = findField(tc, "height");
                this.taaFramebufferA = findField(tc, "framebufferA");
                this.taaFramebufferB = findField(tc, "framebufferB");
                this.taaColorTextureA = findField(tc, "colorTextureA");
                this.taaColorTextureB = findField(tc, "colorTextureB");
                this.taaTextureAIsHistory = findField(tc, "textureAIsHistory");
            } else {
                this.taaRenderer = null;
                this.taaWidth = null;
                this.taaHeight = null;
                this.taaFramebufferA = null;
                this.taaFramebufferB = null;
                this.taaColorTextureA = null;
                this.taaColorTextureB = null;
                this.taaTextureAIsHistory = null;
            }

            Object shaderInst = null;
            Field prevMat = null;
            Field prevPos = null;
            if (this.taaRenderer != null) {
                try {
                    String shaderClassName = this.taaRenderer.getClass().getName().replace("GlDhTaaRenderer", "GlDhTaaShader");
                    Class<?> shaderCls = Class.forName(shaderClassName, false, this.taaRenderer.getClass().getClassLoader());
                    Field instField = findField(shaderCls, "INSTANCE");
                    if (instField != null) {
                        shaderInst = instField.get(null);
                        prevMat = findField(shaderCls, "previousDhProjMvmMatrix");
                        prevPos = findField(shaderCls, "previousCameraPos");
                    }
                } catch (Throwable ignored) {
                }
            }
            this.taaShader = shaderInst;
            this.taaShaderPrevMatrix = prevMat;
            this.taaShaderPrevCameraPos = prevPos;

            this.ssao = PostPassHandle.resolve(
                    SingletonInjector.INSTANCE.get(IDhSsaoRenderer.class), "ssaoFramebuffer", "ssaoTexture");
            this.fog = PostPassHandle.resolve(
                    SingletonInjector.INSTANCE.get(IDhFogRenderer.class), "fogFramebuffer", "fogTexture");
            this.farFade = PostPassHandle.resolve(
                    SingletonInjector.INSTANCE.get(IDhFarFadeRenderer.class), "fadeFramebuffer", "fadeTexture");
            this.vanillaFade = PostPassHandle.resolve(
                    SingletonInjector.INSTANCE.get(IDhVanillaFadeRenderer.class), "fadeFramebuffer", "fadeTexture");

            this.clientApiLastCameraPos = findField(ClientApi.class, "lastCameraPosForSpeedCheck");
            this.clientApiMsSinceSpeedCheck = findField(ClientApi.class, "msSinceLastSpeedCheck");

            RollingAverage avg = null;
            Field avgVals = null;
            Field avgSize = null;
            Field avgIdx = null;
            Field avgSum = null;
            Field avgCount = null;
            try {
                Field avgField = findField(ClientApi.class, "cameraSpeedRollingAverage");
                if (avgField != null && avgField.get(ClientApi.INSTANCE) instanceof RollingAverage ra) {
                    avg = ra;
                    avgVals = findField(RollingAverage.class, "values");
                    avgSize = findField(RollingAverage.class, "currentSize");
                    avgIdx = findField(RollingAverage.class, "index");
                    avgSum = findField(RollingAverage.class, "sum");
                    avgCount = findField(RollingAverage.class, "lifetimeCount");
                }
            } catch (Throwable ignored) {
            }
            this.cameraSpeedRollingAvg = avg;
            this.rollingAvgValues = avgVals;
            this.rollingAvgCurrentSize = avgSize;
            this.rollingAvgIndex = avgIdx;
            this.rollingAvgSum = avgSum;
            this.rollingAvgLifetimeCount = avgCount;
        }
    }

    private static final class SlotDhState {
        // GlDhMetaRenderer state (defaults trigger clean creation on first secondary render)
        boolean metaInitialized = false;
        int metaActiveFramebufferId = -1;
        int metaActiveColorTextureId = -1;
        int metaActiveDepthTextureId = -1;
        int metaTextureWidth = 0;
        int metaTextureHeight = 0;
        @Nullable Object metaFramebuffer = null;
        @Nullable Object metaNullableColorTexture = null;
        @Nullable Object metaDepthTexture = null;
        boolean metaUsingMcFramebuffer = false;
        boolean metaRenderObjectsCreated = false;

        // GlDhTaaRenderer + GlDhTaaShader state (-1 matches DH's uninitialized sentinels)
        int taaWidth = -1;
        int taaHeight = -1;
        int taaFramebufferA = -1;
        int taaFramebufferB = -1;
        int taaColorTextureA = -1;
        int taaColorTextureB = -1;
        boolean taaTextureAIsHistory = true;
        final DhMat4f taaPrevProjMvm = new DhMat4f();
        final DhVec3d taaPrevCameraPos = new DhVec3d();

        // Post-processing FBO/texture state
        final PostPassState ssao = new PostPassState();
        final PostPassState fog = new PostPassState();
        final PostPassState farFade = new PostPassState();
        final PostPassState vanillaFade = new PostPassState();

        // ClientApi camera speed tracking & CameraZoom isolation
        boolean cameraSpeedInitialized = false;
        final DhVec3d lastCameraPosForSpeedCheck = new DhVec3d();
        long msSinceLastSpeedCheck = 0L;
        double @Nullable [] speedValues = null;
        int speedCurrentSize = 0;
        int speedIndex = 0;
        double speedSum = 0.0;
        long speedLifetimeCount = 0L;
        double zoomMagnification = CameraZoom.NOT_ZOOMED_MAGNIFICATION;
        double zoomConeTanHalfAngle = 0.0;
        double zoomLookDirectionX = 0.0;
        double zoomLookDirectionZ = 0.0;

        // Level tracking & dedicated per-slot LodQuadTree + RenderBufferHandler
        @Nullable IClientLevelWrapper trackedLevelWrapper = null;
        volatile @Nullable ClientLevelModule.ClientRenderState slotRenderState = null;
        volatile @Nullable IDhClientLevel slotRenderStateLevel = null;

        synchronized @Nullable ClientLevelModule.ClientRenderState getOrCreateRenderState(
                IDhClientLevel dhClientLevel, int expectedViewDiameter
        ) {
            ClientLevelModule.ClientRenderState cur = this.slotRenderState;
            if (cur != null && this.slotRenderStateLevel == dhClientLevel
                    && cur.viewDiameterInBlocks == expectedViewDiameter) {
                return cur;
            }
            closeSlotRenderState();
            try {
                ClientLevelModule.ClientRenderState created =
                        new ClientLevelModule.ClientRenderState(dhClientLevel, dhClientLevel.getFullDataProvider());
                this.slotRenderStateLevel = dhClientLevel;
                this.slotRenderState = created;
                SECONDARY_QUADTREES_CREATED.incrementAndGet();
                return created;
            } catch (Throwable t) {
                LOGGER.warn("Failed to create per-slot Distant Horizons ClientRenderState", t);
                return null;
            }
        }

        synchronized void closeSlotRenderState() {
            ClientLevelModule.ClientRenderState cur = this.slotRenderState;
            this.slotRenderState = null;
            this.slotRenderStateLevel = null;
            if (cur != null) {
                try {
                    cur.close();
                } catch (Throwable ignored) {
                }
            }
        }

        void destroyGpuResources() {
            if (metaNullableColorTexture != null) {
                invokeDestroyQuietly(metaNullableColorTexture);
                metaNullableColorTexture = null;
            }
            if (metaDepthTexture != null) {
                invokeDestroyQuietly(metaDepthTexture);
                metaDepthTexture = null;
            }
            if (metaFramebuffer != null && !metaUsingMcFramebuffer) {
                if (metaFramebuffer instanceof IDhApiFramebuffer fb) {
                    try {
                        fb.destroy();
                    } catch (Throwable ignored) {
                    }
                } else {
                    invokeDestroyQuietly(metaFramebuffer);
                }
            }
            metaFramebuffer = null;
            metaRenderObjectsCreated = false;
            metaInitialized = false;

            deleteFboQuietly(taaFramebufferA);
            deleteFboQuietly(taaFramebufferB);
            deleteTextureQuietly(taaColorTextureA);
            deleteTextureQuietly(taaColorTextureB);
            taaFramebufferA = -1;
            taaFramebufferB = -1;
            taaColorTextureA = -1;
            taaColorTextureB = -1;
            taaWidth = -1;
            taaHeight = -1;

            ssao.destroy();
            fog.destroy();
            farFade.destroy();
            vanillaFade.destroy();
        }
    }
}
