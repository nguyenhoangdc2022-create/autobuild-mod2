package com.example.autobuild;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.screen.GenericContainerScreenHandler;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.util.*;

public class BuildEngine {
    public enum State {
        IDLE,
        BUILDING,
        PAUSED,
        CLEANING_GLASS,
        OPENING_CHEST,
        LOOTING_CHEST
    }

    private static final int MAX_SCAFFOLD_DEPTH = 4;

    public final BuildConfig config = new BuildConfig();
    private State state = State.IDLE;

    private final List<LitematicReader.BuildTask> loadedSchematic = new ArrayList<>();
    private final Map<BlockPos, BlockState> pendingTargets = new LinkedHashMap<>();
    private final Map<BlockPos, Integer> retryCounts = new HashMap<>();
    private final Deque<BlockPos> tempGlassStack = new ArrayDeque<>();
    private final Set<BlockPos> tempGlassSet = new HashSet<>();

    private int cooldownTicks = 0;

    // Trạng thái chờ xác nhận rollback sau khi đặt/phá
    private BlockPos verifyPos = null;
    private Block verifyExpectedBlock = null;
    private boolean verifyExpectAir = false;
    private int verifyTimer = 0;

    // Trạng thái lấy đồ trong rương
    private Block neededRestockBlock = null;
    private int chestWaitTicks = 0;
    private BlockPos currentBreakPos = null;

    public State getState() {
        return state;
    }

    public int getRemainingCount() {
        return pendingTargets.size();
    }

    public int getTempGlassCount() {
        return tempGlassSet.size();
    }

    public void setSchematic(List<LitematicReader.BuildTask> tasks, String name) {
        loadedSchematic.clear();
        loadedSchematic.addAll(tasks);
        config.activeSchematicName = name;
    }

    public boolean hasSchematic() {
        return !loadedSchematic.isEmpty();
    }

    public void setOriginAtPlayer(MinecraftClient client) {
        if (client.player == null) return;
        config.origin = client.player.getBlockPos();
        sendMsg(client, "§a[AutoBuild] Đã đặt gốc tại: §f" + formatPos(config.origin));
    }

    public void start(MinecraftClient client) {
        if (client.player == null) return;
        if (state == State.PAUSED && !pendingTargets.isEmpty()) {
            state = State.BUILDING;
            sendMsg(client, "§a[AutoBuild] Tiếp tục xây (" + pendingTargets.size() + " khối còn lại).");
            return;
        }
        if (loadedSchematic.isEmpty()) {
            sendMsg(client, "§c[AutoBuild] Chưa có bản vẽ! Hãy dùng /autobuild load hoặc preset.");
            return;
        }
        if (config.origin == null) {
            config.origin = client.player.getBlockPos();
        }

        pendingTargets.clear();
        retryCounts.clear();
        resetVerify();

        List<LitematicReader.BuildTask> sorted = new ArrayList<>(loadedSchematic);
        // Sắp xếp thứ tự xây theo Target Mode trong menu
        if ("Nearest first".equals(config.targetMode)) {
            BlockPos p = client.player.getBlockPos();
            sorted.sort(Comparator.comparingDouble(t -> config.origin.add(t.offset()).getSquaredDistance(p)));
        } else {
            sorted.sort(Comparator
                    .comparingInt((LitematicReader.BuildTask t) -> t.offset().getY())
                    .thenComparingDouble(t -> t.offset().getSquaredDistance(0, t.offset().getY(), 0)));
        }

        for (LitematicReader.BuildTask task : sorted) {
            BlockPos worldPos = config.origin.add(task.offset());
            pendingTargets.put(worldPos, task.state());
        }

        state = State.BUILDING;
        sendMsg(client, "§a[AutoBuild] Bắt đầu xây §e" + config.activeSchematicName + " §a(" + pendingTargets.size() + " khối).");
    }

    public void pause(MinecraftClient client) {
        if (state == State.BUILDING || state == State.OPENING_CHEST || state == State.LOOTING_CHEST) {
            state = State.PAUSED;
            sendMsg(client, "§e[AutoBuild] Đã tạm dừng.");
        }
    }

    public void stop(MinecraftClient client) {
        state = State.IDLE;
        pendingTargets.clear();
        retryCounts.clear();
        resetVerify();
        currentBreakPos = null;
        neededRestockBlock = null;
        sendMsg(client, "§c[AutoBuild] Đã dừng và xóa hàng đợi.");
    }

