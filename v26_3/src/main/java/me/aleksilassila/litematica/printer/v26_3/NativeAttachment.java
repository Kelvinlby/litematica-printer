package me.aleksilassila.litematica.printer.v26_3;

import net.minecraft.core.Direction;
import net.minecraft.world.item.StandingAndWallBlockItem;
import net.minecraft.world.level.block.AmethystClusterBlock;
import net.minecraft.world.level.block.BellBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.CeilingHangingSignBlock;
import net.minecraft.world.level.block.CocoaBlock;
import net.minecraft.world.level.block.FaceAttachedHorizontalDirectionalBlock;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.MossyCarpetBlock;
import net.minecraft.world.level.block.MultifaceBlock;
import net.minecraft.world.level.block.SpeleothemBlock;
import net.minecraft.world.level.block.TripWireHookBlock;
import net.minecraft.world.level.block.VineBlock;
import net.minecraft.world.level.block.WallHangingSignBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.block.state.properties.BellAttachType;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.jetbrains.annotations.Nullable;

final class NativeAttachment {
    private NativeAttachment() {}

    /** Outward face on the supporting block. A wall hanging sign can hang from either end of its axis. */
    @Nullable
    static Direction preferredFace(BlockState state) {
        Block block = state.getBlock();
        if (block instanceof WallHangingSignBlock) return null;
        if (block instanceof CeilingHangingSignBlock) return Direction.DOWN;
        if (block.asItem() instanceof StandingAndWallBlockItem) {
            return state.hasProperty(BlockStateProperties.HORIZONTAL_FACING) ? state.getValue(BlockStateProperties.HORIZONTAL_FACING) : Direction.UP;
        }
        if (block instanceof FaceAttachedHorizontalDirectionalBlock) {
            return switch (state.getValue(FaceAttachedHorizontalDirectionalBlock.FACE)) {
                case FLOOR -> Direction.UP;
                case CEILING -> Direction.DOWN;
                case WALL -> state.getValue(BlockStateProperties.HORIZONTAL_FACING);
            };
        }
        if (block instanceof LadderBlock || block instanceof TripWireHookBlock) return state.getValue(BlockStateProperties.HORIZONTAL_FACING);
        if (block instanceof CocoaBlock) return state.getValue(BlockStateProperties.HORIZONTAL_FACING).getOpposite();
        if (block instanceof AmethystClusterBlock) return state.getValue(BlockStateProperties.FACING);
        return null;
    }

    static boolean isSensitive(BlockState state) {
        Block block = state.getBlock();
        return block.asItem() instanceof StandingAndWallBlockItem
                || block instanceof FaceAttachedHorizontalDirectionalBlock || block instanceof BellBlock
                || block instanceof LadderBlock || block instanceof CocoaBlock || block instanceof TripWireHookBlock
                || block instanceof LanternBlock || block instanceof AmethystClusterBlock
                || block instanceof SpeleothemBlock || block instanceof MossyCarpetBlock || hasFaces(state);
    }

    /** Directions read by the item when selecting a mount; the clicked cell is checked separately. */
    static boolean readsNeighbor(BlockState state, Direction side) {
        Block block = state.getBlock();
        if (block.asItem() instanceof StandingAndWallBlockItem) {
            return side != (block instanceof CeilingHangingSignBlock || block instanceof WallHangingSignBlock
                    ? Direction.DOWN : Direction.UP);
        }
        if (block instanceof LadderBlock || block instanceof CocoaBlock || block instanceof TripWireHookBlock) {
            return side.getAxis().isHorizontal();
        }
        if (block instanceof LanternBlock || block instanceof SpeleothemBlock) return side.getAxis().isVertical();
        return !hasFaces(state) || state.hasProperty(MultifaceBlock.getFaceProperty(side));
    }

    static boolean hasFaces(BlockState state) {
        return state.getBlock() instanceof MultifaceBlock || state.getBlock() instanceof VineBlock;
    }

    static boolean facingDeterminesMount(BlockState state) {
        Block block = state.getBlock();
        if (block instanceof FaceAttachedHorizontalDirectionalBlock) return state.getValue(FaceAttachedHorizontalDirectionalBlock.FACE) == AttachFace.WALL;
        if (block instanceof BellBlock) {
            BellAttachType attachment = state.getValue(BellBlock.ATTACHMENT);
            return attachment == BellAttachType.SINGLE_WALL || attachment == BellAttachType.DOUBLE_WALL;
        }
        return block.asItem() instanceof StandingAndWallBlockItem || block instanceof LadderBlock
                || block instanceof CocoaBlock || block instanceof TripWireHookBlock || block instanceof AmethystClusterBlock;
    }
}
