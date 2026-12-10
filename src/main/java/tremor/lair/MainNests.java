package tremor.lair;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.stats.Stats;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.gameevent.GameEvent;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.Tags;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import tremor.Tremor;
import tremor.core.lair.LairShape;
import tremor.core.lair.MainNest;
import tremor.core.lair.NestDrag;
import tremor.core.shape.NestStrand;
import tremor.lair.WorldLairData.Lair;
import tremor.network.TremorNestPayload;

/**
 * The main nests of a sleeping world lair's caves ({@link MainNest}) as the server rules them (the owner, 2026-12-03,
 * on the lead's «лоза идёт на звук»: «звучит интересно и непонятно. в целом можешь пробовать»). Its strands hear as the
 * sleepers do ({@link tremor.core.hearing.Hearing#perceived}), from over its middle, but more keenly ({@link #KEEN})
 * and no farther than {@link #HEARS}, waking nothing: a sound heard sends one strand creeping out over the rock toward
 * it ({@link NestStrand}), a block a second; there it lies listening for {@link #LISTEN} ticks; a new sound sends it on
 * from where its tip is; in the quiet it draws back into the nest. Shears on a face it lies on cut it there
 * ({@link #cut}): the part from the cut to its tip dies and drops lair vine ({@link MainNest#vine}), the rest draws back.
 * Its tip reaching a player takes them ({@link #grab}) as a film ({@link NestDrag}): it coils round their legs, draws
 * back to its nest pulling them feet first over the floor (their own client moves their body, this only follows), its
 * tentacles hang them head down by the feet; struck through ({@link #strike}) they drop free. Hung {@link NestDrag#WAKE}
 * ticks and not free while another player is in the lair ({@link #company}), the whole cave wakes: each sleeper of it
 * stirs and lets a small one out at them; the raid does not begin. Alone, only its tentacles and snakes deal with
 * them. A nest puts out up to {@link MainNest#STRANDS} strands at once, each to its own sound
 * ({@link MainNest#sent}) with its own way, catch, cut and growing back; they keep off each other's cells
 * ({@link MainNest#avoid}) and hang whoever they take apart ({@link NestDrag#APART}). While the lair sleeps, and in its
 * closing, where a strand only clings ({@link #clings}).
 */
public final class MainNests {
    /**
     * A nest hears a sound perceived at this share of the threshold a sleeper hears at: some three times as keenly
     * (a dropped thing or a footstep from across its cave; a sleeper hears a footstep some 7 blocks off, a thing landing
     * some 11), and none farther than this (blocks).
     */
    static final double KEEN = 0.35, HEARS = 24;
    /** It lies listening where it got to for this long (ticks); it lets go of one hung this long at most and not free. */
    static final int LISTEN = 120, HUNG_MOST = 1200;
    /** The held player's client must have brought them this near where the drag ends (blocks across), else it lets go. */
    static final double ARRIVED = 2.5;
    /** Strikes count from this near the feet hung (blocks): another player's too. */
    static final double STRIKE_REACH = 6;
    /** A player whose middle is this near its tip (blocks, across: the tip under their feet) is taken, and up to this much above or below it. */
    static final double GRAB = 0.5, GRAB_UP = 1.1, GRAB_DOWN = 0.6;
    /** At full anger it takes one this much farther across (it lunges: a runner it chases close is had) and higher (a sprint-jumper in the air). */
    static final double GRAB_ANGRY = 1.0, GRAB_UP_ANGRY = 0.45;
    /** A sound this near where it is sent already sends it nowhere new (it listens on). */
    static final double SAME = 1.5;
    /** It is told now and then while out, for whoever comes near (ticks). */
    static final int TELL_EVERY = 40;
    /** A strand out looks this often whether the ground under its way is as it was ({@link #relay}). */
    static final int RELAY_EVERY = 4;
    /** Cut, it hears nothing for this long (ticks): the vine it gave falling by it sends it out no more. */
    static final int CUT_DEAF = 60;
    /**
     * Having let one go, it hears nothing and takes them with no strand for this long (ticks), counted from when they
     * are up; was {@link #CUT_DEAF}. The owner, 2026-12-08: «чуть больше давать промежуток времени после отпускания
     * игрока».
     */
    static final int FREE_DEAF = 200;
    /**
     * A nest's anger (0 calm .. 1): each sound it hears adds {@link #ANGER_SOUND} (twice as much for a sound twice as
     * loud as it hears, at most), a player getting free of it {@link #ANGER_FREE}, a strand of it cut
     * {@link #ANGER_CUT}; after {@link MainNest#QUIET} ticks without any it falls by {@link MainNest#CALMS} a tick (from
     * full to calm in some 33 s more). The owner, 2026-12-04: «чем больше агришь гнездо, тем оно чуть сильнее бьёт, чуть
     * более больше хп, чуть быстрее ловит и восстанавливается» (its strikes, its heart's life and its healing come with
     * the tulip).
     */
    static final double ANGER_SOUND = 0.04, ANGER_FREE = 0.3, ANGER_CUT = 0.35, ANGER_HEART = 0.1;
    /** A quiet stroke at its heart ({@link tremor.core.lair.NestHeart#QUIET}) angers it this much more. */
    static final double ANGER_QUIET = 0.5;

    /** One strand of a nest as the server has it. */
    static final class Nest {
        final int cave;
        /**
         * Which of its nest's strands it is ({@link MainNest#STRANDS}), and its nest's first: what the nest has as a
         * whole (whether it lives, its anger, its deafness) is kept there.
         */
        final int which;
        final Nest first;
        final int[] at;
        final long seed;
        int phase = MainNest.REST;
        /** How far out its tip is (blocks of way), its way, and the sounds it was sent to ({x, y, z, from} each). */
        double tip;
        NestStrand.Way way;
        final List<int[]> legs = new ArrayList<>();
        /** When it began what it does, the part cut off it last (cut below 0: none), who it holds, when it took hold. */
        long since;
        float cut = -1, cutEnd, haulAt = -1;
        long cutAt, deafUntil;
        UUID held;
        long holdAt = Long.MIN_VALUE;
        /** The film of who it holds: its timeline, the tentacles struck so far, when the last went through, the cave woken. */
        NestDrag drag;
        int hits;
        long freeAt = -1;
        boolean woke;
        final java.util.Map<UUID, Long> struckAt = new java.util.HashMap<>();
        /**
         * Kept on its nest's first alone: whether the nest lives (a dead nest hears nothing and puts out no strand), the
         * one place its pocket, built later, sets; how angry it was ({@link #anger}) when last angered, then; and till
         * when it hears nothing ({@code deafUntil}).
         */
        boolean alive = true;
        double anger;
        long angerAt;
        /**
         * Kept on its nest's first alone: where its breath stood when it was last angered ({@link #angerAt}: it breathes
         * on from there as angry as it is, {@link tremor.core.lair.NestRoots#breath}), and the time of that its clients
         * were last told; how it died ({@link tremor.core.lair.NestHeart#STRUCK}...); when a horn or a bell last flared
         * its tulip open (Long.MIN_VALUE: never).
         */
        double breathFrom;
        long breathTold = Long.MIN_VALUE;
        int death;
        long flared = Long.MIN_VALUE;
        /**
         * Kept on its nest's first alone: its heart's life ({@link tremor.core.lair.NestHeart}; NaN: whole), when it was
         * last struck, and how fast it was last told to heal (NaN: not told yet).
         */
        double heart = Double.NaN;
        long heartStruck = Long.MIN_VALUE;
        float heartTold = Float.NaN;
        /**
         * Kept on its nest's first alone: its tulip's snakes ({@link tremor.core.lair.NestSnake}): when it opened (its
         * snakes rise from then; Long.MIN_VALUE: shut), each snake's strikes taken, when its strike began, at whom, where
         * it lunges, its next strike no sooner, when it last dodged; and who struck its heart or a snake, when.
         */
        long opened = Long.MIN_VALUE;
        /** Kept on its nest's first alone: when it died (Long.MIN_VALUE: it lives), kept with the lair too. */
        long died = Long.MIN_VALUE;
        int snakeHits;
        final long[] snakeAt = {Long.MIN_VALUE, Long.MIN_VALUE, Long.MIN_VALUE}, snakeNext = new long[3],
                snakeDodge = {Long.MIN_VALUE, Long.MIN_VALUE, Long.MIN_VALUE},
                snakeReel = {Long.MIN_VALUE, Long.MIN_VALUE, Long.MIN_VALUE}, snakeCut = {Long.MIN_VALUE, Long.MIN_VALUE, Long.MIN_VALUE};
        final int[] snakeAim = {-1, -1, -1};
        final net.minecraft.world.phys.Vec3[] snakeTo = new net.minecraft.world.phys.Vec3[3];
        final java.util.Map<UUID, Long> provoked = new java.util.HashMap<>();
        /** The strand out now creeps at this pace (blocks a tick) and feels its way this much: as angry as it was sent. */
        double rate = MainNest.OUT_SPEED, feels = 1;
        /** It draws back at this pace (blocks a tick): hurried once its heart is struck while it is out. */
        double backRate = MainNest.BACK_SPEED;
        /** Kept on its nest's first alone: when it last heard a sound of each player (who it has noticed). */
        final java.util.Map<UUID, Long> noticed = new java.util.HashMap<>();
        /** Kept on its nest's first alone: till when each player it let go of is not taken again ({@link #FREE_DEAF}). */
        final java.util.Map<UUID, Long> spared = new java.util.HashMap<>();
        /** Kept on its nest's first alone: stunned by a resonance arrow till then, its last stun's start (Long.MIN_VALUE: none). */
        long stunUntil = Long.MIN_VALUE, stunAt = Long.MIN_VALUE;
        /** Kept on its nest's first alone: flinching till then, its tulip held open, the one it held just cut free ({@link #flinch}). */
        long flinchUntil = Long.MIN_VALUE;
        /** The last hit on the body it hangs: when (Long.MIN_VALUE: none), its push the way the body goes (knockback). */
        long swayAt = Long.MIN_VALUE;
        float swayX, swayZ;
        /** When it last squeezed the body it hangs, for a blow at its heart by someone else ({@link #squeeze}; Long.MIN_VALUE: never). */
        long squeezeAt = Long.MIN_VALUE;
        /**
         * Kept on its nest's first alone: its tulip as built from its seed, the roots its clients draw
         * ({@link tremor.core.lair.NestRoots}); whether they stand loose now; each root's state (in the rock, pulled out,
         * tied) and when it last changed (Long.MIN_VALUE: never).
         */
        final tremor.core.lair.TulipShape tulip;
        boolean loose;
        final int[] rootState = new int[tremor.core.lair.NestRoots.MOST];
        final long[] rootAt = {Long.MIN_VALUE, Long.MIN_VALUE, Long.MIN_VALUE, Long.MIN_VALUE, Long.MIN_VALUE};
        /**
         * Kept on its nest's first alone, its roots pulled at ({@link #pull}): how far each is drawn out of the floor
         * (lumps), the way it is drawn out toward (radians round from +x, toward who pulls), when it last jerked back
         * (Long.MIN_VALUE: never); who last held it and when (a hold counts on while it is told every few ticks); the
         * nest's wrong pulls in a row; when the next root pulled out grows back while it is shut (Long.MIN_VALUE: not
         * shut); who has pulled its roots out.
         */
        final float[] rootPull = new float[tremor.core.lair.NestRoots.MOST], rootYaw = new float[tremor.core.lair.NestRoots.MOST];
        final long[] rootJerk = {Long.MIN_VALUE, Long.MIN_VALUE, Long.MIN_VALUE, Long.MIN_VALUE, Long.MIN_VALUE},
                rootHeld = new long[tremor.core.lair.NestRoots.MOST];
        final UUID[] rootBy = new UUID[tremor.core.lair.NestRoots.MOST];
        int wrongPulls;
        long rootNext = Long.MIN_VALUE;
        final java.util.Set<UUID> pulledBy = new java.util.HashSet<>();
        /**
         * Kept on its nest's first alone, its roots tied ({@link #tie}): how far each is wound round (0..1); who has tied
         * its roots; when the next tie tears while its roots are drawn back (Long.MIN_VALUE: not drawn back); when its last
         * root was tied, the tulip dying from then (Long.MIN_VALUE: not).
         */
        final float[] rootTie = new float[tremor.core.lair.NestRoots.MOST];
        final java.util.Set<UUID> tiedBy = new java.util.HashSet<>();
        long tearNext = Long.MIN_VALUE, strangled = Long.MIN_VALUE;

        Nest(LairShape shape, long seed, int cave, int which, Nest first) {
            this.cave = cave;
            this.which = which;
            this.first = first == null ? this : first;
            at = first == null ? MainNest.at(shape, cave) : first.at;
            this.seed = MainNest.seed(seed, cave, which);
            tulip = first == null ? new tremor.core.lair.TulipShape(this.seed) : null;
            breathFrom = tremor.core.lair.NestRoots.start(this.seed);
        }
    }

    private MainNests() {
    }

    static void register(IEventBus game) {
        game.addListener(MainNests::onRightClickBlock);
        game.addListener(MainNests::onKnockBack);
        game.addListener(MainNests::onGameEvent);
    }

    /**
     * The strands of the nests of {@code live}'s caves, cave c's {@link MainNest#STRANDS} from c times as many, the
     * heart's none (null there).
     */
    static Nest[] nests(Lair lair, WorldLairs.Live live) {
        if (live.nests == null) {
            Nest[] nests = new Nest[live.shape.chambers.size() * MainNest.STRANDS];
            for (int c = 0; c < live.shape.chambers.size(); c++) {
                for (int k = 0; k < MainNest.STRANDS && !live.shape.chambers.get(c).heart; k++) {
                    nests[c * MainNest.STRANDS + k] = new Nest(live.shape, lair.seed, c, k, nests[c * MainNest.STRANDS]);
                }
                long died = lair.nestDied(c);
                if (nests[c * MainNest.STRANDS] != null && died != Long.MIN_VALUE) {
                    nests[c * MainNest.STRANDS].alive = false; // killed before: dead till it grows back (hearts)
                    nests[c * MainNest.STRANDS].died = died;
                }
            }
            live.nests = nests;
        }
        return live.nests;
    }

    /** Each tick of a sleeping lair someone is near: each nest's heart, each strand on as it goes. */
    static void tick(ServerLevel level, Lair lair, WorldLairs.Live live, long now) {
        boolean closing = closing(live);
        hearts(level, lair, live, nests(lair, live), live.phase == WorldLairs.Phase.ASLEEP && !closing, now);
        for (Nest nest : nests(lair, live)) {
            if (nest == null || nest.phase == MainNest.REST) {
                continue;
            }
            if (now < nest.first.stunUntil && (nest.phase == MainNest.OUT || nest.phase == MainNest.LIE
                    || nest.phase == MainNest.BACK)) {
                if (nest.phase == MainNest.LIE) {
                    nest.since++; // stunned: it stops where it is, its listening too
                }
                continue;
            }
            if (live.phase != WorldLairs.Phase.ASLEEP && !closing || closing && buried(level, lair, nest)) {
                if (nest.phase == MainNest.CLING) { // the closing over, or its cave filled: it lets go
                    unclings(level, lair, nest, level.getPlayerByUUID(nest.held) instanceof ServerPlayer p ? p : null, now,
                            "worldlair: NEST TORN");
                }
                continue;
            }
            if ((nest.phase == MainNest.OUT || nest.phase == MainNest.LIE || nest.phase == MainNest.BACK)
                    && (now + nest.which) % RELAY_EVERY == 0) {
                relay(level, lair, live, nest, now);
            }
            switch (nest.phase) {
                case MainNest.OUT -> {
                    nest.tip = Math.min(nest.way.length(), nest.tip + nest.rate * MainNest.crept(nest.seed, now, now + 1, nest.feels));
                    if (nest.tip >= nest.way.length()) {
                        phase(level, lair, nest, MainNest.LIE, now);
                    } else if ((now - nest.since) % 16 == 0) {
                        double[] p = nest.way.point(nest.tip);
                        level.playSound(null, lair.x + p[0], lair.y + p[1], lair.z + p[2],
                                tremor.sound.TremorSounds.CRAWLER_CREEP.get(), SoundSource.HOSTILE, 0.3F, 1.35F);
                    }
                    reaches(level, lair, live, nest, now);
                }
                case MainNest.LIE -> {
                    if (now - nest.since >= LISTEN) {
                        phase(level, lair, nest, MainNest.BACK, now);
                    }
                    reaches(level, lair, live, nest, now);
                }
                case MainNest.BACK -> {
                    nest.tip = Math.max(0, nest.tip - nest.backRate);
                    if (nest.tip <= 0) {
                        nest.legs.clear();
                        nest.way = null;
                        nest.backRate = MainNest.BACK_SPEED;
                        phase(level, lair, nest, MainNest.REST, now);
                    }
                }
                case MainNest.HOLD -> hold(level, lair, live, nest, now);
                case MainNest.CLING -> clinging(level, lair, nest, now);
                default -> {
                }
            }
            if (nest.phase != MainNest.REST && (now - nest.since) % TELL_EVERY == TELL_EVERY - 1) {
                tell(level, lair, nest, now);
            }
        }
    }

