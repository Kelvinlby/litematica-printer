package me.aleksilassila.litematica.printer.v26_3;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerInputPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.decoration.GlowItemFrame;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.saveddata.maps.MapId;
import net.minecraft.world.phys.Vec3;

/** Tests real frame shapes and placement planning without a running server. */
final class FramePlacementChecks {
    private FramePlacementChecks() {}

    static void run() throws Exception {
        try (StateInteractionTestFixture fixture = new StateInteractionTestFixture()) {
            checkSixFaces(fixture);
            checkOccupancy(fixture);
            checkOrdinaryUseAndConfirmation(fixture);
            checkAuthoritativeDebitWithDelayedFrame(fixture);
            checkFrameContents(fixture);
            checkContentGuards(fixture);
            checkIndependentTurns(fixture);
            checkDelayedInsertionDebit(fixture);
        }
    }

    private static void checkSixFaces(StateInteractionTestFixture fixture) throws Exception {
        BlockPos support = new BlockPos(-17, 79, 15);
        for (Direction facing : Direction.values()) {
            for (boolean glowing : new boolean[]{false, true}) {
                fixture.reset();
                viewFromFace(fixture, support, facing);
                BlockPos cell = support.relative(facing);
                ItemFrame frame = glowing ? withId(new GlowItemFrame(fixture.world, cell, facing))
                        : withId(new ItemFrame(fixture.world, cell, facing));
                var target = new FramePlacement.Target(cell, facing, frame.getType());
                fixture.schematic.frames.add(frame);
                fixture.schematic.frames.add(frame);
                fixture.schematic.frames.add(withId(new ItemFrame(fixture.world, cell.offset(20, 0, 0), facing)));
                fixture.world.blocks.put(support, Blocks.STONE.defaultBlockState());

                check(FramePlacement.collect(fixture.schematic, fixture.player, 4.5).equals(List.of(target)),
                        "Frame search missed a projected face or failed to filter duplicate/distant entities: " + target);
                check(target.material().is(glowing ? Items.GLOW_ITEM_FRAME : Items.ITEM_FRAME),
                        "Frame type selected the wrong material: " + target);
                var hit = FramePlacement.prepare(fixture.client, fixture.schematic, target, 4.5);
                check(hit != null && hit.getBlockPos().equals(support) && hit.getDirection() == facing,
                        "Frame placement did not hit the projected supporting face: " + target);
                check(FramePlacement.prepare(fixture.client, fixture.schematic, target, 1.0) == null,
                        "Frame placement ignored configured reach: " + target);
            }
        }
    }

    private static void checkOccupancy(StateInteractionTestFixture fixture) throws Exception {
        fixture.reset();
        BlockPos floor = new BlockPos(0, 64, 3);
        BlockPos cell = floor.above();
        viewFromFace(fixture, floor, Direction.UP);
        var target = new FramePlacement.Target(cell, Direction.UP, EntityTypes.ITEM_FRAME);
        fixture.schematic.frames.add(withId(new ItemFrame(fixture.world, cell, Direction.UP)));
        fixture.world.blocks.put(floor, Blocks.STONE.defaultBlockState());

        fixture.world.frames.add(withId(new GlowItemFrame(fixture.world, cell, Direction.UP)));
        check(!FramePlacement.exists(fixture.world, target), "Glowing frame confirmed an ordinary frame target");
        check(FramePlacement.prepare(fixture.client, fixture.schematic, target, 4.5) == null,
                "Frame placement ignored a conflicting variant on the same face");

        fixture.world.frames.clear();
        fixture.world.frames.add(withId(new ItemFrame(fixture.world, cell, Direction.NORTH)));
        check(FramePlacement.prepare(fixture.client, fixture.schematic, target, 4.5) != null,
                "Another face in the same cell incorrectly blocked frame placement");
        fixture.world.frameSpaceEmpty = false;
        check(FramePlacement.prepare(fixture.client, fixture.schematic, target, 4.5) == null,
                "Frame placement ignored the collision check");
        fixture.world.frameSpaceEmpty = true;
        fixture.world.blocks.remove(floor);
        check(FramePlacement.prepare(fixture.client, fixture.schematic, target, 4.5) == null,
                "Frame placement accepted a missing support");
    }

