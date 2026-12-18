package me.aleksilassila.litematica.printer.v26_3.config;

import com.google.common.collect.ImmutableList;
import fi.dy.masa.litematica.config.Configs;
import fi.dy.masa.malilib.MaLiLib;
import fi.dy.masa.malilib.config.IConfigBase;
import fi.dy.masa.malilib.config.IConfigOptionListEntry;
import fi.dy.masa.malilib.config.options.*;
import fi.dy.masa.malilib.event.InputEventHandler;
import fi.dy.masa.malilib.hotkeys.KeybindSettings;
import me.aleksilassila.litematica.printer.v26_3.InventoryManager;
import me.aleksilassila.litematica.printer.v26_3.PlacementRateLimiter;
import me.aleksilassila.litematica.printer.v26_3.Printer;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.config.Configurator;
import org.jetbrains.annotations.Nullable;

import java.util.List;

public class PrinterConfig {
    private PrinterConfig() {
    }

    @Nullable
    public static PrinterConfig INSTANCE;

    public static PrinterConfig getInstance() {
        if (INSTANCE == null) {
            INSTANCE = new PrinterConfig();
        }
        return INSTANCE;
    }

    public static final ConfigInteger TICK_DELAY = new ConfigInteger("printerTickDelay", 0, 0, 100, "Ticks between scans. 0 scans every tick; interactions also obey the configured rolling window and per-tick burst.");
    public static final ConfigInteger MIN_SIGN_DELAY_MS = new ConfigInteger("printerMinSignDelayMs", 500, 0, 10_000,
            "Minimum milliseconds from each sign editor request to submitting its text. 0 submits immediately. Delayed edits send up to 20 per client tick.");
    public static final ConfigInteger NATIVE_BURST = new ConfigInteger("printerInteractionBurst", 9, 1, 64,
            "Maximum printer interactions per tick, within the remaining rolling-window budget. Default: 9. Lower this on servers that reject bursts.");
    public static final ConfigInteger INTERACTION_WINDOW_MS = new ConfigInteger("printerInteractionWindowMs", 310, 1, PlacementRateLimiter.MAX_WINDOW_MILLIS,
            "Rolling interaction window in milliseconds. Default: 310, with a small margin over Paper's usual 300ms. Changing this preserves recent interaction history.");
    public static final ConfigInteger INTERACTION_WINDOW_LIMIT = new ConfigInteger("printerInteractionWindowLimit", 9, 1, 64,
            "Maximum printer block/item interaction attempts in the rolling window. Default: 9. Manual clicks and other mods are not included; increasing this may exceed the server's limit.");
    public static final ConfigInteger BLOCK_TIMEOUT = new ConfigInteger("printerBlockTimeout", 10, 0, 100, "How many ticks to wait before trying to place the same block again.");
    public static final ConfigBoolean ROTATE_PLAYER = new ConfigBoolean("printerRotatePlayer", false, "Rotate the player to face the block to place.");
    public static final ConfigBoolean PRINTER_GRIM_ROTATION = new ConfigBoolean("printerGrimRotate", true, "Allows you to place blocks anywhere while walking or using baritone.");
    public static final ConfigBoolean STOP_ON_MOVEMENT = new ConfigBoolean("printerStopOnMovement", false, "Stop the printer if the player velocity is to high.");
    public static final ConfigInteger INVENTORY_DELAY = new ConfigInteger("printerInventoryDelay", 10, 0, 100,
            "Inventory recovery interval in client ticks (minimum 10). Refilled slots become available after the server processes the group and their contents are verified.");
    public static final ConfigOptionList PRINTER_INVENTORY_MANAGEMENT_MODE = new ConfigOptionList("printerInventoryManagementMode", InventoryManagementModeEnum.LEAST_USED, "Inventory management mode. Rolling = cycle through the hotbar, Least Used = use the least used slot in the hotbar.");
    public static final ConfigBoolean RAYCAST = new ConfigBoolean("printerRaycast", false, "Raycast the block to place to check if it is obstructed by another block. Most anti cheat don't check for this.");
    public static final ConfigBoolean NO_PLACEMENT_CACHE = new ConfigBoolean("printerNoPlacementCache", false, "Disable the placement cache. This may cause more lag.");
    public static final ConfigBoolean RAYCAST_STRICT_BLOCK_HIT = new ConfigBoolean("printerRaycastStrictBlockHit", false, "Check if the right side of the block is hit when raycasting. Native placements just outside the world border check the inside support, allowing its outward face.");
    public static final ConfigBoolean PREVENT_DOUBLE_TAP_SPRINTING = new ConfigBoolean("printerPreventDoubleTapSprinting", false, "Prevent double tap sprinting when the printer is active.");
    public static final ConfigBoolean MOVE_WHILE_IN_INVENTORY = new ConfigBoolean("printerMoveWhileInInventory", false, "Allows the player to move while the player inventory is open.");
    public static final ConfigBoolean FREE_LOOK = new ConfigBoolean("printerFreeLook", false, "Free look mode. Allows you to look around while the printer is active.");
    public static final ConfigHotkey FREE_LOOK_TOGGLE = new ConfigHotkey("printerFreeLookToggle", "", KeybindSettings.MODIFIER_INGAME, "Free look mode. Allows you to look around while the printer is active.");
    public static final ConfigBoolean FREE_LOOK_THIRD_PERSON = new ConfigBoolean("printerFreeLookThirdPerson", true, "Auto switches the camera to third person when free look is enabled.");
    public static final ConfigInteger FREE_LOOK_LOOK_BACK = new ConfigInteger("printerFreeLookLookBackDelay", 1, 0, 100, "Time in ticks until the player character is rotated back to the camera view. 0 to disable.");
    public static final ConfigBoolean FREE_LOOK_LOOK_BACK_ALWAYS_ROTATE_PLAYER = new ConfigBoolean("printerFreeLookLookBackAlwaysRotatePlayer", false, "Always rotate the player back to the camera view.\nMakes it more compatible with Baritone edge cases but is more intrusive and might cause other issues.");
    public static final ConfigBoolean STRICT_BLOCK_FACE_CHECK = new ConfigBoolean("printerStrictBlockFaceCheck", true, "Require player-facing solid support faces. Native airplace and outward support clicks into the first row outside the world border are exempt.");
    public static final ConfigHotkey PRINTER_PICK_BLOCK = new ConfigHotkey("printerPickBlock", "MIDDLE_MOUSE", KeybindSettings.PRESS_ALLOWEXTRA_EMPTY, "Pick a block from the schematic preview to the hotbar.\nAlso works for materials in shulkers when PICK_BLOCK_SHULKERS is enabled.");
    public static final ConfigBoolean PRINTER_DEBUG_LOG = new ConfigBoolean("printerDebugLog", false, "Print debug messages to the console.");
    public static final ConfigBoolean PRINTER_IGNORE_ROTATION = new ConfigBoolean("printerIgnoreRotation", false, "Ignore the block rotation when placing.");
    public static final ConfigBoolean PRINTER_ALLOW_NONE_EXACT_STATES = new ConfigBoolean("printerAllowNoneExactStates", false, "Allow none exact block states to be placed.\nThis includes things like lichen, muchroom stems, etc.");
    public static final ConfigBoolean PRINTER_DISABLE_IN_GUIS = new ConfigBoolean("printerDisableInGuis", true, "Disable the printer in GUIs.");
    public static final ConfigBoolean PRINTER_AIRPLACE = new ConfigBoolean("printerAirPlace", false, "Place blocks in the air.");
    public static final ConfigBoolean PRINTER_AIRPLACE_ONLY = new ConfigBoolean("printerAirPlaceOnly", false, "Attempt to air place only when air place is enabled.");
    public static final ConfigDouble PRINTER_AIRPLACE_RANGE = new ConfigDouble("printerAirPlaceRange", 4.5, 0, 10, "Range for specialized airplace handlers. Default: 4.5 blocks; actual placement also obeys the player's interaction reach.");
    public static final ConfigInteger PRINTER_MIN_INACTIVE_TIME_AIR_PLACE = new ConfigInteger("printerMinInactiveTimeAirPlace", 0, "Minimum time in ticks to wait before placing a block in the air.");
    public static final ConfigString PRINTER_HOTBAR_SLOTS = new ConfigString("printerHotbarSlots", "3,4,5,6,7,8,9", "Hotbar slots to use for the printer. Numbers from 1-9 separated by commas.");
    public static final ConfigBoolean AUTO_CONVERT_SCHEMATIC_TO_LITEMATIC_ON_LOAD = new ConfigBoolean("autoConvertSchematicToLitematicOnLoad", false, "Automatically convert schematic files to litematic files when loading them.");
    public static final ConfigBoolean PRINTER_PLACE_OBSERVERS_LAST = new ConfigBoolean("printerPlaceObserversLast", false, "Only place observers when the block infront of them in the schematic is either air or already placed in the world.");
    public static final ConfigBoolean WATERLOGGING = new ConfigBoolean("printerWaterlogging", false, "Automatically waterlog blocks with water buckets that should be waterlogged in the schematic.");
    /** Native path: keep scanning/placing while movement input is held. */
    public static final ConfigBoolean PRINTER_NATIVE_MOVING = new ConfigBoolean("printerNativeMoving", true,
            "Use the native moving placement solver. It preserves local camera and movement input.");
    /** Native airplace path: evaluate placement state from all faces instead of the camera view. */
    public static final ConfigBoolean PRINTER_NATIVE_OMNI = new ConfigBoolean("printerNativeOmni", true,
            "Allow native all-direction placement using sequenced airplace packets.");
    public static final ConfigBoolean PRINTER_NATIVE_GRIM_AIRPLACE = new ConfigBoolean("printerNativeGrimAirplace", false,
            "Use the off-hand swap airplace packet path. Enable only if the server cancels ordinary airplace.");

