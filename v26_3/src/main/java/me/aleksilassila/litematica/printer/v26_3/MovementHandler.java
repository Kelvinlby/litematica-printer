package me.aleksilassila.litematica.printer.v26_3;

import com.mojang.blaze3d.platform.InputConstants;
import me.aleksilassila.litematica.printer.v26_3.config.PrinterConfig;
import me.aleksilassila.litematica.printer.v26_3.mixin.MixinAccessorClientPlayerEntity;
import me.aleksilassila.litematica.printer.v26_3.mixin.MixinAccessorKeyBinding;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.CraftingScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.player.ClientInput;
import net.minecraft.client.player.KeyboardInput;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import me.aleksilassila.litematica.printer.v26_3.mixin.InputAccessor;

public class MovementHandler {
    private static Float serverYaw;
    private static Float serverPitch;
    private static LocalPlayer rotationOwner;
    private static int inputSteps;
    private static float movementSpeedScale = 1.0F;
    private static boolean inputValidated;
    private static boolean movementSent;
    private static float sentYaw;
    private static float sentPitch;
    private static WaterTurn waterTurn;
    private boolean ownsLegacyKeys;

    private static Minecraft mc() {
        return Minecraft.getInstance();
    }

    /** Read-only feasibility check, including keys pressed since the last player tick. */
    public static boolean canRequestRotation(float yaw, float pitch) {
        Minecraft client = mc();
        if (client == null || !Float.isFinite(yaw) || !Float.isFinite(pitch)
                || !supportsRotation(client.player)) return false;
        return movementPlan(client.player, anticipatedInput(client), yaw, false) != null;
    }

    private static Input anticipatedInput(Minecraft client) {
        if (client.options == null || client.gui.screen() != null) return client.player.input.keyPresses;
        var options = client.options;
        return new Input(options.keyUp.isDown(), options.keyDown.isDown(),
                options.keyLeft.isDown(), options.keyRight.isDown(), options.keyJump.isDown(),
                options.keyShift.isDown(), options.keySprint.isDown());
    }

    /**
     * Reserve this tick's vanilla movement rotation. Call before movement, then
     * send placement only after sentRotationMatches succeeds. No extra movement
     * packet is sent and no camera or player rotation field is changed.
     */
    public static boolean requestRotation(float yaw, float pitch) {
        if (!canRequestRotation(yaw, pitch)) return false;
        clearRotation();
        serverYaw = Mth.wrapDegrees(yaw);
        serverPitch = Math.max(-90.0F, Math.min(90.0F, pitch));
        rotationOwner = mc().player;
        inputValidated = false;
        return true;
    }

    /** Called once at the beginning of the printer tick. */
    public static void beginPrinterTick() {
        if (waterTurn != null) finishWaterTurn(waterTurn.player);
        clearRotation();
    }

    /** A real one-tick turn. Normal travel, movement packets and item use all see the same player and input. */
    private static final class WaterTurn {
        final LocalPlayer player;
        final float originalYaw, originalPitch, yaw, pitch;
        ClientInput input;
        Input originalKeys, turnedKeys;
        Vec2 originalVector, turnedVector;

        WaterTurn(LocalPlayer player, float yaw, float pitch) {
            this.player = player;
            originalYaw = player.getYRot();
            originalPitch = player.getXRot();
            this.yaw = yaw;
            this.pitch = pitch;
        }
    }

    public static boolean canTurnForWater(LocalPlayer player, float yaw) {
        if (!(player.input instanceof KeyboardInput) || hasRotation()) return false;
        if (!supportsRotation(player)) {
            // A player standing in shallow water or hovering in creative has no input to redirect.
            boolean still = player.onGround() ? player.getDeltaMovement().horizontalDistanceSqr() <= 1.0E-10
                    : player.getAbilities().flying && player.getDeltaMovement().lengthSqr() <= 1.0E-10;
            if (!still || player.isPassenger() || !player.isAlive() || player.isSleeping()
                    || player.isFallFlying() || player.isSwimming() || player.input.keyPresses.jump()
                    || player.input.keyPresses.shift() || player.input.getMoveVector().lengthSquared() != 0) return false;
        }
        MovementPlan plan = movementPlan(player, player.input.keyPresses, yaw, false);
        return plan != null && !(plan.stopSprinting() && (player.isSprinting() || player.input.keyPresses.sprint()));
    }

