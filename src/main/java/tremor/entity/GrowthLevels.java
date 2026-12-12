package tremor.entity;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import tremor.config.Difficulty;
import tremor.config.TremorConfig;
import tremor.core.behavior.Growth;
import tremor.core.math.Vec3;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * The growth level ({@link Growth}) of each player, from the days they played (the game's own play-time statistic),
 * and of each tremor, from the players: the one it hunts (whom it heard last), else the least grown of those near it.
 * {@code /tremor growth} sets a player's level for a test, until the server stops. Server thread only.
 */
public final class GrowthLevels {
    /** A tremor takes the level of the players within this many blocks (its hearing's range). */
    static final double NEAR = 96;
    /** Levels set by {@code /tremor growth}, by player; not saved. */
    private static final Map<UUID, Integer> SET = new HashMap<>();

    private GrowthLevels() {
    }

    /** Whether the growth is on ({@code growth.enabled}). */
    public static boolean on() {
        return TremorConfig.COMMON.growth.enabled.get();
    }

    /** How long {@code player} has played (ticks): the game's own statistic, kept over a death. */
    public static long played(ServerPlayer player) {
        return player.getStats().getValue(Stats.CUSTOM.get(Stats.PLAY_TIME));
    }

    /** The level of {@code player}: 0 with the growth off; a level set by a command, else by the days played. */
    public static int of(ServerPlayer player) {
        if (!on()) {
            return 0;
        }
        boolean calm = Difficulty.current() == Difficulty.CALM;
        Integer set = SET.get(player.getUUID());
        return set != null ? Growth.capped(set, calm) : Growth.level(played(player), calm);
    }

    /**
     * The level of {@code player} not held at {@link Growth#CALM_MAX} on the calm difficulty: for the Awakening's
     * build-up, which grows shorter on calm too ({@link Growth#buildupTicks}); 0 with the growth off.
     */
    public static int real(ServerPlayer player) {
        if (!on()) {
            return 0;
        }
        Integer set = SET.get(player.getUUID());
        return set != null ? Growth.capped(set, false) : Growth.level(played(player), false);
    }

    /** The level a command set for {@code player}, or null: by the days played. */
    public static Integer set(ServerPlayer player) {
        return SET.get(player.getUUID());
    }

    /** {@code /tremor growth <player> set|days}: {@code level} from now on, or null: by the days played again. */
    public static void set(ServerPlayer player, Integer level) {
        if (level == null) {
            SET.remove(player.getUUID());
        } else {
            SET.put(player.getUUID(), Growth.capped(level, false));
        }
    }

    /** The server stops: the levels set by the command go (not into the next world opened in the same game). */
    static void clear() {
        SET.clear();
    }

    /**
     * The level of a tremor at {@code at} in {@code level}: that of {@code quarry}, the player it heard last, while
     * within {@link #NEAR} of it; else the lowest of the players there (not spectators); 0 with nobody near.
     */
    static int of(ServerLevel level, UUID quarry, Vec3 at) {
        if (!on()) {
            return 0;
        }
        ServerPlayer hunted = quarry == null ? null : level.getServer().getPlayerList().getPlayer(quarry);
        if (hunted != null && near(level, hunted, at)) {
            return of(hunted);
        }
        int lowest = -1;
        for (ServerPlayer player : level.players()) {
            if (near(level, player, at)) {
                int l = of(player);
                lowest = lowest < 0 ? l : Math.min(lowest, l);
            }
        }
        return Math.max(0, lowest);
    }

    private static boolean near(ServerLevel level, ServerPlayer player, Vec3 at) {
        return player.level() == level && !player.isSpectator()
                && player.distanceToSqr(at.x(), at.y(), at.z()) <= NEAR * NEAR;
    }
}
