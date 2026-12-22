package com.example.autobuild;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.client.util.Window;
import net.minecraft.item.ItemStack;
import net.minecraft.text.Text;
import net.minecraft.util.math.MathHelper;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import java.util.function.Supplier;
import java.util.stream.Stream;

public class AutoBuildMenuScreen extends Screen {
    // --- Bảng màu sáng giống ảnh mẫu ---
    private static final int COL_SCRIM        = 0x68000000;
    private static final int COL_CARD_BG      = 0xFFF7F7F4;
    private static final int COL_BORDER       = 0xFF1E2329;
    private static final int COL_TEXT_DARK    = 0xFF15191E;
    private static final int COL_TEXT_SUB     = 0xFF6B7280;
    private static final int COL_DIVIDER      = 0xFFD5D9E0;
    private static final int COL_BLUE         = 0xFF7CA7F2;
    private static final int COL_BLUE_DARK    = 0xFF4A7FE0;
    private static final int COL_TRACK_OFF    = 0xFFE5E7EB;
    private static final int COL_WHITE        = 0xFFFFFFFF;
    private static final int COL_STAR_ON      = 0xFFF59E0B;
    private static final int COL_SCROLL_TRACK = 0xFFE2E6EC;
    private static final int COL_SCROLL_THUMB = 0xFF9CA3AF;
    private static final int COL_HOVER_ROW    = 0x104A7FE0;

    private static final int ROW_H = 22;
    private static final int SECTION_H = 20;
    private static final int PAD_X = 12;

    private final BuildEngine engine;
    private final Path schematicsDir;
    private final List<Path> schematicFiles = new ArrayList<>();
    private final List<Row> rows = new ArrayList<>();

    private boolean movementOpen = true;
    private boolean supplyOpen = true;
    private boolean schematicOpen = true;

    private TextFieldWidget supplyHomeField;
    private TextFieldWidget supplyTempField;

    // Bố cục khung thẻ
    private int cardX, cardY, cardW, cardH;
    private int bodyTop, bodyBottom, contentHeight;
    private int scrollOffset = 0;

    // Theo dõi chuột / cảm ứng qua GLFW
    private boolean wasMouseDown = false;
    private boolean pointerDraggingScroll = false;
    private double pressStartY = 0;
    private int pressStartScroll = 0;
    private Row draggingSlider = null;
    private ActiveDropdown activeDropdown = null;

    private enum RowType {
        SECTION, TOGGLE, SLIDER, DROPDOWN, BLOCK_CHIP, TEXT_INPUT, ACTION_PAIR
    }

    private static class Row {
        RowType type;
        String label;
        boolean blueDot;
        boolean mutedLabel;
        String sectionKey;

        // Toggle
        Supplier<Boolean> getBool;
        Consumer<Boolean> setBool;

        // Slider
        int min, max, step;
        IntSupplier getInt;
        IntConsumer setInt;
        Supplier<String> formatValue;

        // Dropdown
        Supplier<String[]> getOptions;
        Supplier<String> getSelected;
        Consumer<String> onSelect;

        // Block chip
        Supplier<Block> getBlock;
        Supplier<String> getBlockName;
        Runnable onCycle;

        // Text input
        TextFieldWidget field;

        // Action pair (2 nút nhỏ trên 1 hàng)
        String leftBtnText, rightBtnText;
        Runnable leftAction, rightAction;

        // Lưu vùng slider hiện tại để kéo mượt
        int sliderX, sliderW, rowY;
    }

    private static class ActiveDropdown {
        Row source;
        int x, y, w;
        String[] options;
    }

    public AutoBuildMenuScreen(BuildEngine engine, Path schematicsDir) {
        super(Text.literal("Autobuild Plus Plus"));
        this.engine = engine;
        this.schematicsDir = schematicsDir;
    }

