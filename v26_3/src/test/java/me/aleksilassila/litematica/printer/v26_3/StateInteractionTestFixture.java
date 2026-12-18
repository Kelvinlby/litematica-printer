package me.aleksilassila.litematica.printer.v26_3;

import fi.dy.masa.litematica.world.SchematicEntityLookup;
import fi.dy.masa.litematica.world.SchematicWorldHandler;
import fi.dy.masa.litematica.world.WorldSchematic;
import fi.dy.masa.malilib.config.options.ConfigBoolean;
import fi.dy.masa.malilib.config.options.ConfigInteger;
import me.aleksilassila.litematica.printer.v26_3.config.PrinterConfig;
import me.aleksilassila.litematica.printer.v26_3.mixin.MixinAccessorClientPlayerEntity;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.multiplayer.prediction.BlockStatePredictionHandler;
import net.minecraft.client.player.ClientInput;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.tutorial.Tutorial;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.network.PacketProcessor;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerInputPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.attribute.EnvironmentAttributeSystem;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityEquipment;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.player.Abilities;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.ItemCooldowns;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import sun.misc.Unsafe;

import java.lang.reflect.Field;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Predicate;

/** Small live-method fixture: real printer actions, captured network and inventory sinks. */
final class StateInteractionTestFixture implements AutoCloseable {
    static final BlockPos TARGET = new BlockPos(0, 65, 3);
    final Minecraft client;
    final FixturePlayer player;
    final FixtureWorld world;
    final FixtureSchematic schematic;
    final FixtureNetwork network;
    final FixtureInteraction interaction;
    Printer printer;
    private final List<Runnable> restore = new ArrayList<>();
    private final Minecraft previousClient = Minecraft.getInstance();
    private final WorldSchematic previousSchematic;
    private final Minecraft previousInventoryClient;
    private final String previousSlots = PrinterConfig.PRINTER_HOTBAR_SLOTS.getStringValue();

