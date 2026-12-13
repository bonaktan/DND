package org.AngelosAura.app.game;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinTask;
import java.util.concurrent.ThreadLocalRandom;
import org.AngelosAura.app.GameTuning;
import org.AngelosAura.app.game.MapTeleport.Tile;
import org.AngelosAura.app.game.Navigation.Search;
import org.AngelosAura.app.game.SaveGame.Drop;
import org.AngelosAura.app.game.SaveGame.MapState;
import org.AngelosAura.app.game.SaveGame.PlayerState;
import org.AngelosAura.app.game.SaveGame.Stack;
import org.AngelosAura.app.game.TileCollisions.Hitbox;
import org.AngelosAura.app.game.TileCollisions.MobCollisions;
import org.AngelosAura.app.game.content.GameAssets;
import org.AngelosAura.app.game.content.GameAssets.PlayerSpawn;
import org.AngelosAura.app.game.content.TreeMaze;
import org.AngelosAura.app.game.mob.Cat;
import org.AngelosAura.app.game.mob.Player;
import org.AngelosAura.app.game.mob.Skeleton;

/**
 * Owns the simulation state for one map.
 *
 * <p>Growable arrays store mobs in registration order and drops in insertion order. Unmodifiable views expose live state, and indexed access lets the
 * simulation divide the mob array into contiguous ranges.
 *
 * <p>Time: O(1) average and worst-case indexed reads. Appends take amortized O(1) or worst-case O(n) when n entries are copied.<br>
 * Space: O(n) for n mobs and drops combined.
 */
public final class GameSession {
    private static final float MAX_SIMULATION_SECONDS = 0.25f;
    private static final String GUARD_SWORD = "guard-sword";
    private static final float SWING_SECONDS = 0.22f;
    private static final float SWING_COOLDOWN = 0.4f;
    private static final float SWING_RANGE = 1.65f;
    private static final float SKELETON_NOTICE_RANGE = 4f;
    private static final float SKELETON_REACH = 0.85f;
    private static final float SKELETON_COOLDOWN = 0.9f;
    private static final float PACMAN_RESPAWN_SECONDS = 5f;
    private static final float AMBUSH_CLOSE_RANGE = 2.5f;
    private static final float AMBUSH_RESUME_RANGE = 4f;
    private static final float ROVER_NOTICE_RANGE = 3.5f;
    private static final float ROVER_LOSE_RANGE = 7f;
    private static final float ROVER_LOSE_SIGHT_SECONDS = 1.25f;
    private static final List<Search> PACMAN_CHASES = List.of(Search.DIJKSTRA, Search.A_STAR, Search.BREADTH_FIRST, Search.GREEDY_BEST_FIRST);
    private static final List<Float> PACMAN_CHASE_LEADS = List.of(0f, 2f, 0f, 4f);

    private final int columns;
    private final int rows;
    private TileCollisions collisions;
    private final Navigation navigation;
    private final Player player;
    private final Inventory inventory;
    private final List<Hitbox> playerHitboxes;
    private MobCollisions playerCollisions;
    private final List<Mob> mobs = new ArrayList<>();
    private final List<Mob> mobView = Collections.unmodifiableList(mobs);
    private final List<DroppedItem> droppedItems = new ArrayList<>();
    private final List<DroppedItem> droppedItemView = Collections.unmodifiableList(droppedItems);
    private boolean independentMobsOnly = true;
    private PlayerSpawn entryPosition;
    private final List<HostileEncounter> hostiles = new ArrayList<>();
    private final List<HostileEncounter> readyHostiles = new ArrayList<>();
    private PacmanRun pacman;
    private PacmanExitTerrain pacmanExitTerrain;
    private MemoizationPuzzle memoization;
    private boolean mazeEncounter;
    private float swordCooldown;
    private boolean attackPending;
    private float facingX = 1f;
    private float facingY;
    private Item swingingSword;
    private float swingX;
    private float swingY;

    /** Creates a centered player on an empty map with default tuning. */
    public GameSession(int columns, int rows) {
        this(columns, rows, new GameTuning());
    }

    /** Creates a centered player on an empty map with the supplied tuning. */
    public GameSession(int columns, int rows, GameTuning tuning) {
        this(
                columns,
                rows,
                tuning,
                Mob.Stats.DEFAULT,
                TileCollisions.EMPTY,
                List.of(),
                List.of(),
                new Inventory(),
                new PlayerSpawn(columns / 2, rows / 2));
    }

