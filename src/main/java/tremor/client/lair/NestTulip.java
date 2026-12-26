package tremor.client.lair;

import java.util.List;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import org.joml.Quaternionf;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import tremor.block.LairVeinBlock;
import tremor.block.TremorBlocks;
import tremor.core.lair.MainNest;
import tremor.core.lair.NestHand;
import tremor.core.lair.NestHeart;
import tremor.core.lair.PetalFold;
import tremor.core.lair.TulipShape;
import tremor.core.lair.TulipShape.Lump;
import tremor.core.lair.TulipShape.Petal;

/**
 * The main nest of an ordinary lair's cave as a tulip of flesh (the owner, 2026-12-04, on the bud mock: «Тюльпан, держит
 * чашей ... в обычных логовах как раз будут гнезда, которые просто тебя держат над землей ... сделать наверное когда
 * визуал менее мощным, оставить его для большего логова»): a slim cup of seven or eight petals of real blocks of flesh in
 * free poses, each keeping a cube's shape, its heart a lit lump of flesh at its bottom (the owner, 2026-12-10: «сейчас
 * давай сердце на дне сделай»); its own by the nest's seed, nothing mirrored. Shut, it is a bud and breathes: on the
 * in-breath its petals clench, on the out-breath their tips peel back into a mouth over the heart, seen only from right
 * over the rim and only while it is calm. Holding someone it opens wide as a cup (it never closes over anyone: the great
 * lair's is the one that will), its heart beating at the bottom, its wounds the game's own cracks of a block breaking,
 * deeper the less life it has ({@code tremor.core.lair.NestHeart}), flinching when struck. A strand going out of it opens
 * no side of it. Every change eased. Render thread.
 */
final class NestTulip {
    /** It opens over this many ticks at the quickest, shuts over this many. */
    private static final double OPENS = 24, SHUTS = 40;
    /**
     * Its breath, the one tell ({@link tremor.core.lair.NestBreath#breath}): on the in-breath its petals clench, drawn in
     * by {@link #CLENCH} (radians) and curled {@link #CURL} tighter: it listens; on the out-breath their tips peel back
     * {@link #width} of the way to its mouth: it hears no sneaking step by it then, and its heart is seen down the mouth.
     * Each petal moves {@link #LAG} of a breath after the one before. A breath sound each way, heard within
     * {@link #HEARD} blocks.
     */
    private static final double CLENCH = 0.14, CURL = 0.25, LAG = 0.006, HEARD = 16;
    /** Round a hand it caught its petals swell by so much of their size: only so does the hand go out of sight in them. */
    private static final double SWELLS = 0.18;
    /** The most petals a nest has. */
    private static final int FITS = 8;
    /**
     * How far its petals' tips peel back on the out-breath, a share of the way to its mouth (probe nest-breath-w): the
     * mouth its heart is seen through, looking down from right over the rim. The owner chose the widest of three, «Рот
     * 1,0» (2026-12-10): from the rim it shows from all round standing, from 319 of 360 degrees sneaking, and standing
     * from some half the way round 1.5 blocks off.
     */
    static double width = 1.0;
    /** Angered, its mouth opens less ({@link NestHeart#NARROW}), eased over this many ticks: wide again as it calms. */
    static final double CALMS = 10;
    /**
     * On the out-breath the faces of its petals turned to its heart take the heart's red light, up to this much (a block's
     * light level) as its mouth opens wide, the more the more they face it: over the near petals' tips one sees the far
     * ones' inner faces lit in the cave's dark, coming and going with the breath (the lead's offer, the owner: «Да,
     * покажи»). On in the test build so he can judge it in game (his «в игре потом гляну»); probe nest-glow-on|off.
     */
    static boolean glow = true;
    private static final double GLOW = 9;
    /** For stills: every tulip's breath held at this point (probe nest-breath-at-b; NaN: as it goes). */
    static double breathHeld = Double.NaN;
    /**
     * Killed by a stroke down its mouth, its petals clench on the blow ({@link #SNAP} ticks), shudder till
     * {@link #SHUDDER}, its heart's light going out, then slacken and fall outward, withering, over {@link #SLACKEN}.
     */
    private static final double SNAP = 4, SHUDDER = 26, SLACKEN = 44;
    /** Dead, its colour goes down to this share of its own (the mock's state 5), over this many ticks from its death. */
    private static final float[] DEAD = {0.5F, 0.42F, 0.38F};
    private static final double DIES = 60;
    /**
     * How far out its shut cup keeps a player off from its middle (blocks; their half width more): a little inside its
     * petals (soft flesh: the body against it presses into them), so a player's eye comes near enough over the rim to
     * look down into its mouth.
     */
    static final double REACH = 0.56;
    /** A cube's faces' outward ways in its own frame, by {@link net.minecraft.core.Direction#get3DDataValue}. */
    private static final double[][] FACES = {{0, -1, 0}, {0, 1, 0}, {0, 0, -1}, {0, 0, 1}, {-1, 0, 0}, {1, 0, 0}};

