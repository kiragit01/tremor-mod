package tremor.core.lair;

import tremor.core.math.SeedMix;
import tremor.core.path.PathMap;
import tremor.core.shape.NestStrand;

/**
 * The main nest of a lair's cave (the owner, 2026-12-03: «в самый центр каждой вот это комнаты ставить по какому-то
 * "главному гнезду" в которого будет свой органически живой визуал, от которого будет отходить лоза»): one in the
 * middle of each cave on the way, none in the heart's (it keeps its heart). Its strands hear, and one creeps toward a
 * sound ({@code tremor.core.shape.NestStrand}); cut with shears, the part from the cut to its tip gives vine
 * ({@link #vine}). Plain Java: the server rules it ({@code tremor.lair.MainNests}), the clients draw it
 * ({@code tremor.client.lair.LairNests}).
 */
public final class MainNest {
    /** A strand cut off gives one vine for every this many blocks of it, and one at least if it is this long. */
    public static final double VINE_EVERY = 3.5, VINE_LEAST = 0.5;
    /**
     * A cut strand grows back this much a tick (blocks: one vine's length a minute), from where it was cut to its full
     * {@link #LONGEST} (in some 6 minutes from the root), smoothly; till then it creeps out only as far as it has grown
     * ({@link #grown}). The owner, 2026-12-04: «ну норм наверное, но восстановление можно и побыстрее сделать мб, типа по
     * одной лозе в минуту что-ли восстановление»; on how much a strand gives: «я думаю можно давать одну лоза за 3-4
     * блока ... тогда будет меньше с гнезда, но и одна восстановленная лоза будет хороша для гнезда».
     */
    public static final double REGROW = VINE_EVERY / 1200;

    /** How long a strand cut at {@code cut} (blocks from the nest; below 0: never cut) at game time {@code cutAt} is at {@code now}. */
    public static double grown(double cut, long cutAt, long now) {
        return cut < 0 ? LONGEST : Math.min(LONGEST, cut + REGROW * Math.max(0, now - cutAt));
    }
    /** What its strand does: lies curled at rest, creeps out to a sound, lies there listening, draws back, holds a player. */
    public static final int REST = 0, OUT = 1, LIE = 2, BACK = 3, HOLD = 4, CLING = 5;
    /**
     * In a lair's closing a strand only clings ({@link #CLING}): the player's pace is cut to this share of their own (not
     * stopped), and it tears off once they are this far across from where it caught them (blocks). The owner, 2026-12-04:
     * «а когда условная лавина будет, эта лоза не будет захватывать игрока как сейчас а просто за ноги цепляться грубо
     * говоря и надо будет либо просто отбежать быстрее либо 2-3 раза кликнуть мечом по ногам чтоб выбраться типа разрубив».
     */
    public static final double CLING_PACE = 0.3, TEAR = 3.0;
    /**
     * The strand creeps out this fast calm and this fast at its nest's full anger (blocks a tick: 3 and 8 a second; a
     * player sprints some 5.6, sprint-jumps some 7), and draws back this fast. The owner, 2026-12-04: «чтоб гнезда более
     * быстро тянулись к источнику звука чем он агресивнее ... Типа чтоб игрок с бегом и прыжком не мог просто пробежать
     * быстро».
     */
    public static final double OUT_SPEED = 0.15, OUT_ANGRY = 0.4, BACK_SPEED = 0.025;

    /** How fast the strand of a nest {@code anger} angry (0..1) creeps out (blocks a tick). */
    public static double outSpeed(double anger) {
        return OUT_SPEED + (OUT_ANGRY - OUT_SPEED) * Math.max(0, Math.min(1, anger));
    }

    /** How much a strand sent out at {@code anger} feels its way (1 calm): it wanders and stops less, the angrier. */
    public static double feels(double anger) {
        return 1 - 0.65 * Math.max(0, Math.min(1, anger));
    }

    /**
     * A sneaking player's steps and landings make no sound to the mod's hearing; a nest hears them only this near its
     * middle (blocks), however angry: up against its petals or a block or so off them. The owner, 2026-12-08 (an angry
     * one heard them out to 7): «гнездо не будет хватать когда чел близко к гнезду просто так без звука, только если он
     * решил прям упереться вплотную или условно расстояние в блок».
     */
    public static final double SNEAK = 2.5;

    /**
     * Whether a sneaking player's step {@code sneak} blocks from a nest's middle is heard at its breath {@code breath}
     * ({@link NestBreath#breath}): only within {@link #SNEAK}, and only on the in-breath, its petals clenched and
     * listening; on the out-breath it hears no sneaking step up against it. The owner took the lead's «На выдохе
     * лепестки расходятся, видно сердце, и вплотную оно тебя не слышит» (2026-12-10: «ну окей давай на выдохе и оглушить»).
     */
    public static boolean heard(double sneak, double breath) {
        return sneak <= SNEAK && breath < 0.5;
    }

    /** Its anger falls once it has been angered by nothing this long (ticks), by this much a tick (full to calm in some 33 s more). */
    public static final int QUIET = 100;
    public static final double CALMS = 0.0015;

