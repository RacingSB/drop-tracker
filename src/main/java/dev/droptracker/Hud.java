package dev.droptracker;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.Reader;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;

/**
 * Reads the icons the server draws with its own fonts: our status effects and ring gauges from the boss bar titles
 * (see {@link EnergyRing}), and a monster's status effects from its nameplate.
 */
public final class Hud {
    public static final class Title {
        private Component source;
        private Map<Integer, String> art;
        private final Set<String> effects = new LinkedHashSet<>();
        private final Map<String, Integer> rings = new HashMap<>();
    }

    private static final Identifier HUD = Identifier.fromNamespaceAndPath("dungeonrealms", "hud");
    private static final long STALE_MS = 500;
    private static final long RETRY_MS = 5000;

    private final Store store;
    private final Tracker tracker;
    private final Minecraft mc = Minecraft.getInstance();
    private Map<Integer, String> hud = Map.of();
    private Map<Integer, String> plates = Map.of();
    private long loadedAt;
    /** When each effect was last on screen. */
    private final Map<String, Long> effects = new HashMap<>();
    private final TreeMap<String, Integer> rings = new TreeMap<>();
    private long ringsAt;

    Hud(Store store, Tracker tracker) {
        this.store = store;
        this.tracker = tracker;
    }

    void reset() {
        hud = Map.of();
        plates = Map.of();
        loadedAt = 0;
        effects.clear();
        rings.clear();
    }

    private void load() {
        long now = System.currentTimeMillis();
        if (!hud.isEmpty() || now - loadedAt < RETRY_MS) return;
        loadedAt = now;
        plates = read("font/nameplate.json");
        hud = read("font/hud.json");
    }

    private Map<Integer, String> read(String path) {
        var file = mc.getResourceManager().getResource(Identifier.fromNamespaceAndPath("dungeonrealms", path));
        if (file.isEmpty()) return Map.of();
        try (Reader in = file.get().openAsReader()) {
            return parse(in);
        } catch (Exception e) {
            System.err.println("[Drop Tracker] Could not read the server's font " + path + ": " + e);
            return Map.of();
        }
    }

    /** Characters that are a status effect ("slowness") or one frame of a gauge ("ring_energy 12"). */
    static Map<Integer, String> parse(Reader in) {
        Map<Integer, String> out = new HashMap<>();
        for (JsonElement e : JsonParser.parseReader(in).getAsJsonObject().getAsJsonArray("providers")) {
            JsonObject p = e.getAsJsonObject();
            if (!p.has("file") || !p.has("chars")) continue;
            String file = p.get("file").getAsString();
            String art = file.substring(file.lastIndexOf('/') + 1).replace(".png", "");
            boolean ring = art.startsWith("ring_");
            if (!ring && !art.startsWith("effect_")) continue;
            int frame = 0;
            for (JsonElement row : p.getAsJsonArray("chars")) {
                for (int c : row.getAsString().codePoints().toArray()) {
                    out.put(c, ring ? art + " " + frame++ : art.substring(7));
                }
            }
        }
        return out;
    }

    private static boolean font(Style style, Identifier id) {
        return style.getFont() instanceof FontDescription.Resource r && r.id().equals(id);
    }

    /** Called with each boss bar's title as it is drawn. */
    public void read(Component title, Title t) {
        if (!store.config.combat || !tracker.active()) return;
        load();
        if (hud.isEmpty()) return;
        if (t.source != title || t.art != hud) {
            t.source = title;
            t.art = hud;
            t.effects.clear();
            t.rings.clear();
            title.visit((style, text) -> {
                if (font(style, HUD)) {
                    text.codePoints().forEach(c -> {
                        String art = hud.get(c);
                        if (art == null) return;
                        int space = art.indexOf(' ');
                        if (space < 0) t.effects.add(art);
                        else t.rings.merge(art.substring(0, space), Integer.parseInt(art.substring(space + 1)), Math::max);
                    });
                }
                return Optional.empty();
            }, Style.EMPTY);
        }
        long now = System.currentTimeMillis();
        for (String e : t.effects) effects.put(e, now);
        if (!t.rings.isEmpty()) {
            rings.clear();
            rings.putAll(t.rings);
            ringsAt = now;
        }
    }

    /** Our own status effects right now. */
    List<String> effects() {
        long now = System.currentTimeMillis();
        effects.values().removeIf(at -> now - at > STALE_MS);
        return List.copyOf(new TreeSet<>(effects.keySet()));
    }

    /** Frame each gauge is on, such as energy; empty while the display is hidden. */
    Map<String, Integer> rings() {
        return System.currentTimeMillis() - ringsAt > STALE_MS ? Map.of() : rings;
    }

    /** Adds the status effects shown in one piece of nameplate text. */
    void plateEffects(Component text, Set<String> out) {
        load();
        text.visit((style, part) -> {
            // Not by font: the server does not always name it here, and these characters are used for nothing else.
            part.codePoints().forEach(c -> {
                String art = plates.get(c);
                if (art != null) out.add(art);
            });
            return Optional.empty();
        }, Style.EMPTY);
    }
}