    StateInteractionTestFixture() throws Exception {
        // The public getter initializes rendering when no schematic exists.
        previousSchematic = (WorldSchematic) field(SchematicWorldHandler.class, "world")
                .get(SchematicWorldHandler.INSTANCE);
        Unsafe unsafe = (Unsafe) field(Unsafe.class, "theUnsafe").get(null);
        client = (Minecraft) unsafe.allocateInstance(Minecraft.class);
        setScreen(client, null);
        set(Minecraft.class, null, "instance", client);
        set(Minecraft.class, client, "gameDirectory", Path.of(".").toFile());
        player = (FixturePlayer) unsafe.allocateInstance(FixturePlayer.class);
        set(LocalPlayer.class, player, "minecraft", client);
        player.inventory = (Inventory) unsafe.allocateInstance(Inventory.class);
        set(Inventory.class, player.inventory, "items", NonNullList.withSize(36, ItemStack.EMPTY));
        player.abilities = new Abilities();
        player.abilities.mayBuild = true;
        set(Player.class, player, "abilities", player.abilities);
        InventoryMenu screen = (InventoryMenu) unsafe.allocateInstance(InventoryMenu.class);
        screen.setCarried(ItemStack.EMPTY);
        set(Player.class, player, "inventoryMenu", screen);
        player.containerMenu = screen;
        player.input = new ClientInput();
        player.cooldowns = new ItemCooldowns();
        player.reach = 4.5;
        network = (FixtureNetwork) unsafe.allocateInstance(FixtureNetwork.class);
        network.packets = new ArrayList<>(); network.inputs = new ArrayList<>(); network.blockPackets = new ArrayList<>();
        set(LocalPlayer.class, player, "connection", network);
        interaction = (FixtureInteraction) unsafe.allocateInstance(FixtureInteraction.class);
        set(MultiPlayerGameMode.class, interaction, "minecraft", client);
        set(MultiPlayerGameMode.class, interaction, "connection", network);
        world = (FixtureWorld) unsafe.allocateInstance(FixtureWorld.class);
        world.blockEntities = new HashMap<>();
        world.frames = new ArrayList<>();
        world.blocks = new HashMap<>(); world.border = new WorldBorder();
        world.attributes = EnvironmentAttributeSystem.builder().build();
        set(ClientLevel.class, world, "blockStatePredictionHandler", new BlockStatePredictionHandler());
        set(Entity.class, player, "level", world);
        set(Entity.class, player, "position", new Vec3(0.5, 64, 0.5));
        set(Entity.class, player, "eyeHeight", 1.62F);
        set(Entity.class, player, "bb", new AABB(0.2, 64, 0.2, 0.8, 65.8, 0.8));
        set(Entity.class, player, "dimensions", EntityDimensions.fixed(0.6F, 1.8F));
        set(Entity.class, player, "blockPosition", new BlockPos(0, 64, 0));
        Options options = (Options) unsafe.allocateInstance(Options.class);
        for (String name : List.of("keyShift", "keyUp", "keyDown", "keyLeft", "keyRight", "keyJump", "keySprint"))
            set(Options.class, options, name, unsafe.allocateInstance(KeyMapping.class));
        set(Minecraft.class, client, "options", options);
        setCameraEntity(client, player);
        client.player = player; client.level = world; client.gameMode = interaction;
        schematic = (FixtureSchematic) unsafe.allocateInstance(FixtureSchematic.class);
        schematic.blockEntities = new HashMap<>();
        schematic.frames = new ArrayList<>();
        schematic.blocks = new HashMap<>();
        set(SchematicWorldHandler.class, SchematicWorldHandler.INSTANCE, "world", schematic);
        previousInventoryClient = (Minecraft) field(InventoryManager.class, "mc").get(Printer.inventoryManager);
        set(InventoryManager.class, Printer.inventoryManager, "mc", client);
        PrinterConfig.PRINTER_HOTBAR_SLOTS.setValueFromString("3,4,5,6,7,8,9");
        InventoryManager.setHotbarSlots(PrinterConfig.PRINTER_HOTBAR_SLOTS);
        configure(LitematicaMixinMod.PRINT_MODE, true);
        configure(PrinterConfig.PRINTER_NATIVE_MOVING, true);
        configure(PrinterConfig.PRINTER_NATIVE_OMNI, true);
        configure(PrinterConfig.STOP_ON_MOVEMENT, false);
        configure(PrinterConfig.PRINTER_GRIM_ROTATION, false);
        configure(PrinterConfig.RAYCAST, false);
        configure(PrinterConfig.STRICT_BLOCK_FACE_CHECK, false);
        configure(PrinterConfig.NATIVE_BURST, 9);
        configure(PrinterConfig.INTERACTION_WINDOW_LIMIT, 64);
        configure(PrinterConfig.INTERACTION_WINDOW_MS, 10_000);
        configure(PrinterConfig.BLOCK_TIMEOUT, 0);
        configure(PrinterConfig.TICK_DELAY, 0);
        // Focused runs do not execute the placement suite's earlier config bootstrap.
        Class.forName("fi.dy.masa.litematica.config.Configs$Generic");
        reset();
    }

    Printer reset() throws Exception {
        world.blocks.clear(); schematic.blocks.clear();
        world.blockEntities.clear(); schematic.blockEntities.clear();
        world.frames.clear(); schematic.frames.clear(); world.frameSpaceEmpty = true;
        network.packets.clear(); network.inputs.clear(); network.blockPackets.clear();
        network.inputFailure = null;
        network.packetSink = null;
        interaction.swaps = 0; interaction.blockUses = 0; interaction.rejectBlocks = false;
        interaction.recordBlockPackets = false;
        interaction.swapSink = null;
        fill(ItemStack.EMPTY);
        player.inventory.selected = 0; player.offhand = new ItemStack(Items.TORCH, 12);
        player.sneaking = false; player.reach = 4.5; player.tickCount++;
        player.input.keyPresses = Input.EMPTY;
        client.player = player; client.level = world; setScreen(client, null);
        client.options.keyShift.setDown(false);
        setLastInput(Input.EMPTY); setVelocity(new Vec3(0.16, 0, 0)); setYaw(0);
        printer = new Printer(client, player);
        // Initialize the world lease before direct action tests track confirmations.
        printer.onGameTick();
        return printer;
    }

