package org.AngelosAura.app.presentation.map;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.Batch;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.maps.tiled.TiledMap;
import com.badlogic.gdx.maps.tiled.renderers.OrthogonalTiledMapRenderer;
import java.util.List;
import org.AngelosAura.app.presentation.map.MapRenderer.DepthLayer;

/**
 * Renders orthogonal terrain in authoring order while allowing a batch to contain quads from
 * several textures.
 */
final class TerrainRenderer extends OrthogonalTiledMapRenderer {
    private final TerrainBatch terrainBatch;

    /** Creates an orthogonal renderer with an owned multi-texture batch. */
    TerrainRenderer(TiledMap map, float unitScale) {
        this(map, unitScale, new TerrainBatch());
    }

    /** Associates the custom batch with the map and establishes responsibility for disposing it. */
    private TerrainRenderer(TiledMap map, float unitScale, TerrainBatch terrainBatch) {
        super(map, unitScale, terrainBatch);
        this.terrainBatch = terrainBatch;
        ownsBatch = true;
    }

    /** Returns the batch shared by terrain and sprite rendering. */
    @Override
    public SpriteBatch getBatch() {
        return terrainBatch;
    }

    /**
     * Draws a range of visible depth layers in their sorted order.
     *
     * <p>Uses the indexed list of layer descriptors to select each map layer.
     *
     * <p>Time: O(n) average and worst-case visits for n layers, plus their tile and image
     * rendering.<br>
     * Space: O(1) traversal state.
     */
    void renderDepthLayers(List<DepthLayer> layers, int from, int to) {
        beginRender();
        try {
            for (int index = from; index < to; index++) {
                renderMapLayer(map.getLayers().get(layers.get(index).index()));
            }
        } finally {
            endRender();
        }
    }

    /** Enables the terrain shader and batch behavior for the start of a map pass. */
    @Override
    protected void beginRender() {
        terrainBatch.drawingTerrain = true;
        terrainBatch.setShader(terrainBatch.terrainShader);
        super.beginRender();
    }

    /** Finishes the terrain pass and restores plain sprite drawing. */
    @Override
    protected void endRender() {
        super.endRender();
        terrainBatch.drawingTerrain = false;
        terrainBatch.textureCount = 0;
        terrainBatch.setShader(null);
    }

    /**
     * Batches terrain quads from several textures in submission order.
     *
     * <p>A fixed array tracks texture slots, and a reusable vertex array holds a quad while its U
     * coordinates encode the selected slot.
     *
     * <p>Time: O(1) average and worst-case slot search for the fixed table.<br>
     * Space: O(1) extra space for the slot and vertex arrays.
     */
    private static final class TerrainBatch extends SpriteBatch {
        private static final int[] EXTRA_TEXTURE_UNITS = {1, 2, 3, 4, 5, 6, 7};
        private static final int TEXTURE_SLOTS = 1 + EXTRA_TEXTURE_UNITS.length;
        private final Texture[] textures = new Texture[TEXTURE_SLOTS];
        private final float[] tileVertices = new float[NUM_VERTICES];
        private final ShaderProgram terrainShader;
        private boolean drawingTerrain;
        private int textureCount;

        /** Allocates the sprite batch and builds its dedicated terrain shader. */
        private TerrainBatch() {
            super();
            try {
                terrainShader = createTerrainShader();
            } catch (RuntimeException exception) {
                super.dispose();
                throw exception;
            }
        }

        /**
         * Submits a quad through the appropriate terrain texture slot.
         *
         * <p>Searches the fixed texture array by identity and flushes when a new texture would
         * exceed its limit. Encodes nonzero slots in the quad's U coordinates using the scratch
         * vertex array.
         *
         * <p>Time: O(1) average and worst-case CPU work per terrain quad with eight slots,
         * excluding flush work.<br>
         * Space: O(1) reusable scratch for one quad.
         */
        @Override
        public void draw(Texture texture, float[] vertices, int offset, int count) {
            if (!drawingTerrain) {
                super.draw(texture, vertices, offset, count);
                return;
            }

            assert count == NUM_VERTICES;
            int slot = 0;
            while (slot < textureCount && textures[slot] != texture) {
                slot++;
            }
            if (slot == TEXTURE_SLOTS) {
                flush();
                textureCount = 0;
                slot = 0;
            }
            if (slot == textureCount) {
                textures[textureCount++] = texture;
            }

            if (slot == 0) {
                super.draw(texture, vertices, offset, count);
                return;
            }

            // Tile and image quads have U in [0, 1]. Leave a gap between encoded slots.
            System.arraycopy(vertices, offset, tileVertices, 0, count);
            for (int u = Batch.U1; u < count; u += Batch.U2 - Batch.U1) {
                tileVertices[u] += 2f * slot;
            }
            // SpriteBatch uses slot zero as its texture so a slot change does not flush it.
            super.draw(textures[0], tileVertices, 0, count);
        }

