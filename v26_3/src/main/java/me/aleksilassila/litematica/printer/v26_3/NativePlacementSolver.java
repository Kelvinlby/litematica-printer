package me.aleksilassila.litematica.printer.v26_3;

import me.aleksilassila.litematica.printer.v26_3.config.PrinterConfig;
import me.aleksilassila.litematica.printer.v26_3.implementation.NativePlacementContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.BlockItemStateProperties;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.AnvilBlock;
import net.minecraft.world.level.block.BambooStalkBlock;
import net.minecraft.world.level.block.BeehiveBlock;
import net.minecraft.world.level.block.BigDripleafBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BrewingStandBlock;
import net.minecraft.world.level.block.ButtonBlock;
import net.minecraft.world.level.block.CakeBlock;
import net.minecraft.world.level.block.CandleBlock;
import net.minecraft.world.level.block.CartographyTableBlock;
import net.minecraft.world.level.block.CaveVines;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.ChiseledBookShelfBlock;
import net.minecraft.world.level.block.ComparatorBlock;
import net.minecraft.world.level.block.ComposterBlock;
import net.minecraft.world.level.block.CrafterBlock;
import net.minecraft.world.level.block.CraftingTableBlock;
import net.minecraft.world.level.block.DaylightDetectorBlock;
import net.minecraft.world.level.block.DiodeBlock;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.DragonEggBlock;
import net.minecraft.world.level.block.DriedGhastBlock;
import net.minecraft.world.level.block.EndPortalFrameBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.FlowerBedBlock;
import net.minecraft.world.level.block.FlowerPotBlock;
import net.minecraft.world.level.block.GrindstoneBlock;
import net.minecraft.world.level.block.JukeboxBlock;
import net.minecraft.world.level.block.LeafLitterBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.LecternBlock;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.LoomBlock;
import net.minecraft.world.level.block.MossyCarpetBlock;
import net.minecraft.world.level.block.MultifaceBlock;
import net.minecraft.world.level.block.NoteBlock;
import net.minecraft.world.level.block.ObserverBlock;
import net.minecraft.world.level.block.SpeleothemBlock;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import net.minecraft.world.level.block.SculkCatalystBlock;
import net.minecraft.world.level.block.SculkSensorBlock;
import net.minecraft.world.level.block.SculkShriekerBlock;
import net.minecraft.world.level.block.SeaPickleBlock;
import net.minecraft.world.level.block.ShelfBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.SmithingTableBlock;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.StonecutterBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.TurtleEggBlock;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.block.state.properties.WallSide;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Evaluates native BlockItem placement independently of the camera/crosshair. */
public final class NativePlacementSolver {
    private static final double[] SAMPLES = {0.5, 0.25, 0.75};
    private static final float[] PITCHES = {30.0F, -30.0F, 75.0F, -75.0F};
    private static final float[] LOOK_UP = {-90.0F};
    private static final float[] LOOK_DOWN = {90.0F};
    private static final float[] LOOK_HORIZONTAL = {0.0F};
    private static final int[] MOVING_STEPS = {0, 1, -1, 2, -2, 3, -3, 4};
    private static final double[] SUPPORT_HEIGHTS = {0.98, 0.5, 0.02};
    private static final float[][] OMNI_ROTATIONS = createOmniRotations();
    // Hints only: every hit still runs BlockItem placement against the current
    // world. Never cache a successful block state across positions/worlds.
    private static final Map<BlockState, Rotation> ROTATION_HINTS = new LinkedHashMap<>(128, 0.75F, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<BlockState, Rotation> eldest) {
            return size() > 256;
        }
    };
    // These properties are produced by the environment or changed after placement.
    // They must not make a perfectly placeable stair, leaf or redstone block fail
    // every orientation test. Orientation and attachment properties remain strict.
    private static final Set<String> ENVIRONMENT_PROPERTIES = Set.of(
            "waterlogged", "powered", "power", "lit", "distance", "persistent",
            "note", "instrument", "age", "stage", "snowy", "occupied", "signal_fire",
            "extended", "triggered", "locked", "enabled", "delay", "in_wall", "bottom"
    );
    private static final Set<String> CONNECTION_PROPERTIES = Set.of("north", "south", "east", "west", "up", "down");
    private static final Set<String> ROTATION_PROPERTIES = Set.of(
            "facing", "horizontal_facing", "axis", "half", "type", "hinge", "orientation", "shape", "rotation"
    );

    private NativePlacementSolver() {
    }

    /** The next placement goal; multiface goals are resolved to one face by the solver. */
    public static BlockState placementTarget(BlockGetter current, BlockGetter schematic, BlockPos target, BlockState desired) {
        BlockState existing = current.getBlockState(target);
        if (existing.canBeReplaced()) desired = PlacementStages.initialTarget(desired);
        IntegerProperty count = stackCount(desired);
        if (count != null) {
            int placed = existing.is(desired.getBlock()) ? existing.getValue(count) : 0;
            return desired.setValue(count, Math.min(placed + 1, desired.getValue(count)));
        }
        if (desired.getBlock() instanceof SlabBlock && desired.getValue(SlabBlock.TYPE) == SlabType.DOUBLE
                && existing.canBeReplaced()) {
            return desired.setValue(SlabBlock.TYPE, SlabType.BOTTOM);
        }
        if (desired.getBlock() instanceof ChestBlock && desired.getValue(ChestBlock.TYPE) != ChestType.SINGLE) {
            Direction facing = desired.getValue(ChestBlock.FACING);
            ChestType type = desired.getValue(ChestBlock.TYPE);
            Direction connection = type == ChestType.LEFT ? facing.getClockWise() : facing.getCounterClockWise();
            BlockPos partner = target.relative(connection);
            BlockState plannedPartner = schematic.getBlockState(partner);
            // A double chest must start as a single chest. Require the exact
            // planned partner, so a malformed/partial schematic is not treated
            // as permission to ignore chest type everywhere.
            if (plannedPartner.is(desired.getBlock())
                    && plannedPartner.getValue(ChestBlock.FACING) == facing
                    && plannedPartner.getValue(ChestBlock.TYPE) == type.getOpposite()
                    && current.getBlockState(partner).canBeReplaced()) {
                return desired.setValue(ChestBlock.TYPE, ChestType.SINGLE);
            }
        }
        return desired;
    }

    public static boolean canCompleteSlab(BlockState current, BlockState desired) {
        return desired.getBlock() instanceof SlabBlock && current.is(desired.getBlock())
                && desired.getValue(SlabBlock.TYPE) == SlabType.DOUBLE && current.getValue(SlabBlock.TYPE) != SlabType.DOUBLE;
    }

    private static IntegerProperty stackCount(BlockState state) {
        if (state.getBlock() instanceof SnowLayerBlock) return SnowLayerBlock.LAYERS;
        if (state.getBlock() instanceof CandleBlock) return CandleBlock.CANDLES;
        if (state.getBlock() instanceof SeaPickleBlock) return SeaPickleBlock.PICKLES;
        if (state.getBlock() instanceof TurtleEggBlock) return TurtleEggBlock.EGGS;
        if (state.getBlock() instanceof FlowerBedBlock) return FlowerBedBlock.AMOUNT;
        if (state.getBlock() instanceof LeafLitterBlock) return BlockStateProperties.SEGMENT_AMOUNT;
        return null;
    }

    public static boolean canAddToStack(BlockState current, BlockState desired) {
        if (!current.is(desired.getBlock())) return false;
        IntegerProperty count = stackCount(desired);
        return count != null && current.getValue(count) < desired.getValue(count);
    }

    public static boolean canAddFaces(BlockState current, BlockState desired) {
        if (!NativeAttachment.hasFaces(desired) || !current.is(desired.getBlock())) return false;
        boolean missing = false;
        for (Direction direction : Direction.values()) {
            BooleanProperty face = MultifaceBlock.getFaceProperty(direction);
            if (!desired.hasProperty(face)) continue;
            // Repairing/removing an incorrect existing attachment is outside
            // placement. Only extend an exact subset of the schematic faces.
            if (current.getValue(face) && !desired.getValue(face)) return false;
            missing |= desired.getValue(face) && !current.getValue(face);
        }
        return missing;
    }

    /** Allow one new planned face, chosen from the hits that are reachable now. */
    public static boolean matchesNextPlacement(BlockGetter current, BlockPos target, BlockState desired, BlockState predicted) {
        if (!NativeAttachment.hasFaces(desired)) return statesMatch(desired, predicted);
        if (predicted == null || !predicted.is(desired.getBlock())) return false;
        BlockState before = current.getBlockState(target);
        boolean sameBlock = before.is(desired.getBlock());
        int added = 0;
        for (Direction direction : Direction.values()) {
            BooleanProperty face = MultifaceBlock.getFaceProperty(direction);
            if (!desired.hasProperty(face)) continue;
            boolean existing = sameBlock && before.getValue(face);
            if (existing && !predicted.getValue(face)) return false;
            if (predicted.getValue(face) && !desired.getValue(face)) return false;
            if (predicted.getValue(face) && !existing) added++;
        }
        return added == 1;
    }

    /** Ordinary blocks use no rotation; directional blocks use a movement-safe lattice. */
    public static Solution solveMoving(BlockPos target, BlockState desired, ItemStack stack,
                                       double reach, boolean allowAir, boolean sprinting) {
        if (!canSolve(target, stack)) return null;
        List<HitCandidate> hits = candidates(target, desired, reach, allowAir, true);
        Solution independent = hasKnownLookDirection(desired) ? null : solveAnyRotation(target, desired, stack, hits);
        if (independent != null) return independent;

        float baseYaw = Mth.wrapDegrees(Minecraft.getInstance().player.getYRot());
        List<Rotation> rotations = new ArrayList<>();
        Rotation hint = ROTATION_HINTS.get(desired);
        float[] pitches = pitchesFor(desired);
        // All eight input-equivalent turns remain available when sprinting.
        // MovementHandler can stop sprint for a side/backward-input tick.
        for (int step : MOVING_STEPS) {
            // Keep yaw unchanged for vertical blocks whenever possible. Small
            // turns also take precedence over a cached turn that stops sprint.
            if (step == 2 && hint != null) {
                rotations.add(new Rotation(Mth.wrapDegrees(baseYaw + hint.step() * 45.0F), hint.pitch(), hint.step()));
            }
            for (float pitch : pitches) {
                rotations.add(new Rotation(Mth.wrapDegrees(baseYaw + step * 45.0F), pitch, step));
            }
        }
        rotations.removeIf(rotation -> !MovementHandler.canRequestRotation(rotation.yaw(), rotation.pitch()));
        return remember(desired, solveRotations(target, desired, stack, hits, rotations));
    }

    /** Aim through the empty cell at the first visible support without interrupting sprint. */
    static Solution solveSprintingLeaf(BlockPos target, BlockState desired, ItemStack stack, double reach) {
        if (!canSolve(target, stack)) return null;
        LocalPlayer player = Minecraft.getInstance().player;
        reach = effectiveReach(reach);
        // Project only for planning. The actual click is raycast again after vanilla movement.
        Vec3 motion = player.getDeltaMovement();
        if (player.onGround()) {
            // Ground velocity already includes travelMidAir's drag. Recover the preceding
            // stride so that a newly visible support need not wait one more sprint tick.
            Block floor = player.level().getBlockState(player.getBlockPosBelowThatAffectsMyMovement()).getBlock();
            double drag = 0.91F * floor.getFriction();
            if (drag > 0) motion = motion.multiply(1 / drag, 0, 1 / drag);
        }
        Vec3 eye = player.getEyePosition().add(motion);
        AABB cell = new AABB(target);
        Vec3 start = new Vec3(eye.x, target.getY() + 0.5, eye.z);
        for (int step : MOVING_STEPS) {
            float yaw = player.getYRot() + step * 45.0F;
            if (!MovementHandler.canTurnForWater(player, yaw)) continue;
            Vec3 end = start.add(player.calculateViewVector(0, yaw).scale(reach + 2));
            Vec3 exit = cell.clip(end, start).orElse(null);
            if (exit == null) continue;
            double distance = exit.distanceTo(start);
            for (double height : SUPPORT_HEIGHTS) {
                float pitch = (float) Math.toDegrees(Math.atan2(eye.y - target.getY() - height, distance));
                Solution result = aimAtSupport(target, desired, stack, reach, eye, yaw, pitch, step);
                if (result != null) return result;
            }
            // If there is no wall behind the cell, try the floor just inside its far edge.
            if (eye.y > target.getY() && distance > 0.05) {
                float pitch = (float) Math.toDegrees(Math.atan2(eye.y - target.getY(), distance - 0.05));
                Solution result = aimAtSupport(target, desired, stack, reach, eye, yaw, pitch, step);
                if (result != null) return result;
            }
        }
        return null;
    }

    private static Solution aimAtSupport(BlockPos target, BlockState desired, ItemStack stack, double reach,
                                         Vec3 eye, float yaw, float pitch, int step) {
        Minecraft mc = Minecraft.getInstance();
        Vec3 end = eye.add(mc.player.calculateViewVector(pitch, yaw).scale(reach));
        BlockHitResult hit = mc.level.clip(new ClipContext(eye, end,
                ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player));
        if (hit.getType() != HitResult.Type.BLOCK || !hit.getBlockPos().relative(hit.getDirection()).equals(target)) return null;
        BlockState support = mc.level.getBlockState(hit.getBlockPos());
        if (support.canBeReplaced() || !canClick(support) || !validHit(target, eye, hit, reach)
                || Printer.hasPendingBlockOnRay(eye, hit.getLocation())) return null;
        BlockState predicted = simulate(target, stack, hit, yaw, pitch);
        if (!matchesNextPlacement(mc.level, target, desired, predicted)) return null;
        return new Solution(hit, predicted, yaw, pitch, step, false, false, true);
    }

    /** Reuses one already selected server rotation for the rest of a batch. */
    public static Solution solveMovingAtRotation(BlockPos target, BlockState desired, ItemStack stack,
                                                 double reach, boolean allowAir, boolean sprinting,
                                                 float yaw, float pitch) {
        if (!canSolve(target, stack)) return null;
        return solveRotations(target, desired, stack, candidates(target, desired, reach, allowAir, true),
                List.of(new Rotation(yaw, pitch, 0)));
    }

    /** Standing still has no movement lattice constraint and covers every direction bin. */
    public static Solution solveStationary(BlockPos target, BlockState desired, ItemStack stack,
                                           double reach, boolean allowAir) {
        if (!canSolve(target, stack)) return null;
        List<HitCandidate> hits = candidates(target, desired, reach, allowAir, true);
        Solution independent = hasKnownLookDirection(desired) ? null : solveAnyRotation(target, desired, stack, hits);
        if (independent != null) return independent;

        List<Rotation> rotations = new ArrayList<>();
        Rotation hint = ROTATION_HINTS.get(desired);
        if (hint != null) rotations.add(hint);
        if (hasKnownLookDirection(desired)) {
            Direction look = requiredLook(desired);
            float yaw = switch (look) {
                case SOUTH -> 0.0F;
                case WEST -> 90.0F;
                case NORTH -> 180.0F;
                case EAST -> -90.0F;
                default -> Minecraft.getInstance().player.getYRot();
            };
            rotations.add(new Rotation(yaw, pitchesFor(desired)[0], 0));
        }
        for (float[] rotation : OMNI_ROTATIONS) {
            rotations.add(new Rotation(rotation[0], rotation[1], 0));
        }
        // Standing signs, banners and skulls use a 16-step yaw property.
        if (desired.getProperties().stream().anyMatch(property -> property.getName().equals("rotation"))) {
            for (int step = 0; step < 16; step++) {
                if (step % 4 == 0) continue;
                for (float pitch : PITCHES) rotations.add(new Rotation(step * 22.5F, pitch, 0));
            }
        }
        rotations.removeIf(rotation -> !MovementHandler.canRequestRotation(rotation.yaw(), rotation.pitch()));
        return remember(desired, solveRotations(target, desired, stack, hits, rotations));
    }

    private static boolean hasKnownLookDirection(BlockState desired) {
        if (PrinterConfig.PRINTER_IGNORE_ROTATION.getBooleanValue()) return false;
        Block block = desired.getBlock();
        return block instanceof PistonBaseBlock || block instanceof DispenserBlock || block instanceof ObserverBlock;
    }

    private static float[] pitchesFor(BlockState desired) {
        if (!hasKnownLookDirection(desired)) return PITCHES;
        Direction look = requiredLook(desired);
        return look == Direction.UP ? LOOK_UP : look == Direction.DOWN ? LOOK_DOWN : LOOK_HORIZONTAL;
    }

    private static Direction requiredLook(BlockState desired) {
        Direction facing = desired.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.FACING);
        // Observer's detecting face follows the look; pistons/dispensers face
        // back toward the player. Both still use the real BlockItem validator.
        return desired.getBlock() instanceof ObserverBlock ? facing : facing.getOpposite();
    }

    private static Solution remember(BlockState desired, Solution solution) {
        if (solution != null && !solution.anyRotation()) {
            ROTATION_HINTS.put(desired, new Rotation(solution.yaw(), solution.pitch(), solution.yawStep()));
        }
        return solution;
    }

    /** Rotation-independent target click or an explicit attachment or border support. */
    public static Solution solveAnyRotation(BlockPos target, BlockState desired, ItemStack stack, double reach) {
        if (!canSolve(target, stack)) return null;
        return solveAnyRotation(target, desired, stack, candidates(target, desired, reach, true, false));
    }

    private static Solution solveAnyRotation(BlockPos target, BlockState desired, ItemStack stack,
                                              List<HitCandidate> hits) {
        LocalPlayer player = Minecraft.getInstance().player;
        for (HitCandidate candidate : hits) {
            BlockState predicted = simulate(target, stack, candidate.hit(), player.getYRot(), player.getXRot());
            if (!matchesNextPlacement(Minecraft.getInstance().level, target, desired, predicted)) continue;
            BlockState stableTarget = NativeAttachment.hasFaces(desired) ? predicted : desired;
            boolean stable = true;
            for (float[] rotation : OMNI_ROTATIONS) {
                if (!statesMatch(stableTarget, simulate(target, stack, candidate.hit(), rotation[0], rotation[1]))) {
                    stable = false;
                    break;
                }
            }
            if (stable) {
                return new Solution(candidate.hit(), predicted, player.getYRot(), player.getXRot(),
                        0, candidate.airPlace(), true);
            }
        }
        return null;
    }

    private static Solution solveRotations(BlockPos target, BlockState desired, ItemStack stack,
                                           List<HitCandidate> hits, List<Rotation> rotations) {
        // Each hit gets every rotation bin before moving to another sample.
        // The old shared counter could exhaust itself on the first yaws and
        // never test the direction needed for this block. This finite search
        // has no mutable, cross-target budget and stops on the first match.
        for (HitCandidate candidate : hits) {
            for (Rotation rotation : rotations) {
                BlockState result = simulate(target, stack, candidate.hit(), rotation.yaw(), rotation.pitch());
                if (!matchesNextPlacement(Minecraft.getInstance().level, target, desired, result)) continue;
                BlockState stableTarget = NativeAttachment.hasFaces(desired) ? result : desired;
                // Avoid nearest-direction boundaries while the player is moving.
                if (!statesMatch(stableTarget, simulate(target, stack, candidate.hit(), rotation.yaw() - 1.0F, rotation.pitch()))
                        || !statesMatch(stableTarget, simulate(target, stack, candidate.hit(), rotation.yaw() + 1.0F, rotation.pitch()))) continue;
                return new Solution(candidate.hit(), result, rotation.yaw(), rotation.pitch(),
                        rotation.step(), candidate.airPlace(), false);
            }
        }
        return null;
    }

    /** Rechecks a queued hit at the rotation actually sent to the server. */
    public static Solution revalidate(BlockPos target, BlockState desired, ItemStack stack, Solution solution,
                                       double reach, float yaw, float pitch) {
        if (solution == null || !canSolve(target, stack)) return null;
        Minecraft mc = Minecraft.getInstance();
        if (solution.aimedSupport()) {
            return aimAtSupport(target, desired, stack, effectiveReach(reach), mc.player.getEyePosition(),
                    yaw, pitch, solution.yawStep());
        }
        BlockHitResult hit = solution.hit();
        if (canClick(mc.level.getBlockState(hit.getBlockPos()))
                && validHit(target, mc.player.getEyePosition(), hit, effectiveReach(reach))) {
            BlockState predicted = simulate(target, stack, hit, yaw, pitch);
            if (matchesNextPlacement(mc.level, target, desired, predicted)
                    && (!NativeAttachment.hasFaces(desired) || statesMatch(desired, predicted))) {
                return new Solution(hit, predicted, yaw, pitch, solution.yawStep(), solution.airPlace(), solution.anyRotation());
            }
        }
        // The player may cross a face plane between preparation and movement.
        // Rebuild the hit at the new eyes, preserving the already-sent angles.
        // Reusing the old point alone needlessly dropped a whole moving batch.
        Solution refreshed = solveRotations(target, desired, stack,
                candidates(target, desired, reach, solution.airPlace(), true), List.of(new Rotation(yaw, pitch, solution.yawStep())));
        if (refreshed != null && NativeAttachment.hasFaces(desired) && !statesMatch(desired, refreshed.predicted())) return null;
        return refreshed == null ? null : new Solution(refreshed.hit(), refreshed.predicted(), yaw, pitch,
                solution.yawStep(), refreshed.airPlace(), solution.anyRotation());
    }

    public static Solution revalidate(BlockPos target, BlockState desired, ItemStack stack, Solution solution, double reach) {
        return solution == null ? null : revalidate(target, desired, stack, solution, reach, solution.yaw(), solution.pitch());
    }

    private static boolean canSolve(BlockPos target, ItemStack stack) {
        Minecraft mc = Minecraft.getInstance();
        return mc.player != null && mc.level != null && !stack.isEmpty() && stack.getItem() instanceof BlockItem
                && mc.level.isInWorldBounds(target) && withinPlacementBorder(mc.level.getWorldBorder(), target)
                && BlockHelper.canReplaceFluid(mc.level.getBlockState(target));
    }

    /** The outer row must have a face-adjacent inside cell; diagonal corners do not qualify. */
    private static boolean withinPlacementBorder(WorldBorder border, BlockPos target) {
        if (border.isWithinBounds(target)) return true;
        for (Direction side : Direction.Plane.HORIZONTAL) {
            if (border.isWithinBounds(target.relative(side))) return true;
        }
        return false;
    }

    private static double effectiveReach(double reach) {
        return Math.max(0.0, Math.min(reach, Minecraft.getInstance().player.blockInteractionRange()));
    }

    private static List<HitCandidate> candidates(BlockPos target, BlockState desired, double configuredReach,
                                                  boolean allowAir, boolean allowSupports) {
        Minecraft mc = Minecraft.getInstance();
        Vec3 eye = mc.player.getEyePosition();
        double reach = effectiveReach(configuredReach);
        List<HitCandidate> result = new ArrayList<>();
        WorldBorder border = mc.level.getWorldBorder();
        if (!border.isWithinBounds(target)) {
            // Vanilla checks the clicked cell against the border, then offsets
            // the placement into its neighbor. Air at the inside cell would be
            // replaced in place, so this route always needs an existing support.
            // It also serves rotation-independent native placement (allowSupports=false).
            for (Direction side : Direction.Plane.HORIZONTAL) {
                BlockPos support = target.relative(side);
                if (!border.isWithinBounds(support)) continue;
                BlockState state = mc.level.getBlockState(support);
                if (!state.canBeReplaced() && canClick(state) && !state.getShape(mc.level, support).isEmpty()) {
                    addFace(result, target, eye, support, side.getOpposite(), false, reach);
                }
            }
            return result;
        }
        // Target-position interaction is the native airplace path. A local
        // inside=true flag is unnecessary and would differ from the wire hit.
        BlockState targetState = mc.level.getBlockState(target);
        if (canAddFaces(targetState, desired)) {
            for (Direction face : Direction.values()) addFace(result, target, eye, target, face, false, reach);
            // Clicking a missing face's support makes vanilla prioritize that
            // attachment independently of look. This also serves the legacy
            // rotation-independent top-up guide.
            for (Direction direction : Direction.values()) {
                BooleanProperty face = MultifaceBlock.getFaceProperty(direction);
                if (!desired.hasProperty(face) || !desired.getValue(face) || targetState.getValue(face)) continue;
                BlockPos support = target.relative(direction);
                BlockState supportState = mc.level.getBlockState(support);
                if (!supportState.canBeReplaced() && canClick(supportState)) {
                    addFace(result, target, eye, support, direction.getOpposite(), false, reach);
                }
            }
            return result;
        }
        if (canAddToStack(targetState, desired)) {
            // Click the actual outline of the stack. Snow in particular requires its upper face.
            for (var box : targetState.getShape(mc.level, target).toAabbs()) {
                Vec3 center = box.move(target).getCenter();
                for (Direction face : Direction.values()) {
                    Vec3 sample = center.add(face.getStepX() * box.getXsize() / 2,
                            face.getStepY() * box.getYsize() / 2, face.getStepZ() * box.getZsize() / 2);
                    if (!hasOutlinePoint(result, face, sample)) addHit(result, target, eye, target, face, sample, false, reach);
                }
            }
            return result;
        }
        // A real click on the schematic mount puts that support first in the item's
        // placement context. Clicking the empty target leaves the choice to the
        // server, where a preceding packet may already have added another support.
        Direction mountFace = targetState.canBeReplaced() ? NativeAttachment.preferredFace(desired) : null;
        if (mountFace != null) addSupport(result, target, eye, mountFace.getOpposite(), reach);
        // The leaf must exist before the bucket can fill it. Prefer a real support when
        // available so a rejected click on empty space cannot starve this second stage.
        boolean wetLeaves = desired.getBlock() instanceof LeavesBlock && desired.getValue(BlockStateProperties.WATERLOGGED);
        if (allowAir && targetState.canBeReplaced() && !wetLeaves) {
            for (Direction face : Direction.values()) addFace(result, target, eye, target, face, true, reach);
        } else if ((allowSupports || canCompleteSlab(targetState, desired)) && targetState.getBlock() instanceof SlabBlock
                && targetState.getValue(SlabBlock.TYPE) != SlabType.DOUBLE) {
            // Slab.canReplace depends on the held slab, side and hit height.
            // Let the real context validate each same-position merge.
            for (Direction face : Direction.values()) addFace(result, target, eye, target, face, false, reach);
        }
        if (allowSupports || wetLeaves) {
            for (Direction side : Direction.values()) {
                if (side.getOpposite() != mountFace) addSupport(result, target, eye, side, reach);
            }
        }
        if (wetLeaves && allowAir && targetState.canBeReplaced()) {
            for (Direction face : Direction.values()) addFace(result, target, eye, target, face, true, reach);
        }
        return result;
    }

    static boolean hasClickableSupport(BlockPos target) {
        for (Direction side : Direction.values()) {
            if (isSupport(target.relative(side))) return true;
        }
        return false;
    }

    private static boolean isSupport(BlockPos support) {
        var world = Minecraft.getInstance().level;
        BlockState state = world.getBlockState(support);
        return !state.canBeReplaced() && canClick(state) && !state.getShape(world, support).isEmpty();
    }

    private static void addSupport(List<HitCandidate> hits, BlockPos target, Vec3 eye, Direction side, double reach) {
        BlockPos support = target.relative(side);
        if (isSupport(support)) {
            addFace(hits, target, eye, support, side.getOpposite(), false, reach);
        }
    }

    private static void addFace(List<HitCandidate> hits, BlockPos target, Vec3 eye, BlockPos block,
                                Direction face, boolean air, double reach) {
        Vec3 center = Vec3.atCenterOf(block).add(Vec3.atLowerCornerOf(face.getUnitVec3i()).scale(0.5));
        // Clamp eye coordinates onto the face first. This reaches
        // near edges without requiring the face centre to be inside reach.
        double eyeU = face.getAxis() == Direction.Axis.X ? eye.z - block.getZ() : eye.x - block.getX();
        double eyeV = face.getAxis() == Direction.Axis.Y ? eye.z - block.getZ() : eye.y - block.getY();
        Vec3 nearest = offset(center, face, Mth.clamp(eyeU, 0.05, 0.95) - 0.5,
                Mth.clamp(eyeV, 0.05, 0.95) - 0.5);
        boolean addedNearest = addHit(hits, target, eye, block, face, nearest, air, reach);
        // This block face is enumerated once. Only the eye projection can
        // coincide with one of its distinct grid points.
        for (double u : SAMPLES) {
            for (double v : SAMPLES) {
                Vec3 sample = offset(center, face, u - 0.5, v - 0.5);
                if (!addedNearest || nearest.distanceToSqr(sample) >= 1.0E-12) {
                    addHit(hits, target, eye, block, face, sample, air, reach);
                }
            }
        }
    }

    // All outline boxes here belong to one target. Their faces can overlap.
    private static boolean hasOutlinePoint(List<HitCandidate> hits, Direction face, Vec3 sample) {
        for (HitCandidate candidate : hits) {
            if (candidate.hit().getDirection() == face && candidate.hit().getLocation().distanceToSqr(sample) < 1.0E-12) return true;
        }
        return false;
    }

    private static boolean addHit(List<HitCandidate> hits, BlockPos target, Vec3 eye, BlockPos block, Direction face,
                                  Vec3 sample, boolean air, double reach) {
        BlockHitResult hit = new BlockHitResult(sample, face, block, false);
        if (!validHit(target, eye, hit, reach)) return false;
        hits.add(new HitCandidate(hit, air));
        return true;
    }

    private static boolean validHit(BlockPos target, Vec3 eye, BlockHitResult hit, double reach) {
        Minecraft mc = Minecraft.getInstance();
        WorldBorder border = mc.level.getWorldBorder();
        BlockPos clicked = hit.getBlockPos();
        if (!border.isWithinBounds(clicked)) return false;
        BlockState support = mc.level.getBlockState(clicked);
        boolean acrossBorder = !border.isWithinBounds(target);
        // Recheck the anchor as well as the goal after movement/world updates.
        // Never preserve a cached outside air click or extend from the outer row.
        if (acrossBorder && (hit.getDirection().getAxis() == Direction.Axis.Y
                || !clicked.relative(hit.getDirection()).equals(target) || support.canBeReplaced()
                || !canClick(support) || support.getShape(mc.level, clicked).isEmpty())) return false;
        double distanceSq = eye.distanceToSqr(hit.getLocation());
        if (distanceSq < 1.0E-6 || distanceSq > reach * reach) return false;
        // An air interaction's side is a placement input (e.g. hopper outlet),
        // not a visible surface of a solid block. All six sides must survive
        // both preparation and send-time validation. Solid supports retain the
        // configured face restriction. The border route deliberately uses the
        // outward face of an inside support, even from its hidden side.
        if (!acrossBorder && !support.canBeReplaced()
                && PrinterConfig.STRICT_BLOCK_FACE_CHECK.getBooleanValue()
                && eye.subtract(hit.getLocation()).dot(Vec3.atLowerCornerOf(hit.getDirection().getUnitVec3i())) <= 0) return false;
        if (!PrinterConfig.RAYCAST.getBooleanValue()) return true;

        Vec3 direction = hit.getLocation().subtract(eye);
        Vec3 end = hit.getLocation().add(direction.normalize().scale(0.001));
        BlockHitResult obstruction = mc.level.clip(new ClipContext(eye, end,
                ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player));
        // An air target has no outline to hit. A clear ray is still valid.
        if (obstruction.getType() == HitResult.Type.MISS) return mc.level.getBlockState(hit.getBlockPos()).canBeReplaced();
        return obstruction.getBlockPos().equals(clicked)
                && (acrossBorder || !PrinterConfig.RAYCAST_STRICT_BLOCK_HIT.getBooleanValue()
                        || obstruction.getDirection() == hit.getDirection());
    }

    private static boolean canClick(BlockState state) {
        if (state.canBeReplaced()) return true;
        Block block = state.getBlock();
        // No sneak packet is used by this path, so an interactive support
        // could consume UseOn instead of placing the item.
        return !state.hasBlockEntity() && !(block instanceof DoorBlock || block instanceof TrapDoorBlock
                || block instanceof FenceGateBlock || block instanceof ButtonBlock || block instanceof LeverBlock
                || block instanceof CraftingTableBlock || block instanceof AnvilBlock || block instanceof SmithingTableBlock
                || block instanceof StonecutterBlock || block instanceof GrindstoneBlock || block instanceof LoomBlock
                || block instanceof CartographyTableBlock || block instanceof NoteBlock || block instanceof ComposterBlock
                || block instanceof CakeBlock || block instanceof FlowerPotBlock || block instanceof DragonEggBlock
                || block instanceof RespawnAnchorBlock || block instanceof DiodeBlock);
    }

    private static BlockState simulate(BlockPos target, ItemStack stack, BlockHitResult hit, float yaw, float pitch) {
        BlockItem item = (BlockItem) stack.getItem();
        LocalPlayer player = Minecraft.getInstance().player;
        NativePlacementContext context = new NativePlacementContext(player, InteractionHand.MAIN_HAND, stack, hit, yaw, pitch);
        if (!context.canPlace() || !item.getBlock().isEnabled(context.getLevel().enabledFeatures())) return null;
        BlockPlaceContext placement = item.updatePlacementContext(context);
        if (placement == null || !placement.getClickedPos().equals(target)) return null;
        // Access-widened BlockItem method retains canPlace/collision gates and
        // subclass dispatch (wall torches/signs, scaffolding, tall blocks...).
        BlockState result = item.getPlacementState(placement);
        if (result == null) return null;
        return stack.getOrDefault(DataComponents.BLOCK_STATE, BlockItemStateProperties.EMPTY).apply(result);
    }

    private static float[][] createOmniRotations() {
        float[] yaws = {0.0F, 90.0F, 180.0F, -90.0F};
        float[][] result = new float[yaws.length * PITCHES.length][2];
        int i = 0;
        for (float pitch : PITCHES) for (float yaw : yaws) result[i++] = new float[]{yaw, pitch};
        return result;
    }

    private static Vec3 offset(Vec3 center, Direction face, double du, double dv) {
        return switch (face.getAxis()) {
            case X -> center.add(0.0, dv, du);
            case Y -> center.add(du, 0.0, dv);
            case Z -> center.add(du, dv, 0.0);
        };
    }

    /** Properties that cannot be required of the first ordinary item placement.
     * These are block-specific: geometry and unrecoverable natural flags stay strict.
     * Ignoring content here permits the empty shell, not automatic content restoration. */
    public static boolean isDeferredProperty(BlockState state, Property<?> property) {
        Block block = state.getBlock();
        String name = property.getName();
        if (block instanceof DaylightDetectorBlock) return property == DaylightDetectorBlock.INVERTED;
        if (block instanceof EndPortalFrameBlock) return property == EndPortalFrameBlock.HAS_EYE;
        if (block instanceof SpeleothemBlock) return property == SpeleothemBlock.THICKNESS;
        if (block instanceof BambooStalkBlock) return property == BambooStalkBlock.LEAVES;
        if (block instanceof ShelfBlock) return property == ShelfBlock.SIDE_CHAIN_PART;
        if (block instanceof LecternBlock) return property == LecternBlock.HAS_BOOK;
        if (block instanceof ChiseledBookShelfBlock) return name.startsWith("slot_") && name.endsWith("_occupied");
        if (block instanceof BrewingStandBlock) return name.startsWith("has_bottle_");
        if (block instanceof JukeboxBlock) return property == JukeboxBlock.HAS_RECORD;
        if (block instanceof BeehiveBlock) return property == BeehiveBlock.HONEY_LEVEL;
        if (block instanceof ComposterBlock) return property == ComposterBlock.LEVEL;
        if (block instanceof RespawnAnchorBlock) return property == RespawnAnchorBlock.CHARGE;
        if (block instanceof CakeBlock) return property == CakeBlock.BITES;
        if (block instanceof DriedGhastBlock) return name.equals("hydration");
        if (block instanceof SculkSensorBlock) return name.equals("sculk_sensor_phase");
        if (block instanceof SculkCatalystBlock) return name.equals("bloom");
        if (block instanceof SculkShriekerBlock) return name.equals("shrieking");
        if (block instanceof CrafterBlock) return name.equals("crafting");
        if (block instanceof CaveVines) return property == CaveVines.BERRIES;
        if (block instanceof BigDripleafBlock) return property == BlockStateProperties.TILT;
        if (block instanceof TurtleEggBlock) return property == TurtleEggBlock.HATCH;
        return false;
    }

    public static boolean statesMatch(BlockState desired, BlockState actual) {
        if (desired == null || actual == null) return false;
        if (TorchPlacement.isTorch(desired)) return TorchPlacement.matches(desired, actual);
        if (desired.getBlock() instanceof MossyCarpetBlock) {
            if (!actual.is(desired.getBlock())
                    || !desired.getValue(MossyCarpetBlock.BASE).equals(actual.getValue(MossyCarpetBlock.BASE))) return false;
            // A base's LOW side can grow TALL when the game creates an upper
            // frond after placement. The side itself must match the schematic.
            for (var side : MossyCarpetBlock.PROPERTY_BY_DIRECTION.values()) {
                if ((desired.getValue(side) == WallSide.NONE) != (actual.getValue(side) == WallSide.NONE)) return false;
            }
            return true;
        }
        // Planting bamboo starts as a shoot; subsequent growth/upper placement
        // changes it into bamboo. Never generalize this to arbitrary block types.
        if (desired.is(Blocks.BAMBOO) && actual.is(Blocks.BAMBOO_SAPLING)) return true;
        // Vine tips become body segments as the next segment is added. Both
        // are the same plant/material, and vanilla decides from its neighbors.
        if (desired.getBlock() != actual.getBlock()
                && !(desired.getBlock() instanceof CaveVines && actual.getBlock() instanceof CaveVines)) return false;
        for (Property<?> property : desired.getProperties()) {
            String name = property.getName();
            if (ENVIRONMENT_PROPERTIES.contains(name)) continue;
            if (isDeferredProperty(desired, property)) continue;
            // Placement establishes geometry first; the interaction guide
            // subsequently applies these mutable states after server updates.
            if (name.equals("open") && (desired.getBlock() instanceof DoorBlock
                    || desired.getBlock() instanceof TrapDoorBlock || desired.getBlock() instanceof FenceGateBlock)) continue;
            if (name.equals("mode") && desired.getBlock() instanceof ComparatorBlock) continue;
            if (name.equals("shape") && desired.getBlock() instanceof StairBlock) continue;
            if (PrinterConfig.PRINTER_IGNORE_ROTATION.getBooleanValue() && ROTATION_PROPERTIES.contains(name)
                    && !(name.equals("facing") && NativeAttachment.facingDeterminesMount(desired))) continue;
            if (CONNECTION_PROPERTIES.contains(name) && !NativeAttachment.hasFaces(desired)) continue;
            if (!actual.hasProperty(property) || !desired.getValue(property).equals(actual.getValue(property))) return false;
        }
        return true;
    }

    private record HitCandidate(BlockHitResult hit, boolean airPlace) {}
    private record Rotation(float yaw, float pitch, int step) {}

    public record Solution(BlockHitResult hit, BlockState predicted, float yaw, float pitch,
                           int yawStep, boolean airPlace, boolean anyRotation, boolean aimedSupport) {
        public Solution(BlockHitResult hit, BlockState predicted, float yaw, float pitch,
                        int yawStep, boolean airPlace, boolean anyRotation) {
            this(hit, predicted, yaw, pitch, yawStep, airPlace, anyRotation, false);
        }
    }
}
