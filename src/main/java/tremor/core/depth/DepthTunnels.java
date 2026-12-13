package tremor.core.depth;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * The tunnels behind the wall's hole, the Depth's second act, made anew for every run from a seed: a way one block wide
 * and one high through rock, full of water, about {@value #LENGTH} blocks long (some 45 seconds of sprint-swim),
 * winding gently up, down and sideways, and coming up at its end through a short shaft into a cave with air.
 * Along it:
 * <ul>
 *     <li>air pockets: small rough chambers over the way, got into up a neck one cell high, with room for one
 *     player's head in air, and a faint light; the first some 15 blocks in (the player comes in from the open water
 *     with little air left), then every 30 to 40;</li>
 *     <li>forks, a few blocks before some of the pockets: one branch is the way, from which the pocket's light can just
 *     be made out, the other a notch one cell deep where an oil may lie (the owner, 2026-11-22: no dead end to swim
 *     far into; it was one of 6 to 10 blocks);</li>
 *     <li>loops, where the way doubles back beside itself (a hairpin) with only one or two blocks of rock between its
 *     legs: the oil creature's short cuts ({@link DepthOil}).</li>
 * </ul>
 * Only what the player can reach or see is built: the open cells and a shell of rock {@value #SHELL} thick round them.
 * Away from the loops, no two parts of the tunnels come within three blocks of rock of each other, so the creature
 * cannot cut through anywhere else.
 * <p>
 * In cells round the hole's mouth as {@link DepthWall} has them: {@code a} across (level), {@code b} up, {@code k} in;
 * the first {@value DepthWall#TUNNEL} cells of the way are the hole itself.
 */
public final class DepthTunnels {
    /** How deep a fork's notch is beside the way (cells): an oil's den, never a way to take. */
    public static final int NOTCH = 1;
    /** Kinds of cell. */
    public static final int WATER = 0, ROCK = 1, POCKET_AIR = 2, POCKET_LIGHT = 3, CAVE_AIR = 4, CAVE_WATER = 5,
            CAVE_LIGHT = 6, NICHE = 7, ROOM_AIR = 8, BARREL = 9;
    /**
     * The lamp room right behind the hole: from this index of the way to {@link #ROOM_END} (exclusive) the way runs
     * straight through a small rough cave room, some seven cells long and five across, a pool one cell deep on its floor
     * (the way's own level) and air over it up to three cells high, a barrel standing on a shelf of rock at its side;
     * the way leaves it down a hole in the pool's floor at its far end.
     */
    public static final int ROOM_START = DepthWall.TUNNEL, ROOM_END = DepthWall.TUNNEL + 7;
    /** Cells of the way from the hole's mouth to the foot of the shaft. */
    public static final int LENGTH = 170;
    /** How high the shaft into the cave climbs, and how thick the rock round everything is. */
    public static final int SHAFT = 4, SHELL = 2;
    /** How far round the shaft's top the cave's pool reaches (cells); past it is the cave's floor. */
    public static final double POOL = 3.4;
    /** How high and low the way may wander from the hole (the cave over its end stays under the surface). */
    public static final int UP = 3, DOWN = -10;
    /**
     * The first meeting's fork, in the tunnels of a player's first trial ({@link #of(long, boolean)}): there the way runs
     * on straight and level from the lamp room's hole to past the first pocket, with a fork at this index, its notch a
     * cell aside ({@code +a}), and no dent in its walls, so the stretch is the same for everyone: the oil in plain view
     * down a tunnel one cell high, where a swimmer cannot stand up (the owner, 2026-12-06: «конкретный путь для первого
     * раза сделать для всех одинаковый где вот игрок знакомиться с мазутом и тд. чтоб не было каждый раз рандома с
     * багами»). Its oil is the first an oil bars.
     */
    public static final int MEET = ROOM_END + 14;

    /** How far across the way goes where it turns aside at a fork. */
    private static final int TURN = 4;
    private static final int[] K = {0, 0, 1}, BACK = {0, 0, -1}, UP_DIR = {0, 1, 0};
    private static final int[][] SIDES = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}};
    /** Which way a short loop goes aside: never up, where it could come near a pocket's air or the surface. */
    private static final int[][] LOOP_SIDES = {{1, 0, 0}, {-1, 0, 0}, {0, -1, 0}};

    private final List<int[]> way;
    private final List<List<int[]>> deadEnds;
    private final int[] pockets, forks;
    private final List<int[]> loops;
    private final List<Crossing> crossings;
    /** The crossings in the order an oil takes them to bar: the first {@code n} are barred where {@code n} are. */
    private final List<Crossing> barOrder;
    private final Map<Long, Integer> cells;
    /** The lamp room's cells and its barrel. */
    private final Set<Long> room;
    private final int[] barrel;
    /** The middle of each pocket's air (where a head breathes) and of the cave's air. */
    private final List<double[]> pocketAir;
    private final double[] caveAir;
    /** The cave's way out ({@link #climb}). */
    private final List<int[]> climb;
    /** The first meeting's crossing ({@link #MEET}), or null: not a first trial's tunnels. */
    private final Crossing meeting;

    private DepthTunnels(List<int[]> way, List<List<int[]>> deadEnds, int[] pockets, int[] forks, List<int[]> loops,
                         List<Crossing> crossings, List<Crossing> barOrder, Map<Long, Integer> cells,
                         Set<Long> room, int[] barrel, List<double[]> pocketAir, double[] caveAir, List<int[]> climb,
                         Crossing meeting) {
        this.meeting = meeting;
        this.climb = climb;
        this.room = room;
        this.barrel = barrel;
        this.way = way;
        this.deadEnds = deadEnds;
        this.pockets = pockets;
        this.forks = forks;
        this.loops = loops;
        this.crossings = crossings;
        this.barOrder = barOrder;
        this.cells = cells;
        this.pocketAir = pocketAir;
        this.caveAir = caveAir;
    }

    /** The tunnels of {@code seed}: the same every time for the same seed. */
    public static DepthTunnels of(long seed) {
        return of(seed, false);
    }

    /** The tunnels of {@code seed}, a first trial's ({@code first}: with the first meeting's stretch, {@link #MEET}). */
    public static DepthTunnels of(long seed, boolean first) {
        Random random = new Random(tremor.core.math.SeedMix.of(seed, 0x7E11E15L));
        while (true) {
            DepthTunnels t = attempt(random, first);
            if (t != null) {
                return t;
            }
        }
    }

    // ---- what it is ----

    /** The way from the hole's mouth up the shaft: index {@code 0} the mouth, the last the shaft's top. */
    public List<int[]> way() {
        return Collections.unmodifiableList(way);
    }

    /** The index in {@link #way} of the foot of the shaft: from there it climbs into the cave. */
    public int shaft() {
        return LENGTH;
    }

    public List<List<int[]>> deadEnds() {
        return Collections.unmodifiableList(deadEnds);
    }

    /** The indices in {@link #way} under each pocket's neck. */
    public int[] pockets() {
        return pockets.clone();
    }

    /** The indices in {@link #way} where a dead end branches off. */
    public int[] forks() {
        return forks.clone();
    }

    /** Each loop's stretch of the way, {@code {from, to}} indices: in it the legs lie one or two blocks apart. */
    public List<int[]> loops() {
        return Collections.unmodifiableList(loops);
    }

    /**
     * Whether the way's cells from index {@code from} to {@code to} lie in one straight line, every step between them
     * the same: a straight stretch; anything else has a turn in it (aside, up or down).
     */
    public boolean straight(int from, int to) {
        from = Math.max(0, from);
        to = Math.min(way.size() - 1, to);
        for (int i = from + 2; i <= to; i++) {
            int[] p = way.get(i - 2), q = way.get(i - 1), r = way.get(i);
            if (r[0] - q[0] != q[0] - p[0] || r[1] - q[1] != q[1] - p[1] || r[2] - q[2] != q[2] - p[2]) {
                return false;
            }
        }
        return true;
    }

    /**
     * A crossing: where a side way joins the way, at index {@code at} of {@link #way}; {@code side} its cells from the
     * mouth outward. A dead end (a fork's: the wrong way, its mouth inked black from the start) or a short loop that
     * comes back into the way ({@code loop}), either way longer than the way itself.
     */
    public record Crossing(int at, List<int[]> side, boolean loop) {
    }

    /** The crossings, in order along the way: never two between the same two pockets. */
    public List<Crossing> crossings() {
        return Collections.unmodifiableList(crossings);
    }

    /** The first meeting's crossing ({@link #MEET}), or null if these are not a first trial's tunnels. */
    public Crossing meeting() {
        return meeting;
    }

    /**
     * The crossings an oil bars ({@link DepthBar}) by {@code act}'s numbers, chosen by the seed, in order along the way:
     * as many as it says, and where it says so only those on a straight stretch ({@link #onStraight}). The owner,
     * 2026-12-05: «давай на норм и легкой сложности чтоб мазут был только на прямых дистанциях, а то когда мазут на
     * повороте игроку нужно в полной темноте постараться понять где проход, это можно оставить для уровней сложности
     * выше». On hard the same crossings as ever.
     */
    public List<Crossing> barred(DepthAct act) {
        List<Crossing> out = new ArrayList<>();
        for (Crossing c : barOrder) {
            if (out.size() < act.barred() && (!act.straight() || onStraight(c))) {
                out.add(c);
            }
        }
        out.sort((x, y) -> Integer.compare(x.at(), y.at()));
        return out;
    }

    /**
     * How many cells either side of a crossing's junction the way must run in one line with it for the crossing to lie
     * on a straight stretch: the oil's plug on the near side ({@link DepthBar#PLUG} cells at the most), and on the far
     * side the way the player sees going straight on once the oil is driven back.
     */
    public static final int STRAIGHT = 3;

    /**
     * Whether a crossing lies on a straight stretch: the way in one line from {@value #STRAIGHT} cells before its
     * junction to {@value #STRAIGHT} past it ({@link #straight}). Otherwise it lies at a turn: here always a fork where
     * the way turns aside and its wrong way goes straight on (the loops aside and the other forks lie where the way runs
     * straight by their making), so that, the oil driven back, the black niche is straight ahead and the way is to be
     * found aside in the dark.
     */
    public boolean onStraight(Crossing c) {
        return straight(c.at() - STRAIGHT, c.at() + STRAIGHT);
    }

    /** Every cell built, its key ({@link #key}) to its kind. */
    public Map<Long, Integer> cells() {
        return Collections.unmodifiableMap(cells);
    }

    /** The kind of a cell, or -1 if nothing is built there. */
    public int kind(int a, int b, int k) {
        return cells.getOrDefault(key(a, b, k), -1);
    }

    /** The middle of pocket {@code i}'s air, where a head breathes, in cells. */
    public double[] pocketAir(int i) {
        return pocketAir.get(i).clone();
    }

    /**
     * Where thin streams of bubbles rise into pocket {@code i}'s air, in cells (the owner could not tell the pockets
     * from the way): one spring on the floor of the way under the neck and one or two low on that cell's rock walls,
     * each just out of the rock, picked by {@code seed} so that no two pockets bubble alike. All lie under the neck,
     * so what rises from them goes up through it into the air.
     */
    public List<double[]> springs(int i, long seed) {
        Random r = new Random(tremor.core.math.SeedMix.of(seed, 0xB0BB1EL + i));
        int[] c = way.get(pockets[i]);
        List<double[]> out = new ArrayList<>();
        out.add(new double[]{c[0] + 0.2 + 0.6 * r.nextDouble(), c[1] + 0.05, c[2] + 0.2 + 0.6 * r.nextDouble()});
        List<int[]> walls = new ArrayList<>();
        for (int[] d : NEIGHBOURS) {
            if (d[1] == 0 && !open(kind(c[0] + d[0], c[1], c[2] + d[2]))) {
                walls.add(d);
            }
        }
        Collections.shuffle(walls, r);
        for (int[] d : walls.subList(0, Math.min(walls.size(), 1 + r.nextInt(2)))) {
            double along = 0.2 + 0.6 * r.nextDouble(), up = c[1] + 0.15 + 0.4 * r.nextDouble();
            double off = d[0] + d[2] > 0 ? 0.94 : 0.06;
            out.add(d[0] != 0 ? new double[]{c[0] + off, up, c[2] + along} : new double[]{c[0] + along, up, c[2] + off});
        }
        return out;
    }

    /**
     * The rock round pocket {@code i}'s air, each with when the pursuer's ink reaches it while it lurks under the neck,
     * as a share of the grace: so that its coming shows inside though it stays out of sight, the ink climbs out of the
     * water, the floor at the water's edge first, then the walls at head height in a ragged order, the last of them as
     * the grace runs out; the walls above the head and the roof only past 1, when it comes regardless.
     */
    public Map<Long, Double> pocketWalls(int i) {
        int[] c = way.get(pockets[i]);
        Map<Long, Double> walls = new HashMap<>();
        int[][] six = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
        for (int da = -1; da <= 1; da++) {
            for (int db = 2; db <= 3; db++) {
                for (int dk = -1; dk <= 1; dk++) {
                    int a = c[0] + da, b = c[1] + db, k = c[2] + dk, kind = kind(a, b, k);
                    if (kind != POCKET_AIR && kind != POCKET_LIGHT) {
                        continue;
                    }
                    for (int[] d : six) {
                        int wa = a + d[0], wb = b + d[1], wk = k + d[2];
                        if (!open(kind(wa, wb, wk))) {
                            double u = DepthLook.unit(wa, wb, wk, 7311);
                            walls.put(key(wa, wb, wk), wb <= c[1] + 1 ? 0.25 * u : wb == c[1] + 2 ? -u : 1 + 0.3 * u);
                        }
                    }
                }
            }
        }
        // The head-high walls (marked negative above) spread over the rest of the grace, the last right at its end.
        double most = walls.values().stream().filter(s -> s < 0).mapToDouble(s -> -s).max().orElse(1);
        walls.replaceAll((w, s) -> s < 0 ? 0.25 + 0.75 * -s / most : s);
        return walls;
    }

    /** The middle of the cave's air. */
    public double[] caveAir() {
        return caveAir.clone();
    }

    /** Whether a head at {@code (a, b, k)} (cells, fractional) is in the cave's air: out of the water at the end. */
    public boolean inCaveAir(double a, double b, double k) {
        return kind((int) Math.floor(a), (int) Math.floor(b), (int) Math.floor(k)) == CAVE_AIR
                || kind((int) Math.floor(a), (int) Math.floor(b), (int) Math.floor(k)) == CAVE_LIGHT;
    }

    /** Twenty bits a coordinate, so that a key fits in 60 bits (the creature packs two more in beside it). */
    private static final int OFF = 1 << 19, MASK = (1 << 20) - 1;

    public static long key(int a, int b, int k) {
        return (long) (a + OFF) << 40 | (long) (b + OFF) << 20 | (k + OFF);
    }

    public static int a(long key) {
        return (int) (key >>> 40) - OFF;
    }

    public static int b(long key) {
        return (int) (key >>> 20 & MASK) - OFF;
    }

    public static int k(long key) {
        return (int) (key & MASK) - OFF;
    }

    /** Whether a cell of this kind is open (water or air), not rock. */
    public static boolean open(int kind) {
        return kind >= 0 && kind != ROCK && kind != BARREL;
    }

    /** The barrel in the lamp room, in cells. */
    public int[] barrel() {
        return barrel.clone();
    }

    /** Whether a cell lies in the lamp room (its pool, its air, its shelf and barrel, not its walls). */
    public boolean inRoom(int a, int b, int k) {
        return room.contains(key(a, b, k));
    }

    // ---- how it is made ----

    private record Loop(int start, int legs, int gap, int[] side) {
        int cells() {
            return 2 * legs + 2 * gap + 1;
        }
    }

    private record Fork(int at, boolean turn, int[] side) {
    }

    private static DepthTunnels attempt(Random r, boolean first) {
        List<int[]> way = new ArrayList<>();
        for (int k = 0; k < DepthWall.TUNNEL; k++) {
            way.add(new int[]{0, 0, k});
        }
        // The plan, in cells of the way: pockets, forks a few cells before some of them, loops between.
        List<Integer> pocketList = new ArrayList<>();
        // The first pocket some way past the lamp room (whose air the player has just breathed).
        for (int p = ROOM_END + 18 + r.nextInt(5); p <= LENGTH - 14; p += 30 + r.nextInt(11)) {
            pocketList.add(p);
        }
        // The last stretch, up the shaft into the cave, is never longer than the others.
        int lastPocket = pocketList.get(pocketList.size() - 1);
        if (LENGTH + SHAFT - lastPocket > 40) {
            pocketList.add(Math.min(LENGTH - 3, lastPocket + 30));
        }
        List<Integer> later = new ArrayList<>(pocketList.subList(1, pocketList.size()));
        Collections.shuffle(later, r);
        int forkCount = Math.min(later.size(), 2 + r.nextInt(2));
        List<Fork> forkList = new ArrayList<>();
        for (int n = 0; n < forkCount; n++) {
            // Where the way turns aside at the fork it goes four cells across first, so the dead end straight on
            // stays three blocks of rock from it.
            boolean turn = r.nextBoolean();
            forkList.add(new Fork(later.get(n) - (turn ? 7 : 5) - r.nextInt(2), turn, SIDES[r.nextInt(4)]));
        }
        forkList.sort((x, y) -> Integer.compare(x.at, y.at));
        boolean[] straight = new boolean[LENGTH + 1];
        // Straight on out of the wall's hole for a few cells before it first wanders.
        mark(straight, 0, ROOM_END + 3);
        if (first) {
            mark(straight, 0, MEET + 8); // on past the first pocket's own straight (from ROOM_END + 16 at the soonest)
        }
        for (int p : pocketList) {
            mark(straight, p - 2, p + 2);
        }
        for (Fork f : forkList) {
            mark(straight, f.at - 2, f.at + 9);
        }
        List<Loop> loopList = new ArrayList<>();
        int loopCount = 2 + r.nextInt(2);
        for (int tries = 0; loopList.size() < loopCount && tries < 200; tries++) {
            int gap = r.nextBoolean() ? 1 : 2, legs = gap == 1 ? 3 + r.nextInt(2) : 6 + r.nextInt(2);
            Loop loop = new Loop(DepthWall.TUNNEL + 8 + r.nextInt(LENGTH), legs, gap, SIDES[r.nextInt(4)]);
            int from = loop.start - 5, to = loop.start + loop.cells() + legs + 4;
            if (to > LENGTH - 6 || busy(straight, from, to)) {
                continue;
            }
            boolean clear = true;
            for (Loop o : loopList) {
                clear &= to + 4 < o.start - 5 || from > o.start + o.cells() + o.legs + 8;
            }
            if (clear) {
                loopList.add(loop);
                mark(straight, from, to);
            }
        }
        if (loopList.size() < 2) {
            return null;
        }
        loopList.sort((x, y) -> Integer.compare(x.start, y.start));
        // Short loops aside, each in a stretch between two pockets that has no fork, so that the crossings (forks and
        // these) are never two between the same pockets: three to five crossings in all.
        List<int[]> sideLoops = new ArrayList<>();
        int wantLoops = 3 + r.nextInt(3) - forkList.size();
        List<Integer> sections = new ArrayList<>();
        for (int n = 0; n < pocketList.size(); n++) {
            int from = pocketList.get(n), to = n + 1 < pocketList.size() ? pocketList.get(n + 1) : LENGTH;
            boolean forked = false;
            for (Fork f : forkList) {
                forked |= f.at > from && f.at < to;
            }
            if (!forked) {
                sections.add(n);
            }
        }
        Collections.shuffle(sections, r);
        for (int n : sections) {
            if (sideLoops.size() >= wantLoops) {
                break;
            }
            int from = pocketList.get(n), to = n + 1 < pocketList.size() ? pocketList.get(n + 1) : LENGTH - 6;
            for (int tries = 0; tries < 20; tries++) {
                int length = 4 + r.nextInt(2), at = from + 5 + r.nextInt(Math.max(1, to - from - 16));
                if (at + length + 4 >= to || busy(straight, at - 3, at + length + 3)) {
                    continue;
                }
                sideLoops.add(new int[]{at, length, r.nextInt(LOOP_SIDES.length)});
                mark(straight, at - 3, at + length + 3);
                break;
            }
        }
        if (forkList.size() + sideLoops.size() < 3) {
            return null;
        }
        if (first) {
            forkList.add(0, new Fork(MEET, false, new int[]{1, 0, 0})); // before every other: they come after pockets
        }
        // The way, step by step.
        List<int[]> loopRanges = new ArrayList<>();
        int[] run = K, lastDrift = null;
        int runLeft = 0;
        while (way.size() < LENGTH) {
            int i = way.size();
            Loop loop = null;
            for (Loop l : loopList) {
                if (l.start == i) {
                    loop = l;
                }
            }
            Fork fork = null;
            for (Fork f : forkList) {
                if (f.at + 1 == i && f.turn) {
                    fork = f;
                }
            }
            if (loop != null) {
                int[] side = loop.side;
                if (side[1] != 0 && !within(last(way)[1] + side[1] * 2 * (loop.gap + 1))) {
                    side = new int[]{0, -side[1], 0};
                    if (!within(last(way)[1] + side[1] * 2 * (loop.gap + 1))) {
                        side = new int[]{1, 0, 0};
                    }
                }
                int from = way.size() - 4;
                steps(way, K, loop.legs);
                steps(way, side, loop.gap + 1);
                steps(way, BACK, loop.legs - 1);
                steps(way, side, loop.gap + 1);
                // The third leg runs beside the second all its length before the way may wander again.
                steps(way, K, loop.legs + 2);
                loopRanges.add(new int[]{from, way.size() - 1});
                lastDrift = side;
                run = K;
                runLeft = 0;
                continue;
            }
            if (fork != null) {
                // The way turns aside at the fork; the dead end goes straight on.
                int[] side = fork.side;
                if (side[1] != 0 && !within(last(way)[1] + side[1] * TURN)) {
                    side = new int[]{side[1], 0, 0};
                }
                steps(way, side, TURN);
                lastDrift = side;
                run = K;
                runLeft = 0;
                continue;
            }
            if (i == ROOM_END) {
                // Out of the lamp room down a hole in its pool's floor at the far end: a player standing in the
                // shallow pool could not get into a tunnel one cell high at its own level, but can sink into it.
                steps(way, new int[]{0, -1, 0}, 1);
                continue;
            }
            if (straight[Math.min(i, LENGTH)]) {
                steps(way, K, 1);
                run = K;
                runLeft = 0;
                continue;
            }
            if (runLeft == 0) {
                if (run != K) {
                    run = K;
                    runLeft = 2 + r.nextInt(4);
                } else if (r.nextDouble() < 0.6) {
                    int[] side = SIDES[r.nextInt(4)];
                    if (lastDrift != null && side[0] == -lastDrift[0] && side[1] == -lastDrift[1]) {
                        side = lastDrift;
                    }
                    runLeft = 1 + r.nextInt(3);
                    int[] at = last(way);
                    if (side[1] != 0 && !within(at[1] + side[1] * runLeft) || Math.abs(at[0] + side[0] * runLeft) > 24) {
                        side = new int[]{at[0] > 0 ? -1 : 1, 0, 0};
                    }
                    run = side;
                    lastDrift = side;
                } else {
                    runLeft = 2 + r.nextInt(4);
                }
            }
            steps(way, run, 1);
            runLeft--;
        }
        while (way.size() > LENGTH) {
            way.remove(way.size() - 1);
        }
        steps(way, UP_DIR, SHAFT);

        Map<Long, Integer> cells = new HashMap<>();
        for (int[] c : way) {
            cells.put(key(c[0], c[1], c[2]), WATER);
        }
        // The lamp room: a rough lump over the way's first cells past the hole, a pool one cell deep on its floor and
        // air over it, its roof two or three cells high, its corners eaten away; a shelf of rock at one side with the
        // barrel on it.
        Set<Long> room = new HashSet<>();
        int shelfSide = r.nextBoolean() ? 1 : -1, barrelK = ROOM_START + 2 + r.nextInt(3);
        int[] barrelAt = {2 * shelfSide, 1, barrelK};
        for (int k = ROOM_START; k < ROOM_END; k++) {
            int along = k - ROOM_START, ends = Math.min(along, ROOM_END - 1 - k);
            for (int a = -2; a <= 2; a++) {
                // Narrower at its two ends, ragged along its sides.
                if (Math.abs(a) > 1 + ends || Math.abs(a) == 2 && r.nextDouble() < 0.25 && !(a == 2 * shelfSide && k == barrelK)) {
                    continue;
                }
                boolean shelf = a == 2 * shelfSide && Math.abs(k - barrelK) <= 1;
                int high = Math.abs(a) == 2 || ends == 0 ? 2 : 2 + (r.nextDouble() < 0.6 ? 1 : 0);
                long pool = key(a, 0, k);
                if (!(a == 0)) {
                    if (cells.containsKey(pool)) {
                        return null;
                    }
                    cells.put(pool, shelf ? ROCK : WATER);
                }
                room.add(pool);
                for (int b = 1; b <= high; b++) {
                    boolean isBarrel = a == barrelAt[0] && b == 1 && k == barrelK;
                    long c = key(a, b, k);
                    if (cells.containsKey(c)) {
                        return null;
                    }
                    cells.put(c, isBarrel ? BARREL : ROOM_AIR);
                    room.add(c);
                }
            }
        }
        // The dead ends: straight on where the way turned aside, otherwise off to the side; one may kink once.
        List<List<int[]>> deadEnds = new ArrayList<>();
        int[] forkAt = new int[forkList.size()];
        for (int n = 0; n < forkList.size(); n++) {
            Fork f = forkList.get(n);
            forkAt[n] = f.at;
            int[] dir = f.turn ? K : f.side;
            int[] c = way.get(f.at).clone();
            if (!f.turn && dir[1] != 0 && !within(c[1] + dir[1] * 10)) {
                dir = new int[]{dir[1], 0, 0};
            }
            List<int[]> dead = new ArrayList<>();
            r.nextInt(5); // the dead end's old length, drawn still: every seed's tunnels otherwise as they were
            int length = NOTCH, kinkAt = r.nextBoolean() ? 3 + r.nextInt(3) : -1;
            int[] kink = dir == K ? SIDES[r.nextInt(4)] : (r.nextBoolean() ? K : BACK);
            for (int s = 0; s < length; s++) {
                int[] d = s == kinkAt ? kink : dir;
                c = new int[]{c[0] + d[0], c[1] + d[1], c[2] + d[2]};
                if (cells.containsKey(key(c[0], c[1], c[2]))) {
                    return null;
                }
                dead.add(c);
                cells.put(key(c[0], c[1], c[2]), WATER);
            }
            deadEnds.add(dead);
        }
        // The short loops aside: out three cells, along beside the way, back in three cells further on.
        List<Crossing> crossingList = new ArrayList<>();
        for (int n = 0; n < forkList.size(); n++) {
            crossingList.add(new Crossing(forkList.get(n).at, deadEnds.get(n), false));
        }
        for (int[] l : sideLoops) {
            int[] d = LOOP_SIDES[l[2]], a = way.get(l[0]), b = way.get(l[0] + l[1]);
            List<int[]> side = new ArrayList<>();
            for (int s = 1; s <= 3; s++) {
                side.add(new int[]{a[0] + d[0] * s, a[1] + d[1] * s, a[2] + d[2] * s});
            }
            for (int s = 1; s < l[1]; s++) {
                side.add(new int[]{a[0] + d[0] * 3, a[1] + d[1] * 3, a[2] + s});
            }
            for (int s = 3; s >= 1; s--) {
                side.add(new int[]{b[0] + d[0] * s, b[1] + d[1] * s, b[2] + d[2] * s});
            }
            for (int[] c : side) {
                if (cells.put(key(c[0], c[1], c[2]), WATER) != null) {
                    return null;
                }
            }
            crossingList.add(new Crossing(l[0], side, true));
        }
        crossingList.sort((x, y) -> Integer.compare(x.at(), y.at()));
        List<Crossing> barOrder = new ArrayList<>(crossingList);
        Collections.shuffle(barOrder, r);
        Crossing meeting = first ? crossingList.get(0) : null;
        if (first) {
            barOrder.remove(meeting);
            barOrder.add(0, meeting); // barred first, wherever the seed put it
        }
        // The pockets: a neck of water one cell high up from the way and a rough chamber of air over it, two high, a
        // faint light in its top: a player stops under it and rises, and their head is in the air (standing in the
        // tunnel with their head in a chamber right over it, they could not get down into the swim again).
        int[] pocketAt = pocketList.stream().mapToInt(Integer::intValue).toArray();
        List<double[]> pocketAir = new ArrayList<>();
        for (int p : pocketAt) {
            int[] c = way.get(p);
            if (way.get(p - 1)[1] != c[1] || way.get(p + 1)[1] != c[1]) {
                return null;
            }
            List<int[]> air = new ArrayList<>();
            air.add(new int[]{c[0], c[1] + 2, c[2]});
            air.add(new int[]{c[0], c[1] + 3, c[2]});
            for (int da = -1; da <= 1; da++) {
                for (int dk = -1; dk <= 1; dk++) {
                    if ((da != 0 || dk != 0) && r.nextDouble() < 0.4) {
                        air.add(new int[]{c[0] + da, c[1] + 2, c[2] + dk});
                        if (r.nextDouble() < 0.5) {
                            air.add(new int[]{c[0] + da, c[1] + 3, c[2] + dk});
                        }
                    }
                }
            }
            if (cells.put(key(c[0], c[1] + 1, c[2]), WATER) != null) {
                return null;
            }
            int[] light = air.get(air.size() - 1);
            for (int[] a : air) {
                if (cells.put(key(a[0], a[1], a[2]), a == light ? POCKET_LIGHT : POCKET_AIR) != null) {
                    return null;
                }
            }
            pocketAir.add(new double[]{c[0] + 0.5, c[1] + 2.5, c[2] + 0.5});
        }
        // The cave: a rough lump of air some ten blocks across over a pool, the shaft coming up through the pool's
        // floor (larger since the owner asked for a collapse that showers a whole space).
        int[] top = last(way);
        int[] off = new int[][]{{2, 0, 0}, {-2, 0, 0}, {0, 0, 2}}[r.nextInt(3)];
        double ca = top[0] + 0.5 + off[0], cb = top[1] + 4.8, ck = top[2] + 0.5 + off[2];
        double rx = 4.7 + r.nextDouble() * 0.8, ry = 3.2 + r.nextDouble() * 0.6, rz = 4.7 + r.nextDouble() * 0.8;
        double[] bump = {r.nextDouble() * 6.3, r.nextDouble() * 6.3, r.nextDouble() * 6.3};
        List<int[]> caveAirCells = new ArrayList<>();
        for (int a = (int) (ca - 7); a <= ca + 7; a++) {
            for (int b = top[1] + 1; b <= top[1] + 9; b++) {
                for (int k = (int) (ck - 7); k <= ck + 7; k++) {
                    double dx = a + 0.5 - ca, dy = b + 0.5 - cb, dz = k + 0.5 - ck;
                    double ang = Math.atan2(dz, dx), up = Math.atan2(dy, Math.hypot(dx, dz));
                    double lump = 1 + 0.15 * Math.sin(3 * ang + bump[0]) * Math.cos(up) + 0.1 * Math.sin(5 * ang + 2 * up + bump[1])
                            + 0.08 * Math.sin(2 * up + bump[2]);
                    double d = Math.sqrt(dx * dx / (rx * rx) + dy * dy / (ry * ry) + dz * dz / (rz * rz));
                    boolean forced = a == top[0] && k == top[2] && b <= top[1] + 3;
                    // The pool is only round the shaft; elsewhere the cave's floor stands at its surface, to climb out on.
                    boolean pool = Math.hypot(a - top[0], k - top[2]) <= POOL;
                    if ((d < lump || forced) && (b > top[1] + 2 || pool)) {
                        int kind = b <= top[1] + 2 ? CAVE_WATER : CAVE_AIR;
                        if (cells.put(key(a, b, k), kind) != null) {
                            return null;
                        }
                        if (kind == CAVE_AIR) {
                            caveAirCells.add(new int[]{a, b, k});
                        }
                    }
                }
            }
        }
        // Four lights high in the cave (lanterns hung from its roof), so its closing can be seen.
        caveAirCells.sort((x, y) -> Integer.compare(y[1], x[1]));
        for (int n = 0; n < 4 && n < caveAirCells.size(); n++) {
            int[] c = caveAirCells.get(r.nextInt(Math.max(1, caveAirCells.size() / 3)));
            cells.put(key(c[0], c[1], c[2]), CAVE_LIGHT);
        }
        // A pool never lies beside air on its own level, nor under it anywhere but at its surface.
        for (Map.Entry<Long, Integer> e : cells.entrySet()) {
            if (e.getValue() == CAVE_WATER) {
                long c = e.getKey();
                for (int[] s : new int[][]{{1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}, {0, -1, 0}}) {
                    int kind = cells.getOrDefault(key(a(c) + s[0], b(c) + s[1], k(c) + s[2]), -1);
                    if (kind == CAVE_AIR || kind == CAVE_LIGHT) {
                        return null;
                    }
                }
            }
        }
        // Air lies only over water, never beside or under it, or the water would flow in.
        for (Map.Entry<Long, Integer> e : cells.entrySet()) {
            int kind = e.getValue();
            if (kind != POCKET_AIR && kind != POCKET_LIGHT && kind != CAVE_AIR && kind != CAVE_LIGHT) {
                continue;
            }
            long c = e.getKey();
            for (int[] s : NEIGHBOURS) {
                int other = cells.getOrDefault(key(a(c) + s[0], b(c) + s[1], k(c) + s[2]), -1);
                if ((other == WATER || other == CAVE_WATER) && s[1] != -1) {
                    return null;
                }
            }
        }
        // A dead end touches nothing open but its own cells (and the way at its mouth): it ends.
        for (List<int[]> dead : deadEnds) {
            for (int n = 1; n < dead.size(); n++) {
                int[] c = dead.get(n);
                int open = 0;
                for (int[] d : NEIGHBOURS) {
                    open += open(cells.getOrDefault(key(c[0] + d[0], c[1] + d[1], c[2] + d[2]), -1)) ? 1 : 0;
                }
                if (open > (n == dead.size() - 1 ? 1 : 2)) {
                    return null;
                }
            }
        }
        if (!apart(cells, way, deadEnds, loopRanges, forkAt, room)) {
            return null;
        }
        // The rock: a shell round everything open, never in front of the wall's face.
        Map<Long, Integer> rock = new HashMap<>();
        for (long c : cells.keySet()) {
            for (int da = -SHELL; da <= SHELL; da++) {
                for (int db = -SHELL; db <= SHELL; db++) {
                    for (int dk = -SHELL; dk <= SHELL; dk++) {
                        int k = k(c) + dk;
                        long n = key(a(c) + da, b(c) + db, k);
                        if (k >= 0 && !cells.containsKey(n)) {
                            rock.put(n, ROCK);
                        }
                    }
                }
            }
        }
        cells.putAll(rock);
        niches(r, cells, way, loopRanges, forkAt, pocketAt, first ? MEET + 4 : ROOM_END + 2);
        double[] caveMiddle = {top[0] + 0.5 + off[0], top[1] + 4.5, top[2] + 0.5 + off[2]};
        List<int[]> climb = climb(cells, top, off, ca, ck);
        // Every cell of the way out the cave's air, every step on rock, more of the stair or the cave's floor: else it ran
        // into another part of the tunnels (a fork's notch let a layout through that a long dead end had kept out).
        Set<Long> stair = new HashSet<>();
        for (int[] c : climb) {
            stair.add(key(c[0], c[1], c[2]));
        }
        for (int[] c : climb) {
            int kind = cells.getOrDefault(key(c[0], c[1], c[2]), -1);
            int under = cells.getOrDefault(key(c[0], c[1] - 1, c[2]), -1);
            if (kind != CAVE_AIR && kind != CAVE_LIGHT
                    || under != ROCK && !stair.contains(key(c[0], c[1] - 1, c[2])) && c[1] - 1 != top[1] + 3) {
                return null;
            }
        }
        return new DepthTunnels(way, deadEnds, pocketAt, forkAt, loopRanges, crossingList, barOrder, cells, room, barrelAt,
                pocketAir, caveMiddle, climb, meeting);
    }

    /** How many steps the cave's way out climbs, each a cell up and a cell on, before it turns aside. */
    public static final int CLIMB = 6;

    /**
     * The cave's way out: a rough stair climbing from its floor, a cell up and a cell on at a time, three cells high,
     * here and there a cell wider, then turning aside along a landing, so that where it goes is never seen from below
     * (the belly's ending comes out of it, on the wasteland's drained shore). On the far side from the shaft if there
     * is room, else on another; never within three cells of any part but the cave, so the tunnels stay apart
     * ({@link #apart}): where no side has room for all of it, the longest is cut short there. Made last, by a chance
     * of its own, so the rest of every seed's tunnels is as it was. Its rock shell is laid here.
     */
    private static List<int[]> climb(Map<Long, Integer> cells, int[] top, int[] off, double ca, double ck) {
        int da = Integer.signum(off[0]), dk = Integer.signum(off[2]);
        Random r = new Random(key(top[0], top[1], top[2]) * 31 + da * 7L + dk);
        Stair best = new Stair(List.of(), List.of(), 0);
        for (int[] d : new int[][]{{da, dk}, {-dk, da}, {dk, -da}, {-da, -dk}}) {
            Stair stair = stair(cells, top, ca, ck, d[0], d[1], r);
            if (stair.steps > best.steps) {
                best = stair;
            }
            if (stair.steps >= CLIMB + 2) {
                break;
            }
        }
        for (int[] c : best.open) {
            if (cells.getOrDefault(key(c[0], c[1], c[2]), ROCK) == ROCK) {
                cells.put(key(c[0], c[1], c[2]), CAVE_AIR);
            }
        }
        // Each step stands on rock, though the cave's wall bulged out over it there.
        for (int[] c : best.solid) {
            if (cells.getOrDefault(key(c[0], c[1], c[2]), ROCK) == CAVE_AIR) {
                cells.put(key(c[0], c[1], c[2]), ROCK);
            }
        }
        return shell(cells, best.open);
    }

    /**
     * A way out of the cave as {@link #stair} lays it: the cells it opens, the rock each of its steps stands on, and how
     * many steps it has (the landing's two counted).
     */
    private record Stair(List<int[]> open, List<int[]> solid, int steps) {
    }

    /**
     * A way out of the cave climbing along (da, dk), as {@link #climb} has it, none put in yet: from the cave's floor
     * (air standing on rock from three cells over the shaft's top, round its pool) out that way to the last column of
     * it, room to jump there, then the steps, each on rock a cell higher than the last.
     */
    private static Stair stair(Map<Long, Integer> cells, int[] top, double ca, double ck, int da, int dk, Random r) {
        int floor = top[1] + 3;
        int a = (int) Math.floor(ca), k = (int) Math.floor(ck);
        List<int[]> open = new ArrayList<>(), solid = new ArrayList<>();
        if (!air(cells, a, floor, k)) {
            return new Stair(open, solid, 0);
        }
        for (int j = 0; j < 10 && air(cells, a + da, floor, k + dk); j++) {
            a += da;
            k += dk;
        }
        open.add(new int[]{a, floor + 1, k});
        open.add(new int[]{a, floor + 2, k});
        int across = r.nextBoolean() ? 1 : -1;
        int[] at = {a, k};
        for (int i = 1; i <= CLIMB + 2; i++) {
            int up = Math.min(i, CLIMB);
            // On up the stair; past its top, aside along the landing.
            at = i <= CLIMB ? new int[]{at[0] + da, at[1] + dk} : new int[]{at[0] - dk * across, at[1] + da * across};
            List<int[]> step = new ArrayList<>(), under = new ArrayList<>();
            for (int b = floor + up; b <= floor + up + 2; b++) {
                step.add(new int[]{at[0], b, at[1]});
            }
            under.add(new int[]{at[0], floor + up - 1, at[1]});
            if (r.nextDouble() < 0.4) { // a cell wider here, to one side or the other
                int s = r.nextBoolean() ? 1 : -1, wa = i <= CLIMB ? -dk * s : da * s, wk = i <= CLIMB ? da * s : dk * s;
                step.add(new int[]{at[0] + wa, floor + up, at[1] + wk});
                step.add(new int[]{at[0] + wa, floor + up + 1, at[1] + wk});
                under.add(new int[]{at[0] + wa, floor + up - 1, at[1] + wk});
            }
            for (int[] c : step) {
                if (near(cells, c)) {
                    return new Stair(open, solid, i - 1);
                }
            }
            open.addAll(step);
            solid.addAll(under);
        }
        return new Stair(open, solid, CLIMB + 2);
    }

    /** Whether cell (a, b, k) is the cave's air. */
    private static boolean air(Map<Long, Integer> cells, int a, int b, int k) {
        int kind = cells.getOrDefault(key(a, b, k), -1);
        return kind == CAVE_AIR || kind == CAVE_LIGHT;
    }

    /** Whether any part of the tunnels but the cave is open within three cells of {@code c}. */
    private static boolean near(Map<Long, Integer> cells, int[] c) {
        for (int da = -3; da <= 3; da++) {
            for (int db = -3; db <= 3; db++) {
                for (int dk = -3; dk <= 3; dk++) {
                    int kind = cells.getOrDefault(key(c[0] + da, c[1] + db, c[2] + dk), ROCK);
                    if (kind != ROCK && kind != CAVE_AIR && kind != CAVE_LIGHT && kind != CAVE_WATER) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** Lays the rock shell round the cells of the way out; returns them. */
    private static List<int[]> shell(Map<Long, Integer> cells, List<int[]> climb) {
        for (int[] c : climb) {
            for (int da = -SHELL; da <= SHELL; da++) {
                for (int db = -SHELL; db <= SHELL; db++) {
                    for (int dk = -SHELL; dk <= SHELL; dk++) {
                        if (c[2] + dk >= 0) {
                            cells.putIfAbsent(key(c[0] + da, c[1] + db, c[2] + dk), ROCK);
                        }
                    }
                }
            }
        }
        return climb;
    }

    /** The cells of the cave's way out ({@link #climb}), from its foot up, the landing last; none if it had no room. */
    public List<int[]> climb() {
        return Collections.unmodifiableList(climb);
    }

    /** Whether feet at {@code (a, b, k)} (cells, fractional) stand at the top of the cave's way out: they are out. */
    public boolean climbedOut(double a, double b, double k) {
        int top = Integer.MIN_VALUE;
        for (int[] c : climb) {
            top = Math.max(top, c[1]);
        }
        int fa = (int) Math.floor(a), fb = (int) Math.floor(b), fk = (int) Math.floor(k);
        for (int[] c : climb) {
            // The last step and the landing: their floor is the stair's top less the three cells of headroom.
            if (c[0] == fa && c[1] == fb && c[2] == fk && fb >= top - 3) {
                return true;
            }
        }
        return false;
    }

    /**
     * Whether no two open cells come within three cells of each other unless the way between them is short (a bend,
     * a fork, one room) or both lie in one loop: so nowhere but at the loops is the rock between two parts of the
     * tunnels less than three blocks, which the creature cannot cut through.
     */
    private static boolean apart(Map<Long, Integer> cells, List<int[]> way, List<List<int[]>> deadEnds,
                                 List<int[]> loopRanges, int[] forks, Set<Long> room) {
        Map<Long, Integer> loopOf = new HashMap<>();
        for (int n = 0; n < loopRanges.size(); n++) {
            for (int i = loopRanges.get(n)[0]; i <= loopRanges.get(n)[1]; i++) {
                int[] c = way.get(i);
                loopOf.put(key(c[0], c[1], c[2]), n);
            }
        }
        for (long c : cells.keySet()) {
            int kind = cells.get(c);
            // The local neighbourhood, by the open cells.
            Map<Long, Integer> near = new HashMap<>();
            ArrayDeque<Long> queue = new ArrayDeque<>();
            near.put(c, 0);
            queue.add(c);
            while (!queue.isEmpty()) {
                long q = queue.poll();
                int d = near.get(q);
                if (d >= 9) {
                    continue;
                }
                for (int[] s : NEIGHBOURS) {
                    long n = key(a(q) + s[0], b(q) + s[1], k(q) + s[2]);
                    if (cells.containsKey(n) && !near.containsKey(n)) {
                        near.put(n, d + 1);
                        queue.add(n);
                    }
                }
            }
            for (int da = -3; da <= 3; da++) {
                for (int db = -3; db <= 3; db++) {
                    for (int dk = -3; dk <= 3; dk++) {
                        long n = key(a(c) + da, b(c) + db, k(c) + dk);
                        Integer other = cells.get(n);
                        if (other == null || near.containsKey(n)) {
                            continue;
                        }
                        boolean cave = (kind >= CAVE_AIR) && (other >= CAVE_AIR) || room.contains(c) && room.contains(n);
                        Integer l1 = loopOf.get(c), l2 = loopOf.get(n);
                        if (!cave && !(l1 != null && l1.equals(l2))) {
                            return false;
                        }
                    }
                }
            }
        }
        return true;
    }

    /**
     * Dents in the way's walls, floor and roof, so that in the beam it reads as a burrow and not a corridor: niches one
     * cell deep of water, at about one face in six along the way, never in a loop, by a fork, by a pocket or in the
     * hole, the shaft or the cave, and never touching any open cell but the one they open from (so no niche ever opens
     * a second way). Each is cut out of the shell's inner layer, the outer layer staying. The creature counts a niche as
     * the rock it was ({@link DepthOil}), so its way and its costs are what they would be without them. None before
     * index {@code from} of the way (the first meeting's stretch has none).
     */
    private static void niches(Random r, Map<Long, Integer> cells, List<int[]> way, List<int[]> loopRanges, int[] forks,
                               int[] pockets, int from) {
        for (int i = from; i < LENGTH - 2; i++) {
            boolean near = false;
            for (int[] l : loopRanges) {
                near |= i >= l[0] - 3 && i <= l[1] + 3;
            }
            for (int f : forks) {
                near |= Math.abs(i - f) <= 3;
            }
            for (int p : pockets) {
                near |= Math.abs(i - p) <= 2;
            }
            int[] c = way.get(i), prev = way.get(i - 1), next = way.get(i + 1);
            for (int[] d : NEIGHBOURS) {
                if (near || r.nextDouble() >= 0.4) {
                    continue;
                }
                int a = c[0] + d[0], b = c[1] + d[1], k = c[2] + d[2];
                if (a == prev[0] && b == prev[1] && k == prev[2] || a == next[0] && b == next[1] && k == next[2]
                        || cells.getOrDefault(key(a, b, k), -1) != ROCK) {
                    continue;
                }
                boolean alone = true;
                for (int da = -1; da <= 1 && alone; da++) {
                    for (int db = -1; db <= 1 && alone; db++) {
                        for (int dk = -1; dk <= 1 && alone; dk++) {
                            int x = a + da, y = b + db, z = k + dk;
                            if (x == c[0] && y == c[1] && z == c[2] || da == 0 && db == 0 && dk == 0) {
                                continue;
                            }
                            int kind = cells.getOrDefault(key(x, y, z), -1);
                            boolean face = Math.abs(da) + Math.abs(db) + Math.abs(dk) == 1;
                            // Any other open cell or niche touching it face to face would open a way or make a hollow,
                            // not a dent.
                            if (face && open(kind)) {
                                alone = false;
                            }
                        }
                    }
                }
                if (alone) {
                    cells.put(key(a, b, k), NICHE);
                }
            }
        }
    }

    /** These tunnels with every niche rock again: what the creature's way is reckoned over. */
    DepthTunnels withoutNiches() {
        Map<Long, Integer> plain = new HashMap<>(cells);
        plain.replaceAll((k, v) -> v == NICHE ? ROCK : v);
        return new DepthTunnels(way, deadEnds, pockets, forks, loops, crossings, barOrder, plain, room, barrel, pocketAir,
                caveAir, climb, meeting);
    }

    /** The six neighbours of a cell, face to face. */
    public static final int[][] NEIGHBOURS = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};

    private static boolean within(int b) {
        return b >= DOWN && b <= UP;
    }

    private static int[] last(List<int[]> way) {
        return way.get(way.size() - 1);
    }

    private static void steps(List<int[]> way, int[] dir, int n) {
        for (int s = 0; s < n; s++) {
            int[] c = last(way);
            way.add(new int[]{c[0] + dir[0], c[1] + dir[1], c[2] + dir[2]});
        }
    }

    private static void mark(boolean[] straight, int from, int to) {
        for (int i = Math.max(0, from); i <= Math.min(straight.length - 1, to); i++) {
            straight[i] = true;
        }
    }

    private static boolean busy(boolean[] straight, int from, int to) {
        for (int i = Math.max(0, from); i <= Math.min(straight.length - 1, to); i++) {
            if (straight[i]) {
                return true;
            }
        }
        return false;
    }

    /** Every open cell's key, for the tests and the creature. */
    Set<Long> openCells() {
        Set<Long> out = new HashSet<>();
        for (Map.Entry<Long, Integer> e : cells.entrySet()) {
            if (open(e.getValue())) {
                out.add(e.getKey());
            }
        }
        return out;
    }

    // ---- the world ----

    /**
     * The world offset of cell {@code (a, b, k)} from the hole's mouth, the wall facing {@code facing}
     * ({@link DepthWall#facing}): {@code {dx, dy, dz}}.
     */
    public static int[] toWorld(int[] facing, int a, int b, int k) {
        return new int[]{-facing[1] * a + facing[0] * k, b, facing[0] * a + facing[1] * k};
    }

    /**
     * The world offset from the hole's mouth block's corner of a point given in cells (the middle of cell
     * {@code (a, b, k)} at {@code (a + 0.5, b + 0.5, k + 0.5)}).
     */
    public static double[] worldPoint(int[] facing, double a, double b, double k) {
        double x = a - 0.5, z = k - 0.5;
        return new double[]{0.5 - facing[1] * x + facing[0] * z, b, 0.5 + facing[0] * x + facing[1] * z};
    }

    /** The point in cells of a world offset from the hole's mouth block's corner: {@link #worldPoint} undone. */
    public static double[] cellPoint(int[] facing, double dx, double dy, double dz) {
        double x = dx - 0.5, z = dz - 0.5;
        return new double[]{0.5 - facing[1] * x + facing[0] * z, dy, 0.5 + facing[0] * x + facing[1] * z};
    }
}
