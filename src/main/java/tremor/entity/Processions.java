package tremor.entity;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraftforge.event.server.ServerStoppedEvent;
import tremor.Tremor;
import tremor.core.behavior.Procession;
import tremor.core.behavior.Stage;
import tremor.core.math.Vec3;
import tremor.core.graph.SurfaceGraph;
import net.minecraftforge.event.TickEvent;

/**
 * The procession (the owner, 2026-12-10: «и шествие неплохо», of «Раз в несколько игровых дней на закате три-пять холмов
 * идут цепочкой через равнину к логову. Пойдёшь следом — найдёшь логово, встанешь на пути — плохо»). At dusk, once in
 * some days ({@link Procession#due}), near a player in the overworld out under the open sky with a living lair
 * {@value Procession#LAIR_LEAST} to {@value Procession#LAIR_MOST} blocks off, three to five calm tremors rise on open
 * ground {@value Procession#START_LEAST} to {@value Procession#START_MOST} blocks from the player, one
 * {@value Procession#SPACING} blocks behind another, where their way to the lair passes the player
 * {@value Procession#PASS_LEAST} to {@value Procession#PASS_MOST} blocks off ({@link Procession#suits}), and go to its
 * mouth; there each goes under. They are tremors as any other (natural: they leave by themselves if left alone): one that
 * hears something it would turn to leaves the chain and does as any would ({@link TremorMind#heard}). In memory; server
 * thread only, ticked by {@link #onLevelTick}; {@code /tremor procession} starts one at once.
 */
public final class Processions {
    /** Ticks between two looks at the chains. */
    private static final int EVERY = 20;
    /** Places tried for where a chain rises. */
    private static final int TRIES = 48;
    /** A hill that lost its way (its order ended short of the mouth) is sent on this many times, then let go. */
    private static final int SENT = 5;
    /** A hill whose order ended this near the mouth (blocks, across) is as near as it gets: it goes under there. */
    private static final double NEAR_ENOUGH = 8;

    private static final class Walk {
        final BlockPos mouth;
        int sent;

        Walk(BlockPos mouth) {
            this.mouth = mouth;
        }
    }

    private static final Map<TremorEntity, Walk> WALKING = new WeakHashMap<>();
    /** The day of the last procession, and the last day looked at, in the overworld. */
    private static long lastDay = Long.MIN_VALUE / 2, lookedDay = Long.MIN_VALUE;

    private Processions() {
    }

