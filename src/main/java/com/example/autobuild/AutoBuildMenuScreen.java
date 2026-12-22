package com.example.autobuild;

import net.minecraft.block.Block;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

public class AutoBuildMenuScreen extends Screen {
    private final BuildEngine engine;
    private final Path schematicsDir;
    private final List<Path> schematicFiles = new ArrayList<>();
    private int selectedFileIdx = 0;

    public AutoBuildMenuScreen(BuildEngine engine, Path schematicsDir) {
        super(Text.literal("AutoBuild KingMC"));
        this.engine = engine;
        this.schematicsDir = schematicsDir;
    }

    @Override
    protected void init() {
        scanSchematics();

        int btnW = 148;
        int btnH = 22;
        int gap = 5;
        int totalH = 7 * btnH + 6 * gap;
        int centerX = this.width / 2;
        int leftX = centerX - btnW - (gap / 2) - 1;
        int rightX = leftX + btnW + 6;
        int y = Math.max(40, (this.height - totalH) / 2 + 12);

        // Hàng 1: Điều khiển chính
        boolean running = engine.getState() == BuildEngine.State.BUILDING;
        addDrawableChild(ButtonWidget.builder(
                Text.literal(running ? "⏸ Tạm dừng" : "▶ Bắt đầu / Tiếp"),
                b -> {
                    AutoBuildHud.toggleBuild(client, engine);
                    close();
                }
        ).dimensions(leftX, y, btnW, btnH).build());

        addDrawableChild(ButtonWidget.builder(
                Text.literal("⏹ Dừng & Reset"),
                b -> {
                    engine.stop(client);
                    clearAndInit();
                }
        ).dimensions(rightX, y, btnW, btnH).build());

        y += btnH + gap;

        // Hàng 2: Gốc & Dọn kính
        addDrawableChild(ButtonWidget.builder(
                Text.literal("📍 Đặt gốc tại đây"),
                b -> {
                    engine.setOriginAtPlayer(client);
                    clearAndInit();
                }
        ).dimensions(leftX, y, btnW, btnH).build());

        addDrawableChild(ButtonWidget.builder(
                Text.literal("🧹 Phá kính tạm (" + engine.getTempGlassCount() + ")"),
                b -> {
                    engine.triggerGlassCleanup(client);
                    close();
                }
        ).dimensions(rightX, y, btnW, btnH).build());

        y += btnH + gap;

        // Hàng 3: Tùy chọn KingMC
        addDrawableChild(ButtonWidget.builder(
                Text.literal("Kính giàn giáo: " + (engine.config.useGlassScaffold ? "§aBẬT" : "§cTẮT")),
                b -> {
                    engine.config.useGlassScaffold = !engine.config.useGlassScaffold;
                    clearAndInit();
                }
        ).dimensions(leftX, y, btnW, btnH).build());

        addDrawableChild(ButtonWidget.builder(
                Text.literal("Tự lấy rương: " + (engine.config.autoChestRestock ? "§aBẬT" : "§cTẮT")),
                b -> {
                    engine.config.autoChestRestock = !engine.config.autoChestRestock;
                    clearAndInit();
                }
        ).dimensions(rightX, y, btnW, btnH).build());

        y += btnH + gap;

        // Hàng 4: Delay & Tự xoay
        addDrawableChild(ButtonWidget.builder(
                Text.literal("Độ trễ: §e" + engine.config.placeDelayTicks + " tick"),
                b -> {
                    engine.config.cycleDelay();
                    clearAndInit();
                }
        ).dimensions(leftX, y, btnW, btnH).build());

        addDrawableChild(ButtonWidget.builder(
                Text.literal("Tự xoay góc: " + (engine.config.autoRotate ? "§aBẬT" : "§cTẮT")),
                b -> {
                    engine.config.autoRotate = !engine.config.autoRotate;
                    clearAndInit();
                }
        ).dimensions(rightX, y, btnW, btnH).build());

        y += btnH + gap;

        // Hàng 5: Nút nổi HUD
        addDrawableChild(ButtonWidget.builder(
                Text.literal("Nút nổi: " + (engine.config.showFloatingButton ? "§aBẬT" : "§cTẮT")),
                b -> {
                    engine.config.showFloatingButton = !engine.config.showFloatingButton;
                    clearAndInit();
                }
        ).dimensions(leftX, y, btnW, btnH).build());

        addDrawableChild(ButtonWidget.builder(
                Text.literal("Vị trí: §b" + engine.config.getHudCornerName()),
                b -> {
                    engine.config.cycleHudCorner();
                    clearAndInit();
                }
        ).dimensions(rightX, y, btnW, btnH).build());

        y += btnH + gap;

        // Hàng 6: Nạp file .litematic
        int fullW = btnW * 2 + 6;
        String fileLabel = schematicFiles.isEmpty()
                ? "Không có .litematic trong config/autobuild/schematics"
                : "File: §b" + schematicFiles.get(selectedFileIdx).getFileName() + " §7(chạm đổi)";

        addDrawableChild(ButtonWidget.builder(
                Text.literal(fileLabel),
                b -> {
                    if (!schematicFiles.isEmpty()) {
                        selectedFileIdx = (selectedFileIdx + 1) % schematicFiles.size();
                        loadSelectedSchematic();
                        clearAndInit();
                    }
                }
        ).dimensions(leftX, y, fullW, btnH).build());

        y += btnH + gap;

        // Hàng 7: Mẫu xây nhanh & Đóng
        addDrawableChild(ButtonWidget.builder(
                Text.literal("🧱 Tường 10x4"),
                b -> {
                    var state = client.player.getMainHandStack().isEmpty()
                            ? null
                            : Block.getBlockFromItem(client.player.getMainHandStack().getItem()).getDefaultState();
                    engine.setSchematic(LitematicReader.createPreset("wall", state), "wall_10x4");
                    engine.setOriginAtPlayer(client);
                    clearAndInit();
                }
        ).dimensions(leftX, y, 98, btnH).build());

        addDrawableChild(ButtonWidget.builder(
                Text.literal("⬛ Sàn 7x7"),
                b -> {
                    var state = client.player.getMainHandStack().isEmpty()
                            ? null
                            : Block.getBlockFromItem(client.player.getMainHandStack().getItem()).getDefaultState();
                    engine.setSchematic(LitematicReader.createPreset("platform", state), "platform_7x7");
                    engine.setOriginAtPlayer(client);
                    clearAndInit();
                }
        ).dimensions(leftX + 102, y, 98, btnH).build());

        addDrawableChild(ButtonWidget.builder(
                Text.literal("Đóng"),
                b -> close()
        ).dimensions(leftX + 204, y, 98, btnH).build());
    }

