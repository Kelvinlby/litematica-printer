package me.aleksilassila.litematica.printer.v1_21_11;

import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.NbtComponent;
import net.minecraft.item.ItemStack;

/** Match display contents without changing the inventory stack used for selection and confirmation. */
final class FrameItems {
    private static final String ORIGINAL_HASHES = "VV|Protocol1_21_9To1_21_11|original_hashes";

    private FrameItems() {}

    static ItemStack material(ClientPlayerEntity player, ItemStack wanted) {
        // Use the actual stack, including any translation data, for the normal inventory path.
        for (ItemStack stack : player.getInventory().main) {
            if (matches(stack, wanted)) return stack.copyWithCount(1);
        }
        // The inventory manager also handles creative selection and unavailable items.
        return wanted.copyWithCount(1);
    }

    static boolean matches(ItemStack first, ItemStack second) {
        if (ItemStack.areItemsAndComponentsEqual(first, second)) return true;
        if (!first.isOf(second.getItem())) return false;
        return ItemStack.areItemsAndComponentsEqual(withoutHashes(first), withoutHashes(second));
    }

    private static ItemStack withoutHashes(ItemStack stack) {
        var data = stack.get(DataComponentTypes.CUSTOM_DATA);
        if (data == null) return stack;
        var tag = data.copyNbt();
        if (tag.getCompound(ORIGINAL_HASHES).isEmpty()) return stack;
        // ViaVersion 5.7.2 adds these to e.g. filled maps on the 1.21.4 -> 1.21.11 route.
        // Keep map IDs, names, other components and all unrelated custom data intact.
        tag.remove(ORIGINAL_HASHES);
        if (tag.getBoolean("VV|custom_data", false)) tag.remove("VV|custom_data");
        ItemStack copy = stack.copyWithCount(1);
        NbtComponent.set(DataComponentTypes.CUSTOM_DATA, copy, tag);
        return copy;
    }
}
