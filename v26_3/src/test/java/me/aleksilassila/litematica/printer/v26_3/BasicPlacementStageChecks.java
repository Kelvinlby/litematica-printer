package me.aleksilassila.litematica.printer.v26_3;

import fi.dy.masa.litematica.world.WorldSchematic;
import me.aleksilassila.litematica.printer.v26_3.config.PrinterConfig;
import me.aleksilassila.litematica.printer.v26_3.guides.placement.BlockIndifferentGuesserGuide;
import me.aleksilassila.litematica.printer.v26_3.guides.placement.FarmlandGuide;
import me.aleksilassila.litematica.printer.v26_3.guides.placement.FlowerPotGuide;
import me.aleksilassila.litematica.printer.v26_3.guides.placement.GeneralPlacementGuide;
import me.aleksilassila.litematica.printer.v26_3.guides.placement.PropertySpecificGuesserGuide;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FarmlandBlock;
import net.minecraft.world.level.block.FlowerPotBlock;
import net.minecraft.world.level.block.MultifaceBlock;
import net.minecraft.world.level.block.TurtleEggBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import sun.misc.Unsafe;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Regressions for placing the ordinary block before a later transformation. */
final class BasicPlacementStageChecks {
    private static final BlockPos TARGET = new BlockPos(0, 64, 2);
    private static int assertions;

    static int run(Minecraft client, Map<BlockPos, BlockState> blocks, Unsafe unsafe) throws Exception {
        assertions = 0;
        Field inventoryField = Player.class.getDeclaredField("inventory");
        inventoryField.setAccessible(true);
        Object previousInventory = inventoryField.get(client.player);
        Inventory inventory = new Inventory(client.player, new net.minecraft.world.entity.EntityEquipment());
        boolean raycast = PrinterConfig.RAYCAST.getBooleanValue();
        boolean airplace = PrinterConfig.PRINTER_AIRPLACE.getBooleanValue();
        int inactivity = Printer.inactivityCounter;
        try {
            inventoryField.set(client.player, inventory);
            PrinterConfig.RAYCAST.setBooleanValue(false);
            Printer.inactivityCounter = PrinterConfig.PRINTER_MIN_INACTIVE_TIME_AIR_PLACE.getIntegerValue() + 1;
            Schematic schematic = (Schematic) unsafe.allocateInstance(Schematic.class);
            StateInteractionTestFixture.initializeSchematicEntities(schematic);
            Printer printer = new Printer(client, client.player);
            Method candidate = Printer.class.getDeclaredMethod("isNativePlacementCandidate", SchematicBlockState.class, Set.class);
            candidate.setAccessible(true);
            for (Case example : List.of(
                    new Case(Blocks.FARMLAND.defaultBlockState().setValue(FarmlandBlock.MOISTURE, 7), Blocks.DIRT),
                    new Case(Blocks.POTTED_DANDELION.defaultBlockState(), Blocks.FLOWER_POT),
                    new Case(Blocks.POTTED_BAMBOO.defaultBlockState(), Blocks.FLOWER_POT),
                    new Case(Blocks.WATER_CAULDRON.defaultBlockState().setValue(BlockStateProperties.LEVEL_CAULDRON, 3), Blocks.CAULDRON),
                    new Case(Blocks.LAVA_CAULDRON.defaultBlockState(), Blocks.CAULDRON),
                    new Case(Blocks.POWDER_SNOW_CAULDRON.defaultBlockState().setValue(BlockStateProperties.LEVEL_CAULDRON, 3), Blocks.CAULDRON),
                    new Case(Blocks.CANDLE_CAKE.defaultBlockState(), Blocks.CAKE),
                    new Case(Blocks.DYED_CANDLE_CAKE.blue().defaultBlockState().setValue(BlockStateProperties.LIT, true), Blocks.CAKE))) {
                schematic.desired = example.desired;
                blocks.clear();
                blocks.put(TARGET.below(), Blocks.STONE.defaultBlockState());
                ItemStack material = new ItemStack(example.base);
                inventory.items.set(0, material);
                SchematicBlockState empty = new SchematicBlockState(client.level, schematic, TARGET);
                check((boolean) candidate.invoke(printer, empty, Set.of()), "Initial stage not a native candidate: " + example.desired);
                BlockState stage = NativePlacementSolver.placementTarget(client.level, schematic, TARGET, example.desired);
                check(stage.is(example.base), "Wrong initial stage for " + example.desired);
                var solution = NativePlacementSolver.solveStationary(TARGET, stage, material, 4.5, false);
                check(solution != null && solution.predicted().is(example.base), "Native stage cannot be placed: " + example.desired);
                for (boolean air : new boolean[]{false, true}) {
                    PrinterConfig.PRINTER_AIRPLACE.setBooleanValue(air);
                    GeneralPlacementGuide guide = guide(empty);
                    check(guide.canExecute(client.player), "Legacy stage cannot start (air=" + air + "): " + example.desired);
                    var context = guide.getPlacementContext(client.player);
                    check(context != null && context.getClickedPos().equals(TARGET) && context.getItemInHand().is(example.base.asItem()),
                            "Legacy stage chose another target or item: " + example.desired);
                }
                inventory.items.set(0, ItemStack.EMPTY);
                check(!guide(empty).canExecute(client.player), "Stage accepted unavailable material: " + example.desired);
                inventory.items.set(0, material);
                for (BlockState occupied : List.of(example.base.defaultBlockState(), example.desired, Blocks.STONE.defaultBlockState())) {
                    blocks.put(TARGET, occupied);
                    SchematicBlockState cell = new SchematicBlockState(client.level, schematic, TARGET);
                    check(!(boolean) candidate.invoke(printer, cell, Set.of()), "Native stage tried to overwrite " + occupied);
                    GeneralPlacementGuide guide = guide(cell);
                    check(!guide.canExecute(client.player) && guide.getPlacementContext(client.player) == null,
                            "Legacy stage tried to overwrite " + occupied);
                }
            }
            checkTillableAlternatives(client, blocks, schematic, inventory);
            checkDeferredLegacyState(client, blocks, schematic, inventory);
            checkLegacyIncrementalStarts(client, blocks, schematic, inventory);
        } finally {
            blocks.clear();
            inventoryField.set(client.player, previousInventory);
            PrinterConfig.RAYCAST.setBooleanValue(raycast);
            PrinterConfig.PRINTER_AIRPLACE.setBooleanValue(airplace);
            Printer.inactivityCounter = inactivity;
        }
        return assertions;
    }

