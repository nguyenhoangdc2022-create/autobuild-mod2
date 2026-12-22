package com.example.autobuild;

import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.util.math.BlockPos;

public class BuildConfig {
    // --- Điều khiển xây dựng cơ bản (KingMC) ---
    public int placeDelayTicks = 4;      // 4 tick = 5 block/s (ổn định cho KingMC)
    public int breakDelayTicks = 2;      // chu kỳ cập nhật đào kính
    public int verifyDelayTicks = 4;     // chờ server xác nhận khối thật
    public int maxRetries = 3;           // số lần thử lại khi rollback/lag
    public double maxReach = 4.2;        // tầm với hợp lệ phía server
    public int chestSearchRadius = 4;    // bán kính tìm rương/thùng

    public boolean autoChestRestock = true;
    public boolean autoRotate = true;
    public boolean favorite = false;

    // --- Nhóm Movement ---
    public boolean useBaritone = true;
    public int stuckTicks = 60;
    public int unreachableCooldown = 100;
    public int sweepTile = 0;
    public int zoneSize = 0;
    public String chunkOrigin = "Litematica";
    public String targetMode = "Chunk sweep";
    public boolean coverageStands = true;
    public boolean useGlassScaffold = true;    // Scaffold Routes
    public int scaffoldBlockIndex = 0;         // Scaffold Blocks (0 = Glass)
    public boolean autoCleanGlass = false;     // Cleanup Scaffold Bridges
    public boolean keepRoute = true;
    public boolean walkAndPlace = true;
    public boolean parkBadTiles = true;

    // --- Nhóm Supply ---
    public int supplyBucketLimit = 36;
    public boolean supplyHome = false;         // mặc định TẮT để tránh tự /home khi chưa setup trên server
    public String supplyHomeName = "alicesupply";
    public String supplyHomeTemp = "alicetmp";
    public int supplyHomeDistance = 0;
    public int supplyHomeLayers = 0;

    // --- HUD & Bản vẽ ---
    public boolean showFloatingButton = true;
    public int hudCorner = 0;            // 0: Trên-Phải, 1: Trên-Trái, 2: Dưới-Phải, 3: Dưới-Trái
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
