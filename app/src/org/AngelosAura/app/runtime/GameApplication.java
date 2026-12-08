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
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ForkJoinPool;
import jdk.jfr.EventType;
import org.AngelosAura.app.GameTuning;
import org.AngelosAura.app.game.GameSession;
import org.AngelosAura.app.game.MapTeleport;
import org.AngelosAura.app.game.content.GameAssets;
import org.AngelosAura.app.presentation.assets.ItemTextures;
import org.AngelosAura.app.presentation.ui.InventoryHud;
import org.AngelosAura.app.presentation.world.WorldCamera;
import org.AngelosAura.app.presentation.world.WorldRenderer;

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
    private final TeleportFade teleportFade = new TeleportFade();
    private WorldRenderer worldRenderer;
    private InventoryHud inventoryHud;
    private ItemTextures itemTextures;
    private GameSession gameSession;
    private WorldCamera camera;
    private DebugPopups debugPopups;
    private ShapeRenderer fadeOverlay;
    private FrameEvent frameEvent;
    private boolean showPerformance;
    private boolean showEnvironment;
    private boolean showTuning;
    private int selectedTuningIndex;

    public GameApplication(
            DesktopWindow desktopWindow, GameAssets assets, GameTuning tuning, Path assetsRoot) {
        this.desktopWindow = desktopWindow;
        this.assets = assets;
        this.tuning = tuning;
        this.assetsRoot = assetsRoot;
    }

    @Override
    public void create() {
        itemTextures = new ItemTextures(assets.items());
        inventoryHud = new InventoryHud(assetsRoot.resolve("textures"), itemTextures);
        openMap(assets, null);
        fadeOverlay = new ShapeRenderer();
        fadeOverlay.setProjectionMatrix(new Matrix4().setToOrtho2D(0, 0, 1, 1));
        desktopWindow.installFullscreenShortcut();
        Gdx.graphics.requestRendering();
    }

    private void openMap(GameAssets mapAssets, MapTeleport.Tile arrival) {
        var renderer =
                new WorldRenderer(
                        mapAssets.map(),
                        mapAssets.mobTextures(),
                        mapAssets.mobAnimations(),
                        itemTextures);
        try {
            int columns = renderer.columns();
            int rows = renderer.rows();
            var session = sessions.get(mapAssets.mapId());
            if (session != null) {
                session.arriveAt(arrival);
            } else if (arrival == null) {
                session = new GameSession(columns, rows, tuning, mapAssets, renderer.collisions());
            } else {
                session =
                        new GameSession(
                                columns,
                                rows,
                                tuning,
                                mapAssets,
                                renderer.collisions(),
                                gameSession.inventory(),
                                arrival);
            }

            if (gameSession != null) {
                session.carryPlayerHealthFrom(gameSession);
            }
            tuning.setAuthoredValues(mapAssets.tuning());
            var player = session.player();
            var nextCamera = new WorldCamera(player.x(), player.y(), columns, rows, tuning);
            nextCamera.resize(Gdx.graphics.getWidth(), Gdx.graphics.getHeight());
            sessions.put(mapAssets.mapId(), session);
            gameSession = session;
            camera = nextCamera;
        } catch (RuntimeException exception) {
            renderer.dispose();
            throw exception;
        }
        var previous = worldRenderer;
        worldRenderer = renderer;
        if (previous != null) {
            previous.dispose();
        }
    }

    @Override
    public void resize(int width, int height) {
        camera.resize(width, height);
    }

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
        float dt = Gdx.graphics.getDeltaTime();
        long simulationStart = System.nanoTime();
        if (teleportFade.isActive()) {
            var destination = teleportFade.advance(simulationStart);
            if (destination != null) {
                openMap(assets.forMap(destination.targetMap()), destination.arrival());
                teleportFade.arrived(System.nanoTime());
            }
        } else {
            updateGameplayInput();
            updateSimulation(dt);
        }
        long renderStart = System.nanoTime();

        var player = gameSession.player();
        camera.follow(player.x(), player.y(), dt);
        worldRenderer.render(
                camera,
                gameSession.mobs(),
                gameSession.droppedItems(),
                player,
                gameSession.swordSwing());
        inventoryHud.render(gameSession.inventory(), player);
        long renderEnd = System.nanoTime();
        frameIntervals.record(simulationStart, Math.round(dt * 1_000_000_000d));
        simulationTimes.record(renderStart, renderStart - simulationStart);
        renderTimes.record(renderEnd, renderEnd - renderStart);

        if (showPerformance || showEnvironment || showTuning) {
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
                debugPopups.renderEnvironment(
                        player.x(),
                        player.y(),
                        camera,
                        worldRenderer.columns(),
                        worldRenderer.rows(),
                        showPerformance);
            }
            if (showTuning) {
                debugPopups.renderTuning(
                        tuning, selectedTuningIndex, showPerformance, showEnvironment);
            }
        }
        if (teleportFade.opacity() > 0f) {
            renderTeleportFade();
        }
        if (frameEvent != null) {
            frameEvent.finishCallback(
                    simulationStart,
                    renderStart,
                    renderEnd,
                    worldRenderer.terrainDrawCalls(),
                    showPerformance);
        }
    }

    private void renderTeleportFade() {
        Gdx.gl.glEnable(GL20.GL_BLEND);
        Gdx.gl.glBlendFunc(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA);
        fadeOverlay.begin(ShapeRenderer.ShapeType.Filled);
        fadeOverlay.setColor(0f, 0f, 0f, teleportFade.opacity());
        fadeOverlay.rect(0, 0, 1, 1);
        fadeOverlay.end();
        Gdx.gl.glDisable(GL20.GL_BLEND);
    }

    private void updateGameplayInput() {
        updateDebugShortcuts();
        updateInventorySelection();
        if (Gdx.input.isKeyJustPressed(Input.Keys.Q)) {
            var item = gameSession.inventory().selectedItem();
            if (item != null && item.droppable()) {
                var texture = itemTextures.dropped(item);
                float tileSize = worldRenderer.tileSize();
                gameSession.dropSelectedItem(
                        texture.getWidth() / tileSize, texture.getHeight() / tileSize);
            }
        }
        if (showTuning) {
            updateTuningControls();
        }
    }

    private void updateInventorySelection() {
        var inventory = gameSession.inventory();
        for (int slot = 1; slot <= inventory.slotCount(); slot++) {
            if (Gdx.input.isKeyJustPressed(Input.Keys.NUM_1 + slot - 1)) {
                inventory.selectItem(slot);
            }
        }
    }

    private void updateDebugShortcuts() {
        if (Gdx.input.isKeyPressed(Input.Keys.SHIFT_LEFT)
                || Gdx.input.isKeyPressed(Input.Keys.SHIFT_RIGHT)) {
            if (Gdx.input.isKeyJustPressed(Input.Keys.F1)) {
                showPerformance = !showPerformance;
            }
            if (Gdx.input.isKeyJustPressed(Input.Keys.F2)) {
                showEnvironment = !showEnvironment;
            }
            if (Gdx.input.isKeyJustPressed(Input.Keys.F3)) {
                showTuning = !showTuning;
            }
        }
    }

    private void updateTuningControls() {
        int selectionDelta =
                (Gdx.input.isKeyJustPressed(Input.Keys.PAGE_DOWN) ? 1 : 0)
                        - (Gdx.input.isKeyJustPressed(Input.Keys.PAGE_UP) ? 1 : 0);
        selectedTuningIndex =
                Math.floorMod(selectedTuningIndex + selectionDelta, GameTuning.SETTINGS.size());
        var setting = GameTuning.SETTINGS.get(selectedTuningIndex);
        int previousValue = tuning.get(setting);

        int adjustment =
                (Gdx.input.isKeyJustPressed(Input.Keys.EQUALS) ? 1 : 0)
                        - (Gdx.input.isKeyJustPressed(Input.Keys.MINUS) ? 1 : 0);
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
        gameSession.update(
                dx, dy, Gdx.input.isKeyJustPressed(Input.Keys.SPACE), dt, simulationWorkers);
        var teleport = gameSession.takeTeleport();
        if (teleport != null) {
            teleportFade.start(teleport, System.nanoTime());
        }
    }

    @Override
    public void dispose() {
        simulationWorkers.shutdown();
        worldRenderer.dispose();
        fadeOverlay.dispose();
        inventoryHud.dispose();
        itemTextures.dispose();
        if (debugPopups != null) {
            debugPopups.dispose();
        }
    }
}
