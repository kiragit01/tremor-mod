package tremor.entity;

import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.JukeboxBlockEntity;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import tremor.Tremor;
import tremor.core.math.Vec3;
import tremor.sound.TremorSounds;

/**
 * A jukebox lures the tremors while its disc plays: each second of it is heard ({@code minecraft:jukebox_play} in
 * {@code hearing.loudness}); once the disc has played to its end, a tremor that came to it breaks it (the owner,
 * 2026-12-10: «Проигрыватель работает как приманка, пока играет пластинка; дослушав, она его ломает»). A tremor
 * within {@value #CAME} blocks of it when the disc ends cracks it over {@value #CRACK_TICKS} ticks and breaks it: the
 * jukebox and its disc drop as when a player breaks it. A disc taken out before its end ends nothing. Kept per level in
 * memory (a crack under way when the level is saved is forgotten: the jukebox stays); server thread only, ticked by
 * {@link #onLevelTick}, registered by {@link Tremor}.
 */
public final class Jukeboxes {
    /** A tremor this near (blocks) to a jukebox when its disc ends is one that came to it. */
    static final double CAME = 8;
    /** It cracks the jukebox this long (ticks) before it gives way. */
    static final int CRACK_TICKS = 30;
    private static final int BREAKER = -0x7B000000;

    /** Per level: the jukeboxes being cracked, and when the crack began. */
    private static final Map<ServerLevel, Map<BlockPos, Long>> CRACKING = new WeakHashMap<>();

    private Jukeboxes() {
    }

    /**
     * The jukebox at {@code pos} stopped playing: if its disc is still in it, the disc played to its end, and the
     * nearest tremor within {@value #CAME} blocks of it (not leaving, not taken by an Awakening) starts to crack it.
     */
    public static void stopped(ServerLevel level, BlockPos pos, List<TremorRuntime> runtimes) {
        if (!(level.getBlockEntity(pos) instanceof JukeboxBlockEntity jukebox) || jukebox.getTheItem().isEmpty()) {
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
        CRACKING.computeIfAbsent(level, l -> new HashMap<>()).putIfAbsent(pos.immutable(), level.getGameTime());
        Tremor.LOGGER.info("Tremor #{} came to the jukebox at {} {} {}: the disc is over, it breaks it ({} blocks off)",
                came.instance(), pos.getX(), pos.getY(), pos.getZ(), String.format(java.util.Locale.ROOT, "%.1f",
                        Math.sqrt(best)));
    }

    public static void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        Map<BlockPos, Long> cracking = CRACKING.get(level);
        if (cracking == null || cracking.isEmpty()) {
            return;
        }
        long now = level.getGameTime();
        for (Iterator<Map.Entry<BlockPos, Long>> it = cracking.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<BlockPos, Long> e = it.next();
            BlockPos pos = e.getKey();
            int breaker = BREAKER - (int) (pos.asLong() & 0xFFFFF);
            long t = now - e.getValue();
            if (!level.isLoaded(pos) || !level.getBlockState(pos).is(Blocks.JUKEBOX)) {
                level.destroyBlockProgress(breaker, pos, -1);
                it.remove();
            } else if (t >= CRACK_TICKS) {
                level.destroyBlockProgress(breaker, pos, -1);
                level.playSound(null, pos, TremorSounds.CRACK.get(), SoundSource.HOSTILE, 1.0F, 1.3F);
                level.destroyBlock(pos, true); // the jukebox drops, and its disc pops out of it
                it.remove();
            } else {
                level.destroyBlockProgress(breaker, pos, (int) (t * 10 / CRACK_TICKS));
            }
        }
    }

    public static void onServerStopped(net.neoforged.neoforge.event.server.ServerStoppedEvent event) {
        CRACKING.clear();
    }
}
