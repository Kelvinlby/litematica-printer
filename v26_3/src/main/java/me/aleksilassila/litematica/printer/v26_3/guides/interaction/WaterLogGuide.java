package me.aleksilassila.litematica.printer.v26_3.guides.interaction;

import fi.dy.masa.litematica.data.DataManager;
import fi.dy.masa.litematica.world.SchematicWorldHandler;
import me.aleksilassila.litematica.printer.v26_3.LitematicaMixinMod;
import me.aleksilassila.litematica.printer.v26_3.MovementHandler;
import me.aleksilassila.litematica.printer.v26_3.Printer;
import me.aleksilassila.litematica.printer.v26_3.SchematicBlockState;
import me.aleksilassila.litematica.printer.v26_3.actions.Action;
import me.aleksilassila.litematica.printer.v26_3.config.PrinterConfig;
import me.aleksilassila.litematica.printer.v26_3.guides.Guide;
import me.aleksilassila.litematica.printer.v26_3.mixin.MixinAccessorClientPlayerEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.SimpleWaterloggedBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

public class WaterLogGuide extends Guide {
    // Prefer a quarter turn: a cardinal walk stays cardinal. Diagonals also allow forward sprinting.
    private static final int[] WATER_TURNS = {0, 90, -90, 45, -45, 135, -135, 180};
    private static final double[] AIM_HEIGHTS = {0.5, 0.98, 0.02};
    // Keep two texture pixels clear on each side of a full leaf face while sprinting.
    private static final double LEAF_INSET = 2.0 / 16.0;
    private final boolean useCurrentLook;

    public WaterLogGuide(SchematicBlockState state) {
        this(state, false);
    }

    private WaterLogGuide(SchematicBlockState state, boolean useCurrentLook) {
        super(state);
        this.useCurrentLook = useCurrentLook;
    }

    public static WaterLogGuide whileMoving(SchematicBlockState state) {
        return new WaterLogGuide(state, true);
    }

    @Override
    protected @NotNull List<ItemStack> getRequiredItems() {
        return List.of(new ItemStack(Items.WATER_BUCKET));
    }

    public static boolean needsWater(BlockState current, BlockState desired) {
        return desired.getOptionalValue(BlockStateProperties.WATERLOGGED).orElse(false)
                && current.is(desired.getBlock()) && !current.getValue(BlockStateProperties.WATERLOGGED);
    }

    private boolean canWaterlog(Minecraft client, LocalPlayer player) {
        if (!PrinterConfig.WATERLOGGING.getBooleanValue() || !targetState.getOptionalValue(BlockStateProperties.WATERLOGGED).orElse(false)
                || client.level == null || client.level != state.world || SchematicWorldHandler.getSchematicWorld() != state.schematic
                || state.schematic.getBlockState(state.blockPos) != targetState
                || !DataManager.getRenderLayerRange().isPositionWithinRange(state.blockPos)
                || Printer.hasPendingPlacement(state.blockPos) || Printer.waitingForBucketProgress(player.getEyePosition())) return false;
        BlockState actual = client.level.getBlockState(state.blockPos);
        if (!needsWater(actual, targetState)
                || !(actual.getBlock() instanceof SimpleWaterloggedBlock block)) return false;
        // Vanilla falls back to placing a source next to the hit if sneaking or unable to fill it.
        return !player.isPassenger() && !player.isShiftKeyDown() && !player.getLastSentInput().shift()
                && !client.options.keyShift.isDown()
                && block.canPlaceLiquid(player, client.level, state.blockPos, actual, Fluids.WATER)
                && !client.level.environmentAttributes().getValue(
                        EnvironmentAttributes.WATER_EVAPORATES, state.blockPos);
    }

    @Override
    public boolean canExecute(LocalPlayer player) {
        if (!canWaterlog(Minecraft.getInstance(), player) || !playerHasRightItem(player)) return false;
        if (!useCurrentLook && movingWithoutPlannedTurn(player)) {
            return checkedAim(player, player.getYRot(), player.getXRot(), false) != null;
        }
        return (!useCurrentLook && !player.getMainHandItem().is(Items.WATER_BUCKET)) || findAim(player) != null;
    }

