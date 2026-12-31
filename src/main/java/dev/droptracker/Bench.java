package dev.droptracker;

import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** Measured rates with and without each relic, and what loot slimes and realmbinders drop. Plain data and arithmetic. */
public final class Bench {
    static final String NONE = "None";

    /** What a relic promises. The ranges are the ones in the server's patch notes. */
    enum Effect {
        REALMBINDERS("Mystic Realmbinders", "Relic of Realmbinding", 0.20, 0.35),
        SLIMES("Loot Slimes", "Relic of Plundering", 0.20, 0.35),
        ELITES("Named Elites", "Relic of the Hunt", 0.25, 0.40),
        DUPLICATION("Duplicated Drops", "Relic of Duplication", 0.05, 0.08),
        /** Its promise is about a second tablet, not about how often tablets drop. */
        TABLETS("Fated Tablets", "Relic of Hoarding", 0.05, 0.10);

        final String title;
        final String relic;
        final double low;
        final double high;

        Effect(String title, String relic, double low, double high) {
            this.title = title;
            this.relic = relic;
            this.low = low;
            this.high = high;
        }
    }

    /** Counts for one relic on one tier of monster. */
    static final class Tally {
        int kills;
        /** Kills made while no realmbinder was up: the ones that could have spawned one. */
        int binderKills;
        int binders;
        int binderProcs;
        int slimes;
        int slimeProcs;
        /** Named elites whose whole kill count was done with this one relic, and those kills. */
        int elites;
        int eliteKills;
        int boosts;
        int drops;
        int dupes;
        /** Counted apart from kills, which were counted before tablets were. */
        int tabletKills;
        int tablets;
        int tabletSeconds;
        /** Sum of the relic's own percentage over the kills where we could read it. */
        double rollSum;
        int rollKills;

        void add(Tally o) {
            kills += o.kills;
            binderKills += o.binderKills;
            binders += o.binders;
            binderProcs += o.binderProcs;
            slimes += o.slimes;
            slimeProcs += o.slimeProcs;
            elites += o.elites;
            eliteKills += o.eliteKills;
            boosts += o.boosts;
            drops += o.drops;
            dupes += o.dupes;
            tabletKills += o.tabletKills;
            tablets += o.tablets;
            tabletSeconds += o.tabletSeconds;
            rollSum += o.rollSum;
            rollKills += o.rollKills;
        }

        int events(Effect e) {
            return switch (e) {
                case REALMBINDERS -> binders;
                case SLIMES -> slimes;
                case ELITES -> elites;
                case DUPLICATION -> dupes;
                case TABLETS -> tablets;
            };
        }

        int tries(Effect e) {
            return switch (e) {
                case REALMBINDERS -> binderKills;
                case SLIMES -> kills;
                case ELITES -> eliteKills;
                case DUPLICATION -> drops;
                case TABLETS -> tabletKills;
            };
        }
    }

    static final class Item {
        /** Monsters that dropped at least one. */
        int kills;
        int total;
    }

    static final class Spot {
        int kills;
        int tablets;
    }

    static final class Loot {
        int kills;
        /** Killed so close to another monster that the drops could belong to either. */
        int skipped;
        /** Measured kills where no item was seen at all. */
        int empty;
        TreeMap<String, Item> items = new TreeMap<>();

        void add(Collection<Map.Entry<String, Integer>> drops) {
            kills++;
            if (drops.isEmpty()) empty++;
            Set<String> seen = new HashSet<>();
            for (Map.Entry<String, Integer> d : drops) {
                Item i = items.computeIfAbsent(d.getKey(), k -> new Item());
                i.total += d.getValue();
                if (seen.add(d.getKey())) i.kills++;
            }
        }
    }

    /** The relic being worn, "None", or null while we don't know. */
    String relic;
    /** Its percentage, or 0 if we could not read it. */
    double roll;
    /** Relic name, then monster tier (0 = unknown). */
    TreeMap<String, TreeMap<Integer, Tally>> relics = new TreeMap<>();
    TreeMap<Integer, Loot> slimes = new TreeMap<>();
    TreeMap<Integer, Loot> binders = new TreeMap<>();
    /** Kills and tablet drops in each territory. */
    TreeMap<String, TreeMap<Integer, Spot>> places = new TreeMap<>();