    /**
     * How far dead the nest of {@code first} is at {@code now} (0 alive .. 1 fallen, dried and shrunk), eased: falling
     * over {@link #DIES} from its death (killed down its mouth, after its shudder), filling out again over the last minute
     * before it grows back ({@code tremor.core.lair.NestHeart#back}).
     */
    static double dead(LairNests.Nest first, double now) {
        if (first.died == Long.MIN_VALUE) {
            return 0;
        }
        double t = now - first.died, fall = first.death != NestHeart.THRUST ? NestHold.smooth(t / DIES)
                : NestHold.smooth((t - SHUDDER) / SLACKEN);
        return fall * (1 - NestHeart.back(first.died, now));
    }

    /** How far its petals stand parted at breath {@code b} (0..1): on the out-breath, eased in over its first tenth, shut again by 0.96. */
    static double parted(double b) {
        return b < 0.5 ? 0 : NestHold.smooth((b - 0.5) / 0.1) * (1 - NestHold.smooth((b - 0.86) / 0.1));
    }

    /** How tight its petals clench at breath {@code b} (0..1): at once as the in-breath begins, easing off over its last fifth. */
    static double clenched(double b) {
        return b >= 0.5 ? 0 : NestHold.smooth(b / 0.05) * (1 - NestHold.smooth((b - 0.4) / 0.1));
    }