    public static void planWaterTurn(LocalPlayer player, float yaw, float pitch) {
        waterTurn = new WaterTurn(player, yaw, pitch);
    }

    public static void applyWaterTurn(LocalPlayer player) {
        WaterTurn turn = waterTurn;
        if (turn == null || turn.player != player || turn.originalYaw != player.getYRot()
                || turn.originalPitch != player.getXRot() || !canTurnForWater(player, turn.yaw)) return;
        Input keys = player.input.keyPresses;
        MovementPlan plan = movementPlan(player, keys, turn.yaw, true);
        if (plan == null) return;
        turn.input = player.input;
        turn.originalKeys = keys;
        turn.originalVector = turn.input.getMoveVector();
        if (plan.steps() != 0) {
            turn.turnedKeys = rotateInput(keys, plan.steps());
            int sideways = (turn.turnedKeys.left() ? 1 : 0) - (turn.turnedKeys.right() ? 1 : 0);
            int forward = (turn.turnedKeys.forward() ? 1 : 0) - (turn.turnedKeys.backward() ? 1 : 0);
            turn.turnedVector = new Vec2(sideways, forward).normalized();
            turn.input.keyPresses = turn.turnedKeys;
            ((InputAccessor) turn.input).printer$setMovementVector(turn.turnedVector);
        }
        player.setYRot(turn.yaw);
        player.setXRot(turn.pitch);
    }

    public static void finishWaterTurn(LocalPlayer player) {
        WaterTurn turn = waterTurn;
        if (turn == null || turn.player != player) return;
        waterTurn = null;
        if (turn.input == null) return;
        if (turn.input.keyPresses == turn.turnedKeys) turn.input.keyPresses = turn.originalKeys;
        if (turn.input.getMoveVector() == turn.turnedVector) {
            ((InputAccessor) turn.input).printer$setMovementVector(turn.originalVector);
        }
        if (player.getYRot() == turn.yaw) player.setYRot(turn.originalYaw);
        if (player.getXRot() == turn.pitch) player.setXRot(turn.originalPitch);
    }

    public static void clearRotation() {
        serverYaw = null;
        serverPitch = null;
        rotationOwner = null;
        inputSteps = 0;
        movementSpeedScale = 1.0F;
        inputValidated = false;
        movementSent = false;
    }

    public static boolean hasRotation() {
        return serverYaw != null && serverPitch != null && mc() != null && rotationOwner == mc().player;
    }

    public static float serverYaw(float fallback) {
        return hasRotation() && inputValidated ? serverYaw : fallback;
    }

    public static float serverPitch(float fallback) {
        return hasRotation() && inputValidated ? serverPitch : fallback;
    }

    /**
     * Validate after vanilla has sampled keys and applied auto-jump, but before
     * integrating movement. Revalidating after physics could select a different
     * input/rotation than the pair that produced this tick's displacement.
     */
    public static void validateMovementInput(LocalPlayer player) {
        if (inputValidated || !hasRotation()) return;
        if (player != rotationOwner || !supportsRotation(player)) {
            clearRotation();
            return;
        }
        MovementPlan plan = movementPlan(player, player.input.keyPresses, serverYaw, true);
        if (plan == null) {
            clearRotation();
            return;
        }
        inputSteps = plan.steps();
        movementSpeedScale = plan.speedScale();
        // LocalPlayer has already decided sprinting for this tick. Its
        // superclass calls tickMovementInput before jump/travel, so this changes
        // both the actual physics and vanilla's later sprint-state packet.
        if (plan.stopSprinting() && player.isSprinting()) player.setSprinting(false);
        inputValidated = true;
    }

