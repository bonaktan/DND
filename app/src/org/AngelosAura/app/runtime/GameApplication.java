package org.AngelosAura.app.runtime;

import static org.AngelosAura.app.GameTuning.Setting.RENDER_FPS;
import static org.AngelosAura.app.GameTuning.Setting.RENDER_VSYNC;

import com.badlogic.gdx.ApplicationAdapter;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.badlogic.gdx.math.Matrix4;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ForkJoinPool;
import jdk.jfr.EventType;
import org.AngelosAura.app.GameTuning;
import org.AngelosAura.app.game.GameSession;
import org.AngelosAura.app.game.Inventory;
import org.AngelosAura.app.game.MapGeometry;
import org.AngelosAura.app.game.MapTeleport;
import org.AngelosAura.app.game.MemoizationPuzzle;
import org.AngelosAura.app.game.SaveGame;
import org.AngelosAura.app.game.SaveGame.MapState;
import org.AngelosAura.app.game.SaveGame.MazeState;
import org.AngelosAura.app.game.content.GameAssets;
import org.AngelosAura.app.game.content.TreeMaze;
import org.AngelosAura.app.game.content.TreeMazePuzzle.Section;
import org.AngelosAura.app.game.content.TreeMazeRun;
import org.AngelosAura.app.game.content.TreeMazeRun.Progress;
import org.AngelosAura.app.presentation.assets.GameTextures;
import org.AngelosAura.app.presentation.assets.TextureAssets;
import org.AngelosAura.app.presentation.map.MapRenderer;
import org.AngelosAura.app.presentation.ui.InventoryHud;
import org.AngelosAura.app.presentation.ui.MazePuzzleHud;
import org.AngelosAura.app.presentation.ui.MemoizationHud;
import org.AngelosAura.app.presentation.ui.MenuHud;
import org.AngelosAura.app.presentation.world.MazeSeam;
import org.AngelosAura.app.presentation.world.WorldCamera;
import org.AngelosAura.app.presentation.world.WorldRenderer;
import org.AngelosAura.app.presentation.world.WorldRenderer.AdjoiningRoom;

/**
 * Coordinates the game's desktop lifecycle.
 *
 * <p>Connects input, simulation workers, rendering, and diagnostics. Session and renderer caches preserve maps across crossings, and saved maps are
 * applied as their sessions open.
 *
 * <p>Time: O(1) average and O(n) worst-case lookup for n visited maps. Frame work depends on the active session and the rendered scene.<br>
 * Space: O(n) for cached session entries, plus their state and active graphics resources.
 */
public final class GameApplication extends ApplicationAdapter {
    private static final EventType FRAME_EVENT_TYPE = EventType.getEventType(FrameEvent.class);
    private static final float MAZE_REWARD_SECONDS = 3f;

    private final DesktopWindow desktopWindow;
    private final GameAssets assets;
    private final GameTuning tuning;
    private final Path assetsRoot;
    private final SaveStore saveStore = new SaveStore(Path.of(System.getProperty("user.home"), ".dnd", "save.json"));
    private final TimingWindow frameIntervals = new TimingWindow();
    private final TimingWindow renderTimes = new TimingWindow();
    private final TimingWindow simulationTimes = new TimingWindow();
    private final ForkJoinPool simulationWorkers = new ForkJoinPool(2);
    private final Map<String, GameSession> sessions = new HashMap<>();
    private final Map<String, MapState> pendingMapStates = new HashMap<>();
    private final Map<String, TreeMazeRun> mazeRuns = new HashMap<>();
    private final Map<MazeRendererKey, LoadedMap> mazeRenderers = new HashMap<>();
    private TeleportFade teleportFade = new TeleportFade();
    private GameMenus menus;
    private MenuHud menuHud;
    private String menuStatus = "";
    private long pausedAt;
    private WorldRenderer worldRenderer;
    private List<AdjoiningRoom> adjoiningRooms = List.of();
    private InventoryHud inventoryHud;
    private GameTextures textures;
    private GameSession gameSession;
    private GameAssets activeAssets;
    private Section activeMazeSection;
    private TreeMazeRun activeMazeRun;
    private MazePuzzleHud mazePuzzleHud;
    private MemoizationHud memoizationHud;
    private final int[] doorDigits = new int[MemoizationPuzzle.MAX_DIGITS];
    private int selectedTumbler;
    private int openDoor;
    private boolean incorrectDoorGuess;
    private int mazeRewardOrbs;
    private float mazeRewardRemaining;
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

