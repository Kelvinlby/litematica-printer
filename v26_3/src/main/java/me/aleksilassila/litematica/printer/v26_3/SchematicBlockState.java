package me.aleksilassila.litematica.printer.v26_3;

import fi.dy.masa.litematica.world.WorldSchematic;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

public class SchematicBlockState {
    public final Level world;
    public final WorldSchematic schematic;

    public final BlockPos blockPos;

    public final BlockState targetState;
    public final BlockState currentState;

    public SchematicBlockState(Level world, WorldSchematic schematic, BlockPos blockPos) {
        this(world, schematic, blockPos, schematic.getBlockState(blockPos));
    }

    private SchematicBlockState(Level world, WorldSchematic schematic, BlockPos blockPos, BlockState target) {
        this.world = world;
        this.schematic = schematic;

        this.blockPos = blockPos;

        this.targetState = target;
        this.currentState = world.getBlockState(blockPos);
    }

    public SchematicBlockState withTarget(BlockState target) {
        return target == targetState ? this : new SchematicBlockState(world, schematic, blockPos, target);
    }

    public SchematicBlockState offset(Direction direction) {
        return new SchematicBlockState(world, schematic, blockPos.relative(direction));
    }

    @Override
    public String toString() {
        return "SchematicBlockState{" +
                "world=" + world +
                ", schematic=" + schematic +
                ", blockPos=" + blockPos +
                ", targetState=" + targetState +
                ", currentState=" + currentState +
                '}';
    }
}
