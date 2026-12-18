package me.aleksilassila.litematica.printer.v26_3.guides.placement;

import me.aleksilassila.litematica.printer.v26_3.LitematicaMixinMod;
import me.aleksilassila.litematica.printer.v26_3.NativePlacementSolver;
import me.aleksilassila.litematica.printer.v26_3.SchematicBlockState;
import me.aleksilassila.litematica.printer.v26_3.actions.Action;
import me.aleksilassila.litematica.printer.v26_3.actions.ActionChain;
import me.aleksilassila.litematica.printer.v26_3.actions.NativePlacementAction;
import me.aleksilassila.litematica.printer.v26_3.actions.PrepareAction;
import me.aleksilassila.litematica.printer.v26_3.guides.Guide;
import me.aleksilassila.litematica.printer.v26_3.implementation.PrinterPlacementContext;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/** Adds one item to an existing stack or half slab using vanilla placement rules. */
public class BlockReplacementGuide extends Guide {
    private List<Action> prepared;

    public BlockReplacementGuide(SchematicBlockState state) {
        super(state);
    }

    @Override
    protected @NotNull List<ItemStack> getRequiredItems() {
        return List.of(new ItemStack(targetState.getBlock()));
    }

    @Override
    public boolean canExecute(LocalPlayer player) {
        prepared = prepare(player);
        return !prepared.isEmpty();
    }

    @Override
    public @NotNull List<Action> execute(LocalPlayer player) {
        return prepared != null ? prepared : prepare(player);
    }

    private List<Action> prepare(LocalPlayer player) {
        boolean addingFaces = NativePlacementSolver.canAddFaces(currentState, targetState);
        if (!NativePlacementSolver.canAddToStack(currentState, targetState)
                && !NativePlacementSolver.canCompleteSlab(currentState, targetState)
                && !addingFaces) return List.of();
        ItemStack stack = getRequiredItem(player).stream().findFirst().orElse(ItemStack.EMPTY);
        if (stack.isEmpty()) return List.of();
        BlockState next = NativePlacementSolver.placementTarget(state.world, state.schematic, state.blockPos, targetState);
        var solution = NativePlacementSolver.solveAnyRotation(state.blockPos, next, stack,
                LitematicaMixinMod.PRINTING_RANGE.getDoubleValue());
        if (solution == null) return List.of();
        var context = new PrinterPlacementContext(player, solution.hit(), stack, getRequiredItemStackSlot(player));
        ActionChain chain = new ActionChain();
        chain.addImmediateAction(new PrepareAction(context));
        BlockState actionTarget = addingFaces ? solution.predicted() : next;
        chain.addImmediateAction(new NativePlacementAction(state.blockPos, actionTarget, stack, solution));
        return List.of(chain);
    }
}
