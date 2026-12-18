package me.aleksilassila.litematica.printer.v26_3;

import fi.dy.masa.litematica.data.DataManager;
import fi.dy.masa.litematica.world.SchematicWorldHandler;
import me.aleksilassila.litematica.printer.v26_3.actions.Action;
import me.aleksilassila.litematica.printer.v26_3.actions.NativePlacementAction;
import me.aleksilassila.litematica.printer.v26_3.config.PrinterConfig;
import me.aleksilassila.litematica.printer.v26_3.guides.interaction.CycleStateGuide;
import me.aleksilassila.litematica.printer.v26_3.guides.interaction.WaterLogGuide;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.BaseRailBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RailState;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.level.block.state.properties.RailShape;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.function.BiPredicate;

/** One specialized interaction, independent of the legacy pre/post-tick rotation and sneak chain. */
final class MovingPrinterAction extends Action {
    private final SchematicBlockState state;
    private final BiPredicate<Minecraft, LocalPlayer> use;

    private MovingPrinterAction(SchematicBlockState state, BiPredicate<Minecraft, LocalPlayer> use) {
        this.state = state;
        this.use = use;
    }

    @Nullable
    static ItemStack requiredMaterial(SchematicBlockState state, LocalPlayer player) {
        if (state.targetState.getBlock() instanceof BaseRailBlock rail && state.currentState.canBeReplaced()) {
            ItemStack stack = new ItemStack(rail);
            return Printer.inventoryManager.hasMaterial(stack) ? stack : null;
        }
        if (tuningProperty(state.targetState) != null && CycleStateGuide.needsInteraction(state.currentState, state.targetState)) {
            CycleStateGuide guide = new CycleStateGuide(state);
            return guide.canExecute(player) ? guide.requiredMaterial(player) : null;
        }
        WaterLogGuide water = WaterLogGuide.whileMoving(state);
        return water.movingMaterial(player);
    }

    @Nullable
    static MovingPrinterAction prepare(SchematicBlockState state, LocalPlayer player, double reach) {
        if (state.targetState.getBlock() instanceof BaseRailBlock rail && state.currentState.canBeReplaced()) {
            return prepareRail(state, rail, player, reach);
        }
        if (tuningProperty(state.targetState) != null && CycleStateGuide.needsInteraction(state.currentState, state.targetState)) {
            if (!new CycleStateGuide(state).canExecute(player)) return null;
            return new MovingPrinterAction(state, (client, currentPlayer) -> CycleStateGuide.tune(client, currentPlayer, state));
        }
        WaterLogGuide water = WaterLogGuide.whileMoving(state);
        List<Action> actions = water.execute(player);
        return actions.isEmpty() ? null : new MovingPrinterAction(state, actions.getFirst()::send);
    }

    @Override
    public boolean send(Minecraft client, LocalPlayer player) {
        return PrinterConfig.PRINTER_NATIVE_MOVING.getBooleanValue() && client.level == state.world
                && client.gameMode != null && SchematicWorldHandler.getSchematicWorld() == state.schematic
                && state.schematic.getBlockState(state.blockPos) == state.targetState
                && DataManager.getRenderLayerRange().isPositionWithinRange(state.blockPos)
                && !Printer.hasPendingPlacement(state.blockPos) && use.test(client, player);
    }

    @Nullable
    static Property<?> tuningProperty(BlockState state) {
        return CycleStateGuide.tuningProperty(state);
    }

    @Nullable
    private static MovingPrinterAction prepareRail(SchematicBlockState state, BaseRailBlock rail,
                                                    LocalPlayer player, double reach) {
        BlockState seed = railPlacementSeed(state, rail);
        if (seed == null) return null;
        ItemStack stack = new ItemStack(rail);
        if (!Printer.inventoryManager.hasMaterial(stack)) return null;
        boolean allowAir = PrinterConfig.PRINTER_NATIVE_OMNI.getBooleanValue();
        boolean rotate = PrinterConfig.PRINTER_GRIM_ROTATION.getBooleanValue();
        NativePlacementSolver.Solution solution = rotate
                ? NativePlacementSolver.solveMoving(state.blockPos, seed, stack, reach, allowAir, player.isSprinting())
                : NativePlacementSolver.solveMovingAtRotation(state.blockPos, seed, stack, reach, allowAir,
                        player.isSprinting(), player.getYRot(), player.getXRot());
        if (solution == null || !Printer.inventoryManager.select(stack)) return null;
        if (rotate && !solution.anyRotation() && !MovementHandler.requestRotation(solution.yaw(), solution.pitch())) return null;
        NativePlacementAction placement = new NativePlacementAction(state.blockPos, seed, stack, solution);
        return new MovingPrinterAction(state, (client, currentPlayer) ->
                railPlacementSeed(state, rail) == seed && placement.send(client, currentPlayer));
    }