    /**
     * Builds the core session and places the player at the entry position or nearest available origin.
     *
     * <p>Time: O(1) placement queries at an open origin and O(n) in the worst case for n map tiles, plus collision setup.<br>
     * Space: O(1) for the entry position, plus session and collision state.
     */
    private GameSession(
            int columns,
            int rows,
            GameTuning tuning,
            Mob.Stats playerStats,
            TileCollisions collisions,
            List<Hitbox> playerHitboxes,
            List<MapTeleport> teleports,
            Inventory inventory,
            PlayerSpawn arrival) {
        this.columns = columns;
        this.rows = rows;
        this.collisions = collisions;
        this.playerHitboxes = playerHitboxes;
        navigation = new Navigation(columns, rows);
        this.inventory = inventory;
        entryPosition = arrival;
        playerCollisions = collisions.forMob(playerHitboxes);
        player = new Player(arrival.x(), arrival.y(), columns, rows, tuning, playerStats, teleports);
        addIndependentMob(player, playerCollisions);
    }

    /** Creates a session with authored assets and no terrain collision geometry. */
    public GameSession(int columns, int rows, GameTuning tuning, GameAssets assets) {
        this(columns, rows, tuning, assets, TileCollisions.EMPTY);
    }

    /**
     * Starts a new inventory and places the player at the configured spawn or the map center.
     *
     * <p>Delegates to collision-aware session initialization with the chosen tile.
     *
     * <p>Time: O(1) average and worst case to select the spawn, plus session initialization.<br>
     * Space: O(1) average and worst case to select the tile, plus session state.
     */
    public GameSession(int columns, int rows, GameTuning tuning, GameAssets assets, TileCollisions collisions) {
        this(new MapGeometry(columns, rows, collisions), tuning, assets, null, null);
    }

    /**
     * Starts a session with an explicit teleport arrival and a fresh or carried inventory.
     *
     * <p>Time: O(1) average and worst case to convert the arrival tile, plus session initialization.<br>
     * Space: O(1) average and worst case for the entry position, plus session state.
     */
    public GameSession(
            int columns,
            int rows,
            GameTuning tuning,
            GameAssets assets,
            TileCollisions collisions,
            Inventory carriedInventory,
            MapTeleport.Tile arrival) {
        this(new MapGeometry(columns, rows, collisions), tuning, assets, carriedInventory, arrival);
    }

    /**
     * Starts the selected map using detached geometry and an optional teleport arrival.
     *
     * <p>Time: O(d log d) average and worst case to generate puzzles for d marked doors, plus ordinary session initialization.<br>
     * Space: O(d) for the door puzzles, plus session state.
     */
    public GameSession(MapGeometry geometry, GameTuning tuning, GameAssets assets, Inventory carriedInventory, MapTeleport.Tile arrival) {
        this(
                geometry.columns(),
                geometry.rows(),
                tuning,
                assets,
                geometry.collisions(),
                carriedInventory,
                arrival == null
                        ? Objects.requireNonNullElse(assets.playerSpawn(), new PlayerSpawn(geometry.columns() / 2, geometry.rows() / 2))
                        : new PlayerSpawn(arrival.x(), arrival.y()));
        if (!geometry.memoizationDoors().isEmpty()) {
            memoization = new MemoizationPuzzle(geometry.memoizationDoors(), ThreadLocalRandom.current().nextLong());
        }
    }

    /**
     * Starts the selected map with a fresh or carried inventory.
     *
     * <p>Places the player, grants starting items when the inventory is fresh, and registers the map's configured mobs. Each patrol starts at its
     * first checkpoint. Other placements search for an open origin if needed.
     *
     * <p>Time: O(p + c^2) average and worst-case patrol setup for p checkpoints and c cats, plus collision queries and index construction. Open spawn
     * searches typically use O(1) queries and take O(n) in the worst case for n map tiles.<br>
     * Space: O(p + c) average and worst case for patrols and cats, plus the other session state and collision indexes.
     */
    private GameSession(
            int columns, int rows, GameTuning tuning, GameAssets assets, TileCollisions collisions, Inventory carriedInventory, PlayerSpawn arrival) {
        this(
                columns,
                rows,
                tuning,
                assets.playerStats(),
                collisions,
                assets.playerHitboxes(),
                assets.teleports(),
                carriedInventory == null ? new Inventory() : carriedInventory,
                arrival);
        String startingItem = assets.startingItem();
        if (carriedInventory == null && startingItem != null) {
            inventory.addItem(new Item(startingItem, assets.items().get(startingItem).droppable()));
        }
        var sword = assets.items().get(GUARD_SWORD);
        if (carriedInventory == null && sword != null && !GUARD_SWORD.equals(startingItem)) {
            inventory.addItem(new Item(GUARD_SWORD, sword.droppable()));
        }
        var rules = assets.pacman();
        if (rules != null) {
            pacman = new PacmanRun(columns, rows, playerCollisions, player.x(), player.y(), rules, assets.teleports().getFirst().tile(), inventory);
            pacmanExitTerrain = new PacmanExitTerrain(collisions, collisions.withSolidTile(pacman.gate()));
            refreshPacmanExit();
            player.observeMovement((x, y, endX, endY) -> pacman.collectAlong(x, y, endX, endY, this.collisions));
            // The entrance blocks the player, but the skeletons must be able to leave their spawn box.
            var skeletonCollisions = collisions.forMob(List.of());
            for (var patrol : assets.catPatrols()) {
                var start = patrol.getFirst();
                addHostile(new Skeleton(patrol), new Tile(start.x(), start.y()), skeletonCollisions, 0f, true);
            }
            for (int index = 0; index < rules.chaserSpawns().size(); index++) {
                var home = rules.chaserSpawns().get(index);
                if (skeletonCollisions.blocks(home.x(), home.y())) {
                    throw new IllegalArgumentException("Pacman chaser spawn is blocked at " + home);
                }
                addHostile(
                        new Skeleton(home.x(), home.y(), PACMAN_CHASES.get(index)), home, skeletonCollisions, PACMAN_CHASE_LEADS.get(index), false);
            }
        } else if (assets.spawnCat()) {
            var catCollisions = collisions.forMob(assets.catHitboxes());
            var patrols = assets.catPatrols();
            if (patrols.isEmpty()) {
                var cat =
                        Cat.spawnNearPlayer(
                                (int) player.x(),
                                (int) player.y(),
                                columns,
                                rows,
                                tuning,
                                assets.catSpawnAreaSize(),
                                assets.catStats(),
                                catCollisions);
                if (cat != null) {
                    addIndependentMob(cat, catCollisions);
                }
            } else {
                for (var patrol : patrols) {
                    addIndependentMob(Cat.spawnPatrolling(patrol, columns, rows, tuning, assets.catStats(), catCollisions), catCollisions);
                }
            }
        }
        mazeEncounter = assets.map() == null;
        var skeletonCollisions = collisions.forMob(List.of());
        for (var spawn : assets.skeletonPositions()) {
            addHostile(new Skeleton(spawn.x(), spawn.y()), spawn, skeletonCollisions);
        }
    }