    @Override
    protected void init() {
        scanSchematics();

        // Kích thước thẻ tối ưu cho cả màn hình ngang điện thoại & PC
        cardW = Math.min(336, this.width - 16);
        cardH = Math.min(this.height - 14, 340);
        cardX = (this.width - cardW) / 2;
        cardY = (this.height - cardH) / 2;
        bodyTop = cardY + 56;
        bodyBottom = cardY + cardH - 10;

        String homeVal = engine.config.supplyHomeName == null ? "" : engine.config.supplyHomeName;
        String tempVal = engine.config.supplyHomeTemp == null ? "" : engine.config.supplyHomeTemp;

        supplyHomeField = createStyledField(homeVal, val -> engine.config.supplyHomeName = val);
        supplyTempField = createStyledField(tempVal, val -> engine.config.supplyHomeTemp = val);

        // Đăng ký vào Screen để Minecraft tự xử lý bàn phím / gõ chữ
        addDrawableChild(supplyHomeField);
        addDrawableChild(supplyTempField);

        rebuildRows();
    }

    private TextFieldWidget createStyledField(String initial, Consumer<String> onChange) {
        TextFieldWidget field = new TextFieldWidget(this.textRenderer, 0, 0, 120, 16, Text.empty());
        field.setDrawsBackground(false);
        field.setEditableColor(COL_TEXT_DARK);
        field.setUneditableColor(COL_TEXT_SUB);
        field.setMaxLength(32);
        field.setText(initial);
        field.setChangedListener(onChange);
        field.visible = false;
        return field;
    }

