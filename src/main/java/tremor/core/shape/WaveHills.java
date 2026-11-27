package tremor.core.shape;

import java.util.ArrayList;
import java.util.List;

import tremor.core.math.Vec3;
import tremor.core.noise.PerlinNoise;

/**
 * The sleeping hills of the wasteland's run (the owner, 2026-11-26: "спящих но высоких (как при пробуждении или
 * бешенстве) холмов тремора психозного вида, которые стоят на месте"): a few tall still hills of the creature,
 * standing between where the runner was when the wave came and the oil, drawn in the wave's own look as part of its
 * field ({@link FrontField}). They rise out of the plain as the wave appears, breathing slowly. One who comes within
 * the reach of its strike wakes it ({@link #wakeReach}, the ground round it seeping with its oil out to there,
 * {@link HillReach}: the owner, 2026-11-27, could not tell how far to keep off them): it shudders a moment
 * ({@link #SHUDDER}), then throws itself at where the runner is as it begins ({@link #aim}), the oil welling up and
 * dust rising on that spot for the {@link #STRIKE} it takes, and rises there as a narrow lance; whoever keeps on, or
 * steps aside, is out of its ground by then ({@link #BITE}), whoever stands or runs into it is not. Its ground touches
 * them (the owner: "тебе нужно уклоняться от холмов перед тобой"): that hurts and slows (the server's), and the wave
 * behind gains on whoever it touched ({@link FrontTrajectory#touched}). A woken hill stays where it landed until the
 * wave swallows it, as it swallows them all on its way. The wave behind is slow enough that a swerve round them costs
 * nothing worse than a nearer wave ({@link FrontTrajectory#MARGIN}); the danger is ahead.
 * <p>
 * Where they stand: {@value #ON_WAY} on the way, the first close to the straight line from where the runner stood to
 * the hole (so a straight run meets it), the others to either side further on, each pair with a lane of at least
 * {@value #LANE} blocks between their reaches; and {@value #ASIDE} more off to the sides. All hashed by the scene's
 * seed and the places, so the server (which catches) and the client (which draws) have the same hills. Pure math.
 */
public final class WaveHills {
    /** Hills on the way to the oil, and off to the sides. */
    static final int ON_WAY = 3, ASIDE = 3;
    public static final int COUNT = ON_WAY + ASIDE;
    /**
     * The first hill stands no nearer than this to where the runner was (blocks along the run): some five seconds of
     * a sprint-jump, all of them risen by then.
     */
    static final double FIRST = 33;
    /** The last stands this far short of the ground round the pool ({@code FrontField.POOL_REACH}). */
    static final double SHORT_OF_POOL = 4;
    /** Heights (blocks) and widths (the Gaussian's, blocks): the higher the wider, none like the next. */
    static final double HIGH_MIN = 7, HIGH_MAX = 11, WIDE_MIN = 3.2, WIDE_MAX = 4.4;
    /** The least gap between the reaches of two hills on the way (blocks): a lane to run between them. */
    static final double LANE = 5;
    /** Seconds it shudders before it strikes, and the strike's own. */
    public static final double SHUDDER = 0.9, STRIKE = 0.4;
    /** The strike carries its middle this far at the most (blocks). */
    static final double LUNGE = 8;
    /**
     * Where it lands its ground catches this far round its middle (blocks; the lumps of its ground a little farther,
     * {@link #bite}): a sprint-jumper who keeps on past the spot it aims at is 2.8 blocks off it when it lands, a
     * sprinter 2.2, so one who keeps on or steps aside gets clear and one who stands, turns back or runs into it does
     * not (the owner, 2026-11-27, took the strike that shows where it lands).
     */
    static final double BITE = 1.8;
    /** By this share of the strike it has drawn itself in to its landed width; the lumps on its flanks come in by half. */
    static final double NARROWED = 0.75, LOBES_IN = 0.5;
    /** It sways this far each way as it stands (blocks). */
    static final double SWAY = 0.25;
    /** Seconds it takes to rise out of the plain, and the most it waits after the wave appears before it begins. */
    static final double RISE = 3, RISE_DELAY = 1.5;
    /** Risen this far it can be woken: higher than a player by then, and never stood in unwoken. */
    static final double WAKES_RISEN = 0.25;
    /** As it shudders it crouches by this share, then rears up by this one; landed, it stands this much taller. */
    static final double CROUCH = 0.12, REAR = 0.15, LANDED = 0.1;
    /** The shudder's tremble (blocks across, share of its height), some six to nine times a second. */
    static final double TREMBLE = 0.15, TREMBLE_HIGH = 0.04;
    /** Asleep it breathes by this share of its height, over this many seconds, give or take a third. */
    static final double BREATH = 0.05, BREATH_PERIOD = 4.5;
    /** The most a landed hill stands over its sleeping height, breathing (more than as it lands, 1 + REAR). */
    private static final double LANDED_MOST = (1 + LANDED) * (1 + 1.4 * BREATH);
    /** The ground this high under a player catches them ({@code FrontField.CATCH}). */
    static final double CATCH = FrontField.CATCH;
    /**
     * Lumps all over each hill: its height goes up or down by as much as this share, over a few blocks
     * ({@code RAGGED_SIZE}), in its own frame, so it moves with it (the owner's rule: nothing neat; round, they stood
     * on the plain as clean cones).
     */
    static final double RAGGED = 0.35, RAGGED_SIZE = 2.7;
    /** How much slower or faster than the wave's own the copies of a hill change block in the chaos look. */
    static final double CHURN_ASLEEP = 3, CHURN_SHUDDER = 0.25, CHURN_STRIKE = 0.5, CHURN_AWAKE = 0.7;

