package com.example.autobuild;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

public class AutoBuildMod implements ClientModInitializer {
    public static final BuildEngine ENGINE = new BuildEngine();
    private static Path schematicsDir;
    private static KeyMapping openMenuKey;
    private static KeyMapping toggleBuildKey;

    @Override
    public void onInitializeClient() {
        schematicsDir = Minecraft.getInstance().gameDirectory.toPath()
                .resolve("config").resolve("autobuild").resolve("schematics");
        try {
            Files.createDirectories(schematicsDir);
        } catch (IOException ignored) {}

        KeyMapping.Category category = KeyMapping.Category.register(
                Identifier.fromNamespaceAndPath("autobuild", "main")
        );

        openMenuKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
                "key.autobuild.menu", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_B, category
        ));
        toggleBuildKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
                "key.autobuild.toggle", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_V, category
        ));

        HudRenderCallback.EVENT.register((guiGraphics, deltaTracker) -> {
            Minecraft client = Minecraft.getInstance();
            if (client.screen == null) {
                AutoBuildHud.render(client, ENGINE, guiGraphics);
            }
        });

        ScreenEvents.AFTER_INIT.register((client, screen, scaledWidth, scaledHeight) -> {
            if (screen instanceof ChatScreen || screen instanceof AbstractContainerScreen<?>) {
                ScreenEvents.afterRender(screen).register((s, guiGraphics, mouseX, mouseY, tickDelta) ->
                        AutoBuildHud.render(client, ENGINE, guiGraphics)
                );
            }
        });

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (openMenuKey.consumeClick()) {
                if (client.screen == null) {
                    client.setScreen(new AutoBuildMenuScreen(ENGINE, schematicsDir));
                }
            }
            while (toggleBuildKey.consumeClick()) {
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
                            Minecraft client = Minecraft.getInstance();
                            client.execute(() -> client.setScreen(new AutoBuildMenuScreen(ENGINE, schematicsDir)));
                            return 1;
                        }))
                        .then(ClientCommandManager.literal("hud").executes(ctx -> {
                            ENGINE.config.showFloatingButton = !ENGINE.config.showFloatingButton;
                            BuildEngine.sendMsg(Minecraft.getInstance(),
                                    "§a[AutoBuild] Nút nổi HUD: " + (ENGINE.config.showFloatingButton ? "§aBẬT" : "§cTẮT"));
                            return 1;
                        }))
                        .then(ClientCommandManager.literal("start").executes(ctx -> {
                            ENGINE.start(Minecraft.getInstance());
                            return 1;
                        }))
                        .then(ClientCommandManager.literal("pause").executes(ctx -> {
                            ENGINE.pause(Minecraft.getInstance());
                            return 1;
                        }))
                        .then(ClientCommandManager.literal("stop").executes(ctx -> {
                            ENGINE.stop(Minecraft.getInstance());
                            return 1;
                        }))
                        .then(ClientCommandManager.literal("pos").executes(ctx -> {
                            ENGINE.setOriginAtPlayer(Minecraft.getInstance());
                            return 1;
                        }))
                        .then(ClientCommandManager.literal("cleanup").executes(ctx -> {
                            ENGINE.triggerGlassCleanup(Minecraft.getInstance());
                            return 1;
                        }))
                        .then(ClientCommandManager.literal("delay")
                                .then(ClientCommandManager.argument("ticks", IntegerArgumentType.integer(1, 40))
                                        .executes(ctx -> {
                                            int t = IntegerArgumentType.getInteger(ctx, "ticks");
                                            ENGINE.config.placeDelayTicks = t;
                                            BuildEngine.sendMsg(Minecraft.getInstance(), "§a[AutoBuild] Đã đặt độ trễ: §e" + t + " tick.");
                                            return 1;
                                        })))
                        .then(ClientCommandManager.literal("preset")
                                .then(ClientCommandManager.argument("name", StringArgumentType.word())
                                        .executes(ctx -> {
                                            Minecraft client = Minecraft.getInstance();
                                            String name = StringArgumentType.getString(ctx, "name");
                                            BlockState held = null;
                                            if (client.player != null && !client.player.getMainHandItem().isEmpty()) {
                                                held = Block.byItem(client.player.getMainHandItem().getItem()).defaultBlockState();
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
                                            Minecraft client = Minecraft.getInstance();
                                            String name = StringArgumentType.getString(ctx, "file").trim();
                                            if (!name.toLowerCase().endsWith(".litematic")) name += ".litematic";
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
