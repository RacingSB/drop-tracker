package dev.droptracker;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** This session's damage: totals, by monster, by weapon, and hit by hit. */
public final class CombatScreen extends Screen {
    private static final int LINE = 11;
    private static final int GREY = 0xAAAAAA;
    private static final int WHITE = 0xFFFFFF;
    private static final int HEAD = 0xFFFF55;
    private static final String[] VIEWS = {"Overview", "Procs", "Monsters", "Weapons", "Hits"};
    private static final String[] TIPS = {"Damage per second, average hit and where your damage comes from",
        "How often each enchantment triggers and how hard those hits are",
        "Damage by monster, most first", "Compare the weapons you used this session", "Your last 500 hits, newest first"};
    private static final double[] TABLE = {0, 0.40, 0.52, 0.64, 0.76, 0.88};
    private static final double[] SUMMARY = {0, 0.40, 0.60, 0.80};
    private static final double[] HITS = {0, 0.13, 0.25, 0.62, 0.87};
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault());

    /** A line with one cell runs across the page. */
    private record Line(int color, double[] at, String... cells) {}

    private final Screen parent;
    private int view;
    private int scroll;
    private int lines;

    public CombatScreen(Screen parent) {
        super(Component.literal("Combat"));
        this.parent = parent;
    }

    private static CombatStats stats() {
        return DropTrackerMod.combat.stats;
    }

    private static Config c() {
        return DropTrackerMod.store.config;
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
        int y = height - 24;
        button(left(), y, 90, "Logging: " + (c().combat ? "ON" : "OFF"), "Record your hits in the background", () -> c().combat = !c().combat);
        button(left() + 94, y, 130, "Damage in chat: " + (c().combatHideChat ? "Hidden" : "Shown"),
            "The server's damage messages have to be on in /toggles. Hidden keeps them out of your chat; they are still recorded.",
            () -> c().combatHideChat = !c().combatHideChat);
        button(left() + 228, y, 70, "Clear", "Zero these pages. The log files are kept.", () -> stats().clear());
        button(right() - 80, y, 80, "Done", "Save and go back", this::onClose);
    }

    private static String num(long n) {
        return n < 0 ? "--" : String.format(Locale.ROOT, "%,d", n);
    }

    private static String percent(double v) {
        return String.format(Locale.ROOT, "%.1f%%", v * 100);
    }

    private static String typeName(CombatStats.Type t) {
        return switch (t) {
            case NORMAL -> "Normal hits";
            case CRIT -> "Critical hits";
            case ABILITY -> "Death's Grasp";
            case THORNS -> "Thorns";
            case REFLECT -> "Reflect";
            case OTHER -> "Other";
        };
    }

    private static int typeColor(CombatStats.Type t) {
        return switch (t) {
            case CRIT -> 0xFFAA00;
            case ABILITY -> 0xFF55FF;
            case THORNS, REFLECT -> 0x55FFFF;
            default -> WHITE;
        };
    }

    private List<Line> build() {
        List<Line> out = new ArrayList<>();
        CombatStats s = stats();
        if (s.all.damage == 0) {
            out.add(new Line(GREY, TABLE, "No hits recorded yet this session."));
            return out;
        }
        switch (view) {
            case 0 -> overview(out, s);
            case 1 -> procs(out, s);
            case 2 -> table(out, "Monster", s.mobs);
            case 3 -> table(out, "Weapon", s.weapons);
            default -> {
                out.add(new Line(HEAD, HITS, "Time", "Damage", "What happened", "Monster", "HP left"));
                for (CombatStats.Hit h : s.recent) {
                    out.add(new Line(h.type() == CombatStats.Type.NORMAL && !h.procs().isEmpty() ? 0x55FF55 : typeColor(h.type()), HITS, TIME.format(Instant.ofEpochMilli(h.time())), num(h.damage()),
                        what(h), h.mob(), h.hp() == 0 ? "Dead" : num(h.hp())));
                }
            }
        }
        return out;
    }

    private static String what(CombatStats.Hit h) {
        String s = h.procs().isEmpty() ? typeName(h.type()).replace(" hits", "").replace("Critical", "Crit") : String.join(" + ", h.procs());
        if (h.splash()) s = s.replaceFirst("^Cleave", "Cleave splash");
        return h.effect().isEmpty() ? s : s + ", " + h.effect();
    }

    private static void procs(List<Line> out, CombatStats s) {
        long plain = s.plain.average();
        out.add(new Line(HEAD, SUMMARY, "Triggered", "Times", "How often", "Avg hit when alone"));
        out.add(new Line(WHITE, SUMMARY, "Nothing (plain hit)", num(s.plain.alone), "", num(plain)));
        s.procs.entrySet().stream().sorted(Comparator.comparingInt(e -> -e.getValue().times)).forEach(e -> {
            CombatStats.Proc p = e.getValue();
            boolean cleave = e.getKey().equals("Cleave");
            int of = cleave ? s.attacks : s.all.hits;
            long avg = p.average();
            String more = avg < 0 || plain <= 0 || cleave ? "" : String.format(Locale.ROOT, " (%+.0f%%)", (avg * 100.0 / plain) - 100);
            out.add(new Line(0x55FF55, SUMMARY, e.getKey(), num(p.times), of == 0 ? "--" : percent((double) p.times / of), num(avg) + (cleave ? " total" : more)));
        });
        if (!s.others.isEmpty()) {
            out.add(new Line(GREY, SUMMARY, ""));
            out.add(new Line(HEAD, SUMMARY, "Ailments, blocks and dodges", "Times", "", ""));
            s.others.entrySet().stream().sorted(Comparator.comparingInt(e -> -e.getValue()))
                .forEach(e -> out.add(new Line(WHITE, SUMMARY, e.getKey(), num(e.getValue()), "", "")));
        }
    }

    private static void overview(List<Line> out, CombatStats s) {
        CombatStats.Sum a = s.all;
        out.add(new Line(HEAD, SUMMARY, "Damage per second", "Average hit", "Biggest hit", "Crit rate"));
        out.add(new Line(WHITE, SUMMARY, num(a.dps()), num(a.average()), num(a.best), percent(a.critRate())));
        out.add(new Line(GREY, SUMMARY, ""));
        out.add(new Line(HEAD, SUMMARY, "Total damage", "Hits", "Kills", "Time fighting"));
        out.add(new Line(WHITE, SUMMARY, num(a.damage), num(a.hits), num(a.kills), Stats.duration(a.activeMs)));
        out.add(new Line(GREY, SUMMARY, ""));
        out.add(new Line(HEAD, SUMMARY, "Where it came from", "Damage", "Share", "Average"));
        s.types.entrySet().stream().sorted(Comparator.comparingLong(e -> -e.getValue()[1])).forEach(e -> out.add(
            new Line(typeColor(e.getKey()), SUMMARY, typeName(e.getKey()), num(e.getValue()[1]),
                percent((double) e.getValue()[1] / a.damage), num(e.getValue()[1] / e.getValue()[0]))));
    }

    private static void table(List<Line> out, String what, Map<String, CombatStats.Sum> rows) {
        out.add(new Line(HEAD, TABLE, what, "DPS", "Avg hit", "Biggest", "Crits", what.equals("Monster") ? "Most HP" : "Hits"));
        rows.entrySet().stream().sorted(Comparator.comparingLong(e -> -e.getValue().damage)).forEach(e -> {
            CombatStats.Sum v = e.getValue();
            out.add(new Line(WHITE, TABLE, e.getKey(), num(v.dps()), num(v.average()), num(v.best), percent(v.critRate()),
                num(what.equals("Monster") ? v.mostHp : v.hits)));
        });
    }

    private String fit(String s, int w) {
        return font.width(s) <= w ? s : font.plainSubstrByWidth(s, Math.max(0, w - 6)) + "...";
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        super.extractRenderState(g, mouseX, mouseY, delta);
        g.centeredText(font, title, width / 2, 8, 0xFFFFAA00);
        boolean missing = c().combat && DropTrackerMod.combat.messagesMissing();
        String note = !c().combat ? "Logging is off." : missing ? "No damage messages from the server. Turn them on in /toggles."
            : "This session. Every hit is also saved to config/droptracker/combat.";
        g.centeredText(font, fit(note, width - 12), width / 2, 44, missing || !c().combat ? 0xFFFF5555 : 0xFFAAAAAA);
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
            if (l.color != HEAD && (scroll + i) % 2 == 0) g.fill(x - 2, y - 1, right(), y + LINE - 1, 0x18FFFFFF);
            for (int col = 0; col < l.cells.length; col++) {
                int cx = x + (int) (l.at[col] * w);
                int end = l.cells.length == 1 || col == l.cells.length - 1 ? right() : x + (int) (l.at[col + 1] * w) - 4;
                g.text(font, fit(l.cells[col], end - cx), cx, y, 0xFF000000 | l.color);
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
        DropTrackerMod.store.saveConfig();
        minecraft.gui.setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