    private static MovementPlan movementPlan(LocalPlayer player, Input original,
                                              float requestedYaw, boolean validateVector) {
        int sideways = (original.left() ? 1 : 0) - (original.right() ? 1 : 0);
        int forward = (original.forward() ? 1 : 0) - (original.backward() ? 1 : 0);
        float delta = Mth.wrapDegrees(player.getYRot() - requestedYaw);
        int steps = Math.round(delta / 45.0F);
        boolean hasInput = sideways != 0 || forward != 0;
        boolean changesYaw = Math.abs(delta) > 0.001F;
        if (hasInput && Math.abs(Mth.wrapDegrees(delta - steps * 45.0F)) > 0.001F) {
            return null;
        }
        if (validateVector && changesYaw) {
            Vec2 expected = new Vec2(sideways, forward).normalized();
            Vec2 actual = player.input.getMoveVector();
            // A movement module may replace vanilla's vector without changing
            // its declared keys. Do not compensate a different input model.
            if (Math.abs(expected.x - actual.x) > 0.0001F || Math.abs(expected.y - actual.y) > 0.0001F) {
                return null;
            }
        }
        if (!hasInput) steps = 0;
        Input declared = rotateInput(original, steps);
        boolean stopSprinting = !declared.forward();
        // A sprint jump adds a yaw-dependent impulse, unlike ordinary airborne
        // acceleration. Reject only that takeoff, not the whole airborne arc.
        // A side/back placement stops sprinting before physics and has no impulse.
        boolean maySprint = player.isSprinting() || (!validateVector && original.sprint());
        if (changesYaw && player.onGround() && original.jump() && maySprint && !stopSprinting) return null;
        // Modern vanilla gives cardinal input length .98, diagonal length 1.
        // A 45-degree turn swaps these. Preserve direction and match the speed
        // implied by the declared keys; do not rotate the local movement vector.
        float slowdown = 1.0F;
        if ((steps & 1) != 0) {
            // The printer pauses during active item use; do not guess a modded
            // item's movement factor if another caller reserves a rotation.
            if (player.isUsingItem()) return null;
            if (player.isMovingSlowly()) slowdown *= (float) player.getAttributeValue(Attributes.SNEAKING_SPEED);
        }
        return new MovementPlan(steps, movementSpeedScaleForInput(original, steps, slowdown), stopSprinting);
    }

    private record MovementPlan(int steps, float speedScale, boolean stopSprinting) {}

    private static boolean supportsRotation(LocalPlayer player) {
        return player != null && player.input != null && player.isAlive() && !player.isSleeping()
                && !player.isPassenger() && !player.isFallFlying() && !player.isSwimming()
                && !player.isInWater() && !player.isInLava() && !player.onClimbable()
                && !player.getAbilities().flying;
    }

    /** Only the native PlayerInput packet is rewritten, never local key state. */
    public static Input declaredInput(Input original) {
        return hasRotation() && inputValidated ? rotateInput(original, inputSteps) : original;
    }

    private static Input rotateInput(Input original, int steps) {
        int sideways = (original.left() ? 1 : 0) - (original.right() ? 1 : 0);
        int forward = (original.forward() ? 1 : 0) - (original.backward() ? 1 : 0);
        if (steps == 0 || (sideways == 0 && forward == 0)) return original;
        int direction = Math.floorMod(Math.round((float) Math.toDegrees(Math.atan2(-sideways, forward)) / 45.0F) + steps, 8);
        boolean left = direction >= 5 && direction <= 7;
        boolean right = direction >= 1 && direction <= 3;
        boolean ahead = direction == 7 || direction <= 1;
        boolean behind = direction >= 3 && direction <= 5;
        return new Input(ahead, behind, left, right, original.jump(), original.shift(), original.sprint());
    }

