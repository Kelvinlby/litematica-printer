package me.aleksilassila.litematica.printer.v1_21_11;

import fi.dy.masa.litematica.world.SchematicWorldHandler;
import fi.dy.masa.litematica.world.WorldSchematic;
import me.aleksilassila.litematica.printer.v1_21_11.actions.Action;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.decoration.ItemFrameEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.network.packet.c2s.play.ClientStatusC2SPacket;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;

/** Hang, fill and turn a frame one server-confirmed interaction at a time. */
final class FramePrinter {
    private static final int TRACKING_WAIT_TICKS = 20;

    private final Map<FramePlacement.Target, Pending> pending = new HashMap<>();
    private int cursor;

    private enum Kind { HANG, INSERT, TURN }

    private record Step(Kind kind, @Nullable ItemFrameEntity frame, ItemStack item, int rotation) {
        @Nullable
        static Step next(MinecraftClient client, WorldSchematic schematic, FramePlacement.Target target) {
            ItemFrameEntity frame = FramePlacement.find(client.world, target);
            if (frame == null) return new Step(Kind.HANG, null, target.material(), 0);
            ItemFrameEntity projected = FramePlacement.find(schematic, target);
            if (projected == null || projected.getHeldItemStack().isEmpty()) return null;

            ItemStack wanted = projected.getHeldItemStack();
            ItemStack held = frame.getHeldItemStack();
            if (held.isEmpty()) {
                return new Step(Kind.INSERT, frame, FrameItems.material(client.player, wanted), frame.getRotation());
            }
            if (frame.getRotation() == projected.getRotation() || !FrameItems.matches(held, wanted)) return null;
            return new Step(Kind.TURN, frame, held.copyWithCount(1), frame.getRotation());
        }

        boolean stillApplies(MinecraftClient client, WorldSchematic schematic, FramePlacement.Target target) {
            Step now = next(client, schematic, target);
            return now != null && now.kind == kind && now.frame == frame && now.rotation == rotation
                    && ItemStack.areItemsAndComponentsEqual(item, now.item);
        }

        boolean ready(ClientPlayerEntity player) {
            var inventory = Printer.inventoryManager;
            if (kind == Kind.TURN) {
                // Prefer an empty hand in case another player removes the item during transit.
                return inventory.selectReadyHotbarMaterial(ItemStack.EMPTY) || inventory.canUseSelectedSlot(player);
            }
            // A debit for a previous block placement must not confirm an insertion of that same item.
            return inventory.selectReadyNativeMaterial(item)
                    && Printer.pendingSlotCount(player.getInventory().getSelectedSlot(), player.getMainHandStack()) == 0;
        }
    }

    @Nullable
    Action plan(MinecraftClient client, WorldSchematic schematic, double reach) {
        if (client.player == null || client.world == null) return null;
        var inventory = Printer.inventoryManager;
        var targets = FramePlacement.collect(schematic, client.player, reach);
        for (int i = 0; i < targets.size(); i++) {
            int index = Math.floorMod(cursor + i, targets.size());
            var target = targets.get(index);
            if (pending.containsKey(target) || Printer.hasPendingPlacement(target.support())) continue;
            Step step = Step.next(client, schematic, target);
            if (step == null || (step.kind != Kind.TURN && !inventory.hasMaterial(step.item))) continue;
            if (step.kind == Kind.HANG) {
                if (FramePlacement.prepare(client, schematic, target, reach) == null) continue;
            } else if (!FramePlacement.canInteract(client.world, client.player, step.frame, reach)) continue;
            if (step.kind != Kind.TURN && (!inventory.select(step.item) || !inventory.canUseSelectedSlot(client.player)))
                continue;
            cursor = index + 1;
            return new Action() {
                @Override
                public boolean send(MinecraftClient mc, ClientPlayerEntity player) {
                    if (mc.world == null || mc.interactionManager == null || mc.getNetworkHandler() == null
                            || pending.containsKey(target) || SchematicWorldHandler.getSchematicWorld() != schematic
                            || Printer.hasPendingPlacement(target.support())
                            || !step.stillApplies(mc, schematic, target) || !step.ready(player)) return false;

                    Pending use = new Pending(step, player);
                    if (step.kind == Kind.HANG) {
                        BlockHitResult hit = FramePlacement.prepare(mc, schematic, target, reach);
                        if (hit == null || !Printer.tryAcquirePlacementPacket()) return false;
                        var updates = mc.world.getPendingUpdateManager();
                        int before = updates.getSequence();
                        FramePlacement.place(mc, target, hit);
                        // Even a local rejection can send UseOn. Only the tracked entity confirms success.
                        if (updates.getSequence() == before) return false;
                    } else {
                        if (!FramePlacement.canInteract(mc.world, player, step.frame, reach)
                                || !Printer.tryAcquirePlacementPacket()) return false;
                        // INTERACT has no block sequence. The next click depends on the entity tracker.
                        if (mc.interactionManager.interactEntity(player, step.frame, Hand.MAIN_HAND).isAccepted())
                            player.swingHand(Hand.MAIN_HAND);
                    }
                    pending.put(target, use);
                    return true;
                }
            };
        }
        return null;
    }