    public void triggerGlassCleanup(MinecraftClient client) {
        if (tempGlassSet.isEmpty()) {
            sendMsg(client, "§e[AutoBuild] Không còn khối giàn giáo tạm nào để phá.");
            return;
        }
        state = State.CLEANING_GLASS;
        currentBreakPos = null;
        resetVerify();
        sendMsg(client, "§b[AutoBuild] Bắt đầu dọn §f" + tempGlassSet.size() + " §bkhối giàn giáo tạm...");
    }

    public void tick(MinecraftClient client) {
        if (client.player == null || client.world == null || client.interactionManager == null) return;
        if (state == State.IDLE || state == State.PAUSED) return;

        // Xử lý chờ xác nhận server chống rollback
        if (verifyPos != null) {
            verifyTimer--;
            if (verifyTimer <= 0) {
                Block actual = client.world.getBlockState(verifyPos).getBlock();
                boolean ok = verifyExpectAir ? client.world.getBlockState(verifyPos).isAir() : actual == verifyExpectedBlock;

                if (ok) {
                    if (!verifyExpectAir) {
                        if (!tempGlassSet.contains(verifyPos)) {
                            pendingTargets.remove(verifyPos);
                            retryCounts.remove(verifyPos);
                        }
                    } else {
                        tempGlassSet.remove(verifyPos);
                    }
                } else {
                    if (verifyExpectAir) {
                        // Khối tạm chưa vỡ -> đẩy lại vào đỉnh stack để phá lại
                        tempGlassStack.push(verifyPos);
                    } else if (tempGlassSet.contains(verifyPos)) {
                        tempGlassSet.remove(verifyPos);
                        tempGlassStack.remove(verifyPos);
                    } else {
                        int tries = retryCounts.getOrDefault(verifyPos, 0) + 1;
                        if (tries >= config.maxRetries) {
                            retryCounts.remove(verifyPos);
                            if (config.parkBadTiles) {
                                pendingTargets.remove(verifyPos);
                                sendMsg(client, "§c[AutoBuild] Bỏ qua ô lỗi " + formatPos(verifyPos) + " sau " + tries + " lần thử.");
                            }
                        } else {
                            retryCounts.put(verifyPos, tries);
                        }
                    }
                }
                resetVerify();
            }
            return;
        }

        if (cooldownTicks > 0) {
            cooldownTicks--;
            return;
        }

        switch (state) {
            case BUILDING -> tickBuilding(client);
            case CLEANING_GLASS -> tickCleaningGlass(client);
            case OPENING_CHEST -> tickOpeningChest(client);
            case LOOTING_CHEST -> tickLootingChest(client);
            default -> {}
        }
    }

