package org.AngelosAura.app.presentation.ui;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.GlyphLayout;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.badlogic.gdx.math.Rectangle;
import com.badlogic.gdx.utils.Align;
import com.badlogic.gdx.utils.Disposable;
import java.util.Locale;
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
    // Coordinates in the original scroll sprite, measured from its top-left corner.
    private static final int SCROLL_WIDTH = 288;
    private static final int SCROLL_HEIGHT = 120;
    private static final float TUMBLER_X = 240f;
    private static final float TUMBLER_TOP = 36f;
    private static final float TUMBLER_HEIGHT = 8f;
    // The 48 by 72 pixel door's nameplate is centered 49 pixels above its base on a 32 pixel grid.
    private static final float NAMEPLATE_Y = 49f / 32f;

    private final GameTextures textures;
    private final ShapeRenderer shapes = new ShapeRenderer();
    private final SpriteBatch batch = new SpriteBatch();
    private final BitmapFont font = new BitmapFont();
    private final GlyphLayout layout = new GlyphLayout();

    /** Borrows the shared scroll texture cache in O(1) time and space, plus graphics initialization. */
    public MemoizationHud(GameTextures textures) {
        this.textures = textures;
    }

    /**
     * Centers Roman numerals on visible door nameplates and shows progress and nearby interactions.
     *
     * <p>Time: O(d + n) average and worst case for d doors and n shown characters.<br>
     * Space: O(n) average and worst case for the font layout.
     */
    public void renderWorld(WorldCamera camera, MemoizationPuzzle puzzle, int nearby, Rectangle statsBounds) {
        int width = Gdx.graphics.getWidth();
        int height = Gdx.graphics.getHeight();
        batch.getProjectionMatrix().setToOrtho2D(0, 0, width, height);
        font.getData().setScale(Math.clamp(height / 600f, 1f, 1.7f));
        batch.begin();
        try {
            for (var door : puzzle.doors()) {
                float x = (0.5f + (door.tile().x() + 0.75f - camera.x()) / camera.viewColumns()) * width;
                float y = (0.5f + (door.tile().y() + NAMEPLATE_Y - camera.y()) / camera.viewRows()) * height;
                if (x >= 0 && x <= width && y >= 0 && y <= height) {
                    boolean solved = puzzle.rememberedAnswer(door.number()) != null;
                    String name = MemoizationPuzzle.romanNumber(door.number());
                    layout.setText(font, name);
                    float top = y + layout.height / 2f;
                    if (x + layout.width / 2f < statsBounds.x
                            || x - layout.width / 2f > statsBounds.x + statsBounds.width
                            || top < statsBounds.y
                            || top - layout.height > statsBounds.y + statsBounds.height) {
                        label(name, x, top, solved ? Color.GREEN : nearby == door.number() ? Color.GOLD : Color.WHITE);
                    }
                }
            }
            int unlocked = puzzle.unlockedCount();
            int total = puzzle.doors().size();
            String progress = unlocked == total ? "All doors unlocked" : "Doors unlocked  " + unlocked + "/" + total;
            label(progress, width / 2f, height - 14f, Color.WHITE);
            if (nearby > 0) {
                label("E  Read Door " + MemoizationPuzzle.romanNumber(nearby) + " scroll", width / 2f, Math.min(height * 0.32f, 108f), Color.GOLD);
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
    public void renderScroll(MemoizationPuzzle puzzle, int number, int[] digits, int selected, boolean incorrect) {
        int width = Gdx.graphics.getWidth();
        int height = Gdx.graphics.getHeight();
        var scroll = textures.memoizationScroll();
        var panel = scrollBounds(width, height);
        float panelWidth = panel.width;
        float panelHeight = panel.height;
        float center = panel.x + panelWidth * 0.39f;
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
        float scale = Math.clamp(panelWidth / 515f, 0.6f, 2.15f);
        font.getData().setScale(scale);
        batch.begin();
        try {
            batch.draw(scroll, panel.x, panel.y, panelWidth, panelHeight);
            text("Door " + MemoizationPuzzle.romanNumber(number), center, panel.y + panelHeight * 0.76f, INK);
            text("Password = " + door.expression(), center, panel.y + panelHeight * 0.64f, INK);

            var remembered = new StringJoiner("    ");
            for (int reference : door.references()) {
                Integer value = puzzle.rememberedAnswer(reference);
                if (value != null) {
                    remembered.add("Door " + MemoizationPuzzle.romanNumber(reference) + " = " + value);
                }
            }
            font.getData().setScale(scale * 0.86f);
            if (remembered.length() > 0) {
                text(remembered.toString(), center, panel.y + panelHeight * 0.52f, INK);
            } else if (!door.references().isEmpty()) {
                text("Use the passwords from the named doors", center, panel.y + panelHeight * 0.52f, INK);
            }
            font.getData().setScale(scale);
            if (answer == null) {
                text(incorrect ? "Incorrect password" : "Set the six tumblers", center, panel.y + panelHeight * 0.34f, incorrect ? ERROR_INK : INK);
            } else {
                text("Unlocked", center, panel.y + panelHeight * 0.34f, SOLVED_INK);
            }
            font.getData().setScale(panelHeight / 218f);
            String solvedDigits = answer == null ? null : String.format(Locale.ROOT, "%06d", answer);
            for (int index = 0; index < MemoizationPuzzle.MAX_DIGITS; index++) {
                float x = panel.x + panelWidth * TUMBLER_X / SCROLL_WIDTH;
                float rowCenter = TUMBLER_TOP + TUMBLER_HEIGHT * (index + 0.5f);
                float y = panel.y + panelHeight * (1f - rowCenter / SCROLL_HEIGHT) + font.getCapHeight() / 2f;
                String digit = solvedDigits == null ? Integer.toString(digits[index]) : solvedDigits.substring(index, index + 1);
                text(digit, x, y, answer != null ? SOLVED_INK : index == selected ? ERROR_INK : INK);
            }
            font.getData().setScale(scale * 0.86f);
            label(
                    answer == null ? "Up / Down  Select     Left / Right  Turn     Enter  Submit     Esc  Close" : "Enter / Esc  Close",
                    width / 2f,
                    panel.y + panelHeight * 0.08f,
                    Color.WHITE);
        } finally {
            batch.end();
        }
    }

    /** Identifies a clicked tumbler and the arrow direction, with zero for a click on the digit. */
    public record TumblerClick(int index, int direction) {}

    /** Maps the left arrow, digit, and right arrow to decrement, select, and increment in O(1) time and space. */
    public static TumblerClick tumblerAt(int pointerX, int pointerY, int width, int height) {
        var panel = scrollBounds(width, height);
        float x = (pointerX - panel.x) * SCROLL_WIDTH / panel.width;
        float row = ((panel.y + panel.height - (height - pointerY)) * SCROLL_HEIGHT / panel.height - TUMBLER_TOP) / TUMBLER_HEIGHT;
        if (x < 226f || x >= 254f || row < 0f || row >= MemoizationPuzzle.MAX_DIGITS) {
            return null;
        }
        int direction = x < TUMBLER_X - 4f ? -1 : x >= TUMBLER_X + 4f ? 1 : 0;
        return new TumblerClick((int) row, direction);
    }

    /** Scales the scroll for the viewport while preserving its proportions in O(1) time and space. */
    private static Rectangle scrollBounds(int width, int height) {
        float aspect = (float) SCROLL_WIDTH / SCROLL_HEIGHT;
        float panelWidth = Math.min(1180f, Math.min(width * 0.93f, height * 0.72f * aspect));
        float panelHeight = panelWidth / aspect;
        return new Rectangle((width - panelWidth) / 2f, (height - panelHeight) / 2f, panelWidth, panelHeight);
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