    public ImmutableList<IConfigBase> getOptions() {
        List<IConfigBase> list = new java.util.ArrayList<>(Configs.Generic.OPTIONS);
        list.add(TICK_DELAY);
        list.add(MIN_SIGN_DELAY_MS);
        list.add(NATIVE_BURST);
        list.add(INTERACTION_WINDOW_MS);
        list.add(INTERACTION_WINDOW_LIMIT);
        list.add(BLOCK_TIMEOUT);
        list.add(ROTATE_PLAYER);
        list.add(PRINTER_GRIM_ROTATION);
        list.add(STOP_ON_MOVEMENT);
        list.add(INVENTORY_DELAY);
        list.add(PRINTER_INVENTORY_MANAGEMENT_MODE);
        list.add(RAYCAST);
        list.add(NO_PLACEMENT_CACHE);
        list.add(RAYCAST_STRICT_BLOCK_HIT);
        list.add(PREVENT_DOUBLE_TAP_SPRINTING);
        list.add(MOVE_WHILE_IN_INVENTORY);
        list.add(FREE_LOOK);
        list.add(FREE_LOOK_TOGGLE);
        list.add(STRICT_BLOCK_FACE_CHECK);
        list.add(FREE_LOOK_THIRD_PERSON);
        list.add(FREE_LOOK_LOOK_BACK);
        list.add(FREE_LOOK_LOOK_BACK_ALWAYS_ROTATE_PLAYER);
        list.add(PRINTER_PICK_BLOCK);
        list.add(PRINTER_DEBUG_LOG);
        list.add(PRINTER_IGNORE_ROTATION);
        list.add(PRINTER_ALLOW_NONE_EXACT_STATES);
        list.add(PRINTER_DISABLE_IN_GUIS);
        list.add(PRINTER_AIRPLACE);
        list.add(PRINTER_AIRPLACE_ONLY);
        list.add(PRINTER_AIRPLACE_RANGE);
        list.add(PRINTER_MIN_INACTIVE_TIME_AIR_PLACE);
        list.add(PRINTER_HOTBAR_SLOTS);
        list.add(AUTO_CONVERT_SCHEMATIC_TO_LITEMATIC_ON_LOAD);
        list.add(PRINTER_PLACE_OBSERVERS_LAST);
        list.add(WATERLOGGING);
        list.add(PRINTER_NATIVE_MOVING);
        list.add(PRINTER_NATIVE_OMNI);
        list.add(PRINTER_NATIVE_GRIM_AIRPLACE);

        PRINTER_DEBUG_LOG.setValueChangeCallback(config -> {
            if (config.getBooleanValue()) {
                MaLiLib.LOGGER.info("Printer debug logging enabled");
                Configurator.setLevel(LogManager.getLogger(Printer.logger.getName()), Level.DEBUG);
            } else {
                MaLiLib.LOGGER.info("Printer debug logging disabled");
                Configurator.setLevel(LogManager.getLogger(Printer.logger.getName()), Level.INFO);
            }
        });

        PRINTER_HOTBAR_SLOTS.setValueChangeCallback(InventoryManager::setHotbarSlots);

        return ImmutableList.copyOf(list);
    }

