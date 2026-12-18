package me.aleksilassila.litematica.printer.v26_3;

import me.aleksilassila.litematica.printer.v26_3.implementation.NativePlacementContext;
import me.aleksilassila.litematica.printer.v26_3.config.PrinterConfig;
import net.minecraft.SharedConstants;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.RailShape;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import sun.misc.Unsafe;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Headless oracle checks against the actual Minecraft methods. */
public final class NativePlacementContextChecks {
    private NativePlacementContextChecks() {}

    public static int run() throws Exception {
        TestBootstrap.run();
        Field unsafeField = Unsafe.class.getDeclaredField("theUnsafe");
        unsafeField.setAccessible(true);
        Unsafe unsafe = (Unsafe) unsafeField.get(null);
        // Only rotation accessors are exercised. No constructor, world, render,
        // inventory or network operation is invoked on this headless fixture.
        LocalPlayer player = (LocalPlayer) unsafe.allocateInstance(LocalPlayer.class);
        Method order = NativePlacementContext.class.getDeclaredMethod("orderedDirections", float.class, float.class);
        order.setAccessible(true);
        List<Float> yaws = new ArrayList<>();
        for (int i = -16; i <= 16; i++) yaws.add(i * 11.25F);
        for (int i = -4; i <= 4; i++) {
            yaws.add(i * 45.0F - 0.001F);
            yaws.add(i * 45.0F + 0.001F);
        }
        float[] pitches = {-90, -75, -45.001F, -45, -44.999F, -30, -1, 0, 1, 30, 44.999F, 45, 45.001F, 75, 90};
        Block[] contextOnlyBlocks = {Blocks.STONE, Blocks.OAK_LOG, Blocks.DISPENSER,
                Blocks.OBSERVER, Blocks.GLAZED_TERRACOTTA.blue()};
        BlockPos target = new BlockPos(8, 64, -3);
        int checks = 0;
        for (float yaw : yaws) {
            for (float pitch : pitches) {
                player.setYRot(yaw);
                player.setXRot(pitch);
                Direction[] actualOrder = (Direction[]) order.invoke(null, yaw, pitch);
                check(Arrays.equals(actualOrder, Direction.orderedByNearest(player)),
                        "vanilla direction order differs at " + yaw + "," + pitch);
                checks++;

                for (Direction face : Direction.values()) {
                    BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(target), face, target, false);
                    BlockPlaceContext vanilla = (BlockPlaceContext) unsafe.allocateInstance(BlockPlaceContext.class);
                    NativePlacementContext simulated = (NativePlacementContext) unsafe.allocateInstance(NativePlacementContext.class);
                    initialize(vanilla, player, target, hit);
                    initialize(simulated, player, target, hit);
                    set(NativePlacementContext.class, simulated, "yaw", yaw);
                    set(NativePlacementContext.class, simulated, "pitch", pitch);
                    set(NativePlacementContext.class, simulated, "lookDirections", actualOrder);

                    // The oracle sees the simulated server angle; then move
                    // the local camera elsewhere. Context results must stay
                    // equal to the oracle without reading the user's camera.
                    Direction expectedLook = vanilla.getNearestLookingDirection();
                    Direction expectedVertical = vanilla.getNearestLookingVerticalDirection();
                    Direction expectedHorizontal = vanilla.getHorizontalDirection();
                    float expectedYaw = vanilla.getRotation();
                    Direction[] expectedReplace = vanilla.getNearestLookingDirections();
                    set(BlockPlaceContext.class, vanilla, "replaceClicked", false);
                    Direction[] expectedAdjacent = vanilla.getNearestLookingDirections();
                    set(BlockPlaceContext.class, vanilla, "replaceClicked", true);
                    BlockState[] expectedStates = new BlockState[contextOnlyBlocks.length];
                    for (int i = 0; i < contextOnlyBlocks.length; i++) expectedStates[i] = contextOnlyBlocks[i].getStateForPlacement(vanilla);

                    player.setYRot(yaw + 83.0F);
                    player.setXRot(-pitch);
                    check(simulated.getNearestLookingDirection() == expectedLook, "nearest look reads camera");
                    check(simulated.getNearestLookingVerticalDirection() == expectedVertical, "vertical look differs");
                    check(simulated.getHorizontalDirection() == expectedHorizontal, "horizontal facing reads camera");
                    check(simulated.getRotation() == expectedYaw, "scalar yaw reads camera");
                    check(Arrays.equals(simulated.getNearestLookingDirections(), expectedReplace), "replace order differs");
                    set(BlockPlaceContext.class, simulated, "replaceClicked", false);
                    check(Arrays.equals(simulated.getNearestLookingDirections(), expectedAdjacent), "adjacent order differs");
                    set(BlockPlaceContext.class, simulated, "replaceClicked", true);
                    check(!simulated.isInside() && simulated.getClickedPos().equals(target), "wire hit target differs");
                    for (int i = 0; i < contextOnlyBlocks.length; i++) {
                        check(contextOnlyBlocks[i].getStateForPlacement(simulated) == expectedStates[i],
                                "actual vanilla block placement differs for " + contextOnlyBlocks[i] + " at " + yaw + "," + pitch);
                    }
                    checks += 7 + contextOnlyBlocks.length;
                    player.setYRot(yaw);
                    player.setXRot(pitch);
                }
            }
        }
        boolean ignoreRotation = PrinterConfig.PRINTER_IGNORE_ROTATION.getBooleanValue();
        try {
            PrinterConfig.PRINTER_IGNORE_ROTATION.setBooleanValue(false);
            BlockState stairs = Blocks.OAK_STAIRS.defaultBlockState();
            check(NativePlacementSolver.statesMatch(stairs, stairs.setValue(BlockStateProperties.WATERLOGGED, true)),
                    "environment water must not prevent initial block placement");
            check(!NativePlacementSolver.statesMatch(stairs.setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST),
                    stairs.setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.WEST)), "stair orientation must remain strict");
            BlockState rail = Blocks.RAIL.defaultBlockState();
            check(!NativePlacementSolver.statesMatch(rail.setValue(BlockStateProperties.RAIL_SHAPE, RailShape.NORTH_SOUTH),
                    rail.setValue(BlockStateProperties.RAIL_SHAPE, RailShape.EAST_WEST)), "rail shape is placement orientation");
            BlockState lichen = Blocks.GLOW_LICHEN.defaultBlockState();
            check(!NativePlacementSolver.statesMatch(lichen.setValue(BlockStateProperties.NORTH, true),
                    lichen.setValue(BlockStateProperties.NORTH, false)), "multiface attachment must remain strict");
            checks += 4;
        } finally {
            PrinterConfig.PRINTER_IGNORE_ROTATION.setBooleanValue(ignoreRotation);
        }
        return checks;
    }

    private static void initialize(BlockPlaceContext context, LocalPlayer player, BlockPos target,
                                     BlockHitResult hit) throws Exception {
        set(UseOnContext.class, context, "player", player);
        set(UseOnContext.class, context, "hand", InteractionHand.MAIN_HAND);
        set(UseOnContext.class, context, "itemStack", ItemStack.EMPTY);
        set(UseOnContext.class, context, "hitResult", hit);
        set(BlockPlaceContext.class, context, "relativePos", target.relative(hit.getDirection()));
        set(BlockPlaceContext.class, context, "replaceClicked", true);
    }

    private static void set(Class<?> owner, Object target, String name, Object value) throws Exception {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
