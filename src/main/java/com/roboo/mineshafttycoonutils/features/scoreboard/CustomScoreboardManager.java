package com.roboo.mineshafttycoonutils.features.scoreboard;

import com.roboo.mineshafttycoonutils.MineshaftTycoonUtils;
import com.roboo.mineshafttycoonutils.config.ConfigManager;
import com.roboo.mineshafttycoonutils.config.categories.ScoreboardCategory;
import com.roboo.mineshafttycoonutils.utils.SystemMessages;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class CustomScoreboardManager {

    private static final Minecraft mc = Minecraft.getInstance();

    private static final Pattern DATE_PATTERN = Pattern.compile("^\\d{2}/\\d{2}/\\d{2}\\b");
    private static final String TITLE_RED = "§4§lMINESHAFT §c§lTYCOON";
    private static final String TITLE_OG = "§6§lMINESHAFT §d§lTYCOON";
    private static final String TITLE_WORDS = "MINESHAFT TYCOON";
    private static final char[] CHRISTMAS_GRADIENT = {'4', 'c', 'f', 'a', '2'};
    private static final int[] CHRISTMAS_GRADIENT_COLORS = {0xD42426, 0xFFFFFF, 0x1E9E4A};

    private static final String FORGE_CONTAINER_TITLE = "Galactic Forge";
    private static final String MAGMA_UPGRADE_ITEM = "Upgrade Magma Storage";
    private static final Pattern MAGMA_CAPACITY_PATTERN = Pattern.compile("\\(\\s*([0-9,]+)\\s*➜");

    private static final Pattern PET_MAGMA_PATTERN =
            Pattern.compile("(?i)^\\*?\\s*pets!\\s*your\\s+.+?\\s+pet mined up\\s+(\\d+)\\s+magma for you!$");

    private static final Pattern SCOREBOARD_MAGMA_PATTERN = Pattern.compile("(?<!§)([0-9][0-9,]*)");

    private CustomScoreboardManager() {}

    public static void init() {
        ClientReceiveMessageEvents.ALLOW_GAME.register((msg, overlay) -> {
            handlePetMagmaMessage(msg.getString());
            return true;
        });

        ClientReceiveMessageEvents.ALLOW_CHAT.register((msg, signed, sender, params, timestamp) -> {
            handlePetMagmaMessage(msg.getString());
            return true;
        });

        ClientTickEvents.END_CLIENT_TICK.register(client -> onTick());
    }

    private static void onTick() {
        if (!(mc.screen instanceof AbstractContainerScreen<?> screen)) return;
        if (!FORGE_CONTAINER_TITLE.equalsIgnoreCase(screen.getTitle().getString().trim())) return;

        for (Slot slot : screen.getMenu().slots) {
            ItemStack stack = slot.getItem();
            if (stack.isEmpty()) continue;

            String name = ChatFormatting.stripFormatting(stack.getHoverName().getString()).trim();
            if (!MAGMA_UPGRADE_ITEM.equalsIgnoreCase(name)) continue;

            readCapacity(stack);
            return;
        }
    }

    private static void readCapacity(ItemStack stack) {
        ItemLore lore = stack.get(DataComponents.LORE);
        if (lore == null) return;

        for (Component line : lore.lines()) {
            String text = ChatFormatting.stripFormatting(line.getString());
            Matcher m = MAGMA_CAPACITY_PATTERN.matcher(text);
            if (!m.find()) continue;

            long capacity;
            try {
                capacity = Long.parseLong(m.group(1).replace(",", ""));
            } catch (NumberFormatException e) {
                return;
            }

            ScoreboardCategory cfg = ConfigManager.config.scoreboard;
            if (cfg.magmaCapacity != capacity) {
                cfg.magmaCapacity = capacity;
                MineshaftTycoonUtils.configManager.saveConfig();
                updateCapacityMsg();
            }
            return;
        }
    }

    private static void updateCapacityMsg() {
        if (mc.player == null) return;

        MutableComponent message = Component.literal(" Magma capacity ")
                .withStyle(Style.EMPTY.withColor(0xAAAAAA));

        message.append(Component.literal("Updated!")
                .withStyle(Style.EMPTY.withColor(0x55FF55)));

        mc.player.displayClientMessage(SystemMessages.buildPrefix().append(message), false);
    }

    private static void handlePetMagmaMessage(String msg) {
        if (msg == null) return;
        String stripped = ChatFormatting.stripFormatting(msg).trim();
        if (stripped.isEmpty()) return;

        Matcher m = PET_MAGMA_PATTERN.matcher(stripped);
        if (!m.matches()) return;

        long amount;
        try {
            amount = Long.parseLong(m.group(1));
        } catch (NumberFormatException e) {
            return;
        }

        addMagma(amount);
    }

    private static void addMagma(long amount) {
        ScoreboardCategory cfg = ConfigManager.config.scoreboard;
        String known = cfg.lastKnownLines.get(ScoreboardCategory.Line.MAGMA);
        if (known == null) return;

        Matcher numberMatch = SCOREBOARD_MAGMA_PATTERN.matcher(known);
        if (!numberMatch.find()) return;

        long current;
        try {
            current = Long.parseLong(numberMatch.group(1).replace(",", ""));
        } catch (NumberFormatException e) {
            return;
        }

        long updated = current + amount;
        if (amount > 0 && cfg.magmaCapacity >= 0) {
            if (current >= cfg.magmaCapacity) return;
            updated = Math.min(updated, cfg.magmaCapacity);
        }

        String updatedLine = known.substring(0, numberMatch.start())
                + String.format("%,d", updated)
                + known.substring(numberMatch.end());

        cfg.lastKnownLines.put(ScoreboardCategory.Line.MAGMA, updatedLine);
        MineshaftTycoonUtils.configManager.saveConfig();
    }

    public static void observe(List<String> rawFormattedLines) {
        ScoreboardCategory cfg = ConfigManager.config.scoreboard;
        boolean changed = false;

        EnumSet<ScoreboardCategory.Line> seen = EnumSet.noneOf(ScoreboardCategory.Line.class);

        for (String raw : rawFormattedLines) {
            if (raw == null) continue;
            String stripped = ChatFormatting.stripFormatting(raw).trim();
            if (stripped.isEmpty()) continue;

            ScoreboardCategory.Line line = matchScoreboardLine(stripped);
            if (line == null) continue;

            seen.add(line);

            String previous = cfg.lastKnownLines.get(line);
            if (!raw.equals(previous)) {
                cfg.lastKnownLines.put(line, raw);
                changed = true;
            }
        }

        for (ScoreboardCategory.Line line : ScoreboardCategory.Line.values()) {
            if (line.onlyShowWhenKnown() && !seen.contains(line) && cfg.lastKnownLines.remove(line) != null) {
                changed = true;
            }
        }

        if (changed) {
            MineshaftTycoonUtils.configManager.saveConfig();
        }
    }

    public static boolean isMineshaftTycoonBoard(List<String> rawFormattedLines) {
        for (String raw : rawFormattedLines) {
            if (raw == null) continue;
            String stripped = ChatFormatting.stripFormatting(raw).trim().toUpperCase(Locale.ROOT);
            if (stripped.contains("MINESHAFT") && stripped.contains("TYCOON")) return true;
        }
        return false;
    }

    public static List<String> formatDisplayLines() {
        ScoreboardCategory cfg = ConfigManager.config.scoreboard;
        List<String> result = new ArrayList<>(cfg.lineOrder.size() + 1);
        result.add(titleText());

        for (ScoreboardCategory.Line line : cfg.lineOrder) {
            if (line == null) continue;

            if (line.isBlank()) {
                result.add("");
                continue;
            }

            String known = cfg.lastKnownLines.get(line);
            if (known != null) {
                result.add(known);
            } else if (!line.onlyShowWhenKnown()) {
                result.add("§7" + line.placeholderLabel() + ": §f0");
            }
        }

        return result;
    }

    public static String titleText() {
        ScoreboardCategory.TitleStyle style = ConfigManager.config.scoreboard.titleStyle;
        if (style == null) return TITLE_RED;

        return switch (style) {
            case OG -> TITLE_OG;
            case CHRISTMAS -> christmasTitle();
            default -> TITLE_RED;
        };
    }

    public static Component gradientTitle() {
        MutableComponent result = Component.empty();
        int letters = (int) TITLE_WORDS.chars().filter(c -> c != ' ').count();
        int letterIndex = 0;

        for (char c : TITLE_WORDS.toCharArray()) {
            if (c == ' ') {
                result.append(Component.literal(" "));
                continue;
            }

            float progress = letterIndex++ / (float) Math.max(1, letters - 1);
            result.append(Component.literal(String.valueOf(c)).setStyle(
                    Style.EMPTY.withColor(TextColor.fromRgb(gradientColorAt(progress))).withBold(true)));
        }

        return result;
    }

    private static int gradientColorAt(float progress) {
        float scaled = progress * (CHRISTMAS_GRADIENT_COLORS.length - 1);
        int segment = Math.min((int) scaled, CHRISTMAS_GRADIENT_COLORS.length - 2);
        float local = scaled - segment;

        int from = CHRISTMAS_GRADIENT_COLORS[segment];
        int to = CHRISTMAS_GRADIENT_COLORS[segment + 1];

        int r = (int) (((from >> 16) & 0xFF) * (1 - local) + ((to >> 16) & 0xFF) * local);
        int g = (int) (((from >> 8) & 0xFF) * (1 - local) + ((to >> 8) & 0xFF) * local);
        int b = (int) ((from & 0xFF) * (1 - local) + (to & 0xFF) * local);
        return (r << 16) | (g << 8) | b;
    }

    private static String christmasTitle() {
        int letters = 0;
        for (int i = 0; i < TITLE_WORDS.length(); i++) {
            if (TITLE_WORDS.charAt(i) != ' ') letters++;
        }

        StringBuilder builder = new StringBuilder();
        int index = 0;
        for (int i = 0; i < TITLE_WORDS.length(); i++) {
            char c = TITLE_WORDS.charAt(i);
            if (c == ' ') {
                builder.append(' ');
                continue;
            }

            int step = Math.round(index * (CHRISTMAS_GRADIENT.length - 1) / (float) Math.max(1, letters - 1));
            builder.append('§').append(CHRISTMAS_GRADIENT[step]).append("§l").append(c);
            index++;
        }

        return builder.toString();
    }

    public static boolean isOrdersBoard(List<String> rawFormattedLines) {
        for (String raw : rawFormattedLines) {
            if (raw == null) continue;
            String stripped = ChatFormatting.stripFormatting(raw).trim().toLowerCase(Locale.ROOT);
            if (stripped.contains("orders »")) return true;
        }
        return false;
    }

    public static List<String> formatOrdersLines(List<String> rawFormattedLines) {
        String byItv = null;
        String day = null;
        String money = null;
        String orders = null;
        String time = null;
        String playtime = null;

        for (String raw : rawFormattedLines) {
            if (raw == null) continue;
            String stripped = ChatFormatting.stripFormatting(raw).trim();
            if (stripped.isEmpty()) continue;
            String lower = stripped.toLowerCase(Locale.ROOT);

            if (lower.contains("itv")) {
                byItv = raw;
            } else if (lower.contains("day »")) {
                day = ordersValue(stripped);
            } else if (lower.contains("money »")) {
                money = ordersValue(stripped);
            } else if (lower.contains("orders »")) {
                orders = ordersValue(stripped);
            } else if (lower.contains("⌚")) {
                playtime = raw;
            } else if (lower.contains("time »")) {
                time = ordersValue(stripped);
            }
        }

        List<String> result = new ArrayList<>(9);
        result.add(titleText());
        if (byItv != null) result.add(byItv);
        result.add("");
        if (day != null) result.add("§b◆ §fDay §7» §b" + day);
        if (money != null) result.add("§a◆ §fMoney §7» §a" + money);
        if (orders != null) result.add("§e◆ §fOrders §7» §e" + orders);
        if (time != null) result.add("§d◆ §fTime §7» §d" + time);
        result.add("");
        if (playtime != null) result.add(playtime);

        return result;
    }

    private static String ordersValue(String stripped) {
        int index = stripped.indexOf('»');
        return index < 0 ? stripped : stripped.substring(index + 1).trim();
    }

    private static ScoreboardCategory.Line matchScoreboardLine(String stripped) {
        String lower = stripped.toLowerCase(Locale.ROOT);

        if (lower.contains("itv")) return ScoreboardCategory.Line.BY_ITV;
        if (lower.contains("level »")) return ScoreboardCategory.Line.LEVEL;
        if (lower.contains("coins »")) return ScoreboardCategory.Line.COINS;
        if (lower.contains("ash »")) return ScoreboardCategory.Line.ASH;
        if (lower.contains("magma »")) return ScoreboardCategory.Line.MAGMA;
        if (lower.contains("ice »")) return ScoreboardCategory.Line.ICE;
        if (lower.contains("asc »")) return ScoreboardCategory.Line.ASC;
        if (lower.contains("shards »")) return ScoreboardCategory.Line.SHARDS;
        if (lower.contains("candy »") || lower.contains("skin »")) return ScoreboardCategory.Line.EVENT;
        if (lower.contains("⌚ time »")) return ScoreboardCategory.Line.TIME;
        if (lower.contains("time »")) return ScoreboardCategory.Line.FISHING_TIME;
        if (lower.contains("www.hypixel")) return ScoreboardCategory.Line.HYPIXEL_NET;
        if (DATE_PATTERN.matcher(stripped).find()) return ScoreboardCategory.Line.DATE;

        return null;
    }
}