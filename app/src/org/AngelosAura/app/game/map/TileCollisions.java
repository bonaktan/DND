package org.AngelosAura.app.game.map;

import com.badlogic.gdx.maps.MapGroupLayer;
import com.badlogic.gdx.maps.MapLayers;
import com.badlogic.gdx.maps.objects.RectangleMapObject;
import com.badlogic.gdx.maps.tiled.TiledMap;
import com.badlogic.gdx.maps.tiled.TiledMapTileLayer;
import com.badlogic.gdx.maps.tiled.TiledMapTileLayer.Cell;
import com.badlogic.gdx.maps.tiled.tiles.AnimatedTiledMapTile;
import com.badlogic.gdx.utils.IntArray;
import com.badlogic.gdx.utils.LongMap;
import java.util.ArrayList;
import java.util.List;
import org.AngelosAura.app.game.Mob;
import org.AngelosAura.app.game.map.MapTeleport.Tile;

/**
 * Supplies terrain collision queries for a tiled map.
 *
 * <p>Keeps the authored rectangles and sparse hash grids for point and mob footprints. The broad phase finds candidate IDs and the narrow phase tests
 * exact axis-aligned bounds.
 *
 * <p>Time: O(1) average broad-phase lookup for a single bucket, plus the candidate scan. Multi-bucket queries are bounded by O(n^2) worst case for n
 * indexed rectangles.<br>
 * Space: O(n) per footprint for the rectangle and bucket indexes.
 */
public final class TileCollisions {
    /** Receives resolved motion segments in traversal order. */
    @FunctionalInterface
    public interface Movement {
        /** Observes a single resolved segment from start to end in world coordinates. */
        void segment(float startX, float startY, float endX, float endY);
    }

    public static final TileCollisions EMPTY = new TileCollisions(List.of(), Mob.SPRITE_WIDTH_PIXELS);

    /** Defines a sprite-relative rectangle with all coordinates measured in units of the sprite width. */
    public record Hitbox(float left, float bottom, float right, float top) {}

    /** Holds the world-space origin reached after collision resolution. */
    public record Position(float x, float y) {}

    /** Holds one axis-aligned solid rectangle in world tile units. */
    private record Block(float left, float bottom, float right, float top) {}

    private final List<Block> blocks;
    private final float tileSize;
    private final float mobScale;
    private final MobCollisions defaultMob;
    private final MobCollisions pointCollisions;

    /**
     * Initializes point and default-footprint collision queries.
     *
     * <p>Copies the block list and builds one sparse bucket index for the original geometry and a second for blocks expanded by a single tile.
     *
     * <p>Time: O(n) average and O(n^2) worst-case hash bound for n rectangles.<br>
     * Space: O(n) for the block snapshots and indexes.
     */
    private TileCollisions(List<Block> blocks, float tileSize) {
        this.blocks = List.copyOf(blocks);
        this.tileSize = tileSize;
        pointCollisions = new MobCollisions(this.blocks);
        mobScale = Mob.SPRITE_WIDTH_PIXELS / tileSize;
        defaultMob = expandFor(List.of(new Hitbox(0f, 0f, 1f, 1f)), 1f);
    }

    /** Builds a collision snapshot with one additional solid tile in O(n) average and O(n²) worst-case time and O(n) space for n rectangles. */
    public TileCollisions withSolidTile(Tile tile) {
        var blocked = new ArrayList<>(blocks);
        blocked.add(new Block(tile.x(), tile.y(), tile.x() + 1f, tile.y() + 1f));
        return new TileCollisions(blocked, tileSize);
    }

    /**
     * Builds the map's terrain collision geometry.
     *
     * <p>Collects authored rectangles from nested tile layers into a growable list and indexes them for point and default-footprint queries.
     *
     * <p>Time: O(n) average and worst-case extraction work for n layer, cell, and object visits, plus indexing.<br>
     * Space: O(n) rectangles and up to O(n) layer traversal stack.
     */
    public static TileCollisions from(TiledMap map) {
        float tileSize = map.getProperties().get("tilewidth", Integer.class);
        var blocks = new ArrayList<Block>();
        collectBlocks(map.getLayers(), tileSize, blocks);
        return blocks.isEmpty() ? EMPTY : new TileCollisions(blocks, tileSize);
    }

