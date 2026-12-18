package me.aleksilassila.litematica.printer.v26_3.actions;

import me.aleksilassila.litematica.printer.v26_3.FreeLook;
import me.aleksilassila.litematica.printer.v26_3.MovementHandler;
import me.aleksilassila.litematica.printer.v26_3.config.PrinterConfig;
import me.aleksilassila.litematica.printer.v26_3.implementation.PrinterPlacementContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;

public class PostAction extends PrepareAction {
    public PostAction(PrinterPlacementContext context, LocalPlayer player) {
        super(context);
        this.pitch = player.getXRot();
        this.yaw = player.getYRot();
    }

    @Override
    public boolean send(Minecraft client, LocalPlayer player) {
        if (context.canStealth) {
            boolean nativeMode = FreeLook.nativeMode();
            ServerboundMovePlayerPacket.Rot packet = new ServerboundMovePlayerPacket.Rot(
                    nativeMode ? player.getYRot() : this.yaw, nativeMode ? player.getXRot() : this.pitch,
                    player.onGround(), player.horizontalCollision);

            if (!nativeMode && PrinterConfig.ROTATE_PLAYER.getBooleanValue()) {
                player.setYRot(this.yaw);
                player.setXRot(this.pitch);
            }

            MovementHandler.sendLegacyRotation(player, packet);
        }
        return true;
    }
}