    /**
     * Initializes shared textures, menus, and the transition overlay.
     *
     * <p>Time: O(n) average and worst case for n map IDs, plus graphics and save-file setup.<br>
     * Space: O(n) average and worst case for menu entries, plus graphics resources.
     */
    @Override
    public void create() {
        textures = new GameTextures(assets.items(), assetsRoot);
        inventoryHud = new InventoryHud(assetsRoot.resolve("UI"), textures);
        menus = new GameMenus(List.copyOf(assets.maps().keySet()), assets.mapId());
        menus.setSaveAvailable(saveStore.exists());
        menuHud = new MenuHud();
        fadeOverlay = new ShapeRenderer();
        fadeOverlay.setProjectionMatrix(new Matrix4().setToOrtho2D(0, 0, 1, 1));
        desktopWindow.installFullscreenShortcut();
        Gdx.graphics.requestRendering();
    }

    /**
     * Opens the requested map and restores or creates its simulation session.
     *
     * <p>Applies saved state before publishing a new run. Within the same maze it translates the player and camera by the same tile offset and shares
     * one timer and reward state across all rooms.
     *
     * <p>Time: O(1) average and O(n) worst-case session lookup for n visited maps, plus map loading, placement, and recovery of saved entries.<br>
     * Space: O(n) for retained sessions and pending snapshots, plus their contents and the renderer resources.
     */
    private void openMap(GameAssets mapAssets, MapTeleport transition, SaveGame save) {
        boolean startRun = transition == null;
        var previousAuthoredRenderer = activeMazeSection == null ? worldRenderer : null;
        var arrival = transition == null ? null : transition.arrival();
        var mapPath = mapAssets.map();
        var mazeSection = mapAssets.mazeSection();
        boolean generated = mazeSection != null;
        boolean continuous = !startRun && isMazeCrossing(mapAssets);
        int dx = continuous ? arrival.x() - transition.tile().x() : 0;
        int dy = continuous ? arrival.y() - transition.tile().y() : 0;
        String id = mapAssets.mapId();
        var session = startRun ? null : sessions.get(id);
        if (session == null && continuous) {
            session =
                    adjoiningRooms.stream()
                            .filter(room -> room.seam().crossing().targetMap().equals(id))
                            .map(AdjoiningRoom::session)
                            .findFirst()
                            .orElse(null);
        }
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
                var inventory = save != null ? Inventory.fromSave(save.inventory(), mapAssets) : startRun ? null : gameSession.inventory();
                session = new GameSession(loaded.geometry(), tuning, mapAssets, inventory, arrival);
                var state = save != null ? save.maps().get(id) : startRun ? null : pendingMapStates.get(id);
                if (state != null) {
                    session.restoreMap(state, mapAssets);
                }
            }

