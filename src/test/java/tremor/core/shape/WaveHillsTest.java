package tremor.core.shape;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import tremor.core.math.Vec3;

/** The sleeping hills of the wasteland's run, on paper: a run from (0, 0) to a hole 170 blocks on along +z. */
class WaveHillsTest {
    private static final double HOLE_Z = 170;

    private static WaveHills hills(long seed) {
        return new WaveHills(seed, 0, 0, 0, HOLE_Z);
    }

    private static double[] none() {
        double[] a = new double[WaveHills.COUNT];
        java.util.Arrays.fill(a, Double.NaN);
        return a;
    }

    @Test
    void theyStandBetweenTheRunnerAndThePoolWithALaneBetweenAndTheFirstOnTheLine() {
        for (long seed = 1; seed <= 200; seed++) {
            WaveHills h = hills(seed);
            assertTrue(Math.abs(h.x(0)) <= 3 + 1e-9, "the first off the line on " + seed);
            for (int i = 0; i < WaveHills.COUNT; i++) {
                assertTrue(h.z(i) >= WaveHills.FIRST - 10 - 1e-9, "too near the start on " + seed);
                assertTrue(Math.hypot(h.x(i), HOLE_Z - h.z(i)) > FrontField.POOL_REACH + 2, "in the pool's ground on " + seed);
                for (int j = 0; j < i; j++) {
                    double apart = Math.hypot(h.x(i) - h.x(j), h.z(i) - h.z(j));
                    if (i < WaveHills.ON_WAY) {
                        assertTrue(apart - h.wakeReach(i) - h.wakeReach(j) >= WaveHills.LANE - 1e-9,
                                "no lane between " + i + " and " + j + " on " + seed);
                    } else {
                        // One aside may share its reach with another; their bodies stay apart (the rare crowded
                        // pair after all the tries still leaves a way round, as the test below shows).
                        assertTrue(apart - h.reach(i) - h.reach(j) > 0, "hills " + i + " and " + j + " run together on " + seed);
                    }
                }
            }
        }
    }

    /** A straight run meets the first hill's reach; across the way there is always a gap to run through. */
    @Test
    void aStraightRunWakesOneAndThereIsAlwaysAWayRound() {
        for (long seed = 1; seed <= 200; seed++) {
            WaveHills h = hills(seed);
            assertTrue(Math.abs(h.x(0)) < h.wakeReach(0), "a straight run passes the first on " + seed);
            for (double z = 0; z <= HOLE_Z - FrontField.POOL_REACH; z += 1) {
                // The widest free stretch across the way within 40 blocks of the line, at this distance on.
                double free = 0, run = 0;
                for (double x = -40; x <= 40; x += 0.5) {
                    boolean blocked = false;
                    for (int i = 0; i < WaveHills.COUNT; i++) {
                        blocked |= Math.hypot(x - h.x(i), z - h.z(i)) < h.wakeReach(i);
                    }
                    run = blocked ? 0 : run + 0.5;
                    free = Math.max(free, run);
                }
                assertTrue(free >= 3, "no way through at " + z + " on " + seed);
            }
        }
    }

    @Test
    void theyRiseFromNothingBreathingAndNoTwoAreRoundAlike() {
        WaveHills h = hills(7);
        double[] none = none();
        assertEquals(0, h.frame(0, none, none, none).at(h.x(0), h.z(0)), 1e-9);
        WaveHills.Frame grown = h.frame(20, none, none, none);
        double top = grown.at(grown.x(0), grown.z(0));
        assertTrue(top > WaveHills.HIGH_MIN * 0.9 && top < WaveHills.HIGH_MAX * 1.1, "height " + top);
        // Ragged: at the same distance from its middle the ground differs by a good share round it.
        double r = h.reach(0) * 0.8, low = Double.MAX_VALUE, high = 0;
        for (double a = 0; a < 2 * Math.PI; a += 0.1) {
            double v = grown.at(grown.x(0) + r * Math.cos(a), grown.z(0) + r * Math.sin(a));
            low = Math.min(low, v);
            high = Math.max(high, v);
        }
        assertTrue(high > low * 1.3, "round: " + low + " to " + high);
    }

    /**
     * Nothing jumps, at its rise, its wake, its strike, its landing: over a quarter of a 60 fps frame no column moves
     * more than a quarter of a block (the shudder trembles some six to nine times a second, the strike throws it eight
     * blocks in 0.4 s: fast, never a step).
     */
    @Test
    void smoothFromFrameToFrame() {
        WaveHills h = hills(11);
        double[] woke = none(), ax = new double[WaveHills.COUNT], az = new double[WaveHills.COUNT];
        woke[0] = 10;
        double[] aim = h.aim(0, h.x(0) + 9, h.z(0) + 9);
        ax[0] = aim[0];
        az[0] = aim[1];
        double dt = 1 / 240.0;
        for (double t = 0; t < 14; t += t > 3.5 && t < 9.5 ? 20 * dt : dt) {
            WaveHills.Frame a = h.frame(t, woke, ax, az), b = h.frame(t + dt, woke, ax, az);
            for (double x = -14; x <= 14; x += 0.5) {
                for (double z = -14; z <= 14; z += 0.5) {
                    double px = h.x(0) + x, pz = h.z(0) + z, step = Math.abs(a.at(px, pz) - b.at(px, pz));
                    // The strike throws it eight blocks in 0.4 s and draws it in to a lance as it goes: fast, no step.
                    double most = t >= 10 + WaveHills.SHUDDER && t < 10 + WaveHills.SHUDDER + WaveHills.STRIKE ? 0.8 : 0.25;
                    assertTrue(step < most, "jump of " + step + " at " + t + " s, " + x + "," + z);
                }
            }
        }
    }