    /**
     * Collects colliders from visible map layers with collision enabled.
     *
     * <p>Traverses groups depth-first and scans each eligible tile layer's cell grid in row order. Skips hidden layers and layers with the Boolean
     * property {@code collision} set to false, including their descendants.
     *
     * <p>Time: O(n) average and worst case for n visited layers, cells, and tile objects.<br>
     * Space: O(d) average and worst-case stack bound for visited layer depth d, plus collected rectangles.
     */
    private static void collectBlocks(MapLayers layers, float tileSize, List<Block> blocks) {
        for (var layer : layers) {
            if (!layer.isVisible() || Boolean.FALSE.equals(layer.getProperties().get("collision"))) {
                continue;
            }
            if (layer instanceof MapGroupLayer group) {
                collectBlocks(group.getLayers(), tileSize, blocks);
            } else if (layer instanceof TiledMapTileLayer tiles) {
                for (int row = 0; row < tiles.getHeight(); row++) {
                    for (int column = 0; column < tiles.getWidth(); column++) {
                        var cell = tiles.getCell(column, row);
                        if (cell != null && cell.getTile() != null) {
                            collectCell(tiles, column, row, cell, tileSize, blocks);
                        }
                    }
                }
            }
        }
    }

    /**
     * Converts a tile cell's colliders to world rectangles.
     *
     * <p>Transforms rectangles by the cell's flips, quarter turns, and rendering offsets. An animated tile uses the first frame's image geometry.
     *
     * <p>Time: O(n) average and worst case for n objects in the tile.<br>
     * Space: O(1) extra state and up to O(n) appended rectangles.
     */
    private static void collectCell(TiledMapTileLayer layer, int column, int row, Cell cell, float tileSize, List<Block> blocks) {
        var tile = cell.getTile();
        var imageTile = tile instanceof AnimatedTiledMapTile animation ? animation.getFrameTiles()[0] : tile;
        for (var object : tile.getObjects()) {
            if (object instanceof RectangleMapObject collider && object.getProperties().get("rotation", 0f, Float.class) == 0f) {
                var rectangle = collider.getRectangle();
                if (rectangle.width <= 0f || rectangle.height <= 0f) {
                    continue;
                }
                float imageWidth = imageTile.getTextureRegion().getRegionWidth();
                float imageHeight = imageTile.getTextureRegion().getRegionHeight();
                float width = rectangle.width / imageWidth;
                float height = rectangle.height / imageHeight;
                float x = rectangle.x / imageWidth;
                float y = rectangle.y / imageHeight;
                if (cell.getFlipHorizontally()) {
                    x = 1f - x - width;
                }
                if (cell.getFlipVertically()) {
                    y = 1f - y - height;
                }
                for (int turn = 0; turn < cell.getRotation(); turn++) {
                    float oldX = x;
                    x = 1f - y - height;
                    y = oldX;
                    float oldWidth = width;
                    width = height;
                    height = oldWidth;
                }
                // Match the renderer's pixel offsets and upward world Y axis.
                float left = column * layer.getTileWidth() + layer.getRenderOffsetX() + imageTile.getOffsetX() + x * imageWidth;
                float bottom = row * layer.getTileHeight() - layer.getRenderOffsetY() + imageTile.getOffsetY() + y * imageHeight;
                blocks.add(
                        new Block(
                                left / tileSize,
                                bottom / tileSize,
                                (left + width * imageWidth) / tileSize,
                                (bottom + height * imageHeight) / tileSize));
            }
        }
    }

    /** Reuses the default collision footprint or builds a shape-specific index for authored hitboxes. */
    public MobCollisions forMob(List<Hitbox> hitboxes) {
        return hitboxes.isEmpty() ? defaultMob : expandFor(hitboxes, mobScale);
    }

