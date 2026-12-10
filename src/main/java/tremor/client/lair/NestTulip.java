package tremor.client.lair;

import java.util.List;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import tremor.block.LairVeinBlock;
import tremor.block.TremorBlocks;
import tremor.core.lair.MainNest;
import tremor.core.lair.NestRoots;
import tremor.core.lair.TulipShape;
import tremor.core.lair.TulipShape.Lump;
import tremor.core.lair.TulipShape.Petal;

/**
 * The main nest of an ordinary lair's cave as a tulip of flesh (the owner, 2026-12-04, on the bud mock: «Тюльпан, держит
 * чашей ... в обычных логовах как раз будут гнезда, которые просто тебя держат над землей ... сделать наверное когда
 * визуал менее мощным, оставить его для большего логова»): five or six petals of real blocks of flesh in free poses,
 * each keeping a cube's shape, smaller to their tips and darker there, rooted in the floor by a few roots of lumps going
 * into it, oil at their feet; its own by the nest's seed, nothing mirrored. Asleep it is shut and breathes; listening it
 * stands ajar, the petals over a strand out parted for it; holding someone it opens wide as a cup (it never closes over
 * anyone: the great lair's is the one that will), its heart a lit lump of flesh beating in the cup's middle, its wounds
 * the game's own cracks of a block breaking, deeper the less life it has ({@code tremor.core.lair.NestHeart}), flinching
 * when struck. Every change eased. Render thread.
 */
final class NestTulip {
    /** Ajar while a strand of it is out (the share of fully open its petals go to). */
    static final double AJAR = 0.24;
    /**
     * It opens over this many ticks at the quickest, shuts over this many; a petal parts over a strand out over this many;
     * a horn or a bell by it flares it open over this many.
     */
    private static final double OPENS = 24, SHUTS = 40, PARTS = 15, FLARES = 5;
    /**
     * Its breath, the one tell ({@link NestRoots#breath}): on the in-breath its petals clench, drawn in by {@link #CLENCH}
     * (radians) and curled {@link #CURL} tighter, its heart sunk {@link #SINK} (blocks): it listens; on the out-breath
     * they part {@link #width} of the way to open, its heart risen on its stalk as in the open cup, seen from a player's
     * eyes three blocks off: it hears no sneaking step by it then, and a sneaking stroke kills it. Each petal
     * moves {@link #LAG} of a breath after the one before. A breath sound each way, heard within {@link #HEARD} blocks.
     */
    private static final double CLENCH = 0.14, CURL = 0.25, SINK = 0.06, LAG = 0.006, HEARD = 16;
    /**
     * How far its petals' tips peel back on the out-breath, a share of the way to its mouth (probe nest-breath-w): the
     * mouth its heart is seen through, looking down from right over the rim.
     */
    static double width = 0.8;
    /**
     * Angered, its mouth opens less: by the share of its anger to this (smoothed), none at all from it up; it opens wide
     * again as it calms. Eased over {@link #CALMS} ticks.
     */
    static final double NARROW = 0.06, CALMS = 10;
    /** For stills: every tulip's breath held at this point (probe nest-breath-at-b; NaN: as it goes). */
    static double breathHeld = Double.NaN;
    /**
     * Killed by a stroke on its out-breath, it dies as (probe nest-death-a|b): 0, its petals clench on the blow
     * ({@link #SNAP} ticks), shudder till {@link #SHUDDER}, its heart's light going out, then slacken and fall outward,
     * withering, over {@link #SLACKEN}; 1, as its tied roots kill it but quicker: it pales and droops over
     * {@link #PALES} ticks, then falls as any killed one does.
     */
    static int deathLook;
    private static final double SNAP = 4, SHUDDER = 26, SLACKEN = 44, PALES = 30;
    /** Dead, its colour goes down to this share of its own (the mock's state 5), over this many ticks from its death. */
    private static final float[] DEAD = {0.5F, 0.42F, 0.38F};
    private static final double DIES = 60;
    /**
     * Its roots loose ({@link tremor.core.lair.NestRoots}): they rise this far out of the rock at most (blocks: their
     * deepest lump the whole of it, the one at the foot a third), over this many ticks, and draw back over this many.
     */
    private static final double RISE = 0.26, RISES = 20, SINKS = 30;
    /**
     * Each in-breath a loose root drinks ({@link NestRoots#breath}): a shimmer of lighter flesh runs up it from the floor
     * into the tulip, this wide along it (a share of the root), and it swells this much, then holds fast; on the
     * out-breath it is this much duller and sags this far (blocks). Its flesh is drawn in the lair's lit flesh tinted down
     * to its own colour (the flesh's, the grip's) at rest, up to {@link #DRINK} as the shimmer passes: flat colour on its
     * own lumps, no halo, nothing round it lit; in a cave darker than that the lumps the shimmer passes are lit up to
     * {@link #SHINE} (a block's light level) as the lair's veins flash on a beat, or in the cave's own dark (the lair's
     * caves are lit by nothing) no colour of theirs would show at all. The owner, 2026-12-05: «чтоб сами корни это
     * показывали условным "насыщением кислорода" типа чтоб было видно что на вдохе они начинает впитывать грубо говоря
     * что-то может типа переливом».
     */
    private static final double SHIMMER = 0.3, SWELL = 0.1, DULL = 0.22, SAG = 0.03, SHINE = 9;
    private static final float[] FLESH = {0.26F, 0.165F, 0.275F}, GRIP = {0.30F, 0.18F, 0.31F}, DRINK = {0.78F, 0.62F, 0.66F};
    /**
     * Pulled, a root's lumps come out of the floor one by one toward who pulls it (its tip first), till it lies along the
     * floor from the tulip's foot, swung halfway toward them, its tip this much farther out than it lay (blocks: the part of
     * it that was deeper in the rock), bowed this far to a side; pulled out it
     * dries over {@link #DRIES} ticks, darkening by {@link #DRY_DARK} and shrinking by {@link #DRY_SHRINK}, and the petal
     * over it droops this far (radians) and darkens by {@link #WILT}. Jerked back, it shudders down into the rock over
     * {@link #JERK} ticks.
     */
    private static final double PAST = 0.4, BOW = 0.08, DRIES = 60, DRY_DARK = 0.45, DRY_SHRINK = 0.15, DROOP = 0.5, WILT = 0.25,
            JERK = 14;
    /**
     * Tied, the lair's vine winds round a root's middle lump (its {@link #TIED_LUMP}th, the last above the floor), a band
     * of the vine's own hard pixels round it (its dark rim, its lighter core crossing over), wound round as it is held; the root
     * beyond it dries as one pulled out, the petal over it pales (its colour times {@link #PALE}); torn, the vine dies back
     * from its ends over {@link #TORN} ticks, darkening, as broken vine does. All its roots tied, the whole tulip pales and
     * droops this far (radians) over {@link tremor.core.lair.NestRoots#STRANGLE} ticks, then dies.
     */
    private static final int TIED_LUMP = 2;
    private static final double TORN = 30, STRANGLE_DROOP = 0.4;
    private static final float[] PALE = {0.68F, 0.86F, 0.92F};
    private static final net.minecraft.resources.ResourceLocation VINE_RIM =
            net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(tremor.Tremor.MODID, "block/lair_vein"),
            VINE_CORE = net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(tremor.Tremor.MODID, "block/lair_vein_dim");