    static float movementSpeedScaleForInput(Input original, int steps) {
        return movementSpeedScaleForInput(original, steps, 1.0F);
    }

    static float movementSpeedScaleForInput(Input original, int steps, float slowdown) {
        if ((steps & 1) == 0) return 1.0F;
        int sideways = (original.left() ? 1 : 0) - (original.right() ? 1 : 0);
        int forward = (original.forward() ? 1 : 0) - (original.backward() ? 1 : 0);
        if (sideways == 0 && forward == 0) return 1.0F;
        float cardinal = Math.min(0.98F * slowdown, 1.0F);
        float diagonal = Math.min(0.98F * slowdown * Mth.SQRT_OF_TWO, 1.0F);
        if (cardinal <= 0.0F || diagonal <= 0.0F) return 1.0F;
        return sideways != 0 && forward != 0 ? cardinal / diagonal : diagonal / cardinal;
    }

    public static float movementSpeedScale() {
        return hasRotation() && inputValidated ? movementSpeedScale : 1.0F;
    }

    public static void onMovementSent(LocalPlayer player) {
        Minecraft mc = mc();
        if (player != mc.player || mc.getCameraEntity() != player || player.isPassenger()) return;
        MixinAccessorClientPlayerEntity accessor = (MixinAccessorClientPlayerEntity) player;
        sentYaw = accessor.getLastYaw();
        sentPitch = accessor.getLastPitch();
        movementSent = true;
    }

    private static NativePacketLook.Angles queuedLook(LocalPlayer player) {
        return player != null && player.connection != null
                && player.connection.getConnection() instanceof NativePacketLook connection
                ? connection.printer$lastLook() : null;
    }

    /** Use the normal movement flush to establish one angle for both accepted and rejected item uses. */
    public static void prepareMovementLook(LocalPlayer player) {
        boolean reservedTurn = hasRotation() && inputValidated;
        var look = queuedLook(player);
        if (look == null) return;
        MixinAccessorClientPlayerEntity accessor = (MixinAccessorClientPlayerEntity) player;
        if (look.uncertain()) {
            if (reservedTurn || Printer.canRunActions(mc(), player)) {
                // Make vanilla include the requested look even if it equals the last movement's angles.
                accessor.setLastYaw(serverYaw(player.getYRot()) + 180.0F);
            }
        } else if (reservedTurn) {
            accessor.setLastYaw(look.yaw());
            accessor.setLastPitch(look.pitch());
        }
    }

    public static boolean placementLookKnown(LocalPlayer player) {
        var look = queuedLook(player);
        return look == null || !look.uncertain();
    }

    public static boolean sentRotationMatches(float yaw, float pitch) {
        if (!movementSent) return false;
        var look = queuedLook(mc().player);
        return (look == null || !look.uncertain())
                && Math.abs(Mth.wrapDegrees((look == null ? sentYaw : look.yaw()) - yaw)) < 0.001F
                && Math.abs((look == null ? sentPitch : look.pitch()) - pitch) < 0.001F;
    }

    public static float sentYaw(float fallback) {
        if (!movementSent) return fallback;
        var look = queuedLook(mc().player);
        return look == null ? sentYaw : look.yaw();
    }

    public static float sentPitch(float fallback) {
        if (!movementSent) return fallback;
        var look = queuedLook(mc().player);
        return look == null ? sentPitch : look.pitch();
    }

