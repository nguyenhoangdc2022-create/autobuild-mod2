package com.example.autobuild;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

public final class InventoryHelper {
    private static final int BUILD_HOTBAR_SLOT = 8;

    private InventoryHelper() {}

    public static int countBlock(Minecraft client, Block block) {
        if (client.player == null) return 0;
        Item target = block.asItem();
        if (target == Items.AIR) return 0;

        int total = 0;
        Inventory inv = client.player.getInventory();
        for (int i = 0; i < 36; i++) {
            ItemStack stack = inv.getItem(i);
            if (!stack.isEmpty() && stack.getItem() == target) {
                total += stack.getCount();
            }
        }
        return total;
    }

    public static boolean selectBlock(Minecraft client, Block block) {
        if (client.player == null || client.gameMode == null) return false;
        Item target = block.asItem();
        if (target == Items.AIR) return false;

        Inventory inv = client.player.getInventory();

        for (int i = 0; i < 9; i++) {
            ItemStack stack = inv.getItem(i);
            if (!stack.isEmpty() && stack.getItem() == target) {
                inv.setSelectedSlot(i);
                return true;
            }
        }

        if (client.screen != null) return false;
        AbstractContainerMenu menu = client.player.inventoryMenu;

        for (int invSlot = 9; invSlot < 36; invSlot++) {
            ItemStack stack = inv.getItem(invSlot);
            if (!stack.isEmpty() && stack.getItem() == target) {
                client.gameMode.handleInventoryMouseClick(
                        menu.containerId,
                        invSlot,
                        BUILD_HOTBAR_SLOT,
                        ClickType.SWAP,
                        client.player
                );
                inv.setSelectedSlot(BUILD_HOTBAR_SLOT);
                return true;
            }
        }
        return false;
    }

    public static void selectBestTool(Minecraft client, BlockState state) {
        if (client.player == null) return;
        Inventory inv = client.player.getInventory();
        int bestSlot = inv.getSelectedSlot();
        float bestSpeed = inv.getItem(bestSlot).getDestroySpeed(state);

        for (int i = 0; i < 9; i++) {
            float speed = inv.getItem(i).getDestroySpeed(state);
            if (speed > bestSpeed) {
                bestSpeed = speed;
                bestSlot = i;
            }
        }
        inv.setSelectedSlot(bestSlot);
    }

    public static boolean hasInventorySpaceFor(Minecraft client, Item item) {
        if (client.player == null) return false;
        Inventory inv = client.player.getInventory();
        for (int i = 0; i < 36; i++) {
            ItemStack s = inv.getItem(i);
            if (s.isEmpty() || (s.getItem() == item && s.getCount() < s.getMaxStackSize())) {
                return true;
            }
        }
        return false;
    }
}