    /**
     * How far dead the nest of {@code first} is at {@code now} (0 alive .. 1 fallen, dried and shrunk), eased: falling
     * over {@link #DIES} from its death, filling out again over the last minute before it grows back
     * ({@code tremor.core.lair.NestHeart#back}).
     */
    static double dead(LairNests.Nest first, double now) {
        if (first.died == Long.MIN_VALUE) {
            return 0;
        }
        double t = now - first.died, fall = first.death != tremor.core.lair.NestHeart.THRUST ? NestHold.smooth(t / DIES)
                : deathLook == 0 ? NestHold.smooth((t - SHUDDER) / SLACKEN) : NestHold.smooth((t - PALES) / DIES);
        return fall * (1 - tremor.core.lair.NestHeart.back(first.died, now));
    }

    /** How far its petals stand parted at breath {@code b} (0..1): on the out-breath, eased in over its first tenth, shut again by 0.96. */
    static double parted(double b) {
        return b < 0.5 ? 0 : NestHold.smooth((b - 0.5) / 0.1) * (1 - NestHold.smooth((b - 0.86) / 0.1));
    }

    /** How tight its petals clench at breath {@code b} (0..1): at once as the in-breath begins, easing off over its last fifth. */
    static double clenched(double b) {
        return b >= 0.5 ? 0 : NestHold.smooth(b / 0.05) * (1 - NestHold.smooth((b - 0.4) / 0.1));
    }

    /** The dev switches of its looks: {@code breath-w} (the out-breath's width), {@code breath-at-b} (held), {@code breath-live}, {@code death-a|b}. */
    static String dev(String what) {
        if (what.startsWith("breath-at-")) {
            breathHeld = Double.parseDouble(what.substring("breath-at-".length()));
            return "probe: every tulip's breath held at " + breathHeld;
        }
        if (what.equals("breath-live")) {
            breathHeld = Double.NaN;
            return "probe: the tulips breathe as they go";
        }
        if (what.startsWith("breath-")) {
            width = Double.parseDouble(what.substring("breath-".length()));
            return "probe: the tulips' petals part " + width + " of the way to open on the out-breath";
        }
        if (what.equals("death-a") || what.equals("death-b")) {
            deathLook = what.equals("death-a") ? 0 : 1;
            return "probe: killed on the out-breath, a tulip dies as " + (deathLook == 0 ? "clenched, shuddering, slackening" : "pale, drooping");
        }
        throw new IllegalArgumentException("nest-breath-w|breath-at-b|breath-live|death-a|death-b");
    }

    /** A nest's tulip as built from its seed, and how it stands now on this client (eased). */
    static final class State {
        final List<Petal> petals;
        final List<Lump> roots, core;
        /** How far open it is (0 shut .. 1 a cup), each petal parted over a strand out (its lift, its turn aside). */
        double open = Double.NaN;
        /** The bearings its strands out leave it at now (radians round from +x): its petals part over them. */
        double[] gaps = new double[0];
        final double[] lift, aside;
        double at = Double.NaN;
        /** How far its roots stand risen out of the rock, loose (0 drawn back .. 1), eased. */
        double rise;
        /**
         * Each root as drawn: how far drawn out of the floor (lumps, eased), how dried pulled out (0..1, eased); the petal
         * over it (the nearest by its bearing); how far each petal droops over its roots pulled out (0..1).
         */
        final double[] pulled = new double[NestRoots.MOST], dry = new double[NestRoots.MOST], droop;
        final int[] over;
        /** Each root's vine as drawn: how far wound round (0..1, eased); each petal's paling over its roots tied (0..1). */
        final double[] tie = new double[NestRoots.MOST], pale;
        /** Strangled by its tied roots (it stays pale as it dies, till it grows back). */
        boolean choked;
        /**
         * Its breath now ({@link NestRoots#breath}; NaN: not drawn yet), how much of it shows (0 dead), how far its petals
         * stand parted and clenched by it (0..1).
         */
        double breath = Double.NaN, hold, part, clench;
        /** How wide its mouth may open by its anger now (1 calm .. 0 angry), eased. */
        double calm = 1;
        /** Whether its breath turned since it was last eased: 1 to the in-breath, 2 to the out-breath, 0 not. */
        int turned;

