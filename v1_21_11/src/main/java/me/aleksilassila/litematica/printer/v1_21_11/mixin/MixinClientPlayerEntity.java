package me.aleksilassila.litematica.printer.v1_21_11.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import me.aleksilassila.litematica.printer.v1_21_11.config.PrinterConfig;
import me.aleksilassila.litematica.printer.v1_21_11.LitematicaMixinMod;
import me.aleksilassila.litematica.printer.v1_21_11.MovementHandler;
import me.aleksilassila.litematica.printer.v1_21_11.Printer;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.util.PlayerInput;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPlayerEntity.class)
public class MixinClientPlayerEntity {
    @Inject(method = "tick", at = @At("RETURN"))
    private void printer$finishWaterTurn(CallbackInfo ci) {
        MovementHandler.finishWaterTurn((ClientPlayerEntity) (Object) this);
    }

    @Inject(method = "tickMovementInput", at = @At("HEAD"))
    private void printer$validateMovementInput(CallbackInfo ci) {
        ClientPlayerEntity player = (ClientPlayerEntity) (Object) this;
        MovementHandler.validateMovementInput(player);
        MovementHandler.applyWaterTurn(player);
    }

    @ModifyExpressionValue(method = "tick", at = @At(value = "FIELD",
            target = "Lnet/minecraft/client/input/Input;playerInput:Lnet/minecraft/util/PlayerInput;"))
    private PlayerInput printer$declareInput(PlayerInput original) {
        return MovementHandler.declaredInput(original);
    }

    @Inject(method = "sendMovementPackets", at = @At("HEAD"))
    private void printer$prepareMovementLook(CallbackInfo ci) {
        MovementHandler.prepareMovementLook((ClientPlayerEntity) (Object) this);
    }

    @ModifyExpressionValue(method = "sendMovementPackets", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/network/ClientPlayerEntity;getYaw()F"))
    private float printer$movementYaw(float original) {
        return MovementHandler.serverYaw(original);
    }

    @ModifyExpressionValue(method = "sendMovementPackets", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/network/ClientPlayerEntity;getPitch()F"))
    private float printer$movementPitch(float original) {
        return MovementHandler.serverPitch(original);
    }

    @Inject(method = "sendMovementPackets", at = @At("RETURN"))
    private void printer$flushNativePlacement(CallbackInfo ci) {
        ClientPlayerEntity player = (ClientPlayerEntity) (Object) this;
        MovementHandler.onMovementSent(player);
        if (LitematicaMixinMod.printer != null) {
            LitematicaMixinMod.printer.flushNativePlacements();
        }
    }

    @Inject(method = "tickMovement", at = @At("HEAD"))
    private void printer$preventDoubleTapSprint(CallbackInfo ci) {
        ClientPlayerEntity player = (ClientPlayerEntity) (Object) this;
        if (PrinterConfig.PREVENT_DOUBLE_TAP_SPRINTING.getBooleanValue()
                && Printer.canRunActions(MinecraftClient.getInstance(), player)) {
            ((MixinAccessorClientPlayerEntity) player).setTicksLeftToDoubleTapSprint(0);
        }
    }
}
