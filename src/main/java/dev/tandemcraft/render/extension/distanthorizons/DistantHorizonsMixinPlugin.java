package dev.tandemcraft.render.extension.distanthorizons;

import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;

/**
 * Only applies Distant Horizons compatibility mixins when Distant Horizons 3.x is present on the classpath.
 * Uses resource lookup (never {@link Class#forName}) so target classes are never loaded before Mixin transforms them.
 */
public final class DistantHorizonsMixinPlugin implements IMixinConfigPlugin {
    private boolean distantHorizonsPresent;

    @Override
    public void onLoad(String mixinPackage) {
        ClassLoader loader = getClass().getClassLoader();
        distantHorizonsPresent = loader != null
                && loader.getResource("com/seibel/distanthorizons/core/api/internal/ClientApi.class") != null
                && loader.getResource("com/seibel/distanthorizons/core/level/ClientLevelModule.class") != null;
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        return distantHorizonsPresent;
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {}

    @Override
    public List<String> getMixins() {
        return null;
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}
}
