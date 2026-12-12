package me.aleksilassila.litematica.printer.v1_21_11.guides.interaction;

import me.aleksilassila.litematica.printer.v1_21_11.SchematicBlockState;
import fi.dy.masa.litematica.data.DataManager;
import fi.dy.masa.litematica.world.SchematicWorldHandler;
import me.aleksilassila.litematica.printer.v1_21_11.LitematicaMixinMod;
import me.aleksilassila.litematica.printer.v1_21_11.Printer;
import me.aleksilassila.litematica.printer.v1_21_11.actions.Action;
import me.aleksilassila.litematica.printer.v1_21_11.config.PrinterConfig;
import me.aleksilassila.litematica.printer.v1_21_11.mixin.MixinAccessorClientPlayerEntity;
import net.minecraft.block.*;
import net.minecraft.block.enums.DoubleBlockHalf;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.network.packet.c2s.play.PlayerInteractBlockC2SPacket;
import net.minecraft.state.property.Property;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Collections;
import java.util.List;

public class CycleStateGuide extends InteractionGuide {
    public CycleStateGuide(SchematicBlockState state) {
        super(state);
    }

    private static boolean allowsHeldItem(BlockState state) {
        return state.getBlock() instanceof LeverBlock
                || state.getBlock() instanceof TrapdoorBlock && !state.isOf(Blocks.IRON_TRAPDOOR);
    }

    @Override
    public boolean canExecute(ClientPlayerEntity player) {
        return !player.isSneaking() && needsInteraction(currentState, targetState)
                && (allowsHeldItem(currentState) || playerHasRightItem(player))
                && !hasPendingInteraction(currentState, state.blockPos)
                && canInteractWithoutChangingFacing(currentState, player.getYaw(),
                        ((MixinAccessorClientPlayerEntity) player).getLastYaw());
    }

    @Override
    public ItemStack requiredMaterial(ClientPlayerEntity player) {
        return allowsHeldItem(targetState) ? toggleStack(player) : super.requiredMaterial(player);
    }

    private static boolean safeForToggle(ItemStack stack) {
        // The base Item.useOnBlock returns PASS. Subclasses can place or transform a block.
        return stack.isEmpty() || stack.getItem().getClass() == Item.class;
    }

    private static ItemStack toggleStack(ClientPlayerEntity player) {
        ItemStack held = player.getMainHandStack();
        if (safeForToggle(held) && Printer.inventoryManager.canUseSelectedSlot(player)) return held;
        if (Printer.inventoryManager.hasReadyHotbarMaterial(ItemStack.EMPTY)) return ItemStack.EMPTY;
        for (int slot = 0; slot < 9; slot++) {
            ItemStack stack = player.getInventory().getStack(slot);
            if (safeForToggle(stack) && Printer.inventoryManager.hasReadyHotbarMaterial(stack)) return stack;
        }
        return held;
    }

    @Override
    public @NotNull List<Action> execute(ClientPlayerEntity player) {
        if (!allowsHeldItem(targetState) && !(targetState.getBlock() instanceof DaylightDetectorBlock)) {
            return super.execute(player);
        }
        // Revalidate and await server state even when the player stops between scans.
        return List.of(new Action() {
            @Override
            public boolean send(MinecraftClient client, ClientPlayerEntity currentPlayer) {
                return client.world == state.world && client.interactionManager != null
                        && SchematicWorldHandler.getSchematicWorld() == state.schematic
                        && state.schematic.getBlockState(state.blockPos) == targetState
                        && DataManager.getRenderLayerRange().isPositionWithinRange(state.blockPos)
                        && !Printer.hasPendingPlacement(state.blockPos) && tune(client, currentPlayer, state);
            }
        });
    }

    public static Property<?> tuningProperty(BlockState state) {
        if (state.getBlock() instanceof RepeaterBlock) return RepeaterBlock.DELAY;
        if (state.getBlock() instanceof ComparatorBlock) return ComparatorBlock.MODE;
        if (state.getBlock() instanceof NoteBlock) return NoteBlock.NOTE;
        if (state.getBlock() instanceof DaylightDetectorBlock) return DaylightDetectorBlock.INVERTED;
        if (state.getBlock() instanceof LeverBlock) return LeverBlock.POWERED;
        if (state.isOf(Blocks.IRON_DOOR) || state.isOf(Blocks.IRON_TRAPDOOR)) return null;
        if (state.getBlock() instanceof DoorBlock) return DoorBlock.OPEN;
        if (state.getBlock() instanceof TrapdoorBlock) return TrapdoorBlock.OPEN;
        if (state.getBlock() instanceof FenceGateBlock) return FenceGateBlock.OPEN;
        return null;
    }

