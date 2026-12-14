package org.AngelosAura.app.game;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinTask;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;
import org.AngelosAura.app.GameTuning;
import org.AngelosAura.app.game.DoveBoss.SummonedSkeleton;
import org.AngelosAura.app.game.SaveGame.BossState;
import org.AngelosAura.app.game.SaveGame.Drop;
import org.AngelosAura.app.game.SaveGame.MapState;
import org.AngelosAura.app.game.SaveGame.PlayerState;
import org.AngelosAura.app.game.SaveGame.Stack;
import org.AngelosAura.app.game.SaveGame.SummonState;
import org.AngelosAura.app.game.content.GameAssets;
import org.AngelosAura.app.game.content.GameAssets.PlayerSpawn;
import org.AngelosAura.app.game.map.MapGeometry;
import org.AngelosAura.app.game.map.MapTeleport;
import org.AngelosAura.app.game.map.MapTeleport.Tile;
import org.AngelosAura.app.game.map.TileCollisions;
import org.AngelosAura.app.game.map.TileCollisions.Hitbox;
import org.AngelosAura.app.game.map.TileCollisions.MobCollisions;
import org.AngelosAura.app.game.map.memoization.MemoizationPuzzle;
import org.AngelosAura.app.game.map.pacman.PacmanRun;
import org.AngelosAura.app.game.map.tree.TreeMaze;
import org.AngelosAura.app.game.map.tree.TreeMazeRun.Room;
import org.AngelosAura.app.game.mob.Chicken;
import org.AngelosAura.app.game.mob.Dove;
import org.AngelosAura.app.game.mob.Player;
import org.AngelosAura.app.game.mob.Skeleton;

/**
 * Owns the simulation state for one map.
 *
 * <p>Growable arrays store mobs in registration order and drops in insertion order. Unmodifiable views expose live state, and indexed access lets the
 * simulation divide the mob array into contiguous ranges.
 */