    /** How angry a nest angered to {@code anger} (0..1) at game time {@code at} is at {@code now}, fallen back since. */
    public static double anger(double anger, long at, double now) {
        return Math.max(0, anger - CALMS * Math.max(0, now - at - QUIET));
    }
    /** It is this long at most (blocks of way from the nest), and is sent on to so many sounds at most before it is back. */
    public static final double LONGEST = 20;
    public static final int LEGS = 12;

    private MainNest() {
    }

    /**
     * Where the main nest of cave {@code cave} sits {x, y, z} (from the lair's mouth): the cave's middle column, y the
     * first air over its floor there; null for the heart's cave.
     */
    public static int[] at(LairShape shape, int cave) {
        LairShape.Chamber c = shape.chambers.get(cave);
        if (c.heart) {
            return null;
        }
        int y = shape.floorNear(c.x, c.floorAt(c.x, c.z), c.z); // the way may have cut the floor a step lower there
        return new int[]{c.x, y == Integer.MIN_VALUE ? c.y : y, c.z};
    }

    /**
     * Whether a main nest stands in cell {@code x, y, z} (the lair's): its own cell on the floor, where no block is put
     * (the owner, 2026-12-13: «предметы чтобы нельзя было ставить на гнезда»). Its shut tulip reaches no more than a few
     * texels past that cell ({@code tremor.client.lair.NestTulip#REACH}): a block goes right beside it.
     */
    public static boolean standsIn(LairShape shape, int x, int y, int z) {
        for (int c = 0; c < shape.chambers.size(); c++) {
            int[] at = shape.chambers.get(c).heart ? null : at(shape, c);
            if (at != null && at[0] == x && at[1] == y && at[2] == z) {
                return true;
            }
        }
        return false;
    }

    /** The floor this far across from a main nest's middle column (blocks: its petals open so far) is under it. */
    public static final int UNDER = 2;

    /**
     * Whether the cell is of the floor under a main nest, which the world's side mends as the heart's cave's own
     * ({@code tremor.lair.LairMend}; the owner, 2026-12-06: «под гнездом нельзя ломать блоки, там тоже должно быть
     * восстановление»): not of the lair's air, the lair's air right over it, within {@link #UNDER} across of a nest's
     * middle column and a step of the level it sits on (one block deep: the floor its tulip and strands lie on).
     */
    public static boolean under(LairShape shape, int x, int y, int z) {
        if (shape.air(x, y, z) || !shape.air(x, y + 1, z)) {
            return false;
        }
        for (int c = 0; c < shape.chambers.size(); c++) {
            int[] at = shape.chambers.get(c).heart ? null : at(shape, c);
            if (at != null && Math.abs(x - at[0]) <= UNDER && Math.abs(z - at[2]) <= UNDER && Math.abs(y + 1 - at[1]) <= 1) {
                return true;
            }
        }
        return false;
    }

    /** The seed of the main nest of cave {@code cave} of the lair seeded {@code seed}: its look and its strands'. */
    public static long seed(long seed, int cave) {
        return SeedMix.of(seed, 0x4E57 + cave);
    }

    /**
     * The way of the strand of the nest at {@code at} (open cell over its floor) of seed {@code seed} over the lair's
     * {@code cells}, sent to the sounds {@code legs} in turn, each {x, y, z, the sample of the way so far it sets out
     * from, the anger it was sent at (percent: the angrier, the less it wanders, {@link #feels})} (the first from the
     * nest's middle): as the server has it and its clients draw it.
     */
    public static NestStrand.Way way(PathMap.Cells cells, int[] at, int[] legs, long seed) {
        return way(cells, at, legs, seed, java.util.Set.of());
    }

    /** The same, never onto the cells {@code avoid} (those its nest's other strands lie by, {@link #avoid}) nor onto itself. */
    public static NestStrand.Way way(PathMap.Cells cells, int[] at, int[] legs, long seed, java.util.Set<Long> avoid) {
        NestStrand.Way way = null;
        for (int k = 0; k + LEG - 1 < legs.length; k += LEG) {
            way = leg(way, cells, at, legs, k / LEG, seed, avoid);
        }
        return way;
    }

    /**
     * {@code way} (null: none yet) on to its sound {@code n} of {@code legs}, never onto the cells {@code avoid} (its
     * nest's other strands', {@link #avoid}) nor back onto its own way as it is kept, up to where it sets out from, but
     * its last {@link #OWN_TIP} blocks: what the server and each client add when it is sent to one more, the way so far
     * kept as it lay.
     */
    public static NestStrand.Way leg(NestStrand.Way way, PathMap.Cells cells, int[] at, int[] legs, int n, long seed,
                                     java.util.Set<Long> avoid) {
        int k = n * LEG;
        int[] to = {legs[k], legs[k + 1], legs[k + 2]};
        long s = SeedMix.of(seed, 0x1E6 + n * 4);
        double feels = feels(legs[k + 5] / 100.0), most = Math.min(LONGEST, legs[k + 4] / 10.0);
        if (way == null) {
            return NestStrand.out(cells, at, to, most, s, feels, avoid);
        }
        java.util.Set<Long> keep = new java.util.HashSet<>(avoid);
        keep.addAll(way.cells(at, FREE, OWN_TIP, legs[k + 3]));
        return way.then(cells, legs[k + 3], to, most, s, feels, keep);
    }

