package me.aleksilassila.litematica.printer.v26_3;

import net.minecraft.SharedConstants;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponentInitializers;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.server.Bootstrap;

/**
 * Headless Minecraft 26.x setup. Since 26.1, default item components are bound
 * after registries load, so a bare {@link Bootstrap} leaves {@code new ItemStack}
 * unusable. Bind them from the vanilla registries the way the game does.
 */
final class TestBootstrap {
    private static boolean done;

    private TestBootstrap() {}

    static synchronized void run() {
        if (done) return;
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        HolderLookup.Provider registries = VanillaRegistries.createWorldLookup();
        BuiltInRegistries.DATA_COMPONENT_INITIALIZERS.build(registries)
                .forEach(DataComponentInitializers.PendingComponents::apply);
        done = true;
    }
}
