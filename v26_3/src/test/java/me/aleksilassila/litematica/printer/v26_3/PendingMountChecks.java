package me.aleksilassila.litematica.printer.v26_3;

import me.aleksilassila.litematica.printer.v26_3.actions.NativePlacementAction;
import me.aleksilassila.litematica.printer.v26_3.config.PrinterConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/** A batch reaches the server in order, while every solve/revalidation can still see the old world. */
final class PendingMountChecks {
    private static final BlockPos TARGET = new BlockPos(0, 65, 2);
    private static final BlockState WALL = Blocks.OAK_WALL_SIGN.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST);
    private static final BlockState STANDING = Blocks.OAK_SIGN.defaultBlockState().setValue(BlockStateProperties.ROTATION_16, 8);

    static void run() throws Exception {
        try (var f = new StateInteractionTestFixture()) {
            f.configure(PrinterConfig.PRINTER_GRIM_ROTATION, true);
            f.configure(PrinterConfig.PRINTER_IGNORE_ROTATION, false);
            for (var anchor : new BlockState[]{Blocks.STONE.defaultBlockState(), Blocks.OAK_LOG.defaultBlockState(),
                    Blocks.BRICKS.defaultBlockState()}) {
                existingSupport(f, anchor, false);
                existingSupport(f, anchor, true);
            }
            delayedUpdates(f);
            ordinaryPlacementReplies(f);
            silentUseOnReplies(f);
            leafPlacementCooldown(f);
            waterloggingReplies(f);
            creativeWaterloggingReplies(f);
            companion(f, false);
            companion(f, true);
            pendingRayObstruction(f);
        }
    }

    private static void leafPlacementCooldown(StateInteractionTestFixture f) throws Exception {
        f.reset();
        f.configure(PrinterConfig.WATERLOGGING, true);
        f.configure(PrinterConfig.BLOCK_TIMEOUT, 10);
        var dry = Blocks.OAK_LEAVES.defaultBlockState();
        var wet = dry.setValue(BlockStateProperties.WATERLOGGED, true);
        var rejected = TARGET.east();
        var dryOnly = TARGET.west();
        int sequence = 0;
        for (var pos : new BlockPos[]{TARGET, rejected, dryOnly}) {
            f.schematic.blocks.put(pos, pos.equals(dryOnly) ? dry : wet);
            Printer.trackNativeUseOn(pos, dry, new ItemStack(Items.OAK_LEAVES), ++sequence, hit(pos, Direction.DOWN));
            Printer.addTimeout(pos);
        }
        f.world.blocks.put(TARGET, dry);
        Printer.confirmNativePlacement(TARGET, dry);
        require(Printer.hasPendingPlacement(TARGET), "Dry leaf publication skipped the placement ACK");
        Printer.acknowledgeBlockActions(sequence);
        Printer.confirmNativePlacement(rejected, Blocks.AIR.defaultBlockState());
        f.world.blocks.put(dryOnly, dry);
        Printer.confirmNativePlacement(dryOnly, dry);
        require(!Printer.hasPendingPlacement(TARGET) && Printer.blockPosTimeout.stream().noneMatch(t -> t.pos.equals(TARGET)),
                "Confirmed dry leaves missed the next bucket tick while waiting out the placement delay");
        require(!Printer.hasPendingPlacement(rejected) && Printer.blockPosTimeout.stream().anyMatch(t -> t.pos.equals(rejected)),
                "Rejected leaf placement lost its retry delay");
        require(Printer.blockPosTimeout.stream().anyMatch(t -> t.pos.equals(dryOnly)),
                "A schematic requesting dry leaves lost its placement delay");

        var bucket = new ItemStack(Items.WATER_BUCKET);
        f.player.inventory.items.set(2, bucket);
        Printer.trackWaterlogging(TARGET, wet, bucket, 2, ++sequence);
        Printer.addTimeout(TARGET);
        Printer.confirmNativePlacement(TARGET, dry);
        Printer.acknowledgeBlockActions(sequence);
        require(Printer.hasPendingPlacement(TARGET) && Printer.blockPosTimeout.stream().anyMatch(t -> t.pos.equals(TARGET)),
                "A stale dry leaf update released the bucket for a duplicate use");
    }

    private static void waterloggingReplies(StateInteractionTestFixture f) throws Exception {
        f.reset();
        var dry = Blocks.OAK_LEAVES.defaultBlockState();
        var wet = dry.setValue(BlockStateProperties.WATERLOGGED, true);
        var full = new ItemStack(Items.WATER_BUCKET);
        var empty = new ItemStack(Items.BUCKET);
        f.player.inventory.items.set(2, full);
        f.player.inventory.items.set(3, full.copy());
        Printer.trackWaterlogging(TARGET, wet, full, 2, 21);
        var eye = f.player.getEyePosition();
        var moved = eye.add(0.28, 0, 0);
        require(!Printer.waitingForBucketProgress(eye) && Printer.waitingForBucketProgress(moved),
                "A stalled bucket should only hold a new use after the eye moves");
        for (int i = 0; i < 65; i++) f.printer.onGameTick();
        Printer.confirmNativePlacement(TARGET, dry);
        require(Printer.waitingForBucketProgress(moved), "A timer or a dry state let a moving bucket outrun the server");
        Printer.acknowledgeBlockActions(20);
        require(!Printer.waitingForBucketProgress(moved), "A new response did not resume independent moving targets");
        require(Printer.hasPendingPlacement(TARGET), "Timeout or a dry publication released the bucket target");
        require(!Printer.hasPendingPlacement(TARGET.east()) && Printer.pendingSlotCount(3, full) == 0,
                "One bucket blocked another coordinate or full bucket");
        Printer.trackWaterlogging(TARGET.east(), wet, full, 3, 22);
        Printer.confirmNativePlacement(TARGET.east(), wet);
        require(Printer.hasPendingPlacement(TARGET.east()), "A prematched update released a newer use before its own sequence");
        Printer.acknowledgeBlockActions(22);
        require(!Printer.hasPendingPlacement(TARGET.east()) && Printer.hasPendingPlacement(TARGET),
                "A later cumulative ACK failed to distinguish the wet target from the stale dry one");
        f.player.inventory.items.set(2, empty);
        Printer.observeHotbarContent(2, empty);
        f.player.inventory.items.set(2, full);
        Printer.reconcileHotbarSlot(2, full);
        require(Printer.hasPendingPlacement(TARGET), "Spent bucket and stale dry state allowed a second full bucket");
        Printer.confirmNativePlacement(TARGET, wet.setValue(BlockStateProperties.DISTANCE, 2));
        require(!Printer.hasPendingPlacement(TARGET), "Authoritative wet leaves with changed distance stayed reserved");

        f.reset();
        f.player.inventory.items.set(2, full);
        Printer.trackWaterlogging(TARGET, wet, full, 2, 9);
        Printer.observeHotbarContent(2, empty);
        Printer.confirmNativePlacement(TARGET, dry);
        Printer.acknowledgeBlockActions(9);
        Printer.acknowledgeBlockActions(10);
        require(Printer.hasPendingPlacement(TARGET), "Cumulative ACKs promoted an old dry state to a fresh publication");
        Printer.confirmNativePlacement(TARGET, dry);
        require(!Printer.hasPendingPlacement(TARGET), "Fresh post-ACK dry target stayed locked after the spent bucket");

        f.reset();
        var water = Blocks.WATER.defaultBlockState();
        f.world.blocks.put(TARGET.below(), Blocks.STONE.defaultBlockState());
        f.world.blocks.put(TARGET, dry);
        f.player.inventory.items.set(2, full);
        Printer.trackWaterlogging(TARGET, wet, full, 2, 4);
        Printer.confirmNativePlacement(TARGET, water);
        Printer.observeHotbarContent(2, empty);
        Printer.acknowledgeBlockActions(4);
        require(Printer.hasPendingPlacement(TARGET), "An unmatched earlier replacement cleared a still-present dry leaf");
        Printer.confirmNativePlacement(TARGET, water);
        require(Printer.hasPendingPlacement(TARGET), "An unapplied replacement allowed a bucket target to be reused");
        f.world.blocks.put(TARGET, water);
        Printer.acknowledgeBlockActions(5);
        require(!Printer.hasPendingPlacement(TARGET), "The confirmed water replacement blocked rebuilding the missing leaf");

        f.reset();
        f.player.inventory.items.set(2, full);
        Printer.trackWaterlogging(TARGET, wet, full, 2, 7);
        Printer.acknowledgeBlockActions(7);
        Printer.observeHotbarContent(2, full);
        require(Printer.hasPendingPlacement(TARGET), "ACK and an arbitrary full snapshot allowed a second bucket");
        Printer.reconcileHotbarSlot(2, full);
        require(!Printer.hasPendingPlacement(TARGET), "Folia's acknowledged rejection and ordered unspent bucket blocked retry");

        Printer.trackWaterlogging(TARGET, wet, full, 2, 8);
        Printer.observeHotbarContent(2, full);
        require(Printer.hasPendingPlacement(TARGET), "An arbitrary full inventory released a use with no ACK");
        Printer.reconcileHotbarSlot(2, full);
        require(!Printer.hasPendingPlacement(TARGET), "An ordered full unspent bucket failed to recover the isolated dropped use");
    }

    private static void creativeWaterloggingReplies(StateInteractionTestFixture f) throws Exception {
        f.reset();
        var abilities = f.player.getAbilities();
        var wet = Blocks.OAK_LEAVES.defaultBlockState().setValue(BlockStateProperties.WATERLOGGED, true);
        var full = new ItemStack(Items.WATER_BUCKET);
        try {
            abilities.instabuild = true;
            Printer.trackWaterlogging(TARGET, wet, full, 2, 11);
            Printer.acknowledgeBlockActions(11);
            for (int i = 0; i < 14; i++) f.printer.onGameTick();
            require(Printer.hasPendingPlacement(TARGET), "ACK alone allowed an immediate duplicate creative bucket");
            f.printer.onGameTick();
            require(!Printer.hasPendingPlacement(TARGET), "Creative empty-use rejection blocked retry after the wait");

            Printer.trackWaterlogging(TARGET, wet, full, 2, 12);
            for (int i = 0; i < 60; i++) f.printer.onGameTick();
            require(Printer.hasPendingPlacement(TARGET), "Creative timeout replayed a request before it was handled");
            abilities.instabuild = false;
            Printer.acknowledgeBlockActions(12);
            f.printer.onGameTick();
            require(Printer.hasPendingPlacement(TARGET), "Switching to survival retried an uncertain creative use with a paid bucket");
            Printer.confirmNativePlacement(TARGET, wet);
            require(!Printer.hasPendingPlacement(TARGET), "Authoritative block after switching modes left a reservation");

            abilities.instabuild = true;
            Printer.trackWaterlogging(TARGET, wet, full, 2, 20);
            // The delayed fence obtained for sequence 12 cannot cover a use sent after that request.
            var earlier = (ServerboundClientCommandPacket) f.network.packets.getLast();
            Printer.onPlacementFence(earlier);
            for (int i = 0; i < 16; i++) f.printer.onGameTick();
            require(Printer.hasPendingPlacement(TARGET), "A previous fence released the silent creative use");
            var covered = (ServerboundClientCommandPacket) f.network.packets.getLast();
            require(covered != earlier, "No ordered query was sent after the silent bucket");
            Printer.onPlacementFence(covered);
            f.printer.onGameTick();
            require(!Printer.hasPendingPlacement(TARGET), "Creative use without an ACK stayed stuck after its ordered query");

            abilities.instabuild = false;
            Printer.trackWaterlogging(TARGET, wet, full, 2, 13);
            abilities.instabuild = true;
            Printer.acknowledgeBlockActions(13);
            for (int i = 0; i < 60; i++) f.printer.onGameTick();
            require(Printer.hasPendingPlacement(TARGET), "Switching mode gave a survival bucket the creative retry rule");
            Printer.confirmNativePlacement(TARGET, wet);
        } finally {
            abilities.instabuild = false;
        }
    }

    private static void existingSupport(StateInteractionTestFixture f, BlockState anchor, boolean floor) throws Exception {
        f.reset();
        f.setVelocity(Vec3.ZERO);
        Direction face = floor ? Direction.UP : Direction.EAST;
        BlockPos support = TARGET.relative(face.getOpposite());
        BlockState desired = floor ? STANDING : WALL;
        f.world.blocks.put(support, anchor);
        var signs = new ItemStack(Items.OAK_SIGN, 8);
        var stones = new ItemStack(Items.STONE, 8);
        f.player.inventory.items.set(2, stones);
        f.player.inventory.items.set(3, signs);
        var first = NativePlacementSolver.solveMovingAtRotation(TARGET.south(), Blocks.STONE.defaultBlockState(), stones, 4.5, true, false, 0, 0);
        var next = NativePlacementSolver.solveMovingAtRotation(TARGET, desired, signs, 4.5, true, false, 0, 0);
        require(first != null && next != null, "Missing native batch");
        MovementHandler.onMovementSent(f.player);
        require(new NativePlacementAction(TARGET.south(), first.predicted(), stones, first, true).send(f.client, f.player),
                "Neighbor did not send");
        require(new NativePlacementAction(TARGET, desired, signs, next, true).send(f.client, f.player),
                "Existing support incurred a server round trip on " + anchor);
        var wire = f.network.blockPackets.getLast().hitResult();
        require(f.network.blockPackets.size() == 2 && support.equals(wire.getBlockPos()) && wire.getDirection() == face,
                "Batch failed to click the intended real support on " + anchor);
    }

    private static void delayedUpdates(StateInteractionTestFixture f) throws Exception {
        f.reset();
        var stone = Blocks.STONE.defaultBlockState();
        var stones = new ItemStack(Items.STONE, 8);
        var signs = new ItemStack(Items.OAK_SIGN, 8);
        var airHit = hit(TARGET, Direction.DOWN);
        var realHit = hit(TARGET.west(), Direction.EAST);
        f.world.blocks.put(TARGET.west(), stone);
        Printer.trackPlacement(TARGET.south(), stone, stones, 4);
        require(Printer.dependsOnPendingBlock(TARGET, WALL, signs, airHit), "Competing support released an ambiguous air hit");
        require(!Printer.dependsOnPendingBlock(TARGET, WALL, signs, realHit), "Unrelated support delayed a fixed mount");
        Printer.confirmNativePlacement(TARGET.south(), Blocks.AIR.defaultBlockState());
        Printer.acknowledgeBlockActions(3);
        require(Printer.dependsOnPendingBlock(TARGET, WALL, signs, airHit), "Stale world update and older ACK released a competing support");
        Printer.acknowledgeBlockActions(4);
        require(Printer.dependsOnPendingBlock(TARGET, WALL, signs, airHit), "Rejected/stale pre-ACK world update published the new stone");
        Printer.confirmNativePlacement(TARGET.south(), stone);
        require(!Printer.dependsOnPendingBlock(TARGET, WALL, signs, airHit), "Acknowledged and published support stayed pending");
        Printer.trackPlacement(TARGET.west(), stone, stones, 7);
        require(Printer.dependsOnPendingBlock(TARGET, WALL, signs, realHit), "Used an unpublished actual anchor");
        for (int tick = 0; tick < 16; tick++) f.printer.onGameTick();
        require(Printer.dependsOnPendingBlock(TARGET, WALL, signs, realHit), "Retry timer was mistaken for server processing");
        Printer.acknowledgeBlockActions(7);
        require(Printer.dependsOnPendingBlock(TARGET, WALL, signs, realHit), "An ACK supplied no state for the anchor");
        Printer.confirmNativePlacement(TARGET.west(), stone);
        require(!Printer.dependsOnPendingBlock(TARGET, WALL, signs, realHit), "Acknowledged and published anchor stayed pending");
        Printer.trackPlacement(TARGET.above(), stone, stones, 8);
        require(!Printer.dependsOnPendingBlock(TARGET, WALL, signs, airHit), "Overhead block delayed a floor-or-wall sign");
    }

    private static void ordinaryPlacementReplies(StateInteractionTestFixture f) throws Exception {
        f.reset();
        var hopper = Blocks.HOPPER.defaultBlockState();
        var stack = new ItemStack(Items.HOPPER, 64);
        var air = Blocks.AIR.defaultBlockState();
        Printer.trackPlacement(TARGET, hopper, stack, 1);
        for (int i = 0; i < 65; i++) f.printer.onGameTick();
        require(Printer.hasPendingPlacement(TARGET) && !Printer.hasPendingPlacement(TARGET.east()),
                "Expiry must guard the original coordinate and allow independent work");
        Printer.acknowledgeBlockActions(1);
        f.printer.onGameTick();
        require(Printer.hasPendingPlacement(TARGET), "ACK and a timeout are not a block state");
        Printer.confirmPlacementChunk(1, 0, f.world);
        require(Printer.hasPendingPlacement(TARGET), "Another chunk confirmed the target");
        Printer.confirmPlacementChunk(0, 0, f.world);
        require(!Printer.hasPendingPlacement(TARGET), "An actual full chunk did not confirm an empty target");

        Printer.trackPlacement(TARGET, hopper, stack, 2);
        Printer.confirmNativePlacement(TARGET, air);
        for (int i = 0; i < 65; i++) f.printer.onGameTick();
        require(Printer.hasPendingPlacement(TARGET), "A stale pre-ACK air update allowed a duplicate UseOn");
        var order = InventoryFenceOrder.get(f.network);
        var unrelated = order.expect();
        f.network.send(unrelated);
        Printer.acknowledgeBlockActions(2);
        f.printer.onGameTick();
        require(f.network.packets.getLast() instanceof ServerboundClientCommandPacket
                && f.network.packets.getLast() != unrelated, "Uncertain rejection did not schedule its own fence");
        Printer.inventoryManager.onInventoryReadbackBarrier(f.network);
        require(Printer.hasPendingPlacement(TARGET), "The inventory fence released the placement fence");
        Printer.inventoryManager.onInventoryReadbackBarrier(f.network);
        require(!Printer.hasPendingPlacement(TARGET), "Server-published rejection did not permit replanning");

        Printer.trackPlacement(TARGET, hopper, stack, 3);
        Printer.confirmNativePlacement(TARGET, hopper);
        require(Printer.hasPendingPlacement(TARGET), "An earlier matching update forgot an unprocessed use");
        Printer.acknowledgeBlockActions(3);
        require(!Printer.hasPendingPlacement(TARGET), "Matching state before ACK stayed pending");
        Printer.trackPlacement(TARGET, hopper, stack, 4);
        Printer.acknowledgeBlockActions(4);
        Printer.confirmNativePlacement(TARGET, hopper);
        require(!Printer.hasPendingPlacement(TARGET), "Matching state after ACK stayed pending");

        Printer.trackPlacement(TARGET, hopper, stack, 5);
        Printer.confirmNativePlacement(TARGET, air);
        Printer.acknowledgeBlockActions(5);
        for (int i = 0; i < 16; i++) f.printer.onGameTick();
        var oldFence = (ServerboundClientCommandPacket) f.network.packets.getLast();
        f.reset();
        Printer.trackPlacement(TARGET, hopper, stack, 1);
        Printer.onPlacementFence(oldFence);
        require(Printer.hasPendingPlacement(TARGET), "Prior session fence released a new placement");
    }

    private static void silentUseOnReplies(StateInteractionTestFixture f) throws Exception {
        f.reset();
        var stone = Blocks.STONE.defaultBlockState();
        var stack = new ItemStack(Items.STONE, 64);
        f.fill(stack);
        // Both explicitly updated wire cells are eligible, including a face across a chunk boundary.
        var across = new BlockPos(16, TARGET.getY(), TARGET.getZ());
        var indirect = TARGET.south();
        var later = TARGET.east();
        Printer.trackNativeUseOn(TARGET, stone, stack, 10, hit(TARGET, Direction.DOWN));
        Printer.trackNativeUseOn(across, stone, stack, 11, hit(across.west(), Direction.EAST));
        Printer.trackNativeUseOn(indirect, stone, stack, 12, hit(indirect.above(2), Direction.DOWN));
        for (int i = 0; i < 14; i++) f.printer.onGameTick();
        require(f.network.packets.stream().noneMatch(ServerboundClientCommandPacket.class::isInstance),
                "A missing block update triggered a probe before the normal retry interval");
        f.printer.onGameTick();
        var fence = (ServerboundClientCommandPacket) f.network.packets.getLast();
        Printer.trackNativeUseOn(later, stone, stack, 13, hit(later, Direction.UP));
        for (int i = 0; i < 60; i++) f.printer.onGameTick();
        require(f.network.packets.stream().filter(ServerboundClientCommandPacket.class::isInstance).count() == 1
                        && Printer.hasPendingPlacement(TARGET) && Printer.hasPendingPlacement(across),
                "A delayed downlink released a coordinate or sent another probe");
        Printer.onPlacementFence(fence);
        require(!Printer.hasPendingPlacement(TARGET) && !Printer.hasPendingPlacement(across)
                        && Printer.hasPendingPlacement(indirect) && Printer.hasPendingPlacement(later),
                "Silent final uses without any ACK must release only direct attempts predating their probe");
        require(Printer.pendingSlotCount(0, stack) == 4, "Silent rejection fabricated stock or a block publication");

        // A newer cumulative ACK can acknowledge a whole burst without publishing any of its cells.
        Printer.acknowledgeBlockActions(15);
        f.printer.onGameTick();
        var laterFence = (ServerboundClientCommandPacket) f.network.packets.getLast();
        require(laterFence != fence && Printer.hasPendingPlacement(later), "Cumulative ACK bypassed the ordered probe");
        Printer.onPlacementFence(fence);
        require(Printer.hasPendingPlacement(later), "Duplicate reply confirmed a later attempt");
        Printer.onPlacementFence(laterFence);
        require(!Printer.hasPendingPlacement(later) && Printer.hasPendingPlacement(indirect),
                "Cumulative ACK left the covered cell stuck or released an indirect target");

        f.reset();
        Printer.trackNativeUseOn(TARGET, stone, stack, 1, hit(TARGET, Direction.UP));
        for (int i = 0; i < 16; i++) f.printer.onGameTick();
        var delayed = (ServerboundClientCommandPacket) f.network.packets.getLast();
        // Accepted use: the delayed FIFO publishes the block before the newer statistics reply.
        f.world.blocks.put(TARGET, stone);
        Printer.confirmNativePlacement(TARGET, stone);
        Printer.onPlacementFence(delayed);
        require(!Printer.hasPendingPlacement(TARGET) && f.world.getBlockState(TARGET).equals(stone),
                "A delayed successful placement was reclassified or its published block changed");
        Printer.trackNativeUseOn(later, stone, stack, 2, hit(later, Direction.UP));
        Printer.acknowledgeBlockActions(2);
        Printer.confirmNativePlacement(later, stone);
        int packets = f.network.packets.size();
        for (int i = 0; i < 65; i++) f.printer.onGameTick();
        require(f.network.packets.size() == packets, "Normally acknowledged success sent a recovery probe");
        Printer.trackNativeUseOn(TARGET, stone, stack, 3, hit(TARGET, Direction.UP));
        for (int i = 0; i < 16; i++) f.printer.onGameTick();
        var previousWorld = (ServerboundClientCommandPacket) f.network.packets.getLast();
        f.reset();
        Printer.trackNativeUseOn(TARGET, stone, stack, 1, hit(TARGET, Direction.UP));
        Printer.onPlacementFence(previousWorld);
        require(Printer.hasPendingPlacement(TARGET), "An old world's reply released a reused sequence");
    }

    private static void companion(StateInteractionTestFixture f, boolean bed) throws Exception {
        f.reset();
        var signs = new ItemStack(Items.OAK_SIGN, 8);
        var part = TARGET.north();
        var first = bed ? part.west() : part.below();
        var base = bed ? Blocks.BED.red().defaultBlockState().setValue(BedBlock.FACING, Direction.EAST) : Blocks.OAK_DOOR.defaultBlockState();
        var otherHalf = bed ? base.setValue(BedBlock.PART, BedPart.HEAD) : base.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER);
        var material = new ItemStack(bed ? Items.BED.red() : Items.OAK_DOOR, 8);
        f.fill(material);
        f.world.blocks.put(TARGET.below(), Blocks.STONE.defaultBlockState());
        Printer.trackPlacement(first, base, material, 5);
        require(Printer.pendingSlotCount(0, material) == 1, "Second cell spent another item");
        Printer.confirmNativePlacement(first, base);
        Printer.acknowledgeBlockActions(5);
        require(Printer.hasPendingPlacement(part), "Publishing the first cell released its companion");
        require(Printer.dependsOnPendingBlock(TARGET, STANDING, signs, hit(TARGET, Direction.DOWN)), "Companion could redirect the air click");
        require(!Printer.dependsOnPendingBlock(TARGET, STANDING, signs, hit(TARGET.below(), Direction.UP)), "Companion delayed an explicit floor click");
        Printer.confirmNativePlacement(part, otherHalf);
        require(!Printer.hasPendingPlacement(part), "Published companion stayed pending");
    }

    private static void pendingRayObstruction(StateInteractionTestFixture f) throws Exception {
        f.reset();
        BlockPos target = new BlockPos(0, 65, 4);
        BlockPos obstruction = target.north(2);
        BlockState stone = Blocks.STONE.defaultBlockState();
        var signs = new ItemStack(Items.OAK_SIGN);
        var stones = new ItemStack(Items.STONE, 3);
        f.world.blocks.put(target.below(), stone);
        var floor = hit(target.below(), Direction.UP);
        Printer.trackPlacement(obstruction, stone, stones, 1);
        require(!Printer.dependsOnPendingBlock(target, STANDING, signs, floor), "Disabled raycast waited on an unrelated block");
        f.configure(PrinterConfig.RAYCAST, true);
        require(Printer.dependsOnPendingBlock(target, STANDING, signs, floor), "Missed a pending block two cells along the ray");
        Printer.acknowledgeBlockActions(1);
        Printer.confirmNativePlacement(obstruction, Blocks.AIR.defaultBlockState());
        Printer.trackPlacement(obstruction.east(), stone, stones, 2);
        require(!Printer.dependsOnPendingBlock(target, STANDING, signs, floor), "Visible floor click waited on a block beside the ray");
    }

    private static BlockHitResult hit(BlockPos cell, Direction face) {
        return new BlockHitResult(Vec3.atCenterOf(cell).add(Vec3.atLowerCornerOf(face.getUnitVec3i()).scale(0.5)), face, cell, false);
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