    public void onGameTick() {
        Minecraft mc = mc();
        if (mc == null) return;
        if (FreeLook.nativeMode()) {
            releaseLegacyKeys();
            return;
        }
        if (mc.player == null) return;

        // Disabled check
        if (!PrinterConfig.FREE_LOOK.getBooleanValue() || !LitematicaMixinMod.PRINT_MODE.getBooleanValue()) {
            releaseLegacyKeys();
            return;
        }

        // Disable in inventories
        if (mc.gui.screen() != null) {
            if (PrinterConfig.MOVE_WHILE_IN_INVENTORY.getBooleanValue()) {
                if (mc.gui.screen() instanceof CraftingScreen || mc.gui.screen() instanceof CreativeModeInventoryScreen) {
                    releaseLegacyKeys();
                    return;
                }
            } else {
                releaseLegacyKeys();
                return;
            }
        }

        // Get current inputs
        InputDirections currentInputDirection = InputDirections.getCurrentInput();

        float cameraYaw = mc.gameRenderer.mainCamera().yRot() % 360;
        if (currentInputDirection != InputDirections.NONE) {
            // lastPlayerInputDirection = currentInputDirection;
            // Calculate resulting control direction and apply them
            float inputYaw = currentInputDirection.getYaw();
            float playerYaw = (mc.player.getYRot() + 360) % 360;

            // Calculate the result yaw
            float playerRelativeYaw = inputYaw + playerYaw;
            float resultPlayerYaw = playerRelativeYaw - cameraYaw;
            InputDirections resultDirection = InputDirections.getDirection(resultPlayerYaw);
            if (resultDirection == null || resultDirection == InputDirections.NONE) {
                // ChatUtil.sendClientMessage("Result direction is null");
                Printer.logger.warn("Result direction is null / None");
                return;
            }

            InputDirections.apply(resultDirection);
            ownsLegacyKeys = true;
        } else /*if (overwriteKeys.getValue())*/ {
//            Printer.logger.info("No input direction");
            InputDirections.apply(InputDirections.NONE);
            ownsLegacyKeys = true;
        }
    }

    private void releaseLegacyKeys() {
        if (!ownsLegacyKeys) return;
        ownsLegacyKeys = false;
        Minecraft client = mc();
        if (client == null || client.options == null || client.getWindow() == null) return;
        for (KeyMapping key : new KeyMapping[]{client.options.keyUp, client.options.keyDown,
                client.options.keyLeft, client.options.keyRight}) key.setDown(isKeyPressed(key));
    }

    public static void grimRotate(LocalPlayer player, float yaw, float pitch) {
        // Compatibility path for the legacy guide. Native placement must use
        // requestRotation and wait for the vanilla movement flush instead.
        Vec3 playerPos = player.position();
        sendLegacyRotation(player, new ServerboundMovePlayerPacket.PosRot(playerPos.x, playerPos.y, playerPos.z,
                yaw, pitch, player.onGround(), player.horizontalCollision));
    }

    public static void sendLegacyRotation(LocalPlayer player, ServerboundMovePlayerPacket packet) {
        player.connection.send(packet);
        recordSentRotation(player, packet);
    }

    static void recordSentRotation(LocalPlayer player, ServerboundMovePlayerPacket packet) {
        if (!packet.hasRotation()) return;
        // A packet-constructor mixin can change the requested angles. Record
        // the actual packet so vanilla cannot skip the next restoring look.
        MixinAccessorClientPlayerEntity accessor = (MixinAccessorClientPlayerEntity) player;
        accessor.setLastYaw(packet.getYRot(accessor.getLastYaw()));
        accessor.setLastPitch(packet.getXRot(accessor.getLastPitch()));
    }

    public void onDisable(LocalPlayer player) {
        if (FreeLook.nativeMode()) {
            releaseLegacyKeys();
            return;
        }
        clearRotation();
        releaseLegacyKeys();
    }

    enum InputDirections {
        FORWARD(0),
        FORWARD_LEFT(45),
        FORWARD_RIGHT(315),
        LEFT(90),
        RIGHT(270),
        BACK(180),
        BACK_LEFT(135),
        BACK_RIGHT(225),
        NONE(-1);
        private final float yaw;

        InputDirections(float i) {
            this.yaw = i;
        }

        static InputDirections getDirection(float yaw) {
            while (yaw < 0) yaw += 360;
            yaw = yaw % 360;
            if (yaw < 22.5) return FORWARD;
            if (yaw < 67.5) return FORWARD_LEFT;
            if (yaw < 112.5) return LEFT;
            if (yaw < 157.5) return BACK_LEFT;
            if (yaw < 202.5) return BACK;
            if (yaw < 247.5) return BACK_RIGHT;
            if (yaw < 292.5) return RIGHT;
            if (yaw < 337.5) return FORWARD_RIGHT;
            return FORWARD;
        }