    public static void onLevelTick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        if (!(event.level instanceof ServerLevel level) || level.dimension() != Level.OVERWORLD
                || level.getGameTime() % EVERY != 0) {
            return;
        }
        long time = level.getDayTime(), day = Math.floorDiv(time, 24000L);
        if (Procession.dusk(Math.floorMod(time, 24000L)) && day != lookedDay) {
            lookedDay = day;
            if (Procession.due(day - lastDay, level.random.nextDouble()) && !tremor.TremorSwitch.off(level)
                    && !tremor.TremorSwitch.peaceful(level)) {
                List<ServerPlayer> players = new ArrayList<>(level.players());
                Collections.shuffle(players, new java.util.Random(level.random.nextLong()));
                for (ServerPlayer player : players) {
                    if (!player.isSpectator() && !player.isCreative() && start(level, player) != null) {
                        lastDay = day;
                        break;
                    }
                }
            }
        }
        walk(level);
    }

    /**
     * A procession near {@code player} now, if there is a living lair and open ground for it: what it is, for the log
     * and a command; null if none fits.
     */
    public static String start(ServerLevel level, ServerPlayer player) {
        return start(level, player, Double.NaN, Double.NaN);
    }

    /**
     * {@link #start(ServerLevel, ServerPlayer)}, rising at {@code fromX, fromZ} if those are numbers (a command's, for
     * tests and films: whether the way suits the player is not asked then).
     */
    public static String start(ServerLevel level, ServerPlayer player, double fromX, double fromZ) {
        boolean given = !Double.isNaN(fromX) && !Double.isNaN(fromZ);
        double px = player.getX(), pz = player.getZ();
        if (level.dimension() != Level.OVERWORLD || !level.canSeeSky(player.blockPosition().above())) {
            return null; // not out on the open ground
        }
        BlockPos mouth = null;
        double best = Double.MAX_VALUE;
        for (BlockPos m : tremor.lair.WorldLairs.livingMouths(level, px, pz, (int) Procession.LAIR_MOST)) {
            double d = Math.hypot(m.getX() + 0.5 - px, m.getZ() + 0.5 - pz);
            if (d >= Procession.LAIR_LEAST && d <= Procession.LAIR_MOST && d < best) {
                best = d;
                mouth = m;
            }
        }
        if (mouth == null) {
            return null;
        }
        RandomSource random = level.random;
        double mx = mouth.getX() + 0.5, mz = mouth.getZ() + 0.5;
        for (int i = 0; i < (given ? 1 : TRIES); i++) {
            double angle = random.nextDouble() * 2 * Math.PI;
            double r = Procession.START_LEAST + random.nextDouble() * (Procession.START_MOST - Procession.START_LEAST);
            double sx = given ? fromX : px + Math.cos(angle) * r, sz = given ? fromZ : pz + Math.sin(angle) * r;
            if (!given && !Procession.suits(px, pz, sx, sz, mx, mz)) {
                continue;
            }
            double back = Math.hypot(sx - mx, sz - mz), ux = (sx - mx) / back, uz = (sz - mz) / back;
            int count = Procession.FEWEST + random.nextInt(Procession.MOST - Procession.FEWEST + 1);
            List<BlockPos> places = new ArrayList<>();
            for (int k = 0; k < count && places != null; k++) {
                // Each behind the one before, a little off the line: a chain, not a row of posts.
                double side = (random.nextDouble() - 0.5) * 2;
                BlockPos at = open(level, sx + ux * Procession.SPACING * k - uz * side,
                        sz + uz * Procession.SPACING * k + ux * side);
                if (at == null) {
                    places = null;
                } else {
                    places.add(at);
                }
            }
            if (places == null) {
                continue;
            }
            int risen = 0;
            for (BlockPos at : places) {
                TremorEntity entity = TremorManager.spawn(level, at, true, false);
                if (entity != null) {
                    WALKING.put(entity, new Walk(mouth));
                    send(level, entity, WALKING.get(entity));
                    risen++;
                }
            }
            if (risen == 0) {
                return null;
            }
            String what = String.format(Locale.ROOT, "a procession of %d hills rises at %d %d and goes to the lair whose "
                            + "mouth is at %d %d %d (%.0f blocks), passing %s %.0f blocks off", risen, places.get(0).getX(),
                    places.get(0).getZ(), mouth.getX(), mouth.getY(), mouth.getZ(), back,
                    player.getName().getString(), Procession.passes(px, pz, sx, sz, mx, mz));
            Tremor.LOGGER.info("In {}, {}", level.dimension().location(), what);
            return what;
        }
        return null;
    }

    /** The hills that walk in a procession now. */
    static List<TremorEntity> walkers() {
        return List.copyOf(WALKING.keySet());
    }

    /** Whether {@code entity} walks in a procession. */
    static boolean walking(TremorEntity entity) {
        return WALKING.containsKey(entity);
    }

    /** {@code entity} leaves its procession ({@code why}): from now on a tremor as any other. */
    static void release(TremorEntity entity, String why) {
        if (WALKING.remove(entity) != null) {
            Tremor.LOGGER.info("Tremor #{} leaves its procession: {}", entity.instance(), why);
        }
    }

    /** The chains go on: a hill at the mouth goes under; one whose order ended is sent on, or let go at last. */
    private static void walk(ServerLevel level) {
        for (Iterator<Map.Entry<TremorEntity, Walk>> it = WALKING.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<TremorEntity, Walk> e = it.next();
            TremorEntity entity = e.getKey();
            Walk walk = e.getValue();
            TremorRuntime runtime = TremorManager.byInstance(level, entity.instance());
            if (runtime == null || runtime.entity() != entity || entity.leaving() || entity.absorbed()) {
                it.remove();
                continue;
            }
            Vec3 c = entity.crawler().position();
            double off = Math.hypot(c.x() - (walk.mouth.getX() + 0.5), c.z() - (walk.mouth.getZ() + 0.5));
            boolean ordered = entity.targetKind() == TremorEntity.TargetKind.MANUAL;
            if (off <= Procession.UNDER || !ordered && off <= NEAR_ENOUGH) {
                it.remove();
                runtime.leave("its procession came to the lair: it goes under");
            } else if (entity.stage() != Stage.DORMANT) {
                it.remove(); // it turned to something: a tremor as any other
                Tremor.LOGGER.info("Tremor #{} leaves its procession: it is {} now", entity.instance(),
                        entity.stage().name().toLowerCase(Locale.ROOT));
                runtime.stop();
            } else if (!ordered && !send(level, entity, walk)) {
                it.remove();
                Tremor.LOGGER.info("Tremor #{} leaves its procession: it lost its way", entity.instance());
            }
        }
    }

    /** Sends {@code entity} on to the mouth; false once it has been sent {@value #SENT} times, or cannot go. */
    private static boolean send(ServerLevel level, TremorEntity entity, Walk walk) {
        TremorRuntime runtime = TremorManager.byInstance(level, entity.instance());
        if (runtime == null || ++walk.sent > SENT) {
            return false;
        }
        long goal = runtime.snap(walk.mouth);
        return goal != SurfaceGraph.NO_NODE && runtime.moveTo(goal, null);
    }

    /**
     * The open ground at {@code x, z}: the first air over the ground there, the ground solid (no water, lava or
     * leaves) and under the open sky; null if not, or not loaded.
     */
    static BlockPos open(ServerLevel level, double x, double z) {
        int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
        if (!level.isLoaded(new BlockPos(bx, level.getMinBuildHeight(), bz))) {
            return null;
        }
        BlockPos at = new BlockPos(bx, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, bx, bz), bz);
        BlockState ground = level.getBlockState(at.below());
        return ground.getFluidState().isEmpty() && !ground.is(BlockTags.LEAVES) && ground.isSolid()
                && level.canSeeSky(at) ? at : null;
    }

    public static void onServerStopped(ServerStoppedEvent event) {
        WALKING.clear();
        lastDay = Long.MIN_VALUE / 2;
        lookedDay = Long.MIN_VALUE;
    }
}
