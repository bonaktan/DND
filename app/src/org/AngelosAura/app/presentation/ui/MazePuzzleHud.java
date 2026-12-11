package org.AngelosAura.app.presentation.ui;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.utils.Align;
import com.badlogic.gdx.utils.Disposable;
import org.AngelosAura.app.game.content.TreeMaze;
import org.AngelosAura.app.game.content.TreeMazePuzzle.Section;
import org.AngelosAura.app.presentation.world.WorldCamera;

/**
 * Draws the search target and labels the sign at the current maze node.
 *
 * <p>The sign's world position is projected with the terrain camera. Both labels use the existing bitmap font with a screen-space shadow.
 *
 * <p>Time: O(n) average and worst case for n displayed characters.<br>
 * Space: O(n) average and worst case for the font layout, plus fixed drawing resources.
 */
public final class MazePuzzleHud implements Disposable {
    private final SpriteBatch batch = new SpriteBatch();
    private final BitmapFont font = new BitmapFont();

    /**
     * Projects the sign's value above its post and places the search objective at the top of the screen.
     *
     * <p>Time: O(n) average and worst case for n displayed characters.<br>
     * Space: O(n) average and worst case for the labels and glyph layout.
     */
    public void render(WorldCamera camera, Section section, boolean solved) {
        int width = Gdx.graphics.getWidth();
        int height = Gdx.graphics.getHeight();
        float signX = (0.5f + (TreeMaze.SIGN.x() + 0.5f - camera.x()) / camera.viewColumns()) * width;
        float signY = (0.5f + (TreeMaze.SIGN.y() + 1.8f - camera.y()) / camera.viewRows()) * height;
        font.getData().setScale(Math.clamp(height / 540f, 1.25f, 2.5f));
        batch.getProjectionMatrix().setToOrtho2D(0, 0, width, height);
        batch.begin();
        try {
            if (signY >= 0 && signY <= height && signX >= 0 && signX <= width) {
                drawCentered(Integer.toString(section.value()), Math.round(signX), Math.round(signY));
            }
            drawCentered((solved ? "Found " : "Find ") + section.target(), width / 2, height - 12);
        } finally {
            batch.end();
        }
    }

    /**
     * Draws one label with a one-pixel shadow to keep it legible over terrain.
     *
     * <p>Time: O(n) average and worst case for a label of n characters.<br>
     * Space: O(n) average and worst case for the reused font layout.
     */
    private void drawCentered(String text, int x, int y) {
        font.setColor(Color.BLACK);
        font.draw(batch, text, x + 1, y - 1, 0, Align.center, false);
        font.setColor(Color.WHITE);
        font.draw(batch, text, x, y, 0, Align.center, false);
    }

    /** Releases the text batch and font. */
    @Override
    public void dispose() {
        batch.dispose();
        font.dispose();
    }
}
