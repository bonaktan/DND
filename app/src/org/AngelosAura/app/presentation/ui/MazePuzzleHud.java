package org.AngelosAura.app.presentation.ui;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.utils.Align;
import com.badlogic.gdx.utils.Disposable;
import java.util.List;
import java.util.Locale;
import org.AngelosAura.app.game.PacmanRun;
import org.AngelosAura.app.game.content.TreeMazePuzzle.Section;
import org.AngelosAura.app.game.content.TreeMazeRun.Progress;
import org.AngelosAura.app.presentation.assets.GameTextures;
import org.AngelosAura.app.presentation.world.WorldCamera;
import org.AngelosAura.app.presentation.world.WorldRenderer.AdjoiningRoom;

/**
 * Draws maze signs, the timed objective, and the collected XP orbs.
 *
 * <p>Signs use the terrain camera and screen-space labels use the existing bitmap font with a shadow. The reward reuses one orb sprite for each
 * collected unit of XP.
 *
 * <p>Time: O(n) average and worst case for n displayed characters.<br>
 * Space: O(n) average and worst case for the font layout, plus fixed drawing resources.
 */
public final class MazePuzzleHud implements Disposable {
    private final SpriteBatch batch = new SpriteBatch();
    private final BitmapFont font = new BitmapFont();
    private final GameTextures textures;

    /** Borrows shared orb artwork in O(1) time and space, plus graphics setup. */
    public MazePuzzleHud(GameTextures textures) {
        this.textures = textures;
    }

    /**
     * Draws Pacman's timer, collection counts, and current exit objective.
     *
     * <p>Time: O(n) average and worst case for n displayed characters.<br>
     * Space: O(n) average and worst case for the glyph layout.
     */
    public void renderPacman(PacmanRun run) {
        int width = Gdx.graphics.getWidth();
        int height = Gdx.graphics.getHeight();
        font.getData().setScale(Math.clamp(height / 640f, 1f, 1.8f));
        batch.getProjectionMatrix().setToOrtho2D(0, 0, width, height);
        String counts =
                "Keys %d/%d   Orbs touched %d/%d".formatted(run.reachedCheckpoints(), run.checkpoints().size(), run.collectedOrbs(), run.totalOrbs());
        String objective = run.exitUnlocked() ? "   Center exit open" : "";
        batch.begin();
        try {
            drawCentered(counts, width / 2, height - 12);
            drawCentered(
                    String.format(Locale.ROOT, "%.1f s", run.elapsedSeconds()) + objective,
                    width / 2,
                    height - 17 - Math.round(font.getLineHeight()));
        } finally {
            batch.end();
        }
    }

    /**
     * Projects room values above their signs and displays the objective, timer, and XP eligibility.
     *
     * <p>Time: O(n) average and worst case for n displayed characters.<br>
     * Space: O(n) average and worst case for the labels and glyph layout.
     */
    public void render(WorldCamera camera, Section section, Progress progress, List<AdjoiningRoom> rooms) {
        int width = Gdx.graphics.getWidth();
        int height = Gdx.graphics.getHeight();
        font.getData().setScale(Math.clamp(height / 540f, 1.25f, 2.5f));
        batch.getProjectionMatrix().setToOrtho2D(0, 0, width, height);
        batch.begin();
        try {
            var sign = section.layout().sign();
            drawValue(camera, section, sign.x() + 0.5f, sign.y() + 1.8f, width, height);
            for (var room : rooms) {
                var seam = room.seam();
                var neighborSign = room.section().layout().sign();
                float x = neighborSign.x() + 0.5f - seam.dx();
                float y = neighborSign.y() + 1.8f - seam.dy();
                if (seam.contains(x, y)) {
                    drawValue(camera, room.section(), x, y, width, height);
                }
            }
            drawCentered((progress.solved() ? "Found " : "Find ") + section.target(), width / 2, height - 12);
            String time = String.format(Locale.ROOT, "%.1f s", progress.elapsedSeconds());
            drawCentered(progress.clean() ? time : time + "   No XP", width / 2, height - 17 - Math.round(font.getLineHeight()));
        } finally {
            batch.end();
        }
    }

    /**
     * Shows the XP awarded at the goal and one icon for each orb collected.
     *
     * <p>Loads the shared sprite on its first use and lays out one centered row of icons.
     *
     * <p>Time: O(n) average and worst case for n orbs, plus decoding and upload on first use.<br>
     * Space: O(1) beyond the shared sprite and drawing resources.
     */
    public void renderReward(int orbs) {
        int width = Gdx.graphics.getWidth();
        int height = Gdx.graphics.getHeight();
        int top = Math.round(height * 0.78f);
        int iconSize = Math.min(32, Math.min(Math.max(1, width / 12), Math.max(1, height / 12)));
        font.getData().setScale(Math.clamp(height / 540f, 1.25f, 2.5f));
        batch.getProjectionMatrix().setToOrtho2D(0, 0, width, height);
        var texture = orbs > 0 ? textures.experienceOrb() : null;
        batch.begin();
        try {
            drawCentered(orbs > 0 ? "+" + orbs + " XP" : "No XP earned", width / 2, top);
            if (texture != null) {
                int x = (width - orbs * iconSize) / 2;
                float y = top - font.getLineHeight() - iconSize;
                for (int index = 0; index < orbs; index++) {
                    batch.draw(texture, x + index * iconSize, y, iconSize, iconSize);
                }
            }
        } finally {
            batch.end();
        }
    }

    /**
     * Projects a room value through the shared camera and draws it when on screen.
     *
     * <p>Time: O(n) average and worst case for n digits.<br>
     * Space: O(n) for the glyph layout.
     */
    private void drawValue(WorldCamera camera, Section section, float x, float y, int width, int height) {
        float screenX = (0.5f + (x - camera.x()) / camera.viewColumns()) * width;
        float screenY = (0.5f + (y - camera.y()) / camera.viewRows()) * height;
        if (screenY >= 0 && screenY <= height && screenX >= 0 && screenX <= width) {
            drawCentered(Integer.toString(section.value()), Math.round(screenX), Math.round(screenY));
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

    /** Releases the text batch and font in O(1) space, plus resource disposal. */
    @Override
    public void dispose() {
        batch.dispose();
        font.dispose();
    }
}
