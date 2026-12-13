package org.AngelosAura.app.game.map.pacman;

import java.util.List;
import org.AngelosAura.app.game.Navigation.Search;
import org.AngelosAura.app.game.map.MapTeleport.Tile;
import org.AngelosAura.app.game.map.TileCollisions;
import org.AngelosAura.app.game.map.TileCollisions.MobCollisions;
import org.AngelosAura.app.game.mob.Player;
import org.AngelosAura.app.game.mob.Skeleton;

/** Pursues the player continuously using the search and lead assigned to a chaser's home. */
final class PacmanChaser extends Skeleton {
    private static final float PACMAN_RESPAWN_SECONDS = 5f;
    private static final float AMBUSH_CLOSE_RANGE = 2.5f;
    private static final float AMBUSH_RESUME_RANGE = 4f;

    /** Couples each route search with its interception distance in tiles. */
    private record Strategy(Search search, float lead) {}

    private static final List<Strategy> STRATEGIES =
            List.of(
                    new Strategy(Search.DIJKSTRA, 0f),
                    new Strategy(Search.A_STAR, 2f),
                    new Strategy(Search.BREADTH_FIRST, 0f),
                    new Strategy(Search.GREEDY_BEST_FIRST, 4f));
    private final float lead;
    private boolean directPursuit;
    private float respawnRemaining = PACMAN_RESPAWN_SECONDS;

    /** Creates the chaser assigned to an open home tile. */
    PacmanChaser(Tile home, int index, MobCollisions footprint) {
        super(home.x(), home.y(), STRATEGIES.get(index).search(), 0.2f);
        if (footprint.blocks(home.x(), home.y())) throw new IllegalArgumentException("Pacman chaser spawn is blocked at " + home);
        lead = STRATEGIES.get(index).lead();
    }

    /** Advances the respawn timer while defeated. */
    @Override
    public boolean readyToRespawn(float seconds) {
        respawnRemaining -= seconds;
        return respawnRemaining <= 0;
    }

    /** Restarts the ambush and respawn timers at home. */
    @Override
    public void resetBehavior() {
        super.resetBehavior();
        directPursuit = false;
        respawnRemaining = PACMAN_RESPAWN_SECONDS;
    }

    /**
     * Chooses direct pursuit or an interception target for a chaser.
     *
     * <p>Distinct entry and exit radii keep an ambusher in direct pursuit until the player has pulled away. Terrain clips the interception target.
     *
     * <p>Time: O(1) for the mode decision and projection, plus collision queries and pursuit.<br>
     * Space: O(1) for the mode and target, plus route scratch.
     */
    @Override
    public boolean engage(Player player, float elapsed, float movementX, float movementY, TileCollisions terrain) {
        if (lead > 0f) {
            float range = directPursuit ? AMBUSH_RESUME_RANGE : AMBUSH_CLOSE_RANGE;
            boolean direct = distanceSquared(player) <= range * range;
            if (direct != directPursuit) {
                directPursuit = direct;
                clearChase();
            }
            float movement = (float) Math.hypot(movementX, movementY);
            if (!direct && movement > 0f) {
                var target = player.project(lead * movementX / movement, lead * movementY / movement);
                chase(target.x(), target.y(), elapsed, 0f);
                return true;
            }
        }
        chase(player, elapsed, STOP_DISTANCE);
        return true;
    }
}
