package org.AngelosAura.app.presentation.ui;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.utils.Disposable;
import java.nio.file.Path;
import org.AngelosAura.app.game.Inventory;
import org.AngelosAura.app.presentation.assets.ItemTextures;
import org.AngelosAura.app.presentation.assets.TextureAssets;

public final class InventoryHud implements Disposable {
    private static final int MAX_SLOT_SIZE = 64;
    private final Texture normal;
    private final Texture selected;
    private final ItemTextures itemTextures;
    private final SpriteBatch batch;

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
    }

    private static Texture load(Path path) {
        return TextureAssets.load(Gdx.files.absolute(path.toString()), false);
    }

    public void render(Inventory inventory) {
        int width = Gdx.graphics.getWidth();
        int height = Gdx.graphics.getHeight();
        int count = inventory.slotCount();
        int size = Math.min(MAX_SLOT_SIZE, Math.min(width / count, height));
        if (size <= 0) {
            return;
        }
        int rowWidth = count * size;
        int startX = (width - rowWidth) / 2;

        batch.getProjectionMatrix().setToOrtho2D(0, 0, width, height);
        batch.begin();
        try {
            for (int slot = 1; slot <= count; slot++) {
                Texture texture = slot == inventory.selectedSlot() ? selected : normal;
                int x = startX + (slot - 1) * size;
                batch.draw(texture, x, 0, size, size);
                var item = inventory.itemAt(slot);
                if (item != null) {
                    batch.draw(itemTextures.inventory(item), x, 0, size, size);
                }
            }
        } finally {
            batch.end();
        }
    }

    @Override
    public void dispose() {
        batch.dispose();
        selected.dispose();
        normal.dispose();
    }
}
