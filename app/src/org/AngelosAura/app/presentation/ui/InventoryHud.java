package org.AngelosAura.app.presentation.ui;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.GlyphLayout;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.math.Rectangle;
import com.badlogic.gdx.utils.Disposable;
import java.nio.file.Path;
import org.AngelosAura.app.game.Inventory;
import org.AngelosAura.app.game.Mob;
import org.AngelosAura.app.presentation.assets.GameTextures;
import org.AngelosAura.app.presentation.assets.TextureAssets;

/**
 * Draws the player's inventory and stats in screen coordinates.
 *
 * <p>The inventory sits along the bottom with stack counts over the item icons. The stats panel uses authored sprite coordinates at the top left.
 *
 * <p>Time: O(n + d) average and worst case per render for n slots and d displayed digits, plus item texture loads.<br>
 * Space: O(d) for the reusable text layout, plus owned textures and drawing resources.
 */
public final class InventoryHud implements Disposable {
    private static final int MAX_SLOT_SIZE = 64;
    private static final int MAX_PANEL_SCALE = 2;
    // Source bounds of the red fill in the stats panel's second frame.
    private static final int HEALTH_X = 53;
    private static final int HEALTH_Y = 11;
    private static final int HEALTH_WIDTH = 64;
    private static final int HEALTH_HEIGHT = 10;

    private final TextureAssets normal;
    private final TextureAssets selected;
    private final TextureAssets stats;
    private final GameTextures itemTextures;
    private final SpriteBatch batch;
    private final BitmapFont statsFont;
    private final GlyphLayout statLayout = new GlyphLayout();

    /**
     * Loads the three inventory sprites and borrows the shared item artwork cache.
     *
     * <p>Time: O(p) average and worst case for p decoded pixels, plus file parsing.<br>
     * Space: O(p) average and worst case for the loaded textures.
     */
    public InventoryHud(Path ui, GameTextures itemTextures) {
        this.itemTextures = itemTextures;
        normal = load(ui.resolve("slot.ase"));
        try {
            selected = load(ui.resolve("slot-selected.ase"));
            try {
                stats = load(ui.resolve("stats.ase"));
            } catch (RuntimeException exception) {
                selected.dispose();
                throw exception;
            }
        } catch (RuntimeException exception) {
            normal.dispose();
            throw exception;
        }
        batch = new SpriteBatch();
        statsFont = new BitmapFont();
        statsFont.setColor(Color.BLACK);
    }

    /** Loads a HUD texture from an absolute asset path without mipmaps. */
    private static TextureAssets load(Path path) {
        return TextureAssets.load(Gdx.files.absolute(path.toString()), false);
    }

    /**
     * Draws the player's inventory and stats.
     *
     * <p>Walks the slots by index, highlights the selected one, and overlays the quantity on each occupied slot.
     *
     * <p>Time: O(n + d) average and worst case for n slots and d displayed digits, plus item texture loads.<br>
     * Space: O(d) for the text layout and O(1) slot traversal state.
     */
    public void render(Inventory inventory, Mob player, int xp) {
        int width = Gdx.graphics.getWidth();
        int height = Gdx.graphics.getHeight();
        int count = inventory.slotCount();
        int size = slotSize(width, height, count);
        if (size <= 0) {
            return;
        }
        int rowWidth = count * size;
        int startX = (width - rowWidth) / 2;
        batch.getProjectionMatrix().setToOrtho2D(0, 0, width, height);
        batch.begin();
        try {
            for (int slot = 1; slot <= count; slot++) {
                Texture texture = (slot == inventory.selectedSlot() ? selected : normal).current();
                int x = startX + (slot - 1) * size;
                batch.draw(texture, x, 0, size, size);
                var item = inventory.itemAt(slot);
                if (item != null) {
                    batch.draw(itemTextures.inventory(item), x, 0, size, size);
                    drawQuantity(item.quantity(), x, size);
                }
            }
            drawStats(player, xp, width, height, size);
        } finally {
            batch.end();
        }
    }

    /**
     * Centers a gameplay prompt just above the inventory row.
     *
     * <p>Uses the same slot height as the inventory and shrinks the text to fit narrow windows.
     *
     * <p>Time: O(n) average and worst case for n prompt characters.<br>
     * Space: O(n) average and worst case for the reused glyph layout.
     */
    public void renderPrompt(String prompt, int slots) {
        int width = Gdx.graphics.getWidth();
        int height = Gdx.graphics.getHeight();
        int size = slotSize(width, height, slots);
        if (size <= 0) return;
        float scale = Math.clamp(height / 540f, 1f, 2f);
        var fontData = statsFont.getData();
        fontData.setScale(scale);
        statLayout.setText(statsFont, prompt);
        if (statLayout.width > width * 0.9f) {
            fontData.setScale(scale * width * 0.9f / statLayout.width);
            statLayout.setText(statsFont, prompt);
        }
        float x = (width - statLayout.width) / 2f;
        float top = size + 8f + statLayout.height;
        batch.getProjectionMatrix().setToOrtho2D(0, 0, width, height);
        batch.begin();
        statsFont.setColor(Color.BLACK);
        statsFont.draw(batch, prompt, x + 1f, top - 1f);
        statsFont.setColor(Color.WHITE);
        statsFont.draw(batch, prompt, x, top);
        statsFont.setColor(Color.BLACK);
        batch.end();
    }