    /**
     * One hill: its home, height, width, lobes (two lumps on its flanks, so no two are round alike), its rhythms, and
     * its width once it has struck ({@link #BITE} of ground round its middle at its landed height).
     */
    private record Hill(double x, double z, double high, double wide, double delay, double period, double phase,
                        double[] lobes, double tremble, double narrow) {
        Hill(double x, double z, double high, double wide, double delay, double period, double phase, double[] lobes,
             double tremble) {
            this(x, z, high, wide, delay, period, phase, lobes, tremble,
                    BITE / Math.sqrt(Math.log(high * LANDED_MOST / CATCH)));
        }

        /** How far along the run from (startX, startZ) the way (ux, uz) it stands. */
        double z(double startX, double startZ, double ux, double uz) {
            return (x - startX) * ux + (z - startZ) * uz;
        }
    }

    /** A lobe: the way from the middle, how far (shares of the width), its height and width (shares). */
    private static final int LOBE_VALUES = 4;

    private final Hill[] hills;

    /**
     * @param seed   the scene's seed
     * @param startX where the runner was when the wave came
     * @param holeX  the hole the oil lies round
     */
    public WaveHills(long seed, double startX, double startZ, double holeX, double holeZ) {
        double run = Math.hypot(holeX - startX, holeZ - startZ);
        double ux = run > 0 ? (holeX - startX) / run : 1, uz = run > 0 ? (holeZ - startZ) / run : 0;
        double from = FIRST, to = Math.max(from + 30, run - FrontField.POOL_REACH - SHORT_OF_POOL);
        hills = new Hill[COUNT];
        long side = mix(seed ^ 0x3C6EF372FE94F82BL) & 1;
        for (int i = 0; i < COUNT; i++) {
            Hill hill = null;
            for (int attempt = 0; attempt < 24 && (hill == null || crowded(hill, i)); attempt++) {
                long h = mix(seed ^ (i * 0x9E3779B97F4A7C15L) ^ (attempt * 0xD1B54A32D192ED03L)), h2 = mix(h + 1);
                double along, across;
                if (i < ON_WAY) {
                    // Some 21 and 16 blocks apart along the way, to either side: room for a lane between each pair.
                    along = Math.min(to, switch (i) {
                        case 0 -> from + 5 * unit(h);
                        case 1 -> hills[0].z(startX, startZ, ux, uz) + 21 + 4 * unit(h);
                        default -> hills[1].z(startX, startZ, ux, uz) + 16 + 4 * unit(h);
                    });
                    across = switch (i) {
                        case 0 -> 3 * (2 * unit(h >>> 11) - 1); // on the line: a straight run meets it
                        case 1 -> (side == 0 ? 1 : -1) * (10 + 6 * unit(h >>> 11));
                        default -> (side == 0 ? -1 : 1) * (7 + 8 * unit(h >>> 11));
                    };
                } else {
                    along = from - 10 + (to - from + 10) * unit(h);
                    across = ((i + side) % 2 == 0 ? 1 : -1) * (26 + 22 * unit(h >>> 11));
                }
                double size = unit(h >>> 23);
                double high = HIGH_MIN + (HIGH_MAX - HIGH_MIN) * size;
                double wide = WIDE_MIN + (WIDE_MAX - WIDE_MIN) * (0.6 * size + 0.4 * unit(h >>> 35));
                double[] lobes = new double[2 * LOBE_VALUES];
                for (int k = 0; k < 2; k++) {
                    long l = mix(h2 + k * 0x632BE59BD9B4E019L);
                    lobes[k * LOBE_VALUES] = 2 * Math.PI * unit(l);
                    lobes[k * LOBE_VALUES + 1] = 0.5 + 0.5 * unit(l >>> 13);
                    lobes[k * LOBE_VALUES + 2] = 0.4 + 0.35 * unit(l >>> 26);
                    lobes[k * LOBE_VALUES + 3] = 0.5 + 0.3 * unit(l >>> 39);
                }
                hill = new Hill(startX + ux * along - uz * across, startZ + uz * along + ux * across, high, wide,
                        RISE_DELAY * unit(h2 >>> 7), BREATH_PERIOD * (0.67 + 0.67 * unit(h2 >>> 19)),
                        2 * Math.PI * unit(h2 >>> 31), lobes, 2 * Math.PI * unit(h2 >>> 43));
            }
            hills[i] = hill;
        }
    }