    /** Checks whether sweeping a point from the source to the target reaches the target through terrain. */
    public boolean clearPath(float x, float y, float targetX, float targetY) {
        var end = pointCollisions.move(x, y, targetX, targetY, null);
        return end.x() == targetX && end.y() == targetY;
    }

    /**
     * Builds collision geometry for a sprite with authored hitboxes.
     *
     * <p>Uses a Minkowski difference to expand each terrain rectangle by each hitbox so later queries can sweep just the sprite origin.
     *
     * <p>Time: O(n^2) average and worst-case upper bound for n input rectangles. Work is proportional to hitbox count times block count, plus
     * indexing.<br>
     * Space: O(n^2) upper bound for the expanded rectangles and index, with one rectangle per pair.
     */
    private MobCollisions expandFor(List<Hitbox> hitboxes, float scale) {
        if (blocks.isEmpty()) {
            return MobCollisions.EMPTY;
        }
        // Sweep the sprite origin against terrain expanded by each part of its hitbox.
        var expanded = new ArrayList<Block>();
        for (var hitbox : hitboxes) {
            float left = hitbox.left() * scale;
            float bottom = hitbox.bottom() * scale;
            float right = hitbox.right() * scale;
            float top = hitbox.top() * scale;
            for (var block : blocks) {
                expanded.add(
                        new Block(
                                block.left - right, block.bottom - top,
                                block.right - left, block.top - bottom));
            }
        }
        return new MobCollisions(List.copyOf(expanded));
    }

    /** Tests whether an axis-aligned world rectangle overlaps solid terrain. */
    public boolean overlaps(float x, float y, float width, float height) {
        return pointCollisions.overlaps(x, y, width, height);
    }

    /** Resolves one footprint against terrain represented by an indexed list of rectangles. */
    public static final class MobCollisions {
        public static final MobCollisions EMPTY = new MobCollisions(List.of());

        private final List<Block> blocks;
        private final SpatialBuckets buckets;

        /** Stores the rectangles and prepares the broad-phase spatial index. */
        private MobCollisions(List<Block> blocks) {
            this.blocks = blocks;
            buckets = new SpatialBuckets(blocks);
        }

        /** Tests whether the requested sprite origin lies strictly inside an expanded block. */
        public boolean blocks(float x, float y) {
            return overlaps(x, y, 0f, 0f);
        }

        /**
         * Tests whether a straight segment between two sprite origins clears terrain for this footprint.
         *
         * <p>Checks the starting origin and uses the movement sweep. A contact that clips motion before the endpoint prevents the sweep from reaching
         * it.
         *
         * <p>Time: O(1) average with bounded bucket occupancy and O(n^2) worst case for n indexed rectangles.<br>
         * Space: O(n) worst case for reusable bucket scratch and O(1) local state.
         */
        public boolean clearPath(float x, float y, float targetX, float targetY) {
            if (blocks.isEmpty()) {
                return true;
            }
            if (blocks(x, y)) {
                return false;
            }
            var end = move(x, y, targetX, targetY, null);
            return end.x() == targetX && end.y() == targetY;
        }

        /**
         * Tests whether a rectangle overlaps terrain in this footprint's coordinate space.
         *
         * <p>The broad phase returns candidate IDs. The narrow phase follows those IDs into the block list and stops at the first exact overlap.
         *
         * <p>Time: O(n) average and worst-case scan bound for n candidates, plus lookup.<br>
         * Space: O(1) scan state, plus broad-phase scratch.
         */
        private boolean overlaps(float x, float y, float width, float height) {
            var candidates = buckets.candidates(x, y, x + width, y + height);
            for (int index = 0; index < candidates.size; index++) {
                var block = blocks.get(candidates.get(index));
                if (x > block.left - width && x < block.right && y > block.bottom - height && y < block.top) {
                    return true;
                }
            }
            return false;
        }

