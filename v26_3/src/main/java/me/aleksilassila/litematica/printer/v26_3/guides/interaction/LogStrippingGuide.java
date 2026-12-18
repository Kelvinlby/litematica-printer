package me.aleksilassila.litematica.printer.v26_3.guides.interaction;

import me.aleksilassila.litematica.printer.v26_3.LitematicaMixinMod;
import me.aleksilassila.litematica.printer.v26_3.Printer;
import me.aleksilassila.litematica.printer.v26_3.SchematicBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.component.BlockTransformers;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.jetbrains.annotations.NotNull;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class LogStrippingGuide extends InteractionGuide {
    private static final String STRIPPED_PREFIX = "stripped_";
    private static Map<Block, Block> strippedBlocks;

    /**
     * Unstripped block to stripped block. Minecraft 26.x moved axe stripping into
     * data-driven block transformers, so the pairs come from the registry
     * names instead: every vanilla axe-strippable block has a matching
     * {@code stripped_} block (logs, woods, stems, hyphae and bamboo blocks).
     */
    static Map<Block, Block> strippedBlocks() {
        if (strippedBlocks == null) {
            Map<Block, Block> map = new HashMap<>();
            for (Block stripped : BuiltInRegistries.BLOCK) {
                Identifier id = BuiltInRegistries.BLOCK.getKey(stripped);
                if (!id.getPath().startsWith(STRIPPED_PREFIX)) continue;
                Identifier sourceId = Identifier.fromNamespaceAndPath(id.getNamespace(),
                        id.getPath().substring(STRIPPED_PREFIX.length()));
                if (!BuiltInRegistries.BLOCK.containsKey(sourceId)) continue;
                map.put(BuiltInRegistries.BLOCK.getValue(sourceId), stripped);
            }
            strippedBlocks = Map.copyOf(map);
        }
        return strippedBlocks;
    }

    /** Whether the stack strips logs, like the former AxeItem. */
    static boolean isAxe(ItemStack stack) {
        var transformer = stack.get(DataComponents.BLOCK_TRANSFORMER);
        return transformer != null && transformer.is(BlockTransformers.AXE);
    }

    public LogStrippingGuide(SchematicBlockState state) {
        super(state);
    }

    /** Prefer the finished block. When it is missing, place the matching unstripped block on its final axis. */
    public static BlockState placementTarget(LocalPlayer player, BlockState desired) {
        if (!LitematicaMixinMod.STRIP_LOGS.getBooleanValue() || !desired.hasProperty(BlockStateProperties.AXIS)
                || !strippedBlocks().containsValue(desired.getBlock())
                || Printer.inventoryManager.hasMaterial(new ItemStack(desired.getBlock()))
                || availableAxe(player).isEmpty()) return desired;
        for (var entry : strippedBlocks().entrySet()) {
            if (entry.getValue() == desired.getBlock() && Printer.inventoryManager.hasMaterial(new ItemStack(entry.getKey()))) {
                return entry.getKey().withPropertiesOf(desired);
            }
        }
        return desired;
    }

    private static ItemStack availableAxe(LocalPlayer player) {
        // Vanilla gives a blocking offhand priority over a main-hand axe unless the player sneaks.
        if (player.getOffhandItem().has(net.minecraft.core.component.DataComponents.BLOCKS_ATTACKS) && !player.isSecondaryUseActive()) return ItemStack.EMPTY;
        for (ItemStack stack : player.getInventory().items) {
            if (isAxe(stack) && Printer.inventoryManager.hasMaterial(stack)) return stack;
        }
        return player.getAbilities().instabuild ? Items.DIAMOND_AXE.getDefaultInstance() : ItemStack.EMPTY;
    }

    @Override
    public boolean canExecute(LocalPlayer player) {
        return LitematicaMixinMod.STRIP_LOGS.getBooleanValue()
                && strippedBlocks().get(currentState.getBlock()) == targetState.getBlock()
                && statesEqual(targetState.getBlock().withPropertiesOf(currentState), targetState)
                && playerHasRightItem(player);
    }

    @Override
    protected boolean requiresShiftRelease() {
        return false;
    }

    @Override
    protected @NotNull List<ItemStack> getRequiredItems() {
        ItemStack axe = availableAxe(Minecraft.getInstance().player);
        return axe.isEmpty() ? List.of() : List.of(axe);
    }
}