            if (save != null) {
                session.restorePlayer(save.player());
            } else if (continuous) {
                session.continueFrom(gameSession, dx, dy);
            } else if (!startRun) {
                session.carryPlayerStateFrom(gameSession);
            }
            List<AdjoiningRoom> neighbors = generated ? prepareAdjoiningRooms(mapAssets, session, save, startRun) : List.of();
            tuning.setAuthoredValues(mapAssets.tuning());
            var nextCamera = camera;
            if (!continuous) {
                var player = session.player();
                nextCamera = new WorldCamera(player.x(), player.y(), columns, rows, tuning);
                nextCamera.resize(Gdx.graphics.getWidth(), Gdx.graphics.getHeight());
            }
            if (startRun) {
                sessions.clear();
                pendingMapStates.clear();
                mazeRuns.clear();
                if (save != null) {
                    pendingMapStates.putAll(save.maps());
                    save.mazes().forEach((root, maze) -> mazeRuns.put(root, new TreeMazeRun(maze.progress())));
                }
                mazeRewardRemaining = 0f;
                teleportFade = new TeleportFade();
            } else if (activeMazeSection != null && !gameSession.hasPersistentMapState()) {
                sessions.remove(activeAssets.mapId());
            }
            if (continuous) {
                nextCamera.shiftOrigin(dx, dy);
            }
            pendingMapStates.remove(id);
            sessions.put(id, session);
            activeAssets = mapAssets;
            activeMazeSection = mazeSection;
            activeMazeRun = generated ? mazeRuns.computeIfAbsent(mapAssets.mazeRootId(), root -> new TreeMazeRun(Progress.NEW)) : null;
            if (activeMazeRun != null) {
                var player = session.player();
                session.collectExperienceOrbs(activeMazeRun.advance(mazeSection, player.x(), player.x(), player.y(), 0f));
            }
            adjoiningRooms = neighbors;
            gameSession = session;
            camera = nextCamera;
            openDoor = 0;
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
     * Prepares the distinct rooms visible through the selected maze section's crossings.
     *
     * <p>All lanes of each link share one seam. Retained rooms keep their mobs and drops, while unvisited rooms use a temporary session that becomes
     * the live session if the player crosses into it.
     *
     * <p>Time: O(d) average and O(d + n) worst case for an address of length d and n retained rooms, plus new session initialization.<br>
     * Space: O(d) plus a fixed number of adjoining room references and temporary session states.
     */
    private List<AdjoiningRoom> prepareAdjoiningRooms(GameAssets mapAssets, GameSession current, SaveGame save, boolean startRun) {
        var layout = mapAssets.mazeSection().layout();
        var rooms = new ArrayList<AdjoiningRoom>(3);
        var seen = new HashSet<String>();
        for (var crossing : mapAssets.teleports()) {
            String id = crossing.targetMap();
            if (!seen.add(id)) {
                continue;
            }
            var destination = mapAssets.forMap(id);
            var section = destination.mazeSection();
            var loaded = mazeRenderer(destination, section.layout());
            var preview = startRun ? null : sessions.get(id);
            if (preview == null) {
                preview = new GameSession(loaded.geometry(), tuning, destination, current.inventory(), crossing.arrival());
                var state = save != null ? save.maps().get(id) : startRun ? null : pendingMapStates.get(id);
                if (state != null) {
                    preview.restoreMap(state, destination);
                }
            }
            rooms.add(new AdjoiningRoom(MazeSeam.from(crossing, layout.hasLeft() && layout.hasRight()), loaded.renderer(), preview, section));
        }
        return rooms;
    }

