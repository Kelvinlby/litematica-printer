package me.aleksilassila.litematica.printer.v26_3;

import me.aleksilassila.litematica.printer.v26_3.config.PrinterConfig;
import me.aleksilassila.litematica.printer.v26_3.actions.PostAction;
import me.aleksilassila.litematica.printer.v26_3.actions.PrepareLook;
import me.aleksilassila.litematica.printer.v26_3.implementation.PrinterPlacementContext;
import me.aleksilassila.litematica.printer.v26_3.mixin.MixinAccessorClientPlayerEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.ClientInput;
import net.minecraft.client.player.KeyboardInput;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Abilities;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.flag.FeatureFlagSet;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.WallTorchBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.block.state.properties.ComparatorMode;
import net.minecraft.world.level.block.state.properties.DoorHingeSide;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import sun.misc.Unsafe;

import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Exercises public solver entrypoints using real BlockItems and blocks.
 * Only world storage, player state and the network sink are headless fixtures;
 * candidate enumeration, context construction, placement and revalidation are
 * production code. This does not emulate a remote server or anti-cheat.
 */
public final class NativePlacementSolverChecks {
    private static int assertions;
    private static int solutions;
    private static int familySolutions;
    private static Method speedFactors;
    private static Method toVelocity;

    private NativePlacementSolverChecks() {}

    public static int run() throws Exception {
        assertions = 0;
        solutions = 0;
        familySolutions = 0;
        speedFactors = LocalPlayer.class.getDeclaredMethod("modifyInputSpeedForSquareMovement", Vec2.class);
        speedFactors.setAccessible(true);
        toVelocity = Entity.class.getDeclaredMethod("getInputVector", Vec3.class, float.class, float.class);
        toVelocity.setAccessible(true);
        Minecraft previous = Minecraft.getInstance();
        boolean raycast = PrinterConfig.RAYCAST.getBooleanValue();
        boolean ignoreRotation = PrinterConfig.PRINTER_IGNORE_ROTATION.getBooleanValue();
        try (Fixture fixture = new Fixture()) {
            PrinterConfig.RAYCAST.setBooleanValue(false);
            PrinterConfig.PRINTER_IGNORE_ROTATION.setBooleanValue(false);
            checkSixDirections(fixture);
            checkAllOctants(fixture);
            checkFaceAndHalfFamilies(fixture);
            checkOtherDirectionalFamilies(fixture);
            checkTorchAttachments(fixture);
            fixture.configure(Blocks.STONE, 0, 0, Motion.STILL);
            assertions += TorchPlacementChecks.run(fixture.client, fixture.world.blocks, fixture.unsafe);
            checkChestStages(fixture);
            checkSlabStages(fixture);
            fixture.configure(Blocks.STONE, 0, 0, Motion.STILL);
            assertions += StackedPlacementChecks.run(fixture.client, fixture.world.blocks, fixture.unsafe);
            fixture.configure(Blocks.STONE, 0, 0, Motion.STILL);
            assertions += InitialPlacementChecks.run(fixture.client, fixture.world.blocks, fixture.unsafe);
            fixture.configure(Blocks.STONE, 0, 0, Motion.STILL);
            assertions += BasicPlacementStageChecks.run(fixture.client, fixture.world.blocks, fixture.unsafe);
            checkHiddenSlabMerges(fixture);
            checkTrapdoorsAndLevers(fixture);
            checkDoorHinges(fixture);
            checkStandingSigns(fixture);
            checkRevalidationAndRejection(fixture);
            checkWorldBorderPlacements(fixture);
            checkNativeCameraIsolation(fixture);
            checkSprintTapProtection(fixture);
            checkAirborneAndJumpRotation(fixture);
            checkWaterTurn(fixture);
            checkSprintingLeaf(fixture);
            checkLegacyCameraAndPacketCache(fixture);
            System.out.println("Native solver checks passed: " + solutions
                    + " complete six-way solutions; " + familySolutions + " additional directional/attachment solutions; "
                    + assertions + " solver/movement assertions.");
        } finally {
            set(Minecraft.class, null, "instance", previous);
            PrinterConfig.RAYCAST.setBooleanValue(raycast);
            PrinterConfig.PRINTER_IGNORE_ROTATION.setBooleanValue(ignoreRotation);
            MovementHandler.clearRotation();
        }
        return assertions;
    }

    private static void checkSixDirections(Fixture fixture) throws Exception {
        Block[] blocks = {Blocks.PISTON, Blocks.STICKY_PISTON, Blocks.DISPENSER, Blocks.OBSERVER};
        // These are six different target locations, independently of the six
        // desired block orientations. None intersects the player's body.
        BlockPos[] targets = {
                new BlockPos(0, 65, 3), new BlockPos(0, 65, -3),
                new BlockPos(3, 65, 0), new BlockPos(-3, 65, 0),
                new BlockPos(0, 68, 0), new BlockPos(0, 62, 0)
        };
        float[] yaws = {-179.0F, -91.0F, -37.0F, 0.0F, 23.0F, 89.0F, 175.0F};
        float[] pitches = {-82.0F, 13.0F, 78.0F};
        for (Block block : blocks) {
            for (BlockPos target : targets) {
                for (Direction facing : Direction.values()) {
                    BlockState desired = block.defaultBlockState().setValue(BlockStateProperties.FACING, facing);
                    for (float yaw : yaws) {
                        for (float pitch : pitches) {
                            for (Motion motion : Motion.values()) {
                                fixture.configure(block, yaw, pitch, motion);
                                verifySolution(fixture, target, desired, motion);
                            }
                        }
                    }
                }
            }
        }
    }

