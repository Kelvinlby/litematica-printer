package me.aleksilassila.litematica.printer.v26_3.implementation;

import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.phys.BlockHitResult;

/**
 * Placement context whose look direction is supplied by the printer solver.
 * It lets us evaluate a block's vanilla placement state without changing the
 * local camera or relying on the user's crosshair.
 */
public final class NativePlacementContext extends BlockPlaceContext {
    private final float yaw;
    private final float pitch;
    private final Direction[] lookDirections;

    public NativePlacementContext(Player player, InteractionHand hand, ItemStack stack, BlockHitResult hit,
                                  float yaw, float pitch) {
        super(player, hand, stack, hit);
        this.yaw = yaw;
        this.pitch = pitch;
        this.lookDirections = orderedDirections(yaw, pitch);
        // ItemPlacementContext's constructor may call BlockState.canReplace
        // before the simulated look fields are initialized (e.g. layering a
        // slab). Re-evaluate replacement after initializing this context.
        this.replaceClicked = true;
        this.replaceClicked = getLevel().getBlockState(hit.getBlockPos()).canBeReplaced(this);
    }

    @Override
    public Direction getNearestLookingDirection() {
        return lookDirections == null ? super.getNearestLookingDirection() : lookDirections[0];
    }

    @Override
    public Direction getNearestLookingVerticalDirection() {
        return lookDirections == null ? super.getNearestLookingVerticalDirection() : pitch < 0.0F ? Direction.UP : Direction.DOWN;
    }

    @Override
    public Direction getHorizontalDirection() {
        return lookDirections == null ? super.getHorizontalDirection() : Direction.fromYRot(yaw);
    }

    @Override
    public float getRotation() {
        // Signs, skulls and banners read this scalar rather than a Direction.
        return lookDirections == null ? super.getRotation() : yaw;
    }

    /**
     * ItemPlacementContext uses this order for stairs, observers, pistons and
     * other blocks whose placement depends on the nearest look direction.
     * The old port only overrode the single-direction accessors, so its local
     * simulation could disagree with vanilla even when yaw/pitch looked right.
     */
    @Override
    public Direction[] getNearestLookingDirections() {
        if (lookDirections == null) return super.getNearestLookingDirections();
        Direction[] directions = lookDirections.clone();

        if (!replacingClickedOnBlock()) {
            Direction opposite = getClickedFace().getOpposite();
            int index = 0;
            while (index < directions.length && directions[index] != opposite) index++;
            if (index > 0 && index < directions.length) {
                System.arraycopy(directions, 0, directions, 1, index);
                directions[0] = opposite;
            }
        }
        return directions;
    }

    private static Direction[] orderedDirections(float yaw, float pitch) {
        // Direction.orderedByNearest (same in 1.21.11 and 26.3), using the simulated
        // angles. A general dot-product sort differs at axis ties; vanilla's
        // tie order matters for wall attachments with multiple supports.
        float pitchRadians = pitch * 0.017453292F;
        float yawRadians = -yaw * 0.017453292F;
        float sinPitch = Mth.sin(pitchRadians);
        float cosPitch = Mth.cos(pitchRadians);
        float sinYaw = Mth.sin(yawRadians);
        float cosYaw = Mth.cos(yawRadians);
        boolean east = sinYaw > 0.0F;
        boolean up = sinPitch < 0.0F;
        boolean south = cosYaw > 0.0F;
        float absX = east ? sinYaw : -sinYaw;
        float absY = up ? -sinPitch : sinPitch;
        float absZ = south ? cosYaw : -cosYaw;
        float horizontalX = absX * cosPitch;
        float horizontalZ = absZ * cosPitch;
        Direction x = east ? Direction.EAST : Direction.WEST;
        Direction y = up ? Direction.UP : Direction.DOWN;
        Direction z = south ? Direction.SOUTH : Direction.NORTH;
        if (absX > absZ) {
            if (absY > horizontalX) return directions(y, x, z);
            if (horizontalZ > absY) return directions(x, z, y);
            return directions(x, y, z);
        }
        if (absY > horizontalZ) return directions(y, z, x);
        if (horizontalX > absY) return directions(z, x, y);
        return directions(z, y, x);
    }

    private static Direction[] directions(Direction first, Direction second, Direction third) {
        return new Direction[]{first, second, third, third.getOpposite(), second.getOpposite(), first.getOpposite()};
    }

    public float getSimulatedYaw() {
        return yaw;
    }

    public float getSimulatedPitch() {
        return pitch;
    }
}