    void fill(ItemStack stack) {
        for (int i = 0; i < 36; i++) player.inventory.items.set(i, stack.copy());
    }

    void enableInventoryPacketApplication() throws Exception {
        // The packet handlers use this initialized player menu and apply on the fixture thread.
        player.inventory = new Inventory(player, new EntityEquipment());
        var screen = new InventoryMenu(player.inventory, false, player);
        set(Player.class, player, "inventoryMenu", screen);
        player.containerMenu = screen;
        set(ClientCommonPacketListenerImpl.class, network, "minecraft", client);
        set(Minecraft.class, client, "packetProcessor", new PacketProcessor(Thread.currentThread()));
        set(Minecraft.class, client, "tutorial", new Tutorial(client, client.options));
    }

    int inventorySwaps() {
        return interaction.swaps + (int) network.packets.stream()
                .filter(packet -> packet instanceof ServerboundContainerClickPacket click && click.containerInput() == ContainerInput.SWAP)
                .count();
    }
    void target(BlockState current, BlockState desired) {
        world.blocks.put(TARGET, current); schematic.blocks.put(TARGET, desired);
    }
    SchematicBlockState state(BlockPos pos) { return new SchematicBlockState(world, schematic, pos); }
    void setVelocity(Vec3 velocity) throws Exception { set(Entity.class, player, "deltaMovement", velocity); }
    void setLastInput(Input input) throws Exception { set(LocalPlayer.class, player, "lastSentInput", input); }
    void setYaw(float yaw) { player.setYRot(yaw); player.setXRot(0); setServerYaw(yaw); }
    void setServerYaw(float yaw) { ((MixinAccessorClientPlayerEntity) (Object) player).setLastYaw(yaw); }
    void configure(ConfigBoolean config, boolean value) {
        boolean previous = config.getBooleanValue(); restore.add(() -> config.setBooleanValue(previous));
        config.setBooleanValue(value);
    }
    void configure(ConfigInteger config, int value) {
        int previous = config.getIntegerValue(); restore.add(() -> config.setIntegerValue(previous));
        config.setIntegerValue(value);
    }
    static Field field(Class<?> owner, String name) throws Exception {
        Field field = owner.getDeclaredField(name); field.setAccessible(true); return field;
    }
    /** Minecraft 26.x keeps the open screen in Gui; an allocated client has no Gui yet. */
    static void setScreen(Minecraft client, net.minecraft.client.gui.screens.Screen screen) throws Exception {
        if (client.gui == null) {
            Unsafe unsafe = (Unsafe) field(Unsafe.class, "theUnsafe").get(null);
            set(Minecraft.class, client, "gui", unsafe.allocateInstance(net.minecraft.client.gui.Gui.class));
        }
        set(net.minecraft.client.gui.Gui.class, client.gui, "screen", screen);
    }

    /** Minecraft 26.x keeps the camera entity in the game renderer's main camera. */
    static void setCameraEntity(Minecraft client, net.minecraft.world.entity.Entity entity) throws Exception {
        Unsafe unsafe = (Unsafe) field(Unsafe.class, "theUnsafe").get(null);
        if (client.gameRenderer == null) {
            set(Minecraft.class, client, "gameRenderer",
                    unsafe.allocateInstance(net.minecraft.client.renderer.GameRenderer.class));
        }
        if (client.gameRenderer.mainCamera() == null) {
            set(net.minecraft.client.renderer.GameRenderer.class, client.gameRenderer, "mainCamera",
                    unsafe.allocateInstance(net.minecraft.client.Camera.class));
        }
        set(net.minecraft.client.Camera.class, client.gameRenderer.mainCamera(), "entity", entity);
    }