        /**
         * Returns a unit vector in the direction of the input direction
         *
         * @return a unit vector in the direction of the input direction
         */
        public Vec3 getVec3d() {
            return new Vec3(Math.sin(Math.toRadians(yaw)), 0, Math.cos(Math.toRadians(yaw)));
        }

        public float getYaw() {
            return yaw;
        }

        static InputDirections getCurrentInput() {
            Minecraft mc = mc();
            if (isKeyPressed(mc.options.keyUp)) {
                if (isKeyPressed(mc.options.keyLeft)) {
                    return FORWARD_LEFT;
                } else if (isKeyPressed(mc.options.keyRight)) {
                    return FORWARD_RIGHT;
                } else {
                    return FORWARD;
                }
            } else if (isKeyPressed(mc.options.keyDown)) {
                if (isKeyPressed(mc.options.keyLeft)) {
                    return BACK_LEFT;
                } else if (isKeyPressed(mc.options.keyRight)) {
                    return BACK_RIGHT;
                } else {
                    return BACK;
                }
            } else if (isKeyPressed(mc.options.keyLeft)) {
                return LEFT;
            } else if (isKeyPressed(mc.options.keyRight)) {
                return RIGHT;
            } else {
                return NONE;
            }
        }

        public boolean isPressed() {
            Minecraft mc = mc();
            switch (this) {
                case FORWARD -> isKeyPressed(mc.options.keyUp);
                case FORWARD_LEFT -> {
                    return isKeyPressed(mc.options.keyUp) && isKeyPressed(mc.options.keyLeft);
                }
                case FORWARD_RIGHT -> {
                    return isKeyPressed(mc.options.keyUp) && isKeyPressed(mc.options.keyRight);
                }
                case LEFT -> isKeyPressed(mc.options.keyLeft);
                case RIGHT -> isKeyPressed(mc.options.keyRight);
                case BACK -> isKeyPressed(mc.options.keyDown);
                case BACK_LEFT -> {
                    return isKeyPressed(mc.options.keyDown) && isKeyPressed(mc.options.keyLeft);
                }
                case BACK_RIGHT -> {
                    return isKeyPressed(mc.options.keyDown) && isKeyPressed(mc.options.keyRight);
                }
                default -> {
                    return false;
                }
            }
            return false;
        }

        static void apply(InputDirections direction) {
            Minecraft mc = mc();
            mc.options.keyUp.setDown(false);
            mc.options.keyLeft.setDown(false);
            mc.options.keyRight.setDown(false);
            mc.options.keyDown.setDown(false);
            switch (direction) {
                case FORWARD -> mc.options.keyUp.setDown(true);
                case FORWARD_LEFT -> {
                    mc.options.keyLeft.setDown(true);
                    mc.options.keyUp.setDown(true);
                }
                case FORWARD_RIGHT -> {
                    mc.options.keyRight.setDown(true);
                    mc.options.keyUp.setDown(true);
                }
                case LEFT -> mc.options.keyLeft.setDown(true);
                case RIGHT -> mc.options.keyRight.setDown(true);
                case BACK -> mc.options.keyDown.setDown(true);
                case BACK_LEFT -> {
                    mc.options.keyDown.setDown(true);
                    mc.options.keyLeft.setDown(true);
                }
                case BACK_RIGHT -> {
                    mc.options.keyDown.setDown(true);
                    mc.options.keyRight.setDown(true);
                }
                case NONE -> {

                }
            }
        }
    }

    static boolean isKeyPressed(KeyMapping keyBinding) {
        return InputConstants.isKeyDown(((MixinAccessorKeyBinding) keyBinding).getBoundKey().getValue());
    }
}
