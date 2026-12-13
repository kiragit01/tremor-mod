package tremor.core.depth;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import tremor.core.chase.ChasePace;

/**
 * The proof on paper, before the game: a simulated player swims each seed's route from shelter to shelter (under the
 * throat, up into the pocket, breathing what the next leg needs, down and on) while a {@link DepthHunt} hunts them by
 * the server's rules. A flawless player must reach the wall on every difficulty; a slow one (60% of the pace, breathing
 * twice as long) must be caught on hard, and one swimming without the sprint (vanilla's plain swim, half the pace) on
 * every difficulty. Prints the table the game's runs are checked against.
 */
class DepthHuntProofTest {
    private static final double DT = 0.05, VIS = 48;

    /** One run: {reached (1) or not, shelter last breathed in, least behind, mean behind, seconds}. */
    static double[] run(long seed, ChasePace.Tuning tuning, double share, double breatheTimes) {
        return run(seed, tuning, share, breatheTimes, false);
    }

    /** {@code breathless}: air never runs out, to see what the creature alone does to a slow player. */
    static double[] run(long seed, ChasePace.Tuning tuning, double share, double breatheTimes, boolean breathless) {
        int difficulty = tuning == ChasePace.EASY ? 1 : tuning == ChasePace.NORMAL ? 2 : 3;
        DepthRoute r = DepthRoute.of(seed, 0.5, 110, 0.5, Math.toRadians(30), DepthRoute.firstLeg(difficulty, VIS - 14),
                difficulty);
        int n = DepthRoute.SHELTERS;
        double[][] way = new double[2 * n + 2][];
        for (int i = 1; i <= n; i++) {
            double ox = Math.floor(r.x(i)), oy = Math.floor(r.y(i)), oz = Math.floor(r.z(i));
            way[2 * i - 2] = new double[]{ox + 1, oy - 6, oz + 1};
            way[2 * i - 1] = new double[]{ox + 1, oy + 1, oz + 1};
        }
        int h = r.hole();
        way[2 * n] = new double[]{r.x(h), r.y(h), r.z(h)};
        way[2 * n + 1] = way[2 * n];
        double[] p = {r.x(0), r.y(0), r.z(0)};
        double speed = share * DepthRoute.SWIM, air = 300;
        DepthHunt hunt = null;
        int madeFor = -1;
        double due = 0;
        boolean[] eaten = new boolean[n + 1];
        double least = Double.MAX_VALUE, sum = 0, t = 0, breathing = -1, drown = 0;
        leastAir = 15;
        int swum = 0, target = 0, last = 0;
        while (t < 600) {
            t += DT;
            int shelter = target % 2 == 1 && breathing >= 0 ? (target + 1) / 2 : 0;
            double[] v = {0, 0, 0};
            if (shelter > 0) {
                air = Math.min(300, air + 4 * 20 * DT);
                breathing += DT;
                double next = dist(way[target], way[target + 1]) + dist(way[target + 1], way[Math.min(target + 2, way.length - 1)]);
                double need = Math.min(300, next / speed * 20 + 50);
                if (air >= need && breathing >= breatheTimes * Math.max(0, need - breathAt) / 80) {
                    breathing = -1;
                    target++;
                }
            } else {
                air -= breathless ? 0 : 20 * DT;
                if (air < 0) {
                    drown += DT;
                    if (drown > 10) {
                        return new double[]{0, last, least, sum / Math.max(1, swum), t, 1, leastAir};
                    }
                }
                double[] to = way[target];
                double d = dist(p, to);
                if (d < speed * DT) {
                    p = to.clone();
                    if (target == 2 * n) {
                        return new double[]{1, last, least, sum / Math.max(1, swum), t, 0, leastAir};
                    }
                    if (target % 2 == 1) {
                        leastAir = Math.min(leastAir, air / 20);
                        breathing = 0;
                        breathAt = air;
                        last = (target + 1) / 2;
                        if (hunt == null) {
                            double bx = r.x(1) - r.x(2), bz = r.z(1) - r.z(2);
                            hunt = DepthHunt.behind(p[0], p[1], p[2], bx, bz, VIS, 0);
                        }
                    } else {
                        target++;
                    }
                } else {
                    for (int k = 0; k < 3; k++) {
                        v[k] = (to[k] - p[k]) / d * speed;
                        p[k] += v[k] * DT;
                    }
                }
            }
            if (hunt == null) {
                continue;
            }
            int zone = 0;
            for (int i = 1; i <= n; i++) {
                if (DepthHunt.underShelter(p[0], p[1], p[2], Math.floor(r.x(i)) + 1, Math.floor(r.y(i)) + 1, Math.floor(r.z(i)) + 1)) {
                    zone = i;
                }
            }
            // The shelter they make for, and the time it gives them, fixed as they set out for it.
            int making = target < 2 * n ? target / 2 + 1 : 0;
            if (making != madeFor) {
                // None once it has eaten the one they were at or making for: it comes on.
                due = making > 0 && !(madeFor > 0 && eaten[madeFor]) ? t + DepthHunt.due(tuning, p[0], p[1], p[2],
                        Math.floor(r.x(making)) + 1, Math.floor(r.y(making)) + 1, Math.floor(r.z(making)) + 1) : t;
                madeFor = making;
            }
            boolean lurking = making > 0 && zone == making && due > t;
            double[] ahead = making > 0 && !eaten[making] ? DepthHunt.ahead(Math.floor(r.x(making)) + 1, Math.floor(r.y(making)) + 1,
                    Math.floor(r.z(making)) + 1, r.x(making + 1) - r.x(making), r.z(making + 1) - r.z(making), due - t,
                    zone == making) : null;
            hunt.step(DT, tuning, DepthRoute.SWIM, p[0], p[1], p[2], ahead);
            for (int i = 1; i <= n; i++) {
                double ox = Math.floor(r.x(i)) + 1, oy = Math.floor(r.y(i)) + 1, oz = Math.floor(r.z(i)) + 1;
                eaten[i] |= hunt.touches(ox, oy, oz, 1.5);
            }
            double behind = hunt.behind(p[0], p[1], p[2]);
            if (shelter == 0) {
                least = Math.min(least, behind);
                sum += behind;
                swum++;
            }
            if (hunt.pose().catches(p[0], p[1], p[2])) {
                return new double[]{0, last, least, sum / Math.max(1, swum), t, 0, leastAir};
            }
        }
        return new double[]{0, last, least, sum / Math.max(1, swum), t, 2, leastAir};
    }