    /**
     * The dev switches of its looks: {@code breath-w} (the mouth's width), {@code breath-at-b} (held), {@code breath-live},
     * {@code glow-on|off} (the heart's light on its petals' inner faces on the out-breath).
     */
    static String dev(String what) {
        if (what.equals("glow-on") || what.equals("glow-off")) {
            glow = what.equals("glow-on");
            return "probe: the heart's light on the petals' inner faces on the out-breath " + (glow ? "on" : "off");
        }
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
            return "probe: the tulips' mouths open " + width + " of the way on the out-breath";
        }
        throw new IllegalArgumentException("nest-breath-w|breath-at-b|breath-live|glow-on|glow-off");
    }

    /** A nest's tulip as built from its seed, and how it stands now on this client (eased). */
    static final class State {
        final List<Petal> petals;
        final List<Lump> core;
        /** How far open it is (0 shut .. 1 a cup). */
        double open = Double.NaN;
        double at = Double.NaN;
        /**
         * Its breath now ({@link tremor.core.lair.NestBreath#breath}; NaN: not drawn yet), how much of it shows (0 dead),
         * how far its petals stand parted and clenched by it (0..1).
         */
        double breath = Double.NaN, hold, part, clench;
        /** How wide its mouth may open by its anger now (1 calm .. 0 angry), eased. */
        double calm = 1;
        /** Whether its breath turned since it was last eased: 1 to the in-breath, 2 to the out-breath, 0 not. */
        int turned;

        State(long seed) {
            TulipShape shape = new TulipShape(seed);
            petals = shape.petals;
            core = shape.core;
        }

        /** Eased on to now: open toward {@code target} (opening faster than it shuts), breathing. */
        void ease(double target, LairNests.Nest first, double now) {
            boolean steady = !Double.isNaN(at) && now - at <= 5;
            double dt = Double.isNaN(at) ? 1e9 : Math.max(0, Math.min(5, now - at));
            at = now;
            if (Double.isNaN(open)) {
                open = target;
                dt = 1e9;
            }
            open += Math.max(-dt / SHUTS, Math.min(dt / OPENS, target - open));
            // Killed, its breath stays as it was at the blow while it falls (clenched away by the blow).
            boolean dying = first.died != Long.MIN_VALUE && now - first.died < 120;
            double alive = 1 - dead(first, now), was = breath;
            breath = !Double.isNaN(breathHeld) ? breathHeld : first.breath(dying ? first.died : now);
            hold = alive * (dying && first.death == NestHeart.THRUST ? 1 - NestHold.smooth((now - first.died) / SNAP) : 1);
            part = parted(breath) * hold;
            clench = clenched(breath) * hold;
            double wide = NestHeart.calm(MainNest.anger(first.anger, first.angerAt, now));
            calm += Math.max(-dt / CALMS, Math.min(dt / CALMS, wide - calm));
            turned = Double.isNaN(was) || !steady || first.died != Long.MIN_VALUE ? 0
                    : breath < was - 0.5 ? 1 : was < 0.5 && breath >= 0.5 ? 2 : 0;
        }

        /**
         * How far each petal closes against what is in its cup ({@link PetalFold#closed}; 1: all the way) and, after all
         * those, the share of its size left it ({@link PetalFold#fit}), eased, and when last.
         */
        private final double[] folds = new double[2 * FITS];
        private double foldAt = Double.NaN, folding;
        /** How each petal was last found to fit between an arm and the body over it, and in which tick. */
        private final double[][] fits = new double[FITS][];
        private final long[] fitAt = new long[FITS];

        /** {@link PetalFold#fit} for petal {@code i}, asked once a tick: many stances are looked at, and it is eased to. */
        double[] fits(int i, Petal p, double phi, double curl, double[] on, double[][] cup, double[][] body, double now) {
            if (fits[i] == null || fitAt[i] != (long) now) {
                fits[i] = PetalFold.fit(p, phi, curl, on, cup, body);
                fitAt[i] = (long) now;
            }
            return fits[i];
        }

        /** Petal {@code i} closing {@code to} of its way now: pushed out quickly, coming back slowly. */
        double fold(int i, double to, double now) {
            if (i == 0) { // the first petal of a frame
                folding = Double.isNaN(foldAt) ? 1e3 : Math.max(0, Math.min(5, now - foldAt));
                foldAt = now;
            }
            double was = 1 - folds[i];
            folds[i] = 1 - (was + (to - was) * (1 - Math.exp(-folding / (to < was ? 0.5 : 2.5))));
            return 1 - folds[i];
        }

        /** Dead and fallen: it keeps the player off only round its middle. */
        boolean fallen;

        /** How far out its petals reach from its middle now (blocks across): it keeps the player off as far ({@link #REACH}). */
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

        /**
         * Its petals' lumps as last drawn (world): {x, y, z, size, yaw, tilt, spin} each, {@link #boxed} of them: what a
         * line from an eye to its heart must pass between ({@link #clear}), what a blow on its petals meets ({@link #hit}).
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
         * them: one strikes its heart only where one sees it. The owner, 2026-12-05: «я надеюсь удар не проходит сквозь
         * щупальца а игроку рил в щели надо бить?».
         */
        boolean clear(double ax, double ay, double az, double bx, double by, double bz) {
            for (int i = 0; i < boxed; i++) {
                if (enters(ax, ay, az, bx, by, bz, 7 * i) <= 1) {
                    return false;
                }
            }
            return true;
        }

        /**
         * How far along the line from {@code a} to {@code b} (world: 0 at a, 1 at b) it first meets a lump of its petals
         * as last drawn, or 2: none.
         */
        double hit(double ax, double ay, double az, double bx, double by, double bz) {
            double best = 2;
            for (int i = 0; i < boxed; i++) {
                best = Math.min(best, enters(ax, ay, az, bx, by, bz, 7 * i));
            }
            return best;
        }

        /** Where the line from {@code a} to {@code b} enters lump {@code o} of {@link #boxes} (0..1), or 2: it misses it. */
        private double enters(double ax, double ay, double az, double bx, double by, double bz, int o) {
            double[] p = local(ax, ay, az, o), q = local(bx, by, bz, o);
            double t0 = 0, t1 = 1;
            for (int k = 0; k < 3; k++) { // the line against the lump's own cube, a slab at a time
                double d = q[k] - p[k];
                if (Math.abs(d) < 1e-9) {
                    if (p[k] < -0.5 || p[k] > 0.5) {
                        return 2;
                    }
                    continue;
                }
                double ta = (-0.5 - p[k]) / d, tb = (0.5 - p[k]) / d;
                t0 = Math.max(t0, Math.min(ta, tb));
                t1 = Math.min(t1, Math.max(ta, tb));
                if (t0 > t1) {
                    return 2;
                }
            }
            return t0;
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

        /** How high its heart's middle stands over the floor (blocks): at the bottom of its cup, risen as it opens. */
        double heartUp() {
            return TulipShape.heartUp(shown());
        }
    }

    /** The tulip of the nest of strand {@code nest} as a dome {wide from its middle, high} (blocks): what falls slides off it. */
    static double[] dome(WorldLairClient.Known known, LairNests.Nest nest) {
        LairNests.Nest[] nests = LairNests.cached(known);
        State st = nests == null ? null : nests[nest.cave * MainNest.STRANDS].tulip;
        if (st != null && st.fallen) {
            return new double[]{1.0, 0.7}; // dead: its petals lie flat round its sunk heart
        }
        return new double[]{st == null ? REACH : st.reach(), 1.05};
    }

    private NestTulip() {
    }

    /**
     * Where the tulip of {@code first} (its nest's first strand) is going: open wide once a strand of it has dragged
     * someone to it or while it flinches, the one it held just cut free; else shut (a strand going out of it opens no side
     * of it). Its breath's turns heard by this client's player near it at (mx, my, mz): a slow draw as it clenches, a soft
     * sigh as its mouth opens.
     */
    static void ease(LairNests.Nest[] nests, LairNests.Nest first, double now, double mx, double my, double mz) {
        double target = 0;
        for (int k = 0; k < MainNest.STRANDS; k++) {
            LairNests.Nest s = nests[first.cave * MainNest.STRANDS + k];
            if (s != null && s.phase == MainNest.HOLD && s.drag != null && now - s.holdAt >= s.drag.end()) {
                target = 1;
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
            target = 0.15 * (1 - NestHeart.back(first.died, now)); // dead: fallen open a little; shut again as it grows back
        }
        first.tulip.ease(target, first, now);
        Minecraft mc = Minecraft.getInstance();
        if (first.tulip.turned != 0 && mc.level != null && mc.player != null && mc.player.distanceToSqr(mx, my, mz) < HEARD * HEARD) {
            boolean in = first.tulip.turned == 1;
            mc.level.playLocalSound(mx, my + 0.8, mz, (in ? tremor.sound.TremorSounds.LISTENER_BREATH : tremor.sound.TremorSounds.SIGH).get(),
                    net.minecraft.sounds.SoundSource.HOSTILE, in ? 0.35F : 0.3F, in ? 0.6F : 1.3F, false);
        }
    }

    /** How much of its heart's rise in the open cup each of its lumps takes: the lit one all, the dull ones under it less. */
    private static final double[] RISE = {1, 0.65, 0.3};

    /** The tulip of {@code first} at (mx, my, mz) as it stands now ({@link #ease} first), its heart's wounds into {@code cut}. Quads. */
    static int draw(VertexConsumer out, VertexConsumer cut, PoseStack pose, Minecraft mc, LairNests.Nest first, double mx,
                    double my, double mz, double now, int light, Vec3 cam) {
        State st = first.tulip;
        BlockRenderDispatcher blocks = mc.getBlockRenderer();
        BlockState flesh = TremorBlocks.LAIR_VEIN.get().defaultBlockState();
        BlockState[] states = {flesh, flesh.setValue(LairVeinBlock.PULSE, 2), flesh.setValue(LairVeinBlock.PULSE, 1),
                TremorBlocks.LAIR_GRIP.get().defaultBlockState()};
        double open = st.open, dead = dead(first, now), alive = 1 - dead, own = (first.seed & 1023) / 1023.0;
        float tr = 1 - (1 - DEAD[0]) * (float) dead, tg = 1 - (1 - DEAD[1]) * (float) dead, tb = 1 - (1 - DEAD[2]) * (float) dead;
        int n = 0;
        // Its heart: beating (a beat and a lesser one), flinching when struck, its light its own, its wounds cracks.
        // Dead, the heart fills out again as the nest grows back (its light and its cracks with it).
        double share = first.died != Long.MIN_VALUE ? 1 - dead : first.heartShare(now), since = now - first.heartStruck;
        double flinch = first.heartStruck == Long.MIN_VALUE || since < 0 ? 0 : Math.max(0, 1 - since / 8);
        NestReach.Hand hand = first.hand; // drawing its heart out, or caught
        double t = ((now + hand.hurried + 97 * own) % 30 + 30) % 30;
        double beat = (t < 4 ? Math.sin(Math.PI * t / 4) : t >= 6 && t < 10 ? 0.6 * Math.sin(Math.PI * (t - 6) / 4) : 0) * alive;
        int cracks = NestHeart.cracks(share, 1);
        // Killed down its mouth: clenched on the blow, its heart's light going out as it shudders; then it falls as any
        // killed one does ({@link #dead}).
        double died = first.died == Long.MIN_VALUE || first.death != NestHeart.THRUST ? -1 : now - first.died;
        double snap = died < 0 ? 0 : NestHold.smooth(died / SNAP) * (1 - NestHold.smooth((died - SHUDDER) / 20));
        double shudder = died < 0 ? 0 : 0.07 * NestHold.smooth(died / SNAP) * (1 - NestHold.smooth((died - SNAP) / (SHUDDER - SNAP)));
        double beating = died < 0 ? (dead < 0.5 ? 1 : 0) : 1 - NestHold.smooth(died / SHUDDER);
        int glowing = net.minecraft.client.renderer.LightTexture.pack(Math.max(net.minecraft.client.renderer.LightTexture.block(light),
                (int) Math.round(11 * beating)), net.minecraft.client.renderer.LightTexture.sky(light));
        double sunk = 0.06 * snap; // shrunk down a little on the blow that kills it
        double rise = (st.heartUp() - TulipShape.HEART_UP) * alive; // up in the open cup, the dull lumps under it less, a ragged stalk
        for (int i = 0; i < st.core.size(); i++) {
            Lump l = st.core.get(i);
            BlockState state = l.look() == 2 && dead > 0.5 ? states[3] : l.look() == 2 && share < 0.4 ? states[1] : states[l.look()];
            double jolt = 0.05 * flinch * Math.sin(now * 2.3 + 1.9 * i), size = l.size() * (1 + 0.07 * beat - 0.1 * flinch) * (1 - 0.35 * dead);
            double x = mx + l.x() + jolt, z = mz + l.z() - jolt;
            double y = my + l.y() + rise * RISE[Math.min(i, RISE.length - 1)] - sunk + 0.5 * jolt; // dead, it sinks with the fallen cup
            Quaternionf turn = NestReach.turn(l);
            if (i == 0 && hand.does == NestHand.TORN) {
                size *= NestHeart.back(first.died, now); // torn out: none is there till the nest has grown back
            } else if (i == 0 && hand.moves()) {
                hand.half = size / 2;
                turn = hand.lies;
                x = mx + hand.heart.x + jolt;
                y = my + hand.heart.y + 0.5 * jolt;
                z = mz + hand.heart.z - jolt;
            }
            n += cube(out, pose, blocks, state, x, y, z, size, turn, l.look() == 2 ? glowing : light, cam, tr, tg, tb);
            if (cracks >= 0) {
                n += cracks(cut, pose, x, y, z, size, turn, cracks, light, cam);
            }
        }
        st.boxed = 0;
        int[] lights = new int[7];
        double fist = NestHold.smooth(hand.fist), jerk = hand.does == NestHand.PULLS ? NestHand.jerk(hand.pulled) : 0;
        double[][] solids = NestReach.solids(hand);
        double[] on = NestReach.on(hand);
        boolean bent = hand.stance != null && hand.arm > 0;
        double[] at = new double[TulipShape.CHAIN * 8];
        for (int i = 0; i < st.petals.size(); i++) {
            Petal p = st.petals.get(i);
            double b = st.breath - LAG * i, part = parted(b - Math.floor(b)) * st.hold, clench = clenched(b - Math.floor(b)) * st.hold;
            double o = NestHold.smooth((open - p.delay()) / p.span()), tight = (clench * (1 - open) + 1.4 * snap) * (1 - dead);
            double mouth = width * part * st.calm * (1 - open); // its tips peeled back on the out-breath, less angered
            double quiver = 0.025 * Math.sin(now * 0.9 + 1.7 * i) * Math.sin(Math.PI * Math.min(1, open / 0.5)) * alive;
            double shake = (shudder + 0.05 * jerk) * Math.sin(now * 3.1 + 1.7 * i); // shuddering dead, shivering at each jerk of its heart
            double phi = lerp(lerp(lerp(p.shut()[0], p.mouth()[0], mouth), p.open()[0], o), p.dead()[0], dead) - CLENCH * tight
                    + quiver + shake;
            double curl = lerp(lerp(lerp(p.shut()[1], p.mouth()[1], mouth), p.open()[1], o), p.dead()[1], dead) - CURL * tight;
            phi = lerp(phi, PetalFold.FIST_PHI, fist);
            curl = lerp(curl, PetalFold.FIST_CURL, fist);
            double grow = (1 + 0.03 * clench + (hand.stance == null ? SWELLS * fist : 0)) * (1 - 0.22 * dead);
            // Against an arm in its cup, or the heart drawn out of it, each only as far as it goes without cutting into it;
            // seen from beside, clear of the body bent over it too.
            double[] fits = bent ? st.fits(i, p, phi, curl, on, solids, hand.stance.boxes(), now)
                    : new double[]{solids.length == 0 ? 1 : PetalFold.closed(p, phi, curl, grow, on, solids), 1};
            double folds = st.fold(i, Math.max(0, fits[0] - NestReach.loose(hand, now)), now);
            PetalFold.chain(p, phi, curl, grow * st.fold(i + FITS, fits[1], now), 0.12 * dead, on, folds, at);
            double lit = glow ? GLOW * mouth * beating : 0;
            double[] s = p.sizes();
            for (int k = 0; k < s.length; k++) {
                int c = TulipShape.CHAIN * k;
                double cx = mx + at[c], cy = my + at[c + 1], cz = mz + at[c + 2], size = at[c + 3];
                float yaw = (float) at[c + 4], tilt = (float) at[c + 5], spin = (float) at[c + 6];
                st.box(cx, cy, cz, size, yaw, tilt, spin);
                if (lit > 0.01) { // its faces turned to its heart take its light
                    faceLights(lights, light, lit, cx, cy, cz, mx, my + TulipShape.HEART_UP, mz, yaw, tilt, spin);
                    if (size >= 0.02) {
                        pose.pushPose();
                        pose.translate(cx - cam.x, cy - cam.y, cz - cam.z);
                        pose.mulPose(Axis.YP.rotation(yaw));
                        pose.mulPose(Axis.XP.rotation(tilt));
                        pose.mulPose(Axis.YP.rotation(spin));
                        pose.scale((float) size, (float) size, (float) size);
                        pose.translate(-0.5, -0.5, -0.5);
                        LairVeins.cube(out, pose.last(), blocks.getBlockModel(states[p.tone()[k]]), states[p.tone()[k]], lights, tr, tg, tb);
                        pose.popPose();
                        n += 6;
                    }
                } else {
                    n += cube(out, pose, blocks, states[p.tone()[k]], cx, cy, cz, size, yaw, tilt, spin, light, cam, tr, tg, tb);
                }
            }
        }
        return n;
    }

    /**
     * Into {@code lights}, each face of a lump at (cx, cy, cz) turned by {@code yaw, tilt, spin} (as {@link #cube} turns it)
     * lit by the heart at (hx, hy, hz) up to {@code lit} (a block's light level, a fraction of one eased) the more it faces
     * it, its own {@code light} at least; turned away, its own.
     */
    private static void faceLights(int[] lights, int light, double lit, double cx, double cy, double cz, double hx, double hy,
                                   double hz, float yaw, float tilt, float spin) {
        double dx = hx - cx, dy = hy - cy, dz = hz - cz, len = Math.max(1e-6, Math.sqrt(dx * dx + dy * dy + dz * dz));
        double cs = Math.cos(spin), ss = Math.sin(spin), ct = Math.cos(tilt), st = Math.sin(tilt), cy0 = Math.cos(yaw), sy = Math.sin(yaw);
        for (int f = 0; f < 6; f++) {
            double[] v = FACES[f];
            double x1 = cs * v[0] + ss * v[2], z1 = -ss * v[0] + cs * v[2], y1 = v[1]; // spin
            double y2 = ct * y1 - st * z1, z2 = st * y1 + ct * z1; // tilt
            double x3 = cy0 * x1 + sy * z2, z3 = -sy * x1 + cy0 * z2; // yaw
            double facing = (x3 * dx + y2 * dy + z3 * dz) / len;
            lights[f] = facing <= 0 ? light : (light & 0xFFFF0000) | Math.max(light & 0xFFFF, (int) Math.round(16 * lit * facing));
        }
        lights[6] = light;
    }

    private static int cube(VertexConsumer out, PoseStack pose, BlockRenderDispatcher blocks, BlockState state, double x,
                            double y, double z, double size, float yaw, float tilt, float spin, int light, Vec3 cam, float r,
                            float g, float b) {
        return cube(out, pose, blocks, state, x, y, z, size, new Quaternionf().rotationY(yaw).rotateX(tilt).rotateY(spin), light, cam, r, g, b);
    }

    private static int cube(VertexConsumer out, PoseStack pose, BlockRenderDispatcher blocks, BlockState state, double x,
                            double y, double z, double size, Quaternionf turn, int light, Vec3 cam, float r, float g, float b) {
        if (size < 0.02) {
            return 0;
        }
        pose.pushPose();
        pose.translate(x - cam.x, y - cam.y, z - cam.z);
        pose.mulPose(turn);
        pose.scale((float) size, (float) size, (float) size);
        pose.translate(-0.5, -0.5, -0.5);
        LairVeins.cube(out, pose.last(), blocks.getBlockModel(state), state, light, r, g, b);
        pose.popPose();
        return 6;
    }

    /** The game's own cracks of a block breaking at {@code stage} over the lump placed as {@link #cube} places it. Quads. */
    private static int cracks(VertexConsumer cut, PoseStack pose, double x, double y, double z, double size, Quaternionf turn,
                              int stage, int light, Vec3 cam) {
        if (size < 0.02) {
            return 0;
        }
        pose.pushPose();
        pose.translate(x - cam.x, y - cam.y, z - cam.z);
        pose.mulPose(turn);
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
