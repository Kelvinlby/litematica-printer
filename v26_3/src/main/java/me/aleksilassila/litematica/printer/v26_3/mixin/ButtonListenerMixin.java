package me.aleksilassila.litematica.printer.v26_3.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import fi.dy.masa.litematica.schematic.LitematicaSchematic;
import fi.dy.masa.malilib.gui.Message;
import fi.dy.masa.malilib.gui.button.ButtonBase;
import fi.dy.masa.malilib.gui.widgets.WidgetFileBrowserBase;
import fi.dy.masa.malilib.util.InfoUtils;
import me.aleksilassila.litematica.printer.v26_3.SchematicConverter;
import me.aleksilassila.litematica.printer.v26_3.config.PrinterConfig;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * @author IceTank
 * @since 17.12.2024
 */
@Mixin(targets = "fi.dy.masa.litematica.gui.GuiSchematicLoad$ButtonListener", remap = false)
public class ButtonListenerMixin {

    // Replace the local before it is pushed as addSchematic's argument.
    @Inject(method = "actionPerformedWithButton",
            at = @At(
                    target = "Lfi/dy/masa/litematica/data/SchematicHolder;getInstance()Lfi/dy/masa/litematica/data/SchematicHolder;",
                    value = "INVOKE", shift = At.Shift.BEFORE)
    )
    private void onActionPerformedWithButton(ButtonBase button, int mouseButton, CallbackInfo ci,
                                             @Local LocalBooleanRef warnType, @Local LocalRef<LitematicaSchematic> schematic,
                                             @Local WidgetFileBrowserBase.DirectoryEntry entry) {
        if (!warnType.get() || !PrinterConfig.AUTO_CONVERT_SCHEMATIC_TO_LITEMATIC_ON_LOAD.getBooleanValue()) {
            return;
        }
        LitematicaSchematic newSchem = SchematicConverter.convertAndReturn(
                schematic.get(), entry.getDirectory(), entry.getName());
        if (newSchem == null) {
            // Keep the successfully imported schematic and the loader's
            // non-Litematica warning when saving or reloading fails.
            return;
        }
        warnType.set(false);
        schematic.set(newSchem);
        InfoUtils.showGuiOrInGameMessage(Message.MessageType.INFO, 15000, "Auto converted schematic to litematic format");
    }
}
