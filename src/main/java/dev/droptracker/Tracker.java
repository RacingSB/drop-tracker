package dev.droptracker;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;

/** Watches what the client already sees and turns it into drops and kills. Runs entirely on the client thread. */
public final class Tracker {
    private static final Pattern DROPPED = Pattern.compile("^\\W*([^:]+?) dropped: SHOW");
    private static final Pattern GEMS = Pattern.compile("^\\s+\\+?(\\d+)G\\s*$");
    private static final Pattern SHARDS = Pattern.compile("^(\\d+) portal shards fall from ");
    private static final Pattern ELITE_SPAWN = Pattern.compile("^([^:<>\\[\\]]+?) has spawned from (\\S+) at \\[");
    private static final Pattern ELITE_KILL = Pattern.compile("^([^:<>\\[\\]]+?) has been killed\\.$");
    private static final String BINDER_NAME = "Mystic Realmbinder";
    private static final Pattern BINDER = Pattern.compile("^(?:(Your relic modifier resulted in a |\\d+ portal shards fall from )|(?:\\d+ .{0,3}DMG(?: \\(\\w+\\))? -> ))\\W*Mystic Realmbinder\\b");
    private static final String SLIME_NAME = "Loot Slime";
    private static final Pattern SPECIAL_LOOT = Pattern.compile("^\\d+ portal shards fall from \\W*((?:\\w+ )*Loot Slime|Mystic Realmbinder)\\.$");
    private static final String RELIC = "(None|Relic of [A-Za-z' ]+)";
    private static final Pattern RELIC_SWAP = Pattern.compile("^" + RELIC + " -> " + RELIC + "$");
    private static final String PROC = "Your relic modifier ";
    private static final Pattern PERCENT = Pattern.compile("(\\d+(?:\\.\\d+)?)%");
    private static final Pattern LEGACY_COLOR = Pattern.compile("(?i)§([0-9a-f])");
    private static final int[] LEGACY = {
        0x000000, 0x0000AA, 0x00AA00, 0x00AAAA, 0xAA0000, 0xAA00AA, 0xFFAA00, 0xAAAAAA,
        0x555555, 0x5555FF, 0x55FF55, 0x55FFFF, 0xFF5555, 0xFF55FF, 0xFFFF55, 0xFFFFFF};

    /** After joining or changing world the server refills the inventory; nothing seen in this window is a drop. */
    private static final int BASELINE_TICKS = 100;
    private static final long KILL_CREDIT_MS = 15_000;
    private static final long VANISH_CREDIT_MS = 1_500;
    private static final long SIGHTING_MS = 120_000;
    /** The server may rewrite an item's text just after handing it over. */
    private static final long REWRITE_MS = 10_000;
    private static final long ELITE_MS = 600_000;
    private static final double NEARBY = 24;
    private static final int MAX_OWNED = 5000;

    private record Gear(int tier, String name, List<String> lore, String print, ItemStack stack) {}
    /** One drop, however many times we notice it: announced in chat, taken off the ground, turning up in a slot. */
    private static final class Sighting {
        Gear gear;
        String mob = "";
        final long time = System.currentTimeMillis();
        long heldAt;
        boolean announced;
        Store.Drop drop;
    }
    private static final class Target {
        final LivingEntity entity;
        long lastHit;
        LootWatcher.Kind kind;
        int tier;
        Target(LivingEntity e) { entity = e; }
    }

    private final Store store;
    private final LootWatcher loot;
    private final TabletWatcher tablets;
    private final Popup popup;
    private final Minecraft mc = Minecraft.getInstance();
    private final LinkedHashSet<String> owned = new LinkedHashSet<>();
    private final ArrayDeque<Sighting> sightings = new ArrayDeque<>();
    private final Map<Integer, Target> targets = new HashMap<>();
    private final Set<Integer> dead = new HashSet<>();
    private ClientLevel level;
    private int baseline;
    private int gearCount;
    private int tick;
    private long lastTick;
    private long lastActivity;

    public Tracker(Store store, Popup popup) {
        this.popup = popup;
        this.store = store;
        this.loot = new LootWatcher(store, Tracker::find, this::onGround);
        this.tablets = new TabletWatcher(store);
    }

