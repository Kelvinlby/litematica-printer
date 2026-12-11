package me.aleksilassila.litematica.printer.v1_21_11.guides.interaction;

import fi.dy.masa.litematica.data.DataManager;
import fi.dy.masa.litematica.world.SchematicWorldHandler;
import me.aleksilassila.litematica.printer.v1_21_11.LitematicaMixinMod;
import me.aleksilassila.litematica.printer.v1_21_11.MovementHandler;
import me.aleksilassila.litematica.printer.v1_21_11.Printer;
import me.aleksilassila.litematica.printer.v1_21_11.SchematicBlockState;
import me.aleksilassila.litematica.printer.v1_21_11.actions.Action;
import me.aleksilassila.litematica.printer.v1_21_11.config.PrinterConfig;
import me.aleksilassila.litematica.printer.v1_21_11.guides.Guide;
import me.aleksilassila.litematica.printer.v1_21_11.mixin.MixinAccessorClientPlayerEntity;
import net.minecraft.block.BlockState;
import net.minecraft.block.LeavesBlock;
import net.minecraft.block.ShapeContext;
import net.minecraft.block.Waterloggable;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.fluid.Fluids;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.state.property.Properties;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import net.minecraft.world.GameMode;
import net.minecraft.world.attribute.EnvironmentAttributes;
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
        return desired.getOrEmpty(Properties.WATERLOGGED).orElse(false)
                && current.isOf(desired.getBlock()) && !current.get(Properties.WATERLOGGED);
    }

    private boolean canWaterlog(MinecraftClient client, ClientPlayerEntity player) {
        if (!PrinterConfig.WATERLOGGING.getBooleanValue() || !targetState.getOrEmpty(Properties.WATERLOGGED).orElse(false)
                || client.world == null || client.world != state.world || SchematicWorldHandler.getSchematicWorld() != state.schematic
                || state.schematic.getBlockState(state.blockPos) != targetState
                || !DataManager.getRenderLayerRange().isPositionWithinRange(state.blockPos)
                || Printer.hasPendingPlacement(state.blockPos) || Printer.waitingForBucketProgress(player.getEyePos())) return false;
        BlockState actual = client.world.getBlockState(state.blockPos);
        if (!needsWater(actual, targetState)
                || !(actual.getBlock() instanceof Waterloggable block)) return false;
        // Vanilla falls back to placing a source next to the hit if sneaking or unable to fill it.
        return !player.hasVehicle() && !player.isSneaking() && !player.getLastPlayerInput().sneak()
                && !client.options.sneakKey.isPressed()
                && block.canFillWithFluid(player, client.world, state.blockPos, actual, Fluids.WATER)
                && !client.world.getEnvironmentAttributes().getAttributeValue(
                        EnvironmentAttributes.WATER_EVAPORATES_GAMEPLAY, state.blockPos);
    }

    @Override
    public boolean canExecute(ClientPlayerEntity player) {
        if (!canWaterlog(MinecraftClient.getInstance(), player) || !playerHasRightItem(player)) return false;
        if (!useCurrentLook && movingWithoutPlannedTurn(player)) {
            return checkedAim(player, player.getYaw(), player.getPitch(), false) != null;
        }
        return (!useCurrentLook && !player.getMainHandStack().isOf(Items.WATER_BUCKET)) || findAim(player) != null;
    }

    @Nullable
    public ItemStack movingMaterial(ClientPlayerEntity player) {
        return canWaterlog(MinecraftClient.getInstance(), player) ? requiredMaterial(player) : null;
    }

    private boolean movingWithoutPlannedTurn(ClientPlayerEntity player) {
        var keys = MinecraftClient.getInstance().options;
        return !player.isOnGround() || player.getVelocity().horizontalLengthSquared() > 0.0001
                || player.input.getMovementInput().lengthSquared() > 0.0001F || player.input.playerInput.jump()
                || keys.jumpKey.isPressed() || keys.forwardKey.isPressed() || keys.backKey.isPressed()
                || keys.leftKey.isPressed() || keys.rightKey.isPressed();
    }

    @Nullable
    private Aim checkedAim(ClientPlayerEntity player, float yaw, float pitch, boolean useLastSentPosition) {
        double reach = player.getBlockInteractionRange();
        Vec3d eye = player.getEyePos();
        Vec3d serverEye = eye;
        if (useLastSentPosition) {
            // Vanilla can omit position from a movement packet for a sub-threshold displacement.
            var sent = (MixinAccessorClientPlayerEntity) player;
            serverEye = new Vec3d(sent.printer$getLastSentX(), sent.printer$getLastSentY() + (eye.y - player.getY()),
                    sent.printer$getLastSentZ());
        }
        return raycastAim(player, eye, serverEye, yaw, pitch, reach,
                Math.min(reach, LitematicaMixinMod.PRINTING_RANGE.getDoubleValue()));
    }

    @Override
    public @NotNull List<Action> execute(ClientPlayerEntity player) {
        if (!canWaterlog(MinecraftClient.getInstance(), player)) return List.of();
        if (useCurrentLook) {
            Aim aim = findAim(player);
            if (aim == null) return List.of();
            if (aim.yaw != player.getYaw() || aim.pitch != player.getPitch()) {
                MovementHandler.planWaterTurn(player, aim.yaw, aim.pitch);
            }
        }
        return List.of(new UseWaterBucket());
    }

    private record Aim(float yaw, float pitch) {}

    @Nullable
    private Aim findAim(ClientPlayerEntity player) {
        Vec3d eye = player.getEyePos();
        double reach = player.getBlockInteractionRange();
        double limit = Math.min(reach, LitematicaMixinMod.PRINTING_RANGE.getDoubleValue());
        if (useCurrentLook) {
            Aim current = raycastAim(player, eye, player.getYaw(), player.getPitch(), reach, limit);
            if (current != null || !PrinterConfig.PRINTER_GRIM_ROTATION.getBooleanValue()) return current;
            // During a jump the leaf can move across the entire ray between planning and item use.
            // The final check still uses the actual post-travel eyes on both client and server.
            if (player.isSprinting() && !player.isOnGround() && targetState.getBlock() instanceof LeavesBlock) {
                eye = eye.add(player.getVelocity());
            }
            var boxes = state.world.getBlockState(state.blockPos)
                    .getOutlineShape(state.world, state.blockPos, ShapeContext.of(player)).getBoundingBoxes();
            if (player.input.getMovementInput().lengthSquared() == 0.0F) {
                Aim direct = findDirectAim(player, eye, boxes, reach, limit);
                if (direct != null && MovementHandler.canTurnForWater(player, direct.yaw)) return direct;
            }
            for (int turn : WATER_TURNS) {
                float yaw = player.getYaw() + turn;
                if (!MovementHandler.canTurnForWater(player, yaw)) continue;
                for (Box local : boxes) {
                    Box box = local.offset(state.blockPos);
                    if (player.isSprinting() && targetState.getBlock() instanceof LeavesBlock && eye.y > box.maxY) {
                        // Near the end of a pass, aiming at centre distance can overshoot after travel.
                        // Aim inside the leaf face, leaving room for both axes on diagonal runs.
                        Vec3d start = new Vec3d(eye.x, box.getCenter().y, eye.z);
                        Vec3d end = start.add(player.getRotationVector(0, yaw).multiply(limit));
                        Vec3d entry = box.raycast(start, end).orElse(null);
                        if (entry != null) {
                            double depth = start.distanceTo(entry) + 0.2;
                            float pitch = (float) Math.toDegrees(Math.atan2(eye.y - box.maxY, depth));
                            Aim aim = raycastAim(player, eye, yaw, pitch, reach, limit);
                            if (aim != null) return aim;
                        }
                    }
                    double distance = box.getCenter().subtract(eye).horizontalLength();
                    for (double height : AIM_HEIGHTS) {
                        double y = box.minY + height * box.getLengthY();
                        float pitch = (float) Math.toDegrees(Math.atan2(eye.y - y, distance));
                        Aim aim = raycastAim(player, eye, yaw, pitch, reach, limit);
                        if (aim != null) return aim;
                    }
                }
            }
            return null;
        }
        BlockState actual = state.world.getBlockState(state.blockPos);
        return findDirectAim(player, eye, actual.getOutlineShape(state.world, state.blockPos,
                ShapeContext.of(player)).getBoundingBoxes(), reach, limit);
    }

    @Nullable
    private Aim findDirectAim(ClientPlayerEntity player, Vec3d eye, List<Box> boxes, double reach, double limit) {
        for (Box local : boxes) {
            Box box = local.offset(state.blockPos);
            // Try the middle first, then points inside the corners for partly obstructed shapes.
            Aim center = aimAt(player, eye, box.getCenter(), reach, limit);
            if (center != null) return center;
            for (int corner = 0; corner < 8; corner++) {
                Vec3d point = new Vec3d(box.minX + box.getLengthX() * ((corner & 1) == 0 ? 0.02 : 0.98),
                        box.minY + box.getLengthY() * ((corner & 2) == 0 ? 0.02 : 0.98),
                        box.minZ + box.getLengthZ() * ((corner & 4) == 0 ? 0.02 : 0.98));
                Aim aim = aimAt(player, eye, point, reach, limit);
                if (aim != null) return aim;
            }
        }
        return null;
    }

    @Nullable
    private Aim aimAt(ClientPlayerEntity player, Vec3d eye, Vec3d point, double reach, double limit) {
        Vec3d delta = point.subtract(eye);
        float yaw = MathHelper.wrapDegrees((float) Math.toDegrees(Math.atan2(-delta.x, delta.z)));
        float pitch = (float) Math.toDegrees(Math.atan2(-delta.y, delta.horizontalLength()));
        return raycastAim(player, eye, yaw, pitch, reach, limit);
    }

    @Nullable
    private Aim raycastAim(ClientPlayerEntity player, Vec3d eye, float yaw, float pitch, double reach, double limit) {
        return raycastAim(player, eye, eye, yaw, pitch, reach, limit);
    }

    @Nullable
    private Aim raycastAim(ClientPlayerEntity player, Vec3d eye, Vec3d serverEye,
                           float yaw, float pitch, double reach, double limit) {
        Vec3d clientLook = player.getRotationVector(pitch, yaw);
        if (!hitsTarget(player, eye, clientLook, reach, limit)) return null;
        Vec3d serverLook = serverBucketLook(yaw, pitch);
        if ((!clientLook.equals(serverLook) || !eye.equals(serverEye))
                && !hitsTarget(player, serverEye, serverLook, reach, limit)) return null;
        return new Aim(yaw, pitch);
    }

    private boolean hitsTarget(ClientPlayerEntity player, Vec3d eye, Vec3d look, double reach, double limit) {
        Vec3d end = eye.add(look.multiply(reach));
        BlockHitResult hit = state.world.raycast(new RaycastContext(eye, end,
                RaycastContext.ShapeType.OUTLINE, RaycastContext.FluidHandling.NONE, player));
        return hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(state.blockPos)
                && hit.getPos().squaredDistanceTo(eye) <= limit * limit
                && (!player.isSprinting() || !(targetState.getBlock() instanceof LeavesBlock) || insideLeafFace(hit))
                && !Printer.hasPendingBlockOnRay(eye, hit.getPos());
    }

    private static boolean insideLeafFace(BlockHitResult hit) {
        Vec3d offset = hit.getPos().subtract(hit.getBlockPos().toCenterPos());
        double edge = 0.5 - LEAF_INSET;
        return switch (hit.getSide().getAxis()) {
            case X -> Math.abs(offset.y) <= edge && Math.abs(offset.z) <= edge;
            case Y -> Math.abs(offset.x) <= edge && Math.abs(offset.z) <= edge;
            case Z -> Math.abs(offset.x) <= edge && Math.abs(offset.y) <= edge;
        };
    }

    private static Vec3d serverBucketLook(float yaw, float pitch) {
        // Folia 1.21.4 wraps the item-use angles, then indexes its sine table with float arithmetic.
        // The 1.21.11 client indexes with doubles. A one-entry difference can hit the next block.
        float yawIndex = -MathHelper.wrapDegrees(yaw) * ((float) Math.PI / 180.0F) * 10430.378F;
        float pitchIndex = MathHelper.wrapDegrees(pitch) * ((float) Math.PI / 180.0F) * 10430.378F;
        float cosPitch = serverSine(pitchIndex + 16384.0F);
        return new Vec3d(serverSine(yawIndex) * cosPitch, -serverSine(pitchIndex),
                serverSine(yawIndex + 16384.0F) * cosPitch);
    }

    private static float serverSine(float tableIndex) {
        int index = (int) tableIndex & 65535;
        return (float) Math.sin(index * (Math.PI * 2.0 / 65536.0));
    }

    private final class UseWaterBucket extends Action {
        @Override
        public boolean send(MinecraftClient client, ClientPlayerEntity player) {
            if (client.player != player || client.interactionManager == null
                    || client.interactionManager.getCurrentGameMode() == GameMode.SPECTATOR || !canWaterlog(client, player)) return false;
            // A newly confirmed block can intersect the player before a server correction arrives.
            // From inside it the local bucket ray can start on the opposite side of a wall.
            if (state.world.getBlockCollisions(player, player.getBoundingBox().contract(1.0E-7)).iterator().hasNext()) return false;
            ItemStack bucket = getRequiredItem(player).stream().findFirst().orElse(ItemStack.EMPTY);
            if (bucket.isEmpty() || !Printer.inventoryManager.select(bucket)
                    || !player.getMainHandStack().isOf(Items.WATER_BUCKET) || !Printer.inventoryManager.canUseSelectedSlot(player)
                    || !canWaterlog(client, player)) return false;
            // Scaffolding, for example, changes its outline when the previously held item is put away.
            // The player may have moved since planning. Only use the exact ray vanilla is about to send.
            boolean liveLook = useCurrentLook || movingWithoutPlannedTurn(player);
            Aim aim = liveLook ? checkedAim(player, player.getYaw(), player.getPitch(), true) : findAim(player);
            // The legacy no-rotation path sends the item's angles but no fresh position.
            if (!liveLook && aim != null && !PrinterConfig.PRINTER_GRIM_ROTATION.getBooleanValue()) {
                aim = checkedAim(player, aim.yaw, aim.pitch, true);
            }
            if (aim == null || !Printer.tryAcquirePlacementPacket()) return false;

            int slot = player.getInventory().getSelectedSlot();
            ItemStack beforeUse = player.getMainHandStack().copy();
            var updates = client.world.getPendingUpdateManager();
            int beforeSequence = updates.getSequence();
            ActionResult result = liveLook ? client.interactionManager.interactItem(player, Hand.MAIN_HAND)
                    : useWithStationaryAim(client, player, aim);
            // Vanilla dispatched a sequenced use even if its local prediction returned PASS.
            if (updates.getSequence() != beforeSequence) {
                Printer.trackWaterlogging(state.blockPos, targetState, beforeUse, slot, updates.getSequence());
            }
            if (!result.isAccepted()) return false;
            Printer.addTimeout(state.blockPos);
            player.swingHand(Hand.MAIN_HAND);
            return true;
        }
    }

    private ActionResult useWithStationaryAim(MinecraftClient client, ClientPlayerEntity player, Aim aim) {
        float yaw = player.getYaw();
        float pitch = player.getPitch();
        try {
            if (PrinterConfig.PRINTER_GRIM_ROTATION.getBooleanValue()) {
                MovementHandler.grimRotate(player, aim.yaw, aim.pitch);
            }
            player.setYaw(aim.yaw);
            player.setPitch(aim.pitch);
            ActionResult result = client.interactionManager.interactItem(player, Hand.MAIN_HAND);
            // The server applies the item packet's angles. Let vanilla restore them on its next move.
            MixinAccessorClientPlayerEntity sent = (MixinAccessorClientPlayerEntity) player;
            sent.setLastYaw(aim.yaw);
            sent.setLastPitch(aim.pitch);
            return result;
        } finally {
            player.setYaw(yaw);
            player.setPitch(pitch);
        }
    }
}
