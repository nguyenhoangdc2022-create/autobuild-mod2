package com.example.autobuild;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtList;
import net.minecraft.nbt.NbtSizeTracker;
import net.minecraft.registry.Registries;
import net.minecraft.state.property.Property;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public final class LitematicReader {
    public record BuildTask(BlockPos offset, BlockState state) {}

    private LitematicReader() {}

    public static List<BuildTask> loadSchematic(Path filePath) throws IOException {
        NbtCompound root;
        try (InputStream in = Files.newInputStream(filePath)) {
            root = NbtIo.readCompressed(in, NbtSizeTracker.ofUnlimitedBytes());
        }

        List<BuildTask> rawTasks = new ArrayList<>();
        NbtCompound regions = root.getCompound("Regions").orElse(new NbtCompound());

        int minX = Integer.MAX_VALUE;
        int minY = Integer.MAX_VALUE;
        int minZ = Integer.MAX_VALUE;

        for (String regionName : regions.getKeys()) {
            NbtCompound region = regions.getCompound(regionName).orElse(null);
            if (region == null) continue;

            NbtCompound posTag = region.getCompound("Position").orElse(new NbtCompound());
            NbtCompound sizeTag = region.getCompound("Size").orElse(new NbtCompound());

            int px = posTag.getInt("x").orElse(0);
            int py = posTag.getInt("y").orElse(0);
            int pz = posTag.getInt("z").orElse(0);

            int sx = sizeTag.getInt("x").orElse(0);
            int sy = sizeTag.getInt("y").orElse(0);
            int sz = sizeTag.getInt("z").orElse(0);

            int absX = Math.abs(sx);
            int absY = Math.abs(sy);
            int absZ = Math.abs(sz);
            if (absX == 0 || absY == 0 || absZ == 0) continue;

            int startX = px + (sx < 0 ? sx + 1 : 0);
            int startY = py + (sy < 0 ? sy + 1 : 0);
            int startZ = pz + (sz < 0 ? sz + 1 : 0);

            NbtList paletteNbt = region.getList("BlockStatePalette").orElse(new NbtList());
            List<BlockState> palette = new ArrayList<>(paletteNbt.size());
            for (int i = 0; i < paletteNbt.size(); i++) {
                NbtCompound entry = paletteNbt.getCompound(i).orElse(new NbtCompound());
                palette.add(parseBlockState(entry));
            }

            long[] blockStates = region.getLongArray("BlockStates").orElse(new long[0]);
            if (palette.isEmpty() || blockStates.length == 0) continue;

            int bitsPerEntry = Math.max(2, 32 - Integer.numberOfLeadingZeros(Math.max(1, palette.size() - 1)));
            long mask = (1L << bitsPerEntry) - 1L;
            long volume = (long) absX * absY * absZ;

            for (long idx = 0; idx < volume; idx++) {
                long bitIndex = idx * bitsPerEntry;
                int startLong = (int) (bitIndex >>> 6);
                int bitOffset = (int) (bitIndex & 63);
                if (startLong >= blockStates.length) break;

                long paletteIdx = (blockStates[startLong] >>> bitOffset) & mask;
                if (bitOffset + bitsPerEntry > 64 && startLong + 1 < blockStates.length) {
                    int bitsInFirst = 64 - bitOffset;
                    long highPart = blockStates[startLong + 1] & ((1L << (bitsPerEntry - bitsInFirst)) - 1L);
                    paletteIdx |= (highPart << bitsInFirst);
                }

                if (paletteIdx < 0 || paletteIdx >= palette.size()) continue;
                BlockState state = palette.get((int) paletteIdx);
                if (state.isAir()) continue;

                int x = (int) (idx % absX);
                int z = (int) ((idx / absX) % absZ);
                int y = (int) (idx / ((long) absX * absZ));

                int wx = startX + x;
                int wy = startY + y;
                int wz = startZ + z;

                minX = Math.min(minX, wx);
                minY = Math.min(minY, wy);
                minZ = Math.min(minZ, wz);

                rawTasks.add(new BuildTask(new BlockPos(wx, wy, wz), state));
            }
        }

        if (rawTasks.isEmpty()) return rawTasks;

        // Dịch gốc về (0, 0, 0) để đặt đúng tại chân người chơi / /autobuild pos
        List<BuildTask> normalized = new ArrayList<>(rawTasks.size());
        for (BuildTask task : rawTasks) {
            normalized.add(new BuildTask(
                    task.offset().add(-minX, -minY, -minZ),
                    task.state()
            ));
        }
        return normalized;
    }

    public static List<BuildTask> createPreset(String presetName, BlockState fallbackState) {
        BlockState state = (fallbackState == null || fallbackState.isAir())
                ? Blocks.COBBLESTONE.getDefaultState()
                : fallbackState;
        List<BuildTask> tasks = new ArrayList<>();

        switch (presetName.toLowerCase()) {
            case "wall" -> {
                for (int y = 0; y < 4; y++) {
                    for (int x = 0; x < 10; x++) {
                        tasks.add(new BuildTask(new BlockPos(x, y, 0), state));
                    }
                }
            }
            case "platform" -> {
                for (int x = 0; x < 7; x++) {
                    for (int z = 0; z < 7; z++) {
                        tasks.add(new BuildTask(new BlockPos(x, 0, z), state));
                    }
                }
            }
            case "farm" -> {
                // Viền nông trại 9x9 chừa ô nước ở giữa (4, 0, 4)
                for (int x = 0; x < 9; x++) {
                    for (int z = 0; z < 9; z++) {
                        boolean isBorder = (x == 0 || x == 8 || z == 0 || z == 8);
                        if (isBorder) {
                            tasks.add(new BuildTask(new BlockPos(x, 0, z), state));
                            tasks.add(new BuildTask(new BlockPos(x, 1, z), state));
                        }
                    }
                }
            }
            default -> {
                return createPreset("wall", state);
            }
        }
        return tasks;
    }

    private static BlockState parseBlockState(NbtCompound entry) {
        String name = entry.getString("Name").orElse("minecraft:air");
        Identifier id = Identifier.tryParse(name);
        if (id == null) return Blocks.AIR.getDefaultState();

        Block block = Registries.BLOCK.get(id);
        if (block == Blocks.AIR || block == Blocks.CAVE_AIR || block == Blocks.VOID_AIR) {
            return Blocks.AIR.getDefaultState();
        }

        BlockState state = block.getDefaultState();
        NbtCompound props = entry.getCompound("Properties").orElse(null);
        if (props != null) {
            for (String propName : props.getKeys()) {
                Property<?> property = block.getStateManager().getProperty(propName);
                if (property != null) {
                    String value = props.getString(propName).orElse("");
                    state = applyProperty(state, property, value);
                }
            }
        }
        return state;
    }

    private static <T extends Comparable<T>> BlockState applyProperty(BlockState state, Property<T> prop, String value) {
        Optional<T> parsed = prop.parse(value);
        return parsed.map(v -> state.with(prop, v)).orElse(state);
    }
}