    public boolean active() {
        if (mc.level == null || mc.player == null) return false;
        if (!store.config.onlyOnServer) return true;
        ServerData server = mc.getCurrentServer();
        return server != null && server.ip.toLowerCase(Locale.ROOT)
            .contains(store.config.serverMatch.toLowerCase(Locale.ROOT));
    }

    public boolean clockRunning() {
        if (lastActivity == 0) return false;
        int idle = store.config.idleMinutes;
        return idle == 0 || System.currentTimeMillis() - lastActivity < idle * 60_000L;
    }

    public void resetSession() {
        store.resetSession();
        lastActivity = 0;
    }

    public void onTick() {
        long now = System.currentTimeMillis();
        long elapsed = Math.max(0, Math.min(1000, now - lastTick));
        lastTick = now;
        if (++tick % 600 == 0) store.saveStatsInBackground();
        if (mc.level != level) {
            level = mc.level;
            baseline = BASELINE_TICKS;
            targets.clear();
            dead.clear();
            loot.clear();
        }
        if (!active()) return;

        if (clockRunning()) {
            store.session().activeMs += elapsed;
            store.today().activeMs += elapsed;
            store.markDirty();
        }
        checkKills(now);
        loot.onTick(now);
        if (tick % 20 == 0) readRelicSlot();
        if (baseline > 0) baseline--;
        if (tick % 4 == 0) {
            scanInventory(mc.player);
            scanTabletsAndRelics(mc.player, now);
        }
        if (tick % 200 == 0) sightings.removeIf(s -> now - s.time > SIGHTING_MS);
    }

    public void onDisconnect() {
        targets.clear();
        dead.clear();
        store.saveStatsIfDirty();
    }

    // ---- kills ----

    public void onAttack(Entity target) {
        if (active()) hit(target);
    }

    public void onDamage(int entityId, int causeId, int directId) {
        if (!active()) return;
        int me = mc.player.getId();
        boolean mine = causeId == me || directId == me
            || mc.level.getEntity(directId) instanceof Projectile p && p.getOwner() == mc.player;
        if (mine) hit(mc.level.getEntity(entityId));
    }

    static boolean isMob(Entity e) {
        return e instanceof LivingEntity && !(e instanceof Player) && !(e instanceof ArmorStand);
    }

    private void hit(Entity e) {
        if (!isMob(e) || dead.contains(e.getId())) return;
        long now = System.currentTimeMillis();
        Target t = targets.computeIfAbsent(e.getId(), k -> new Target((LivingEntity) e));
        t.lastHit = now;
        if (t.tier == 0) t.tier = monsterTier(t.entity);
        if (t.kind == null) t.kind = isNamed(e, BINDER_NAME) ? LootWatcher.Kind.BINDER : isNamed(e, SLIME_NAME) ? LootWatcher.Kind.SLIME : null;
        // The dead one's name tag can linger for a moment.
        if (binderAt == 0 && now - binderResumeAt > 3000 && t.kind == LootWatcher.Kind.BINDER) binderFound(now);
    }

    /** Name tags may be on the mob itself or on a separate entity floating above it. */
    private boolean isNamed(Entity e, String name) {
        if (tag(e).contains(name)) return true;
        for (Entity near : mc.level.getEntities(e, e.getBoundingBox().inflate(0.5, 1.5, 0.5))) if (tag(near).contains(name)) return true;
        return false;
    }

    static Component tagText(Entity e) {
        if (e instanceof Display.TextDisplay d && d.textRenderState() != null) return d.textRenderState().text();
        return e.getCustomName() == null ? Component.empty() : e.getCustomName();
    }

    static String tag(Entity e) {
        return TierRules.strip(tagText(e).getString());
    }

    /** Called when the server says an entity died, in case it is removed again before the next tick. */
    public void onDeath(Entity e) {
        if (e == null || !active() || !isMob(e) || dead.contains(e.getId())) return;
        Target t = targets.get(e.getId());
        loot.onDeath(e, t == null ? null : t.kind);
        boolean mine = t != null && System.currentTimeMillis() - t.lastHit < KILL_CREDIT_MS;
        boolean near = store.config.killMode == Config.Kills.NEARBY && e.distanceTo(mc.player) <= NEARBY;
        if (mine || near) kill(e.getId());
    }

