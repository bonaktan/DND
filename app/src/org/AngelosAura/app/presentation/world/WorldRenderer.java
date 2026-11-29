package org.AngelosAura.app.presentation.world;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.utils.Disposable;
import com.badlogic.gdx.utils.ScreenUtils;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.AngelosAura.app.game.Mob;
import org.AngelosAura.app.game.mob.Cat;
import org.AngelosAura.app.game.mob.Player;
import org.AngelosAura.app.presentation.assets.TextureAssets;
import org.AngelosAura.app.presentation.map.MapRenderer;

public final class WorldRenderer implements Disposable {
    private final MapRenderer mapRenderer;
    private final Map<Class<? extends Mob>, Texture> mobTextures;

    public WorldRenderer(Path mapPath, Path catTexturePath) {
        mapRenderer = new MapRenderer(mapPath);
        try {
            var catTexture =
                    TextureAssets.load(Gdx.files.absolute(catTexturePath.toString()), false);
            mobTextures = Map.of(Player.class, catTexture, Cat.class, catTexture);
        } catch (RuntimeException exception) {
            mapRenderer.dispose();
            throw exception;
        }
    }

    public int columns() {
        return mapRenderer.columns();
    }

    public int rows() {
        return mapRenderer.rows();
    }

    public void render(WorldCamera camera, List<Mob> mobs, float interpolationFraction) {
        var view = camera.apply(mapRenderer.tileSize());
        ScreenUtils.clear(Color.BLACK);
        mapRenderer.render(view);

        var batch = mapRenderer.batch();
        batch.begin();
        for (Mob mob : mobs) {
            batch.draw(
                    mobTextures.get(mob.getClass()),
                    mob.interpolatedX(interpolationFraction),
                    mob.interpolatedY(interpolationFraction),
                    1f,
                    1f);
        }
        batch.end();
    }

    @Override
    public void dispose() {
        mapRenderer.dispose();
        Set.copyOf(mobTextures.values()).forEach(Texture::dispose);
    }
}