    @Nullable
    public ItemStack movingMaterial(LocalPlayer player) {
        return canWaterlog(Minecraft.getInstance(), player) ? requiredMaterial(player) : null;
    }

    private boolean movingWithoutPlannedTurn(LocalPlayer player) {
        var keys = Minecraft.getInstance().options;
        return !player.onGround() || player.getDeltaMovement().horizontalDistanceSqr() > 0.0001
                || player.input.getMoveVector().lengthSquared() > 0.0001F || player.input.keyPresses.jump()
                || keys.keyJump.isDown() || keys.keyUp.isDown() || keys.keyDown.isDown()
                || keys.keyLeft.isDown() || keys.keyRight.isDown();
    }

    @Nullable
    private Aim checkedAim(LocalPlayer player, float yaw, float pitch, boolean useLastSentPosition) {
        double reach = player.blockInteractionRange();
        Vec3 eye = player.getEyePosition();
        Vec3 serverEye = eye;
        if (useLastSentPosition) {
            // Vanilla can omit position from a movement packet for a sub-threshold displacement.
            var sent = (MixinAccessorClientPlayerEntity) player;
            serverEye = new Vec3(sent.printer$getLastSentX(), sent.printer$getLastSentY() + (eye.y - player.getY()),
                    sent.printer$getLastSentZ());
        }
        return raycastAim(player, eye, serverEye, yaw, pitch, reach,
                Math.min(reach, LitematicaMixinMod.PRINTING_RANGE.getDoubleValue()));
    }

    @Override
    public @NotNull List<Action> execute(LocalPlayer player) {
        if (!canWaterlog(Minecraft.getInstance(), player)) return List.of();
        if (useCurrentLook) {
            Aim aim = findAim(player);
            if (aim == null) return List.of();
            if (aim.yaw != player.getYRot() || aim.pitch != player.getXRot()) {
                MovementHandler.planWaterTurn(player, aim.yaw, aim.pitch);
            }
        }
        return List.of(new UseWaterBucket());
    }

    private record Aim(float yaw, float pitch) {}

    @Nullable
    private Aim findAim(LocalPlayer player) {
        Vec3 eye = player.getEyePosition();
        double reach = player.blockInteractionRange();
        double limit = Math.min(reach, LitematicaMixinMod.PRINTING_RANGE.getDoubleValue());
        if (useCurrentLook) {
            Aim current = raycastAim(player, eye, player.getYRot(), player.getXRot(), reach, limit);
            if (current != null || !PrinterConfig.PRINTER_GRIM_ROTATION.getBooleanValue()) return current;
            // During a jump the leaf can move across the entire ray between planning and item use.
            // The final check still uses the actual post-travel eyes on both client and server.
            if (player.isSprinting() && !player.onGround() && targetState.getBlock() instanceof LeavesBlock) {
                eye = eye.add(player.getDeltaMovement());
            }
            var boxes = state.world.getBlockState(state.blockPos)
                    .getShape(state.world, state.blockPos, CollisionContext.of(player)).toAabbs();
            if (player.input.getMoveVector().lengthSquared() == 0.0F) {
                Aim direct = findDirectAim(player, eye, boxes, reach, limit);
                if (direct != null && MovementHandler.canTurnForWater(player, direct.yaw)) return direct;
            }
            for (int turn : WATER_TURNS) {
                float yaw = player.getYRot() + turn;
                if (!MovementHandler.canTurnForWater(player, yaw)) continue;
                for (AABB local : boxes) {
                    AABB box = local.move(state.blockPos);
                    if (player.isSprinting() && targetState.getBlock() instanceof LeavesBlock && eye.y > box.maxY) {
                        // Near the end of a pass, aiming at centre distance can overshoot after travel.
                        // Aim inside the leaf face, leaving room for both axes on diagonal runs.
                        Vec3 start = new Vec3(eye.x, box.getCenter().y, eye.z);
                        Vec3 end = start.add(player.calculateViewVector(0, yaw).scale(limit));
                        Vec3 entry = box.clip(start, end).orElse(null);
                        if (entry != null) {
                            double depth = start.distanceTo(entry) + 0.2;
                            float pitch = (float) Math.toDegrees(Math.atan2(eye.y - box.maxY, depth));
                            Aim aim = raycastAim(player, eye, yaw, pitch, reach, limit);
                            if (aim != null) return aim;
                        }
                    }
                    double distance = box.getCenter().subtract(eye).horizontalDistance();
                    for (double height : AIM_HEIGHTS) {
                        double y = box.minY + height * box.getYsize();
                        float pitch = (float) Math.toDegrees(Math.atan2(eye.y - y, distance));
                        Aim aim = raycastAim(player, eye, yaw, pitch, reach, limit);
                        if (aim != null) return aim;
                    }
                }
            }
            return null;
        }
        BlockState actual = state.world.getBlockState(state.blockPos);
        return findDirectAim(player, eye, actual.getShape(state.world, state.blockPos,
                CollisionContext.of(player)).toAabbs(), reach, limit);
    }

