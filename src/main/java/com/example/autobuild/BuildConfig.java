package com.example.autobuild;

import net.minecraft.util.math.BlockPos;

public class BuildConfig {
    public int placeDelayTicks = 4;      // 4 tick = 5 block/s (ổn định cho KingMC)
    public int breakDelayTicks = 2;      // chu kỳ cập nhật đào kính
    public int verifyDelayTicks = 4;     // chờ server xác nhận khối thật
    public int maxRetries = 3;           // số lần thử lại khi rollback/lag
    public double maxReach = 4.2;        // tầm với hợp lệ phía server
    public int chestSearchRadius = 4;    // bán kính tìm rương/thùng

    public boolean useGlassScaffold = true;
    public boolean autoCleanGlass = true;
    public boolean autoChestRestock = true;
    public boolean autoRotate = true;

    public boolean showFloatingButton = true;
    public int hudCorner = 0;            // 0: Trên-Phải, 1: Trên-Trái, 2: Dưới-Phải, 3: Dưới-Trái

    public BlockPos origin = null;
    public String activeSchematicName = "";

    public void cycleDelay() {
        if (placeDelayTicks <= 2) {
            placeDelayTicks = 4;
        } else if (placeDelayTicks == 4) {
            placeDelayTicks = 6;
        } else if (placeDelayTicks == 6) {
            placeDelayTicks = 10;
        } else {
            placeDelayTicks = 2;
        }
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
}
