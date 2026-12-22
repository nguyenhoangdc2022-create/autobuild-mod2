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
                            int cur = r.getInt.getAsInt();
                            int delta = (mx < boxX + boxW / 2.0) ? -r.step : r.step;
                            r.setInt.accept(MathHelper.clamp(cur + delta, r.min, r.max));
                            return;
                        }
                    }
                    case DROPDOWN -> {
                        if (inside(mx, my, controlX, y + 2, controlW, ROW_H - 4)) {
                            String[] opts = r.getOptions.get();
                            if (opts.length > 0) {
                                ActiveDropdown dd = new ActiveDropdown();
                                dd.source = r;
                                dd.x = controlX;
                                dd.w = controlW;
                                dd.options = opts;
                                int optH = 18;
                                int popupH = opts.length * optH + 2;
                                dd.y = (y + ROW_H + popupH <= cardY + cardH) ? (y + ROW_H - 1) : Math.max(cardY + 4, y - popupH);
                                activeDropdown = dd;
                            }
                            return;
                        }
                    }
                    case BLOCK_CHIP -> {
                        if (inside(mx, my, controlX, y + 2, controlW, ROW_H - 4)) {
                            r.onCycle.run();
                            return;
                        }
                    }
                    case TEXT_INPUT -> {
                        if (r.field != null && inside(mx, my, controlX, y + 2, controlW, ROW_H - 4)) {
                            this.setFocused(r.field);
                            r.field.setFocused(true);
                            return;
                        }
                    }
                    case ACTION_PAIR -> {
                        int gap = 6;
                        int bw = (contentRight - labelLeft - gap) / 2;
                        if (inside(mx, my, labelLeft, y + 2, bw, ROW_H - 4)) {
                            r.leftAction.run();
                            return;
                        }
                        if (inside(mx, my, labelLeft + bw + gap, y + 2, bw, ROW_H - 4)) {
                            r.rightAction.run();
                            return;
                        }
                    }
                }
                // Không trúng widget -> bật kéo cuộn cảm ứng
                pointerDraggingScroll = true;
                pressStartY = my;
                pressStartScroll = scrollOffset;
                return;
            }
            y += h;
        }
    }

    private void updateSliderFromPointer(Row r, double mx) {
        double ratio = MathHelper.clamp((mx - r.sliderX) / Math.max(1.0, r.sliderW), 0.0, 1.0);
        int raw = r.min + (int) Math.round(ratio * (r.max - r.min));
        int stepped = r.min + Math.round((raw - r.min) / (float) r.step) * r.step;
        r.setInt.accept(MathHelper.clamp(stepped, r.min, r.max));
    }

    // --- Vẽ giao diện ---
    @Override
    public void renderBackground(DrawContext context, int mouseX, int mouseY, float delta) {
        context.fill(0, 0, this.width, this.height, COL_SCRIM);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        this.renderBackground(context, mouseX, mouseY, delta);

        // Lấy tọa độ chuột chuẩn để hover & click mượt trên cả chuột ảo Zalith
        double mx = getScaledMouseX();
        double my = getScaledMouseY();
        handlePointer(mx, my);

        // 1. Nền khung thẻ bo tròn
        drawRoundedBox(context, cardX, cardY, cardW, cardH, 8, COL_CARD_BG, COL_BORDER);

        // 2. Header: Tiêu đề + ngôi sao + công tắc tổng + mô tả
        int titleX = cardX + PAD_X;
        int titleY = cardY + 11;
        String title = "Autobuild Plus Plus";
        context.drawText(this.textRenderer, Text.literal("§l" + title), titleX, titleY, COL_TEXT_DARK, false);

        int starX = titleX + this.textRenderer.getWidth(title) + 6;
        String star = engine.config.favorite ? "★" : "☆";
        context.drawText(this.textRenderer, Text.literal(star), starX, titleY,
                engine.config.favorite ? COL_STAR_ON : COL_TEXT_DARK, false);

        boolean active = engine.getState() == BuildEngine.State.BUILDING
                || engine.getState() == BuildEngine.State.OPENING_CHEST
                || engine.getState() == BuildEngine.State.LOOTING_CHEST;
        drawToggleSwitch(context, cardX + cardW - PAD_X - 28, cardY + 9, 28, 14, active);

        String statusDesc = trimLabel(
                "Tu dong xay schematic: " + engine.getState() + " | Con "
                        + engine.getRemainingCount() + " khoi | KingMC Safe",
                cardW - PAD_X * 2
        );
        context.drawText(this.textRenderer, Text.literal(statusDesc), titleX, cardY + 26, COL_TEXT_SUB, false);
        String sub2 = trimLabel(
                "Ho tro kinh tam, rut do ruong & menu cam ung Zalith Launcher 2.",
                cardW - PAD_X * 2
        );
        context.drawText(this.textRenderer, Text.literal(sub2), titleX, cardY + 37, COL_TEXT_SUB, false);

        // Đường kẻ phân tách header
        context.fill(cardX + PAD_X, cardY + 51, cardX + cardW - PAD_X, cardY + 52, COL_DIVIDER);

        // Ẩn TextFieldWidget trước khi duyệt để chỉ hiện những ô nằm gọn trong khung cuộn
        if (supplyHomeField != null) supplyHomeField.visible = false;
        if (supplyTempField != null) supplyTempField.visible = false;

        // 3. Nội dung cuộn được cắt gọn bằng scissor
        context.enableScissor(cardX + 2, bodyTop, cardX + cardW - 2, bodyBottom);

        int labelLeft = cardX + PAD_X;
        int contentRight = cardX + cardW - PAD_X - 6;
        int controlX = cardX + 142;
        int controlW = contentRight - controlX;

        int y = bodyTop + 4 - scrollOffset;
        for (Row r : rows) {
            int h = (r.type == RowType.SECTION ? SECTION_H + 2 : ROW_H);
            r.rowY = y;

            if (y + h >= bodyTop && y <= bodyBottom) {
                boolean hovered = activeDropdown == null && inside(mx, my, cardX + 4, y, cardW - 12, h);
                if (hovered && r.type != RowType.SECTION && r.type != RowType.ACTION_PAIR) {
                    context.fill(cardX + 4, y, cardX + cardW - 8, y + h, COL_HOVER_ROW);
                }

                switch (r.type) {
                    case SECTION -> renderSection(context, r, labelLeft, y);
                    case TOGGLE -> renderToggleRow(context, r, labelLeft, contentRight, y);
                    case SLIDER -> renderSliderRow(context, r, labelLeft, controlX, contentRight, y);
                    case DROPDOWN -> renderDropdownRow(context, r, labelLeft, controlX, controlW, y);
                    case BLOCK_CHIP -> renderBlockChipRow(context, r, labelLeft, controlX, controlW, y);
                    case TEXT_INPUT -> renderTextInputRow(context, r, labelLeft, controlX, controlW, y, mouseX, mouseY, delta);
                    case ACTION_PAIR -> renderActionPairRow(context, r, labelLeft, contentRight, y, mx, my);
                }
            }
            y += h;
        }

        context.disableScissor();

        // 4. Thanh cuộn dọc mảnh bên phải
        int bodyH = Math.max(1, bodyBottom - bodyTop);
        if (contentHeight > bodyH) {
            int barX = cardX + cardW - 6;
            int barW = 3;
            fillRoundedRect(context, barX, bodyTop + 2, barW, bodyH - 4, 1, COL_SCROLL_TRACK);
            int thumbH = Math.max(18, (int) ((bodyH - 4) * (bodyH / (float) contentHeight)));
            int maxScroll = Math.max(1, contentHeight - bodyH);
            int thumbY = bodyTop + 2 + (int) ((bodyH - 4 - thumbH) * (scrollOffset / (float) maxScroll));
            fillRoundedRect(context, barX, thumbY, barW, thumbH, 1, COL_SCROLL_THUMB);
        }

        // 5. Vẽ popup dropdown nổi trên cùng
        if (activeDropdown != null) {
            renderActiveDropdown(context, mx, my);
        }
    }

    private void renderSection(DrawContext ctx, Row r, int x, int y) {
        boolean open = switch (r.sectionKey) {
            case "movement" -> movementOpen;
            case "supply" -> supplyOpen;
            default -> schematicOpen;
        };
        String arrow = open ? "⌄" : "›";
        ctx.drawText(this.textRenderer, Text.literal(arrow), x, y + 6, COL_BLUE_DARK, false);
        int textX = x + 10;
        ctx.drawText(this.textRenderer, Text.literal(r.label), textX, y + 6, COL_BLUE_DARK, false);
        int lw = this.textRenderer.getWidth(r.label);
        ctx.fill(textX, y + 16, textX + lw, y + 17, COL_BLUE);
    }

    private void renderLabel(DrawContext ctx, Row r, int labelLeft, int maxW, int y) {
        int textX = labelLeft;
        if (r.blueDot) {
            fillCircle(ctx, labelLeft + 2, y + ROW_H / 2, 2, COL_BLUE_DARK);
            textX += 8;
        }
        String trimmed = trimLabel(r.label, maxW - (textX - labelLeft));
        int color = r.mutedLabel ? COL_TEXT_SUB : COL_TEXT_DARK;
        ctx.drawText(this.textRenderer, Text.literal(trimmed), textX, y + (ROW_H - 8) / 2, color, false);
    }

    private void renderToggleRow(DrawContext ctx, Row r, int labelLeft, int contentRight, int y) {
        renderLabel(ctx, r, labelLeft, contentRight - labelLeft - 34, y);
        drawToggleSwitch(ctx, contentRight - 26, y + (ROW_H - 13) / 2, 26, 13, r.getBool.get());
    }

    private void renderSliderRow(DrawContext ctx, Row r, int labelLeft, int controlX, int contentRight, int y) {
        renderLabel(ctx, r, labelLeft, controlX - labelLeft - 6, y);

        int boxW = 38;
        int boxH = 16;
        int boxX = contentRight - boxW;
        int boxY = y + (ROW_H - boxH) / 2;

        int sX = controlX;
        int sW = Math.max(30, boxX - sX - 6);
        int sH = 5;
        int sY = y + (ROW_H - sH) / 2;

        int val = r.getInt.getAsInt();
        float frac = (r.max == r.min) ? 0f : MathHelper.clamp((val - r.min) / (float) (r.max - r.min), 0f, 1f);
        int fillW = Math.round(frac * sW);

        // Nền thanh trượt & phần xanh đã kéo
        drawRoundedBox(ctx, sX, sY, sW, sH, 2, COL_TRACK_OFF, COL_BORDER);
        if (fillW > 2) {
            fillRoundedRect(ctx, sX + 1, sY + 1, Math.min(sW - 2, fillW), sH - 2, 1, COL_BLUE);
        }
        // Núm tròn trắng viền tối
        int knobX = sX + MathHelper.clamp(fillW, 4, sW - 4);
        int knobY = sY + sH / 2;
        fillCircle(ctx, knobX, knobY, 5, COL_BORDER);
        fillCircle(ctx, knobX, knobY, 4, COL_WHITE);

        // Ô số bo tròn bên phải
        drawRoundedBox(ctx, boxX, boxY, boxW, boxH, 5, COL_WHITE, COL_BORDER);
        String text = (r.formatValue != null) ? r.formatValue.get() : String.valueOf(val);
        ctx.drawText(this.textRenderer, Text.literal(text), boxX + 6, boxY + 4, COL_TEXT_DARK, false);
    }

    private void renderDropdownRow(DrawContext ctx, Row r, int labelLeft, int controlX, int controlW, int y) {
        renderLabel(ctx, r, labelLeft, controlX - labelLeft - 6, y);

        int bx = controlX;
        int by = y + 3;
        int bh = ROW_H - 6;
        drawRoundedBox(ctx, bx, by, controlW, bh, 5, COL_WHITE, COL_BORDER);

        String val = trimLabel(r.getSelected.get(), controlW - 18);
        ctx.drawText(this.textRenderer, Text.literal(val), bx + 6, by + 4, COL_TEXT_DARK, false);
        ctx.drawText(this.textRenderer, Text.literal("⌄"), bx + controlW - 11, by + 3, COL_TEXT_DARK, false);
    }

    private void renderBlockChipRow(DrawContext ctx, Row r, int labelLeft, int controlX, int controlW, int y) {
        renderLabel(ctx, r, labelLeft, controlX - labelLeft - 6, y);

        int bx = controlX;
        int by = y + 2;
        int bh = ROW_H - 4;
        drawRoundedBox(ctx, bx, by, controlW, bh, 6, COL_WHITE, COL_BORDER);

        Block block = r.getBlock.get();
        ctx.drawItem(new ItemStack(block), bx + 4, by + 1);
        String name = trimLabel(r.getBlockName.get(), controlW - 28);
        ctx.drawText(this.textRenderer, Text.literal(name), bx + 23, by + 5, COL_TEXT_DARK, false);
    }

    private void renderTextInputRow(DrawContext ctx, Row r, int labelLeft, int controlX, int controlW, int y,
                                    int mouseX, int mouseY, float delta) {
        renderLabel(ctx, r, labelLeft, controlX - labelLeft - 6, y);

        int bx = controlX;
        int by = y + 2;
        int bh = ROW_H - 4;
        boolean focused = (r.field != null && r.field.isFocused());
        drawRoundedBox(ctx, bx, by, controlW, bh, 6, COL_WHITE, focused ? COL_BLUE_DARK : COL_BORDER);

        if (r.field != null && by >= bodyTop && by + bh <= bodyBottom) {
            r.field.setX(bx + 6);
            r.field.setY(by + 5);
            r.field.setWidth(controlW - 12);
            r.field.visible = true;
            r.field.render(ctx, mouseX, mouseY, delta);
        }
    }

    private void renderActionPairRow(DrawContext ctx, Row r, int labelLeft, int contentRight, int y, double mx, double my) {
        int gap = 6;
        int bw = (contentRight - labelLeft - gap) / 2;
        int by = y + 2;
        int bh = ROW_H - 4;

        boolean hLeft = activeDropdown == null && inside(mx, my, labelLeft, by, bw, bh);
        boolean hRight = activeDropdown == null && inside(mx, my, labelLeft + bw + gap, by, bw, bh);

        drawRoundedBox(ctx, labelLeft, by, bw, bh, 5, hLeft ? 0xFFEAF2FF : COL_WHITE, hLeft ? COL_BLUE_DARK : COL_BORDER);
        String lt = trimLabel(r.leftBtnText, bw - 8);
        int lw = this.textRenderer.getWidth(lt);
        ctx.drawText(this.textRenderer, Text.literal(lt), labelLeft + (bw - lw) / 2, by + 5, COL_TEXT_DARK, false);

        int rx = labelLeft + bw + gap;
        drawRoundedBox(ctx, rx, by, bw, bh, 5, hRight ? 0xFFEAF2FF : COL_WHITE, hRight ? COL_BLUE_DARK : COL_BORDER);
        String rt = trimLabel(r.rightBtnText, bw - 8);
        int rw = this.textRenderer.getWidth(rt);
        ctx.drawText(this.textRenderer, Text.literal(rt), rx + (bw - rw) / 2, by + 5, COL_TEXT_DARK, false);
    }

    private void renderActiveDropdown(DrawContext ctx, double mx, double my) {
        int optH = 18;
        int totalH = activeDropdown.options.length * optH + 2;
        drawRoundedBox(ctx, activeDropdown.x, activeDropdown.y, activeDropdown.w, totalH, 5, COL_WHITE, COL_BORDER);

        String current = activeDropdown.source.getSelected.get();
        for (int i = 0; i < activeDropdown.options.length; i++) {
            int oy = activeDropdown.y + 1 + i * optH;
            String opt = activeDropdown.options[i];
            boolean hov = inside(mx, my, activeDropdown.x + 1, oy, activeDropdown.w - 2, optH);
            if (hov) {
                ctx.fill(activeDropdown.x + 1, oy, activeDropdown.x + activeDropdown.w - 1, oy + optH, 0xFFEAF2FF);
            }
            int color = opt.equals(current) ? COL_BLUE_DARK : COL_TEXT_DARK;
            String trimmed = trimLabel(opt, activeDropdown.w - 10);
            ctx.drawText(this.textRenderer, Text.literal(trimmed), activeDropdown.x + 6, oy + 5, color, false);
        }
    }

    // --- Tiện ích vẽ hình học bo tròn ---
    private void drawToggleSwitch(DrawContext ctx, int x, int y, int w, int h, boolean on) {
        int r = h / 2;
        drawRoundedBox(ctx, x, y, w, h, r, on ? COL_BLUE : COL_TRACK_OFF, COL_BORDER);
        int knobR = Math.max(3, r - 2);
        int cx = on ? (x + w - r) : (x + r);
        int cy = y + r;
        fillCircle(ctx, cx, cy, knobR + 1, COL_BORDER);
        fillCircle(ctx, cx, cy, knobR, COL_WHITE);
    }

    private void drawRoundedBox(DrawContext ctx, int x, int y, int w, int h, int r, int bgColor, int borderColor) {
        fillRoundedRect(ctx, x, y, w, h, r, borderColor);
        fillRoundedRect(ctx, x + 1, y + 1, w - 2, h - 2, Math.max(0, r - 1), bgColor);
    }

    private void fillRoundedRect(DrawContext ctx, int x, int y, int w, int h, int r, int color) {
        if (w <= 0 || h <= 0) return;
        int rad = Math.min(r, Math.min(w / 2, h / 2));
        ctx.fill(x, y + rad, x + w, y + h - rad, color);
        for (int i = 0; i < rad; i++) {
            double dy = rad - i - 0.5;
            int inset = rad - (int) Math.round(Math.sqrt(Math.max(0, rad * rad - dy * dy)));
            ctx.fill(x + inset, y + i, x + w - inset, y + i + 1, color);
            ctx.fill(x + inset, y + h - 1 - i, x + w - inset, y + h - i, color);
        }
    }

    private void fillCircle(DrawContext ctx, int cx, int cy, int r, int color) {
        for (int dy = -r; dy <= r; dy++) {
            int dx = (int) Math.round(Math.sqrt(Math.max(0, r * r - dy * dy)));
            ctx.fill(cx - dx, cy + dy, cx + dx + 1, cy + dy + 1, color);
        }
    }

    private String trimLabel(String text, int maxWidth) {
        if (text == null) return "";
        if (this.textRenderer.getWidth(text) <= maxWidth) return text;
        String dots = "...";
        int dw = this.textRenderer.getWidth(dots);
        return this.textRenderer.trimToWidth(text, Math.max(4, maxWidth - dw)) + dots;
    }

    private double getScaledMouseX() {
        MinecraftClient mc = this.client;
        if (mc == null || mc.getWindow() == null) return -1;
        Window win = mc.getWindow();
        return mc.mouse.getX() * (double) win.getScaledWidth() / Math.max(1, win.getWidth());
    }

    private double getScaledMouseY() {
        MinecraftClient mc = this.client;
        if (mc == null || mc.getWindow() == null) return -1;
        Window win = mc.getWindow();
        return mc.mouse.getY() * (double) win.getScaledHeight() / Math.max(1, win.getHeight());
    }

    private boolean inside(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx <= x + w && my >= y && my <= y + h;
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}

                            