        /**
         * Moves the indexed footprint until contact, then slides along any free axis.
         *
         * <p>The grid finds candidate rectangles. A swept point versus rectangle slab test finds the first contact so fast motion cannot tunnel
         * through terrain. Each contact clips at least one motion axis.
         *
         * <p>Time: O(n) average and worst-case narrow-phase work for n candidates across at most two sweeps, plus candidate lookup and observer work.
         * <br>
         * Space: O(1) sweep state, plus broad-phase scratch.
         */
        public Position move(float x, float y, float targetX, float targetY, Movement movement) {
            // After contact, continue along the free axis.
            while (x != targetX || y != targetY) {
                double dx = (double) targetX - x;
                double dy = (double) targetY - y;
                double firstContact = 1d;
                float stopX = targetX;
                float stopY = targetY;
                boolean blockX = false;
                boolean blockY = false;
                var candidates = buckets.candidates(x, y, targetX, targetY);
                for (int index = 0; index < candidates.size; index++) {
                    var block = blocks.get(candidates.get(index));
                    if ((dx == 0d && (x <= block.left || x >= block.right)) || (dy == 0d && (y <= block.bottom || y >= block.top))) {
                        continue;
                    }
                    float nearX = dx > 0d ? block.left : block.right;
                    float farX = dx > 0d ? block.right : block.left;
                    float nearY = dy > 0d ? block.bottom : block.top;
                    float farY = dy > 0d ? block.top : block.bottom;
                    double enterX = dx == 0d ? Double.NEGATIVE_INFINITY : (nearX - (double) x) / dx;
                    double enterY = dy == 0d ? Double.NEGATIVE_INFINITY : (nearY - (double) y) / dy;
                    double exitX = dx == 0d ? Double.POSITIVE_INFINITY : (farX - (double) x) / dx;
                    double exitY = dy == 0d ? Double.POSITIVE_INFINITY : (farY - (double) y) / dy;
                    // The segment must be inside both axis intervals at the same time.
                    double entry = Math.max(enterX, enterY);
                    if (entry < 0d || entry > firstContact || entry >= Math.min(exitX, exitY)) {
                        continue;
                    }
                    if (entry < firstContact) {
                        firstContact = entry;
                        stopX = targetX;
                        stopY = targetY;
                        blockX = false;
                        blockY = false;
                    }
                    // Contacts at the same time can block both axes at a corner.
                    if (enterX == entry) {
                        blockX = true;
                        stopX = nearX;
                    }
                    if (enterY == entry) {
                        blockY = true;
                        stopY = nearY;
                    }
                }
                if (!blockX && !blockY) {
                    if (movement != null) {
                        movement.segment(x, y, targetX, targetY);
                    }
                    return new Position(targetX, targetY);
                }
                float contactX = blockX ? stopX : (float) (x + dx * firstContact);
                float contactY = blockY ? stopY : (float) (y + dy * firstContact);
                if (movement != null) {
                    movement.segment(x, y, contactX, contactY);
                }
                x = contactX;
                y = contactY;
                targetX = stopX;
                targetY = stopY;
            }
            return new Position(x, y);
        }
    }

    /**
     * Narrows collision queries to terrain near their bounds.
     *
     * <p>A LongMap indexes integer ID arrays by four-tile bucket. Oversized rectangles are kept in a separate list, and oversized queries use the
     * original ID list.
     *
     * <p>Time: O(1) average for a single lookup. O(n^2) bounds worst-case broad-phase work for n rectangles when merging buckets or probing colliding
     * keys.<br>
     * Space: O(n) for stored IDs and reusable query scratch.
     */
    private static final class SpatialBuckets {
        private static final int BUCKET_SIZE = 4;
        private static final int MAX_BUCKETS_PER_BLOCK = 64;
        private static final IntArray EMPTY = new IntArray(0);
        private static final ThreadLocal<IntArray> MERGED = ThreadLocal.withInitial(IntArray::new);

        private final LongMap<IntArray> byBucket = new LongMap<>();
        private final IntArray all;
        private final IntArray oversized = new IntArray();