    /**
     * Applies the center gate to terrain queries and the player’s movement footprint.
     *
     * <p>Switches collision snapshots when the gate changes state. Skeletons keep their ungated routes out of the spawn box.
     *
     * <p>Time: O(1) per unchanged frame, otherwise follows footprint indexing and player placement.<br>
     * Space: O(n) for rebuilt footprint indexes with n terrain rectangles and a bounded number of hitboxes.
     */
    private void refreshPacmanExit() {
        var terrain = pacman.exitUnlocked() ? pacmanExitTerrain.open() : pacmanExitTerrain.blocked();
        if (collisions == terrain) {
            return;
        }
        collisions = terrain;
        playerCollisions = terrain.forMob(playerHitboxes);
        placeMob(player, playerCollisions);
    }

    /** Holds the open and locked terrain snapshots in O(1) references. */
    private record PacmanExitTerrain(TileCollisions open, TileCollisions blocked) {}

    /** Registers an ordinary skeleton, with the same placement and registration costs as other hostiles. */
    private void addHostile(Skeleton mob, Tile home, MobCollisions footprint) {
        addHostile(mob, home, footprint, 0f, false);
    }

    /** Registers a skeleton and its behavior in O(n) time for n live mobs, plus placement. */
    private void addHostile(Skeleton mob, Tile home, MobCollisions footprint, float lead, boolean rover) {
        addIndependentMob(mob, footprint);
        hostiles.add(new HostileEncounter(mob, home, footprint, lead, rover));
    }

    /** Returns the active Pacman objectives, when present, in O(1) time and space. */
    public PacmanRun pacman() {
        return pacman;
    }

    /** Returns the active door puzzles, when present, in O(1) time and space. */
    public MemoizationPuzzle memoization() {
        return memoization;
    }

    /** Finds the door within interaction range in O(d) time for d doors, plus terrain checks, and O(1) space. */
    public int nearbyMemoizationDoor() {
        return memoization == null ? 0 : memoization.nearbyDoor(player.x() + 0.5f, player.y() + 0.5f, collisions);
    }

    /** Identifies pursuers and Pacman's hostile rovers in O(1) average and worst-case time and space. */
    public boolean isHostile(Mob mob) {
        return mob instanceof Skeleton;
    }

    /** Returns the controlled mob for rendering and status display. */
    public Mob player() {
        return player;
    }

    /** Consumes a resolved teleport and awards Pacman's remaining XP and time bonus once in O(1) time and space. */
    public MapTeleport takeTeleport() {
        var teleport = player.takeTeleport();
        if (teleport != null && pacman != null) {
            if (!pacman.exitUnlocked()) {
                return null;
            }
            int bonus = pacman.finish();
            if (bonus > 0) {
                collectExperienceOrbs(pacman.remainingXp() + bonus);
            }
        }
        return teleport;
    }

    /**
     * Uses the teleport arrival tile as the player's entry position.
     *
     * <p>Time: O(1) average and worst case to convert the arrival tile, plus placement.<br>
     * Space: O(1) average and worst case for the position, plus collision scratch.
     */
    public void arriveAt(MapTeleport.Tile tile) {
        arriveAt(new PlayerSpawn(tile.x(), tile.y()));
    }

