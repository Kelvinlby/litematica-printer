package me.aleksilassila.litematica.printer.v26_3.implementation.actions;

import me.aleksilassila.litematica.printer.v26_3.actions.InteractAction;
import me.aleksilassila.litematica.printer.v26_3.Printer;
import me.aleksilassila.litematica.printer.v26_3.config.PrinterConfig;
import me.aleksilassila.litematica.printer.v26_3.implementation.PrinterPlacementContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.phys.BlockHitResult;

public class InteractActionImpl extends InteractAction {
    private final boolean changesClickedBlock;

    public InteractActionImpl(PrinterPlacementContext context) {
        this(context, false);
    }

    public InteractActionImpl(PrinterPlacementContext context, boolean changesClickedBlock) {
        super(context);
        this.changesClickedBlock = changesClickedBlock;
    }

    @Override
    protected BlockPos getTimeoutPos() {
        return changesClickedBlock ? context.hitResult.getBlockPos() : super.getTimeoutPos();
    }
    private final Minecraft mc = Minecraft.getInstance();
    @Override
    protected InteractionResult interact(Minecraft client, LocalPlayer player, InteractionHand hand, BlockHitResult hitResult) {
        if (!changesClickedBlock && !context.canSendPlacement(player, hand, hitResult)) return InteractionResult.FAIL;
        if (!Printer.tryAcquirePlacementPacket()) {
            return InteractionResult.FAIL;
        }
        InteractionResult result = client.gameMode.useItemOn(player, hand, hitResult);
        if (!result.consumesAction()) {
            if (PrinterConfig.PRINTER_DEBUG_LOG.getBooleanValue()) System.out.println("Failed to interact with block got " + result);
        }
        player.swing(hand, player.getItemInHand(hand).getInteractAnimation(), false);
        return result;
    }
}