    /**
     * Whether hill {@code i} stands too near one placed before it: two on the way with no lane between their reaches,
     * or one aside with its body running into another's.
     */
    private boolean crowded(Hill hill, int i) {
        for (int j = 0; j < i; j++) {
            double apart = Math.hypot(hill.x - hills[j].x, hill.z - hills[j].z);
            if (i < ON_WAY ? apart - wakeReach(hill) - wakeReach(hills[j]) < LANE
                    : apart - reach(hill) - reach(hills[j]) < 2 * LANE) {
                return true;
            }
        }
        return false;
    }

    public int count() {
        return COUNT;
    }

    /** Where hill {@code i} stands asleep. */
    public double x(int i) {
        return hills[i].x;
    }

    public double z(int i) {
        return hills[i].z;
    }

    /** How far from its middle hill {@code i}, reared up, lifts the ground to the catching height (blocks). */
    public double reach(int i) {
        return reach(hills[i]);
    }

    private static double reach(Hill hill) {
        return hill.wide * Math.sqrt(Math.log(hill.high * (1 + REAR) / CATCH));
    }

    /**
     * How near its middle a runner wakes hill {@code i} (blocks): as far as its strike can reach ({@link #strikeReach}),
     * so the stain of its reach on the ground ({@link HillReach}) is where it wakes too: off it nothing stirs.
     */
    public double wakeReach(int i) {
        return wakeReach(hills[i]);
    }

    private static double wakeReach(Hill hill) {
        return strikeReach(hill);
    }

    /**
     * The farthest from its home hill {@code i}'s strike can catch (blocks): its middle carried {@value #LUNGE} blocks
     * at most (and swaying, {@link #SWAY}) and its landed ground round it ({@link #bite}). Neither the strike on its
     * way, drawn in narrow before it is far out (its head narrower than where it lands), nor the hill asleep or
     * shuddering reaches farther.
     */
    public double strikeReach(int i) {
        return strikeReach(hills[i]);
    }