    private void tickBuilding(MinecraftClient client) {
        if (pendingTargets.isEmpty()) {
            if (config.autoCleanGlass && !tempGlassSet.isEmpty()) {
                triggerGlassCleanup(client);
            } else {
                state = State.IDLE;
                sendMsg(client, "§a[AutoBuild] Đã hoàn thành toàn bộ bản vẽ!");
            }
            return;
        }

        // Lọc bỏ các ô đã có sẵn đúng khối
        Iterator> it = pendingTargets.entrySet().iterator();
        int lowestY = Integer.MAX_VALUE;
        while (it.hasNext()) {
            Map.Entry<BlockPos, BlockState> entry = it.next();
            BlockPos pos = entry.getKey();
            if (!client.world.isChunkLoaded(pos)) continue;

            Block actual = client.world.getBlockState(pos).getBlock();
            if (actual == entry.getValue().getBlock()) {
                it.remove();
                retryCounts.remove(pos);
                continue;
            }
            if (pos.getY() < lowestY) {
                lowestY = pos.getY();
            }
        }

        if (pendingTargets.isEmpty()) return;
        if (lowestY == Integer.MAX_VALUE) return;

        // Ưu tiên tìm ô trong lớp Y thấp nhất (hoặc gần nhất nếu chọn Nearest first)
        BlockPos chosenPos = null;
        BlockState chosenState = null;
        BlockHitResult chosenHit = null;
        double bestDist = Double.MAX_VALUE;
        BlockPos fallbackForScaffold = null;
        double fallbackDist = Double.MAX_VALUE;
        Vec3d eye = client.player.getEyePos();
        boolean nearestMode = "Nearest first".equals(config.targetMode);

        for (Map.Entry<BlockPos, BlockState> entry : pendingTargets.entrySet()) {
            BlockPos pos = entry.getKey();
            if (!nearestMode && pos.getY() != lowestY) continue;
            if (!client.world.getBlockState(pos).isReplaceable()) continue;
            if (intersectsPlayer(client, pos)) continue;

            double dist = eye.distanceTo(Vec3d.ofCenter(pos));
            if (dist < fallbackDist) {
                fallbackDist = dist;
                fallbackForScaffold = pos;
            }

            BlockHitResult hit = findPlaceHitResult(client, pos);
            if (hit != null && dist < bestDist) {
                bestDist = dist;
                chosenPos = pos;
                chosenState = entry.getValue();
                chosenHit = hit;
            }
        }

        // Đặt khối chính nếu có mặt đỡ
        if (chosenPos != null && chosenHit != null) {
            Block targetBlock = chosenState.getBlock();
            if (!InventoryHelper.selectBlock(client, targetBlock)) {
                handleMissingBlock(client, targetBlock);
                return;
            }
            placeAt(client, chosenPos, targetBlock, chosenHit);
            return;
        }

        // Không có mặt đỡ -> bắc cầu bằng khối giàn giáo đã chọn (Scaffold Blocks)
        if (config.useGlassScaffold && fallbackForScaffold != null) {
            Block scaffoldBlock = config.getScaffoldBlock();
            if (!InventoryHelper.selectBlock(client, scaffoldBlock)) {
                if (config.autoChestRestock) {
                    handleMissingBlock(client, scaffoldBlock);
                } else {
                    pause(client);
                    sendMsg(client, "§e[AutoBuild] Hết " + config.getScaffoldBlockName() + " để bắc cầu giàn giáo!");
                }
                return;
            }

            ScaffoldStep step = findGlassScaffoldStep(client, fallbackForScaffold);
            if (step != null) {
                tempGlassSet.add(step.pos);
                tempGlassStack.push(step.pos);
                placeAt(client, step.pos, scaffoldBlock, step.hit);
                return;
            }
        }

        cooldownTicks = config.placeDelayTicks;
    }

    private void tickCleaningGlass(MinecraftClient client) {
        Block scaffoldBlock = config.getScaffoldBlock();

        if (currentBreakPos != null) {
            BlockState st = client.world.getBlockState(currentBreakPos);
            if (st.isAir() || st.getBlock() != scaffoldBlock) {
                tempGlassSet.remove(currentBreakPos);
                currentBreakPos = null;
                cooldownTicks = config.breakDelayTicks;
                return;
            }

            double dist = client.player.getEyePos().distanceTo(Vec3d.ofCenter(currentBreakPos));
            if (dist > config.maxReach) {
                tempGlassStack.addLast(currentBreakPos);
                currentBreakPos = null;
                cooldownTicks = 4;
                return;
            }

            InventoryHelper.selectBestTool(client, st);
            if (config.autoRotate) {
                lookAt(client, Vec3d.ofCenter(currentBreakPos));
            }
            client.interactionManager.updateBlockBreakingProgress(currentBreakPos, Direction.UP);
            client.player.swingHand(Hand.MAIN_HAND);

            if (client.world.getBlockState(currentBreakPos).isAir()) {
                verifyPos = currentBreakPos;
                verifyExpectAir = true;
                verifyTimer = config.verifyDelayTicks;
                currentBreakPos = null;
            }
            return;
        }

        while (!tempGlassStack.isEmpty()) {
            BlockPos pos = tempGlassStack.pop();
            if (!tempGlassSet.contains(pos)) continue;
            if (!client.world.isChunkLoaded(pos)) {
                tempGlassStack.addLast(pos);
                cooldownTicks = 5;
                return;
            }

            BlockState st = client.world.getBlockState(pos);
            if (st.getBlock() != scaffoldBlock) {
                tempGlassSet.remove(pos);
                continue;
            }

            currentBreakPos = pos;
            return;
        }

        state = State.IDLE;
        tempGlassSet.clear();
        sendMsg(client, "§a[AutoBuild] Đã dọn sạch toàn bộ giàn giáo tạm!");
    }

