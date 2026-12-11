package me.aleksilassila.litematica.printer.v1_21_11;

import me.aleksilassila.litematica.printer.v1_21_11.config.PrinterConfig;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.BlockEntityType;
import net.minecraft.block.entity.ShulkerBoxBlockEntity;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.ContainerComponent;
import net.minecraft.component.type.ContainerLootComponent;
import net.minecraft.component.type.NbtComponent;
import net.minecraft.entity.TypedEntityData;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.loot.LootTables;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtList;
import net.minecraft.network.packet.c2s.play.ClickSlotC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerInteractBlockC2SPacket;
import net.minecraft.text.Text;
import net.minecraft.util.DyeColor;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.List;

/** Stock and scheduling regressions found when auditing the confirmed-SWAP experiment. */
final class InventorySchedulingChecks {
    static void run() throws Exception {
        checkEmptyHandAndDuplicateStacks();
        checkDisjointRefillWithPlacementWindowFull();
        checkWorldAndStockPublications();
        checkMixedReadyBatch();
        checkEmptyShulkerMaterial();
        checkLegacyShulkerMaterial();
        System.out.println("Inventory scheduling regressions passed.");
    }

    private static void checkEmptyHandAndDuplicateStacks() throws Exception {
        try (var f = new StateInteractionTestFixture()) {
            f.enableInventoryPacketApplication();
            slots("3,4,5");
            f.fill(new ItemStack(Items.STONE));
            f.player.inventory.main.set(2, ItemStack.EMPTY);
            f.player.inventory.main.set(3, new ItemStack(Items.DIRT, 64));
            f.player.inventory.main.set(4, new ItemStack(Items.DIRT, 64));
            f.player.inventory.main.set(9, new ItemStack(Items.GLASS));
            if (!Printer.inventoryManager.prefetch(new ItemStack(Items.GLASS),
                    List.of(ItemStack.EMPTY, new ItemStack(Items.DIRT)))) throw new AssertionError("Duplicate stack blocked prefetch");
            var clicks = clicks(f);
            if (clicks.size() != 1 || clicks.getFirst().button() != 4
                    || !Printer.inventoryManager.selectReadyHotbarMaterial(ItemStack.EMPTY)) {
                throw new AssertionError("Prefetch displaced required empty hand or the retained dirt stack");
            }
        }
    }

    private static void checkDisjointRefillWithPlacementWindowFull() throws Exception {
        try (var f = new StateInteractionTestFixture()) {
            f.enableInventoryPacketApplication();
            f.setVelocity(Vec3d.ZERO);
            f.configure(PrinterConfig.INTERACTION_WINDOW_LIMIT, 1);
            f.configure(PrinterConfig.INTERACTION_WINDOW_MS, 10_000);
            if (!Printer.tryAcquirePlacementPacket()) throw new AssertionError("Missing initial budget");
            f.player.inventory.main.set(9, new ItemStack(Items.WHITE_CONCRETE));
            f.player.inventory.main.set(10, new ItemStack(Items.WHITE_CONCRETE, 64));
            f.player.inventory.main.set(11, new ItemStack(Items.WHITE_CONCRETE, 3));
            f.player.inventory.main.set(12, new ItemStack(Items.ORANGE_CONCRETE, 16));
            BlockPos first = StateInteractionTestFixture.TARGET;
            for (var pos : List.of(first, first.east(), first.west(), first.north())) {
                f.schematic.blocks.put(pos, pos.equals(first) ? Blocks.ORANGE_CONCRETE.getDefaultState()
                        : Blocks.WHITE_CONCRETE.getDefaultState());
                f.world.blocks.put(pos.down(), Blocks.STONE.getDefaultState());
            }
            f.printer.onGameTick();
            f.printer.flushNativePlacements();
            var clicks = clicks(f);
            // The native planner may spend its 3 ms slice on the first material. Publish
            // that actual swap before the following tick can stage the other material.
            if (clicks.size() == 1) {
                var click = clicks.getFirst();
                var inventory = f.player.getInventory();
                var displaced = inventory.getStack(click.button());
                inventory.setStack(click.button(), inventory.getStack(click.slot()));
                inventory.setStack(click.slot(), displaced);
                var menu = f.player.playerScreenHandler;
                Printer.inventoryManager.onAuthoritativeInventory(menu.syncId, menu.getRevision() + 1, menu.slots.size());
                Printer.inventoryManager.onInventoryReadbackBarrier(f.network);
                f.player.age++;
                f.printer.onGameTick();
                f.printer.flushNativePlacements();
                clicks = clicks(f);
            }
            if (clicks.size() != 2 || clicks.stream().map(ClickSlotC2SPacket::button).distinct().count() != 2
                    || clicks.stream().noneMatch(click -> click.slot() == 11)
                    || clicks.stream().noneMatch(click -> click.slot() == 12) || !f.network.blockPackets.isEmpty()) {
                throw new AssertionError("Expected two disjoint refills covering demand and no over-budget UseOn: " + clicks);
            }
        }
    }

