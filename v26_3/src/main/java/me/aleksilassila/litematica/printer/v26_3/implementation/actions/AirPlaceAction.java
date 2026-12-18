package me.aleksilassila.litematica.printer.v26_3.implementation.actions;

import me.aleksilassila.litematica.printer.v26_3.Printer;
import me.aleksilassila.litematica.printer.v26_3.actions.InteractAction;
import me.aleksilassila.litematica.printer.v26_3.config.PrinterConfig;
import me.aleksilassila.litematica.printer.v26_3.implementation.PrinterPlacementContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;

/** The guide fallback uses the same native UseOn wire format as the solver. */
public class AirPlaceAction extends InteractAction {
    public AirPlaceAction(PrinterPlacementContext context) {
        super(context);
    }

    @Override
    protected InteractionResult interact(Minecraft client, LocalPlayer player, InteractionHand ignored, BlockHitResult hit) {
        if (client.level == null || client.gameMode == null || client.getConnection() == null
                || !context.canPlace()) return InteractionResult.FAIL;
        BlockPos target = context.getClickedPos();
        ItemStack held = player.getMainHandItem();
        if (!(held.getItem() instanceof BlockItem item)
                || !ItemStack.isSameItemSameComponents(held, context.getItemInHand())
                || Printer.hasPendingPlacement(target)
                || player.getEyePosition().distanceToSqr(hit.getLocation()) > player.blockInteractionRange() * player.blockInteractionRange()) {
            return InteractionResult.FAIL;
        }
        BlockHitResult wire = new BlockHitResult(hit.getLocation(), hit.getDirection(), target, false);
        if (!context.canSendPlacement(player, InteractionHand.MAIN_HAND, wire)) return InteractionResult.FAIL;
        var predicted = context.requiresExactTorchState()
                ? context.getValidatedTorchPlacementState(player, InteractionHand.MAIN_HAND, wire)
                : item.getPlacementState(context);
        if (predicted == null || !Printer.tryAcquirePlacementPacket()) return InteractionResult.FAIL;
        boolean swap = PrinterConfig.PRINTER_NATIVE_GRIM_AIRPLACE.getBooleanValue();
        InteractionHand hand = swap ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
        if (swap) swapHands(client);
        try {
            client.gameMode.startPrediction(client.level, sequence -> {
                Printer.trackNativeUseOn(target, predicted, held, sequence, wire);
                return new ServerboundUseItemOnPacket(hand, wire, sequence);
            });
        } finally {
            if (swap) swapHands(client);
        }
        return InteractionResult.SUCCESS;
    }

    private static void swapHands(Minecraft client) {
        client.getConnection().send(new ServerboundPlayerActionPacket(
                ServerboundPlayerActionPacket.Action.SWAP_ITEM_WITH_OFFHAND, BlockPos.ZERO, Direction.DOWN));
    }
}
