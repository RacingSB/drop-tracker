package dev.droptracker;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Totals for this session's hits. Plain Java, so it can be tested without the game. */
public final class CombatStats {
    /** The server's optional damage line, such as "1313 ✦DMG -> ✹ Fire Imp [9965 HP]". */
    private static final Pattern LINE = Pattern.compile("^(\\d+) ([^\\w\\s]*)DMG(?: \\(([^)]+)\\))? -> (.+?) \\[(\\d+) HP\\]$");
    /** Its line for each proc, such as "* TARGET SHATTERED *" or "* OPPONENT BLOCKED (Fire Imp) *". */
    private static final Pattern STAR = Pattern.compile("^\\* ([A-Z][A-Z' ]+?)(?: \\((.+)\\))? \\*$");
    private static final Pattern PREFIX = Pattern.compile("^[^\\p{L}\\d]+");
    /** Longer than this without a hit is a break between fights. */
    private static final long BREAK_MS = 3000;
    private static final int RECENT = 500;

    public enum Type { NORMAL, CRIT, ABILITY, THORNS, REFLECT, OTHER }

    /**
     * @param hp what the monster has left
     * @param procs what this hit triggered, such as Crit and Shatter
     * @param effect ailment it caused, or empty
     * @param splash a further target of the same cleave
     */
    public record Hit(long time, int damage, Type type, String symbol, String source, String target, int hp, String weapon,
                      List<String> procs, String effect, boolean splash) {
        Hit with(List<String> procs, String effect, boolean splash) {
            return new Hit(time, damage, type, symbol, source, target, hp, weapon, procs, effect, splash);
        }
        /** Its name without the symbol for its element or boss set. */
        String mob() {
            return PREFIX.matcher(target).replaceFirst("");
        }

        boolean swung() {
            return type == Type.NORMAL || type == Type.CRIT;
        }
    }

    public static final class Proc {
        public int times;
        /** Hits where it was the only thing that triggered, so its own effect shows. For a cleave, all its targets together. */
        public int alone;
        public long aloneDamage;

        public long average() {
            return alone == 0 ? -1 : Math.round((double) aloneDamage / alone);
        }
    }

    /** What one chat line meant: a hit, or the name of a proc. */
    public record Event(Hit hit, String proc) {}

    public static final class Sum {
        public int hits;
        public int crits;
        public int kills;
        public long damage;
        /** From weapon hits only, as is the hit count. */
        public long swungDamage;
        public int best;
        public int mostHp;
        public long activeMs;
        private long last;

        void add(Hit h) {
            damage += h.damage;
            if (h.swung()) {
                hits++;
                swungDamage += h.damage;
                if (h.type == Type.CRIT) crits++;
                best = Math.max(best, h.damage);
            }
            if (h.hp == 0) kills++;
            mostHp = Math.max(mostHp, h.hp + h.damage);
            if (last != 0 && h.time - last <= BREAK_MS) activeMs += Math.max(0, h.time - last);
            last = h.time;
        }

        public long average() {
            return hits == 0 ? 0 : Math.round((double) swungDamage / hits);
        }

        public double critRate() {
            return hits == 0 ? 0 : (double) crits / hits;
        }

        /** Damage per second of fighting, or -1 before there is enough to say. */
        public long dps() {
            return activeMs < 2000 ? -1 : Math.round(damage * 1000.0 / activeMs);
        }
    }

    public Sum all = new Sum();
    public final TreeMap<Type, long[]> types = new TreeMap<>();
    public final TreeMap<String, Sum> mobs = new TreeMap<>();
    public final TreeMap<String, Sum> weapons = new TreeMap<>();
    public final TreeMap<String, Proc> procs = new TreeMap<>();
    /** Ailments caused, and blocks and dodges on either side. */
    public final TreeMap<String, Integer> others = new TreeMap<>();
    /** Hits with nothing triggered. */
    public final Proc plain = new Proc();
    /** Attacks that landed or were blocked; a cleave is one however many it hits. */
    public int attacks;
    private final List<String> waiting = new ArrayList<>();
    private long lastTick = Long.MIN_VALUE;
    private boolean cleaving;
    private int cleaved;
    /** Newest first. */
    public final ArrayDeque<Hit> recent = new ArrayDeque<>();

