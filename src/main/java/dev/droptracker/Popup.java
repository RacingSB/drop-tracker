package dev.droptracker;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import org.joml.Vector2i;

/** Flashes each new drop on screen, drawn with the game's own tooltip so it looks exactly like hovering the item. */
public final class Popup extends Movable {
    /** Space around the text taken up by the tooltip frame. */
    private static final int FRAME = 5;
    private static final int MAX_QUEUED = 5;

    private record Content(Object key, List<Component> lines, Identifier style) {}

    private final Store store;
    private final ArrayDeque<Content> queue = new ArrayDeque<>();
    private long shownAt;

    public Popup(Store store) {
        this.store = store;
    }

    @Override protected double x() { return store.config.popupX; }
    @Override protected double y() { return store.config.popupY; }
    @Override protected double scale() { return store.config.popupScale; }
    @Override protected void setScale(double scale) { store.config.popupScale = scale; }

    @Override
    protected void setPosition(double x, double y) {
        store.config.popupX = x;
        store.config.popupY = y;
    }

    /** @param stack the item, or null when only its text is known */
    public void show(Store.Drop drop, ItemStack stack) {
        Config c = store.config;
        if (!c.popup || c.popupShownTiersOnly && !c.tierShown(drop.tier)) return;
        if (queue.size() >= MAX_QUEUED) queue.removeLast();
        if (queue.isEmpty()) shownAt = System.currentTimeMillis();
        queue.add(content(drop, stack));
    }

    /** Swaps in a more complete version of an item that is still waiting or on screen. */
    public void update(Store.Drop drop, ItemStack stack) {
        List<Content> all = new ArrayList<>(queue);
        all.replaceAll(c -> c.key == drop ? content(drop, stack) : c);
        queue.clear();
        queue.addAll(all);
    }

    public boolean visible() {
        long length = Math.round(store.config.popupSeconds * 1000);
        long now = System.currentTimeMillis();
        // With more drops waiting, move on sooner so they do not show up late.
        while (!queue.isEmpty() && now - shownAt >= (queue.size() > 1 ? Math.min(length, 1000) : length)) {
            queue.removeFirst();
            shownAt = now;
        }
        return !queue.isEmpty();
    }

    private Content content(Store.Drop drop, ItemStack stack) {
        if (stack != null) {
            return new Content(drop, Screen.getTooltipFromItem(Minecraft.getInstance(), stack), stack.get(DataComponents.TOOLTIP_STYLE));
        }
        List<Component> lines = new ArrayList<>();
        lines.add(Component.literal(drop.name).withColor(store.config.tierColor(drop.tier)));
        for (String l : drop.lore) lines.add(Component.literal(l).withColor(0xAAAAAA));
        return new Content(drop, lines, null);
    }

    public void draw(GuiGraphicsExtractor g, int screenWidth, int screenHeight) {
        if (visible()) draw(g, queue.getFirst(), screenWidth, screenHeight);
    }

    @Override
    public void drawPreview(GuiGraphicsExtractor g, int screenWidth, int screenHeight) {
        Store.Drop drop;
        if (store.history.isEmpty()) {
            drop = new Store.Drop();
            drop.tier = 5;
            drop.name = "Royal Platemail Boots";
            drop.lore = List.of("HP: +3429", "ARMOR: +14 - 16", "ENERGY REGEN: +10.24/s", "", "DEX: +288", "VIT: +291", "", "Uncommon [Lv 93]");
        } else {
            drop = store.history.getLast();
        }
        draw(g, queue.isEmpty() ? content(drop, null) : queue.getFirst(), screenWidth, screenHeight);
    }

    private void draw(GuiGraphicsExtractor g, Content content, int screenWidth, int screenHeight) {
        Font font = Minecraft.getInstance().font;
        List<ClientTooltipComponent> parts = new ArrayList<>();
        int w = 0;
        int h = content.lines.size() == 1 ? -2 : 0; // same sum the game uses
        for (Component line : content.lines) {
            ClientTooltipComponent part = ClientTooltipComponent.create(line.getVisualOrderText());
            parts.add(part);
            w = Math.max(w, part.getWidth(font));
            h += part.getHeight(font);
        }
        width = w + FRAME * 2;
        height = h + FRAME * 2;
        g.nextStratum();
        g.pose().pushMatrix();
        g.pose().translate((float) left(screenWidth), (float) top(screenHeight));
        g.pose().scale((float) scale(), (float) scale());
        g.tooltip(font, parts, 0, 0, (sw, sh, mx, my, tw, th) -> new Vector2i(FRAME, FRAME), content.style, true);
        g.pose().popMatrix();
    }
}