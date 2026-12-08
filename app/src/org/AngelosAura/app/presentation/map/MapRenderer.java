package org.AngelosAura.app.presentation.map;

import com.badlogic.gdx.assets.loaders.resolvers.AbsoluteFileHandleResolver;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.graphics.OrthographicCamera;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.maps.ImageResolver;
import com.badlogic.gdx.maps.ImageResolver.DirectImageResolver;
import com.badlogic.gdx.maps.MapLayer;
import com.badlogic.gdx.maps.tiled.TiledMap;
import com.badlogic.gdx.maps.tiled.TiledMapTileLayer;
import com.badlogic.gdx.maps.tiled.TiledMapTileSet;
import com.badlogic.gdx.maps.tiled.TmxMapLoader;
import com.badlogic.gdx.maps.tiled.tiles.AnimatedTiledMapTile;
import com.badlogic.gdx.math.Rectangle;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.Disposable;
import com.badlogic.gdx.utils.ObjectMap;
import com.badlogic.gdx.utils.XmlReader.Element;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.AngelosAura.app.game.TileCollisions;
import org.AngelosAura.app.presentation.assets.TextureAssets;

public final class MapRenderer implements Disposable {
    public record DepthLayer(int index, float y, Rectangle bounds) {
        boolean visibleIn(Rectangle view) {
            return bounds == null
                    || (bounds.width > 0f && bounds.height > 0f && bounds.overlaps(view));
        }
    }

    private final TiledMap map;
    private final TerrainRenderer renderer;
    private final int columns;
    private final int rows;
    private final int tileSize;
    private final int[] backgroundLayers;
    private final List<DepthLayer> depthLayers;
    private final List<DepthLayer> visibleDepthLayers = new ArrayList<>();

    public MapRenderer(Path mapPath) {
        map = new RelativeTilesetMapLoader().load(mapPath.toString());
        try {
            columns = map.getProperties().get("width", Integer.class);
            rows = map.getProperties().get("height", Integer.class);
            tileSize = map.getProperties().get("tilewidth", Integer.class);
            var background = new ArrayList<Integer>();
            for (int index = 0; index < map.getLayers().size(); index++) {
                if (!map.getLayers().get(index).getProperties().containsKey("depthY")) {
                    background.add(index);
                }
            }
            backgroundLayers = background.stream().mapToInt(Integer::intValue).toArray();
            depthLayers = findDepthLayers(map);
            renderer = new TerrainRenderer(map, 1f / tileSize);
        } catch (RuntimeException exception) {
            map.dispose();
            throw exception;
        }
    }

    public int columns() {
        return columns;
    }

    public int rows() {
        return rows;
    }

    public int tileSize() {
        return tileSize;
    }

    public TileCollisions collisions() {
        return TileCollisions.from(map);
    }

    public void render(OrthographicCamera camera) {
        renderer.setView(camera);
        renderer.render(backgroundLayers);
    }

    public List<DepthLayer> visibleDepthLayers() {
        visibleDepthLayers.clear();
        var view = renderer.getViewBounds();
        for (var layer : depthLayers) {
            if (map.getLayers().get(layer.index()).isVisible() && layer.visibleIn(view)) {
                visibleDepthLayers.add(layer);
            }
        }
        return visibleDepthLayers;
    }

    public int renderDepthLayers(int from, int to) {
        renderer.renderDepthLayers(visibleDepthLayers, from, to);
        return renderer.getBatch().renderCalls;
    }

    static List<DepthLayer> findDepthLayers(TiledMap map) {
        int tileHeight = map.getProperties().get("tileheight", Integer.class);
        int tileWidth = map.getProperties().get("tilewidth", Integer.class);
        int mapHeight = map.getProperties().get("height", Integer.class) * tileHeight;
        var layers = new ArrayList<DepthLayer>();
        for (int index = 0; index < map.getLayers().size(); index++) {
            var layer = map.getLayers().get(index);
            Integer depthY = layer.getProperties().get("depthY", Integer.class);
            if (depthY != null) {
                float y = (mapHeight - depthY - layer.getRenderOffsetY()) / tileWidth;
                layers.add(new DepthLayer(index, y, depthBounds(layer, tileWidth)));
            }
        }
        layers.sort(Comparator.comparingDouble(DepthLayer::y).reversed());
        return List.copyOf(layers);
    }

