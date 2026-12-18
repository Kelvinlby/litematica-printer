package me.aleksilassila.litematica.printer.v26_3.implementation;

import me.aleksilassila.litematica.printer.v26_3.BlockHelper;
import me.aleksilassila.litematica.printer.v26_3.TorchPlacement;
import me.aleksilassila.litematica.printer.v26_3.config.PrinterConfig;
import me.aleksilassila.litematica.printer.v26_3.mixin.MixinAccessorClientPlayerEntity;
import net.minecraft.world.phys.Vec3;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.FireBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

public class PrinterPlacementContext extends BlockPlaceContext {
    public final @Nullable Direction lookDirection;
    public final boolean shouldSneak;
    public final BlockHitResult hitResult;
    public final int requiredItemSlot;
    public boolean canStealth = false;
    public boolean isRaytrace = false;
    public boolean isAirPlace = false;
    private @Nullable BlockState requiredTorchState;

    public PrinterPlacementContext(Player player, BlockHitResult hitResult, ItemStack requiredItem, int requiredItemSlot) {
        this(player, hitResult, requiredItem, requiredItemSlot, null, false);
    }

    public PrinterPlacementContext(Player player, BlockHitResult hitResult, ItemStack requiredItem, int requiredItemSlot, @Nullable Direction lookDirection, boolean requiresSneaking) {
        super(player, InteractionHand.MAIN_HAND, requiredItem, hitResult);

        this.lookDirection = lookDirection;
        this.shouldSneak = requiresSneaking;
        this.hitResult = hitResult;
        this.requiredItemSlot = requiredItemSlot;
    }

    @Override
    public Direction getNearestLookingDirection() {
        return lookDirection == null ? super.getNearestLookingDirection() : lookDirection;
    }

    @Override
    public Direction getNearestLookingVerticalDirection() {
        if (lookDirection != null && lookDirection.getOpposite() == super.getNearestLookingVerticalDirection())
            return lookDirection;
        return super.getNearestLookingVerticalDirection();
    }

    @Override
    public Direction getHorizontalDirection() {
        if (lookDirection == null || !lookDirection.getAxis().isHorizontal()) return super.getHorizontalDirection();

        return lookDirection;
    }

    @Override
    public boolean canPlace() {
        if (!super.canPlace() || !BlockHelper.canReplaceFluid(getLevel().getBlockState(getClickedPos()))) {
            return false;
        }
        if (!isAirPlace) return true;
        BlockState currentState = this.getLevel().getBlockState(hitResult.getBlockPos());
        if (this.getPlayer().getEyePosition().distanceTo(Vec3.atCenterOf(hitResult.getBlockPos())) > PrinterConfig.PRINTER_AIRPLACE_RANGE.getDoubleValue()) {
            return false;
        }
        return currentState.canBeReplaced() || currentState.getBlock() instanceof FireBlock;
    }

    /** Rebuild the wire context: supports can change and some BlockItems redirect the destination. */
    public boolean canSendPlacement(Player player, InteractionHand hand, BlockHitResult wire) {
        ItemStack stack = player.getItemInHand(hand);
        if (!(stack.getItem() instanceof BlockItem item)
                || !ItemStack.isSameItemSameComponents(stack, getItemInHand())) return false;
        BlockPlaceContext live = item.updatePlacementContext(new BlockPlaceContext(player, hand, stack, wire));
        return live != null && live.getClickedPos().equals(getClickedPos())
                && BlockHelper.canReplaceFluid(live.getLevel().getBlockState(live.getClickedPos()))
                && (!requiresExactTorchState() || getValidatedTorchPlacementState(player, hand, wire) != null);
    }

    public boolean requiresExactTorchState() {
        return requiredTorchState != null;
    }

    /** Match the angle PrepareLook will send, including vanilla's full direction order. */
    public @Nullable BlockState predictTorchPlacement(BlockState desired) {
        requiredTorchState = desired;
        Player player = getPlayer();
        if (player == null) return null;
        float yaw = player.getYRot();
        float pitch = player.getXRot();
        if (isAirPlace && lookDirection != null) {
            yaw = switch (lookDirection) {
                case NORTH -> 180.0F;
                case WEST -> 90.0F;
                case EAST -> -90.0F;
                default -> 0.0F;
            };
            pitch = lookDirection == Direction.UP ? -90.0F : lookDirection == Direction.DOWN ? 90.0F : 0.0F;
        }
        BlockHitResult wire = isAirPlace
                ? new BlockHitResult(hitResult.getLocation(), hitResult.getDirection(), getClickedPos(), false) : hitResult;
        BlockState result = TorchPlacement.predict(player, getHand(), getItemInHand(), wire, getClickedPos(), yaw, pitch);
        return TorchPlacement.matches(desired, result) ? result : null;
    }

    /** Recheck the actual sent angle and live supports immediately before UseOn. */
    public @Nullable BlockState getValidatedTorchPlacementState(Player player, InteractionHand hand, BlockHitResult wire) {
        if (requiredTorchState == null) return null;
        if (!(player instanceof MixinAccessorClientPlayerEntity sent)) return null;
        BlockState result = TorchPlacement.predict(player, hand, player.getItemInHand(hand), wire,
                getClickedPos(), sent.getLastYaw(), sent.getLastPitch());
        return TorchPlacement.matches(requiredTorchState, result) ? result : null;
    }

    @Override
    public String toString() {
        return "PrinterPlacementContext{" +
                "lookDirection=" + lookDirection +
                ", requiresSneaking=" + shouldSneak +
                ", blockPos=" + hitResult.getBlockPos() +
                ", side=" + hitResult.getDirection() +
//                ", hitVec=" + hitResult +
                '}';
    }
}
