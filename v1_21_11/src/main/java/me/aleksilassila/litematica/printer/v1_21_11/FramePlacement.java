package me.aleksilassila.litematica.printer.v1_21_11;

import fi.dy.masa.litematica.data.DataManager;
import fi.dy.masa.litematica.world.WorldSchematic;
import me.aleksilassila.litematica.printer.v1_21_11.actions.PresShift;
import net.minecraft.block.AbstractRedstoneGateBlock;
import net.minecraft.block.BlockState;
import net.minecraft.block.RespawnAnchorBlock;
import net.minecraft.block.ShapeContext;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.decoration.AbstractDecorationEntity;
import net.minecraft.entity.decoration.ItemFrameEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.packet.c2s.play.PlayerInputC2SPacket;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.PlayerInput;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import net.minecraft.world.World;
import org.jetbrains.annotations.Nullable;

import java.util.Comparator;
import java.util.List;

/** Matches projected frames to real faces and checks block and entity reach separately. */
final class FramePlacement {
    private static final double[] FACE_SAMPLES = {0.5, 0.15, 0.85};

    private FramePlacement() {}

    /** The position is the frame's cell. Its support is one cell behind the frame. */
    record Target(BlockPos pos, Direction facing, EntityType<?> type) {
        BlockPos support() {
            return pos.offset(facing.getOpposite());
        }

        ItemStack material() {
            return (type == EntityType.GLOW_ITEM_FRAME ? Items.GLOW_ITEM_FRAME : Items.ITEM_FRAME).getDefaultStack();
        }

        boolean onFace(ItemFrameEntity frame) {
            return frame.getAttachedBlockPos().equals(pos) && frame.getHorizontalFacing() == facing;
        }
    }

    static List<Target> collect(WorldSchematic schematic, ClientPlayerEntity player, double reach) {
        Vec3d eye = player.getEyePos();
        // An item frame can overhang a face within reach while its own cell lies farther away.
        Box area = new Box(eye, eye).expand(effectiveReach(player, reach) + 1.0);
        var layer = DataManager.getRenderLayerRange();
        return schematic.getEntitiesByClass(ItemFrameEntity.class, area, frame -> !frame.isRemoved()
                        && (frame.getType() == EntityType.ITEM_FRAME || frame.getType() == EntityType.GLOW_ITEM_FRAME)
                        && layer.isPositionWithinRange(frame.getAttachedBlockPos()))
                .stream()
                .map(frame -> new Target(frame.getAttachedBlockPos().toImmutable(), frame.getHorizontalFacing(), frame.getType()))
                .distinct()
                .sorted(Comparator.comparingDouble(target -> eye.squaredDistanceTo(Vec3d.ofCenter(target.support()))))
                .toList();
    }

    static boolean exists(World world, Target target) {
        return find(world, target) != null;
    }

    @Nullable
    static ItemFrameEntity find(World world, Target target) {
        var frames = world.getEntitiesByClass(ItemFrameEntity.class, new Box(target.pos()),
                frame -> !frame.isRemoved() && target.onFace(frame));
        // Overlapping placements can project different contents on the same face.
        // Identical projections are harmless, but never pick a winner for conflicting ones.
        ItemFrameEntity match = null;
        for (ItemFrameEntity frame : frames) {
            if (frame.getType() != target.type()) return null;
            if (match != null && (match.getRotation() != frame.getRotation()
                    || !FrameItems.matches(match.getHeldItemStack(), frame.getHeldItemStack())))
                return null;
            match = frame;
        }
        return match;
    }