    static void set(Class<?> owner, Object instance, String name, Object value) throws Exception {
        field(owner, name).set(instance, value);
    }
    static void initializeSchematicEntities(WorldSchematic schematic) throws Exception {
        set(WorldSchematic.class, schematic, "entityLookup", new SchematicEntityLookup<Entity>() {});
    }

    private static <T extends Entity> List<T> nearbyFrames(List<ItemFrame> frames, Class<T> type, AABB box,
                                                         Predicate<? super T> predicate) {
        return frames.stream().filter(type::isInstance).map(type::cast)
                .filter(entity -> entity.getBoundingBox().intersects(box)).filter(predicate).toList();
    }
    @Override public void close() throws Exception {
        printer.actionHandler.clear();
        for (int i = restore.size() - 1; i >= 0; i--) restore.get(i).run();
        PrinterConfig.PRINTER_HOTBAR_SLOTS.setValueFromString(previousSlots);
        InventoryManager.setHotbarSlots(PrinterConfig.PRINTER_HOTBAR_SLOTS);
        Printer.inventoryManager.reset();
        set(InventoryManager.class, Printer.inventoryManager, "mc", previousInventoryClient);
        set(SchematicWorldHandler.class, SchematicWorldHandler.INSTANCE, "world", previousSchematic);
        set(Minecraft.class, null, "instance", previousClient);
    }

