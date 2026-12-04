package dev.tandemcraft.render.extension.iris;

import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;

/**
 * Only applies Iris Shaders compatibility mixins when Iris is present on the classpath.
 * Uses resource lookup (never {@link Class#forName}) so target classes are never loaded
 * before Mixin transforms them.
 */
public final class IrisMixinPlugin implements IMixinConfigPlugin {
    private boolean irisPresent;

    @Override
    public void onLoad(String mixinPackage) {
        ClassLoader loader = getClass().getClassLoader();
        irisPresent = loader != null
                && loader.getResource("net/irisshaders/iris/Iris.class") != null
                && loader.getResource("net/irisshaders/iris/pipeline/PipelineManager.class") != null;
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        return irisPresent;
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
