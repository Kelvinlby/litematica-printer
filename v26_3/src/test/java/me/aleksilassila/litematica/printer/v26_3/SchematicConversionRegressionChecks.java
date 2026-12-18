package me.aleksilassila.litematica.printer.v26_3;

import fi.dy.masa.litematica.schematic.LitematicaSchematic;
import fi.dy.masa.litematica.util.FileType;
import fi.dy.masa.litematica.world.SchematicWorldHandler;
import fi.dy.masa.malilib.gui.Message;
import fi.dy.masa.malilib.gui.interfaces.IMessageConsumer;
import net.minecraft.SharedConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.Direction;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StairBlock;
import sun.misc.Unsafe;

import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Comparator;

/** Round-trip the target Litematica version's real structure importer and file APIs. */
public final class SchematicConversionRegressionChecks {
    private static int assertions;

    public static int run() throws Exception {
        assertions = 0;
        Path temporary = Files.createTempDirectory("printer-schematic-conversion-");
        RegistryAccess previous = SchematicWorldHandler.INSTANCE.getRegistryManager();
        Minecraft previousClient = Minecraft.getInstance();
        Field clientInstance = Minecraft.class.getDeclaredField("instance");
        clientInstance.setAccessible(true);
        try {
            SchematicWorldHandler.INSTANCE.setDynamicRegistryManager(RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY));
            Path source = temporary.resolve("nested.build.nbt");
            NbtIo.writeCompressed(structure(), source);
            byte[] originalBytes = Files.readAllBytes(source);
            LitematicaSchematic imported = LitematicaSchematic.createFromFile(
                    temporary, source.getFileName().toString(), FileType.VANILLA_STRUCTURE);
            check(imported != null, "Vanilla structure fixture did not import");

            Path output = temporary.resolve("converted");
            LitematicaSchematic converted = SchematicConverter.convertAndReturn(
                    imported, output, source.getFileName().toString());
            check(converted != null, "Converted schematic did not reload");
            check(Files.isRegularFile(output.resolve("nested.build.litematic")), "Output path or extension is wrong");
            check(converted.getFile().equals(output.resolve("nested.build.litematic")),
                    "Reload used a full file path as a directory");
            check(converted.getSubRegionCount() == 1, "Conversion changed region count");
            String region = converted.getAreaSizes().keySet().iterator().next();
            check(converted.getSubRegionContainer(region).get(0, 0, 0).equals(Blocks.STONE.defaultBlockState()),
                    "Conversion lost the solid block");
            check(converted.getSubRegionContainer(region).get(1, 0, 0).equals(
                    Blocks.OAK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.EAST)),
                    "Conversion changed directional block state");
            check(converted.getMetadata().getAuthor().equals("printer-regression"), "Conversion changed author metadata");
            check(Arrays.equals(originalBytes, Files.readAllBytes(source)), "Conversion changed the original structure");

            Field unsafeField = Unsafe.class.getDeclaredField("theUnsafe");
            unsafeField.setAccessible(true);
            Minecraft client = (Minecraft) ((Unsafe) unsafeField.get(null)).allocateInstance(Minecraft.class);
            clientInstance.set(null, client);
            MessageScreen messages = new MessageScreen();
            StateInteractionTestFixture.setScreen(client, messages);
            Path blockedParent = temporary.resolve("not-a-directory");
            Files.writeString(blockedParent, "keep");
            Path blockedDirectory = blockedParent.resolve("child");
            // A failed mkdirs must reach Litematica's ordinary false result,
            // without a missing GUI fixture throwing inside its error report.
            check(!imported.writeToFile(blockedDirectory, "nested.build.litematic", true),
                    "Blocked destination did not return false from the real writer");
            check(SchematicConverter.convertAndReturn(imported, blockedDirectory, "nested.build.nbt") == null,
                    "Failed write was reported as a successful conversion");
            check(messages.errors == 2 && "litematica.error.schematic_write_to_file_failed.directory_creation_failed".equals(messages.lastMessage),
                    "Failed writes did not report the expected directory error");
            check(Files.readString(blockedParent).equals("keep"), "Failed conversion changed the blocking file");
            check(imported.getSubRegionCount() == 1, "Failed conversion discarded the imported regions");
            check(SchematicConverter.convertAndReturn(null, output, "missing.nbt") == null,
                    "Missing imported schematic was accepted");
        } finally {
            clientInstance.set(null, previousClient);
            SchematicWorldHandler.INSTANCE.setDynamicRegistryManager(previous.freeze());
            try (var paths = Files.walk(temporary)) {
                for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
                    Files.deleteIfExists(path);
                }
            }
        }
        return assertions;
    }

    private static final class MessageScreen extends Screen implements IMessageConsumer {
        private int errors;
        private String lastMessage;

        private MessageScreen() {
            super(Component.empty());
        }

        @Override
        public void addMessage(Message.MessageType type, String message, Object... args) {
            addMessage(type, 0, message, args);
        }

        @Override
        public void addMessage(Message.MessageType type, int displayTimeMs, String message, Object... args) {
            if (type == Message.MessageType.ERROR) errors++;
            lastMessage = message;
        }
    }

    private static CompoundTag structure() {
        CompoundTag structure = new CompoundTag();
        structure.putInt("DataVersion", SharedConstants.getCurrentVersion().dataVersion().version());
        structure.putString("author", "printer-regression");
        structure.put("size", coordinates(2, 1, 1));
        ListTag palette = new ListTag();
        palette.add(NbtUtils.writeBlockState(Blocks.STONE.defaultBlockState()));
        palette.add(NbtUtils.writeBlockState(Blocks.OAK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.EAST)));
        structure.put("palette", palette);
        ListTag blocks = new ListTag();
        for (int x = 0; x < 2; x++) {
            CompoundTag block = new CompoundTag();
            block.put("pos", coordinates(x, 0, 0));
            block.putInt("state", x);
            blocks.add(block);
        }
        structure.put("blocks", blocks);
        structure.put("entities", new ListTag());
        return structure;
    }

    private static ListTag coordinates(int x, int y, int z) {
        ListTag coordinates = new ListTag();
        coordinates.add(IntTag.valueOf(x));
        coordinates.add(IntTag.valueOf(y));
        coordinates.add(IntTag.valueOf(z));
        return coordinates;
    }

    private static void check(boolean condition, String message) {
        assertions++;
        if (!condition) throw new AssertionError(message);
    }
}
