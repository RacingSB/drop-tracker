package dev.droptracker;

import java.util.ArrayList;
import java.util.List;

public final class Config {
    public enum Scope { SESSION, TODAY, ALL_TIME }
    public enum Percent { PER_KILL, SHARE_OF_DROPS }
    public enum Source { PICKUPS, CHAT, BOTH }
    public enum Kills { MINE, NEARBY }

    public static final class Row {
        public String id;
        public boolean visible;
        public int color;

        Row(String id, boolean visible, int color) {
            this.id = id;
            this.visible = visible;
            this.color = color;
        }
    }

    public boolean enabled = true;
    /** Position as a fraction of the free screen space, so the panel stays on screen at any window size. */
    public double x = 1.0;
    public double y = 0.78;
    public double scale = 1.0;
    public double opacity = 0.5;
    public String title = "DROP TRACKER";

    public int valueColor = 0xAAAAAA;
    public boolean showCount = true;
    public boolean showPerHour = true;
    public boolean showPercent = true;
    public boolean tierBar = true;
    public boolean popup = true;
    public double popupSeconds = 3;
    public double popupX = 0;
    public double popupY = 1;
    public double popupScale = 1;
    /** Only pop up for tiers shown on the panel. */
    public boolean popupShownTiersOnly = false;
    /** Recolour the server's energy ring while health is below this fraction. */
    public boolean ring = true;
    public double ringBelow = 0.5;
    public EnergyRing.Tint ringTint = EnergyRing.Tint.PINK;
    public boolean events = true;
    public double eventX = 0;
    public double eventY = 0.5;
    public double eventScale = 1;
    public double eventOpacity = 0.5;
    public boolean eventTitle = true;
    public boolean eventCompact = false;
    public boolean eventShowEmpty = false;
    public boolean eventSound = false;
    /** Drop the server's once-a-minute reminders from chat. */
    public boolean eventHideChat = false;
    public int eventMinLevel = 0;
    public int eventMax = 6;
    /** 0 = never turn red. */
    public int eventWarnMinutes = 5;
    public List<Row> eventRows = defaultEventRows();
    /** Record our hits in the background, and keep the server's damage messages out of chat. */
    public boolean combat = true;
    public boolean combatHideChat = true;
    public boolean textShadow = true;
    public boolean hideEmptyTiers = false;
    public Scope scope = Scope.SESSION;
    public Percent percent = Percent.PER_KILL;
    public Source source = Source.PICKUPS;
    public Kills killMode = Kills.MINE;
    /** The clock pauses after this long with no kill or drop. 0 = never pause. */
    public int idleMinutes = 5;
    public boolean newSessionOnLaunch = true;
    public boolean onlyOnServer = true;
    public String serverMatch = "dungeonrealms";
    public List<Row> rows = defaultRows();

    static List<Row> defaultEventRows() {
        List<Row> r = new ArrayList<>();
        r.add(new Row(Events.HOT_ZONE, true, 0xFF55FF));
        r.add(new Row(Events.GATEWAY, true, 0xFFAA00));
        r.add(new Row(Events.RIFT, true, 0x55FFFF));
        r.add(new Row(Events.REBOOT, true, 0xFF5555));
        return r;
    }

    Row eventRow(String kind) {
        for (Row r : eventRows) if (r.id.equals(kind)) return r;
        throw new IllegalStateException(kind);
    }

    static List<Row> defaultRows() {
        List<Row> r = new ArrayList<>();
        r.add(new Row("title", true, 0xFFAA00));
        r.add(new Row("time", true, 0xFF55FF));
        r.add(new Row("t1", true, 0xFFFFFF));
        r.add(new Row("t2", true, 0x55FF55));
        r.add(new Row("t3", true, 0x55FFFF));
        r.add(new Row("t4", true, 0xFF55FF));
        r.add(new Row("t5", true, 0xFFFF55));
        r.add(new Row("other", false, 0xAAAAAA));
        r.add(new Row("total", true, 0xFFAA00));
        r.add(new Row("kills", true, 0xFF5555));
        r.add(new Row("elites", true, 0xFFAA00));
        r.add(new Row("elitekills", true, 0xFFAA00));
        r.add(new Row("binders", true, 0x55FFFF));
        r.add(new Row("binderkills", true, 0x55FFFF));
        r.add(new Row("tablets", true, 0xFFFF55));
        r.add(new Row("tabletkills", true, 0xFFFF55));
        r.add(new Row("gems", false, 0x55FF55));
        r.add(new Row("shards", false, 0xAA00AA));
        r.add(new Row("last", true, 0xAAAAAA));
        return r;
    }

