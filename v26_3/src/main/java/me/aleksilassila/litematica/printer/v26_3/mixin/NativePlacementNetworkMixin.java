package me.aleksilassila.litematica.printer.v26_3.mixin;

import me.aleksilassila.litematica.printer.v26_3.LitematicaMixinMod;
import me.aleksilassila.litematica.printer.v26_3.Printer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.game.ClientboundAwardStatsPacket;
import net.minecraft.network.protocol.game.ClientboundBlockChangedAckPacket;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundContainerSetContentPacket;
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundSetPlayerInventoryPacket;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import me.aleksilassila.litematica.printer.v26_3.InventoryFenceOrder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Vanilla has already switched to the client thread at these method tails. */
@Mixin(ClientPacketListener.class)
public class NativePlacementNetworkMixin implements InventoryFenceOrder.Access {
    @Unique private InventoryFenceOrder printer$inventoryFenceOrder;

    @Override
    public synchronized InventoryFenceOrder printer$getInventoryFenceOrder() {
        if (printer$inventoryFenceOrder == null) printer$inventoryFenceOrder = new InventoryFenceOrder();
        return printer$inventoryFenceOrder;
    }

    @Unique
    private LocalPlayer printer$inventoryPlayer() {
        Minecraft client = Minecraft.getInstance();
        return client != null && client.getConnection() == (Object) this ? client.player : null;
    }

    @Inject(method = "handleContainerSetSlot", at = @At("TAIL"))
    private void printer$inventorySlot(ClientboundContainerSetSlotPacket packet, CallbackInfo ci) {
        LocalPlayer player = printer$inventoryPlayer();
        int slot = packet.getSlot() - InventoryMenu.USE_ROW_SLOT_START;
        if (player != null && packet.getContainerId() == 0 && Inventory.isHotbarSlot(slot)) {
            Printer.observeHotbarContent(slot, player.getInventory().getItem(slot));
        }
        if (Printer.inventoryManager.tracksConnection((ClientPacketListener) (Object) this)) {
            Printer.inventoryManager.onAuthoritativeSlot(packet.getContainerId(), packet.getStateId(), packet.getSlot());
        }
    }

    @Inject(method = "handleContainerContent", at = @At("TAIL"))
    private void printer$fullInventory(ClientboundContainerSetContentPacket packet, CallbackInfo ci) {
        LocalPlayer player = printer$inventoryPlayer();
        if (player != null && packet.containerId() == 0 && packet.items().size() == player.inventoryMenu.slots.size()) {
            for (int slot = 0; slot < 9; slot++) Printer.observeHotbarContent(slot, player.getInventory().getItem(slot));
        }
        if (Printer.inventoryManager.tracksConnection((ClientPacketListener) (Object) this)) {
            Printer.inventoryManager.onAuthoritativeInventory(packet.containerId(), packet.stateId(), packet.items().size());
        }
    }

    @Inject(method = "handleAwardStats", at = @At("TAIL"))
    private void printer$inventoryReadbackFence(ClientboundAwardStatsPacket packet, CallbackInfo ci) {
        Printer.inventoryManager.onInventoryReadbackBarrier((ClientPacketListener) (Object) this);
    }

    @Inject(method = "handleSetPlayerInventory", at = @At("TAIL"))
    private void printer$directInventorySlot(ClientboundSetPlayerInventoryPacket packet, CallbackInfo ci) {
        LocalPlayer player = printer$inventoryPlayer();
        if (player != null && Inventory.isHotbarSlot(packet.slot())) {
            Printer.observeHotbarContent(packet.slot(), player.getInventory().getItem(packet.slot()));
        }
    }

    @Inject(method = "handleBlockUpdate", at = @At("TAIL"))
    private void printer$blockUpdate(ClientboundBlockUpdatePacket packet, CallbackInfo ci) {
        if (printer$tracksPlacementWorld()) Printer.confirmNativePlacement(packet.getPos(), packet.getBlockState());
    }

    @Unique
    private boolean printer$tracksPlacementWorld() {
        var network = (ClientPacketListener) (Object) this;
        return Minecraft.getInstance().getConnection() == network && Printer.tracksPlacementWorld(network.getLevel());
    }

    @Inject(method = "handleBlockChangedAck", at = @At("TAIL"))
    private void printer$acknowledgeBlockActions(ClientboundBlockChangedAckPacket packet, CallbackInfo ci) {
        if (printer$tracksPlacementWorld()) Printer.acknowledgeBlockActions(packet.sequence());
    }

    @Inject(method = "handleChunkBlocksUpdate", at = @At("TAIL"))
    private void printer$chunkDelta(ClientboundSectionBlocksUpdatePacket packet, CallbackInfo ci) {
        if (printer$tracksPlacementWorld()) packet.runUpdates(Printer::confirmNativePlacement);
    }

    @Inject(method = "handleLevelChunkWithLight", at = @At("TAIL"))
    private void printer$fullChunk(ClientboundLevelChunkWithLightPacket packet, CallbackInfo ci) {
        if (!printer$tracksPlacementWorld()) return;
        var world = ((ClientPacketListener) (Object) this).getLevel();
        var chunk = world.getChunkSource().getChunk(packet.x(), packet.z(), ChunkStatus.FULL, false);
        if (chunk != null) Printer.confirmPlacementChunk(packet.x(), packet.z(), chunk);
    }

    @Inject(method = "handleMovePlayer", at = @At("TAIL"))
    private void printer$correction(ClientboundPlayerPositionPacket packet, CallbackInfo ci) {
        if (LitematicaMixinMod.printer != null) LitematicaMixinMod.printer.onServerCorrection();
    }
}