    private static double breathAt, leastAir;

    private static double dist(double[] a, double[] b) {
        return Math.sqrt(Math.pow(a[0] - b[0], 2) + Math.pow(a[1] - b[1], 2) + Math.pow(a[2] - b[2], 2));
    }

    @Test
    void aFlawlessPlayerReachesTheWallAndASlowOneIsCaughtOnHard() {
        String[] names = {"easy", "normal", "hard"};
        ChasePace.Tuning[] tunings = {ChasePace.EASY, ChasePace.NORMAL, ChasePace.HARD};
        int slowCaughtHard = 0;
        for (int d = 0; d < 3; d++) {
            for (int kind = 0; kind < 4; kind++) {
                int reached = 0;
                StringBuilder row = new StringBuilder();
                for (long seed = 1; seed <= 10; seed++) {
                    double[] o = kind == 0 ? run(seed, tunings[d], 1, 1) : kind == 3 ? run(seed, tunings[d], 0.5, 1)
                            : run(seed, tunings[d], 0.6, 2, kind == 2);
                    reached += (int) o[0];
                    row.append(String.format(java.util.Locale.ROOT, " %s%.0f(%.1f/%.1f,%.0fs,air %.1f)",
                            o[0] > 0 ? "W" : o[5] == 1 ? "D" : "C", o[1], o[2], o[3], o[4], o[6]));
                    if (kind == 1 && d == 2 && o[0] == 0) {
                        slowCaughtHard++;
                    }
                }
                System.out.println("proof " + names[d] + " " + (kind == 0 ? "flawless" : kind == 1 ? "slow" : kind == 2
                        ? "slow, air unlimited" : "without the sprint") + ": " + reached + "/10 reached;" + row);
                if (kind == 0) {
                    assertTrue(reached == 10, names[d] + " flawless reached " + reached);
                }
                if (kind == 3) {
                    assertTrue(reached == 0, names[d] + " without the sprint reached " + reached);
                }
            }
        }
        assertTrue(slowCaughtHard == 10, "slow caught on hard " + slowCaughtHard);
    }
}
