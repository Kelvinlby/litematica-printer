package me.aleksilassila.litematica.printer.v26_3;

import io.netty.channel.embedded.EmbeddedChannel;
import me.aleksilassila.litematica.printer.v26_3.mixin.MixinAccessorClientPlayerEntity;
import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.world.InteractionHand;

final class NativePacketLookChecks {
    static void run() throws Exception {
        try (var f = new StateInteractionTestFixture()) {
            var connection = new Connection(PacketFlow.CLIENTBOUND);
            var channel = new EmbeddedChannel(connection);
            try {
                StateInteractionTestFixture.set(ClientCommonPacketListenerImpl.class, f.network, "connection", connection);
                f.setYaw(0);
                var cache = (MixinAccessorClientPlayerEntity) (Object) f.player;
                connection.send(new ServerboundMovePlayerPacket.Rot(0, 0, true, false));
                MovementHandler.onMovementSent(f.player);
                require(MovementHandler.sentRotationMatches(0, 0), "An accepted turn should be usable immediately");

                connection.send(new ServerboundUseItemPacket(InteractionHand.MAIN_HAND, 7, 90, -30));
                connection.send(new ServerboundMovePlayerPacket.StatusOnly(true, false));
                require(!MovementHandler.sentRotationMatches(0, 0) && !MovementHandler.sentRotationMatches(90, -30)
                                && !MovementHandler.placementLookKnown(f.player),
                        "UseItem can be rejected before Folia applies its angles");
                require(MovementHandler.requestRotation(90, -30), "Failed to reserve the turn");
                MovementHandler.validateMovementInput(f.player);
                MovementHandler.prepareMovementLook(f.player);
                require(cache.getLastYaw() != 90, "Vanilla must send the turn even when the item carried its angles");
                require(f.player.getYRot() == 0 && f.player.getXRot() == 0, "Updated the local camera");

                connection.send(new ServerboundMovePlayerPacket.Rot(90, -30, true, false));
                MovementHandler.onMovementSent(f.player);
                require(MovementHandler.sentRotationMatches(90, -30), "Restored turn cannot be used in the same tick");
                connection.send(new ServerboundUseItemPacket(InteractionHand.MAIN_HAND, 8, -270, -30));
                require(MovementHandler.sentRotationMatches(90, -30), "A matching UseItem invalidated a known turn");
                connection.send(new ServerboundUseItemPacket(InteractionHand.MAIN_HAND, 9, 90, 30));
                require(!MovementHandler.sentRotationMatches(90, -30), "A pitch-only change was lost");
            } finally {
                MovementHandler.clearRotation();
                channel.finishAndReleaseAll();
            }
        }
    }

    private static void require(boolean valid, String message) {
        if (!valid) throw new AssertionError(message);
    }
}