    private static void checkOrdinaryUseAndConfirmation(StateInteractionTestFixture fixture) throws Exception {
        fixture.reset();
        BlockPos support = new BlockPos(0, 64, 3);
        BlockPos cell = support.above();
        viewFromFace(fixture, support, Direction.UP);
        fixture.world.blocks.put(support, Blocks.BARREL.defaultBlockState());
        fixture.schematic.frames.add(withId(new ItemFrame(fixture.world, cell, Direction.UP)));
        fixture.interaction.recordBlockPackets = true;
        fixture.player.inventory.items.set(0, Items.ITEM_FRAME.getDefaultInstance());
        var frames = new FramePrinter();
        var action = frames.plan(fixture.client, fixture.schematic, 4.5);
        check(action != null && action.send(fixture.client, fixture.player), "Frame interaction was not sent");

        check(fixture.network.blockPackets.size() == 1, "Frame placement sent multiple block interactions");
        var use = fixture.network.blockPackets.getFirst();
        int useIndex = fixture.network.packets.indexOf(use);
        check(useIndex > 0 && fixture.network.packets.get(useIndex - 1) instanceof ServerboundPlayerInputPacket press
                        && press.input().shift() && fixture.network.packets.getLast() instanceof ServerboundPlayerInputPacket release
                        && release.input().equals(Input.EMPTY) && fixture.player.input.keyPresses.equals(Input.EMPTY),
                "Frame interaction on a barrel failed to restore temporary sneak");
        check(frames.reserves(0) && frames.plan(fixture.client, fixture.schematic, 4.5) == null,
                "Frame was retried before its real entity arrived");

        fixture.world.frames.add(withId(new ItemFrame(fixture.world, cell, Direction.UP)));
        frames.tick(fixture.world);
        check(!frames.reserves(0) && frames.plan(fixture.client, fixture.schematic, 4.5) == null,
                "A confirmed frame did not settle or was placed a second time");
    }

    private static void checkAuthoritativeDebitWithDelayedFrame(StateInteractionTestFixture fixture) throws Exception {
        fixture.reset();
        BlockPos support = new BlockPos(0, 64, 3);
        BlockPos cell = support.above();
        viewFromFace(fixture, support, Direction.UP);
        fixture.world.blocks.put(support, Blocks.STONE.defaultBlockState());
        fixture.schematic.frames.add(withId(new ItemFrame(fixture.world, cell, Direction.UP)));
        fixture.interaction.recordBlockPackets = true;
        fixture.player.inventory.items.set(0, new ItemStack(Items.ITEM_FRAME, 2));
        var frames = new FramePrinter();
        var action = frames.plan(fixture.client, fixture.schematic, 4.5);
        check(action != null && action.send(fixture.client, fixture.player), "Frame debit test did not send its initial use");

        frames.observeHotbarContent(0, fixture.player.getMainHandItem());
        check(frames.reserves(0), "An unchanged hotbar count settled the frame's use");
        for (int i = 0; i < 20; i++) frames.tick(fixture.world);
        check(frames.needsFence(), "Missing frame did not wait for the interaction fence");
        var fence = new ServerboundClientCommandPacket(ServerboundClientCommandPacket.Action.REQUEST_STATS);
        frames.attachFence(fence);
        frames.onFence(fence);

        ItemStack remaining = Items.ITEM_FRAME.getDefaultInstance();
        fixture.player.inventory.items.set(0, remaining);
        frames.observeHotbarContent(0, remaining);
        check(!frames.reserves(0), "Authoritative frame debit did not release the hotbar slot");
        for (int i = 0; i < 41; i++) frames.tick(fixture.world);
        check(frames.plan(fixture.client, fixture.schematic, 4.5) == null && fixture.network.blockPackets.size() == 1,
                "A frame that was debited was retried while waiting for its delayed entity");

        BlockPos otherSupport = support.offset(2, 0, 0);
        fixture.world.blocks.put(otherSupport, Blocks.STONE.defaultBlockState());
        var otherFrame = withId(new ItemFrame(fixture.world, otherSupport.above(), Direction.UP));
        fixture.schematic.frames.add(otherFrame);
        check(frames.plan(fixture.client, fixture.schematic, 4.5) != null,
                "A debited frame prevented use of the remaining material on another target");
        fixture.schematic.frames.remove(otherFrame);

        var published = withId(new ItemFrame(fixture.world, cell, Direction.UP));
        fixture.world.frames.add(published);
        frames.tick(fixture.world);
        check(frames.plan(fixture.client, fixture.schematic, 4.5) == null,
                "Delayed entity publication allowed another placement into the occupied face");
        fixture.world.frames.remove(published);
        frames.tick(fixture.world);
        check(frames.plan(fixture.client, fixture.schematic, 4.5) != null,
                "A frame removed after entity publication could not be placed again");
    }