    /** The BlockItem first places a straight rail. Vanilla then selects curves and slopes from live neighbors. */
    @Nullable
    static BlockState railPlacementSeed(SchematicBlockState state, BaseRailBlock rail) {
        BlockPos pos = state.blockPos;
        BlockState actual = state.world.getBlockState(pos);
        if (!actual.canBeReplaced() || !BlockHelper.canReplaceFluid(actual) || !Block.canSupportRigidBlock(state.world, pos.below())) return null;
        var plan = new RailState(state.world, pos, state.targetState);
        List<BlockPos> ends = plan.getConnections();
        RailShape shape = state.targetState.getValue(rail.getShapeProperty());
        boolean curve = !shape.isSlope() && shape != RailShape.NORTH_SOUTH && shape != RailShape.EAST_WEST;
        Direction.Axis seedAxis = ends.getFirst().getX() == pos.getX() ? Direction.Axis.Z : Direction.Axis.X;
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            BlockPos column = pos.relative(direction);
            if (Printer.hasPendingPlacement(column) || Printer.hasPendingPlacement(column.above())
                    || Printer.hasPendingPlacement(column.below())) return null;
            BlockPos end = null;
            for (BlockPos intended : ends) {
                if (intended.getX() == column.getX() && intended.getZ() == column.getZ()) end = intended;
            }
            if (end != null && end.getY() > pos.getY() && !Block.canSupportRigidBlock(state.world, column)) return null;
            // An upper rail can convert a straight placement into a slope even at a junction.
            if (BaseRailBlock.isRail(state.world, column.above()) && end != null && end.getY() != pos.getY() + 1) return null;
            if (!plan.hasNeighborRail(column)) {
                if (end != null && (curve || end.getY() > pos.getY()) && !hasFutureConnection(state, end)) return null;
                continue;
            }
            if (end == null) return null; // Wait for a nearby branch to stabilize instead of connecting across it.
            BlockPos neighbor = BaseRailBlock.isRail(state.world, column) ? column
                    : BaseRailBlock.isRail(state.world, column.above()) ? column.above() : column.below();
            BlockState real = state.world.getBlockState(neighbor);
            if (end.getY() > pos.getY() && !neighbor.equals(end)) return null;
            BlockState expected = state.schematic.getBlockState(neighbor);
            if (!expected.is(real.getBlock())) expected = real; // Preserve rails outside the schematic.
            BlockPos reciprocal = new BlockPos(pos.getX(), end.getY(), pos.getZ());
            if (!new RailState(state.world, neighbor, expected).getConnections().contains(reciprocal)) return null;
            seedAxis = direction.getAxis();
        }
        return state.targetState.setValue(rail.getShapeProperty(),
                seedAxis == Direction.Axis.X ? RailShape.EAST_WEST : RailShape.NORTH_SOUTH);
    }

    private static boolean hasFutureConnection(SchematicBlockState state, BlockPos end) {
        BlockPos reciprocal = new BlockPos(state.blockPos.getX(), end.getY(), state.blockPos.getZ());
        for (BlockPos neighbor : List.of(end, end.below())) {
            if (end.getY() > state.blockPos.getY() && !neighbor.equals(end)) continue;
            BlockState expected = state.schematic.getBlockState(neighbor);
            if (expected.getBlock() instanceof BaseRailBlock && state.world.getBlockState(neighbor).canBeReplaced()
                    && new RailState(state.world, neighbor, expected).getConnections().contains(reciprocal)) return true;
        }
        return false;
    }
}