    private void rebuildRows() {
        rows.clear();
        activeDropdown = null;
        BuildConfig cfg = engine.config;

        // ===== NHÓM: MOVEMENT =====
        rows.add(section("movement", "Movement"));
        if (movementOpen) {
            rows.add(toggle("Use Baritone", false, () -> cfg.useBaritone, v -> cfg.useBaritone = v));
            rows.add(slider("Stuck Ticks", false, 10, 200, 5, () -> cfg.stuckTicks, v -> cfg.stuckTicks = v, null));
            rows.add(slider("Unreachable Cooldown", false, 20, 400, 10, () -> cfg.unreachableCooldown, v -> cfg.unreachableCooldown = v, null));
            rows.add(slider("Sweep Tile", false, 0, 16, 1, () -> cfg.sweepTile, v -> cfg.sweepTile = v, null));
            rows.add(slider("Zone Size", true, 0, 64, 1, () -> cfg.zoneSize, v -> cfg.zoneSize = v, null));
            rows.add(dropdown("Chunk Origin", true, () -> BuildConfig.CHUNK_ORIGINS, () -> cfg.chunkOrigin, v -> cfg.chunkOrigin = v));
            rows.add(dropdown("Target Mode", false, () -> BuildConfig.TARGET_MODES, () -> cfg.targetMode, v -> cfg.targetMode = v));
            rows.add(toggle("Coverage Stands", false, () -> cfg.coverageStands, v -> cfg.coverageStands = v));
            rows.add(toggle("Scaffold Routes", false, () -> cfg.useGlassScaffold, v -> cfg.useGlassScaffold = v));
            rows.add(blockChip("Scaffold Blocks", false, cfg::getScaffoldBlock, cfg::getScaffoldBlockName, cfg::cycleScaffoldBlock));
            rows.add(toggle("Cleanup Scaffold Bridges", true, () -> cfg.autoCleanGlass, v -> cfg.autoCleanGlass = v));
            rows.add(toggle("Keep Route", false, () -> cfg.keepRoute, v -> cfg.keepRoute = v));
            rows.add(toggle("Walk And Place", false, () -> cfg.walkAndPlace, v -> cfg.walkAndPlace = v));
            rows.add(toggle("Park Bad Tiles", false, () -> cfg.parkBadTiles, v -> cfg.parkBadTiles = v));
        }

        // ===== NHÓM: SUPPLY =====
        rows.add(section("supply", "Supply"));
        if (supplyOpen) {
            rows.add(slider("Supply Bucket Limit", true, 1, 36, 1, () -> cfg.supplyBucketLimit, v -> cfg.supplyBucketLimit = v, null));
            rows.add(toggle("Supply Home", true, () -> cfg.supplyHome, v -> cfg.supplyHome = v));
            rows.add(textInput("Supply Home Name", false, true, supplyHomeField));
            rows.add(textInput("Supply Home Temp", false, true, supplyTempField));
            rows.add(slider("Supply Home Distance", true, 0, 200, 5, () -> cfg.supplyHomeDistance, v -> cfg.supplyHomeDistance = v, null));
            rows.add(slider("Supply Home Layers", true, 0, 20, 1, () -> cfg.supplyHomeLayers, v -> cfg.supplyHomeLayers = v, null));
            rows.add(toggle("Auto Chest Restock", false, () -> cfg.autoChestRestock, v -> cfg.autoChestRestock = v));
            rows.add(slider("Chest Radius", false, 2, 6, 1, () -> cfg.chestSearchRadius, v -> cfg.chestSearchRadius = v, null));
        }

        // ===== NHÓM: SCHEMATIC & KINGMC =====
        rows.add(section("schematic", "Schematic & KingMC"));
        if (schematicOpen) {
            rows.add(slider("Place Delay (ticks)", true, 1, 20, 1, () -> cfg.placeDelayTicks, v -> cfg.placeDelayTicks = v, null));
            rows.add(slider("Max Reach", false, 30, 50, 1,
                    () -> (int) Math.round(cfg.maxReach * 10.0),
                    v -> cfg.maxReach = v / 10.0,
                    () -> String.format("%.1f", cfg.maxReach)));
            rows.add(toggle("Auto Rotate", false, () -> cfg.autoRotate, v -> cfg.autoRotate = v));
            rows.add(toggle("Floating HUD Button", false, () -> cfg.showFloatingButton, v -> cfg.showFloatingButton = v));
            rows.add(dropdown("HUD Corner", false,
                    () -> new String[]{"Trên-Phải", "Trên-Trái", "Dưới-Phải", "Dưới-Trái"},
                    cfg::getHudCornerName,
                    cfg::setHudCornerByName));

            rows.add(dropdown("Schematic File", true,
                    this::getSchematicNames,
                    () -> cfg.activeSchematicName.isEmpty() ? "Chưa chọn" : cfg.activeSchematicName,
                    this::loadSchematicByName));

            rows.add(actionPair(
                    "Đặt gốc tại đây", () -> engine.setOriginAtPlayer(client),
                    "Phá kính tạm (" + engine.getTempGlassCount() + ")", () -> {
                        engine.triggerGlassCleanup(client);
                        close();
                    }
            ));
            rows.add(actionPair(
                    "Tường 10x4", () -> applyPreset("wall", "wall_10x4"),
                    "Sàn 7x7", () -> applyPreset("platform", "platform_7x7")
            ));
            rows.add(actionPair(
                    "Dừng & Reset", () -> engine.stop(client),
                    "Đóng menu", this::close
            ));
        }

        contentHeight = 4;
        for (Row r : rows) {
            contentHeight += (r.type == RowType.SECTION ? SECTION_H + 2 : ROW_H);
        }
        contentHeight += 6;
        clampScroll();
    }

    private void applyPreset(String preset, String displayName) {
        if (client == null || client.player == null) return;
        BlockState held = client.player.getMainHandStack().isEmpty()
                ? null
                : Block.getBlockFromItem(client.player.getMainHandStack().getItem()).getDefaultState();
        engine.setSchematic(LitematicReader.createPreset(preset, held), displayName);
        engine.setOriginAtPlayer(client);
    }

    private String[] getSchematicNames() {
        scanSchematics();
        if (schematicFiles.isEmpty()) return new String[]{"(Trống)"};
        String[] names = new String[schematicFiles.size()];
        for (int i = 0; i < schematicFiles.size(); i++) {
            names[i] = schematicFiles.get(i).getFileName().toString();
        }
        return names;
    }