    private static void checkTillableAlternatives(Minecraft client, Map<BlockPos, BlockState> blocks,
                                                 Schematic schematic, Inventory inventory) {
        schematic.desired = Blocks.FARMLAND.defaultBlockState();
        PrinterConfig.PRINTER_AIRPLACE.setBooleanValue(false);
        for (Block material : FarmlandGuide.TILLABLE_BLOCKS) {
            blocks.clear();
            blocks.put(TARGET.below(), Blocks.STONE.defaultBlockState());
            inventory.items.set(0, new ItemStack(material));
            GeneralPlacementGuide guide = guide(new SchematicBlockState(client.level, schematic, TARGET));
            check(guide.canExecute(client.player), "Legacy lost a supported tillable material: " + material);
            check(guide.getPlacementContext(client.player).getItemInHand().is(material.asItem()), "Wrong tillable material selected");
        }
    }

    private static void checkDeferredLegacyState(Minecraft client, Map<BlockPos, BlockState> blocks,
                                                 Schematic schematic, Inventory inventory) {
        blocks.clear();
        blocks.put(TARGET.below(), Blocks.STONE.defaultBlockState());
        schematic.desired = Blocks.CAKE.defaultBlockState().setValue(BlockStateProperties.BITES, 4);
        inventory.items.set(0, new ItemStack(Blocks.CAKE));
        check(guide(new SchematicBlockState(client.level, schematic, TARGET)).canExecute(client.player),
                "Legacy demanded an already-eaten cake before placing it");
        schematic.desired = Blocks.DAYLIGHT_DETECTOR.defaultBlockState().setValue(BlockStateProperties.INVERTED, true).setValue(BlockStateProperties.POWER, 13);
        inventory.items.set(0, new ItemStack(Blocks.DAYLIGHT_DETECTOR));
        check(guide(new SchematicBlockState(client.level, schematic, TARGET)).canExecute(client.player),
                "Legacy demanded final detector mode/power before placing it");
    }