    private static double strikeReach(Hill hill) {
        return LUNGE + Math.sqrt(2) * SWAY + bite(hill);
    }

    /** How far round where it lands hill {@code i}'s ground can catch (blocks). */
    public double bite(int i) {
        return bite(hills[i]);
    }

    /**
     * How far round where it lands a hill's ground can catch at the most (blocks): its middle and the lumps on its
     * flanks, drawn in, at the highest it stands landed and the lumps of its ground at their most ({@link #RAGGED}).
     */
    private static double bite(Hill hill) {
        double top = hill.high * LANDED_MOST * (1 + RAGGED), w = hill.narrow;
        double most = w * Math.sqrt(Math.log(top / CATCH));
        for (int k = 0; k < 2; k++) {
            int o = k * LOBE_VALUES;
            double high = hill.lobes[o + 2] * top;
            if (high > CATCH) {
                most = Math.max(most, hill.lobes[o + 1] * w * (1 - LOBES_IN)
                        + hill.lobes[o + 3] * w * Math.sqrt(Math.log(high / CATCH)));
            }
        }
        return most;
    }

    /**
     * Where hill {@code i} strikes as it begins its strike: where the runner at (px, pz) is then (the owner,
     * 2026-11-27: the strike readable before it lands, the spot showing for the strike's time), no further than
     * {@value #LUNGE} blocks from its middle.
     */
    public double[] aim(int i, double px, double pz) {
        Hill hill = hills[i];
        double ax = px - hill.x, az = pz - hill.z;
        double far = Math.hypot(ax, az), k = far > LUNGE ? LUNGE / far : 1;
        return new double[]{hill.x + ax * k, hill.z + az * k};
    }

    /**
     * The hills at {@code age} seconds since the wave appeared.
     *
     * @param woke when each was woken (seconds since the wave appeared), NaN while it sleeps
     * @param aimX where each strikes ({@link #aim}); read only once it has woken
     */
    public Frame frame(double age, double[] woke, double[] aimX, double[] aimZ) {
        return new Frame(age, woke, aimX, aimZ);
    }

    /**
     * The hills at {@code age} seconds since the wave appeared at game time {@code waveStart}, from what the server
     * keeps and tells: each one's waking (game time, -1 asleep) and its aim (x then z), as both sides read them.
     */
    public Frame frame(double age, long waveStart, long[] wokeAt, double[] aims) {
        double[] woke = new double[COUNT], ax = new double[COUNT], az = new double[COUNT];
        for (int i = 0; i < COUNT; i++) {
            woke[i] = i < wokeAt.length && wokeAt[i] >= 0 ? (wokeAt[i] - waveStart) / 20.0 : Double.NaN;
            ax[i] = 2 * i + 1 < aims.length ? aims[2 * i] : x(i);
            az[i] = 2 * i + 1 < aims.length ? aims[2 * i + 1] : z(i);
        }
        return frame(age, woke, ax, az);
    }

    /** One frame of the hills: where each stands now, how high and wide, and what it is doing. */
    public final class Frame {
        static final int ASLEEP = 0, SHUDDERING = 1, STRIKING = 2, AWAKE = 3;
        private final double[] mx = new double[COUNT], mz = new double[COUNT], high = new double[COUNT];
        private final double[] width = new double[COUNT], along = new double[COUNT], across = new double[COUNT];
        private final double[] wayX = new double[COUNT], wayZ = new double[COUNT], reachNow = new double[COUNT];
        private final double[] cover = new double[COUNT], rising = new double[COUNT];
        /** Its width ahead of its middle on the strike's way, and how far its lumps sit out (a share of their own). */
        private final double[] head = new double[COUNT], lobesOut = new double[COUNT];
        /** The stain of its reach (before the wave's swallowing), and of the spot it strikes, as shares spread. */
        private final double[] ring = new double[COUNT], spot = new double[COUNT];
        private final double[] aimX, aimZ;
        private final int[] state = new int[COUNT];

