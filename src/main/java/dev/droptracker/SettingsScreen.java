package dev.droptracker;

import java.util.Collections;
import java.util.List;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Left: which lines to show, their colour and order. Right: everything else. */
public final class SettingsScreen extends OptionsScreen {
    public SettingsScreen(Screen parent) {
        super(Component.literal("Drop Tracker"), parent);
    }

    @Override
    protected int optionsLeft() {
        return left + 156;
    }

    @Override
    protected void init() {
        layout(c().rows.size(), 416);
        List<Config.Row> rows = c().rows;
        for (int i = 0; i < rows.size(); i++) {
            Config.Row row = rows.get(i);
            int index = i;
            int y = top + i * ROW;
            add(left, y, 96, rowLabel(row), "Show or hide this line", () -> row.visible = !row.visible);
            add(left + 98, y, 16, Component.literal("■").withColor(row.color), "Change colour", () -> row.color = nextColor(row.color));
            Button up = add(left + 116, y, 14, Component.literal("▲"), "Move up", () -> Collections.swap(rows, index, index - 1));
            Button down = add(left + 132, y, 14, Component.literal("▼"), "Move down", () -> Collections.swap(rows, index, index + 1));
            up.active = i > 0;
            down.active = i < rows.size() - 1;
        }

        option("Show tiers", () -> switch (c().tierSelection()) {
                case 0 -> "All";
                case -1 -> "Custom";
                default -> "T" + c().tierSelection() + " only";
            }, () -> c().selectTier(switch (c().tierSelection()) { case 0 -> 5; case -1 -> 0; default -> c().tierSelection() - 1; }),
            "Click to show all tiers or just one. For a mix, use the buttons on the left.\nTotal, last drop and the tier bar follow this. Hidden tiers are still recorded.");
        toggle("Panel", () -> c().enabled, () -> c().enabled = !c().enabled, "Show or hide the whole panel");
        option("Stats", () -> pretty(c().scope), () -> c().scope = next(c().scope), "Which period the panel shows");
        toggle("Count", () -> c().showCount, () -> c().showCount = !c().showCount, "Number of drops");
        toggle("Per hour", () -> c().showPerHour, () -> c().showPerHour = !c().showPerHour, "Drops per hour of active play");
        toggle("Percent", () -> c().showPercent, () -> c().showPercent = !c().showPercent, "Drop percentage");
        option("% means", () -> c().percent == Config.Percent.PER_KILL ? "Per kill" : "Tier share",
            () -> c().percent = next(c().percent),
            "Per kill: chance that a kill gave this tier.\nTier share: how much of all your drops is this tier.");
        toggle("Tier bar", () -> c().tierBar, () -> c().tierBar = !c().tierBar, "Coloured line showing your mix of tiers");
        toggle("Hide empty", () -> c().hideEmptyTiers, () -> c().hideEmptyTiers = !c().hideEmptyTiers, "Hide tiers with no drops yet");
        toggle("Shadow", () -> c().textShadow, () -> c().textShadow = !c().textShadow, "Text shadow");
        option("Pause after", () -> c().idleMinutes == 0 ? "Never" : c().idleMinutes + " min",
            () -> c().idleMinutes = switch (c().idleMinutes) { case 0 -> 1; case 1 -> 2; case 2 -> 5; case 5 -> 10; default -> 0; },
            "Stops the clock when you have no kills or drops for this long, so breaks don't lower your per-hour numbers");
        option("Drops from", () -> pretty(c().source), () -> c().source = next(c().source),
            "Pickups: new gear that reaches your inventory.\nChat: \"dropped: SHOW\" messages.\nBoth: either one, counted once.");
        option("Kills", () -> pretty(c().killMode), () -> c().killMode = next(c().killMode),
            "Mine: mobs you hit that then die.\nNearby: any mob that dies within 24 blocks. Use this if kills by spells or abilities are missed.");
        toggle("New session", () -> c().newSessionOnLaunch, () -> c().newSessionOnLaunch = !c().newSessionOnLaunch,
            "Start a new session each time the game starts");
        toggle("DR only", () -> c().onlyOnServer, () -> c().onlyOnServer = !c().onlyOnServer,
            "Only track and show the panel on Dungeon Realms");
        toggle("Drop popup", () -> c().popup, () -> c().popup = !c().popup, "Flash each new drop on screen.\nUse Move panel to place and resize it.");
        slider("Popup time", (c().popupSeconds - 1) / 9, v -> c().popupSeconds = Math.round((1 + v * 9) * 2) / 2.0,
            v -> c().popupSeconds + "s");
        option("Popup for", () -> c().popupShownTiersOnly ? "Shown tiers" : "All drops",
            () -> c().popupShownTiersOnly = !c().popupShownTiersOnly, "All drops, or only the tiers shown on the panel");
        toggle("Low HP energy bar", () -> c().ring, () -> c().ring = !c().ring,
            "Changes the colour of the server's energy bar above the crosshair while your health is low");
        add(nextX(), nextY(), 128, Component.literal("Low HP colour: ").append(Component.literal(pretty(c().ringTint)).withColor(c().ringTint.rgb)),
            "Colour of the energy bar while your health is low", () -> c().ringTint = next(c().ringTint));
        slider("Low HP below", (c().ringBelow - 0.05) / 0.9, v -> c().ringBelow = Math.round((0.05 + v * 0.9) * 20) / 20.0,
            v -> Math.round(c().ringBelow * 100) + "%");
        slider("Opacity", c().opacity, v -> c().opacity = v, v -> Math.round(v * 100) + "%");
        slider("Size", (c().scale - 0.5) / 2.5, v -> c().scale = Math.round((0.5 + v * 2.5) * 20) / 20.0,
            v -> Math.round(c().scale * 100) + "%");

        int x = left + 156;
        int y = top + (optionIndex + 1) / 2 * ROW + 4;
        add(x, y, 128, Component.literal("Move panel"), "Drag the panel, event timers and drop popup anywhere on screen", () -> minecraft.gui.setScreen(new MoveScreen(this)));
        add(x + 132, y, 128, Component.literal("Drop history"), "Every drop, and totals per day", () -> minecraft.gui.setScreen(new HistoryScreen(this)));
        add(x, y + ROW + 1, 128, Component.literal("Reset session"), "Zero the session. History and daily totals are kept.", DropTrackerMod.tracker::resetSession);
        add(x + 132, y + ROW + 1, 128, Component.literal("Event timers"), "Countdowns for Hot Zones, gateways, rifts and reboots", () -> minecraft.gui.setScreen(new EventsScreen(this)));
        add(x, y + 2 * (ROW + 1), 128, Component.literal("Relic test"), "Spawn rates with and without each relic, and slime and realmbinder drop tables", () -> minecraft.gui.setScreen(new BenchScreen(this)));
        add(x + 132, y + 2 * (ROW + 1), 128, Component.literal("Combat"), "Your damage this session: totals, by monster, by weapon and hit by hit", () -> minecraft.gui.setScreen(new CombatScreen(this)));
        add(x, y + 3 * (ROW + 1), 260, Component.literal("Done"), "Save and close", this::onClose);
    }
}
