package com.example.autobuild;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ChatScreen;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

public class AutoBuildMod implements ClientModInitializer {
    public static final BuildEngine ENGINE = new BuildEngine();
    private static Path schematicsDir;
    private static KeyBinding openMenuKey;
    private static KeyBinding toggleBuildKey;

    @Override
    public void onInitializeClient() {
        schematicsDir = MinecraftClient.getInstance().runDirectory.toPath()
                .resolve("config").resolve("autobuild").resolve("schematics");
        try {
            Files.createDirectories(schematicsDir);
        } catch (IOException ignored) {}

        openMenuKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.autobuild.menu",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_B,
                "category.autobuild"
        ));

        toggleBuildKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.autobuild.toggle",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_V,
                "category.autobuild"
        ));

        // Vẽ nút nổi khi đang ở màn hình chơi chính
        HudRenderCallback.EVENT.register((drawContext, tickCounter) -> {
            MinecraftClient client = MinecraftClient.getInstance();
            if (client.currentScreen == null) {
                AutoBuildHud.render(client, ENGINE, drawContext);
            }
        });

        // Vẽ nút nổi đè lên trên khung Chat / Kho đồ / Rương để bấm ngay bằng cảm ứng
        ScreenEvents.AFTER_INIT.register((client, screen, scaledWidth, scaledHeight) -> {
            if (screen instanceof ChatScreen || screen instanceof HandledScreen<?>) {
                ScreenEvents.afterRender(screen).register((s, drawContext, mouseX, mouseY, tickDelta) ->
                        AutoBuildHud.render(client, ENGINE, drawContext)
                );
            }
        });

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (openMenuKey.wasPressed()) {
                if (client.currentScreen == null) {
                    client.setScreen(new AutoBuildMenuScreen(ENGINE, schematicsDir));
                }
            }
            while (toggleBuildKey.wasPressed()) {
                AutoBuildHud.toggleBuild(client, ENGINE);
            }
            AutoBuildHud.tick(client, ENGINE, schematicsDir);
            ENGINE.tick(client);
        });

        registerCommands();
    }

    private void registerCommands() {
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) ->
                dispatcher.register(ClientCommandManager.literal("autobuild")
                        .then(ClientCommandManager.literal("menu").executes(ctx -> {
                            MinecraftClient client = MinecraftClient.getInstance();
                            client.execute(() -> client.setScreen(new AutoBuildMenuScreen(ENGINE, schematicsDir)));
                            return 1;
                        }))
                        .then(ClientCommandManager.literal("hud").executes(ctx -> {
                            ENGINE.config.showFloatingButton = !ENGINE.config.showFloatingButton;
                            BuildEngine.sendMsg(MinecraftClient.getInstance(),
                                    "§a[AutoBuild] Nút nổi HUD: " + (ENGINE.config.showFloatingButton ? "§aBẬT" : "§cTẮT"));
                            return 1;
                        }))
                        .then(ClientCommandManager.literal("start").executes(ctx -> {
                            ENGINE.start(MinecraftClient.getInstance());
                            return 1;
                        }))
                        .then(ClientCommandManager.literal("pause").executes(ctx -> {
                            ENGINE.pause(MinecraftClient.getInstance());
                            return 1;
                        }))
                        .then(ClientCommandManager.literal("stop").executes(ctx -> {
                            ENGINE.stop(MinecraftClient.getInstance());
                            return 1;
                        }))
                        .then(ClientCommandManager.literal("pos").executes(ctx -> {
                            ENGINE.setOriginAtPlayer(MinecraftClient.getInstance());
                            return 1;
                        }))
                        .then(ClientCommandManager.literal("cleanup").executes(ctx -> {
                            ENGINE.triggerGlassCleanup(MinecraftClient.getInstance());
                            return 1;
                        }))
                        .then(ClientCommandManager.literal("delay")
                                .then(ClientCommandManager.argument("ticks", IntegerArgumentType.integer(1, 40))
                                        .executes(ctx -> {
                                            int t = IntegerArgumentType.getInteger(ctx, "ticks");
                                            ENGINE.config.placeDelayTicks = t;
                                            BuildEngine.sendMsg(MinecraftClient.getInstance(), "§a[AutoBuild] Đã đặt độ trễ: §e" + t + " tick.");
                                            return 1;
                                        })))
                        .then(ClientCommandManager.literal("preset")
                                .then(ClientCommandManager.argument("name", StringArgumentType.word())
                                        .executes(ctx -> {
                                            MinecraftClient client = MinecraftClient.getInstance();
                                            String name = StringArgumentType.getString(ctx, "name");
                                            BlockState held = null;
                                            if (client.player != null && !client.player.getMainHandStack().isEmpty()) {
                                                held = Block.getBlockFromItem(client.player.getMainHandStack().getItem()).getDefaultState();
                                            }
                                            List<LitematicReader.BuildTask> tasks = LitematicReader.createPreset(name, held);
                                            ENGINE.setSchematic(tasks, "preset_" + name);
                                            ENGINE.setOriginAtPlayer(client);
                                            BuildEngine.sendMsg(client, "§a[AutoBuild] Đã nạp mẫu §e" + name + " §a(" + tasks.size() + " khối).");
                                            return 1;
                                        })))
                        .then(ClientCommandManager.literal("load")
                                .then(ClientCommandManager.argument("file", StringArgumentType.greedyString())
                                        .executes(ctx -> {
                                            MinecraftClient client = MinecraftClient.getInstance();
                                            String name = StringArgumentType.getString(ctx, "file").trim();
                                            if (!name.toLowerCase().endsWith(".litematic")) {
                                                name += ".litematic";
                                            }
                                            Path path = schematicsDir.resolve(name);
                                            if (!Files.exists(path)) {
                                                BuildEngine.sendMsg(client, "§c[AutoBuild] Không thấy file: " + path.getFileName());
                                                return 0;
                                            }
                                            try {
                                                List<LitematicReader.BuildTask> tasks = LitematicReader.loadSchematic(path);
                                                ENGINE.setSchematic(tasks, path.getFileName().toString());
                                                ENGINE.setOriginAtPlayer(client);
                                                BuildEngine.sendMsg(client, "§a[AutoBuild] Đã nạp §e" + path.getFileName() + " §a(" + tasks.size() + " khối).");
                                            } catch (IOException e) {
                                                BuildEngine.sendMsg(client, "§c[AutoBuild] Lỗi đọc .litematic: " + e.getMessage());
                                            }
                                            return 1;
                                        })))
                )
        );
    }
}