    /**
     * A nest puts out this many strands at once at most, each to its own sound (the owner, 2026-12-04: «а есть вариант 2-3
     * корня лозы пускать если типа несколько звуков? чтоб могло сразу 2-3 людей хватать, но чтоб они не наслаивались»);
     * a sound within {@link #NEAR} blocks of where one already out is going (the sound it was last sent to) sends that
     * one on; one farther from them all sends another, while fewer are out ({@link #sent}).
     */
    public static final int STRANDS = 3;
    public static final double NEAR = 5;
    /** The cells round the nest's middle every strand comes out over (blocks), and those by a strand's own tip it goes on from. */
    public static final double FREE = 1.6, OWN_TIP = 2;

    /**
     * Which of a nest's strands a sound sends ({@code far[k]}: how far the sound is from the one strand k was last sent
     * to; {@code phases[k]}: what it does; {@code grown[k]}: how far it has grown back): the nearest one out within {@link #NEAR} of it, sent on; else, while fewer than {@link #STRANDS} are out,
     * the one at rest grown back farthest (the first of those alike); else the nearest one out. One holding or clinging
     * to someone goes nowhere; -1: all do.
     */
    public static int sent(double[] far, int[] phases, double[] grown) {
        int out = -1, rest = -1;
        for (int k = 0; k < phases.length; k++) {
            if (phases[k] == REST) {
                if (rest < 0 || grown[k] > grown[rest]) {
                    rest = k;
                }
            } else if (phases[k] != HOLD && phases[k] != CLING && (out < 0 || far[k] < far[out])) {
                out = k;
            }
        }
        return out >= 0 && far[out] <= NEAR ? out : rest >= 0 ? rest : out;
    }

    /**
     * The cells a strand of its nest at {@code at} must keep off as it is sent out or on: those the others lie by
     * ({@code others}, their ways now): side by side at most, never on each other ({@link #leg} keeps it off itself).
     */
    public static java.util.Set<Long> avoid(int[] at, java.util.List<NestStrand.Way> others) {
        java.util.Set<Long> out = new java.util.HashSet<>();
        for (NestStrand.Way w : others) {
            if (w != null) {
                out.addAll(w.cells(at, FREE, 0));
            }
        }
        return out;
    }

    /** The seed of strand {@code strand} of the main nest of cave {@code cave} (the first: the nest's own). */
    public static long seed(long seed, int cave, int strand) {
        return strand == 0 ? seed(seed, cave) : SeedMix.of(seed(seed, cave), 0x57A + strand);
    }

    /**
     * A sound a strand was sent to is told as so many numbers: x, y, z, the sample it set out from, how far it had grown
     * back then (tenths of a block: it reaches no farther, {@link #grown}), the anger then (percent).
     */
    public static final int LEG = 6;

    /**
     * How far a strand creeping at a pace of 1 goes between game times {@code from} and {@code to} (ticks; its pace is its
     * own by the nest's {@code seed}): it feels its way, stopping and going on, slower and faster by turns, about 1 on
     * the whole; the same on the server and every client. The owner, 2026-12-04: «Щупальца чтоб не так шаблоно по
     * блокам передвигались когда куда-то тянутся».
     */
    public static double crept(long seed, double from, double to, double feels) {
        if (to <= from) {
            return 0;
        }
        double own = (seed & 0xFFFF) / 655.36, sum = 0, step = 0.25;
        double a = Math.floor(from / step) * step;
        for (double t = a; t < to; t += step) { // on a grid of game time, so a tick's worth adds up the same however it is cut
            double lo = Math.max(from, t), hi = Math.min(to, t + step);
            if (hi > lo) {
                sum += (hi - lo) * pace(own, (lo + hi) / 2, feels);
            }
        }
        return sum;
    }

    /** The creep's pace at game time {@code t}: 0 (stopped) to some 2.3, about 1 on the whole; steadier as it {@code feels} less. */
    static double pace(double own, double t, double feels) {
        double p = 1 + feels * (3.1 * tremor.core.noise.PerlinNoise.noise(t / 26.0 + own, own, 0.37)
                + 1.25 * tremor.core.noise.PerlinNoise.noise(t / 7.7 + own * 1.7, own + 3.1, 0.37));
        return Math.max(0, Math.min(2.3, p));
    }

    /** How many vine a strand cut off {@code length} blocks long gives: one every {@link #VINE_EVERY}, none if shorter than {@link #VINE_LEAST}. */
    public static int vine(double length) {
        return length < VINE_LEAST ? 0 : Math.max(1, (int) Math.floor(length / VINE_EVERY + 0.5));
    }
}
