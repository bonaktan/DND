package org.AngelosAura.app.presentation.map;

import com.badlogic.gdx.assets.loaders.resolvers.AbsoluteFileHandleResolver;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.graphics.OrthographicCamera;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.maps.ImageResolver;
import com.badlogic.gdx.maps.ImageResolver.DirectImageResolver;
import com.badlogic.gdx.maps.tiled.TiledMap;
import com.badlogic.gdx.maps.tiled.TiledMapTileSet;
import com.badlogic.gdx.maps.tiled.TmxMapLoader;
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
    public record DepthLayer(int index, float y) {}

    private final TiledMap map;
    private final TerrainRenderer renderer;
    private final int columns;
    private final int rows;
    private final int tileSize;
    private final int[] backgroundLayers;
    private final List<DepthLayer> depthLayers;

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

    public List<DepthLayer> depthLayers() {
        return depthLayers;
    }

    public void render(DepthLayer layer) {
        renderer.render(new int[] {layer.index()});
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
                layers.add(new DepthLayer(index, y));
            }
        }
        layers.sort(Comparator.comparingDouble(DepthLayer::y).reversed());
        return List.copyOf(layers);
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