    private static void checkFrameContents(StateInteractionTestFixture fixture) throws Exception {
        BlockPos support = new BlockPos(-17, 79, 15);
        for (Direction facing : Direction.values()) {
            for (boolean glowing : new boolean[]{false, true}) {
                fixture.reset();
                viewFromFace(fixture, support, facing);
                fixture.world.blocks.put(support, Blocks.STONE.defaultBlockState());
                BlockPos cell = support.relative(facing);
                var projected = glowing ? withId(new GlowItemFrame(fixture.world, cell, facing))
                        : withId(new ItemFrame(fixture.world, cell, facing));
                var actual = glowing ? withId(new GlowItemFrame(fixture.world, cell, facing))
                        : withId(new ItemFrame(fixture.world, cell, facing));
                projected.setSilent(true);
                actual.setSilent(true);
                projected.setItem(Items.ARROW.getDefaultInstance());
                projected.setRotation(2);
                fixture.schematic.frames.add(projected);
                // Another frame in the same cell must never receive either half of the click.
                Direction other = facing.getAxis().isVertical() ? Direction.SOUTH : Direction.UP;
                fixture.world.frames.add(withId(new ItemFrame(fixture.world, cell, other)));
                fixture.world.frames.add(actual);
                fixture.player.inventory.items.set(2, new ItemStack(Items.ARROW, 2));
                var frames = new FramePrinter();
                if (facing == Direction.UP) fixture.player.setXRot(85.0F); // Aim off-center at the floor frame.
                sendFrameUse(fixture, frames, actual);
                check(frames.reserves(2) && actual.getItem().isEmpty(),
                        "Insertion did not reserve its item or predicted a local display");
                // Inventory debit can precede the frame's tracker update. A second click would rotate.
                fixture.player.inventory.items.set(2, Items.ARROW.getDefaultInstance());
                frames.observeHotbarContent(2, fixture.player.getMainHandItem());
                frames.tick(fixture.world);
                check(frames.plan(fixture.client, fixture.schematic, 4.5) == null,
                        "Inventory debit alone allowed another insertion");
                actual.setItem(Items.ARROW.getDefaultInstance());
                frames.tick(fixture.world);
                check(!frames.reserves(2), "Confirmed insertion kept the slot reserved");
                for (int rotation = 1; rotation <= 2; rotation++) {
                    sendFrameUse(fixture, frames, actual);
                    frames.tick(fixture.world);
                    check(actual.getRotation() == rotation - 1 && frames.plan(fixture.client, fixture.schematic, 4.5) == null,
                            "Rotation advanced before its tracker update");
                    actual.setRotation(rotation);
                    frames.tick(fixture.world);
                }
                check(frames.plan(fixture.client, fixture.schematic, 4.5) == null,
                        "Completed frame was rotated again");
                projected.setRotation(0);
                actual.setRotation(7);
                fixture.fill(ItemStack.EMPTY);
                sendFrameUse(fixture, frames, actual);
                actual.setRotation(0);
                frames.tick(fixture.world);
                check(frames.plan(fixture.client, fixture.schematic, 4.5) == null,
                        "Rotation did not wrap from seven to zero");
            }
        }
    }

