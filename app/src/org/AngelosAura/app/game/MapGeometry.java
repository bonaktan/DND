package org.AngelosAura.app.game;

/**
 * Describes a map's dimensions and terrain collision independently of its graphics resources.
 *
 * <p>Time: O(1) average and worst case for construction and field access.<br>
 * Space: O(1) for the dimensions and reference to the collision index.
 */
public record MapGeometry(int columns, int rows, TileCollisions collisions) {}
