package org.AngelosAura.app.presentation.map;

import com.badlogic.gdx.assets.loaders.resolvers.AbsoluteFileHandleResolver;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.graphics.OrthographicCamera;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.maps.ImageResolver;
import com.badlogic.gdx.maps.MapLayer;
import com.badlogic.gdx.maps.MapLayers;
import com.badlogic.gdx.maps.tiled.TiledMap;
import com.badlogic.gdx.maps.tiled.TiledMapTileLayer;
import com.badlogic.gdx.maps.tiled.TiledMapTileSet;
import com.badlogic.gdx.maps.tiled.TmxMapLoader;
import com.badlogic.gdx.maps.tiled.tiles.AnimatedTiledMapTile;
import com.badlogic.gdx.maps.tiled.tiles.StaticTiledMapTile;
import com.badlogic.gdx.math.Rectangle;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.Disposable;
import com.badlogic.gdx.utils.GdxRuntimeException;
import com.badlogic.gdx.utils.IntArray;
import com.badlogic.gdx.utils.ObjectMap;
import com.badlogic.gdx.utils.XmlReader.Element;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.AngelosAura.app.game.MapGeometry;
import org.AngelosAura.app.game.MapTeleport.Tile;
import org.AngelosAura.app.game.TileCollisions;
import org.AngelosAura.app.game.content.TreeMaze;
import org.AngelosAura.app.presentation.assets.GameTextures;
import org.AngelosAura.app.presentation.assets.TextureAssets;

/**
 * Owns and renders the orthogonal tile map.
 *
 * <p>Separates background layer indices from a list ordered by scenery depth. Drawing depth layers between mobs allows sprites to appear behind or in
 * front of scenery.
 *
 * <p>Time: Background traversal scales with visited cells. Filtering n depth layers is O(n) average and worst-case per frame, apart from their
 * rendering.<br>
 * Space: O(n) for layer descriptors, indices, and visible-layer scratch, plus the loaded map.
 */