    /**
     * Whether the ground under the way of {@code nest}'s strand (out, lying or drawing back) is as it was
     * ({@link NestStrand.Way#holds}): a block broken under it or put on it since, its way is laid anew over the ground as
     * it is now, from the sounds it was sent to (as each client lays it); its tip no farther along it than where the new
     * way parts from the old (its clients let the rest wither), and it creeps on from there to its new end. The owner,
     * 2026-12-05, on a strand creeping on torn over a hole: «возможно ли чтоб он попробовал доползти до места где
     * оборвался чтоб продолжить путь потом?».
     */
    private static void relay(ServerLevel level, Lair lair, WorldLairs.Live live, Nest nest, long now) {
        if (nest.way == null || nest.legs.isEmpty() || nest.way.holds(NestGround.of(level, live.shape, lair.x, lair.y, lair.z))) {
            return;
        }
        long began = System.nanoTime();
        NestStrand.Way old = nest.way;
        nest.way = MainNest.way(NestGround.of(level, live.shape, lair.x, lair.y, lair.z), nest.at, legs(nest), nest.seed,
                MainNest.avoid(nest.at, others(live.nests, nest)));
        double was = old.length(), keep = NestStrand.Way.same(old, nest.way);
        nest.tip = Math.min(nest.tip, Math.min(keep, nest.way.length())); // back to where the ways part, on from there
        Tremor.LOGGER.info("Lair #{}: the ground under strand {} of cave {}'s main nest changed: its way laid anew, {} blocks (it was {}), "
                        + "the same for {}, its tip {} along ({} ms)", lair.id, nest.which + 1, nest.cave + 1,
                String.format(Locale.ROOT, "%.1f", nest.way.length()), String.format(Locale.ROOT, "%.1f", was),
                String.format(Locale.ROOT, "%.1f", keep), String.format(Locale.ROOT, "%.1f", nest.tip),
                String.format(Locale.ROOT, "%.2f", (System.nanoTime() - began) / 1e6));
        WorldLairs.status(level, "worldlair: NEST STRAND LAID ANEW");
        if (nest.phase == MainNest.LIE && nest.tip < nest.way.length() - 0.05) {
            phase(level, lair, nest, MainNest.OUT, now); // on to its new end: down into the hole and out, over the block
        } else {
            tell(level, lair, nest, now);
        }
    }

    /** {@code nest} begins {@code phase} now, its players told. */
    private static void phase(ServerLevel level, Lair lair, Nest nest, int phase, long now) {
        nest.phase = phase;
        nest.since = now;
        tell(level, lair, nest, now);
        WorldLairs.status(level, "worldlair: NEST " + (phase == MainNest.REST ? "REST" : phase == MainNest.OUT ? "OUT"
                : phase == MainNest.LIE ? "LIE" : phase == MainNest.BACK ? "BACK" : phase == MainNest.CLING ? "CLING" : "HOLD"));
    }

    /** A lair's sleep is over (its raid began) or nobody is near: its strands let go of whoever they hold. */
    static void drop(ServerLevel level, WorldLairs.Live live) {
        if (live.nests == null) {
            return;
        }
        Lair lair = WorldLairs.lair(level, live.id);
        long now = level.getGameTime();
        for (Nest nest : live.nests) {
            if (nest != null && nest.phase == MainNest.HOLD && level.getPlayerByUUID(nest.held) instanceof ServerPlayer p) {
                tremor.awakening.Root.grip(p, false);
            }
            if (nest != null && nest.phase == MainNest.CLING && level.getPlayerByUUID(nest.held) instanceof ServerPlayer p) {
                slowed(p, false);
            }
            if (nest != null && nest.phase != MainNest.REST && lair != null) {
                nest.tip = tip(nest, now);
                nest.held = null;
                nest.phase = MainNest.BACK; // its clients draw it back in; the server lets it finish in the closing
                tell(level, lair, nest, now);
            }
        }
        // The nests themselves are kept with the lair: whether each lives ({@link Nest#alive}) holds into its closing.
    }

    /**
     * Whether {@code live} is closing (its avalanche: from the node taken till the lair is shut,
     * {@code WorldLairs#front}): its living nests' strands then only cling ({@link #clings}).
     */
    static boolean closing(WorldLairs.Live live) {
        return WorldLairs.front(live, 0) > 0;
    }

    /** Whether the closing has filled {@code nest}'s cave where it sits: it does nothing more. */
    private static boolean buried(ServerLevel level, Lair lair, Nest nest) {
        return !level.getBlockState(new net.minecraft.core.BlockPos(lair.x + nest.at[0], lair.y + nest.at[1],
                lair.z + nest.at[2])).isAir();
    }

    // ---- its anger ----

    /** How angry the nest of strand {@code nest} is at {@code now} (0 calm .. 1), as it fell back since last angered. The tulip reads it. */
    static double anger(Nest nest, long now) {
        return MainNest.anger(nest.first.anger, nest.first.angerAt, now);
    }

    /** Where the breath of the nest of strand {@code nest} is at {@code now} ({@link tremor.core.lair.NestRoots#breath}). */
    static double breath(Nest nest, double now) {
        Nest n = nest.first;
        return tremor.core.lair.NestRoots.breath(n.breathFrom, n.angerAt, n.anger, now);
    }

    /** The nest of {@code first} angered to {@code anger} at {@code now}: its breath goes on from where it stands, as angry as that. */
    private static void angered(Nest first, double anger, long now) {
        first.breathFrom = breath(first, now);
        first.anger = anger;
        first.angerAt = now;
    }

    /**
     * For tests (/tremor worldlair nest n anger percent): the main nest of {@code cave} at {@code percent} of its full
     * anger as if angered now, whoever its strands hold let go and they at rest at once, deaf for {@link #CUT_DEAF}
     * ticks so a test can put a player in place before it listens. False: that cave has none.
     */
    static boolean anger(ServerLevel level, Lair lair, WorldLairs.Live live, int cave, int percent) {
        Nest[] nests = nests(lair, live);
        int c = cave * MainNest.STRANDS;
        if (cave < 0 || c >= nests.length || nests[c] == null) {
            return false;
        }
        long now = level.getGameTime();
        angered(nests[c], percent / 100.0, now);
        nests[c].deafUntil = now + CUT_DEAF;
        for (int k = 0; k < MainNest.STRANDS; k++) {
            Nest nest = nests[c + k];
            if (nest.phase == MainNest.HOLD && level.getPlayerByUUID(nest.held) instanceof ServerPlayer p) {
                tremor.awakening.Root.grip(p, false);
            }
            if (nest.phase == MainNest.CLING && level.getPlayerByUUID(nest.held) instanceof ServerPlayer p) {
                slowed(p, false);
            }
            boolean resting = nest.phase == MainNest.REST;
            nest.held = null;
            nest.legs.clear();
            nest.way = null;
            nest.tip = 0;
            if (k == 0 || !resting) {
                phase(level, lair, nest, MainNest.REST, now);
            }
        }
        return true;
    }

    /** The nest of strand {@code nest} angered by {@code by} at {@code now} (its heart struck, later: the tulip angers it here too). */
    static void anger(Nest nest, double by, long now) {
        angered(nest.first, Math.min(1, anger(nest, now) + by), now);
    }

    // ---- the heart ----

    /**
     * Whether the tulip of the nest whose first strand is {@code nests[c]} stands open now: a strand of it has dragged
     * someone to it and holds them, and it has stood open {@link tremor.core.lair.NestHeart#OPEN} ticks (its heart seen);
     * or it flinches, the one it held just cut free ({@link #flinch}).
     */
    static boolean open(Nest[] nests, int c, long now) {
        if (nests[c] != null && now < nests[c].flinchUntil) {
            return true;
        }
        for (int k = 0; k < MainNest.STRANDS; k++) {
            Nest n = nests[c + k];
            if (n != null && n.phase == MainNest.HOLD && n.drag != null
                    && now - n.holdAt >= n.drag.end() + tremor.core.lair.NestHeart.OPEN) {
                return true;
            }
        }
        return false;
    }

    /**
     * Whether the tulip of the nest whose first strand is {@code nests[c]} stands ajar: a strand of it is out (creeping,
     * lying or drawing back), none holding anyone; its heart, risen into the gap, can be struck.
     */
    static boolean ajar(Nest[] nests, int c) {
        boolean out = false;
        for (int k = 0; k < MainNest.STRANDS; k++) {
            Nest n = nests[c + k];
            if (n != null && (n.phase == MainNest.HOLD || n.phase == MainNest.CLING)) {
                return false;
            }
            out |= n != null && (n.phase == MainNest.OUT || n.phase == MainNest.LIE || n.phase == MainNest.BACK);
        }
        return out;
    }

    /** Whether a strand of the nest whose first strand is {@code nests[c]} holds or clings to someone now. */
    private static boolean holding(Nest[] nests, int c) {
        for (int k = 0; k < MainNest.STRANDS; k++) {
            if (nests[c + k] != null && (nests[c + k].phase == MainNest.HOLD || nests[c + k].phase == MainNest.CLING)) {
                return true;
            }
        }
        return false;
    }