    private static void checkWorldAndStockPublications() throws Exception {
        try (var f = new StateInteractionTestFixture()) {
            var single = new ItemStack(Items.WHITE_CONCRETE);
            f.player.inventory.main.set(2, single.copy());
            f.player.inventory.main.set(3, single.copy());
            f.player.inventory.selectedSlot = 2;
            BlockPos pos = StateInteractionTestFixture.TARGET;
            Printer.trackPlacement(pos, Blocks.WHITE_CONCRETE.getDefaultState(), single, 5);
            Printer.confirmNativePlacement(pos, Blocks.WHITE_CONCRETE.getDefaultState());
            if (Printer.pendingSlotCount(2, single) != 1 || Printer.pendingSlotCount(3, single) != 0
                    || !Printer.inventoryManager.selectReadyNativeMaterial(single) || f.player.inventory.selectedSlot != 3) {
                throw new AssertionError("World confirmation freed an unpaid use or stalled a disjoint stack");
            }
            Printer.observeHotbarContent(2, ItemStack.EMPTY);
            if (Printer.pendingSlotCount(2, single) != 0) throw new AssertionError("Published debit stayed reserved");
            Printer.trackPlacement(pos.east(), Blocks.WHITE_CONCRETE.getDefaultState(), single, 6);
            Printer.observeHotbarContent(3, ItemStack.EMPTY);
            Printer.confirmNativePlacement(pos.east(), Blocks.WHITE_CONCRETE.getDefaultState());
            if (Printer.pendingSlotCount(3, single) != 0) throw new AssertionError("Slot-first publication leaked a debit");
            Printer.trackPlacement(pos.north(), Blocks.WHITE_CONCRETE.getDefaultState(), single, 7);
            if (Printer.pendingSlotCount(3, single) != 1) throw new AssertionError("Expected pending use for session reset");
            Printer.inventoryManager.reset();
            if (Printer.pendingSlotCount(3, single) != 0) throw new AssertionError("A replacement session retained a stock debit");
        }
    }

    private static void checkMixedReadyBatch() throws Exception {
        try (var f = new StateInteractionTestFixture()) {
            f.setVelocity(Vec3d.ZERO);
            f.player.inventory.main.set(2, new ItemStack(Items.DIRT));
            f.player.inventory.main.set(3, new ItemStack(Items.BRICKS));
            var first = StateInteractionTestFixture.TARGET;
            f.schematic.blocks.put(first, Blocks.DIRT.getDefaultState());
            f.schematic.blocks.put(first.east(), Blocks.BRICKS.getDefaultState());
            f.world.blocks.put(first.down(), Blocks.STONE.getDefaultState());
            f.world.blocks.put(first.east().down(), Blocks.STONE.getDefaultState());
            List<Integer> used = new ArrayList<>();
            f.network.packetSink = packet -> {
                if (packet instanceof PlayerInteractBlockC2SPacket) used.add(f.player.inventory.getSelectedSlot());
            };
            f.printer.onGameTick();
            f.printer.flushNativePlacements();
            if (!used.containsAll(List.of(2, 3)) || used.size() != 2) {
                throw new AssertionError("A rotation-compatible mixed batch did not use its two physical slots: " + used);
            }
        }
    }

