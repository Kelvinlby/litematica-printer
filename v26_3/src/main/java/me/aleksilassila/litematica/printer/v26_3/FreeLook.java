package me.aleksilassila.litematica.printer.v26_3;

import fi.dy.masa.malilib.config.options.ConfigBoolean;
import me.aleksilassila.litematica.printer.v26_3.config.PrinterConfig;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;

public class FreeLook {
    static FreeLook INSTANCE = null;
    float cameraYaw = 0;
    float cameraPitch = 0;
    CameraType prevPerspective;
    private CameraType ownedPerspective;
    boolean enabled = false;
    int ticksSinceLastRotation = 0;

//    BooleanSetting changePers = addBooleanSetting("Change Perspective",true);
//    EnumSetting<Mode> cameraMode = addEnumSetting("Camera Mode",Mode.CAMERA);
//    FloatSetting sensitivity = addFloatSetting("Sensitivity",8,0,10);
    private FreeLook() {
        PrinterConfig.FREE_LOOK.setValueChangeCallback(this::setEnabled);
    }

    /** Native packet rotations leave normal mouse and camera controls in charge. */
    public static boolean nativeMode() {
        return PrinterConfig.PRINTER_NATIVE_MOVING.getBooleanValue()
                || PrinterConfig.PRINTER_NATIVE_OMNI.getBooleanValue();
    }

    public static FreeLook getInstance() {
        if (INSTANCE == null) {
            INSTANCE = new FreeLook();
        }
        return INSTANCE;
    }

    public void onGameTick() {
        Minecraft mc = Minecraft.getInstance();
        if (nativeMode() || !PrinterConfig.FREE_LOOK.getBooleanValue()
                || mc == null || mc.player == null || mc.options == null) {
            onDisable();
            return;
        }
        if (!enabled) onEnable();
        // F5 belongs to the user. Once changed, do not later restore an old
        // perspective as if FreeLook still owned the current choice.
        if (ownedPerspective != null && mc.options.getCameraType() != ownedPerspective) ownedPerspective = null;
        if (shouldRotate() && ((ticksSinceLastRotation -1) == PrinterConfig.FREE_LOOK_LOOK_BACK.getIntegerValue() || PrinterConfig.FREE_LOOK_LOOK_BACK_ALWAYS_ROTATE_PLAYER.getBooleanValue())) {
            if (mc.player != null) {
                // Reset player rotation. The mouse mixin only rotates the player by a delta. So without this the player
                // rotation would be offset from the camera rotation.
                mc.player.setYRot(cameraYaw);
                mc.player.setXRot(cameraPitch);
            }
        }
        ticksSinceLastRotation++;
    }

    private void setEnabled(ConfigBoolean configBoolean) {
        if (configBoolean.getBooleanValue()) {
            onEnable();
        } else {
            onDisable();
        }
    }

    void onEnable() {
        Minecraft mc = Minecraft.getInstance();
        if (nativeMode()) {
            onDisable();
            return;
        }
        if (enabled || mc == null || mc.player == null || mc.options == null) {
            return;
        }
        this.enabled = true;
        if (PrinterConfig.PRINTER_DEBUG_LOG.getBooleanValue()) System.out.println("FreeLook: onEnable");

        cameraPitch = mc.player.getXRot();
        cameraYaw = mc.player.getYRot();
        ticksSinceLastRotation = 0;
        prevPerspective = mc.options.getCameraType();
        CameraType requestedPerspective = PrinterConfig.FREE_LOOK_THIRD_PERSON.getBooleanValue()
                ? CameraType.THIRD_PERSON_BACK : CameraType.FIRST_PERSON;
        if (requestedPerspective != prevPerspective) {
            ownedPerspective = requestedPerspective;
            mc.options.setCameraType(requestedPerspective);
        }
    }

    void onDisable() {
        boolean wasEnabled = this.enabled;
        this.enabled = false;
        if (wasEnabled && PrinterConfig.PRINTER_DEBUG_LOG.getBooleanValue()) System.out.println("FreeLook: onDisable");
        Minecraft mc = Minecraft.getInstance();
        if (ownedPerspective != null && prevPerspective != null && mc != null && mc.options != null
                && mc.options.getCameraType() == ownedPerspective) mc.options.setCameraType(prevPerspective);
        ownedPerspective = null;
    }

    public boolean isEnabled() {
        Minecraft mc = Minecraft.getInstance();
        return enabled && !nativeMode() && PrinterConfig.FREE_LOOK.getBooleanValue()
                && mc != null && mc.player != null;
    }

    public boolean shouldRotate() {
        return isEnabled() && PrinterConfig.FREE_LOOK_LOOK_BACK.getIntegerValue() != 0 && ticksSinceLastRotation > PrinterConfig.FREE_LOOK_LOOK_BACK.getIntegerValue();
    }

    public float getCameraYaw() {
        return cameraYaw;
    }

    public float getCameraPitch() {
        return cameraPitch;
    }

    public void setCameraYaw(float v) {
        cameraYaw = v;
    }

    public void setCameraPitch(float v) {
        cameraPitch = v;
    }

    public void setPrevPerspective(CameraType perspective) {
        prevPerspective = perspective;
    }

    public CameraType getPrevPerspective() {
        return prevPerspective;
    }
}
