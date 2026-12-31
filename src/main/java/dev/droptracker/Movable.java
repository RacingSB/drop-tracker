package dev.droptracker;

import net.minecraft.client.gui.GuiGraphicsExtractor;

/** Something on the HUD that can be dragged and resized. Positions are fractions of the free screen space. */
public abstract class Movable {
    /** Size in unscaled pixels after the last layout. */
    protected int width = 100;
    protected int height = 40;

    protected abstract double x();
    protected abstract double y();
    protected abstract double scale();
    protected abstract void setPosition(double x, double y);
    protected abstract void setScale(double scale);
    /** Draws it for the move screen, with sample content if there is nothing to show. */
    public abstract void drawPreview(GuiGraphicsExtractor g, int screenWidth, int screenHeight);

    public double scaledWidth() {
        return width * scale();
    }

    public double scaledHeight() {
        return height * scale();
    }

    public double left(int screenWidth) {
        return Math.max(0, screenWidth - scaledWidth()) * x();
    }

    public double top(int screenHeight) {
        return Math.max(0, screenHeight - scaledHeight()) * y();
    }

    public boolean contains(double px, double py, int screenWidth, int screenHeight) {
        double l = left(screenWidth);
        double t = top(screenHeight);
        return px >= l && px <= l + scaledWidth() && py >= t && py <= t + scaledHeight();
    }

    public void moveTo(double left, double top, int screenWidth, int screenHeight) {
        double freeX = screenWidth - scaledWidth();
        double freeY = screenHeight - scaledHeight();
        setPosition(freeX <= 0 ? 0 : Config.clamp(left / freeX, 0, 1), freeY <= 0 ? 0 : Config.clamp(top / freeY, 0, 1));
    }

    public void resize(double steps) {
        setScale(Math.round(Config.clamp(scale() + steps * 0.05, 0.5, 3) * 100) / 100.0);
    }
}