        State(long seed) {
            TulipShape shape = new TulipShape(seed);
            petals = shape.petals;
            roots = shape.roots;
            core = shape.core;
            lift = new double[petals.size()];
            aside = new double[petals.size()];
            droop = new double[petals.size()];
            pale = new double[petals.size()];
            over = new int[roots.size() / NestRoots.LUMPS];
            for (int i = 0; i < over.length; i++) {
                Lump foot = roots.get(i * NestRoots.LUMPS);
                double a = Math.atan2(foot.z(), foot.x()), best = Double.MAX_VALUE;
                for (int p = 0; p < petals.size(); p++) {
                    double d = Math.abs(Math.IEEEremainder(petals.get(p).a() - a, 2 * Math.PI));
                    if (d < best) {
                        best = d;
                        over[i] = p;
                    }
                }
            }
        }

        /**
         * Eased on to now: open toward {@code target} (opening faster than it shuts), each petal parted over the strands
         * out at the bearings {@code exits} (radians round from +x; none: closed up again).
         */
        void ease(double target, double[] exits, LairNests.Nest first, double now) {
            boolean loose = first.loose && !fallen, steady = !Double.isNaN(at) && now - at <= 5;
            double dt = Double.isNaN(at) ? 1e9 : Math.max(0, Math.min(5, now - at));
            at = now;
            if (Double.isNaN(open)) {
                open = target;
                rise = loose ? 1 : 0;
                dt = 1e9;
            }
            open += Math.max(-dt / SHUTS, Math.min(dt / (flaring(first, now) ? FLARES : OPENS), target - open));
            // Killed, its breath stays as it was at the blow while it falls (the first look of a thrust: clenched away).
            boolean dying = first.died != Long.MIN_VALUE && now - first.died < 120;
            double alive = 1 - dead(first, now), was = breath;
            breath = !Double.isNaN(breathHeld) ? breathHeld : first.breath(dying ? first.died : now);
            hold = alive * (dying && first.death == tremor.core.lair.NestHeart.THRUST && deathLook == 0
                    ? 1 - NestHold.smooth((now - first.died) / SNAP) : 1);
            part = parted(breath) * hold;
            clench = clenched(breath) * hold;
            double wide = 1 - NestHold.smooth(MainNest.anger(first.anger, first.angerAt, now) / NARROW);
            calm += Math.max(-dt / CALMS, Math.min(dt / CALMS, wide - calm));
            turned = Double.isNaN(was) || !steady || first.died != Long.MIN_VALUE || flaring(first, now) ? 0
                    : breath < was - 0.5 ? 1 : was < 0.5 && breath >= 0.5 ? 2 : 0;
            rise += Math.max(-dt / SINKS, Math.min(dt / RISES, (loose ? 1 : 0) - rise));
            java.util.Arrays.fill(droop, 0);
            java.util.Arrays.fill(pale, 0);
            for (int i = 0; i < over.length; i++) { // drawn out as told, a little faster than pulled; back in as it sinks or jerks
                boolean out = first.rootState[i] == NestRoots.OUT, tied = first.rootState[i] == NestRoots.TIED;
                boolean jerked = first.rootJerk[i] != Long.MIN_VALUE && now - first.rootJerk[i] < JERK;
                double to = out ? NestRoots.LUMPS : first.rootPull[i];
                pulled[i] += Math.max(-dt * (jerked ? 0.6 : 0.1), Math.min(dt * 1.4 * NestRoots.LUMPS / NestRoots.PULL, to - pulled[i]));
                dry[i] += Math.max(-dt / DRIES, Math.min(dt / DRIES, (out || tied ? 1 : 0) - dry[i]));
                tie[i] += Math.max(-dt / 10, Math.min(dt * 1.3 / NestRoots.TIE, (tied ? 1 : first.rootTie[i]) - tie[i]));
                droop[over[i]] = Math.max(droop[over[i]], NestHold.smooth(dry[i]) * NestHold.smooth(pulled[i] / NestRoots.LUMPS));
                if (tied || first.rootTorn[i] == Long.MIN_VALUE || now - first.rootTorn[i] > TORN) {
                    pale[over[i]] = Math.max(pale[over[i]], tied ? NestHold.smooth(dry[i]) : 0);
                }
            }
            gaps = exits;
            for (int i = 0; i < petals.size(); i++) {
                double up = 0, side = 0;
                for (double exit : exits) {
                    double d = Math.IEEEremainder(petals.get(i).a() - exit, 2 * Math.PI), k = Math.max(0, 1 - Math.abs(d) / 1.1);
                    up = Math.max(up, k);
                    side += Math.signum(d) * 0.35 * k;
                }
                lift[i] += Math.max(-dt / PARTS, Math.min(dt / PARTS, up - lift[i]));
                aside[i] += Math.max(-dt / PARTS * 0.35, Math.min(dt / PARTS * 0.35, side - aside[i]));
            }
        }

        /** Dead and fallen: it keeps the player off only round its middle. */
        boolean fallen;

        /**
         * How far out its petals reach from its middle now (blocks across): it keeps the player off as far, a little inside
         * its shut cup's petals (soft flesh: the body against it presses into them), so a player's eye comes near
         * enough over the rim to look down into its mouth.
         */
        double reach() {
            if (fallen) {
                return REACH;
            }
            return REACH + (tremor.core.lair.NestDrag.CUP - REACH) * shown();
        }

        /** How far open it stands now, eased (0 shut .. 1 a cup). */
        double shown() {
            return Double.isNaN(open) ? 0 : NestHold.smooth(open);
        }