    private void checkKills(long now) {
        List<Entity> killed = new ArrayList<>();
        for (Iterator<Target> it = targets.values().iterator(); it.hasNext(); ) {
            Target t = it.next();
            long since = now - t.lastHit;
            if (since > KILL_CREDIT_MS) {
                it.remove();
            } else if (t.entity.isDeadOrDying() || t.entity.isRemoved() && since < VANISH_CREDIT_MS) {
                killed.add(t.entity);
            } else if (t.entity.isRemoved()) {
                it.remove();
            }
        }
        for (Entity e : killed) {
            loot.onDeath(e, targets.get(e.getId()).kind);
            kill(e.getId());
        }
        if (store.config.killMode == Config.Kills.NEARBY) {
            for (Entity e : mc.level.entitiesForRendering()) {
                if (e instanceof LivingEntity l && l.isDeadOrDying()) onDeath(e);
            }
        }
        if (tick % 200 == 0) dead.removeIf(id -> mc.level.getEntity(id) == null);
    }

    private void kill(int id) {
        Target t = targets.remove(id);
        if (!dead.add(id)) return;
        lastActivity = System.currentTimeMillis();
        killRelic = store.bench().relic;
        killTier = t == null ? 0 : t.tier;
        Bench.Tally tally = store.bench().tally(killRelic, killTier);
        tally.kills++;
        tally.tabletKills++;
        store.tablet().kills++;
        store.bench().place(DropTrackerMod.region.name(), killTier).kills++;
        if (store.bench().roll > 0) {
            tally.rollSum += store.bench().roll;
            tally.rollKills++;
        }
        store.session().kills++;
        store.today().kills++;
        countTowardsElite(lastActivity);
        countTowardsBinder(lastActivity);
        store.markDirty();
    }

    // ---- drops ----

    /** The server says we collected an item off the ground. */
    public void onPickup(int itemEntityId, int collectorId) {
        if (!active() || collectorId != mc.player.getId() || store.config.source == Config.Source.CHAT) return;
        if (mc.level.getEntity(itemEntityId) instanceof ItemEntity item) {
            Gear g = gear(item.getItem());
            if (g != null && own(g.print)) sighted(g, false, "");
        }
    }

