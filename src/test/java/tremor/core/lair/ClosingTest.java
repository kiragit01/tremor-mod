package tremor.core.lair;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ClosingTest {
    /** A way like the filmed lair's: the heart cave's door at 13, the descent from 169, out at 228. */
    private static final int FOOT = 13, DESCENT = 169, OUT = 228;
    /** The closing's full pace on the way and up the descent (points a tick): {@code WorldLairs.CLOSE_SPEED, CLIMB_SPEED}. */
    private static final double CLOSE = 0.23, CLIMB = 0.19;

    /**
     * A runner 5 s from the heart cave's door at a run when the node is taken (round the socket, as in the filmed lair),
     * setting off {@code wait} ticks later at {@code speed} points a tick (0.2 up the descent), standing still from
     * {@code stop} for {@code still} ticks;
     * returns {tick caught (-1 if out), the least gap after the closing's pace is full, the longest stretch at a gap of
     * 11 or more (ticks)}.
     */
    private static double[] run(int wait, double speed, int stop, int still, double phase) {
        double pos = -100 * speed, front = FOOT - Closing.RUN_UP, least = Double.MAX_VALUE;
        int flat = 0, flattest = 0;
        for (int tick = 0; tick < 4000; tick++) {
            boolean moving = tick >= wait && (tick < stop || tick >= stop + still);
            if (moving) {
                pos += FOOT + pos >= DESCENT ? Math.min(speed, 0.2) : speed;
            }
            int at = pos < 0 ? LairShape.HEART : (int) (FOOT + pos);
            if (tick >= Closing.SET_OUT) {
                front = Closing.step(front, at, tick - Closing.SET_OUT, front >= DESCENT ? CLIMB : CLOSE, phase);
            }
            if (Closing.caught(front, at, FOOT)) {
                return new double[]{tick, least, flattest};
            }
            if (at >= OUT) {
                return new double[]{-1, least, flattest};
            }
            if (at >= 0 && tick >= Closing.SET_OUT + Closing.CROSS + Closing.RAMP + 60) {
                least = Math.min(least, at - front);
                flat = at - front >= 11 ? flat + 1 : 0;
                flattest = Math.max(flattest, flat);
            }
        }
        return new double[]{-2, least, flattest};
    }

    @Test
    void oneWhoRunsAtOnceIsNeverReachedButFeelsItSurgeAllTheWay() {
        for (double phase = 0; phase < 6.3; phase += 0.5) {
            double[] r = run(10, 0.25, Integer.MAX_VALUE, 0, phase);
            assertEquals(-1, r[0], "out, phase " + phase);
            // A point under it at most: its own pace carries it on while the runner's point (a whole one) waits.
            assertTrue(r[1] >= Closing.NEAR - 1, "never nearer than its surges' gap: " + r[1]);
            assertTrue(r[2] <= 5 * 20, "never long at its farthest: " + r[2] + " ticks");
            // The owner, 2026-11-27: run as fast as one can, not stroll. A walk along the test bed's way made 3.3 points
            // a second (a sprint with its jumps 5 to 5.3): even 4 is taken.
            assertTrue(run(10, 0.2, Integer.MAX_VALUE, 0, phase)[0] > 0, "a steady walk is taken, phase " + phase);
        }
    }

    @Test
    void oneWhoDawdlesOrStandsIsTaken() {
        for (double phase = 0; phase < 6.3; phase += 0.5) {
            double[] dawdled = run(80, 0.25, Integer.MAX_VALUE, 0, phase);
            assertTrue(dawdled[0] > 0 && dawdled[0] < 10 * 20, "four seconds standing by the node: shut in, phase " + phase);
            assertEquals(-1, run(40, 0.25, Integer.MAX_VALUE, 0, phase)[0], "two seconds: out");
            for (int stop : new int[]{400, 500, 600, 700}) {
                assertTrue(run(10, 0.25, stop, 80, phase)[0] > 0, "four seconds still on the way: caught");
            }
        }
    }

    @Test
    void itSetsOutLateCrossesTheHeartCaveAndStartsSlowAtItsDoor() {
        double front = FOOT - Closing.RUN_UP;
        int t = 0;
        for (; t < Closing.CROSS; t++) {
            front = Closing.step(front, LairShape.HEART, t, CLOSE, 1);
        }
        assertEquals(FOOT, front, 1e-6, "at the door once it has crossed the heart cave's floor");
        for (; t < Closing.CROSS + 20; t++) {
            front = Closing.step(front, LairShape.HEART, t, CLOSE, 1);
        }
        double first = front - FOOT;
        assertTrue(first < 4 * CLOSE, "its first second at the door: a crawl, " + first);
        double before = front;
        for (; t < Closing.CROSS + Closing.RAMP; t++) {
            front = Closing.step(front, LairShape.HEART, t, CLOSE, 1);
        }
        assertTrue(Closing.step(front, LairShape.HEART, t, CLOSE, 1) - front > CLOSE - 0.01, "full pace after the ramp");
        assertTrue(front - before > 4 * first, "it gathers speed");
        assertTrue(Closing.SET_OUT >= 40 && Closing.SET_OUT <= 60, "two or three seconds after the node is taken");
    }

    /** A box of open cells x from 0 to {@code len}, {@code w} across (z) and {@code h} high (y), rock round it; each at its own x. */
    private static java.util.Map<Long, Double> box(int len, int w, int h, java.util.Set<Long> open) {
        java.util.Map<Long, Double> at = new java.util.HashMap<>();
        for (int x = 0; x < len; x++) {
            for (int y = 0; y < h; y++) {
                for (int z = 0; z < w; z++) {
                    at.put(LairShape.key(x, y, z), (double) x);
                    open.add(LairShape.key(x, y, z));
                }
            }
        }
        return at;
    }

    @Test
    void theWallsAndRoofSqueezeInBeforeTheFrontTheWayOnOpenTillItPasses() {
        assertTrue(Closing.LEAD + Closing.JAG < Closing.NEAR - 0.5, "a runner who keeps going is never reached by it");
        java.util.Set<Long> open = new java.util.HashSet<>();
        java.util.Map<Long, Double> base = box(80, 4, 4, open), at = new java.util.HashMap<>(base);
        long kept = LairShape.key(40, 3, 0);
        java.util.Set<Long> slow = Closing.layers(at, open, java.util.Set.of(kept), 21);
        assertEquals(base.get(kept), at.get(kept), "the heart's cave keeps its own squeeze");
        int edges = 0;
        open.removeIf(k -> LairShape.cell(k)[0] == 0 || LairShape.cell(k)[0] == 79); // by its two ends' rock
        for (long k : open) {
            int[] c = LairShape.cell(k);
            boolean edge = c[1] == 3 || c[2] == 0 || c[2] == 3;
            double lead = base.get(k) - at.get(k);
            if (!edge) {
                assertEquals(0, lead, 1e-9, "its middle and the middle of its floor as the front passes");
            } else if (k != kept) {
                edges++;
                double least = Closing.LEAD - Closing.JAG + (slow.contains(k) ? Closing.AHEAD : 0);
                double most = least + 2 * Closing.JAG + (slow.contains(k) ? Closing.AHEAD_MORE : 0);
                assertTrue(lead >= least - 1e-9 && lead <= most + 1e-9, "by a wall: before the front, " + lead);
            }
        }
        assertTrue(!slow.isEmpty() && slow.size() < edges / 10, "a few push out early: " + slow.size() + " of " + edges);
        java.util.Map<Long, Double> b = base, a = at;
        assertTrue(slow.stream().anyMatch(k -> b.get(k) - a.get(k) > Closing.LEAD + Closing.JAG + Closing.AHEAD),
                "some push out further ahead than the rest");
        for (long k : slow) {
            int[] c = LairShape.cell(k);
            assertTrue(c[2] == 0 || c[2] == 3 || c[1] == 3 || c[0] == 0 || c[0] == 79,
                    "by a side wall or the roof, never the floor's middle: " + c[0]);
        }
        // Three high and three across: the floor's middle and the two over it stay till the front, three high to run on
        // and to jump up a step; the roof comes down first over the floor by the walls.
        open.clear();
        base = box(40, 3, 3, open);
        at = new java.util.HashMap<>(base);
        Closing.layers(at, open, java.util.Set.of(), 8);
        for (int x = 1; x < 39; x++) {
            for (int y = 0; y < 3; y++) {
                long k = LairShape.key(x, y, 1);
                assertEquals(base.get(k), at.get(k), "the way on, at " + x + " " + y);
            }
            assertTrue(at.get(LairShape.key(x, 2, 0)) < base.get(LairShape.key(x, 2, 0)), "its roof by the walls comes down first");
        }
    }

    @Test
    void aStepKeepsTheAirToJumpItTillItsFloorCloses() {
        // Five across and four high, its floor and roof a block higher from x 20 on: the door of the filmed lair's heart
        // cave, where a runner near the front was shut in under a roof come down over the step.
        java.util.Set<Long> open = new java.util.HashSet<>();
        java.util.Map<Long, Double> base = new java.util.HashMap<>();
        for (int x = 0; x < 40; x++) {
            int floor = x < 20 ? 0 : 1;
            for (int y = floor; y < floor + 4; y++) {
                for (int z = 0; z < 5; z++) {
                    base.put(LairShape.key(x, y, z), (double) x);
                    open.add(LairShape.key(x, y, z));
                }
            }
        }
        java.util.Map<Long, Double> at = new java.util.HashMap<>(base);
        java.util.Set<Long> slow = Closing.layers(at, open, java.util.Set.of(), 21);
        for (int x = 3; x < 37; x++) { // its ends' rock aside
            int floor = x < 20 ? 0 : 1;
            for (int z = 1; z <= 3; z++) {
                double under = at.get(LairShape.key(x, floor, z));
                for (int up = 1; up <= 2; up++) {
                    long k = LairShape.key(x, floor + up, z);
                    assertTrue(at.get(k) >= under - 1e-9, "the air over the floor closes no sooner than it, at " + x + " " + z);
                    assertTrue(!slow.contains(k), "no block pushes out early over the way, at " + x + " " + z);
                }
            }
            for (int up = 0; up <= 2; up++) {
                long k = LairShape.key(x, floor + up, 2);
                assertEquals(base.get(k), at.get(k), 1e-9, "the way's middle, to stand and to jump (the floor by the riser"
                        + " too): as the front passes, at " + x + " " + up);
            }
            long roof = LairShape.key(x, floor + 3, 2);
            assertTrue(at.get(roof) < base.get(roof), "the roof over it still comes down first, at " + x);
        }
    }

    @Test
    void aBigHallKeepsTheAvalancheInItsMiddleAndSqueezesInFromItsWalls() {
        java.util.Set<Long> open = new java.util.HashSet<>();
        java.util.Map<Long, Double> base = box(30, 20, 16, open), at = new java.util.HashMap<>(base);
        Closing.layers(at, open, java.util.Set.of(), 5);
        for (long k : open) {
            int[] c = LairShape.cell(k);
            int depth = 1 + Math.min(Math.min(Math.min(c[0], 29 - c[0]), 15 - c[1]), Math.min(c[2], 19 - c[2])); // not by the floor
            boolean way = c[1] <= 2 && c[0] > 0 && c[0] < 29 && c[2] > 0 && c[2] < 19; // over its floor, not by a wall
            double lead = base.get(k) - at.get(k);
            if (depth >= Closing.DEEP || way) {
                assertEquals(0, lead, 1e-9, "deep in the hall, or the room to stand and jump over its floor: as the front passes");
            } else {
                assertTrue(lead > 0, "its walls and roof squeeze in, " + depth + " deep");
            }
        }
    }

    @Test
    void nothingMovesWhereThePassageHasNoMiddle() {
        java.util.Set<Long> open = new java.util.HashSet<>();
        java.util.Map<Long, Double> base = box(40, 2, 3, open), at = new java.util.HashMap<>(base);
        assertTrue(Closing.layers(at, open, java.util.Set.of(), 3).isEmpty(), "two across: nothing pushes out");
        assertEquals(base, at, "two across: every cell is by a wall, all close as the front passes");
    }

    @Test
    void theLairsOwnWaysSqueezeInAndTheirMiddlesStayOpenTillTheFront() {
        for (long seed = 1; seed <= 6; seed++) {
            LairShape shape = new LairShape(seed, 5, 5, 2, 3);
            java.util.Map<Long, Double> base = new java.util.HashMap<>();
            java.util.Set<Long> open = new java.util.HashSet<>();
            for (java.util.Map.Entry<Long, Integer> e : shape.air.entrySet()) {
                if (e.getValue() >= 0 && LairShape.cell(e.getKey())[1] < 0) {
                    base.put(e.getKey(), (double) e.getValue());
                    open.add(e.getKey());
                }
            }
            java.util.Map<Long, Double> at = new java.util.HashMap<>(base);
            java.util.Set<Long> slow = Closing.layers(at, open, java.util.Set.of(), seed);
            java.util.Map<Integer, Integer> middles = new java.util.HashMap<>(), moved = new java.util.HashMap<>();
            for (long k : open) {
                double lead = base.get(k) - at.get(k);
                int point = (int) (double) base.get(k);
                assertTrue(lead >= 0 && lead <= Closing.LEAD + Closing.JAG + (slow.contains(k) ? Closing.AHEAD
                        + Closing.AHEAD_MORE : 0) + 1e-9);
                (lead == 0 ? middles : moved).merge(point, 1, Integer::sum);
            }
            int squeezed = 0;
            for (int point : moved.keySet()) {
                squeezed += middles.containsKey(point) ? 1 : 0;
            }
            assertTrue(squeezed > 0.8 * moved.size(), "seed " + seed + ": most points of the way keep a middle open till the front, "
                    + squeezed + " of " + moved.size());
            assertTrue(slow.size() > 10 && slow.size() < open.size() / 25, "seed " + seed + ": a few push out early, " + slow.size());
        }
    }

    @Test
    void theHeartsCaveSqueezesInOnItsDoorAndOneWhoRunsAtOnceIsNeverReached() {
        for (long seed = 1; seed <= 20; seed++) {
            LairShape shape = new LairShape(seed, 5, 5, 2, 3);
            java.util.Map<Long, Double> at = Closing.squeeze(shape, seed);
            assertTrue(at.size() > 1000, "the whole cave, seed " + seed);
            double[] door = shape.route.get(shape.foot);
            double nearDoor = Double.MAX_VALUE, far = Double.MAX_VALUE;
            for (java.util.Map.Entry<Long, Double> e : at.entrySet()) {
                int[] c = LairShape.cell(e.getKey());
                assertTrue(e.getValue() >= shape.foot - Closing.RUN_UP - 1e-9 && e.getValue() <= shape.foot + 1e-9);
                double d = Math.hypot(c[0] - door[0], c[2] - door[2]);
                if (d > 2 * shape.heart.radius - 3) {
                    far = Math.min(far, -e.getValue()); // the farthest cells' latest
                }
                if (d < 2.5 && c[1] - shape.heart.floorAt(c[0], c[2]) < 2) {
                    nearDoor = Math.min(nearDoor, e.getValue()); // the door's floor, its earliest
                }
            }
            assertTrue(nearDoor > -far, "the door last, seed " + seed + ": " + nearDoor + " against " + -far);
            // A runner from beside the heart straight to the door at a sprint (0.28 a tick), off at once: never in a
            // cell the front has passed, the front crossing the cave as Closing.step crosses it.
            double front = shape.foot - Closing.RUN_UP;
            double x = shape.heart.x + 0.5 + 2.5 * (shape.heart.x - door[0]) / Math.max(1, Math.hypot(shape.heart.x - door[0], shape.heart.z - door[2]));
            double z = shape.heart.z + 0.5 + 2.5 * (shape.heart.z - door[2]) / Math.max(1, Math.hypot(shape.heart.x - door[0], shape.heart.z - door[2]));
            for (int tick = 0; tick < Closing.SET_OUT + Closing.CROSS; tick++) {
                if (tick >= Closing.SET_OUT) {
                    front = Closing.step(front, LairShape.HEART, tick - Closing.SET_OUT, CLOSE, 1);
                }
                double dx = door[0] + 0.5 - x, dz = door[2] + 0.5 - z, d = Math.hypot(dx, dz);
                if (d < 0.5) {
                    break;
                }
                x += dx / d * Math.min(d, 0.28);
                z += dz / d * Math.min(d, 0.28);
                int cx = (int) Math.floor(x), cz = (int) Math.floor(z);
                Double mine = at.get(LairShape.key(cx, shape.floorNear(cx, shape.heart.y + 1, cz), cz));
                assertTrue(mine == null || front < mine + 0.6, "seed " + seed + ": reached at tick " + tick);
            }
        }
    }
}