    private void handleMissingBlock(MinecraftClient client, Block block) {
        if (!config.autoChestRestock) {
            pause(client);
            sendMsg(client, "§e[AutoBuild] Đã hết khối: §f" + block.getName().getString());
            return;
        }

        BlockPos chestPos = findNearestContainer(client);
        if (chestPos == null) {
            pause(client);
            sendMsg(client, "§c[AutoBuild] Hết " + block.getName().getString() + " và không thấy rương trong bán kính " + config.chestSearchRadius + " block.");
            return;
        }

        neededRestockBlock = block;
        Vec3d hitPos = Vec3d.ofCenter(chestPos);
        if (config.autoRotate) lookAt(client, hitPos);

        BlockHitResult hit = new BlockHitResult(hitPos, Direction.UP, chestPos, false);
        client.interactionManager.interactBlock(client.player, Hand.MAIN_HAND, hit);
        state = State.OPENING_CHEST;
        chestWaitTicks = 20;
        cooldownTicks = 3;
    }

    private void tickOpeningChest(MinecraftClient client) {
        if (client.player.currentScreenHandler instanceof GenericContainerScreenHandler) {
            state = State.LOOTING_CHEST;
            cooldownTicks = 3;
            return;
        }
        chestWaitTicks--;
        if (chestWaitTicks <= 0) {
            state = State.PAUSED;
            sendMsg(client, "§c[AutoBuild] Không mở được rương (kiểm tra quyền / khoảng cách).");
        }
    }

    private void tickLootingChest(MinecraftClient client) {
        if (!(client.player.currentScreenHandler instanceof GenericContainerScreenHandler handler) || neededRestockBlock == null) {
            state = State.BUILDING;
            return;
        }

        // Giới hạn số stack lấy từ rương theo Supply Bucket Limit
        if (InventoryHelper.countBlock(client, neededRestockBlock) >= config.supplyBucketLimit * 64) {
            client.player.closeHandledScreen();
            state = State.BUILDING;
            cooldownTicks = 4;
            sendMsg(client, "§a[AutoBuild] Đã lấy đủ giới hạn " + neededRestockBlock.getName().getString() + ".");
            neededRestockBlock = null;
            return;
        }

        Item neededItem = neededRestockBlock.asItem();
        if (!InventoryHelper.hasInventorySpaceFor(client, neededItem)) {
            client.player.closeHandledScreen();
            state = State.BUILDING;
            cooldownTicks = 4;
            return;
        }

        int containerSlots = handler.getRows() * 9;
        for (int i = 0; i < containerSlots; i++) {
            ItemStack stack = handler.getSlot(i).getStack();
            if (!stack.isEmpty() && stack.getItem() == neededItem) {
                client.interactionManager.clickSlot(handler.syncId, i, 0, SlotActionType.QUICK_MOVE, client.player);
                cooldownTicks = Math.max(2, config.placeDelayTicks);
                return; // chỉ chuyển 1 ô mỗi nhịp tránh bị server kick
            }
        }

        client.player.closeHandledScreen();
        if (InventoryHelper.countBlock(client, neededRestockBlock) > 0) {
            state = State.BUILDING;
            cooldownTicks = 4;
            sendMsg(client, "§a[AutoBuild] Đã lấy thêm " + neededRestockBlock.getName().getString() + " từ rương.");
        } else {
            state = State.PAUSED;
            sendMsg(client, "§e[AutoBuild] Rương gần nhất không còn " + neededRestockBlock.getName().getString() + ".");
        }
        neededRestockBlock = null;
    }

    private void placeAt(MinecraftClient client, BlockPos targetPos, Block expectedBlock, BlockHitResult hit) {
        if (config.autoRotate) {
            lookAt(client, hit.getPos());
        }
        client.interactionManager.interactBlock(client.player, Hand.MAIN_HAND, hit);
        client.player.swingHand(Hand.MAIN_HAND);

        verifyPos = targetPos;
        verifyExpectedBlock = expectedBlock;
        verifyExpectAir = false;
        verifyTimer = config.verifyDelayTicks;
        cooldownTicks = config.placeDelayTicks;
    }

    private record ScaffoldStep(BlockPos pos, BlockHitResult hit) {}

