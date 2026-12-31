package dev.droptracker;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

/** Plain-Java checks, run by build.ps1. */
public final class RulesTest {
    private static int failures;

    private static void eq(Object expected, Object actual, String what) {
        if (Objects.equals(expected, actual)) return;
        failures++;
        System.err.println("FAIL " + what + ": expected " + expected + ", got " + actual);
    }

    private static int item(String path) {
        return TierRules.classify(path, path, -1, List.of());
    }

    public static void main(String[] args) throws Exception {
        String[] armor = {"leather", "chainmail", "iron", "diamond", "golden"};
        for (int t = 1; t <= 5; t++) {
            for (String piece : new String[] {"helmet", "chestplate", "leggings", "boots"}) {
                eq(t, item(armor[t - 1] + "_" + piece), armor[t - 1] + "_" + piece);
            }
        }
        eq(1, item("wooden_sword"), "wooden_sword");
        eq(2, item("stone_axe"), "stone_axe");
        eq(5, item("golden_shovel"), "polearm");
        for (String s : new String[] {"golden_pickaxe", "diamond", "gold_ingot", "bowl", "leather", "swordfish", "iron_ore"}) {
            eq(TierRules.NOT_GEAR, item(s), s);
        }
        eq(5, TierRules.classify("bow", "bow", 0xFFFF55, List.of()), "yellow bow");
        eq(4, TierRules.classify("bow", "bow", -1, List.of("Tier 4")), "lore tier");
        eq(3, TierRules.classify("paper", "gear/t3_sword", -1, List.of()), "custom model tier");
        eq(TierRules.OTHER, item("crossbow"), "unknown crossbow");
        eq(5, TierRules.classifyText("Golden Helmet", -1, List.of()), "text golden");
        eq("Rare", TierRules.rarity(List.of("HP: +500", "RARE")), "rarity");
        eq("", TierRules.rarity(List.of("Increases rare drops")), "no rarity");
        eq("Fire Imp dropped: SHOW", TierRules.strip("§c§l§eFire Imp§a dropped: SHOW"), "strip");

        Stats s = new Stats();
        eq("--/h", s.perHour(1), "rate before a minute");
        eq("--%", Stats.percent(1, 0), "percent without kills");
        s.activeMs = 1_800_000;
        eq("24/h", s.perHour(12), "per hour");
        eq("2.0/h", s.perHour(1), "small per hour");
        eq("5.00%", Stats.percent(5, 100), "percent");
        eq("42m 26s", Stats.duration(2_546_000), "duration");

        List<String> ground = List.of("HP: +3429", "ARMOR: +14 - 16", "ENERGY REGEN: +10.24/s", "", "DEX: +288", "VIT: +291", "", "Uncommon [Lv 93]");
        List<String> held = List.of("HP: +3429 (3203-3451)", "ARMOR: +14 - 16 (14-15, 16-17)", "ENERGY REGEN: +10.24/s (10.13-10.41)", "",
            "DEX: +288 (275-300)", "VIT: +291 (275-300)", "", "Uncommon [Lv 93]", "Durability: 1645 / 2500");
        eq(TierRules.stable(ground), TierRules.stable(held), "roll ranges ignored");
        eq(true, TierRules.sameStats(ground, held), "same boots");
        eq(false, TierRules.sameStats(ground, List.of("HP: +3300", "ARMOR: +14 - 16", "ENERGY REGEN: +10.30/s", "DEX: +280", "Uncommon [Lv 93]")), "different boots");

        eq(false, TierRules.sameStats(List.of("HP: +3210", "DEX: +288", "VIT: +291"), List.of("HP: +3222", "DEX: +288", "VIT: +291")), "one roll differs");
        Config c = new Config();
        Stats mix = new Stats();
        mix.tiers = new int[] {1, 2, 3, 4, 5, 6};
        eq(21, c.shownTotal(mix), "all tiers total");
        c.selectTier(5);
        eq(5, c.tierSelection(), "T5 only");
        eq(6, c.shownTotal(mix), "T5 only total");
        c.rows.stream().filter(r -> r.id.equals("t4")).forEach(r -> r.visible = true);
        eq(-1, c.tierSelection(), "custom mix");
        eq(11, c.shownTotal(mix), "T4 + T5 total");
        c.selectTier(0);
        eq(21, c.shownTotal(mix), "back to all");
        c.rows.forEach(r -> r.visible = false);
        eq(21, c.shownTotal(mix), "no tier lines means everything");

        {
        Bench b = new Bench();
        Bench.Tally with = b.tally("Relic of Realmbinding", 5);
        with.binderKills = 100_000; with.binders = 385;
        Bench.Tally none = b.tally("None", 5);
        none.binderKills = 100_000; none.binders = 300;
        eq("0.283", String.format(java.util.Locale.ROOT, "%.3f", Bench.increase(385, 100_000, 300, 100_000)[0]), "increase");
        eq(Bench.Verdict.GOOD, b.verdict(Bench.Effect.REALMBINDERS, -1), "28% more is as promised");
        with.binders = 300;
        eq(Bench.Verdict.LOW, b.verdict(Bench.Effect.REALMBINDERS, 5), "no increase is lower than promised");
        with.binders = 8; with.binderKills = 3000; none.binders = 6; none.binderKills = 3000;
        eq(Bench.Verdict.EARLY, b.verdict(Bench.Effect.REALMBINDERS, -1), "few spawns prove nothing");
        eq(0, b.sum(Bench.Effect.REALMBINDERS, true, 1).binders, "tiers kept apart");
        eq(null, Bench.increase(3, 100, 0, 100), "no baseline yet");
        Bench.Loot loot = new Bench.Loot();
        loot.add(java.util.List.of(java.util.Map.entry("Orb of Chaos", 2), java.util.Map.entry("Orb of Chaos", 1)));
        loot.add(java.util.List.of());
        eq("1/3/2/1", loot.items.get("Orb of Chaos").kills + "/" + loot.items.get("Orb of Chaos").total + "/" + loot.kills + "/" + loot.empty, "loot counted per kill");
        }
        {
            Store ts = new Store(Files.createTempDirectory("droptracker-tablets"));
            TabletWatcher w = new TabletWatcher(ts);
            TabletWatcher.Moment hoard = new TabletWatcher.Moment("Relic of Hoarding", "Stone Forest", 40);
            String rogue = "Fated Tablet: The Rogue";
            var one = java.util.List.of(new TabletWatcher.Held(rogue, 5, java.util.List.of("Epic gear"), 1));
            var two = java.util.List.of(new TabletWatcher.Held(rogue, 5, java.util.List.of("Epic gear"), 2));
            var none = java.util.List.<TabletWatcher.Held>of();
            ts.tablet().kills = 45;
            w.onInventory(none, true, false, 0, hoard);
            w.onGround(rogue, 1, 10_000, hoard);
            w.onAnnounced(rogue, "Wicked Orc", 10_100, hoard);
            w.onInventory(one, true, false, 14_000, new TabletWatcher.Moment("None", "Elsewhere", 45));
            Store.Tablet got = ts.tablets().getFirst();
            eq("The Rogue/5/Stone Forest/Wicked Orc/Relic of Hoarding/40/false", got.name + "/" + got.tier + "/" + got.place + "/" + got.mob + "/" + got.relic + "/" + got.kills + "/" + got.second, "tablet recorded as it dropped");
            eq("5/40", ts.tablet().kills + "/" + ts.tablet().last, "count restarts at the drop");
            w.onInventory(none, true, false, 20_000, hoard);
            w.onInventory(one, true, false, 30_000, hoard);
            eq(1, ts.tablets().size(), "taken back out of an altar or off the ground is not new");
            w.onInventory(two, true, true, 40_000, hoard);
            w.onInventory(two, true, false, 40_500, hoard);
            w.onInventory(two, true, false, 45_000, hoard);
            eq(1, ts.tablets().size(), "taken from a bank is not new");
            w.onInventory(none, true, false, 50_000, hoard);
            w.onRitual();
            w.onGround(rogue, 1, 60_000, hoard);
            w.onGround("Fated Tablet: The Veil", 1, 60_050, hoard);
            w.onInventory(java.util.List.of(new TabletWatcher.Held(rogue, 5, java.util.List.of(), 1), new TabletWatcher.Held("Fated Tablet: The Veil", 5, java.util.List.of(), 1)), true, false, 62_000, hoard);
            Bench.Tally th = ts.bench().tally("Relic of Hoarding", 5);
            eq("3/2/1/2", ts.tablets().size() + "/" + th.tablets + "/" + th.tabletSeconds + "/" + ts.bench().place("Stone Forest", 5).tablets, "second tablet from one drop");
            eq(3L, ts.today().tablets, "all three count as tablets");
        }
        {
            CombatStats cs = new CombatStats();
            String[] lines = {"1000 DMG -> Fire Imp [9000 HP]", "2000 \u2726DMG -> \u2739 Fire Imp [7000 HP]", "1010 \u273EDMG -> Rift Minion [0 HP]", "45 DMG (Thorns) -> Fire Imp [6955 HP]"};
            for (int i = 0; i < lines.length; i++) cs.add(CombatStats.parse(lines[i], 1000 + i * 1000L, "Reaper"));
            eq("2/1500/2000/1/4055/3000", cs.all.hits + "/" + cs.all.average() + "/" + cs.all.best + "/" + cs.all.crits + "/" + cs.all.damage + "/" + cs.all.activeMs, "combat totals");
            eq("[Fire Imp, Rift Minion]", cs.mobs.keySet().toString(), "elemental symbol left off the name");
            eq(1, cs.mobs.get("Rift Minion").kills, "0 HP is a kill");
            eq(1010L, cs.types.get(CombatStats.Type.ABILITY)[1], "Death's Grasp kept apart");
            eq(1352L, cs.all.dps(), "damage per second");
            eq(null, CombatStats.parse("<G> Bob: 5 DMG -> you [3 HP]", 0, ""), "player chat is not a hit");
            CombatStats seq = new CombatStats();
            String[] chat = {"800 DMG -> Imp [9000 HP]", "* TARGET SHATTERED *", "1300 DMG -> Imp [7700 HP]", "* TARGET SCORCHED *",
                "* TARGET CLEAVED *", "* CRIT *", "400 \u2726DMG -> Imp [7300 HP]", "200 DMG -> Wolf [500 HP]",
                "* TARGET EXECUTED *", "* OPPONENT BLOCKED (Imp) *", "900 DMG -> Imp [6400 HP]"};
            long[] ticks = {0, 5, 5, 5, 10, 10, 10, 10, 15, 15, 20};
            for (int i = 0; i < chat.length; i++) {
                CombatStats.Event e = seq.read(chat[i], ticks[i] * 50, ticks[i], "Reaper");
                if (e.hit() != null) seq.add(e.hit());
            }
            StringBuilder told = new StringBuilder();
            for (CombatStats.Hit h : seq.recent.reversed()) told.append(h.damage()).append(h.procs()).append(h.effect()).append(h.splash() ? "+" : "").append(' ');
            eq("800[] 1300[Shatter]Scorched 400[Cleave, Crit] 200[Cleave]+ 900[] ", told.toString(), "procs belong to the right hits");
            eq("850/1300/600/5", seq.plain.average() + "/" + seq.procs.get("Shatter").average() + "/" + seq.procs.get("Cleave").average() + "/" + seq.attacks, "proc averages");
            eq("{Monster blocked=1, Scorched=1}", seq.others.toString(), "blocks and ailments");
            eq(null, seq.read("* YOU ARE NOW LAWFUL *", 0, 20, ""), "alignment is not combat");
            eq("{57352=slowness, 57600=ring_energy 0, 57601=ring_energy 1}", new java.util.TreeMap<>(Hud.parse(new java.io.StringReader("{\"providers\":[{\"file\":\"a:hud/effect_slowness.png\",\"chars\":[\"\uE008\"]},{\"file\":\"a:hud/ring_energy.png\",\"chars\":[\"\uE100\uE101\"]}]}"))).toString(), "icons");
        }
        Events ev = new Events();
        eq(Events.Seen.NEW, ev.onChat("A level 95 Exquisite Infernal Gateway has appeared near Great Forge of Avalon.", 0), "gateway appears");
        eq(Events.Seen.REPEAT, ev.onChat("A level 95 Exquisite Infernal Gateway near Great Forge of Avalon is active for 29m.", 60_000), "gateway reminder");
        eq(1_800_000L, ev.running(60_000).getFirst().ends(), "gateway lasts 30 minutes");
        eq(Events.Seen.NEW, ev.onChat("Al Sahra is an active Hot Zone for 17mins 11s.", 0), "hot zone on arrival");
        eq(1_031_000L, ev.running(0).getFirst().ends(), "hot zone time, soonest first");
        eq(Events.Seen.NOTHING, ev.onChat("<G> Bob: Avalon is now an active Hot Zone.", 0), "player chat ignored");
        eq(Events.Seen.ENDED, ev.onChat("The level 95 Exquisite Infernal Gateway near Great Forge of Avalon has closed.", 0), "gateway closes");
        eq(1, ev.running(0).size(), "only hot zone left");
        ev.onChat("A level 90 Exquisite Infernal Gateway near Nymph Caverns is active for 29m.", 0);
        ev.onChat("A level 90 Exquisite Infernal Gateway near Nymph Caverns is active for 22m.", 27_000);
        eq(Events.Seen.REPEAT, ev.onChat("A level 90 Exquisite Infernal Gateway near Nymph Caverns is active for 28m.", 60_000), "two gateways at one spot");
        eq(3, ev.running(60_000).size(), "both kept");
        ev.onChat("The level 90 Exquisite Infernal Gateway near Nymph Caverns has closed.", 61_000);
        ev.onChat("WARNING: A SCHEDULED REBOOT WILL OCCUR IN 30 MINUTES OR LATER (12:30 AM ET)", 0);
        eq(true, ev.running(1_900_000).getFirst().rough(), "reboot kept past its time");
        ev.onChat("Loading Shard - NA-1", 0);
        eq(0, ev.running(0).size(), "changing shard clears events");

        Path safe = Files.createTempDirectory("droptracker-power");
        Store st = new Store(safe);
        st.today().kills = 5;
        st.markDirty();
        st.saveStatsIfDirty();
        st.today().kills = 6;
        st.markDirty();
        st.saveStatsInBackground();
        st.markDirty();
        st.saveStatsIfDirty();
        eq(6L, (long) new Store(safe).today().kills, "saved");
        Files.write(safe.resolve("stats.json"), new byte[1107]);
        eq(6L, (long) new Store(safe).today().kills, "blanked file recovered from the backup");

        Path dir = Files.createTempDirectory("droptracker-test");
        Store a = new Store(dir);
        Store.Drop d = new Store.Drop();
        d.tier = 5;
        d.name = "Test Helm";
        a.addDrop(d);
        a.session().kills = 4;
        a.saveStatsIfDirty();
        a.config.x = 0.25;
        a.saveConfig();
        Store b = new Store(dir);
        eq(1, b.allTime().tiers[5], "reloaded all time");
        eq(0, b.session().total(), "new session on launch");
        eq("Test Helm", b.history.getLast().name, "reloaded history");
        eq(0.25, b.config.x, "reloaded position");
        Files.writeString(dir.resolve("stats.json"), "{broken");
        eq(0, new Store(dir).allTime().total(), "broken stats file");
        try (var files = Files.list(dir)) {
            eq(true, files.anyMatch(f -> f.getFileName().toString().startsWith("stats.json.broken-")), "broken file kept");
        }
        try (var files = Files.list(dir)) {
            for (Path f : files.toList()) Files.delete(f);
        }
        Files.delete(dir);

        if (failures > 0) System.exit(1);
        System.out.println("All checks passed");
    }
}
