package me.aleksilassila.litematica.printer.v26_3.mixin;

import me.aleksilassila.litematica.printer.v26_3.FreeLook;
import me.aleksilassila.litematica.printer.v26_3.LitematicaMixinMod;
import net.minecraft.client.Camera;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArgs;
import org.spongepowered.asm.mixin.injection.invoke.arg.Args;

@Mixin(Camera.class)
public class MixinCamera {
    @ModifyArgs(method = "alignWithEntity", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;setRotation(FF)V"))
    private void onUpdateSetRotationArgs(Args args) {
        FreeLook freeLook = LitematicaMixinMod.freeLook;

        if (freeLook.isEnabled()) {
            args.set(0, freeLook.getCameraYaw());
            args.set(1, freeLook.getCameraPitch());
        }
    }
}