public final class MapRenderer implements Disposable {
    /** Describes a scenery layer's draw depth and optional world-space culling bounds. */
    public record DepthLayer(int index, float y, Rectangle bounds) {
        /** Retains layers with dynamic bounds and otherwise tests whether their nonempty bounds overlap the view. */
        boolean visibleIn(Rectangle view) {
            return bounds == null || (bounds.width > 0f && bounds.height > 0f && bounds.overlaps(view));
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
    private TerrainAnimations terrainAnimations;

    /**
     * Loads an authored TMX and initializes its terrain render passes.
     *
     * <p>Time: O(n) average and O(n^2) worst-case bound for n map entries and asset lookups, plus texture decoding and upload.<br>
     * Space: O(n) for the map, layer indices, and resource bookkeeping, plus textures.
     */
    public MapRenderer(Path mapPath) {
        this(new RelativeTilesetMapLoader(null).load(mapPath.toString()));
    }

    /**
     * Loads a standalone maze map with locally owned artwork.
     *
     * <p>Time: O(n) average and worst case for masking n ground cells, plus map and texture loading.<br>
     * Space: O(n) for the map cells, plus the owned textures.
     */
    public static MapRenderer forMaze(Path assetsRoot, TreeMaze maze) {
        return forMaze(assetsRoot, maze, null);
    }

    /**
     * Takes ownership of a tile map and partitions the layers for rendering.
     *
     * <p>Puts background indices in a primitive array and builds a sorted list of depth layers for interleaving with mobs.
     *
     * <p>Time: O(n) average and worst-case partitioning for n layers, plus loading, bounds checks, and depth sorting.<br>
     * Space: O(n) for layer indices and metadata, plus map and renderer resources.
     */
    private MapRenderer(TiledMap map) {
        this.map = map;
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

    /**
     * Loads the appropriate forest template and fills closed corridors with solid ground.
     *
     * <p>The ground tile at the map's corner also covers paths that this node does not use. Reusing that tile keeps the visuals and the ground
     * tileset's collision aligned. The map borrows artwork when a shared texture cache is supplied.
     *
     * <p>Time: O(n) average and worst case to mask n ground cells, plus loading and texture decoding.<br>
     * Space: O(1) extra space for masking, plus the loaded tile layers and any new cached textures.
     */
    public static MapRenderer forMaze(Path assetsRoot, TreeMaze maze, GameTextures textures) {
        String filename = maze.hasChildren() ? "The Gloomy Forest.tmx" : "The Gloomy END.tmx";
        var template = assetsRoot.resolve("map/tree-maze").resolve(filename);
        var map = new RelativeTilesetMapLoader(textures).load(template.toString());
        try {
            if (!(map.getLayers().get("Ground") instanceof TiledMapTileLayer ground)
                    || ground.getWidth() != TreeMaze.COLUMNS
                    || ground.getHeight() != TreeMaze.ROWS
                    || ground.getTileWidth() != TreeMaze.TILE_SIZE
                    || ground.getTileHeight() != TreeMaze.TILE_SIZE
                    || ground.getCell(0, 0) == null
                    || ground.getCell(0, 0).getTile().getObjects().getCount() == 0) {
                throw new IllegalArgumentException(template + " requires a 50x50 Ground layer with 24x24 tiles and solid ground at (0, 0)");
            }
            var solidGround = ground.getCell(0, 0);
            for (int y = 0; y < ground.getHeight(); y++) {
                for (int x = 0; x < ground.getWidth(); x++) {
                    if (!maze.isFloor(x, y)) {
                        ground.setCell(x, y, solidGround);
                    }
                }
            }
        } catch (RuntimeException exception) {
            map.dispose();
            throw exception;
        }
        return new MapRenderer(map);
    }

    /** Returns the map width in tiles. */
    public int columns() {
        return columns;
    }

    /** Returns the map height in tiles. */
    public int rows() {
        return rows;
    }

    /** Returns the source tile width used to convert pixels to world units. */
    public int tileSize() {
        return tileSize;
    }

    /**
     * Snapshots the loaded map's geometry so simulation can retain it after the renderer is disposed.
     *
     * <p>Time: O(n) average and worst case to scan n cells, plus collision indexing.<br>
     * Space: O(d) for d interactive doors, plus the collision indexes.
     */
    public MapGeometry geometry() {
        return new MapGeometry(columns, rows, TileCollisions.from(map), memoizationDoors(map));
    }

    /**
     * Extracts interactive door tiles from visible layers marked for the memoization puzzle.
     *
     * <p>Reads occupied cells directly from the authored tile layer so moving a door in Tiled moves its interaction too.
     *
     * <p>Time: O(l + n) average and worst case for l layers and n cells in the marked layers.<br>
     * Space: O(d) average and worst case for d occupied door cells.
     */
    static List<Tile> memoizationDoors(TiledMap map) {
        var doors = new ArrayList<Tile>();
        for (var layer : map.getLayers()) {
            if (layer.isVisible() && layer instanceof TiledMapTileLayer tiles && Boolean.TRUE.equals(layer.getProperties().get("memoizationDoors"))) {
                for (int y = 0; y < tiles.getHeight(); y++) {
                    for (int x = 0; x < tiles.getWidth(); x++) {
                        var cell = tiles.getCell(x, y);
                        if (cell != null && cell.getTile() != null) {
                            doors.add(new Tile(x, y));
                        }
                    }
                }
            }
        }
        return List.copyOf(doors);
    }

    /**
     * Draws the map's background using the supplied camera.
     *
     * <p>Passes the primitive array of background layer indices and the camera view to the orthogonal renderer for culling and projection.
     *
     * <p>Time: O(n) average and worst-case traversal for n layers and cells actually visited, plus drawing.<br>
     * Space: O(1) local pass state beyond the existing renderer and layer-index array.
     */
    public void render(OrthographicCamera camera) {
        renderer.setView(camera);
        renderer.render(backgroundLayers);
    }

    /**
     * Samples this map's terrain animations and returns their revision for minimap caching.
     *
     * <p>The caller updates the shared tiled-map clock once before sampling all contributing maps. Builds the animation index on first use so maze
     * layouts that never appear in the minimap only incur their normal world rendering setup.
     *
     * <p>Time: O(a) average and worst case to sample a animations, plus their frame selection work and first-use indexing of layers and cells.<br>
     * Space: O(a) for the animation index and O(1) extra scratch per sample.
     */
    public long sampleTerrainAnimation(long nowNanos) {
        if (terrainAnimations == null) {
            terrainAnimations = new TerrainAnimations(map.getLayers());
        }
        return terrainAnimations.sample(nowNanos);
    }

    /**
     * Composites visible background and depth-sorted scenery for a terrain-only pass.
     *
     * <p>Time: O(n) average and worst case for n visited layers and cells, plus drawing.<br>
     * Space: O(d) for the reused list of d visible depth layers.
     */
    public void renderTerrain(OrthographicCamera camera) {
        render(camera);
        int count = visibleDepthLayers().size();
        if (count > 0) {
            renderDepthLayers(0, count);
        }
    }

    /**
     * Composites the minimap terrain using the sampled animation state.
     *
     * <p>Draws the background followed by depth-sorted scenery without advancing the animation clock between passes.
     *
     * <p>Time: O(n) average and worst case for n visited layers and cells, plus drawing.<br>
     * Space: O(d) for the reused list of d visible depth layers.
     */
    public void renderSampledTerrain(OrthographicCamera camera) {
        renderer.useSampledAnimations(true);
        try {
            renderTerrain(camera);
        } finally {
            renderer.useSampledAnimations(false);
        }
    }

    /**
     * Finds visible scenery in depth order.
     *
     * <p>Scans the preordered layer list, tests authored visibility and view bounds, then appends visible entries to a reusable growable array.
     *
     * <p>Time: O(n) average and worst case for n depth layers.<br>
     * Space: O(n) scratch capacity for visible entries.
     */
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

    /** Draws the selected run of visible depth layers and returns that pass's batch submission count. */
    public int renderDepthLayers(int from, int to) {
        renderer.renderDepthLayers(visibleDepthLayers, from, to);
        return renderer.getBatch().renderCalls;
    }

    /**
     * Prepares tagged scenery layers for back-to-front drawing.
     *
     * <p>Collects authored depths into a growable array and stable-sorts it by descending world Y. Precomputes static artwork bounds where possible.
     *
     * <p>Time: Typically linearithmic for n unordered layers and linear for ordered input. O(n^2) bounds average and worst-case layer sorting, plus
     * the cell scans for bounds.<br>
     * Space: O(n) layer records and sort scratch.
     */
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

    /**
     * Computes conservative view-culling bounds for a static layer.
     *
     * <p>Walks the tile grid and unions the artwork rectangles with their offsets, including overhang outside a cell. Returns null when animation or
     * parallax makes the bounds dynamic.
     *
     * <p>Time: O(n) average and worst-case scan bound for n cells.<br>
     * Space: O(1) for the accumulating rectangle.
     */
    private static Rectangle depthBounds(MapLayer layer, float tileSize) {
        // Let libGDX handle layers whose visual bounds can change with the frame or camera.
        if (!(layer instanceof TiledMapTileLayer tiles) || layer.getParallaxX() != 1f || layer.getParallaxY() != 1f) {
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
                float x = (column * tiles.getTileWidth() + layer.getRenderOffsetX() + tile.getOffsetX()) / tileSize;
                float y = (row * tiles.getTileHeight() - layer.getRenderOffsetY() + tile.getOffsetY()) / tileSize;
                if (bounds == null) {
                    bounds = new Rectangle(x, y, 0f, 0f);
                }
                bounds.merge(x, y);
                bounds.merge(x + region.getRegionWidth() / tileSize, y + region.getRegionHeight() / tileSize);
            }
        }
        return bounds == null ? new Rectangle() : bounds;
    }

    /** Provides the shared batch for drawing sprites between terrain passes. */
    public SpriteBatch batch() {
        return renderer.getBatch();
    }

    /** Releases the terrain renderer and map-owned textures. */
    @Override
    public void dispose() {
        renderer.dispose();
        map.dispose();
    }

    /**
     * Loads TSX-relative artwork and embedded animations with local or shared texture ownership.
     *
     * <p>Time: O(n) average and O(n²) worst case for n dependencies and tile entries, plus decoding and map loading.<br>
     * Space: O(n) for dependency lookups and animation bindings, plus new textures and map data.
     */
    static class RelativeTilesetMapLoader extends TmxMapLoader {
        private final ObjectMap<Texture, TextureAssets> animations = new ObjectMap<>();
        private final GameTextures sharedMazeTextures;

        /**
         * Uses absolute map paths and optionally borrows artwork from the maze texture cache.
         *
         * <p>Time: O(1) average and worst case.<br>
         * Space: O(1) for the resolver and cache reference.
         */
        RelativeTilesetMapLoader(GameTextures sharedMazeTextures) {
            super(new AbsoluteFileHandleResolver());
            this.sharedMazeTextures = sharedMazeTextures;
        }

        /**
         * Loads a TMX with embedded animation support and records ownership for locally loaded assets.
         *
         * <p>Parses dependencies and caches each unique path in an ObjectMap before passing first-frame regions to libGDX. Transfers ownership to the
         * map after loading succeeds when no shared cache was supplied.
         *
         * <p>Time: O(n) average and O(n^2) worst-case hash bound for n dependencies, plus XML parsing, texture loading, and map construction.<br>
         * Space: O(n) for caches, plus the loaded map and textures.
         */
        @Override
        public TiledMap load(String fileName, Parameters parameters) {
            FileHandle mapFile = resolve(fileName);
            root = xml.parse(mapFile);
            ObjectMap<String, TextureAssets> textures = new ObjectMap<>();
            try {
                for (FileHandle file : getDependencyFileHandles(mapFile)) {
                    if (!textures.containsKey(file.path())) {
                        TextureAssets texture;
                        if (sharedMazeTextures == null) {
                            texture = TextureAssets.load(file, parameters.generateMipMaps);
                            textures.put(file.path(), texture);
                            texture.setFilter(parameters.textureMinFilter, parameters.textureMagFilter);
                        } else {
                            texture =
                                    sharedMazeTextures.mazeTerrain(
                                            file, parameters.generateMipMaps, parameters.textureMinFilter, parameters.textureMagFilter);
                            textures.put(file.path(), texture);
                        }
                        if (texture.frames().size() > 1) {
                            animations.put(texture.first(), texture);
                        }
                    }
                }
                TiledMap map = loadTiledMap(mapFile, parameters, path -> new TextureRegion(textures.get(path).first()));
                if (sharedMazeTextures == null) {
                    map.setOwnedResources(textures.values().toArray());
                }
                return map;
            } catch (RuntimeException exception) {
                if (sharedMazeTextures == null) {
                    for (var texture : textures.values()) {
                        texture.dispose();
                    }
                }
                throw exception;
            } finally {
                animations.clear();
            }
        }

        /**
         * Installs embedded animations in a loaded tileset.
         *
         * <p>Lets libGDX resolve explicit TSX animations, then scans tiles and looks up matching embedded animations in a texture-keyed hash table.
         *
         * <p>Time: O(n) average and O(n^2) worst-case hash bound for n tiles and cache entries combined, plus constructing frame data.<br>
         * Space: O(1) traversal state, plus replacement animations.
         */
        @Override
        public TiledMapTileSet loadTileSet(Element element, FileHandle mapFile, ImageResolver imageResolver) {
            var tiles = super.loadTileSet(element, mapFile, imageResolver);
            if (animations.isEmpty()) {
                return tiles;
            }
            // Tiled resolves explicit TSX animation frames before embedded animations replace
            // tiles.
            for (var tile : tiles) {
                if (tile instanceof StaticTiledMapTile still) {
                    var animation = animations.get(still.getTextureRegion().getTexture());
                    if (animation != null) {
                        tiles.putTile(tile.getId(), animate(still, animation));
                    }
                }
            }
            return tiles;
        }

        /**
         * Builds a timed libGDX tile from an embedded texture animation.
         *
         * <p>Fills parallel arrays of static frame tiles and durations and carries over offsets, properties, and collision objects.
         *
         * <p>Time: O(n) average and worst case for n frames, plus tile metadata copying.<br>
         * Space: O(n) for the frame and duration arrays, plus copied metadata.
         */
        private static AnimatedTiledMapTile animate(StaticTiledMapTile still, TextureAssets source) {
            var intervals = new IntArray(source.frames().size());
            var tiles = new Array<StaticTiledMapTile>(source.frames().size());
            long duration = 0;
            for (var frame : source.frames()) {
                var region = new TextureRegion(still.getTextureRegion());
                region.setTexture(frame.texture());
                var tile = new StaticTiledMapTile(region);
                tile.setOffsetX(still.getOffsetX());
                tile.setOffsetY(still.getOffsetY());
                tiles.add(tile);
                intervals.add(frame.durationMillis());
                duration += frame.durationMillis();
            }
            if (duration > Integer.MAX_VALUE) {
                throw new GdxRuntimeException("Aseprite tile animation is too long");
            }
            var animated = new AnimatedTiledMapTile(intervals, tiles);
            animated.setId(still.getId());
            animated.setBlendMode(still.getBlendMode());
            animated.getProperties().putAll(still.getProperties());
            for (var object : still.getObjects()) {
                animated.getObjects().add(object);
            }
            return animated;
        }

        /**
         * Connects animated texture assets to image map layers.
         *
         * <p>Wraps the image layer's region when its first texture appears in the animation hash table, allowing the renderer to read the current
         * texture on demand.
         *
         * <p>Time: O(1) average and O(n) worst-case cache lookup for n animations, plus libGDX layer loading.<br>
         * Space: O(1) additional state per animated layer.
         */
        @Override
        protected void loadImageLayer(TiledMap map, MapLayers layers, Element element, FileHandle mapFile, ImageResolver imageResolver) {
            super.loadImageLayer(
                    map,
                    layers,
                    element,
                    mapFile,
                    path -> {
                        var still = imageResolver.getImage(path);
                        var animation = animations.get(still.getTexture());
                        if (animation == null) {
                            return still;
                        }
                        return new TerrainAnimations.ImageRegion(still, animation);
                    });
        }

        /** Supplies the external TSX as the base for tile image paths in image-collection tilesets. */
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
            FileHandle imageBase = image == null && tilesetSource != null ? getRelativeFileHandle(mapFile, tilesetSource) : mapFile;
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