    /**
     * The owner, 2026-11-27: the strike readable before it lands. A sprint-jumper passing a hill inside its reach (off
     * its body) who keeps on is not touched where it lands, on the spot they were on as it began; one who stands still
     * there is, wherever it can land on them (out past its lunge as it begins, they may stand off its reach).
     */
    @Test
    void aRunnerWhoKeepsOnIsMissedAndOneWhoStandsIsTouched() {
        int touchedOn = 0, touchedStanding = 0, runs = 0, under = 0;
        for (long seed = 1; seed <= 60; seed++) {
            WaveHills h = hills(seed);
            for (double off = h.reach(0) + 2.5; off < h.strikeReach(0) - 0.5; off += 0.75) {
                // Running along +z past hill 0, off blocks to its side.
                double[] on = run(h, off, false), standing = run(h, off, true);
                if (Double.isNaN(on[0])) {
                    continue; // passed out of its reach: never woke it
                }
                runs++;
                touchedOn += on[1] > 0 ? 1 : 0;
                if (standing[2] <= WaveHills.LUNGE) {
                    under++;
                    touchedStanding += standing[1] > 0 ? 1 : 0;
                }
            }
        }
        assertTrue(runs > 100 && under > 50, "runs " + runs + ", under its lunge " + under);
        assertTrue(touchedOn < runs * 0.1, "kept on and touched " + touchedOn + " of " + runs);
        assertTrue(touchedStanding > under * 0.95, "stood and touched " + touchedStanding + " of " + under);
    }

    /**
     * {when it woke (NaN: never), 1 if touched, how far from its home they were as it struck}: a runner at 7 blocks a
     * second along +z, {@code off} to its side; the strike aimed as the server aims it, where they are as it begins;
     * standing still from then if {@code stand}.
     */
    private static double[] run(WaveHills h, double off, boolean stand) {
        double x = h.x(0) + off, z = h.z(0) - 20, vz = 7, dt = 0.05, struck = Double.NaN;
        double[] woke = none(), ax = new double[WaveHills.COUNT], az = new double[WaveHills.COUNT];
        boolean aimed = false;
        double age = 20; // risen
        for (int tick = 0; tick < 120; tick++, age += dt) {
            WaveHills.Frame f = h.frame(age, woke, ax, az);
            // Hill 0 alone: the others may stand where the run goes.
            if (f.at(0, x, z) >= WaveHills.CATCH) {
                return new double[]{woke[0], 1, struck};
            }
            if (Double.isNaN(woke[0]) && Math.hypot(x - h.x(0), z - h.z(0)) <= h.wakeReach(0)) {
                woke[0] = age;
                ax[0] = h.x(0);
                az[0] = h.z(0);
            } else if (!aimed && !Double.isNaN(woke[0]) && age - woke[0] >= WaveHills.SHUDDER - 1e-9) {
                aimed = true;
                struck = Math.hypot(x - h.x(0), z - h.z(0));
                double[] aim = h.aim(0, x, z);
                ax[0] = aim[0];
                az[0] = aim[1];
                vz = stand ? 0 : vz;
            }
            z += vz * dt;
        }
        return new double[]{woke[0], 0, struck};
    }

