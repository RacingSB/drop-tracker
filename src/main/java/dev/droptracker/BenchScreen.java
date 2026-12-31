package dev.droptracker;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Live comparison of spawn rates with and without each relic, and drop tables for loot slimes and realmbinders. */
public final class BenchScreen extends Screen {
    private static final int LINE = 10;
    private static final int GREY = 0xAAAAAA;
    private static final int WHITE = 0xFFFFFF;
    private static final int HEAD = 0xFFFF55;
    private static final String[] VIEWS = {"Relics", "Slimes", "Binders", "Tablets"};
    private static final String[] TIPS = {"Rates with and without each relic", "What loot slimes drop, by tier",
        "What Mystic Realmbinders drop, by tier", "Fated tablets: how often in each place, and every one you got"};
    private static final double[] COLUMNS = {0, 0.36, 0.53, 0.65, 0.79};
    private static final double[] LOG_COLUMNS = {0, 0.19, 0.47, 0.75, 0.93};
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("MMM d  HH:mm").withZone(ZoneId.systemDefault());

    /** Up to five cells; a line with one cell runs across the page. */
    private record Line(int color, double[] at, List<String> tip, String... cells) {
        Line(int color, String... cells) {
            this(color, COLUMNS, List.of(), cells);
        }
    }

    private final Screen parent;
    private int view;
    private int tier = -1;
    private int scroll;
    private int lines;
    private boolean confirmReset;

    public BenchScreen(Screen parent) {
        super(Component.literal("Relic Test"));
        this.parent = parent;
    }

    private static Bench bench() {
        return DropTrackerMod.store.bench();
    }

    private int left() {
        return Math.max(6, width / 2 - 200);
    }

    private int right() {
        return width - left();
    }

    private int visibleLines() {
        return Math.max(1, (height - 32 - 60) / LINE);
    }

    private void button(int x, int y, int w, String label, String tip, Runnable action) {
        addRenderableWidget(Button.builder(Component.literal(label), b -> {
            action.run();
            if (minecraft.gui.screen() == this) rebuildWidgets();
        }).bounds(x, y, w, 18).tooltip(Tooltip.create(Component.literal(tip))).build());
    }

    @Override
    protected void init() {
        for (int i = 0; i < VIEWS.length; i++) {
            int v = i;
            button(left() + i * 74, 20, 70, (view == i ? "> " : "") + VIEWS[i], TIPS[i], () -> {
                view = v;
                scroll = 0;
            });
        }
        button(right() - 70, 20, 70, "Tier: " + (tier < 0 ? "All" : "T" + tier),
            "Monster tier. Comparing within one tier is the fairest test, since tiers may spawn things at different rates.", () -> {
                tier = tier < 0 ? 1 : tier == 5 ? -1 : tier + 1;
                scroll = 0;
            });
        int y = height - 24;
        String worn = bench().relic;
        button(left(), y, 180, "Wearing: " + (worn == null ? "not known yet" : worn),
            "Updates by itself when you change relic. Click only if it is wrong.", () -> {
                List<String> all = new ArrayList<>(List.of(Bench.NONE));
                for (Bench.Effect e : Bench.Effect.values()) all.add(e.relic);
                DropTrackerMod.tracker.setRelic(all.get((all.indexOf(bench().relic) + 1) % all.size()), 0);
            });
        button(left() + 184, y, 110, confirmReset ? "Really erase all?" : "Start over", "Erases the rates and drop tables on these pages. Your list of tablets is kept.", () -> {
            if (confirmReset) DropTrackerMod.store.resetBench();
            confirmReset = !confirmReset;
        });
        button(right() - 80, y, 80, "Done", "Go back", this::onClose);
    }

    static String percent(double v) {
        double p = v * 100;
        return String.format(Locale.ROOT, Math.abs(p) < 10 ? "%.1f%%" : "%.0f%%", p);
    }

    private static String signed(double v) {
        return (v >= 0 ? "+" : "") + percent(v);
    }

    private static String between(double low, double high) {
        return high > 9 ? signed(low) + " or more" : signed(low) + " to " + signed(high);
    }

    private static String per(int events, int tries) {
        return events == 0 ? "--" : "1 per " + Stats.compact(Math.round((double) tries / events));
    }

    private List<Line> build() {
        List<Line> out = new ArrayList<>();
        if (view == 0) relics(out);
        else if (view == 3) tablets(out);
        else loot(out, view == 1 ? bench().slimes : bench().binders);
        return out;
    }