    private static final class Pending {
        final Step step;
        final int slot;
        final int countBefore;
        boolean debited;
        int waitTicks = TRACKING_WAIT_TICKS;
        ClientStatusC2SPacket fence;
        boolean handled;

        Pending(Step step, ClientPlayerEntity player) {
            this.step = step;
            slot = step.kind == Kind.TURN || player.getAbilities().creativeMode ? -1 : player.getInventory().getSelectedSlot();
            countBefore = player.getMainHandStack().getCount();
        }

        boolean reserves(int hotbarSlot) {
            return !debited && slot >= 0 && slot == hotbarSlot;
        }

        boolean needsFence() {
            return !debited && waitTicks == 0 && !handled && fence == null;
        }

        boolean finished(ClientWorld world, FramePlacement.Target target) {
            // A spawn, removal or replacement always needs a fresh plan.
            if (!world.isChunkLoaded(target.pos()) || FramePlacement.find(world, target) != step.frame) return true;
            if (step.kind == Kind.TURN && (step.frame.getRotation() != step.rotation
                    || !ItemStack.areItemsAndComponentsEqual(step.frame.getHeldItemStack(), step.item))) return true;
            // INTERACT does not predict consumption. Keep the slot reserved if the entity
            // updates first, or a second frame could spend the same last item.
            if (step.kind == Kind.INSERT && (slot < 0 || debited) && !step.frame.getHeldItemStack().isEmpty()) return true;
            // The server spent the item. A late spawn or metadata update must never cause a second use.
            if (debited) return false;
            if (waitTicks > 0) waitTicks--;
            return handled && waitTicks == 0;
        }
    }

    boolean reserves(int hotbarSlot) {
        for (Pending use : pending.values()) if (use.reserves(hotbarSlot)) return true;
        return false;
    }

    void observeHotbarContent(int hotbarSlot, ItemStack content) {
        for (Pending use : pending.values()) {
            if (!use.reserves(hotbarSlot)) continue;
            if (content.isEmpty() || (ItemStack.areItemsAndComponentsEqual(content, use.step.item)
                    && content.getCount() < use.countBefore)) use.debited = true;
        }
    }

    void tick(@Nullable ClientWorld world) {
        if (world != null) pending.entrySet().removeIf(entry -> entry.getValue().finished(world, entry.getKey()));
    }

    boolean needsFence() {
        return pending.values().stream().anyMatch(Pending::needsFence);
    }

    void attachFence(ClientStatusC2SPacket request) {
        for (Pending use : pending.values()) if (use.needsFence()) use.fence = request;
    }

    void onFence(ClientStatusC2SPacket reply) {
        for (Pending use : pending.values()) {
            if (use.fence != reply) continue;
            // Allow one more tracker interval after the server processed this interaction.
            use.handled = true;
            use.waitTicks = TRACKING_WAIT_TICKS;
        }
    }

    void reset() {
        cursor = 0;
        pending.clear();
    }
}
