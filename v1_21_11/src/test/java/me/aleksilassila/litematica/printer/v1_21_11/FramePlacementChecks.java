package me.aleksilassila.litematica.printer.v1_21_11;

import net.minecraft.block.Blocks;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.MapIdComponent;
import net.minecraft.component.type.NbtComponent;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.decoration.GlowItemFrameEntity;
import net.minecraft.entity.decoration.ItemFrameEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.network.packet.c2s.play.ClientStatusC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerInputC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerInteractEntityC2SPacket;
import net.minecraft.util.Hand;
import net.minecraft.util.PlayerInput;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

import java.util.List;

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
                BlockPos cell = support.offset(facing);
                ItemFrameEntity frame = glowing ? new GlowItemFrameEntity(fixture.world, cell, facing)
                        : new ItemFrameEntity(fixture.world, cell, facing);
                var target = new FramePlacement.Target(cell, facing, frame.getType());
                fixture.schematic.frames.add(frame);
                fixture.schematic.frames.add(frame);
                fixture.schematic.frames.add(new ItemFrameEntity(fixture.world, cell.add(20, 0, 0), facing));
                fixture.world.blocks.put(support, Blocks.STONE.getDefaultState());

                check(FramePlacement.collect(fixture.schematic, fixture.player, 4.5).equals(List.of(target)),
                        "Frame search missed a projected face or failed to filter duplicate/distant entities: " + target);
                check(target.material().isOf(glowing ? Items.GLOW_ITEM_FRAME : Items.ITEM_FRAME),
                        "Frame type selected the wrong material: " + target);
                var hit = FramePlacement.prepare(fixture.client, fixture.schematic, target, 4.5);
                check(hit != null && hit.getBlockPos().equals(support) && hit.getSide() == facing,
                        "Frame placement did not hit the projected supporting face: " + target);
                check(FramePlacement.prepare(fixture.client, fixture.schematic, target, 1.0) == null,
                        "Frame placement ignored configured reach: " + target);
            }
        }
    }

    private static void checkOccupancy(StateInteractionTestFixture fixture) throws Exception {
        fixture.reset();
        BlockPos floor = new BlockPos(0, 64, 3);
        BlockPos cell = floor.up();
        viewFromFace(fixture, floor, Direction.UP);
        var target = new FramePlacement.Target(cell, Direction.UP, EntityType.ITEM_FRAME);
        fixture.schematic.frames.add(new ItemFrameEntity(fixture.world, cell, Direction.UP));
        fixture.world.blocks.put(floor, Blocks.STONE.getDefaultState());

        fixture.world.frames.add(new GlowItemFrameEntity(fixture.world, cell, Direction.UP));
        check(!FramePlacement.exists(fixture.world, target), "Glowing frame confirmed an ordinary frame target");
        check(FramePlacement.prepare(fixture.client, fixture.schematic, target, 4.5) == null,
                "Frame placement ignored a conflicting variant on the same face");

        fixture.world.frames.clear();
        fixture.world.frames.add(new ItemFrameEntity(fixture.world, cell, Direction.NORTH));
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
        BlockPos cell = support.up();
        viewFromFace(fixture, support, Direction.UP);
        fixture.world.blocks.put(support, Blocks.BARREL.getDefaultState());
        fixture.schematic.frames.add(new ItemFrameEntity(fixture.world, cell, Direction.UP));
        fixture.interaction.recordBlockPackets = true;
        fixture.player.inventory.main.set(0, Items.ITEM_FRAME.getDefaultStack());
        var frames = new FramePrinter();
        var action = frames.plan(fixture.client, fixture.schematic, 4.5);
        check(action != null && action.send(fixture.client, fixture.player), "Frame interaction was not sent");

        check(fixture.network.blockPackets.size() == 1, "Frame placement sent multiple block interactions");
        var use = fixture.network.blockPackets.getFirst();
        int useIndex = fixture.network.packets.indexOf(use);
        check(useIndex > 0 && fixture.network.packets.get(useIndex - 1) instanceof PlayerInputC2SPacket press
                        && press.input().sneak() && fixture.network.packets.getLast() instanceof PlayerInputC2SPacket release
                        && release.input().equals(PlayerInput.DEFAULT) && fixture.player.input.playerInput.equals(PlayerInput.DEFAULT),
                "Frame interaction on a barrel failed to restore temporary sneak");
        check(frames.reserves(0) && frames.plan(fixture.client, fixture.schematic, 4.5) == null,
                "Frame was retried before its real entity arrived");

        fixture.world.frames.add(new ItemFrameEntity(fixture.world, cell, Direction.UP));
        frames.tick(fixture.world);
        check(!frames.reserves(0) && frames.plan(fixture.client, fixture.schematic, 4.5) == null,
                "A confirmed frame did not settle or was placed a second time");
    }

    private static void checkAuthoritativeDebitWithDelayedFrame(StateInteractionTestFixture fixture) throws Exception {
        fixture.reset();
        BlockPos support = new BlockPos(0, 64, 3);
        BlockPos cell = support.up();
        viewFromFace(fixture, support, Direction.UP);
        fixture.world.blocks.put(support, Blocks.STONE.getDefaultState());
        fixture.schematic.frames.add(new ItemFrameEntity(fixture.world, cell, Direction.UP));
        fixture.interaction.recordBlockPackets = true;
        fixture.player.inventory.main.set(0, new ItemStack(Items.ITEM_FRAME, 2));
        var frames = new FramePrinter();
        var action = frames.plan(fixture.client, fixture.schematic, 4.5);
        check(action != null && action.send(fixture.client, fixture.player), "Frame debit test did not send its initial use");

        frames.observeHotbarContent(0, fixture.player.getMainHandStack());
        check(frames.reserves(0), "An unchanged hotbar count settled the frame's use");
        for (int i = 0; i < 20; i++) frames.tick(fixture.world);
        check(frames.needsFence(), "Missing frame did not wait for the interaction fence");
        var fence = new ClientStatusC2SPacket(ClientStatusC2SPacket.Mode.REQUEST_STATS);
        frames.attachFence(fence);
        frames.onFence(fence);

        ItemStack remaining = Items.ITEM_FRAME.getDefaultStack();
        fixture.player.inventory.main.set(0, remaining);
        frames.observeHotbarContent(0, remaining);
        check(!frames.reserves(0), "Authoritative frame debit did not release the hotbar slot");
        for (int i = 0; i < 41; i++) frames.tick(fixture.world);
        check(frames.plan(fixture.client, fixture.schematic, 4.5) == null && fixture.network.blockPackets.size() == 1,
                "A frame that was debited was retried while waiting for its delayed entity");

        BlockPos otherSupport = support.add(2, 0, 0);
        fixture.world.blocks.put(otherSupport, Blocks.STONE.getDefaultState());
        var otherFrame = new ItemFrameEntity(fixture.world, otherSupport.up(), Direction.UP);
        fixture.schematic.frames.add(otherFrame);
        check(frames.plan(fixture.client, fixture.schematic, 4.5) != null,
                "A debited frame prevented use of the remaining material on another target");
        fixture.schematic.frames.remove(otherFrame);

        var published = new ItemFrameEntity(fixture.world, cell, Direction.UP);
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
                fixture.world.blocks.put(support, Blocks.STONE.getDefaultState());
                BlockPos cell = support.offset(facing);
                var projected = glowing ? new GlowItemFrameEntity(fixture.world, cell, facing)
                        : new ItemFrameEntity(fixture.world, cell, facing);
                var actual = glowing ? new GlowItemFrameEntity(fixture.world, cell, facing)
                        : new ItemFrameEntity(fixture.world, cell, facing);
                projected.setSilent(true);
                actual.setSilent(true);
                projected.setHeldItemStack(Items.ARROW.getDefaultStack());
                projected.setRotation(2);
                fixture.schematic.frames.add(projected);
                // Another frame in the same cell must never receive either half of the click.
                Direction other = facing.getAxis().isVertical() ? Direction.SOUTH : Direction.UP;
                fixture.world.frames.add(new ItemFrameEntity(fixture.world, cell, other));
                fixture.world.frames.add(actual);
                fixture.player.inventory.main.set(2, new ItemStack(Items.ARROW, 2));
                var frames = new FramePrinter();
                if (facing == Direction.UP) fixture.player.setPitch(85.0F); // Aim off-center at the floor frame.
                sendFrameUse(fixture, frames, actual);
                check(frames.reserves(2) && actual.getHeldItemStack().isEmpty(),
                        "Insertion did not reserve its item or predicted a local display");
                // Inventory debit can precede the frame's tracker update. A second click would rotate.
                fixture.player.inventory.main.set(2, Items.ARROW.getDefaultStack());
                frames.observeHotbarContent(2, fixture.player.getMainHandStack());
                frames.tick(fixture.world);
                check(frames.plan(fixture.client, fixture.schematic, 4.5) == null,
                        "Inventory debit alone allowed another insertion");
                actual.setHeldItemStack(Items.ARROW.getDefaultStack());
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
        BlockPos cell = support.up();
        viewFromFace(fixture, support, Direction.UP);
        fixture.world.blocks.put(support, Blocks.STONE.getDefaultState());
        var projected = new ItemFrameEntity(fixture.world, cell, Direction.UP);
        var actual = new ItemFrameEntity(fixture.world, cell, Direction.UP);
        projected.setSilent(true);
        actual.setSilent(true);
        fixture.schematic.frames.add(projected);
        fixture.world.frames.add(actual);
        var frames = new FramePrinter();
        ItemStack wanted = Items.FILLED_MAP.getDefaultStack();
        wanted.set(DataComponentTypes.MAP_ID, new MapIdComponent(17));
        ItemStack other = wanted.copy();
        other.set(DataComponentTypes.MAP_ID, new MapIdComponent(18));
        fixture.player.inventory.main.set(0, other);
        projected.setHeldItemStack(wanted);
        projected.setRotation(1);
        check(frames.plan(fixture.client, fixture.schematic, 4.5) == null, "Wrong map selected for display");
        var hashes = new NbtCompound();
        hashes.putInt("37", -1271634399);
        var metadata = new NbtCompound();
        metadata.put("VV|Protocol1_21_9To1_21_11|original_hashes", hashes);
        metadata.putBoolean("VV|custom_data", true);
        ItemStack translated = wanted.copy();
        translated.set(DataComponentTypes.CUSTOM_DATA, NbtComponent.of(metadata));
        check(FrameItems.matches(translated, wanted) && !FrameItems.matches(translated, other)
                        && translated.contains(DataComponentTypes.CUSTOM_DATA),
                "ViaVersion hashes prevented map matching, changed the input, or hid a different map ID");
        var withExtra = metadata.copy();
        withExtra.putString("owner", "someone");
        ItemStack special = wanted.copy();
        special.set(DataComponentTypes.CUSTOM_DATA, NbtComponent.of(withExtra));
        check(!FrameItems.matches(special, wanted), "Ignored unrelated custom data on a translated map");
        fixture.player.inventory.main.set(1, translated);
        check(frames.plan(fixture.client, fixture.schematic, 1.0) == null, "Ignored configured frame reach");
        viewFromFace(fixture, support.up(), Direction.UP);
        check(frames.plan(fixture.client, fixture.schematic, 4.5) == null, "Used block reach for an entity");
        viewFromFace(fixture, support, Direction.UP);
        fixture.world.blocks.put(cell.up(), Blocks.STONE.getDefaultState());
        check(frames.plan(fixture.client, fixture.schematic, 4.5) == null, "Inserted through a solid block");
        fixture.world.blocks.remove(cell.up());
        var conflict = new ItemFrameEntity(fixture.world, cell, Direction.UP);
        conflict.setSilent(true);
        conflict.setHeldItemStack(other);
        fixture.schematic.frames.add(conflict);
        check(frames.plan(fixture.client, fixture.schematic, 4.5) == null, "Chose between conflicting map projections");
        fixture.schematic.frames.remove(conflict);
        var fill = frames.plan(fixture.client, fixture.schematic, 4.5);
        check(fill != null && fixture.player.inventory.getSelectedSlot() == 1, "Matching map was not selected");
        fixture.world.blocks.put(cell.up(), Blocks.STONE.getDefaultState());
        check(!fill.send(fixture.client, fixture.player), "Inserted after the line of sight became blocked");
        fixture.world.blocks.remove(cell.up());
        fill = frames.plan(fixture.client, fixture.schematic, 4.5);
        actual.setHeldItemStack(other);
        check(fill != null && !fill.send(fixture.client, fixture.player)
                        && frames.plan(fixture.client, fixture.schematic, 4.5) == null,
                "Clicked a frame containing another map");
        actual.setHeldItemStack(translated);
        var turn = frames.plan(fixture.client, fixture.schematic, 4.5);
        projected.setHeldItemStack(ItemStack.EMPTY);
        check(turn != null && !turn.send(fixture.client, fixture.player)
                        && frames.plan(fixture.client, fixture.schematic, 4.5) == null,
                "Changed an occupied frame after the schematic item disappeared");
        check(fixture.network.packets.stream().noneMatch(PlayerInteractEntityC2SPacket.class::isInstance),
                "A stale frame action sent an entity packet");
    }

    private static void setupPair(StateInteractionTestFixture fixture, boolean occupied) throws Exception {
        fixture.reset();
        BlockPos floor = new BlockPos(0, 64, 3);
        viewFromFace(fixture, floor, Direction.UP);
        for (BlockPos support : List.of(floor, floor.east())) {
            fixture.world.blocks.put(support, Blocks.STONE.getDefaultState());
            var projected = new ItemFrameEntity(fixture.world, support.up(), Direction.UP);
            var actual = new ItemFrameEntity(fixture.world, support.up(), Direction.UP);
            projected.setSilent(true);
            actual.setSilent(true);
            projected.setHeldItemStack(Items.ARROW.getDefaultStack());
            if (occupied) {
                actual.setHeldItemStack(Items.ARROW.getDefaultStack());
                projected.setRotation(1);
            }
            fixture.schematic.frames.add(projected);
            fixture.world.frames.add(actual);
        }
    }

    private static void checkIndependentTurns(StateInteractionTestFixture fixture) throws Exception {
        setupPair(fixture, true);
        fixture.fill(Items.BRICKS.getDefaultStack());
        var frames = new FramePrinter();
        sendFrameUse(fixture, frames, fixture.world.frames.getFirst());
        sendFrameUse(fixture, frames, fixture.world.frames.getLast());
        fixture.world.frames.getLast().setRotation(1);
        for (int i = 0; i < 20; i++) frames.tick(fixture.world);
        check(frames.needsFence() && frames.plan(fixture.client, fixture.schematic, 4.5) == null,
                "Delayed turn was retried before server processing");
        var fence = new ClientStatusC2SPacket(ClientStatusC2SPacket.Mode.REQUEST_STATS);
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
        fixture.player.inventory.main.set(2, Items.ARROW.getDefaultStack());
        // Exercise the printer's own reservations with the frame update ahead of the inventory packet.
        Runnable print = () -> {
            fixture.printer.onGameTick();
            fixture.printer.flushNativePlacements();
        };
        checkFrameUse(fixture, fixture.world.frames.getFirst(), print);
        fixture.world.frames.getFirst().setHeldItemStack(Items.ARROW.getDefaultStack());
        fixture.player.age++;
        print.run();
        check(fixture.network.packets.stream().filter(PlayerInteractEntityC2SPacket.class::isInstance).count() == 2
                        && Printer.pendingSlotCount(2, fixture.player.inventory.main.get(2)) > 0,
                "A second frame reused the first frame's last item before the inventory debit");
        fixture.player.inventory.main.set(2, ItemStack.EMPTY);
        Printer.observeHotbarContent(2, ItemStack.EMPTY);
        fixture.player.inventory.main.set(2, Items.ARROW.getDefaultStack());
        fixture.player.age++;
        checkFrameUse(fixture, fixture.world.frames.getLast(), print);
    }

    private static void sendFrameUse(StateInteractionTestFixture fixture, FramePrinter frames, ItemFrameEntity actual)
            throws Exception {
        checkFrameUse(fixture, actual, () -> {
            var action = frames.plan(fixture.client, fixture.schematic, 4.5);
            check(action != null && action.send(fixture.client, fixture.player), "Missing frame interaction");
        });
    }

    private static void checkFrameUse(StateInteractionTestFixture fixture, ItemFrameEntity actual, Runnable click)
            throws Exception {
        int before = fixture.network.packets.size();
        int swings = fixture.player.swings;
        fixture.network.packetSink = packet -> {
            if (packet instanceof PlayerInteractEntityC2SPacket)
                check(fixture.player.swings == swings, "Swung before finishing the frame interaction");
        };
        try {
            click.run();
        } finally {
            fixture.network.packetSink = null;
        }
        var sent = fixture.network.packets.subList(before, fixture.network.packets.size());
        var uses = sent.stream().filter(PlayerInteractEntityC2SPacket.class::isInstance)
                .map(PlayerInteractEntityC2SPacket.class::cast).toList();
        check(uses.size() == 2 && sent.indexOf(uses.getLast()) == sent.indexOf(uses.getFirst()) + 1
                        && fixture.interaction.blockUses == 0 && fixture.player.swings == swings + 1,
                "Expected consecutive INTERACT_AT and INTERACT followed by one swing, got " + sent);
        var handler = new PlayerInteractEntityC2SPacket.Handler() {
            Vec3d hit;
            @Override public void interactAt(Hand hand, Vec3d pos) {
                check(hit == null && hand == Hand.MAIN_HAND, "Unexpected frame INTERACT_AT");
                hit = actual.getEntityPos().add(pos);
            }
            @Override public void interact(Hand hand) {
                check(hit != null && hand == Hand.MAIN_HAND, "Expected main-hand INTERACT after INTERACT_AT");
            }
            @Override public void attack() { throw new AssertionError("Attacked frame"); }
        };
        var id = StateInteractionTestFixture.field(PlayerInteractEntityC2SPacket.class, "entityId");
        for (var use : uses) {
            check(id.getInt(use) == actual.getId(), "Clicked the wrong frame");
            use.handle(handler);
        }
        Vec3d eye = fixture.player.getEyePos();
        Vec3d hit = handler.hit;
        var box = actual.getBoundingBox();
        Vec3d end = hit.add(hit.subtract(eye).normalize().multiply(0.01));
        check(box.raycast(eye, end).filter(point -> point.squaredDistanceTo(hit) < 1.0e-10).isPresent(),
                "Relative hit missed the visible frame surface: " + hit + " for " + box);
        var player = fixture.player;
        Vec3d look = player.getRotationVector(player.getPitch(), player.getYaw());
        box.raycast(eye, eye.add(look.multiply(player.getEntityInteractionRange()))).ifPresent(aim ->
                check(aim.squaredDistanceTo(hit) < 1.0e-10, "Ignored the player's exact frame hit"));
    }

    private static void viewFromFace(StateInteractionTestFixture fixture, BlockPos support, Direction facing) throws Exception {
        Vec3d eye = Vec3d.ofCenter(support).offset(facing, 3.0);
        Vec3d feet = eye.add(0.0, -fixture.player.getStandingEyeHeight(), 0.0);
        StateInteractionTestFixture.set(Entity.class, fixture.player, "pos", feet);
        StateInteractionTestFixture.set(Entity.class, fixture.player, "blockPos", BlockPos.ofFloored(feet));
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
