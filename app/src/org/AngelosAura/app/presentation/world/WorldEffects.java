package org.AngelosAura.app.presentation.world;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.badlogic.gdx.math.MathUtils;
import org.AngelosAura.app.game.mob.Player;

/** Draws health warnings, potion motes, and damage sparks with translucent primitives. */
public final class WorldEffects {
    static final float DAMAGE_FLASH_SECONDS = 0.12f;
    private static final float LOW_HEALTH_FRACTION = 0.35f;
    private static final Color STRENGTH = new Color(1f, 0.64f, 0.16f, 1f);
    private static final Color SPEED = new Color(0.22f, 0.87f, 1f, 1f);

    /** Reuses colors for the edge gradients across frames. */
    private final Color edge = new Color();

    private final Color transparentEdge = new Color();

    /**
     * Draws soft screen-edge bands in a normalized screen projection before the HUD is drawn.
     *
     * <p>Each potion uses all four edges when active alone. When both are active, each gets a different pair of edges.
     *
     * <p>Time: O(1) average and worst case for a fixed number of bands.<br>
     * Space: O(1) average and worst case beyond the drawing buffer.
     */
    public void drawScreen(ShapeRenderer shapes, Player player) {
        boolean strength = player.strengthPotionSeconds() > 0f;
        boolean speed = player.speedPotionSeconds() > 0f;
        float health = lowHealthIntensity(player.health(), player.maxHealth());
        if (!strength && !speed && health == 0f) return;

        enableBlend();
        shapes.begin(ShapeRenderer.ShapeType.Filled);
        if (strength) drawEdges(shapes, STRENGTH.r, STRENGTH.g, STRENGTH.b, 0.27f, 0.12f, true, !speed);
        if (speed) drawEdges(shapes, SPEED.r, SPEED.g, SPEED.b, 0.27f, 0.10f, !strength, true);
        if (health > 0f) {
            drawEdges(shapes, 1f - 0.5f * health, 0.04f, 0.06f, 0.58f * health, 0.19f, true, true);
        }
        shapes.end();
        Gdx.gl.glDisable(GL20.GL_BLEND);
    }

    /** Returns the continuous warning intensity as health falls below the threshold. */
    static float lowHealthIntensity(int health, int maxHealth) {
        if (maxHealth <= 0) return 0f;
        return Math.clamp(1f - health / (maxHealth * LOW_HEALTH_FRACTION), 0f, 1f);
    }

    /** Fades the chosen pair of edges toward the center using vertex colors. */
    private void drawEdges(ShapeRenderer shapes, float r, float g, float b, float alpha, float depth, boolean horizontal, boolean vertical) {
        edge.set(r, g, b, alpha);
        transparentEdge.set(r, g, b, 0f);
        if (horizontal) {
            shapes.rect(0f, 0f, 1f, depth, edge, edge, transparentEdge, transparentEdge);
            shapes.rect(0f, 1f - depth, 1f, depth, transparentEdge, transparentEdge, edge, edge);
        }
        if (vertical) {
            shapes.rect(0f, 0f, depth, 1f, edge, transparentEdge, transparentEdge, edge);
            shapes.rect(1f - depth, 0f, depth, 1f, transparentEdge, edge, edge, transparentEdge);
        }
    }

    /** Draws motes around the player's translated sprite position for each active potion. */
    static void drawPotionMotes(ShapeRenderer shapes, Player player, float x, float y, float width) {
        if (player.strengthPotionSeconds() > 0f) {
            drawMotes(shapes, x, y, width, Player.POTION_DURATION - player.strengthPotionSeconds(), STRENGTH, 1f);
        }
        if (player.speedPotionSeconds() > 0f) {
            drawMotes(shapes, x, y, width, Player.POTION_DURATION - player.speedPotionSeconds(), SPEED, -1f);
        }
    }

    /**
     * Draws a cycle of rising motes around the actor.
     *
     * <p>Staggered lifetimes and angles derive positions from the potion timer, so no per-frame particle state is needed.
     *
     * <p>Time: O(1) average and worst case for six motes.<br>
     * Space: O(1) average and worst case beyond the drawing buffer.
     */
    private static void drawMotes(ShapeRenderer shapes, float x, float y, float width, float elapsed, Color color, float direction) {
        for (int index = 0; index < 6; index++) {
            float cycle = elapsed * 1.65f + index / 6f;
            float life = cycle - MathUtils.floor(cycle);
            float angle = direction * elapsed * 4f + index * MathUtils.PI2 / 6f;
            float moteX = x + width * (0.5f + 0.6f * MathUtils.cos(angle));
            float moteY = y + width * (0.1f + life * 0.95f + 0.1f * MathUtils.sin(angle));
            float size = width * (0.035f + 0.035f * (1f - life));
            shapes.setColor(color.r, color.g, color.b, 0.8f * MathUtils.sin(life * MathUtils.PI));
            shapes.rect(moteX, moteY, size, size);
        }
    }

    /**
     * Draws a short red and amber burst at the original world-space hit position.
     *
     * <p>Each spark travels along a fixed angle, shrinks, and fades as the burst ages.
     *
     * <p>Time: O(1) average and worst case for nine sparks.<br>
     * Space: O(1) average and worst case beyond the drawing buffer.
     */
    static void drawDamageBurst(ShapeRenderer shapes, float x, float y, float width, float progress) {
        float fade = 1f - progress;
        for (int index = 0; index < 9; index++) {
            float angle = index * MathUtils.PI2 / 9f;
            float distance = width * (0.13f + progress * (0.5f + (index % 3) * 0.22f));
            float size = width * (0.045f + 0.07f * fade);
            float sparkX = x + width * 0.5f + MathUtils.cos(angle) * distance;
            float sparkY = y + width * 0.68f + MathUtils.sin(angle) * distance - width * 0.42f * progress * progress;
            shapes.setColor(1f, index % 3 == 0 ? 0.66f : 0.20f, 0.11f, fade);
            shapes.rect(sparkX - size / 2f, sparkY - size / 2f, size, size);
        }
    }

    /** Enables standard alpha blending for translucent shapes. */
    static void enableBlend() {
        Gdx.gl.glEnable(GL20.GL_BLEND);
        Gdx.gl.glBlendFunc(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA);
    }
}
