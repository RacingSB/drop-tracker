package dev.droptracker;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.Reader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.resources.Identifier;

/**
 * Recolours the server's energy ring while health is low.
 *
 * <p>The server's HUD is boss bar titles written in its own font, moved into place by its resource pack's text shader.
 * A glyph's text colour is really a code: red says which part of the screen it belongs to, green its height, blue an
 * index into the shader's palette. The palette can only darken the server's ring art, so the ring's glyph is swapped
 * for a white one from this mod's font, and the palette index set to the wanted colour.
 */
public final class EnergyRing {
    /** Shader palette index (the legacy chat colours), name, and colour. */
    public enum Tint {
        PINK(13, 0xFF55FF), AQUA(11, 0x55FFFF), RED(12, 0xFF5555), GOLD(6, 0xFFAA00),
        GREEN(10, 0x55FF55), BLUE(9, 0x5555FF), PURPLE(5, 0xAA00AA), WHITE(15, 0xFFFFFF);

        final int index;
        final int rgb;

        Tint(int index, int rgb) {
            this.index = index;
            this.rgb = rgb;
        }
    }

    /** What was worked out for one title, kept on the boss bar until its title changes. */
    public static final class Title {
        private Component source;
        private Map<Integer, String> glyphs;
        private boolean hasRing;
        /** Fraction of the player's health bar that is filled, or NaN when this title does not carry the bar. */
        private double health;
        /** The bar's height code; the player's own bar is the topmost one. */
        private int barLine;
        private Tint tint;
        private Component recolored;
    }

    private record Piece(Style style, String text) {}

    private static final FontDescription HUD = new FontDescription.Resource(Identifier.fromNamespaceAndPath("dungeonrealms", "hud"));
    private static final FontDescription RING = new FontDescription.Resource(Identifier.fromNamespaceAndPath("droptracker", "ring"));
    private static final Identifier HUD_FILE = Identifier.fromNamespaceAndPath("dungeonrealms", "font/hud.json");
    /** Red codes: 1 + anchor * 4 for text. Anchor 0 is the top centre, 4 the crosshair. */
    private static final int TOP_CENTRE = 1;
    private static final int CROSSHAIR = 17;
    static final int FRAMES = 40;
    private static final int FIRST_CHAR = 0xE000;
    private static final long STALE_MS = 1000;
    private static final long RETRY_MS = 5000;

    private final Store store;
    private final Tracker tracker;
    private final Minecraft mc = Minecraft.getInstance();
    /** Character to art, such as "health" or "ring 12". Read from the pack, so new characters in an update are followed. */
    private Map<Integer, String> glyphs = Map.of();
    private long loadedAt;
    private double health = Double.NaN;
    private int healthLine;
    private long healthAt;

    EnergyRing(Store store, Tracker tracker) {
        this.store = store;
        this.tracker = tracker;
    }

    /** The server's pack may differ after joining or changing server. */
    void reset() {
        glyphs = Map.of();
        loadedAt = 0;
        healthAt = 0;
    }

    /** @return the title to draw in place of this one */
    public Component apply(Component name, Title t) {
        if (!store.config.ring || !tracker.active()) return name;
        load();
        if (glyphs.isEmpty()) return name;
        if (t.source != name || t.glyphs != glyphs) read(name, t);
        long now = System.currentTimeMillis();
        if (!Double.isNaN(t.health) && (now - healthAt > STALE_MS || t.barLine <= healthLine)) {
            health = t.health;
            healthLine = t.barLine;
            healthAt = now;
        }
        if (!t.hasRing || !low()) return name;
        if (t.recolored == null || t.tint != store.config.ringTint) {
            t.tint = store.config.ringTint;
            t.recolored = recolor(name, t.tint);
        }
        return t.recolored;
    }

    /** Health as a fraction: the bar at the top of the screen, or the hearts when the server is not showing it. */
    public double health() {
        if (System.currentTimeMillis() - healthAt <= STALE_MS) return health;
        return mc.player == null || mc.player.getMaxHealth() <= 0 ? 1 : mc.player.getHealth() / mc.player.getMaxHealth();
    }

    boolean low() {
        return health() < store.config.ringBelow;
    }