    /**
     * Places the player at a map entry and records the respawn position.
     *
     * <p>Uses collision-aware placement and clears carried movement and attack state. A blocked arrival searches the grid for the nearest open tile.
     *
     * <p>Time: Typically O(1) collision queries at an open arrival and O(n) worst case for n map tiles.<br>
     * Space: O(1) for placement state, plus collision scratch.
     */
    private void arriveAt(PlayerSpawn position) {
        entryPosition = position;
        placeMob(player, playerCollisions, position.x(), position.y());
        player.resetMovement();
        attackPending = false;
        swordCooldown = 0f;
        swingingSword = null;
    }

    /** Copies the player's facing, health, and earned XP in O(1) average and worst-case time and space. */
    public void carryPlayerStateFrom(GameSession previous) {
        player.carryHealthFrom(previous.player);
        player.carryFacingFrom(previous.player);
        player.setEarnedExperience(previous.player.earnedExperience());
        facingX = previous.facingX;
        facingY = previous.facingY;
    }

    /** Credits the maze's collected orbs at one XP each in O(1) average and worst-case time and space. */
    public void collectExperienceOrbs(int orbs) {
        player.gainExperience(orbs);
    }

    /**
     * Continues the player's movement and current swing in the translated maze section.
     *
     * <p>Time: Typically O(1) collision queries and O(n) worst case for placement on a map of n tiles.<br>
     * Space: O(1) average and worst case for the copied state, plus placement scratch.
     */
    public void continueFrom(GameSession previous, int dx, int dy) {
        placeMob(player, playerCollisions, previous.player.x() + dx, previous.player.y() + dy);
        carryPlayerStateFrom(previous);
        player.carryMovementFrom(previous.player);
        attackPending = previous.attackPending;
        swordCooldown = previous.swordCooldown;
        swingingSword = previous.swingingSword;
        swingX = previous.swingX;
        swingY = previous.swingY;
    }

    /**
     * Reports whether revisits should preserve this section's encounter or dropped items.
     *
     * <p>Time: O(1) with drops or a damaged first enemy, and O(n) average-case upper bound and worst case for n enemies.<br>
     * Space: O(1) average and worst case for the scan.
     */
    public boolean hasPersistentMapState() {
        return pacman != null
                || memoization != null
                || !droppedItems.isEmpty()
                || hostiles.stream().anyMatch(encounter -> encounter.mob.health() < encounter.mob.maxHealth());
    }

    /** Returns the inventory carried by the player. */
    public Inventory inventory() {
        return inventory;
    }

    /** Captures player origins, health, and earned XP in O(1) average and worst-case time and space. */
    public PlayerState savePlayer(String mapId) {
        return new PlayerState(mapId, new PlayerSpawn(player.x(), player.y()), entryPosition, player.health(), player.earnedExperience());
    }

    /**
     * Restores the player after map construction and clears transient movement and attacks.
     *
     * <p>Uses the normal collision-aware placement for both origins in case terrain changed.
     *
     * <p>Time: O(1) typical and O(n) worst-case placement queries for n map tiles.<br>
     * Space: O(1) average and worst case, plus collision scratch space.
     */
    public void restorePlayer(PlayerState state) {
        var respawn = state.respawn();
        var position = state.position();
        if (respawn.x() >= columns || respawn.y() >= rows || position.x() >= columns || position.y() >= rows) {
            throw new IllegalArgumentException("The saved player position is outside " + state.mapId());
        }
        arriveAt(respawn);
        placeMob(player, playerCollisions, position.x(), position.y());
        player.restoreHealth();
        player.takeDamage(Math.max(0, player.maxHealth() - state.health()));
        player.setEarnedExperience(state.earnedXp());
    }

    /**
     * Captures ordered drops, hostile health, and any puzzle progress.
     *
     * <p>The encounter list retains defeated hostiles after the live mob list removes them.
     *
     * <p>Time: O(n + t + d) average and O(n² + t + d²) worst case for n drops and hostiles, t timed maze tiles and d puzzle doors.<br>
     * Space: O(n + t + d) average and worst case for the snapshots.
     */
    public MapState saveMap() {
        var drops = new ArrayList<Drop>(droppedItems.size());
        for (var drop : droppedItems) {
            drops.add(new Drop(new Stack(drop.item().id(), drop.item().qty), new PlayerSpawn(drop.x(), drop.y())));
        }
        var health = new HashMap<Tile, Integer>();
        for (var encounter : hostiles) {
            health.put(encounter.start, encounter.mob.health());
        }
        return new MapState(drops, health, pacman == null ? null : pacman.snapshot(), memoization == null ? null : memoization.snapshot());
    }

