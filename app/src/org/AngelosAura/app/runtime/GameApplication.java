package org.AngelosAura.app.runtime;

import static org.AngelosAura.app.GameTuning.Setting.RENDER_FPS;
import static org.AngelosAura.app.GameTuning.Setting.RENDER_VSYNC;

import com.badlogic.gdx.ApplicationAdapter;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.InputAdapter;
import com.badlogic.gdx.InputMultiplexer;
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
import java.util.StringJoiner;
import java.util.concurrent.ForkJoinPool;
import jdk.jfr.EventType;
import org.AngelosAura.app.GameTuning;
import org.AngelosAura.app.game.Economy.Offer;
import org.AngelosAura.app.game.GameSession;
import org.AngelosAura.app.game.Inventory;
import org.AngelosAura.app.game.SaveGame;
import org.AngelosAura.app.game.SaveGame.MapState;
import org.AngelosAura.app.game.SaveGame.MazeState;
import org.AngelosAura.app.game.content.GameAssets;
import org.AngelosAura.app.game.map.MapGeometry;
import org.AngelosAura.app.game.map.MapTeleport;
import org.AngelosAura.app.game.map.MapTeleport.Tile;
import org.AngelosAura.app.game.map.memoization.Calculator;
import org.AngelosAura.app.game.map.memoization.MemoizationPuzzle;
import org.AngelosAura.app.game.map.tree.TreeMaze;
import org.AngelosAura.app.game.map.tree.TreeMazePuzzle.Section;
import org.AngelosAura.app.game.map.tree.TreeMazeRun;
import org.AngelosAura.app.game.map.tree.TreeMazeRun.Progress;
import org.AngelosAura.app.presentation.assets.GameTextures;
import org.AngelosAura.app.presentation.assets.TextureAssets;
import org.AngelosAura.app.presentation.map.MapRenderer;
import org.AngelosAura.app.presentation.ui.InventoryHud;
import org.AngelosAura.app.presentation.ui.MazePuzzleHud;
import org.AngelosAura.app.presentation.ui.MemoizationHud;
import org.AngelosAura.app.presentation.ui.MenuHud;
import org.AngelosAura.app.presentation.ui.UpgradeHud;
import org.AngelosAura.app.presentation.world.MazeSeam;
import org.AngelosAura.app.presentation.world.WorldCamera;
import org.AngelosAura.app.presentation.world.WorldEffects;
import org.AngelosAura.app.presentation.world.WorldRenderer;
import org.AngelosAura.app.presentation.world.WorldRenderer.AdjoiningRoom;

/**
 * Coordinates the game's desktop lifecycle.
 *
 * <p>Connects input, simulation workers, rendering, and diagnostics. Session and renderer caches preserve maps across crossings, and saved maps are
 * applied as their sessions open.
 */
public final class GameApplication extends ApplicationAdapter {
    private static final EventType FRAME_EVENT_TYPE = EventType.getEventType(FrameEvent.class);
    private static final float MAZE_REWARD_SECONDS = 3f;
    private static final int DEBUG_XP_GRANT = 50;
    private static final List<Offer> COMBAT_OFFERS =
            List.of(Offer.STRENGTH, Offer.SPEED, Offer.STRENGTH_POTION, Offer.SPEED_POTION, Offer.HEALTH_POTION);
    private static final List<Offer> PACMAN_OFFERS =
            List.of(Offer.STRENGTH, Offer.SPEED, Offer.ROUTE_GUIDE, Offer.STRENGTH_POTION, Offer.SPEED_POTION, Offer.HEALTH_POTION);
    private static final List<Offer> MEMOIZATION_OFFERS =
            List.of(Offer.STRENGTH, Offer.SPEED, Offer.NOTEBOOK, Offer.CALCULATOR, Offer.STRENGTH_POTION, Offer.SPEED_POTION, Offer.HEALTH_POTION);
    private static final List<Offer> DEBUG_SHOP_OFFERS = List.of(Offer.values());

