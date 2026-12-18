package me.aleksilassila.litematica.printer.v26_3.mixin;

import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(LocalPlayer.class)
public interface MixinAccessorClientPlayerEntity {
    @Accessor("xLast")
    double printer$getLastSentX();
    @Accessor("yLast")
    double printer$getLastSentY();
    @Accessor("zLast")
    double printer$getLastSentZ();

    @Accessor("sprintTriggerTime")
    void setTicksLeftToDoubleTapSprint(int ticksLeftToDoubleTapSprint);

    @Accessor("xRotLast")
    float getLastPitch();
    @Accessor("xRotLast")
    void setLastPitch(float lastPitch);

    @Accessor("yRotLast")
    float getLastYaw();
    @Accessor("yRotLast")
    void setLastYaw(float lastYaw);
}
