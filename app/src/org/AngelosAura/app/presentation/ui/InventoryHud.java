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

    private static TextureAssets load(Path path) {
        return TextureAssets.load(Gdx.files.absolute(path.toString()), false);
    }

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

    @Override
    public void dispose() {
        xpFont.dispose();
        healthBar.dispose();
        batch.dispose();
        selected.dispose();
        normal.dispose();
    }
}
