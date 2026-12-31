package dev.droptracker;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Pattern;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Writes everything the client can see about our fights to config/droptracker/combat/, one JSON object per line and
 * one file per day. "k" says what a line is: hit, proc, swing, gear, mob, key, chat, open, screen or place.
 */
public final class CombatLog {
    private static final Logger LOG = LoggerFactory.getLogger("droptracker");
    private static final double NEAR = 8;
    /** Chat worth keeping next to the hits: abilities, cooldowns, elites and deaths. */
    private static final Pattern CHAT = Pattern.compile(" has activated | is on cooldown | has spawned from | has been killed\\.$|(?i)you (have )?died|out of energy");
    /** Text found on the server's skill tree and stats pages. */
    private static final Pattern PAGE = Pattern.compile("(?i)skill|to pick it|^current: |^next level: |base value|^cooldown: \\d|critical (hit|power)|vs\\.? (monsters|elites)");

    private final Store store;
    private final Tracker tracker;
    private final Path dir;
    private final Minecraft mc = Minecraft.getInstance();
    private final Gson gson = new GsonBuilder().disableHtmlEscaping().create();
    public final CombatStats stats = new CombatStats();
    private final Set<Integer> described = new HashSet<>();
    private final Set<String> pages = new HashSet<>();
    private StringBuilder pending = new StringBuilder();
    private CompletableFuture<Void> writing = CompletableFuture.completedFuture(null);
    private String gear = "";
    private String place = "";
    private String opened = "";
    private int gearId;
    private int tick;
    private boolean swapDown;
    private boolean dropDown;
    /** Attacks since the server last sent a damage line; many means its damage messages are off. */
    private int unanswered;

    CombatLog(Store store, Tracker tracker, Path dir) {
        this.store = store;
        this.tracker = tracker;
        this.dir = dir.resolve("combat");
    }

    private boolean on() {
        return store.config.combat && tracker.active();
    }

    public boolean messagesMissing() {
        return unanswered > 15;
    }

