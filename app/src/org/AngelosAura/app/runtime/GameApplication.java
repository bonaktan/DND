package org.AngelosAura.app.runtime;

import static org.AngelosAura.app.GameTuning.Setting.RENDER_FPS;
import static org.AngelosAura.app.GameTuning.Setting.RENDER_VSYNC;

import com.badlogic.gdx.ApplicationAdapter;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.badlogic.gdx.math.Matrix4;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ForkJoinPool;
import jdk.jfr.EventType;
import org.AngelosAura.app.GameTuning;
import org.AngelosAura.app.game.GameSession;
import org.AngelosAura.app.game.MapGeometry;
import org.AngelosAura.app.game.MapTeleport;
import org.AngelosAura.app.game.content.GameAssets;
import org.AngelosAura.app.game.content.TreeMaze;
import org.AngelosAura.app.game.content.TreeMazePuzzle.Section;
import org.AngelosAura.app.presentation.assets.GameTextures;
import org.AngelosAura.app.presentation.assets.TextureAssets;
import org.AngelosAura.app.presentation.map.MapRenderer;
import org.AngelosAura.app.presentation.ui.InventoryHud;
import org.AngelosAura.app.presentation.ui.MazePuzzleHud;
import org.AngelosAura.app.presentation.ui.MenuHud;
import org.AngelosAura.app.presentation.world.WorldCamera;
import org.AngelosAura.app.presentation.world.WorldRenderer;

/**
 * Coordinates the game's desktop lifecycle.
 *
 * <p>Connects input, simulation workers, rendering, and diagnostics. Session and renderer caches preserve map state and reuse both maze terrain
 * variants across crossings.
 *
 * <p>Time: O(1) average and O(n) worst-case lookup for n visited maps. Frame work depends on the active session and the rendered scene.<br>
 * Space: O(n) for cached session entries, plus their state and active graphics resources.
 */
public final class GameApplication extends ApplicationAdapter {
    private static final EventType FRAME_EVENT_TYPE = EventType.getEventType(FrameEvent.class);

    private final DesktopWindow desktopWindow;
    private final GameAssets assets;
    private final GameTuning tuning;
    private final Path assetsRoot;
    private final TimingWindow frameIntervals = new TimingWindow();
    private final TimingWindow renderTimes = new TimingWindow();
    private final TimingWindow simulationTimes = new TimingWindow();
    private final ForkJoinPool simulationWorkers = new ForkJoinPool(2);
    private final Map<String, GameSession> sessions = new HashMap<>();
    private final Map<MazeRendererKey, LoadedMap> mazeRenderers = new HashMap<>();
    private TeleportFade teleportFade = new TeleportFade();
    private GameMenus menus;
    private MenuHud menuHud;
    private long pausedAt;
    private WorldRenderer worldRenderer;
    private InventoryHud inventoryHud;
    private GameTextures textures;
    private GameSession gameSession;
    private String activeMazeId;
    private Section activeMazeSection;
    private MazePuzzleHud mazePuzzleHud;
    private boolean mazeSolved;
    private WorldCamera camera;
    private DebugPopups debugPopups;
    private ShapeRenderer fadeOverlay;
    private FrameEvent frameEvent;
    private boolean showPerformance;
    private boolean showEnvironment;
    private boolean showTuning;
    private boolean showMobPaths;
    private int selectedTuningIndex;

    /** Captures the desktop window, initial asset selection, live settings, and root asset path. */
    public GameApplication(DesktopWindow desktopWindow, GameAssets assets, GameTuning tuning, Path assetsRoot) {
        this.desktopWindow = desktopWindow;
        this.assets = assets;
        this.tuning = tuning;
        this.assetsRoot = assetsRoot;
    }