    private static BlockPos otherDoorHalf(BlockState state, BlockPos pos) {
        return state.get(DoorBlock.HALF) == DoubleBlockHalf.LOWER ? pos.up() : pos.down();
    }

    private static boolean hasPendingInteraction(BlockState actual, BlockPos pos) {
        return Printer.hasPendingPlacement(pos) || (actual.getBlock() instanceof DoorBlock
                && Printer.hasPendingPlacement(otherDoorHalf(actual, pos)));
    }

    @Nullable
    private static BlockHitResult prepareToggle(MinecraftClient client, ClientPlayerEntity player,
                                                SchematicBlockState state, BlockHitResult hit) {
        var inventory = Printer.inventoryManager;
        ItemStack selected = toggleStack(player);
        if (safeForToggle(selected)) {
            if (!inventory.selectReadyHotbarMaterial(selected) || !inventory.canUseSelectedSlot(player)) return null;
            return safeForToggle(player.getMainHandStack()) ? hit : null;
        }
        if (!inventory.canUseSelectedSlot(player) || !Printer.readyForHeldToggle(state)) return null;
        client.interactionManager.syncSelectedSlot();
        if (!(selected.getItem() instanceof BlockItem)
                || PrinterConfig.RAYCAST.getBooleanValue() && PrinterConfig.RAYCAST_STRICT_BLOCK_HIT.getBooleanValue()) {
            return hit;
        }
        // If the server replaces the switch with a solid block during transit, a normal UP
        // hit can place another block above it. Prefer a face backed by occupied space.
        for (Direction side : Direction.values()) {
            BlockPos adjacent = hit.getBlockPos().offset(side);
            if (!state.world.getBlockState(adjacent).isReplaceable() && !Printer.hasPendingPlacement(adjacent)) {
                return hit.withSide(side);
            }
        }
        return hit;
    }

    /** Send one dial/toggle step and wait for the corresponding server state. */
    public static boolean tune(MinecraftClient client, ClientPlayerEntity player, SchematicBlockState state) {
        BlockPos pos = state.blockPos;
        BlockState actual = state.world.getBlockState(pos);
        Property<?> property = tuningProperty(actual);
        if (property == null || !needsInteraction(actual, state.targetState) || player.isSneaking()
                || player.getLastPlayerInput().sneak() || client.options.sneakKey.isPressed()
                || !client.world.getWorldBorder().contains(pos) || hasPendingInteraction(actual, pos)
                || !canInteractWithoutChangingFacing(actual, player.getYaw(),
                        ((MixinAccessorClientPlayerEntity) player).getLastYaw())) return false;
        BlockPos otherPos = actual.getBlock() instanceof DoorBlock ? otherDoorHalf(actual, pos) : null;
        BlockState otherState = otherPos == null ? null : state.world.getBlockState(otherPos);
        if (otherState != null && (!otherState.isOf(actual.getBlock())
                || otherState.get(DoorBlock.HALF) == actual.get(DoorBlock.HALF))) return false;
        Vec3d eye = player.getEyePos();
        Vec3d center = actual.getOutlineShape(client.world, pos).getBoundingBox().getCenter().add(Vec3d.of(pos));
        double reach = Math.min(player.getBlockInteractionRange(), LitematicaMixinMod.PRINTING_RANGE.getDoubleValue());
        BlockHitResult hit = new BlockHitResult(center, Direction.UP, pos, false);
        if (PrinterConfig.RAYCAST.getBooleanValue()) {
            hit = client.world.raycast(new RaycastContext(eye, center, RaycastContext.ShapeType.OUTLINE,
                    RaycastContext.FluidHandling.NONE, player));
            if (hit.getType() != HitResult.Type.BLOCK || !hit.getBlockPos().equals(pos)) return false;
        }
        if (eye.squaredDistanceTo(hit.getPos()) > reach * reach) return false;
        boolean toggle = allowsHeldItem(actual);
        if (toggle) {
            if (actual != state.currentState) return false;
            hit = prepareToggle(client, player, state, hit);
            if (hit == null) return false;
        } else if (!Printer.inventoryManager.select(ItemStack.EMPTY) || !player.getMainHandStack().isEmpty()) {
            return false;
        }
        if (!Printer.tryAcquirePlacementPacket()) return false;
        // Do not locally predict a dial step: a neighbor update already in
        // flight must not cause the next scan to send that step twice.
        BlockHitResult checkedHit = hit;
        BlockState expected = actual.cycle(property);
        client.interactionManager.sendSequencedPacket(client.world, sequence -> {
            if (toggle) {
                Printer.trackNativeUseOn(pos, expected, ItemStack.EMPTY, sequence, checkedHit);
            } else {
                Printer.trackPlacement(pos, expected, ItemStack.EMPTY, sequence);
            }
            // A single door use changes both halves. Reserve both until their
            // updates arrive, including when the player stops moving meanwhile.
            if (otherState != null) {
                Printer.trackPlacement(otherPos, otherState.with(DoorBlock.OPEN, expected.get(DoorBlock.OPEN)),
                        ItemStack.EMPTY, sequence);
            }
            return new PlayerInteractBlockC2SPacket(Hand.MAIN_HAND, checkedHit, sequence);
        });
        Printer.addTimeout(pos);
        if (otherPos != null) Printer.addTimeout(otherPos);
        player.swingHand(Hand.MAIN_HAND);
        return true;
    }