        private Frame(double age, double[] woke, double[] aimX, double[] aimZ) {
            this.aimX = aimX;
            this.aimZ = aimZ;
            for (int i = 0; i < COUNT; i++) {
                Hill hill = hills[i];
                double r = smooth((age - hill.delay) / RISE);
                // Everything below is continuous in time: each term fades in and out where its state begins and ends.
                double base = hill.high * r, w = hill.wide * (0.6 + 0.4 * r), wa = w, wc = w, wh = w, out = 1;
                double x = hill.x + SWAY * Math.sin(age * 0.9 + hill.phase);
                double z = hill.z + SWAY * Math.cos(age * 0.7 + hill.tremble);
                double breath = Math.sin(2 * Math.PI * age / hill.period + hill.phase), h, wx = 1, wz = 0;
                double since = woke == null || Double.isNaN(woke[i]) ? Double.NaN : age - woke[i];
                // Its reach's stain seeps out as it rises and is drawn back into it as it wakes, gone by its landing.
                ring[i] = r * (Double.isNaN(since) || since < 0 ? 1 : 1 - smooth(since / (SHUDDER + STRIKE)));
                if (Double.isNaN(since) || since < 0) {
                    state[i] = ASLEEP;
                    h = base * (1 + BREATH * breath);
                } else if (since < SHUDDER) {
                    state[i] = SHUDDERING;
                    double u = since / SHUDDER, shake = smooth(u * 4) * (1 - smooth((u - 0.8) / 0.2));
                    h = base * (1 + BREATH * (1 - u) * breath)
                            * (u < 0.5 ? 1 - CROUCH * Math.sin(2 * Math.PI * u) : 1 + REAR * smooth((u - 0.5) * 2))
                            * (1 + TREMBLE_HIGH * shake * Math.sin(31 * age + hill.tremble));
                    x += TREMBLE * shake * (0.6 * Math.sin(37 * age + hill.tremble) + 0.4 * Math.sin(53 * age + hill.phase));
                    z += TREMBLE * shake * (0.6 * Math.sin(41 * age + hill.phase) + 0.4 * Math.sin(57 * age + hill.tremble));
                } else {
                    double v = Math.min(1, (since - SHUDDER) / STRIKE), e = smooth(v);
                    double stretch = Math.sin(Math.PI * v) * Math.sin(Math.PI * v); // eased in and out, as the move
                    double dx = aimX[i] - hill.x, dz = aimZ[i] - hill.z, far = Math.hypot(dx, dz);
                    if (far > 1e-6) {
                        wx = dx / far;
                        wz = dz / far;
                    }
                    x += dx * e;
                    z += dz * e;
                    // The spot it strikes darkens (welling up within a third of the strike) and smokes for the strike's
                    // time, and stays under it.
                    spot[i] = Math.min(1, 3 * v);
                    // One flowing mass: drawn in to a lance by NARROWED of the way (its head never wider than where it
                    // lands, so nothing of it reaches past its landed ground), its tail stretched back along its way, a
                    // little lower, rearing up where it lands; the lumps on its flanks drawn in with it.
                    w += (hill.narrow * (0.6 + 0.4 * r) - w) * smooth(v / NARROWED);
                    out = 1 - LOBES_IN * e;
                    wa = w * (1 + 0.9 * stretch * Math.min(1, far / LUNGE));
                    wc = w * (1 - 0.12 * stretch);
                    wh = wc;
                    if (v < 1) {
                        state[i] = STRIKING;
                        h = base * (1 + REAR) * (1 - 0.15 * stretch);
                    } else {
                        state[i] = AWAKE;
                        double settle = smooth(since - SHUDDER - STRIKE);
                        h = base * (1 + REAR + (LANDED - REAR) * settle) * (1 + 1.4 * BREATH * settle
                                * Math.sin(2 * Math.PI * age / (hill.period * 0.4) + hill.phase));
                    }
                }
                mx[i] = x;
                mz[i] = z;
                high[i] = h;
                width[i] = w;
                along[i] = wa;
                across[i] = wc;
                head[i] = wh;
                lobesOut[i] = out;
                wayX[i] = wx;
                wayZ[i] = wz;
                rising[i] = r;
                cover[i] = 1;
                // A lobe sits up to a width off the middle and is at most 0.8 of it wide: past 2.8 widths nothing of
                // the hill reaches a drawn height (BumpShape.RENDER_THRESHOLD after the hold under the catch).
                reachNow[i] = 2.8 * Math.max(wa, wc);
            }
        }