    private Map<String, Object> line(String kind) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("t", System.currentTimeMillis());
        m.put("k", kind);
        return m;
    }

    private void write(Map<String, Object> line) {
        pending.append(gson.toJson(line)).append('\n');
    }

    /** What decides how hard we hit, at this moment. */
    private void self(Map<String, Object> m) {
        m.put("tick", mc.level.getGameTime());
        m.put("gear", gearId);
        m.put("health", Math.round(DropTrackerMod.ring.health() * 1000) / 1000.0);
        m.put("effects", DropTrackerMod.hud.effects());
        if (!DropTrackerMod.hud.rings().isEmpty()) m.put("rings", new LinkedHashMap<>(DropTrackerMod.hud.rings()));
    }

    // ---- what happens ----

    /** @return true if this was one of the server's damage or proc lines */
    boolean onChat(String text) {
        if (!on()) return false;
        CombatStats.Event event = stats.read(text, System.currentTimeMillis(), mc.level.getGameTime(), weapon());
        if (event != null && event.hit() == null) {
            Map<String, Object> m = line("proc");
            m.put("name", event.proc());
            m.put("text", text);
            m.put("tick", mc.level.getGameTime());
            write(m);
            return true;
        }
        if (event == null) {
            if (!text.startsWith("<") && text.length() < 200 && CHAT.matcher(text).find()) {
                Map<String, Object> m = line("chat");
                m.put("text", text);
                write(m);
            }
            return false;
        }
        unanswered = 0;
        CombatStats.Hit h = event.hit();
        if (h.target().contains(mc.getUser().getName())) return true;
        checkGear();
        stats.add(h);
        Map<String, Object> m = line("hit");
        m.put("dmg", h.damage());
        m.put("type", h.type().name());
        if (!h.symbol().isEmpty()) m.put("symbol", h.symbol());
        if (!h.source().isEmpty()) m.put("source", h.source());
        if (!h.procs().isEmpty()) m.put("procs", h.procs());
        if (h.splash()) m.put("splash", true);
        m.put("mob", h.target());
        m.put("hp", h.hp());
        self(m);
        write(m);
        return true;
    }

    public void onAttack(Entity target) {
        if (!on() || !Tracker.isMob(target)) return;
        unanswered++;
        checkGear();
        describe((LivingEntity) target);
        Map<String, Object> m = line("swing");
        m.put("id", target.getId());
        m.put("mob", name(target));
        m.put("mobEffects", plateEffects(target));
        m.put("distance", Math.round(target.distanceTo(mc.player) * 10) / 10.0);
        List<Map<String, Object>> near = new ArrayList<>();
        for (Entity e : mc.level.getEntities(target, target.getBoundingBox().inflate(NEAR))) {
            if (!Tracker.isMob(e) || ((LivingEntity) e).isDeadOrDying()) continue;
            Map<String, Object> n = new LinkedHashMap<>();
            n.put("id", e.getId());
            n.put("mob", name(e));
            n.put("away", Math.round(e.distanceTo(target) * 10) / 10.0);
            Set<String> effects = plateEffects(e);
            if (!effects.isEmpty()) n.put("effects", effects);
            near.add(n);
        }
        m.put("near", near);
        m.put("sprinting", mc.player.isSprinting());
        self(m);
        write(m);
    }

    void onTick() {
        if (++tick % 100 == 0) flush();
        if (!on()) return;
        boolean swap = mc.gui.screen() == null && mc.options.keySwapOffhand.isDown();
        boolean drop = mc.gui.screen() == null && mc.options.keyDrop.isDown();
        if (swap && !swapDown) key("ability");
        if (drop && !dropDown) key("dash");
        swapDown = swap;
        dropDown = drop;
        if (tick % 20 != 0) return;
        checkGear();
        checkPage();
        String now = DropTrackerMod.region.name();
        if (!now.equals(place)) {
            place = now;
            Map<String, Object> m = line("place");
            m.put("name", now);
            write(m);
        }
        if (tick % 200 == 0) described.removeIf(id -> mc.level.getEntity(id) == null);
    }

    private void key(String what) {
        Map<String, Object> m = line("key");
        m.put("key", what);
        self(m);
        write(m);
    }

    // ---- gear and pages ----

    private String weapon() {
        ItemStack s = mc.player.getMainHandItem();
        return s.isEmpty() ? "Bare hands" : TierRules.strip(s.getHoverName().getString()).strip();
    }

    private static Map<String, Object> item(ItemStack s) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", TierRules.strip(s.getHoverName().getString()).strip());
        m.put("item", BuiltInRegistries.ITEM.getKey(s.getItem()).getPath());
        // Without durability, which changes with every hit.
        m.put("lore", Tracker.lore(s).stream().filter(l -> !l.isBlank() && !l.toLowerCase(java.util.Locale.ROOT).contains("durability")).toList());
        return m;
    }

    /** Hits only carry a number; the gear it stands for is written once each time it changes. */
    private void checkGear() {
        Map<String, Object> worn = new LinkedHashMap<>();
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            ItemStack s = mc.player.getItemBySlot(slot);
            if (!s.isEmpty()) worn.put(slot.getName(), item(s));
        }
        // The server shows worn trinkets in the inventory's crafting slots.
        List<Object> trinkets = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            ItemStack s = mc.player.inventoryMenu.getSlot(i).getItem();
            if (!s.isEmpty()) trinkets.add(item(s));
        }
        worn.put("trinkets", trinkets);
        String print = gson.toJson(worn);
        if (print.equals(gear)) return;
        gear = print;
        gearId++;
        Map<String, Object> m = line("gear");
        m.put("id", gearId);
        m.put("worn", worn);
        write(m);
    }

    /** Keeps the skill tree and stats pages when they are opened, with the slot each entry is in. */
    private void checkPage() {
        String open = mc.gui.screen() == null ? "" : mc.gui.screen().getClass().getSimpleName() + ": " + mc.gui.screen().getTitle().getString();
        if (!open.equals(opened)) {
            opened = open;
            if (!open.isEmpty() && !(mc.gui.screen() instanceof InventoryScreen)) {
                Map<String, Object> m = line("open");
                m.put("screen", open);
                write(m);
            }
        }
        if (mc.gui.screen() instanceof InventoryScreen || !(mc.gui.screen() instanceof AbstractContainerScreen<?> screen)) return;
        List<Object> items = new ArrayList<>();
        boolean wanted = false;
        for (Slot slot : mc.player.containerMenu.slots) {
            ItemStack s = slot.getItem();
            if (s.isEmpty() || slot.container == mc.player.getInventory()) continue;
            Map<String, Object> i = item(s);
            i.put("slot", slot.index);
            items.add(i);
            wanted |= Tracker.lore(s).stream().anyMatch(l -> PAGE.matcher(l.strip()).find());
        }
        if (!wanted || !pages.add(gson.toJson(items))) return;
        Map<String, Object> m = line("screen");
        m.put("title", screen.getTitle().getString());
        m.put("items", items);
        write(m);
    }

    // ---- monsters ----

    /** What a monster is and wears, the first time we hit it. */
    private void describe(LivingEntity e) {
        if (!described.add(e.getId())) return;
        Map<String, Object> m = line("mob");
        m.put("id", e.getId());
        m.put("mob", name(e));
        Map<String, Object> worn = new LinkedHashMap<>();
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            ItemStack s = e.getItemBySlot(slot);
            if (!s.isEmpty()) worn.put(slot.getName(), item(s));
        }
        m.put("worn", worn);
        List<String> plate = new ArrayList<>();
        for (Entity p : plates(e)) plate.add(Tracker.tagText(p).getString());
        m.put("plate", plate);
        write(m);
    }

    /** Its nameplate rides on it, or else floats above it; in a crowd only the one straight above is its own. */
    private List<Entity> plates(Entity e) {
        List<Entity> riding = e.getPassengers().stream().filter(p -> p instanceof Display.TextDisplay).toList();
        if (!riding.isEmpty()) return riding;
        List<Entity> above = new ArrayList<>();
        for (Entity p : mc.level.getEntities(e, e.getBoundingBox().inflate(0.3, 1.5, 0.3))) {
            double x = p.getX() - e.getX();
            double z = p.getZ() - e.getZ();
            if (p instanceof Display.TextDisplay && x * x + z * z < 0.1) above.add(p);
        }
        return above;
    }

    private Set<String> plateEffects(Entity e) {
        Set<String> out = new TreeSet<>();
        for (Entity p : plates(e)) DropTrackerMod.hud.plateEffects(Tracker.tagText(p), out);
        DropTrackerMod.hud.plateEffects(Tracker.tagText(e), out);
        return out;
    }

    /** The readable part of its name tag. */
    private String name(Entity e) {
        Set<String> parts = new java.util.LinkedHashSet<>();
        for (Entity p : plates(e)) parts.add(TierRules.strip(Tracker.tagText(p).getString()));
        parts.removeIf(String::isBlank);
        if (parts.isEmpty()) parts.add(Tracker.tag(e));
        return String.join(" ", parts).replaceAll("[\\p{Co}\\p{Cntrl}]+", " ").replaceAll("\\s+", " ").strip();
    }

    // ---- file ----

    /** Off the game's thread, so the disk cannot cause a stutter. */
    void flush() {
        if (pending.isEmpty() || !writing.isDone()) return;
        String text = pending.toString();
        pending = new StringBuilder();
        writing = CompletableFuture.runAsync(() -> append(text));
    }

    void flushNow() {
        writing.join();
        if (!pending.isEmpty()) append(pending.toString());
        pending = new StringBuilder();
    }

    private void append(String text) {
        try {
            Files.createDirectories(dir);
            Path file = dir.resolve(LocalDate.now() + ".jsonl");
            Files.writeString(file, text, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            LOG.error("Could not write the combat log", e);
        }
    }

    /** After joining, the gear is written again so that its number is never one from an earlier run. */
    void reset() {
        gear = "";
        place = "";
        described.clear();
        pages.clear();
        unanswered = 0;
        write(line("join"));
    }
}
