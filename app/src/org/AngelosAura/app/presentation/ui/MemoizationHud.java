package org.AngelosAura.app.presentation.ui;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.GlyphLayout;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.graphics.glutils.HdpiUtils;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.badlogic.gdx.math.Rectangle;
import com.badlogic.gdx.utils.Align;
import com.badlogic.gdx.utils.Disposable;
import org.AngelosAura.app.game.Economy.Offer;
import org.AngelosAura.app.game.map.memoization.Calculator;
import org.AngelosAura.app.game.map.memoization.MemoizationPuzzle;
import org.AngelosAura.app.presentation.assets.GameTextures;
import org.AngelosAura.app.presentation.world.WorldCamera;

/**
 * Draws numbered dungeon doors and the scroll, paper, and calculator.
 *
 * <p>World labels share the terrain camera. The puzzle workspace lays text over authored sprites in screen space.
 *
 * <p>Time: O(d + n) average and worst case for d doors and n displayed characters.<br>
 * Space: O(n) for glyph layout and fixed graphics resources.
 */
public final class MemoizationHud implements Disposable {
    private static final Color INK = new Color(0.20f, 0.10f, 0.05f, 1f);
    private static final Color ERROR_INK = new Color(0.56f, 0.12f, 0.11f, 1f);
    private static final Color SOLVED_INK = new Color(0.17f, 0.36f, 0.18f, 1f);
    // Coordinates in the original scroll sprite, measured from its top-left corner.
    private static final int SCROLL_WIDTH = 288;
    private static final int SCROLL_HEIGHT = 120;
    private static final float TUMBLER_X = 240f;
    private static final float TUMBLER_TOP = 36f;
    private static final float TUMBLER_HEIGHT = 8f;
    // Note baselines follow the ten ruled lines in Paper.ase, measured from the top.
    private static final int[] PAPER_LINES = {20, 29, 38, 47, 57, 67, 78, 87, 96, 105};
    private static final int PAPER_WIDTH = 96;
    private static final int PAPER_HEIGHT = 120;
    // Crop transparent margins so the calculator body aligns with the paper.
    private static final int CALCULATOR_X = 47;
    private static final int CALCULATOR_Y = 32;
    private static final int CALCULATOR_WIDTH = 146;
    private static final int CALCULATOR_HEIGHT = 160;
    // The 48 by 72 pixel door's nameplate is centered 49 pixels above its base on a 32 pixel grid.
    private static final float NAMEPLATE_Y = 49f / 32f;

    private final GameTextures textures;
    private final ShapeRenderer shapes = new ShapeRenderer();
    private final SpriteBatch batch = new SpriteBatch();
    private final BitmapFont font = new BitmapFont();
    private final GlyphLayout layout = new GlyphLayout();

    /** Borrows the shared scroll texture cache. */
    public MemoizationHud(GameTextures textures) {
        this.textures = textures;
    }

    /**
     * Centers Roman numerals on visible door nameplates and shows progress and nearby interactions.
     *
     * <p>Time: O(d + n) average and worst case for d doors and n shown characters.<br>
     * Space: O(n) average and worst case for the font layout.
     */
    public void renderWorld(WorldCamera camera, MemoizationPuzzle puzzle, int nearby, Rectangle statsBounds) {
        int width = Gdx.graphics.getWidth();
        int height = Gdx.graphics.getHeight();
        batch.getProjectionMatrix().setToOrtho2D(0, 0, width, height);
        font.getData().setScale(Math.clamp(height / 600f, 1f, 1.7f));
        batch.begin();
        try {
            for (var door : puzzle.doors()) {
                float x = (0.5f + (door.tile().x() + 0.75f - camera.x()) / camera.viewColumns()) * width;
                float y = (0.5f + (door.tile().y() + NAMEPLATE_Y - camera.y()) / camera.viewRows()) * height;
                if (x >= 0 && x <= width && y >= 0 && y <= height) {
                    boolean solved = puzzle.isUnlocked(door.number());
                    String name = MemoizationPuzzle.romanNumber(door.number());
                    layout.setText(font, name);
                    float top = y + layout.height / 2f;
                    if (x + layout.width / 2f < statsBounds.x
                            || x - layout.width / 2f > statsBounds.x + statsBounds.width
                            || top < statsBounds.y
                            || top - layout.height > statsBounds.y + statsBounds.height) {
                        label(name, x, top, solved ? Color.GREEN : nearby == door.number() ? Color.GOLD : Color.WHITE);
                    }
                }
            }
            int unlocked = puzzle.unlockedCount();
            int total = puzzle.doors().size();
            String progress = unlocked == total ? "All doors unlocked" : "Doors unlocked  " + unlocked + "/" + total;
            label(progress, width / 2f, height - 14f, Color.WHITE);
            if (nearby > 0) {
                label("E  Read Door " + MemoizationPuzzle.romanNumber(nearby) + " scroll", width / 2f, Math.min(height * 0.32f, 108f), Color.GOLD);
            }
        } finally {
            batch.end();
        }
    }