    private void relics(List<Line> out) {
        for (Bench.Effect e : Bench.Effect.values()) {
            Bench.Tally with = bench().sum(e, true, tier);
            Bench.Tally without = bench().sum(e, false, tier);
            boolean dup = e == Bench.Effect.DUPLICATION;
            boolean tab = e == Bench.Effect.TABLETS;
            out.add(new Line(HEAD, e.title, dup ? "Doubled" : tab ? "Dropped" : e == Bench.Effect.ELITES ? "Full counts" : "Spawned", dup ? "Drops" : "Kills", "Rate", "95% range"));
            if (!dup) out.add(row("Without the relic", without, e));
            out.add(row(e.relic, with, e));
            double[] p = Bench.promised(e, with);
            String promise = p[0] == p[1] ? percent(p[0]) : percent(e.low) + " to " + percent(e.high);
            if (tab) {
                out.add(new Line(WHITE, "Second tablet: " + share(with) + "   Promised: " + promise));
                out.add(new Line(GREY, "Second tablet without the relic: " + share(without)));
            } else if (!dup) {
                double[] up = Bench.increase(with.events(e), with.tries(e), without.events(e), without.tries(e));
                out.add(new Line(WHITE, "Measured: " + (up == null ? "--" : signed(up[0]) + " (likely " + between(up[1], up[2]) + ")") + "   Promised: +" + promise));
            } else {
                out.add(new Line(WHITE, "Measured: " + (with.drops == 0 ? "--" : percent((double) with.dupes / with.drops)) + "   Promised: " + promise));
            }
            if (e == Bench.Effect.ELITES) {
                out.add(new Line(GREY, "Relic's boost messages: " + with.boosts + " in " + with.kills + " kills"));
            } else if (!dup && !tab) {
                int procs = e == Bench.Effect.SLIMES ? with.slimeProcs : with.binderProcs;
                int rest = with.events(e) - procs;
                out.add(new Line(GREY, "Server credited the relic for " + procs + " of " + with.events(e)
                    + (procs > 0 && rest > 0 ? ", which is " + signed((double) procs / rest) : "")));
            }
            Bench.Verdict v = bench().verdict(e, tier);
            out.add(new Line(v.color, "Result: " + v.text));
            out.add(new Line(GREY, ""));
        }
    }

    private static Line row(String name, Bench.Tally t, Bench.Effect e) {
        int n = t.tries(e);
        int k = t.events(e);
        double[] r = Bench.range(k, n);
        return new Line(GREY, name, "" + k, Stats.compact(n), e == Bench.Effect.DUPLICATION && n > 0 ? percent((double) k / n) : per(k, n),
            n == 0 ? "--" : e == Bench.Effect.DUPLICATION ? percent(r[0]) + " to " + percent(r[1])
                : Math.round(1 / Math.max(r[1], 1e-9)) + " to " + (k == 0 ? "?" : "" + Math.round(1 / r[0])));
    }

    private static String share(Bench.Tally t) {
        if (t.tablets == 0) return "no tablets yet";
        double[] r = Bench.range(t.tabletSeconds, t.tablets);
        return t.tabletSeconds + " of " + t.tablets + " drops, " + percent((double) t.tabletSeconds / t.tablets)
            + " (likely " + percent(r[0]) + " to " + percent(r[1]) + ")";
    }

    private void tablets(List<Line> out) {
        Store store = DropTrackerMod.store;
        Store.EliteProgress p = store.tablet();
        out.add(new Line(WHITE, "Kills since the last tablet: " + p.kills + (p.last > 0 ? "   The last one took: " + p.last : "")));
        out.add(new Line(GREY, ""));
        out.add(new Line(HEAD, "Location", "Dropped", "Kills", "Rate", "95% range"));
        Map<String, Bench.Tally> places = new TreeMap<>();
        bench().places.forEach((name, tiers) -> tiers.forEach((t, spot) -> {
            if (tier >= 0 && t != tier) return;
            Bench.Tally sum = places.computeIfAbsent(name, k -> new Bench.Tally());
            sum.tablets += spot.tablets;
            sum.tabletKills += spot.kills;
        }));
        places.entrySet().stream()
            .sorted(Comparator.comparingInt((Map.Entry<String, Bench.Tally> e) -> -e.getValue().tablets).thenComparingInt(e -> -e.getValue().tabletKills))
            .forEach(e -> out.add(row(e.getKey(), e.getValue(), Bench.Effect.TABLETS)));
        List<Store.Tablet> all = store.tablets().reversed().stream().filter(t -> tier < 0 || t.tier == tier).toList();
        TreeMap<String, Integer> kinds = new TreeMap<>();
        for (Store.Tablet t : all) kinds.merge((t.tier > 0 ? "T" + t.tier + " " : "") + t.name, 1, Integer::sum);
        out.add(new Line(GREY, ""));
        out.add(new Line(HEAD, "Tablet", "Collected", "", "Share", ""));
        kinds.entrySet().stream().sorted(Comparator.comparingInt(e -> -e.getValue()))
            .forEach(e -> out.add(new Line(GREY, e.getKey(), "" + e.getValue(), "", percent((double) e.getValue() / all.size()), "")));
        out.add(new Line(GREY, ""));
        out.add(new Line(HEAD, LOG_COLUMNS, List.of(), "When", "Tablet", "Location", "From", "Kills"));
        for (Store.Tablet t : all) {
            List<String> tip = new ArrayList<>(List.of(t.name));
            tip.addAll(store.text(t.name));
            tip.add("");
            tip.add(t.place);
            tip.add("Relic worn: " + (t.relic.isEmpty() ? "not known" : t.relic));
            if (t.second) tip.add("Second tablet from the same drop");
            out.add(new Line(t.tier == 0 ? GREY : store.config.tierColor(t.tier), LOG_COLUMNS, tip, TIME.format(Instant.ofEpochMilli(t.time)),
                t.name, t.place, t.mob.isEmpty() ? "--" : t.mob, t.second ? "2nd" : "" + t.kills));
        }
        if (all.isEmpty()) out.add(new Line(GREY, "None yet. Every tablet you get from now on is listed here."));
    }