    private void loadSchematicByName(String name) {
        if ("(Trống)".equals(name)) return;
        Path path = schematicsDir.resolve(name);
        if (!Files.exists(path)) return;
        try {
            List<LitematicReader.BuildTask> tasks = LitematicReader.loadSchematic(path);
            engine.setSchematic(tasks, path.getFileName().toString());
            BuildEngine.sendMsg(client, "§a[AutoBuild] Đã nạp §e" + name + " §a(" + tasks.size() + " khối).");
        } catch (IOException e) {
            BuildEngine.sendMsg(client, "§c[AutoBuild] Lỗi đọc file: " + e.getMessage());
        }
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
        } catch (IOException ignored) {}
    }

    // --- Helper khởi tạo hàng ---
    private Row section(String key, String label) {
        Row r = new Row();
        r.type = RowType.SECTION;
        r.sectionKey = key;
        r.label = label;
        return r;
    }

    private Row toggle(String label, boolean blueDot, Supplier<Boolean> get, Consumer<Boolean> set) {
        Row r = new Row();
        r.type = RowType.TOGGLE;
        r.label = label;
        r.blueDot = blueDot;
        r.getBool = get;
        r.setBool = set;
        return r;
    }

    private Row slider(String label, boolean blueDot, int min, int max, int step,
                       IntSupplier get, IntConsumer set, Supplier<String> format) {
        Row r = new Row();
        r.type = RowType.SLIDER;
        r.label = label;
        r.blueDot = blueDot;
        r.min = min;
        r.max = max;
        r.step = step;
        r.getInt = get;
        r.setInt = set;
        r.formatValue = format;
        return r;
    }

    private Row dropdown(String label, boolean blueDot, Supplier<String[]> opts,
                         Supplier<String> selected, Consumer<String> onSelect) {
        Row r = new Row();
        r.type = RowType.DROPDOWN;
        r.label = label;
        r.blueDot = blueDot;
        r.getOptions = opts;
        r.getSelected = selected;
        r.onSelect = onSelect;
        return r;
    }

    private Row blockChip(String label, boolean blueDot, Supplier<Block> getBlock,
                          Supplier<String> getName, Runnable onCycle) {
        Row r = new Row();
        r.type = RowType.BLOCK_CHIP;
        r.label = label;
        r.blueDot = blueDot;
        r.getBlock = getBlock;
        r.getBlockName = getName;
        r.onCycle = onCycle;
        return r;
    }

    private Row textInput(String label, boolean blueDot, boolean muted, TextFieldWidget field) {
        Row r = new Row();
        r.type = RowType.TEXT_INPUT;
        r.label = label;
        r.blueDot = blueDot;
        r.mutedLabel = muted;
        r.field = field;
        return r;
    }

    private Row actionPair(String leftText, Runnable leftAct, String rightText, Runnable rightAct) {
        Row r = new Row();
        r.type = RowType.ACTION_PAIR;
        r.leftBtnText = leftText;
        r.leftAction = leftAct;
        r.rightBtnText = rightText;
        r.rightAction = rightAct;
        return r;
    }

    // --- Xử lý cuộn chuột ---
    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        if (activeDropdown != null) {
            activeDropdown = null;
            return true;
        }
        scrollOffset -= (int) Math.round(verticalAmount * 20);
        clampScroll();
        return true;
    }

    private void clampScroll() {
        int bodyH = Math.max(1, bodyBottom - bodyTop);
        int maxScroll = Math.max(0, contentHeight - bodyH);
        scrollOffset = MathHelper.clamp(scrollOffset, 0, maxScroll);
    }

    // --- Bắt chạm & kéo bằng GLFW (tương thích mọi bản Fabric 1.21.x) ---
    private void handlePointer(double mx, double my) {
        if (client == null || client.getWindow() == null) return;
        long handle = client.getWindow().getHandle();
        boolean down = GLFW.glfwGetMouseButton(handle, GLFW.GLFW_MOUSE_BUTTON_LEFT) == GLFW.GLFW_PRESS;
        boolean pressed = down && !wasMouseDown;
        boolean released = !down && wasMouseDown;
        wasMouseDown = down;

        if (released) {
            draggingSlider = null;
            pointerDraggingScroll = false;
            return;
        }

        // Kéo slider đang giữ
        if (down && draggingSlider != null) {
            updateSliderFromPointer(draggingSlider, mx);
            return;
        }

        // Kéo cuộn bằng tay trên màn hình cảm ứng
        if (down && pointerDraggingScroll) {
            int dy = (int) Math.round(pressStartY - my);
            if (Math.abs(dy) > 3) {
                scrollOffset = pressStartScroll + dy;
                clampScroll();
            }
            return;
        }

        if (!pressed) return;

        // 1. Nếu dropdown đang mở -> ưu tiên chọn option hoặc đóng
        if (activeDropdown != null) {
            int optH = 18;
            int totalH = activeDropdown.options.length * optH + 2;
            if (inside(mx, my, activeDropdown.x, activeDropdown.y, activeDropdown.w, totalH)) {
                int idx = (int) ((my - activeDropdown.y - 1) / optH);
                if (idx >= 0 && idx < activeDropdown.options.length) {
                    activeDropdown.source.onSelect.accept(activeDropdown.options[idx]);
                }
            }
            activeDropdown = null;
            return;
        }

        // 2. Nút ngôi sao yêu thích & công tắc tổng trên header
        String titleText = "Autobuild Plus Plus";
        int starX = cardX + PAD_X + this.textRenderer.getWidth(titleText) + 4;
        int starY = cardY + 9;
        if (inside(mx, my, starX - 2, starY - 2, 16, 16)) {
            engine.config.favorite = !engine.config.favorite;
            return;
        }

        int masterW = 28;
        int masterH = 14;
        int masterX = cardX + cardW - PAD_X - masterW;
        int masterY = cardY + 10;
        if (inside(mx, my, masterX - 3, masterY - 3, masterW + 6, masterH + 6)) {
            AutoBuildHud.toggleBuild(client, engine);
            return;
        }

        // 3. Kiểm tra vùng danh sách cuộn
        if (!inside(mx, my, cardX, bodyTop, cardW - 6, bodyBottom - bodyTop)) {
            return;
        }

        int labelLeft = cardX + PAD_X;
        int contentRight = cardX + cardW - PAD_X - 6;
        int controlX = cardX + 142;
        int controlW = contentRight - controlX;

        int y = bodyTop + 4 - scrollOffset;
        for (Row r : rows) {
            int h = (r.type == RowType.SECTION ? SECTION_H + 2 : ROW_H);
            if (my >= y && my < y + h) {
                switch (r.type) {
                    case SECTION -> {
                        if ("movement".equals(r.sectionKey)) movementOpen = !movementOpen;
                        else if ("supply".equals(r.sectionKey)) supplyOpen = !supplyOpen;
                        else if ("schematic".equals(r.sectionKey)) schematicOpen = !schematicOpen;
                        rebuildRows();
                        return;
                    }
                    case TOGGLE -> {
                        int tw = 26, th = 13;
                        int tx = contentRight - tw;
                        int ty = y + (ROW_H - th) / 2;
                        if (inside(mx, my, tx - 6, ty - 4, tw + 12, th + 8)) {
                            r.setBool.accept(!r.getBool.get());
                            return;
                        }
                    }
                    case SLIDER -> {
                        int boxW = 38, boxH = 16;
                        int boxX = contentRight - boxW;
                        int boxY = y + (ROW_H - boxH) / 2;
                        int sX = controlX;
                        int sW = boxX - sX - 6;

                        if (inside(mx, my, sX - 4, y, sW + 8, ROW_H)) {
                            r.sliderX = sX;
                            r.sliderW = sW;
                            draggingSlider = r;
                            updateSliderFromPointer(r, mx);
                            return;
                        }
                        if (inside(mx, my, boxX, boxY, boxW, boxH)) {
                            
