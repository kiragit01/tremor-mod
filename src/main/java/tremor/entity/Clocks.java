package tremor.entity;

import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.npc.AbstractVillager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import tremor.Tremor;
import tremor.core.behavior.Clock;
import tremor.core.math.Vec3;

/**
 * Blocks that sound by themselves (the owner, 2026-12-12, on a redstone clock that held a tremor at a note block or a
 * door for ever: «Да, как советуешь»). A block sounds by itself when the game gives its sound with no entity (a note
 * block, a bell, a door, a trapdoor or a gate on redstone) and no player or villager is within
 * {@value Clock#WORKED_NEAR} blocks of it; one that a player or a villager works (by hand the sound comes with them; by
 * a button, a lever or a plate they stand near) is spared for {@value Clock#WORKED_TICKS} ticks after. A tremor whose
 * peak runs out having reached nobody breaks the nearest block within {@value Clock#CAME} blocks of it that sounded by
 * itself during the peak and that it may break ({@link Gnaw#breaks}): it cracks and gives way as a jukebox does
 * ({@link Jukeboxes#crack}). A jukebox is left to its own rule (it breaks when its disc is over). Per level in memory;
 * server thread only.
 */
public final class Clocks {
    private static final long NEVER = Long.MIN_VALUE;
    /** Past this many blocks known in a level, those neither heard nor worked lately are forgotten. */
    private static final int KEEP = 256;

    /** A block heard: when it last sounded by itself, when a player or a villager last worked it, what it was. */
    private static final class Heard {
        long sounded = NEVER, worked = NEVER;
        Block block;
    }

    private static final Map<ServerLevel, Map<BlockPos, Heard>> HEARD = new WeakHashMap<>();

    private Clocks() {
    }

    /** The block at {@code pos} sounded, the game giving {@code cause} with it (null: none). */
    public static void sounded(ServerLevel level, BlockPos pos, Entity cause) {
        if (cause != null && !(cause instanceof Player || cause instanceof AbstractVillager)) {
            return; // another creature's doing: neither by itself nor a player's or a villager's
        }
        BlockState state = level.getBlockState(pos);
        if (state.isAir()) {
            return;
        }
        Entity by = cause != null ? cause : worker(level, pos);
        Map<BlockPos, Heard> heard = HEARD.computeIfAbsent(level, l -> new HashMap<>());
        if (heard.size() >= KEEP && !heard.containsKey(pos)) {
            forget(heard, level.getGameTime());
        }
        Heard h = heard.computeIfAbsent(pos.immutable(), p -> new Heard());
        long now = level.getGameTime();
        boolean wasBy = h.sounded != NEVER && h.sounded >= h.worked;
        if (by != null) {
            if (h.worked == NEVER || wasBy) {
                Tremor.LOGGER.info("The {} at {} {} {} is worked by {} ({}): spared", name(state), pos.getX(),
                        pos.getY(), pos.getZ(), by.getName().getString(), cause != null ? "its sound came with them"
                                : "its sound came with nobody, they stand near it");
            }
            h.worked = now;
        } else {
            if (!wasBy) {
                Tremor.LOGGER.info("The {} at {} {} {} sounds by itself (its sound came with nobody, no player or "
                        + "villager near)", name(state), pos.getX(), pos.getY(), pos.getZ());
            }
            h.sounded = now;
        }
        h.block = state.getBlock();
    }

    /**
     * The peak of {@code entity} ran out, {@code peakTicks} long, and it reached nobody: the nearest block within
     * {@value Clock#CAME} blocks of it that sounded by itself during the peak, and that nobody worked lately, cracks and
     * gives way.
     */
    static void peakOver(ServerLevel level, TremorEntity entity, long peakTicks) {
        Map<BlockPos, Heard> heard = HEARD.get(level);
        if (heard == null || heard.isEmpty()) {
            return;
        }
        long now = level.getGameTime();
        Vec3 at = entity.crawler().position();
        BlockPos nearest = null;
        double best = Double.MAX_VALUE;
        for (Map.Entry<BlockPos, Heard> e : heard.entrySet()) {
            BlockPos pos = e.getKey();
            Heard h = e.getValue();
            double d = Math.sqrt(pos.distToCenterSqr(at.x(), at.y(), at.z()));
            if (d < best && Clock.breaks(d, since(now, h.sounded), since(now, h.worked), peakTicks)
                    && level.isLoaded(pos) && level.getBlockState(pos).is(h.block) && Gnaw.breaks(level, pos)) {
                best = d;
                nearest = pos;
            }
        }
        if (nearest != null) {
            Tremor.LOGGER.info(String.format(java.util.Locale.ROOT, "Tremor #%d reached nobody at the %s at %d %d %d "
                            + "that sounds by itself (%.1f blocks off): it breaks it", entity.instance(),
                    name(level.getBlockState(nearest)), nearest.getX(), nearest.getY(), nearest.getZ(), best));
            heard.remove(nearest);
            Jukeboxes.crack(level, nearest);
        }
        forget(heard, now);
    }

    /** A player (not a spectator) or a villager within {@value Clock#WORKED_NEAR} blocks of {@code pos}, or null. */
    private static Entity worker(ServerLevel level, BlockPos pos) {
        double r = Clock.WORKED_NEAR;
        for (Player player : level.players()) {
            if (!player.isSpectator() && pos.distToCenterSqr(player.position()) <= r * r) {
                return player;
            }
        }
        return level.getEntitiesOfClass(AbstractVillager.class, new AABB(pos).inflate(r),
                v -> pos.distToCenterSqr(v.position()) <= r * r).stream().findFirst().orElse(null);
    }

    /** Forgets the blocks neither heard by themselves within a peak nor worked within the time they are spared. */
    private static void forget(Map<BlockPos, Heard> heard, long now) {
        heard.values().removeIf(h -> since(now, h.sounded) > Clock.WORKED_TICKS
                && since(now, h.worked) > Clock.WORKED_TICKS);
    }

    private static long since(long now, long t) {
        return t == NEVER ? Long.MAX_VALUE : now - t;
    }

    private static String name(BlockState state) {
        return net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath();
    }

    /** The server stopped ({@link Jukeboxes#onServerStopped}). */
    static void clear() {
        HEARD.clear();
    }
}
