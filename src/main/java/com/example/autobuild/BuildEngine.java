package com.example.autobuild;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.*;

public class BuildEngine {
    public enum State {
        IDLE, BUILDING, PAUSED, CLEANING_GLASS, OPENING_CHEST, LOOTING_CHEST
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
    private BlockPos verifyPos = null;
    private Block verifyExpectedBlock = null;
    private boolean verifyExpectAir = false;
    private int verifyTimer = 0;

    private Block neededRestockBlock = null;
    private int chestWaitTicks = 0;
    private BlockPos currentBreakPos = null;

    public State getState() { return state; }
    public int getRemainingCount() { return pendingTargets.size(); }
    public int getTempGlassCount() { return tempGlassSet.size(); }
    public boolean hasSchematic() { return !loadedSchematic.isEmpty(); }

    public void setSchematic(List<LitematicReader.BuildTask> tasks, String name) {
        loadedSchematic.clear();
        loadedSchematic.addAll(tasks);
        config.activeSchematicName = name;
    }

    public void setOriginAtPlayer(Minecraft client) {
        if (client.player == null) return;
        config.origin = client.player.blockPosition();
        sendMsg(client, "§a[AutoBuild] Đã đặt gốc tại: §f" + formatPos(config.origin));
    }

    public void start(Minecraft client) {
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
            config.origin = client.player.blockPosition();
        }

        pendingTargets.clear();
        retryCounts.clear();
        resetVerify();

        List<LitematicReader.BuildTask> sorted = new ArrayList<>(loadedSchematic);
        if ("Nearest first".equals(config.targetMode)) {
            BlockPos p = client.player.blockPosition();
            sorted.sort(Comparator.comparingDouble(t -> config.origin.offset(t.offset()).distSqr(p)));
        } else {
            sorted.sort(Comparator
                    .comparingInt((LitematicReader.BuildTask t) -> t.offset().getY())
                    .thenComparingDouble(t -> (double) t.offset().getX() * t.offset().getX()
                            + (double) t.offset().getZ() * t.offset().getZ()));
        }

        for (LitematicReader.BuildTask task : sorted) {
            pendingTargets.put(config.origin.offset(task.offset()), task.state());
        }

        state = State.BUILDING;
        sendMsg(client, "§a[AutoBuild] Bắt đầu xây §e" + config.activeSchematicName + " §a(" + pendingTargets.size() + " khối).");
    }

    public void pause(Minecraft client) {
        if (state == State.BUILDING || state == State.OPENING_CHEST || state == State.LOOTING_CHEST) {
            state = State.PAUSED;
            sendMsg(client, "§e[AutoBuild] Đã tạm dừng.");
        }
    }

    public void stop(Minecraft client) {
        state = State.IDLE;
        pendingTargets.clear();
        retryCounts.clear();
        resetVerify();
        currentBreakPos = null;
        neededRestockBlock = null;
        sendMsg(client, "§c[AutoBuild] Đã dừng và xóa hàng đợi.");
    }

    public void triggerGlassCleanup(Minecraft client) {
        if (tempGlassSet.isEmpty()) {
            sendMsg(client, "§e[AutoBuild] Không còn khối giàn giáo tạm nào để phá.");
            return;
        }
        state = State.CLEANING_GLASS;
        currentBreakPos = null;
        resetVerify();
        sendMsg(client, "§b[AutoBuild] Bắt đầu dọn §f" + tempGlassSet.size() + " §bkhối giàn giáo tạm...");
    }

