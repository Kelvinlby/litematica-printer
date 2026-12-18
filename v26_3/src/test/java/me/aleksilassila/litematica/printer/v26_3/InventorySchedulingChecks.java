package me.aleksilassila.litematica.printer.v26_3;

import me.aleksilassila.litematica.printer.v26_3.config.PrinterConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.item.component.SeededContainerLoot;
import net.minecraft.world.item.component.TypedEntityData;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.entity.BlockEntityTypes;
import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity;
import net.minecraft.world.level.storage.loot.BuiltInLootTables;
import net.minecraft.world.phys.Vec3;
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
            f.player.inventory.items.set(2, ItemStack.EMPTY);
            f.player.inventory.items.set(3, new ItemStack(Items.DIRT, 64));
            f.player.inventory.items.set(4, new ItemStack(Items.DIRT, 64));
            f.player.inventory.items.set(9, new ItemStack(Items.GLASS));
            if (!Printer.inventoryManager.prefetch(new ItemStack(Items.GLASS),
                    List.of(ItemStack.EMPTY, new ItemStack(Items.DIRT)))) throw new AssertionError("Duplicate stack blocked prefetch");
            var clicks = clicks(f);
            if (clicks.size() != 1 || clicks.getFirst().buttonNum() != 4
                    || !Printer.inventoryManager.selectReadyHotbarMaterial(ItemStack.EMPTY)) {
                throw new AssertionError("Prefetch displaced required empty hand or the retained dirt stack");
            }
        }
    }

    private static void checkDisjointRefillWithPlacementWindowFull() throws Exception {
        try (var f = new StateInteractionTestFixture()) {
            f.enableInventoryPacketApplication();
            f.setVelocity(Vec3.ZERO);
            f.configure(PrinterConfig.INTERACTION_WINDOW_LIMIT, 1);
            f.configure(PrinterConfig.INTERACTION_WINDOW_MS, 10_000);
            if (!Printer.tryAcquirePlacementPacket()) throw new AssertionError("Missing initial budget");
            f.player.inventory.items.set(9, new ItemStack(Items.CONCRETE.white()));
            f.player.inventory.items.set(10, new ItemStack(Items.CONCRETE.white(), 64));
            f.player.inventory.items.set(11, new ItemStack(Items.CONCRETE.white(), 3));
            f.player.inventory.items.set(12, new ItemStack(Items.CONCRETE.orange(), 16));
            BlockPos first = StateInteractionTestFixture.TARGET;
            for (var pos : List.of(first, first.east(), first.west(), first.north())) {
                f.schematic.blocks.put(pos, pos.equals(first) ? Blocks.CONCRETE.orange().defaultBlockState()
                        : Blocks.CONCRETE.white().defaultBlockState());
                f.world.blocks.put(pos.below(), Blocks.STONE.defaultBlockState());
            }
            f.printer.onGameTick();
            f.printer.flushNativePlacements();
            var clicks = clicks(f);
            // The native planner may spend its 3 ms slice on the first material. Publish
            // that actual swap before the following tick can stage the other material.
            if (clicks.size() == 1) {
                var click = clicks.getFirst();
                var inventory = f.player.getInventory();
                var displaced = inventory.getItem(click.buttonNum());
                inventory.setItem(click.buttonNum(), inventory.getItem(click.slotNum()));
                inventory.setItem(click.slotNum(), displaced);
                var menu = f.player.inventoryMenu;
                Printer.inventoryManager.onAuthoritativeInventory(menu.containerId, menu.getStateId() + 1, menu.slots.size());
                Printer.inventoryManager.onInventoryReadbackBarrier(f.network);
                f.player.tickCount++;
                f.printer.onGameTick();
                f.printer.flushNativePlacements();
                clicks = clicks(f);
            }
            if (clicks.size() != 2 || clicks.stream().map(ServerboundContainerClickPacket::buttonNum).distinct().count() != 2
                    || clicks.stream().noneMatch(click -> click.slotNum() == 11)
                    || clicks.stream().noneMatch(click -> click.slotNum() == 12) || !f.network.blockPackets.isEmpty()) {
                throw new AssertionError("Expected two disjoint refills covering demand and no over-budget UseOn: " + clicks);
            }
        }
    }

    private static void checkWorldAndStockPublications() throws Exception {
        try (var f = new StateInteractionTestFixture()) {
            var single = new ItemStack(Items.CONCRETE.white());
            f.player.inventory.items.set(2, single.copy());
            f.player.inventory.items.set(3, single.copy());
            f.player.inventory.selected = 2;
            BlockPos pos = StateInteractionTestFixture.TARGET;
            Printer.trackPlacement(pos, Blocks.CONCRETE.white().defaultBlockState(), single, 5);
            Printer.confirmNativePlacement(pos, Blocks.CONCRETE.white().defaultBlockState());
            if (Printer.pendingSlotCount(2, single) != 1 || Printer.pendingSlotCount(3, single) != 0
                    || !Printer.inventoryManager.selectReadyNativeMaterial(single) || f.player.inventory.selected != 3) {
                throw new AssertionError("World confirmation freed an unpaid use or stalled a disjoint stack");
            }
            Printer.observeHotbarContent(2, ItemStack.EMPTY);
            if (Printer.pendingSlotCount(2, single) != 0) throw new AssertionError("Published debit stayed reserved");
            Printer.trackPlacement(pos.east(), Blocks.CONCRETE.white().defaultBlockState(), single, 6);
            Printer.observeHotbarContent(3, ItemStack.EMPTY);
            Printer.confirmNativePlacement(pos.east(), Blocks.CONCRETE.white().defaultBlockState());
            if (Printer.pendingSlotCount(3, single) != 0) throw new AssertionError("Slot-first publication leaked a debit");
            Printer.trackPlacement(pos.north(), Blocks.CONCRETE.white().defaultBlockState(), single, 7);
            if (Printer.pendingSlotCount(3, single) != 1) throw new AssertionError("Expected pending use for session reset");
            Printer.inventoryManager.reset();
            if (Printer.pendingSlotCount(3, single) != 0) throw new AssertionError("A replacement session retained a stock debit");
        }
    }

    private static void checkMixedReadyBatch() throws Exception {
        try (var f = new StateInteractionTestFixture()) {
            f.setVelocity(Vec3.ZERO);
            f.player.inventory.items.set(2, new ItemStack(Items.DIRT));
            f.player.inventory.items.set(3, new ItemStack(Items.BRICKS));
            var first = StateInteractionTestFixture.TARGET;
            f.schematic.blocks.put(first, Blocks.DIRT.defaultBlockState());
            f.schematic.blocks.put(first.east(), Blocks.BRICKS.defaultBlockState());
            f.world.blocks.put(first.below(), Blocks.STONE.defaultBlockState());
            f.world.blocks.put(first.east().below(), Blocks.STONE.defaultBlockState());
            List<Integer> used = new ArrayList<>();
            f.network.packetSink = packet -> {
                if (packet instanceof ServerboundUseItemOnPacket) used.add(f.player.inventory.getSelectedSlot());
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
            f.setVelocity(Vec3.ZERO);
            var pos = StateInteractionTestFixture.TARGET;
            var desired = Blocks.DYED_SHULKER_BOX.blue().defaultBlockState();
            f.target(Blocks.AIR.defaultBlockState(), desired);
            f.world.blocks.put(pos.below(), Blocks.STONE.defaultBlockState());
            var projectedBox = new ShulkerBoxBlockEntity(DyeColor.BLUE, pos, desired);
            projectedBox.setItem(0, new ItemStack(Items.DIAMOND));
            f.schematic.blockEntities.put(pos, projectedBox);

            var inventory = f.player.getInventory();
            var full = new ItemStack(Items.DYED_SHULKER_BOX.blue());
            full.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(new ItemStack(Items.DIRT))));
            inventory.setItem(2, full);
            inventory.setItem(3, new ItemStack(Items.DYED_SHULKER_BOX.red()));
            var loot = new ItemStack(Items.DYED_SHULKER_BOX.blue());
            loot.set(DataComponents.CONTAINER_LOOT, new SeededContainerLoot(BuiltInLootTables.SIMPLE_DUNGEON, 0));
            inventory.setItem(4, loot);
            var legacyFull = new ItemStack(Items.DYED_SHULKER_BOX.blue());
            var legacyData = new CompoundTag();
            var legacyItems = new ListTag();
            var legacyItem = new CompoundTag();
            legacyItem.putString("id", "minecraft:dirt");
            legacyItem.putInt("count", 1);
            legacyItems.add(legacyItem);
            legacyData.put("Items", legacyItems);
            legacyFull.set(DataComponents.BLOCK_ENTITY_DATA, TypedEntityData.of(BlockEntityTypes.SHULKER_BOX, legacyData));
            inventory.setItem(5, legacyFull);

            var translated = new ItemStack(Items.DYED_SHULKER_BOX.blue());
            var translatedMetadata = new CompoundTag();
            translatedMetadata.putBoolean("VV|custom_data", true);
            translated.set(DataComponents.CUSTOM_DATA, CustomData.of(translatedMetadata));
            translated.set(DataComponents.CUSTOM_NAME, Component.literal("Empty blue box"));
            translated.set(DataComponents.BLOCK_ENTITY_DATA, TypedEntityData.of(BlockEntityTypes.SHULKER_BOX, new CompoundTag()));
            inventory.setItem(12, translated);

            f.printer.onGameTick();
            f.printer.flushNativePlacements();
            var swap = clicks(f);
            if (swap.size() != 1 || swap.getFirst().slotNum() != 12 || !f.network.blockPackets.isEmpty()) {
                throw new AssertionError("Expected one refill from the empty same-color box and no early placement");
            }
            int slot = publishSwap(f, swap.getFirst());
            f.player.tickCount++;
            f.printer.onGameTick();
            f.printer.flushNativePlacements();
            if (f.network.blockPackets.size() != 1 || Printer.pendingSlotCount(slot, translated) != 1) {
                throw new AssertionError("The confirmed metadata-bearing box was not placed and reserved as the actual stack");
            }

            var legacyEmpty = new ItemStack(Items.DYED_SHULKER_BOX.blue());
            var emptyData = new CompoundTag();
            emptyData.put("Items", new ListTag());
            legacyEmpty.set(DataComponents.BLOCK_ENTITY_DATA, TypedEntityData.of(BlockEntityTypes.SHULKER_BOX, emptyData));
            inventory.setItem(10, legacyEmpty);
            if (!ItemStack.isSameItemSameComponents(legacyEmpty, Printer.inventoryManager.resolveShulkerPlacementMaterial(desired))) {
                throw new AssertionError("An empty legacy inventory was rejected or a pending box was made available again");
            }
        }
    }

    private static void checkLegacyShulkerMaterial() throws Exception {
        try (var f = new StateInteractionTestFixture()) {
            f.enableInventoryPacketApplication();
            f.setVelocity(Vec3.ZERO);
            f.configure(PrinterConfig.PRINTER_NATIVE_MOVING, false);
            f.configure(PrinterConfig.PRINTER_NATIVE_OMNI, false);
            f.configure(PrinterConfig.PRINTER_AIRPLACE, false);
            var pos = StateInteractionTestFixture.TARGET;
            var target = Blocks.SHULKER_BOX.defaultBlockState();
            f.target(Blocks.AIR.defaultBlockState(), target);
            f.world.blocks.put(pos.below(), Blocks.STONE.defaultBlockState());

            var full = new ItemStack(Items.SHULKER_BOX);
            var legacyItems = new ListTag();
            var oldItem = new CompoundTag();
            oldItem.putString("id", "minecraft:stone");
            oldItem.putInt("count", 1);
            legacyItems.add(oldItem);
            var oldInventory = new CompoundTag();
            oldInventory.put("Items", legacyItems);
            var customData = new CompoundTag();
            customData.put("BlockEntityTag", oldInventory);
            full.set(DataComponents.CUSTOM_DATA, CustomData.of(customData));
            var inventory = f.player.getInventory();
            inventory.setItem(2, full);
            f.printer.onGameTick();
            f.printer.actionHandler.processCurrentTickActions();
            f.printer.actionHandler.processPreviousTickActions();
            if (!clicks(f).isEmpty() || f.interaction.blockUses != 0) {
                throw new AssertionError("Legacy placement accepted an explicitly filled shulker payload");
            }

            var empty = new ItemStack(Items.SHULKER_BOX);
            var harmlessData = new CompoundTag();
            harmlessData.putString("builderLabel", "keep this data");
            empty.set(DataComponents.BLOCK_ENTITY_DATA, TypedEntityData.of(BlockEntityTypes.SHULKER_BOX, harmlessData));
            inventory.setItem(11, empty);
            f.printer.onGameTick();
            f.printer.actionHandler.processCurrentTickActions();
            f.printer.actionHandler.processPreviousTickActions();
            var swap = clicks(f);
            if (swap.size() != 1 || swap.getFirst().slotNum() != 11 || f.interaction.blockUses != 0) {
                throw new AssertionError("Legacy placement failed to refill from the empty metadata-bearing box");
            }
            int slot = publishSwap(f, swap.getFirst());
            f.player.tickCount++;
            f.printer.onGameTick();
            f.printer.actionHandler.processCurrentTickActions();
            f.printer.actionHandler.processPreviousTickActions();
            if (f.interaction.blockUses != 1 || inventory.getSelectedSlot() != slot
                    || !ItemStack.isSameItemSameComponents(inventory.getItem(slot), empty)) {
                throw new AssertionError("Legacy placement used a different box after the refill");
            }

            f.network.packets.clear();
            f.player.getAbilities().instabuild = true;
            inventory.setItem(slot, ItemStack.EMPTY);
            inventory.setItem(11, empty);
            var resolved = Printer.inventoryManager.resolveShulkerPlacementMaterial(target);
            if (!ItemStack.isSameItemSameComponents(empty, resolved) || Printer.inventoryManager.select(resolved)
                    || clicks(f).size() != 1 || clicks(f).getFirst().slotNum() != 11) {
                throw new AssertionError("Creative placement did not prefer and physically refill the available empty box");
            }
            int creativeSlot = publishSwap(f, clicks(f).getFirst());
            inventory.setItem(creativeSlot, ItemStack.EMPTY);
            inventory.setItem(11, new ItemStack(Items.DYED_SHULKER_BOX.blue()));
            f.network.packets.clear();
            if (!Printer.inventoryManager.resolveShulkerPlacementMaterial(target).isEmpty()
                    || Printer.inventoryManager.select(resolved) || !f.network.packets.isEmpty()) {
                throw new AssertionError("Creative placement synthesized an absent eligible box");
            }
        }
    }

    private static int publishSwap(StateInteractionTestFixture f, ServerboundContainerClickPacket swap) {
        var inventory = f.player.getInventory();
        var oldHotbar = inventory.getItem(swap.buttonNum());
        inventory.setItem(swap.buttonNum(), inventory.getItem(swap.slotNum()));
        inventory.setItem(swap.slotNum(), oldHotbar);
        var menu = f.player.inventoryMenu;
        Printer.inventoryManager.onAuthoritativeInventory(menu.containerId, menu.getStateId() + 1, menu.slots.size());
        Printer.inventoryManager.onInventoryReadbackBarrier(f.network);
        return swap.buttonNum();
    }

    private static List<ServerboundContainerClickPacket> clicks(StateInteractionTestFixture f) {
        return f.network.packets.stream().filter(ServerboundContainerClickPacket.class::isInstance)
                .map(ServerboundContainerClickPacket.class::cast).toList();
    }

    private static void slots(String allowed) {
        PrinterConfig.PRINTER_HOTBAR_SLOTS.setValueFromString(allowed);
        InventoryManager.setHotbarSlots(PrinterConfig.PRINTER_HOTBAR_SLOTS);
    }
}