    private static Rectangle depthBounds(MapLayer layer, float tileSize) {
        // Let libGDX handle layers whose visual bounds can change with the frame or camera.
        if (!(layer instanceof TiledMapTileLayer tiles)
                || layer.getParallaxX() != 1f
                || layer.getParallaxY() != 1f) {
            return null;
        }
        Rectangle bounds = null;
        for (int row = 0; row < tiles.getHeight(); row++) {
            for (int column = 0; column < tiles.getWidth(); column++) {
                var cell = tiles.getCell(column, row);
                if (cell == null || cell.getTile() == null) {
                    continue;
                }
                var tile = cell.getTile();
                if (tile instanceof AnimatedTiledMapTile) {
                    return null;
                }
                var region = tile.getTextureRegion();
                float x =
                        (column * tiles.getTileWidth()
                                        + layer.getRenderOffsetX()
                                        + tile.getOffsetX())
                                / tileSize;
                float y =
                        (row * tiles.getTileHeight() - layer.getRenderOffsetY() + tile.getOffsetY())
                                / tileSize;
                if (bounds == null) {
                    bounds = new Rectangle(x, y, 0f, 0f);
                }
                bounds.merge(x, y);
                bounds.merge(
                        x + region.getRegionWidth() / tileSize,
                        y + region.getRegionHeight() / tileSize);
            }
        }
        return bounds == null ? new Rectangle() : bounds;
    }

    public SpriteBatch batch() {
        return renderer.getBatch();
    }

    @Override
    public void dispose() {
        renderer.dispose();
        map.dispose();
    }

    static class RelativeTilesetMapLoader extends TmxMapLoader {
        RelativeTilesetMapLoader() {
            super(new AbsoluteFileHandleResolver());
        }

        @Override
        public TiledMap load(String fileName, Parameters parameters) {
            FileHandle mapFile = resolve(fileName);
            root = xml.parse(mapFile);
            ObjectMap<String, Texture> textures = new ObjectMap<>();
            try {
                for (FileHandle file : getDependencyFileHandles(mapFile)) {
                    if (!textures.containsKey(file.path())) {
                        Texture texture = TextureAssets.load(file, parameters.generateMipMaps);
                        textures.put(file.path(), texture);
                        texture.setFilter(parameters.textureMinFilter, parameters.textureMagFilter);
                    }
                }
                TiledMap map = loadTiledMap(mapFile, parameters, new DirectImageResolver(textures));
                map.setOwnedResources(textures.values().toArray());
                return map;
            } catch (RuntimeException exception) {
                for (Texture texture : textures.values()) {
                    texture.dispose();
                }
                throw exception;
            }
        }

        @Override
        protected void addStaticTiles(
                FileHandle mapFile,
                ImageResolver imageResolver,
                TiledMapTileSet tileSet,
                Element tileset,
                Array<Element> tileElements,
                String name,
                int firstGid,
                int tileWidth,
                int tileHeight,
                int spacing,
                int margin,
                int offsetX,
                int offsetY,
                String imageSource,
                int imageWidth,
                int imageHeight,
                FileHandle image) {
            // libGDX 1.14.2 needs the TSX as the base for per-tile images in external tilesets.
            String tilesetSource = tileset.getAttribute("source", null);
            FileHandle imageBase =
                    image == null && tilesetSource != null
                            ? getRelativeFileHandle(mapFile, tilesetSource)
                            : mapFile;
            super.addStaticTiles(
                    imageBase,
                    imageResolver,
                    tileSet,
                    tileset,
                    tileElements,
                    name,
                    firstGid,
                    tileWidth,
                    tileHeight,
                    spacing,
                    margin,
                    offsetX,
                    offsetY,
                    imageSource,
                    imageWidth,
                    imageHeight,
                    image);
        }
    }
}
