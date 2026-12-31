package dev.droptracker;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;


/** Drag the panel, event timers and drop popup anywhere, scroll over one to resize it. */
public final class MoveScreen extends Screen {
    private final Screen parent;
    /** Topmost first. */
    private final List<Movable> items = List.of(DropTrackerMod.popup, DropTrackerMod.events, DropTrackerMod.panel);
    private Movable selected = DropTrackerMod.panel;
    private boolean dragging;
    private double grabX;
    private double grabY;

    public MoveScreen(Screen parent) {
        super(Component.literal("Move Drop Tracker"));
        this.parent = parent;
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        g.fill(0, 0, width, height, 0x40000000); // no blur, so the server's sidebar stays visible for lining up
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        super.extractRenderState(g, mouseX, mouseY, delta);
        for (Movable m : items.reversed()) {
            m.drawPreview(g, width, height);
            int color = m != selected ? 0xFFFFFFFF : dragging ? 0xFF55FF55 : 0xFFFFFF55;
            g.outline((int) m.left(width) - 1, (int) m.top(height) - 1, (int) m.scaledWidth() + 2, (int) m.scaledHeight() + 2, color);
        }
        g.centeredText(font, "Drag the panel, event timers or drop popup  |  Scroll over one to resize", width / 2, 12, 0xFFFFFFFF);
        g.centeredText(font, "Arrow keys nudge the yellow one  |  Esc when done", width / 2, 24, 0xFFFFFFFF);
    }

    private Movable at(double x, double y) {
        for (Movable m : items) if (m.contains(x, y, width, height)) return m;
        return null;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent e, boolean doubled) {
        Movable hit = at(e.x(), e.y());
        if (e.button() != InputConstants.MOUSE_BUTTON_LEFT || hit == null) return super.mouseClicked(e, doubled);
        selected = hit;
        dragging = true;
        grabX = e.x() - hit.left(width);
        grabY = e.y() - hit.top(height);
        return true;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent e, double dx, double dy) {
        if (!dragging) return super.mouseDragged(e, dx, dy);
        selected.moveTo(e.x() - grabX, e.y() - grabY, width, height);
        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent e) {
        dragging = false;
        return super.mouseReleased(e);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double dx, double dy) {
        Movable hit = at(x, y);
        if (hit != null) selected = hit;
        selected.resize(Math.signum(dy));
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent e) {
        int dx = e.key() == InputConstants.KEY_LEFT ? -1 : e.key() == InputConstants.KEY_RIGHT ? 1 : 0;
        int dy = e.key() == InputConstants.KEY_UP ? -1 : e.key() == InputConstants.KEY_DOWN ? 1 : 0;
        if (dx == 0 && dy == 0) return super.keyPressed(e);
        selected.moveTo(selected.left(width) + dx, selected.top(height) + dy, width, height);
        return true;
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
