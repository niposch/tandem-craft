package dev.tandemcraft.mixin.accessor;

import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(MouseHandler.class)
public interface MouseHandlerAccessor {
    @Invoker("onPress")
    void tandem$invokeOnPress(long windowPointer, int button, int action, int modifiers);
    @Accessor("xpos")
    double tandem$getXpos();

    @Accessor("xpos")
    void tandem$setXpos(double xpos);

    @Accessor("ypos")
    double tandem$getYpos();

    @Accessor("ypos")
    void tandem$setYpos(double ypos);

    @Accessor("mouseGrabbed")
    boolean tandem$isMouseGrabbed();

    @Accessor("mouseGrabbed")
    void tandem$setMouseGrabbed(boolean grabbed);

    @Accessor("accumulatedDX")
    double tandem$getAccumulatedDX();

    @Accessor("accumulatedDX")
    void tandem$setAccumulatedDX(double dx);

    @Accessor("accumulatedDY")
    double tandem$getAccumulatedDY();

    @Accessor("accumulatedDY")
    void tandem$setAccumulatedDY(double dy);
}
