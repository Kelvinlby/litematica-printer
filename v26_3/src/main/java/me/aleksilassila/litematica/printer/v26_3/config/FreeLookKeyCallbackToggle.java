package me.aleksilassila.litematica.printer.v26_3.config;

import fi.dy.masa.malilib.config.options.ConfigBoolean;
import fi.dy.masa.malilib.hotkeys.IKeybind;
import fi.dy.masa.malilib.hotkeys.KeyAction;
import fi.dy.masa.malilib.hotkeys.KeyCallbackToggleBooleanConfigWithMessage;
import me.aleksilassila.litematica.printer.v26_3.LitematicaMixinMod;
import net.minecraft.client.Minecraft;

public class FreeLookKeyCallbackToggle extends KeyCallbackToggleBooleanConfigWithMessage {
    Minecraft mc = Minecraft.getInstance();
    public FreeLookKeyCallbackToggle(ConfigBoolean config) {
        super(config);
    }

    @Override
    public boolean onKeyAction(KeyAction action, IKeybind key) {
        super.onKeyAction(action, key);

        if (!config.getBooleanValue() && mc.player != null) {
            LitematicaMixinMod.movementHandler.onDisable(mc.player);
        }

        return true;
    }
}