    private static void checkAllOctants(Fixture fixture) throws Exception {
        // All 26 adjacent spatial directions, including edge/corner targets,
        // remain independent of both piston facing and the user's camera.
        BlockPos origin = new BlockPos(0, 65, 0);
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (dx == 0 && dy == 0 && dz == 0) continue;
                    BlockPos target = origin.offset(dx * 2, dy * 2, dz * 2);
                    for (Direction facing : Direction.values()) {
                        for (Motion motion : Motion.values()) {
                            fixture.configure(Blocks.PISTON, 41.25F, -56.0F, motion);
                            verifySolution(fixture, target,
                                    Blocks.PISTON.defaultBlockState().setValue(BlockStateProperties.FACING, facing), motion);
                        }
                    }
                }
            }
        }
    }

    private static BlockPos[] familyTargets() {
        return new BlockPos[]{new BlockPos(0, 65, 3), new BlockPos(0, 65, -3),
                new BlockPos(3, 65, 0), new BlockPos(-3, 65, 0),
                new BlockPos(0, 68, 0), new BlockPos(0, 62, 0)};
    }

    private static void checkFaceAndHalfFamilies(Fixture fixture) throws Exception {
        for (BlockPos target : familyTargets()) {
            for (Motion motion : Motion.values()) {
                // Hopper output follows the clicked face, not yaw. UP is not
                // an allowed vanilla hopper state, so only its five values count.
                for (Direction facing : HopperBlock.FACING.getPossibleValues()) {
                    fixture.configure(Blocks.HOPPER, 23.0F, -51.0F, motion);
                    verifyFamilySolution(fixture, target,
                            Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, facing), motion);
                }
                for (SlabType type : new SlabType[]{SlabType.TOP, SlabType.BOTTOM}) {
                    fixture.configure(Blocks.STONE_SLAB, -37.0F, 78.0F, motion);
                    verifyFamilySolution(fixture, target,
                            Blocks.STONE_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, type), motion);
                }
                for (Direction facing : Direction.Plane.HORIZONTAL) {
                    for (Half half : Half.values()) {
                        fixture.configure(Blocks.OAK_STAIRS, -37.0F, 78.0F, motion);
                        verifyFamilySolution(fixture, target, Blocks.OAK_STAIRS.defaultBlockState()
                                .setValue(StairBlock.FACING, facing).setValue(StairBlock.HALF, half), motion);
                    }
                }
            }
        }
    }

    private static void checkTorchAttachments(Fixture fixture) throws Exception {
        Block[][] torches = {{Blocks.TORCH, Blocks.WALL_TORCH},
                {Blocks.REDSTONE_TORCH, Blocks.REDSTONE_WALL_TORCH},
                {Blocks.SOUL_TORCH, Blocks.SOUL_WALL_TORCH}};
        for (Block[] torch : torches) {
            for (BlockPos target : familyTargets()) {
                for (Motion motion : Motion.values()) {
                    fixture.configure(torch[0], 23.0F, -51.0F, motion);
                    fixture.world.blocks.put(target.below(), Blocks.STONE.defaultBlockState());
                    NativePlacementSolver.Solution floor = verifyFamilySolution(fixture, target,
                            torch[0].defaultBlockState(), motion);
                    fixture.world.blocks.remove(target.below());
                    check(NativePlacementSolver.revalidate(target, torch[0].defaultBlockState(),
                                    fixture.player.heldStack, floor, 4.5) == null,
                            "Standing torch survived removal of its required floor support");
                    for (Direction facing : Direction.Plane.HORIZONTAL) {
                        fixture.configure(torch[0], 23.0F, -51.0F, motion);
                        fixture.world.blocks.put(target.relative(facing.getOpposite()), Blocks.STONE.defaultBlockState());
                        BlockState desired = torch[1].defaultBlockState().setValue(WallTorchBlock.FACING, facing);
                        NativePlacementSolver.Solution wall = verifyFamilySolution(fixture, target, desired, motion);
                        fixture.world.blocks.clear();
                        check(NativePlacementSolver.revalidate(target, desired,
                                        fixture.player.heldStack, wall, 4.5) == null,
                                "Wall torch survived removal of its required wall support: " + desired);
                    }
                }
            }
        }
        // With multiple valid attachments present, the chosen floor/wall
        // variant and wall direction must still match the schematic exactly.
        BlockPos enclosedTarget = new BlockPos(2, 65, 0);
        for (Block[] torch : torches) {
            for (Motion motion : Motion.values()) {
                List<BlockState> variants = new ArrayList<>();
                variants.add(torch[0].defaultBlockState());
                for (Direction facing : Direction.Plane.HORIZONTAL) {
                    variants.add(torch[1].defaultBlockState().setValue(WallTorchBlock.FACING, facing));
                }
                for (BlockState desired : variants) {
                    fixture.configure(torch[0], 23.0F, -51.0F, motion);
                    for (Direction side : Direction.values()) {
                        fixture.world.blocks.put(enclosedTarget.relative(side), Blocks.STONE.defaultBlockState());
                    }
                    verifyFamilySolution(fixture, enclosedTarget, desired, motion);
                }
            }
        }
        // An airplace packet does not suspend vanilla support requirements.
        for (Block[] torch : torches) {
            fixture.configure(torch[0], 23.0F, -51.0F, Motion.STILL);
            BlockPos target = new BlockPos(2, 65, 0);
            check(NativePlacementSolver.solveStationary(target, torch[0].defaultBlockState(),
                            fixture.player.heldStack, 4.5, true) == null,
                    "Unsupported floor torch was accepted");
            for (Direction facing : Direction.Plane.HORIZONTAL) {
                check(NativePlacementSolver.solveStationary(target,
                                torch[1].defaultBlockState().setValue(WallTorchBlock.FACING, facing),
                                fixture.player.heldStack, 4.5, true) == null,
                        "Unsupported wall torch was accepted: " + facing);
            }
        }
    }

    private static void checkOtherDirectionalFamilies(Fixture fixture) throws Exception {
        for (BlockPos target : familyTargets()) {
            for (Motion motion : Motion.values()) {
                for (Block pillar : new Block[]{Blocks.OAK_LOG, Blocks.IRON_CHAIN}) {
                    for (Direction.Axis axis : Direction.Axis.values()) {
                        fixture.configure(pillar, 23.0F, -51.0F, motion);
                        verifyFamilySolution(fixture, target,
                                pillar.defaultBlockState().setValue(BlockStateProperties.AXIS, axis), motion);
                    }
                }
                for (Direction facing : Direction.values()) {
                    fixture.configure(Blocks.SHULKER_BOX, 23.0F, -51.0F, motion);
                    verifyFamilySolution(fixture, target,
                            Blocks.SHULKER_BOX.defaultBlockState().setValue(BlockStateProperties.FACING, facing), motion);
                }
                for (Direction facing : Direction.Plane.HORIZONTAL) {
                    fixture.configure(Blocks.FURNACE, 23.0F, -51.0F, motion);
                    verifyFamilySolution(fixture, target,
                            Blocks.FURNACE.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, facing), motion);
                }
            }
        }
    }

    private static void checkChestStages(Fixture fixture) throws Exception {
        BlockPos target = new BlockPos(0, 65, 2);
        FixtureWorld schematic = fixture.newWorld();
        for (Block block : new Block[]{Blocks.CHEST, Blocks.TRAPPED_CHEST}) {
            for (Direction facing : Direction.Plane.HORIZONTAL) {
                for (Motion motion : Motion.values()) {
                    fixture.configure(block, 23.0F, -51.0F, motion);
                    BlockState single = block.defaultBlockState().setValue(ChestBlock.FACING, facing);
                    verifyFamilySolution(fixture, target, single, motion);
                    // Either half can be placed first. The first real vanilla
                    // state is SINGLE; the second placement and vanilla neighbor
                    // update must then produce the exact two schematic halves.
                    for (ChestType firstType : new ChestType[]{ChestType.LEFT, ChestType.RIGHT}) {
                        fixture.configure(block, 23.0F, -51.0F, motion);
                        BlockState firstDesired = single.setValue(ChestBlock.TYPE, firstType);
                        Direction partnerSide = ChestBlock.getConnectedDirection(firstDesired);
                        BlockPos partner = target.relative(partnerSide);
                        BlockState secondDesired = single.setValue(ChestBlock.TYPE, firstType.getOpposite());
                        schematic.blocks.clear();
                        schematic.blocks.put(target, firstDesired);
                        schematic.blocks.put(partner, secondDesired);
                        BlockState firstStage = NativePlacementSolver.placementTarget(fixture.world, schematic, target, firstDesired);
                        check(firstStage.equals(single), "Double chest's first half did not stage as SINGLE");
                        NativePlacementSolver.Solution first = verifyFamilySolution(fixture, target, firstStage, motion);
                        fixture.world.blocks.put(target, first.predicted());
                        BlockState secondStage = NativePlacementSolver.placementTarget(fixture.world, schematic, partner, secondDesired);
                        check(secondStage.equals(secondDesired), "Second chest half lost its required LEFT/RIGHT type");
                        NativePlacementSolver.Solution second = verifyFamilySolution(fixture, partner, secondStage, motion);
                        fixture.world.blocks.put(partner, second.predicted());
                        BlockState updatedFirst = first.predicted().updateShape(fixture.world,
                                fixture.world, target, partnerSide, partner, second.predicted(), RandomSource.create(1));
                        check(updatedFirst.equals(firstDesired), "Vanilla neighbor update did not finish first chest half");
                    }
                    // A mismatched or missing schematic partner is not a valid
                    // excuse to silently drop the requested chest type.
                    fixture.configure(block, 23.0F, -51.0F, motion);
                    BlockState left = single.setValue(ChestBlock.TYPE, ChestType.LEFT);
                    schematic.blocks.clear();
                    schematic.blocks.put(target, left);
                    check(NativePlacementSolver.placementTarget(fixture.world, schematic, target, left).equals(left),
                            "Double chest staged without a matching schematic partner");
                    schematic.blocks.put(target.relative(ChestBlock.getConnectedDirection(left)),
                            single.setValue(ChestBlock.TYPE, ChestType.RIGHT).setValue(ChestBlock.FACING, facing.getOpposite()));
                    check(NativePlacementSolver.placementTarget(fixture.world, schematic, target, left).equals(left),
                            "Double chest staged with an incompatible partner facing");
                }
                fixture.configure(block, 23.0F, -51.0F, Motion.STILL);
                BlockState adjacentSingle = block.defaultBlockState().setValue(ChestBlock.FACING, facing);
                fixture.world.blocks.put(target.relative(facing.getClockWise()), adjacentSingle);
                fixture.player.sneaking = true;
                ((FixtureInput) fixture.player.input).set(new Input(false, false, false, false, false, true, false));
                verifyFamilySolution(fixture, target, adjacentSingle, Motion.STILL);
            }
        }
    }

    private static void checkSlabStages(Fixture fixture) throws Exception {
        boolean strict = PrinterConfig.STRICT_BLOCK_FACE_CHECK.getBooleanValue();
        try {
            PrinterConfig.STRICT_BLOCK_FACE_CHECK.setBooleanValue(true);
            checkVisibleSlabStages(fixture);
        } finally {
            PrinterConfig.STRICT_BLOCK_FACE_CHECK.setBooleanValue(strict);
        }
    }

    private static void checkVisibleSlabStages(Fixture fixture) throws Exception {
        FixtureWorld schematic = fixture.newWorld();
        BlockState desired = Blocks.STONE_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.DOUBLE);
        // Existing slabs are solid targets, so strict face checking still
        // applies. These four positions expose a real horizontal face for
        // merging either half without requiring a hidden solid-face click.
        for (BlockPos target : new BlockPos[]{new BlockPos(0, 65, 3), new BlockPos(0, 65, -3),
                new BlockPos(3, 65, 0), new BlockPos(-3, 65, 0)}) {
            for (Motion motion : Motion.values()) {
                fixture.configure(Blocks.STONE_SLAB, -37.0F, 78.0F, motion);
                schematic.blocks.clear();
                schematic.blocks.put(target, desired);
                BlockState firstStage = NativePlacementSolver.placementTarget(fixture.world, schematic, target, desired);
                check(firstStage.getValue(SlabBlock.TYPE) == SlabType.BOTTOM,
                        "Empty double slab target did not stage a lower half");
                NativePlacementSolver.Solution first = verifyFamilySolution(fixture, target, firstStage, motion);
                fixture.world.blocks.put(target, first.predicted());
                check(NativePlacementSolver.placementTarget(fixture.world, schematic, target, desired).equals(desired),
                        "Existing half slab never advanced to the DOUBLE stage");
                verifyFamilySolution(fixture, target, desired, motion);
                fixture.world.blocks.put(target, desired.setValue(SlabBlock.TYPE, SlabType.TOP));
                verifyFamilySolution(fixture, target, desired, motion);
            }
        }
    }

    private static void checkTrapdoorsAndLevers(Fixture fixture) throws Exception {
        BlockPos target = new BlockPos(2, 65, 0);
        for (Motion motion : Motion.values()) {
            for (Direction facing : Direction.Plane.HORIZONTAL) {
                for (Half half : Half.values()) {
                    fixture.configure(Blocks.OAK_TRAPDOOR, 23.0F, -51.0F, motion);
                    verifyFamilySolution(fixture, target, Blocks.OAK_TRAPDOOR.defaultBlockState()
                            .setValue(TrapDoorBlock.FACING, facing).setValue(TrapDoorBlock.HALF, half), motion);
                    BlockState open = Blocks.OAK_TRAPDOOR.defaultBlockState().setValue(TrapDoorBlock.FACING, facing)
                            .setValue(TrapDoorBlock.HALF, half).setValue(TrapDoorBlock.OPEN, true);
                    NativePlacementSolver.Solution openingStage = motion == Motion.STILL
                            ? NativePlacementSolver.solveStationary(target, open, fixture.player.heldStack, 4.5, true)
                            : NativePlacementSolver.solveMoving(target, open, fixture.player.heldStack, 4.5, true, fixture.player.isSprinting());
                    check(openingStage != null && openingStage.predicted().equals(open.setValue(TrapDoorBlock.OPEN, false)),
                            "An open trapdoor schematic prevented its initial correctly oriented placement");
                }
                for (AttachFace attachment : AttachFace.values()) {
                    fixture.configure(Blocks.LEVER, 23.0F, -51.0F, motion);
                    Direction support = switch (attachment) {
                        case FLOOR -> Direction.DOWN;
                        case CEILING -> Direction.UP;
                        case WALL -> facing.getOpposite();
                    };
                    fixture.world.blocks.put(target.relative(support), Blocks.STONE.defaultBlockState());
                    verifyFamilySolution(fixture, target, Blocks.LEVER.defaultBlockState()
                            .setValue(BlockStateProperties.HORIZONTAL_FACING, facing).setValue(BlockStateProperties.ATTACH_FACE, attachment), motion);
                }
                fixture.configure(Blocks.COMPARATOR, 23.0F, -51.0F, motion);
                fixture.world.blocks.put(target.below(), Blocks.STONE.defaultBlockState());
                BlockState subtract = Blocks.COMPARATOR.defaultBlockState()
                        .setValue(BlockStateProperties.HORIZONTAL_FACING, facing).setValue(BlockStateProperties.MODE_COMPARATOR, ComparatorMode.SUBTRACT);
                NativePlacementSolver.Solution comparator = motion == Motion.STILL
                        ? NativePlacementSolver.solveStationary(target, subtract, fixture.player.heldStack, 4.5, true)
                        : NativePlacementSolver.solveMoving(target, subtract, fixture.player.heldStack, 4.5, true, fixture.player.isSprinting());
                check(comparator != null && comparator.predicted().equals(subtract.setValue(BlockStateProperties.MODE_COMPARATOR, ComparatorMode.COMPARE)),
                        "A subtract comparator schematic prevented its initial correctly oriented placement");
            }
        }
    }

    private static void checkHiddenSlabMerges(Fixture fixture) throws Exception {
        boolean strict = PrinterConfig.STRICT_BLOCK_FACE_CHECK.getBooleanValue();
        try {
            PrinterConfig.STRICT_BLOCK_FACE_CHECK.setBooleanValue(false);
            BlockState desired = Blocks.STONE_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.DOUBLE);
            for (BlockPos target : familyTargets()) {
                for (Motion motion : Motion.values()) {
                    for (SlabType existing : new SlabType[]{SlabType.TOP, SlabType.BOTTOM}) {
                        fixture.configure(Blocks.STONE_SLAB, -37.0F, 78.0F, motion);
                        fixture.world.blocks.put(target, desired.setValue(SlabBlock.TYPE, existing));
                        verifyFamilySolution(fixture, target, desired, motion);
                    }
                }
            }
        } finally {
            PrinterConfig.STRICT_BLOCK_FACE_CHECK.setBooleanValue(strict);
        }
    }

    private static void checkStandingSigns(Fixture fixture) throws Exception {
        BlockPos target = new BlockPos(2, 65, 0);
        for (int rotation = 0; rotation < 16; rotation++) {
            fixture.configure(Blocks.OAK_SIGN, 23.0F, -51.0F, Motion.STILL);
            fixture.world.blocks.put(target.below(), Blocks.STONE.defaultBlockState());
            verifyFamilySolution(fixture, target,
                    Blocks.OAK_SIGN.defaultBlockState().setValue(BlockStateProperties.ROTATION_16, rotation), Motion.STILL);
        }
        for (Direction facing : Direction.Plane.HORIZONTAL) {
            for (Motion motion : Motion.values()) {
                fixture.configure(Blocks.OAK_SIGN, 23.0F, -51.0F, motion);
                fixture.world.blocks.put(target.relative(facing.getOpposite()), Blocks.STONE.defaultBlockState());
                verifyFamilySolution(fixture, target, Blocks.OAK_WALL_SIGN.defaultBlockState()
                        .setValue(BlockStateProperties.HORIZONTAL_FACING, facing), motion);
            }
        }
    }

    private static void checkDoorHinges(Fixture fixture) throws Exception {
        BlockPos target = new BlockPos(2, 65, 0);
        for (Block door : new Block[]{Blocks.OAK_DOOR, Blocks.IRON_DOOR}) {
            for (Direction facing : Direction.Plane.HORIZONTAL) {
                for (DoorHingeSide hinge : DoorHingeSide.values()) {
                    for (Motion motion : Motion.values()) {
                        fixture.configure(door, 23.0F, -51.0F, motion);
                        fixture.world.blocks.put(target.below(), Blocks.STONE.defaultBlockState());
                        BlockState desired = door.defaultBlockState().setValue(DoorBlock.FACING, facing).setValue(DoorBlock.HINGE, hinge);
                        NativePlacementSolver.Solution solution = verifyFamilySolution(fixture, target, desired, motion);
                        fixture.world.blocks.put(target.above(), Blocks.STONE.defaultBlockState());
                        check(NativePlacementSolver.revalidate(target, desired, fixture.player.heldStack, solution, 4.5) == null,
                                "Door placement ignored an occupied upper half");
                    }
                }
            }
        }
    }

    private static NativePlacementSolver.Solution verifyFamilySolution(Fixture fixture, BlockPos target,
                                                                       BlockState desired, Motion motion) throws Exception {
        FixturePlayer player = fixture.player;
        float yaw = player.getYRot();
        float pitch = player.getXRot();
        Input input = player.input.keyPresses;
        Vec2 movement = player.input.getMoveVector();
        NativePlacementSolver.Solution solution = motion == Motion.STILL
                ? NativePlacementSolver.solveStationary(target, desired, player.heldStack, 4.5, true)
                : NativePlacementSolver.solveMoving(target, desired, player.heldStack, 4.5, true, player.isSprinting());
        String context = desired + " target=" + target + " motion=" + motion;
        check(solution != null, "No directional/attachment solution: " + context);
        // Use exact equality here, not the solver's matcher; otherwise an
        // over-broad ignored-property list could make the regression pass.
        check(desired.equals(solution.predicted()), "Incorrect real vanilla placement state: " + context
                + " actual=" + solution.predicted());
        check(!solution.hit().isInside(), "Placement depended on a non-wire inside-block flag: " + context);
        check(player.getEyePosition().distanceToSqr(solution.hit().getLocation()) <= 4.5 * 4.5,
                "Family hit was outside real reach: " + context);
        check(MovementHandler.requestRotation(solution.yaw(), solution.pitch()),
                "Family solver chose an impossible movement rotation: " + context);
        MovementHandler.validateMovementInput(player);
        check(MovementHandler.hasRotation(), "Family rotation failed actual input validation: " + context);
        if (motion != Motion.STILL) {
            Input declared = MovementHandler.declaredInput(input);
            check(acceleration(input, yaw, MovementHandler.movementSpeedScale())
                            .distanceTo(acceleration(declared, solution.yaw(), 1.0F)) < 0.0003,
                    "Family placement changed movement acceleration: " + context);
        }
        NativePlacementSolver.Solution checked = NativePlacementSolver.revalidate(target, desired, player.heldStack,
                solution, 4.5, MovementHandler.serverYaw(Float.NaN), MovementHandler.serverPitch(Float.NaN));
        check(checked != null && desired.equals(checked.predicted()),
                "Family placement did not survive actual-angle revalidation: " + context);
        check(player.getYRot() == yaw && player.getXRot() == pitch, "Family placement moved the camera: " + context);
        check(player.input.keyPresses.equals(input) && player.input.getMoveVector().equals(movement),
                "Family placement changed local input: " + context);
        familySolutions++;
        MovementHandler.clearRotation();
        return solution;
    }

    private static void verifySolution(Fixture fixture, BlockPos target, BlockState desired,
                                       Motion motion) throws Exception {
        FixturePlayer player = fixture.player;
        float originalYaw = player.getYRot();
        float originalPitch = player.getXRot();
        Input originalInput = player.input.keyPresses;
        Vec2 originalMovement = player.input.getMoveVector();
        NativePlacementSolver.Solution solution = motion == Motion.STILL
                ? NativePlacementSolver.solveStationary(target, desired, player.heldStack, 4.5, true)
                : NativePlacementSolver.solveMoving(target, desired, player.heldStack, 4.5, true, player.isSprinting());
        String context = desired + " target=" + target + " camera=" + originalYaw + "," + originalPitch + " motion=" + motion;
        check(solution != null, "Public solver returned no solution: " + context);
        check(solution.predicted().getValue(BlockStateProperties.FACING) == desired.getValue(BlockStateProperties.FACING),
                "Solver returned the wrong facing: " + context);
        check(solution.hit().getBlockPos().equals(target) && solution.airPlace(),
                "Empty-world solution did not use target-position airplace: " + context);
        check(!solution.hit().isInside(), "Solver and wire disagree on inside-block flag: " + context);
        check(player.getEyePosition().distanceToSqr(solution.hit().getLocation()) <= 4.5 * 4.5,
                "Solver returned an out-of-range hit: " + context);
        check(!solution.anyRotation(), "Directional block incorrectly marked independent of rotation: " + context);
        check(MovementHandler.requestRotation(solution.yaw(), solution.pitch()),
                "Solver chose a rotation the movement handler cannot request: " + context);
        MovementHandler.validateMovementInput(player);
        check(MovementHandler.hasRotation(), "Movement validation discarded the chosen solution: " + context);
        check(sameYaw(MovementHandler.serverYaw(Float.NaN), solution.yaw())
                        && close(MovementHandler.serverPitch(Float.NaN), solution.pitch()),
                "Validated wire rotation differs from solver result: " + context);
        Input declared = MovementHandler.declaredInput(originalInput);
        if (motion != Motion.STILL) {
            check(declared.forward() || declared.backward() || declared.left() || declared.right(),
                    "Rotation cancelled movement input: " + context);
            // Use Minecraft's real input clamp and acceleration conversion on
            // the selected solution, not a second copy of printer math.
            Vec3 localAcceleration = acceleration(originalInput, originalYaw, MovementHandler.movementSpeedScale());
            Vec3 wireAcceleration = acceleration(declared, solution.yaw(), 1.0F);
            check(localAcceleration.distanceTo(wireAcceleration) < 0.0003,
                    "Selected rotation changes acceleration direction or speed: " + context);
            check(declared.forward() || !player.isSprinting(),
                    "Side/back server input retained an illegal sprint state: " + context);
        }
        NativePlacementSolver.Solution checked = NativePlacementSolver.revalidate(target, desired,
                player.heldStack, solution, 4.5, MovementHandler.serverYaw(Float.NaN),
                MovementHandler.serverPitch(Float.NaN));
        check(checked != null && checked.predicted().getValue(BlockStateProperties.FACING) == desired.getValue(BlockStateProperties.FACING),
                "Chosen solution does not survive actual-angle revalidation: " + context);
        check(player.getYRot() == originalYaw && player.getXRot() == originalPitch,
                "Solver or movement rotation changed the first-person camera: " + context);
        check(player.input.keyPresses.equals(originalInput), "Printer rewrote local key state: " + context);
        check(player.input.getMoveVector().equals(originalMovement), "Printer rotated the local movement vector: " + context);
        solutions++;
        MovementHandler.clearRotation();
    }

    private static void checkRevalidationAndRejection(Fixture fixture) throws Exception {
        fixture.configure(Blocks.PISTON, 23.0F, -31.0F, Motion.WALK);
        BlockPos target = new BlockPos(2, 65, 0);
        BlockState desired = Blocks.PISTON.defaultBlockState().setValue(BlockStateProperties.FACING, Direction.WEST);
        NativePlacementSolver.Solution solution = NativePlacementSolver.solveMoving(target, desired,
                fixture.player.heldStack, 4.5, true, false);
        check(solution != null, "Initial moving fixture must be placeable");
        boolean replaceSources = LitematicaMixinMod.REPLACE_FLUIDS_SOURCE_BLOCKS.getBooleanValue();
        try {
            LitematicaMixinMod.REPLACE_FLUIDS_SOURCE_BLOCKS.setBooleanValue(false);
            for (Block fluid : List.of(Blocks.WATER, Blocks.LAVA)) {
                fixture.world.blocks.put(target, fluid.defaultBlockState());
                check(NativePlacementSolver.revalidate(target, desired, fixture.player.heldStack, solution, 4.5) == null,
                        "Native packet could replace a source that appeared after solving");
                fixture.world.blocks.put(target, fluid.defaultBlockState().setValue(net.minecraft.world.level.block.LiquidBlock.LEVEL, 1));
                check(NativePlacementSolver.revalidate(target, desired, fixture.player.heldStack, solution, 4.5) != null,
                        "Native source protection rejected flowing fluid");
            }
        } finally {
            LitematicaMixinMod.REPLACE_FLUIDS_SOURCE_BLOCKS.setBooleanValue(replaceSources);
            fixture.world.blocks.remove(target);
        }
        fixture.moveTo(new Vec3(0.6, 64.0, 0.65));
        check(NativePlacementSolver.revalidate(target, desired, fixture.player.heldStack, solution, 4.5) != null,
                "Small movement needlessly invalidated a reachable hit");
        fixture.moveTo(new Vec3(3.5, 64, 0.5));
        NativePlacementSolver.Solution oppositeFace = NativePlacementSolver.revalidate(target, desired,
                fixture.player.heldStack, solution, 4.5);
        check(oppositeFace != null && fixture.player.getEyePosition().distanceToSqr(oppositeFace.hit().getLocation()) <= 4.5 * 4.5,
                "Crossing an air target's face plane invalidated a still reachable placement");
        check(oppositeFace.predicted().getValue(BlockStateProperties.FACING) == Direction.WEST
                        && sameYaw(oppositeFace.yaw(), solution.yaw()) && oppositeFace.pitch() == solution.pitch(),
                "Refreshing the hit changed block facing or already reserved rotation");
        fixture.moveTo(new Vec3(-8, 64, 0.5));
        check(NativePlacementSolver.revalidate(target, desired, fixture.player.heldStack, solution, 4.5) == null,
                "Queued placement ignored movement beyond reach");
        fixture.moveTo(new Vec3(0.5, 64, 0.5));
        fixture.world.blocks.put(target, Blocks.STONE.defaultBlockState());
        check(NativePlacementSolver.revalidate(target, desired, fixture.player.heldStack, solution, 4.5) == null,
                "Queued placement ignored a target becoming occupied");
        fixture.world.blocks.clear();
        check(NativePlacementSolver.solveStationary(new BlockPos(0, 320, 0), desired,
                fixture.player.heldStack, 4.5, true) == null, "Solver ignored build height");
        check(NativePlacementSolver.solveStationary(new BlockPos(8, 65, 0), desired,
                fixture.player.heldStack, 4.5, true) == null, "Solver ignored reach");
        check(NativePlacementSolver.solveStationary(new BlockPos(0, 64, 0), desired,
                fixture.player.heldStack, 4.5, true) == null, "Solver ignored player collision");
        // An intervening wall must not accidentally turn camera raycasting on.
        fixture.world.blocks.put(new BlockPos(1, 65, 0), Blocks.STONE.defaultBlockState());
        check(NativePlacementSolver.solveStationary(new BlockPos(3, 65, 0), desired,
                fixture.player.heldStack, 4.5, true) != null, "Raycast-disabled airplace was blocked by a wall");
    }

    private static void checkWorldBorderPlacements(Fixture fixture) throws Exception {
        WorldBorder border = fixture.world.border;
        double centerX = border.getCenterX(), centerZ = border.getCenterZ(), size = border.getSize();
        boolean strict = PrinterConfig.STRICT_BLOCK_FACE_CHECK.getBooleanValue();
        boolean raycast = PrinterConfig.RAYCAST.getBooleanValue();
        boolean strictRaycast = PrinterConfig.RAYCAST_STRICT_BLOCK_HIT.getBooleanValue();
        boolean replaceSources = LitematicaMixinMod.REPLACE_FLUIDS_SOURCE_BLOCKS.getBooleanValue();
        BlockState desired = Blocks.STONE.defaultBlockState();
        try {
            PrinterConfig.STRICT_BLOCK_FACE_CHECK.setBooleanValue(true);
            PrinterConfig.RAYCAST.setBooleanValue(true);
            PrinterConfig.RAYCAST_STRICT_BLOCK_HIT.setBooleanValue(true);
            // Include fractional/shifted borders and the real default boundary;
            // negative borders have an inclusive minimum and exclusive maximum.
            for (double[] bounds : new double[][]{{0, 0, 8}, {10.25, -7.75, 8.5}, {0, 0, 59_999_968}}) {
                border.setCenter(bounds[0], bounds[1]);
                border.setSize(bounds[2]);
                for (Direction outward : Direction.Plane.HORIZONTAL) {
                    int x = (int) Math.floor(border.getCenterX());
                    int z = (int) Math.floor(border.getCenterZ());
                    if (outward == Direction.EAST) x = (int) Math.ceil(border.getMaxX());
                    if (outward == Direction.WEST) x = (int) Math.ceil(border.getMinX()) - 1;
                    if (outward == Direction.SOUTH) z = (int) Math.ceil(border.getMaxZ());
                    if (outward == Direction.NORTH) z = (int) Math.ceil(border.getMinZ()) - 1;
                    BlockPos target = new BlockPos(x, 65, z);
                    BlockPos support = target.relative(outward.getOpposite());
                    check(!border.isWithinBounds(target) && border.isWithinBounds(support), "Invalid border fixture: " + target);
                    for (Motion motion : Motion.values()) {
                        fixture.configure(Blocks.STONE, 23.0F, -31.0F, motion);
                        fixture.moveTo(Vec3.atCenterOf(support)
                                .subtract(Vec3.atLowerCornerOf(outward.getUnitVec3i()).scale(2.5)).add(0, -1.5, 0));
                        fixture.world.blocks.put(support, desired);
                        for (boolean allowAir : new boolean[]{false, true}) {
                            for (NativePlacementSolver.Solution solution : borderSolutions(fixture, target, 4.5, allowAir)) {
                                check(solution != null, "Border solver rejected inside support: " + target + " " + motion);
                                check(solution.hit().getBlockPos().equals(support) && solution.hit().getDirection() == outward
                                                && !solution.airPlace() && desired.equals(solution.predicted()),
                                        "Border solution did not use the inside anchor's outward face");
                                check(fixture.player.getEyePosition().subtract(solution.hit().getLocation())
                                                .dot(Vec3.atLowerCornerOf(outward.getUnitVec3i())) < 0,
                                        "Border fixture did not exercise hidden-face placement");
                                check(NativePlacementSolver.revalidate(target, desired, fixture.player.heldStack,
                                                solution, 4.5) != null,
                                        "Border solution failed send-time revalidation");
                            }
                        }
                    }
                }
            }

            border.setCenter(0, 0);
            border.setSize(8);
            BlockPos target = new BlockPos(4, 65, 0);
            BlockPos support = target.west();
            for (Block directional : new Block[]{Blocks.PISTON, Blocks.OBSERVER}) {
                for (Direction facing : Direction.values()) {
                    for (Motion motion : new Motion[]{Motion.STILL, Motion.WALK}) {
                        fixture.configure(directional, 23.0F, -31.0F, motion);
                        fixture.moveTo(new Vec3(1, 64, 0.5));
                        fixture.world.blocks.put(support, desired);
                        BlockState oriented = directional.defaultBlockState().setValue(BlockStateProperties.FACING, facing);
                        NativePlacementSolver.Solution first = motion == Motion.STILL
                                ? NativePlacementSolver.solveStationary(target, oriented, fixture.player.heldStack, 4.5, true)
                                : NativePlacementSolver.solveMoving(target, oriented, fixture.player.heldStack, 4.5, true, false);
                        check(first != null && first.predicted().equals(oriented) && !first.anyRotation()
                                        && first.hit().getBlockPos().equals(support) && !first.airPlace(),
                                "Border directional placement failed: " + oriented + " " + motion);
                        NativePlacementSolver.Solution batch = NativePlacementSolver.solveMovingAtRotation(target,
                                oriented, fixture.player.heldStack, 4.5, true, false, first.yaw(), first.pitch());
                        check(batch != null && batch.predicted().equals(oriented)
                                        && batch.hit().getBlockPos().equals(support) && !batch.airPlace(),
                                "Border directional batch did not reuse the selected rotation: " + oriented);
                    }
                }
            }
            fixture.configure(Blocks.STONE, 23.0F, -31.0F, Motion.WALK);
            fixture.moveTo(new Vec3(1, 64, 0.5));
            fixture.world.blocks.put(support, desired);
            NativePlacementSolver.Solution original = NativePlacementSolver.solveMoving(target, desired,
                    fixture.player.heldStack, 4.5, true, false);
            check(original != null, "Border revalidation fixture has no initial solution");

            for (Block invalid : new Block[]{Blocks.AIR, Blocks.SHORT_GRASS, Blocks.WATER, Blocks.LAVA,
                    Blocks.CHEST, Blocks.OAK_BUTTON, Blocks.LEVER}) {
                fixture.world.blocks.put(support, invalid.defaultBlockState());
                checkBorderRejected(fixture, target, 4.5, "Invalid inside support " + invalid);
                check(NativePlacementSolver.revalidate(target, desired, fixture.player.heldStack, original, 4.5) == null,
                        "Queued border hit survived support replacement with " + invalid);
            }
            fixture.world.blocks.remove(support);
            fixture.world.blocks.put(target.east(), desired);
            fixture.world.blocks.put(target.below(), desired);
            checkBorderRejected(fixture, target, 4.5, "Outside-only supports");
            fixture.world.blocks.clear();
            fixture.world.blocks.put(support, desired);
            fixture.world.blocks.put(target, desired);
            checkBorderRejected(fixture, target.east(), 4.5, "Second outside layer");
            checkBorderRejected(fixture, target, 4.5, "Occupied outside target");
            check(NativePlacementSolver.revalidate(target, desired, fixture.player.heldStack, original, 4.5) == null,
                    "Queued border hit survived target occupation");
            fixture.world.blocks.clear();
            BlockPos corner = new BlockPos(4, 65, 4);
            fixture.moveTo(new Vec3(2.5, 64, 2.5));
            fixture.world.blocks.put(corner.west(), desired);
            fixture.world.blocks.put(corner.north(), desired);
            checkBorderRejected(fixture, corner, 4.5, "Diagonal outside corner");

            fixture.world.blocks.clear();
            fixture.world.blocks.put(support, desired);
            fixture.moveTo(new Vec3(1, 64, 0.5));
            checkBorderRejected(fixture, target, 2.0, "Configured reach");
            fixture.moveTo(new Vec3(-1, 64, 0.5));
            checkBorderRejected(fixture, target, 20.0, "Actual player reach cap");
            check(NativePlacementSolver.revalidate(target, desired, fixture.player.heldStack, original, 4.5) == null,
                    "Queued border hit ignored movement beyond reach");
            fixture.moveTo(new Vec3(3.8, 64, 0.5));
            checkBorderRejected(fixture, target, 4.5, "Player collision at outside target");
            fixture.moveTo(new Vec3(1, 64, 0.5));
            border.setSize(6);
            check(NativePlacementSolver.revalidate(target, desired, fixture.player.heldStack, original, 4.5) == null,
                    "Queued border hit ignored border shrink");
            border.setSize(10);
            check(NativePlacementSolver.revalidate(target, desired, fixture.player.heldStack, original, 4.5) == null,
                    "Expanded border retained the former outside goal's hidden-face exception");
            fixture.world.blocks.remove(support);
            NativePlacementSolver.Solution insideAir = NativePlacementSolver.solveStationary(target, desired,
                    fixture.player.heldStack, 4.5, true);
            check(insideAir != null && insideAir.airPlace() && insideAir.hit().getBlockPos().equals(target),
                    "Inside-air border transition fixture did not select a target-position click");
            border.setSize(8);
            check(NativePlacementSolver.revalidate(target, desired, fixture.player.heldStack, insideAir, 4.5) == null,
                    "Former inside air click survived shrink without an inside anchor");
            fixture.world.blocks.put(support, desired);
            NativePlacementSolver.Solution refreshed = NativePlacementSolver.revalidate(target, desired,
                    fixture.player.heldStack, insideAir, 4.5);
            check(refreshed != null && refreshed.hit().getBlockPos().equals(support) && !refreshed.airPlace(),
                    "Former inside air click did not refresh to an inside anchor after shrink");
            LitematicaMixinMod.REPLACE_FLUIDS_SOURCE_BLOCKS.setBooleanValue(false);
            for (Block fluid : new Block[]{Blocks.WATER, Blocks.LAVA}) {
                fixture.world.blocks.put(target, fluid.defaultBlockState());
                checkBorderRejected(fixture, target, 4.5, "Protected outside source " + fluid);
                check(NativePlacementSolver.revalidate(target, desired, fixture.player.heldStack, original, 4.5) == null,
                        "Queued border hit replaced a protected source");
                fixture.world.blocks.put(target, fluid.defaultBlockState().setValue(net.minecraft.world.level.block.LiquidBlock.LEVEL, 1));
                check(NativePlacementSolver.revalidate(target, desired, fixture.player.heldStack, original, 4.5) != null,
                        "Border path incorrectly protected flowing fluid");
            }
            fixture.world.blocks.remove(target);

            // Border face exceptions must not disable real obstruction checks.
            BlockPos obstruction = new BlockPos(2, 65, 0);
            fixture.world.blocks.put(obstruction, desired);
            checkBorderRejected(fixture, target, 4.5, "Obstructed inside anchor");
            check(NativePlacementSolver.revalidate(target, desired, fixture.player.heldStack, original, 4.5) == null,
                    "Queued border hit ignored a new obstruction");
            PrinterConfig.RAYCAST.setBooleanValue(false);
            check(NativePlacementSolver.solveAnyRotation(target, desired, fixture.player.heldStack, 4.5) != null,
                    "Border path forced raycasting on while disabled");
            fixture.world.blocks.remove(obstruction);

            for (BlockHitResult forgedHit : new BlockHitResult[]{
                    new BlockHitResult(Vec3.atCenterOf(target), Direction.EAST, target, false),
                    new BlockHitResult(Vec3.atCenterOf(target.east()), Direction.WEST, target.east(), false),
                    new BlockHitResult(Vec3.atCenterOf(target.below()), Direction.UP, target.below(), false)}) {
                NativePlacementSolver.Solution forged = new NativePlacementSolver.Solution(forgedHit, desired,
                        original.yaw(), original.pitch(), 0, true, true);
                NativePlacementSolver.Solution checked = NativePlacementSolver.revalidate(target, desired,
                        fixture.player.heldStack, forged, 4.5);
                check(checked == null || (checked.hit().getBlockPos().equals(support) && !checked.airPlace()),
                        "Revalidation retained a forged outside/self/air click");
                fixture.world.blocks.remove(support);
                check(NativePlacementSolver.revalidate(target, desired, fixture.player.heldStack, forged, 4.5) == null,
                        "Forged outside/self/air hit worked without an inside anchor");
                fixture.world.blocks.put(support, desired);
            }

            // Inside goals must also reject clicked blocks outside the border.
            fixture.world.blocks.clear();
            fixture.world.blocks.put(target, desired);
            PrinterConfig.STRICT_BLOCK_FACE_CHECK.setBooleanValue(false);
            NativePlacementSolver.Solution outsideSupport = new NativePlacementSolver.Solution(
                    new BlockHitResult(Vec3.atCenterOf(target).add(-0.5, 0, 0), Direction.WEST, target, false),
                    desired, 0, 0, 0, false, false);
            check(NativePlacementSolver.solveStationary(support, desired, fixture.player.heldStack, 4.5, false) == null,
                    "Inside target used an outside anchor");
            check(NativePlacementSolver.revalidate(support, desired, fixture.player.heldStack, outsideSupport, 4.5) == null,
                    "Inside revalidation retained an outside anchor");
            fixture.world.blocks.clear();
            fixture.world.blocks.put(support.west(), desired);
            PrinterConfig.STRICT_BLOCK_FACE_CHECK.setBooleanValue(true);
            check(NativePlacementSolver.solveStationary(support, desired, fixture.player.heldStack, 4.5, false) == null,
                    "Border exception disabled strict face checking for an inside goal");
            PrinterConfig.STRICT_BLOCK_FACE_CHECK.setBooleanValue(false);
            PrinterConfig.RAYCAST.setBooleanValue(true);
            check(NativePlacementSolver.solveStationary(support, desired, fixture.player.heldStack, 4.5, false) == null,
                    "Border exception disabled strict raycast face matching for an inside goal");
            PrinterConfig.RAYCAST_STRICT_BLOCK_HIT.setBooleanValue(false);
            check(NativePlacementSolver.solveStationary(support, desired, fixture.player.heldStack, 4.5, false) != null,
                    "Inside support fixture should succeed when both face restrictions are disabled");
        } finally {
            border.setCenter(centerX, centerZ);
            border.setSize(size);
            PrinterConfig.STRICT_BLOCK_FACE_CHECK.setBooleanValue(strict);
            PrinterConfig.RAYCAST.setBooleanValue(raycast);
            PrinterConfig.RAYCAST_STRICT_BLOCK_HIT.setBooleanValue(strictRaycast);
            LitematicaMixinMod.REPLACE_FLUIDS_SOURCE_BLOCKS.setBooleanValue(replaceSources);
            fixture.configure(Blocks.STONE, 0, 0, Motion.STILL);
        }
    }

    private static NativePlacementSolver.Solution[] borderSolutions(Fixture fixture, BlockPos target,
                                                                   double reach, boolean allowAir) {
        BlockState desired = Blocks.STONE.defaultBlockState();
        return new NativePlacementSolver.Solution[]{
                NativePlacementSolver.solveStationary(target, desired, fixture.player.heldStack, reach, allowAir),
                NativePlacementSolver.solveMoving(target, desired, fixture.player.heldStack, reach, allowAir, fixture.player.isSprinting()),
                NativePlacementSolver.solveAnyRotation(target, desired, fixture.player.heldStack, reach),
                NativePlacementSolver.solveMovingAtRotation(target, desired, fixture.player.heldStack, reach, allowAir,
                        fixture.player.isSprinting(), fixture.player.getYRot(), fixture.player.getXRot())};
    }

    private static void checkBorderRejected(Fixture fixture, BlockPos target, double reach, String reason) {
        for (NativePlacementSolver.Solution solution : borderSolutions(fixture, target, reach, true)) {
            check(solution == null, reason + " was accepted by a public solver entrypoint");
        }
    }

    private enum Motion { STILL, WALK, DIAGONAL, SPRINT }

    private static void checkWaterTurn(Fixture fixture) throws Exception {
        fixture.configure(Blocks.OAK_LEAVES, -90, 0, Motion.WALK);
        var player = fixture.player;
        ClientInput original = player.input;
        var keyboard = new KeyboardInput(null);
        keyboard.keyPresses = original.keyPresses;
        set(ClientInput.class, keyboard, "moveVector", original.getMoveVector());
        player.input = keyboard;
        try {
            check(MovementHandler.canTurnForWater(player, 0), "Water turn refused an equivalent cardinal walk");
            MovementHandler.planWaterTurn(player, 0, 40);
            MovementHandler.applyWaterTurn(player);
            check(player.getYRot() == 0 && player.getXRot() == 40 && keyboard.keyPresses.left()
                    && keyboard.getMoveVector().x == 1 && keyboard.getMoveVector().y == 0,
                    "Water turn did not actually face the leaf and strafe along the original route");
            MovementHandler.finishWaterTurn(player);
            check(player.getYRot() == -90 && player.getXRot() == 0 && keyboard.keyPresses == original.keyPresses
                    && keyboard.getMoveVector() == original.getMoveVector(), "Water turn failed to return controls");
            player.sprinting = true;
            check(!MovementHandler.canTurnForWater(player, 0), "Water turn would have stopped a forward sprint");
            check(MovementHandler.canTurnForWater(player, -45), "Water turn refused an equivalent diagonal sprint");
            MovementHandler.planWaterTurn(player, -45, 37);
            MovementHandler.applyWaterTurn(player);
            check(player.isSprinting() && keyboard.keyPresses.forward() && keyboard.keyPresses.left()
                    && close(keyboard.getMoveVector().x, keyboard.getMoveVector().y),
                    "Real sprinting water turn did not use forward diagonal input");
            MovementHandler.finishWaterTurn(player);
            player.sprinting = false;
            MovementHandler.planWaterTurn(player, 0, 40);
            player.setXRot(5);
            MovementHandler.applyWaterTurn(player);
            MovementHandler.finishWaterTurn(player);
            check(player.getYRot() == -90 && player.getXRot() == 5,
                    "Water turn overrode a new mouse movement before the walking tick");
        } finally {
            MovementHandler.finishWaterTurn(player);
            player.input = original;
        }
    }

    private static void checkSprintingLeaf(Fixture fixture) throws Exception {
        fixture.configure(Blocks.OAK_LEAVES, -90, 0, Motion.SPRINT);
        var player = fixture.player;
        ClientInput input = player.input;
        var keyboard = new KeyboardInput(null);
        keyboard.keyPresses = input.keyPresses;
        set(ClientInput.class, keyboard, "moveVector", input.getMoveVector());
        player.input = keyboard;
        try {
            // Sprint east alongside a one-block-deep trench. The lip hides the nearest floor hit.
            BlockPos target = new BlockPos(3, 63, 2);
            var wet = Blocks.OAK_LEAVES.defaultBlockState().setValue(BlockStateProperties.WATERLOGGED, true);
            for (int x = 0; x <= 5; x++) {
                fixture.world.blocks.put(new BlockPos(x, 63, 1), Blocks.STONE.defaultBlockState());
                fixture.world.blocks.put(new BlockPos(x, 62, 2), Blocks.STONE.defaultBlockState());
                fixture.world.blocks.put(new BlockPos(x, 63, 3), Blocks.STONE.defaultBlockState());
            }
            set(Entity.class, player, "mainSupportingBlockPos", java.util.Optional.empty());
            fixture.moveTo(new Vec3(0.3, 64, 0.5));
            player.setDeltaMovement(new Vec3(0.15, 0, 0));
            var stack = player.heldStack;
            var plan = NativePlacementSolver.solveSprintingLeaf(target, wet, stack, 4.5);
            check(plan != null && plan.aimedSupport() && plan.hit().getBlockPos().equals(target.south())
                            && plan.hit().getDirection() == Direction.NORTH && !plan.predicted().getValue(BlockStateProperties.WATERLOGGED),
                    "Sprinting leaf did not use the visible back wall for the dry placement");
            fixture.moveTo(new Vec3(0.58, 64, 0.5));
            var moved = NativePlacementSolver.revalidate(target, wet, stack, plan, 4.5);
            check(moved != null && moved.hit().getLocation().x > plan.hit().getLocation().x,
                    "Leaf placement reused the pre-movement hit point");
            fixture.world.blocks.put(new BlockPos(2, 64, 1), Blocks.STONE.defaultBlockState());
            check(NativePlacementSolver.revalidate(target, wet, stack, plan, 4.5) == null,
                    "Leaf placement ignored a new obstruction");
            fixture.world.blocks.remove(new BlockPos(2, 64, 1));
            fixture.moveTo(new Vec3(1.6, 64, 0.5));
            check(NativePlacementSolver.revalidate(target, wet, stack, plan, 4.5) == null,
                    "A ray into the next cell fell back to an unrelated support");
            fixture.world.blocks.clear();
            fixture.world.blocks.put(target.below(), Blocks.HOPPER.defaultBlockState());
            check(!NativePlacementSolver.hasClickableSupport(target),
                    "An interactive neighbor suppressed unsupported placement");
        } finally {
            player.input = input;
            player.setDeltaMovement(Vec3.ZERO);
        }
    }

    private static void checkAirborneAndJumpRotation(Fixture fixture) throws Exception {
        BlockPos target = new BlockPos(2, 65, 0);
        for (Motion motion : new Motion[]{Motion.WALK, Motion.SPRINT}) {
            for (Direction facing : Direction.values()) {
                fixture.configure(Blocks.PISTON, 23.0F, -31.0F, motion);
                fixture.player.onGround = false;
                verifySolution(fixture, target,
                        Blocks.PISTON.defaultBlockState().setValue(BlockStateProperties.FACING, facing), motion);
            }
        }

        fixture.configure(Blocks.PISTON, 0.0F, 13.0F, Motion.SPRINT);
        ((FixtureInput) fixture.player.input).set(new Input(true, false, false, false,
                true, false, true));
        check(!MovementHandler.canRequestRotation(45.0F, 0.0F),
                "Preflight accepted a yaw-dependent sprint takeoff with compensated forward input");
        check(!MovementHandler.requestRotation(45.0F, 0.0F),
                "Rotation reservation accepted an invalid sprint takeoff");
        check(fixture.player.isSprinting() && fixture.player.getYRot() == 0.0F,
                "Rejected sprint-jump preflight mutated sprint or camera");
        check(MovementHandler.canRequestRotation(180.0F, 0.0F),
                "Side/back compensation should permit a non-sprint takeoff");
        check(fixture.player.isSprinting(), "Read-only side/back preflight stopped sprint prematurely");
        check(MovementHandler.requestRotation(180.0F, 0.0F) && fixture.player.isSprinting(),
                "Rotation reservation changed sprint before the actual input sample");
        MovementHandler.validateMovementInput(fixture.player);
        check(MovementHandler.hasRotation() && !fixture.player.isSprinting(),
                "Validated side/back takeoff did not stop sprint before physics");
        Input declared = MovementHandler.declaredInput(fixture.player.input.keyPresses);
        check(declared.backward() && !declared.forward() && declared.jump(),
                "Side/back takeoff did not preserve the jump while compensating direction");
        check(fixture.player.getYRot() == 0.0F && fixture.player.getXRot() == 13.0F,
                "Takeoff compensation changed the first-person camera");
        MovementHandler.clearRotation();
        fixture.player.onGround = false;
        fixture.player.sprinting = true;
        check(MovementHandler.canRequestRotation(45.0F, 0.0F),
                "Airborne sprint was incorrectly treated as a fresh sprint takeoff");
        check(MovementHandler.requestRotation(45.0F, 0.0F), "Airborne sprint reservation was rejected");
        MovementHandler.validateMovementInput(fixture.player);
        check(MovementHandler.hasRotation() && fixture.player.isSprinting(),
                "Airborne forward-input compensation unnecessarily stopped sprint");
        MovementHandler.clearRotation();

        fixture.configure(Blocks.PISTON, 0.0F, 13.0F, Motion.STILL);
        check(MovementHandler.requestRotation(90.0F, 0.0F), "Idle rotation reservation failed");
        set(ClientInput.class, fixture.player.input, "moveVector", new Vec2(1.0F, 0.0F));
        MovementHandler.validateMovementInput(fixture.player);
        check(!MovementHandler.hasRotation() && fixture.player.getYRot() == 0.0F,
                "A module-created movement vector with no declared keys bypassed rotation validation");
    }

    private static void checkLegacyCameraAndPacketCache(Fixture fixture) throws Exception {
        boolean moving = PrinterConfig.PRINTER_NATIVE_MOVING.getBooleanValue();
        boolean omni = PrinterConfig.PRINTER_NATIVE_OMNI.getBooleanValue();
        boolean rotatePlayer = PrinterConfig.ROTATE_PLAYER.getBooleanValue();
        boolean grimRotate = PrinterConfig.PRINTER_GRIM_ROTATION.getBooleanValue();
        Printer previousPrinter = LitematicaMixinMod.printer;
        try {
            PrinterConfig.PRINTER_NATIVE_MOVING.setBooleanValue(true);
            PrinterConfig.PRINTER_NATIVE_OMNI.setBooleanValue(true);
            PrinterConfig.ROTATE_PLAYER.setBooleanValue(true);
            PrinterConfig.PRINTER_GRIM_ROTATION.setBooleanValue(true);
            fixture.configure(Blocks.PISTON, 23.0F, -31.0F, Motion.STILL);
            Printer printer = (Printer) fixture.unsafe.allocateInstance(Printer.class);
            set(Printer.class, printer, "player", fixture.player);
            set(Printer.class, printer, "actionHandler", new ActionHandler(fixture.client, fixture.player));
            LitematicaMixinMod.printer = printer;
            FixtureNetwork network = (FixtureNetwork) fixture.player.connection;
            network.packets.clear();
            MixinAccessorClientPlayerEntity cache = (MixinAccessorClientPlayerEntity) (Object) fixture.player;
            printer.rotate(-100.0F, 45.0F);
            check(fixture.player.getYRot() == 23.0F && fixture.player.getXRot() == -31.0F,
                    "Native Printer.rotate obeyed stale ROTATE_PLAYER and moved the camera");
            check(network.packets.size() == 1 && network.packets.getFirst() instanceof ServerboundMovePlayerPacket,
                    "Native legacy rotate did not emit exactly one movement rotation");
            ServerboundMovePlayerPacket rotatePacket = (ServerboundMovePlayerPacket) network.packets.getFirst();
            check(sameYaw(rotatePacket.getYRot(Float.NaN), -100.0F) && close(rotatePacket.getXRot(Float.NaN), 45.0F),
                    "Native Printer.rotate emitted the wrong server angle");
            check(sameYaw(cache.getLastYaw(), rotatePacket.getYRot(Float.NaN))
                            && close(cache.getLastPitch(), rotatePacket.getXRot(Float.NaN)),
                    "Native Printer.rotate did not update the actual last-sent angle cache");

            BlockPos target = new BlockPos(2, 65, 0);
            PrinterPlacementContext context = new PrinterPlacementContext(fixture.player,
                    new BlockHitResult(Vec3.atCenterOf(target), Direction.WEST, target, false), fixture.player.heldStack, 0);
            context.canStealth = true;
            PostAction post = new PostAction(context, fixture.player);
            // The user moved the mouse since this action was queued. Native
            // restoration must follow that current view, not the captured view.
            fixture.player.setYRot(28.0F);
            fixture.player.setXRot(10.0F);
            check(post.send(fixture.client, fixture.player), "PostAction did not complete");
            check(fixture.player.getYRot() == 28.0F && fixture.player.getXRot() == 10.0F,
                    "Native PostAction restored a stale camera snapshot");
            check(network.packets.size() == 2 && network.packets.getLast() instanceof ServerboundMovePlayerPacket,
                    "Native PostAction did not emit exactly one restoring look");
            ServerboundMovePlayerPacket postPacket = (ServerboundMovePlayerPacket) network.packets.getLast();
            check(sameYaw(postPacket.getYRot(Float.NaN), 28.0F) && close(postPacket.getXRot(Float.NaN), 10.0F),
                    "Native PostAction sent the captured angle instead of the current camera angle");
            check(sameYaw(cache.getLastYaw(), postPacket.getYRot(Float.NaN))
                            && close(cache.getLastPitch(), postPacket.getXRot(Float.NaN)),
                    "Native PostAction did not update the actual last-sent angle cache");

            PrepareLook prepare = new PrepareLook(context);
            int packetCount = network.packets.size();
            check(prepare.send(fixture.client, fixture.player), "Stealth PrepareLook did not complete");
            check(network.packets.size() == packetCount + 1
                            && network.packets.getLast() instanceof ServerboundMovePlayerPacket.PosRot,
                    "Native stealth PrepareLook with ROTATE_PLAYER and GRIM duplicated its rotation packet");
            check(fixture.player.getYRot() == 28.0F && fixture.player.getXRot() == 10.0F,
                    "Native stealth PrepareLook changed the first-person camera");
            ServerboundMovePlayerPacket preparePacket = (ServerboundMovePlayerPacket) network.packets.getLast();
            check(sameYaw(preparePacket.getYRot(Float.NaN), prepare.yaw.orElse(Float.NaN))
                            && close(preparePacket.getXRot(Float.NaN), prepare.pitch.orElse(Float.NaN)),
                    "Native stealth PrepareLook sent a different rotation than it prepared");
            check(sameYaw(cache.getLastYaw(), preparePacket.getYRot(Float.NaN))
                            && close(cache.getLastPitch(), preparePacket.getXRot(Float.NaN)),
                    "Native stealth PrepareLook did not update the actual sent angle cache");
        } finally {
            LitematicaMixinMod.printer = previousPrinter;
            PrinterConfig.PRINTER_NATIVE_MOVING.setBooleanValue(moving);
            PrinterConfig.PRINTER_NATIVE_OMNI.setBooleanValue(omni);
            PrinterConfig.ROTATE_PLAYER.setBooleanValue(rotatePlayer);
            PrinterConfig.PRINTER_GRIM_ROTATION.setBooleanValue(grimRotate);
        }
    }

    private static void checkSprintTapProtection(Fixture fixture) throws Exception {
        Method handler = java.util.Arrays.stream(LocalPlayer.class.getDeclaredMethods())
                .filter(method -> method.getName().contains("printer$preventDoubleTapSprint")).findFirst().orElseThrow();
        handler.setAccessible(true);
        Field timer = LocalPlayer.class.getDeclaredField("sprintTriggerTime");
        timer.setAccessible(true);
        var printKey = LitematicaMixinMod.PRINT.getKeybind();
        String binding = printKey.getStringValue();
        Field pressed = printKey.getClass().getDeclaredField("pressed");
        pressed.setAccessible(true);
        boolean previouslyPressed = pressed.getBoolean(printKey);
        boolean printing = LitematicaMixinMod.PRINT_MODE.getBooleanValue();
        boolean prevent = PrinterConfig.PREVENT_DOUBLE_TAP_SPRINTING.getBooleanValue();
        try {
            for (boolean active : new boolean[]{false, true}) {
                LitematicaMixinMod.PRINT_MODE.setBooleanValue(active);
                for (boolean enabled : new boolean[]{false, true}) {
                    PrinterConfig.PREVENT_DOUBLE_TAP_SPRINTING.setBooleanValue(enabled);
                    timer.setInt(fixture.player, 5);
                    handler.invoke(fixture.player, (Object) null);
                    check(timer.getInt(fixture.player) == (active && enabled ? 0 : 5),
                            "Double-tap sprint timer changed outside active printing or survived suppression");
                }
            }
            LitematicaMixinMod.PRINT_MODE.setBooleanValue(false);
            pressed.setBoolean(printKey, true);
            printKey.tick();
            check(!printKey.isPressed() && printKey.isKeybindHeld(), "Expected sustained print key input");
            timer.setInt(fixture.player, 5);
            handler.invoke(fixture.player, (Object) null);
            check(timer.getInt(fixture.player) == 0, "Held print key did not enable sprint protection");
            printKey.clearKeys();
            pressed.setBoolean(printKey, false);
            timer.setInt(fixture.player, 5);
            handler.invoke(fixture.player, (Object) null);
            check(timer.getInt(fixture.player) == 5, "Unbound print key activated printing");
        } finally {
            printKey.setValueFromString(binding);
            pressed.setBoolean(printKey, previouslyPressed);
            printKey.tick();
            LitematicaMixinMod.PRINT_MODE.setBooleanValue(printing);
            PrinterConfig.PREVENT_DOUBLE_TAP_SPRINTING.setBooleanValue(prevent);
        }
    }

    private static void checkNativeCameraIsolation(Fixture fixture) throws Exception {
        boolean moving = PrinterConfig.PRINTER_NATIVE_MOVING.getBooleanValue();
        boolean omni = PrinterConfig.PRINTER_NATIVE_OMNI.getBooleanValue();
        boolean legacyFreeLook = PrinterConfig.FREE_LOOK.getBooleanValue();
        FreeLook freeLook = FreeLook.getInstance();
        float savedYaw = freeLook.cameraYaw;
        float savedPitch = freeLook.cameraPitch;
        int savedTicks = freeLook.ticksSinceLastRotation;
        boolean savedEnabled = freeLook.enabled;
        try {
            for (boolean[] nativeModes : new boolean[][]{{true, true}, {true, false}, {false, true}}) {
                PrinterConfig.PRINTER_NATIVE_MOVING.setBooleanValue(nativeModes[0]);
                PrinterConfig.PRINTER_NATIVE_OMNI.setBooleanValue(nativeModes[1]);
                PrinterConfig.FREE_LOOK.setBooleanValue(true);
                fixture.configure(Blocks.PISTON, 23.0F, -31.0F, Motion.WALK);
                Input originalInput = fixture.player.input.keyPresses;
                Vec2 originalMovement = fixture.player.input.getMoveVector();
                // Seed an already active legacy session and a stale look-back
                // angle to cover old configuration files and mode transitions.
                freeLook.enabled = true;
                freeLook.cameraYaw = -130.0F;
                freeLook.cameraPitch = 72.0F;
                freeLook.ticksSinceLastRotation = 1000;
                check(!freeLook.isEnabled() && !freeLook.shouldRotate(),
                        "Legacy FreeLook still intercepts native mouse/camera controls");
                freeLook.onEnable();
                check(!freeLook.isEnabled(), "FreeLook onEnable reactivated in native mode");
                freeLook.enabled = true;
                freeLook.onGameTick();
                new MovementHandler().onGameTick();
                check(fixture.player.getYRot() == 23.0F && fixture.player.getXRot() == -31.0F,
                        "Stale FreeLook angle changed native first-person view");
                check(fixture.player.input.keyPresses.equals(originalInput)
                                && fixture.player.input.getMoveVector().equals(originalMovement),
                        "Legacy FreeLook movement changed native controls");
                check(!freeLook.isEnabled() && !freeLook.shouldRotate(),
                        "Native tick did not release old FreeLook interception");
            }
        } finally {
            PrinterConfig.PRINTER_NATIVE_MOVING.setBooleanValue(moving);
            PrinterConfig.PRINTER_NATIVE_OMNI.setBooleanValue(omni);
            PrinterConfig.FREE_LOOK.setBooleanValue(legacyFreeLook);
            freeLook.cameraYaw = savedYaw;
            freeLook.cameraPitch = savedPitch;
            freeLook.ticksSinceLastRotation = savedTicks;
            freeLook.enabled = savedEnabled;
        }
    }

    private static Vec3 acceleration(Input input, float yaw, float speed) throws Exception {
        Vec2 keys = new Vec2((input.left() ? 1 : 0) - (input.right() ? 1 : 0),
                (input.forward() ? 1 : 0) - (input.backward() ? 1 : 0)).normalized().scale(0.98F);
        Vec2 transformed = (Vec2) speedFactors.invoke(null, keys);
        return (Vec3) toVelocity.invoke(null, new Vec3(transformed.x, 0, transformed.y), speed, yaw);
    }

    private static final class Fixture implements AutoCloseable {
        private final Minecraft client;
        private final FixtureWorld world;
        private final FixturePlayer player;
        private final Unsafe unsafe;

        private Fixture() throws Exception {
            Field unsafeField = Unsafe.class.getDeclaredField("theUnsafe");
            unsafeField.setAccessible(true);
            unsafe = (Unsafe) unsafeField.get(null);
            client = (Minecraft) unsafe.allocateInstance(Minecraft.class);
            StateInteractionTestFixture.setScreen(client, null);
            // Real Litematica's BlockItem mixin initializes its defaults via
            // MaLiLib FileUtils; give it the existing Gradle task directory.
            set(Minecraft.class, client, "gameDirectory", new File(System.getProperty("user.dir")).getAbsoluteFile());
            world = (FixtureWorld) unsafe.allocateInstance(FixtureWorld.class);
            player = (FixturePlayer) unsafe.allocateInstance(FixturePlayer.class);
            world.blocks = new HashMap<>();
            world.border = new WorldBorder();
            world.player = player;
            player.abilities = new Abilities();
            player.input = new FixtureInput();
            FixtureNetwork network = (FixtureNetwork) unsafe.allocateInstance(FixtureNetwork.class);
            network.packets = new ArrayList<>();
            set(LocalPlayer.class, player, "connection", network);
            set(Entity.class, player, "level", world);
            set(Entity.class, player, "eyeHeight", 1.62F);
            client.level = world;
            client.player = player;
            StateInteractionTestFixture.setCameraEntity(client, player);
            set(Minecraft.class, null, "instance", client);
            moveTo(new Vec3(0.5, 64, 0.5));
        }

        private void configure(Block block, float yaw, float pitch, Motion motion) throws Exception {
            MovementHandler.clearRotation();
            world.blocks.clear();
            moveTo(new Vec3(0.5, 64, 0.5));
            player.setYRot(yaw);
            player.setXRot(pitch);
            player.heldStack = new ItemStack(block.asItem());
            player.sprinting = motion == Motion.SPRINT;
            player.onGround = true;
            player.sneaking = false;
            ((FixtureInput) player.input).set(new Input(motion != Motion.STILL, false,
                    motion == Motion.DIAGONAL, false, false, false, motion == Motion.SPRINT));
        }

        private FixtureWorld newWorld() throws Exception {
            FixtureWorld result = (FixtureWorld) unsafe.allocateInstance(FixtureWorld.class);
            result.blocks = new HashMap<>();
            result.border = new WorldBorder();
            result.player = player;
            return result;
        }

        private void moveTo(Vec3 pos) throws Exception {
            set(Entity.class, player, "position", pos);
            set(Entity.class, player, "bb", new AABB(pos.x - 0.3, pos.y, pos.z - 0.3,
                    pos.x + 0.3, pos.y + 1.8, pos.z + 0.3));
        }

        @Override public void close() { MovementHandler.clearRotation(); }
    }

    private static final class FixtureInput extends ClientInput {
        private void set(Input input) {
            keyPresses = input;
            moveVector = new Vec2((input.left() ? 1 : 0) - (input.right() ? 1 : 0),
                    (input.forward() ? 1 : 0) - (input.backward() ? 1 : 0)).normalized();
        }
    }

    private static final class FixtureWorld extends ClientLevel {
        private Map<BlockPos, BlockState> blocks;
        private WorldBorder border;
        private FixturePlayer player;

        // Never invoked. Unsafe avoids the renderer/network constructor only.
        private FixtureWorld() { super(null, null, null, null, 0, 0, null, false, 0L, 0); }
        @Override public BlockState getBlockState(BlockPos pos) { return blocks.getOrDefault(pos, Blocks.AIR.defaultBlockState()); }
        @Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
        @Override public boolean hasNeighborSignal(BlockPos pos) { return false; }
        @Override public int getMinY() { return -64; }
        @Override public int getHeight() { return 384; }
        @Override public FeatureFlagSet enabledFeatures() { return FeatureFlags.VANILLA_SET; }
        @Override public WorldBorder getWorldBorder() { return border; }
        @Override public boolean isInWorldBounds(BlockPos pos) { return pos.getY() >= -64 && pos.getY() < 320; }
        @Override public boolean isUnobstructed(Entity except, VoxelShape shape) {
            if (player == except) return true;
            return shape.toAabbs().stream().noneMatch(player.getBoundingBox()::intersects);
        }
    }

    private static final class FixturePlayer extends LocalPlayer {
        private ItemStack heldStack;
        private Abilities abilities;
        private boolean sprinting;
        private boolean onGround;
        private boolean sneaking;

        // Never invoked. The tests retain Entity's real rotation and position accessors.
        private FixturePlayer() { super(null, null, null, null, null, Input.EMPTY, false, null, null); }
        @Override public double blockInteractionRange() { return 4.5; }
        @Override public ItemStack getMainHandItem() { return heldStack; }
        @Override public ItemStack getItemInHand(net.minecraft.world.InteractionHand hand) {
            return hand == net.minecraft.world.InteractionHand.MAIN_HAND ? heldStack : ItemStack.EMPTY;
        }
        @Override public boolean isDescending() { return sneaking; }
        @Override public boolean isShiftKeyDown() { return sneaking; }
        @Override public boolean isAlive() { return true; }
        @Override public boolean isSleeping() { return false; }
        @Override public boolean isPassenger() { return false; }
        @Override public boolean isFallFlying() { return false; }
        @Override public boolean isSwimming() { return false; }
        @Override public boolean isInWater() { return false; }
        @Override public boolean isInLava() { return false; }
        @Override public boolean onClimbable() { return false; }
        @Override public Abilities getAbilities() { return abilities; }
        @Override public boolean isUsingItem() { return false; }
        @Override public boolean isMovingSlowly() { return false; }
        @Override public boolean onGround() { return onGround; }
        @Override public boolean isJumping() { return false; }
        @Override public boolean isSprinting() { return sprinting; }
        @Override public void setSprinting(boolean value) { sprinting = value; }
    }

    private static final class FixtureNetwork extends ClientPacketListener {
        private List<Packet<?>> packets;
        private FixtureNetwork() { super(null, null, null); }
        @Override public void send(Packet<?> packet) { packets.add(packet); }
    }

    private static void set(Class<?> owner, Object target, String name, Object value) throws Exception {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    private static boolean close(float left, float right) { return Math.abs(left - right) < 0.001F; }

    private static boolean sameYaw(float left, float right) {
        return Float.isFinite(left) && Float.isFinite(right)
                && Math.abs(Mth.wrapDegrees(left - right)) < 0.001F;
    }

    private static void check(boolean condition, String message) {
        assertions++;
        if (!condition) throw new AssertionError(message);
    }
}