    /** Finds the inventory slot under a top-left window coordinate in constant time and space. */
    public static int slotAt(int x, int y, int width, int height, int count) {
        int size = slotSize(width, height, count);
        int offset = x - (width - count * size) / 2;
        if (size <= 0 || y < height - size || y >= height || offset < 0 || offset >= count * size) return 0;
        return offset / size + 1;
    }

    /** Computes the shared square size for inventory rendering and hit testing in constant time and space. */
    private static int slotSize(int width, int height, int count) {
        return Math.min(MAX_SLOT_SIZE, Math.min(width / count, height));
    }

    /**
     * Draws a shadowed stack quantity in the lower-right corner of a slot.
     *
     * <p>Measures the text and shrinks it for narrow slots or long counts.
     *
     * <p>Time: O(d) average and worst case for d digits.<br>
     * Space: O(d) for the reused glyph layout.
     */
    private void drawQuantity(int quantity, int slotX, int size) {
        String text = Integer.toString(quantity);
        float margin = size * 0.12f;
        float scale = Math.min(1f, size / 24f);
        var fontData = statsFont.getData();
        fontData.setScale(scale);
        statLayout.setText(statsFont, text);
        float maxWidth = size - 2 * margin;
        if (statLayout.width > maxWidth) {
            fontData.setScale(scale * maxWidth / statLayout.width, scale);
            statLayout.setText(statsFont, text);
        }
        float x = slotX + size - margin - statLayout.width;
        float top = margin + statLayout.height;
        float shadow = Math.min(1f, margin);
        statsFont.draw(batch, text, x + shadow, top - shadow);
        statsFont.setColor(Color.WHITE);
        statsFont.draw(batch, text, x, top);
        statsFont.setColor(Color.BLACK);
    }

    /** Returns the stats panel bounds. */
    public Rectangle statsBounds(int width, int height, int slots) {
        int slotSize = Math.min(MAX_SLOT_SIZE, Math.min(width / slots, height));
        Texture panel = stats.first();
        float scale = statsScale(width, height, slotSize);
        return new Rectangle(0, height - panel.getHeight() * scale, panel.getWidth() * scale, panel.getHeight() * scale);
    }

    /** Fits the stats texture above the inventory. */
    private float statsScale(int width, int height, int slotSize) {
        Texture panel = stats.first();
        return Math.min(MAX_PANEL_SCALE, Math.min((float) width / panel.getWidth(), (float) (height - slotSize) / panel.getHeight()));
    }

    /**
     * Anchors the stats panel and clips the authored health fill to the player's health fraction.
     *
     * <p>Uses the first frame as the base and draws only the visible portion of the red fill from the second frame.
     *
     * <p>Time: O(d) average and worst case for d stat digits.<br>
     * Space: O(d) for the reused stat layout.
     */
    private void drawStats(Mob player, int xp, int width, int height, int slotSize) {
        Texture panel = stats.first();
        float scale = statsScale(width, height, slotSize);
        if (scale <= 0f) {
            return;
        }
        batch.draw(panel, 0, height - panel.getHeight() * scale, panel.getWidth() * scale, panel.getHeight() * scale);
        int fill = player.maxHealth() == 0 ? 0 : Math.round(HEALTH_WIDTH * ((float) player.health() / player.maxHealth()));
        if (fill > 0) {
            batch.draw(
                    stats.frames().get(1).texture(),
                    HEALTH_X * scale,
                    height - (HEALTH_Y + HEALTH_HEIGHT) * scale,
                    fill * scale,
                    HEALTH_HEIGHT * scale,
                    HEALTH_X,
                    HEALTH_Y,
                    fill,
                    HEALTH_HEIGHT,
                    false,
                    false);
        }
        drawStat(player.level(), 20 * scale, height - 27 * scale, 24 * scale, scale);
        drawStat(xp, 74 * scale, height - 47 * scale, 48 * scale, scale);
    }

    /**
     * Centers a stat value in its assigned space on the sprite.
     *
     * <p>Measures the glyphs and compresses wide values horizontally to keep them inside the artwork.
     *
     * <p>Time: O(d) average and worst case for d digits.<br>
     * Space: O(d) for the string and reused glyph layout.
     */
    private void drawStat(int value, float centerX, float top, float maxWidth, float panelScale) {
        var fontData = statsFont.getData();
        float fontScale = 0.8f * panelScale;
        fontData.setScale(fontScale);
        String text = Integer.toString(value);
        statLayout.setText(statsFont, text);
        if (statLayout.width > maxWidth) {
            fontData.setScale(fontScale * maxWidth / statLayout.width, fontScale);
            statLayout.setText(statsFont, text);
        }
        statsFont.draw(batch, statLayout, centerX - statLayout.width / 2, top);
    }

    /** Releases the HUD's owned font, batch, and textures. */
    @Override
    public void dispose() {
        statsFont.dispose();
        batch.dispose();
        stats.dispose();
        selected.dispose();
        normal.dispose();
    }
}