    /**
     * Restores saved drops, hostile health, and puzzle progress, including saves from the previous maze layout.
     *
     * <p>Moves obstructed maze drops to open tiles and matches previous skeleton spawn tiles by encounter order.
     *
     * <p>Time: O(s + c) average and worst case for s encounters and c saved cell visits, plus inventory lookups and up to O(d * n) collision queries
     * for d drops on n tiles, and O(p log p) to regenerate p door clues.<br>
     * Space: O(d + s + p) for restored drops, removal bookkeeping, and door state.
     */
    public void restoreMap(MapState state, GameAssets assets) {
        var maze = assets.mazeSection();
        for (var drop : state.drops()) {
            var position = drop.position();
            if (maze != null && collisions.overlaps(position.x(), position.y(), 1f, 1f)) {
                position = nearestOpenPosition(collisions.forMob(List.of()), position.x(), position.y());
            }
            droppedItems.add(new DroppedItem(drop.stack().restore(assets), position.x(), position.y()));
        }
        List<Tile> previousSpawns = maze == null ? List.of() : maze.layout().previousHostilePositions();
        for (int index = 0; index < hostiles.size(); index++) {
            var encounter = hostiles.get(index);
            var savedHealth = state.skeletonHealth().get(encounter.start);
            if (savedHealth == null && index < previousSpawns.size()) {
                savedHealth = state.skeletonHealth().get(previousSpawns.get(index));
            }
            if (savedHealth != null) {
                encounter.mob.takeDamage(Math.max(0, encounter.mob.maxHealth() - savedHealth));
            }
        }
        mobs.removeIf(mob -> isHostile(mob) && mob.health() == 0);
        if (pacman != null && state.pacman() != null) {
            pacman.restore(state.pacman());
            refreshPacmanExit();
        }
        if (memoization != null && state.memoization() != null) {
            memoization = memoization.restore(state.memoization());
        }
    }

    /** Stores the dropped stack and the world position from which the renderer centers its artwork. */
    public record DroppedItem(Item item, float x, float y) {}

    /** Captures the sword, initial direction, and normalized progress of a visible swing. */
    public record SwordSwing(Item sword, float directionX, float directionY, float progress) {}

    /** Returns the active visual swing while its animation is in progress, or {@code null} otherwise. */
    public SwordSwing swordSwing() {
        float elapsed = SWING_COOLDOWN - swordCooldown;
        return swingingSword != null && elapsed < SWING_SECONDS ? new SwordSwing(swingingSword, swingX, swingY, elapsed / SWING_SECONDS) : null;
    }

    /** Returns the live, unmodifiable view of drops in insertion order in O(1) average and worst-case time. */
    public List<DroppedItem> droppedItems() {
        return droppedItemView;
    }

    /** Tries to drop the selected stack using a one-tile footprint. */
    public void dropSelectedItem() {
        dropSelectedItem(1f, 1f);
    }

    /**
     * Drops the selected stack if its artwork fits at the player's position.
     *
     * <p>Checks the centered footprint against terrain before removing the stack and appending its position to the growable drop array.
     *
     * <p>Time: Amortized O(1) append and O(n) worst case for n drops when the array grows, plus the overlap query.<br>
     * Space: O(1) per drop and O(n) temporary capacity when the array grows.
     */
    public void dropSelectedItem(float width, float height) {
        Item item = inventory.selectedItem();
        if (item != null && item.droppable()) {
            float x = player.x() + (1f - width) / 2f;
            float y = player.y() + (1f - height) / 2f;
            if (collisions.overlaps(x, y, width, height)) {
                return;
            }
            inventory.removeSelectedItem();
            droppedItems.add(new DroppedItem(item, player.x(), player.y()));
        }
    }

    /** Returns the live, unmodifiable view of mobs in registration order in O(1) average and worst-case time. */
    public List<Mob> mobs() {
        return mobView;
    }

    /**
     * Registers a mob whose update may depend on other mobs.
     *
     * <p>Appends to the mob array and marks the session for serial simulation to preserve update order.
     *
     * <p>Time: Amortized O(1) append and O(n) worst case if n mobs must be copied, plus placement. <br>
     * Space: O(1) per mob and O(n) temporary capacity when the array grows.
     */
    public void addMob(Mob mob) {
        placeMob(mob, collisions.forMob(List.of()));
        mob.useNavigation(navigation);
        mobs.add(mob);
        independentMobsOnly = false;
    }

    /** Registers a mob whose update touches only its own state and reads stable settings. */
    public void addIndependentMob(Mob mob) {
        addIndependentMob(mob, collisions.forMob(List.of()));
    }

    /**
     * Adds an independently updatable mob with its collision shape.
     *
     * <p>A linear search of the mob array detects duplicate registrations, which would make simultaneous updates unsafe. The search runs while
     * parallel updates are still eligible.
     *
     * <p>Time: O(n) average and worst-case array work for n mobs, plus placement. Appending alone is amortized O(1).<br>
     * Space: O(1) per mob and O(n) temporary capacity when the array grows.
     */
    private void addIndependentMob(Mob mob, MobCollisions mobCollisions) {
        placeMob(mob, mobCollisions);
        independentMobsOnly = independentMobsOnly && !mobs.contains(mob);
        mob.useNavigation(navigation);
        mobs.add(mob);
    }