    @Nullable
    private Aim findDirectAim(LocalPlayer player, Vec3 eye, List<AABB> boxes, double reach, double limit) {
        for (AABB local : boxes) {
            AABB box = local.move(state.blockPos);
            // Try the middle first, then points inside the corners for partly obstructed shapes.
            Aim center = aimAt(player, eye, box.getCenter(), reach, limit);
            if (center != null) return center;
            for (int corner = 0; corner < 8; corner++) {
                Vec3 point = new Vec3(box.minX + box.getXsize() * ((corner & 1) == 0 ? 0.02 : 0.98),
                        box.minY + box.getYsize() * ((corner & 2) == 0 ? 0.02 : 0.98),
                        box.minZ + box.getZsize() * ((corner & 4) == 0 ? 0.02 : 0.98));
                Aim aim = aimAt(player, eye, point, reach, limit);
                if (aim != null) return aim;
            }
        }
        return null;
    }

    @Nullable
    private Aim aimAt(LocalPlayer player, Vec3 eye, Vec3 point, double reach, double limit) {
        Vec3 delta = point.subtract(eye);
        float yaw = Mth.wrapDegrees((float) Math.toDegrees(Math.atan2(-delta.x, delta.z)));
        float pitch = (float) Math.toDegrees(Math.atan2(-delta.y, delta.horizontalDistance()));
        return raycastAim(player, eye, yaw, pitch, reach, limit);
    }

    @Nullable
    private Aim raycastAim(LocalPlayer player, Vec3 eye, float yaw, float pitch, double reach, double limit) {
        return raycastAim(player, eye, eye, yaw, pitch, reach, limit);
    }

    @Nullable
    private Aim raycastAim(LocalPlayer player, Vec3 eye, Vec3 serverEye,
                           float yaw, float pitch, double reach, double limit) {
        Vec3 clientLook = player.calculateViewVector(pitch, yaw);
        if (!hitsTarget(player, eye, clientLook, reach, limit)) return null;
        Vec3 serverLook = serverBucketLook(yaw, pitch);
        if ((!clientLook.equals(serverLook) || !eye.equals(serverEye))
                && !hitsTarget(player, serverEye, serverLook, reach, limit)) return null;
        return new Aim(yaw, pitch);
    }

