package tremor;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraftforge.event.TickEvent;
import tremor.awakening.AwakeningManager;
import tremor.config.TremorConfig;
import tremor.core.behavior.SpawnRules;
import tremor.entity.TremorManager;
import tremor.entity.TremorRuntime;

/**
 * The mod as a whole on or off, the game rule {@code doTremor} (on by default; a server owner or a modpack turns it
 * off, a quest or a datapack back on: the user, after a modpack maker asked, as In Control sees only real mobs and the
 * tremor is none). Off, nothing of it runs: every tremor is gone, a running Awakening is called off (whoever was being
 * swallowed, or is in the hollow, is brought back out), none comes by itself nor by a command nor a thrown shard, and
 * no vibration is listened to. What is under way and has to end (a crater being dug, a hollow emptied) ends.
 * <p>
 * Peaceful difficulty (unless {@code spawn.allowPeaceful}; the owner, 2026-11-28, «Да, полностью»): no tremor comes by
 * any way, neither by itself nor called (a thumper, a tremor's call, the shards' frenzy or ritual, a lair's raid and
 * its ticks, a command), and whatever is about goes the way a tremor leaves: the tremors sink into the ground, the
 * ticks and the stalactite crawlers go back under, an Awakening is called off as by the switch, a ritual lets its player
 * go, a lair's raid stops as a failed one does (not counted against the player); a thrown shard stays an item
 * ({@link #peaceful}, {@link #onServerTick}).
 */
public final class TremorSwitch {
    public static final GameRules.Key<GameRules.BooleanValue> RULE = GameRules.register("doTremor",
            GameRules.Category.MOBS, GameRules.BooleanValue.create(true));
    /** Every this many ticks the server looks whether it is switched off. */
    private static final int CHECK_TICKS = 20;
    private static boolean wasOff;
    /**
     * Autotests only: the peaceful rule off, tremors kept on peaceful as before it (the harness makes its worlds
     * peaceful, and its scripts keep their tremors there); a script's {@code probe peaceful-on} puts it back.
     */
    public static volatile boolean keptOnPeaceful;

    private TremorSwitch() {
    }

    /** Loads the class: the game rule is registered before any world is. */
    static void init() {
    }

    /** Whether the mod is switched off for {@code level}'s server. */
    public static boolean off(Level level) {
        return !level.getGameRules().getBoolean(RULE);
    }

    public static boolean off(MinecraftServer server) {
        return !server.getGameRules().getBoolean(RULE);
    }

    /** Whether no tremor may be about in {@code level}: peaceful difficulty ({@link SpawnRules#none}). */
    public static boolean peaceful(Level level) {
        return !keptOnPeaceful && SpawnRules.none(level.getDifficulty() == Difficulty.PEACEFUL,
                TremorConfig.COMMON.spawn.allowPeaceful.get());
    }

    /** Sets the game rule ({@code /tremor system on|off}). */
    public static void set(MinecraftServer server, boolean on) {
        server.getGameRules().getRule(RULE).set(on, server);
    }

    /**
     * Switched off: whatever is left goes (every tremor, every Awakening called off), also of a world loaded while
     * off; logged as it is switched off and on.
     */
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        MinecraftServer server = event.getServer();
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        if (!off(server)) {
            for (ServerLevel level : server.getAllLevels()) {
                if (peaceful(level)) {
                    peace(level); // each tick: nothing about strikes once the difficulty is peaceful
                }
            }
        }
        if (server.getTickCount() % CHECK_TICKS != 0) {
            return;
        }
        boolean off = off(server);
        if (off) {
            int tremors = 0;
            for (ServerLevel level : server.getAllLevels()) {
                tremors += TremorManager.despawnAll(level);
                tremors += tremor.entity.StalactiteCrawlers.clear(level);
                tremors += tremor.entity.Listeners.clear(level);
                AwakeningManager.cancelAll(level, "the mod was switched off");
            }
            if (!wasOff || tremors > 0) {
                Tremor.LOGGER.info("Tremor is switched off (game rule doTremor false): {} removed", tremors);
            }
        } else if (wasOff) {
            Tremor.LOGGER.info("Tremor is switched on (game rule doTremor true)");
        }
        wasOff = off;
    }

    /**
     * Peaceful: an Awakening is called off (whoever it took is let go, out of the hollow too), a ritual lets its player
     * go, and every tremor leaves, sinking into the ground; the ticks and the crawlers go under by themselves, a lair's
     * raid stops ({@code tremor.lair.WorldLairs}).
     */
    private static void peace(ServerLevel level) {
        AwakeningManager.cancelAll(level, "peaceful difficulty");
        tremor.entity.Ritual.stop(level, "peaceful difficulty");
        for (TremorRuntime runtime : TremorManager.runtimes(level)) {
            runtime.leave("peaceful difficulty");
        }
    }
}