    /** Whether something going {@code d} comes into the tulip of {@code nests[c]} through the gap where a strand of it goes out. */
    private static boolean throughGap(Nest[] nests, int c, net.minecraft.world.phys.Vec3 d) {
        double from = Math.atan2(-d.z, -d.x); // the way it came from, round from +x as the strands' bearings
        for (int k = 0; k < MainNest.STRANDS; k++) {
            Nest n = nests[c + k];
            if (n != null && n.phase != MainNest.REST && n.way != null && n.way.size() > 1) {
                double[] p = n.way.point(Math.min(1.4, n.way.length())); // as its clients part the petals over it
                double exit = Math.atan2(p[2] - n.at[2] - 0.5, p[0] - n.at[0] - 0.5);
                if (Math.abs(Math.IEEEremainder(from - exit, 2 * Math.PI)) <= tremor.core.lair.NestHeart.GAP) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Its heart struck while it stands ajar: every strand of the nest of {@code nests[c]} out hurries back ({@link MainNest#HURRY}). */
    private static void hurry(ServerLevel level, Lair lair, Nest[] nests, int c, long now) {
        for (int k = 0; k < MainNest.STRANDS; k++) {
            Nest n = nests[c + k];
            if (n != null && (n.phase == MainNest.OUT || n.phase == MainNest.LIE || n.phase == MainNest.BACK)) {
                n.backRate = MainNest.HURRY;
                phase(level, lair, n, MainNest.BACK, now);
            }
        }
    }

    /**
     * Each tick: each living nest's heart heals while its tulip is shut (not open, nor ajar with a strand out), up to its
     * whole life (more with its anger); a killed one grows back {@link tremor.core.lair.NestHeart#REGROWS} after it died.
     * Its roots loosen or draw back ({@link #loose}) while its lair sleeps ({@code asleep}).
     */
    private static void hearts(ServerLevel level, Lair lair, WorldLairs.Live live, Nest[] nests, boolean asleep, long now) {
        for (int c = 0; c < nests.length; c += MainNest.STRANDS) {
            Nest first = nests[c];
            if (first != null && !first.alive && first.died != Long.MIN_VALUE
                    && now >= first.died + tremor.core.lair.NestHeart.REGROWS) {
                revive(level, lair, first, now);
            }
            if (first != null && !first.alive && Float.isNaN(first.heartTold)) {
                first.heart = 0;
                tellHeart(level, lair, first, 0, now); // killed before (kept with the lair): its clients are told once
            }
            if (first == null || !first.alive) {
                continue;
            }
            if (first.stunUntil == now) { // its stun over: angered as by a stroke, its strands on as they were
                anger(first, ANGER_HEART, now);
                for (int k = 0; k < MainNest.STRANDS; k++) {
                    if (nests[c + k].phase != MainNest.REST) {
                        tell(level, lair, nests[c + k], now);
                    }
                }
            }
            double anger = anger(first, now), most = tremor.core.lair.NestHeart.most(anger);
            if (Double.isNaN(first.heart)) {
                first.heart = most;
            }
            boolean open = open(nests, c, now);
            double heals = open || ajar(nests, c) || first.heart >= most ? 0 : tremor.core.lair.NestHeart.heals(anger);
            first.heart = Math.min(most, first.heart + heals);
            boolean told = (float) heals != first.heartTold;
            if (loose(level, lair, first, asleep && ajar(nests, c) && anger < tremor.core.lair.NestRoots.CALM, now)) {
                told = true;
            }
            if (regrow(level, lair, first, !open && !ajar(nests, c), now)) {
                told = true;
            }
            if (ties(level, lair, live, first, c / MainNest.STRANDS, now)) {
                told = true;
            }
            if (!first.alive) {
                continue; // strangled to death just now
            }
            double was = breath(first, now - 1), is = breath(first, now);
            if (was < 0.5 && is >= 0.5 || is < was) { // for the scripts' timing: the turns of its breath (its roots loose, as before)
                String turn = is < was ? "BREATHES IN" : "BREATHES OUT";
                WorldLairs.status(level, "worldlair: NEST " + (first.cave + 1) + " " + turn);
                if (first.loose) {
                    WorldLairs.status(level, "worldlair: NEST " + turn);
                }
            }
            if (first.breathTold != first.angerAt) { // angered: its breath goes on faster from where it stood
                told = true;
            }
            // Flared open by a horn or a bell, its snakes stay limp in the cup (any already up stay so, not striking).
            boolean cup = open && (first.opened != Long.MIN_VALUE || !flaring(first, now));
            if (cup != (first.opened != Long.MIN_VALUE)) { // its snakes rise out of the cup as it opens, whole again
                first.opened = cup ? now : Long.MIN_VALUE;
                if (cup) {
                    first.snakeHits = 0;
                    for (int i = 0; i < tremor.core.lair.NestSnake.SNAKES; i++) {
                        first.snakeAt[i] = Long.MIN_VALUE;
                        first.snakeReel[i] = Long.MIN_VALUE;
                        first.snakeCut[i] = Long.MIN_VALUE;
                        first.snakeNext[i] = now + tremor.core.lair.NestSnake.RISE + 15L * i + level.random.nextInt(20);
                    }
                }
                told = true;
            }
            if (cup && now >= first.stunUntil && !flaring(first, now) && snakes(level, lair, nests, c, first, now)) {
                told = true; // flinching or flared open by a horn or a bell, they do not strike
            }
            if (told) {
                tellHeart(level, lair, first, heals, now);
            }
        }
    }

    // ---- the roots ----

    /**
     * The roots of the nest of {@code first} loosen ({@code loose}: its tulip ajar, the nest calm and holding nobody, its
     * lair asleep) or draw back into the rock. Whether that changed (its clients to be told).
     */
    /** Whether a horn or a bell holds the tulip of {@code first} flared open now ({@link tremor.core.lair.NestHeart#FLARE}). */
    static boolean flaring(Nest first, long now) {
        return first.flared != Long.MIN_VALUE && now - first.flared < tremor.core.lair.NestHeart.FLARE;
    }

    private static boolean loose(ServerLevel level, Lair lair, Nest first, boolean loose, long now) {
        if (loose == first.loose) {
            return false;
        }
        first.loose = loose;
        for (int i = 0; !loose && i < tremor.core.lair.NestRoots.MOST; i++) {
            if (first.rootState[i] == tremor.core.lair.NestRoots.IN) {
                first.rootPull[i] = 0; // its lumps drawn out sink back with it, a vine half wound falls off
                first.rootTie[i] = 0;
            }
        }
        first.wrongPulls = 0;
        Tremor.LOGGER.info("Lair #{}: the roots of cave {}'s main nest {} ({} anger)", lair.id, first.cave + 1,
                loose ? "loosen, rising out of the rock" : "draw back into the rock", String.format(Locale.ROOT, "%.2f", anger(first, now)));
        WorldLairs.status(level, loose ? "worldlair: NEST ROOTS LOOSE" : "worldlair: NEST ROOTS IN");
        return true;
    }

    /**
     * While the tulip of {@code first} is {@code shut} and alive its roots pulled out grow back into the rock, one in
     * {@link tremor.core.lair.NestRoots#REGROW} ticks from its shutting. Whether one did (its clients to be told).
     */
    private static boolean regrow(ServerLevel level, Lair lair, Nest first, boolean shut, long now) {
        if (!shut) {
            first.rootNext = Long.MIN_VALUE;
            return false;
        }
        if (first.rootNext == Long.MIN_VALUE) {
            first.rootNext = now + tremor.core.lair.NestRoots.REGROW;
        }
        if (now < first.rootNext) {
            return false;
        }
        first.rootNext = now + tremor.core.lair.NestRoots.REGROW;
        for (int i = 0; i < tremor.core.lair.NestRoots.count(first.tulip); i++) {
            if (first.rootState[i] == tremor.core.lair.NestRoots.OUT) {
                first.rootState[i] = tremor.core.lair.NestRoots.IN;
                first.rootPull[i] = 0;
                first.rootAt[i] = now;
                Tremor.LOGGER.info("Lair #{}: root {} of cave {}'s main nest grows back into the rock", lair.id, i + 1, first.cave + 1);
                WorldLairs.status(level, "worldlair: NEST ROOT GROWS BACK");
                return true;
            }
        }
        return false;
    }

    /** Where root {@code i} of the nest of {@code first} lies (world): its middle lump. */
    private static net.minecraft.world.phys.Vec3 rootAt(Lair lair, Nest first, int i) {
        double[] r = tremor.core.lair.NestRoots.at(first.tulip, i);
        return new net.minecraft.world.phys.Vec3(lair.x + first.at[0] + 0.5 + r[0], lair.y + first.at[1] + Math.max(0, r[1]),
                lair.z + first.at[2] + 0.5 + r[2]);
    }

    /**
     * {@code player}'s client tells of their hold on root {@code i} of the nest of {@code cave} (use held on it, told
     * every few ticks): with an empty hand they pull it ({@link #pull}). Counted only while its roots are loose and it is
     * in the rock, the player within {@link tremor.core.lair.NestRoots#REACH} of it.
     */
    private static void root(ServerLevel level, Lair lair, WorldLairs.Live live, int cave, int i, ServerPlayer player, long now) {
        Nest first = live.nests[cave * MainNest.STRANDS];
        if (!first.alive || !first.loose || i < 0 || i >= tremor.core.lair.NestRoots.count(first.tulip)
                || first.rootState[i] != tremor.core.lair.NestRoots.IN || player.isSpectator() || !player.isAlive()) {
            return;
        }
        net.minecraft.world.phys.Vec3 at = rootAt(lair, first, i);
        boolean vine = player.getMainHandItem().is(tremor.block.TremorBlocks.LAIR_VINE_ITEM.get());
        if (player.distanceToSqr(at) > tremor.core.lair.NestRoots.REACH * tremor.core.lair.NestRoots.REACH
                || !vine && !player.getMainHandItem().isEmpty()) {
            return;
        }
        // Held on: the ticks since this player last told of it; a hold begun anew counts as the client's few ticks.
        boolean on = player.getUUID().equals(first.rootBy[i]) && now - first.rootHeld[i] <= 6;
        long dt = on ? now - first.rootHeld[i] : 2;
        first.rootBy[i] = player.getUUID();
        first.rootHeld[i] = now;
        if (vine) {
            tie(level, lair, live, cave, first, i, player, on ? dt : 0, now);
        } else {
            pull(level, lair, live, cave, first, i, player, dt, Math.atan2(player.getZ() - at.z, player.getX() - at.x), now);
        }
    }

    /**
     * {@code player} winds the lair's vine in their hand round root {@code i} of the nest of {@code first} for {@code dt}
     * more ticks (0: a hold begun anew): wound whole ({@link tremor.core.lair.NestRoots#TIE}), the root is tied, one vine
     * used up, the nest hearing it as a small sound ({@link #ANGER_SOUND}).
     */
    private static void tie(ServerLevel level, Lair lair, WorldLairs.Live live, int cave, Nest first, int i, ServerPlayer player,
                            long dt, long now) {
        float was = first.rootTie[i];
        first.rootTie[i] = (float) Math.min(1, (dt == 0 ? 0 : was) + Math.max(dt, 2) / (double) tremor.core.lair.NestRoots.TIE);
        net.minecraft.world.phys.Vec3 at = rootAt(lair, first, i);
        if (first.rootTie[i] < 1) {
            if ((int) (4 * first.rootTie[i]) != (int) (4 * was) || dt == 0) { // told by quarters, its clients easing between
                level.playSound(null, at.x, at.y, at.z, SoundEvents.GROWING_PLANT_CROP, SoundSource.BLOCKS, 0.4F, 1.3F);
                tellHeart(level, lair, first, first.heartTold, now);
            }
            return;
        }
        first.rootState[i] = tremor.core.lair.NestRoots.TIED;
        first.rootAt[i] = now;
        first.tiedBy.add(player.getUUID());
        if (!player.getAbilities().instabuild) {
            player.getMainHandItem().shrink(1);
        }
        anger(first, ANGER_SOUND, now); // a small sound to it
        level.playSound(null, at.x, at.y, at.z, SoundEvents.GROWING_PLANT_CROP, SoundSource.BLOCKS, 0.8F, 0.7F);
        level.playSound(null, at.x, at.y, at.z, tremor.sound.TremorSounds.PULL.get(), SoundSource.HOSTILE, 0.4F, 1.5F);
        Tremor.LOGGER.info("Lair #{}: {} ties root {} of cave {}'s main nest with its own vine (the nest angered to {})", lair.id,
                player.getGameProfile().getName(), i + 1, first.cave + 1, String.format(Locale.ROOT, "%.2f", anger(first, now)));
        WorldLairs.status(level, "worldlair: NEST ROOT TIED");
        tellHeart(level, lair, first, first.heartTold, now);
        rooted(level, lair, live, cave, first, player, now);
    }

    /**
     * Each tick of a living nest: a vine half wound and let go of unwinds; its roots drawn back (not loose), the tulip
     * tears its ties one a breath, the vine lost; all of them tied, it dies {@link tremor.core.lair.NestRoots#STRANGLE}
     * ticks after the last. Whether its clients are to be told.
     */
    private static boolean ties(ServerLevel level, Lair lair, WorldLairs.Live live, Nest first, int cave, long now) {
        if (first.strangled != Long.MIN_VALUE) {
            if (now >= first.strangled + tremor.core.lair.NestRoots.STRANGLE) {
                die(level, lair, live, cave, now, "its own vine", tremor.core.lair.NestHeart.ROOTED);
            }
            return false;
        }
        boolean told = false;
        for (int i = 0; i < tremor.core.lair.NestRoots.MOST; i++) {
            if (first.rootTie[i] > 0 && first.rootState[i] == tremor.core.lair.NestRoots.IN && now - first.rootHeld[i] > 6) {
                first.rootTie[i] = 0; // let go of before it was wound: it unwinds
                told = true;
            }
        }
        if (first.loose) {
            first.tearNext = Long.MIN_VALUE;
            return told;
        }
        if (first.tearNext == Long.MIN_VALUE) {
            first.tearNext = now + (long) tremor.core.lair.NestRoots.BREATH;
        }
        for (int i = 0; now >= first.tearNext && i < tremor.core.lair.NestRoots.MOST; i++) {
            if (first.rootState[i] == tremor.core.lair.NestRoots.TIED) {
                first.rootState[i] = tremor.core.lair.NestRoots.IN;
                first.rootTie[i] = 0;
                first.rootAt[i] = now;
                first.tearNext = now + (long) tremor.core.lair.NestRoots.BREATH;
                net.minecraft.world.phys.Vec3 at = rootAt(lair, first, i);
                level.playSound(null, at.x, at.y, at.z, tremor.sound.TremorSounds.GRIP_TEAR.get(), SoundSource.HOSTILE, 0.5F, 1.3F);
                Tremor.LOGGER.info("Lair #{}: cave {}'s main nest tears the vine tied round its root {}", lair.id, first.cave + 1, i + 1);
                WorldLairs.status(level, "worldlair: NEST TIE TORN");
                return true;
            }
        }
        return told;
    }

    /**
     * {@code player} pulls root {@code i} of the nest of {@code first} for {@code dt} ticks, standing {@code toward} it
     * (radians round from +x): on the slack its lumps come out of the floor one by one toward them, the whole of it in
     * {@link tremor.core.lair.NestRoots#PULL} ticks; while it drinks it jerks back ({@link #jerk}).
     */
    private static void pull(ServerLevel level, Lair lair, WorldLairs.Live live, int cave, Nest first, int i, ServerPlayer player,
                             long dt, double toward, long now) {
        double drinking = tremor.core.lair.NestRoots.drinking(breath(first, now));
        if (drinking >= 0) { // it drinks and holds fast
            if (drinking >= tremor.core.lair.NestRoots.LATE && (first.rootJerk[i] == Long.MIN_VALUE
                    || now - first.rootJerk[i] >= tremor.core.lair.NestRoots.BREATH / 2)) {
                jerk(level, lair, live, cave, first, i, player, now);
            }
            return;
        }
        float was = first.rootPull[i];
        first.rootPull[i] = (float) Math.min(tremor.core.lair.NestRoots.LUMPS,
                was + dt * tremor.core.lair.NestRoots.LUMPS / tremor.core.lair.NestRoots.PULL);
        first.rootYaw[i] = (float) toward;
        int lumps = (int) first.rootPull[i];
        if (lumps == (int) was) {
            return;
        }
        first.wrongPulls = 0; // a lump drawn out on the slack
        net.minecraft.world.phys.Vec3 at = rootAt(lair, first, i);
        level.playSound(null, at.x, at.y, at.z, tremor.sound.TremorSounds.CRAWLER_CREEP.get(), SoundSource.HOSTILE, 0.4F,
                0.6F + 0.08F * lumps);
        if (lumps < tremor.core.lair.NestRoots.LUMPS) {
            Tremor.LOGGER.info("Lair #{}: {} draws lump {} of root {} of cave {}'s main nest out of the floor", lair.id,
                    player.getGameProfile().getName(), lumps, i + 1, first.cave + 1);
            WorldLairs.status(level, "worldlair: NEST ROOT LUMP " + lumps);
            tellHeart(level, lair, first, first.heartTold, now);
            return;
        }
        first.rootState[i] = tremor.core.lair.NestRoots.OUT;
        first.rootAt[i] = now;
        first.pulledBy.add(player.getUUID());
        level.playSound(null, at.x, at.y, at.z, tremor.sound.TremorSounds.GRIP_TEAR.get(), SoundSource.HOSTILE, 0.5F, 0.7F);
        Tremor.LOGGER.info("Lair #{}: {} pulls root {} of cave {}'s main nest out", lair.id, player.getGameProfile().getName(),
                i + 1, first.cave + 1);
        WorldLairs.status(level, "worldlair: NEST ROOT OUT");
        tellHeart(level, lair, first, first.heartTold, now);
        rooted(level, lair, live, cave, first, player, now);
    }

    /**
     * Root {@code i} of the nest of {@code first}, pulled while it drinks, jerks back into the rock (its lumps out
     * lost), the tulip shuddering; the nest angered as by a stroke at its heart ({@link #ANGER_HEART}). The second such
     * pull in a row sends its strands hurrying home ({@link #hurry}).
     */
    private static void jerk(ServerLevel level, Lair lair, WorldLairs.Live live, int cave, Nest first, int i, ServerPlayer player,
                             long now) {
        first.rootPull[i] = 0;
        first.rootJerk[i] = now;
        first.heartStruck = now; // the tulip shudders
        anger(first, ANGER_HEART, now);
        first.provoked.put(player.getUUID(), now); // as a stroke at its heart: it has felt them
        net.minecraft.world.phys.Vec3 at = rootAt(lair, first, i);
        level.playSound(null, at.x, at.y, at.z, tremor.sound.TremorSounds.GRIP_TEAR.get(), SoundSource.HOSTILE, 0.8F, 0.55F);
        level.playSound(null, at.x, at.y, at.z, tremor.sound.TremorSounds.THUMP.get(), SoundSource.HOSTILE, 0.5F, 1.5F);
        boolean hurries = ++first.wrongPulls >= tremor.core.lair.NestRoots.WRONG;
        Tremor.LOGGER.info("Lair #{}: {} pulls root {} of cave {}'s main nest while it drinks: it jerks back, the nest angered to {}{}",
                lair.id, player.getGameProfile().getName(), i + 1, first.cave + 1, String.format(Locale.ROOT, "%.2f", anger(first, now)),
                hurries ? "; the second in a row: its strands hurry home" : "");
        WorldLairs.status(level, "worldlair: NEST ROOT JERKS");
        if (hurries) {
            first.wrongPulls = 0;
            hurry(level, lair, live.nests, cave * MainNest.STRANDS, now);
            WorldLairs.status(level, "worldlair: NEST ROOTS HURRY");
        }
        tellHeart(level, lair, first, first.heartTold, now);
    }

    /**
     * No root of the nest of {@code first} is left in the rock: it dies quietly ({@link #die}), at once if all were pulled
     * out, else strangled by the vine tied round them {@link tremor.core.lair.NestRoots#STRANGLE} ticks on ({@link #ties}),
     * deaf and taking nobody meanwhile, its ties holding.
     */
    private static void rooted(ServerLevel level, Lair lair, WorldLairs.Live live, int cave, Nest first, ServerPlayer player, long now) {
        boolean tied = false;
        for (int i = 0; i < tremor.core.lair.NestRoots.count(first.tulip); i++) {
            if (first.rootState[i] == tremor.core.lair.NestRoots.IN) {
                return;
            }
            tied |= first.rootState[i] == tremor.core.lair.NestRoots.TIED;
        }
        if (!tied) {
            die(level, lair, live, cave, now, player.getGameProfile().getName(), tremor.core.lair.NestHeart.ROOTED);
            return;
        }
        first.strangled = now;
        first.deafUntil = Math.max(first.deafUntil, now + tremor.core.lair.NestRoots.STRANGLE);
        Tremor.LOGGER.info("Lair #{}: every root of cave {}'s main nest tied or pulled out: it pales and droops, dying in {} ticks",
                lair.id, cave + 1, tremor.core.lair.NestRoots.STRANGLE);
        WorldLairs.status(level, "worldlair: NEST STRANGLED");
        tellHeart(level, lair, first, first.heartTold, now);
    }

    /** The damage type of a snake's strike ({@code data/tremor/damage_type/nest_lash.json}): a shield blocks it. */
    static final net.minecraft.resources.ResourceKey<net.minecraft.world.damagesource.DamageType> LASH =
            net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.DAMAGE_TYPE,
                    net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "nest_lash"));

    /** Where snake {@code i} of the nest of {@code first} roots in its cup (world). */
    private static net.minecraft.world.phys.Vec3 snakeRoot(Lair lair, Nest first, int i) {
        double b = tremor.core.lair.NestSnake.bearing(first.seed, i);
        return new net.minecraft.world.phys.Vec3(lair.x + first.at[0] + 0.5 + tremor.core.lair.NestSnake.ROOT_OUT * Math.cos(b),
                lair.y + first.at[1] + tremor.core.lair.NestSnake.ROOT_UP,
                lair.z + first.at[2] + 0.5 + tremor.core.lair.NestSnake.ROOT_OUT * Math.sin(b));
    }

    /** The point of {@code p} a snake strikes at: their chest standing, their middle hung head down. */
    private static net.minecraft.world.phys.Vec3 chest(ServerPlayer p, boolean hung) {
        return new net.minecraft.world.phys.Vec3(p.getX(), p.getY() + (hung ? NestDrag.FEET_UP - 0.9 : 1.1), p.getZ());
    }

    /** Whether a strand of the nest whose first is {@code nests[c]} hangs {@code p} now (and has not let them drop). */
    private static boolean hangs(Nest[] nests, int c, ServerPlayer p, long now) {
        for (int k = 0; k < MainNest.STRANDS; k++) {
            Nest n = nests[c + k];
            if (n != null && n.phase == MainNest.HOLD && n.drag != null && p.getUUID().equals(n.held)
                    && now - n.holdAt >= n.drag.hang() && n.freeAt < 0) {
                return true;
            }
        }
        return false;
    }

    /**
     * Each tick its tulip is open: each of its snakes not cut strikes now and then at whom it hangs or whoever struck its
     * heart or a snake lately, the nearest within reach (one another snake is not striking at, if there is): the tell, the
     * lunge at where they stood as it lunged, a hit unless they got away from there or a shield toward it blocks it.
     * Whether anything told changed.
     */
    private static boolean snakes(ServerLevel level, Lair lair, Nest[] nests, int c, Nest first, long now) {
        boolean changed = false;
        double anger = anger(first, now);
        for (int i = 0; i < tremor.core.lair.NestSnake.SNAKES; i++) {
            if (NestDrag.hits(first.snakeHits, i) >= NestDrag.THROUGH) {
                if (first.snakeCut[i] != Long.MIN_VALUE && now - first.snakeCut[i] >= tremor.core.lair.NestSnake.REGROW) {
                    first.snakeHits = NestDrag.hits(first.snakeHits, i, 0); // grown back out of the cup: whole again
                    first.snakeCut[i] = Long.MIN_VALUE;
                    first.snakeAt[i] = Long.MIN_VALUE;
                    first.snakeNext[i] = now + tremor.core.lair.NestSnake.REST / 2 + level.random.nextInt(20);
                    changed = true;
                    Tremor.LOGGER.info("Lair #{}: snake {} of cave {}'s main nest has grown back", lair.id, i + 1, first.cave + 1);
                    WorldLairs.status(level, "worldlair: NEST SNAKE GROWS BACK");
                }
                continue; // cut through (growing back)
            }
            net.minecraft.world.phys.Vec3 root = snakeRoot(lair, first, i);
            if (first.snakeAt[i] != Long.MIN_VALUE) {
                long s = now - first.snakeAt[i];
                ServerPlayer target = level.getEntity(first.snakeAim[i]) instanceof ServerPlayer p ? p : null;
                if (s == tremor.core.lair.NestSnake.TELL) {
                    first.snakeTo[i] = target == null ? null : chest(target, hangs(nests, c, target, now));
                    level.playSound(null, root.x, root.y + 1, root.z, tremor.sound.TremorSounds.PULL.get(), SoundSource.HOSTILE,
                            0.5F, 1.6F);
                } else if (s == tremor.core.lair.NestSnake.TELL + tremor.core.lair.NestSnake.LUNGE) {
                    lash(level, lair, nests, c, first, i, target, root, anger, now);
                } else if (s >= tremor.core.lair.NestSnake.TELL + tremor.core.lair.NestSnake.LUNGE + tremor.core.lair.NestSnake.RECOIL) {
                    first.snakeAt[i] = Long.MIN_VALUE;
                    first.snakeNext[i] = now + tremor.core.lair.NestSnake.REST + level.random.nextInt(tremor.core.lair.NestSnake.REST_MORE + 1);
                }
                continue;
            }
            if (now < first.snakeNext[i]) {
                continue;
            }
            ServerPlayer best = null;
            double bestD = Double.MAX_VALUE;
            for (ServerPlayer p : level.players()) {
                if (p.isSpectator() || p.isCreative() || !p.isAlive()) {
                    continue;
                }
                boolean hung = hangs(nests, c, p, now);
                if (!hung && now - first.provoked.getOrDefault(p.getUUID(), Long.MIN_VALUE / 2) > tremor.core.lair.NestSnake.PROVOKED) {
                    continue;
                }
                double d = chest(p, hung).distanceTo(root);
                for (int j = 0; j < tremor.core.lair.NestSnake.SNAKES; j++) {
                    if (j != i && first.snakeAt[j] != Long.MIN_VALUE && first.snakeAim[j] == p.getId()) {
                        d += 2; // another strikes at them already: one more alone is struck first
                    }
                }
                if (d < bestD && chest(p, hung).distanceTo(root) <= tremor.core.lair.NestSnake.REACH) {
                    bestD = d;
                    best = p;
                }
            }
            if (best != null) {
                first.snakeAt[i] = now;
                first.snakeAim[i] = best.getId();
                level.playSound(null, root.x, root.y + 1.2, root.z, tremor.sound.TremorSounds.CRAWLER_CRACKLE.get(),
                        SoundSource.HOSTILE, 0.6F, 1.5F + 0.2F * level.random.nextFloat());
                changed = true;
                WorldLairs.status(level, "worldlair: NEST SNAKE REARS"); // its tell begins: its head lit (a parry's moment)
            } else {
                first.snakeNext[i] = now + 10; // nobody to strike: it looks again in a moment
            }
        }
        return changed;
    }

    /** The lunge of snake {@code i} at {@code target} lands: unless they got away from where it aimed; a shield toward it blocks it. */
    private static void lash(ServerLevel level, Lair lair, Nest[] nests, int c, Nest first, int i, ServerPlayer target,
                             net.minecraft.world.phys.Vec3 root, double anger, long now) {
        net.minecraft.world.phys.Vec3 to = first.snakeTo[i];
        if (target == null || to == null || !target.isAlive()) {
            return;
        }
        double away = chest(target, hangs(nests, c, target, now)).distanceTo(to);
        if (away > tremor.core.lair.NestSnake.DODGED) {
            Tremor.LOGGER.info("Lair #{}: snake {} of cave {}'s main nest lunges at {} and misses: {} blocks from where it aimed",
                    lair.id, i + 1, first.cave + 1, target.getGameProfile().getName(), String.format(Locale.ROOT, "%.1f", away));
            WorldLairs.status(level, "worldlair: NEST LASH MISS");
            return;
        }
        net.minecraft.world.phys.Vec3 head = root.add(to.subtract(root).scale(0.85));
        net.minecraft.world.damagesource.DamageSource source = new net.minecraft.world.damagesource.DamageSource(
                level.registryAccess().registryOrThrow(net.minecraft.core.registries.Registries.DAMAGE_TYPE).getHolderOrThrow(LASH), head);
        boolean blocked = target.isDamageSourceBlocked(source);
        float damage = tremor.core.lair.NestSnake.damage(tremor.config.Difficulty.current().gameLevel(level.getDifficulty().getId()), anger);
        float was = target.getHealth();
        target.hurt(source, damage);
        level.playSound(null, head.x, head.y, head.z, tremor.sound.TremorSounds.STRIKE.get(), SoundSource.HOSTILE, 0.6F, 1.7F);
        Tremor.LOGGER.info("Lair #{}: snake {} of cave {}'s main nest strikes {}{}: {} damage ({} health before, {} after)", lair.id,
                i + 1, first.cave + 1, target.getGameProfile().getName(), blocked ? ", blocked by a shield" : "",
                String.format(Locale.ROOT, "%.1f", damage), String.format(Locale.ROOT, "%.1f", was),
                String.format(Locale.ROOT, "%.1f", target.getHealth()));
        WorldLairs.status(level, blocked ? "worldlair: NEST LASH BLOCKED" : "worldlair: NEST LASH HIT");
    }

    /**
     * {@code player} strikes snake {@code i} of the nest of {@code cave}: near enough, their last stroke {@link NestDrag#GAP}
     * ago; idle, it dodges now and then ({@link tremor.core.lair.NestSnake#DODGE}); else it takes the blow's damage
     * ({@link tremor.item.Blows#struck}) of its life, {@link NestDrag#STRAND_LIFE}.
     */
    private static void snakeStruck(ServerLevel level, Lair lair, WorldLairs.Live live, int cave, int i, ServerPlayer player, long now,
                                    boolean head) {
        Nest first = live.nests[cave * MainNest.STRANDS];
        net.minecraft.world.phys.Vec3 root = snakeRoot(lair, first, i);
        if (!first.alive || first.opened == Long.MIN_VALUE || i < 0 || i >= tremor.core.lair.NestSnake.SNAKES
                || NestDrag.hits(first.snakeHits, i) >= NestDrag.THROUGH || player.isSpectator() || !player.isAlive()
                || player.distanceToSqr(root) > STRIKE_REACH * STRIKE_REACH
                || now < first.struckAt.getOrDefault(player.getUUID(), Long.MIN_VALUE) + NestDrag.GAP
                || hangs(live.nests, cave * MainNest.STRANDS, player, now)) { // hung, they strike only its tentacles
            return;
        }
        first.struckAt.put(player.getUUID(), now);
        first.provoked.put(player.getUUID(), now);
        boolean parry = head && tremor.core.lair.NestSnake.parries(first.snakeAt[i], now);
        if (parry) { // its lit head struck in its tell: its strike broken, it reels back, no dodge for a while
            first.snakeAt[i] = Long.MIN_VALUE;
            first.snakeReel[i] = now;
            first.snakeNext[i] = now + tremor.core.lair.NestSnake.REELS + level.random.nextInt(tremor.core.lair.NestSnake.REST_MORE + 1);
            Tremor.LOGGER.info("Lair #{}: {} parries snake {} of cave {}'s main nest: its strike broken, it reels back",
                    lair.id, player.getGameProfile().getName(), i + 1, cave + 1);
            WorldLairs.status(level, "worldlair: NEST SNAKE PARRIED");
        } else if (!tremor.core.lair.NestSnake.striking(first.snakeAt[i], now) && tremor.core.lair.NestSnake.steady(first.snakeReel[i], now)
                && (first.snakeDodge[i] == Long.MIN_VALUE
                || now - first.snakeDodge[i] >= tremor.core.lair.NestSnake.DODGE_AGAIN) && level.random.nextDouble() < tremor.core.lair.NestSnake.DODGE) {
            first.snakeDodge[i] = now;
            tellHeart(level, lair, first, first.heartTold, now);
            Tremor.LOGGER.info("Lair #{}: snake {} of cave {}'s main nest dodges {}'s stroke", lair.id, i + 1, cave + 1,
                    player.getGameProfile().getName());
            WorldLairs.status(level, "worldlair: NEST SNAKE DODGES");
            return;
        }
        ItemStack hand = player.getMainHandItem();
        double damage = tremor.item.Blows.struck(player);
        int hits = NestDrag.strike(NestDrag.hits(first.snakeHits, i), damage, NestDrag.STRAND_LIFE);
        first.snakeHits = NestDrag.hits(first.snakeHits, i, hits);
        if (hits >= NestDrag.THROUGH) {
            first.snakeCut[i] = now; // it grows back out of the cup from then (NestSnake#REGROW)
            first.snakeAt[i] = Long.MIN_VALUE;
        }
        level.playSound(null, root.x, root.y + 1, root.z, tremor.sound.TremorSounds.GRIP_TEAR.get(), SoundSource.HOSTILE,
                hits >= NestDrag.THROUGH ? 1.0F : 0.55F, hits >= NestDrag.THROUGH ? 0.8F : 1.2F + 0.2F * level.random.nextFloat());
        tellHeart(level, lair, first, first.heartTold, now);
        Tremor.LOGGER.info("Lair #{}: {} strikes snake {} of cave {}'s main nest with {} ({} damage): {} of {}{}", lair.id,
                player.getGameProfile().getName(), i + 1, cave + 1, hand.isEmpty() ? "a bare hand" : hand.getItem(),
                String.format(Locale.ROOT, "%.1f", damage), hits, NestDrag.THROUGH, hits >= NestDrag.THROUGH ? ": cut through" : "");
        WorldLairs.status(level, hits >= NestDrag.THROUGH ? "worldlair: NEST SNAKE CUT" : "worldlair: NEST SNAKE STRUCK");
        tremor.item.ToolWear.strike(player); // worn as by a blow at a mob (read for the stroke first)
    }

    /** What a squeeze takes from the body a nest hangs: half a heart. */
    static final float SQUEEZE = 1;

    /**
     * A blow at the heart of the nest of {@code nests[c]} by {@code striker}: each body its tentacles hang squeezed for
     * {@link #SQUEEZE}, its tentacles tightening (its clients told). So in two, a friend chooses: kill it fast at the held
     * one's cost, or cut them free first (point 8 of briefs/fixes-nests.md; the owner, 2026-12-06: «Хотя наверное вариант
     * где тебя домажит за то что ты бьёшь сердце тоже крутой»).
     */
    private static void squeeze(ServerLevel level, Lair lair, Nest[] nests, int c, ServerPlayer striker, long now) {
        for (int k = 0; k < MainNest.STRANDS; k++) {
            Nest n = nests[c + k];
            if (n == null || n.phase != MainNest.HOLD || n.freeAt >= 0 || n.drag == null || now - n.holdAt < n.drag.hang()
                    || !(level.getPlayerByUUID(n.held) instanceof ServerPlayer held) || held == striker || !held.isAlive()) {
                continue;
            }
            n.squeezeAt = now;
            float was = held.getHealth();
            held.hurt(new net.minecraft.world.damagesource.DamageSource(level.registryAccess().registryOrThrow(
                    net.minecraft.core.registries.Registries.DAMAGE_TYPE).getHolderOrThrow(LASH)), SQUEEZE);
            tell(level, lair, n, now);
            level.playSound(null, held.getX(), held.getY() + NestDrag.FEET_UP, held.getZ(), tremor.sound.TremorSounds.GRIP_TEAR.get(),
                    SoundSource.HOSTILE, 0.5F, 0.6F);
            Tremor.LOGGER.info("Lair #{}: {} strikes the heart of cave {}'s main nest: it squeezes {} ({} health before, {} after)",
                    lair.id, striker.getGameProfile().getName(), n.cave + 1, held.getGameProfile().getName(),
                    String.format(Locale.ROOT, "%.1f", was), String.format(Locale.ROOT, "%.1f", held.getHealth()));
            WorldLairs.status(level, "worldlair: NEST SQUEEZES");
        }
    }

    /**
     * The last tentacle holding someone cut, the nest flinches as they are back on their feet (cut free they drop and
     * stand up, {@link NestDrag#DROP}, and could strike nothing before): stunned as by a resonance arrow ({@link #stun}),
     * its tulip held open meanwhile so they can strike its heart once or twice; not again within
     * {@link tremor.core.lair.NestHeart#STUN_AGAIN} of its last stun, so it cannot be chained (point 8 of briefs/fixes-nests.md).
     */
    private static void flinch(ServerLevel level, Lair lair, Nest[] nests, int c, long now) {
        Nest first = nests[c];
        if (!first.alive || first.stunAt != Long.MIN_VALUE && now - first.stunAt < tremor.core.lair.NestHeart.STUN_AGAIN) {
            return;
        }
        first.flinchUntil = now + tremor.core.lair.NestHeart.STUN;
        stun(level, lair, nests, c, now, "the one it held is cut free: it flinches, its tulip open");
        WorldLairs.status(level, "worldlair: NEST FLINCHES");
    }

    /** Where the heart of the nest of {@code first} is (world). */
    private static double[] heartAt(Lair lair, Nest first) {
        return new double[]{lair.x + first.at[0] + 0.5, lair.y + first.at[1] + tremor.core.lair.NestHeart.UP,
                lair.z + first.at[2] + 0.5};
    }

    /**
     * {@code player} strikes the heart of the main nest of {@code cave} in its tulip's open cup (anyone but one its
     * tentacles hang, who strikes only them: point 8 of briefs/fixes-nests.md): near enough, their last stroke
     * {@link NestDrag#GAP} ago, it takes the weapon's own attack as far as their swing has come back, half as much again
     * critical ({@link tremor.core.lair.NestHeart#damage}); the nest is angered, and squeezes whom it hangs ({@link #squeeze}).
     */
    private static void heart(ServerLevel level, Lair lair, WorldLairs.Live live, int cave, ServerPlayer player, long now) {
        Nest first = live.nests[cave * MainNest.STRANDS];
        int c = cave * MainNest.STRANDS;
        double[] h = heartAt(lair, first);
        boolean open = open(live.nests, c, now), sneaking = player.isShiftKeyDown() || player.isCrouching();
        // On its out-breath its petals part all round: a sneaking stroke with something in hand kills it at once.
        boolean kills = first.alive && tremor.core.lair.NestHeart.kills(breath(first, now), sneaking,
                !player.getMainHandItem().isEmpty(), open || holding(live.nests, c));
        boolean ajar = !open && ajar(live.nests, c);
        if (ajar || kills) { // risen into the gap (or the parted petals), struck through it
            h[1] = lair.y + first.at[1] + tremor.core.lair.NestHeart.ajarUp();
            if (!kills && !throughGap(live.nests, c, new net.minecraft.world.phys.Vec3(h[0] - player.getX(),
                    h[1] - player.getEyeY(), h[2] - player.getZ()))) {
                return;
            }
        }
        if (!first.alive || !open && !ajar && !kills || player.isSpectator() || !player.isAlive()
                || player.distanceToSqr(h[0], h[1], h[2]) > STRIKE_REACH * STRIKE_REACH
                || now < first.struckAt.getOrDefault(player.getUUID(), Long.MIN_VALUE) + NestDrag.GAP
                || hangs(live.nests, c, player, now)) {
            return;
        }
        if (kills) {
            first.struckAt.put(player.getUUID(), now);
            first.heartStruck = now;
            player.resetAttackStrengthTicker();
            level.playSound(null, h[0], h[1], h[2], tremor.sound.TremorSounds.GRIP_TEAR.get(), SoundSource.HOSTILE, 0.9F, 0.6F);
            level.sendParticles(new net.minecraft.core.particles.BlockParticleOption(net.minecraft.core.particles.ParticleTypes.BLOCK,
                    tremor.block.TremorBlocks.LAIR_VEIN.get().defaultBlockState()), h[0], h[1] + 0.1, h[2], 8, 0.2, 0.15, 0.2, 0.08);
            Tremor.LOGGER.info("Lair #{}: {} strikes the heart of cave {}'s main nest sneaking, on its out-breath, with {}: it dies "
                            + "at once ({} life it had, {} anger)", lair.id, player.getGameProfile().getName(), cave + 1,
                    player.getMainHandItem().getItem(), String.format(Locale.ROOT, "%.1f", Double.isNaN(first.heart)
                            ? tremor.core.lair.NestHeart.most(anger(first, now)) : first.heart),
                    String.format(Locale.ROOT, "%.2f", anger(first, now)));
            die(level, lair, live, cave, now, player.getGameProfile().getName(), tremor.core.lair.NestHeart.THRUST);
            tremor.item.ToolWear.strike(player); // worn as by a blow at a mob
            return;
        }
        // A quiet stroke: through the gap of the ajar tulip, sneaking, at a calm nest that has not noticed them.
        boolean quiet = ajar && sneaking
                && anger(first, now) < tremor.core.lair.NestHeart.QUIET_CALM
                && now - first.noticed.getOrDefault(player.getUUID(), Long.MIN_VALUE / 2) > tremor.core.lair.NestHeart.UNNOTICED
                && now - first.provoked.getOrDefault(player.getUUID(), Long.MIN_VALUE / 2) > tremor.core.lair.NestHeart.UNNOTICED;
        first.struckAt.put(player.getUUID(), now);
        double attack = player.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE);
        double charge = player.getAttackStrengthScale(0.5F);
        // Vanilla's critical strike: falling, the swing back, not sprinting, not climbing, in water or blinded.
        boolean critical = charge > 0.9 && player.fallDistance > 0 && !player.onGround() && !player.onClimbable()
                && !player.isInWater() && !player.hasEffect(net.minecraft.world.effect.MobEffects.BLINDNESS)
                && !player.isPassenger() && !player.isSprinting();
        player.resetAttackStrengthTicker();
        double damage = tremor.core.lair.NestHeart.damage(attack, charge, critical) * (quiet ? tremor.core.lair.NestHeart.QUIET : 1);
        double was = Double.isNaN(first.heart) ? tremor.core.lair.NestHeart.most(anger(first, now)) : first.heart;
        first.heart = Math.max(0, was - damage);
        first.heartStruck = now;
        if (first.heart <= 0) {
            die(level, lair, live, cave, now, player.getGameProfile().getName(), tremor.core.lair.NestHeart.STRUCK);
        } else {
            squeeze(level, lair, live.nests, cave * MainNest.STRANDS, player, now);
        }
        first.provoked.put(player.getUUID(), now); // its snakes strike at them now
        anger(first, ANGER_HEART + (quiet ? ANGER_QUIET : 0), now);
        if (ajar && first.alive) {
            hurry(level, lair, live.nests, cave * MainNest.STRANDS, now); // it draws its strands back to shut over its heart
        }
        level.playSound(null, h[0], h[1], h[2], tremor.sound.TremorSounds.GRIP_TEAR.get(), SoundSource.HOSTILE,
                critical ? 1.1F : 0.8F, critical ? 0.6F : 0.75F + 0.15F * level.random.nextFloat());
        level.playSound(null, h[0], h[1], h[2], tremor.sound.TremorSounds.THUMP.get(), SoundSource.HOSTILE, 0.7F, 1.3F);
        level.sendParticles(new net.minecraft.core.particles.BlockParticleOption(net.minecraft.core.particles.ParticleTypes.BLOCK,
                tremor.block.TremorBlocks.LAIR_VEIN.get().defaultBlockState()), h[0], h[1] + 0.1, h[2], critical ? 14 : 8,
                0.2, 0.15, 0.2, 0.08);
        tellHeart(level, lair, first, 0, now);
        Tremor.LOGGER.info("Lair #{}: {} strikes the heart of cave {}'s main nest{} with {}: {} ({} attack, the swing {} back{}{}), "
                        + "{} of {} life left", lair.id, player.getGameProfile().getName(), cave + 1, ajar ? " through its ajar tulip" : "",
                player.getMainHandItem().isEmpty() ? "a bare hand" : player.getMainHandItem().getItem(),
                String.format(Locale.ROOT, "%.1f", damage), String.format(Locale.ROOT, "%.1f", attack),
                String.format(Locale.ROOT, "%.0f%%", 100 * charge), critical ? ", critical" : "",
                quiet ? ", unnoticed and sneaking: three times as much" : "",
                String.format(Locale.ROOT, "%.1f", first.heart),
                String.format(Locale.ROOT, "%.1f", tremor.core.lair.NestHeart.most(anger(first, now))));
        WorldLairs.status(level, (quiet ? "worldlair: NEST QUIET " : "worldlair: NEST HEART ") + (int) Math.ceil(first.heart));
        tremor.item.ToolWear.strike(player); // worn as by a blow at a mob (read for the stroke first)
    }

    /**
     * The heart of the main nest of {@code cave} has no life left: the nest dies ({@link Nest#alive} false, the time kept
     * with the lair) till it grows back a game day later ({@link #revive}). Whoever it hangs drops free as when the last
     * tentacle is cut (all three go through), one it drags or lifts is let go, one it clings to too; every strand of it
     * out dies away from the root (cut there, giving nothing) and its snakes go limp; its clients let its petals fall
     * outward, dry, darken and shrink. A dead nest hears nothing, puts out no strand, gives no vine and does nothing in
     * its lair's closing. {@code how}: {@link tremor.core.lair.NestHeart#STRUCK}, {@code ROOTED} (quietly: no burst, one
     * sigh), {@code THRUST} (a stroke on its out-breath: the same, its clients drawing its own death).
     */
    private static void die(ServerLevel level, Lair lair, WorldLairs.Live live, int cave, long now, String by, int how) {
        Nest[] nests = live.nests;
        Nest first = nests[cave * MainNest.STRANDS];
        boolean quiet = how != tremor.core.lair.NestHeart.STRUCK;
        first.alive = false;
        first.died = now;
        first.death = how;
        first.heart = 0;
        first.loose = false;
        first.strangled = Long.MIN_VALUE;
        lair.nestDied(cave, now);
        WorldLairData.get(level).setDirty();
        // Its cup open no more (its clients sink what of its snakes still stands; a snake cut before never grows back on
        // it: the owner, 2026-12-06, a tentacle left standing on a dead nest); each snake not yet cut is torn now.
        first.opened = Long.MIN_VALUE;
        for (int i = 0; i < tremor.core.lair.NestSnake.SNAKES; i++) {
            if (NestDrag.hits(first.snakeHits, i) < NestDrag.THROUGH) {
                first.snakeCut[i] = now;
            }
        }
        first.snakeHits = NestDrag.hits(NestDrag.hits(NestDrag.hits(0, 0, NestDrag.THROUGH), 1, NestDrag.THROUGH), 2, NestDrag.THROUGH);
        int freed = 0;
        for (int k = 0; k < MainNest.STRANDS; k++) {
            Nest nest = nests[cave * MainNest.STRANDS + k];
            ServerPlayer held = nest.held != null && level.getPlayerByUUID(nest.held) instanceof ServerPlayer p ? p : null;
            if (nest.phase == MainNest.HOLD && nest.freeAt < 0 && now - nest.holdAt >= nest.drag.hang()) {
                for (int t = 0; t < NestDrag.TENTACLES; t++) {
                    nest.hits = NestDrag.hits(nest.hits, t, NestDrag.THROUGH);
                }
                nest.freeAt = now; // it drops free as when its last tentacle is cut; hold() lets them go after the drop
                tell(level, lair, nest, now);
                freed++;
            } else if (nest.phase == MainNest.HOLD && nest.freeAt < 0) {
                letGo(level, lair, nest, held, now); // limp: letGo cuts a dead nest's strand at its root
                freed++;
            } else if (nest.phase == MainNest.CLING) {
                unclings(level, lair, nest, held, now, "worldlair: NEST TORN");
                letGo(level, lair, nest, null, now);
                freed++;
            } else if (nest.phase == MainNest.OUT || nest.phase == MainNest.LIE || nest.phase == MainNest.BACK) {
                letGo(level, lair, nest, null, now);
            }
        }
        if (!quiet) { // by its roots or on its out-breath it dies quietly: no burst, one sigh
            level.playSound(null, lair.x + first.at[0] + 0.5, lair.y + first.at[1] + 0.5, lair.z + first.at[2] + 0.5,
                    tremor.sound.TremorSounds.GRIP_BURST.get(), SoundSource.HOSTILE, 1.2F, 0.7F);
        }
        level.playSound(null, lair.x + first.at[0] + 0.5, lair.y + first.at[1] + 0.5, lair.z + first.at[2] + 0.5,
                tremor.sound.TremorSounds.SIGH.get(), SoundSource.HOSTILE, 1.0F, 0.6F);
        tellHeart(level, lair, first, 0, now);
        Tremor.LOGGER.info("Lair #{}: {} kills the main nest of cave {}{}; {} let go, its strands limp; it grows back in {} ticks",
                lair.id, by, cave + 1, how == tremor.core.lair.NestHeart.THRUST ? " on its out-breath"
                        : quiet ? " quietly, by its roots" : ": its heart has no life left", freed, tremor.core.lair.NestHeart.REGROWS);
        WorldLairs.status(level, how == tremor.core.lair.NestHeart.THRUST ? "worldlair: NEST DIES ON THE OUT-BREATH"
                : quiet ? "worldlair: NEST DIES QUIETLY" : "worldlair: NEST DIES");
        if (how == tremor.core.lair.NestHeart.ROOTED) { // the advancement of the way it was killed, to each who did it (every root the one way)
            boolean pulled = false, tied = false;
            for (int i = 0; i < tremor.core.lair.NestRoots.count(first.tulip); i++) {
                pulled |= first.rootState[i] == tremor.core.lair.NestRoots.OUT;
                tied |= first.rootState[i] == tremor.core.lair.NestRoots.TIED;
            }
            for (UUID who : pulled != tied ? (pulled ? first.pulledBy : first.tiedBy) : java.util.Set.<UUID>of()) {
                if (level.getPlayerByUUID(who) instanceof ServerPlayer p) {
                    tremor.advancement.TremorTriggers.fire(pulled ? tremor.advancement.TremorTriggers.NEST_ROOTS
                            : tremor.advancement.TremorTriggers.NEST_TIED, p);
                }
            }
        }
    }

    /**
     * The killed nest of {@code first} has grown back ({@link tremor.core.lair.NestHeart#REGROWS} after it died, its
     * clients having filled it out over the last minute): it lives again, its heart whole, its snakes whole, calm; it
     * hears, hunts and gives vine as before (its strands, cut at the root as it died, have grown back long since).
     */
    private static void revive(ServerLevel level, Lair lair, Nest first, long now) {
        first.alive = true;
        first.died = Long.MIN_VALUE;
        first.heart = Double.NaN;
        first.heartStruck = Long.MIN_VALUE;
        first.snakeHits = 0;
        angered(first, 0, now);
        for (int i = 0; i < tremor.core.lair.NestRoots.MOST; i++) { // its roots grown whole into the rock again
            if (first.rootState[i] != tremor.core.lair.NestRoots.IN) {
                first.rootState[i] = tremor.core.lair.NestRoots.IN;
                first.rootAt[i] = now;
            }
            first.rootPull[i] = 0;
            first.rootTie[i] = 0;
        }
        first.pulledBy.clear();
        first.tiedBy.clear();
        lair.nestDied(first.cave, Long.MIN_VALUE);
        WorldLairData.get(level).setDirty();
        tellHeart(level, lair, first, 0, now);
        Tremor.LOGGER.info("Lair #{}: the main nest of cave {} has grown back", lair.id, first.cave + 1);
        WorldLairs.status(level, "worldlair: NEST GROWS BACK");
    }

    /**
     * For tests (/tremor worldlair nest n back ticks): the killed main nest of {@code cave} grows back so many ticks from
     * now (it fills out over the last minute of them). False: that cave has none, or it lives.
     */
    static boolean back(ServerLevel level, Lair lair, WorldLairs.Live live, int cave, int ticks) {
        Nest[] nests = nests(lair, live);
        int c = cave * MainNest.STRANDS;
        if (cave < 0 || c >= nests.length || nests[c] == null || nests[c].alive) {
            return false;
        }
        long now = level.getGameTime();
        nests[c].died = now + ticks - tremor.core.lair.NestHeart.REGROWS;
        lair.nestDied(cave, nests[c].died);
        WorldLairData.get(level).setDirty();
        tellHeart(level, lair, nests[c], 0, now);
        return true;
    }

    /** What the clients near {@code lair} are told of the heart of {@code first}'s nest now, healing {@code heals} a tick. */
    private static void tellHeart(ServerLevel level, Lair lair, Nest first, double heals, long now) {
        first.heartTold = (float) heals;
        first.breathTold = first.angerAt;
        double most = tremor.core.lair.NestHeart.most(anger(first, now));
        tremor.network.TremorNestHeartPayload told = new tremor.network.TremorNestHeartPayload(-1_000_000 - lair.id,
                first.cave, (float) (Double.isNaN(first.heart) ? most : first.heart), (float) most, (float) heals, now,
                first.heartStruck, first.opened, first.snakeHits, first.snakeAt.clone(), first.snakeAim.clone(),
                first.snakeDodge.clone(), first.snakeReel.clone(), first.snakeCut.clone(), first.died, first.loose,
                first.rootState.clone(), first.rootAt.clone(), first.rootPull.clone(), first.rootYaw.clone(), first.rootJerk.clone(),
                first.rootTie.clone(), first.strangled, first.flinchUntil, (float) first.breathFrom, first.angerAt,
                (float) first.anger, first.death, first.flared);
        for (ServerPlayer player : level.players()) {
            if (WorldLairs.about(lair, player.getX(), player.getZ(), WorldLairs.STAIN_TRACK)) {
                PacketDistributor.sendToPlayer(player, told);
            }
        }
    }

    /** Now and then, and to whoever comes near: every nest's heart as it is. */
    static void tellHearts(ServerLevel level, Lair lair, WorldLairs.Live live, long now) {
        if (live.nests == null) {
            return;
        }
        for (int c = 0; c < live.nests.length; c += MainNest.STRANDS) {
            Nest first = live.nests[c];
            if (first != null && !Float.isNaN(first.heartTold)) {
                tellHeart(level, lair, first, first.heartTold, now);
            }
        }
    }

    /** For tests (/tremor worldlair nest n deaf ticks): the main nest of {@code cave} hears nothing for so many ticks. */
    static boolean deaf(ServerLevel level, Lair lair, WorldLairs.Live live, int cave, int ticks) {
        Nest[] nests = nests(lair, live);
        int c = cave * MainNest.STRANDS;
        if (cave < 0 || c >= nests.length || nests[c] == null) {
            return false;
        }
        nests[c].deafUntil = level.getGameTime() + ticks;
        return true;
    }

    /**
     * For tests (/tremor worldlair nest n heart percent): the heart of the main nest of {@code cave} at {@code percent} of
     * its whole life now. False: that cave has none.
     */
    static boolean heartTo(ServerLevel level, Lair lair, WorldLairs.Live live, int cave, int percent) {
        Nest[] nests = nests(lair, live);
        int c = cave * MainNest.STRANDS;
        if (cave < 0 || c >= nests.length || nests[c] == null) {
            return false;
        }
        long now = level.getGameTime();
        if (!nests[c].alive) {
            return true;
        }
        nests[c].heart = tremor.core.lair.NestHeart.most(anger(nests[c], now)) * percent / 100.0;
        if (percent == 0) {
            die(level, lair, live, cave, now, "a test", tremor.core.lair.NestHeart.STRUCK);
            return true;
        }
        tellHeart(level, lair, nests[c], nests[c].heartTold, now);
        return true;
    }

    // ---- the resonance arrow ----

    /**
     * A resonance arrow flies from {@code from} to {@code to} (world) in {@code level}: if on the way it strikes the heart
     * of a living nest's ajar tulip through its gap ({@link tremor.core.lair.NestHeart#GAP}), the nest is stunned
     * ({@link #stun}) unless it was stunned less than {@link tremor.core.lair.NestHeart#STUN_AGAIN} ago. Where it struck
     * the heart (the arrow bursts there), or null.
     */
    public static net.minecraft.world.phys.Vec3 arrow(ServerLevel level, net.minecraft.world.phys.Vec3 from,
                                                      net.minecraft.world.phys.Vec3 to) {
        net.minecraft.world.phys.Vec3 d = to.subtract(from);
        double length = d.length();
        if (length < 1e-6) {
            return null;
        }
        long now = level.getGameTime();
        for (WorldLairs.Live live : WorldLairs.lives(level)) {
            Lair lair = live.nests == null || live.phase != WorldLairs.Phase.ASLEEP ? null : WorldLairs.lair(level, live.id);
            for (int c = 0; lair != null && c < live.nests.length; c += MainNest.STRANDS) {
                Nest first = live.nests[c];
                if (first == null || !first.alive || !ajar(live.nests, c)) {
                    continue;
                }
                net.minecraft.world.phys.Vec3 h = new net.minecraft.world.phys.Vec3(lair.x + first.at[0] + 0.5,
                        lair.y + first.at[1] + tremor.core.lair.NestHeart.ajarUp(), lair.z + first.at[2] + 0.5);
                double t = Math.max(0, Math.min(length, h.subtract(from).dot(d) / length));
                net.minecraft.world.phys.Vec3 at = from.add(d.scale(t / length));
                if (at.distanceTo(h) > tremor.core.lair.NestHeart.ARROW || !throughGap(live.nests, c, d)) {
                    continue;
                }
                if (first.stunAt != Long.MIN_VALUE && now - first.stunAt < tremor.core.lair.NestHeart.STUN_AGAIN) {
                    Tremor.LOGGER.info("Lair #{}: a resonance arrow strikes the heart of cave {}'s main nest through its "
                            + "ajar tulip {} ticks after its last stun: no stun", lair.id, first.cave + 1, now - first.stunAt);
                    WorldLairs.status(level, "worldlair: NEST NOT STUNNED");
                } else {
                    stun(level, lair, live.nests, c, now, "a resonance arrow strikes its heart through its ajar tulip");
                }
                return at;
            }
        }
        return null;
    }

    /**
     * The nest of {@code nests[c]} stunned ({@code why}: a resonance arrow in its heart, the one it held cut free): for
     * {@link tremor.core.lair.NestHeart#STUN} ticks its strands stop where they are (told so, its clients hold them) and it
     * hears nothing; its heart flinches. Then it goes on, angered as by a stroke ({@code hearts}).
     */
    private static void stun(ServerLevel level, Lair lair, Nest[] nests, int c, long now, String why) {
        Nest first = nests[c];
        first.stunAt = now;
        first.stunUntil = now + tremor.core.lair.NestHeart.STUN;
        first.deafUntil = Math.max(first.deafUntil, first.stunUntil);
        first.heartStruck = now;
        for (int k = 0; k < MainNest.STRANDS; k++) {
            if (nests[c + k].phase != MainNest.REST) {
                tell(level, lair, nests[c + k], now);
            }
        }
        tellHeart(level, lair, first, first.heartTold, now);
        double[] h = heartAt(lair, first);
        level.playSound(null, h[0], h[1], h[2], tremor.sound.TremorSounds.SIGH.get(), SoundSource.HOSTILE, 0.9F, 1.4F);
        Tremor.LOGGER.info("Lair #{}: cave {}'s main nest stunned {} ticks: {}", lair.id, first.cave + 1,
                tremor.core.lair.NestHeart.STUN, why);
        WorldLairs.status(level, "worldlair: NEST STUNNED");
    }

    // ---- the horn and the bell ----

    /**
     * A goat horn blown or a bell rung (by a player or their arrow: who sounded it; nobody, rung by redstone) within
     * {@link tremor.core.lair.NestHeart#LOUD} blocks of the middle of a living nest of a sleeping lair: it convulses
     * ({@link #convulse}). The horn's own cooldown (7 s) and the stun's pause bound how often.
     */
    private static void onGameEvent(net.neoforged.neoforge.event.VanillaGameEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level) || tremor.TremorSwitch.off(level)) {
            return;
        }
        GameEvent type = event.getVanillaEvent().value();
        net.minecraft.world.phys.Vec3 at = event.getEventPosition();
        boolean horn = type == GameEvent.INSTRUMENT_PLAY.value();
        if (!horn && !(type == GameEvent.BLOCK_CHANGE.value()
                && level.getBlockState(BlockPos.containing(at)).getBlock() instanceof net.minecraft.world.level.block.BellBlock)) {
            return;
        }
        net.minecraft.world.entity.Entity cause = event.getContext().sourceEntity();
        if (cause instanceof net.minecraft.world.entity.projectile.Projectile shot) {
            cause = shot.getOwner();
        }
        // Rung by redstone or a mob, the small ones still come at whoever is near: no bell clock stuns it for nothing.
        ServerPlayer player = cause instanceof ServerPlayer p && !p.isSpectator() ? p
                : level.getNearestPlayer(at.x, at.y, at.z, 16, net.minecraft.world.entity.EntitySelector.NO_SPECTATORS)
                        instanceof ServerPlayer p ? p : null;
        long now = level.getGameTime();
        for (WorldLairs.Live live : WorldLairs.lives(level)) {
            Lair lair = live.nests == null || live.phase != WorldLairs.Phase.ASLEEP ? null : WorldLairs.lair(level, live.id);
            for (int c = 0; lair != null && c < live.nests.length; c += MainNest.STRANDS) {
                Nest first = live.nests[c];
                if (first != null && first.alive && at.distanceTo(new net.minecraft.world.phys.Vec3(lair.x + first.at[0] + 0.5,
                        lair.y + first.at[1] + 0.5, lair.z + first.at[2] + 0.5)) <= tremor.core.lair.NestHeart.LOUD) {
                    convulse(level, lair, live, c, player, horn ? "a goat horn blown" : "a bell rung", now);
                }
            }
        }
    }