    private void scanSchematics() {
        schematicFiles.clear();
        try {
            Files.createDirectories(schematicsDir);
            try (Stream<Path> stream = Files.list(schematicsDir)) {
                stream.filter(p -> p.toString().toLowerCase().endsWith(".litematic"))
                        .sorted()
                        .forEach(schematicFiles::add);
            }
            if (selectedFileIdx >= schematicFiles.size()) {
                selectedFileIdx = 0;
            }
        } catch (IOException ignored) {}
    }

    private void loadSelectedSchematic() {
        Path file = schematicFiles.get(selectedFileIdx);
        try {
            List<LitematicReader.BuildTask> tasks = LitematicReader.loadSchematic(file);
            engine.setSchematic(tasks, file.getFileName().toString());
            BuildEngine.sendMsg(client, "§a[AutoBuild] Đã nạp §e" + file.getFileName() + " §a(" + tasks.size() + " khối).");
        } catch (IOException e) {
            BuildEngine.sendMsg(client, "§c[AutoBuild] Lỗi đọc file: " + e.getMessage());
        }
    }

    @Override
    public void renderBackground(DrawContext context, int mouseX, int mouseY, float delta) {
        context.fill(0, 0, this.width, this.height, 0xB0101218);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        context.drawCenteredTextWithShadow(this.textRenderer, Text.literal("§l§bAutoBuild KingMC §7v2.0"), this.width / 2, 12, 0xFFFFFFFF);
        String status = "Trạng thái: §e" + engine.getState()
                + " §7| Còn: §f" + engine.getRemainingCount()
                + " §7| Bản vẽ: §a" + (engine.config.activeSchematicName.isEmpty() ? "Trống" : engine.config.activeSchematicName);
        context.drawCenteredTextWithShadow(this.textRenderer, Text.literal(status), this.width / 2, 26, 0xFFE0E0E0);
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
