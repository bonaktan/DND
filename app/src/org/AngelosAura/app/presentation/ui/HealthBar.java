package org.AngelosAura.app.presentation.ui;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import org.AngelosAura.app.game.Mob;

public final class HealthBar {
    private HealthBar() {}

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