    private static GeneralPlacementGuide guide(SchematicBlockState state) {
        if (state.targetState.getBlock() instanceof FarmlandBlock) return new FarmlandGuide(state);
        if (state.targetState.getBlock() instanceof FlowerPotBlock) return new FlowerPotGuide(state);
        return new PropertySpecificGuesserGuide(state);
    }

    private static void checkLegacyIncrementalStarts(Minecraft client, Map<BlockPos, BlockState> blocks,
                                                     Schematic schematic, Inventory inventory) {
        boolean exact = PrinterConfig.PRINTER_ALLOW_NONE_EXACT_STATES.getBooleanValue();
        try {
            PrinterConfig.PRINTER_ALLOW_NONE_EXACT_STATES.setBooleanValue(false);
            for (boolean air : new boolean[]{false, true}) {
                PrinterConfig.PRINTER_AIRPLACE.setBooleanValue(air);
                for (int count = 2; count <= 4; count++) {
                    blocks.clear();
                    blocks.put(TARGET.below(), Blocks.STONE.defaultBlockState());
                    schematic.desired = Blocks.TURTLE_EGG.defaultBlockState().setValue(TurtleEggBlock.EGGS, count);
                    inventory.items.set(0, new ItemStack(Blocks.TURTLE_EGG));
                    GeneralPlacementGuide guide = guide(new SchematicBlockState(client.level, schematic, TARGET));
                    check(guide.canExecute(client.player), "Legacy could not start " + count + " turtle eggs (air=" + air + ")");
                    var context = guide.getPlacementContext(client.player);
                    BlockState placed = Blocks.TURTLE_EGG.getStateForPlacement(context);
                    check(placed != null && placed.getValue(TurtleEggBlock.EGGS) == 1,
                            "Legacy egg stage did not represent one use");
                }
                blocks.clear();
                blocks.put(TARGET.north(), Blocks.STONE.defaultBlockState());
                blocks.put(TARGET.east(), Blocks.STONE.defaultBlockState());
                schematic.desired = Blocks.GLOW_LICHEN.defaultBlockState()
                        .setValue(MultifaceBlock.getFaceProperty(Direction.NORTH), true)
                        .setValue(MultifaceBlock.getFaceProperty(Direction.EAST), true);
                inventory.items.set(0, new ItemStack(Blocks.GLOW_LICHEN));
                GeneralPlacementGuide guide = new BlockIndifferentGuesserGuide(new SchematicBlockState(client.level, schematic, TARGET));
                check(guide.canExecute(client.player), "Legacy could not start a two-face lichen (air=" + air + ")");
                BlockState first = Blocks.GLOW_LICHEN.getStateForPlacement(guide.getPlacementContext(client.player));
                check(first != null && NativePlacementSolver.canAddFaces(first, schematic.desired),
                        "Legacy lichen stage introduced an unplanned face or completed more than one use");
                int faces = 0;
                for (Direction direction : Direction.values()) {
                    if (first.getValue(MultifaceBlock.getFaceProperty(direction))) faces++;
                }
                check(faces == 1, "Legacy lichen stage must add exactly one planned face");
                if (!air) {
                    check(first.getValue(MultifaceBlock.getFaceProperty(Direction.EAST)),
                            "Legacy did not use the only player-facing support at the first stage");
                }
            }
        } finally {
            PrinterConfig.PRINTER_ALLOW_NONE_EXACT_STATES.setBooleanValue(exact);
        }
    }

    private record Case(BlockState desired, Block base) {}

    private static final class Schematic extends WorldSchematic {
        private BlockState desired;
        private Schematic() { super(null, null, null, null); }
        @Override public BlockState getBlockState(BlockPos pos) {
            return TARGET.equals(pos) ? desired : Blocks.AIR.defaultBlockState();
        }
    }

    private static void check(boolean condition, String message) {
        assertions++;
        if (!condition) throw new AssertionError(message);
    }
}
