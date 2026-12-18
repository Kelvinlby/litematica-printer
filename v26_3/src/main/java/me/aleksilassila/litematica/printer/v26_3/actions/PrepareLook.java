package me.aleksilassila.litematica.printer.v26_3.actions;

import me.aleksilassila.litematica.printer.v26_3.LitematicaMixinMod;
import me.aleksilassila.litematica.printer.v26_3.FreeLook;
import me.aleksilassila.litematica.printer.v26_3.MovementHandler;
import me.aleksilassila.litematica.printer.v26_3.Printer;
import me.aleksilassila.litematica.printer.v26_3.config.PrinterConfig;
import me.aleksilassila.litematica.printer.v26_3.implementation.PrinterPlacementContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.world.phys.Vec3;
import java.util.Optional;

public class PrepareLook extends Action {
    private static final Minecraft mc = Minecraft.getInstance();
    public final PrinterPlacementContext context;
    public Optional<Float> yaw = Optional.empty();
    public Optional<Float> pitch = Optional.empty();

    public PrepareLook(PrinterPlacementContext context) {
        this.context = context;
    }

    static float[] getNeededRotations(LocalPlayer player, Vec3 vec) {
        Vec3 eyesPos = player.getEyePosition();

        double diffX = vec.x - eyesPos.x;
        double diffY = vec.y - eyesPos.y;
        double diffZ = vec.z - eyesPos.z;

        double r = Math.sqrt(diffX * diffX + diffY * diffY + diffZ * diffZ);
        double yaw = -Math.atan2(diffX, diffZ) / Math.PI * 180;

        double pitch = -Math.asin(diffY / r) / Math.PI * 180;

        return new float[]{(float) yaw, (float) pitch};
    }

    static float[] getRotation(Direction direction) {
        switch (direction) {
            case NORTH:
                return new float[]{180.0f, 0.0f};
            case SOUTH:
                return new float[]{0.0f, 0.0f};
            case WEST:
                return new float[]{90.0f, 0.0f};
            case EAST:
                return new float[]{-90.0f, 0.0f};
            case UP:
                return new float[]{0.0f, -90.0f};
            case DOWN:
                return new float[]{0.0f, 90.0f};
            default:
                return new float[]{0.0f, 0.0f};
        }
    }

    @Override
    public boolean send(Minecraft client, LocalPlayer player) {
        if (context.isAirPlace) {
            if (context.lookDirection != null) {
                float[] targetRot = getRotation(context.lookDirection);
                this.yaw = Optional.of(targetRot[0]);
                this.pitch = Optional.of(targetRot[1]);

                if (PrinterConfig.PRINTER_DEBUG_LOG.getBooleanValue())
                    Printer.logger.info("Sending yaw for modified airplace yaw: " + yaw + ", pitch: " + pitch);

                if (PrinterConfig.PRINTER_GRIM_ROTATION.getBooleanValue()) {
                    MovementHandler.grimRotate(player, yaw.get(), pitch.get());
                } else if (PrinterConfig.ROTATE_PLAYER.getBooleanValue()) {
                    LitematicaMixinMod.printer.rotate(yaw.get(), pitch.get());
                } else {
                    MovementHandler.sendLegacyRotation(player, new ServerboundMovePlayerPacket.Rot(
                            yaw.get(), pitch.get(), player.onGround(), player.horizontalCollision));
                }
                return true;
            }
        }
        if (context.canStealth) {
            float[] targetRot = getNeededRotations(player, context.getClickLocation());

            if (PrinterConfig.ROTATE_PLAYER.getBooleanValue() && !FreeLook.nativeMode()) {
                LitematicaMixinMod.printer.rotate(targetRot[0], targetRot[1]);
            }

            this.yaw = Optional.of(targetRot[0]);
            this.pitch = Optional.of(targetRot[1]);
            if (PrinterConfig.PRINTER_GRIM_ROTATION.getBooleanValue()
                    || (FreeLook.nativeMode() && PrinterConfig.ROTATE_PLAYER.getBooleanValue())) {
                MovementHandler.grimRotate(player, targetRot[0], targetRot[1]);
            }
        } else {
            float yaw = player.getYRot();
            float pitch = player.getXRot();

            if (PrinterConfig.PRINTER_DEBUG_LOG.getBooleanValue())
                System.out.println("Sending yaw for modified yaw: " + yaw + ", pitch: " + pitch);

            this.yaw = Optional.of(yaw);
            this.pitch = Optional.of(pitch);
            if (PrinterConfig.PRINTER_GRIM_ROTATION.getBooleanValue()) {
                MovementHandler.grimRotate(player, yaw, pitch);
            }
        }
        return true;
    }

    @Override
    public String toString() {
        return "PrepareAction{" +
                "context=" + context +
                '}';
    }
}
