package me.aleksilassila.litematica.printer.v26_3.implementation.mixin;

import com.mojang.authlib.GameProfile;
import fi.dy.masa.litematica.world.SchematicWorldHandler;
import fi.dy.masa.litematica.world.WorldSchematic;
import me.aleksilassila.litematica.printer.v26_3.LitematicaMixinMod;
import me.aleksilassila.litematica.printer.v26_3.Printer;
import me.aleksilassila.litematica.printer.v26_3.SignWriteQueue;
import me.aleksilassila.litematica.printer.v26_3.config.PrinterConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ServerboundSignUpdatePacket;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignTextSlot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LocalPlayer.class)
public class MixinClientPlayerEntity extends AbstractClientPlayer {

    @Shadow
    protected Minecraft minecraft;
    @Shadow
    public ClientPacketListener connection;
    @Unique private SignWriteQueue printer$signWrites;

    public MixinClientPlayerEntity(ClientLevel world, GameProfile profile) {
        super(world, profile);
    }

    @Inject(at = @At("TAIL"), method = "tick")
    public void tick(CallbackInfo ci) {
        if (LitematicaMixinMod.freeLook.getPrevPerspective() == null) {
            LitematicaMixinMod.freeLook.setPrevPerspective(minecraft.options.getCameraType());
        }
        if (LitematicaMixinMod.printer != null) {
//            LitematicaMixinMod.printer.actionHandler.onPostTick();
        }
    }

    @Inject(at = @At("RETURN"), method = "tick")
    private void finishInventoryTick(CallbackInfo ci) {
        // Movement-tail actions must observe the same refill delay as queued actions.
        Printer.inventoryManager.tick();
    }

    @Inject(at = @At("HEAD"), method = "tick")
    public void tickHead(CallbackInfo ci) {
        LocalPlayer clientPlayer = (LocalPlayer) (Object) this;
        if (printer$signWrites != null) {
            if (minecraft.player != clientPlayer || minecraft.level == null || !clientPlayer.isAlive()) {
                printer$signWrites.clear();
            } else {
                printer$signWrites.tick(System.nanoTime());
            }
        }
        if (LitematicaMixinMod.printer == null || LitematicaMixinMod.printer.player != clientPlayer) {
            if (LitematicaMixinMod.printer != null) LitematicaMixinMod.printer.actionHandler.clear();
            System.out.println("Initializing printer, player: " + clientPlayer + ", client: " + minecraft);
            LitematicaMixinMod.printer = new Printer(minecraft, clientPlayer);
        }
        LitematicaMixinMod.printer.actionHandler.processPreviousTickActions();
        LitematicaMixinMod.printer.onGameTick();
        LitematicaMixinMod.printer.actionHandler.processCurrentTickActions();
        LitematicaMixinMod.freeLook.onGameTick();
        LitematicaMixinMod.movementHandler.onGameTick();
    }

    @Inject(method = "openTextEdit", at = @At("HEAD"), cancellable = true)
    private void printer$queueSignText(SignBlockEntity sign, SignTextSlot front, CallbackInfo ci) {
        BlockPos pos = sign.getBlockPos();
        LocalPlayer player = (LocalPlayer) (Object) this;
        WorldSchematic schematic = SchematicWorldHandler.getSchematicWorld();
        ClientLevel world = minecraft.level;
        if (!Printer.canRunActions(minecraft, player) || sign.getLevel() != world || schematic == null
                || !(schematic.getBlockEntity(pos) instanceof SignBlockEntity target)) {
            // Opening either face for manual editing supersedes any delayed automatic submission.
            if (printer$signWrites != null) printer$signWrites.cancel(pos);
            return;
        }

        var text = target.getText(front);
        ServerboundSignUpdatePacket packet = new ServerboundSignUpdatePacket(pos,
                text.getMessages(false).stream().map(Component::getString).toList(), front);
        ClientPacketListener network = connection;
        if (printer$signWrites == null) printer$signWrites = new SignWriteQueue();
        printer$signWrites.schedule(pos, System.nanoTime(), PrinterConfig.MIN_SIGN_DELAY_MS.getIntegerValue(),
                () -> minecraft.player == player && player.isAlive() && minecraft.level == world && minecraft.getConnection() == network
                        && !sign.isRemoved() && !sign.isWaxed() && world.getBlockEntity(pos) == sign
                        && player.isWithinBlockInteractionRange(pos, 4.0D), // Vanilla SignBlockEntity editor distance.
                () -> network.send(packet));
        ci.cancel();
    }
}
