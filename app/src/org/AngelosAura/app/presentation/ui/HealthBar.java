package org.AngelosAura.app.presentation.ui;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import org.AngelosAura.app.game.Mob;

/** Draws a health fraction as a colored fill over a rectangular background. */
public final class HealthBar {
    /** Keeps the health-bar drawing operation independent of instance state. */
    private HealthBar() {}

    /**
     * Draws a mob's health bar.
     *
     * <p>Uses the health ratio for fill width and interpolates the fill color between red and
     * green. A mob with zero maximum health has no fill.
     *
     * <p>Time: O(1) average and worst case for at most two rectangles.<br>
     * Space: O(1) for the fill ratio.
     */
    public static void draw(
            ShapeRenderer shapes, Mob mob, float x, float y, float width, float height) {
        float fill = mob.maxHealth() == 0 ? 0f : (float) mob.health() / mob.maxHealth();
        shapes.setColor(Color.DARK_GRAY);
        shapes.rect(x, y, width, height);
        if (fill > 0f) {
            shapes.setColor(1f - fill, fill, 0f, 1f);
            shapes.rect(x, y, width * fill, height);
        }
    }
}
