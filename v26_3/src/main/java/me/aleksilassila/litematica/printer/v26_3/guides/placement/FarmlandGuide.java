package me.aleksilassila.litematica.printer.v26_3.guides.placement;

import me.aleksilassila.litematica.printer.v26_3.SchematicBlockState;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.NotNull;

import java.util.Arrays;
import java.util.List;

public class FarmlandGuide extends GeneralPlacementGuide {
    public static final Block[] TILLABLE_BLOCKS = new Block[]{
            Blocks.DIRT,
            Blocks.GRASS_BLOCK,
            Blocks.COARSE_DIRT,
            Blocks.ROOTED_DIRT,
            Blocks.DIRT_PATH,
    };

    public FarmlandGuide(SchematicBlockState state) {
        super(state);
    }

    @Override
    protected @NotNull List<ItemStack> getRequiredItems() {
        return Arrays.stream(TILLABLE_BLOCKS).map(b -> getBlockItem(b.defaultBlockState())).toList();
    }

    @Override
    protected BlockState getPlacementTarget(LocalPlayer player) {
        // Keep the legacy choice of available tillable material, then let the
        // tilling guide transform that server-confirmed block on a later tick.
        return getRequiredItemAsBlock(player).orElse(Blocks.DIRT).defaultBlockState();
    }
}
