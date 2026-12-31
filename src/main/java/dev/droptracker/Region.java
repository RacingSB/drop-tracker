package dev.droptracker;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.Style;

/**
 * The name of the place we are in, as the server writes it at the top of the screen. It is part of the same boss bar
 * titles as the health bar (see {@link EnergyRing}): of the text placed at the top centre, the highest line with a name.
 */
public final class Region {
    public static final class Title {
        private Component source;
        private String name = "";
        private int line;
    }

    private static final class Run {
        final int line;
        final StringBuilder text = new StringBuilder();
        double end;

        Run(int line) {
            this.line = line;
        }
    }

    static final String UNKNOWN = "Unknown place";
    /** Red code for text at the top centre. */
    private static final int TOP_CENTRE = 1;
    /** Blue codes from here on are the text's shadow, which repeats it. */
    private static final int SHADOW = 128;
    /** A wider gap than this separates two pieces of text on one line. */
    private static final double GAP = 7;
    private static final long STALE_MS = 1000;

    private final Store store;
    private final Tracker tracker;
    private final Minecraft mc = Minecraft.getInstance();
    private String name = UNKNOWN;
    private int line;
    private long at;
    private String saved;

    Region(Store store, Tracker tracker) {
        this.store = store;
        this.tracker = tracker;
    }

    void reset() {
        name = UNKNOWN;
        at = 0;
    }

    /** Stays at the last one seen while the display is hidden. */
    String name() {
        return name;
    }

    /** Called with each boss bar's title as it is drawn. */
    public void read(Component title, Title t) {
        if (!tracker.active()) return;
        if (t.source != title) {
            t.source = title;
            t.name = "";
            List<Run> runs = runs(title);
            for (Run r : runs) {
                String text = r.text.toString().strip();
                boolean better = t.name.isEmpty() || r.line < t.line || r.line == t.line && text.length() > t.name.length();
                if (better && isName(text)) {
                    t.name = text;
                    t.line = r.line;
                }
            }
            // Kept in the data file so a wrong name can be traced to what the server wrote.
            if (!runs.isEmpty() && !t.name.equals(saved)) {
                saved = t.name;
                store.text("Top of the screen", runs.stream().map(r -> r.line + ": " + r.text).toList());
            }
        }
        long now = System.currentTimeMillis();
        if (t.name.isEmpty() || now - at <= STALE_MS && t.line > line) return;
        name = t.name;
        line = t.line;
        at = now;
    }

    /** Not a health number, a level or our own name. */
    private boolean isName(String text) {
        long letters = text.chars().filter(Character::isLetter).count();
        long digits = text.chars().filter(Character::isDigit).count();
        return letters >= 4 && letters > digits && !text.contains(mc.getUser().getName());
    }

    private List<Run> runs(Component title) {
        List<Run> out = new ArrayList<>();
        double[] x = {0};
        title.visit((style, text) -> {
            int code = style.getColor() == null ? 0xFFFFFF : style.getColor().getValue();
            boolean rewind = style.getFont() instanceof FontDescription.Resource r && r.id().getPath().endsWith("rewind");
            boolean mine = !rewind && code >> 16 == TOP_CENTRE && (code & 0xFF) < SHADOW;
            for (int c : text.codePoints().toArray()) {
                double end = x[0] + mc.font.getSplitter().stringWidth(Component.literal(Character.toString(c)).setStyle(style));
                boolean art = Character.getType(c) == Character.PRIVATE_USE;
                if (mine && !art) {
                    int at = code >> 8 & 0xFF;
                    Run run = out.isEmpty() ? null : out.getLast();
                    if (run == null || run.line != at || Math.abs(x[0] - run.end) > GAP) {
                        run = new Run(at);
                        out.add(run);
                    }
                    run.text.appendCodePoint(c);
                    run.end = end;
                }
                x[0] = end;
            }
            return Optional.empty();
        }, Style.EMPTY);
        return out;
    }
}