    public void tick(Minecraft client) {
        if (client.player == null || client.level == null || client.gameMode == null) return;
        if (state == State.IDLE || state == State.PAUSED) return;

        if (verifyPos != null) {
            verifyTimer--;
            if (verifyTimer <= 0) {
                BlockState st = client.level.getBlockState(verifyPos);
                boolean ok = verifyExpectAir ? st.isAir() : st.getBlock() == verifyExpectedBlock;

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

    private void tickBuilding(Minecraft client) {
        if (pendingTargets.isEmpty()) {
            if (config.autoCleanGlass && !tempGlassSet.isEmpty()) {
                triggerGlassCleanup(client);
            } else {
                state = State.IDLE;
                sendMsg(client, "§a[AutoBuild] Đã hoàn thành toàn bộ bản vẽ!");
            }
            return;
        }

        Iterator> it = pendingTargets.entrySet().iterator();
        int lowestY = Integer.MAX_VALUE;
        while (it.hasNext()) {
            Map.Entry<BlockPos, BlockState> entry = it.next();
            BlockPos pos = entry.getKey();
            if (!client.level.isLoaded(pos)) continue;

            if (client.level.getBlockState(pos).getBlock() == entry.getValue().getBlock()) {
                it.remove();
                retryCounts.remove(pos);
                continue;
            }
            if (pos.getY() < lowestY) lowestY = pos.getY();
        }

        if (pendingTargets.isEmpty() || lowestY == Integer.MAX_VALUE) return;

        BlockPos chosenPos = null;
        BlockState chosenState = null;
        BlockHitResult chosenHit = null;
        double bestDist = Double.MAX_VALUE;
        BlockPos fallbackForScaffold = null;
        double fallbackDist = Double.MAX_VALUE;
        Vec3 eye = client.player.getEyePosition();
        boolean nearestMode = "Nearest first".equals(config.targetMode);

        for (Map.Entry<BlockPos, BlockState> entry : pendingTargets.entrySet()) {
            BlockPos pos = entry.getKey();
            if (!nearestMode && pos.getY() != lowestY) continue;
            if (!client.level.getBlockState(pos).canBeReplaced()) continue;
            if (intersectsPlayer(client, pos)) continue;

            double dist = eye.distanceTo(Vec3.atCenterOf(pos));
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

        if (chosenPos != null && chosenHit != null) {
            Block targetBlock = chosenState.getBlock();
            if (!InventoryHelper.selectBlock(client, targetBlock)) {
                handleMissingBlock(client, targetBlock);
                return;
            }
            placeAt(client, chosenPos, targetBlock, chosenHit);
            return;
        }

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

    private void tickCleaningGlass(Minecraft client) {
        Block scaffoldBlock = config.getScaffoldBlock();

        if (currentBreakPos != null) {
            BlockState st = client.level.getBlockState(currentBreakPos);
            if (st.isAir() || st.getBlock() != scaffoldBlock) {
                tempGlassSet.remove(currentBreakPos);
                currentBreakPos = null;
                cooldownTicks = config.breakDelayTicks;
                return;
            }

            double dist = client.player.getEyePosition().distanceTo(Vec3.atCenterOf(currentBreakPos));
            if (dist > config.maxReach) {
                tempGlassStack.addLast(currentBreakPos);
                currentBreakPos = null;
                cooldownTicks = 4;
                return;
            }

            InventoryHelper.selectBestTool(client, st);
            if (config.autoRotate) lookAt(client, Vec3.atCenterOf(currentBreakPos));
            client.gameMode.continueDestroyBlock(currentBreakPos, Direction.UP);
            client.player.swing(InteractionHand.MAIN_HAND);

            if (client.level.getBlockState(currentBreakPos).isAir()) {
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
            if (!client.level.isLoaded(pos)) {
                tempGlassStack.addLast(pos);
                cooldownTicks = 5;
                return;
            }

            if (client.level.getBlockState(pos).getBlock() != scaffoldBlock) {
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

    private void handleMissingBlock(Minecraft client, Block block) {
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
        Vec3 hitPos = Vec3.atCenterOf(chestPos);
        if (config.autoRotate) lookAt(client, hitPos);

        BlockHitResult hit = new BlockHitResult(hitPos, Direction.UP, chestPos, false);
        client.gameMode.useItemOn(client.player, InteractionHand.MAIN_HAND, hit);
        state = State.OPENING_CHEST;
        chestWaitTicks = 20;
        cooldownTicks = 3;
    }

    private void tickOpeningChest(Minecraft client) {
        if (client.player.containerMenu instanceof ChestMenu) {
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

    private void tickLootingChest(Minecraft client) {
        if (!(client.player.containerMenu instanceof ChestMenu handler) || neededRestockBlock == null) {
            state = State.BUILDING;
            return;
        }

        if (InventoryHelper.countBlock(client, neededRestockBlock) >= config.supplyBucketLimit * 64) {
            client.player.closeContainer();
            state = State.BUILDING;
            cooldownTicks = 4;
            sendMsg(client, "§a[AutoBuild] Đã lấy đủ giới hạn " + neededRestockBlock.getName().getString() + ".");
            neededRestockBlock = null;
            return;
        }

        Item neededItem = neededRestockBlock.asItem();
        if (!InventoryHelper.hasInventorySpaceFor(client, neededItem)) {
            client.player.closeContainer();
            state = State.BUILDING;
            cooldownTicks = 4;
            return;
        }

        int containerSlots = handler.getRowCount() * 9;
        for (int i = 0; i < containerSlots; i++) {
            ItemStack stack = handler.getSlot(i).getItem();
            if (!stack.isEmpty() && stack.getItem() == neededItem) {
                client.gameMode.handleInventoryMouseClick(handler.containerId, i, 0, ClickType.QUICK_MOVE, client.player);
                cooldownTicks = Math.max(2, config.placeDelayTicks);
                return;
            }
        }

        client.player.closeContainer();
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

    private void placeAt(Minecraft client, BlockPos targetPos, Block expectedBlock, BlockHitResult hit) {
        if (config.autoRotate) lookAt(client, hit.getLocation());
        client.gameMode.useItemOn(client.player, InteractionHand.MAIN_HAND, hit);
        client.player.swing(InteractionHand.MAIN_HAND);

        verifyPos = targetPos;
        verifyExpectedBlock = expectedBlock;
        verifyExpectAir = false;
        verifyTimer = config.verifyDelayTicks;
        cooldownTicks = config.placeDelayTicks;
    }

    private record ScaffoldStep(BlockPos pos, BlockHitResult hit) {}

    private ScaffoldStep findGlassScaffoldStep(Minecraft client, BlockPos goal) {
        Queue<BlockPos> queue = new ArrayDeque<>();
        Map<BlockPos, Integer> depths = new HashMap<>();
        queue.add(goal);
        depths.put(goal, 0);

        while (!queue.isEmpty()) {
            BlockPos current = queue.poll();
            int depth = depths.get(current);
            if (depth >= MAX_SCAFFOLD_DEPTH) continue;

            for (Direction dir : Direction.values()) {
                BlockPos next = current.relative(dir);
                if (depths.containsKey(next) || pendingTargets.containsKey(next)) continue;
                if (!client.level.isLoaded(next)) continue;
                if (!client.level.getBlockState(next).canBeReplaced()) continue;
                if (intersectsPlayer(client, next)) continue;

                BlockHitResult hit = findPlaceHitResult(client, next);
                if (hit != null) return new ScaffoldStep(next, hit);

                depths.put(next, depth + 1);
                queue.add(next);
            }
        }
        return null;
    }

    private BlockHitResult findPlaceHitResult(Minecraft client, BlockPos targetPos) {
        Vec3 eye = client.player.getEyePosition();
        for (Direction dir : Direction.values()) {
            BlockPos neighborPos = targetPos.relative(dir);
            BlockState neighborState = client.level.getBlockState(neighborPos);
            if (neighborState.isAir() || neighborState.canBeReplaced()) continue;
            if (neighborState.getMenuProvider(client.level, neighborPos) != null) continue;

            Direction face = dir.getOpposite();
            Vec3 hitPos = Vec3.atCenterOf(neighborPos)
                    .add(face.getStepX() * 0.5, face.getStepY() * 0.5, face.getStepZ() * 0.5);
            if (eye.distanceTo(hitPos) <= config.maxReach) {
                return new BlockHitResult(hitPos, face, neighborPos, false);
            }
        }
        return null;
    }

    private BlockPos findNearestContainer(Minecraft client) {
        BlockPos origin = client.player.blockPosition();
        int r = config.chestSearchRadius;
        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;
        Vec3 eye = client.player.getEyePosition();

        for (int dx = -r; dx <= r; dx++) {
            for (int dy = -2; dy <= 2; dy++) {
                for (int dz = -r; dz <= r; dz++) {
                    BlockPos p = origin.offset(dx, dy, dz);
                    Block b = client.level.getBlockState(p).getBlock();
                    if (b == Blocks.CHEST || b == Blocks.TRAPPED_CHEST || b == Blocks.BARREL) {
                        double d = eye.distanceTo(Vec3.atCenterOf(p));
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

    private boolean intersectsPlayer(Minecraft client, BlockPos pos) {
        return client.player.getBoundingBox().intersects(new AABB(pos));
    }

    private void lookAt(Minecraft client, Vec3 target) {
   Vec3 eye = client.player.getEyePosition();
        double dx = target.x - eye.x;
        double dy = target.y - eye.y;
        double dz = target.z - eye.z;
        double hDist = Math.sqrt(dx * dx + dz * dz);

        float yaw = (float) Math.toDegrees(Math.atan2(dz, dx)) - 90.0f;
        float pitch = (float) -Math.toDegrees(Math.atan2(dy, hDist));
        client.player.setYRot(Mth.wrapDegrees(yaw));
        client.player.setXRot(Mth.clamp(pitch, -90.0f, 90.0f));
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

    public static void sendMsg(Minecraft client, String msg) {
        if (client.player != null) {
            client.player.displayClientMessage(Component.literal(msg), false);
        }
    }
}
