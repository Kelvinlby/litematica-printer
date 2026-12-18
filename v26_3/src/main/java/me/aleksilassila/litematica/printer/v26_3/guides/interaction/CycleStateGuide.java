package me.aleksilassila.litematica.printer.v26_3.guides.interaction;

import me.aleksilassila.litematica.printer.v26_3.SchematicBlockState;
import fi.dy.masa.litematica.data.DataManager;
import fi.dy.masa.litematica.world.SchematicWorldHandler;
import me.aleksilassila.litematica.printer.v26_3.LitematicaMixinMod;
import me.aleksilassila.litematica.printer.v26_3.Printer;
import me.aleksilassila.litematica.printer.v26_3.actions.Action;
import me.aleksilassila.litematica.printer.v26_3.config.PrinterConfig;
import me.aleksilassila.litematica.printer.v26_3.mixin.MixinAccessorClientPlayerEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ComparatorBlock;
import net.minecraft.world.level.block.DaylightDetectorBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.NoteBlock;
import net.minecraft.world.level.block.RepeaterBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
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
                || state.getBlock() instanceof TrapDoorBlock && !state.is(Blocks.IRON_TRAPDOOR);
    }

    @Override
    public boolean canExecute(LocalPlayer player) {
        return !player.isShiftKeyDown() && needsInteraction(currentState, targetState)
                && (allowsHeldItem(currentState) || playerHasRightItem(player))
                && !hasPendingInteraction(currentState, state.blockPos)
                && canInteractWithoutChangingFacing(currentState, player.getYRot(),
                        ((MixinAccessorClientPlayerEntity) player).getLastYaw());
    }

    @Override
    public ItemStack requiredMaterial(LocalPlayer player) {
        return allowsHeldItem(targetState) ? toggleStack(player) : super.requiredMaterial(player);
    }

    private static boolean safeForToggle(ItemStack stack) {
        // The base Item.useOnBlock returns PASS. Subclasses can place or transform a block.
        return stack.isEmpty() || stack.getItem().getClass() == Item.class;
    }

    private static ItemStack toggleStack(LocalPlayer player) {
        ItemStack held = player.getMainHandItem();
        if (safeForToggle(held) && Printer.inventoryManager.canUseSelectedSlot(player)) return held;
        if (Printer.inventoryManager.hasReadyHotbarMaterial(ItemStack.EMPTY)) return ItemStack.EMPTY;
        for (int slot = 0; slot < 9; slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            if (safeForToggle(stack) && Printer.inventoryManager.hasReadyHotbarMaterial(stack)) return stack;
        }
        return held;
    }

    @Override
    public @NotNull List<Action> execute(LocalPlayer player) {
        if (!allowsHeldItem(targetState) && !(targetState.getBlock() instanceof DaylightDetectorBlock)) {
            return super.execute(player);
        }
        // Revalidate and await server state even when the player stops between scans.
        return List.of(new Action() {
            @Override
            public boolean send(Minecraft client, LocalPlayer currentPlayer) {
                return client.level == state.world && client.gameMode != null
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
        if (state.is(Blocks.IRON_DOOR) || state.is(Blocks.IRON_TRAPDOOR)) return null;
        if (state.getBlock() instanceof DoorBlock) return DoorBlock.OPEN;
        if (state.getBlock() instanceof TrapDoorBlock) return TrapDoorBlock.OPEN;
        if (state.getBlock() instanceof FenceGateBlock) return FenceGateBlock.OPEN;
        return null;
    }

    private static BlockPos otherDoorHalf(BlockState state, BlockPos pos) {
        return state.getValue(DoorBlock.HALF) == DoubleBlockHalf.LOWER ? pos.above() : pos.below();
    }

    private static boolean hasPendingInteraction(BlockState actual, BlockPos pos) {
        return Printer.hasPendingPlacement(pos) || (actual.getBlock() instanceof DoorBlock
                && Printer.hasPendingPlacement(otherDoorHalf(actual, pos)));
    }

    @Nullable
    private static BlockHitResult prepareToggle(Minecraft client, LocalPlayer player,
                                                SchematicBlockState state, BlockHitResult hit) {
        var inventory = Printer.inventoryManager;
        ItemStack selected = toggleStack(player);
        if (safeForToggle(selected)) {
            if (!inventory.selectReadyHotbarMaterial(selected) || !inventory.canUseSelectedSlot(player)) return null;
            return safeForToggle(player.getMainHandItem()) ? hit : null;
        }
        if (!inventory.canUseSelectedSlot(player) || !Printer.readyForHeldToggle(state)) return null;
        client.gameMode.ensureHasSentCarriedItem();
        if (!(selected.getItem() instanceof BlockItem)
                || PrinterConfig.RAYCAST.getBooleanValue() && PrinterConfig.RAYCAST_STRICT_BLOCK_HIT.getBooleanValue()) {
            return hit;
        }
        // If the server replaces the switch with a solid block during transit, a normal UP
        // hit can place another block above it. Prefer a face backed by occupied space.
        for (Direction side : Direction.values()) {
            BlockPos adjacent = hit.getBlockPos().relative(side);
            if (!state.world.getBlockState(adjacent).canBeReplaced() && !Printer.hasPendingPlacement(adjacent)) {
                return hit.withDirection(side);
            }
        }
        return hit;
    }

    /** Send one dial/toggle step and wait for the corresponding server state. */
    public static boolean tune(Minecraft client, LocalPlayer player, SchematicBlockState state) {
        BlockPos pos = state.blockPos;
        BlockState actual = state.world.getBlockState(pos);
        Property<?> property = tuningProperty(actual);
        if (property == null || !needsInteraction(actual, state.targetState) || player.isShiftKeyDown()
                || player.getLastSentInput().shift() || client.options.keyShift.isDown()
                || !client.level.getWorldBorder().isWithinBounds(pos) || hasPendingInteraction(actual, pos)
                || !canInteractWithoutChangingFacing(actual, player.getYRot(),
                        ((MixinAccessorClientPlayerEntity) player).getLastYaw())) return false;
        BlockPos otherPos = actual.getBlock() instanceof DoorBlock ? otherDoorHalf(actual, pos) : null;
        BlockState otherState = otherPos == null ? null : state.world.getBlockState(otherPos);
        if (otherState != null && (!otherState.is(actual.getBlock())
                || otherState.getValue(DoorBlock.HALF) == actual.getValue(DoorBlock.HALF))) return false;
        Vec3 eye = player.getEyePosition();
        Vec3 center = actual.getShape(client.level, pos).bounds().getCenter().add(Vec3.atLowerCornerOf(pos));
        double reach = Math.min(player.blockInteractionRange(), LitematicaMixinMod.PRINTING_RANGE.getDoubleValue());
        BlockHitResult hit = new BlockHitResult(center, Direction.UP, pos, false);
        if (PrinterConfig.RAYCAST.getBooleanValue()) {
            hit = client.level.clip(new ClipContext(eye, center, ClipContext.Block.OUTLINE,
                    ClipContext.Fluid.NONE, player));
            if (hit.getType() != HitResult.Type.BLOCK || !hit.getBlockPos().equals(pos)) return false;
        }
        if (eye.distanceToSqr(hit.getLocation()) > reach * reach) return false;
        boolean toggle = allowsHeldItem(actual);
        if (toggle) {
            if (actual != state.currentState) return false;
            hit = prepareToggle(client, player, state, hit);
            if (hit == null) return false;
        } else if (!Printer.inventoryManager.select(ItemStack.EMPTY) || !player.getMainHandItem().isEmpty()) {
            return false;
        }
        if (!Printer.tryAcquirePlacementPacket()) return false;
        // Do not locally predict a dial step: a neighbor update already in
        // flight must not cause the next scan to send that step twice.
        BlockHitResult checkedHit = hit;
        BlockState expected = actual.cycle(property);
        client.gameMode.startPrediction(client.level, sequence -> {
            if (toggle) {
                Printer.trackNativeUseOn(pos, expected, ItemStack.EMPTY, sequence, checkedHit);
            } else {
                Printer.trackPlacement(pos, expected, ItemStack.EMPTY, sequence);
            }
            // A single door use changes both halves. Reserve both until their
            // updates arrive, including when the player stops moving meanwhile.
            if (otherState != null) {
                Printer.trackPlacement(otherPos, otherState.setValue(DoorBlock.OPEN, expected.getValue(DoorBlock.OPEN)),
                        ItemStack.EMPTY, sequence);
            }
            return new ServerboundUseItemOnPacket(InteractionHand.MAIN_HAND, checkedHit, sequence);
        });
        Printer.addTimeout(pos);
        if (otherPos != null) Printer.addTimeout(otherPos);
        player.swing(InteractionHand.MAIN_HAND, player.getMainHandItem().getInteractAnimation(), false);
        return true;
    }

    @Override
    protected boolean requiresShiftRelease() {
        // canExecute already requires non-sneaking. Do not rewrite or resend
        // the user's movement input for a state interaction.
        return false;
    }

    public static boolean canInteractWithoutChangingFacing(BlockState current, float cameraYaw, float serverYaw) {
        if (!(current.getBlock() instanceof FenceGateBlock) || current.getValue(FenceGateBlock.OPEN)) return true;
        // Vanilla opening flips a gate when facing it from its opposite yaw.
        // Both client prediction and server interaction must preserve FACING;
        // defer this legacy action until they do rather than turning the view.
        Direction opposite = current.getValue(FenceGateBlock.FACING).getOpposite();
        return Float.isFinite(cameraYaw) && Float.isFinite(serverYaw)
                && Direction.fromYRot(cameraYaw) != opposite
                && Direction.fromYRot(serverYaw) != opposite;
    }

    public static boolean needsInteraction(BlockState current, BlockState target) {
        if (current.getBlock() != target.getBlock()) return false;
        Block block = current.getBlock();
        if (block instanceof LeverBlock) return current.getValue(LeverBlock.POWERED) != target.getValue(LeverBlock.POWERED);
        if (block instanceof RepeaterBlock) return !current.getValue(RepeaterBlock.DELAY).equals(target.getValue(RepeaterBlock.DELAY));
        if (block instanceof ComparatorBlock) return current.getValue(ComparatorBlock.MODE) != target.getValue(ComparatorBlock.MODE);
        if (block instanceof NoteBlock) return !current.getValue(NoteBlock.NOTE).equals(target.getValue(NoteBlock.NOTE));
        if (block instanceof DaylightDetectorBlock) return current.getValue(DaylightDetectorBlock.INVERTED) != target.getValue(DaylightDetectorBlock.INVERTED);
        if (block == Blocks.IRON_DOOR || block == Blocks.IRON_TRAPDOOR) return false;
        if (block instanceof DoorBlock) return current.getValue(DoorBlock.OPEN) != target.getValue(DoorBlock.OPEN);
        if (block instanceof TrapDoorBlock) return current.getValue(TrapDoorBlock.OPEN) != target.getValue(TrapDoorBlock.OPEN);
        if (block instanceof FenceGateBlock) return current.getValue(FenceGateBlock.OPEN) != target.getValue(FenceGateBlock.OPEN);
        // Orientation, hinge, attachment and redstone-derived state cannot be
        // repaired by repeatedly right-clicking an otherwise correct block.
        return false;
    }

    @Override
    protected @NotNull List<ItemStack> getRequiredItems() {
        return Collections.singletonList(ItemStack.EMPTY);
    }
}
