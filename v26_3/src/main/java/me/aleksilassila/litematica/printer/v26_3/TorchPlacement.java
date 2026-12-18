package me.aleksilassila.litematica.printer.v26_3;

import me.aleksilassila.litematica.printer.v26_3.implementation.NativePlacementContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.BlockItemStateProperties;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.BaseTorchBlock;
import net.minecraft.world.level.block.WallTorchBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

/** A torch's support face is geometry, even when ordinary rotations are ignored. */
public final class TorchPlacement {
    private TorchPlacement() {}

    public static boolean isTorch(BlockState state) {
        return state.getBlock() instanceof BaseTorchBlock;
    }

    public static boolean matches(BlockState desired, @Nullable BlockState actual) {
        if (actual == null || !actual.is(desired.getBlock())) return false;
        // Redstone LIT follows the circuit; wall FACING identifies the support.
        return !desired.hasProperty(WallTorchBlock.FACING)
                || actual.getValue(WallTorchBlock.FACING) == desired.getValue(WallTorchBlock.FACING);
    }

    public static Direction supportDirection(BlockState state) {
        return state.hasProperty(WallTorchBlock.FACING) ? state.getValue(WallTorchBlock.FACING).getOpposite() : Direction.DOWN;
    }

    @Nullable
    public static BlockState predict(Player player, InteractionHand hand, ItemStack stack,
                                     BlockHitResult hit, BlockPos target, float yaw, float pitch) {
        if (!(stack.getItem() instanceof BlockItem item)) return null;
        NativePlacementContext context = new NativePlacementContext(player, hand, stack, hit, yaw, pitch);
        if (!context.canPlace() || !BlockHelper.canReplaceFluid(context.getLevel().getBlockState(target))
                || !item.getBlock().isEnabled(context.getLevel().enabledFeatures())) return null;
        BlockPlaceContext placement = item.updatePlacementContext(context);
        if (placement == null || !placement.getClickedPos().equals(target)) return null;
        // The item chooses standing/wall form and support; the block alone does not.
        BlockState result = item.getPlacementState(placement);
        if (result == null) return null;
        result = stack.getOrDefault(DataComponents.BLOCK_STATE, BlockItemStateProperties.EMPTY).apply(result);
        return result.canSurvive(placement.getLevel(), target) ? result : null;
    }
}
