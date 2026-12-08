package org.AngelosAura.app.presentation.ui;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.GlyphLayout;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.badlogic.gdx.utils.Disposable;
import java.nio.file.Path;
import org.AngelosAura.app.game.Inventory;
import org.AngelosAura.app.game.Mob;
import org.AngelosAura.app.presentation.assets.ItemTextures;
import org.AngelosAura.app.presentation.assets.TextureAssets;

/** Draws the player's selected slot, items, health, level, and experience in screen coordinates. */
public final class InventoryHud implements Disposable {
    private static final int MAX_SLOT_SIZE = 64;
    private static final int HEALTH_BAR_WIDTH = 160;
    private static final int HEALTH_BAR_HEIGHT = 10;
    private static final int HEALTH_BAR_GAP = 6;

    private final ShapeRenderer healthBar;
    private final TextureAssets normal;
    private final TextureAssets selected;
    private final ItemTextures itemTextures;
    private final SpriteBatch batch;
    private final BitmapFont xpFont;
    private final GlyphLayout xpLayout = new GlyphLayout();
    private int displayedLevel;
    private int displayedXp;

    /** Loads slot artwork, creates HUD drawing resources, and accepts the shared item cache. */
    public InventoryHud(Path textures, ItemTextures itemTextures) {
        this.itemTextures = itemTextures;
        normal = load(textures.resolve("ui/Inventory.ase"));
        try {
            selected = load(textures.resolve("ui/Inventory-Selected.ase"));
        } catch (RuntimeException exception) {
            normal.dispose();
            throw exception;
        }
        batch = new SpriteBatch();
        healthBar = new ShapeRenderer();
        xpFont = new BitmapFont();
    }

    /** Loads a HUD texture from an absolute asset path without mipmaps. */
    private static TextureAssets load(Path path) {
        return TextureAssets.load(Gdx.files.absolute(path.toString()), false);
    }

    /**
     * Draws the player's inventory and stats.
     *
     * <p>Walks the slots by index, highlights the selected one, and reuses the cached glyph layout
     * until level or experience changes.
     *
     * <p>Time: O(n) average and worst case for n slots, fixed at eight, plus texture selection and
     * drawing.<br>
     * Space: O(1) slot traversal state and a cached layout for the stats.
     */
    public void render(Inventory inventory, Mob player) {
        int width = Gdx.graphics.getWidth();
        int height = Gdx.graphics.getHeight();
        int count = inventory.slotCount();
        int size = Math.min(MAX_SLOT_SIZE, Math.min(width / count, height));
        if (size <= 0) {
            return;
        }
        int rowWidth = count * size;
        int startX = (width - rowWidth) / 2;
        int barY = size + HEALTH_BAR_GAP;
        if (xpLayout.runs.isEmpty()
                || displayedLevel != player.level()
                || displayedXp != player.xp()) {
            displayedLevel = player.level();
            displayedXp = player.xp();
            xpLayout.setText(xpFont, "Lv. " + displayedLevel + "   XP " + displayedXp);
        }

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
                }
            }
            xpFont.draw(
                    batch, xpLayout, startX + rowWidth - xpLayout.width, barY + xpLayout.height);
        } finally {
            batch.end();
        }

        float barWidth = Math.min(HEALTH_BAR_WIDTH, rowWidth - xpLayout.width - HEALTH_BAR_GAP);
        int barHeight = Math.min(HEALTH_BAR_HEIGHT, height - barY);
        if (barHeight <= 0 || barWidth <= 0) {
            return;
        }
        healthBar.setProjectionMatrix(batch.getProjectionMatrix());
        healthBar.begin(ShapeRenderer.ShapeType.Filled);
        HealthBar.draw(healthBar, player, startX, barY, barWidth, barHeight);
        healthBar.end();
    }

    /** Releases the HUD's owned fonts, renderers, and slot textures. */
    @Override
    public void dispose() {
        xpFont.dispose();
        healthBar.dispose();
        batch.dispose();
        selected.dispose();
        normal.dispose();
    }
}
