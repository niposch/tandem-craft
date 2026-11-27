package dev.tandemcraft.mixin.accessor;

import net.minecraft.client.KeyMapping;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.Map;

@Mixin(KeyMapping.class)
public interface KeyMappingAccessor {
    @Accessor("ALL")
    static Map<String, KeyMapping> tandem$getAll() {
        throw new AssertionError();
    }

    @Accessor("isDown")
    boolean tandem$isDown();

    @Accessor("isDown")
    void tandem$setDown(boolean down);

    @Accessor("clickCount")
    int tandem$getClickCount();

    @Accessor("clickCount")
    void tandem$setClickCount(int count);
}
