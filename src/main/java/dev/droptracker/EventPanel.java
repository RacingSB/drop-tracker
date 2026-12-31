package dev.droptracker;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.sounds.SoundEvents;

/** Countdown for every world event announced in chat, styled like the main panel. */
public final class EventPanel extends Movable {
    private static final int LINE = 8;
    private static final int PAD = 3;
    private static final int GAP = 8;
    private static final int MIN_WIDTH = 100;

    private record Line(Component label, int color, int indent, String time, int timeColor) {}

    private final Store store;
    public final Events events = new Events();

    public EventPanel(Store store) {
        this.store = store;
    }

    @Override protected double x() { return store.config.eventX; }
    @Override protected double y() { return store.config.eventY; }
    @Override protected double scale() { return store.config.eventScale; }
    @Override protected void setScale(double scale) { store.config.eventScale = scale; }

    @Override
    protected void setPosition(double x, double y) {
        store.config.eventX = x;
        store.config.eventY = y;
    }

    /** @return false to keep the line out of chat */
    public boolean onChat(String text) {
        Config c = store.config;
        Events.Seen seen = events.onChat(text, System.currentTimeMillis());
        if (seen == Events.Seen.NEW && c.events && c.eventSound
            && events.running(System.currentTimeMillis()).stream().anyMatch(e -> text.contains(e.place()) && shown(e))) {
            Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_PLING, 1.5f));
        }
        return !(seen == Events.Seen.REPEAT && c.events && c.eventHideChat);
    }

    private boolean shown(Events.Event e) {
        Config.Row row = store.config.eventRow(e.kind());
        return row.visible && (e.level() == 0 || e.level() >= store.config.eventMinLevel);
    }

    public void draw(GuiGraphicsExtractor g, int screenWidth, int screenHeight) {
        long now = System.currentTimeMillis();
        List<Events.Event> list = new ArrayList<>(events.running(now));
        list.removeIf(e -> !shown(e));
        if (!list.isEmpty() || store.config.eventShowEmpty) draw(g, list, now, screenWidth, screenHeight);
    }

    @Override
    public void drawPreview(GuiGraphicsExtractor g, int screenWidth, int screenHeight) {
        long now = System.currentTimeMillis();
        List<Events.Event> list = new ArrayList<>(events.running(now));
        list.removeIf(e -> !shown(e));
        if (list.isEmpty()) {
            list.add(new Events.Event(Events.GATEWAY, "Great Forge of Avalon", 95, "Exquisite", now + 862_000, false));
            list.add(new Events.Event(Events.HOT_ZONE, "Al Sahra", 0, "", now + 2_546_000, false));
        }
        draw(g, list, now, screenWidth, screenHeight);
    }

    private List<Line> lines(List<Events.Event> list, long now) {
        Config c = store.config;
        List<Line> out = new ArrayList<>();
        if (c.eventTitle) out.add(new Line(Component.literal("EVENTS").withStyle(Style.EMPTY.withBold(true)), 0xFFAA00, 0, "", 0));
        if (list.isEmpty()) out.add(new Line(Component.literal("None right now"), 0xAAAAAA, 0, "", 0));
        for (Events.Event e : list.subList(0, Math.min(list.size(), c.eventMax))) {
            long left = e.ends() - now;
            String time = left <= 0 ? "soon" : (e.rough() ? "~" : "") + Stats.duration(left);
            boolean ending = c.eventWarnMinutes > 0 && left < c.eventWarnMinutes * 60_000L;
            int timeColor = ending ? 0xFF5555 : c.valueColor;
            String name = Config.rowName(e.kind()) + (e.level() > 0 ? " Lv " + e.level() : "");
            int color = c.eventRow(e.kind()).color;
            if (e.place().isEmpty()) {
                out.add(new Line(Component.literal(name), color, 0, time, timeColor));
            } else if (c.eventCompact) {
                out.add(new Line(Component.literal(e.place() + (e.level() > 0 ? " " + e.level() : "")), color, 0, time, timeColor));
            } else {
                out.add(new Line(Component.literal(name), color, 0, time, timeColor));
                out.add(new Line(Component.literal(e.place()), 0xFFFFFF, 4, "", 0));
            }
        }
        return out;
    }

    private void draw(GuiGraphicsExtractor g, List<Events.Event> list, long now, int screenWidth, int screenHeight) {
        Config c = store.config;
        Font font = Minecraft.getInstance().font;
        List<Line> lines = lines(list, now);
        int w = MIN_WIDTH;
        for (Line l : lines) {
            w = Math.max(w, PAD * 2 + l.indent + font.width(l.label) + (l.time.isEmpty() ? 0 : GAP + font.width(l.time)));
        }
        int h = PAD + lines.size() * LINE + 1;
        width = w;
        height = h;
        g.pose().pushMatrix();
        g.pose().translate((float) left(screenWidth), (float) top(screenHeight));
        g.pose().scale((float) scale(), (float) scale());
        g.fill(0, 0, w, h, (int) Math.round(c.eventOpacity * 255) << 24);
        int y = PAD - 1;
        for (Line l : lines) {
            g.text(font, l.label, PAD + l.indent, y, 0xFF000000 | l.color, c.textShadow);
            g.text(font, l.time, w - PAD - font.width(l.time), y, 0xFF000000 | l.timeColor, c.textShadow);
            y += LINE;
        }
        g.pose().popMatrix();
    }
}
