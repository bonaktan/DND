package org.AngelosAura.app.presentation.ui;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.badlogic.gdx.utils.Align;
import com.badlogic.gdx.utils.Disposable;
import java.util.StringJoiner;
import org.AngelosAura.app.game.MemoizationPuzzle;
import org.AngelosAura.app.presentation.assets.GameTextures;
import org.AngelosAura.app.presentation.world.WorldCamera;

/**
 * Draws numbered dungeon doors and their interactive password scrolls.
 *
 * <p>World labels share the terrain camera. The modal lays text over the existing parchment sprite in screen space.
 *
 * <p>Time: O(d + n) average and worst case for d doors and n displayed characters.<br>
 * Space: O(n) for glyph layout and fixed graphics resources.
 */
public final class MemoizationHud implements Disposable {
    private static final Color INK = new Color(0.20f, 0.10f, 0.05f, 1f);
    private static final Color ERROR_INK = new Color(0.56f, 0.12f, 0.11f, 1f);
    private static final Color SOLVED_INK = new Color(0.17f, 0.36f, 0.18f, 1f);

    private final GameTextures textures;
    private final ShapeRenderer shapes = new ShapeRenderer();
    private final SpriteBatch batch = new SpriteBatch();
    private final BitmapFont font = new BitmapFont();

    /** Borrows the shared scroll texture cache in O(1) time and space, plus graphics initialization. */
    public MemoizationHud(GameTextures textures) {
        this.textures = textures;
    }

    /**
     * Shows visible door numbers, their solved status, the nearby interaction, and overall progress.
     *
     * <p>Time: O(d + n) average and worst case for d doors and n shown characters.<br>
     * Space: O(n) average and worst case for the font layout.
     */
    public void renderWorld(WorldCamera camera, MemoizationPuzzle puzzle, int nearby) {
        int width = Gdx.graphics.getWidth();
        int height = Gdx.graphics.getHeight();
        batch.getProjectionMatrix().setToOrtho2D(0, 0, width, height);
        font.getData().setScale(Math.clamp(height / 600f, 1f, 1.7f));
        batch.begin();
        try {
            for (var door : puzzle.doors()) {
                float x = (0.5f + (door.tile().x() + 0.75f - camera.x()) / camera.viewColumns()) * width;
                float y = (0.5f + (door.tile().y() + 2.15f - camera.y()) / camera.viewRows()) * height;
                if (x >= 0 && x <= width && y >= 0 && y <= height) {
                    boolean solved = puzzle.rememberedAnswer(door.number()) != null;
                    label("Door " + door.number(), x, y, solved ? Color.GREEN : nearby == door.number() ? Color.GOLD : Color.WHITE);
                }
            }
            int unlocked = puzzle.unlockedCount();
            int total = puzzle.doors().size();
            String progress = unlocked == total ? "All doors unlocked" : "Doors unlocked  " + unlocked + "/" + total;
            label(progress, width / 2f, height - 14f, Color.WHITE);
            if (nearby > 0) {
                label("E  Read Door " + nearby + " scroll", width / 2f, Math.min(height * 0.32f, 108f), Color.GOLD);
            }
        } finally {
            batch.end();
        }
    }

    /**
     * Presents one clue, any remembered operands, and editable password feedback.
     *
     * <p>Fits the authored scroll to the viewport without stretching it and keeps text inside the central parchment.
     *
     * <p>Time: O(n) average and worst case for n displayed characters, plus texture loading on first use.<br>
     * Space: O(n) for the text and glyph layout, plus drawing resources.
     */
    public void renderScroll(MemoizationPuzzle puzzle, int number, String guess, boolean incorrect) {
        int width = Gdx.graphics.getWidth();
        int height = Gdx.graphics.getHeight();
        var scroll = textures.memoizationScroll();
        float aspectRatio = (float) scroll.getWidth() / scroll.getHeight();
        float panelWidth = Math.min(860f, Math.min(width * 0.93f, height * 0.72f * aspectRatio));
        float panelHeight = panelWidth / aspectRatio;
        float left = (width - panelWidth) / 2f;
        float bottom = (height - panelHeight) / 2f;
        float center = width / 2f;
        var door = puzzle.door(number);
        Integer answer = puzzle.rememberedAnswer(number);

        shapes.getProjectionMatrix().setToOrtho2D(0, 0, width, height);
        Gdx.gl.glEnable(GL20.GL_BLEND);
        Gdx.gl.glBlendFunc(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA);
        shapes.begin(ShapeRenderer.ShapeType.Filled);
        shapes.setColor(0.04f, 0.025f, 0.02f, 0.76f);
        shapes.rect(0, 0, width, height);
        shapes.end();
        Gdx.gl.glDisable(GL20.GL_BLEND);

        batch.getProjectionMatrix().setToOrtho2D(0, 0, width, height);
        float scale = Math.clamp(panelWidth / 440f, 0.6f, 1.8f);
        font.getData().setScale(scale);
        batch.begin();
        try {
            batch.draw(scroll, left, bottom, panelWidth, panelHeight);
            text("Door " + number, center, bottom + panelHeight * 0.76f, INK);
            text("Password = " + door.expression(), center, bottom + panelHeight * 0.64f, INK);

            var remembered = new StringJoiner("    ");
            for (int reference : door.references()) {
                Integer value = puzzle.rememberedAnswer(reference);
                if (value != null) {
                    remembered.add("Door " + reference + " = " + value);
                }
            }
            font.getData().setScale(scale * 0.86f);
            if (remembered.length() > 0) {
                text(remembered.toString(), center, bottom + panelHeight * 0.52f, INK);
            } else if (!door.references().isEmpty()) {
                text("Use the passwords from the named doors", center, bottom + panelHeight * 0.52f, INK);
            }
            font.getData().setScale(scale);
            if (answer == null) {
                text("Answer  " + (guess.isEmpty() ? "_" : guess), center, bottom + panelHeight * 0.40f, INK);
                text(incorrect ? "Incorrect password" : "Enter up to six digits", center, bottom + panelHeight * 0.28f, incorrect ? ERROR_INK : INK);
            } else {
                text("Unlocked  " + answer, center, bottom + panelHeight * 0.40f, SOLVED_INK);
            }
            label(answer == null ? "Enter  Submit     Esc  Close" : "Enter / Esc  Close", center, bottom + panelHeight * 0.08f, Color.WHITE);
        } finally {
            batch.end();
        }
    }

    /** Draws a centered world label with a shadow in O(n) time and space for n characters. */
    private void label(String text, float x, float y, Color color) {
        text(text, x + 1f, y - 1f, Color.BLACK);
        text(text, x, y, color);
    }

    /** Draws centered text in O(n) average and worst-case time and space for n characters. */
    private void text(String text, float x, float y, Color color) {
        font.setColor(color);
        font.draw(batch, text, x, y, 0f, Align.center, false);
    }

    /** Releases modal drawing resources in O(1) time and space, plus graphics disposal. */
    @Override
    public void dispose() {
        shapes.dispose();
        batch.dispose();
        font.dispose();
    }
}