    /**
     * The nest of {@code live.nests[c]} convulses at a horn or a bell close by ({@code what}, sounded by {@code player},
     * null: nobody): unless it was stunned within {@link tremor.core.lair.NestHeart#STUN_AGAIN}, its tulip flares open for
     * {@link tremor.core.lair.NestHeart#FLARE} ticks ({@link #open}: its heart struck by ordinary blows), deaf meanwhile and
     * its snakes not striking; its strands out go limp and draw back; it is angered as by a stroke; and the whole cave
     * wakes ({@link #wake}), each sleeper of it letting a small one out at whoever sounded it (or is nearest).
     */
    private static void convulse(ServerLevel level, Lair lair, WorldLairs.Live live, int c, ServerPlayer player, String what,
                                 long now) {
        Nest first = live.nests[c];
        if (!tremor.core.lair.NestHeart.stuns(first.stunAt, now)) {
            Tremor.LOGGER.info("Lair #{}: {} by cave {}'s main nest {} ticks after its last stun: no stun", lair.id, what,
                    first.cave + 1, now - first.stunAt);
            WorldLairs.status(level, "worldlair: NEST NOT STUNNED");
            return;
        }
        first.stunAt = now;
        first.flared = now;
        first.flinchUntil = now + tremor.core.lair.NestHeart.FLARE;
        first.deafUntil = Math.max(first.deafUntil, first.flinchUntil);
        first.heartStruck = now;
        for (int k = 0; k < MainNest.STRANDS; k++) {
            Nest n = live.nests[c + k];
            if (n.phase == MainNest.OUT || n.phase == MainNest.LIE) {
                phase(level, lair, n, MainNest.BACK, now); // limp, it draws back
            }
        }
        anger(first, ANGER_HEART, now);
        tellHeart(level, lair, first, first.heartTold, now);
        double[] h = heartAt(lair, first);
        level.playSound(null, h[0], h[1], h[2], tremor.sound.TremorSounds.SIGH.get(), SoundSource.HOSTILE, 1.1F, 1.5F);
        level.playSound(null, h[0], h[1], h[2], tremor.sound.TremorSounds.GRIP_TEAR.get(), SoundSource.HOSTILE, 0.8F, 0.5F);
        Tremor.LOGGER.info("Lair #{}: {} by cave {}'s main nest{}: it convulses, its tulip flared open {} ticks", lair.id, what,
                first.cave + 1, player == null ? "" : " by " + player.getGameProfile().getName(), tremor.core.lair.NestHeart.FLARE);
        WorldLairs.status(level, "worldlair: NEST CONVULSES");
        wake(level, lair, live, first, player, what, now);
    }