    private final DesktopWindow desktopWindow;
    private final GameAssets assets;
    private final GameTuning tuning;
    private final Path assetsRoot;
    private final Path saveDirectory = Path.of(System.getProperty("user.home"), ".dnd");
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
    private UpgradeHud upgradeHud;
    private List<Offer> shopOffers = List.of();
    private int notebookDoor;
    private final Calculator calculator = new Calculator();
    private boolean calculatorOpen;
    private float guideRefresh;
    private List<Tile> guideRoute = List.of();
    private final int[] doorDigits = new int[MemoizationPuzzle.MAX_DIGITS];
    private int selectedTumbler;
    private int openDoor;
    private String doveStory;
    private boolean incorrectDoorGuess;
    private int mazeRewardOrbs;
    private float mazeRewardRemaining;
    private WorldCamera camera;
    private DebugPopups debugPopups;
    private ShapeRenderer fadeOverlay;
    private final WorldEffects worldEffects = new WorldEffects();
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
     * Initializes shared renderers and registers the tools' typed input handler.
     *
     * <p>Time: O(n) average and worst case for n map entries, plus asset loading.<br>
     * Space: O(n) average and worst case for map entries, plus rendering resources.
     */
    @Override
    public void create() {
        textures = new GameTextures(assets.items(), assetsRoot);
        inventoryHud = new InventoryHud(assetsRoot.resolve("textures/ui/inventory"), textures);
        menus = new GameMenus(List.copyOf(assets.maps().keySet()));
        menuHud = new MenuHud(assetsRoot.resolve("textures/ui/title/main-menu.ase"));
        fadeOverlay = new ShapeRenderer();
        fadeOverlay.setProjectionMatrix(new Matrix4().setToOrtho2D(0, 0, 1, 1));
        desktopWindow.installFullscreenShortcut();
        Gdx.input.setInputProcessor(
                new InputMultiplexer(
                        Gdx.input.getInputProcessor(),
                        new InputAdapter() {
                            /**
                             * Sends typed characters to the active puzzle tool when the shop is closed.
                             *
                             * <p>Time: O(n) average upper bound and worst case for a notebook entry of n characters.<br>
                             * Space: O(n) average upper bound and worst case for the updated notebook entry.
                             */
                            @Override
                            public boolean keyTyped(char character) {
                                if (!shopOffers.isEmpty()) return true;
                                if (calculatorOpen) {
                                    calculator.edit(character);
                                    return true;
                                }
                                if (notebookDoor == 0) return false;
                                gameSession.memoization().editNote(notebookDoor, character);
                                return true;
                            }
                        }));
        Gdx.graphics.requestRendering();
    }

    /**
     * Opens the requested map and restores or creates its simulation session.
     *
     * <p>Applies saved state before publishing a new run. Within the same maze it translates the player and camera by the same tile offset and shares
     * one timer and reward state across all rooms. A completed puzzle opens the destination shop after the fade.
     *
     * <p>Time: O(n) average and worst case for n cached rooms when starting a run, plus map loading and puzzle setup.<br>
     * Space: O(n) average and worst case for n restored room entries, plus the destination and renderer state.
     */
    private void openMap(GameAssets mapAssets, MapTeleport transition, SaveGame save) {
        boolean startRun = transition == null;
        boolean finishedTree = !startRun && activeMazeSection != null && gameSession.completionBonus() > 0;
        boolean finishedPacman = !startRun && gameSession.pacman() != null && gameSession.completionBonus() > 0;
        boolean finishedMemoization = !startRun && gameSession.memoization() != null && gameSession.memoization().isComplete();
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
                session.enterTreeRoom(new TreeMazeRun.Room(activeMazeRun, mapAssets, tuning));
            }
            adjoiningRooms = neighbors;
            gameSession = session;
            camera = nextCamera;
            openDoor = 0;
            doveStory = null;
            calculator.clear();
            shopOffers = List.of();
            if (finishedTree && session.pacman() != null) {
                shopOffers = PACMAN_OFFERS;
            } else if (finishedPacman && session.memoization() != null) {
                shopOffers = MEMOIZATION_OFFERS;
            } else if (finishedMemoization && session.boss() != null) {
                shopOffers = COMBAT_OFFERS;
            }
            openHeldTool();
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

