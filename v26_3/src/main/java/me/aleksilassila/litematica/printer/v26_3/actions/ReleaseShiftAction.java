package me.aleksilassila.litematica.printer.v26_3.actions;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.game.ServerboundPlayerInputPacket;
import net.minecraft.world.entity.player.Input;

public class ReleaseShiftAction extends Action {
    @Override
    public boolean send(Minecraft client, LocalPlayer player) {
        player.input.keyPresses = new Input(player.input.keyPresses.forward(),
                player.input.keyPresses.backward(), player.input.keyPresses.left(), player.input.keyPresses.right(),
                player.input.keyPresses.jump(), client.options.keyShift.isDown(), player.input.keyPresses.sprint());
        // Since 1.21.11 sneak is carried by ServerboundPlayerInputPacket; the old
        // RELEASE_SHIFT_KEY ClientCommand mode no longer exists.
        player.connection.send(new ServerboundPlayerInputPacket(player.input.keyPresses));
        return true;
    }
}