    private void load() {
        long now = System.currentTimeMillis();
        if (!glyphs.isEmpty() || now - loadedAt < RETRY_MS) return;
        loadedAt = now;
        var file = mc.getResourceManager().getResource(HUD_FILE);
        if (file.isEmpty()) return;
        try (Reader in = file.get().openAsReader()) {
            glyphs = parse(in);
        } catch (Exception e) {
            // An unreadable font only means the ring keeps the server's colours.
            System.err.println("[Drop Tracker] Could not read the server's HUD font: " + e);
        }
    }

    static Map<Integer, String> parse(Reader in) {
        Map<Integer, String> out = new HashMap<>();
        for (JsonElement e : JsonParser.parseReader(in).getAsJsonObject().getAsJsonArray("providers")) {
            JsonObject p = e.getAsJsonObject();
            if (!p.has("file") || !p.has("chars")) continue;
            String file = p.get("file").getAsString();
            String art = file.substring(file.lastIndexOf('/') + 1).replace(".png", "");
            boolean ring = art.equals("ring_energy") || art.equals("ring_energy_low");
            String part = !art.startsWith("top_bar_") || art.contains("overhealth") ? null
                : art.contains("_health_") ? "health" : art.contains("_track_") ? "track" : null;
            if (!ring && part == null) continue;
            int frame = 0;
            for (JsonElement row : p.getAsJsonArray("chars")) {
                for (int c : row.getAsString().codePoints().toArray()) {
                    out.put(c, ring ? "ring " + frame : part);
                    frame++;
                }
            }
        }
        return out;
    }

    private void read(Component name, Title t) {
        t.source = name;
        t.glyphs = glyphs;
        t.recolored = null;
        t.hasRing = false;
        t.health = Double.NaN;
        // Left edge, right edge of the fill, right edge of the bar, for the topmost bar in this title.
        double left = 0;
        double fill = 0;
        double right = 0;
        t.barLine = Integer.MAX_VALUE;
        double x = 0;
        for (Piece p : pieces(name)) {
            // The same characters in the "rewind" font only move the pen back, so the font has to match exactly.
            boolean hud = HUD.equals(p.style.getFont());
            int code = code(p.style);
            for (int c : p.text.codePoints().toArray()) {
                double end = x + width(c, p.style);
                String art = hud ? glyphs.get(c) : null;
                if (art != null && art.startsWith("ring ")) {
                    t.hasRing |= code >> 16 == CROSSHAIR;
                } else if (art != null && code >> 16 == TOP_CENTRE) {
                    int line = code >> 8 & 0xFF;
                    double edge = end - 1; // A glyph's width includes a 1 pixel gap after it.
                    if (line < t.barLine) {
                        t.barLine = line;
                        left = x;
                        fill = x;
                        right = edge;
                    }
                    if (line == t.barLine) {
                        left = Math.min(left, x);
                        right = Math.max(right, edge);
                        if (art.equals("health")) fill = Math.max(fill, edge);
                    }
                }
                x = end;
            }
        }
        if (right > left) t.health = Math.max(0, fill - left) / (right - left);
    }

    private Component recolor(Component name, Tint tint) {
        MutableComponent out = Component.empty();
        for (Piece p : pieces(name)) {
            int code = code(p.style);
            if (!HUD.equals(p.style.getFont()) || code >> 16 != CROSSHAIR) {
                out.append(Component.literal(p.text).setStyle(p.style));
                continue;
            }
            // Keep the palette's half-opacity and shadow bits.
            Style tinted = p.style.withFont(RING).withColor(code & 0xFFFFC0 | tint.index);
            for (int c : p.text.codePoints().toArray()) {
                String art = glyphs.get(c);
                int frame = art != null && art.startsWith("ring ") ? Integer.parseInt(art.substring(5)) : 0;
                int mine = FIRST_CHAR + frame;
                // Frame 0 is the empty track. A different width would push the rest of the HUD out of place.
                boolean swap = frame > 0 && frame <= FRAMES && width(mine, tinted) == width(c, p.style);
                out.append(Component.literal(Character.toString(swap ? mine : c)).setStyle(swap ? tinted : p.style));
            }
        }
        return out;
    }

    private static List<Piece> pieces(Component name) {
        List<Piece> out = new ArrayList<>();
        name.visit((style, text) -> {
            out.add(new Piece(style, text));
            return Optional.empty();
        }, Style.EMPTY);
        return out;
    }

    private static int code(Style style) {
        TextColor color = style.getColor();
        return color == null ? 0xFFFFFF : color.getValue();
    }

    private float width(int c, Style style) {
        return mc.font.getSplitter().stringWidth(Component.literal(Character.toString(c)).setStyle(style));
    }
}
