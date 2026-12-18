package me.aleksilassila.litematica.printer.v26_3;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

/** Match display contents without changing the inventory stack used for selection and confirmation. */
final class FrameItems {
    private static final String ORIGINAL_HASHES = "VV|Protocol1_21_9To1_21_11|original_hashes";

    private FrameItems() {}

    static ItemStack material(LocalPlayer player, ItemStack wanted) {
        // Use the actual stack, including any translation data, for the normal inventory path.
        for (ItemStack stack : player.getInventory().items) {
            if (matches(stack, wanted)) return stack.copyWithCount(1);
        }
        // The inventory manager also handles creative selection and unavailable items.
        return wanted.copyWithCount(1);
    }

    static boolean matches(ItemStack first, ItemStack second) {
        if (ItemStack.isSameItemSameComponents(first, second)) return true;
        if (!first.is(second.getItem())) return false;
        return ItemStack.isSameItemSameComponents(withoutHashes(first), withoutHashes(second));
    }

    private static ItemStack withoutHashes(ItemStack stack) {
        var data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) return stack;
        var tag = data.copyTag();
        if (tag.getCompound(ORIGINAL_HASHES).isEmpty()) return stack;
        // ViaVersion 5.7.2 adds these to e.g. filled maps on the 1.21.4 -> 1.21.11 route.
        // Keep map IDs, names, other components and all unrelated custom data intact.
        tag.remove(ORIGINAL_HASHES);
        if (tag.getBooleanOr("VV|custom_data", false)) tag.remove("VV|custom_data");
        ItemStack copy = stack.copyWithCount(1);
        CustomData.set(DataComponents.CUSTOM_DATA, copy, tag);
        return copy;
    }
}
