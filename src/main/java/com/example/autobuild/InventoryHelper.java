package com.example.autobuild;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.SlotActionType;

public final class InventoryHelper {
    private static final int BUILD_HOTBAR_SLOT = 8; // ô hotbar số 9 dùng để tráo khối tự động

    private InventoryHelper() {}

    public static int countBlock(MinecraftClient client, Block block) {
        if (client.player == null) return 0;
        Item target = block.asItem();
        if (target == Items.AIR) return 0;

        int total = 0;
        PlayerInventory inv = client.player.getInventory();
        for (int i = 0; i < 36; i++) {
            ItemStack stack = inv.getStack(i);
            if (!stack.isEmpty() && stack.getItem() == target) {
                total += stack.getCount();
            }
        }
        return total;
    }

    /**
     * Chọn khối trong hotbar; nếu chỉ có trong túi chính (slot 9-35) thì tráo ra hotbar.
     */
    public static boolean selectBlock(MinecraftClient client, Block block) {
        if (client.player == null || client.interactionManager == null) return false;
        Item target = block.asItem();
        if (target == Items.AIR) return false;

        PlayerInventory inv = client.player.getInventory();

        // 1. Kiểm tra hotbar trước (0-8)
        for (int i = 0; i < 9; i++) {
            ItemStack stack = inv.getStack(i);
            if (!stack.isEmpty() && stack.getItem() == target) {
                inv.setSelectedSlot(i);
                return true;
            }
        }

        // 2. Chỉ tráo khi không mở GUI rương/menu khác
        if (client.currentScreen != null) return false;
        ScreenHandler handler = client.player.playerScreenHandler;

        for (int invSlot = 9; invSlot < 36; invSlot++) {
            ItemStack stack = inv.getStack(invSlot);
            if (!stack.isEmpty() && stack.getItem() == target) {
                // Trong playerScreenHandler, chỉ số 9-35 trùng với invSlot 9-35
                client.interactionManager.clickSlot(
                        handler.syncId,
                        invSlot,
                        BUILD_HOTBAR_SLOT,
                        SlotActionType.SWAP,
                        client.player
                );
                inv.setSelectedSlot(BUILD_HOTBAR_SLOT);
                return true;
            }
        }

        return false;
    }

    /**
     * Chọn công cụ có tốc độ đào nhanh nhất trong hotbar cho khối cần phá (vd: kính).
     */
    public static void selectBestTool(MinecraftClient client, BlockState state) {
        if (client.player == null) return;
        PlayerInventory inv = client.player.getInventory();
        int bestSlot = inv.getSelectedSlot();
        float bestSpeed = inv.getStack(bestSlot).getMiningSpeedMultiplier(state);

        for (int i = 0; i < 9; i++) {
            float speed = inv.getStack(i).getMiningSpeedMultiplier(state);
            if (speed > bestSpeed) {
                bestSpeed = speed;
                bestSlot = i;
            }
        }
        inv.setSelectedSlot(bestSlot);
    }

    public static boolean hasInventorySpaceFor(MinecraftClient client, Item item) {
        if (client.player == null) return false;
        PlayerInventory inv = client.player.getInventory();
        for (int i = 0; i < 36; i++) {
            ItemStack s = inv.getStack(i);
            if (s.isEmpty() || (s.getItem() == item && s.getCount() < s.getMaxCount())) {
                return true;
            }
        }
        return false;
    }
}