    /** Initializes shared textures, the HUD, the first map, and the transition overlay. */
    @Override
    public void create() {
        textures = new GameTextures(assets.items());
        inventoryHud = new InventoryHud(assetsRoot.resolve("UI"), textures);
        menus = new GameMenus(List.copyOf(assets.maps().keySet()), assets.mapId());
        menuHud = new MenuHud();
        fadeOverlay = new ShapeRenderer();
        fadeOverlay.setProjectionMatrix(new Matrix4().setToOrtho2D(0, 0, 1, 1));
        desktopWindow.installFullscreenShortcut();
        Gdx.graphics.requestRendering();
    }

    /**
     * Opens the requested map and restores or creates its simulation session.
     *
     * <p>Preserves authored sessions and changes to maze encounters. Within the maze it translates the player and camera by the same tile offset,
     * preserving movement and screen position as the overlapping paths exchange ownership.
     *
     * <p>Time: O(1) average and O(n) worst-case session lookup or resize for n visited maps, plus map loading and placement.<br>
     * Space: O(n) retained session entries, plus the session state and renderer resources.
     */
    private void openMap(GameAssets mapAssets, MapTeleport transition) {
        var previousAuthoredRenderer = activeMazeId == null ? worldRenderer : null;
        var arrival = transition == null ? null : transition.arrival();
        var mapPath = mapAssets.map();
        var mazeSection = mapAssets.mazeSection();
        boolean generated = mazeSection != null;
        boolean continuous = generated && activeMazeId != null && transition != null;
        int dx = continuous ? arrival.x() - transition.tile().x() : 0;
        int dy = continuous ? arrival.y() - transition.tile().y() : 0;
        var session = sessions.get(mapAssets.mapId());
        var loaded =
                generated
                        ? mazeRenderer(mapAssets, mazeSection.layout())
                        : loadMap(textures.mobs(mapAssets.mobTextures(), mapAssets.mobAnimations()), new MapRenderer(mapPath), session == null);
        var renderer = loaded.renderer();
        try {
            int columns = renderer.columns();
            int rows = renderer.rows();
            if (session != null) {
                session.arriveAt(arrival);
            } else {
                var inventory = gameSession == null ? null : gameSession.inventory();
                session = new GameSession(loaded.geometry(), tuning, mapAssets, inventory, arrival);
            }

            if (continuous) {
                session.continueFrom(gameSession, dx, dy);
            } else if (gameSession != null) {
                session.carryPlayerStateFrom(gameSession);
            }
            tuning.setAuthoredValues(mapAssets.tuning());
            var nextCamera = camera;
            if (!continuous) {
                var player = session.player();
                nextCamera = new WorldCamera(player.x(), player.y(), columns, rows, tuning);
                nextCamera.resize(Gdx.graphics.getWidth(), Gdx.graphics.getHeight());
            }
            if (activeMazeId != null && !gameSession.hasPersistentMapState()) {
                sessions.remove(activeMazeId);
            }
            if (continuous) {
                nextCamera.shiftOrigin(dx, dy);
            }
            sessions.put(mapAssets.mapId(), session);
            activeMazeId = generated ? mapAssets.mapId() : null;
            activeMazeSection = mazeSection;
            if (generated && !continuous) {
                mazeSolved = false;
            }
            gameSession = session;
            camera = nextCamera;
        } catch (RuntimeException exception) {
            if (!generated) {
                renderer.dispose();
            }
            throw exception;
        }
        if (previousAuthoredRenderer != null) {
            previousAuthoredRenderer.dispose();
        }
        worldRenderer = renderer;
    }

