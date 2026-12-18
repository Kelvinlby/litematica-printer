package me.aleksilassila.litematica.printer.v26_3;

import net.minecraft.world.level.block.AbstractCauldronBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CandleCakeBlock;
import net.minecraft.world.level.block.CaveVinesPlantBlock;
import net.minecraft.world.level.block.FarmlandBlock;
import net.minecraft.world.level.block.FlowerPotBlock;
import net.minecraft.world.level.block.state.BlockState;

/** The ordinary block item needed before a separate transformation or interaction. */
public final class PlacementStages {
    private PlacementStages() {}

    /** Only use this seed when the target cell is still replaceable. */
    public static BlockState initialTarget(BlockState desired) {
        if (desired.getBlock() instanceof FarmlandBlock) return Blocks.DIRT.defaultBlockState();
        if (desired.getBlock() instanceof FlowerPotBlock && !desired.is(Blocks.FLOWER_POT)) {
            return Blocks.FLOWER_POT.defaultBlockState();
        }
        if (desired.getBlock() instanceof AbstractCauldronBlock && !desired.is(Blocks.CAULDRON)) {
            return Blocks.CAULDRON.defaultBlockState();
        }
        if (desired.getBlock() instanceof CandleCakeBlock) return Blocks.CAKE.defaultBlockState();
        if (desired.getBlock() instanceof CaveVinesPlantBlock) return Blocks.CAVE_VINES.withPropertiesOf(desired);
        return desired;
    }
}
