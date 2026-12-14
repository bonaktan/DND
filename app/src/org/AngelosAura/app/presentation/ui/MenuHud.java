package org.AngelosAura.app.presentation.ui;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.graphics.glutils.HdpiUtils;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.badlogic.gdx.utils.Align;
import com.badlogic.gdx.utils.Disposable;
import java.util.List;

/**
 * Draws a main or pause menu in screen coordinates.
 *
 * <p>A dark background keeps the labels legible over either the world or a cleared screen.
 */
public final class MenuHud implements Disposable {
    private final ShapeRenderer shapes = new ShapeRenderer();
    private final SpriteBatch batch = new SpriteBatch();
    private final BitmapFont font = new BitmapFont();

    /**
     * Draws the title, entries, operation status, and keyboard instructions.
     *
     * <p>Sets the viewport to the full window and shares the current screen projection between the background and text.
     *
     * <p>Time: O(n) average and worst case for n displayed characters.<br>
     * Space: O(n) average and worst case for text layout and drawing buffers.
     */
    public void render(String title, List<String> entries, int selected, boolean overlay, String status, String escapeAction) {
        int width = Gdx.graphics.getWidth();
        int height = Gdx.graphics.getHeight();
        if (width <= 0 || height <= 0) return;
        HdpiUtils.glViewport(0, 0, width, height);
        batch.getProjectionMatrix().setToOrtho2D(0, 0, width, height);
        // The setter invalidates ShapeRenderer's cached combined matrix after a resize.
        shapes.setProjectionMatrix(batch.getProjectionMatrix());
        Gdx.gl.glEnable(GL20.GL_BLEND);
        Gdx.gl.glBlendFunc(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA);
        shapes.begin(ShapeRenderer.ShapeType.Filled);
        shapes.setColor(0.02f, 0.03f, 0.06f, overlay ? 0.8f : 1f);
        shapes.rect(0, 0, width, height);
        shapes.end();
        Gdx.gl.glDisable(GL20.GL_BLEND);
        float scale = Math.clamp(height / 540f, 1f, 2f);
        font.getData().setScale(scale);
        batch.begin();
        font.setColor(Color.WHITE);
        font.draw(batch, title, 0, height * 0.75f, width, Align.center, false);
        float y = height * 0.62f;
        float spacing = spacing(height, entries.size());
        for (int i = 0; i < entries.size(); i++) {
            font.setColor(i == selected ? Color.GOLD : Color.WHITE);
            font.draw(batch, (i == selected ? ">  " : "") + entries.get(i), 0, y - i * spacing, width, Align.center, false);
        }
        font.setColor(Color.LIGHT_GRAY);
        font.draw(batch, status, width * 0.1f, height * 0.17f, width * 0.8f, Align.center, true);
        String controls = "Click or use Up / Down and Enter";
        if (!escapeAction.isEmpty()) controls += "    Esc to " + escapeAction;
        font.draw(batch, controls, 0, height * 0.09f, width, Align.center, false);
        batch.end();
    }

    /**
     * Draws Dove’s story over the world.
     *
     * <p>Wraps the story within the panel’s text area. Time: O(n) average and worst case for n displayed characters.<br>
     * Space: O(n) average and worst case for text layout and drawing buffers.
     */
    public void renderDoveDialog(String story) {
        int width = Gdx.graphics.getWidth();
        int height = Gdx.graphics.getHeight();
        if (width <= 0 || height <= 0) return;
        HdpiUtils.glViewport(0, 0, width, height);
        batch.getProjectionMatrix().setToOrtho2D(0, 0, width, height);
        shapes.setProjectionMatrix(batch.getProjectionMatrix());
        float scale = Math.clamp(height / 540f, 1f, 2f);
        float panelWidth = Math.min(width * 0.92f, 540f * scale);
        float panelHeight = Math.min(height * 0.8f, 160f * scale);
        float left = (width - panelWidth) / 2f;
        float bottom = height * 0.18f;
        shapes.begin(ShapeRenderer.ShapeType.Filled);
        shapes.setColor(0.02f, 0.03f, 0.06f, 1f);
        shapes.rect(left, bottom, panelWidth, panelHeight);
        shapes.end();

        font.getData().setScale(scale);
        batch.begin();
        font.setColor(Color.GOLD);
        float top = bottom + panelHeight;
        float padding = 16f * scale;
        font.draw(batch, "Dove", left + padding, top - padding);
        font.setColor(Color.WHITE);
        font.draw(batch, story, left + padding, top - 44f * scale, panelWidth - 2f * padding, Align.left, true);
        font.setColor(Color.LIGHT_GRAY);
        font.draw(batch, "E / Esc  Close", left + padding, bottom + 27f * scale);
        batch.end();
    }

    /**
     * Finds the menu entry under a pointer in top-left screen coordinates.
     *
     * <p>Uses the same centered row spacing as rendering, with bounded horizontal and vertical hit areas.
     */
    public static int entryAt(int x, int y, int width, int height, int count) {
        if (x < width * 0.2f || x > width * 0.8f) return -1;
        float spacing = spacing(height, count);
        float screenY = height - y;
        for (int i = 0; i < count; i++) {
            float top = height * 0.62f - i * spacing;
            if (screenY <= top + spacing * 0.25f && screenY > top - spacing * 0.75f) return i;
        }
        return -1;
    }

    /** Calculates the shared vertical spacing of menu entries. */
    private static float spacing(int height, int count) {
        float scale = Math.clamp(height / 540f, 1f, 2f);
        return Math.min(36f * scale, height * 0.43f / Math.max(1, count));
    }

    /** Releases menu drawing resources. */
    @Override
    public void dispose() {
        shapes.dispose();
        batch.dispose();
        font.dispose();
    }
}