    /**
     * Prepares the puzzle's terrain variants with shared artwork and reuses them by corridor layout at every crossing.
     *
     * <p>Time: O(d) average and O(d + n) worst case for a d-character address and n variants, plus one-time renderer initialization.<br>
     * Space: O(d) for the lookup and O(n) for cached renderers, plus their assets.
     */
    private LoadedMap mazeRenderer(GameAssets mapAssets, TreeMaze layout) {
        String root = mapAssets.mazeRootId();
        var key = new MazeRendererKey(root, layout);
        var renderer = mazeRenderers.get(key);
        if (renderer != null) {
            return renderer;
        }
        var artwork = textures.mobs(mapAssets.mobTextures(), mapAssets.mobAnimations());
        // Every non-root fork uses one of four corridor shapes, regardless of its number.
        for (int mask = 0; mask < 4; mask++) {
            var branch = new MazeRendererKey(root, new TreeMaze(true, (mask & 1) != 0, (mask & 2) != 0));
            mazeRenderers.computeIfAbsent(branch, variant -> loadMap(artwork, MapRenderer.forMaze(assetsRoot, variant.layout(), textures), true));
        }
        return mazeRenderers.computeIfAbsent(key, variant -> loadMap(artwork, MapRenderer.forMaze(assetsRoot, variant.layout(), textures), true));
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
     * <p>Advances the transition or polls input and runs simulation, then follows the player and renders the world, map-enabled minimap, HUD,
     * diagnostics, and fade. A door scroll consumes gameplay input while visible. Records phase durations in rolling timing windows.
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
        if (openDoor == 0) {
            updateMenuInput();
        }
        if (menus.screen() == GameMenus.Screen.MAIN) {
            Gdx.gl.glClearColor(0f, 0f, 0f, 1f);
            Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT);
            menuHud.render("Choose a map", menus.entries(), menus.selected(), false, menuStatus);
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
                openMap(activeAssets.forMap(destination.targetMap()), destination, null);
                teleportFade.arrived(System.nanoTime());
            }
        } else if (!updateDoorInput()) {
            updateGameplayInput();
            updateSimulation(dt);
        }
        long renderStart = System.nanoTime();

        var player = gameSession.player();
        if (menus.screen() == GameMenus.Screen.PLAYING) {
            camera.follow(player.x(), player.y(), dt);
        }
        worldRenderer.render(camera, gameSession, adjoiningRooms, activeMazeRun, activeMazeSection);
        int minimapHeight = activeAssets.showsMinimap() ? worldRenderer.renderMinimap(camera, gameSession, adjoiningRooms) : 0;
        var pacman = gameSession.pacman();
        if (activeMazeSection != null || pacman != null) {
            if (mazePuzzleHud == null) {
                mazePuzzleHud = new MazePuzzleHud(textures);
            }
            if (pacman != null) {
                mazePuzzleHud.renderPacman(pacman);
            } else {
                mazePuzzleHud.render(camera, activeMazeSection, activeMazeRun, adjoiningRooms);
            }
        }
        var memoization = gameSession.memoization();
        if (memoization != null) {
            if (memoizationHud == null) {
                memoizationHud = new MemoizationHud(textures);
            }
            if (openDoor == 0) {
                memoizationHud.renderWorld(
                        camera,
                        memoization,
                        gameSession.nearbyMemoizationDoor(),
                        inventoryHud.statsBounds(Gdx.graphics.getWidth(), Gdx.graphics.getHeight(), gameSession.inventory().slotCount()));
            }
        }
        inventoryHud.render(gameSession.inventory(), player, pacman == null ? player.xp() : pacman.remainingXp());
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
        if (mazeRewardRemaining > 0f) {
            mazePuzzleHud.renderReward(mazeRewardOrbs);
        }
        if (openDoor != 0) {
            memoizationHud.renderScroll(memoization, openDoor, doorDigits, selectedTumbler, incorrectDoorGuess);
        }
        if (menus.screen() == GameMenus.Screen.PAUSED) {
            menuHud.render("Paused", menus.entries(), menus.selected(), true, menuStatus);
        }
        if (frameEvent != null) {
            frameEvent.finishCallback(simulationStart, renderStart, renderEnd, worldRenderer.terrainDrawCalls(), showPerformance);
        }
    }

    /**
     * Opens a nearby scroll or gives its password field exclusive gameplay input for the frame.
     *
     * <p>Rotates one of six digits per input and leaves the scroll open to confirm a successful unlock.
     *
     * <p>Time: O(d) average and worst case when checking d doors, plus terrain queries. Modal input takes O(1) with the fixed key count and buffer.
     * <br>
     * Space: O(1) beyond the door puzzle state.
     */
    private boolean updateDoorInput() {
        boolean interact = Gdx.input.isKeyJustPressed(Input.Keys.E);
        if (openDoor == 0) {
            if (interact) {
                openDoor = gameSession.nearbyMemoizationDoor();
                Arrays.fill(doorDigits, 0);
                selectedTumbler = 0;
                incorrectDoorGuess = false;
            }
            return openDoor != 0;
        }
        if (interact || Gdx.input.isKeyJustPressed(Input.Keys.ESCAPE)) {
            openDoor = 0;
            return true;
        }

        boolean confirm = Gdx.input.isKeyJustPressed(Input.Keys.ENTER) || Gdx.input.isKeyJustPressed(Input.Keys.NUMPAD_ENTER);
        var puzzle = gameSession.memoization();
        if (puzzle.isUnlocked(openDoor)) {
            if (confirm) {
                openDoor = 0;
            }
            return true;
        }

        int selection = (Gdx.input.isKeyJustPressed(Input.Keys.DOWN) ? 1 : 0) - (Gdx.input.isKeyJustPressed(Input.Keys.UP) ? 1 : 0);
        selectedTumbler = Math.floorMod(selectedTumbler + selection, doorDigits.length);
        int turn = (Gdx.input.isKeyJustPressed(Input.Keys.RIGHT) ? 1 : 0) - (Gdx.input.isKeyJustPressed(Input.Keys.LEFT) ? 1 : 0);
        if (Gdx.input.isButtonJustPressed(Input.Buttons.LEFT)) {
            var click = MemoizationHud.tumblerAt(Gdx.input.getX(), Gdx.input.getY(), Gdx.graphics.getWidth(), Gdx.graphics.getHeight());
            if (click != null) {
                selectedTumbler = click.index();
                turn = click.direction();
            }
        }
        if (turn != 0) {
            doorDigits[selectedTumbler] = Math.floorMod(doorDigits[selectedTumbler] + turn, 10);
            incorrectDoorGuess = false;
        }
        if (confirm) {
            int password = 0;
            for (int digit : doorDigits) {
                password = password * 10 + digit;
            }
            incorrectDoorGuess = !puzzle.submit(openDoor, password);
            Arrays.fill(doorDigits, 0);
            selectedTumbler = 0;
        }
        return true;
    }

    /**
     * Routes keyboard and mouse menu input to gameplay, save, and load actions.
     *
     * <p>Pause duration is excluded from the wall-clock teleport fade. Keyboard and mouse use the same visible row count.
     *
     * <p>Time: O(n) average and worst case for hit testing n menu entries, plus the selected action.<br>
     * Space: O(1) average and worst case before the selected action.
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
                int entry =
                        MenuHud.entryAt(Gdx.input.getX(), Gdx.input.getY(), Gdx.graphics.getWidth(), Gdx.graphics.getHeight(), menus.entryCount());
                if (entry >= 0) {
                    menus.select(entry);
                    activate = true;
                }
            }
            if (activate) {
                switch (menus.activate()) {
                    case PLAY -> {
                        openMap(assets.forMap(menus.selectedMapId()), null, null);
                        menus.startPlaying();
                    }
                    case CONTINUE -> continueGame();
                    case SAVE -> saveGame();
                    case NONE -> {}
                }
            }
        }
        if (before != menus.screen()) {
            menuStatus = "";
            switch (menus.screen()) {
                case MAIN -> menus.setSaveAvailable(saveStore.exists());
                case PAUSED -> pausedAt = now;
                case PLAYING -> {
                    if (before == GameMenus.Screen.PAUSED) teleportFade.delay(now - pausedAt);
                }
            }
        }
    }

    /**
     * Saves the paused run once its map transition has finished.
     *
     * <p>Merges live room snapshots with saved rooms that have yet to be visited since loading, and records each maze's reward progress.
     *
     * <p>Time: O(n) average and O(n²) worst case for n saved entries, plus file I/O.<br>
     * Space: O(n) average and worst case for the snapshot.
     */
    private void saveGame() {
        if (teleportFade.isActive()) {
            menuStatus = "Resume and finish the transition before saving.";
            return;
        }
        try {
            var maps = new HashMap<>(pendingMapStates);
            sessions.forEach((id, session) -> maps.put(id, session.saveMap()));
            var mazes = new HashMap<String, MazeState>();
            activeAssets
                    .maps()
                    .forEach((id, definition) -> {
                        if (definition.mazePuzzle() != null) {
                            var run = mazeRuns.get(id);
                            mazes.put(id, new MazeState(definition.mazePuzzle(), run == null ? Progress.NEW : run.snapshot()));
                        }
                    });
            saveStore.write(new SaveGame(gameSession.savePlayer(activeAssets.mapId()), gameSession.inventory().saveState(), maps, mazes));
            menuStatus = "Game saved.";
        } catch (IOException | IllegalArgumentException exception) {
            menuStatus = "Could not save the game.";
            Gdx.app.error("Save Game", menuStatus, exception);
        }
    }

    /**
     * Validates the stored snapshot and enters the restored run if it opens successfully.
     *
     * <p>Time: O(n) average and O(n²) worst case for n save and content entries, plus asset loading and placement.<br>
     * Space: O(n) average and worst case for decoded state, plus the active session and graphics.
     */
    private void continueGame() {
        try {
            var save = saveStore.read();
            openMap(save.resolveAssets(assets), null, save);
            menus.startPlaying();
        } catch (IOException | RuntimeException exception) {
            menuStatus = "Could not load the game. " + exception.getMessage();
            menus.setSaveAvailable(saveStore.exists());
            Gdx.app.error("Continue", "Could not load the game.", exception);
        }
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
     * Advances the simulation and resolves teleports using the current run's catalog.
     *
     * <p>Collects tree maze ground XP and displays one-time speed bonuses at both maze exits.
     *
     * <p>Time: O(1) amortized average and O(d) worst case for reward tracking or a finish with d forks, plus simulation and destination lookup.<br>
     * Space: O(1) for input state, plus simulation, transition resources, and the maze reward history.
     */
    private void updateSimulation(float dt) {
        mazeRewardRemaining = Math.max(0f, mazeRewardRemaining - dt);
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
        var player = gameSession.player();
        float previousX = player.x();
        gameSession.update(dx, dy, Gdx.input.isKeyJustPressed(Input.Keys.SPACE), dt, simulationWorkers);
        var pacman = gameSession.pacman();
        boolean pacmanBonusPending = pacman != null && !pacman.completed();
        var teleport = gameSession.takeTeleport();
        if (pacmanBonusPending && pacman.completed()) {
            mazeRewardOrbs = pacman.timeBonus();
            mazeRewardRemaining = MAZE_REWARD_SECONDS;
        }
        if (activeMazeRun != null) {
            gameSession.collectExperienceOrbs(activeMazeRun.advance(activeMazeSection, previousX, player.x(), player.y(), dt));
            if (teleport == null && activeMazeSection.reachedTarget(player.x(), player.y())) {
                if (!activeMazeRun.solved()) {
                    var puzzle = activeAssets.maps().get(activeAssets.mazeRootId()).mazePuzzle();
                    mazeRewardOrbs = activeMazeRun.complete(puzzle, tuning);
                    gameSession.collectExperienceOrbs(mazeRewardOrbs);
                    mazeRewardRemaining = MAZE_REWARD_SECONDS;
                }
                teleport = activeAssets.mazeCompletionTeleport();
            }
        }
        if (teleport != null) {
            var destination = activeAssets.forMap(teleport.targetMap());
            if (isMazeCrossing(destination)) {
                openMap(destination, teleport, null);
            } else {
                teleportFade.start(teleport, System.nanoTime());
            }
        }
    }

    /**
     * Checks whether the destination is another section of the currently active maze.
     *
     * <p>Time: O(d) average and worst case for comparing maze identifiers of length d, plus selection lookups.<br>
     * Space: O(1) average and worst case apart from the lookups.
     */
    private boolean isMazeCrossing(GameAssets destination) {
        return activeMazeSection != null && destination.mazeSection() != null && destination.mazeRootId().equals(activeAssets.mazeRootId());
    }

    /**
     * Shuts down the simulation pool and releases the application-owned drawing resources.
     *
     * <p>Time: O(n) average and worst case for n cached renders, plus pool and resource cleanup.<br>
     * Space: O(1) average and worst case to traverse the cache.
     */
    @Override
    public void dispose() {
        simulationWorkers.shutdown();
        if (worldRenderer != null && activeMazeSection == null) {
            worldRenderer.dispose();
        }
        mazeRenderers.values().forEach(map -> map.renderer().dispose());
        fadeOverlay.dispose();
        menuHud.dispose();
        inventoryHud.dispose();
        if (mazePuzzleHud != null) {
            mazePuzzleHud.dispose();
        }
        if (memoizationHud != null) {
            memoizationHud.dispose();
        }
        textures.dispose();
        if (debugPopups != null) {
            debugPopups.dispose();
        }
    }
}
