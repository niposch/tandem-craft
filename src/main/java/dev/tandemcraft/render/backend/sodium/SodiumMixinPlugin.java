package dev.tandemcraft.render.backend.sodium;

import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;

/**
 * Only applies Sodium compatibility mixins when Sodium is present on the classpath.
 */
public final class SodiumMixinPlugin implements IMixinConfigPlugin {
    private boolean sodiumPresent;

    @Override
    public void onLoad(String mixinPackage) {
        try {
            Class.forName("net.caffeinemc.mods.sodium.client.render.SodiumWorldRenderer", false, getClass().getClassLoader());
            sodiumPresent = true;
        } catch (ClassNotFoundException ignored) {
            sodiumPresent = false;
        }
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        return sodiumPresent;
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