        /** Whether it stands ajar now, its heart risen into the gap of its parted petals (struck through it). */
        boolean ajar() {
            return !fallen && !Double.isNaN(open) && open >= 0.8 * AJAR && gaps.length > 0;
        }

        /**
         * Its petals' lumps as last drawn (world): {x, y, z, size, yaw, tilt, spin} each, {@link #boxed} of them: what a
         * stroke at its heart through the gap must pass between ({@link #clear}).
         */
        float[] boxes = new float[7 * 32];
        int boxed;

        void box(double x, double y, double z, double size, float yaw, float tilt, float spin) {
            if (7 * (boxed + 1) > boxes.length) {
                boxes = java.util.Arrays.copyOf(boxes, boxes.length * 2);
            }
            int o = 7 * boxed++;
            boxes[o] = (float) x;
            boxes[o + 1] = (float) y;
            boxes[o + 2] = (float) z;
            boxes[o + 3] = (float) size;
            boxes[o + 4] = yaw;
            boxes[o + 5] = tilt;
            boxes[o + 6] = spin;
        }

        /**
         * Whether the line from {@code a} to {@code b} (world) passes between its petals as last drawn, through no lump of
         * them: a stroke at its heart through the gap of the ajar tulip. The owner, 2026-12-05: «я надеюсь удар не проходит
         * сквозь щупальца а игроку рил в щели надо бить?».
         */
        boolean clear(double ax, double ay, double az, double bx, double by, double bz) {
            for (int i = 0; i < boxed; i++) {
                int o = 7 * i;
                double[] p = local(ax, ay, az, o), q = local(bx, by, bz, o);
                double t0 = 0, t1 = 1;
                boolean through = true;
                for (int k = 0; k < 3 && through; k++) { // the line against the lump's own cube, a slab at a time
                    double d = q[k] - p[k];
                    if (Math.abs(d) < 1e-9) {
                        through = p[k] >= -0.5 && p[k] <= 0.5;
                        continue;
                    }
                    double ta = (-0.5 - p[k]) / d, tb = (0.5 - p[k]) / d;
                    t0 = Math.max(t0, Math.min(ta, tb));
                    t1 = Math.min(t1, Math.max(ta, tb));
                    through = t0 <= t1;
                }
                if (through) {
                    return false;
                }
            }
            return true;
        }

        /** The point {@code x, y, z} (world) in the frame of lump {@code o} of {@link #boxes}: its cube from -0.5 to 0.5 each way. */
        private double[] local(double x, double y, double z, int o) {
            double s = boxes[o + 3], dx = x - boxes[o], dy = y - boxes[o + 1], dz = z - boxes[o + 2];
            double c = Math.cos(boxes[o + 4]), n = Math.sin(boxes[o + 4]); // as cube() turns it, undone: its yaw, its tilt, its spin
            double x1 = c * dx - n * dz, z1 = n * dx + c * dz;
            c = Math.cos(boxes[o + 5]);
            n = Math.sin(boxes[o + 5]);
            double y2 = c * dy + n * z1, z2 = -n * dy + c * z1;
            c = Math.cos(boxes[o + 6]);
            n = Math.sin(boxes[o + 6]);
            return new double[]{(c * x1 - n * z2) / s, y2 / s, (n * x1 + c * z2) / s};
        }

        /** Whether a stroke going {@code dx, dz} comes into it through a gap of its parted petals ({@code NestHeart#GAP}). */
        boolean throughGap(double dx, double dz) {
            double from = Math.atan2(-dz, -dx);
            for (double g : gaps) {
                if (Math.abs(Math.IEEEremainder(from - g, 2 * Math.PI)) <= tremor.core.lair.NestHeart.GAP) {
                    return true;
                }
            }
            return false;
        }

        /**
         * How high its heart's middle stands over the floor now (blocks): sunk in the bud shut, risen into the gap
         * between its parted petals ajar ({@code NestHeart#AJAR_RISE}), on its stalk at the open cup's rim.
         */
        double heartUp() {
            return TulipShape.HEART_UP;
        }

        /** Whether its petals stand parted by its out-breath now, its heart risen between them (struck where a line to it is clear). */
        boolean exhaling() {
            return !fallen && part > 0.3;
        }
    }

    /** The tulip of the nest of strand {@code nest} as a dome {wide from its middle, high} (blocks): what falls slides off it. */
    static double[] dome(WorldLairClient.Known known, LairNests.Nest nest) {
        LairNests.Nest[] nests = LairNests.cached(known);
        State st = nests == null ? null : nests[nest.cave * MainNest.STRANDS].tulip;
        double o = st == null ? 0 : st.shown();
        if (st != null && st.fallen) {
            return new double[]{1.0, 0.7}; // dead: its petals lie flat round its sunk heart
        }
        return new double[]{st == null ? REACH : st.reach(), 1.05};
    }

    /** How far out its shut cup keeps a player off from its middle (blocks; their half width more). */
    static final double REACH = 0.56;

    /** Whether a horn or a bell holds the tulip of {@code first} flared open at {@code now}. */
    static boolean flaring(LairNests.Nest first, double now) {
        return first.flared != Long.MIN_VALUE && now - first.flared < tremor.core.lair.NestHeart.FLARE;
    }

    /** The time spent drawing the tulips' roots since {@link LairNests} last logged its frame time (nanoseconds). */
    static long rootNanos;

    private NestTulip() {
    }

