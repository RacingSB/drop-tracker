package dev.droptracker;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;

/** Draws the tracker in the style of the server's own OBJECTIVES sidebar. */
public final class Panel extends Movable {
    private static final int LINE = 8;
    private static final int PAD = 3;
    private static final int GAP = 5;
    private static final int MIN_WIDTH = 100;
    private static final int MAX_ELITES = 3;

    /** One line: a label, and up to three right-aligned columns. */
    private record Line(Component label, int color, int indent, String[] cells) {}

    private final Store store;
    private final Tracker tracker;

    public Panel(Store store, Tracker tracker) {
        this.store = store;
        this.tracker = tracker;
    }

    @Override protected double x() { return store.config.x; }
    @Override protected double y() { return store.config.y; }
    @Override protected double scale() { return store.config.scale; }
    @Override protected void setScale(double scale) { store.config.scale = scale; }

    @Override
    protected void setPosition(double x, double y) {
        store.config.x = x;
        store.config.y = y;
    }

    @Override
    public void drawPreview(GuiGraphicsExtractor g, int screenWidth, int screenHeight) {
        draw(g, screenWidth, screenHeight);
    }

    private List<Line> lines(Stats s) {
        Config c = store.config;
        List<Line> out = new ArrayList<>();
        for (Config.Row row : c.rows) {
            if (!row.visible) continue;
            String name = Config.rowName(row.id);
            switch (row.id) {
                case "title" -> out.add(new Line(
                    Component.literal(c.title).withStyle(Style.EMPTY.withBold(true)), row.color, 0, new String[0]));
                case "time" -> {
                    String label = switch (c.scope) {
                        case SESSION -> "Session";
                        case TODAY -> "Today";
                        case ALL_TIME -> "All Time";
                    };
                    if (!tracker.clockRunning()) label += " (paused)";
                    out.add(new Line(Component.literal(label), row.color, 0, new String[] {Stats.duration(s.activeMs)}));
                }
                case "t1", "t2", "t3", "t4", "t5", "other" -> {
                    int n = s.tiers[row.id.equals("other") ? 0 : row.id.charAt(1) - '0'];
                    if (n == 0 && c.hideEmptyTiers) continue;
                    long whole = c.percent == Config.Percent.PER_KILL ? s.kills : s.total();
                    out.add(new Line(Component.literal(name), row.color, 4, cells(s, n, whole)));
                }
                case "total" -> out.add(new Line(Component.literal(name), row.color, 0, cells(s, c.shownTotal(s), s.kills)));
                case "kills" -> out.add(plain(name, row, s, s.kills));
                case "elites" -> {
                    if (s.elites.isEmpty()) out.add(plain(name, row, s, 0));
                    List<Map.Entry<String, Integer>> named = new ArrayList<>(s.elites.entrySet());
                    for (int i = named.size() - 1; i >= Math.max(0, named.size() - MAX_ELITES); i--) {
                        out.add(plain(named.get(i).getKey().split(",")[0], row, s, named.get(i).getValue()));
                    }
                }
                case "binders" -> out.add(plain(name, row, s, s.binders));
                case "tablets" -> out.add(plain(name, row, s, s.tablets));
                case "tabletkills" -> {
                    Store.EliteProgress e = store.tablet();
                    out.add(new Line(Component.literal(name), row.color, 0, new String[] {e.kills + (e.last > 0 ? " (last " + e.last + ")" : "")}));
                }
                case "elitekills", "binderkills" -> {
                    boolean elite = row.id.equals("elitekills");
                    Store.EliteProgress e = elite ? store.elite() : store.binder();
                    String value = (elite ? tracker.eliteUp() : tracker.binderUp()) ? e.last + " - spawned!" : e.kills + (e.last > 0 ? " (last " + e.last + ")" : "");
                    out.add(new Line(Component.literal(name), row.color, 0, new String[] {value}));
                }
                case "gems" -> out.add(plain(name, row, s, s.gems));
                case "shards" -> out.add(plain(name, row, s, s.shards));
                case "last" -> {
                    Store.Drop d = null;
                    for (int i = store.history.size() - 1; i >= 0 && d == null; i--) {
                        if (c.tierShown(store.history.get(i).tier)) d = store.history.get(i);
                    }
                    if (d == null) continue;
                    out.add(new Line(Component.literal(d.name), c.tierColor(d.tier), 0, new String[0]));
                }
                default -> { }
            }
        }
        return out;
    }

