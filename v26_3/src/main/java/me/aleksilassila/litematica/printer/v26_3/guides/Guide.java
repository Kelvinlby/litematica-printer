package me.aleksilassila.litematica.printer.v26_3.guides;

import me.aleksilassila.litematica.printer.v26_3.SchematicBlockState;
import me.aleksilassila.litematica.printer.v26_3.actions.Action;
import me.aleksilassila.litematica.printer.v26_3.config.PrinterConfig;
import me.aleksilassila.litematica.printer.v26_3.guides.placement.PropertySpecificGuesserGuide;
import me.aleksilassila.litematica.printer.v26_3.implementation.BlockHelperImpl;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.CoralPlantBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.Property;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Optional;

abstract public class Guide extends BlockHelperImpl {
    protected final SchematicBlockState state;
    protected final BlockState currentState;
    protected final BlockState targetState;

    public Guide(SchematicBlockState state) {
        this.state = state;

        this.currentState = state.currentState;
        this.targetState = state.targetState;
    }

    protected boolean playerHasRightItem(LocalPlayer player) {
        return getRequiredItemStackSlot(player) != -1;
    }

    public int getSlotWithItem(LocalPlayer player, ItemStack itemStack) {
        Inventory inventory = player.getInventory();

        for (int i = 0; i < inventory.items.size(); ++i) {
            if (itemStack.isEmpty() && inventory.items.get(i).isEmpty()) return i;
            if (!inventory.items.get(i).isEmpty() && ItemStack.isSameItem(inventory.items.get(i), itemStack)) {
                return i;
            }
        }

        return -1;
    }

    protected int getRequiredItemStackSlot(LocalPlayer player) {
        // An explicit EMPTY requirement means an empty main hand; an empty
        // requirements result means the required material is unavailable.
        List<ItemStack> availableItems = getRequiredItem(player);
        if (availableItems.isEmpty()) return -1;
        ItemStack requiredItem = availableItems.getFirst();
        if (!requiredItem.isEmpty() && player.getAbilities().instabuild) {
            return player.getInventory().selected;
        }

        return getSlotWithItem(player, requiredItem);
    }

    public boolean canExecute(LocalPlayer player) {
        if (!playerHasRightItem(player)) return false;

        BlockState targetState = state.targetState;
        BlockState currentState = state.currentState;

        return !statesEqual(targetState, currentState);
    }

    abstract public @NotNull List<Action> execute(LocalPlayer player);

    abstract protected @NotNull List<ItemStack> getRequiredItems();

    @Nullable
    public ItemStack requiredMaterial(LocalPlayer player) {
        List<ItemStack> materials = getRequiredItem(player);
        return materials.isEmpty() ? null : materials.getFirst();
    }

    /**
     * Returns the first required item that player has access to,
     * or empty if the items are inaccessible.
     */
    protected List<ItemStack> getRequiredItem(LocalPlayer player) {
        List<ItemStack> requiredItems = getRequiredItems();

        for (ItemStack requiredItem : requiredItems) {
            if (player.getAbilities().instabuild) return List.of(requiredItem);

            int slot = getSlotWithItem(player, requiredItem);
            if (slot > -1)
                return List.of(player.getInventory().getItem(slot).copyWithCount(1));
        }

        return List.of();
    }

    protected boolean statesEqualIgnoreProperties(BlockState state1, BlockState state2, Property<?>... propertiesToIgnore) {
        if (state1.getBlock() != state2.getBlock()) return false;

        loop:
        for (Property<?> property : state1.getProperties()) {
            // Place the dry block first; the separate bucket guide fills it after it exists in the world.
            if (property == BlockStateProperties.WATERLOGGED && !(state1.getBlock() instanceof CoralPlantBlock)
                    && (!PrinterConfig.WATERLOGGING.getBooleanValue()
                    || targetState.getOptionalValue(BlockStateProperties.WATERLOGGED).orElse(false))) continue;

            for (Property<?> ignoredProperty : propertiesToIgnore) {
                if (property == ignoredProperty) continue loop;
            }

            try {
                if (state1.getValue(property) != state2.getValue(property)) {
                    return false;
                }
            } catch (Exception e) {
                return false;
            }
        }

        return true;
    }

    protected static <T extends Comparable<T>> Optional<T> getProperty(BlockState blockState, Property<T> property) {
        if (blockState.hasProperty(property)) {
            return Optional.of(blockState.getValue(property));
        }
        return Optional.empty();
    }

    /**
     * Returns true if the two states are equal, ignoring properties that are not relevant
     */
    protected boolean statesEqual(BlockState state1, BlockState state2) {
        // Always ignore redstone-volatile properties that can differ transiently in-world
        // to avoid blocking placement under redstone power.
        Property<?>[] redstoneVolatile = new Property<?>[] {
                BlockStateProperties.POWERED, // many blocks (buttons, rails, etc.)
                BlockStateProperties.TRIGGERED, // dispensers/dropper
                BlockStateProperties.ENABLED // hoppers
        };

        if (PrinterConfig.PRINTER_IGNORE_ROTATION.getBooleanValue()) {
            // Merge rotation ignore with redstone-volatile ignores
            Property<?>[] merged = new Property<?>[PropertySpecificGuesserGuide.rotationProperties.length + redstoneVolatile.length];
            System.arraycopy(PropertySpecificGuesserGuide.rotationProperties, 0, merged, 0, PropertySpecificGuesserGuide.rotationProperties.length);
            System.arraycopy(redstoneVolatile, 0, merged, PropertySpecificGuesserGuide.rotationProperties.length, redstoneVolatile.length);
            return statesEqualIgnoreProperties(state1, state2, merged);
        } else {
            return statesEqualIgnoreProperties(state1, state2, redstoneVolatile);
        }
    }

    public boolean skipOtherGuides() {
        return false;
    }
}
