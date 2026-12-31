package dev.droptracker;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** Totals for one period (a session, a day, or all time). */
public final class Stats {
    /** Rates are meaningless in the first moments of a session, so they stay blank until this much time is tracked. */
    public static final long MIN_RATE_MS = 60_000;

    public int[] tiers = new int[6];
    public long kills;
    public long activeMs;
    public long gems;
    public long shards;
    public long binders;
    public long tablets;
    /** Named elites killed, most recent last. */
    public Map<String, Integer> elites = new LinkedHashMap<>();

    public int total() {
        int sum = 0;
        for (int t : tiers) sum += t;
        return sum;
    }

    public void add(Stats o) {
        for (int i = 0; i < tiers.length && i < o.tiers.length; i++) tiers[i] += o.tiers[i];
        kills += o.kills;
        activeMs += o.activeMs;
        gems += o.gems;
        shards += o.shards;
        binders += o.binders;
        tablets += o.tablets;
        o.elites.forEach((name, n) -> elites.merge(name, n, Integer::sum));
    }

    public void addElite(String name) {
        Integer before = elites.remove(name);
        elites.put(name, before == null ? 1 : before + 1);
    }

    /** Repairs values read from a hand-edited or older file. */
    void sanitize() {
        elites = elites == null ? new LinkedHashMap<>() : new LinkedHashMap<>(elites);
        elites.values().removeIf(n -> n == null);
        if (tiers == null) tiers = new int[6];
        if (tiers.length != 6) tiers = java.util.Arrays.copyOf(tiers, 6);
    }

    public String perHour(long amount) {
        if (activeMs < MIN_RATE_MS) return "--/h";
        double rate = amount * 3_600_000.0 / activeMs;
        return (rate > 0 && rate < 10 ? String.format(Locale.ROOT, "%.1f", rate) : compact(Math.round(rate))) + "/h";
    }

    public static String percent(long part, long whole) {
        if (whole <= 0) return "--%";
        double p = part * 100.0 / whole;
        return String.format(Locale.ROOT, p > 0 && p < 10 ? "%.2f%%" : "%.1f%%", p);
    }

    public static String compact(long n) {
        if (n >= 1_000_000) return String.format(Locale.ROOT, "%.1fM", n / 1_000_000.0);
        if (n >= 10_000) return String.format(Locale.ROOT, "%.1fk", n / 1_000.0);
        return Long.toString(n);
    }

    public static String duration(long ms) {
        long s = ms / 1000;
        if (s >= 3600) return (s / 3600) + "h " + (s % 3600 / 60) + "m";
        return (s / 60) + "m " + (s % 60) + "s";
    }
}