    /**
     * Second way of noticing pickups, for servers that hand items over without the normal pickup packet: gear we have
     * never held shows up while no container is open. Gear seen while one is open (bank, shop, trade) is not a drop.
     */
    private void scanInventory(LocalPlayer player) {
        boolean menuOpen = mc.gui.screen() instanceof AbstractContainerScreen<?>;
        List<Gear> fresh = new ArrayList<>();
        int count = 0;
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            Gear g = gear(player.getInventory().getItem(i));
            if (g == null) continue;
            count++;
            if (own(g.print)) fresh.add(g);
            else refresh(g);
        }
        if (menuOpen) {
            for (Slot slot : player.containerMenu.slots) {
                Gear g = gear(slot.getItem());
                if (g != null) own(g.print);
            }
            Gear carried = gear(player.containerMenu.getCarried());
            if (carried != null) own(carried.print);
        }
        // An item whose text merely changed (durability, upgrades) does not raise the number of pieces held.
        int gained = count - gearCount;
        gearCount = count;
        if (menuOpen || baseline > 0 || store.config.source == Config.Source.CHAT) return;
        for (int i = 0; i < fresh.size() && i < gained; i++) sighted(fresh.get(i), false, "");
    }

    /**
     * Records that a piece of gear was noticed, and counts it unless it is one we already know about. The same drop
     * is often noticed two or three times, with small differences in its text.
     */
    private void sighted(Gear g, boolean inChat, String mob) {
        long now = System.currentTimeMillis();
        Sighting s = null;
        for (Iterator<Sighting> it = sightings.descendingIterator(); it.hasNext() && s == null; ) {
            Sighting old = it.next();
            boolean repeat = inChat ? old.announced : old.heldAt != 0 && now - old.heldAt > REWRITE_MS;
            if (!repeat && now - old.time < SIGHTING_MS && sameItem(g, old.gear, now - old.time)) s = old;
        }
        if (s == null) {
            s = new Sighting();
            s.gear = g;
            sightings.add(s);
        }
        if (inChat) {
            s.announced = true;
            s.mob = mob;
        } else if (s.heldAt == 0) {
            s.heldAt = now;
        }
        boolean counts = switch (store.config.source) {
            case PICKUPS -> s.heldAt != 0;
            case CHAT -> s.announced;
            case BOTH -> true;
        };
        if (s.drop == null && counts) {
            s.drop = count(g, s.mob);
            popup.show(s.drop, g.stack);
        } else if (s.drop != null) {
            if (s.drop.mob.isEmpty()) s.drop.mob = s.mob;
            useFullerText(s.drop, g);
        }
    }

    /** The inventory copy often says more than the one we counted (roll ranges); keep the better text. */
    private void refresh(Gear g) {
        long now = System.currentTimeMillis();
        for (Sighting s : sightings) {
            if (s.drop != null && now - s.time < REWRITE_MS && s.gear.print.equals(g.print)) useFullerText(s.drop, g);
        }
    }

    private void useFullerText(Store.Drop drop, Gear g) {
        if (g.stack == null || g.lore.toString().length() <= drop.lore.toString().length()) return;
        drop.lore = g.lore;
        popup.update(drop, g.stack);
    }

    private static boolean sameItem(Gear a, Gear b, long apart) {
        if (!a.name.equals(b.name)) return false;
        if (TierRules.stats(a.lore).isEmpty() || TierRules.stats(b.lore).isEmpty()) return apart < REWRITE_MS;
        return TierRules.sameStats(a.lore, b.lore);
    }

    private Store.Drop count(Gear g, String mob) {
        Store.Drop d = new Store.Drop();
        d.time = System.currentTimeMillis();
        d.tier = g.tier;
        d.name = g.name;
        d.lore = g.lore;
        d.rarity = TierRules.rarity(g.lore);
        d.mob = mob;
        lastActivity = d.time;
        store.bench().tally(store.bench().relic, g.tier).drops++;
        store.addDrop(d);
        return d;
    }

    // ---- named elites ----

    /** Our own elite that is alive right now, or null. */
    private String eliteUp;
    private long eliteUpAt;
    private long resumeAt;
    /** Elites called out by other players; these only count if we get loot from them. */
    private final Map<String, Long> othersElites = new HashMap<>();
    private String unclaimed;
    private long unclaimedAt;

    public boolean eliteUp() {
        return eliteUp != null;
    }

    private void countTowardsElite(long now) {
        if (eliteUp != null && now - eliteUpAt > ELITE_MS) { // it despawned or we left
            eliteUp = null;
            store.elite().kills = 0;
        }
        if (eliteUp == null && now >= resumeAt) {
            Store.EliteProgress e = store.elite();
            if (e.kills == 0) {
                e.relic = killRelic;
                e.mixed = false;
            } else if (killRelic == null || !killRelic.equals(e.relic)) {
                e.mixed = true;
            }
            e.kills++;
        }
    }

    private boolean onEliteChat(String text) {
        long now = System.currentTimeMillis();
        Matcher m = ELITE_SPAWN.matcher(text);
        if (m.find()) {
            if (m.group(2).equalsIgnoreCase(mc.getUser().getName())) {
                eliteUp = m.group(1);
                eliteUpAt = now;
                othersElites.remove(eliteUp);
                Store.EliteProgress e = store.elite();
                e.last = e.kills;
                if (!e.mixed && e.relic != null && e.kills > 0) {
                    Bench.Tally t = store.bench().tally(e.relic, killTier);
                    t.elites++;
                    t.eliteKills += e.kills;
                }
                store.markDirty();
            } else {
                othersElites.put(m.group(1), now);
            }
            return true;
        }
        m = ELITE_KILL.matcher(text);
        if (!m.find() || m.group(1).startsWith("Your ")) return false;
        String name = m.group(1);
        Long theirs = othersElites.remove(name);
        if (!name.equals(eliteUp) && theirs != null && now - theirs < ELITE_MS) {
            unclaimed = name;
            unclaimedAt = now;
            return true;
        }
        countElite(name);
        eliteUp = null;
        store.elite().kills = 0;
        resumeAt = now + 500; // the elite's own death is not progress towards the next one
        return true;
    }

    private void onEliteLoot(String text) {
        if (unclaimed != null && System.currentTimeMillis() - unclaimedAt < 3000 && text.endsWith(unclaimed + ".")) {
            countElite(unclaimed);
            unclaimed = null;
        }
    }

    private void countElite(String name) {
        store.session().addElite(name);
        store.today().addElite(name);
        lastActivity = System.currentTimeMillis();
        store.markDirty();
    }

    // ---- realmbinders ----

    /** When the realmbinder we are fighting was first noticed, or 0. */
    private long binderAt;
    private long binderResumeAt;
    /** When a kill was last counted. */
    private long binderKillAt;

    public boolean binderUp() {
        return binderAt != 0;
    }

    private void countTowardsBinder(long now) {
        if (binderAt != 0 && now - binderAt > ELITE_MS) { // it got away
            binderAt = 0;
            store.binder().kills = 0;
        }
        if (binderAt == 0 && now >= binderResumeAt) {
            store.binder().kills++;
            store.bench().tally(killRelic, killTier).binderKills++;
            binderKillAt = now;
        }
    }

    private void binderFound(long now) {
        binderAt = now;
        store.binder().last = store.binder().kills;
        // The kill that spawned it is what counts; people swap relics once they see it.
        store.bench().tally(killRelic, killTier).binders++;
        store.markDirty();
    }

    /** Its spawn is only sometimes announced; otherwise it is found by its name when we hit it, or at worst by its loot. */
    private void onBinderChat(String text) {
        Matcher m = BINDER.matcher(text);
        if (!m.find()) return;
        long now = System.currentTimeMillis();
        boolean killed = m.group(1) != null && m.group(1).endsWith("from ");
        if (binderAt == 0 && (killed || now >= binderResumeAt)) {
            // First sign of it is its loot: the kill just counted was the realmbinder itself.
            if (killed && now - binderKillAt < 500 && store.binder().kills > 0) {
                store.binder().kills--;
                store.bench().tally(killRelic, killTier).binderKills--;
            }
            binderFound(now);
        }
        if (killed) {
            binderAt = 0;
            binderResumeAt = now + 500; // its own death, and late damage lines, belong to this one
            store.binder().kills = 0;
            store.session().binders++;
            store.today().binders++;
        }
        store.markDirty();
    }

    // ---- fated tablets ----

    private TabletWatcher.Moment moment() {
        // People swap relics as soon as something good drops, so go by the kill.
        String relic = System.currentTimeMillis() - lastActivity < 3000 ? killRelic : store.bench().relic;
        return new TabletWatcher.Moment(relic, DropTrackerMod.region.name(), store.tablet().kills);
    }

    private static String model(ItemStack stack) {
        Identifier model = stack.get(DataComponents.ITEM_MODEL);
        return model == null ? "" : model.getPath();
    }

    private static String name(ItemStack stack) {
        return TierRules.strip(stack.getHoverName().getString()).strip();
    }

    private void onGround(ItemStack stack) {
        String name = name(stack);
        if (baseline == 0 && TabletWatcher.isTablet(name, model(stack))) tablets.onGround(name, stack.getCount(), System.currentTimeMillis(), moment());
    }

    private void onDropMessage(Component message, String mob) {
        for (LootWatcher.Find f : announced(message)) {
            if (!f.gear() && TabletWatcher.isTablet(f.name(), "")) tablets.onAnnounced(f.name(), mob, System.currentTimeMillis(), moment());
        }
    }

    /** Percentage of each relic seen in the inventory, for when it is put on; NaN if two copies differ. */
    private final Map<String, Double> carriedRelics = new HashMap<>();
    private long carriedAt;

    private void scanTabletsAndRelics(LocalPlayer player, long now) {
        boolean own = mc.gui.screen() instanceof InventoryScreen;
        boolean menu = !own && mc.gui.screen() instanceof AbstractContainerScreen<?>;
        List<ItemStack> stacks = new ArrayList<>();
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) stacks.add(player.getInventory().getItem(i));
        if (own) stacks.add(player.inventoryMenu.getCarried());
        List<TabletWatcher.Held> held = new ArrayList<>();
        Map<String, Double> relics = new HashMap<>();
        for (ItemStack s : stacks) {
            if (s.isEmpty()) continue;
            String name = name(s);
            if (TabletWatcher.isTablet(name, model(s))) {
                List<String> lore = lore(s);
                held.add(new TabletWatcher.Held(name, Math.max(0, TierRules.itemTier(model(s), color(s.getHoverName()), lore)), lore, s.getCount()));
            } else if (name.startsWith("Relic of ")) {
                List<String> lore = lore(s);
                store.text(name, lore);
                relics.merge(name, roll(lore), (a, b) -> a.equals(b) ? a : Double.NaN);
            }
        }
        tablets.onInventory(held, baseline == 0 && player.isAlive(), menu, now, moment());
        if (!relics.isEmpty() || now - carriedAt > 5000) {
            carriedRelics.keySet().removeIf(k -> now - carriedAt > 5000);
            carriedRelics.putAll(relics);
            carriedAt = now;
        }
        if (menu && TierRules.strip(mc.gui.screen().getTitle().getString()).toLowerCase(Locale.ROOT).contains("trinket")) {
            for (Slot slot : player.containerMenu.slots) {
                String name = name(slot.getItem());
                if (slot.container == player.getInventory() || slot.getItem().isEmpty() || !name.equals(store.bench().relic)) continue;
                List<String> lore = lore(slot.getItem());
                store.text(name, lore);
                if (roll(lore) > 0) store.bench().roll = roll(lore);
            }
        }
    }

    // ---- relics ----

    /** Relic worn, and tier of the monster, at the latest kill. */
    private String killRelic;
    private int killTier;
    private String slotRelic = "";

    /** @param roll its percentage, or 0 if unknown */
    void setRelic(String name, double roll) {
        Bench b = store.bench();
        b.relic = name;
        b.roll = roll;
        store.markDirty();
    }

    /**
     * The server shows worn trinkets in the inventory's crafting slots. Chat is what decides, since these slots can lag
     * behind it; they tell us the relic after logging in, and its percentage.
     */
    private void readRelicSlot() {
        String name = "";
        double roll = 0;
        for (int i = 0; i < 5; i++) {
            ItemStack s = mc.player.inventoryMenu.getSlot(i).getItem();
            String n = TierRules.strip(s.getHoverName().getString()).strip();
            if (s.isEmpty() || !n.startsWith("Relic of ")) continue;
            name = n;
            roll = roll(lore(s));
            store.text(n, lore(s));
        }
        boolean changed = !name.equals(slotRelic);
        slotRelic = name;
        if (name.isEmpty()) return;
        if (changed || store.bench().relic == null) setRelic(name, roll);
        else if (name.equals(store.bench().relic)) store.bench().roll = roll;
    }

    private static double roll(List<String> lore) {
        for (String l : lore) {
            Matcher m = PERCENT.matcher(l);
            if (m.find()) return Math.min(100, Double.parseDouble(m.group(1)));
        }
        return 0;
    }

    private void onRelicChat(Component message, String text) {
        Matcher m = RELIC_SWAP.matcher(text);
        if (m.find() && text.contains("Relic")) {
            double carried = carriedRelics.getOrDefault(m.group(2), 0.0);
            setRelic(m.group(2), Double.isNaN(carried) ? 0 : carried);
            return;
        }
        if (text.startsWith("The ritual was a success!")) tablets.onRitual();
        Bench.Tally now = store.bench().tally(store.bench().relic, killTier);
        if (text.startsWith("You've been ambushed by a loot slime")) {
            now.slimes++;
        } else if (text.startsWith(PROC)) {
            if (text.endsWith("resulted in a Loot Slime.")) now.slimeProcs++;
            else if (text.endsWith("resulted in a Mystic Realmbinder.")) store.bench().tally(killRelic, killTier).binderProcs++;
            else if (text.endsWith("boosted Named Elite progression.")) now.boosts++;
            else if (text.endsWith("duplicated a drop.")) now.dupes++;
        } else if ((m = SPECIAL_LOOT.matcher(text)).find()) {
            String mob = m.group(1);
            loot.onKill(mob.equals(BINDER_NAME) ? LootWatcher.Kind.BINDER : LootWatcher.Kind.SLIME, mob, specialTier(message, mob));
        } else if ((m = DROPPED.matcher(text)).find() && (m.group(1).endsWith(SLIME_NAME) || m.group(1).endsWith(BINDER_NAME))) {
            lastSpecial = m.group(1);
            lastSpecialAt = System.currentTimeMillis();
            lastSpecialTier = colorTier(message, m.group(1));
            loot.onAnnounced(m.group(1), announced(message));
        } else {
            return;
        }
        store.markDirty();
    }

    private String lastSpecial = "";
    private long lastSpecialAt;
    private int lastSpecialTier;

    /** Names are coloured by tier in the "dropped" line, which comes just before this one, and on the monster itself. */
    private int specialTier(Component message, String mob) {
        int tier = colorTier(message, mob);
        if (tier == 0 && mob.equals(lastSpecial) && System.currentTimeMillis() - lastSpecialAt < 1500) tier = lastSpecialTier;
        return tier != 0 ? tier : killTier;
    }

    private static int colorTier(Component text, String name) {
        StringBuilder plain = new StringBuilder();
        List<Integer> colors = new ArrayList<>();
        text.visit((style, part) -> {
            int color = style.getColor() == null ? -1 : style.getColor().getValue();
            for (int i = 0; i < part.length(); i++) {
                if (part.charAt(i) == '§' && i + 1 < part.length()) {
                    int code = Character.digit(part.charAt(++i), 16);
                    if (code >= 0) color = LEGACY[code];
                } else {
                    plain.append(part.charAt(i));
                    colors.add(color);
                }
            }
            return Optional.empty();
        }, Style.EMPTY);
        int at = plain.indexOf(name);
        return at < 0 ? 0 : TierRules.classifyText("", colors.get(at), List.of());
    }

    /** From what it wears, or failing that the colour of its name. */
    private int monsterTier(LivingEntity e) {
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            Gear g = gear(e.getItemBySlot(slot));
            if (g != null && g.tier > 0) return g.tier;
        }
        List<Entity> tags = new ArrayList<>(List.of(e));
        tags.addAll(mc.level.getEntities(e, e.getBoundingBox().inflate(0.5, 1.5, 0.5)));
        for (Entity t : tags) {
            for (String name : List.of(SLIME_NAME, BINDER_NAME)) {
                int tier = tag(t).contains(name) ? colorTier(tagText(t), name) : 0;
                if (tier > 0) return tier;
            }
        }
        return 0;
    }

    static LootWatcher.Find find(ItemStack stack) {
        Gear g = gear(stack);
        if (g != null) return new LootWatcher.Find(g.name, TierRules.rarity(g.lore), g.tier, stack.getCount());
        return new LootWatcher.Find(plainName(stack.getHoverName().getString()), "", -1, stack.getCount());
    }

    /** Without amounts such as "[x5]", "5x" or "(3)", so the same item always gets the same line. */
    private static String plainName(String s) {
        String n = TierRules.strip(s).replaceAll("\\[[^\\]]*\\]|\\([^)]*\\)|\\bx?\\d+x?\\b", " ").replaceAll("\\s+", " ").strip();
        return n.isEmpty() ? "Unnamed item" : n;
    }

    private static List<LootWatcher.Find> announced(Component message) {
        List<LootWatcher.Find> out = new ArrayList<>();
        Set<HoverEvent> seen = new HashSet<>();
        message.visit((style, part) -> {
            HoverEvent h = style.getHoverEvent();
            if (h == null || !seen.add(h)) return Optional.empty();
            if (h instanceof HoverEvent.ShowItem show) {
                out.add(find(show.item().create()));
            } else if (h instanceof HoverEvent.ShowText show) {
                Gear g = gear(show.value());
                if (g == null) return Optional.empty();
                String rarity = TierRules.rarity(g.lore);
                // Only gear has stat lines with a level under its rarity.
                boolean isGear = g.lore.stream().anyMatch(l -> l.contains("[Lv"));
                out.add(new LootWatcher.Find(isGear ? g.name : plainName(g.name), rarity, isGear ? g.tier : -1, 1));
            }
            return Optional.empty();
        }, Style.EMPTY);
        return out;
    }

    // ---- chat ----

    public void onChat(Component message) {
        if (!active()) return;
        String text = TierRules.strip(message.getString());
        onRelicChat(message, text.strip());
        onBinderChat(text.strip());
        Matcher m = GEMS.matcher(text);
        if (m.find()) {
            long n = parse(m.group(1));
            store.session().gems += n;
            store.today().gems += n;
            store.markDirty();
            return;
        }
        m = SHARDS.matcher(text);
        if (m.find()) {
            long n = parse(m.group(1));
            store.session().shards += n;
            store.today().shards += n;
            onEliteLoot(text.strip());
            store.markDirty();
            return;
        }
        if (onEliteChat(text.strip())) return;
        m = DROPPED.matcher(text);
        if (m.find()) {
            onDropMessage(message, m.group(1));
            onAnnouncement(message, m.group(1));
        }
    }

    private static long parse(String digits) {
        return digits.length() > 9 ? 0 : Long.parseLong(digits);
    }

    private void onAnnouncement(Component message, String mob) {
        HoverEvent[] hover = new HoverEvent[1];
        message.visit((style, part) -> {
            HoverEvent h = style.getHoverEvent();
            if (hover[0] == null && (h instanceof HoverEvent.ShowItem || h instanceof HoverEvent.ShowText)) hover[0] = h;
            return Optional.empty();
        }, Style.EMPTY);

        Gear g = null;
        if (hover[0] instanceof HoverEvent.ShowItem show) {
            g = gear(show.item().create());
        } else if (hover[0] instanceof HoverEvent.ShowText show) {
            g = gear(show.value());
        }
        if (g == null) return;
        sighted(g, true, mob);
    }

    private static Gear gear(Component tooltip) {
        List<String> lines = new ArrayList<>();
        for (String l : TierRules.strip(tooltip.getString()).split("\n")) if (!l.isBlank()) lines.add(l.strip());
        if (lines.isEmpty()) return null;
        String name = lines.removeFirst();
        return new Gear(TierRules.classifyText(name, color(tooltip), lines), name, lines, name + TierRules.stable(lines), null);
    }

    /** @return true if this piece had not been seen in our possession before */
    private boolean own(String print) {
        if (!owned.add(print)) return false;
        if (owned.size() > MAX_OWNED) owned.removeFirst();
        return true;
    }

    static List<String> lore(ItemStack stack) {
        List<String> lore = new ArrayList<>();
        ItemLore l = stack.get(DataComponents.LORE);
        if (l != null) for (Component c : l.lines()) lore.add(TierRules.strip(c.getString()));
        return lore;
    }

    private static Gear gear(ItemStack stack) {
        if (stack.isEmpty()) return null;
        String path = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
        Identifier model = stack.get(DataComponents.ITEM_MODEL);
        List<String> lore = lore(stack);
        Component name = stack.getHoverName();
        int tier = TierRules.classify(path, model == null ? "" : model.getPath(), color(name), lore);
        if (tier == TierRules.NOT_GEAR) return null;
        String plain = TierRules.strip(name.getString()).strip();
        return new Gear(tier, plain, lore, path + '|' + plain + '|' + TierRules.stable(lore), stack.copy());
    }

    /** First colour used in a piece of text, from either modern styling or legacy § codes. */
    private static int color(Component text) {
        return text.visit((style, part) -> {
            Matcher m = LEGACY_COLOR.matcher(part);
            if (m.find()) return Optional.of(LEGACY[Character.digit(m.group(1).charAt(0), 16)]);
            if (style.getColor() != null && !part.isBlank()) return Optional.of(style.getColor().getValue());
            return Optional.<Integer>empty();
        }, Style.EMPTY).orElse(-1);
    }
}
