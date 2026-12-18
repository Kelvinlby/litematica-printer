package me.aleksilassila.litematica.printer.v26_3;

import fi.dy.masa.litematica.data.DataManager;
import fi.dy.masa.litematica.world.WorldSchematic;
import me.aleksilassila.litematica.printer.v26_3.actions.PresShift;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundPlayerInputPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.decoration.HangingEntity;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.DiodeBlock;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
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
            return pos.relative(facing.getOpposite());
        }

        ItemStack material() {
            return (type == EntityTypes.GLOW_ITEM_FRAME ? Items.GLOW_ITEM_FRAME : Items.ITEM_FRAME).getDefaultInstance();
        }

        boolean onFace(ItemFrame frame) {
            return frame.getPos().equals(pos) && frame.getDirection() == facing;
        }
    }

    static List<Target> collect(WorldSchematic schematic, LocalPlayer player, double reach) {
        Vec3 eye = player.getEyePosition();
        // An item frame can overhang a face within reach while its own cell lies farther away.
        AABB area = new AABB(eye, eye).inflate(effectiveReach(player, reach) + 1.0);
        var layer = DataManager.getRenderLayerRange();
        return schematic.getEntitiesOfClass(ItemFrame.class, area, frame -> !frame.isRemoved()
                        && (frame.getType() == EntityTypes.ITEM_FRAME || frame.getType() == EntityTypes.GLOW_ITEM_FRAME)
                        && layer.isPositionWithinRange(frame.getPos()))
                .stream()
                .map(frame -> new Target(frame.getPos().immutable(), frame.getDirection(), frame.getType()))
                .distinct()
                .sorted(Comparator.comparingDouble(target -> eye.distanceToSqr(Vec3.atCenterOf(target.support()))))
                .toList();
    }

    static boolean exists(Level world, Target target) {
        return find(world, target) != null;
    }

    @Nullable
    static ItemFrame find(Level world, Target target) {
        var frames = world.getEntitiesOfClass(ItemFrame.class, new AABB(target.pos()),
                frame -> !frame.isRemoved() && target.onFace(frame));
        // Overlapping placements can project different contents on the same face.
        // Identical projections are harmless, but never pick a winner for conflicting ones.
        ItemFrame match = null;
        for (ItemFrame frame : frames) {
            if (frame.getType() != target.type()) return null;
            if (match != null && (match.getRotation() != frame.getRotation()
                    || !FrameItems.matches(match.getItem(), frame.getItem())))
                return null;
            match = frame;
        }
        return match;
    }

    @Nullable
    static EntityHitResult interactionHit(ClientLevel world, LocalPlayer player, ItemFrame frame, double reach) {
        BlockPos pos = frame.getPos();
        if (!world.getWorldBorder().isWithinBounds(pos) || !DataManager.getRenderLayerRange().isPositionWithinRange(pos)
                || !player.isWithinEntityInteractionRange(frame, 0.0)) return null;
        Vec3 eye = player.getEyePosition();
        AABB box = frame.getBoundingBox();
        Direction facing = frame.getDirection();
        Vec3 nearest = nearestOnFace(box, facing, eye);
        double range = Math.min(reach, player.entityInteractionRange());
        if (range <= 0 || box.distanceToSqr(eye) > range * range
                || nearest.subtract(eye).dot(Vec3.atLowerCornerOf(facing.getUnitVec3i())) >= 0) return null;

        // Prefer the real sightline. Off-axis printing still needs a visible point on this frame.
        Vec3 look = player.calculateViewVector(MovementHandler.sentPitch(player.getXRot()),
                MovementHandler.sentYaw(player.getYRot()));
        Vec3 aimed = box.clip(eye, eye.add(look.scale(range))).orElse(null);
        if (aimed != null && eye.distanceToSqr(aimed) <= range * range && visible(world, player, eye, aimed))
            return new EntityHitResult(frame, aimed);
        if (eye.distanceToSqr(nearest) <= range * range && visible(world, player, eye, nearest))
            return new EntityHitResult(frame, nearest);
        for (double first : FACE_SAMPLES) {
            for (double second : FACE_SAMPLES) {
                Vec3 point = facePoint(box, facing, first, second);
                if (eye.distanceToSqr(point) <= range * range && visible(world, player, eye, point))
                    return new EntityHitResult(frame, point);
            }
        }
        return null;
    }

    static void interact(Minecraft client, LocalPlayer player, EntityHitResult hit) {
        // Match Minecraft.startUseItem. Since 26.1 one interaction carries the hit
        // location; the client no longer sends a separate location-specific click.
        InteractionHand hand = InteractionHand.MAIN_HAND;
        InteractionResult result = client.gameMode.interact(player, hit.getEntity(), hit, hand);
        if (result instanceof InteractionResult.Success success && success.swingSource() == InteractionResult.SwingSource.PREDICTED) {
            player.swing(hand, player.getItemInHand(hand).getInteractAnimation(), false);
        }
    }

    private static boolean visible(ClientLevel world, LocalPlayer player, Vec3 eye, Vec3 point) {
        return world.clip(new ClipContext(eye, point, ClipContext.Block.OUTLINE,
                ClipContext.Fluid.NONE, player)).getType() == HitResult.Type.MISS;
    }

    @Nullable
    static BlockHitResult prepare(Minecraft client, WorldSchematic schematic, Target target, double reach) {
        LocalPlayer player = client.player;
        ClientLevel world = client.level;
        BlockPos support = target.support();
        if (player == null || world == null || !world.isInWorldBounds(target.pos()) || !world.isInWorldBounds(support)
                || !world.getWorldBorder().isWithinBounds(support)
                || !DataManager.getRenderLayerRange().isPositionWithinRange(target.pos())
                || !exists(schematic, target)) return null;

        BlockState supportState = world.getBlockState(support);
        // Folia 1.21.4 accepts solid supports, and repeaters/comparators on horizontal faces.
        if (!supportState.isSolid() && !(target.facing().getAxis().isHorizontal()
                && DiodeBlock.isDiode(supportState))) return null;

        AABB frameBox = frameBox(target);
        if (!world.noCollision(frameBox) || !world.getEntitiesOfClass(HangingEntity.class, frameBox,
                decoration -> !decoration.isRemoved()).isEmpty()) return null;

        double maxReach = effectiveReach(player, reach);
        double reachSquared = maxReach * maxReach;
        Vec3 eye = player.getEyePosition();
        Direction facing = target.facing();
        for (AABB outline : supportState.getShape(world, support, CollisionContext.of(player)).toAabbs()) {
            AABB face = outline.move(support);
            // Include the nearest point so grazing the edge of interaction range does not
            // require reaching a fixed sample farther across the face.
            BlockHitResult closest = raycastSupport(world, player, eye, nearestOnFace(face, facing, eye),
                    support, facing, reachSquared);
            if (closest != null) return closest;
            for (double first : FACE_SAMPLES) {
                for (double second : FACE_SAMPLES) {
                    Vec3 point = facePoint(face, facing, first, second);
                    BlockHitResult hit = raycastSupport(world, player, eye, point, support, facing, reachSquared);
                    if (hit != null) return hit;
                }
            }
        }
        return null;
    }

    static boolean place(Minecraft client, Target target, BlockHitResult hit) {
        LocalPlayer player = client.player;
        if (player == null || client.level == null || client.gameMode == null
                || client.getConnection() == null
                || !hit.getBlockPos().equals(target.support()) || hit.getDirection() != target.facing()
                || !ItemStack.isSameItemSameComponents(player.getMainHandItem(), target.material())) return false;

        Input previousInput = player.input.keyPresses;
        boolean temporarySneak = !previousInput.shift() && needsSneak(client.level.getBlockState(hit.getBlockPos()));
        try {
            if (temporarySneak) new PresShift().send(client, player);
            InteractionResult result = client.gameMode.useItemOn(player, InteractionHand.MAIN_HAND, hit);
            if (!result.consumesAction()) return false;
            player.swing(InteractionHand.MAIN_HAND, player.getMainHandItem().getInteractAnimation(), false);
            return true;
        } finally {
            if (temporarySneak) {
                player.input.keyPresses = previousInput;
                player.connection.send(new ServerboundPlayerInputPacket(previousInput));
            }
        }
    }

    private static boolean needsSneak(BlockState support) {
        return support.hasBlockEntity() || support.getBlock() instanceof RespawnAnchorBlock
                || BlockHelper.interactiveBlocks.stream().anyMatch(type -> type.isInstance(support.getBlock()));
    }

    private static double effectiveReach(LocalPlayer player, double reach) {
        return Math.max(0.0, Math.min(reach, player.blockInteractionRange()));
    }

    private static AABB frameBox(Target target) {
        Direction.Axis axis = target.facing().getAxis();
        Vec3 center = Vec3.atCenterOf(target.pos()).relative(target.facing(), -0.46875);
        return AABB.ofSize(center, axis == Direction.Axis.X ? 0.0625 : 0.75,
                axis == Direction.Axis.Y ? 0.0625 : 0.75, axis == Direction.Axis.Z ? 0.0625 : 0.75);
    }

    @Nullable
    private static BlockHitResult raycastSupport(ClientLevel world, LocalPlayer player, Vec3 eye, Vec3 point,
                                                 BlockPos support, Direction facing, double reachSquared) {
        Vec3 ray = point.subtract(eye);
        if (ray.lengthSqr() > reachSquared || ray.dot(Vec3.atLowerCornerOf(facing.getUnitVec3i())) >= 0.0) return null;
        Vec3 end = point.add(ray.normalize().scale(0.001));
        BlockHitResult hit = world.clip(new ClipContext(eye, end,
                ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
        return hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(support)
                && hit.getDirection() == facing ? hit : null;
    }

    private static double insetClamp(double value, double min, double max) {
        double inset = (max - min) * 0.01;
        return Mth.clamp(value, min + inset, max - inset);
    }

    private static Vec3 nearestOnFace(AABB box, Direction face, Vec3 eye) {
        Vec3 point = new Vec3(insetClamp(eye.x, box.minX, box.maxX),
                insetClamp(eye.y, box.minY, box.maxY), insetClamp(eye.z, box.minZ, box.maxZ));
        return switch (face) {
            case WEST, EAST -> new Vec3(face == Direction.WEST ? box.minX : box.maxX, point.y, point.z);
            case DOWN, UP -> new Vec3(point.x, face == Direction.DOWN ? box.minY : box.maxY, point.z);
            case NORTH, SOUTH -> new Vec3(point.x, point.y, face == Direction.NORTH ? box.minZ : box.maxZ);
        };
    }

    private static Vec3 facePoint(AABB box, Direction face, double first, double second) {
        return switch (face) {
            case WEST, EAST -> new Vec3(face == Direction.WEST ? box.minX : box.maxX,
                    Mth.lerp(first, box.minY, box.maxY), Mth.lerp(second, box.minZ, box.maxZ));
            case DOWN, UP -> new Vec3(Mth.lerp(first, box.minX, box.maxX),
                    face == Direction.DOWN ? box.minY : box.maxY, Mth.lerp(second, box.minZ, box.maxZ));
            case NORTH, SOUTH -> new Vec3(Mth.lerp(first, box.minX, box.maxX),
                    Mth.lerp(second, box.minY, box.maxY), face == Direction.NORTH ? box.minZ : box.maxZ);
        };
    }
}