    Spot place(String name, int tier) {
        return places.computeIfAbsent(name, k -> new TreeMap<>()).computeIfAbsent(tier, k -> new Spot());
    }

    void sanitize() {
        if (relics == null) relics = new TreeMap<>();
        if (slimes == null) slimes = new TreeMap<>();
        if (binders == null) binders = new TreeMap<>();
        if (places == null) places = new TreeMap<>();
        places.values().removeIf(v -> v == null);
        places.values().forEach(v -> v.values().removeIf(x -> x == null));
        relics.values().removeIf(t -> t == null);
        relics.values().forEach(t -> t.values().removeIf(v -> v == null));
        for (TreeMap<Integer, Loot> table : List.of(slimes, binders)) {
            table.values().removeIf(l -> l == null);
            for (Loot l : table.values()) {
                if (l.items == null) l.items = new TreeMap<>();
                l.items.values().removeIf(i -> i == null);
            }
        }
    }

    /** Never null; counts made while the relic is unknown go nowhere. */
    Tally tally(String relic, int tier) {
        if (relic == null) return new Tally();
        return relics.computeIfAbsent(relic, k -> new TreeMap<>()).computeIfAbsent(tier, k -> new Tally());
    }

    /** @param tier -1 for all of them */
    Tally sum(Effect e, boolean with, int tier) {
        Tally sum = new Tally();
        relics.forEach((name, tiers) -> {
            if (name.equals(e.relic) != with) return;
            tiers.forEach((t, v) -> {
                if (tier < 0 || t == tier) sum.add(v);
            });
        });
        return sum;
    }

    /** What the relic promised: its own roll where we could read it, otherwise the range from the patch notes. */
    static double[] promised(Effect e, Tally with) {
        if (with.rollKills == 0) return new double[] {e.low, e.high};
        double r = with.rollSum / with.rollKills / 100;
        return new double[] {r, r};
    }

    /** 95% range for a share of a out of n (Wilson). */
    static double[] range(int a, int n) {
        if (n <= 0) return new double[] {0, 1};
        double z = 1.96;
        double p = Math.min(1, (double) a / n);
        double mid = p + z * z / (2 * n);
        double half = z * Math.sqrt(p * (1 - p) / n + z * z / (4.0 * n * n));
        double d = 1 + z * z / n;
        return new double[] {Math.max(0, (mid - half) / d), Math.min(1, (mid + half) / d)};
    }

    /** How much higher the first rate is than the second: {best guess, low, high}, 0.3 meaning 30% higher. Null without data. */
    static double[] increase(int a, int triesA, int b, int triesB) {
        if (triesA <= 0 || triesB <= 0 || b <= 0) return null;
        double scale = (double) triesB / triesA;
        double[] share = range(a, a + b);
        return new double[] {(double) a / b * scale - 1, share[0] / (1 - share[0]) * scale - 1, share[1] / (1 - share[1]) * scale - 1};
    }

    enum Verdict {
        EARLY("Too early to tell", 0xAAAAAA),
        UNSURE("Not certain yet", 0xFFFF55),
        GOOD("Working, and fits its promise so far", 0x55FF55),
        LOW("Lower than promised", 0xFF5555),
        HIGH("Better than promised", 0x55FFFF);

        final String text;
        final int color;

        Verdict(String text, int color) {
            this.text = text;
            this.color = color;
        }
    }

    Verdict verdict(Effect e, int tier) {
        Tally with = sum(e, true, tier);
        double[] promised = promised(e, with);
        double low;
        double high;
        if (e == Effect.DUPLICATION || e == Effect.TABLETS) {
            int n = e == Effect.TABLETS ? with.tablets : with.drops;
            if (n < 50) return Verdict.EARLY;
            double[] r = range(e == Effect.TABLETS ? with.tabletSeconds : with.dupes, n);
            low = r[0];
            high = r[1];
        } else {
            Tally without = sum(e, false, tier);
            if (with.events(e) + without.events(e) < 20 || without.events(e) < 5 || with.tries(e) < 100) return Verdict.EARLY;
            double[] up = increase(with.events(e), with.tries(e), without.events(e), without.tries(e));
            if (up == null) return Verdict.EARLY;
            low = up[1];
            high = up[2];
        }
        if (high < promised[0]) return Verdict.LOW;
        if (low > promised[1]) return Verdict.HIGH;
        return low > 0 ? Verdict.GOOD : Verdict.UNSURE;
    }
}