    /** Prepares the puzzle's terrain variants with shared artwork and reuses them by corridor layout at every crossing. */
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

    /** Prepares graphics and optionally extracts a detached geometry snapshot for a new session. */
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

    /** Couples a prepared renderer with the geometry available to new sessions. */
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
     * <p>Advances the transition or polls input and runs simulation, then follows the player and renders the world, screen effects, map-enabled
     * minimap, HUD, diagnostics, and fade. Shops, calculators, notebooks, door scrolls, and Dove’s story consume gameplay input while visible. Draws
     * the title animation on the main menu and slot pickers and shows Dove’s prompt during exploration. Records phase durations in rolling windows.
     *
     * <p>Time: Depends on the active simulation and render passes, with O(n) drawing for n guide waypoints.<br>
     * Space: O(1) average and worst case beyond simulation, path search, and drawing scratch.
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
        if (menus.screen() == GameMenus.Screen.DEFEATED && !shopOffers.isEmpty()) {
            updateShopInput();
        } else if (openDoor == 0 && doveStory == null && notebookDoor == 0 && !calculatorOpen && shopOffers.isEmpty()) {
            updateMenuInput();
        }
        var screen = menus.screen();
        boolean showTitleArt = screen == GameMenus.Screen.MAIN || screen == GameMenus.Screen.LOAD_SLOTS || screen == GameMenus.Screen.SAVE_SLOTS;
        if (showTitleArt || screen == GameMenus.Screen.DEBUG_MAPS) {
            Gdx.gl.glClearColor(0f, 0f, 0f, 1f);
            Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT);
            menuHud.render(screen.title, menus.entries(), menus.selected(), false, menuStatus, screen.escapeAction, showTitleArt);
            // There is no world frame to report while a standalone menu is visible.
            frameEvent = null;
            return;
        }
        float dt = Gdx.graphics.getDeltaTime();
        long simulationStart = System.nanoTime();
        if (screen != GameMenus.Screen.PLAYING) {
            // Keep the world and its transition unchanged while the menu is open.
        } else if (teleportFade.isActive()) {
            var destination = teleportFade.advance(simulationStart);
            if (destination != null) {
                openMap(activeAssets.forMap(destination.targetMap()), destination, null);
                teleportFade.arrived(System.nanoTime());
            }
        } else if (doveStory != null) {
            if (Gdx.input.isKeyJustPressed(Input.Keys.E) || Gdx.input.isKeyJustPressed(Input.Keys.ESCAPE)) {
                doveStory = null;
            }
        } else if (!updateDebugEconomy()) {
            if (!shopOffers.isEmpty()) {
                updateShopInput();
            } else if (!updateInventorySelection()
                    && !updatePuzzleToolFocus()
                    && !updateCalculatorInput()
                    && !updateNotebookInput()
                    && !updateDoorInput()
                    && !openDoveDialog()) {
                updateGameplayInput();
                updateSimulation(dt);
                screen = menus.screen();
                if (screen == GameMenus.Screen.PLAYING) updateGuide(dt);
            }
        }
        long renderStart = System.nanoTime();

        var player = gameSession.player();
        if (screen == GameMenus.Screen.PLAYING) {
            camera.follow(player.x(), player.y(), dt);
        }
        camera.setDamageShakeAge(gameSession.damageImpactAge(gameSession.damageImpacts().get(player)));
        worldRenderer.render(camera, gameSession, adjoiningRooms, activeMazeRun, activeMazeSection);
        worldRenderer.renderGuide(camera, guideRoute);
        worldEffects.drawScreen(fadeOverlay, player);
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
        inventoryHud.render(gameSession.inventory(), player, pacman == null ? gameSession.availableXp() : pacman.remainingXp());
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
        if (!teleportFade.isActive() && screen == GameMenus.Screen.PLAYING) {
            renderUpgradeHud();
            if (doveStory != null) {
                menuHud.renderDoveDialog(doveStory);
            } else if (openDoor == 0 && notebookDoor == 0 && !calculatorOpen && shopOffers.isEmpty()) {
                int slots = gameSession.inventory().slotCount();
                if (gameSession.nearbyDove() != null) {
                    inventoryHud.renderPrompt("Press E to talk to Dove", slots);
                } else if ("village".equals(activeAssets.mapId()) && activeAssets.doveSpawn() != null) {
                    inventoryHud.renderPrompt("Look around for the dove in yellow", slots);
                }
            }
        }
        if (screen == GameMenus.Screen.DEFEATED && !shopOffers.isEmpty()) {
            renderUpgradeHud();
        } else if (screen != GameMenus.Screen.PLAYING) {
            menuHud.render(screen.title, menus.entries(), menus.selected(), true, menuStatus, screen.escapeAction, false);
        }
        if (frameEvent != null) {
            frameEvent.finishCallback(simulationStart, renderStart, renderEnd, worldRenderer.terrainDrawCalls(), showPerformance);
        }
    }

    /**
     * Grants spendable XP or toggles the shop from any active map, returning whether the shop changed.
     *
     * <p>The shortcuts run before modal input so XP grants also work while the shop is open.
     *
     * <p>Time: O(1) average and worst case.<br>
     * Space: O(1) average and worst case.
     */
    private boolean updateDebugEconomy() {
        if (!Gdx.input.isKeyPressed(Input.Keys.SHIFT_LEFT) && !Gdx.input.isKeyPressed(Input.Keys.SHIFT_RIGHT)) return false;
        if (Gdx.input.isKeyJustPressed(Input.Keys.F5)) {
            gameSession.collectExperienceOrbs(DEBUG_XP_GRANT);
        }
        if (Gdx.input.isKeyJustPressed(Input.Keys.F6)) {
            shopOffers = shopOffers.isEmpty() ? DEBUG_SHOP_OFFERS : List.of();
            return true;
        }
        return false;
    }

    /**
     * Processes purchases and lets the player close the shop using its last row or Escape.
     *
     * <p>Time: O(n) average and worst case for n shop rows.<br>
     * Space: O(1) average and worst case.
     */
    private void updateShopInput() {
        int row = -1;
        for (int index = 0; index <= shopOffers.size(); index++) {
            if (Gdx.input.isKeyJustPressed(Input.Keys.NUM_1 + index)) row = index;
        }
        if (Gdx.input.isButtonJustPressed(Input.Buttons.LEFT)) {
            row = UpgradeHud.shopRowAt(Gdx.input.getX(), Gdx.input.getY(), shopOffers.size());
        }
        if (row == shopOffers.size() || Gdx.input.isKeyJustPressed(Input.Keys.ESCAPE)) {
            shopOffers = List.of();
        } else if (row >= 0) {
            gameSession.buyUpgrade(shopOffers.get(row));
        }
    }

    /** Reports whether the scroll or a tool currently accepts puzzle input in constant time and space. */
    private boolean puzzleWorkspaceOpen() {
        return openDoor != 0 || notebookDoor != 0 || calculatorOpen;
    }

    /** Makes purchased tools available in the workspace and held tools available from the world in constant time and space. */
    private boolean puzzleToolAvailable(Offer tool) {
        return gameSession.isHoldingTool(tool) || (puzzleWorkspaceOpen() && gameSession.economy().owns(tool));
    }

    /**
     * Gives keyboard focus to the clicked tool or to the tool selected by its shortcut.
     *
     * <p>Clicking the scroll clears tool focus and lets the same click reach the tumblers. The calculator shortcut is inactive while writing notes.
     * Time: O(1) average and worst case.<br>
     * Space: O(1) average and worst case.
     */
    private boolean updatePuzzleToolFocus() {
        if (gameSession.memoization() == null) return false;
        boolean paper = puzzleToolAvailable(Offer.NOTEBOOK);
        boolean calcu = puzzleToolAvailable(Offer.CALCULATOR);
        if (paper && Gdx.input.isKeyJustPressed(Input.Keys.TAB)) {
            notebookDoor = notebookDoor == 0 ? Math.max(1, openDoor) : 0;
            calculatorOpen = false;
            return true;
        }
        if (calcu && notebookDoor == 0 && Gdx.input.isKeyJustPressed(Input.Keys.C)) {
            calculatorOpen = !calculatorOpen;
            return true;
        }
        if (!puzzleWorkspaceOpen() || !Gdx.input.isButtonJustPressed(Input.Buttons.LEFT)) return false;
        int x = Gdx.input.getX();
        int y = Gdx.input.getY();
        int width = Gdx.graphics.getWidth();
        int height = Gdx.graphics.getHeight();
        var tool = MemoizationHud.toolAt(x, y, width, height, openDoor != 0, paper, calcu);
        if (tool == Offer.NOTEBOOK) {
            if (notebookDoor == 0) notebookDoor = Math.max(1, openDoor);
            calculatorOpen = false;
            return true;
        }
        if (tool == Offer.CALCULATOR) {
            notebookDoor = 0;
            calculatorOpen = true;
            return true;
        }
        if (openDoor != 0 && MemoizationHud.scrollContains(x, y, width, height, paper || calcu)) {
            notebookDoor = 0;
            calculatorOpen = false;
        }
        return false;
    }

    /**
     * Controls the calculator while preserving any open scroll and its current password entry.
     *
     * <p>Time: O(1) average and worst case with the bounded calculator input.<br>
     * Space: O(1) average and worst case with the same bound.
     */
    private boolean updateCalculatorInput() {
        if (!calculatorOpen) return false;
        if (Gdx.input.isKeyJustPressed(Input.Keys.ESCAPE)) {
            calculatorOpen = false;
        } else if (Gdx.input.isKeyJustPressed(Input.Keys.FORWARD_DEL)) {
            calculator.clear();
        } else if (Gdx.input.isKeyJustPressed(Input.Keys.ENTER) || Gdx.input.isKeyJustPressed(Input.Keys.NUMPAD_ENTER)) {
            calculator.evaluate();
        }
        return true;
    }

    /**
     * Processes notebook controls while the paper has keyboard focus.
     *
     * <p>Time: O(1) average and worst case for indexed door selection.<br>
     * Space: O(1) average and worst case.
     */
    private boolean updateNotebookInput() {
        if (notebookDoor == 0) return false;
        var puzzle = gameSession.memoization();
        if (Gdx.input.isKeyJustPressed(Input.Keys.ESCAPE)) {
            notebookDoor = 0;
        } else {
            int direction = (Gdx.input.isKeyJustPressed(Input.Keys.DOWN) ? 1 : 0) - (Gdx.input.isKeyJustPressed(Input.Keys.UP) ? 1 : 0);
            notebookDoor = Math.clamp(notebookDoor + direction, 1, puzzle.doors().size());
        }
        return true;
    }

    /**
     * Refreshes the held Route Guide after the player and enemies move.
     *
     * <p>Throttles path searches to five per second while the tool is visible. Time: O(n² + n m + h) average upper bound and worst case on refresh
     * for n tiles, m living enemies, and h encounters, plus collision queries.<br>
     * Space: O(n + m) average upper bound and worst case for the route and search.
     */
    private void updateGuide(float seconds) {
        if (gameSession.pacman() == null || !gameSession.isHoldingTool(Offer.ROUTE_GUIDE) || teleportFade.isActive()) return;
        guideRefresh -= seconds;
        if (guideRefresh <= 0f) {
            guideRoute = gameSession.pacmanGuideRoute();
            guideRefresh = 0.2f;
        }
    }

    /**
     * Draws the shop, the Memoization workspace, or inventory shortcuts and effect timers.
     *
     * <p>Time: O(n) average and worst case for n displayed characters.<br>
     * Space: O(n) average and worst case for glyph layout and fixed drawing resources.
     */
    private void renderUpgradeHud() {
        var economy = gameSession.economy();
        var puzzle = gameSession.memoization();
        if (shopOffers.isEmpty() && puzzle != null && puzzleWorkspaceOpen()) {
            memoizationHud.renderWorkspace(
                    puzzle,
                    openDoor,
                    doorDigits,
                    selectedTumbler,
                    incorrectDoorGuess,
                    puzzleToolAvailable(Offer.NOTEBOOK),
                    notebookDoor,
                    puzzleToolAvailable(Offer.CALCULATOR) ? calculator : null,
                    calculatorOpen);
            return;
        }
        boolean notebookHeld = puzzle != null && gameSession.isHoldingTool(Offer.NOTEBOOK);
        boolean calculatorHeld = puzzle != null && gameSession.isHoldingTool(Offer.CALCULATOR);
        var potion = gameSession.selectedPotion();
        var player = gameSession.player();
        float strengthSeconds = player.strengthPotionSeconds();
        float speedSeconds = player.speedPotionSeconds();
        boolean necklaceHeld = gameSession.bossFightActive() && gameSession.holdingNecklace();
        float defenseSeconds = gameSession.necklaceDefenseSeconds();
        float cooldownSeconds = gameSession.bossFightActive() ? gameSession.necklaceCooldownSeconds() : 0f;
        if (shopOffers.isEmpty()
                && !notebookHeld
                && !calculatorHeld
                && potion == null
                && strengthSeconds == 0f
                && speedSeconds == 0f
                && !necklaceHeld
                && defenseSeconds == 0f
                && cooldownSeconds == 0f) return;
        if (upgradeHud == null) upgradeHud = new UpgradeHud();
        if (!shopOffers.isEmpty()) {
            String exitLabel = menus.screen() == GameMenus.Screen.DEFEATED ? "Back" : "Continue";
            upgradeHud.renderShop(shopOffers, economy, gameSession.availableXp(), gameSession.inventory(), exitLabel);
        } else {
            var status = new StringJoiner("    ");
            if (notebookHeld) status.add("Tab  Pen and Paper");
            if (calculatorHeld) status.add("C  Calculator");
            if (potion == Offer.HEALTH_POTION && player.health() == player.maxHealth()) {
                status.add("HP full");
            } else if (potion != null) {
                status.add("F  Drink " + potion.label);
            }
            if (strengthSeconds > 0f) status.add("Strength " + (int) Math.ceil(strengthSeconds) + "s");
            if (speedSeconds > 0f) status.add("Speed " + (int) Math.ceil(speedSeconds) + "s");
            if (defenseSeconds > 0f) {
                status.add("Necklace defense " + (int) Math.ceil(defenseSeconds) + "s");
            } else if (cooldownSeconds > 0f) {
                status.add("Necklace ready in " + (int) Math.ceil(cooldownSeconds) + "s");
            } else if (necklaceHeld) {
                status.add("F  Activate Necklace");
            }
            upgradeHud.renderShortcut(status.toString());
        }
    }

    /**
     * Opens Dove’s story when E is pressed within conversation range.
     *
     * <p>Time and space: O(1) average and worst case, plus the terrain query.
     */
    private boolean openDoveDialog() {
        if (!Gdx.input.isKeyJustPressed(Input.Keys.E)) return false;
        var dove = gameSession.nearbyDove();
        if (dove == null) return false;
        doveStory = dove.story();
        return true;
    }

    /**
     * Opens a nearby scroll or gives its password field exclusive gameplay input for the frame.
     *
     * <p>Rotates one of six digits per input and starts the completion fade when the final password is accepted.
     *
     * <p>Time: O(1) average and worst case for fixed tumblers and indexed doors, plus the nearby-door lookup when opening.<br>
     * Space: O(1) average and worst case.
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
            var click =
                    MemoizationHud.tumblerAt(
                            Gdx.input.getX(),
                            Gdx.input.getY(),
                            Gdx.graphics.getWidth(),
                            Gdx.graphics.getHeight(),
                            puzzleToolAvailable(Offer.NOTEBOOK) || puzzleToolAvailable(Offer.CALCULATOR));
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
            if (!incorrectDoorGuess && openDoor == puzzle.finalDoorNumber()) {
                var exit = gameSession.takeTeleport();
                if (exit != null) {
                    openDoor = 0;
                    teleportFade.start(exit, System.nanoTime());
                }
            }
        }
        return true;
    }

    /**
     * Routes keyboard and mouse menu input to gameplay, save, and load actions.
     *
     * <p>Shift+F7 toggles the title screen’s debug map picker. Time spent in the pause menu and its slot picker is excluded from the teleport fade.
     *
     * <p>Time: O(1) average and O(n) worst case for hit testing n menu rows, plus any requested save, load, or map setup.<br>
     * Space: O(1) average and worst case beyond the requested operation.
     */
    private void updateMenuInput() {
        var before = menus.screen();
        var action = GameMenus.Action.NONE;
        long now = System.nanoTime();
        if (Gdx.input.isKeyJustPressed(Input.Keys.F7)
                && (Gdx.input.isKeyPressed(Input.Keys.SHIFT_LEFT) || Gdx.input.isKeyPressed(Input.Keys.SHIFT_RIGHT))) {
            menus.toggleDebugMaps();
        } else if (Gdx.input.isKeyJustPressed(Input.Keys.ESCAPE)) {
            menus.escape();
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
            if (activate) action = menus.activate();
        }
        if (before != menus.screen()) {
            menuStatus = "";
            switch (menus.screen()) {
                case LOAD_SLOTS, SAVE_SLOTS -> refreshSaveSlots();
                case PAUSED -> {
                    if (before == GameMenus.Screen.PLAYING) pausedAt = now;
                }
                case PLAYING -> teleportFade.delay(now - pausedAt);
                case MAIN, DEBUG_MAPS, DEFEATED, VICTORY -> {}
            }
        }
        switch (action) {
            case PLAY, DEBUG_PLAY -> {
                openMap(action == GameMenus.Action.PLAY ? assets : assets.forMap(menus.debugMapId()), null, null);
                menus.startPlaying();
            }
            case LOAD -> loadGame(menus.selectedSlot());
            case SAVE -> saveGame(menus.selectedSlot());
            case SHOP ->
                    shopOffers =
                            gameSession.pacman() != null ? PACMAN_OFFERS : gameSession.memoization() != null ? MEMOIZATION_OFFERS : COMBAT_OFFERS;
            case NONE -> {}
        }
    }

    /** Refreshes the five slot labels from their files using constant time and space apart from filesystem operations. */
    private void refreshSaveSlots() {
        for (int slot = 1; slot <= SaveStore.SLOT_COUNT; slot++) {
            menus.setSlotOccupied(slot, SaveStore.forSlot(saveDirectory, slot).exists());
        }
    }

    /**
     * Saves the paused run to the selected slot once its map transition has finished.
     *
     * <p>Merges live room snapshots with saved rooms that have yet to be visited since loading, and records each maze's reward progress.
     *
     * <p>Time: O(n) average and O(n²) worst case for n snapshot entries and map definitions, plus file serialization.<br>
     * Space: O(n) average and worst case for the merged snapshot, plus serialization scratch.
     */
    private void saveGame(int slot) {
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
            SaveStore.forSlot(saveDirectory, slot)
                    .write(new SaveGame(gameSession.savePlayer(activeAssets.mapId()), gameSession.inventory().saveState(), maps, mazes));
            menus.closeSlotPicker();
            menuStatus = "Game saved to Slot " + slot + ".";
        } catch (IOException | IllegalArgumentException exception) {
            menuStatus = "Could not save the game.";
            Gdx.app.error("Save Game", menuStatus, exception);
        }
    }

    /**
     * Validates the selected slot and enters the restored run if it opens successfully.
     *
     * <p>Time: O(n) average and O(n²) worst case for n save bytes, plus content validation and map setup.<br>
     * Space: O(n) average and worst case for the decoded save, plus map state.
     */
    private void loadGame(int slot) {
        try {
            var save = SaveStore.forSlot(saveDirectory, slot).read();
            openMap(save.resolveAssets(assets), null, save);
            menus.startPlaying();
            menuStatus = "";
        } catch (IOException | RuntimeException exception) {
            menuStatus = "Could not load Slot " + slot + ". " + exception.getMessage();
            refreshSaveSlots();
            Gdx.app.error("Load Game", menuStatus, exception);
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
     * Handles necklace activation, potion use, item drops, and live tuning before simulation.
     *
     * <p>Uses the selected drop artwork's world footprint for terrain checks and applies tuning controls when their panel is open.
     *
     * <p>Time: O(s) average and O(n + s) worst case for n drops and s inventory slots, plus terrain checks.<br>
     * Space: O(1) average and O(n) worst case when the drop array grows, plus terrain scratch.
     */
    private void updateGameplayInput() {
        updateDebugShortcuts();
        if (Gdx.input.isKeyJustPressed(Input.Keys.F)) {
            if (!gameSession.activateSelectedNecklace()) gameSession.drinkSelectedPotion();
        } else if (Gdx.input.isKeyJustPressed(Input.Keys.Q)) {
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
     * Selects an inventory slot and consumes toolbar clicks before they reach the underlying panel.
     *
     * <p>Number keys enter text when a tool is open, so a toolbar click is used to switch straight to another item.
     *
     * <p>Time: O(n) average upper bound and worst case for n slots.<br>
     * Space: O(1) average and worst case.
     */
    private boolean updateInventorySelection() {
        var inventory = gameSession.inventory();
        if (Gdx.input.isButtonJustPressed(Input.Buttons.LEFT)) {
            int slot =
                    InventoryHud.slotAt(Gdx.input.getX(), Gdx.input.getY(), Gdx.graphics.getWidth(), Gdx.graphics.getHeight(), inventory.slotCount());
            if (slot != 0) {
                inventory.selectItem(slot);
                openHeldTool();
                return true;
            }
        }
        if (calculatorOpen || notebookDoor != 0) return false;
        for (int slot = 1; slot <= inventory.slotCount(); slot++) {
            if (Gdx.input.isKeyJustPressed(Input.Keys.NUM_1 + slot - 1)) {
                inventory.selectItem(slot);
                openHeldTool();
                break;
            }
        }
        return false;
    }

    /** Opens the selected tool for the current puzzle and resets the previous guide route in constant time and space. */
    private void openHeldTool() {
        boolean inMemoization = gameSession.memoization() != null;
        notebookDoor = inMemoization && gameSession.isHoldingTool(Offer.NOTEBOOK) ? Math.max(1, openDoor) : 0;
        calculatorOpen = inMemoization && gameSession.isHoldingTool(Offer.CALCULATOR);
        guideRefresh = 0f;
        guideRoute = List.of();
    }

    /** Toggles the debug panels on Shift-modified function keys. */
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
     * Advances the simulation and handles same-map warps and map transitions.
     *
     * <p>Shows the defeat or victory screen when an encounter ends, otherwise refreshes the guide after Pacman edge travel and displays one-time
     * speed bonuses at maze exits.
     *
     * <p>Time: O(1) average and worst case beyond simulation, map lookup, and map setup.<br>
     * Space: O(1) average and worst case beyond simulation or map setup.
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
        gameSession.update(dx, dy, Gdx.input.isKeyJustPressed(Input.Keys.SPACE), dt, simulationWorkers);
        if (gameSession.takeDefeatNotice()) {
            pausedAt = System.nanoTime();
            menuStatus = "Continue from your last entry point.";
            guideRefresh = 0f;
            guideRoute = List.of();
            var player = gameSession.player();
            camera.snapTo(player.x(), player.y());
            menus.showDefeat();
            return;
        }
        var boss = gameSession.boss();
        if (boss != null && boss.health() == 0) {
            menuStatus = "";
            menus.showVictory();
            return;
        }
        if (gameSession.warpedAtEdge()) {
            guideRefresh = 0f;
        }
        var teleport = gameSession.takeTeleport();
        if (gameSession.completionBonus() > 0) {
            mazeRewardOrbs = gameSession.completionBonus();
            mazeRewardRemaining = MAZE_REWARD_SECONDS;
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

    /** Checks whether the destination is another section of the currently active maze. */
    private boolean isMazeCrossing(GameAssets destination) {
        return activeMazeSection != null && destination.mazeSection() != null && destination.mazeRootId().equals(activeAssets.mazeRootId());
    }

    /** Shuts down the simulation pool and releases the application-owned drawing resources. */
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
        if (upgradeHud != null) {
            upgradeHud.dispose();
        }
        textures.dispose();
        if (debugPopups != null) {
            debugPopups.dispose();
        }
    }
}