public final class GameSession {
    public static final float DAMAGE_EFFECT_SECONDS = 0.32f;
    private static final float MAX_SIMULATION_SECONDS = 0.25f;
    private static final String GUARD_SWORD = "guard-sword";
    private static final String NECKLACE = "necklace";
    private static final float NECKLACE_DEFENSE_SECONDS = 15f;
    private static final float NECKLACE_COOLDOWN_SECONDS = 60f;
    private static final int NECKLACE_SWORD_BONUS = 5;
    private static final float SWING_SECONDS = 0.22f;
    private static final float SWING_COOLDOWN = 0.4f;
    private static final float SWING_RANGE = 1.65f;
    private static final float SKELETON_COOLDOWN = 0.9f;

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
    private final Map<Mob, DamageImpact> damageImpacts = new ConcurrentHashMap<>();
    private final Map<Mob, DamageImpact> damageImpactView = Collections.unmodifiableMap(damageImpacts);
    private final Consumer<Mob> onDamage = this::recordDamageImpact;
    private double simulationTime;
    private final List<DroppedItem> droppedItems = new ArrayList<>();
    private final List<DroppedItem> droppedItemView = Collections.unmodifiableList(droppedItems);
    private boolean independentMobsOnly = true;
    private PlayerSpawn entryPosition;
    private final List<HostileEncounter> hostiles = new ArrayList<>();
    private final List<HostileEncounter> readyHostiles = new ArrayList<>();
    private Dove dove;
    private DoveBoss boss;
    private MobCollisions summonCollisions;
    private PacmanRun pacman;
    private MemoizationPuzzle memoization;
    private MapTeleport memoizationExit;
    private boolean mazeEncounter;
    private Room treeRoom;
    private int completionBonus;
    private float swordCooldown;
    private float necklaceDefenseSeconds;
    private float necklaceCooldownSeconds;
    private boolean defeatPending;
    private boolean warpedAtEdge;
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
        registerMob(player, playerCollisions, true);
    }

    /** Creates a session with authored assets and no terrain collision geometry. */
    public GameSession(int columns, int rows, GameTuning tuning, GameAssets assets) {
        this(columns, rows, tuning, assets, TileCollisions.EMPTY);
    }

    /**
     * Starts a new inventory and places the player at the configured spawn or the map center.
     *
     * <p>Delegates to collision-aware session initialization with the chosen tile.
     */
    public GameSession(int columns, int rows, GameTuning tuning, GameAssets assets, TileCollisions collisions) {
        this(new MapGeometry(columns, rows, collisions), tuning, assets, null, null);
    }

    /** Starts a session with an explicit teleport arrival and a fresh or carried inventory. */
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
     * <p>Time: O(d log d) for d marked doors and up to O(k² n log n) per Pacman rover for k checkpoints and n map tiles, plus collision queries and
     * ordinary session initialization. These are average upper bounds and worst cases.<br>
     * Space: O(d) for the door puzzles and O(k + n) per rover during patrol planning, plus session state.
     */
    public GameSession(MapGeometry geometry, GameTuning tuning, GameAssets assets, Inventory carriedInventory, MapTeleport.Tile arrival) {
        this(
                geometry.columns(),
                geometry.rows(),
                tuning,
                assets.playerStats(),
                geometry.collisions(),
                assets.playerHitboxes(),
                assets.teleports(),
                carriedInventory == null ? new Inventory() : carriedInventory,
                arrival == null
                        ? Objects.requireNonNullElse(assets.playerSpawn(), new PlayerSpawn(geometry.columns() / 2, geometry.rows() / 2))
                        : new PlayerSpawn(arrival.x(), arrival.y()));
        if (!geometry.memoizationDoors().isEmpty()) {
            memoization = new MemoizationPuzzle(geometry.memoizationDoors(), ThreadLocalRandom.current().nextLong());
            memoizationExit = assets.completionTeleport();
        }
        String startingItem = assets.startingItem();
        if (carriedInventory == null && startingItem != null) {
            inventory.addItem(new Item(startingItem, assets.items().get(startingItem).droppable()));
        }
        var sword = assets.items().get(GUARD_SWORD);
        if (carriedInventory == null && sword != null && !GUARD_SWORD.equals(startingItem)) {
            inventory.addItem(new Item(GUARD_SWORD, sword.droppable()));
        }
        var skeletonCollisions = collisions.forMob(List.of());
        var rules = assets.pacman();
        if (rules != null) {
            pacman = new PacmanRun(geometry, playerCollisions, player.x(), player.y(), rules, assets.teleports().getFirst().tile(), inventory);
            refreshPacmanExit();
            player.observeMovement(this::collectAlong);
            var patrols = assets.catPatrols().stream().map(points -> navigation.minimumSpanningPatrol(skeletonCollisions, points)).toList();
            pacman.spawnEnemies(patrols, skeletonCollisions, (mob, home) -> addHostile(mob, home, skeletonCollisions));
        } else if (assets.spawnCat()) {
            var catCollisions = collisions.forMob(assets.catHitboxes());
            var patrols = assets.catPatrols();
            if (patrols.isEmpty()) {
                var cat =
                        Chicken.spawnNearPlayer(
                                (int) player.x(),
                                (int) player.y(),
                                columns,
                                rows,
                                tuning,
                                assets.catSpawnAreaSize(),
                                assets.catStats(),
                                catCollisions);
                if (cat != null) {
                    registerMob(cat, catCollisions, true);
                }
            } else {
                for (var patrol : patrols) {
                    registerMob(Chicken.spawnPatrolling(patrol, columns, rows, tuning, assets.catStats(), catCollisions), catCollisions, true);
                }
            }
        }
        var doveSpawn = assets.doveSpawn();
        if (doveSpawn != null) {
            dove = new Dove(doveSpawn.tile().x(), doveSpawn.tile().y(), doveSpawn.story());
            registerMob(dove, skeletonCollisions, true);
        }
        if (assets.bossSpawn() != null) {
            boss = new DoveBoss(assets.bossSpawn());
            summonCollisions = skeletonCollisions;
            registerMob(boss, skeletonCollisions, true);
        }
        mazeEncounter = assets.mazeSection() != null;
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
        var terrain = pacman.terrain();
        if (collisions == terrain) {
            return;
        }
        collisions = terrain;
        playerCollisions = terrain.forMob(playerHitboxes);
        placeMob(player, playerCollisions);
    }

    /** Registers a skeleton with its home tile and collision footprint. */
    private void addHostile(Skeleton mob, Tile home, MobCollisions footprint) {
        registerMob(mob, footprint, true);
        hostiles.add(new HostileEncounter(mob, home, footprint));
    }

    /** Returns the active Pacman objectives, when present. */
    public PacmanRun pacman() {
        return pacman;
    }

    /** Returns the boss encounter, including a defeated boss, in O(1) average and worst-case time and space. */
    public DoveBoss boss() {
        return boss;
    }

    /** Reports whether Dove's boss encounter is active in O(1) average and worst-case time and space. */
    public boolean bossFightActive() {
        return boss != null && boss.health() > 0;
    }

    /**
     * Computes the Pacman guide for the held Route Guide using the player's footprint and living enemies after simulation.
     *
     * <p>Collects active enemy references from the encounter list so defeated enemies do not affect the guide until they respawn. Time: O(n² + n m +
     * h) average upper bound and worst case for n tiles, m living enemies, and h encounters, plus collision queries.<br>
     * Space: O(n + m) average upper bound and worst case.
     */
    public List<Tile> pacmanGuideRoute() {
        if (pacman == null || !isHoldingTool(Economy.Offer.ROUTE_GUIDE)) return List.of();
        var living = hostiles.stream().map(encounter -> encounter.mob).filter(mob -> mob.health() > 0).toList();
        return pacman.guideRoute(playerCollisions, player.x(), player.y(), living);
    }

    /** Returns the active door puzzles, when present. */
    public MemoizationPuzzle memoization() {
        return memoization;
    }

    /** Finds the door within interaction range in O(d) time for d doors, plus terrain checks, and O(1) space. */
    public int nearbyMemoizationDoor() {
        return memoization == null ? 0 : memoization.nearbyDoor(player.x() + 0.5f, player.y() + 0.5f, collisions);
    }

    /**
     * Returns Dove within two tiles if terrain leaves a clear path to the player.
     *
     * <p>Time and space: O(1) average and worst case, plus the terrain query.
     */
    public Dove nearbyDove() {
        return dove != null && Math.hypot(player.x() - dove.x(), player.y() - dove.y()) <= 2f && clearMeleePath(dove) ? dove : null;
    }

    /** Attaches the shared maze progress and applies any pickup at the arrival position. */
    public void enterTreeRoom(Room room) {
        treeRoom = room;
        collectExperienceOrbs(room.run().advance(room.section(), player.x(), player.x(), player.y(), 0f));
    }

    /** Returns the one-time bonus from the most recent teleport check for the reward display. */
    public int completionBonus() {
        return completionBonus;
    }

    /** Reports whether the last simulation update performed a Pacman edge warp in constant time and space. */
    public boolean warpedAtEdge() {
        return warpedAtEdge;
    }

    /** Returns the controlled player for rendering and status display in constant time and space. */
    public Player player() {
        return player;
    }

    /**
     * Resolves a crossing or puzzle completion and credits any one-time reward.
     *
     * <p>Time and space: O(1) average and worst case beyond the existing maze and Pacman reward operations.
     */
    public MapTeleport takeTeleport() {
        completionBonus = 0;
        if (memoizationExit != null && memoization.isComplete()) {
            var door = memoization.door(memoization.finalDoorNumber());
            return new MapTeleport(door.tile(), memoizationExit.targetMap(), memoizationExit.arrival());
        }
        var teleport = player.takeTeleport();
        if (teleport == null && treeRoom != null && treeRoom.section().reachedTarget(player.x(), player.y())) {
            completionBonus = treeRoom.finish();
            collectExperienceOrbs(completionBonus);
            return treeRoom.exit();
        }
        if (teleport != null && pacman != null) {
            if (!pacman.exitUnlocked()) {
                return null;
            }
            completionBonus = pacman.finish();
            if (completionBonus > 0) {
                collectExperienceOrbs(pacman.remainingXp() + completionBonus);
            }
        }
        return teleport;
    }

    /**
     * Uses the teleport arrival tile as the player's entry position and clears prior combat effects.
     *
     * <p>Time: O(h) average and worst-case upper bound for clearing a peak of h recorded impacts, plus placement.<br>
     * Space: O(1) average and worst case beyond placement scratch.
     */
    public void arriveAt(MapTeleport.Tile tile) {
        damageImpacts.clear();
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

    /**
     * Copies the player's facing, health, lifetime XP, upgrades, and necklace cooldown into the new map.
     *
     * <p>Time: O(n) average and worst case for n inventory slots when restoring purchased tools.<br>
     * Space: O(1) average and worst case.
     */
    public void carryPlayerStateFrom(GameSession previous) {
        player.setEarnedExperience(previous.player.earnedExperience());
        player.setEconomy(previous.economy());
        player.setPotionTimers(previous.player.strengthPotionSeconds(), previous.player.speedPotionSeconds());
        necklaceDefenseSeconds = 0f;
        necklaceCooldownSeconds = previous.necklaceCooldownSeconds;
        restorePurchasedTools();
        player.carryHealthFrom(previous.player);
        player.carryFacingFrom(previous.player);
        facingX = previous.facingX;
        facingY = previous.facingY;
    }

    /** Credits XP and adds any increase in maximum health to current health. */
    public void collectExperienceOrbs(int orbs) {
        if (orbs == 0) return;
        int previousMax = player.maxHealth();
        player.gainExperience(orbs);
        player.heal(player.maxHealth() - previousMax);
    }

    /** Returns the player's unspent earned XP. */
    public int availableXp() {
        return (int) (player.earnedExperience() - economy().spentXp());
    }

    /** Returns the player's permanent shop purchases. */
    public Economy economy() {
        return player.economy();
    }

    /**
     * Buys an upgrade only after any inventory item it grants can be added.
     *
     * <p>Time: O(n) average and worst case for n inventory slots when the offer grants an item.<br>
     * Space: O(1) average and worst case.
     */
    public boolean buyUpgrade(Economy.Offer offer) {
        var current = economy();
        var purchased = current.buy(offer, player.earnedExperience());
        if (purchased == current) return false;
        if (offer.isPotion()) {
            if (!inventory.addPotion(offer.itemId)) return false;
        } else if (offer.itemId != null && !inventory.setQuestItemCount(offer.itemId, 1)) {
            return false;
        }
        int previousMax = player.maxHealth();
        player.setEconomy(purchased);
        player.heal(player.maxHealth() - previousMax);
        return true;
    }

    /** Checks the selected inventory slot for the specified tool in constant time and space. */
    public boolean isHoldingTool(Economy.Offer offer) {
        var item = inventory.selectedItem();
        return item != null && item.id().equals(offer.itemId);
    }

    /** Returns the selected potion offer, or null if the player holds something else, in constant time and space. */
    public Economy.Offer selectedPotion() {
        var item = inventory.selectedItem();
        if (item == null) return null;
        for (var potion : Economy.Offer.POTIONS) {
            if (item.id().equals(potion.itemId)) return potion;
        }
        return null;
    }

    /** Reports whether the selected item is the necklace in O(1) average and worst-case time and space. */
    public boolean holdingNecklace() {
        var selected = inventory.selectedItem();
        return selected != null && NECKLACE.equals(selected.id());
    }

    /** Activates the selected necklace for a living player in the boss fight in O(1) average and worst-case time and space. */
    public boolean activateSelectedNecklace() {
        if (!bossFightActive() || player.health() == 0 || !holdingNecklace() || necklaceCooldownSeconds > 0f) return false;
        necklaceDefenseSeconds = NECKLACE_DEFENSE_SECONDS;
        necklaceCooldownSeconds = NECKLACE_COOLDOWN_SECONDS;
        return true;
    }

    /** Returns the remaining defense boost in O(1) average and worst-case time and space. */
    public float necklaceDefenseSeconds() {
        return necklaceDefenseSeconds;
    }

    /** Returns the remaining cooldown in O(1) average and worst-case time and space. */
    public float necklaceCooldownSeconds() {
        return necklaceCooldownSeconds;
    }

    /**
     * Checks whether the necklace is carried in an active boss fight.
     *
     * <p>Time: O(n) average and worst case for n inventory slots.<br>
     * Space: O(1) average and worst case.
     */
    private boolean hasBossNecklace() {
        if (!bossFightActive()) return false;
        for (int slot = 1; slot <= inventory.slotCount(); slot++) {
            var item = inventory.itemAt(slot);
            if (item != null && NECKLACE.equals(item.id())) return true;
        }
        return false;
    }

    /**
     * Drinks one selected potion and refreshes its effect or heals the player.
     *
     * <p>An already healthy player keeps the Health Potion.
     *
     * <p>Time: O(n) average upper bound and worst case for n slots if consuming the last potion frees space for a previously purchased tool.<br>
     * Space: O(1) average and worst case.
     */
    public boolean drinkSelectedPotion() {
        var potion = selectedPotion();
        if (potion == null || player.health() == 0) return false;
        switch (potion) {
            case STRENGTH_POTION -> player.setPotionTimers(Player.POTION_DURATION, player.speedPotionSeconds());
            case SPEED_POTION -> player.setPotionTimers(player.strengthPotionSeconds(), Player.POTION_DURATION);
            case HEALTH_POTION -> {
                if (player.health() == player.maxHealth()) return false;
                player.heal(40);
            }
            default -> throw new IllegalStateException("Expected a potion offer");
        }
        inventory.consumeSelectedItem();
        if (inventory.selectedItem() == null) restorePurchasedTools();
        return true;
    }

    /**
     * Restores previously purchased tools to inventory, including those bought before tools occupied slots.
     *
     * <p>The economy retains the purchase when no slot is available so the tool can be restored after a slot opens.
     *
     * <p>Time: O(n) average and worst case for n inventory slots and a fixed set of tools.<br>
     * Space: O(1) average and worst case.
     */
    private void restorePurchasedTools() {
        var purchases = economy();
        for (var offer : Economy.Offer.values()) {
            if (offer.itemId != null && purchases.owns(offer)) {
                inventory.setQuestItemCount(offer.itemId, 1);
            }
        }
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

    /** Captures player origins, health, earned XP, purchases, and effect timers in O(1) average and worst-case time and space. */
    public PlayerState savePlayer(String mapId) {
        return new PlayerState(
                mapId,
                new PlayerSpawn(player.x(), player.y()),
                entryPosition,
                player.health(),
                player.earnedExperience(),
                economy(),
                player.strengthPotionSeconds(),
                player.speedPotionSeconds(),
                necklaceDefenseSeconds,
                necklaceCooldownSeconds);
    }

    /**
     * Restores the player after map construction and clears transient movement and attacks.
     *
     * <p>Uses the normal collision-aware placement for both origins in case terrain changed.
     *
     * <p>Time: O(s) for s inventory slots plus O(1) typical and O(n) worst-case placement queries for n map tiles.<br>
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
        player.setEarnedExperience(state.earnedXp());
        player.setEconomy(state.economy());
        player.setPotionTimers(state.strengthPotionSeconds(), state.speedPotionSeconds());
        necklaceCooldownSeconds = Math.min(NECKLACE_COOLDOWN_SECONDS, state.necklaceCooldownSeconds());
        necklaceDefenseSeconds = hasBossNecklace() ? Math.min(NECKLACE_DEFENSE_SECONDS, state.necklaceDefenseSeconds()) : 0f;
        restorePurchasedTools();
        damageImpacts.remove(player);
        defeatPending = false;
        player.restoreSavedHealth(state.health());
    }

    /**
     * Captures ordered drops, hostile health, and any puzzle or boss progress.
     *
     * <p>The encounter list retains defeated authored hostiles after the live mob list removes them. Living summons are stored in order because
     * multiple summons can share a home.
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
        var summons = new ArrayList<SummonState>();
        for (var encounter : hostiles) {
            if (encounter.mob instanceof SummonedSkeleton) {
                if (encounter.mob.health() > 0) summons.add(new SummonState(encounter.start, encounter.mob.health()));
            } else {
                health.put(encounter.start, encounter.mob.health());
            }
        }
        var bossState = boss == null ? null : new BossState(boss.health(), boss.warmupRemaining(), boss.waveRespawnRemaining(), summons);
        return new MapState(drops, health, pacman == null ? null : pacman.snapshot(), memoization == null ? null : memoization.snapshot(), bossState);
    }

    /**
     * Restores saved drops, hostile health, and puzzle or boss progress, including saves from the previous maze layout.
     *
     * <p>Moves obstructed maze drops to open tiles and matches previous skeleton spawn tiles by encounter order. Recreates living summons at their
     * saved homes if they still fit on the map.
     *
     * <p>Time: O(s + c) average and worst case for s encounters and c saved cell visits, plus inventory lookups and up to O(d * n) collision queries
     * for d drops on n tiles, O(p log p) to regenerate p door clues, and up to O(m(n + m)) for m summons and n map tiles or existing mobs.<br>
     * Space: O(d + s + p + m) for restored drops, removal bookkeeping, door state, and summons.
     */
    public void restoreMap(MapState state, GameAssets assets) {
        var maze = assets.mazeSection();
        if (!state.drops().isEmpty() && pacman == null) {
            player.observeMovement(this::collectAlong);
        }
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
                damageImpacts.remove(encounter.mob);
                encounter.mob.restoreSavedHealth(savedHealth);
            }
        }
        mobs.removeIf(mob -> mob instanceof Skeleton && mob.health() == 0);
        if (pacman != null && state.pacman() != null) {
            pacman.restore(state.pacman());
            refreshPacmanExit();
        }
        if (memoization != null && state.memoization() != null) {
            memoization = memoization.restore(state.memoization());
        }
        if (boss != null && state.boss() != null) {
            removeSummons();
            boss.restore(state.boss());
            if (boss.health() == 0) {
                mobs.remove(boss);
            } else {
                for (var summon : state.boss().summons()) {
                    if (summon.home().x() < columns && summon.home().y() < rows) {
                        var skeleton = new SummonedSkeleton(summon.home());
                        skeleton.restoreSavedHealth(summon.health());
                        addHostile(skeleton, summon.home(), summonCollisions);
                    }
                }
            }
        }
    }

    /**
     * Collects map pickups and recovers ordinary stacks only on entering their reach.
     *
     * <p>Starting inside a stack's radius suppresses immediate recovery after a drop or reload.
     *
     * <p>Time: O(d) average and worst case for d drops with fixed inventory capacity, plus map and collision queries.<br>
     * Space: O(d) average and worst case for bulk removal marks.
     */
    private void collectAlong(float x, float y, float endX, float endY) {
        if (pacman != null) {
            pacman.collectAlong(x, y, endX, endY, collisions);
        }
        if (!droppedItems.isEmpty()) {
            droppedItems.removeIf(drop ->
                    Math.hypot(x - drop.x(), y - drop.y()) > GroundItem.STACK_REACH
                            && GroundItem.touches(drop.x(), drop.y(), GroundItem.STACK_REACH, x, y, endX, endY, collisions)
                            && inventory.addItem(drop.item()));
            if (droppedItems.isEmpty() && pacman == null) {
                player.observeMovement(null);
            }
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

    /** Returns the live, unmodifiable view of drops in insertion order. */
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
     * <p>Time: O(s) for s inventory slots, an amortized O(1) append with O(n) worst case for n drops, plus the overlap query.<br>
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
            restorePurchasedTools();
            if (droppedItems.isEmpty() && pacman == null) {
                player.observeMovement(this::collectAlong);
            }
            droppedItems.add(new DroppedItem(item, player.x(), player.y()));
        }
    }

    /** Returns the live, unmodifiable view of mobs in registration order. */
    public List<Mob> mobs() {
        return mobView;
    }

    /** Holds a mob's position and the simulation time at which it took damage. */
    public record DamageImpact(float x, float y, double time) {}

    /** Returns a read-only view of the latest unexpired impact for each damaged mob. */
    public Map<Mob, DamageImpact> damageImpacts() {
        return damageImpactView;
    }

    /** Returns an impact's age in simulation seconds, or positive infinity if there is no impact. */
    public float damageImpactAge(DamageImpact impact) {
        return impact == null ? Float.POSITIVE_INFINITY : (float) (simulationTime - impact.time());
    }

    /**
     * Records the latest impact for an actor at the moment its health drops.
     *
     * <p>The concurrent map accepts hits during parallel actor steps. The simulation clock advances on the session thread before workers start.
     *
     * <p>Time: O(1) average and O(h) worst case for h recorded actors, including table growth.<br>
     * Space: O(1) average and O(h) worst case when the table grows.
     */
    private void recordDamageImpact(Mob mob) {
        damageImpacts.put(mob, new DamageImpact(mob.x(), mob.y(), simulationTime));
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
        registerMob(mob, collisions.forMob(List.of()), false);
    }

    /** Registers a mob whose update touches only its own state and reads stable settings. */
    public void addIndependentMob(Mob mob) {
        registerMob(mob, collisions.forMob(List.of()), true);
    }

    /**
     * Registers a mob and tracks whether the session can still update in parallel.
     *
     * <p>A linear search of the mob array detects duplicate registrations, which would make simultaneous updates unsafe. The search runs while
     * parallel updates are still eligible.
     *
     * <p>Time: O(n) average and worst-case array work for n mobs, plus placement. Appending alone is amortized O(1).<br>
     * Space: O(1) per mob and O(n) temporary capacity when the array grows.
     */
    private void registerMob(Mob mob, MobCollisions mobCollisions, boolean independent) {
        placeMob(mob, mobCollisions);
        independentMobsOnly = independentMobsOnly && independent && !mobs.contains(mob);
        mob.useNavigation(navigation);
        mob.observeDamage(onDamage);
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

    /** Consumes the notification for a lethal attack in O(1) average and worst-case time and space. */
    public boolean takeDefeatNotice() {
        boolean pending = defeatPending;
        defeatPending = false;
        return pending;
    }

    /**
     * Advances the map simulation for one frame.
     *
     * <p>Latches input, caps elapsed time, and resolves the player's attack before traversing the mob array. Eligible independent mobs run in two
     * ranges, then the hostiles chase or attack after both finish. Old damage impacts expire before the step's combat begins. Pacman uses the
     * unclamped time for scoring and checks edge warps after resolving normal movement.
     *
     * <p>Time: O(n + h) average and worst-case visits for n mobs and h prior impacts, plus movement, edge travel, and combat work.<br>
     * Space: O(1) orchestration space for the fixed number of tasks.
     */
    public void update(int dx, int dy, boolean attack, float seconds, ForkJoinPool workers) {
        warpedAtEdge = false;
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
        simulationTime += elapsed;
        necklaceDefenseSeconds = Math.max(0f, necklaceDefenseSeconds - elapsed);
        necklaceCooldownSeconds = Math.max(0f, necklaceCooldownSeconds - elapsed);
        if (!damageImpacts.isEmpty()) damageImpacts.values().removeIf(impact -> damageImpactAge(impact) >= DAMAGE_EFFECT_SECONDS);
        if (pacman != null) {
            pacman.advance(seconds);
            pacman.collectAlong(player.x(), player.y(), player.x(), player.y(), collisions);
        }
        swordCooldown = Math.max(0f, swordCooldown - elapsed);
        boolean bossWaveWasCleared = hostiles.isEmpty();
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
            if (!player.hasPendingTeleport() && player.health() > 0) warpAtPacmanEdge(dx, dy);
        }
        if (player.health() > 0 && !updateBoss(elapsed, startX, startY, bossWaveWasCleared)) {
            updateHostiles(elapsed, warpedAtEdge ? 0f : player.x() - startX, warpedAtEdge ? 0f : player.y() - startY);
        }
        if (treeRoom != null) {
            collectExperienceOrbs(treeRoom.run().advance(treeRoom.section(), startX, player.x(), player.y(), seconds));
        }
    }

    /**
     * Carries the player's movement across to the opposite maze edge and checks pickups around the landing.
     *
     * <p>Preserves the run and its respawn point because placement does not count as entering another map.
     *
     * <p>Time: O(e) average and worst case for e edge tiles, plus reachability setup, landing pickups, and any gate refresh.<br>
     * Space: O(1) average and worst case beyond the edge search and collision scratch.
     */
    private void warpAtPacmanEdge(int dx, int dy) {
        var destination = pacman.tryEdgeWarp(player.x(), player.y(), dx, dy, playerCollisions);
        if (destination == null) return;
        player.continueAcrossEdge(destination.x(), destination.y());
        warpedAtEdge = true;
        pacman.collectAlong(player.x(), player.y(), player.x(), player.y(), collisions);
        refreshPacmanExit();
    }

    /**
     * Applies a sword swing to hostiles within unobstructed circular reach.
     *
     * <p>Scans the mob array for targets and compacts defeated entries in one pass while retaining survivor order. The damage observer records hits
     * before defeated mobs are removed.
     *
     * <p>Time: O(n) average and O(n²) worst-case for n mobs with hash collisions, plus line-of-sight queries.<br>
     * Space: O(n) average and worst-case upper bound for impacts and removal bookkeeping, plus collision scratch.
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
        long necklaceBonus = hasBossNecklace() ? NECKLACE_SWORD_BONUS : 0L;
        int damage = (int) Math.min(Integer.MAX_VALUE, player.swordDamage() + necklaceBonus);
        mobs.removeIf(target -> {
            if ((target instanceof Skeleton || target instanceof DoveBoss)
                    && Math.hypot(target.x() - player.x(), target.y() - player.y()) <= SWING_RANGE
                    && clearMeleePath(target)) {
                target.takeDamage(damage);
                return target.health() == 0;
            }
            return false;
        });
        if (boss != null) {
            if (boss.health() == 0) {
                necklaceDefenseSeconds = 0f;
                boss.resetAttacks();
                removeSummons();
            } else {
                hostiles.removeIf(encounter -> encounter.mob instanceof SummonedSkeleton && encounter.mob.health() == 0);
            }
        }
    }

    /**
     * Resolves Dove's attacks and skeleton waves, reporting whether the player was defeated.
     *
     * <p>Time: O(p + n) average and worst case for p shots and n mobs between waves, plus terrain and respawn queries.<br>
     * Space: O(1) auxiliary space, plus any new projectiles or summons.
     */
    private boolean updateBoss(float elapsed, float startX, float startY, boolean waveWasCleared) {
        if (boss == null || boss.health() == 0) return false;
        if (boss.advanceWave(elapsed, waveWasCleared)) spawnBossWave();
        int damage = boss.advanceAttacks(elapsed, player, startX, startY, collisions);
        return damage > 0 && damagePlayer(damage);
    }

    /**
     * Dismisses the boss's summons and preserves all other actors.
     *
     * <p>Time: O(n) average and worst case for n mobs and encounters.<br>
     * Space: O(n) worst case for array removal marks.
     */
    private void removeSummons() {
        hostiles.removeIf(encounter -> encounter.mob instanceof SummonedSkeleton);
        mobs.removeIf(mob -> mob instanceof SummonedSkeleton);
    }

    /**
     * Places one pursuing skeleton at each summon position when a wave is due.
     *
     * <p>Time: O(s(n + s)) average and worst case for s spawn positions and n existing mobs, plus placement queries.<br>
     * Space: O(s) average and worst case for the new actors and encounters.
     */
    private void spawnBossWave() {
        for (var spawn : boss.waveSpawns()) {
            addHostile(new SummonedSkeleton(spawn), spawn, summonCollisions);
        }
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

        readyHostiles.clear();
        HostileEncounter closest = null;
        float closestDistance = Float.POSITIVE_INFINITY;
        for (var encounter : hostiles) {
            var mob = encounter.mob;
            if (mob.health() == 0) {
                if (mob.readyToRespawn(elapsed)) {
                    resetHostile(encounter);
                    mobs.add(mob);
                }
                continue;
            }
            encounter.cooldown = Math.max(0f, encounter.cooldown - elapsed);
            if (!inRangeOfEncounter || !mob.engage(player, elapsed, movementX, movementY, collisions)) {
                mob.clearChase();
                continue;
            }
            float distance = mob.distanceSquared(player);
            if (encounter.cooldown == 0f && distance <= Skeleton.REACH * Skeleton.REACH && clearMeleePath(mob)) {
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

    /** Applies a ready skeleton attack and starts its cooldown in O(1) time and space, plus any player reset. */
    private boolean attackWith(HostileEncounter encounter) {
        encounter.cooldown = SKELETON_COOLDOWN;
        return damagePlayer(15);
    }

    /**
     * Applies necklace defense to attacks and resets active encounters when the player is defeated.
     *
     * <p>Time: O(1) average and worst case for a nonlethal hit and O(n + p) on defeat for n encounters and p shots, plus placement and puzzle
     * queries.<br>
     * Space: O(n) worst case for removal marks, plus placement and puzzle scratch.
     */
    private boolean damagePlayer(int damage) {
        int mitigatedDamage = necklaceDefenseSeconds > 0f ? damage - damage / 2 : damage;
        player.takeDamage(mitigatedDamage);
        if (player.health() > 0) {
            return false;
        }
        defeatPending = true;
        player.restoreHealth();
        arriveAt(entryPosition);
        if (pacman != null) {
            pacman.resetKeys(playerHitboxes, player.x(), player.y());
            refreshPacmanExit();
        }
        if (bossFightActive()) {
            boss.resetFight();
            removeSummons();
        }
        for (var survivor : hostiles) {
            if (survivor.mob.health() > 0) {
                resetHostile(survivor);
            }
        }
        return true;
    }

    /** Resets movement and health at the encounter's home after defeat. */
    private void resetHostile(HostileEncounter encounter) {
        encounter.mob.restoreHealth();
        encounter.mob.resetBehavior();
        placeMob(encounter.mob, encounter.footprint, encounter.start.x(), encounter.start.y());
        encounter.cooldown = SKELETON_COOLDOWN;
    }

    /** Stores a hostile's home, terrain footprint, and attack timer. */
    private static final class HostileEncounter {
        private final Skeleton mob;
        private final MapTeleport.Tile start;
        private final MobCollisions footprint;
        private float cooldown;

        /** Initializes an attacker with its home tile and footprint. */
        private HostileEncounter(Skeleton mob, Tile start, MobCollisions footprint) {
            this.mob = mob;
            this.start = start;
            this.footprint = footprint;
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