    // ---- hearing ----

    /**
     * Whether a nest's strand holds or clings to {@code player} now: what their dragged, hung body sounds is not theirs to
     * be heard by, and no other strand is sent after one already taken.
     */
    static boolean holds(ServerLevel level, ServerPlayer player) {
        for (WorldLairs.Live live : WorldLairs.lives(level)) {
            for (int c = 0; live.nests != null && c < live.nests.length; c++) {
                if (live.nests[c] != null && (live.nests[c].phase == MainNest.HOLD || live.nests[c].phase == MainNest.CLING)
                        && player.getUUID().equals(live.nests[c].held)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Whether a sleeping lair near enough for a sound to matter has a nest (they listen with nothing else near). */
    static boolean listens(WorldLairs.Live live) {
        return (live.phase == WorldLairs.Phase.ASLEEP || closing(live)) && live.shape != null && live.shape.chambers.size() > 1;
    }

    /**
     * A sound in {@code lair} asleep (or closing): a nest that hears it ({@link #KEEN}, {@link #HEARS}) sends one of its
     * strands toward it ({@link #sent}; on from where its tip is, if it is out), unless that one is already sent there
     * (it listens on) or has gone to {@link MainNest#LEGS} sounds already.
     */
    static void heard(ServerLevel level, Lair lair, WorldLairs.Live live, tremor.hearing.Vibration vibration,
                      tremor.world.LevelVoxelView view, tremor.core.hearing.HearingParams params, long now, ServerPlayer player) {
        tremor.core.math.Vec3 source = vibration.source();
        Nest[] nests = nests(lair, live);
        for (int c = 0; c < nests.length; c += MainNest.STRANDS) {
            Nest first = nests[c];
            if (first == null || !first.alive || now < first.deafUntil) {
                continue;
            }
            tremor.core.math.Vec3 ear = new tremor.core.math.Vec3(lair.x + first.at[0] + 0.5, lair.y + first.at[1] + 0.5,
                    lair.z + first.at[2] + 0.5);
            if (source.distance(ear) > HEARS) {
                continue;
            }
            double heard = tremor.core.hearing.Hearing.perceived(view, source, ear, vibration.loudness(),
                    vibration.footing(), vibration.foliage(view), params);
            double sneak = Double.NaN, reach = MainNest.SNEAK;
            if (!(vibration.loudness() > 0) && vibration.note() != null && vibration.note().contains("sneaking")) {
                // Silent to the hearing: heard only right by it (MainNest#SNEAK), on its in-breath.
                sneak = source.distance(new tremor.core.math.Vec3(ear.x(), lair.y + first.at[1], ear.z()));
                if (!MainNest.heard(sneak, breath(first, now))) {
                    if (sneak <= reach) {
                        WorldLairs.status(level, "worldlair: NEST " + (first.cave + 1) + " DEAF ON THE OUT-BREATH");
                    }
                    continue;
                }
                heard = params.threshold() * KEEN; // as a sound it just hears
            } else if (heard < params.threshold() * KEEN) {
                continue;
            }
            anger(first, ANGER_SOUND * Math.min(2, heard / (params.threshold() * KEEN)), now);
            if (player != null) {
                first.noticed.put(player.getUUID(), now); // it has noticed them: no quiet stroke of theirs for a while
            }
            tremor.core.path.PathMap.Cells ground = NestGround.of(level, live.shape, lair.x, lair.y, lair.z);
            int[] to = target(ground, live.shape, source.x() - lair.x, source.y() - lair.y, source.z() - lair.z);
            Nest nest = sent(nests, c, to, now);
            if (nest == null || nest.legs.size() >= MainNest.LEGS) {
                continue;
            }
            if (!nest.legs.isEmpty()) {
                int[] last = nest.legs.get(nest.legs.size() - 1);
                if (Math.hypot(last[0] - to[0], last[2] - to[2]) < SAME && Math.abs(last[1] - to[1]) <= 1) {
                    if (nest.phase == MainNest.LIE) {
                        nest.since = now; // it listens on
                    }
                    continue;
                }
            }
            int from = nest.way == null ? 0 : nest.way.index(nest.tip);
            double anger = anger(nest, now);
            nest.rate = MainNest.outSpeed(anger);
            nest.feels = MainNest.feels(anger);
            nest.legs.add(new int[]{to[0], to[1], to[2], from, (int) Math.floor(10 * MainNest.grown(nest.cut, nest.cutAt, now)),
                    (int) Math.round(100 * anger)});
            long began = System.nanoTime();
            nest.way = MainNest.leg(nest.way, ground, nest.at, legs(nest), nest.legs.size() - 1, nest.seed,
                    MainNest.avoid(nest.at, others(nests, nest)));
            double ms = (System.nanoTime() - began) / 1e6;
            phase(level, lair, nest, MainNest.OUT, now);
            Tremor.LOGGER.info("Lair #{}: the main nest of cave {} hears {} ({} heard, {} its threshold) {} blocks off: "
                            + "its strand {} creeps out to {} {} {}, {} blocks of way ({} ms)", lair.id, nest.cave + 1,
                    Double.isNaN(sneak) ? vibration.event() : String.format(Locale.ROOT, "a sneaking %s %.1f blocks from its "
                            + "middle on its in-breath (it hears one within %.1f)", vibration.event(), sneak, reach),
                    String.format(Locale.ROOT, "%.3f", heard), String.format(Locale.ROOT, "%.3f", params.threshold() * KEEN),
                    String.format(Locale.ROOT, "%.1f", source.distance(ear)), nest.which + 1, lair.x + to[0], lair.y + to[1], lair.z + to[2],
                    String.format(Locale.ROOT, "%.1f", nest.way.length()), String.format(Locale.ROOT, "%.2f", ms));
        }
    }

    /**
     * Which strand of the nest whose first is {@code nests[c]} a sound at {@code to} sends ({@link MainNest#sent}: near
     * is within {@link MainNest#NEAR} blocks of the sound one out was last sent to), or null.
     */
    private static Nest sent(Nest[] nests, int c, int[] to, long now) {
        double[] far = new double[MainNest.STRANDS], grown = new double[MainNest.STRANDS];
        int[] phases = new int[MainNest.STRANDS];
        for (int k = 0; k < MainNest.STRANDS; k++) {
            Nest n = nests[c + k];
            phases[k] = n.phase;
            grown[k] = MainNest.grown(n.cut, n.cutAt, now);
            far[k] = Double.MAX_VALUE;
            if (!n.legs.isEmpty()) { // not where its tip is: one just out of the nest would be near any sound round it
                int[] last = n.legs.get(n.legs.size() - 1);
                far[k] = Math.sqrt((last[0] - to[0]) * (last[0] - to[0]) + (last[1] - to[1]) * (last[1] - to[1])
                        + (last[2] - to[2]) * (last[2] - to[2]));
            }
        }
        int k = MainNest.sent(far, phases, grown);
        return k < 0 ? null : nests[c + k];
    }

    /** The ways of the other strands of {@code nest}'s nest as they lie now, for it to keep off ({@link MainNest#avoid}). */
    private static List<NestStrand.Way> others(Nest[] nests, Nest nest) {
        List<NestStrand.Way> out = new ArrayList<>();
        for (int k = 0; k < MainNest.STRANDS; k++) {
            Nest o = nests[nest.cave * MainNest.STRANDS + k];
            if (o != nest && o.way != null) {
                out.add(o.way);
            }
        }
        return out;
    }

    /**
     * The open cell over the floor where a sound at {@code x, y, z} (from the mouth) is, for a strand to go to: on the
     * {@code ground} really there (on top of a player's pillar, in a hole dug), the lair's carved floor near it if none.
     */
    static int[] target(tremor.core.path.PathMap.Cells ground, LairShape shape, double x, double y, double z) {
        int cx = (int) Math.floor(x), cy = (int) Math.floor(y), cz = (int) Math.floor(z);
        for (int up = 0; up < 2 && !ground.open(cx, cy, cz); up++) {
            cy++; // heard in a block: on its top
        }
        int y0 = cy;
        for (int i = 0; i < 8 && ground.open(cx, y0 - 1, cz); i++) {
            y0--;
        }
        if (ground.open(cx, y0, cz) && !ground.open(cx, y0 - 1, cz)) {
            return new int[]{cx, y0, cz};
        }
        int floor = shape.floorNear(cx, cy, cz);
        return new int[]{cx, floor == Integer.MIN_VALUE ? cy : floor, cz};
    }

    private static int[] legs(Nest nest) {
        int[] out = new int[MainNest.LEG * nest.legs.size()];
        for (int k = 0; k < nest.legs.size(); k++) {
            System.arraycopy(nest.legs.get(k), 0, out, MainNest.LEG * k, MainNest.LEG);
        }
        return out;
    }

    // ---- the grab ----

    /** Whether the tip of {@code nest}'s strand has reached a player: it takes them. */
    private static void reaches(ServerLevel level, Lair lair, WorldLairs.Live live, Nest nest, long now) {
        if (nest.first.strangled != Long.MIN_VALUE) {
            return; // dying by its tied roots: it takes nobody
        }
        double[] p = nest.way.point(nest.tip);
        double x = lair.x + p[0], y = lair.y + p[1], z = lair.z + p[2], anger = anger(nest, now);
        for (ServerPlayer player : level.players()) {
            double up = player.getY() - y;
            if (!player.isSpectator() && !player.isCreative()
                    && Math.hypot(player.getX() - x, player.getZ() - z) < GRAB + GRAB_ANGRY * anger
                    && up < GRAB_UP + GRAB_UP_ANGRY * anger && up > -GRAB_DOWN && !taken(live, player)
                    && now >= nest.first.spared.getOrDefault(player.getUUID(), Long.MIN_VALUE)) {
                if (closing(live)) {
                    clings(level, lair, nest, player, now);
                } else {
                    grab(level, lair, live, nest, player, now);
                }
                return;
            }
        }
    }

    /** Whether a strand of {@code live}'s nests holds or clings to {@code player} already: no other takes them. */
    private static boolean taken(WorldLairs.Live live, ServerPlayer player) {
        for (Nest n : live.nests) {
            if (n != null && (n.phase == MainNest.HOLD || n.phase == MainNest.CLING) && player.getUUID().equals(n.held)) {
                return true;
            }
        }
        return false;
    }

    /** Where the other strands of {@code nest}'s nest hang (or are taking to hang) whoever they hold: {x, z} each. */
    private static List<double[]> hung(WorldLairs.Live live, Nest nest) {
        List<double[]> out = new ArrayList<>();
        for (int k = 0; k < MainNest.STRANDS; k++) {
            Nest o = live.nests[nest.cave * MainNest.STRANDS + k];
            if (o != nest && o.phase == MainNest.HOLD && o.drag != null && o.way != null) {
                double[] p = o.way.point(o.drag.to);
                out.add(new double[]{p[0], p[2]});
            }
        }
        return out;
    }

    /**
     * {@code nest}'s strand takes {@code player}: held where they stand (the root's modifiers: their own client stops
     * their walking and moves them along the film, {@link NestDrag}), the cave not woken yet.
     */
    static void grab(ServerLevel level, Lair lair, WorldLairs.Live live, Nest nest, ServerPlayer player, long now) {
        nest.held = player.getUUID();
        nest.holdAt = now;
        nest.drag = new NestDrag(nest.tip, NestDrag.hangArc(nest.way, nest.at, nest.tip, hung(live, nest)));
        nest.hits = 0;
        nest.haulAt = -1;
        nest.freeAt = -1;
        nest.woke = false;
        nest.struckAt.clear();
        tremor.awakening.Root.grip(player, true);
        double[] p = nest.way.point(nest.tip);
        level.playSound(null, lair.x + p[0], lair.y + p[1], lair.z + p[2], tremor.sound.TremorSounds.PULL.get(),
                SoundSource.HOSTILE, 1.2F, 0.6F);
        level.playSound(null, lair.x + nest.at[0] + 0.5, lair.y + nest.at[1], lair.z + nest.at[2] + 0.5,
                tremor.sound.TremorSounds.RUMBLE.get(), SoundSource.HOSTILE, 1.4F, 0.8F);
        phase(level, lair, nest, MainNest.HOLD, now);
        double[] h = nest.way.point(nest.drag.to);
        Tremor.LOGGER.info("Lair #{}: strand {} of cave {}'s main nest takes {} by the legs at {} {} {}: dragged {} blocks "
                        + "to the nest over {} ticks, hung from tick {} at {} {}", lair.id, nest.which + 1, nest.cave + 1,
                player.getGameProfile().getName(), (int) Math.floor(player.getX()), (int) Math.floor(player.getY()),
                (int) Math.floor(player.getZ()), String.format(Locale.ROOT, "%.1f", nest.drag.from - nest.drag.to), nest.drag.drag,
                nest.drag.hang(), String.format(Locale.ROOT, "%.1f", lair.x + h[0]), String.format(Locale.ROOT, "%.1f", lair.z + h[2]));
    }

    /** The share of their pace a player keeps while a strand clings to them ({@link MainNest#CLING_PACE}). */
    private static final net.minecraft.resources.ResourceLocation CLING_ID =
            net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "nest_cling");
    private static final net.minecraft.world.entity.ai.attributes.AttributeModifier CLING =
            new net.minecraft.world.entity.ai.attributes.AttributeModifier(CLING_ID, MainNest.CLING_PACE - 1,
                    net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
    /** A strand clinging is torn off by a player's last stroke, then so many strokes to cut it as a tentacle hanging one. */
    private static final String TORN = "worldlair: NEST TORN", CLING_CUT = "worldlair: NEST CLING CUT";

    /**
     * In the lair's closing {@code nest}'s strand only clings to {@code player}'s legs: their pace cut to
     * {@link MainNest#CLING_PACE} of their own, not stopped, till they run {@link MainNest#TEAR} blocks from where it caught
     * them and it tears off ({@link #clinging}), or it is struck through at their legs ({@link #clingStruck}); nobody is
     * dragged or hung. Its tip stays where it caught them; every client draws it up to their legs and round them.
     */
    private static void clings(ServerLevel level, Lair lair, Nest nest, ServerPlayer player, long now) {
        nest.held = player.getUUID();
        nest.holdAt = now;
        nest.hits = 0;
        nest.haulAt = -1;
        nest.freeAt = -1;
        nest.struckAt.clear();
        slowed(player, true);
        double[] p = nest.way.point(nest.tip);
        level.playSound(null, lair.x + p[0], lair.y + p[1], lair.z + p[2], tremor.sound.TremorSounds.PULL.get(),
                SoundSource.HOSTILE, 1.0F, 0.85F);
        phase(level, lair, nest, MainNest.CLING, now);
        Tremor.LOGGER.info("Lair #{}: in its closing strand {} of cave {}'s main nest clings to {}'s legs at {} {} {}",
                lair.id, nest.which + 1, nest.cave + 1, player.getGameProfile().getName(), (int) Math.floor(player.getX()),
                (int) Math.floor(player.getY()), (int) Math.floor(player.getZ()));
    }

    /** Each tick it clings: torn off once they are {@link MainNest#TEAR} blocks from where it caught them, or gone. */
    private static void clinging(ServerLevel level, Lair lair, Nest nest, long now) {
        ServerPlayer player = level.getPlayerByUUID(nest.held) instanceof ServerPlayer p ? p : null;
        double[] p = nest.way.point(nest.tip);
        if (player == null || player.isDeadOrDying() || player.isSpectator()
                || Math.hypot(player.getX() - lair.x - p[0], player.getZ() - lair.z - p[2]) > MainNest.TEAR) {
            if (player != null) {
                Tremor.LOGGER.info("Lair #{}: {} tears free of the strand of cave {}'s main nest, {} ticks after it clung",
                        lair.id, player.getGameProfile().getName(), nest.cave + 1, now - nest.holdAt);
            }
            unclings(level, lair, nest, player, now, TORN);
            anger(nest, ANGER_FREE, now); // they got away
        }
    }

    /** {@code nest} lets go of the one it clung to ({@code player}, null: gone): their pace theirs, the strand drawn back. */
    private static void unclings(ServerLevel level, Lair lair, Nest nest, ServerPlayer player, long now, String status) {
        if (player != null) {
            slowed(player, false);
        }
        nest.held = null;
        nest.freeAt = now;
        phase(level, lair, nest, MainNest.BACK, now);
        WorldLairs.status(level, status);
    }

    /** {@code player}'s pace cut by a clinging strand ({@code on}) or theirs again; their own client told at once. */
    private static void slowed(ServerPlayer player, boolean on) {
        net.minecraft.world.entity.ai.attributes.AttributeInstance speed =
                player.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED);
        if (speed == null || speed.hasModifier(CLING_ID) == on) {
            return;
        }
        if (on) {
            speed.addOrUpdateTransientModifier(CLING);
        } else {
            speed.removeModifier(CLING_ID);
        }
        if (!player.hasDisconnected()) {
            player.connection.send(new net.minecraft.network.protocol.game.ClientboundUpdateAttributesPacket(player.getId(),
                    java.util.List.of(speed)));
        }
    }

    /**
     * {@code player} strikes the strand clinging to someone (themselves too, at their own legs), near enough, their last
     * stroke {@link NestDrag#GAP} ago: it takes the blow's damage ({@link tremor.item.Blows#struck}) of its life,
     * {@link NestDrag#CLING_LIFE}, a hand's and shears' blows by its own counts; through, it lets go.
     */
    private static void clingStruck(ServerLevel level, Lair lair, Nest nest, ServerPlayer player, long now) {
        ServerPlayer held = level.getPlayerByUUID(nest.held) instanceof ServerPlayer h ? h : null;
        if (held == null || player.isSpectator() || !player.isAlive() || player.distanceTo(held) > STRIKE_REACH
                || now < nest.struckAt.getOrDefault(player.getUUID(), Long.MIN_VALUE) + NestDrag.GAP) {
            return;
        }
        nest.struckAt.put(player.getUUID(), now);
        ItemStack hand = player.getMainHandItem();
        double damage = tremor.item.Blows.struck(player, NestDrag.CLING_LIFE, NestDrag.CLING_HAND, NestDrag.CLING_SHEARS);
        int hits = NestDrag.strike(NestDrag.hits(nest.hits, NestDrag.HAUL), damage, NestDrag.CLING_LIFE);
        nest.hits = NestDrag.hits(nest.hits, NestDrag.HAUL, hits);
        level.playSound(null, held.getX(), held.getY() + 0.3, held.getZ(), tremor.sound.TremorSounds.GRIP_TEAR.get(),
                SoundSource.HOSTILE, hits >= NestDrag.THROUGH ? 1.0F : 0.55F, hits >= NestDrag.THROUGH ? 0.8F : 1.2F + 0.2F * level.random.nextFloat());
        Tremor.LOGGER.info("Lair #{}: {} strikes the strand of cave {}'s main nest clinging to {}, with {} ({} damage): {} of {}{}",
                lair.id, player.getGameProfile().getName(), nest.cave + 1, held.getGameProfile().getName(),
                hand.isEmpty() ? "a bare hand" : hand.getItem(), String.format(Locale.ROOT, "%.1f", damage),
                hits, NestDrag.THROUGH, hits >= NestDrag.THROUGH ? ": through" : "");
        tremor.item.ToolWear.strike(player); // worn as by a blow at a mob (read for the stroke first)
        if (hits < NestDrag.THROUGH) {
            tell(level, lair, nest, now);
            return;
        }
        unclings(level, lair, nest, held, now, CLING_CUT);
        anger(nest, ANGER_CUT + ANGER_FREE, now);
    }

    /**
     * Each tick of the film: the drag's sound at the feet, a check that the held player's client brought them to the
     * nest as the drag ends, the cave woken if they hang too long, and they let go once dropped free (or gone, or dead,
     * or hung far too long).
     */
    private static void hold(ServerLevel level, Lair lair, WorldLairs.Live live, Nest nest, long now) {
        ServerPlayer player = level.getPlayerByUUID(nest.held) instanceof ServerPlayer p ? p : null;
        long t = now - nest.holdAt;
        NestDrag d = nest.drag;
        if (player == null || player.isDeadOrDying() || t > d.hang() + HUNG_MOST) {
            letGo(level, lair, nest, player, now);
            return;
        }
        if (t > d.off() && t < d.end() && (t - d.off()) % 12 == 0) {
            level.playSound(null, player.getX(), player.getY(), player.getZ(), tremor.sound.TremorSounds.CRAWLER_CREEP.get(),
                    SoundSource.HOSTILE, 0.5F, 0.7F);
        }
        if (t == d.end()) {
            level.playSound(null, lair.x + nest.at[0] + 0.5, lair.y + nest.at[1], lair.z + nest.at[2] + 0.5,
                    tremor.sound.TremorSounds.RUMBLE.get(), SoundSource.HOSTILE, 1.0F, 1.1F);
        }
        if (t == d.hang()) {
            double[] p = nest.way.along(d.to);
            double off = Math.hypot(player.getX() - lair.x - p[0], player.getZ() - lair.z - p[2]);
            if (off > ARRIVED) {
                anger(nest, ANGER_FREE, now); // they got away
                Tremor.LOGGER.info("Lair #{}: {} is {} blocks from where cave {}'s strand dragged them: let go", lair.id,
                        player.getGameProfile().getName(), String.format(Locale.ROOT, "%.1f", off), nest.cave + 1);
                letGo(level, lair, nest, player, now);
                return;
            }
            WorldLairs.status(level, "worldlair: NEST HUNG");
        }
        if (nest.freeAt < 0 && !nest.woke && t >= d.hang() + NestDrag.WAKE) {
            if (company(level, lair, live, player)) {
                nest.woke = true;
                wake(level, lair, live, nest, player, player.getGameProfile().getName() + " hangs from its main nest and is not free", now);
            } else if (t == d.hang() + NestDrag.WAKE) {
                Tremor.LOGGER.info("Lair #{}: {} hangs from cave {}'s main nest alone in the lair: its cave is not woken, "
                        + "its tentacles and snakes deal with them", lair.id, player.getGameProfile().getName(), nest.cave + 1);
            }
        }
        if (nest.freeAt >= 0 && now >= nest.freeAt + NestDrag.DROP) {
            anger(nest, ANGER_FREE, now);
            tremor.awakening.Root.grip(player, false);
            nest.held = null;
            nest.tip = 0;
            nest.first.deafUntil = now + FREE_DEAF; // let them get up and away before it hears them again
            nest.first.spared.put(player.getUUID(), now + FREE_DEAF); // nor takes them with a strand already out
            phase(level, lair, nest, MainNest.BACK, now);
            Tremor.LOGGER.info("Lair #{}: {} is free of cave {}'s main nest, {} ticks after they were hung", lair.id,
                    player.getGameProfile().getName(), nest.cave + 1, nest.freeAt - nest.holdAt - d.hang());
            flinch(level, lair, live.nests, nest.cave * MainNest.STRANDS, now);
        }
    }

    /** Another player is "in the lair" in one of its caves or on its way, or this near its way (blocks; {@link #company}). */
    static final double COMPANY = 8;

    /**
     * Whether a player other than {@code player} is in {@code lair} now: alive, not looking on, in one of its caves or on
     * its way or within {@link #COMPANY} blocks of the way. With company, the body a nest drags and hangs wakes the
     * sleepers (the web carries its steps to them, and its cave wakes once it has hung {@link NestDrag#WAKE} ticks), so
     * that small ones come to hinder whoever would free it; alone, only the nest's tentacles and snakes deal with it. The
     * owner, 2026-12-05: «ну наверное если чел соло, то пусть щупальца будут чист да, а если с кем-то, то можно и клещей
     * пускать чтоб мешали».
     */
    static boolean company(ServerLevel level, Lair lair, WorldLairs.Live live, ServerPlayer player) {
        for (ServerPlayer p : level.players()) {
            if (p != player && p.isAlive() && !p.isSpectator()
                    && WorldLairs.level(lair, live.shape, p.getX(), p.getY(), p.getZ(), COMPANY) != Integer.MIN_VALUE) {
                return true;
            }
        }
        return false;
    }

    /**
     * {@code nest}'s cave wakes ({@code why}: one hung too long with company in the lair, a horn or a bell by it): each of
     * its sleepers stirs and lets a small one out at {@code player} (null: nobody, they only stir).
     */
    private static void wake(ServerLevel level, Lair lair, WorldLairs.Live live, Nest nest, ServerPlayer player, String why,
                             long now) {
        level.playSound(null, lair.x + nest.at[0] + 0.5, lair.y + nest.at[1], lair.z + nest.at[2] + 0.5,
                tremor.sound.TremorSounds.RUMBLE.get(), SoundSource.HOSTILE, 1.4F, 0.8F);
        int woke = 0, out = 0;
        for (var e : live.sentries.entrySet()) {
            SleeperEntity s = e.getValue();
            if (s.isRemoved() || live.shape.sleepers.get(e.getKey())[3] != nest.cave) {
                continue;
            }
            s.stir(now);
            woke++;
            if (player != null && WorldLairs.roomFor(live, player) && WorldLairs.mini(level, lair, live, s, player, 1) != null) {
                out++;
            }
        }
        WorldLairs.status(level, "worldlair: NEST WAKES");
        Tremor.LOGGER.info("Lair #{}: cave {} wakes ({}): {} sleepers of it stir, {} small ones out", lair.id, nest.cave + 1,
                why, woke, out);
    }

    /** How far out the strand of {@code nest} lies on the floor now: in a film, to the feet dragged, none once at the nest. */
    private static double tip(Nest nest, long now) {
        if (nest.phase != MainNest.HOLD) {
            return nest.tip;
        }
        long t = now - nest.holdAt;
        return t >= nest.drag.end() ? 0 : nest.drag.arc(t);
    }

    /** {@code nest} lets go of whoever it held (null: gone): it draws back from where it lies. */
    private static void letGo(ServerLevel level, Lair lair, Nest nest, ServerPlayer player, long now) {
        if (player != null) {
            tremor.awakening.Root.grip(player, false);
        }
        nest.tip = tip(nest, now);
        nest.held = null;
        if (!nest.first.alive) { // its nest dead: limp, it dies away from the root out as a part cut off does
            nest.cut = 0;
            nest.cutEnd = (float) nest.tip;
            nest.cutAt = now;
            nest.tip = 0;
        }
        phase(level, lair, nest, MainNest.BACK, now);
    }

    // ---- the strikes ----

    /**
     * A hit on a player a strand holds (a tick's bite, a snake's strike, another player's stroke, anything): no knockback,
     * nor its motion sent to their client (vanilla's throws a hung body about, a block high); hung, every client swings
     * the body on the tentacles instead ({@link NestDrag#swing}), away from the side the hit came from and as hard as
     * the knockback would have been: they are told the push. Nothing of the body or the view is moved by the server.
     */
    private static void onKnockBack(net.neoforged.neoforge.event.entity.living.LivingKnockBackEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        ServerLevel level = player.serverLevel();
        for (WorldLairs.Live live : WorldLairs.lives(level)) {
            for (int c = 0; live.nests != null && c < live.nests.length; c++) {
                Nest nest = live.nests[c];
                if (nest == null || nest.phase != MainNest.HOLD || !player.getUUID().equals(nest.held)) {
                    continue;
                }
                event.setCanceled(true);
                player.hurtMarked = false;
                long now = level.getGameTime();
                Lair lair = WorldLairs.lair(level, live.id);
                if (lair == null || nest.freeAt >= 0 || nest.drag == null || now - nest.holdAt < nest.drag.hang()) {
                    return; // dragged, lifted or dropping: no swing, only no throw
                }
                double x = -event.getRatioX(), z = -event.getRatioZ(), n = Math.hypot(x, z);
                if (n < 1e-4) { // a hit from no side: out from the nest
                    if (nest.way == null) {
                        return;
                    }
                    double[] h = nest.way.point(nest.drag.to);
                    x = h[0] - nest.at[0] - 0.5;
                    z = h[2] - nest.at[2] - 0.5;
                    n = Math.max(1e-4, Math.hypot(x, z));
                }
                float sx = (float) (x / n * event.getStrength()), sz = (float) (z / n * event.getStrength());
                if (nest.swayAt == now) { // a stroke's own knockback and its sprint's: one push
                    nest.swayX += sx;
                    nest.swayZ += sz;
                } else {
                    nest.swayAt = now;
                    nest.swayX = sx;
                    nest.swayZ = sz;
                }
                Tremor.LOGGER.info("Lair #{}: {} hung from cave {}'s main nest is hit: no throw, swung {} toward {} {} ({} "
                                + "degrees out)", lair.id, player.getGameProfile().getName(), nest.cave + 1,
                        String.format(Locale.ROOT, "%.2f", event.getStrength()), String.format(Locale.ROOT, "%.2f", x / n),
                        String.format(Locale.ROOT, "%.2f", z / n), String.format(Locale.ROOT, "%.1f",
                                Math.min(NestDrag.SWING_MOST, NestDrag.SWING * Math.hypot(nest.swayX, nest.swayZ) / NestDrag.KNOCK)));
                tell(level, lair, nest, now);
                return;
            }
        }
    }

    /**
     * {@code player}'s client tells of a stroke at tentacle {@code k} of strand {@code strand} of the nest of cave
     * {@code cave} of the lair told as {@code id}: if it hangs someone (nobody free yet), the player is near and their last stroke counted
     * {@link NestDrag#GAP} ago, it takes the blow's damage ({@link tremor.item.Blows#struck}, a tentacle
     * {@link NestDrag#TENTACLE_LIFE}); the last tentacle through, the one hung drops ({@link NestDrag#DROP}).
     */
    public static void strike(ServerPlayer player, int id, int cave, int strand, int k, float at) {
        ServerLevel level = player.serverLevel();
        long now = level.getGameTime();
        WorldLairs.Live live = null;
        for (WorldLairs.Live l : WorldLairs.lives(level)) {
            if (-1_000_000 - l.id == id) {
                live = l;
            }
        }
        Lair lair = live == null || live.nests == null ? null : WorldLairs.lair(level, live.id);
        if (k == NestDrag.ROOT) { // a hold on a root of its tulip, the root told in the strand's place
            if (lair != null && cave >= 0 && cave * MainNest.STRANDS < live.nests.length && live.nests[cave * MainNest.STRANDS] != null) {
                root(level, lair, live, cave, strand, player, now);
            }
            return;
        }
        if (k == NestDrag.HEART || k >= NestDrag.SNAKE && k < NestDrag.SNAKE + tremor.core.lair.NestSnake.SNAKES) {
            if (lair != null && cave >= 0 && cave * MainNest.STRANDS < live.nests.length && live.nests[cave * MainNest.STRANDS] != null) {
                if (k == NestDrag.HEART) {
                    heart(level, lair, live, cave, player, now);
                } else {
                    snakeStruck(level, lair, live, cave, k - NestDrag.SNAKE, player, now, at >= 0.5f); // at: its head struck
                }
            }
            return;
        }
        int i = cave * MainNest.STRANDS + strand;
        Nest nest = lair == null || cave < 0 || strand < 0 || strand >= MainNest.STRANDS || i >= live.nests.length ? null
                : live.nests[i];
        if (nest != null && k == NestDrag.HAUL) {
            haul(level, lair, nest, player, at, now);
            return;
        }
        if (nest == null || nest.phase != MainNest.HOLD || nest.freeAt >= 0 || k < 0 || k >= NestDrag.TENTACLES
                || now - nest.holdAt < nest.drag.hang() || NestDrag.hits(nest.hits, k) >= NestDrag.THROUGH
                || player.isSpectator() || !player.isAlive() || now < nest.struckAt.getOrDefault(player.getUUID(), Long.MIN_VALUE) + NestDrag.GAP) {
            return;
        }
        ServerPlayer held = level.getPlayerByUUID(nest.held) instanceof ServerPlayer p ? p : null;
        if (held == null || player.distanceToSqr(held.getX(), held.getY() + NestDrag.FEET_UP, held.getZ()) > STRIKE_REACH * STRIKE_REACH) {
            return;
        }
        nest.struckAt.put(player.getUUID(), now);
        ItemStack hand = player.getMainHandItem();
        double damage = tremor.item.Blows.struck(player);
        int hits = NestDrag.strike(NestDrag.hits(nest.hits, k), damage, NestDrag.TENTACLE_LIFE);
        nest.hits = NestDrag.hits(nest.hits, k, hits);
        double fy = held.getY() + NestDrag.FEET_UP;
        level.playSound(null, held.getX(), fy, held.getZ(), tremor.sound.TremorSounds.GRIP_TEAR.get(), SoundSource.HOSTILE,
                hits >= NestDrag.THROUGH ? 1.0F : 0.55F, hits >= NestDrag.THROUGH ? 0.8F : 1.2F + 0.2F * level.random.nextFloat());
        if (NestDrag.free(nest.hits)) {
            nest.freeAt = now;
            WorldLairs.status(level, "worldlair: NEST FREE");
        }
        tell(level, lair, nest, now);
        Tremor.LOGGER.info("Lair #{}: {} strikes tentacle {} of cave {}'s main nest with {} ({} damage): {} of {}{}", lair.id,
                player.getGameProfile().getName(), k + 1, nest.cave + 1, hand.isEmpty() ? "a bare hand" : hand.getItem(),
                String.format(Locale.ROOT, "%.1f", damage), hits, NestDrag.THROUGH,
                nest.freeAt == now ? ": the last through, " + held.getGameProfile().getName() + " drops" : "");
        tremor.item.ToolWear.strike(player); // worn as by a blow at a mob (read for the stroke first)
    }

    /**
     * {@code player}, not the one held, strikes the strand of {@code nest} hauling someone {@code at} blocks from their
     * legs along it, near enough to where that is and their last stroke {@link NestDrag#GAP} ago: it takes the blow's
     * damage ({@link tremor.item.Blows#struck}) of its life, {@link NestDrag#HAUL_LIFE}, a hand's and shears' blows by
     * its own counts. Through, it comes apart there (its clients let its two pieces fall limp), the one dragged is let go where
     * they lie and stands up, and the nest hears nothing for {@link #CUT_DEAF} ticks, as after a release; what is left
     * of it draws back from there. The owner, 2026-12-04: «было бы круто, если бы другой игрок мог обрубить щупальца
     * которые тащат игрока».
     */
    private static void haul(ServerLevel level, Lair lair, Nest nest, ServerPlayer player, float at, long now) {
        if (nest.phase == MainNest.CLING) {
            clingStruck(level, lair, nest, player, now);
            return;
        }
        long t = now - nest.holdAt;
        if (nest.phase != MainNest.HOLD || nest.freeAt >= 0 || t >= nest.drag.end() || player.getUUID().equals(nest.held)
                || player.isSpectator() || !player.isAlive() || !(at >= 0) || at > MainNest.LONGEST + NestDrag.COME
                || now < nest.struckAt.getOrDefault(player.getUUID(), Long.MIN_VALUE) + NestDrag.GAP) {
            return;
        }
        double arc = NestDrag.cutArc(nest.drag.arc(t), at);
        double[] p = nest.way.along(arc);
        double px = lair.x + p[0], py = lair.y + p[1], pz = lair.z + p[2];
        if (player.distanceToSqr(px, py, pz) > STRIKE_REACH * STRIKE_REACH) {
            return;
        }
        nest.struckAt.put(player.getUUID(), now);
        ItemStack hand = player.getMainHandItem();
        double damage = tremor.item.Blows.struck(player, NestDrag.HAUL_LIFE, NestDrag.HAUL_HAND, NestDrag.HAUL_SHEARS);
        int hits = NestDrag.strike(NestDrag.hits(nest.hits, NestDrag.HAUL), damage, NestDrag.HAUL_LIFE);
        nest.hits = NestDrag.hits(nest.hits, NestDrag.HAUL, hits);
        nest.haulAt = at;
        level.playSound(null, px, py + 0.2, pz, tremor.sound.TremorSounds.GRIP_TEAR.get(), SoundSource.HOSTILE,
                hits >= NestDrag.THROUGH ? 1.0F : 0.55F, hits >= NestDrag.THROUGH ? 0.8F : 1.2F + 0.2F * level.random.nextFloat());
        ServerPlayer held = level.getPlayerByUUID(nest.held) instanceof ServerPlayer h ? h : null;
        Tremor.LOGGER.info("Lair #{}: {} strikes the strand of cave {}'s main nest hauling {}, {} blocks from their legs, "
                        + "with {} ({} damage): {} of {}{}", lair.id, player.getGameProfile().getName(), nest.cave + 1,
                held == null ? "nobody" : held.getGameProfile().getName(), String.format(Locale.ROOT, "%.1f", at),
                hand.isEmpty() ? "a bare hand" : hand.getItem(), String.format(Locale.ROOT, "%.1f", damage), hits,
                NestDrag.THROUGH, hits >= NestDrag.THROUGH ? ": through" : "");
        tremor.item.ToolWear.strike(player); // worn as by a blow at a mob (read for the stroke first)
        if (hits < NestDrag.THROUGH) {
            tell(level, lair, nest, now);
            return;
        }
        if (held != null) {
            tremor.awakening.Root.grip(held, false);
        }
        nest.held = null;
        nest.tip = arc;
        anger(nest, ANGER_CUT + ANGER_FREE, now); // a strand of it cut and its catch gone
        nest.first.deafUntil = now + CUT_DEAF; // as after a release: let them get up and away before it hears them again
        phase(level, lair, nest, MainNest.BACK, now);
        WorldLairs.status(level, "worldlair: NEST HAUL CUT");
    }

    // ---- the cut ----

    /** Shears on a face a strand lies on cut it there ({@link #cut}). */
    private static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !(event.getEntity() instanceof ServerPlayer player)
                || event.getFace() == null || !event.getItemStack().is(Tags.Items.TOOLS_SHEAR) || player.isSpectator()) {
            return;
        }
        if (cut(level, player, event.getPos(), event.getFace(), event.getHand())) {
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.SUCCESS);
        }
    }