    private static void checkEmptyShulkerMaterial() throws Exception {
        try (var f = new StateInteractionTestFixture()) {
            f.enableInventoryPacketApplication();
            f.setVelocity(Vec3d.ZERO);
            var pos = StateInteractionTestFixture.TARGET;
            var desired = Blocks.BLUE_SHULKER_BOX.getDefaultState();
            f.target(Blocks.AIR.getDefaultState(), desired);
            f.world.blocks.put(pos.down(), Blocks.STONE.getDefaultState());
            var projectedBox = new ShulkerBoxBlockEntity(DyeColor.BLUE, pos, desired);
            projectedBox.setStack(0, new ItemStack(Items.DIAMOND));
            f.schematic.blockEntities.put(pos, projectedBox);

            var inventory = f.player.getInventory();
            var full = new ItemStack(Items.BLUE_SHULKER_BOX);
            full.set(DataComponentTypes.CONTAINER, ContainerComponent.fromStacks(List.of(new ItemStack(Items.DIRT))));
            inventory.setStack(2, full);
            inventory.setStack(3, new ItemStack(Items.RED_SHULKER_BOX));
            var loot = new ItemStack(Items.BLUE_SHULKER_BOX);
            loot.set(DataComponentTypes.CONTAINER_LOOT, new ContainerLootComponent(LootTables.SIMPLE_DUNGEON_CHEST, 0));
            inventory.setStack(4, loot);
            var legacyFull = new ItemStack(Items.BLUE_SHULKER_BOX);
            var legacyData = new NbtCompound();
            var legacyItems = new NbtList();
            var legacyItem = new NbtCompound();
            legacyItem.putString("id", "minecraft:dirt");
            legacyItem.putInt("count", 1);
            legacyItems.add(legacyItem);
            legacyData.put("Items", legacyItems);
            legacyFull.set(DataComponentTypes.BLOCK_ENTITY_DATA, TypedEntityData.create(BlockEntityType.SHULKER_BOX, legacyData));
            inventory.setStack(5, legacyFull);

            var translated = new ItemStack(Items.BLUE_SHULKER_BOX);
            var translatedMetadata = new NbtCompound();
            translatedMetadata.putBoolean("VV|custom_data", true);
            translated.set(DataComponentTypes.CUSTOM_DATA, NbtComponent.of(translatedMetadata));
            translated.set(DataComponentTypes.CUSTOM_NAME, Text.literal("Empty blue box"));
            translated.set(DataComponentTypes.BLOCK_ENTITY_DATA, TypedEntityData.create(BlockEntityType.SHULKER_BOX, new NbtCompound()));
            inventory.setStack(12, translated);

            f.printer.onGameTick();
            f.printer.flushNativePlacements();
            var swap = clicks(f);
            if (swap.size() != 1 || swap.getFirst().slot() != 12 || !f.network.blockPackets.isEmpty()) {
                throw new AssertionError("Expected one refill from the empty same-color box and no early placement");
            }
            int slot = publishSwap(f, swap.getFirst());
            f.player.age++;
            f.printer.onGameTick();
            f.printer.flushNativePlacements();
            if (f.network.blockPackets.size() != 1 || Printer.pendingSlotCount(slot, translated) != 1) {
                throw new AssertionError("The confirmed metadata-bearing box was not placed and reserved as the actual stack");
            }

            var legacyEmpty = new ItemStack(Items.BLUE_SHULKER_BOX);
            var emptyData = new NbtCompound();
            emptyData.put("Items", new NbtList());
            legacyEmpty.set(DataComponentTypes.BLOCK_ENTITY_DATA, TypedEntityData.create(BlockEntityType.SHULKER_BOX, emptyData));
            inventory.setStack(10, legacyEmpty);
            if (!ItemStack.areItemsAndComponentsEqual(legacyEmpty, Printer.inventoryManager.resolveShulkerPlacementMaterial(desired))) {
                throw new AssertionError("An empty legacy inventory was rejected or a pending box was made available again");
            }
        }
    }

