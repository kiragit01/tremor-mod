package tremor.entity;

import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.entity.JukeboxBlockEntity;
import tremor.Tremor;
import tremor.core.math.Vec3;
import tremor.sound.TremorSounds;
import net.minecraftforge.event.TickEvent;

/**
 * A jukebox lures the tremors while its disc plays: each second of it is heard ({@code minecraft:jukebox_play} in
 * {@code hearing.loudness}); once the disc has played to its end, a tremor that came to it breaks it (the owner,
 * 2026-12-10: «Проигрыватель работает как приманка, пока играет пластинка; дослушав, она его ломает»). A tremor
 * within {@value #CAME} blocks of it when the disc ends cracks it over {@value #CRACK_TICKS} ticks and breaks it: the
 * jukebox drops as when a player breaks it, and its disc goes into the belly, as what a player loses to it (the owner,
 * 2026-12-12, «Да, как советуешь»: kept, to be won back). A disc taken out before its end ends nothing. A block that
 * sounds by itself cracks and gives way the same way ({@link #crack}, {@link Clocks}). Kept per level in memory (a
 * crack under way when the level is saved is forgotten: the block stays); server thread only, ticked by
 * {@link #onLevelTick}, registered by {@link Tremor}.
 */
public final class Jukeboxes {
    /** A tremor this near (blocks) to a jukebox when its disc ends is one that came to it. */
    static final double CAME = 8;
    /** It cracks the block this long (ticks) before it gives way. */
    static final int CRACK_TICKS = 30;
    private static final int BREAKER = -0x7B000000;

    /** A block being cracked: when the crack began, and what it was (another block there since ends the crack). */
    private record Crack(long since, net.minecraft.world.level.block.Block block) {
    }

    /** Per level: the blocks being cracked. */
    private static final Map<ServerLevel, Map<BlockPos, Crack>> CRACKING = new WeakHashMap<>();

    private Jukeboxes() {
    }

    /**
     * The jukebox at {@code pos} stopped playing: if its disc is still in it, the disc played to its end, and the
     * nearest tremor within {@value #CAME} blocks of it (not leaving, not taken by an Awakening) starts to crack it.
     */
    public static void stopped(ServerLevel level, BlockPos pos, List<TremorRuntime> runtimes) {
        if (!(level.getBlockEntity(pos) instanceof JukeboxBlockEntity jukebox) || jukebox.getFirstItem().isEmpty()) {
            return; // the disc taken out (or the jukebox broken): not played to its end
        }
        TremorEntity came = null;
        double best = CAME * CAME;
        for (TremorRuntime runtime : runtimes) {
            TremorEntity entity = runtime.entity();
            if (entity == null || entity.leaving() || entity.absorbed()) {
                continue;
            }
            Vec3 c = entity.crawler().position();
            double d = pos.distToCenterSqr(c.x(), c.y(), c.z());
            if (d <= best) {
                best = d;
                came = entity;
            }
        }
        if (came == null) {
            return;
        }
        boolean cracks = crack(level, pos);
        Tremor.LOGGER.info("Tremor #{} came to the jukebox at {} {} {}: the disc is over, {} ({} blocks off)",
                came.instance(), pos.getX(), pos.getY(), pos.getZ(), cracks ? "it breaks it"
                        : "but it may not break it here", String.format(java.util.Locale.ROOT, "%.1f",
                        Math.sqrt(best)));
    }

    /**
     * The block at {@code pos} starts to crack: it gives way {@value #CRACK_TICKS} ticks on. Not one the creature may
     * not break ({@link Gnaw#breaks}: the server's {@code eatBlocks} and {@code eatContainers}, the spawn protection,
     * {@code #tremor:protected}), as with every other block it breaks; returns whether it cracks.
     */
    static boolean crack(ServerLevel level, BlockPos pos) {
        if (!Gnaw.breaks(level, pos)) {
            return false;
        }
        CRACKING.computeIfAbsent(level, l -> new HashMap<>()).putIfAbsent(pos.immutable(),
                new Crack(level.getGameTime(), level.getBlockState(pos).getBlock()));
        return true;
    }

    public static void onLevelTick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        if (!(event.level instanceof ServerLevel level)) {
            return;
        }
        Map<BlockPos, Crack> cracking = CRACKING.get(level);
        if (cracking == null || cracking.isEmpty()) {
            return;
        }
        long now = level.getGameTime();
        for (Iterator<Map.Entry<BlockPos, Crack>> it = cracking.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<BlockPos, Crack> e = it.next();
            BlockPos pos = e.getKey();
            int breaker = BREAKER - (int) (pos.asLong() & 0xFFFFF);
            long t = now - e.getValue().since();
            if (!level.isLoaded(pos) || !level.getBlockState(pos).is(e.getValue().block())) {
                level.destroyBlockProgress(breaker, pos, -1);
                it.remove();
            } else if (t >= CRACK_TICKS) {
                level.destroyBlockProgress(breaker, pos, -1);
                level.playSound(null, pos, TremorSounds.CRACK.get(), SoundSource.HOSTILE, 1.0F, 1.3F);
                if (level.getBlockEntity(pos) instanceof JukeboxBlockEntity jukebox && !jukebox.getFirstItem().isEmpty()) {
                    Belly.keep(level, jukebox.removeFirstItem(), null); // the disc into the belly, not out of the box
                }
                level.destroyBlock(pos, true); // it drops as when a player breaks it
                it.remove();
            } else {
                level.destroyBlockProgress(breaker, pos, (int) (t * 10 / CRACK_TICKS));
            }
        }
    }

    public static void onServerStopped(net.minecraftforge.event.server.ServerStoppedEvent event) {
        CRACKING.clear();
        Clocks.clear();
    }
}