    /**
     * Where the tulip of {@code first} (its nest's first strand) is going: open wide once a strand of it has dragged
     * someone to it or while it flinches, the one it held just cut free (or a horn or a bell flares it); ajar while any
     * is out, else shut; and the bearings its strands out leave it at. Its breath's turns heard by this client's player
     * near it at (mx, my, mz): a slow draw as it clenches, a soft sigh as its petals part.
     */
    static void ease(LairNests.Nest[] nests, LairNests.Nest first, double now, double mx, double my, double mz) {
        double target = 0;
        double[] exits = new double[MainNest.STRANDS];
        int n = 0;
        for (int k = 0; k < MainNest.STRANDS; k++) {
            LairNests.Nest s = nests[first.cave * MainNest.STRANDS + k];
            if (s == null || s.phase == MainNest.REST) {
                continue;
            }
            target = Math.max(target, s.phase == MainNest.HOLD && s.drag != null && now - s.holdAt >= s.drag.end() ? 1 : AJAR);
            if (s.way != null && s.way.size() > 1) {
                double[] p = s.way.point(Math.min(1.4, s.way.length()));
                exits[n++] = Math.atan2(p[2] - first.at[2] - 0.5, p[0] - first.at[0] - 0.5);
            }
        }
        if (now < first.flinchUntil) {
            target = 1;
        }
        if (first.tulip == null) {
            first.tulip = new State(first.seed);
        }
        first.tulip.fallen = first.died != Long.MIN_VALUE;
        if (first.tulip.fallen) {
            // Dead: fallen open a little, nothing out of it; shut again as it grows back.
            target = 0.15 * (1 - tremor.core.lair.NestHeart.back(first.died, now));
            n = 0;
        }
        first.tulip.ease(target, java.util.Arrays.copyOf(exits, n), first, now);
        Minecraft mc = Minecraft.getInstance();
        if (first.tulip.turned != 0 && mc.level != null && mc.player != null && mc.player.distanceToSqr(mx, my, mz) < HEARD * HEARD) {
            boolean in = first.tulip.turned == 1;
            mc.level.playLocalSound(mx, my + 0.8, mz, (in ? tremor.sound.TremorSounds.LISTENER_BREATH : tremor.sound.TremorSounds.SIGH).get(),
                    net.minecraft.sounds.SoundSource.HOSTILE, in ? 0.35F : 0.3F, in ? 0.6F : 1.3F, false);
        }
    }

