package me.aleksilassila.litematica.printer.v26_3;

import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;

/** One counter pair per play connection. The Netty writer and the client thread may differ. */
public final class InventoryFenceOrder {
    public interface Access {
        InventoryFenceOrder printer$getInventoryFenceOrder();
    }

    private long requests;
    private long replies;
    private long ownedRequest;
    private ServerboundClientCommandPacket ownedPacket;
    private long placementRequest;
    private ServerboundClientCommandPacket placementPacket;

    public static InventoryFenceOrder get(ClientPacketListener handler) {
        return ((Access) handler).printer$getInventoryFenceOrder();
    }

    synchronized ServerboundClientCommandPacket expect() {
        ownedRequest = 0;
        ownedPacket = new ServerboundClientCommandPacket(ServerboundClientCommandPacket.Action.REQUEST_STATS);
        return ownedPacket;
    }

    synchronized ServerboundClientCommandPacket expectPlacement() {
        placementRequest = 0;
        placementPacket = new ServerboundClientCommandPacket(ServerboundClientCommandPacket.Action.REQUEST_STATS);
        return placementPacket;
    }

    /** Called in wire order for every REQUEST_STATS, including the statistics screen's requests. */
    public synchronized void sent(ServerboundClientCommandPacket packet) {
        requests++;
        if (ownedPacket == packet) ownedRequest = requests;
        if (placementPacket == packet) placementRequest = requests;
    }

    synchronized ServerboundClientCommandPacket received() {
        if (replies >= requests) return null;
        replies++;
        if (replies == placementRequest) {
            ServerboundClientCommandPacket packet = placementPacket;
            placementPacket = null;
            placementRequest = 0;
            return packet;
        }
        if (replies != ownedRequest) return null;
        ServerboundClientCommandPacket packet = ownedPacket;
        ownedPacket = null;
        ownedRequest = 0;
        return packet;
    }
}
