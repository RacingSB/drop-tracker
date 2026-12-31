package dev.droptracker;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/**
 * Works out what a loot slime or realmbinder dropped: the items that appear on the ground where it died, plus anything
 * the server announced in chat. Kills with another death right beside them are left out, whatever they dropped, so the
 * percentages are not skewed.
 */
final class LootWatcher {
    enum Kind { SLIME, BINDER }

    /** @param gearTier 1-5 for gear, 0 for gear of unknown tier, -1 for anything else */
    record Find(String name, String rarity, int gearTier, int count) {
        boolean gear() {
            return gearTier >= 0;
        }
    }

    interface Reader {
        Find read(ItemStack stack);
    }

    private static final long SETTLE_MS = 2500;
    private static final long KEEP_MS = 10_000;
    /** The server may put items down just before or after the death reaches us. */
    private static final long BEFORE_MS = 400;
    private static final long AFTER_MS = 1500;
    private static final double REACH = 4;

    private record Death(int id, Vec3 pos, long time, Kind kind) {}
    private record Kill(Kind kind, String mob, int tier, long time) {}
    private record Said(String mob, long time, List<Find> items) {}
    private static final class Ground {
        final Vec3 pos;
        final long time;
        ItemStack stack = ItemStack.EMPTY;

        Ground(Vec3 pos, long time) {
            this.pos = pos;
            this.time = time;
        }
    }

    private final Store store;
    private final Reader reader;
    private final Consumer<ItemStack> newOnGround;
    private final List<Death> deaths = new ArrayList<>();
    private final List<Kill> kills = new ArrayList<>();
    private final List<Said> said = new ArrayList<>();
    private final Map<Integer, Ground> ground = new HashMap<>();

    LootWatcher(Store store, Reader reader, Consumer<ItemStack> newOnGround) {
        this.newOnGround = newOnGround;
        this.store = store;
        this.reader = reader;
    }

    void clear() {
        deaths.clear();
        kills.clear();
        said.clear();
        ground.clear();
    }

    /** @param kind null for an ordinary monster */
    void onDeath(Entity e, Kind kind) {
        for (Death d : deaths) if (d.id == e.getId()) return;
        deaths.add(new Death(e.getId(), e.position(), System.currentTimeMillis(), kind));
    }

    /** The server confirmed our kill. */
    void onKill(Kind kind, String mob, int tier) {
        kills.add(new Kill(kind, mob, tier, System.currentTimeMillis()));
    }

    void onAnnounced(String mob, List<Find> items) {
        said.add(new Said(mob, System.currentTimeMillis(), items));
    }

    void onTick(long now) {
        for (Entity e : Minecraft.getInstance().level.entitiesForRendering()) {
            if (!(e instanceof ItemEntity item)) continue;
            Ground g = ground.computeIfAbsent(e.getId(), k -> new Ground(e.position(), now));
            ItemStack s = item.getItem();
            if (now - g.time < KEEP_MS && !s.isEmpty() && s.getCount() > g.stack.getCount()) {
                boolean first = g.stack.isEmpty();
                g.stack = s.copy();
                if (first) newOnGround.accept(g.stack);
            }
        }
        while (!kills.isEmpty() && now - kills.getFirst().time > SETTLE_MS) settle(kills.removeFirst());
        deaths.removeIf(d -> now - d.time > KEEP_MS);
        said.removeIf(s -> now - s.time > KEEP_MS);
        // Items that stay loaded are kept, or they would look newly dropped.
        ground.entrySet().removeIf(g -> now - g.getValue().time > KEEP_MS
            && Minecraft.getInstance().level.getEntity(g.getKey()) == null);
    }

    private void settle(Kill k) {
        Death at = null;
        for (Death d : deaths) {
            if (d.kind == k.kind && Math.abs(d.time - k.time) < AFTER_MS
                && (at == null || Math.abs(d.time - k.time) < Math.abs(at.time - k.time))) at = d;
        }
        boolean clean = at != null;
        for (Death d : deaths) {
            if (clean && d != at && Math.abs(d.time - at.time) < AFTER_MS && d.pos.distanceTo(at.pos) < REACH) clean = false;
        }
        List<Find> found = new ArrayList<>();
        if (clean) {
            for (Ground g : ground.values()) {
                if (g.stack.isEmpty() || g.time < at.time - BEFORE_MS || g.time > at.time + AFTER_MS || g.pos.distanceTo(at.pos) > REACH) continue;
                found.add(reader.read(g.stack));
            }
            int onGround = found.size();
            for (Said s : said) {
                if (!s.mob.equals(k.mob) || Math.abs(s.time - k.time) > AFTER_MS) continue;
                for (Find f : s.items) {
                    if (found.subList(0, onGround).stream().noneMatch(o -> o.name.equals(f.name))) found.add(f);
                }
            }
        }
        int tier = k.tier;
        for (Find f : found) if (tier == 0 && f.gear()) tier = f.gearTier;
        Bench.Loot loot = (k.kind == Kind.SLIME ? store.bench().slimes : store.bench().binders).computeIfAbsent(tier, t -> new Bench.Loot());
        store.markDirty();
        if (!clean) {
            loot.skipped++;
            return;
        }
        List<Map.Entry<String, Integer>> entries = new ArrayList<>();
        for (Find f : found) {
            if (f.gear()) {
                entries.add(Map.entry("Gear (any)", f.count));
                entries.add(Map.entry("Gear: " + (f.rarity.isEmpty() ? "no rarity" : f.rarity), f.count));
            } else {
                entries.add(Map.entry(f.name, f.count));
            }
        }
        loot.add(entries);
    }
}
