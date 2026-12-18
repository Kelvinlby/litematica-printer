package me.aleksilassila.litematica.printer.v26_3.actions;

import me.aleksilassila.litematica.printer.v26_3.LitematicaMixinMod;
import me.aleksilassila.litematica.printer.v26_3.MovementHandler;
import me.aleksilassila.litematica.printer.v26_3.NativePlacementSolver;
import me.aleksilassila.litematica.printer.v26_3.Printer;
import me.aleksilassila.litematica.printer.v26_3.config.PrinterConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;

/** Prepared before movement; revalidated and sent after vanilla movement. */
public final class NativePlacementAction extends Action {
    private final BlockPos target;
    private final BlockState desired;
    private final ItemStack stack;
    private final NativePlacementSolver.Solution solution;
    private final boolean selectMaterial;

    public NativePlacementAction(BlockPos target, BlockState desired, ItemStack stack,
                                 NativePlacementSolver.Solution solution) {
        this(target, desired, stack, solution, false);
    }

    public NativePlacementAction(BlockPos target, BlockState desired, ItemStack stack,
                                 NativePlacementSolver.Solution solution, boolean selectMaterial) {
        this.target = target.immutable();
        this.desired = desired;
        this.stack = stack.copyWithCount(1);
        this.solution = solution;
        this.selectMaterial = selectMaterial;
    }

    @Override
    public boolean send(Minecraft client, LocalPlayer player) {
        if (client.level == null || client.gameMode == null || client.getConnection() == null
                || Printer.hasPendingPlacement(target)) return false;
        if (selectMaterial && !Printer.inventoryManager.selectReadyNativeMaterial(stack)) return false;
        if (!Printer.inventoryManager.canUseSelectedSlot(player)) return false;
        ItemStack held = player.getMainHandItem();
        if (!ItemStack.isSameItemSameComponents(held, stack)) return false;
        if (!MovementHandler.placementLookKnown(player)) return false;
        if (!solution.anyRotation() && !MovementHandler.sentRotationMatches(solution.yaw(), solution.pitch())) return false;
        double reach = Math.min(LitematicaMixinMod.PRINTING_RANGE.getDoubleValue(), player.blockInteractionRange());
        NativePlacementSolver.Solution checked = NativePlacementSolver.revalidate(target, desired, held, solution,
                reach, MovementHandler.sentYaw(player.getYRot()), MovementHandler.sentPitch(player.getXRot()));
        if (checked == null || Printer.dependsOnPendingBlock(target, desired, held, checked.hit())
                || !Printer.tryAcquirePlacementPacket()) return false;

        boolean swap = checked.airPlace() && PrinterConfig.PRINTER_NATIVE_GRIM_AIRPLACE.getBooleanValue();
        InteractionHand hand = swap ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
        if (swap) swapHands(client);
        try {
            client.gameMode.startPrediction(client.level, sequence -> {
                Printer.trackNativeUseOn(target, checked.predicted(), stack, sequence, checked.hit());
                return new ServerboundUseItemOnPacket(hand, checked.hit(), sequence);
            });
        } finally {
            if (swap) swapHands(client);
        }
        Printer.addTimeout(target);
        return true;
    }

    private static void swapHands(Minecraft client) {
        client.getConnection().send(new ServerboundPlayerActionPacket(
                ServerboundPlayerActionPacket.Action.SWAP_ITEM_WITH_OFFHAND, BlockPos.ZERO, Direction.DOWN));
    }
}
