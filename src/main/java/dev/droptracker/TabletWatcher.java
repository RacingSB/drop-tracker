package dev.droptracker;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Counts fated tablets as they reach the inventory, and remembers where and how each one dropped. Ones that come back
 * (thrown, lost on death, taken out of an altar) or out of a bank or trade are not new. Plain Java, so it can be tested.
 */
final class TabletWatcher {
    private static final String PREFIX = "Fated Tablet: ";
    /** Two tablets this close together came from one drop. */
    private static final long SAME_DROP_MS = 1500;
    private static final long PICKUP_MS = 120_000;
    private static final long RETURN_MS = 15 * 60_000;
    private static final long AFTER_MENU_MS = 1000;

    /** What was going on when a tablet dropped. */
    record Moment(String relic, String place, int killsSince) {}

    record Held(String name, int tier, List<String> lore, int count) {}

    private static final class Origin {
        final String name;
        final long time;
        final Moment moment;
        String mob = "";
        boolean onGround;
        boolean used;

        Origin(String name, long time, Moment moment) {
            this.name = name;
            this.time = time;
            this.moment = moment;
        }
    }

    private record Away(String name, long time) {}

    private final Store store;
    private final List<Origin> origins = new ArrayList<>();
    private final ArrayDeque<Away> away = new ArrayDeque<>();
    private Map<String, Integer> held = new HashMap<>();
    private long menuAt = -AFTER_MENU_MS;
    private long lastDrop = Long.MIN_VALUE / 2;

    TabletWatcher(Store store) {
        this.store = store;
    }

    static boolean isTablet(String name, String model) {
        return name.startsWith("Fated Tablet") || model.contains("fated_tablet");
    }

    static String shortName(String name) {
        return name.startsWith(PREFIX) ? name.substring(PREFIX.length()) : name;
    }

    /** A tablet appeared on the ground. */
    void onGround(String name, int count, long now, Moment moment) {
        for (int i = 0; i < count; i++) {
            Origin o = find(name, now, false);
            if (o == null) {
                o = new Origin(name, now, moment);
                origins.add(o);
            }
            o.onGround = true;
        }
    }

    /** Chat said a monster dropped one. */
    void onAnnounced(String name, String mob, long now, Moment moment) {
        Origin o = null;
        for (Origin old : origins) {
            if (old.name.equals(name) && old.mob.isEmpty() && now - old.time < SAME_DROP_MS) o = old;
        }
        if (o == null) {
            o = new Origin(name, now, moment);
            origins.add(o);
        }
        o.mob = mob;
    }

    /** The altar used up what was put in it. */
    void onRitual() {
        away.clear();
    }

    private Origin find(String name, long now, boolean ground) {
        for (Origin o : origins) if (o.name.equals(name) && o.onGround == ground && !o.used && now - o.time < SAME_DROP_MS) return o;
        return null;
    }

    /**
     * @param counting false right after changing world, when the inventory is being filled
     * @param menu a chest, bank or trade is open
     */
    void onInventory(List<Held> items, boolean counting, boolean menu, long now, Moment moment) {
        Map<String, Integer> next = new HashMap<>();
        Map<String, Held> info = new HashMap<>();
        for (Held h : items) {
            next.merge(h.name, h.count, Integer::sum);
            info.put(h.name, h);
        }
        if (menu) menuAt = now;
        if (counting && now - menuAt >= AFTER_MENU_MS) {
            Set<String> names = new HashSet<>(held.keySet());
            names.addAll(next.keySet());
            for (String name : names) {
                int change = next.getOrDefault(name, 0) - held.getOrDefault(name, 0);
                for (; change < 0; change++) away.add(new Away(name, now));
                for (; change > 0; change--) {
                    if (!cameBack(name)) got(info.get(name), now, moment);
                }
            }
        }
        held = next;
        origins.removeIf(o -> now - o.time > PICKUP_MS);
        away.removeIf(a -> now - a.time > RETURN_MS);
    }

    private boolean cameBack(String name) {
        for (Away a : away) if (a.name.equals(name)) return away.remove(a);
        return false;
    }

    private void got(Held item, long now, Moment moment) {
        Origin from = null;
        for (Origin o : origins) if (!o.used && o.name.equals(item.name)) from = o;
        if (from == null) from = new Origin(item.name, now, moment);
        from.used = true;
        Moment m = from.moment;
        boolean second = Math.abs(from.time - lastDrop) < SAME_DROP_MS;

        Store.Tablet t = new Store.Tablet();
        t.time = from.time;
        t.name = shortName(item.name);
        t.tier = item.tier;
        t.place = m.place;
        t.mob = from.mob;
        t.relic = m.relic == null ? "" : m.relic;
        t.second = second;
        store.session().tablets++;
        store.today().tablets++;
        Bench.Tally tally = store.bench().tally(m.relic, item.tier);
        if (second) {
            tally.tabletSeconds++;
        } else {
            t.kills = m.killsSince;
            tally.tablets++;
            store.bench().place(m.place, item.tier).tablets++;
            Store.EliteProgress p = store.tablet();
            p.last = m.killsSince;
            p.kills = Math.max(0, p.kills - m.killsSince); // kills made before picking it up count towards the next
            lastDrop = from.time;
        }
        store.addTablet(t, item.lore);
    }
}
