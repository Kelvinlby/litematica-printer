package me.aleksilassila.litematica.printer.v26_3;

import me.aleksilassila.litematica.printer.v26_3.config.PrinterConfig;
import me.aleksilassila.litematica.printer.v26_3.guides.interaction.CycleStateGuide;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.Vec3;

/** Exercises moving toggle dispatch, packets, confirmations and movement-to-still handoffs. */
public final class MovingStateRegressionChecks {
    private static int assertions;

    public static int run() throws Exception {
        assertions = 0;
        try (StateInteractionTestFixture f = new StateInteractionTestFixture()) {
            for (Block block : new Block[]{Blocks.OAK_TRAPDOOR, Blocks.OAK_DOOR, Blocks.OAK_FENCE_GATE, Blocks.LEVER}) {
                for (boolean initial : new boolean[]{false, true}) checkToggle(f, block, initial);
            }
            checkIronExcluded(f);
            checkGateRevalidation(f);
            checkUserInputAndInventory(f);
            checkHeldToggles(f);
            checkDoorHalves(f);
            checkSchedulingPriority(f);
        }
        return assertions;
    }

    private static void checkToggle(StateInteractionTestFixture f, Block block, boolean initial) throws Exception {
        f.reset();
        BooleanProperty property = block instanceof LeverBlock ? LeverBlock.POWERED : BlockStateProperties.OPEN;
        BlockState before = block.defaultBlockState().setValue(property, initial);
        if (block instanceof FenceGateBlock) before = before.setValue(FenceGateBlock.FACING, Direction.SOUTH);
        BlockState desired = before.setValue(property, !initial);
        f.target(before, desired);
        if (block instanceof DoorBlock) putUpperHalf(f, before, desired);
        ItemStack offhand = f.player.offhand;
        float yaw = f.player.getYRot();
        MovingPrinterAction action = MovingPrinterAction.prepare(f.state(StateInteractionTestFixture.TARGET), f.player, 4.5);
        check(action != null, "Moving toggle not prepared: " + block + " initial=" + initial);
        check(action.send(f.client, f.player), "Moving toggle not sent: " + block);
        check(f.network.blockPackets.size() == 1 && f.interaction.blockUses == 0,
                "Toggle must send one server packet without a local interaction prediction");
        var packet = f.network.blockPackets.getFirst();
        check(packet.hand() == InteractionHand.MAIN_HAND && packet.hitResult().getBlockPos().equals(StateInteractionTestFixture.TARGET),
                "Moving toggle packet targeted another hand or block");
        check(f.world.getBlockState(StateInteractionTestFixture.TARGET) == before, "Toggle predicted world state locally");
        check(f.player.offhand == offhand && offhand.getCount() == 12 && f.player.getYRot() == yaw,
                "Moving toggle changed offhand or camera");
        check(f.network.inputs.isEmpty(), "Moving toggle rewrote user input");
        check(Printer.hasPendingPlacement(StateInteractionTestFixture.TARGET), "Toggle did not await a server state");
        check(!action.send(f.client, f.player), "Queued toggle clicked twice before confirmation");
        Printer.confirmNativePlacement(StateInteractionTestFixture.TARGET, before);
        check(Printer.hasPendingPlacement(StateInteractionTestFixture.TARGET), "An unchanged update released the toggle");
        for (int i = 0; i < 3; i++) {
            f.printer.onGameTick(); f.printer.flushNativePlacements();
        }
        check(f.network.blockPackets.size() == 1, "Moving rescan toggled before confirmation");
        f.world.blocks.put(StateInteractionTestFixture.TARGET, desired);
        Printer.confirmNativePlacement(StateInteractionTestFixture.TARGET, desired);
        Printer.acknowledgeBlockActions(packet.sequence());
        check(!Printer.hasPendingPlacement(StateInteractionTestFixture.TARGET), "Matching state did not confirm toggle");
        if (block instanceof DoorBlock) {
            BlockPos upper = StateInteractionTestFixture.TARGET.above();
            BlockState upperDesired = desired.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER);
            f.world.blocks.put(upper, upperDesired);
            Printer.confirmNativePlacement(upper, upperDesired);
        }
        check(MovingPrinterAction.prepare(f.state(StateInteractionTestFixture.TARGET), f.player, 4.5) == null,
                "Completed toggle remained eligible");
    }

    private static void checkIronExcluded(StateInteractionTestFixture f) throws Exception {
        for (Block block : new Block[]{Blocks.IRON_TRAPDOOR, Blocks.IRON_DOOR}) {
            f.reset();
            BlockState before = block.defaultBlockState(), desired = before.setValue(BlockStateProperties.OPEN, true);
            f.target(before, desired);
            check(CycleStateGuide.tuningProperty(before) == null
                            && MovingPrinterAction.prepare(f.state(StateInteractionTestFixture.TARGET), f.player, 4.5) == null,
                    "Iron door/trapdoor was scheduled for manual opening");
        }
    }

    private static void checkGateRevalidation(StateInteractionTestFixture f) throws Exception {
        f.reset();
        BlockState before = Blocks.OAK_FENCE_GATE.defaultBlockState().setValue(FenceGateBlock.FACING, Direction.SOUTH);
        f.target(before, before.setValue(FenceGateBlock.OPEN, true));
        MovingPrinterAction action = MovingPrinterAction.prepare(f.state(StateInteractionTestFixture.TARGET), f.player, 4.5);
        check(action != null, "Safe gate interaction not prepared");
        f.setServerYaw(180);
        check(!action.send(f.client, f.player) && f.network.blockPackets.isEmpty(),
                "Gate ignored a changed server yaw that would flip its facing");
        check(f.player.getYRot() == 0 && f.world.getBlockState(StateInteractionTestFixture.TARGET) == before,
                "Rejected gate interaction changed camera or state");
        f.setServerYaw(0); f.player.setYRot(180);
        check(!action.send(f.client, f.player), "Gate ignored a changed camera yaw");
        f.setYaw(0);
        check(action.send(f.client, f.player), "Gate failed to resume at a safe orientation");
    }

    private static void checkUserInputAndInventory(StateInteractionTestFixture f) throws Exception {
        f.reset();
        BlockState before = Blocks.OAK_TRAPDOOR.defaultBlockState();
        f.target(before, before.setValue(BlockStateProperties.OPEN, true));
        MovingPrinterAction action = MovingPrinterAction.prepare(f.state(StateInteractionTestFixture.TARGET), f.player, 4.5);
        check(action != null, "Trapdoor fixture failed to prepare");
        f.player.sneaking = true;
        check(!action.send(f.client, f.player), "Queued toggle ignored actual sneak state");
        check(MovingPrinterAction.prepare(f.state(StateInteractionTestFixture.TARGET), f.player, 4.5) == null,
                "Sneaking user obtained a moving toggle");
        f.player.sneaking = false;
        f.client.options.keyShift.setDown(true);
        check(!action.send(f.client, f.player), "Queued toggle ignored physical sneak key");
        f.client.options.keyShift.setDown(false);
        f.setLastInput(new Input(false, false, false, false, false, true, false));
        check(!action.send(f.client, f.player), "Queued toggle ignored last declared sneak input");
        f.setLastInput(Input.EMPTY);
        f.fill(new ItemStack(Items.STONE));
        f.world.blocks.put(StateInteractionTestFixture.TARGET, Blocks.STONE.defaultBlockState());
        check(!action.send(f.client, f.player), "Replaced trapdoor received a held-item use");
        check(f.network.blockPackets.isEmpty() && f.network.inputs.isEmpty() && f.player.offhand.is(Items.TORCH),
                "Blocked toggle sent an interaction, changed input or changed offhand");
        f.target(before, before.setValue(BlockStateProperties.OPEN, true));
        f.player.inventory.items.set(12, new ItemStack(Items.DIAMOND_PICKAXE));
        f.player.inventory.items.set(13, ItemStack.EMPTY);
        check(!action.send(f.client, f.player) && f.network.blockPackets.isEmpty(),
                "Held-item toggle ignored pending server updates");
        Printer.inventoryManager.onInventoryReadbackBarrier(f.network);
        check(action.send(f.client, f.player) && f.player.inventory.selected == 0 && f.inventorySwaps() == 0,
                "Toggle fetched an empty slot or tool from the backpack");

        f.reset();
        f.target(before, before.setValue(BlockStateProperties.OPEN, true));
        f.fill(new ItemStack(Items.STONE));
        f.player.inventory.items.set(1, new ItemStack(Items.WATER_BUCKET));
        f.player.inventory.items.set(4, new ItemStack(Items.STICK));
        action = MovingPrinterAction.prepare(f.state(StateInteractionTestFixture.TARGET), f.player, 4.5);
        check(action != null && action.send(f.client, f.player) && f.player.getMainHandItem().is(Items.STICK)
                        && f.inventorySwaps() == 0, "Quickbar stick was not preferred over a block or bucket");

        f.reset();
        f.fill(new ItemStack(Items.STONE));
        before = Blocks.OAK_FENCE_GATE.defaultBlockState().setValue(FenceGateBlock.FACING, Direction.SOUTH);
        f.target(before, before.setValue(BlockStateProperties.OPEN, true));
        check(MovingPrinterAction.prepare(f.state(StateInteractionTestFixture.TARGET), f.player, 4.5) == null,
                "Unrelated interaction lost its empty-hand requirement");
        f.player.inventory.items.set(5, ItemStack.EMPTY);
        check(MovingPrinterAction.prepare(f.state(StateInteractionTestFixture.TARGET), f.player, 4.5) != null,
                "Freeing one slot did not restore moving state adjustment");
    }

    private static void checkHeldToggles(StateInteractionTestFixture f) throws Exception {
        BlockPos pos = StateInteractionTestFixture.TARGET;
        for (Block block : new Block[]{Blocks.LEVER, Blocks.OAK_TRAPDOOR, net.minecraft.core.registries.BuiltInRegistries.BLOCK.getValue(net.minecraft.resources.Identifier.withDefaultNamespace("waxed_oxidized_copper_trapdoor"))}) {
            for (boolean moving : new boolean[]{false, true}) {
                f.reset();
                f.setVelocity(moving ? new Vec3(0.16, 0, 0) : Vec3.ZERO);
                f.fill(new ItemStack(Items.STONE, 8));
                f.player.inventory.items.set(0, new ItemStack(block, 7));
                f.world.blocks.put(pos.below(), Blocks.STONE.defaultBlockState());
                BlockState before = block.defaultBlockState();
                BlockState desired = before.cycle(block instanceof LeverBlock ? LeverBlock.POWERED : BlockStateProperties.OPEN);
                f.target(before, desired);
                check(schedule(f.printer), "Full inventory prevented scheduling " + block);
                f.world.blocks.put(pos, desired);
                f.printer.actionHandler.processCurrentTickActions();
                f.printer.flushNativePlacements();
                check(f.network.blockPackets.isEmpty(), "Already corrected target was toggled back");

                f.world.blocks.put(pos, before);
                check(schedule(f.printer), "Uncorrected target was skipped");
                f.printer.actionHandler.processCurrentTickActions();
                f.printer.flushNativePlacements();
                check(f.network.blockPackets.isEmpty() && f.network.packets.getLast() instanceof ServerboundClientCommandPacket,
                        "Held material was used before draining older updates");
                Printer.inventoryManager.onInventoryReadbackBarrier(f.network);
                check(schedule(f.printer), "Checked target was not reconsidered");
                f.printer.actionHandler.processCurrentTickActions();
                f.printer.flushNativePlacements();
                check(f.network.blockPackets.size() == 1 && f.interaction.blockUses == 0,
                        "Expected one sequenced toggle without prediction for " + block + ", moving=" + moving);
                var packet = f.network.blockPackets.getFirst();
                check(packet.hitResult().getBlockPos().equals(pos) && packet.hand() == InteractionHand.MAIN_HAND
                                && packet.hitResult().getDirection() == Direction.DOWN,
                        "Wrong toggle target or hand");
                check(f.inventorySwaps() == 0 && f.player.inventory.selected == 0
                                && Printer.pendingSlotCount(0, f.player.getMainHandItem()) == 0,
                        "State interaction reserved or swapped materials");
                // Cross the old timeout and switch between both dispatch paths before the reply.
                f.setVelocity(moving ? Vec3.ZERO : new Vec3(0.16, 0, 0));
                if (moving) Printer.acknowledgeBlockActions(packet.sequence());
                for (int tick = 0; tick < 65; tick++) {
                    f.player.tickCount++;
                    f.printer.onGameTick();
                    f.printer.actionHandler.processCurrentTickActions();
                    f.printer.flushNativePlacements();
                }
                check(Printer.hasPendingPlacement(pos) && f.network.blockPackets.size() == 1,
                        "A delayed response caused another click");
                f.world.blocks.put(pos, desired);
                Printer.confirmNativePlacement(pos, desired);
                if (!moving) Printer.acknowledgeBlockActions(packet.sequence());
                check(!Printer.hasPendingPlacement(pos), "Confirmed toggle remained pending");
                // Deliver the recovery probe after the delayed block and ACK, in wire order.
                Printer.inventoryManager.onInventoryReadbackBarrier(f.network);
            }
        }
    }

    private static void putUpperHalf(StateInteractionTestFixture f, BlockState before, BlockState desired) {
        BlockPos upper = StateInteractionTestFixture.TARGET.above();
        f.world.blocks.put(upper, before.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER));
        f.schematic.blocks.put(upper, desired.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER));
    }

    private static void checkDoorHalves(StateInteractionTestFixture f) throws Exception {
        for (boolean clickUpper : new boolean[]{false, true}) {
            f.reset();
            BlockPos lower = StateInteractionTestFixture.TARGET, upper = lower.above();
            BlockState before = Blocks.OAK_DOOR.defaultBlockState(), desired = before.setValue(DoorBlock.OPEN, true);
            f.target(before, desired); putUpperHalf(f, before, desired);
            BlockPos clicked = clickUpper ? upper : lower, partner = clickUpper ? lower : upper;
            MovingPrinterAction first = MovingPrinterAction.prepare(f.state(clicked), f.player, 4.5);
            MovingPrinterAction second = MovingPrinterAction.prepare(f.state(partner), f.player, 4.5);
            check(first != null && second != null && first.send(f.client, f.player), "Door half failed to prepare/send");
            check(Printer.hasPendingPlacement(lower) && Printer.hasPendingPlacement(upper),
                    "Door toggle did not reserve both halves");
            check(!second.send(f.client, f.player) && f.network.blockPackets.size() == 1,
                    "Other door half immediately undid a pending toggle");
            BlockState clickedDesired = f.schematic.getBlockState(clicked);
            f.world.blocks.put(clicked, clickedDesired); Printer.confirmNativePlacement(clicked, clickedDesired);
            check(!Printer.hasPendingPlacement(clicked) && Printer.hasPendingPlacement(partner),
                    "One half confirmation incorrectly released both halves");
            f.setVelocity(Vec3.ZERO);
            check(!new CycleStateGuide(f.state(partner)).canExecute(f.player),
                    "Stopping movement allowed a legacy click while the other door half was pending");
            f.world.blocks.put(clicked, before.setValue(DoorBlock.HALF, clickUpper ? DoubleBlockHalf.UPPER : DoubleBlockHalf.LOWER));
            check(!new CycleStateGuide(f.state(clicked)).canExecute(f.player),
                    "A released door half ignored the pending partner after a stale update");
            f.configure(LitematicaMixinMod.PRINT_MODE, false);
            for (int i = 0; i < 65; i++) f.printer.onGameTick();
            check(!Printer.hasPendingPlacement(partner), "Door pending state failed to time out");
            f.configure(LitematicaMixinMod.PRINT_MODE, true);
            check(new CycleStateGuide(f.state(partner)).canExecute(f.player), "Door did not become retryable after timeout");
        }
    }

    private static void checkSchedulingPriority(StateInteractionTestFixture f) throws Exception {
        f.reset();
        BlockState trapdoor = Blocks.OAK_TRAPDOOR.defaultBlockState();
        f.target(trapdoor, trapdoor.setValue(BlockStateProperties.OPEN, true));
        BlockPos ordinary = StateInteractionTestFixture.TARGET.east();
        f.schematic.blocks.put(ordinary, Blocks.STONE.defaultBlockState());
        f.world.blocks.put(ordinary.below(), Blocks.STONE.defaultBlockState());
        f.player.inventory.items.set(2, new ItemStack(Items.STONE, 64));
        check(schedule(f.printer), "Ordinary placement was not scheduled");
        f.printer.flushNativePlacements();
        check(Printer.hasPendingPlacement(ordinary) && !Printer.hasPendingPlacement(StateInteractionTestFixture.TARGET),
                "Moving toggle displaced ordinary placement priority");
        f.world.blocks.put(ordinary, Blocks.STONE.defaultBlockState());
        Printer.confirmNativePlacement(ordinary, Blocks.STONE.defaultBlockState());
        check(schedule(f.printer), "Moving toggle did not schedule after ordinary placement completed");
        f.printer.flushNativePlacements();
        check(Printer.hasPendingPlacement(StateInteractionTestFixture.TARGET), "Moving scheduler skipped the remaining trapdoor");
    }

    private static boolean schedule(Printer printer) {
        int side = 3 + 2 * (int) Math.ceil(LitematicaMixinMod.PRINTING_RANGE.getDoubleValue());
        for (int i = 0; i < side * side * side; i++) if (printer.onGameTick()) return true;
        return false;
    }

    private static void check(boolean value, String message) {
        assertions++;
        if (!value) throw new AssertionError(message);
    }
}