    static final class FixtureSchematic extends WorldSchematic {
        Map<BlockPos, BlockState> blocks;
        Map<BlockPos, BlockEntity> blockEntities;
        List<ItemFrame> frames;
        private FixtureSchematic() { super(null, null, null, null); }
        @Override public BlockEntity getBlockEntity(BlockPos pos) { return blockEntities.get(pos); }
        @Override public BlockState getBlockState(BlockPos pos) { return blocks.getOrDefault(pos, Blocks.AIR.defaultBlockState()); }
        @Override public <T extends Entity> List<T> getEntitiesOfClass(Class<T> type, AABB box, Predicate<? super T> predicate) {
            return nearbyFrames(frames, type, box, predicate);
        }
    }
    static final class FixtureWorld extends ClientLevel {
        Map<BlockPos, BlockState> blocks;
        Map<BlockPos, BlockEntity> blockEntities;
        List<ItemFrame> frames;
        boolean frameSpaceEmpty;
        WorldBorder border;
        EnvironmentAttributeSystem attributes;
        private FixtureWorld() { super(null, null, null, null, 0, 0, null, false, 0L, 0); }
        @Override public BlockEntity getBlockEntity(BlockPos pos) { return blockEntities.get(pos); }
        @Override public BlockState getBlockState(BlockPos pos) { return blocks.getOrDefault(pos, Blocks.AIR.defaultBlockState()); }
        @Override public net.minecraft.world.level.material.FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
        @Override public boolean isClientSide() { return true; }
        @Override public WorldBorder getWorldBorder() { return border; }
        @Override public boolean isInWorldBounds(BlockPos pos) { return pos.getY() >= -64 && pos.getY() < 320; }
        @Override public boolean hasChunk(int chunkX, int chunkZ) { return true; }
        @Override public boolean setBlock(BlockPos pos, BlockState state, int flags) { blocks.put(pos.immutable(), state); return true; }
        @Override public net.minecraft.world.flag.FeatureFlagSet enabledFeatures() {
            return net.minecraft.world.flag.FeatureFlags.VANILLA_SET;
        }
        @Override public boolean isUnobstructed(Entity except, net.minecraft.world.phys.shapes.VoxelShape shape) { return true; }
        @Override public boolean noCollision(AABB box) { return frameSpaceEmpty; }
        @Override public <T extends Entity> List<T> getEntitiesOfClass(Class<T> type, AABB box, Predicate<? super T> predicate) {
            return nearbyFrames(frames, type, box, predicate);
        }
        @Override public EnvironmentAttributeSystem environmentAttributes() { return attributes; }
    }
    static final class FixturePlayer extends LocalPlayer {
        Inventory inventory;
        Abilities abilities;
        ItemStack offhand;
        boolean sneaking;
        double reach;
        int swings;
        ItemCooldowns cooldowns;
        private FixturePlayer() { super(null, null, null, null, null, Input.EMPTY, false, null, null); }
        @Override public Inventory getInventory() { return inventory; }
        @Override public Abilities getAbilities() { return abilities; }
        @Override public ItemStack getOffhandItem() { return offhand; }
        @Override public boolean isShiftKeyDown() { return sneaking; }
        @Override public boolean isAlive() { return true; }
        @Override public boolean isSleeping() { return false; }
        @Override public boolean isPassenger() { return false; }
        @Override public boolean isFallFlying() { return false; }
        @Override public boolean isSwimming() { return false; }
        @Override public boolean isInWater() { return false; }
        @Override public boolean isInLava() { return false; }
        @Override public boolean onClimbable() { return false; }
        @Override public boolean isUsingItem() { return false; }
        @Override public boolean isSprinting() { return false; }
        @Override public boolean isDescending() { return sneaking; }
        @Override public double blockInteractionRange() { return reach; }
        @Override public double entityInteractionRange() { return 3.0; }
        @Override public ItemStack getMainHandItem() { return inventory.items.get(inventory.selected); }
        @Override public ItemStack getItemInHand(InteractionHand hand) { return hand == InteractionHand.MAIN_HAND ? getMainHandItem() : offhand; }
        @Override public ItemCooldowns getCooldowns() { return cooldowns; }
        @Override public boolean swing(InteractionHand hand, net.minecraft.world.item.component.SwingAnimation animation, boolean sendToSwingingEntity) { swings++; return true; }
    }
    static final class FixtureNetwork extends ClientPacketListener {
        List<Packet<?>> packets;
        List<Input> inputs;
        List<ServerboundUseItemOnPacket> blockPackets;
        RuntimeException inputFailure;
        Consumer<Packet<?>> packetSink;
        private FixtureNetwork() { super(null, null, null); }
        @Override public net.minecraft.client.multiplayer.PlayerInfo getPlayerInfo(java.util.UUID uuid) { return null; }
        @Override public void send(Packet<?> packet) {
            if (packet instanceof ServerboundPlayerInputPacket && inputFailure != null) throw inputFailure;
            if (packet instanceof ServerboundClientCommandPacket status && status.getAction() == ServerboundClientCommandPacket.Action.REQUEST_STATS) {
                InventoryFenceOrder.get(this).sent(status);
            }
            packets.add(packet);
            if (packet instanceof ServerboundPlayerInputPacket input) inputs.add(input.input());
            if (packet instanceof ServerboundUseItemOnPacket block) blockPackets.add(block);
            if (packetSink != null) packetSink.accept(packet);
        }
    }
    static final class FixtureInteraction extends MultiPlayerGameMode {
        int swaps;
        int blockUses;
        boolean rejectBlocks;
        boolean recordBlockPackets;
        BiConsumer<Integer, Integer> swapSink;
        private FixtureInteraction() { super(null, null); }
        @Override public void handleContainerInput(int syncId, int slotId, int button, ContainerInput type, Player player) {
            if (type != ContainerInput.SWAP || slotId < 9 || slotId >= 36) throw new AssertionError("Unexpected inventory operation");
            swaps++;
            ItemStack old = player.getInventory().items.get(button);
            player.getInventory().items.set(button, player.getInventory().items.get(slotId));
            player.getInventory().items.set(slotId, old);
            if (swapSink != null) swapSink.accept(slotId, button);
        }
        @Override public InteractionResult useItemOn(LocalPlayer player, InteractionHand hand, BlockHitResult hit) {
            blockUses++;
            if (recordBlockPackets) {
                try (var updates = ((ClientLevel) player.level()).getBlockStatePredictionHandler().startPredicting()) {
                    player.connection.send(new ServerboundUseItemOnPacket(hand, hit, updates.currentSequence()));
                }
            }
            return rejectBlocks ? InteractionResult.FAIL : InteractionResult.SUCCESS;
        }
    }
}
