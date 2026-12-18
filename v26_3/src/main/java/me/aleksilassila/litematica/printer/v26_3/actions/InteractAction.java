package me.aleksilassila.litematica.printer.v26_3.actions;

import me.aleksilassila.litematica.printer.v26_3.LitematicaMixinMod;
import me.aleksilassila.litematica.printer.v26_3.Printer;
import me.aleksilassila.litematica.printer.v26_3.implementation.PrinterPlacementContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.phys.BlockHitResult;

abstract public class InteractAction extends Action {
    public final PrinterPlacementContext context;

    public InteractAction(PrinterPlacementContext context) {
        this.context = context;
    }

    protected abstract InteractionResult interact(Minecraft client, LocalPlayer player, InteractionHand hand, BlockHitResult hitResult);

    @Override
    public boolean send(Minecraft client, LocalPlayer player) {
        if (!Printer.inventoryManager.canUseSelectedSlot(player)) return false;
        InteractionResult result = interact(client, player, InteractionHand.MAIN_HAND, context.hitResult);

        // Keep the action queued when the client rejected the interaction.  A
        // failed prediction must not be recorded as a completed placement or
        // hidden by the block timeout, otherwise movement/latency can leave a
        // permanent hole in the schematic.
        if (result == null || !result.consumesAction()) {
            return false;
        }

        if (LitematicaMixinMod.DEBUG)
            System.out.println("InteractAction.send: Blockpos: " + context.getClickedPos() + " Side: " + context.getClickedFace() + " HitPos: " + context.getClickLocation());
        Printer.addTimeout(getTimeoutPos());
        return true;
    }

    protected BlockPos getTimeoutPos() {
        return context.hitResult.isInside() ? context.hitResult.getBlockPos()
                : context.hitResult.getBlockPos().relative(context.hitResult.getDirection());
    }

    @Override
    public String toString() {
        return "InteractAction{" +
                "context=" + context +
                '}';
    }
}