    private static void checkContentGuards(StateInteractionTestFixture fixture) throws Exception {
        fixture.reset();
        BlockPos support = new BlockPos(0, 64, 3);
        BlockPos cell = support.above();
        viewFromFace(fixture, support, Direction.UP);
        fixture.world.blocks.put(support, Blocks.STONE.defaultBlockState());
        var projected = withId(new ItemFrame(fixture.world, cell, Direction.UP));
        var actual = withId(new ItemFrame(fixture.world, cell, Direction.UP));
        projected.setSilent(true);
        actual.setSilent(true);
        fixture.schematic.frames.add(projected);
        fixture.world.frames.add(actual);
        var frames = new FramePrinter();
        ItemStack wanted = Items.FILLED_MAP.getDefaultInstance();
        wanted.set(DataComponents.MAP_ID, new MapId(17));
        ItemStack other = wanted.copy();
        other.set(DataComponents.MAP_ID, new MapId(18));
        fixture.player.inventory.items.set(0, other);
        projected.setItem(wanted);
        projected.setRotation(1);
        check(frames.plan(fixture.client, fixture.schematic, 4.5) == null, "Wrong map selected for display");
        var hashes = new CompoundTag();
        hashes.putInt("37", -1271634399);
        var metadata = new CompoundTag();
        metadata.put("VV|Protocol1_21_9To1_21_11|original_hashes", hashes);
        metadata.putBoolean("VV|custom_data", true);
        ItemStack translated = wanted.copy();
        translated.set(DataComponents.CUSTOM_DATA, CustomData.of(metadata));
        check(FrameItems.matches(translated, wanted) && !FrameItems.matches(translated, other)
                        && translated.has(DataComponents.CUSTOM_DATA),
                "ViaVersion hashes prevented map matching, changed the input, or hid a different map ID");
        var withExtra = metadata.copy();
        withExtra.putString("owner", "someone");
        ItemStack special = wanted.copy();
        special.set(DataComponents.CUSTOM_DATA, CustomData.of(withExtra));
        check(!FrameItems.matches(special, wanted), "Ignored unrelated custom data on a translated map");
        fixture.player.inventory.items.set(1, translated);
        check(frames.plan(fixture.client, fixture.schematic, 1.0) == null, "Ignored configured frame reach");
        viewFromFace(fixture, support.above(), Direction.UP);
        check(frames.plan(fixture.client, fixture.schematic, 4.5) == null, "Used block reach for an entity");
        viewFromFace(fixture, support, Direction.UP);
        fixture.world.blocks.put(cell.above(), Blocks.STONE.defaultBlockState());
        check(frames.plan(fixture.client, fixture.schematic, 4.5) == null, "Inserted through a solid block");
        fixture.world.blocks.remove(cell.above());
        var conflict = withId(new ItemFrame(fixture.world, cell, Direction.UP));
        conflict.setSilent(true);
        conflict.setItem(other);
        fixture.schematic.frames.add(conflict);
        check(frames.plan(fixture.client, fixture.schematic, 4.5) == null, "Chose between conflicting map projections");
        fixture.schematic.frames.remove(conflict);
        var fill = frames.plan(fixture.client, fixture.schematic, 4.5);
        check(fill != null && fixture.player.inventory.getSelectedSlot() == 1, "Matching map was not selected");
        fixture.world.blocks.put(cell.above(), Blocks.STONE.defaultBlockState());
        check(!fill.send(fixture.client, fixture.player), "Inserted after the line of sight became blocked");
        fixture.world.blocks.remove(cell.above());
        fill = frames.plan(fixture.client, fixture.schematic, 4.5);
        actual.setItem(other);
        check(fill != null && !fill.send(fixture.client, fixture.player)
                        && frames.plan(fixture.client, fixture.schematic, 4.5) == null,
                "Clicked a frame containing another map");
        actual.setItem(translated);
        var turn = frames.plan(fixture.client, fixture.schematic, 4.5);
        projected.setItem(ItemStack.EMPTY);
        check(turn != null && !turn.send(fixture.client, fixture.player)
                        && frames.plan(fixture.client, fixture.schematic, 4.5) == null,
                "Changed an occupied frame after the schematic item disappeared");
        check(fixture.network.packets.stream().noneMatch(ServerboundInteractPacket.class::isInstance),
                "A stale frame action sent an entity packet");
    }