    /** The tulip of {@code first} at (mx, my, mz) as it stands now ({@link #ease} first), its heart's wounds into {@code cut}. Quads. */
    static int draw(VertexConsumer out, VertexConsumer cut, PoseStack pose, Minecraft mc, LairNests.Nest first, double mx,
                    double my, double mz, double now, int light, Vec3 cam) {
        State st = first.tulip;
        BlockRenderDispatcher blocks = mc.getBlockRenderer();
        BlockState flesh = TremorBlocks.LAIR_VEIN.get().defaultBlockState();
        BlockState[] states = {flesh, flesh.setValue(LairVeinBlock.PULSE, 2), flesh.setValue(LairVeinBlock.PULSE, 1),
                TremorBlocks.LAIR_GRIP.get().defaultBlockState(), TremorBlocks.OILED_STONE.get().defaultBlockState()};
        double open = st.open, dead = dead(first, now), alive = 1 - dead, own = (first.seed & 1023) / 1023.0;
        float tr = 1 - (1 - DEAD[0]) * (float) dead, tg = 1 - (1 - DEAD[1]) * (float) dead, tb = 1 - (1 - DEAD[2]) * (float) dead;
        int n = 0;
        // Its heart: beating (a beat and a lesser one), flinching when struck, its light its own, its wounds cracks.
        // Dead, the heart fills out again as the nest grows back (its light and its cracks with it).
        double share = first.died != Long.MIN_VALUE ? 1 - dead : first.heartShare(now), since = now - first.heartStruck;
        double flinch = first.heartStruck == Long.MIN_VALUE || since < 0 ? 0 : Math.max(0, 1 - since / 8);
        double t = ((now + 97 * own) % 30 + 30) % 30;
        double beat = (t < 4 ? Math.sin(Math.PI * t / 4) : t >= 6 && t < 10 ? 0.6 * Math.sin(Math.PI * (t - 6) / 4) : 0) * alive;
        int cracks = tremor.core.lair.NestHeart.cracks(share, 1);
        // Killed on its out-breath: clenched on the blow, its heart's light going out as it shudders (the first look),
        // or paling and drooping (the second); then it falls as any killed one does ({@link #dead}).
        double died = first.died == Long.MIN_VALUE || first.death != tremor.core.lair.NestHeart.THRUST ? -1 : now - first.died;
        double snap = died < 0 || deathLook != 0 ? 0 : NestHold.smooth(died / SNAP) * (1 - NestHold.smooth((died - SHUDDER) / 20));
        double shudder = died < 0 || deathLook != 0 ? 0 : 0.07 * NestHold.smooth(died / SNAP) * (1 - NestHold.smooth((died - SNAP) / (SHUDDER - SNAP)));
        double beating = died < 0 ? (dead < 0.5 ? 1 : 0) : deathLook == 0 ? 1 - NestHold.smooth(died / SHUDDER) : 1 - NestHold.smooth(died / (PALES + 20));
        int glow = net.minecraft.client.renderer.LightTexture.pack(Math.max(net.minecraft.client.renderer.LightTexture.block(light),
                (int) Math.round(11 * beating)), net.minecraft.client.renderer.LightTexture.sky(light));
        double sunk = TulipShape.HEART_UP - st.heartUp() + 0.06 * snap; // shrunk down a little on the blow that kills it
        for (int i = 0; i < st.core.size(); i++) {
            Lump l = st.core.get(i);
            BlockState state = l.look() == 2 && dead > 0.5 ? states[3] : l.look() == 2 && share < 0.4 ? states[1] : states[l.look()];
            double jolt = 0.05 * flinch * Math.sin(now * 2.3 + 1.9 * i), size = l.size() * (1 + 0.07 * beat - 0.1 * flinch) * (1 - 0.35 * dead);
            double y = my + l.y() - sunk + 0.5 * jolt; // dead, it sinks with the fallen cup
            n += cube(out, pose, blocks, state, mx + l.x() + jolt, y, mz + l.z() - jolt, size, l.yaw(), l.tilt(), l.spin(),
                    l.look() == 2 ? glow : light, cam, tr, tg, tb);
            if (cracks >= 0 && i < 3) { // the heart and the two against it; not its stalk
                n += cracks(cut, pose, mx + l.x() + jolt, y, mz + l.z() - jolt, size, l.yaw(), l.tilt(), l.spin(), cracks, light, cam);
            }
        }
        // Its roots: loose, risen out of the rock (the deepest lumps the most), drinking on the in-breath, slack on the out;
        // pulled, drawn out along the floor, drying; tied, the vine round one.
        long rootsBegan = System.nanoTime();
        for (int i = 0; i < 0 * st.over.length; i++) { // shortcut: roots not drawn (briefs/nestcup.md: they go entirely), removed in step 2
            for (int k = 0; k < NestRoots.LUMPS; k++) {
                Lump l = st.roots.get(i * NestRoots.LUMPS + k);
                double[] r = rootLump(first, i, k, now);
                float lit = (float) r[4], dull = (float) ((1 - DULL * r[6]) * (1 - DRY_DARK * r[5]));
                float[] its = l.look() == 3 ? GRIP : FLESH;
                boolean oil = l.look() == 4;
                int shone = (light & 0xFFFF0000) | Math.max(light & 0xFFFF, (int) Math.round(16 * SHINE * lit)); // eased: a fraction of a level
                n += cube(out, pose, blocks, oil ? states[4] : states[2], mx + r[0], my + r[1], mz + r[2], r[3], l.yaw(), l.tilt(),
                        l.spin(), oil ? light : shone, cam,
                        tr * dull * (oil ? 1 : its[0] + (DRINK[0] - its[0]) * lit), tg * dull * (oil ? 1 : its[1] + (DRINK[1] - its[1]) * lit),
                        tb * dull * (oil ? 1 : its[2] + (DRINK[2] - its[2]) * lit));
                if (k == TIED_LUMP) {
                    double torn = first.rootTorn[i] == Long.MIN_VALUE ? -1 : (now - first.rootTorn[i]) / TORN;
                    n += tie(out, pose, mc, mx + r[0], my + r[1], mz + r[2], r[3], l.yaw(), l.tilt(), l.spin(),
                            torn >= 0 && torn < 1 ? 1 : st.tie[i], torn >= 0 && torn < 1 ? torn : 0, first.seed + 31L * i, light, cam,
                            tr, tg, tb);
                }
            }
        }
        rootNanos += System.nanoTime() - rootsBegan;
        // All its roots tied: it pales and droops till it dies (then falls as any killed one, from there).
        // Killed on its out-breath (the second look): it pales and droops as it dies, over its own while.
        boolean paling = died >= 0 && deathLook == 1;
        double choked = paling ? NestHold.smooth(died / PALES) * (1 - tremor.core.lair.NestHeart.back(first.died, now))
                : first.strangled == Long.MIN_VALUE ? first.died != Long.MIN_VALUE && st.choked ? 1 - tremor.core.lair.NestHeart.back(first.died, now) : 0
                : NestHold.smooth((now - first.strangled) / NestRoots.STRANGLE);
        if (first.strangled != Long.MIN_VALUE) {
            st.choked = true;
        } else if (first.died == Long.MIN_VALUE) {
            st.choked = false;
        }
        // A horn or a bell by it: it convulses, hard at first and less as its tulip stands flared open.
        double flare = first.flared == Long.MIN_VALUE || now - first.flared > tremor.core.lair.NestHeart.FLARE + 10 ? 0
                : NestHold.smooth((now - first.flared) / 2) * (1 - NestHold.smooth((now - first.flared) / (tremor.core.lair.NestHeart.FLARE + 10)));
        st.boxed = 0;
        for (int i = 0; i < st.petals.size(); i++) {
            Petal p = st.petals.get(i);
            double b = st.breath - LAG * i, part = parted(b - Math.floor(b)) * st.hold, clench = clenched(b - Math.floor(b)) * st.hold;
            double lifted = Math.min(1, open + 0.45 * st.lift[i] * (1 - open)); // parted over a strand out
            double o = NestHold.smooth((lifted - p.delay()) / p.span()), tight = (clench * (1 - open) + 1.4 * snap) * (1 - dead);
            double mouth = width * part * st.calm * (1 - open); // its tips peeled back on the out-breath, less angered
            double quiver = 0.025 * Math.sin(now * 0.9 + 1.7 * i) * Math.sin(Math.PI * Math.min(1, open / 0.5)) * alive;
            double shake = shudder * Math.sin(now * 3.1 + 1.7 * i) + 0.16 * flare * Math.sin(now * 2.6 + 1.9 * i) * Math.sin(now * 0.83 + i);
            double phi = lerp(lerp(lerp(p.shut()[0], p.mouth()[0], mouth), p.open()[0], o), p.dead()[0], dead) - CLENCH * tight
                    + quiver + shake + DROOP * st.droop[i] + STRANGLE_DROOP * choked;
            double curl = lerp(lerp(lerp(p.shut()[1], p.mouth()[1], mouth), p.open()[1], o), p.dead()[1], dead) - CURL * tight;
            double a = p.a() + st.aside[i], rad = p.r0(), y = p.y0() - 0.12 * dead, ca = Math.cos(a), sa = Math.sin(a);
            double grow = (1 + 0.03 * clench + 0.04 * flare * Math.sin(now * 1.9 + i)) * (1 - 0.22 * dead);
            double[] s = p.sizes();
            for (int k = 0; k < s.length; k++) {
                double size = s[k] * grow, side = p.twist() * k * 0.12;
                float wilt = (float) (1 - WILT * st.droop[i]), wan = (float) Math.max(st.pale[i], choked); // over a root pulled out, tied
                st.box(mx + ca * rad - sa * side, my + y, mz + sa * rad + ca * side, size, (float) (Math.PI / 2 - a) + p.jitter()[3 * k],
                        (float) phi + p.jitter()[3 * k + 1], p.jitter()[3 * k + 2]);
                n += cube(out, pose, blocks, states[p.tone()[k]], mx + ca * rad - sa * side, my + y, mz + sa * rad + ca * side,
                        size, (float) (Math.PI / 2 - a) + p.jitter()[3 * k], (float) phi + p.jitter()[3 * k + 1],
                        p.jitter()[3 * k + 2], light, cam, tr * wilt * (1 - (1 - PALE[0]) * wan), tg * wilt * (1 - (1 - PALE[1]) * wan),
                        tb * wilt * (1 - (1 - PALE[2]) * wan));
                if (k + 1 < s.length) {
                    double step = 0.75 * (s[k] + s[k + 1]) / 2 * grow, phi2 = phi + curl * step / grow, m = (phi + phi2) / 2;
                    rad += Math.sin(m) * step;
                    y += Math.cos(m) * step;
                    phi = phi2;
                }
            }
        }
        return n;
    }