    /** Checks the mob reference and tries to place it at its current origin. */
    private void placeMob(Mob mob, MobCollisions mobCollisions) {
        Objects.requireNonNull(mob);
        placeMob(mob, mobCollisions, mob.x(), mob.y());
    }

    /**
     * Places a mob at the nearest open origin if its requested origin is blocked.
     *
     * <p>Time: Typically O(1) collision queries when arrivals are open. Worst case O(n) queries for n map tiles.<br>
     * Space: O(1) for the closest candidate, plus collision-query scratch space.
     */
    private void placeMob(Mob mob, MobCollisions mobCollisions, float x, float y) {
        if (mobCollisions.blocks(x, y)) {
            var position = nearestOpenPosition(mobCollisions, x, y);
            x = position.x();
            y = position.y();
        }
        mob.place(mobCollisions, x, y);
    }

    /**
     * Finds the closest integer origin that fits the supplied footprint.
     *
     * <p>Scans the grid in row order and keeps the nearest open tile by squared distance.
     *
     * <p>Time: O(n) average and worst case for n tile queries.<br>
     * Space: O(1) average and worst case for the closest candidate, plus collision-query scratch space.
     */
    private PlayerSpawn nearestOpenPosition(MobCollisions mobCollisions, float x, float y) {
        double nearest = Double.POSITIVE_INFINITY;
        int spawnX = 0;
        int spawnY = 0;
        for (int row = 0; row < rows; row++) {
            for (int column = 0; column < columns; column++) {
                double dx = column - (double) x;
                double dy = row - (double) y;
                double distance = dx * dx + dy * dy;
                if (distance < nearest && !mobCollisions.blocks(column, row)) {
                    nearest = distance;
                    spawnX = column;
                    spawnY = row;
                }
            }
        }
        if (nearest == Double.POSITIVE_INFINITY) {
            throw new IllegalArgumentException("Map has no open tile for the footprint");
        }
        return new PlayerSpawn(spawnX, spawnY);
    }

    /** Runs one serial movement step without requesting an attack. */
    public void update(int dx, int dy, float seconds) {
        update(dx, dy, seconds, null);
    }

    /** Runs one movement step and allows independent mobs to use the supplied workers. */
    public void update(int dx, int dy, float seconds, ForkJoinPool workers) {
        update(dx, dy, false, seconds, workers);
    }

    /**
     * Advances the map simulation for one frame.
     *
     * <p>Latches input, caps elapsed time, and resolves the player's attack before traversing the mob array. Eligible independent mobs run in two
     * ranges, then the hostiles chase or attack after both finish. Pacman uses the unclamped time for scoring and collects pickups along player
     * movement.
     *
     * <p>Time: O(n) average and worst-case visits for n mobs, plus movement and combat work.<br>
     * Space: O(1) orchestration space for the fixed number of tasks.
     */
    public void update(int dx, int dy, boolean attack, float seconds, ForkJoinPool workers) {
        player.setMovementInput(dx, dy);
        if (dx != 0 || dy != 0) {
            float length = (float) Math.hypot(dx, dy);
            facingX = dx / length;
            facingY = dy / length;
        }
        attackPending |= attack;
        if (seconds <= 0f || !Float.isFinite(seconds)) {
            return;
        }
        float elapsed = Math.min(seconds, MAX_SIMULATION_SECONDS);
        if (pacman != null) {
            pacman.advance(seconds);
            pacman.collectAlong(player.x(), player.y(), player.x(), player.y(), collisions);
        }
        swordCooldown = Math.max(0f, swordCooldown - elapsed);
        if (attackPending && swordCooldown == 0f && player.health() > 0) {
            swingSword();
        }
        attackPending = false;
        float startX = player.x();
        float startY = player.y();
        int mobsAtStepStart = mobs.size();
        if (workers == null || mobsAtStepStart <= 2 || !independentMobsOnly) {
            simulateMobs(0, mobsAtStepStart, elapsed);
        } else {
            workers.submit(() -> simulateParallel(elapsed, mobsAtStepStart)).join();
        }
        if (pacman != null) {
            refreshPacmanExit();
        }
        if (player.health() > 0) {
            updateHostiles(elapsed, player.x() - startX, player.y() - startY);
        }
    }