    /**
     * Prepares the puzzle's terrain variants on entry and reuses them by corridor layout at every crossing.
     *
     * <p>Time: O(d) average and O(d + n) worst case for a d-character address and n variants, plus one-time renderer initialization.<br>
     * Space: O(d) for the lookup and O(n) for cached renderers, plus their assets.
     */
    private LoadedMap mazeRenderer(GameAssets mapAssets, TreeMaze layout) {
        String id = mapAssets.mapId();
        int separator = id.indexOf('/');
        String root = separator < 0 ? id : id.substring(0, separator);
        var key = new MazeRendererKey(root, layout);
        var renderer = mazeRenderers.get(key);
        if (renderer != null) {
            return renderer;
        }
        var artwork = textures.mobs(mapAssets.mobTextures(), mapAssets.mobAnimations());
        // Every non-root fork uses one of four corridor shapes, regardless of its number.
        for (int mask = 0; mask < 4; mask++) {
            var branch = new MazeRendererKey(root, new TreeMaze(true, (mask & 1) != 0, (mask & 2) != 0));
            mazeRenderers.computeIfAbsent(branch, variant -> loadMap(artwork, MapRenderer.forMaze(assetsRoot, variant.layout()), true));
        }
        return mazeRenderers.computeIfAbsent(key, variant -> loadMap(artwork, MapRenderer.forMaze(assetsRoot, variant.layout()), true));
    }

    /**
     * Prepares graphics and optionally extracts a detached geometry snapshot for a new session.
     *
     * <p>Time: O(1) average and worst case when reusing geometry, plus renderer setup. A new snapshot visits the map cells and indexes collisions.
     * <br>
     * Space: O(1) for the result, plus renderer resources and any new collision indexes.
     */
    private LoadedMap loadMap(Map<String, TextureAssets> artwork, MapRenderer terrain, boolean needsGeometry) {
        MapGeometry geometry;
        try {
            geometry = needsGeometry ? terrain.geometry() : null;
        } catch (RuntimeException exception) {
            terrain.dispose();
            throw exception;
        }
        return new LoadedMap(new WorldRenderer(terrain, artwork, textures), geometry);
    }

    /**
     * Couples a prepared renderer with the geometry available to new sessions.
     *
     * <p>Time: O(1) average and worst case for construction and access.<br>
     * Space: O(1) for the two references.
     */
    private record LoadedMap(WorldRenderer renderer, MapGeometry geometry) {}

    /** Identifies a reusable maze renderer by its artwork registry and local corridor layout. */
    private record MazeRendererKey(String root, TreeMaze layout) {}

    /** Updates camera dimensions when the window is resized. */
    @Override
    public void resize(int width, int height) {
        if (camera != null) {
            camera.resize(width, height);
        }
    }

    /**
     * Advances and draws one desktop frame.
     *
     * <p>Advances the transition or polls input and runs simulation, then follows the player and renders the world, minimap, HUD, diagnostics, and
     * fade. Records phase durations in rolling timing windows and emits JFR events when enabled.
     *
     * <p>Time: Frame cost follows simulation and rendering. Each timing append is amortized O(1) and O(n) worst case for n buffered samples.<br>
     * Space: O(n) for timing window capacity, plus the simulation and render resources.
     */
    @Override
    public void render() {
        boolean recordFrame = FRAME_EVENT_TYPE.isEnabled();
        if (recordFrame || frameEvent != null) {
            long now = System.nanoTime();
            if (frameEvent != null) {
                frameEvent.finishInterval(now);
                frameEvent = null;
            }
            if (recordFrame) {
                frameEvent = new FrameEvent();
                frameEvent.startFrame(now);
            }
        }
        updateMenuInput();
        if (menus.screen() == GameMenus.Screen.MAIN) {
            Gdx.gl.glClearColor(0f, 0f, 0f, 1f);
            Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT);
            var entries = new ArrayList<String>();
            for (int i = 0; i < menus.maps().size(); i++) {
                entries.add((i == menus.selectedMap() ? "[x] " : "[ ] ") + menus.maps().get(i));
            }
            entries.add("Play");
            menuHud.render("Choose a map", entries, menus.selected(), false);
            // There is no world frame to report while the main menu is visible.
            frameEvent = null;
            return;
        }
        float dt = Gdx.graphics.getDeltaTime();
        long simulationStart = System.nanoTime();
        if (menus.screen() == GameMenus.Screen.PAUSED) {
            // Keep the world and its transition unchanged while the menu is open.
        } else if (teleportFade.isActive()) {
            var destination = teleportFade.advance(simulationStart);
            if (destination != null) {
                openMap(assets.forMap(destination.targetMap()), destination);
                teleportFade.arrived(System.nanoTime());
            }
        } else {
            updateGameplayInput();
            updateSimulation(dt);
        }
        long renderStart = System.nanoTime();