    private String[] cells(Stats s, long n, long whole) {
        Config c = store.config;
        List<String> cells = new ArrayList<>();
        if (c.showCount) cells.add(Stats.compact(n));
        if (c.showPerHour) cells.add(s.perHour(n));
        if (c.showPercent) cells.add(Stats.percent(n, whole));
        return cells.toArray(new String[0]);
    }

    /** Rows with no percentage keep their columns lined up with the tier rows. */
    private Line plain(String name, Config.Row row, Stats s, long n) {
        Config c = store.config;
        List<String> cells = new ArrayList<>();
        if (c.showCount || !c.showPerHour) cells.add(Stats.compact(n));
        if (c.showPerHour) cells.add(s.perHour(n));
        if (c.showPercent) cells.add("");
        return new Line(Component.literal(name), row.color, 0, cells.toArray(new String[0]));
    }

    public void draw(GuiGraphicsExtractor g, int screenWidth, int screenHeight) {
        Config c = store.config;
        Font font = Minecraft.getInstance().font;
        Stats s = store.scoped();
        List<Line> lines = lines(s);

        // Columns are aligned from the right; "time" only uses the right-most space.
        int[] col = new int[3];
        for (Line l : lines) {
            if (l.cells.length < 2) continue;
            for (int i = 0; i < l.cells.length; i++) {
                int fromRight = l.cells.length - 1 - i;
                col[fromRight] = Math.max(col[fromRight], font.width(l.cells[i]));
            }
        }
        int w = MIN_WIDTH;
        for (Line l : lines) {
            if (l.cells.length == 0) continue; // title and last drop are cut to fit instead of stretching the panel
            int need = PAD * 2 + l.indent + font.width(l.label);
            for (int i = 0; i < l.cells.length; i++) {
                need += GAP + (l.cells.length < 2 ? font.width(l.cells[i]) : col[i]);
            }
            w = Math.max(w, need);
        }
        boolean bar = c.tierBar;
        int h = PAD + Math.max(1, lines.size()) * LINE + (bar ? 4 : 1);
        width = w;
        height = h;

        g.pose().pushMatrix();
        g.pose().translate((float) left(screenWidth), (float) top(screenHeight));
        g.pose().scale((float) c.scale, (float) c.scale);

        int alpha = (int) Math.round(c.opacity * 255) << 24;
        g.fill(0, 0, w, h, alpha);
        int y = PAD - 1;
        for (Line l : lines) {
            Component label = l.label;
            if (l.cells.length == 0 && font.width(label) > w - PAD * 2) {
                label = Component.literal(font.plainSubstrByWidth(label.getString(), w - PAD * 2 - 14) + "...")
                    .withStyle(label.getStyle());
            }
            g.text(font, label, PAD + l.indent, y, 0xFF000000 | l.color, c.textShadow);
            int right = w - PAD;
            for (int i = l.cells.length - 1; i >= 0; i--) {
                String cell = l.cells[i];
                g.text(font, cell, right - font.width(cell), y, 0xFF000000 | c.valueColor, c.textShadow);
                right -= col[l.cells.length - 1 - i] + GAP;
            }
            y += LINE;
        }
        if (bar) drawTierBar(g, s, w, h);
        g.pose().popMatrix();
    }

    /** The thin progress line under the panel, split by the share each shown tier has. */
    private void drawTierBar(GuiGraphicsExtractor g, Stats s, int w, int h) {
        int x0 = PAD;
        int x1 = w - PAD;
        int y = h - 2;
        g.fill(x0, y, x1, y + 1, 0xFF202020);
        int total = store.config.shownTotal(s);
        if (total == 0) return;
        int seen = 0;
        int from = x0;
        for (int tier = 0; tier < 6; tier++) {
            if (!store.config.tierShown(tier)) continue;
            seen += s.tiers[tier];
            int to = x0 + (int) Math.round((x1 - x0) * (double) seen / total);
            if (to > from) g.fill(from, y, to, y + 1, 0xFF000000 | store.config.tierColor(tier));
            from = to;
        }
    }
}
