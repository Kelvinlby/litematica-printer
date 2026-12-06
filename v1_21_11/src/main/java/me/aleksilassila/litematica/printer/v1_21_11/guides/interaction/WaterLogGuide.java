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

    private boolean canWaterlog(MinecraftClient client, ClientPlayerEntity player) {
        if (!PrinterConfig.WATERLOGGING.getBooleanValue() || !targetState.getOrEmpty(Properties.WATERLOGGED).orElse(false)
                || client.world == null || client.world != state.world || SchematicWorldHandler.getSchematicWorld() != state.schematic
                || state.schematic.getBlockState(state.blockPos) != targetState
                || !DataManager.getRenderLayerRange().isPositionWithinRange(state.blockPos)
                || Printer.hasPendingPlacement(state.blockPos)) return false;
        BlockState actual = client.world.getBlockState(state.blockPos);
        if (!actual.isOf(targetState.getBlock()) || actual.get(Properties.WATERLOGGED)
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
        if (!useCurrentLook && movingWithoutPlannedTurn(player)) return currentAim(player) != null;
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
    private Aim currentAim(ClientPlayerEntity player) {
        double reach = player.getBlockInteractionRange();
        return raycastAim(player, player.getEyePos(), player.getYaw(), player.getPitch(), reach,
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
            var boxes = state.world.getBlockState(state.blockPos)
                    .getOutlineShape(state.world, state.blockPos, ShapeContext.of(player)).getBoundingBoxes();
            if (player.input.getMovementInput().lengthSquared() == 0.0F) {
                for (Box box : boxes) {
                    Aim direct = aimAt(player, eye, box.offset(state.blockPos).getCenter(), reach, limit);
                    if (direct != null && MovementHandler.canTurnForWater(player, direct.yaw)) return direct;
                }
            }
            for (int turn : WATER_TURNS) {
                float yaw = player.getYaw() + turn;
                if (!MovementHandler.canTurnForWater(player, yaw)) continue;
                for (Box local : boxes) {
                    Box box = local.offset(state.blockPos);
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
        for (Box local : actual.getOutlineShape(state.world, state.blockPos, ShapeContext.of(player)).getBoundingBoxes()) {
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
        // Match Item.raycast exactly, including the float angles serialized by PlayerInteractItemC2SPacket.
        Vec3d end = eye.add(player.getRotationVector(pitch, yaw).multiply(reach));
        BlockHitResult hit = state.world.raycast(new RaycastContext(eye, end,
                RaycastContext.ShapeType.OUTLINE, RaycastContext.FluidHandling.NONE, player));
        return hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(state.blockPos)
                && hit.getPos().squaredDistanceTo(eye) <= limit * limit ? new Aim(yaw, pitch) : null;
    }

    private final class UseWaterBucket extends Action {
        @Override
        public boolean send(MinecraftClient client, ClientPlayerEntity player) {
            if (client.player != player || client.interactionManager == null
                    || client.interactionManager.getCurrentGameMode() == GameMode.SPECTATOR || !canWaterlog(client, player)) return false;
            ItemStack bucket = getRequiredItem(player).stream().findFirst().orElse(ItemStack.EMPTY);
            if (bucket.isEmpty() || !Printer.inventoryManager.select(bucket)
                    || !player.getMainHandStack().isOf(Items.WATER_BUCKET) || !Printer.inventoryManager.canUseSelectedSlot(player)
                    || !canWaterlog(client, player)) return false;
            // Scaffolding, for example, changes its outline when the previously held item is put away.
            // The player may have moved since planning. Only use the exact ray vanilla is about to send.
            boolean liveLook = useCurrentLook || movingWithoutPlannedTurn(player);
            Aim aim = liveLook ? currentAim(player) : findAim(player);
            if (aim == null || !Printer.tryAcquirePlacementPacket()) return false;

            int slot = player.getInventory().getSelectedSlot();
            ItemStack beforeUse = player.getMainHandStack().copy();
            ActionResult result = liveLook ? client.interactionManager.interactItem(player, Hand.MAIN_HAND)
                    : useWithStationaryAim(client, player, aim);
            // Vanilla dispatched a sequenced use even if its local prediction returned PASS.
            Printer.trackWaterlogging(state.blockPos, targetState, beforeUse, slot);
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