        /**
         * Builds the sparse spatial hash for collision queries.
         *
         * <p>Stores IDs in integer arrays keyed by grid bucket. A fixed bucket limit per rectangle sends only oversized rectangles to a separate
         * list.
         *
         * <p>Time: O(n) average and O(n^2) worst-case bound for n rectangles if hash probing degrades.<br>
         * Space: O(n) for the ID list and bounded bucket memberships.
         */
        private SpatialBuckets(List<Block> blocks) {
            all = new IntArray(blocks.size());
            for (int index = 0; index < blocks.size(); index++) {
                all.add(index);
            }
            for (int index = 0; index < blocks.size(); index++) {
                var block = blocks.get(index);
                var range = BucketRange.between(block.left, block.bottom, block.right, block.top);
                if (range == null || !range.fits(MAX_BUCKETS_PER_BLOCK)) {
                    oversized.add(index);
                    continue;
                }
                for (long y = range.bottom; y <= range.top; y++) {
                    for (long x = range.left; x <= range.right; x++) {
                        long key = key(x, y);
                        var bucket = byBucket.get(key);
                        if (bucket == null) {
                            bucket = new IntArray();
                            byBucket.put(key, bucket);
                        }
                        bucket.add(index);
                    }
                }
            }
        }

        /**
         * Finds terrain rectangles that might intersect a query's bounding box.
         *
         * <p>A single bucket with no oversized blocks returns its IDs directly. Other indexed queries gather local and oversized IDs, sort them, and
         * compact duplicates to retain authored order. Oversized queries use the full ID array.
         *
         * <p>Time: O(1) average for the single-bucket fast path. Other indexed queries visit intersecting buckets and sort the gathered IDs,
         * typically in linearithmic time on unordered input. O(n²) bounds worst-case work for n rectangles including hash probing.<br>
         * Space: O(n) scratch capacity because each rectangle can occur in only a fixed number of buckets.
         */
        private IntArray candidates(float x, float y, float endX, float endY) {
            if (byBucket.isEmpty()) {
                return all;
            }
            var range = BucketRange.between(x, y, endX, endY);
            if (range == null || !range.fits(all.size)) {
                return all;
            }
            if (oversized.isEmpty() && range.left == range.right && range.bottom == range.top) {
                return byBucket.get(key(range.left, range.bottom), EMPTY);
            }

            var merged = MERGED.get();
            merged.clear();
            merged.addAll(oversized);
            for (long row = range.bottom; row <= range.top; row++) {
                for (long column = range.left; column <= range.right; column++) {
                    var bucket = byBucket.get(key(column, row));
                    if (bucket != null) {
                        merged.addAll(bucket);
                    }
                }
            }
            // A rectangle can occupy several buckets. Keep its original order for contact ties.
            merged.sort();
            int unique = 0;
            for (int read = 0; read < merged.size; read++) {
                int index = merged.get(read);
                if (unique == 0 || index != merged.get(unique - 1)) {
                    merged.set(unique++, index);
                }
            }
            merged.truncate(unique);
            return merged;
        }

        /** Packs two signed bucket coordinates into one long key in constant time and space. */
        private static long key(long x, long y) {
            return (x << 32) | (y & 0xFFFF_FFFFL);
        }

        /** Stores inclusive grid bucket bounds for an axis-aligned query or rectangle. */
        private record BucketRange(int left, int bottom, int right, int top) {
            /** Converts finite endpoints to inclusive bucket bounds, regardless of segment direction. */
            static BucketRange between(float x, float y, float endX, float endY) {
                if (!Float.isFinite(x) || !Float.isFinite(y) || !Float.isFinite(endX) || !Float.isFinite(endY)) {
                    return null;
                }
                return new BucketRange(
                        bucket(Math.min(x, endX)), bucket(Math.min(y, endY)),
                        bucket(Math.max(x, endX)), bucket(Math.max(y, endY)));
            }

            /** Floors a world coordinate to its bucket index, including for negative coordinates. */
            private static int bucket(float coordinate) {
                return (int) Math.floor((double) coordinate / BUCKET_SIZE);
            }

            /** Checks the grid area against a budget using widened arithmetic. */
            boolean fits(int limit) {
                long columns = (long) right - left + 1;
                long rows = (long) top - bottom + 1;
                return columns <= limit && rows <= limit && columns * rows <= limit;
            }
        }
    }
}