    private static void setupPair(StateInteractionTestFixture fixture, boolean occupied) throws Exception {
        fixture.reset();
        BlockPos floor = new BlockPos(0, 64, 3);
        viewFromFace(fixture, floor, Direction.UP);
        for (BlockPos support : List.of(floor, floor.east())) {
            fixture.world.blocks.put(support, Blocks.STONE.defaultBlockState());
            var projected = withId(new ItemFrame(fixture.world, support.above(), Direction.UP));
            var actual = withId(new ItemFrame(fixture.world, support.above(), Direction.UP));
            projected.setSilent(true);
            actual.setSilent(true);
            projected.setItem(Items.ARROW.getDefaultInstance());
            if (occupied) {
                actual.setItem(Items.ARROW.getDefaultInstance());
                projected.setRotation(1);
            }
            fixture.schematic.frames.add(projected);
            fixture.world.frames.add(actual);
        }
    }

    private static void checkIndependentTurns(StateInteractionTestFixture fixture) throws Exception {
        setupPair(fixture, true);
        fixture.fill(Items.BRICKS.getDefaultInstance());
        var frames = new FramePrinter();
        sendFrameUse(fixture, frames, fixture.world.frames.getFirst());
        sendFrameUse(fixture, frames, fixture.world.frames.getLast());
        fixture.world.frames.getLast().setRotation(1);
        for (int i = 0; i < 20; i++) frames.tick(fixture.world);
        check(frames.needsFence() && frames.plan(fixture.client, fixture.schematic, 4.5) == null,
                "Delayed turn was retried before server processing");
        var fence = new ServerboundClientCommandPacket(ServerboundClientCommandPacket.Action.REQUEST_STATS);
        frames.attachFence(fence);
        frames.onFence(fence);
        for (int i = 0; i < 19; i++) frames.tick(fixture.world);
        check(frames.plan(fixture.client, fixture.schematic, 4.5) == null, "Retried a turn before the tracker wait");
        frames.tick(fixture.world);
        sendFrameUse(fixture, frames, fixture.world.frames.getFirst());
        fixture.world.frames.getFirst().setRotation(1);
        frames.tick(fixture.world);
        check(frames.plan(fixture.client, fixture.schematic, 4.5) == null && fixture.inventorySwaps() == 0,
                "Turning two frames with a full hotbar did not settle cleanly");
    }