    public static boolean isDebug() {
        return PRINTER_DEBUG_LOG.getBooleanValue();
    }

    public static void onInitialize() {
        MaLiLib.LOGGER.info("PrinterConfig.onInitialize");
        FREE_LOOK_TOGGLE.getKeybind().setCallback(new FreeLookKeyCallbackToggle(FREE_LOOK));
        PRINTER_PICK_BLOCK.getKeybind().setCallback(new PrinterPickBlockKeyCallback());
        InputEventHandler.getKeybindManager().registerKeybindProvider(PrinterInputHandler.getInstance());
    }

    public static void onConfigFileLoad() {
        InventoryManager.setHotbarSlots(PRINTER_HOTBAR_SLOTS);
    }

    public enum InventoryManagementModeEnum implements IConfigOptionListEntry {
        ROLLING("rolling", "Rolling"),
        LEAST_USED("leastUsed", "Least Used");

        final String name;
        final String displayName;

        InventoryManagementModeEnum(String name, String displayName) {
            this.name = name;
            this.displayName = displayName;
        }

        public boolean is(InventoryManagementModeEnum mode) {
            return this.ordinal() == mode.ordinal();
        }

        public boolean is(String string) {
            return this.name.equalsIgnoreCase(string);
        }

        @Override
        public String getStringValue() {
            return name;
        }

        @Override
        public String getDisplayName() {
            return displayName;
        }

        @Override
        public IConfigOptionListEntry cycle(boolean forward) {
            int current = this.ordinal();
            int next = forward ? current + 1 : current - 1;
            if (next < 0) next = InventoryManagementModeEnum.values().length - 1;
            if (next >= InventoryManagementModeEnum.values().length) next = 0;
            return InventoryManagementModeEnum.values()[next];
        }

        @Override
        public IConfigOptionListEntry fromString(String value) {
            for (InventoryManagementModeEnum mode : InventoryManagementModeEnum.values()) {
                if (mode.name.equalsIgnoreCase(value)) {
                    return mode;
                }
            }
            return this;
        }
    }
}