    public static String rowName(String id) {
        return switch (id) {
            case "title" -> "Title";
            case "time" -> "Time";
            case "t1" -> "T1 Leather";
            case "t2" -> "T2 Chain";
            case "t3" -> "T3 Iron";
            case "t4" -> "T4 Diamond";
            case "t5" -> "T5 Gold";
            case "other" -> "Other Gear";
            case "total" -> "Total Drops";
            case "kills" -> "Kills";
            case "elites" -> "Named Elites";
            case "elitekills" -> "Kills to Elite";
            case "binders" -> "Realmbinders";
            case "binderkills" -> "Kills to Binder";
            case "tablets" -> "Fated Tablets";
            case "tabletkills" -> "Since Tablet";
            case Events.HOT_ZONE -> "Hot Zone";
            case Events.GATEWAY -> "Gateway";
            case Events.RIFT -> "Rift Tear";
            case Events.REBOOT -> "Shard Reboot";
            case "gems" -> "Gems";
            case "shards" -> "Shards";
            case "last" -> "Last Drop";
            default -> id;
        };
    }

    private Row tierRow(int tier) {
        String id = tier == 0 ? "other" : "t" + tier;
        for (Row r : rows) if (r.id.equals(id)) return r;
        throw new IllegalStateException(id);
    }

    /** Whether drops of this tier belong on the panel. With every tier line hidden, the summary lines cover all tiers. */
    public boolean tierShown(int tier) {
        boolean any = false;
        for (int t = 1; t <= 5; t++) any |= tierRow(t).visible;
        if (!any) return true;
        // Gear of unknown tier only drops out when some tiers have been deselected.
        if (tier == 0) return tierRow(0).visible || tierSelection() == 0;
        return tierRow(tier).visible;
    }

    /** 0 = all five tiers shown, 1-5 = only that tier, -1 = some other mix. */
    public int tierSelection() {
        int count = 0;
        int last = 0;
        for (int t = 1; t <= 5; t++) {
            if (tierRow(t).visible) {
                count++;
                last = t;
            }
        }
        return count == 5 ? 0 : count == 1 ? last : -1;
    }

    /** @param tier 1-5 to show only that tier, 0 for all of them */
    public void selectTier(int tier) {
        for (int t = 1; t <= 5; t++) tierRow(t).visible = tier == 0 || t == tier;
        if (tier != 0) tierRow(0).visible = false;
    }

    public int shownTotal(Stats s) {
        int sum = 0;
        for (int t = 0; t < s.tiers.length; t++) if (tierShown(t)) sum += s.tiers[t];
        return sum;
    }

    public int tierColor(int tier) {
        String id = tier == 0 ? "other" : "t" + tier;
        for (Row r : rows) if (r.id.equals(id)) return r.color;
        return 0xAAAAAA;
    }

    /** Fills in anything missing or out of range after loading. */
    void sanitize() {
        Config d = new Config();
        x = clamp(x, 0, 1);
        y = clamp(y, 0, 1);
        scale = clamp(scale, 0.5, 3);
        popupSeconds = clamp(popupSeconds, 1, 10);
        popupX = clamp(popupX, 0, 1);
        popupY = clamp(popupY, 0, 1);
        popupScale = clamp(popupScale, 0.5, 3);
        opacity = clamp(opacity, 0, 1);
        ringBelow = clamp(ringBelow, 0.05, 0.95);
        if (ringTint == null) ringTint = d.ringTint;
        idleMinutes = Math.max(0, Math.min(60, idleMinutes));
        if (title == null) title = d.title;
        if (serverMatch == null) serverMatch = d.serverMatch;
        if (scope == null) scope = d.scope;
        if (percent == null) percent = d.percent;
        if (source == null) source = d.source;
        if (killMode == null) killMode = d.killMode;
        eventX = clamp(eventX, 0, 1);
        eventY = clamp(eventY, 0, 1);
        eventScale = clamp(eventScale, 0.5, 3);
        eventOpacity = clamp(eventOpacity, 0, 1);
        eventMinLevel = Math.max(0, Math.min(100, eventMinLevel));
        eventMax = Math.max(1, Math.min(10, eventMax));
        eventWarnMinutes = Math.max(0, Math.min(10, eventWarnMinutes));
        eventRows = complete(eventRows, d.eventRows);
        rows = complete(rows, d.rows);
    }

    /** Keeps the user's lines in their order, drops unknown ones and adds any that are missing. */
    private static List<Row> complete(List<Row> rows, List<Row> defaults) {
        List<Row> known = new ArrayList<>();
        if (rows != null) {
            for (Row r : rows) {
                if (r != null && r.id != null && defaults.stream().anyMatch(k -> k.id.equals(r.id))
                    && known.stream().noneMatch(k -> k.id.equals(r.id))) known.add(r);
            }
        }
        // Lines added by an update go after the line they follow by default.
        for (int i = 0; i < defaults.size(); i++) {
            Row row = defaults.get(i);
            if (known.stream().anyMatch(r -> r.id.equals(row.id))) continue;
            int at = 0;
            for (int k = 0; k < known.size(); k++) if (i > 0 && known.get(k).id.equals(defaults.get(i - 1).id)) at = k + 1;
            known.add(at, row);
        }
        return known;
    }

    static double clamp(double v, double lo, double hi) {
        return Double.isNaN(v) ? lo : Math.max(lo, Math.min(hi, v));
    }
}
