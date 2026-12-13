package org.AngelosAura.app.presentation.ui;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.GlyphLayout;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.graphics.glutils.HdpiUtils;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Rectangle;
import com.badlogic.gdx.utils.Disposable;
import org.AngelosAura.app.game.Economy;
import org.AngelosAura.app.game.Economy.Offer;
import org.AngelosAura.app.game.map.memoization.MemoizationPuzzle;

/**
 * Draws the XP shop, scratch notebook, and shortcuts for owned tools.
 *
 * <p>Both panels use a fixed logical canvas centered and scaled to the current window. Time: O(n) average and worst case for n visible text
 * characters.<br>
 * Space: O(n) average and worst case for text layout and fixed renderer state.
 */
public final class UpgradeHud implements Disposable {
    private static final float WIDTH = 540f;
    private static final float HEIGHT = 330f;
    private static final float SHOP_ROW_TOP = 244f;
    private static final float SHOP_ROW_HEIGHT = 53f;
    private static final int NOTEBOOK_ROWS = 6;
    private static final Color PANEL = new Color(0.07f, 0.09f, 0.13f, 1f);
    private static final Color ROW = new Color(0.12f, 0.16f, 0.21f, 1f);
    private static final Color SELECTED = new Color(0.18f, 0.24f, 0.32f, 1f);

    private final ShapeRenderer shapes = new ShapeRenderer();
    private final SpriteBatch batch = new SpriteBatch();
    private final BitmapFont font = new BitmapFont();
    private final GlyphLayout layout = new GlyphLayout();
    private final Matrix4 projection = new Matrix4();

    /** Draws the three offers with their affordability and a continue row. */
    public void renderShop(Offer tool, Economy economy, int availableXp) {
        var offers = new Offer[] {Offer.STRENGTH, Offer.SPEED, tool};
        beginPanel();
        shapes.begin(ShapeRenderer.ShapeType.Filled);
        for (int index = 0; index <= offers.length; index++) {
            shapes.setColor(ROW);
            shapes.rect(20f, SHOP_ROW_TOP - index * SHOP_ROW_HEIGHT - 46f, WIDTH - 40f, 46f);
        }
        shapes.end();

        batch.begin();
        text("XP Shop", 24f, 307f, 1.6f, Color.WHITE);
        text(availableXp + " XP available", 24f, 272f, 1f, Color.GOLD);
        text("Choose one upgrade", 324f, 272f, 1f, Color.LIGHT_GRAY);
        for (int index = 0; index < offers.length; index++) {
            var offer = offers[index];
            float y = SHOP_ROW_TOP - index * SHOP_ROW_HEIGHT;
            boolean affordable = economy.canBuy(offer, availableXp);
            text((index + 1) + "   " + offer.label, 34f, y - 7f, 1.05f, affordable ? Color.WHITE : Color.LIGHT_GRAY);
            text(offer.description, 57f, y - 26f, 0.9f, Color.LIGHT_GRAY);
            text(economy.owns(offer) ? "Owned" : offer.price + " XP", 446f, y - 15f, 1f, affordable ? Color.GOLD : Color.LIGHT_GRAY);
        }
        text("4   Continue", 34f, SHOP_ROW_TOP - offers.length * SHOP_ROW_HEIGHT - 14f, 1.05f, Color.WHITE);
        text("Click or press 1-4", 24f, 25f, 0.9f, Color.LIGHT_GRAY);
        batch.end();
    }

    /** Finds the shop row under a pointer in top-left window coordinates. */
    public static int shopRowAt(int x, int y) {
        var panel = panelBounds();
        float localX = (x - panel.x) * WIDTH / panel.width;
        float localY = (Gdx.graphics.getHeight() - y - panel.y) * HEIGHT / panel.height;
        float offset = SHOP_ROW_TOP - localY;
        int row = (int) (offset / SHOP_ROW_HEIGHT);
        if (localX < 20f || localX > WIDTH - 20f || offset < 0f || row >= 4 || offset - row * SHOP_ROW_HEIGHT > 46f) {
            return -1;
        }
        return row;
    }