    @Nullable
    static EntityHitResult interactionHit(ClientWorld world, ClientPlayerEntity player, ItemFrameEntity frame, double reach) {
        BlockPos pos = frame.getAttachedBlockPos();
        if (!world.getWorldBorder().contains(pos) || !DataManager.getRenderLayerRange().isPositionWithinRange(pos)
                || !player.canInteractWithEntity(frame, 0.0)) return null;
        Vec3d eye = player.getEyePos();
        Box box = frame.getBoundingBox();
        Direction facing = frame.getHorizontalFacing();
        Vec3d nearest = nearestOnFace(box, facing, eye);
        double range = Math.min(reach, player.getEntityInteractionRange());
        if (range <= 0 || box.squaredMagnitude(eye) > range * range
                || nearest.subtract(eye).dotProduct(Vec3d.of(facing.getVector())) >= 0) return null;

        // Prefer the real sightline. Off-axis printing still needs a visible point on this frame.
        Vec3d look = player.getRotationVector(MovementHandler.sentPitch(player.getPitch()),
                MovementHandler.sentYaw(player.getYaw()));
        Vec3d aimed = box.raycast(eye, eye.add(look.multiply(range))).orElse(null);
        if (aimed != null && eye.squaredDistanceTo(aimed) <= range * range && visible(world, player, eye, aimed))
            return new EntityHitResult(frame, aimed);
        if (eye.squaredDistanceTo(nearest) <= range * range && visible(world, player, eye, nearest))
            return new EntityHitResult(frame, nearest);
        for (double first : FACE_SAMPLES) {
            for (double second : FACE_SAMPLES) {
                Vec3d point = facePoint(box, facing, first, second);
                if (eye.squaredDistanceTo(point) <= range * range && visible(world, player, eye, point))
                    return new EntityHitResult(frame, point);
            }
        }
        return null;
    }

    static void interact(MinecraftClient client, ClientPlayerEntity player, EntityHitResult hit) {
        // Match MinecraftClient.doItemUse. A frame normally passes the location-specific
        // interaction, so the ordinary interaction completes the same click.
        Hand hand = Hand.MAIN_HAND;
        ActionResult result = client.interactionManager.interactEntityAtLocation(player, hit.getEntity(), hit, hand);
        if (!result.isAccepted()) result = client.interactionManager.interactEntity(player, hit.getEntity(), hand);
        if (result instanceof ActionResult.Success success && success.swingSource() == ActionResult.SwingSource.CLIENT) {
            player.swingHand(hand);
        }
    }

    private static boolean visible(ClientWorld world, ClientPlayerEntity player, Vec3d eye, Vec3d point) {
        return world.raycast(new RaycastContext(eye, point, RaycastContext.ShapeType.OUTLINE,
                RaycastContext.FluidHandling.NONE, player)).getType() == HitResult.Type.MISS;
    }

    @Nullable
    static BlockHitResult prepare(MinecraftClient client, WorldSchematic schematic, Target target, double reach) {
        ClientPlayerEntity player = client.player;
        ClientWorld world = client.world;
        BlockPos support = target.support();
        if (player == null || world == null || !world.isInBuildLimit(target.pos()) || !world.isInBuildLimit(support)
                || !world.getWorldBorder().contains(support)
                || !DataManager.getRenderLayerRange().isPositionWithinRange(target.pos())
                || !exists(schematic, target)) return null;

        BlockState supportState = world.getBlockState(support);
        // Folia 1.21.4 accepts solid supports, and repeaters/comparators on horizontal faces.
        if (!supportState.isSolid() && !(target.facing().getAxis().isHorizontal()
                && AbstractRedstoneGateBlock.isRedstoneGate(supportState))) return null;

        Box frameBox = frameBox(target);
        if (!world.isSpaceEmpty(frameBox) || !world.getEntitiesByClass(AbstractDecorationEntity.class, frameBox,
                decoration -> !decoration.isRemoved()).isEmpty()) return null;

        double maxReach = effectiveReach(player, reach);
        double reachSquared = maxReach * maxReach;
        Vec3d eye = player.getEyePos();
        Direction facing = target.facing();
        for (Box outline : supportState.getOutlineShape(world, support, ShapeContext.of(player)).getBoundingBoxes()) {
            Box face = outline.offset(support);
            // Include the nearest point so grazing the edge of interaction range does not
            // require reaching a fixed sample farther across the face.
            BlockHitResult closest = raycastSupport(world, player, eye, nearestOnFace(face, facing, eye),
                    support, facing, reachSquared);
            if (closest != null) return closest;
            for (double first : FACE_SAMPLES) {
                for (double second : FACE_SAMPLES) {
                    Vec3d point = facePoint(face, facing, first, second);
                    BlockHitResult hit = raycastSupport(world, player, eye, point, support, facing, reachSquared);
                    if (hit != null) return hit;
                }
            }
        }
        return null;
    }

