package me.aleksilassila.litematica.printer.v26_3;

import fi.dy.masa.litematica.world.WorldSchematic;
import me.aleksilassila.litematica.printer.v26_3.guides.interaction.LogStrippingGuide;
import me.aleksilassila.litematica.printer.v26_3.actions.ActionChain;
import me.aleksilassila.litematica.printer.v26_3.guides.placement.PropertySpecificGuesserGuide;
import me.aleksilassila.litematica.printer.v26_3.implementation.PrinterPlacementContext;
import me.aleksilassila.litematica.printer.v26_3.implementation.actions.InteractActionImpl;
import net.minecraft.world.phys.Vec3;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.BlockHitResult;
import java.util.List;
import java.util.Map;

final class LogFluidRegressionChecks {
    private static int assertions;

    static int run(Minecraft client, LocalPlayer player, WorldSchematic schematic,
                   Map<BlockPos, BlockState> world, BlockPos target) {
        assertions = 0;
        var inventory = player.getInventory();
        int selected = inventory.selected;
        ItemStack axeSlot = inventory.items.get(6);
        ItemStack logSlot = inventory.items.get(7);
        ItemStack finishedSlot = inventory.items.get(8);
        BlockState oldTarget = world.get(target);
        BlockPos support = target.below();
        BlockState oldSupport = world.get(support);
        boolean strip = LitematicaMixinMod.STRIP_LOGS.getBooleanValue();
        boolean replace = LitematicaMixinMod.REPLACE_FLUIDS_SOURCE_BLOCKS.getBooleanValue();
        try {
            LitematicaMixinMod.STRIP_LOGS.setBooleanValue(true);
            ItemStack axe = new ItemStack(Items.COPPER_AXE);
            axe.setDamageValue(4);
            inventory.items.set(6, axe);
            inventory.items.set(7, new ItemStack(Items.SPRUCE_LOG));
            inventory.items.set(8, ItemStack.EMPTY);
            for (Direction.Axis axis : Direction.Axis.values()) {
                BlockState desired = Blocks.STRIPPED_SPRUCE_LOG.defaultBlockState().setValue(BlockStateProperties.AXIS, axis);
                BlockState raw = Blocks.SPRUCE_LOG.defaultBlockState().setValue(BlockStateProperties.AXIS, axis);
                check(LogStrippingGuide.placementTarget(player, desired) == raw, "Wrong first-stage log or axis");
                world.remove(target);
                BlockPos logSupport = switch (axis) {
                    case X -> target.west();
                    case Y -> target.below();
                    case Z -> target.south();
                };
                world.put(logSupport, Blocks.STONE.defaultBlockState());
                var staged = new SchematicBlockState(client.level, schematic, target)
                        .withTarget(LogStrippingGuide.placementTarget(player, desired));
                var placement = new PropertySpecificGuesserGuide(staged);
                check(placement.canExecute(player), "Legacy supported placement did not solve staged log axis " + axis);
                check(Blocks.SPRUCE_LOG.getStateForPlacement(placement.getPlacementContext(player)) == raw,
                        "Legacy placement would use the wrong log axis");
                LitematicaMixinMod.REPLACE_FLUIDS_SOURCE_BLOCKS.setBooleanValue(true);
                ActionChain chain = (ActionChain) placement.execute(player).getFirst();
                check(chain.getActionsNextTick().getFirst().send(client, player), "Could not select staged raw log");
                var context = placement.getPlacementContext(player);
                check(context.canSendPlacement(player, net.minecraft.world.InteractionHand.MAIN_HAND, context.hitResult),
                        "Rejected a valid supported raw-log placement");
                world.remove(logSupport);
                check(!chain.getActionsNextTick().getLast().send(client, player),
                        "Vanished support redirected a staged log to the wrong coordinate");
                world.put(target, raw);
                var state = new SchematicBlockState(client.level, schematic, target).withTarget(desired);
                check(new LogStrippingGuide(state).canExecute(player), "Existing correctly oriented log was not strippable");
                world.put(target, Blocks.BIRCH_LOG.defaultBlockState().setValue(BlockStateProperties.AXIS, axis));
                state = new SchematicBlockState(client.level, schematic, target).withTarget(desired);
                check(!new LogStrippingGuide(state).canExecute(player), "Stripped unrelated wood");
            }
            BlockState desired = Blocks.STRIPPED_SPRUCE_LOG.defaultBlockState();
            inventory.items.set(8, new ItemStack(Items.STRIPPED_SPRUCE_LOG));
            check(LogStrippingGuide.placementTarget(player, desired) == desired, "Did not prefer available finished material");
            inventory.items.set(8, ItemStack.EMPTY);
            LitematicaMixinMod.STRIP_LOGS.setBooleanValue(false);
            check(LogStrippingGuide.placementTarget(player, desired) == desired, "Strip-logs off used a substitute log");
            world.put(target, Blocks.SPRUCE_LOG.defaultBlockState());
            var state = new SchematicBlockState(client.level, schematic, target).withTarget(desired);
            check(!new LogStrippingGuide(state).canExecute(player), "Strip-logs off allowed stripping");
            LitematicaMixinMod.STRIP_LOGS.setBooleanValue(true);
            inventory.items.set(6, ItemStack.EMPTY);
            check(LogStrippingGuide.placementTarget(player, desired) == desired, "Started an unfinishable log without an axe");

            inventory.items.set(7, new ItemStack(Items.SAND));
            inventory.selected = 7;
            world.put(support, Blocks.STONE.defaultBlockState());
            var supportHit = new BlockHitResult(Vec3.atCenterOf(support), Direction.UP, support, false);
            var airHit = new BlockHitResult(Vec3.atCenterOf(target), Direction.UP, target, false);
            for (Block fluid : List.of(Blocks.WATER, Blocks.LAVA)) {
                BlockState source = fluid.defaultBlockState();
                LitematicaMixinMod.REPLACE_FLUIDS_SOURCE_BLOCKS.setBooleanValue(false);
                for (int level = 0; level <= 15; level++) {
                    world.put(target, source.setValue(LiquidBlock.LEVEL, level));
                    var supported = new PrinterPlacementContext(player, supportHit, player.getMainHandItem(), 7);
                    var air = new PrinterPlacementContext(player, airHit, player.getMainHandItem(), 7);
                    air.isAirPlace = true;
                    check(supported.canPlace() == (level > 0), "Wrong fluid level policy for supporting click: " + level);
                    check(air.canPlace() == (level > 0), "Wrong fluid level policy for airplace: " + level);
                }
                var queued = new PrinterPlacementContext(player, supportHit, player.getMainHandItem(), 7);
                check(queued.canPlace(), "Could not prepare placement over flowing fluid");
                world.put(target, source);
                check(!new InteractActionImpl(queued).send(client, player), "Queued support click consumed new fluid source");
                LitematicaMixinMod.REPLACE_FLUIDS_SOURCE_BLOCKS.setBooleanValue(true);
                check(queued.canPlace(), "Enabled fluid replacement rejected source");
            }
            LitematicaMixinMod.REPLACE_FLUIDS_SOURCE_BLOCKS.setBooleanValue(false);
            // Scaffolding can extend through an existing tower to a different coordinate.
            world.put(target, Blocks.SCAFFOLDING.defaultBlockState());
            world.put(target.above(), Blocks.WATER.defaultBlockState());
            inventory.items.set(7, new ItemStack(Items.SCAFFOLDING));
            var side = new BlockHitResult(Vec3.atCenterOf(target), Direction.EAST, target, false);
            var tower = new PrinterPlacementContext(player, side, player.getMainHandItem(), 7);
            check(Items.SCAFFOLDING instanceof net.minecraft.world.item.BlockItem item
                            && item.updatePlacementContext(tower).getClickedPos().equals(target.above()),
                    "Scaffolding fixture did not redirect into the water source");
            check(!tower.canSendPlacement(player, net.minecraft.world.InteractionHand.MAIN_HAND, side),
                    "Redirected scaffolding consumed a protected source");
            world.remove(target.above());
            check(BlockHelper.canReplaceFluid(Blocks.OAK_SLAB.defaultBlockState().setValue(BlockStateProperties.WATERLOGGED, true)),
                    "Waterlogged block was mistaken for a standalone source");
        } finally {
            if (oldTarget == null) world.remove(target); else world.put(target, oldTarget);
            if (oldSupport == null) world.remove(support); else world.put(support, oldSupport);
            inventory.selected = selected;
            inventory.items.set(6, axeSlot);
            inventory.items.set(7, logSlot);
            inventory.items.set(8, finishedSlot);
            LitematicaMixinMod.STRIP_LOGS.setBooleanValue(strip);
            LitematicaMixinMod.REPLACE_FLUIDS_SOURCE_BLOCKS.setBooleanValue(replace);
        }
        return assertions;
    }

    private static void check(boolean result, String message) {
        assertions++;
        if (!result) throw new AssertionError(message);
    }
}