    private static void checkLegacyShulkerMaterial() throws Exception {
        try (var f = new StateInteractionTestFixture()) {
            f.enableInventoryPacketApplication();
            f.setVelocity(Vec3d.ZERO);
            f.configure(PrinterConfig.PRINTER_NATIVE_MOVING, false);
            f.configure(PrinterConfig.PRINTER_NATIVE_OMNI, false);
            f.configure(PrinterConfig.PRINTER_AIRPLACE, false);
            var pos = StateInteractionTestFixture.TARGET;
            var target = Blocks.SHULKER_BOX.getDefaultState();
            f.target(Blocks.AIR.getDefaultState(), target);
            f.world.blocks.put(pos.down(), Blocks.STONE.getDefaultState());

            var full = new ItemStack(Items.SHULKER_BOX);
            var legacyItems = new NbtList();
            var oldItem = new NbtCompound();
            oldItem.putString("id", "minecraft:stone");
            oldItem.putInt("count", 1);
            legacyItems.add(oldItem);
            var oldInventory = new NbtCompound();
            oldInventory.put("Items", legacyItems);
            var customData = new NbtCompound();
            customData.put("BlockEntityTag", oldInventory);
            full.set(DataComponentTypes.CUSTOM_DATA, NbtComponent.of(customData));
            var inventory = f.player.getInventory();
            inventory.setStack(2, full);
            f.printer.onGameTick();
            f.printer.actionHandler.processCurrentTickActions();
            f.printer.actionHandler.processPreviousTickActions();
            if (!clicks(f).isEmpty() || f.interaction.blockUses != 0) {
                throw new AssertionError("Legacy placement accepted an explicitly filled shulker payload");
            }

            var empty = new ItemStack(Items.SHULKER_BOX);
            var harmlessData = new NbtCompound();
            harmlessData.putString("builderLabel", "keep this data");
            empty.set(DataComponentTypes.BLOCK_ENTITY_DATA, TypedEntityData.create(BlockEntityType.SHULKER_BOX, harmlessData));
            inventory.setStack(11, empty);
            f.printer.onGameTick();
            f.printer.actionHandler.processCurrentTickActions();
            f.printer.actionHandler.processPreviousTickActions();
            var swap = clicks(f);
            if (swap.size() != 1 || swap.getFirst().slot() != 11 || f.interaction.blockUses != 0) {
                throw new AssertionError("Legacy placement failed to refill from the empty metadata-bearing box");
            }
            int slot = publishSwap(f, swap.getFirst());
            f.player.age++;
            f.printer.onGameTick();
            f.printer.actionHandler.processCurrentTickActions();
            f.printer.actionHandler.processPreviousTickActions();
            if (f.interaction.blockUses != 1 || inventory.getSelectedSlot() != slot
                    || !ItemStack.areItemsAndComponentsEqual(inventory.getStack(slot), empty)) {
                throw new AssertionError("Legacy placement used a different box after the refill");
            }

            f.network.packets.clear();
            f.player.getAbilities().creativeMode = true;
            inventory.setStack(slot, ItemStack.EMPTY);
            inventory.setStack(11, empty);
            var resolved = Printer.inventoryManager.resolveShulkerPlacementMaterial(target);
            if (!ItemStack.areItemsAndComponentsEqual(empty, resolved) || Printer.inventoryManager.select(resolved)
                    || clicks(f).size() != 1 || clicks(f).getFirst().slot() != 11) {
                throw new AssertionError("Creative placement did not prefer and physically refill the available empty box");
            }
            int creativeSlot = publishSwap(f, clicks(f).getFirst());
            inventory.setStack(creativeSlot, ItemStack.EMPTY);
            inventory.setStack(11, new ItemStack(Items.BLUE_SHULKER_BOX));
            f.network.packets.clear();
            if (!Printer.inventoryManager.resolveShulkerPlacementMaterial(target).isEmpty()
                    || Printer.inventoryManager.select(resolved) || !f.network.packets.isEmpty()) {
                throw new AssertionError("Creative placement synthesized an absent eligible box");
            }
        }
    }

    private static int publishSwap(StateInteractionTestFixture f, ClickSlotC2SPacket swap) {
        var inventory = f.player.getInventory();
        var oldHotbar = inventory.getStack(swap.button());
        inventory.setStack(swap.button(), inventory.getStack(swap.slot()));
        inventory.setStack(swap.slot(), oldHotbar);
        var menu = f.player.playerScreenHandler;
        Printer.inventoryManager.onAuthoritativeInventory(menu.syncId, menu.getRevision() + 1, menu.slots.size());
        Printer.inventoryManager.onInventoryReadbackBarrier(f.network);
        return swap.button();
    }

    private static List<ClickSlotC2SPacket> clicks(StateInteractionTestFixture f) {
        return f.network.packets.stream().filter(ClickSlotC2SPacket.class::isInstance)
                .map(ClickSlotC2SPacket.class::cast).toList();
    }

    private static void slots(String allowed) {
        PrinterConfig.PRINTER_HOTBAR_SLOTS.setValueFromString(allowed);
        InventoryManager.setHotbarSlots(PrinterConfig.PRINTER_HOTBAR_SLOTS);
    }
}
