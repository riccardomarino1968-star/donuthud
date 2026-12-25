package com.example.donuthud;

import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class DonutHud implements ClientModInitializer {
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm");
    private long sessionStart = System.currentTimeMillis();
    private double startMoney = -1;
    private double currentMoney = -1;

    @Override
    public void onInitializeClient() {
        HudElementRegistry.attachElementBefore(VanillaHudElements.CHAT,
                Identifier.fromNamespaceAndPath("donuthud", "info"), this::draw);

        // /dhud start 1.5m  |  /dhud money 2m  |  /dhud reset
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, access) -> dispatcher.register(
                ClientCommands.literal("dhud")
                        .then(ClientCommands.literal("start")
                                .then(ClientCommands.argument("amount", StringArgumentType.word())
                                        .executes(c -> setMoney(c.getSource(), StringArgumentType.getString(c, "amount"), true))))
                        .then(ClientCommands.literal("money")
                                .then(ClientCommands.argument("amount", StringArgumentType.word())
                                        .executes(c -> setMoney(c.getSource(), StringArgumentType.getString(c, "amount"), false))))
                        .then(ClientCommands.literal("reset").executes(c -> {
                            reset();
                            c.getSource().sendFeedback(Component.literal("Session reset."));
                            return 1;
                        }))));
    }

    private void reset() {
        sessionStart = System.currentTimeMillis();
        startMoney = currentMoney = -1;
    }

    private int setMoney(FabricClientCommandSource source, String text, boolean start) {
        double value;
        try {
            value = parse(text);
        } catch (NumberFormatException e) {
            source.sendError(Component.literal("Use a number like 250000, 250k, 1.5m or 2b."));
            return 0;
        }
        if (start) {
            sessionStart = System.currentTimeMillis();
            startMoney = currentMoney = value;
        } else if (startMoney < 0) {
            source.sendError(Component.literal("Run /dhud start <amount> first."));
            return 0;
        } else {
            currentMoney = value;
        }
        source.sendFeedback(Component.literal("Saved " + format(value)));
        return 1;
    }

    private static double parse(String text) {
        String s = text.toLowerCase(Locale.ROOT).replace(",", "").replace("$", "");
        double multiplier = 1;
        if (s.endsWith("k")) multiplier = 1e3;
        else if (s.endsWith("m")) multiplier = 1e6;
        else if (s.endsWith("b")) multiplier = 1e9;
        if (multiplier > 1) s = s.substring(0, s.length() - 1);
        double value = Double.parseDouble(s) * multiplier;
        if (!Double.isFinite(value) || value < 0) throw new NumberFormatException();
        return value;
    }

    private static String format(double v) {
        double a = Math.abs(v);
        if (a >= 1e9) return String.format(Locale.ROOT, "%.2fB", v / 1e9);
        if (a >= 1e6) return String.format(Locale.ROOT, "%.2fM", v / 1e6);
        if (a >= 1e3) return String.format(Locale.ROOT, "%.1fK", v / 1e3);
        return String.format(Locale.ROOT, "%.0f", v);
    }

    private void draw(GuiGraphicsExtractor graphics, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.getConnection() == null) return;

        List<String> lines = new ArrayList<>();
        lines.add(String.format(Locale.ROOT, "XYZ: %d %d %d",
                player.getBlockX(), player.getBlockY(), player.getBlockZ()));
        PlayerInfo info = mc.getConnection().getPlayerInfo(player.getUUID());
        lines.add("FPS: " + mc.getFps() + "  Ping: " + (info == null ? "?" : info.getLatency()) + " ms");
        lines.add("Time: " + LocalTime.now().format(CLOCK));

        long secs = (System.currentTimeMillis() - sessionStart) / 1000;
        lines.add(String.format(Locale.ROOT, "Session: %d:%02d:%02d", secs / 3600, secs / 60 % 60, secs % 60));
        if (startMoney >= 0) {
            double earned = currentMoney - startMoney;
            // wait a minute so the hourly rate is not wildly inflated
            String rate = secs < 60 ? "..." : format(earned * 3600 / secs);
            lines.add("Earned: " + format(earned) + "  (" + rate + "/h)");
        }

        int totems = 0;
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            ItemStack stack = player.getInventory().getItem(i);
            if (stack.is(Items.TOTEM_OF_UNDYING)) totems += stack.getCount();
        }
        lines.add("Totems: " + totems);

        addArmour(lines, player, "Helmet", EquipmentSlot.HEAD);
        addArmour(lines, player, "Chest", EquipmentSlot.CHEST);
        addArmour(lines, player, "Legs", EquipmentSlot.LEGS);
        addArmour(lines, player, "Boots", EquipmentSlot.FEET);

        int y = 4;
        for (String line : lines) {
            graphics.text(mc.font, line, 4, y, 0xFFFFFFFF, true);
            y += 10;
        }
    }

    private static void addArmour(List<String> lines, LocalPlayer player, String name, EquipmentSlot slot) {
        ItemStack stack = player.getItemBySlot(slot);
        if (stack.isEmpty() || !stack.isDamageableItem()) return;
        lines.add(name + ": " + (stack.getMaxDamage() - stack.getDamageValue()) + "/" + stack.getMaxDamage());
    }
}