    /**
     * Draws the scroll in the upper area and any available tools below it.
     *
     * <p>The workspace preserves the artwork proportions and shows the current keyboard focus. Time: O(n) average and worst case for n displayed
     * characters, plus texture loading on first use.<br>
     * Space: O(n) average and worst case for text and glyph layout, plus drawing resources.
     */
    public void renderWorkspace(
            MemoizationPuzzle puzzle,
            int number,
            int[] digits,
            int selected,
            boolean incorrect,
            boolean showPaper,
            int notebookDoor,
            Calculator calculator,
            boolean calculatorFocused) {
        int width = Gdx.graphics.getWidth();
        int height = Gdx.graphics.getHeight();
        boolean hasTools = showPaper || calculator != null;
        HdpiUtils.glViewport(0, 0, width, height);
        shapes.getProjectionMatrix().setToOrtho2D(0, 0, width, height);
        Gdx.gl.glEnable(GL20.GL_BLEND);
        Gdx.gl.glBlendFunc(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA);
        shapes.begin(ShapeRenderer.ShapeType.Filled);
        shapes.setColor(0.04f, 0.025f, 0.02f, 0.76f);
        shapes.rect(0, 0, width, height);
        shapes.end();
        Gdx.gl.glDisable(GL20.GL_BLEND);

        batch.getProjectionMatrix().setToOrtho2D(0, 0, width, height);
        batch.begin();
        try {
            if (number != 0) {
                renderScroll(
                        puzzle, number, digits, selected, incorrect, scrollBounds(width, height, hasTools), notebookDoor != 0 || calculatorFocused);
            }
            if (showPaper) {
                renderPaper(puzzle, notebookDoor, toolBounds(width, height, number != 0, true));
            }
            if (calculator != null) {
                renderCalculator(calculator, calculatorFocused, toolBounds(width, height, number != 0, false));
            }
        } finally {
            batch.end();
        }
    }

    /**
     * Positions the clue, editable tumblers, and unlock feedback on the parchment.
     *
     * <p>Time: O(n) average and worst case for n displayed characters, plus first-use texture decoding.<br>
     * Space: O(n) average and worst case for glyph layout, plus the scroll texture.
     */
    private void renderScroll(
            MemoizationPuzzle puzzle, int number, int[] digits, int selected, boolean incorrect, Rectangle panel, boolean toolFocused) {
        float panelWidth = panel.width;
        float panelHeight = panel.height;
        float center = panel.x + panelWidth * 0.39f;
        var door = puzzle.door(number);
        boolean unlocked = puzzle.isUnlocked(number);

        float scale = Math.min(panelWidth / 515f, 2.15f);
        font.getData().setScale(scale);
        batch.draw(textures.memoizationScroll(), panel.x, panel.y, panelWidth, panelHeight);
        text("Door " + MemoizationPuzzle.romanNumber(number), center, panel.y + panelHeight * 0.76f, INK);
        if (number == puzzle.finalDoorNumber()) {
            text("Add the passwords of", center, panel.y + panelHeight * 0.64f, INK);
            text("all the other doors.", center, panel.y + panelHeight * 0.52f, INK);
        } else {
            text("Password = " + door.expression(), center, panel.y + panelHeight * 0.64f, INK);
            if (!door.references().isEmpty()) {
                font.getData().setScale(scale * 0.86f);
                text("Use the passwords from the named doors", center, panel.y + panelHeight * 0.52f, INK);
            }
        }
        font.getData().setScale(scale);
        if (unlocked) {
            text("Unlocked", center, panel.y + panelHeight * 0.34f, SOLVED_INK);
        } else {
            text(incorrect ? "Incorrect password" : "Set the six tumblers", center, panel.y + panelHeight * 0.34f, incorrect ? ERROR_INK : INK);
            font.getData().setScale(panelHeight / 218f);
            for (int index = 0; index < MemoizationPuzzle.MAX_DIGITS; index++) {
                float x = panel.x + panelWidth * TUMBLER_X / SCROLL_WIDTH;
                float rowCenter = TUMBLER_TOP + TUMBLER_HEIGHT * (index + 0.5f);
                float y = panel.y + panelHeight * (1f - rowCenter / SCROLL_HEIGHT) + font.getCapHeight() / 2f;
                text(Integer.toString(digits[index]), x, y, index == selected && !toolFocused ? ERROR_INK : INK);
            }
        }
        font.getData().setScale(scale * 0.86f);
        String controls =
                toolFocused
                        ? "Click scroll or press Esc to return"
                        : unlocked ? "Enter / Esc  Close" : "Up / Down  Select     Left / Right  Turn     Enter  Submit     Esc  Close";
        label(controls, panel.x + panelWidth / 2f, panel.y + panelHeight * 0.08f, Color.WHITE);
    }

