package me.aleksilassila.litematica.printer.v26_3.mixin;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(KeyMapping.class)
public interface MixinAccessorKeyBinding {
    @Accessor("key")
    InputConstants.Key getBoundKey();
}