    /**
     * Root {@code i}'s lump {@code k} of the tulip of {@code first} as it is drawn at {@code now} ({@link #ease} first):
     * {x, y, z} from the nest's middle (y up from its floor), its size, how lit by the drink's shimmer (0..1), how dried
     * pulled out (0..1), how slack (0..1). In the rock or risen loose, drinking on the in-breath and slack on the out;
     * pulled, its lumps drawn out of the floor one by one, its tip first, till it lies along the floor from the tulip's
     * foot to past where it went in, toward who pulled it; jerked back, shuddering down into the rock.
     */
    static double[] rootLump(LairNests.Nest first, int i, int k, double now) {
        State st = first.tulip;
        Lump l = st.roots.get(i * NestRoots.LUMPS + k);
        double dead = dead(first, now), phase = first.breath(now);
        double loose = first.rootState[i] == NestRoots.IN ? NestHold.smooth(st.rise) * (1 - dead) : 0;
        double risen = first.rootState[i] == NestRoots.TIED ? 1 - dead : loose; // tied, it stays as it was taken, choked
        double out = NestHold.smooth(Math.max(0, Math.min(1, st.pulled[i] - (NestRoots.LUMPS - 1 - k)))); // this lump drawn out
        double swell = loose * (1 - out) * (phase < 0.5 ? NestHold.smooth(phase / 0.25) : 1 - NestHold.smooth((phase - 0.5) / 0.1));
        double slack = loose * (phase < 0.5 ? 0 : NestHold.smooth((phase - 0.5) / 0.1) * (1 - NestHold.smooth((phase - 0.9) / 0.1)));
        double front = phase < 0.5 ? 1.25 - 1.6 * phase / 0.45 : 9; // the shimmer's middle along it: from the floor (1) on into the tulip
        double lit = NestHold.smooth(Math.max(0, 1 - Math.abs(l.u() - front) / SHIMMER)) * loose * (1 - out);
        double x = l.x(), y = l.y() + RISE * risen * (0.35 + 0.65 * l.u()) - SAG * slack, z = l.z();
        if (out > 0) { // from its foot along the floor, swung halfway from its own way toward who pulls it, no longer than it was
            Lump foot = st.roots.get(i * NestRoots.LUMPS), tip = st.roots.get(i * NestRoots.LUMPS + NestRoots.LUMPS - 1);
            double rx = tip.x() - foot.x(), rz = tip.z() - foot.z(), len = Math.max(1e-6, Math.hypot(rx, rz));
            double ox = rx / len + Math.cos(first.rootYaw[i]), oz = rz / len + Math.sin(first.rootYaw[i]), on = Math.hypot(ox, oz);
            ox = on < 0.2 ? rx / len : ox / on;
            oz = on < 0.2 ? rz / len : oz / on;
            double f = k / (NestRoots.LUMPS - 1.0), reach = f * len + PAST * f * f;
            double bow = (((first.seed >> i) & 1) == 0 ? BOW : -BOW) * Math.sin(Math.PI * f);
            x += (foot.x() + ox * reach - bow * oz - x) * out;
            z += (foot.z() + oz * reach + bow * ox - z) * out;
            y += (l.size() * 0.42 - y) * out; // lying on the floor, a little sunk in it
        }
        double dry = NestHold.smooth(st.dry[i]), j = now - first.rootJerk[i];
        y -= 0.03 * dry + 0.1 * dead;
        if (first.rootJerk[i] != Long.MIN_VALUE && j >= 0 && j < JERK) { // jerked back: a shudder down into the rock
            double shake = 1 - j / JERK;
            x += 0.05 * shake * Math.sin(j * 2.9 + k * 1.7);
            z += 0.05 * shake * Math.cos(j * 2.3 + k);
            y -= 0.07 * shake;
        }
        return new double[]{x, y, z, l.size() * (1 + SWELL * swell - 0.04 * slack) * (1 - DRY_SHRINK * dry), lit, dry, slack};
    }

