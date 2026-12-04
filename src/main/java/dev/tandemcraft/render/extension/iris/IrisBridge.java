package dev.tandemcraft.render.extension.iris;

import com.mojang.blaze3d.pipeline.RenderTarget;
import dev.tandemcraft.session.PlayerSlot;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Isolated Iris Shaders runtime bridge (zero compile-time or runtime hard dependencies).
 * <p>
 * Solves three fundamental single-JVM split-screen shader incompatibilities:
 * <ol>
 *     <li><strong>Per-slot {@code RenderTargets} depth-buffer &amp; G-buffer isolation:</strong>
 *         Every split-screen {@code TextureTarget} starts with {@code iris$depthBufferVersion == 1}.
 *         When switching between equal-sized panes (2P or P2-&gt;P3 in 3P), Iris's
 *         {@code RenderTargets.resizeIfNeeded()} sees identical version &amp; dimensions and skips
 *         rebinding {@code currentDepthTexture}, causing P2/P3 to render against the previous
 *         player's depth buffer and stale {@code clear: false} G-buffers. Detecting
 *         {@code currentDepthTexture != slotTarget.getDepthTextureId()} and invalidating
 *         {@code cachedDepthBufferVersion} + {@code fullClearRequired} rebinds the exact slot
 *         depth texture (~5 GL calls, zero texture reallocation) and clears stale buffers cleanly.</li>
 *     <li><strong>Iris + Distant Horizons asymmetric viewport sync:</strong>
 *         {@code DHCompatInternal} caches a single {@code depthTexNoTranslucent} and
 *         {@code storedDepthTex}, and {@code LodRendererEvents} caches static
 *         {@code textureWidth/textureHeight}. In asymmetric layouts (e.g. 3P: P1=3440x719,
 *         P2/P3=1718x719), P2/P3's half-width depth texture otherwise stays bound when P1 renders,
 *         creating a hard vertical seam down the middle of P1's sky. Primary always retains
 *         ownership of {@code DHCompatInternal}'s live {@code depthTexNoTranslucent}; around every
 *         secondary viewport render we stash Primary's live DH-compat fields, swap in that
 *         secondary slot's dedicated {@code DepthTexture}, and immediately restore Primary in
 *         {@link #afterViewportWorldRender(PlayerSlot)} so Iris never sees a disposed resource.</li>
 *     <li><strong>{@code CapturedRenderingState} &amp; {@code Iris.lastDimension} isolation:</strong>
 *         Preserves Primary's {@code CapturedRenderingState} across secondary viewport passes and
 *         keeps {@code Iris.lastDimension} aligned with Primary's dimension across secondary joins.</li>
 * </ol>
 */
public final class IrisBridge {
    private static final Logger LOGGER = LoggerFactory.getLogger("TandemCraft/Iris");

    private static final Map<Integer, SlotIrisState> SECONDARY_STATES = new ConcurrentHashMap<>();
    private static final PrimaryStash PRIMARY_STASH = new PrimaryStash();
    private static final AtomicInteger ISOLATED_RENDER_PASSES = new AtomicInteger();

    private static volatile @Nullable IrisHandles handles;
    private static volatile boolean handlesResolved = false;

    private static @Nullable Object trackedPipeline = null;
    private static @Nullable Object lastPrimaryDimension = null;
    private static int lastPrimaryDhDepthWidth = -1;
    private static int lastPrimaryDhDepthHeight = -1;
    private static @Nullable SlotIrisState activeSwappedSecondary = null;
    private static @Nullable Object activeSwappedDhInternal = null;

    private IrisBridge() {}

    public static void beforeViewportWorldRender(PlayerSlot slot) {
        IrisHandles h = resolveHandles();
        if (h == null) {
            return;
        }
        try {
            Object pipeline = h.getActivePipeline();
            if (pipeline == null || !h.irisPipelineClass.isInstance(pipeline)) {
                return;
            }

            if (trackedPipeline != pipeline) {
                resetTrackedPipeline(h, pipeline);
            }

            Minecraft mc = Minecraft.getInstance();
            RenderTarget slotTarget = slot.context().renderTarget();
            if (slotTarget == null && mc != null) {
                slotTarget = mc.getMainRenderTarget();
            }
            if (slotTarget == null) {
                return;
            }

            // 1. Ensure Iris's RenderTargets rebinds this slot's depth texture even when
            //    width/height and iris$depthBufferVersion match the previous slot.
            syncMainRenderTargets(h, pipeline, slotTarget);

            if (slot.isPrimary()) {
                if (h.irisGetCurrentDimension != null) {
                    Object dim = h.irisGetCurrentDimension.invoke(null);
                    if (dim != null) {
                        lastPrimaryDimension = dim;
                    }
                }
                syncPrimaryDhCompat(h, pipeline, slotTarget);
            } else {
                SlotIrisState secState = SECONDARY_STATES.computeIfAbsent(slot.slotIndex(), k -> new SlotIrisState());
                enterSecondaryDhCompat(h, pipeline, slot, secState, slotTarget);

                captureRenderingState(h, PRIMARY_STASH.capturedStateHolder);
                if (secState.capturedState != null) {
                    applyRenderingState(h, secState.capturedState);
                }
                activeSwappedSecondary = secState;
            }

            ISOLATED_RENDER_PASSES.incrementAndGet();
        } catch (Throwable t) {
            LOGGER.warn("Failed to isolate Iris state before rendering slot {}", slot.playerNumber(), t);
        }
    }

    public static void afterViewportWorldRender(PlayerSlot slot) {
        if (slot.isPrimary()) {
            return;
        }
        IrisHandles h = handles;
        if (h != null) {
            try {
                if (activeSwappedSecondary != null) {
                    captureRenderingState(h, activeSwappedSecondary);
                    if (PRIMARY_STASH.capturedStateHolder.capturedState != null) {
                        applyRenderingState(h, PRIMARY_STASH.capturedStateHolder.capturedState);
                    }
                }
            } catch (Throwable t) {
                LOGGER.warn("Failed to restore Iris CapturedRenderingState after rendering slot {}", slot.playerNumber(), t);
            }
            try {
                exitSecondaryDhCompat(h);
            } catch (Throwable t) {
                LOGGER.warn("Failed to restore Iris DH compat state after rendering slot {}", slot.playerNumber(), t);
            }
        }
        activeSwappedSecondary = null;
        activeSwappedDhInternal = null;
    }

    public static void onPlayerLevelChanged(PlayerSlot slot, @Nullable ClientLevel newLevel) {
        IrisHandles h = resolveHandles();
        if (h == null || h.irisLastDimension == null) {
            return;
        }
        try {
            if (slot.isPrimary()) {
                if (newLevel == null) {
                    lastPrimaryDimension = null;
                } else if (h.irisGetCurrentDimension != null) {
                    lastPrimaryDimension = h.irisGetCurrentDimension.invoke(null);
                }
                return;
            }
            // Restore Primary's dimension into Iris.lastDimension so secondary joins/dimension
            // changes never poison Primary's future dimension-change detection.
            if (lastPrimaryDimension != null) {
                h.irisLastDimension.set(null, lastPrimaryDimension);
            }
        } catch (Throwable ignored) {
        }
    }

    public static void onPlayerDisposed(PlayerSlot slot) {
        if (slot.isPrimary()) {
            return;
        }
        SlotIrisState state = SECONDARY_STATES.remove(slot.slotIndex());
        if (state == null) {
            return;
        }
        IrisHandles h = handles;
        if (h == null) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc != null) {
            if (mc.isSameThread()) {
                state.destroyOwnedDhDepth(h);
            } else {
                mc.execute(() -> state.destroyOwnedDhDepth(h));
            }
        }
    }

    public static int isolatedRenderPasses() {
        return ISOLATED_RENDER_PASSES.get();
    }

    public static void resetDiagnostics() {
        ISOLATED_RENDER_PASSES.set(0);
    }

    // --- Internals ---

    private static void resetTrackedPipeline(IrisHandles h, Object newPipeline) {
        for (SlotIrisState st : SECONDARY_STATES.values()) {
            st.destroyOwnedDhDepth(h);
        }
        PRIMARY_STASH.dhDepthNoTranslucent = null;
        PRIMARY_STASH.dhActive = false;
        lastPrimaryDhDepthWidth = -1;
        lastPrimaryDhDepthHeight = -1;
        trackedPipeline = newPipeline;
    }

    private static void syncMainRenderTargets(IrisHandles h, Object pipeline, RenderTarget slotTarget) throws IllegalAccessException {
        if (h.pipelineRenderTargets == null || h.rtCurrentDepthTexture == null || h.rtCachedDepthBufferVersion == null) {
            return;
        }
        Object renderTargets = h.pipelineRenderTargets.get(pipeline);
        if (renderTargets == null) {
            return;
        }
        int slotDepthId = slotTarget.getDepthTextureId();
        int currentIrisDepthId = h.rtCurrentDepthTexture.getInt(renderTargets);
        if (slotDepthId > 0 && currentIrisDepthId != slotDepthId) {
            // Force RenderTargets.resizeIfNeeded() to rebind slotDepthId across all owned framebuffers
            // without reallocating color targets when width/height match.
            h.rtCachedDepthBufferVersion.setInt(renderTargets, Integer.MIN_VALUE);
            if (h.rtFullClearRequired != null) {
                h.rtFullClearRequired.setBoolean(renderTargets, true);
            }
            if (h.rtTranslucentDepthDirty != null) {
                h.rtTranslucentDepthDirty.setBoolean(renderTargets, true);
            }
            if (h.rtHandDepthDirty != null) {
                h.rtHandDepthDirty.setBoolean(renderTargets, true);
            }
        }
    }

    private static void syncPrimaryDhCompat(IrisHandles h, Object pipeline, RenderTarget slotTarget) throws Exception {
        Object dhInternal = h.getDhCompatInternal(pipeline);
        if (dhInternal == null || (h.dhShaderlessInstance != null && dhInternal == h.dhShaderlessInstance)) {
            return;
        }

        int w = Math.max(1, slotTarget.width);
        int hPx = Math.max(1, slotTarget.height);

        if (h.lodEventsTexWidth != null && h.lodEventsTexHeight != null) {
            h.lodEventsTexWidth.setInt(null, w);
            h.lodEventsTexHeight.setInt(null, hPx);
        }

        if (h.dhDepthTexNoTranslucent != null && h.depthTextureResize != null && h.depthFormat32F != null) {
            Object livePrimaryDepth = h.dhDepthTexNoTranslucent.get(dhInternal);
            if (livePrimaryDepth != null && (lastPrimaryDhDepthWidth != w || lastPrimaryDhDepthHeight != hPx)) {
                h.depthTextureResize.invoke(livePrimaryDepth, w, hPx, h.depthFormat32F);
                lastPrimaryDhDepthWidth = w;
                lastPrimaryDhDepthHeight = hPx;
            }
            if (h.dhTranslucentDepthDirty != null) {
                h.dhTranslucentDepthDirty.setBoolean(dhInternal, true);
            }
        }

        if (h.dhCachedVersion != null && h.rtExtGetDepthBufferVersion != null && h.rtExtClass.isInstance(slotTarget)) {
            int version = (int) h.rtExtGetDepthBufferVersion.invoke(slotTarget);
            h.dhCachedVersion.setInt(dhInternal, version);
        }

        if (h.dhActiveOpenGlDepthTex != null && h.dhReconnectTextures != null) {
            int activeDhDepthTexId = h.dhActiveOpenGlDepthTex.getInt(null);
            if (activeDhDepthTexId > 0) {
                h.dhReconnectTextures.invoke(dhInternal, activeDhDepthTexId);
            }
        }
    }

    private static void enterSecondaryDhCompat(
            IrisHandles h,
            Object pipeline,
            PlayerSlot slot,
            SlotIrisState secState,
            RenderTarget slotTarget
    ) throws Exception {
        Object dhInternal = h.getDhCompatInternal(pipeline);
        if (dhInternal == null || (h.dhShaderlessInstance != null && dhInternal == h.dhShaderlessInstance)) {
            activeSwappedDhInternal = null;
            PRIMARY_STASH.dhActive = false;
            return;
        }

        int w = Math.max(1, slotTarget.width);
        int hPx = Math.max(1, slotTarget.height);

        // Stash Primary's live DHCompatInternal + LodRendererEvents fields before swapping.
        PRIMARY_STASH.lodWidth = h.lodEventsTexWidth != null ? h.lodEventsTexWidth.getInt(null) : w;
        PRIMARY_STASH.lodHeight = h.lodEventsTexHeight != null ? h.lodEventsTexHeight.getInt(null) : hPx;
        PRIMARY_STASH.dhDepthNoTranslucent = h.dhDepthTexNoTranslucent != null ? h.dhDepthTexNoTranslucent.get(dhInternal) : null;
        PRIMARY_STASH.dhCachedVersion = h.dhCachedVersion != null ? h.dhCachedVersion.getInt(dhInternal) : 0;
        PRIMARY_STASH.dhStoredDepthTex = h.dhStoredDepthTex != null ? h.dhStoredDepthTex.getInt(dhInternal) : 0;
        PRIMARY_STASH.dhActive = true;
        activeSwappedDhInternal = dhInternal;

        if (h.lodEventsTexWidth != null && h.lodEventsTexHeight != null) {
            h.lodEventsTexWidth.setInt(null, w);
            h.lodEventsTexHeight.setInt(null, hPx);
        }

        if (h.dhDepthTexNoTranslucent != null && h.depthTextureCtor != null && h.depthFormat32F != null) {
            if (secState.dhDepthNoTranslucent == null) {
                secState.dhDepthNoTranslucent = h.depthTextureCtor.newInstance(
                        "DH depth tex P" + slot.playerNumber(), w, hPx, h.depthFormat32F);
                secState.dhDepthWidth = w;
                secState.dhDepthHeight = hPx;
            } else if (secState.dhDepthWidth != w || secState.dhDepthHeight != hPx) {
                if (h.depthTextureResize != null) {
                    h.depthTextureResize.invoke(secState.dhDepthNoTranslucent, w, hPx, h.depthFormat32F);
                    secState.dhDepthWidth = w;
                    secState.dhDepthHeight = hPx;
                }
            }
            h.dhDepthTexNoTranslucent.set(dhInternal, secState.dhDepthNoTranslucent);
            if (h.dhTranslucentDepthDirty != null) {
                h.dhTranslucentDepthDirty.setBoolean(dhInternal, true);
            }
        }

        if (h.dhCachedVersion != null && h.rtExtGetDepthBufferVersion != null && h.rtExtClass.isInstance(slotTarget)) {
            int version = (int) h.rtExtGetDepthBufferVersion.invoke(slotTarget);
            h.dhCachedVersion.setInt(dhInternal, version);
        }

        if (h.dhActiveOpenGlDepthTex != null && h.dhReconnectTextures != null) {
            int activeDhDepthTexId = h.dhActiveOpenGlDepthTex.getInt(null);
            if (activeDhDepthTexId > 0) {
                h.dhReconnectTextures.invoke(dhInternal, activeDhDepthTexId);
            }
        }
    }

    private static void exitSecondaryDhCompat(IrisHandles h) throws Exception {
        if (!PRIMARY_STASH.dhActive || activeSwappedDhInternal == null) {
            return;
        }
        Object dhInternal = activeSwappedDhInternal;
        PRIMARY_STASH.dhActive = false;

        if (h.lodEventsTexWidth != null && h.lodEventsTexHeight != null) {
            h.lodEventsTexWidth.setInt(null, PRIMARY_STASH.lodWidth);
            h.lodEventsTexHeight.setInt(null, PRIMARY_STASH.lodHeight);
        }
        if (h.dhDepthTexNoTranslucent != null) {
            h.dhDepthTexNoTranslucent.set(dhInternal, PRIMARY_STASH.dhDepthNoTranslucent);
        }
        if (h.dhTranslucentDepthDirty != null) {
            h.dhTranslucentDepthDirty.setBoolean(dhInternal, true);
        }
        if (h.dhCachedVersion != null) {
            h.dhCachedVersion.setInt(dhInternal, PRIMARY_STASH.dhCachedVersion);
        }
        if (h.dhReconnectTextures != null && PRIMARY_STASH.dhStoredDepthTex > 0) {
            // Re-attach Primary's DH depth texture immediately (skipping createDepthTex since cachedVersion matches).
            Minecraft mc = Minecraft.getInstance();
            RenderTarget curTarget = mc != null ? mc.getMainRenderTarget() : null;
            if (curTarget != null && h.dhCachedVersion != null && h.rtExtGetDepthBufferVersion != null && h.rtExtClass.isInstance(curTarget)) {
                h.dhCachedVersion.setInt(dhInternal, (int) h.rtExtGetDepthBufferVersion.invoke(curTarget));
            }
            h.dhReconnectTextures.invoke(dhInternal, PRIMARY_STASH.dhStoredDepthTex);
            if (h.dhCachedVersion != null) {
                h.dhCachedVersion.setInt(dhInternal, PRIMARY_STASH.dhCachedVersion);
            }
        }
        PRIMARY_STASH.dhDepthNoTranslucent = null;
    }

    private static void captureRenderingState(IrisHandles h, SlotIrisState dst) throws IllegalAccessException {
        if (h.capturedStateTarget == null || h.capturedStateFields == null) {
            return;
        }
        Object[] arr = dst.capturedState;
        if (arr == null || arr.length != h.capturedStateFields.length) {
            arr = new Object[h.capturedStateFields.length];
            dst.capturedState = arr;
        }
        for (int i = 0; i < h.capturedStateFields.length; i++) {
            arr[i] = h.capturedStateFields[i].get(h.capturedStateTarget);
        }
    }

    private static void applyRenderingState(IrisHandles h, Object[] values) throws IllegalAccessException {
        if (h.capturedStateTarget == null || h.capturedStateFields == null || values == null) {
            return;
        }
        for (int i = 0; i < h.capturedStateFields.length; i++) {
            h.capturedStateFields[i].set(h.capturedStateTarget, values[i]);
        }
    }

    private static @Nullable IrisHandles resolveHandles() {
        if (handlesResolved) {
            return handles;
        }
        handlesResolved = true;
        try {
            IrisHandles h = new IrisHandles();
            handles = h;
            return h;
        } catch (Throwable t) {
            LOGGER.warn("Could not resolve Iris Shaders internals; running with pipeline destroy guard only", t);
            handles = null;
            return null;
        }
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

    private static final class PrimaryStash {
        final SlotIrisState capturedStateHolder = new SlotIrisState();
        boolean dhActive = false;
        int lodWidth = 0;
        int lodHeight = 0;
        @Nullable Object dhDepthNoTranslucent = null;
        int dhCachedVersion = 0;
        int dhStoredDepthTex = 0;
    }

    private static final class SlotIrisState {
        @Nullable Object dhDepthNoTranslucent = null;
        int dhDepthWidth = -1;
        int dhDepthHeight = -1;
        Object @Nullable [] capturedState = null;

        void destroyOwnedDhDepth(IrisHandles h) {
            if (dhDepthNoTranslucent != null && h.depthTextureDestroy != null) {
                try {
                    h.depthTextureDestroy.invoke(dhDepthNoTranslucent);
                } catch (Throwable ignored) {
                }
            }
            dhDepthNoTranslucent = null;
            dhDepthWidth = -1;
            dhDepthHeight = -1;
        }
    }

    private static final class IrisHandles {
        final Class<?> irisClass;
        final Method irisGetPipelineManager;
        final @Nullable Method irisGetCurrentDimension;
        final @Nullable Field irisLastDimension;
        final Method pmGetPipelineNullable;

        final Class<?> irisPipelineClass;
        final @Nullable Field pipelineRenderTargets;
        final @Nullable Method pipelineGetDhCompat;

        final @Nullable Field rtCurrentDepthTexture;
        final @Nullable Field rtCachedDepthBufferVersion;
        final @Nullable Field rtFullClearRequired;
        final @Nullable Field rtTranslucentDepthDirty;
        final @Nullable Field rtHandDepthDirty;

        final @Nullable Class<?> rtExtClass;
        final @Nullable Method rtExtGetDepthBufferVersion;

        final @Nullable Method dhCompatGetInstance;
        final @Nullable Object dhShaderlessInstance;
        final @Nullable Field dhDepthTexNoTranslucent;
        final @Nullable Field dhTranslucentDepthDirty;
        final @Nullable Field dhCachedVersion;
        final @Nullable Field dhStoredDepthTex;
        final @Nullable Method dhReconnectTextures;
        final @Nullable Field lodEventsTexWidth;
        final @Nullable Field lodEventsTexHeight;
        final @Nullable Field dhActiveOpenGlDepthTex;

        final @Nullable Constructor<?> depthTextureCtor;
        final @Nullable Method depthTextureResize;
        final @Nullable Method depthTextureDestroy;
        final @Nullable Object depthFormat32F;

        final @Nullable Object capturedStateTarget;
        final Field @Nullable [] capturedStateFields;

        IrisHandles() throws Exception {
            ClassLoader cl = Thread.currentThread().getContextClassLoader();
            if (cl == null) {
                cl = IrisBridge.class.getClassLoader();
            }

            this.irisClass = Class.forName("net.irisshaders.iris.Iris", true, cl);
            this.irisGetPipelineManager = irisClass.getMethod("getPipelineManager");
            Method getDim = null;
            try {
                getDim = irisClass.getMethod("getCurrentDimension");
            } catch (NoSuchMethodException ignored) {}
            this.irisGetCurrentDimension = getDim;
            this.irisLastDimension = findField(irisClass, "lastDimension");

            Class<?> pmClass = Class.forName("net.irisshaders.iris.pipeline.PipelineManager", true, cl);
            this.pmGetPipelineNullable = pmClass.getMethod("getPipelineNullable");

            this.irisPipelineClass = Class.forName("net.irisshaders.iris.pipeline.IrisRenderingPipeline", true, cl);
            this.pipelineRenderTargets = findField(irisPipelineClass, "renderTargets");
            Method getDh = null;
            try {
                getDh = irisPipelineClass.getMethod("getDHCompat");
            } catch (NoSuchMethodException ignored) {}
            this.pipelineGetDhCompat = getDh;

            Class<?> rtClass = Class.forName("net.irisshaders.iris.targets.RenderTargets", true, cl);
            this.rtCurrentDepthTexture = findField(rtClass, "currentDepthTexture");
            this.rtCachedDepthBufferVersion = findField(rtClass, "cachedDepthBufferVersion");
            this.rtFullClearRequired = findField(rtClass, "fullClearRequired");
            this.rtTranslucentDepthDirty = findField(rtClass, "translucentDepthDirty");
            this.rtHandDepthDirty = findField(rtClass, "handDepthDirty");

            Class<?> extCls = null;
            Method extGetVer = null;
            try {
                extCls = Class.forName("net.irisshaders.iris.targets.Blaze3dRenderTargetExt", true, cl);
                extGetVer = extCls.getMethod("iris$getDepthBufferVersion");
            } catch (Throwable ignored) {}
            this.rtExtClass = extCls;
            this.rtExtGetDepthBufferVersion = extGetVer;

            // Optional Iris + Distant Horizons compat handles
            Method dhGetInst = null;
            Object shaderless = null;
            Field dhDepthNoTrans = null;
            Field dhTransDirty = null;
            Field dhCachedVer = null;
            Field dhStoredTex = null;
            Method dhReconnect = null;
            Field lodW = null;
            Field lodH = null;
            Field dhProxyDepth = null;
            Constructor<?> dtCtor = null;
            Method dtResize = null;
            Method dtDestroy = null;
            Object fmt32F = null;
            try {
                Class<?> dhCompatCls = Class.forName("net.irisshaders.iris.compat.dh.DHCompat", true, cl);
                dhGetInst = dhCompatCls.getMethod("getInstance");

                Class<?> dhIntCls = Class.forName("net.irisshaders.iris.compat.dh.DHCompatInternal", true, cl);
                Field shaderlessField = findField(dhIntCls, "SHADERLESS");
                if (shaderlessField != null) {
                    shaderless = shaderlessField.get(null);
                }
                dhDepthNoTrans = findField(dhIntCls, "depthTexNoTranslucent");
                dhTransDirty = findField(dhIntCls, "translucentDepthDirty");
                dhCachedVer = findField(dhIntCls, "cachedVersion");
                dhStoredTex = findField(dhIntCls, "storedDepthTex");
                dhReconnect = dhIntCls.getMethod("reconnectDHTextures", int.class);

                Class<?> lodEventsCls = Class.forName("net.irisshaders.iris.compat.dh.LodRendererEvents", true, cl);
                lodW = findField(lodEventsCls, "textureWidth");
                lodH = findField(lodEventsCls, "textureHeight");

                Class<?> dtCls = Class.forName("net.irisshaders.iris.targets.DepthTexture", true, cl);
                Class<?> fmtCls = Class.forName("net.irisshaders.iris.gl.texture.DepthBufferFormat", true, cl);
                fmt32F = fmtCls.getField("DEPTH32F").get(null);
                dtCtor = dtCls.getConstructor(String.class, int.class, int.class, fmtCls);
                dtResize = dtCls.getDeclaredMethod("resize", int.class, int.class, fmtCls);
                dtResize.setAccessible(true);
                dtDestroy = dtCls.getMethod("destroy");

                Class<?> dhProxyCls = Class.forName("com.seibel.distanthorizons.core.render.DhApiRenderProxy", true, cl);
                dhProxyDepth = findField(dhProxyCls, "activeOpenGlDhDepthTextureId");
            } catch (Throwable ignored) {
                // Distant Horizons not present or older Iris DH compat layout — gracefully skipped
            }
            this.dhCompatGetInstance = dhGetInst;
            this.dhShaderlessInstance = shaderless;
            this.dhDepthTexNoTranslucent = dhDepthNoTrans;
            this.dhTranslucentDepthDirty = dhTransDirty;
            this.dhCachedVersion = dhCachedVer;
            this.dhStoredDepthTex = dhStoredTex;
            this.dhReconnectTextures = dhReconnect;
            this.lodEventsTexWidth = lodW;
            this.lodEventsTexHeight = lodH;
            this.dhActiveOpenGlDepthTex = dhProxyDepth;
            this.depthTextureCtor = dtCtor;
            this.depthTextureResize = dtResize;
            this.depthTextureDestroy = dtDestroy;
            this.depthFormat32F = fmt32F;

            Object capTarget = null;
            Field[] capFields = null;
            try {
                Class<?> capCls = Class.forName("net.irisshaders.iris.uniforms.CapturedRenderingState", true, cl);
                Field inst = capCls.getDeclaredField("INSTANCE");
                inst.setAccessible(true);
                capTarget = inst.get(null);
                List<Field> fs = new ArrayList<>();
                for (Field f : capCls.getDeclaredFields()) {
                    if (Modifier.isStatic(f.getModifiers())) continue;
                    f.setAccessible(true);
                    fs.add(f);
                }
                capFields = fs.toArray(new Field[0]);
            } catch (Throwable ignored) {}
            this.capturedStateTarget = capTarget;
            this.capturedStateFields = capFields;
        }

        @Nullable Object getActivePipeline() throws Exception {
            Object pm = irisGetPipelineManager.invoke(null);
            return pm != null ? pmGetPipelineNullable.invoke(pm) : null;
        }

        @Nullable Object getDhCompatInternal(Object pipeline) throws Exception {
            if (pipelineGetDhCompat == null || dhCompatGetInstance == null) {
                return null;
            }
            Object dhCompat = pipelineGetDhCompat.invoke(pipeline);
            return dhCompat != null ? dhCompatGetInstance.invoke(dhCompat) : null;
        }
    }
}
