package me.aleksilassila.litematica.printer.v1_21_11;

import net.minecraft.block.Blocks;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.decoration.GlowItemFrameEntity;
import net.minecraft.entity.decoration.ItemFrameEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.packet.c2s.play.ClientStatusC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerInputC2SPacket;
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