    private boolean hitsTarget(LocalPlayer player, Vec3 eye, Vec3 look, double reach, double limit) {
        Vec3 end = eye.add(look.scale(reach));
        BlockHitResult hit = state.world.clip(new ClipContext(eye, end,
                ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
        return hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(state.blockPos)
                && hit.getLocation().distanceToSqr(eye) <= limit * limit
                && (!player.isSprinting() || !(targetState.getBlock() instanceof LeavesBlock) || insideLeafFace(hit))
                && !Printer.hasPendingBlockOnRay(eye, hit.getLocation());
    }

    private static boolean insideLeafFace(BlockHitResult hit) {
        Vec3 offset = hit.getLocation().subtract(Vec3.atCenterOf(hit.getBlockPos()));
        double edge = 0.5 - LEAF_INSET;
        return switch (hit.getDirection().getAxis()) {
            case X -> Math.abs(offset.y) <= edge && Math.abs(offset.z) <= edge;
            case Y -> Math.abs(offset.x) <= edge && Math.abs(offset.z) <= edge;
            case Z -> Math.abs(offset.x) <= edge && Math.abs(offset.y) <= edge;
        };
    }

    private static Vec3 serverBucketLook(float yaw, float pitch) {
        // Folia 1.21.4 wraps the item-use angles, then indexes its sine table with float arithmetic.
        // The 1.21.11 client indexes with doubles. A one-entry difference can hit the next block.
        float yawIndex = -Mth.wrapDegrees(yaw) * ((float) Math.PI / 180.0F) * 10430.378F;
        float pitchIndex = Mth.wrapDegrees(pitch) * ((float) Math.PI / 180.0F) * 10430.378F;
        float cosPitch = serverSine(pitchIndex + 16384.0F);
        return new Vec3(serverSine(yawIndex) * cosPitch, -serverSine(pitchIndex),
                serverSine(yawIndex + 16384.0F) * cosPitch);
    }

    private static float serverSine(float tableIndex) {
        int index = (int) tableIndex & 65535;
        return (float) Math.sin(index * (Math.PI * 2.0 / 65536.0));
    }

    private final class UseWaterBucket extends Action {
        @Override
        public boolean send(Minecraft client, LocalPlayer player) {
            if (client.player != player || client.gameMode == null
                    || client.gameMode.getPlayerMode() == GameType.SPECTATOR || !canWaterlog(client, player)) return false;
            // A newly confirmed block can intersect the player before a server correction arrives.
            // From inside it the local bucket ray can start on the opposite side of a wall.
            if (state.world.getBlockCollisions(player, player.getBoundingBox().deflate(1.0E-7)).iterator().hasNext()) return false;
            ItemStack bucket = getRequiredItem(player).stream().findFirst().orElse(ItemStack.EMPTY);
            if (bucket.isEmpty() || !Printer.inventoryManager.select(bucket)
                    || !player.getMainHandItem().is(Items.WATER_BUCKET) || !Printer.inventoryManager.canUseSelectedSlot(player)
                    || !canWaterlog(client, player)) return false;
            // Scaffolding, for example, changes its outline when the previously held item is put away.
            // The player may have moved since planning. Only use the exact ray vanilla is about to send.
            boolean liveLook = useCurrentLook || movingWithoutPlannedTurn(player);
            Aim aim = liveLook ? checkedAim(player, player.getYRot(), player.getXRot(), true) : findAim(player);
            // The legacy no-rotation path sends the item's angles but no fresh position.
            if (!liveLook && aim != null && !PrinterConfig.PRINTER_GRIM_ROTATION.getBooleanValue()) {
                aim = checkedAim(player, aim.yaw, aim.pitch, true);
            }
            if (aim == null || !Printer.tryAcquirePlacementPacket()) return false;

            int slot = player.getInventory().getSelectedSlot();
            ItemStack beforeUse = player.getMainHandItem().copy();
            var updates = client.level.getBlockStatePredictionHandler();
            int beforeSequence = updates.currentSequence();
            InteractionResult result = liveLook ? client.gameMode.useItem(player, InteractionHand.MAIN_HAND)
                    : useWithStationaryAim(client, player, aim);
            // Vanilla dispatched a sequenced use even if its local prediction returned PASS.
            if (updates.currentSequence() != beforeSequence) {
                Printer.trackWaterlogging(state.blockPos, targetState, beforeUse, slot, updates.currentSequence());
            }
            if (!result.consumesAction()) return false;
            Printer.addTimeout(state.blockPos);
            player.swing(InteractionHand.MAIN_HAND, player.getMainHandItem().getInteractAnimation(), false);
            return true;
        }
    }

    private InteractionResult useWithStationaryAim(Minecraft client, LocalPlayer player, Aim aim) {
        float yaw = player.getYRot();
        float pitch = player.getXRot();
        try {
            if (PrinterConfig.PRINTER_GRIM_ROTATION.getBooleanValue()) {
                MovementHandler.grimRotate(player, aim.yaw, aim.pitch);
            }
            player.setYRot(aim.yaw);
            player.setXRot(aim.pitch);
            InteractionResult result = client.gameMode.useItem(player, InteractionHand.MAIN_HAND);
            // The server applies the item packet's angles. Let vanilla restore them on its next move.
            MixinAccessorClientPlayerEntity sent = (MixinAccessorClientPlayerEntity) player;
            sent.setLastYaw(aim.yaw);
            sent.setLastPitch(aim.pitch);
            return result;
        } finally {
            player.setYRot(yaw);
            player.setXRot(pitch);
        }
    }
}
