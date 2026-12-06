package org.AngelosAura.app.game;

import com.badlogic.gdx.maps.MapGroupLayer;
import com.badlogic.gdx.maps.MapLayers;
import com.badlogic.gdx.maps.objects.RectangleMapObject;
import com.badlogic.gdx.maps.tiled.TiledMap;
import com.badlogic.gdx.maps.tiled.TiledMapTileLayer;
import com.badlogic.gdx.maps.tiled.TiledMapTileLayer.Cell;
import com.badlogic.gdx.maps.tiled.tiles.AnimatedTiledMapTile;
import java.util.ArrayList;
import java.util.List;

public final class TileCollisions {
    public static final TileCollisions EMPTY =
            new TileCollisions(List.of(), Mob.SPRITE_WIDTH_PIXELS);

    public record Hitbox(float left, float bottom, float right, float top) {}

    record Position(float x, float y) {}

    private record Block(float left, float bottom, float right, float top) {}

    private final List<Block> blocks;
    private final float mobScale;
    private final MobCollisions defaultMob;
    private final MobCollisions pointCollisions;

    private TileCollisions(List<Block> blocks, float tileSize) {
        this.blocks = List.copyOf(blocks);
        pointCollisions = new MobCollisions(this.blocks);
        mobScale = Mob.SPRITE_WIDTH_PIXELS / tileSize;
        defaultMob = expandFor(List.of(new Hitbox(0f, 0f, 1f, 1f)), 1f);
    }

    public static TileCollisions from(TiledMap map) {
        float tileSize = map.getProperties().get("tilewidth", Integer.class);
        var blocks = new ArrayList<Block>();
        collectBlocks(map.getLayers(), tileSize, blocks);
        return blocks.isEmpty() ? EMPTY : new TileCollisions(blocks, tileSize);
    }

    private static void collectBlocks(MapLayers layers, float tileSize, List<Block> blocks) {
        for (var layer : layers) {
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

    private static void collectCell(
            TiledMapTileLayer layer,
            int column,
            int row,
            Cell cell,
            float tileSize,
            List<Block> blocks) {
        var tile = cell.getTile();
        var imageTile =
                tile instanceof AnimatedTiledMapTile animation
                        ? animation.getFrameTiles()[0]
                        : tile;
        for (var object : tile.getObjects()) {
            if (object instanceof RectangleMapObject collider
                    && object.getProperties().get("rotation", 0f, Float.class) == 0f) {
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
                float left =
                        column * layer.getTileWidth()
                                + layer.getRenderOffsetX()
                                + imageTile.getOffsetX()
                                + x * imageWidth;
                float bottom =
                        row * layer.getTileHeight()
                                - layer.getRenderOffsetY()
                                + imageTile.getOffsetY()
                                + y * imageHeight;
                blocks.add(
                        new Block(
                                left / tileSize,
                                bottom / tileSize,
                                (left + width * imageWidth) / tileSize,
                                (bottom + height * imageHeight) / tileSize));
            }
        }
    }

    MobCollisions forMob(List<Hitbox> hitboxes) {
        return hitboxes.isEmpty() ? defaultMob : expandFor(hitboxes, mobScale);
    }

    boolean clearPath(float x, float y, float targetX, float targetY) {
        var end = pointCollisions.move(x, y, targetX, targetY, null);
        return end.x() == targetX && end.y() == targetY;
    }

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

    boolean overlaps(float x, float y, float width, float height) {
        for (var block : blocks) {
            if (x > block.left - width
                    && x < block.right
                    && y > block.bottom - height
                    && y < block.top) {
                return true;
            }
        }
        return false;
    }

    public static final class MobCollisions {
        public static final MobCollisions EMPTY = new MobCollisions(List.of());

        private final List<Block> blocks;

        private MobCollisions(List<Block> blocks) {
            this.blocks = blocks;
        }

        public boolean blocks(float x, float y) {
            for (var block : blocks) {
                if (x > block.left && x < block.right && y > block.bottom && y < block.top) {
                    return true;
                }
            }
            return false;
        }

        Position move(float x, float y, float targetX, float targetY, Mob.Movement movement) {
            // After contact, continue along the free axis.
            while (x != targetX || y != targetY) {
                double dx = (double) targetX - x;
                double dy = (double) targetY - y;
                double firstContact = 1d;
                float stopX = targetX;
                float stopY = targetY;
                boolean blockX = false;
                boolean blockY = false;
                for (var block : blocks) {
                    if ((dx == 0d && (x <= block.left || x >= block.right))
                            || (dy == 0d && (y <= block.bottom || y >= block.top))) {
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
}
