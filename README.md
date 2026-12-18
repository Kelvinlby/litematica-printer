# Litematica Printer for 2b2t

This fork builds on [IceTank’s version](https://github.com/IceTank/litematica-printer) of [aleksilassila’s Litematica Printer](https://github.com/aleksilassila/litematica-printer). It is tuned specifically for **2b2t’s current server environment (Minecraft 1.21.4, Folia + Grim)**.

Each build uses the native movement, placement and inventory protocols of its Minecraft client. The 1.21.11 and 1.21.4 builds require **Fabric Loader 0.18.2+** and **Java 21+**; the 26.3 build requires **Fabric Loader 0.19.5+** and **Java 25+**.

| Minecraft client | Printer 3.4.13 (pre-release) | Litematica | MaLiLib |
| --- | --- | --- | --- |
| **26.3** | [Build from source](#build-from-source) | [0.29.2](https://modrinth.com/mod/litematica/version/wY6SgUwn) | [0.30.3](https://modrinth.com/mod/malilib/version/231JjEDd) |
| **1.21.11** | [Download JAR](https://github.com/zyckk4/litematica-printer/releases/download/v3.4.13-mc1.21.11/litematica-printer-3.4.13-mc1.21.11.jar) | [0.26.16](https://modrinth.com/mod/litematica/version/mengBR9D) | [0.27.20](https://modrinth.com/mod/malilib/version/loabWpyU) |
| **1.21.4** | [Download JAR](https://github.com/zyckk4/litematica-printer/releases/download/v3.4.13-mc1.21.4/litematica-printer-3.4.13-mc1.21.4.jar) | [0.21.7](https://modrinth.com/mod/litematica/version/Z7jnVo9V) | [0.23.5](https://modrinth.com/mod/malilib/version/ifi4uRpL) |

## Placement on 2b2t

- **Moving placement** matches block orientation without changing your view or direction of travel. The printer checks support and collision, and builds double chests and double slabs in stages.
- **Server confirmation** keeps each pending position reserved across all hotbar slots while the printer continues placing elsewhere.
- **Survival refills** stage up to three materials at once and verify each swapped slot after the server processes the batch. The printer only places empty shulker boxes of the matching color.
- **Redstone adjustments** cover repeater delay, comparator mode, note block pitch and daylight detector inversion.
- **Regular and glow item frames** support all six mounting faces, item matching by components (including map ID) and all eight rotations.
- **World border placement** reaches one row beyond the border using an existing support directly inside it.

## Recommended settings for 2b2t

Placement, block adjustments, bucket use and item frame clicks share **9 attempts per rolling 310 ms**. A full burst in one tick uses the entire allowance. Failed attempts count too.

| Setting | Recommended | Effect |
| --- | --- | --- |
| `printingRange` | `4.5` | Placement radius in blocks, capped by the player’s reach |
| `printerNativeMoving` | `true` | Use native placement while moving |
| `printerNativeOmni` | `true` | Enable native air placement in all directions |
| `printerGrimRotate` | `true` | Send the rotation required for directional placement |
| `printerInteractionBurst` | `9` | Maximum attempts per tick within the remaining allowance |
| `printerInteractionWindowMs` | `310` | Rolling window length in milliseconds |
| `printerInteractionWindowLimit` | `9` | Maximum attempts in the rolling window |
| `printerTickDelay` | `0` | Scan every client tick |
| `printerMinSignDelayMs` | `500` | Minimum delay in ms after each sign face’s edit request. `0` submits immediately. |
| `printerStopOnMovement` | `false` | Keep printing while moving |
| `printerRaycast` | `false` | Allow ordinary placements behind obstructions |
| `printerStrictBlockFaceCheck` | `false` | Allow clicks on the far side of a support block |
| `printerIgnoreRotation` | `false` | Match the schematic’s block orientation |
| `printerAirPlace` | `true` | Enable air placement for specialized guides independently of `printerNativeOmni` |
| `printerAirPlaceRange` | `4.5` | Air placement range in blocks for specialized guides |
| `printerInventoryDelay` | `10` | Inventory recovery interval in client ticks, with a minimum of 10 |
| `printerHotbarSlots` | `3,4,5,6,7,8,9` | Refill slots 3–9. Existing stacks in slots 1–2 remain usable. |
| `printerDisableInGuis` | `true` | Pause while a screen is open |

Keep `printerRotatePlayer`, `printerFreeLook` and `printerNativeGrimAirplace` disabled. Automatic bucket use for waterlogging (`printerWaterlogging`) is off by default.

## Build from source

With JDK 25, run `./gradlew clean check build` from the repository root (`.\gradlew.bat clean check build` on Windows). Gradle itself must run on JDK 25. The installable JAR is in `v26_3/build/libs/`. The 1.21.11 build is on the `1.21.11` branch.

## Notes on the 26.3 build

Minecraft 26.x is not obfuscated, so this build uses Mojang’s names, the non-remapping Fabric Loom plugin and a class tweaker. Litematica 0.29.2 and MaLiLib 0.30.3 are pinned by hash in `v26_3/build.gradle.kts`. Game changes the port handles:

- **Arm swing:** 26.3 has no client swing packet. The printer swings the hand the way vanilla 26.3 does; with a protocol translator to the 1.21.4 server, the translator decides which swing packet the server receives.
- **Log stripping:** axes are found by their block-transformer component, and each block is paired with its `stripped_` variant from the block registry.
- **Item frames:** 26.3 sends one entity interaction that carries the hit location, as vanilla 26.3 does, in place of the separate location and plain interactions of 1.21.11. A protocol translator converts it for the 1.21.4 server.
- **Speleothems:** pointed dripstone now shares a parent class with other speleothem blocks, which are all handled the same way.
- **Hook points:** sign text slots, the HUD-owned screen, `Camera.alignWithEntity` and `LocalPlayer.sendChanges`.

The headless regression suite passes on 26.3. The build has not yet been tested in a live game against a 1.21.4 Folia server.

[Releases](https://github.com/zyckk4/litematica-printer/releases) · [Issues](https://github.com/zyckk4/litematica-printer/issues) · [AGPL-3.0-only](LICENSE.md)