    /**
     * Shears in {@code hand} of {@code player} on face {@code side} of the block at {@code pos}: if a sleeping lair's
     * strand lies there (out of its nest), it is cut where it first comes onto that face: the part from there to its
     * tip dies away (its clients fade it from the cut out) and gives {@link MainNest#vine} lair vine out of the face; the
     * rest draws back into the nest. Whether it cut one.
     */
    static boolean cut(ServerLevel level, ServerPlayer player, BlockPos pos, net.minecraft.core.Direction side,
                       net.minecraft.world.InteractionHand hand) {
        long now = level.getGameTime();
        for (WorldLairs.Live live : WorldLairs.lives(level)) {
            Lair lair = live.phase == WorldLairs.Phase.ASLEEP && live.nests != null ? WorldLairs.lair(level, live.id) : null;
            if (lair == null) {
                continue;
            }
            int x = pos.getX() - lair.x, y = pos.getY() - lair.y, z = pos.getZ() - lair.z;
            for (Nest nest : live.nests) {
                if (nest == null || !nest.first.alive || nest.way == null || nest.phase == MainNest.REST || nest.phase == MainNest.HOLD) {
                    continue; // one hauling or hanging someone is struck instead (strike)
                }
                double tip = tip(nest, now);
                double arc = nest.way.on(x, y, z, side.ordinal(), tip);
                if (Double.isNaN(arc)) {
                    continue;
                }
                double length = tip - arc;
                int vine = MainNest.vine(length);
                if (vine > 0) {
                    // Off the cut, toward who cut it: cut at the root, out from under the clump.
                    double[] p = nest.way.point(arc);
                    net.minecraft.world.entity.item.ItemEntity item = new net.minecraft.world.entity.item.ItemEntity(level,
                            lair.x + p[0], lair.y + p[1] + 0.15, lair.z + p[2],
                            new ItemStack(tremor.block.TremorBlocks.LAIR_VINE_ITEM.get(), vine));
                    double dx = player.getX() - item.getX(), dz = player.getZ() - item.getZ(), d = Math.max(0.1, Math.hypot(dx, dz));
                    item.setDeltaMovement(dx / d * 0.12, 0.22, dz / d * 0.12);
                    item.setDefaultPickUpDelay();
                    level.addFreshEntity(item);
                }
                ItemStack shears = player.getItemInHand(hand);
                shears.hurtAndBreak(1, player, LivingEntity.getSlotForHand(hand));
                level.playSound(null, pos, SoundEvents.GROWING_PLANT_CROP, SoundSource.BLOCKS, 1.0F, 0.8F);
                level.playSound(null, pos, tremor.sound.TremorSounds.GRIP_TEAR.get(), SoundSource.HOSTILE, 0.6F, 1.4F);
                level.gameEvent(player, GameEvent.SHEAR, pos);
                player.awardStat(Stats.ITEM_USED.get(shears.getItem()));
                player.swing(hand, true);
                nest.cut = (float) arc;
                nest.cutEnd = (float) tip;
                nest.cutAt = now;
                anger(nest, ANGER_CUT, now);
                nest.first.deafUntil = now + CUT_DEAF;
                if (nest.phase == MainNest.HOLD) {
                    letGo(level, lair, nest, player.getUUID().equals(nest.held) ? player
                            : level.getPlayerByUUID(nest.held) instanceof ServerPlayer p ? p : null, now);
                    nest.tip = arc;
                    tell(level, lair, nest, now);
                } else {
                    nest.tip = arc;
                    phase(level, lair, nest, MainNest.BACK, now);
                }
                Tremor.LOGGER.info("Lair #{}: {} cuts the strand of cave {}'s main nest {} blocks from it at {} {} {} ({}): "
                                + "{} blocks of it cut off, {} vine", lair.id, player.getGameProfile().getName(), nest.cave + 1,
                        String.format(Locale.ROOT, "%.1f", arc), pos.getX(), pos.getY(), pos.getZ(), side,
                        String.format(Locale.ROOT, "%.1f", length), vine);
                WorldLairs.status(level, "worldlair: NEST CUT " + vine);
                return true;
            }
        }
        return false;
    }