    /**
     * The lair's vine wound round a lump placed as {@link #cube} places it: a band three of the world's pixels high round
     * its four sides, each pixel one flat colour of the vine's own (its dark rim), two strands of its lighter core crossing
     * over it as they go round; {@code wound} of the way round (0..1); dying {@code torn} of the way (0..1: gone from both
     * its ends to its middle, darkening); its own by {@code seed}. Quads.
     */
    private static int tie(VertexConsumer out, PoseStack pose, Minecraft mc, double x, double y, double z, double size, float yaw,
                           float tilt, float spin, double wound, double torn, long seed, int light, Vec3 cam, float r, float g, float b) {
        int cells = Math.max(3, (int) Math.round(size * 16)), round = 4 * cells; // its side in the world's pixels
        int shown = (int) Math.round(round * Math.max(0, Math.min(1, wound))), lo = (int) Math.round(round / 2.0 * torn), hi = round - lo;
        if (shown <= lo || size < 0.02) {
            return 0;
        }
        var atlas = mc.getModelManager().getAtlas(net.minecraft.client.renderer.texture.TextureAtlas.LOCATION_BLOCKS);
        net.minecraft.client.renderer.texture.TextureAtlasSprite core = atlas.getSprite(VINE_CORE), rim = atlas.getSprite(VINE_RIM);
        float fade = (float) (1 - 0.5 * torn);
        pose.pushPose();
        pose.translate(x - cam.x, y - cam.y, z - cam.z);
        pose.mulPose(Axis.YP.rotation(yaw));
        pose.mulPose(Axis.XP.rotation(tilt));
        pose.mulPose(Axis.YP.rotation(spin));
        pose.scale((float) size, (float) size, (float) size);
        pose.translate(-0.5, -0.5, -0.5);
        PoseStack.Pose last = pose.last();
        int phase = (int) (seed & 7), mid = cells / 2, n = 0;
        for (int at = lo; at < Math.min(shown, hi); at++) {
            for (int v = mid - 1; v <= mid + 1; v++) {
                boolean strand = Math.floorMod(at + v + phase, 3) == 0 || Math.floorMod(at - v + phase, 4) == 0;
                float k = (strand ? 1F : 0.55F) * fade;
                n += texel(out, last, at / cells, cells, at % cells, v, strand ? core : rim, (int) ((seed >> (at % 13)) & 15),
                        light, k * r, k * g, k * b);
            }
        }
        pose.popPose();
        return n;
    }

    /**
     * Pixel {@code u, v} of a {@code cells} by {@code cells} grid (v up) on side {@code face} of the unit cube (0 south,
     * 1 east, 2 north, 3 west, round it), just off it, one flat colour: texel {@code px} of {@code sprite}'s middle row.
     */
    private static int texel(VertexConsumer out, PoseStack.Pose pose, int face, int cells, int u, int v,
                             net.minecraft.client.renderer.texture.TextureAtlasSprite sprite, int px, int light, float r, float g, float b) {
        float e = 0.02F, a0 = u / (float) cells, a1 = (u + 1) / (float) cells, b0 = v / (float) cells, b1 = (v + 1) / (float) cells;
        float[][] corners = {{a0, b0}, {a1, b0}, {a1, b1}, {a0, b1}};
        float nx = face == 1 ? 1 : face == 3 ? -1 : 0, nz = face == 0 ? 1 : face == 2 ? -1 : 0;
        float tu = sprite.getU((px + 0.5F) / 16F), tv = sprite.getV(8.5F / 16F);
        for (float[] q : corners) {
            float s = q[0], t = q[1];
            float x = face == 0 ? s : face == 1 ? 1 + e : face == 2 ? 1 - s : -e;
            float z = face == 0 ? 1 + e : face == 1 ? 1 - s : face == 2 ? -e : s;
            out.addVertex(pose, x, t, z).setColor(r, g, b, 1F).setUv(tu, tv)
                    .setOverlay(net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY).setLight(light)
                    .setNormal(pose, nx, 0, nz);
        }
        return 1;
    }

    private static int cube(VertexConsumer out, PoseStack pose, BlockRenderDispatcher blocks, BlockState state, double x,
                            double y, double z, double size, float yaw, float tilt, float spin, int light, Vec3 cam, float r,
                            float g, float b) {
        if (size < 0.02) {
            return 0;
        }
        pose.pushPose();
        pose.translate(x - cam.x, y - cam.y, z - cam.z);
        pose.mulPose(Axis.YP.rotation(yaw));
        pose.mulPose(Axis.XP.rotation(tilt));
        pose.mulPose(Axis.YP.rotation(spin));
        pose.scale((float) size, (float) size, (float) size);
        pose.translate(-0.5, -0.5, -0.5);
        LairVeins.cube(out, pose.last(), blocks.getBlockModel(state), state, light, r, g, b);
        pose.popPose();
        return 6;
    }

    /** The game's own cracks of a block breaking at {@code stage} over the lump placed as {@link #cube} places it. Quads. */
    private static int cracks(VertexConsumer cut, PoseStack pose, double x, double y, double z, double size, float yaw,
                              float tilt, float spin, int stage, int light, Vec3 cam) {
        if (size < 0.02) {
            return 0;
        }
        pose.pushPose();
        pose.translate(x - cam.x, y - cam.y, z - cam.z);
        pose.mulPose(Axis.YP.rotation(yaw));
        pose.mulPose(Axis.XP.rotation(tilt));
        pose.mulPose(Axis.YP.rotation(spin));
        pose.scale((float) size, (float) size, (float) size);
        pose.translate(-0.5, -0.5, -0.5);
        ResonantSight.cracks(cut, pose.last(), stage, light);
        pose.popPose();
        return 6;
    }

    private static double lerp(double a, double b, double k) {
        return a + (b - a) * k;
    }
}