    static boolean place(MinecraftClient client, Target target, BlockHitResult hit) {
        ClientPlayerEntity player = client.player;
        if (player == null || client.world == null || client.interactionManager == null
                || client.getNetworkHandler() == null
                || !hit.getBlockPos().equals(target.support()) || hit.getSide() != target.facing()
                || !ItemStack.areItemsAndComponentsEqual(player.getMainHandStack(), target.material())) return false;

        PlayerInput previousInput = player.input.playerInput;
        boolean temporarySneak = !previousInput.sneak() && needsSneak(client.world.getBlockState(hit.getBlockPos()));
        try {
            if (temporarySneak) new PresShift().send(client, player);
            ActionResult result = client.interactionManager.interactBlock(player, Hand.MAIN_HAND, hit);
            if (!result.isAccepted()) return false;
            player.swingHand(Hand.MAIN_HAND);
            return true;
        } finally {
            if (temporarySneak) {
                player.input.playerInput = previousInput;
                player.networkHandler.sendPacket(new PlayerInputC2SPacket(previousInput));
            }
        }
    }

    private static boolean needsSneak(BlockState support) {
        return support.hasBlockEntity() || support.getBlock() instanceof RespawnAnchorBlock
                || BlockHelper.interactiveBlocks.stream().anyMatch(type -> type.isInstance(support.getBlock()));
    }

    private static double effectiveReach(ClientPlayerEntity player, double reach) {
        return Math.max(0.0, Math.min(reach, player.getBlockInteractionRange()));
    }

    private static Box frameBox(Target target) {
        Direction.Axis axis = target.facing().getAxis();
        Vec3d center = Vec3d.ofCenter(target.pos()).offset(target.facing(), -0.46875);
        return Box.of(center, axis == Direction.Axis.X ? 0.0625 : 0.75,
                axis == Direction.Axis.Y ? 0.0625 : 0.75, axis == Direction.Axis.Z ? 0.0625 : 0.75);
    }

    @Nullable
    private static BlockHitResult raycastSupport(ClientWorld world, ClientPlayerEntity player, Vec3d eye, Vec3d point,
                                                 BlockPos support, Direction facing, double reachSquared) {
        Vec3d ray = point.subtract(eye);
        if (ray.lengthSquared() > reachSquared || ray.dotProduct(Vec3d.of(facing.getVector())) >= 0.0) return null;
        Vec3d end = point.add(ray.normalize().multiply(0.001));
        BlockHitResult hit = world.raycast(new RaycastContext(eye, end,
                RaycastContext.ShapeType.OUTLINE, RaycastContext.FluidHandling.NONE, player));
        return hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(support)
                && hit.getSide() == facing ? hit : null;
    }

    private static double insetClamp(double value, double min, double max) {
        double inset = (max - min) * 0.01;
        return MathHelper.clamp(value, min + inset, max - inset);
    }

    private static Vec3d nearestOnFace(Box box, Direction face, Vec3d eye) {
        Vec3d point = new Vec3d(insetClamp(eye.x, box.minX, box.maxX),
                insetClamp(eye.y, box.minY, box.maxY), insetClamp(eye.z, box.minZ, box.maxZ));
        return switch (face) {
            case WEST, EAST -> new Vec3d(face == Direction.WEST ? box.minX : box.maxX, point.y, point.z);
            case DOWN, UP -> new Vec3d(point.x, face == Direction.DOWN ? box.minY : box.maxY, point.z);
            case NORTH, SOUTH -> new Vec3d(point.x, point.y, face == Direction.NORTH ? box.minZ : box.maxZ);
        };
    }

    private static Vec3d facePoint(Box box, Direction face, double first, double second) {
        return switch (face) {
            case WEST, EAST -> new Vec3d(face == Direction.WEST ? box.minX : box.maxX,
                    MathHelper.lerp(first, box.minY, box.maxY), MathHelper.lerp(second, box.minZ, box.maxZ));
            case DOWN, UP -> new Vec3d(MathHelper.lerp(first, box.minX, box.maxX),
                    face == Direction.DOWN ? box.minY : box.maxY, MathHelper.lerp(second, box.minZ, box.maxZ));
            case NORTH, SOUTH -> new Vec3d(MathHelper.lerp(first, box.minX, box.maxX),
                    MathHelper.lerp(second, box.minY, box.maxY), face == Direction.NORTH ? box.minZ : box.maxZ);
        };
    }
}
