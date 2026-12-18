package me.aleksilassila.litematica.printer.v26_3.mixin;

import me.aleksilassila.litematica.printer.v26_3.MovementHandler;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Match modern vanilla's cardinal/diagonal speed to declared lattice input. */
@Mixin(Entity.class)
public class MixinEntity {
    @ModifyVariable(method = "moveRelative", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private float printer$movementSpeed(float speed) {
        Minecraft client = Minecraft.getInstance();
        return (Object) this == client.player ? speed * MovementHandler.movementSpeedScale() : speed;
    }
}
