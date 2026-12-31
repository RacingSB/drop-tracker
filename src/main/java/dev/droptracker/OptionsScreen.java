package dev.droptracker;

import java.util.Locale;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleFunction;
import java.util.function.Supplier;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Shared parts of the settings screens: buttons that change a setting, laid out two to a row. */
abstract class OptionsScreen extends Screen {
    protected static final int MAX_ROW = 15;
    private static final int[] PALETTE = {
        0xFFFFFF, 0xAAAAAA, 0x555555, 0xFF5555, 0xAA0000, 0xFFAA00, 0xFFFF55, 0x55FF55,
        0x00AA00, 0x55FFFF, 0x00AAAA, 0x5555FF, 0x0000AA, 0xFF55FF, 0xAA00AA};

    private final Screen parent;
    protected int left;
    protected int top;
    protected int optionIndex;
    /** Line pitch and button height; squeezed on small windows so everything fits. */
    protected int ROW = MAX_ROW;
    protected int H = MAX_ROW - 1;

    OptionsScreen(Component title, Screen parent) {
        super(title);
        this.parent = parent;
    }

    protected static Config c() {
        return DropTrackerMod.store.config;
    }

    /** Sizes the screen to hold this many lines. */
    protected void layout(int lines, int totalWidth) {
        left = Math.max(4, (width - totalWidth) / 2);
        ROW = Math.max(10, Math.min(MAX_ROW, (height - 22) / lines));
        H = ROW - 1;
        top = Math.max(18, (height - lines * ROW) / 2);
        optionIndex = 0;
    }

    /** Where the two option columns start. */
    protected abstract int optionsLeft();

    protected static Component rowLabel(Config.Row row) {
        return Component.literal((row.visible ? "✔ " : "✘ ") + Config.rowName(row.id)).withColor(row.visible ? 0xFFFFFF : 0x888888);
    }

    protected Button add(int x, int y, int w, Component label, String tip, Runnable action) {
        return addRenderableWidget(Button.builder(label, b -> {
            action.run();
            if (minecraft.gui.screen() == this) rebuildWidgets();
        }).bounds(x, y, w, H).tooltip(Tooltip.create(Component.literal(tip))).build());
    }

    protected int nextX() {
        return optionsLeft() + (optionIndex % 2) * 132;
    }

    protected int nextY() {
        return top + (optionIndex++ / 2) * ROW;
    }

    protected void option(String name, Supplier<String> value, Runnable change, String tip) {
        add(nextX(), nextY(), 128, Component.literal(name + ": " + value.get()), tip, change);
    }

    protected void toggle(String name, Supplier<Boolean> value, Runnable change, String tip) {
        option(name, () -> value.get() ? "ON" : "OFF", change, tip);
    }

    protected void slider(String name, double start, DoubleConsumer set, DoubleFunction<String> text) {
        addRenderableWidget(new AbstractSliderButton(nextX(), nextY(), 128, H, Component.literal(name + ": " + text.apply(start)), start) {
            @Override
            protected void updateMessage() {
                setMessage(Component.literal(name + ": " + text.apply(value)));
            }

            @Override
            protected void applyValue() {
                set.accept(value);
            }
        });
    }

    protected static <E extends Enum<E>> E next(E e) {
        E[] all = e.getDeclaringClass().getEnumConstants();
        return all[(e.ordinal() + 1) % all.length];
    }

    protected static String pretty(Enum<?> e) {
        String s = e.name().toLowerCase(Locale.ROOT).replace('_', ' ');
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    protected static int nextColor(int color) {
        for (int i = 0; i < PALETTE.length; i++) if (PALETTE[i] == color) return PALETTE[(i + 1) % PALETTE.length];
        return PALETTE[0];
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        super.extractRenderState(g, mouseX, mouseY, delta);
        g.centeredText(font, title, width / 2, top - 13, 0xFFFFAA00);
    }

    @Override
    public void onClose() {
        DropTrackerMod.store.saveConfig();
        minecraft.gui.setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