    private static void checkDelayedInsertionDebit(StateInteractionTestFixture fixture) throws Exception {
        setupPair(fixture, false);
        fixture.player.inventory.items.set(2, Items.ARROW.getDefaultInstance());
        // Exercise the printer's own reservations with the frame update ahead of the inventory packet.
        Runnable print = () -> {
            fixture.printer.onGameTick();
            fixture.printer.flushNativePlacements();
        };
        checkFrameUse(fixture, fixture.world.frames.getFirst(), print);
        fixture.world.frames.getFirst().setItem(Items.ARROW.getDefaultInstance());
        fixture.player.tickCount++;
        print.run();
        check(fixture.network.packets.stream().filter(ServerboundInteractPacket.class::isInstance).count() == 1
                        && Printer.pendingSlotCount(2, fixture.player.inventory.items.get(2)) > 0,
                "A second frame reused the first frame's last item before the inventory debit");
        fixture.player.inventory.items.set(2, ItemStack.EMPTY);
        Printer.observeHotbarContent(2, ItemStack.EMPTY);
        fixture.player.inventory.items.set(2, Items.ARROW.getDefaultInstance());
        fixture.player.tickCount++;
        checkFrameUse(fixture, fixture.world.frames.getLast(), print);
    }

    private static void sendFrameUse(StateInteractionTestFixture fixture, FramePrinter frames, ItemFrame actual)
            throws Exception {
        checkFrameUse(fixture, actual, () -> {
            var action = frames.plan(fixture.client, fixture.schematic, 4.5);
            check(action != null && action.send(fixture.client, fixture.player), "Missing frame interaction");
        });
    }

    private static void checkFrameUse(StateInteractionTestFixture fixture, ItemFrame actual, Runnable click)
            throws Exception {
        int before = fixture.network.packets.size();
        int swings = fixture.player.swings;
        fixture.network.packetSink = packet -> {
            if (packet instanceof ServerboundInteractPacket)
                check(fixture.player.swings == swings, "Swung before finishing the frame interaction");
        };
        try {
            click.run();
        } finally {
            fixture.network.packetSink = null;
        }
        var sent = fixture.network.packets.subList(before, fixture.network.packets.size());
        var uses = sent.stream().filter(ServerboundInteractPacket.class::isInstance)
                .map(ServerboundInteractPacket.class::cast).toList();
        // Since 26.1 vanilla sends one interaction that carries the hit location.
        check(uses.size() == 1 && fixture.interaction.blockUses == 0 && fixture.player.swings == swings + 1,
                "Expected one located frame interaction followed by one swing, got " + sent);
        var use = uses.getFirst();
        check(use.entityId() == actual.getId(), "Clicked the wrong frame");
        check(use.hand() == InteractionHand.MAIN_HAND, "Expected a main-hand frame interaction");
        Vec3 hitLocation = actual.position().add(use.location());
        Vec3 eye = fixture.player.getEyePosition();
        Vec3 hit = hitLocation;
        var box = actual.getBoundingBox();
        Vec3 end = hit.add(hit.subtract(eye).normalize().scale(0.01));
        check(box.clip(eye, end).filter(point -> point.distanceToSqr(hit) < 1.0e-10).isPresent(),
                "Relative hit missed the visible frame surface: " + hit + " for " + box);
        var player = fixture.player;
        Vec3 look = player.calculateViewVector(player.getXRot(), player.getYRot());
        box.clip(eye, eye.add(look.scale(player.entityInteractionRange()))).ifPresent(aim ->
                check(aim.distanceToSqr(hit) < 1.0e-10, "Ignored the player's exact frame hit"));
    }

    private static void viewFromFace(StateInteractionTestFixture fixture, BlockPos support, Direction facing) throws Exception {
        Vec3 eye = Vec3.atCenterOf(support).relative(facing, 3.0);
        Vec3 feet = eye.add(0.0, -fixture.player.getEyeHeight(), 0.0);
        StateInteractionTestFixture.set(Entity.class, fixture.player, "position", feet);
        StateInteractionTestFixture.set(Entity.class, fixture.player, "blockPosition", BlockPos.containing(feet));
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static int nextEntityId = 1000;

    /** Minecraft 26.x compares entities by ID, so every test frame needs a distinct one. */
    private static <T extends ItemFrame> T withId(T frame) {
        frame.setId(nextEntityId++);
        return frame;
    }
}
