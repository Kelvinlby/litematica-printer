package me.aleksilassila.litematica.printer.v26_3.mixin;

import io.netty.channel.ChannelFutureListener;
import me.aleksilassila.litematica.printer.v26_3.InventoryFenceOrder;
import me.aleksilassila.litematica.printer.v26_3.NativePacketLook;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.util.Mth;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Connection.class)
public class InventoryFenceConnectionMixin implements NativePacketLook {
    @Unique private volatile NativePacketLook.Angles printer$look;

    @Override
    public NativePacketLook.Angles printer$lastLook() {
        return printer$look;
    }

    @Inject(method = "sendPacket", at = @At("HEAD"))
    private void printer$recordQueuedLook(Packet<?> packet, ChannelFutureListener listener, boolean flush, CallbackInfo ci) {
        if (packet instanceof ServerboundMovePlayerPacket move && move.hasRotation()) {
            printer$look = new NativePacketLook.Angles(move.getYRot(0), move.getXRot(0), false);
        } else if (packet instanceof ServerboundUseItemPacket use) {
            var last = printer$look;
            // Folia may reject UseItem before applying its angles (for example, an empty hand).
            if (last == null || (!last.uncertain() && (Mth.wrapDegrees(last.yaw() - use.yRot()) != 0
                    || last.pitch() != use.xRot()))) {
                printer$look = new NativePacketLook.Angles(use.yRot(), use.xRot(), true);
            }
        }
    }

    @Inject(method = "doSendPacket", at = @At("HEAD"))
    private void printer$recordStatisticsWrite(Packet<?> packet, ChannelFutureListener listener, boolean flush, CallbackInfo ci) {
        if (packet instanceof ServerboundClientCommandPacket status && status.getAction() == ServerboundClientCommandPacket.Action.REQUEST_STATS
                && ((Connection) (Object) this).getPacketListener() instanceof ClientPacketListener play) {
            InventoryFenceOrder.get(play).sent(status);
        }
    }
}