    // ---- told ----

    /** What the clients near {@code lair} are told of {@code nest}'s strand now. */
    static void tell(ServerLevel level, Lair lair, Nest nest, long now) {
        float rate = now < nest.first.stunUntil ? 0 : nest.phase == MainNest.OUT ? (float) nest.rate
                : nest.phase == MainNest.BACK ? (float) -nest.backRate : 0;
        int held = (nest.phase == MainNest.HOLD || nest.phase == MainNest.CLING)
                && level.getPlayerByUUID(nest.held) instanceof ServerPlayer p ? p.getId() : -1;
        TremorNestPayload told = new TremorNestPayload(-1_000_000 - lair.id, nest.cave, nest.which, nest.phase, (float) nest.tip,
                now, rate, legs(nest), nest.cut, nest.cutEnd, nest.cutAt, held, nest.holdAt,
                nest.drag == null ? -1 : (float) nest.drag.to, nest.hits, nest.freeAt, nest.haulAt, (float) anger(nest, now),
                nest.swayAt, nest.swayX, nest.swayZ, nest.squeezeAt);
        for (ServerPlayer player : level.players()) {
            if (WorldLairs.about(lair, player.getX(), player.getZ(), WorldLairs.STAIN_TRACK)) {
                PacketDistributor.sendToPlayer(player, told);
            }
        }
    }
}
