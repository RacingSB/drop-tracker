package dev.droptracker;

import com.mojang.blaze3d.platform.InputConstants;
import java.nio.file.Path;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.resources.Identifier;

public final class DropTrackerMod implements ClientModInitializer {
    public static Store store;
    public static Tracker tracker;
    public static Panel panel;
    public static Popup popup;
    public static EnergyRing ring;
    public static Region region;
    public static EventPanel events;
    public static Hud hud;
    public static CombatLog combat;
    /** Screen to open next tick; chat closes itself after running a command, which would close ours too. */
    private static Screen pending;

    @Override
    public void onInitializeClient() {
        Path dir = FabricLoader.getInstance().getConfigDir().resolve("droptracker");
        store = new Store(dir);
        popup = new Popup(store);
        tracker = new Tracker(store, popup);
        panel = new Panel(store, tracker);
        ring = new EnergyRing(store, tracker);
        region = new Region(store, tracker);
        events = new EventPanel(store);
        hud = new Hud(store, tracker);
        combat = new CombatLog(store, tracker, dir);

        KeyMapping.Category category = KeyMapping.Category.register(id("main"));
        KeyMapping settings = key("settings", InputConstants.KEY_K, category);
        KeyMapping history = key("history", InputConstants.UNKNOWN.getValue(), category);
        KeyMapping toggle = key("toggle", InputConstants.UNKNOWN.getValue(), category);

        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            tracker.onTick();
            combat.onTick();
            while (settings.consumeClick()) pending = new SettingsScreen(null);
            while (history.consumeClick()) pending = new HistoryScreen(null);
            while (toggle.consumeClick()) {
                store.config.enabled = !store.config.enabled;
                store.saveConfig();
            }
            if (pending != null) {
                mc.gui.setScreen(pending);
                pending = null;
            }
        });
        ClientReceiveMessageEvents.ALLOW_GAME.register((message, overlay) -> {
            if (overlay || !tracker.active()) return true;
            String text = TierRules.strip(message.getString()).strip();
            if (combat.onChat(text) && store.config.combatHideChat) {
                tracker.onChat(message); // A hidden message does not reach the listener below.
                return false;
            }
            return events.onChat(text);
        });
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
            if (!overlay) tracker.onChat(message);
        });
        ClientPlayConnectionEvents.JOIN.register((handler, sender, mc) -> mc.execute(() -> {
            ring.reset();
            region.reset();
            hud.reset();
            combat.reset();
            events.events.clear();
        }));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, mc) -> mc.execute(() -> {
            tracker.onDisconnect();
            combat.flush();
        }));
        ClientLifecycleEvents.CLIENT_STOPPING.register(mc -> {
            store.saveStatsIfDirty();
            store.saveConfig();
            combat.flushNow();
        });
        HudElementRegistry.attachElementBefore(VanillaHudElements.CHAT, id("panel"), (g, delta) -> {
            Screen screen = Minecraft.getInstance().gui.screen();
            if (store.config.enabled && tracker.active() && !(screen instanceof MoveScreen)) {
                panel.draw(g, g.guiWidth(), g.guiHeight());
            }
        });
        HudElementRegistry.attachElementBefore(VanillaHudElements.CHAT, id("events"), (g, delta) -> {
            if (store.config.events && tracker.active() && !(Minecraft.getInstance().gui.screen() instanceof MoveScreen)) {
                events.draw(g, g.guiWidth(), g.guiHeight());
            }
        });
        HudElementRegistry.attachElementAfter(VanillaHudElements.CHAT, id("popup"), (g, delta) -> {
            if (tracker.active() && !(Minecraft.getInstance().gui.screen() instanceof MoveScreen)) {
                popup.draw(g, g.guiWidth(), g.guiHeight());
            }
        });
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, context) -> dispatcher.register(
            ClientCommands.literal("droptracker")
                .executes(c -> open(new SettingsScreen(null)))
                .then(ClientCommands.literal("history").executes(c -> open(new HistoryScreen(null))))
                .then(ClientCommands.literal("relics").executes(c -> open(new BenchScreen(null))))
                .then(ClientCommands.literal("combat").executes(c -> open(new CombatScreen(null))))
                .then(ClientCommands.literal("events").executes(c -> open(new EventsScreen(null))))
                .then(ClientCommands.literal("move").executes(c -> open(new MoveScreen(null))))
                .then(ClientCommands.literal("reset").executes(c -> {
                    tracker.resetSession();
                    return 1;
                }))));
    }

    private static int open(Screen screen) {
        pending = screen;
        return 1;
    }

    private static KeyMapping key(String name, int code, KeyMapping.Category category) {
        return KeyMappingHelper.registerKeyMapping(new KeyMapping("key.droptracker." + name, code, category));
    }

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath("droptracker", path);
    }
}