    /**
     * Applies a sword swing to hostiles within unobstructed circular reach.
     *
     * <p>Scans the mob array for targets and compacts defeated entries in one pass while retaining survivor order.
     *
     * <p>Time: O(n) average and worst-case array work for n mobs, plus line-of-sight queries.<br>
     * Space: O(n) worst-case removal bookkeeping, plus collision scratch.
     */
    private void swingSword() {
        Item selected = inventory.selectedItem();
        if (selected == null || !GUARD_SWORD.equals(selected.id())) {
            return;
        }
        swordCooldown = SWING_COOLDOWN;
        swingingSword = selected;
        swingX = facingX;
        swingY = facingY;
        mobs.removeIf(target -> {
            if (isHostile(target) && Math.hypot(target.x() - player.x(), target.y() - player.y()) <= SWING_RANGE && clearMeleePath(target)) {
                target.takeDamage(20);
                return target.health() == 0;
            }
            return false;
        });
    }

    /**
     * Advances living pursuers and gives the nearest ready attacker first priority.
     *
     * <p>Collects eligible attackers in encounter order while taking the minimum squared distance. Ties and the remaining attacks use encounter
     * order. Pacman's skeletons pursue and respawn after defeat. Its rovers switch between patrol and pursuit.
     *
     * <p>Time: O(n) average and worst case for n encounters, plus movement, path queries, and any defeat placements.<br>
     * Space: O(n) for the reusable ready-attacker list at peak occupancy.
     */
    private void updateHostiles(float elapsed, float movementX, float movementY) {
        boolean inRangeOfEncounter = !mazeEncounter || TreeMaze.inEncounterArea(player.x(), player.y());
        float movement = (float) Math.hypot(movementX, movementY);
        readyHostiles.clear();
        HostileEncounter closest = null;
        float closestDistance = Float.POSITIVE_INFINITY;
        for (var encounter : hostiles) {
            var mob = encounter.mob;
            if (mob.health() == 0) {
                if (pacman != null && !encounter.rover) {
                    encounter.respawnRemaining -= elapsed;
                    if (encounter.respawnRemaining <= 0f) {
                        mob.clearChase();
                        placeMob(mob, encounter.footprint, encounter.start.x(), encounter.start.y());
                        mob.restoreHealth();
                        encounter.directPursuit = false;
                        encounter.cooldown = SKELETON_COOLDOWN;
                        encounter.respawnRemaining = PACMAN_RESPAWN_SECONDS;
                        mobs.add(mob);
                    }
                }
                continue;
            }
            encounter.cooldown = Math.max(0f, encounter.cooldown - elapsed);
            if (encounter.rover) {
                updateRover(encounter, elapsed);
            } else if (pacman != null || (inRangeOfEncounter && distanceSquared(mob) <= SKELETON_NOTICE_RANGE * SKELETON_NOTICE_RANGE)) {
                chasePlayer(encounter, elapsed, movementX, movementY, movement);
            } else {
                mob.clearChase();
                continue;
            }
            float distance = distanceSquared(mob);
            if (encounter.cooldown == 0f && distance <= SKELETON_REACH * SKELETON_REACH && clearMeleePath(mob)) {
                readyHostiles.add(encounter);
                if (distance < closestDistance) {
                    closestDistance = distance;
                    closest = encounter;
                }
            }
        }
        if (closest == null || attackWith(closest)) {
            return;
        }
        for (var encounter : readyHostiles) {
            if (encounter != closest && attackWith(encounter)) {
                return;
            }
        }
    }

    /**
     * Chooses direct pursuit or an interception target for a skeleton.
     *
     * <p>Distinct entry and exit radii keep an ambusher in direct pursuit until the player has pulled away. Terrain clips the interception target.
     *
     * <p>Time: O(1) for the mode decision and projection, plus collision queries and pursuit.<br>
     * Space: O(1) for the mode and target, plus route scratch.
     */
    private void chasePlayer(HostileEncounter encounter, float elapsed, float movementX, float movementY, float movement) {
        var skeleton = encounter.mob;
        if (encounter.lead > 0f) {
            float range = encounter.directPursuit ? AMBUSH_RESUME_RANGE : AMBUSH_CLOSE_RANGE;
            boolean direct = distanceSquared(skeleton) <= range * range;
            if (direct != encounter.directPursuit) {
                encounter.directPursuit = direct;
                skeleton.clearChase();
            }
            if (!direct && movement > 0f) {
                float targetX = Math.clamp(player.x() + encounter.lead * movementX / movement, 0f, columns - 1f);
                float targetY = Math.clamp(player.y() + encounter.lead * movementY / movement, 0f, rows - 1f);
                var target = playerCollisions.move(player.x(), player.y(), targetX, targetY, null);
                skeleton.chase(target.x(), target.y(), elapsed, 0f);
                return;
            }
        }
        skeleton.chase(player, elapsed, SKELETON_REACH * 0.8f);
    }