    private ScaffoldStep findGlassScaffoldStep(MinecraftClient client, BlockPos goal) {
        Queue<BlockPos> queue = new ArrayDeque<>();
        Map<BlockPos, Integer> depths = new HashMap<>();
        queue.add(goal);
        depths.put(goal, 0);

        while (!queue.isEmpty()) {
            BlockPos current = queue.poll();
            int depth = depths.get(current);
            if (depth >= MAX_SCAFFOLD_DEPTH) continue;

            for (Direction dir : Direction.values()) {
                BlockPos next = current.offset(dir);
                if (depths.containsKey(next)) continue;
                if (pendingTargets.containsKey(next)) continue; // không đặt khối tạm đè ô bản vẽ
                if (!client.world.isChunkLoaded(next)) continue;
                if (!client.world.getBlockState(next).isReplaceable()) continue;
                if (intersectsPlayer(client, next)) continue;

                BlockHitResult hit = findPlaceHitResult(client, next);
                if (hit != null) {
                    return new ScaffoldStep(next, hit);
                }

                depths.put(next, depth + 1);
                queue.add(next);
            }
        }
        return null;
    }

    private BlockHitResult findPlaceHitResult(MinecraftClient client, BlockPos targetPos) {
        Vec3d eye = client.player.getEyePos();
        for (Direction dir : Direction.values()) {
            BlockPos neighborPos = targetPos.offset(dir);
            BlockState neighborState = client.world.getBlockState(neighborPos);
            if (neighborState.isAir() || neighborState.isReplaceable()) continue;
            // Tránh click nhầm vào rương/lò/bàn chế tạo khi đặt cạnh
            if (neighborState.createScreenHandlerFactory(client.world, neighborPos) != null) continue;

            Direction face = dir.getOpposite();
            Vec3d hitPos = Vec3d.ofCenter(neighborPos).add(Vec3d.of(face.getVector()).multiply(0.5));
            if (eye.distanceTo(hitPos) <= config.maxReach) {
                return new BlockHitResult(hitPos, face, neighborPos, false);
            }
        }
        return null;
    }
 
    private BlockPos findNearestContainer(MinecraftClient client) {
        BlockPos origin = client.player.getBlockPos();
        int r = config.chestSearchRadius;
        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;
        Vec3d eye = client.player.getEyePos();

        for (int dx = -r; dx <= r; dx++) {
            for (int dy = -2; dy <= 2; dy++) {
                for (int dz = -r; dz <= r; dz++) {
                    BlockPos p = origin.add(dx, dy, dz);
                    Block b = client.world.getBlockState(p).getBlock();
                    if (b == Blocks.CHEST || b == Blocks.TRAPPED_CHEST || b == Blocks.BARREL) {
                        double d = eye.distanceTo(Vec3d.ofCenter(p));
                        if (d <= config.maxReach && d < bestDist) {
                            bestDist = d;
                            best = p;
                        }
                    }
                }
            }
        }
        return best;
    }

    private boolean intersectsPlayer(MinecraftClient client, BlockPos pos) {
        Box blockBox = new Box(pos);
        return client.player.getBoundingBox().intersects(blockBox);
    }

    private void lookAt(MinecraftClient client, Vec3d target) {
        Vec3d eye = client.player.getEyePos();
        double dx = target.x - eye.x;
        double dy = target.y - eye.y;
        double dz = target.z - eye.z;
        double hDist = Math.sqrt(dx * dx + dz * dz);

        float yaw = (float) Math.toDegrees(Math.atan2(dz, dx)) - 90.0f;
        float pitch = (float) -Math.toDegrees(Math.atan2(dy, hDist));
        client.player.setYaw(MathHelper.wrapDegrees(yaw));
        client.player.setPitch(MathHelper.clamp(pitch, -90.0f, 90.0f));
    }

    private void resetVerify() {
        verifyPos = null;
        verifyExpectedBlock = null;
        verifyExpectAir = false;
        verifyTimer = 0;
    }

    private String formatPos(BlockPos p) {
        return p.getX() + ", " + p.getY() + ", " + p.getZ();
    }

    public static void sendMsg(MinecraftClient client, String msg) {
        if (client.player != null) {
            client.player.sendMessage(Text.literal(msg), false);
        }
    }
}

