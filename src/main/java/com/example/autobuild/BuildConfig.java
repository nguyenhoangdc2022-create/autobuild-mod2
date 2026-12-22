package com.example.autobuild;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

public class BuildConfig {
    public int placeDelayTicks = 4;
    public int breakDelayTicks = 2;
    public int verifyDelayTicks = 4;
    public int maxRetries = 3;
    public double maxReach = 4.2;
    public int chestSearchRadius = 4;

    public boolean autoChestRestock = true;
    public boolean autoRotate = true;
    public boolean favorite = false;

    public boolean useBaritone = true;
    public int stuckTicks = 60;
    public int unreachableCooldown = 100;
    public int sweepTile = 0;
    public int zoneSize = 0;
    public String chunkOrigin = "Litematica";
    public String targetMode = "Chunk sweep";
    public boolean coverageStands = true;
    public boolean useGlassScaffold = true;
    public int scaffoldBlockIndex = 0;
    public boolean autoCleanGlass = false;
    public boolean keepRoute = true;
    public boolean walkAndPlace = true;
    public boolean parkBadTiles = true;

    public int supplyBucketLimit = 36;
    public boolean supplyHome = false;
    public String supplyHomeName = "alicesupply";
    public String supplyHomeTemp = "alicetmp";
    public int supplyHomeDistance = 0;
    public int supplyHomeLayers = 0;

    public boolean showFloatingButton = true;
    public int hudCorner = 0;
    public BlockPos origin = null;
    public String activeSchematicName = "";

    public static final String[] CHUNK_ORIGINS = {"Litematica", "Player", "Custom Pos"};
    public static final String[] TARGET_MODES = {"Chunk sweep", "Layer bottom-up", "Nearest first"};
    public static final Block[] SCAFFOLD_BLOCKS = {
            Blocks.GLASS,
            Blocks.COBBLESTONE,
            Blocks.DIRT,
            Blocks.OAK_PLANKS,
            Blocks.STONE,
            Blocks.NETHERRACK
    };
    public static final String[] SCAFFOLD_NAMES = {
            "Glass", "Cobblestone", "Dirt", "Oak Planks", "Stone", "Netherrack"
    };

    public Block getScaffoldBlock() {
        if (scaffoldBlockIndex < 0 || scaffoldBlockIndex >= SCAFFOLD_BLOCKS.length) {
            scaffoldBlockIndex = 0;
        }
        return SCAFFOLD_BLOCKS[scaffoldBlockIndex];
    }

    public String getScaffoldBlockName() {
        if (scaffoldBlockIndex < 0 || scaffoldBlockIndex >= SCAFFOLD_NAMES.length) {
            scaffoldBlockIndex = 0;
        }
        return SCAFFOLD_NAMES[scaffoldBlockIndex];
    }

    public void cycleScaffoldBlock() {
        scaffoldBlockIndex = (scaffoldBlockIndex + 1) % SCAFFOLD_BLOCKS.length;
    }

    public void cycleDelay() {
        if (placeDelayTicks <= 2) placeDelayTicks = 4;
        else if (placeDelayTicks == 4) placeDelayTicks = 6;
        else if (placeDelayTicks == 6) placeDelayTicks = 10;
        else placeDelayTicks = 2;
    }

    public void cycleHudCorner() {
        hudCorner = (hudCorner + 1) % 4;
    }

    public String getHudCornerName() {
        return switch (hudCorner) {
            case 1 -> "Trên-Trái";
            case 2 -> "Dưới-Phải";
            case 3 -> "Dưới-Trái";
            default -> "Trên-Phải";
        };
    }

    public void setHudCornerByName(String name) {
        hudCorner = switch (name) {
            case "Trên-Trái" -> 1;
            case "Dưới-Phải" -> 2;
            case "Dưới-Trái" -> 3;
            default -> 0;
        };
    }
}
