package dev.droptracker;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Every recorded drop (hover for its stats), or totals per day. */
public final class HistoryScreen extends Screen {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("MMM d  HH:mm").withZone(ZoneId.systemDefault());
    private static final int LINE = 11;

    private final Screen parent;
    private boolean daily;
    private int tier = -1; // -1 = all
    private int scroll;
    private List<Store.Drop> drops = List.of();

    public HistoryScreen(Screen parent) {
        super(Component.literal("Drop History"));
        this.parent = parent;
    }

    private int left() {
        return Math.max(6, width / 2 - 200);
    }

    private int right() {
        return width - left();
    }

    private int listTop() {
        return 46;
    }

    private int visibleLines() {
        return Math.max(1, (height - 34 - listTop()) / LINE);
    }

    private int size() {
        return daily ? DropTrackerMod.store.days().size() : drops.size();
    }

    @Override
    protected void init() {
        drops = new ArrayList<>();
        for (Store.Drop d : DropTrackerMod.store.history.reversed()) if (tier < 0 || d.tier == tier) drops.add(d);
        clampScroll();

        addRenderableWidget(Button.builder(Component.literal(daily ? "View: Per day" : "View: All drops"), b -> {
            daily = !daily;
            scroll = 0;
            rebuildWidgets();
        }).bounds(left(), height - 26, 110, 18).build());
        Button filter = addRenderableWidget(Button.builder(Component.literal("Tier: " + tierName(tier)), b -> {
            tier = tier == -1 ? 1 : tier == 5 ? 0 : tier == 0 ? -1 : tier + 1;
            scroll = 0;
            rebuildWidgets();
        }).bounds(left() + 114, height - 26, 110, 18).build());
        filter.visible = !daily;
        addRenderableWidget(Button.builder(Component.literal("Done"), b -> onClose()).bounds(right() - 80, height - 26, 80, 18).build());
    }

    private static String tierName(int tier) {
        return tier < 0 ? "All" : Config.rowName(tier == 0 ? "other" : "t" + tier);
    }

    private void clampScroll() {
        scroll = Math.max(0, Math.min(scroll, size() - visibleLines()));
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        super.extractRenderState(g, mouseX, mouseY, delta);
        Store store = DropTrackerMod.store;
        g.centeredText(font, title, width / 2, 8, 0xFFFFAA00);
        Stats all = store.allTime();
        g.centeredText(font, "All time: " + all.total() + " drops, " + all.kills + " kills, "
            + Stats.percent(all.total(), all.kills) + " per kill, " + all.perHour(all.total()), width / 2, 20, 0xFFAAAAAA);

        int n = visibleLines();
        g.fill(left() - 3, listTop() - 13, right() + 3, listTop() + n * LINE + 1, 0x80000000);
        if (daily) drawDays(g, store, n);
        else drawDrops(g, store, n, mouseX, mouseY);

        if (size() > n) {
            int h = n * LINE;
            int bar = Math.max(8, h * n / size());
            int y = listTop() + (h - bar) * scroll / (size() - n);
            g.fill(right() + 1, y, right() + 3, y + bar, 0xFFAAAAAA);
        }
        if (size() == 0) g.centeredText(font, "Nothing recorded yet", width / 2, listTop() + 10, 0xFFAAAAAA);
    }

    private String fit(String s, int w) {
        return font.width(s) <= w ? s : font.plainSubstrByWidth(s, Math.max(0, w - 6)) + "...";
    }

    private void drawDrops(GuiGraphicsExtractor g, Store store, int n, int mouseX, int mouseY) {
        int x = left();
        int w = right() - x;
        int nameX = x + 78;
        int rarityX = x + w * 62 / 100;
        int mobX = x + w * 77 / 100;
        int head = listTop() - 11;
        g.text(font, "When", x, head, 0xFFFFFF55);
        g.text(font, "Item", nameX, head, 0xFFFFFF55);
        g.text(font, "Rarity", rarityX, head, 0xFFFFFF55);
        g.text(font, "From", mobX, head, 0xFFFFFF55);
        for (int i = 0; i < n && scroll + i < drops.size(); i++) {
            Store.Drop d = drops.get(scroll + i);
            int y = listTop() + i * LINE;
            boolean hover = mouseX >= x && mouseX < right() && mouseY >= y && mouseY < y + LINE;
            if (hover) g.fill(x - 2, y - 1, right(), y + LINE - 1, 0x40FFFFFF);
            int color = 0xFF000000 | store.config.tierColor(d.tier);
            g.text(font, TIME.format(Instant.ofEpochMilli(d.time)), x, y, 0xFFAAAAAA);
            g.text(font, fit((d.tier == 0 ? "" : "T" + d.tier + " ") + d.name, rarityX - nameX - 6), nameX, y, color);
            g.text(font, fit(d.rarity, mobX - rarityX - 6), rarityX, y, 0xFFAAAAAA);
            g.text(font, fit(d.mob, right() - mobX - 4), mobX, y, 0xFFAAAAAA);
            if (hover) {
                List<Component> tip = new ArrayList<>();
                tip.add(Component.literal(d.name).withColor(store.config.tierColor(d.tier)));
                for (String l : d.lore) tip.add(Component.literal(l).withColor(0xAAAAAA));
                g.setComponentTooltipForNextFrame(font, tip, mouseX, mouseY);
            }
        }
    }

    private void drawDays(GuiGraphicsExtractor g, Store store, int n) {
        String[] heads = {"Day", "T1", "T2", "T3", "T4", "T5", "Total", "/hour", "Kills", "Drop %", "Time"};
        int x = left();
        double[] at = {0, 0.18, 0.245, 0.31, 0.375, 0.44, 0.51, 0.60, 0.69, 0.78, 0.89};
        int w = right() - x;
        for (int i = 0; i < heads.length; i++) {
            int color = i >= 1 && i <= 5 ? store.config.tierColor(i) : 0xFFFF55;
            g.text(font, heads[i], x + (int) (at[i] * w), listTop() - 11, 0xFF000000 | color);
        }
        List<Map.Entry<String, Stats>> days = new ArrayList<>(store.days().descendingMap().entrySet());
        for (int i = 0; i < n && scroll + i < days.size(); i++) {
            Stats s = days.get(scroll + i).getValue();
            int total = s.total();
            String[] cells = {days.get(scroll + i).getKey(), "" + s.tiers[1], "" + s.tiers[2], "" + s.tiers[3], "" + s.tiers[4],
                "" + s.tiers[5], "" + total, s.perHour(total).replace("/h", ""), Stats.compact(s.kills),
                Stats.percent(total, s.kills), Stats.duration(s.activeMs)};
            for (int k = 0; k < cells.length; k++) {
                g.text(font, cells[k], x + (int) (at[k] * w), listTop() + i * LINE, 0xFFAAAAAA);
            }
        }
    }

    @Override
    public boolean mouseScrolled(double x, double y, double dx, double dy) {
        scroll -= (int) Math.signum(dy) * 3;
        clampScroll();
        return true;
    }

    @Override
    public void onClose() {
        minecraft.gui.setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