        /**
         * Binds terrain textures and submits the queued vertices.
         *
         * <p>Iterates the active slots, binds extra textures to their units, and restores unit zero
         * before delegating to SpriteBatch.
         *
         * <p>Time: O(1) average and worst-case texture binding with the fixed slots, plus batch
         * submission.<br>
         * Space: O(1) iteration state.
         */
        @Override
        public void flush() {
            if (drawingTerrain && textureCount > 1) {
                for (int slot = 1; slot < textureCount; slot++) {
                    textures[slot].bind(slot);
                }
                Gdx.gl.glActiveTexture(GL20.GL_TEXTURE0);
            }
            super.flush();
        }

        /** Uploads the extra sampler unit assignments while the terrain shader is active. */
        @Override
        protected void setupMatrices() {
            super.setupMatrices();
            if (drawingTerrain) {
                terrainShader.setUniform1iv(
                        "u_extraTextures[0]", EXTRA_TEXTURE_UNITS, 0, EXTRA_TEXTURE_UNITS.length);
            }
        }

        /** Releases the custom shader and the underlying sprite batch. */
        @Override
        public void dispose() {
            terrainShader.dispose();
            super.dispose();
        }

        /**
         * Creates the shader for sampling batched terrain textures.
         *
         * <p>Generates a fixed series of sampler branches. The vertex shader recovers the encoded
         * slot from U, and the fragment shader selects that texture.
         *
         * <p>Time: O(1) average and worst-case source construction with eight slots, excluding
         * driver compilation.<br>
         * Space: O(1) generated source for the fixed slots.
         */
        private static ShaderProgram createTerrainShader() {
            var fragment =
                    new StringBuilder(
                            """
                            varying vec4 v_color;
                            varying vec2 v_uv;
                            varying float v_slot;
                            uniform sampler2D u_texture;
                            """);
            fragment.append("uniform sampler2D u_extraTextures[")
                    .append(EXTRA_TEXTURE_UNITS.length)
                    .append("];\nvoid main() {\n");
            // GL2 requires constant sampler array indices.
            for (int slot = TEXTURE_SLOTS - 1; slot > 0; slot--) {
                fragment.append("    if (v_slot > ")
                        .append(slot - 0.5)
                        .append(") {\n")
                        .append("        gl_FragColor = v_color * texture2D(u_extraTextures[")
                        .append(slot - 1)
                        .append("], v_uv);\n")
                        .append("    } else ");
            }
            fragment.append("{\n    gl_FragColor = v_color * texture2D(u_texture, v_uv);\n}\n}\n");

            var shader =
                    new ShaderProgram(
                            """
                            attribute vec4 a_position;
                            attribute vec4 a_color;
                            attribute vec2 a_texCoord0;
                            uniform mat4 u_projTrans;
                            varying vec4 v_color;
                            varying vec2 v_uv;
                            varying float v_slot;

                            void main() {
                                v_color = a_color;
                                v_color.a *= 255.0 / 254.0;
                                v_slot = floor(a_texCoord0.x * 0.5);
                                v_uv = vec2(a_texCoord0.x - 2.0 * v_slot, a_texCoord0.y);
                                gl_Position = u_projTrans * a_position;
                            }
                            """,
                            fragment.toString());
            if (!shader.isCompiled()) {
                String log = shader.getLog();
                shader.dispose();
                throw new IllegalStateException("Could not compile terrain shader: " + log);
            }
            return shader;
        }
    }
}