        /** How much of hill {@code i} the wave has left (1 whole, 0 swallowed), told by the front. */
        void cover(int i, double share) {
            cover[i] = share;
        }

        /** Where hill {@code i} stands now. */
        public double x(int i) {
            return mx[i];
        }

        public double z(int i) {
            return mz[i];
        }

        /** How far the wave has come over hill {@code i}: 1 untouched, 0 swallowed. */
        public double cover(int i) {
            return cover[i];
        }

        /** Whether hill {@code i} sleeps. */
        public boolean asleep(int i) {
            return state[i] == ASLEEP;
        }

        /**
         * How much of the stain of hill {@code i}'s reach lies on the ground round its home ({@link HillReach}, out to
         * {@link WaveHills#strikeReach}): out from it as it rises, drawn back into it as it wakes and strikes, gone as
         * the wave swallows it; 0 to 1.
         */
        public double ring(int i) {
            return ring[i] * cover[i];
        }

        /** How much of the stain on the spot hill {@code i} strikes lies there: spread over the strike, kept under it. */
        public double spot(int i) {
            return spot[i] * cover[i];
        }

        /** Where hill {@code i} strikes (read once it strikes, {@link #spot} above 0). */
        public double aimX(int i) {
            return aimX[i];
        }

        public double aimZ(int i) {
            return aimZ[i];
        }

        /** The hill whose ground stands highest at (px, pz), or -1 where none lifts it: the one that touches a runner there. */
        public int touching(double px, double pz) {
            int best = -1;
            double most = 0;
            for (int i = 0; i < COUNT; i++) {
                double h = lump(i, px, pz);
                if (h > most) {
                    most = h;
                    best = i;
                }
            }
            return best;
        }

        /** How near its middle a runner wakes hill {@code i} (blocks). */
        public double wakeReach(int i) {
            return WaveHills.this.wakeReach(i);
        }

        /**
         * The sleeping hill a runner at (px, pz) wakes now, or -1: risen, not yet swallowed, and they within its
         * {@link #wakeReach} of its home (where the stain of its reach lies, whatever its sway).
         */
        public int wakes(double px, double pz) {
            for (int i = 0; i < COUNT; i++) {
                if (state[i] == ASLEEP && rising[i] > WAKES_RISEN && cover[i] > 0.5
                        && Math.hypot(px - hills[i].x, pz - hills[i].z) <= WaveHills.wakeReach(hills[i])) {
                    return i;
                }
            }
            return -1;
        }

        /** Hill {@code i}'s own ground at a column, held low as below (for the tests). */
        double at(int i, double x, double z) {
            return FrontField.low(lump(i, x, z));
        }

        /** The hills' ground at a column: the highest of them, held low under the catching height as the wave's is. */
        public double at(double x, double z) {
            double best = 0;
            for (int i = 0; i < COUNT; i++) {
                double h = lump(i, x, z);
                if (h > best) {
                    best = h;
                }
            }
            return FrontField.low(best);
        }

