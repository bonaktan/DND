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
    public static final TileCollisions EMPTY = new TileCollisions(List.of());
    private static final float MOB_SIZE = 1f;

    record Position(float x, float y) {}

    private record Block(float left, float bottom, float right, float top) {}

    private final List<Block> blocks;

    private TileCollisions(List<Block> blocks) {
        this.blocks = List.copyOf(blocks);
    }

    public static TileCollisions from(TiledMap map) {
        float tileSize = map.getProperties().get("tilewidth", Integer.class);
        var blocks = new ArrayList<Block>();
        collectBlocks(map.getLayers(), tileSize, blocks);
        return blocks.isEmpty() ? EMPTY : new TileCollisions(blocks);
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

    public boolean blocksMob(float x, float y) {
        return overlaps(x, y, MOB_SIZE, MOB_SIZE);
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

    Position move(float x, float y, float targetX, float targetY) {
        // Sweep a one-tile footprint. After contact, continue along the free axis.
        while (x != targetX || y != targetY) {
            double dx = (double) targetX - x;
            double dy = (double) targetY - y;
            double firstContact = 1d;
            float stopX = targetX;
            float stopY = targetY;
            boolean blockX = false;
            boolean blockY = false;
            for (var block : blocks) {
                float left = block.left - MOB_SIZE;
                float bottom = block.bottom - MOB_SIZE;
                if ((dx == 0d && (x <= left || x >= block.right))
                        || (dy == 0d && (y <= bottom || y >= block.top))) {
                    continue;
                }
                float nearX = dx > 0d ? left : block.right;
                float farX = dx > 0d ? block.right : left;
                float nearY = dy > 0d ? bottom : block.top;
                float farY = dy > 0d ? block.top : bottom;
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
                return new Position(targetX, targetY);
            }
            x = blockX ? stopX : (float) (x + dx * firstContact);
            y = blockY ? stopY : (float) (y + dy * firstContact);
            targetX = stopX;
            targetY = stopY;
        }
        return new Position(x, y);
    }
}
