package dev.droptracker;

import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Settings for the event timers. */
public final class EventsScreen extends OptionsScreen {
    public EventsScreen(Screen parent) {
        super(Component.literal("Event Timers"), parent);
    }

    @Override
    protected int optionsLeft() {
        return left;
    }

    @Override
    protected void init() {
        layout(13, 260);
        toggle("Event timers", () -> c().events, () -> c().events = !c().events, "Show a countdown for events announced in chat");
        toggle("Title", () -> c().eventTitle, () -> c().eventTitle = !c().eventTitle, "Show the EVENTS title");
        for (Config.Row row : c().eventRows) {
            add(nextX(), nextY(), 128, rowLabel(row), "Show or hide these events", () -> row.visible = !row.visible);
            add(nextX(), nextY(), 128, Component.literal("■ Colour").withColor(row.color), "Change colour", () -> row.color = nextColor(row.color));
        }
        option("Layout", () -> c().eventCompact ? "Compact" : "Full", () -> c().eventCompact = !c().eventCompact,
            "Full: name and time, with the place underneath.\nCompact: one line per event, place and level only.");
        slider("Min level", c().eventMinLevel / 100.0, v -> c().eventMinLevel = (int) Math.round(v * 20) * 5,
            v -> c().eventMinLevel == 0 ? "Any" : c().eventMinLevel + "+");
        slider("Most shown", (c().eventMax - 1) / 9.0, v -> c().eventMax = 1 + (int) Math.round(v * 9), v -> "" + c().eventMax);
        option("Red when under", () -> c().eventWarnMinutes == 0 ? "Never" : c().eventWarnMinutes + " min",
            () -> c().eventWarnMinutes = switch (c().eventWarnMinutes) { case 0 -> 1; case 1 -> 2; case 2 -> 5; case 5 -> 10; default -> 0; },
            "The time turns red when an event is about to end");
        toggle("Sound", () -> c().eventSound, () -> c().eventSound = !c().eventSound, "Play a sound when a new event appears");
        toggle("Hide in chat", () -> c().eventHideChat, () -> c().eventHideChat = !c().eventHideChat,
            "Hides the \"is active for\" reminders that repeat every minute. New and closed messages stay.");
        toggle("When empty", () -> c().eventShowEmpty, () -> c().eventShowEmpty = !c().eventShowEmpty, "Keep the box on screen when there are no events");
        slider("Opacity", c().eventOpacity, v -> c().eventOpacity = v, v -> Math.round(v * 100) + "%");
        slider("Size", (c().eventScale - 0.5) / 2.5, v -> c().eventScale = Math.round((0.5 + v * 2.5) * 20) / 20.0,
            v -> Math.round(c().eventScale * 100) + "%");
        int y = top + (optionIndex + 1) / 2 * ROW + 4;
        add(left, y, 128, Component.literal("Move"), "Drag it anywhere on screen", () -> minecraft.gui.setScreen(new MoveScreen(this)));
        add(left + 132, y, 128, Component.literal("Done"), "Save and go back", this::onClose);
    }
}
