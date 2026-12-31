package dev.droptracker;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** World events the server has announced in chat, and when each one ends. Plain Java, so it can be checked against logs. */
public final class Events {
    /** Ids match {@link Config#eventRows}. */
    static final String HOT_ZONE = "hotzone";
    static final String GATEWAY = "gateway";
    static final String RIFT = "rift";
    static final String REBOOT = "reboot";

    /**
     * @param level 0 when the event has none
     * @param rough the server only promised "or later"
     */
    public record Event(String kind, String place, int level, String grade, long ends, boolean rough) {
        private boolean portal() {
            return kind.equals(GATEWAY) || kind.equals(RIFT);
        }

        private boolean sameSpot(Event o) {
            return kind.equals(o.kind) && place.equals(o.place) && level == o.level;
        }

        /** Two portals can be open at one spot, so those are only the same if they also end together. */
        private boolean same(Event o) {
            return sameSpot(o) && (!portal() || Math.abs(ends - o.ends) < SAME_MS);
        }
    }

    /** What a line of chat meant. */
    public enum Seen { NOTHING, NEW, REPEAT, ENDED }

    private static final String TIME = "(?:(\\d+)\\s*h\\w*\\s*)?(?:(\\d+)\\s*m\\w*\\s*)?(?:(\\d+)\\s*s\\w*)?";
    private static final String PLACE = "([^:<>\\[\\]]+?)";
    private static final String PORTAL = "level (\\d+) (\\w+) (Infernal Gateway|Rift Tear)";
    private static final Pattern PORTAL_NEW = Pattern.compile("^A " + PORTAL + " has appeared near " + PLACE + "\\.$");
    private static final Pattern PORTAL_ACTIVE = Pattern.compile("^A " + PORTAL + " near " + PLACE + " is active for " + TIME + "\\.$");
    private static final Pattern PORTAL_END = Pattern.compile("^The " + PORTAL + " near " + PLACE + " has closed\\.$");
    private static final Pattern HOT_NEW = Pattern.compile("^" + PLACE + " is now an active Hot Zone\\.$");
    private static final Pattern HOT_ACTIVE = Pattern.compile("^" + PLACE + " is an active Hot Zone for " + TIME + "\\.$");
    private static final Pattern HOT_END = Pattern.compile("^The Hot Zone within " + PLACE + " is no longer active\\.$");
    private static final Pattern REBOOT_WARNING = Pattern.compile("^WARNING: A .*REBOOT.* WILL OCCUR IN (\\d+) (MINUTE|SECOND)S?( OR LATER)?\\b");
    private static final Pattern REBOOT_SOON = Pattern.compile("^This shard reboots at .+ \\(in " + TIME + "\\)\\.$");
    /** Events belong to one shard; the next one announces its own as you arrive. */
    private static final Pattern SHARD = Pattern.compile("^Loading Shard - ");

    private static final long MINUTE = 60_000;
    private static final long PORTAL_MS = 30 * MINUTE;
    /** Reminders only give whole minutes. */
    private static final long SAME_MS = 90_000;
    private static final long HOT_MS = 60 * MINUTE;
    /** A reboot may wait for fights to finish, so its line stays a while after the clock runs out. */
    private static final long REBOOT_GRACE_MS = 15 * MINUTE;

    private final List<Event> active = new ArrayList<>();

    public void clear() {
        active.clear();
    }

    /** @param text a chat line without colour codes or surrounding spaces */
    public Seen onChat(String text, long now) {
        Matcher m;
        if ((m = PORTAL_NEW.matcher(text)).find()) {
            return put(portal(m, now + PORTAL_MS), now);
        }
        if ((m = PORTAL_ACTIVE.matcher(text)).find()) {
            return put(portal(m, now + time(m, 5)), now);
        }
        if ((m = PORTAL_END.matcher(text)).find()) {
            // With two open at one spot this takes both off; the reminder within a minute brings the other back.
            Event closed = portal(m, 0);
            active.removeIf(closed::sameSpot);
            return Seen.ENDED;
        }
        if ((m = HOT_NEW.matcher(text)).find()) {
            return put(new Event(HOT_ZONE, m.group(1), 0, "", now + HOT_MS, false), now);
        }
        if ((m = HOT_ACTIVE.matcher(text)).find()) {
            return put(new Event(HOT_ZONE, m.group(1), 0, "", now + time(m, 2), false), now);
        }
        if ((m = HOT_END.matcher(text)).find()) {
            Event over = new Event(HOT_ZONE, m.group(1), 0, "", 0, false);
            active.removeIf(over::sameSpot);
            return Seen.ENDED;
        }
        if ((m = REBOOT_WARNING.matcher(text)).find()) {
            long left = number(m.group(1)) * (m.group(2).equals("MINUTE") ? MINUTE : 1000);
            return put(new Event(REBOOT, "", 0, "", now + left, m.group(3) != null), now);
        }
        if ((m = REBOOT_SOON.matcher(text)).find()) {
            return put(new Event(REBOOT, "", 0, "", now + time(m, 1), false), now);
        }
        if (SHARD.matcher(text).find()) clear();
        return Seen.NOTHING;
    }

    private static Event portal(Matcher m, long ends) {
        return new Event(m.group(3).startsWith("Rift") ? RIFT : GATEWAY, m.group(4), (int) number(m.group(1)), m.group(2), ends, false);
    }

    private Seen put(Event e, long now) {
        boolean known = active.removeIf(old -> old.same(e) && old.ends > now);
        active.add(e);
        return known ? Seen.REPEAT : Seen.NEW;
    }

    private static long time(Matcher m, int group) {
        return (number(m.group(group)) * 60 + number(m.group(group + 1))) * MINUTE + number(m.group(group + 2)) * 1000;
    }

    private static long number(String digits) {
        return digits == null || digits.length() > 6 ? 0 : Long.parseLong(digits);
    }

    /** Events still running, soonest to end first. */
    public List<Event> running(long now) {
        active.removeIf(e -> now > e.ends + (e.kind.equals(REBOOT) ? REBOOT_GRACE_MS : 0));
        List<Event> out = new ArrayList<>(active);
        out.sort(Comparator.comparingLong(Event::ends));
        return out;
    }
}
