package me.aleksilassila.litematica.printer.v26_3.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import me.aleksilassila.litematica.printer.v26_3.config.PrinterConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Input;
import me.aleksilassila.litematica.printer.v26_3.LitematicaMixinMod;
import me.aleksilassila.litematica.printer.v26_3.MovementHandler;
import me.aleksilassila.litematica.printer.v26_3.Printer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LocalPlayer.class)
public class MixinClientPlayerEntity {
    @Inject(method = "tick", at = @At("RETURN"))
    private void printer$finishWaterTurn(CallbackInfo ci) {
        MovementHandler.finishWaterTurn((LocalPlayer) (Object) this);
    }

    @Inject(method = "applyInput", at = @At("HEAD"))
    private void printer$validateMovementInput(CallbackInfo ci) {
        LocalPlayer player = (LocalPlayer) (Object) this;
        MovementHandler.validateMovementInput(player);
        MovementHandler.applyWaterTurn(player);
    }

    @ModifyExpressionValue(method = "sendChanges", at = @At(value = "FIELD",
            target = "Lnet/minecraft/client/player/ClientInput;keyPresses:Lnet/minecraft/world/entity/player/Input;"))
    private Input printer$declareInput(Input original) {
        return MovementHandler.declaredInput(original);
    }

    @Inject(method = "sendPosition", at = @At("HEAD"))
    private void printer$prepareMovementLook(CallbackInfo ci) {
        MovementHandler.prepareMovementLook((LocalPlayer) (Object) this);
    }

    @ModifyExpressionValue(method = "sendPosition", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/player/LocalPlayer;getYRot()F"))
    private float printer$movementYaw(float original) {
        return MovementHandler.serverYaw(original);
    }

    @ModifyExpressionValue(method = "sendPosition", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/player/LocalPlayer;getXRot()F"))
    private float printer$movementPitch(float original) {
        return MovementHandler.serverPitch(original);
    }

    @Inject(method = "sendPosition", at = @At("RETURN"))
    private void printer$flushNativePlacement(CallbackInfo ci) {
        LocalPlayer player = (LocalPlayer) (Object) this;
        MovementHandler.onMovementSent(player);
        if (LitematicaMixinMod.printer != null) {
            LitematicaMixinMod.printer.flushNativePlacements();
        }
    }

    @Inject(method = "aiStep", at = @At("HEAD"))
    private void printer$preventDoubleTapSprint(CallbackInfo ci) {
        LocalPlayer player = (LocalPlayer) (Object) this;
        if (PrinterConfig.PREVENT_DOUBLE_TAP_SPRINTING.getBooleanValue()
                && Printer.canRunActions(Minecraft.getInstance(), player)) {
            ((MixinAccessorClientPlayerEntity) player).setTicksLeftToDoubleTapSprint(0);
        }
    }
}