        /**
         * Hill {@code i}'s height at a column, its lobes with it, before the hold under the catching height. The lobes
         * keep their own ways from the middle whatever the hill does (turned to the strike's way, they jumped as it
         * began), drawn in as it strikes; all of it is stretched back along the strike's way.
         */
        private double lump(int i, double x, double z) {
            double dx = x - mx[i], dz = z - mz[i], reach = reachNow[i];
            if (high[i] <= 0 || cover[i] <= 0 || dx > reach || dx < -reach || dz > reach || dz < -reach) {
                return 0;
            }
            double h = Math.exp(-stretched(i, dx, dz));
            double[] lobes = hills[i].lobes;
            for (int k = 0; k < 2; k++) {
                int o = k * LOBE_VALUES;
                double off = lobes[o + 1] * width[i] * lobesOut[i], lw = lobes[o + 3];
                double q = stretched(i, dx - Math.cos(lobes[o]) * off, dz - Math.sin(lobes[o]) * off) / (lw * lw);
                h = Math.max(h, lobes[o + 2] * Math.exp(-q));
            }
            double n = PerlinNoise.noise(dx / RAGGED_SIZE + 0.37, dz / RAGGED_SIZE + 0.71, hills[i].phase * 3.1);
            return high[i] * cover[i] * h * (1 + RAGGED * Math.max(-1, Math.min(1, 2 * n)));
        }

        /**
         * The squared distance of an offset from a hill's middle in its widths: across its way, and along it, the head
         * (ahead of the middle) as wide as across, the tail stretched back.
         */
        private double stretched(int i, double dx, double dz) {
            double along = dx * wayX[i] + dz * wayZ[i], c = (-dx * wayZ[i] + dz * wayX[i]) / across[i];
            double a = along / (along > 0 ? head[i] : this.along[i]);
            return a * a + c * c;
        }

        /** Whether any hill may lift ground into sight inside the box ({@link GroundField#mayRaise}). */
        public boolean mayRaise(double minX, double minZ, double maxX, double maxZ) {
            for (int i = 0; i < COUNT; i++) {
                double nx = Math.max(minX - mx[i], Math.max(0, mx[i] - maxX));
                double nz = Math.max(minZ - mz[i], Math.max(0, mz[i] - maxZ));
                if (high[i] > 0 && cover[i] > 0 && nx * nx + nz * nz < reachNow[i] * reachNow[i]) {
                    return true;
                }
            }
            return false;
        }

        /**
         * How much slower (more than 1) or faster the copies of a column change their block in the chaos look: slow
         * where a hill sleeps, frantic as it shudders ("readable"), quick as it strikes; 1 where no hill stands.
         */
        public double churn(double x, double z) {
            double best = 0, churn = 1;
            for (int i = 0; i < COUNT; i++) {
                double h = lump(i, x, z);
                if (h > best && h > 0.5) {
                    best = h;
                    churn = switch (state[i]) {
                        case ASLEEP -> CHURN_ASLEEP;
                        case SHUDDERING -> CHURN_SHUDDER;
                        case STRIKING -> CHURN_STRIKE;
                        default -> CHURN_AWAKE;
                    };
                }
            }
            return churn;
        }

        /** Dust shaken off hills rising, shuddering or striking, on the plain at height {@code y}. */
        public List<GroundField.Heave> heaves(double y) {
            List<GroundField.Heave> out = new ArrayList<>();
            for (int i = 0; i < COUNT; i++) {
                double speed = switch (state[i]) {
                    case SHUDDERING -> 4;
                    case STRIKING -> 8;
                    default -> rising[i] > 0 && rising[i] < 1 ? hills[i].high / RISE : 0;
                };
                if (speed > 0 && cover[i] > 0.5) {
                    out.add(new GroundField.Heave(new Vec3(mx[i], y, mz[i]), 1.6 * Math.max(along[i], across[i]),
                            speed));
                }
                if (state[i] == STRIKING && cover[i] > 0.5) {
                    // Dust off the spot it strikes, before it lands there.
                    out.add(new GroundField.Heave(new Vec3(aimX[i], y, aimZ[i]), bite(hills[i]), 8));
                }
            }
            return out;
        }
    }

    private static long mix(long h) {
        h = (h ^ (h >>> 33)) * 0xFF51AFD7ED558CCDL;
        h = (h ^ (h >>> 33)) * 0xC4CEB9FE1A85EC53L;
        return h ^ (h >>> 33);
    }

    private static double unit(long h) {
        return (h & 0xFFFFFF) / (double) 0x1000000;
    }

    private static double smooth(double v) {
        v = Math.max(0, Math.min(1, v));
        return v * v * (3 - 2 * v);
    }
}