    /**
     * Displays door notes on the ruled lines of the paper artwork.
     *
     * <p>Each sheet shows up to ten notes. On later sheets, a door label distinguishes each note from the artwork's original numbering. Time: O(n)
     * average and worst case for n displayed characters, plus first-use texture decoding.<br>
     * Space: O(n) average and worst case for glyph layout, plus the paper texture.
     */
    private void renderPaper(MemoizationPuzzle puzzle, int selected, Rectangle panel) {
        batch.draw(textures.memoizationPaper(), panel.x, panel.y, panel.width, panel.height);
        int first = (Math.max(0, selected - 1) / PAPER_LINES.length) * PAPER_LINES.length + 1;
        int count = Math.min(PAPER_LINES.length, puzzle.doors().size() - first + 1);
        float scale = panel.height / PAPER_HEIGHT;
        for (int row = 0; row < count; row++) {
            int door = first + row;
            String prefix = first == 1 ? "" : MemoizationPuzzle.romanNumber(door) + "  ";
            String value = prefix + puzzle.note(door) + (door == selected ? "|" : "");
            fittedText(
                    value,
                    panel.x + 30f * scale,
                    panel.y + (PAPER_HEIGHT - PAPER_LINES[row] + 6f) * scale,
                    40f * scale,
                    scale * 0.49f,
                    door == selected ? ERROR_INK : INK);
        }
        font.getData().setScale(scale * 0.52f);
        label(
                selected == 0 ? "Tab / Click  Pen and Paper" : "Up / Down  Select    Type to write",
                panel.x + panel.width / 2f,
                panel.y,
                selected == 0 ? Color.WHITE : Color.GOLD);
    }

    /**
     * Places the expression and result inside the calculator's screen.
     *
     * <p>Time: O(n) average and worst case for n displayed characters, plus first-use texture decoding.<br>
     * Space: O(n) average and worst case for glyph layout, plus the calculator texture.
     */
    private void renderCalculator(Calculator calculator, boolean focused, Rectangle panel) {
        batch.draw(
                textures.memoizationCalculator(),
                panel.x,
                panel.y,
                panel.width,
                panel.height,
                CALCULATOR_X,
                CALCULATOR_Y,
                CALCULATOR_WIDTH,
                CALCULATOR_HEIGHT,
                false,
                false);
        float scale = panel.height / CALCULATOR_HEIGHT;
        float x = panel.x + 14f * scale;
        fittedText(calculator.input() + (focused ? "|" : ""), x, panel.y + 150f * scale, 118f * scale, scale * 0.54f, Color.WHITE);
        fittedText(calculator.result(), x, panel.y + 142f * scale, 118f * scale, scale * 0.54f, Color.GOLD);
        font.getData().setScale(panel.height / PAPER_HEIGHT * 0.52f);
        label(
                focused ? "Enter  Calculate    Delete  Clear" : "Click  Calculator",
                panel.x + panel.width / 2f,
                panel.y,
                focused ? Color.GOLD : Color.WHITE);
    }

