package me.aleksilassila.litematica.printer.v1_21_11;

import fi.dy.masa.litematica.world.SchematicWorldHandler;
import fi.dy.masa.litematica.world.WorldSchematic;
import me.aleksilassila.litematica.printer.v1_21_11.actions.Action;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.packet.c2s.play.ClientStatusC2SPacket;
import net.minecraft.util.hit.BlockHitResult;
import org.jetbrains.annotations.Nullable;

import java.util.HashSet;
import java.util.Set;

/** The server publishes a hanging entity separately from the clicked block and inventory. */
final class FramePrinter {
    private static final int TRACKING_WAIT_TICKS = 20;

    private FramePlacement.Target pending;
    private final Set<FramePlacement.Target> awaitingSpawn = new HashSet<>();
    private int countBefore;
    private int slot = -1;
    private int waitTicks;
    private ClientStatusC2SPacket fence;
    private boolean handled;
    private int cursor;

    @Nullable
    Action plan(MinecraftClient client, WorldSchematic schematic, double reach) {
        var inventory = Printer.inventoryManager;
        if (pending != null || client.player == null || client.world == null) return null;
        if (!inventory.hasMaterial(Items.ITEM_FRAME.getDefaultStack())
                && !inventory.hasMaterial(Items.GLOW_ITEM_FRAME.getDefaultStack())) return null;
        var targets = FramePlacement.collect(schematic, client.player, reach);
        for (int i = 0; i < targets.size(); i++) {
            int index = Math.floorMod(cursor + i, targets.size());
            var target = targets.get(index);
            ItemStack material = target.material();
            if (awaitingSpawn.contains(target) || !inventory.hasMaterial(material) || Printer.hasPendingPlacement(target.support())
                    || FramePlacement.prepare(client, schematic, target, reach) == null) continue;
            if (!inventory.select(material)) continue;
            cursor = index + 1;
            return new Action() {
                @Override
                public boolean send(MinecraftClient mc, ClientPlayerEntity player) {
                    if (pending != null || SchematicWorldHandler.getSchematicWorld() != schematic
                            || Printer.hasPendingPlacement(target.support())
                            || !inventory.selectReadyNativeMaterial(material)) return false;
                    BlockHitResult hit = FramePlacement.prepare(mc, schematic, target, reach);
                    if (hit == null || !Printer.tryAcquirePlacementPacket()) return false;
                    int usedSlot = player.getInventory().getSelectedSlot();
                    int heldCount = player.getMainHandStack().getCount();
                    var updates = mc.world.getPendingUpdateManager();
                    int before = updates.getSequence();
                    FramePlacement.place(mc, target, hit);
                    // Even a local rejection can send UseOn. Only the tracked entity confirms success.
                    if (updates.getSequence() == before) return false;
                    pending = target;
                    countBefore = heldCount;
                    slot = player.getAbilities().creativeMode ? -1 : usedSlot;
                    waitTicks = TRACKING_WAIT_TICKS;
                    return true;
                }
            };
        }
        return null;
    }

    boolean reserves(int hotbarSlot) {
        return pending != null && slot >= 0 && slot == hotbarSlot;
    }

    void observeHotbarContent(int hotbarSlot, ItemStack content) {
        if (!reserves(hotbarSlot)) return;
        if (content.isEmpty() || (ItemStack.areItemsAndComponentsEqual(content, pending.material())
                && content.getCount() < countBefore)) {
            // The server consumed this slot's frame. Let other targets proceed while its spawn is in transit.
            awaitingSpawn.add(pending);
            clearPending();
        }
    }

    void tick(@Nullable ClientWorld world) {
        if (world == null) return;
        // A reloaded chunk supplies a fresh entity snapshot, including externally removed frames.
        awaitingSpawn.removeIf(target -> !world.isChunkLoaded(target.pos()) || FramePlacement.exists(world, target));
        if (pending == null) return;
        if (FramePlacement.exists(world, pending)) {
            clearPending();
            return;
        }
        if (waitTicks > 0) waitTicks--;
        if (handled && waitTicks == 0) clearPending();
    }

    boolean needsFence() {
        return pending != null && waitTicks == 0 && !handled && fence == null;
    }

    void attachFence(ClientStatusC2SPacket request) {
        if (needsFence()) fence = request;
    }

    void onFence(ClientStatusC2SPacket reply) {
        if (reply != fence) return;
        // The interaction was processed. Allow another tracker interval before retrying a missing frame.
        handled = true;
        waitTicks = TRACKING_WAIT_TICKS;
    }

    void reset() {
        cursor = 0;
        awaitingSpawn.clear();
        clearPending();
    }

    private void clearPending() {
        pending = null;
        slot = -1;
        waitTicks = 0;
        fence = null;
        handled = false;
    }
}
