package com.example.autobuild;

import com.mojang.blaze3d.platform.Window;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.nio.file.Path;

public final class AutoBuildHud {
    private static final int MARGIN = 6;
    private static final int MAIN_W = 70;
    private static final int QUICK_W = 24;
    private static final int BTN_H = 24;
    private static final int GAP = 3;
    private static final int TOTAL_W = MAIN_W + GAP + QUICK_W;

    private static boolean wasLeftDown = false;

    private AutoBuildHud() {}

    public static void render(Minecraft client, BuildEngine engine, GuiGraphics ctx) {
        if (!engine.config.showFloatingButton) return;
        if (client.player == null || client.level == null) return;
        if (client.screen == null && client.options.hideGui) return;

        Window win = client.getWindow();
        int[] origin = computeOrigin(win.getGuiScaledWidth(), win.getGuiScaledHeight(), engine.config.hudCorner);
        int x = origin[0];
        int y = origin[1];

        boolean cursorActive = !client.mouseHandler.isMouseGrabbed() || client.screen != null;
        double mx = cursorActive ? getScaledMouseX(client) : -1;
        double my = cursorActive ? getScaledMouseY(client) : -1;

        boolean hoverMain = cursorActive && isInside(mx, my, x, y, MAIN_W, BTN_H);
        boolean hoverQuick = cursorActive && isInside(mx, my, x + MAIN_W + GAP, y, QUICK_W, BTN_H);

        BuildEngine.State st = engine.getState();
        int accent = getAccentColor(st);
        int mainBg = hoverMain ? 0xE81E293B : 0xC810141E;
        int quickBg = hoverQuick ? 0xE81E293B : 0xC810141E;

        ctx.fill(x, y, x + MAIN_W, y + BTN_H, mainBg);
        ctx.fill(x, y, x + 2, y + BTN_H, accent);
        drawOutline(ctx, x, y, MAIN_W, BTN_H, hoverMain ? accent : 0xFF3A4458);

        Font font = client.font;
        String label = formatMainLabel(engine, st);
        int labelW = font.width(label);
        int labelX = x + 2 + Math.max(2, (MAIN_W - 2 - labelW) / 2);
        int labelY = y + (BTN_H - 8) / 2;
        ctx.drawString(font, Component.literal(label), labelX, labelY, 0xFFFFFFFF, true);

        int qx = x + MAIN_W + GAP;
        ctx.fill(qx, y, qx + QUICK_W, y + BTN_H, quickBg);
        drawOutline(ctx, qx, y, QUICK_W, BTN_H, hoverQuick ? accent : 0xFF3A4458);

        String icon = switch (st) {
            case BUILDING, OPENING_CHEST, LOOTING_CHEST -> "§e⏸";
            case CLEANING_GLASS -> "§c⏹";
            default -> "§a▶";
        };
        int iconW = font.width(icon);
        ctx.drawString(font, Component.literal(icon), qx + (QUICK_W - iconW) / 2, labelY, 0xFFFFFFFF, true);
    }

    public static void tick(Minecraft client, BuildEngine engine, Path schematicsDir) {
        if (client.getWindow() == null) return;
        long handle = client.getWindow().handle();
        boolean leftDown = GLFW.glfwGetMouseButton(handle, GLFW.GLFW_MOUSE_BUTTON_LEFT) == GLFW.GLFW_PRESS;
        boolean justPressed = leftDown && !wasLeftDown;
        wasLeftDown = leftDown;

        if (!justPressed || !engine.config.showFloatingButton) return;
        if (client.player == null || client.level == null) return;

        boolean canClick = (client.screen == null && !client.mouseHandler.isMouseGrabbed())
                || client.screen instanceof ChatScreen
                || client.screen instanceof AbstractContainerScreen<?>;
        if (!canClick) return;

        Window win = client.getWindow();
        int[] origin = computeOrigin(win.getGuiScaledWidth(), win.getGuiScaledHeight(), engine.config.hudCorner);
        double mx = getScaledMouseX(client);
        double my = getScaledMouseY(client);

        if (isInside(mx, my, origin[0], origin[1], MAIN_W, BTN_H)) {
            client.setScreen(new AutoBuildMenuScreen(engine, schematicsDir));
        } else if (isInside(mx, my, origin[0] + MAIN_W + GAP, origin[1], QUICK_W, BTN_H)) {
            toggleBuild(client, engine);
        }
    }

    public static void toggleBuild(Minecraft client, BuildEngine engine) {
        switch (engine.getState()) {
            case BUILDING, OPENING_CHEST, LOOTING_CHEST -> engine.pause(client);
            case CLEANING_GLASS -> engine.stop(client);
            default -> engine.start(client);
        }
    }

    private static String formatMainLabel(BuildEngine engine, BuildEngine.State st) {
        return switch (st) {
            case BUILDING -> "§a[AB] §f" + engine.getRemainingCount();
            case PAUSED -> "§e[AB] §fDừng";
            case CLEANING_GLASS -> "§b[AB] §fKính";
            case OPENING_CHEST, LOOTING_CHEST -> "§6[AB] §fRương";
            default -> "§b[AB] §fMenu";
        };
    }

    private static int getAccentColor(BuildEngine.State st) {
        return switch (st) {
            case BUILDING -> 0xFF39D353;
            case PAUSED -> 0xFFFFC107;
            case CLEANING_GLASS -> 0xFF38BDF8;
            case OPENING_CHEST, LOOTING_CHEST -> 0xFFFF9800;
            default -> 0xFF64748B;
        };
    }

    private static int[] computeOrigin(int scaledW, int scaledH, int corner) {
        return switch (corner) {
            case 1 -> new int[]{MARGIN, MARGIN};
            case 2 -> new int[]{scaledW - TOTAL_W - MARGIN, scaledH - BTN_H - 28};
            case 3 -> new int[]{MARGIN, scaledH - BTN_H - 28};
            default -> new int[]{scaledW - TOTAL_W - MARGIN, MARGIN};
        };
    }

    private static double getScaledMouseX(Minecraft client) {
        Window win = client.getWindow();
        return client.mouseHandler.xpos() * (double) win.getGuiScaledWidth() / Math.max(1, win.getScreenWidth());
    }

    private static double getScaledMouseY(Minecraft client) {
        Window win = client.getWindow();
        return client.mouseHandler.ypos() * (double) win.getGuiScaledHeight() / Math.max(1, win.getScreenHeight());
    }

    private static boolean isInside(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx <= x + w && my >= y && my <= y + h;
    }

    private static void drawOutline(GuiGraphics ctx, int x, int y, int w, int h, int color) {
        ctx.fill(x, y, x + w, y + 1, color);
        ctx.fill(x, y + h - 1, x + w, y + h, color);
        ctx.fill(x, y, x + 1, y + h, color);
        ctx.fill(x + w - 1, y, x + w, y + h, color);
    }
}