    /** @return the hit this chat line describes, or null if it is some other line */
    public static Hit parse(String text, long time, String weapon) {
        Matcher m = LINE.matcher(text);
        if (!m.find() || m.group(1).length() > 9 || m.group(5).length() > 9) return null;
        String symbol = m.group(2);
        String source = m.group(3) == null ? "" : m.group(3);
        Type type = switch (source) {
            case "" -> symbol.isEmpty() ? Type.NORMAL : symbol.equals("✦") ? Type.CRIT : symbol.equals("✾") ? Type.ABILITY : Type.OTHER;
            case "Thorns" -> Type.THORNS;
            case "Reflect" -> Type.REFLECT;
            default -> Type.OTHER;
        };
        return new Hit(time, Integer.parseInt(m.group(1)), type, symbol, source, m.group(4), Integer.parseInt(m.group(5)), weapon, List.of(), "", false);
    }

    /**
     * Takes the server's combat lines in order. A hit's procs come just before its damage line, except ailments, which
     * come just after. "Cleaved" comes once, before all the targets it hits.
     */
    public Event read(String text, long time, long tick, String weapon) {
        Hit h = parse(text, time, weapon);
        Matcher star = h == null ? STAR.matcher(text) : null;
        if (h == null && (!star.find() || star.group(1).startsWith("YOU "))) return null;
        if (lastTick == Long.MIN_VALUE || Math.abs(tick - lastTick) > 1) {
            waiting.clear();
            cleaving = false;
        }
        lastTick = tick;
        if (h != null) {
            if (!h.swung()) return new Event(h, "");
            List<String> list = new ArrayList<>(waiting);
            waiting.clear();
            if (cleaving) list.addFirst("Cleave");
            h = h.with(List.copyOf(list), "", cleaving && cleaved++ > 0);
            return new Event(h, "");
        }
        String name = proc(star.group(1));
        switch (name) {
            case "Cleave" -> {
                cleaving = true;
                cleaved = 0;
                attacks++;
                procs.computeIfAbsent(name, k -> new Proc()).times++;
            }
            case "Crit", "Execute", "Shatter", "Crush", "Accurate" -> waiting.add(name);
            default -> {
                others.merge(name, 1, Integer::sum);
                if (star.group(1).startsWith("OPPONENT ")) { // it took the hit those procs were for
                    waiting.clear();
                    if (!cleaving) attacks++;
                    else cleaved++;
                } else if (star.group(1).startsWith("TARGET ") && !recent.isEmpty() && recent.getFirst().effect.isEmpty()) {
                    Hit last = recent.removeFirst();
                    recent.addFirst(last.with(last.procs, name, last.splash));
                }
            }
        }
        return new Event(null, name);
    }

    private static String proc(String text) {
        for (String[] p : new String[][] {{"CLEAV", "Cleave"}, {"CRIT", "Crit"}, {"EXECUT", "Execute"}, {"SHATTER", "Shatter"}, {"CRUSH", "Crush"}, {"ACCURA", "Accurate"}}) {
            if (text.contains(p[0]) && !text.startsWith("OPPONENT ")) return p[1];
        }
        boolean monster = text.startsWith("OPPONENT ");
        String word = text.replaceFirst("^(OPPONENT|TARGET) ", "").toLowerCase(java.util.Locale.ROOT);
        String name = Character.toUpperCase(word.charAt(0)) + word.substring(1);
        return monster ? "Monster " + word : text.startsWith("TARGET ") ? name : "You " + word;
    }

    public void add(Hit h) {
        if (h.swung()) {
            boolean cleave = h.procs.contains("Cleave");
            if (!cleave) attacks++;
            for (String p : h.procs) if (!p.equals("Cleave")) procs.computeIfAbsent(p, k -> new Proc()).times++;
            Proc only = h.procs.isEmpty() ? plain : cleave ? procs.computeIfAbsent("Cleave", k -> new Proc())
                : h.procs.size() == 1 ? procs.get(h.procs.getFirst()) : null;
            if (only != null) {
                // A killing blow is left out where it can be; the server may cap it at the health that was left.
                if (cleave || h.hp > 0) {
                    if (!h.splash) only.alone++;
                    only.aloneDamage += h.damage;
                }
            }
        }
        all.add(h);
        long[] t = types.computeIfAbsent(h.type, k -> new long[2]);
        t[0]++;
        t[1] += h.damage;
        mobs.computeIfAbsent(h.mob(), k -> new Sum()).add(h);
        weapons.computeIfAbsent(h.weapon, k -> new Sum()).add(h);
        recent.addFirst(h);
        if (recent.size() > RECENT) recent.removeLast();
    }

    public void clear() {
        all = new Sum();
        types.clear();
        procs.clear();
        others.clear();
        plain.times = plain.alone = 0;
        plain.aloneDamage = 0;
        attacks = 0;
        mobs.clear();
        weapons.clear();
        recent.clear();
    }
}