    private void loot(List<Line> out, TreeMap<Integer, Bench.Loot> table) {
        for (Map.Entry<Integer, Bench.Loot> t : table.entrySet()) {
            if (tier >= 0 && t.getKey() != tier) continue;
            Bench.Loot l = t.getValue();
            out.add(new Line(t.getKey() == 0 ? WHITE : DropTrackerMod.store.config.tierColor(t.getKey()),
                (t.getKey() == 0 ? "Unknown tier" : "Tier " + t.getKey()) + ": " + l.kills + " kills measured"
                    + (l.skipped > 0 ? ", " + l.skipped + " left out" : "") + (l.empty > 0 ? ", " + l.empty + " with nothing seen" : "")));
            out.add(new Line(HEAD, "Item", "Kills with it", "Total", "Chance", "95% range"));
            l.items.entrySet().stream().sorted(Comparator.comparingInt(i -> -i.getValue().kills)).forEach(i -> {
                double[] r = Bench.range(i.getValue().kills, l.kills);
                out.add(new Line(GREY, i.getKey(), "" + i.getValue().kills, "" + i.getValue().total,
                    percent((double) i.getValue().kills / l.kills), percent(r[0]) + " to " + percent(r[1])));
            });
            out.add(new Line(GREY, ""));
        }
        if (out.isEmpty()) out.add(new Line(GREY, "Nothing recorded yet. Kill one and its drops appear here."));
    }

    private String fit(String s, int w) {
        return font.width(s) <= w ? s : font.plainSubstrByWidth(s, Math.max(0, w - 6)) + "...";
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        super.extractRenderState(g, mouseX, mouseY, delta);
        g.centeredText(font, title, width / 2, 8, 0xFFFFAA00);
        String note = view == 0
            ? bench().relic == null ? "Counting starts once your relic is known: swap it once, or set it below." : "Counts from when this version was installed. Updates live."
            : view == 3 ? "Hover over a tablet for its description and the relic you wore."
            : "Left out = something else died right beside it, so the drops could be from either.";
        g.centeredText(font, fit(note, width - 12), width / 2, 44, bench().relic == null && view == 0 ? 0xFFFF5555 : 0xFFAAAAAA);
        List<Line> all = build();
        lines = all.size();
        clampScroll();
        int n = visibleLines();
        int x = left();
        int w = right() - x;
        int top = 58;
        g.fill(x - 3, top - 3, right() + 3, top + n * LINE + 1, 0x80000000);
        for (int i = 0; i < n && scroll + i < all.size(); i++) {
            Line l = all.get(scroll + i);
            int y = top + i * LINE;
            if (!l.tip.isEmpty() && mouseX >= x && mouseX < right() && mouseY >= y - 1 && mouseY < y + LINE - 1) {
                g.fill(x - 2, y - 1, right(), y + LINE - 1, 0x40FFFFFF);
                List<Component> tip = new ArrayList<>();
                for (String s : l.tip) tip.add(Component.literal(s).withColor(tip.isEmpty() ? l.color : GREY));
                g.setComponentTooltipForNextFrame(font, tip, mouseX, mouseY);
            }
            for (int c = 0; c < l.cells.length; c++) {
                int cx = x + (int) (l.at[c] * w);
                int end = l.cells.length == 1 || c == l.cells.length - 1 ? right() : x + (int) (l.at[c + 1] * w) - 4;
                g.text(font, fit(l.cells[c], end - cx), cx, y, 0xFF000000 | l.color);
            }
        }
        if (lines > n) {
            int h = n * LINE;
            int bar = Math.max(8, h * n / lines);
            int y = top + (h - bar) * scroll / (lines - n);
            g.fill(right() + 1, y, right() + 3, y + bar, 0xFFAAAAAA);
        }
    }

    private void clampScroll() {
        scroll = Math.max(0, Math.min(scroll, lines - visibleLines()));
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