    /**
     * Draws the notebook around the selected row and shows the clue from an open scroll.
     *
     * <p>Time: O(n) average and worst case for n displayed characters in up to six rows.<br>
     * Space: O(n) average and worst case for text layout.
     */
    public void renderNotebook(MemoizationPuzzle puzzle, int selected, int openDoor) {
        int count = puzzle.doors().size();
        int first = Math.clamp(selected - NOTEBOOK_ROWS / 2, 1, Math.max(1, count - NOTEBOOK_ROWS + 1));
        int last = Math.min(count, first + NOTEBOOK_ROWS - 1);
        beginPanel();
        shapes.begin(ShapeRenderer.ShapeType.Filled);
        for (int door = first; door <= last; door++) {
            shapes.setColor(door == selected ? SELECTED : ROW);
            shapes.rect(20f, 209f - (door - first) * 32f, WIDTH - 40f, 28f);
        }
        shapes.end();

        batch.begin();
        text("Pen and Paper", 24f, 307f, 1.6f, Color.WHITE);
        if (openDoor > 0) {
            text("Door " + MemoizationPuzzle.romanNumber(openDoor) + "   " + puzzle.door(openDoor).expression(), 24f, 273f, 1f, Color.GOLD);
        }
        text("Door", 29f, 253f, 0.9f, Color.LIGHT_GRAY);
        text("Calculations and answers", 135f, 253f, 0.9f, Color.LIGHT_GRAY);
        for (int door = first; door <= last; door++) {
            float y = 230f - (door - first) * 32f;
            text(MemoizationPuzzle.romanNumber(door), 29f, y, 1f, door == selected ? Color.GOLD : Color.LIGHT_GRAY);
            String note = puzzle.note(door) + (door == selected ? "|" : "");
            font.getData().setScale(1f);
            layout.setText(font, note);
            float availableWidth = WIDTH - 165f;
            text(note, 135f, y, layout.width > availableWidth ? availableWidth / layout.width : 1f, Color.WHITE);
        }
        text("Up / Down  Select     Type to write     Backspace  Erase     Tab  Close", 24f, 29f, 0.9f, Color.LIGHT_GRAY);
        batch.end();
    }

    /** Draws a shortcut and its current state along the lower left of the world view. */
    public void renderShortcut(String shortcut) {
        int width = Gdx.graphics.getWidth();
        int height = Gdx.graphics.getHeight();
        batch.setProjectionMatrix(projection.setToOrtho2D(0, 0, width, height));
        batch.begin();
        text(shortcut, 15f, Math.min(106f, height * 0.28f) - 1f, 1f, Color.BLACK);
        text(shortcut, 14f, Math.min(106f, height * 0.28f), 1f, Color.WHITE);
        batch.end();
    }

    /** Draws the backing panel and sets the shared logical projection. */
    private void beginPanel() {
        int width = Gdx.graphics.getWidth();
        int height = Gdx.graphics.getHeight();
        var panel = panelBounds();
        // Rendering the whole window keeps the scaled panel and pointer hit areas aligned under HiDPI.
        HdpiUtils.glViewport(0, 0, width, height);
        float scale = panel.width / WIDTH;
        projection.setToOrtho2D(-panel.x / scale, -panel.y / scale, width / scale, height / scale);
        shapes.setProjectionMatrix(projection);
        batch.setProjectionMatrix(projection);
        shapes.begin(ShapeRenderer.ShapeType.Filled);
        shapes.setColor(Color.BLACK);
        shapes.rect(-3f, -3f, WIDTH + 6f, HEIGHT + 6f);
        shapes.setColor(PANEL);
        shapes.rect(0f, 0f, WIDTH, HEIGHT);
        shapes.end();
    }

    /** Fits the centered panel into the window with a margin. */
    private static Rectangle panelBounds() {
        int width = Math.max(1, Gdx.graphics.getWidth());
        int height = Math.max(1, Gdx.graphics.getHeight());
        float scale = Math.min(1.25f, Math.min(width * 0.92f / WIDTH, height * 0.88f / HEIGHT));
        return new Rectangle((width - WIDTH * scale) / 2f, (height - HEIGHT * scale) / 2f, WIDTH * scale, HEIGHT * scale);
    }

    /**
     * Draws one colored label at a logical position.
     *
     * <p>Time: O(n) average and worst case for n characters.<br>
     * Space: O(n) average and worst case for glyph layout.
     */
    private void text(String value, float x, float y, float scale, Color color) {
        font.getData().setScale(scale);
        font.setColor(color);
        font.draw(batch, value, x, y);
    }

    /** Disposes the font and renderers owned by the panels. */
    @Override
    public void dispose() {
        font.dispose();
        batch.dispose();
        shapes.dispose();
    }
}