    @Override
    protected boolean requiresShiftRelease() {
        // canExecute already requires non-sneaking. Do not rewrite or resend
        // the user's movement input for a state interaction.
        return false;
    }

    public static boolean canInteractWithoutChangingFacing(BlockState current, float cameraYaw, float serverYaw) {
        if (!(current.getBlock() instanceof FenceGateBlock) || current.get(FenceGateBlock.OPEN)) return true;
        // Vanilla opening flips a gate when facing it from its opposite yaw.
        // Both client prediction and server interaction must preserve FACING;
        // defer this legacy action until they do rather than turning the view.
        Direction opposite = current.get(FenceGateBlock.FACING).getOpposite();
        return Float.isFinite(cameraYaw) && Float.isFinite(serverYaw)
                && Direction.fromHorizontalDegrees(cameraYaw) != opposite
                && Direction.fromHorizontalDegrees(serverYaw) != opposite;
    }

    public static boolean needsInteraction(BlockState current, BlockState target) {
        if (current.getBlock() != target.getBlock()) return false;
        Block block = current.getBlock();
        if (block instanceof LeverBlock) return current.get(LeverBlock.POWERED) != target.get(LeverBlock.POWERED);
        if (block instanceof RepeaterBlock) return !current.get(RepeaterBlock.DELAY).equals(target.get(RepeaterBlock.DELAY));
        if (block instanceof ComparatorBlock) return current.get(ComparatorBlock.MODE) != target.get(ComparatorBlock.MODE);
        if (block instanceof NoteBlock) return !current.get(NoteBlock.NOTE).equals(target.get(NoteBlock.NOTE));
        if (block instanceof DaylightDetectorBlock) return current.get(DaylightDetectorBlock.INVERTED) != target.get(DaylightDetectorBlock.INVERTED);
        if (block == Blocks.IRON_DOOR || block == Blocks.IRON_TRAPDOOR) return false;
        if (block instanceof DoorBlock) return current.get(DoorBlock.OPEN) != target.get(DoorBlock.OPEN);
        if (block instanceof TrapdoorBlock) return current.get(TrapdoorBlock.OPEN) != target.get(TrapdoorBlock.OPEN);
        if (block instanceof FenceGateBlock) return current.get(FenceGateBlock.OPEN) != target.get(FenceGateBlock.OPEN);
        // Orientation, hinge, attachment and redstone-derived state cannot be
        // repaired by repeatedly right-clicking an otherwise correct block.
        return false;
    }

    @Override
    protected @NotNull List<ItemStack> getRequiredItems() {
        return Collections.singletonList(ItemStack.EMPTY);
    }
}