        var player = gameSession.player();
        if (menus.screen() == GameMenus.Screen.PLAYING) {
            camera.follow(player.x(), player.y(), dt);
        }
        worldRenderer.render(camera, gameSession.mobs(), gameSession.droppedItems(), player, gameSession.swordSwing());
        int minimapHeight = worldRenderer.renderMinimap(camera, gameSession.mobs(), player);
        inventoryHud.render(gameSession.inventory(), player);
        if (activeMazeSection != null) {
            mazeSolved |=
                    menus.screen() == GameMenus.Screen.PLAYING
                            && activeMazeSection.isTarget()
                            && Math.hypot(player.x() - TreeMaze.SIGN.x(), player.y() - TreeMaze.SIGN.y()) <= 1.5;
            if (mazePuzzleHud == null) {
                mazePuzzleHud = new MazePuzzleHud();
            }
            mazePuzzleHud.render(camera, activeMazeSection, mazeSolved);
        }
        long renderEnd = System.nanoTime();
        frameIntervals.record(simulationStart, Math.round(dt * 1_000_000_000d));
        simulationTimes.record(renderStart, renderStart - simulationStart);
        renderTimes.record(renderEnd, renderEnd - renderStart);

        if (showPerformance || showEnvironment || showTuning || showMobPaths) {
            if (debugPopups == null) {
                debugPopups = new DebugPopups();
            }
            if (showPerformance) {
                debugPopups.renderPerformance(
                        renderEnd,
                        frameIntervals,
                        renderTimes,
                        simulationTimes,
                        worldRenderer.terrainDrawCalls(),
                        worldRenderer.droppedItemDrawCalls(),
                        worldRenderer.mobDrawCalls());
            }
            if (showEnvironment) {
                debugPopups.renderEnvironment(player.x(), player.y(), camera, worldRenderer.columns(), worldRenderer.rows(), showPerformance);
            }
            if (showTuning) {
                debugPopups.renderTuning(tuning, selectedTuningIndex, showPerformance, showEnvironment);
            }
            if (showMobPaths) {
                debugPopups.renderMobPaths(gameSession.mobs(), worldRenderer.columns(), worldRenderer.rows(), minimapHeight);
            }
        }
        if (teleportFade.opacity() > 0f) {
            renderTeleportFade();
        }
        if (menus.screen() == GameMenus.Screen.PAUSED) {
            menuHud.render("Paused", List.of("Resume", "Main menu"), menus.selected(), true);
        }
        if (frameEvent != null) {
            frameEvent.finishCallback(simulationStart, renderStart, renderEnd, worldRenderer.terrainDrawCalls(), showPerformance);
        }
    }

    /**
     * Handles menu navigation and starts a fresh session for a chosen map.
     *
     * <p>Pause duration is excluded from the wall-clock teleport fade. Returning to the main menu keeps the old world until a new map is chosen.
     *
     * <p>Time: O(n) average and worst case when clearing n retained sessions, plus map loading.<br>
     * Space: O(1) beyond map loading and retained resources.
     */
    private void updateMenuInput() {
        var before = menus.screen();
        long now = System.nanoTime();
        if (Gdx.input.isKeyJustPressed(Input.Keys.ESCAPE)) {
            menus.togglePause();
        } else if (menus.screen() != GameMenus.Screen.PLAYING) {
            if (Gdx.input.isKeyJustPressed(Input.Keys.UP) || Gdx.input.isKeyJustPressed(Input.Keys.W)) menus.move(-1);
            if (Gdx.input.isKeyJustPressed(Input.Keys.DOWN) || Gdx.input.isKeyJustPressed(Input.Keys.S)) menus.move(1);
            boolean activate = Gdx.input.isKeyJustPressed(Input.Keys.ENTER);
            if (Gdx.input.isButtonJustPressed(Input.Buttons.LEFT)) {
                int count = menus.screen() == GameMenus.Screen.MAIN ? menus.maps().size() + 1 : 2;
                int entry = MenuHud.entryAt(Gdx.input.getX(), Gdx.input.getY(), Gdx.graphics.getWidth(), Gdx.graphics.getHeight(), count);
                if (entry >= 0) {
                    menus.select(entry);
                    activate = true;
                }
            }
            if (activate) {
                String map = menus.activate();
                if (map != null) {
                    if (worldRenderer != null && activeMazeId == null) worldRenderer.dispose();
                    worldRenderer = null;
                    sessions.clear();
                    gameSession = null;
                    activeMazeId = null;
                    activeMazeSection = null;
                    teleportFade = new TeleportFade();
                    openMap(assets.forMap(map), null);
                }
            }
        }
        if (before == GameMenus.Screen.PLAYING && menus.screen() == GameMenus.Screen.PAUSED) pausedAt = now;
        if (before == GameMenus.Screen.PAUSED && menus.screen() == GameMenus.Screen.PLAYING) teleportFade.delay(now - pausedAt);
    }

    /** Draws a black screen-sized rectangle at the transition's current opacity. */
    private void renderTeleportFade() {
        Gdx.gl.glEnable(GL20.GL_BLEND);
        Gdx.gl.glBlendFunc(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA);
        fadeOverlay.begin(ShapeRenderer.ShapeType.Filled);
        fadeOverlay.setColor(0f, 0f, 0f, teleportFade.opacity());
        fadeOverlay.rect(0, 0, 1, 1);
        fadeOverlay.end();
        Gdx.gl.glDisable(GL20.GL_BLEND);
    }

    /**
     * Handles gameplay and live tuning input before simulation.
     *
     * <p>Scans inventory keys, uses the selected drop artwork's world footprint for terrain checks, and applies tuning controls when their panel is
     * open.
     *
     * <p>Time: O(n) average and worst-case number-key checks for n slots, fixed at eight. Texture lookup and drop checks cost extra when requested.
     * Space: O(1) input state, plus any drop-query scratch.
     */
    private void updateGameplayInput() {
        updateDebugShortcuts();
        updateInventorySelection();
        if (Gdx.input.isKeyJustPressed(Input.Keys.Q)) {
            var item = gameSession.inventory().selectedItem();
            if (item != null && item.droppable()) {
                var texture = textures.dropped(item);
                float tileSize = worldRenderer.tileSize();
                gameSession.dropSelectedItem(texture.getWidth() / tileSize, texture.getHeight() / tileSize);
            }
        }
        if (showTuning) {
            updateTuningControls();
        }
    }

    /**
     * Selects an inventory slot from number-key input.
     *
     * <p>Linearly scans the key range corresponding to the inventory's indexed slots.
     *
     * <p>Time: O(n) average and worst case for n slots, fixed at eight.<br>
     * Space: O(1) for the slot index.
     */
    private void updateInventorySelection() {
        var inventory = gameSession.inventory();
        for (int slot = 1; slot <= inventory.slotCount(); slot++) {
            if (Gdx.input.isKeyJustPressed(Input.Keys.NUM_1 + slot - 1)) {
                inventory.selectItem(slot);
            }
        }
    }

    /**
     * Toggles the debug panels on Shift-modified function keys.
     *
     * <p>Time: O(1) average and worst case for the fixed set of shortcuts.<br>
     * Space: O(1) average and worst case.
     */
    private void updateDebugShortcuts() {
        if (Gdx.input.isKeyPressed(Input.Keys.SHIFT_LEFT) || Gdx.input.isKeyPressed(Input.Keys.SHIFT_RIGHT)) {
            if (Gdx.input.isKeyJustPressed(Input.Keys.F1)) {
                showPerformance = !showPerformance;
            }
            if (Gdx.input.isKeyJustPressed(Input.Keys.F2)) {
                showEnvironment = !showEnvironment;
            }
            if (Gdx.input.isKeyJustPressed(Input.Keys.F3)) {
                showTuning = !showTuning;
            }
            if (Gdx.input.isKeyJustPressed(Input.Keys.F4)) {
                showMobPaths = !showMobPaths;
            }
        }
    }

    /**
     * Wraps the selection through the settings list with modular arithmetic, applies an adjustment or reset, and immediately updates display settings
     * when they change.
     */
    private void updateTuningControls() {
        int selectionDelta = (Gdx.input.isKeyJustPressed(Input.Keys.PAGE_DOWN) ? 1 : 0) - (Gdx.input.isKeyJustPressed(Input.Keys.PAGE_UP) ? 1 : 0);
        selectedTuningIndex = Math.floorMod(selectedTuningIndex + selectionDelta, GameTuning.SETTINGS.size());
        var setting = GameTuning.SETTINGS.get(selectedTuningIndex);
        int previousValue = tuning.get(setting);

        int adjustment = (Gdx.input.isKeyJustPressed(Input.Keys.EQUALS) ? 1 : 0) - (Gdx.input.isKeyJustPressed(Input.Keys.MINUS) ? 1 : 0);
        if (Gdx.input.isKeyJustPressed(Input.Keys.BACKSPACE)) {
            tuning.reset(setting);
        } else if (adjustment != 0) {
            tuning.adjust(setting, adjustment);
        }

        int value = tuning.get(setting);
        if (value != previousValue) {
            if (setting == RENDER_FPS) {
                Gdx.graphics.setForegroundFPS(value);
            } else if (setting == RENDER_VSYNC) {
                Gdx.graphics.setVSync(value != 0);
            }
        }
    }

    /**
     * Converts keyboard state to movement and attack input, advances the session with the worker pool, and starts a fade if movement entered a
     * teleport tile.
     */
    private void updateSimulation(float dt) {
        int dx = 0;
        int dy = 0;
        if (Gdx.input.isKeyPressed(Input.Keys.D) || Gdx.input.isKeyPressed(Input.Keys.RIGHT)) {
            dx++;
        }
        if (Gdx.input.isKeyPressed(Input.Keys.A) || Gdx.input.isKeyPressed(Input.Keys.LEFT)) {
            dx--;
        }
        if (Gdx.input.isKeyPressed(Input.Keys.W) || Gdx.input.isKeyPressed(Input.Keys.UP)) {
            dy++;
        }
        if (Gdx.input.isKeyPressed(Input.Keys.S) || Gdx.input.isKeyPressed(Input.Keys.DOWN)) {
            dy--;
        }
        gameSession.update(dx, dy, Gdx.input.isKeyJustPressed(Input.Keys.SPACE), dt, simulationWorkers);
        var teleport = gameSession.takeTeleport();
        if (teleport != null) {
            var destination = assets.forMap(teleport.targetMap());
            if (activeMazeId != null && destination.map() == null) {
                openMap(destination, teleport);
            } else {
                teleportFade.start(teleport, System.nanoTime());
            }
        }
    }

    /** Shuts down the simulation pool and releases the application-owned drawing resources. */
    @Override
    public void dispose() {
        simulationWorkers.shutdown();
        if (worldRenderer != null && activeMazeId == null) {
            worldRenderer.dispose();
        }
        mazeRenderers.values().forEach(map -> map.renderer().dispose());
        fadeOverlay.dispose();
        menuHud.dispose();
        inventoryHud.dispose();
        if (mazePuzzleHud != null) {
            mazePuzzleHud.dispose();
        }
        textures.dispose();
        if (debugPopups != null) {
            debugPopups.dispose();
        }
    }
}