    /**
     * Switches a rover between its patrol and a nearby player.
     *
     * <p>A wider escape radius prevents flickering at the detection boundary, and brief breaks in sight allow a chase around corners.
     *
     * <p>Time: O(1) average and worst case for state checks, plus sight, movement, and any route search.<br>
     * Space: O(1) for encounter state, plus route and collision scratch.
     */
    private void updateRover(HostileEncounter encounter, float elapsed) {
        var rover = encounter.mob;
        float distance = distanceSquared(rover);
        if (encounter.pursuing) {
            encounter.unseenSeconds = clearMeleePath(rover) ? 0f : encounter.unseenSeconds + elapsed;
            encounter.pursuing = distance <= ROVER_LOSE_RANGE * ROVER_LOSE_RANGE && encounter.unseenSeconds < ROVER_LOSE_SIGHT_SECONDS;
        } else if (distance <= ROVER_NOTICE_RANGE * ROVER_NOTICE_RANGE && clearMeleePath(rover)) {
            encounter.pursuing = true;
            encounter.unseenSeconds = 0f;
        }
        if (encounter.pursuing) {
            rover.chase(player, elapsed, SKELETON_REACH * 0.8f);
        } else {
            rover.patrol(elapsed);
        }
    }

    /**
     * Measures squared distance to the player for range comparisons.
     *
     * <p>Time: O(1) average and worst case.<br>
     * Space: O(1) for the coordinate differences.
     */
    private float distanceSquared(Mob mob) {
        float dx = mob.x() - player.x();
        float dy = mob.y() - player.y();
        return dx * dx + dy * dy;
    }

    /**
     * Applies a ready attack and resets the encounter and Pacman keys after a defeat.
     *
     * <p>Time: O(1) average and worst case on a surviving hit. Player defeat visits n skeletons and may scan m maze tiles in O(n + m), plus collision
     * queries and placements.<br>
     * Space: O(1) extra state beyond placement scratch.
     */
    private boolean attackWith(HostileEncounter encounter) {
        encounter.cooldown = SKELETON_COOLDOWN;
        player.takeDamage(15);
        if (player.health() > 0) {
            return false;
        }
        player.restoreHealth();
        arriveAt(entryPosition);
        if (pacman != null) {
            pacman.resetKeys(pacmanExitTerrain.blocked().forMob(playerHitboxes), player.x(), player.y());
            refreshPacmanExit();
        }
        for (var survivor : hostiles) {
            if (survivor.mob.health() > 0) {
                survivor.mob.restoreHealth();
                survivor.mob.resetPatrol();
                survivor.pursuing = false;
                survivor.directPursuit = false;
                survivor.unseenSeconds = 0f;
                placeMob(survivor.mob, survivor.footprint, survivor.start.x(), survivor.start.y());
                survivor.cooldown = SKELETON_COOLDOWN;
            }
        }
        return true;
    }

    /** Stores a hostile's home, terrain footprint, and attack timer in O(1) space. */
    private static final class HostileEncounter {
        private final Skeleton mob;
        private final MapTeleport.Tile start;
        private final MobCollisions footprint;
        private final float lead;
        private final boolean rover;
        private boolean directPursuit;
        private float cooldown;
        private float respawnRemaining = PACMAN_RESPAWN_SECONDS;
        private boolean pursuing;
        private float unseenSeconds;

        /** Initializes an attacker with its home tile and footprint in O(1) time and space. */
        private HostileEncounter(Skeleton mob, Tile start, MobCollisions footprint, float lead, boolean rover) {
            this.mob = mob;
            this.start = start;
            this.footprint = footprint;
            this.lead = lead;
            this.rover = rover;
        }
    }

    /** Tests melee reachability between the centers of the player and target anchor tiles using the terrain point sweep. */
    private boolean clearMeleePath(Mob target) {
        return collisions.clearPath(player.x() + 0.5f, player.y() + 0.5f, target.x() + 0.5f, target.y() + 0.5f);
    }

    /**
     * Simulates independent mob updates concurrently.
     *
     * <p>Splits the array into two contiguous ranges, forks one, and joins it in a finally block so both finish even when the inline range fails.
     *
     * <p>Time: O(n) average and worst-case visits for n mobs across both ranges.<br>
     * Space: O(1) extra tasks for the fixed split.
     */
    private void simulateParallel(float seconds, int mobsAtStepStart) {
        int middle = mobsAtStepStart - mobsAtStepStart / 2;
        var secondHalf = ForkJoinTask.adapt(() -> simulateMobs(middle, mobsAtStepStart, seconds));
        secondHalf.fork();
        try {
            simulateMobs(0, middle, seconds);
        } finally {
            secondHalf.join();
        }
    }

    /**
     * Simulates a captured range of mobs.
     *
     * <p>Traverses the growable array by index so mobs appended during an update first run on the following step.
     *
     * <p>Time: O(n) average and worst-case visits for n entries, plus the mob updates.<br>
     * Space: O(1) traversal state.
     */
    private void simulateMobs(int start, int end, float seconds) {
        for (int index = start; index < end; index++) {
            mobs.get(index).simulateStep(seconds);
        }
    }
}