    /**
     * The stain of a hill's reach ({@link HillReach}, from its {@link WaveHills#strikeReach}) tells where its strike can
     * land: struck at the farthest it goes in any of 16 ways, at its landing and breathing landed after, and asleep and
     * shuddering before, its ground never catches past that reach (the stain's edge lies past it, never inside); and
     * struck that way it catches out to within a block of it along that way (the stain is no more than a block
     * generous anywhere). Five scenes, all six hills of each.
     */
    @Test
    void theStainOfItsReachIsWhereItsStrikeCanLand() {
        double[] none = none();
        for (long seed = 1; seed <= 5; seed++) {
            WaveHills h = hills(seed);
            for (int i = 0; i < WaveHills.COUNT; i++) {
                double reach = h.strikeReach(i);
                assertTrue(reach > WaveHills.LUNGE + WaveHills.BITE * 0.9 && reach < WaveHills.LUNGE + 2 * WaveHills.BITE,
                        "reach " + reach + " of " + i + " on " + seed);
                // Asleep and shuddering (reared up at its highest): within its body's own reach, well inside.
                double[] woke = none.clone();
                woke[i] = 20;
                double far = farthest(h, i, h.frame(19, none, none, none), h.x(i), h.z(i), h.x(i), h.z(i));
                far = Math.max(far, farthest(h, i, h.frame(20.85, woke, none, none), h.x(i), h.z(i), h.x(i), h.z(i)));
                assertTrue(far < reach, "asleep or shuddering " + far + " of " + i + ", its reach " + reach);
                for (int k = 0; k < 16; k++) {
                    double way = 2 * Math.PI * k / 16, wx = Math.cos(way), wz = Math.sin(way);
                    double[] aim = h.aim(i, h.x(i) + 30 * wx, h.z(i) + 30 * wz);
                    assertEquals(WaveHills.LUNGE, Math.hypot(aim[0] - h.x(i), aim[1] - h.z(i)), 1e-9);
                    double[] ax = new double[WaveHills.COUNT], az = new double[WaveHills.COUNT];
                    ax[i] = aim[0];
                    az[i] = aim[1];
                    double along = 0;
                    for (double t = 20.9; t < 24; t += t < 21.3 ? 0.05 : 0.37) {
                        WaveHills.Frame f = h.frame(t, woke, ax, az);
                        double mx = f.x(i), mz = f.z(i);
                        far = farthest(h, i, f, mx, mz, h.x(i), h.z(i));
                        assertTrue(far <= reach + 1e-6, "struck " + k + " caught " + far + " past its reach " + reach
                                + " at " + t + " (hill " + i + ", seed " + seed + ")");
                        // Along its way: the farthest it catches on the line out through where it lands.
                        for (double r = reach + 0.5; r > WaveHills.LUNGE; r -= 0.05) {
                            if (f.at(i, h.x(i) + r * wx, h.z(i) + r * wz) >= WaveHills.CATCH) {
                                along = Math.max(along, r);
                                break;
                            }
                        }
                    }
                    assertTrue(along >= reach - 1, "struck " + k + " reaches only " + along + " of " + reach
                            + " (hill " + i + ", seed " + seed + ")");
                }
            }
        }
    }

    /** How far from (hx, hz) hill {@code i}'s ground catches anywhere within 4.5 blocks of (cx, cz) in frame {@code f}. */
    private static double farthest(WaveHills h, int i, WaveHills.Frame f, double cx, double cz, double hx, double hz) {
        double far = 0;
        for (double x = -7; x <= 7; x += 0.15) {
            for (double z = -7; z <= 7; z += 0.15) {
                if (f.at(i, cx + x, cz + z) >= WaveHills.CATCH) {
                    far = Math.max(far, Math.hypot(cx + x - hx, cz + z - hz));
                }
            }
        }
        return far;
    }

    /** The renderer leaves out whatever the field rules out: none of a hill may be lifted there. */
    @Test
    void mayRaiseNeverRulesOutAHill() {
        WaveHills h = hills(5);
        double[] woke = none(), ax = new double[WaveHills.COUNT], az = new double[WaveHills.COUNT];
        woke[1] = 9;
        double[] aim = h.aim(1, h.x(1) - 9, h.z(1) + 3);
        ax[1] = aim[0];
        az[1] = aim[1];
        java.util.SplittableRandom random = new java.util.SplittableRandom(3);
        int ruledOut = 0;
        for (double t = 3; t < 12; t += 0.37) {
            WaveHills.Frame f = h.frame(t, woke, ax, az);
            for (int k = 0; k < 600; k++) {
                double minX = random.nextInt(-60, 60) + 0.5, minZ = random.nextInt(0, 110) + 0.5;
                if (f.mayRaise(minX, minZ, minX + 5, minZ + 5)) {
                    continue;
                }
                ruledOut++;
                for (double x = minX; x <= minX + 5; x += 0.5) {
                    for (double z = minZ; z <= minZ + 5; z += 0.5) {
                        assertTrue(f.at(x, z) < BumpShape.RENDER_THRESHOLD, "lifted at " + x + "," + z + " at " + t);
                    }
                }
            }
        }
        assertTrue(ruledOut > 1000, "ruled out " + ruledOut);
    }

    /** The front swallows a hill as its line comes over it, and lifts the hills' ground with its own. */
    @Test
    void theWaveSwallowsThemOnItsWay() {
        WaveHills h = hills(3);
        double[] none = none();
        Vec3 at = new Vec3(0, 64, 60);
        // The wave from 200 behind the start, along +z, its line just short of hill 0, then well past it.
        FrontField before = new FrontField(0, -200, 0, 1, 200 + h.z(0) - 60, 3, 30, 0, HOLE_Z, false, at, at, 200,
                false, h.frame(30, none, none, none));
        assertEquals(1, before.hills().cover(0), 1e-9);
        assertTrue(before.at(h.x(0), 64, h.z(0)) >= WaveHills.HIGH_MIN * 0.9);
        FrontField after = new FrontField(0, -200, 0, 1, 200 + h.z(0) + 15, 3, 30, 0, HOLE_Z, false, at, at, 200,
                false, h.frame(30, none, none, none));
        assertEquals(0, after.hills().cover(0), 1e-9);
    }
}