    /**
     * Shrinks one line to fit within the writing area or display.
     *
     * <p>Time: O(n) average and worst case for n characters.<br>
     * Space: O(n) average and worst case for glyph layout.
     */
    private void fittedText(String value, float x, float y, float width, float scale, Color color) {
        font.getData().setScale(scale);
        layout.setText(font, value);
        if (layout.width > width) {
            font.getData().setScale(scale * width / layout.width);
        }
        font.setColor(color);
        font.draw(batch, value, x, y);
    }

    /** Identifies a clicked tumbler and the arrow direction, with zero for a click on the digit. */
    public record TumblerClick(int index, int direction) {}

    /** Maps the centered scroll's arrows and digits to tumbler actions in constant time and space. */
    public static TumblerClick tumblerAt(int pointerX, int pointerY, int width, int height) {
        return tumblerAt(pointerX, pointerY, width, height, false);
    }

    /** Maps the scroll's arrows and digits in either layout in constant time and space. */
    public static TumblerClick tumblerAt(int pointerX, int pointerY, int width, int height, boolean hasTools) {
        var panel = scrollBounds(width, height, hasTools);
        float x = (pointerX - panel.x) * SCROLL_WIDTH / panel.width;
        float row = ((panel.y + panel.height - (height - pointerY)) * SCROLL_HEIGHT / panel.height - TUMBLER_TOP) / TUMBLER_HEIGHT;
        if (x < 226f || x >= 254f || row < 0f || row >= MemoizationPuzzle.MAX_DIGITS) {
            return null;
        }
        int direction = x < TUMBLER_X - 4f ? -1 : x >= TUMBLER_X + 4f ? 1 : 0;
        return new TumblerClick((int) row, direction);
    }

    /** Checks whether the pointer is inside the visible scroll in constant time and space. */
    public static boolean scrollContains(int x, int y, int width, int height, boolean hasTools) {
        return scrollBounds(width, height, hasTools).contains(x, height - y);
    }

    /** Returns the available tool under the pointer in constant time and space. */
    public static Offer toolAt(int x, int y, int width, int height, boolean hasScroll, boolean showPaper, boolean showCalculator) {
        if (showPaper && toolBounds(width, height, hasScroll, true).contains(x, height - y)) return Offer.NOTEBOOK;
        if (showCalculator && toolBounds(width, height, hasScroll, false).contains(x, height - y)) return Offer.CALCULATOR;
        return null;
    }

    /** Fits the scroll above the tools or centers it on its own in constant time and space. */
    private static Rectangle scrollBounds(int width, int height, boolean hasTools) {
        float aspect = (float) SCROLL_WIDTH / SCROLL_HEIGHT;
        float panelWidth = Math.min(1180f, Math.min(width * 0.93f, height * (hasTools ? 0.38f : 0.72f) * aspect));
        float panelHeight = panelWidth / aspect;
        float centerY = height * (hasTools ? 0.77f : 0.5f);
        return new Rectangle((width - panelWidth) / 2f, centerY - panelHeight / 2f, panelWidth, panelHeight);
    }

    /** Aligns the tool artwork side by side in constant time and space. */
    private static Rectangle toolBounds(int width, int height, boolean hasScroll, boolean paper) {
        float toolHeight = Math.min(410f, Math.min(width * 0.48f, height * (hasScroll ? 0.43f : 0.66f)));
        float toolWidth = toolHeight * (paper ? (float) PAPER_WIDTH / PAPER_HEIGHT : (float) CALCULATOR_WIDTH / CALCULATOR_HEIGHT);
        float gap = toolHeight * 0.14f;
        float x = paper ? (width - gap) / 2f - toolWidth : (width + gap) / 2f;
        float y = hasScroll ? height * 0.11f : (height - toolHeight) / 2f;
        return new Rectangle(x, y, toolWidth, toolHeight);
    }

    /** Draws a centered world label with a shadow in O(n) time and space for n characters. */
    private void label(String text, float x, float y, Color color) {
        text(text, x + 1f, y - 1f, Color.BLACK);
        text(text, x, y, color);
    }

    /** Draws centered text in O(n) average and worst-case time and space for n characters. */
    private void text(String text, float x, float y, Color color) {
        font.setColor(color);
        font.draw(batch, text, x, y, 0f, Align.center, false);
    }

    /** Releases modal drawing resources. */
    @Override
    public void dispose() {
        shapes.dispose();
        batch.dispose();
        font.dispose();
    }
}
