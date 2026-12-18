package tremor.core.depth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import tremor.core.chase.ChasePace;

/**
 * How the hunt feels from the swimmer's place, measured on paper by the server's rules (the owner, 2026-12-06: «ну
 * типа ГРОМАДИНА а крутиться как будто юркая такая», «до сих пор ощущается как тварь иногда просто стоит и смотрит на
 * тебя»): a simulated player swims each seed's route as {@link DepthHuntProofTest}'s does, straight or weaving (each
 * leg swum in zigzags, forty degrees to either side and then up and down, a second and a fifth each way), while a
 * {@link DepthHunt} hunts them. While it is within sight of them (its front within the visibility) it counts how fast
 * its heading turns (degrees a second, every tick), and how much of that while they are within its maw's reach; and
 * every stretch in which it all but stops (under a block a second) with them in sight but for a shelter's wait (there
 * it comes to rest at the mouth by the rules), how long and where they were. Prints the tables; the asserts hold what
 * the hunt must keep to.
 */
class DepthHuntFeelTest {
    private static final double DT = 0.05, VIS = 48;
    /** Under this speed (blocks a second) it counts as standing. */
    private static final double STILL = 1.0;

    /** What one run gave. */
    static final class Feel {
        boolean reached;
        double turnSum, turnTicks, turnMost, reachTurnSum, reachTicks, offSum, offTicks, holdTurnSum, holdTicks, stillSlowest = 99;
        final java.util.List<Double> turns = new java.util.ArrayList<>();
        double stillTotal, stillLongest, stillStart = -1;
        int stills;
        String stillWhere = "", startWhere = "";
        double lurkTicks, lurkSpeed;
        double seconds;
    }

    static Feel run(long seed, ChasePace.Tuning tuning, boolean weave) {
        return run(seed, tuning, weave, 1, 1);
    }

    /** A swimmer at {@code share} of the sprint-swim who breathes {@code breatheTimes} as long as the next leg needs. */
    static Feel run(long seed, ChasePace.Tuning tuning, boolean weave, double share, double breatheTimes) {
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
        double speed = share * DepthRoute.SWIM, air = 300, breathing = -1, breathAt = 0, t = 0, weaveT = 0;
        DepthHunt hunt = null;
        int madeFor = -1;
        double due = 0;
        boolean[] eaten = new boolean[n + 1];
        int target = 0;
        Feel feel = new Feel();
        double[] before = null;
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
                air -= 20 * DT;
                if (air < -200) {
                    break; // drowned
                }
                double[] to = way[target];
                double d = dist(p, to);
                if (d < speed * DT) {
                    p = to.clone();
                    if (target == 2 * n) {
                        feel.reached = true;
                        break;
                    }
                    if (target % 2 == 1) {
                        breathing = 0;
                        breathAt = air;
                        if (hunt == null) {
                            hunt = DepthHunt.behind(p[0], p[1], p[2], r.x(1) - r.x(2), r.z(1) - r.z(2), VIS, 0);
                        }
                    } else {
                        target++;
                    }
                } else {
                    double[] dir = {(to[0] - p[0]) / d, (to[1] - p[1]) / d, (to[2] - p[2]) / d};
                    // Weaving on the open legs (not up a throat, nor the last few blocks to a mark).
                    if (weave && target % 2 == 0 && d > 6) {
                        weaveT += DT;
                        dir = weave(dir, weaveT);
                    }
                    for (int k = 0; k < 3; k++) {
                        v[k] = dir[k] * speed;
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
                    Math.floor(r.z(making)) + 1, due - t) : null;
            hunt.step(DT, tuning, DepthRoute.SWIM, p[0], p[1], p[2], ahead);
            for (int i = 1; i <= n; i++) {
                eaten[i] |= hunt.touches(Math.floor(r.x(i)) + 1, Math.floor(r.y(i)) + 1, Math.floor(r.z(i)) + 1, 1.5);
            }
            double[] f = hunt.heading();
            double behind = hunt.behind(p[0], p[1], p[2]);
            boolean seen = behind + DepthChase.CATCH < VIS;
            if (behind + DepthChase.CATCH < DepthChase.MAW_NEAR) {
                double[] o = hunt.pose().body(p[0], p[1], p[2]);
                feel.offSum += Math.hypot(o[1], o[2]);
                feel.offTicks++;
            }
            if (before != null && seen) {
                double turn = Math.toDegrees(Math.acos(Math.min(1, f[0] * before[0] + f[1] * before[1] + f[2] * before[2]))) / DT;
                feel.turnSum += turn;
                feel.turnTicks++;
                feel.turns.add(turn);
                feel.turnMost = Math.max(feel.turnMost, turn);
                double[] b = hunt.pose().body(p[0], p[1], p[2]);
                if (lurking) {
                    feel.holdTurnSum += turn;
                    feel.holdTicks++;
                } else if (Math.hypot(b[1], b[2]) < DepthChase.MAW_RIM && behind + DepthChase.CATCH < DepthChase.MAW_NEAR) {
                    feel.reachTurnSum += turn;
                    feel.reachTicks++;
                }
            }
            before = f;
            boolean still = seen && hunt.speed() < STILL;
            if (still) {
                feel.stillSlowest = Math.min(feel.stillSlowest, hunt.speed());
            }
            if (still && feel.stillStart < 0) {
                feel.stillStart = t;
                feel.stills++;
                feel.startWhere = (shelter > 0 ? "in shelter" : zone > 0 ? "at shelter" : "swimming") + (lurking ? ", lurking" : "");
            }
            if (!still && feel.stillStart >= 0) {
                double len = t - feel.stillStart;
                feel.stillTotal += len;
                if (len > feel.stillLongest) {
                    feel.stillLongest = len;
                    feel.stillWhere = feel.startWhere;
                }
                feel.stillStart = -1;
            }
            if (lurking && seen) {
                feel.lurkTicks++;
                feel.lurkSpeed += hunt.speed();
            }
            if (hunt.pose().catches(p[0], p[1], p[2])) {
                break;
            }
        }
        feel.seconds = t;
        return feel;
    }

    /** {@code dir} turned forty degrees to the left, the right, up or down by the weave's beat at {@code t}. */
    private static double[] weave(double[] dir, double t) {
        // Left, right, right, left (back to the line), then up, down, down, up: a second and a fifth each.
        int beat = (int) Math.floor(t / 1.2) % 8;
        double sign = beat == 0 || beat == 3 || beat == 4 || beat == 7 ? -1 : 1;
        boolean across = beat < 4;
        double[] side = {-dir[2], 0, dir[0]};
        double sl = Math.max(1e-9, Math.hypot(side[0], side[2]));
        side[0] /= sl;
        side[2] /= sl;
        double[] up = {side[1] * dir[2] - side[2] * dir[1], side[2] * dir[0] - side[0] * dir[2], side[0] * dir[1] - side[1] * dir[0]};
        double[] off = across ? side : up;
        double k = Math.tan(Math.toRadians(40)) * sign;
        double[] w = {dir[0] + off[0] * k, dir[1] + off[1] * k, dir[2] + off[2] * k};
        double l = Math.sqrt(w[0] * w[0] + w[1] * w[1] + w[2] * w[2]);
        return new double[]{w[0] / l, w[1] / l, w[2] / l};
    }

    private static double dist(double[] a, double[] b) {
        return Math.sqrt(Math.pow(a[0] - b[0], 2) + Math.pow(a[1] - b[1], 2) + Math.pow(a[2] - b[2], 2));
    }

    @Test
    void whoGetsOut() {
        // 200 seeds each: the flawless sprint-swimmer, the weaving one, the slow one (60% of the pace, breathing twice as
        // long) and one swimming without the sprint (vanilla's plain swim, half the pace, breathing what it needs).
        String[] names = {"calm", "normal", "hard"};
        ChasePace.Tuning[] tunings = {ChasePace.EASY, ChasePace.NORMAL, ChasePace.HARD};
        for (int d = 0; d < 3; d++) {
            int flawless = 0, weaving = 0, slow = 0, plain = 0;
            for (long seed = 1; seed <= 200; seed++) {
                flawless += run(seed, tunings[d], false, 1, 1).reached ? 1 : 0;
                weaving += run(seed, tunings[d], true, 1, 1).reached ? 1 : 0;
                slow += run(seed, tunings[d], false, 0.6, 2).reached ? 1 : 0;
                plain += run(seed, tunings[d], false, 0.5, 1).reached ? 1 : 0;
            }
            System.out.println(String.format(java.util.Locale.ROOT, "out %s: flawless %d, weaving %d, slow %d,"
                    + " without the sprint %d (of 200)", names[d], flawless, weaving, slow, plain));
            assertEquals(200, flawless, names[d] + ": every flawless sprint-swimmer gets out");
            assertEquals(0, plain, names[d] + ": nobody swimming without the sprint does");
        }
    }

    @Test
    void theTablesOfHowItTurnsAndWhereItStands() {
        String[] names = {"normal", "hard"};
        ChasePace.Tuning[] tunings = {ChasePace.NORMAL, ChasePace.HARD};
        for (int d = 0; d < 2; d++) {
            for (boolean weave : new boolean[]{false, true}) {
                int reached = 0, runs = 200, stills = 0;
                double turnSum = 0, turnTicks = 0, reachSum = 0, reachTicks = 0, offSum = 0, offTicks = 0, most = 0, stillTotal = 0, longest = 0,
                        seconds = 0, lurkTicks = 0, lurkSpeed = 0, holdSum = 0, holdTicks = 0, slowest = 99;
                java.util.List<Double> all = new java.util.ArrayList<>();
                java.util.Map<String, Integer> where = new java.util.TreeMap<>();
                for (long seed = 1; seed <= runs; seed++) {
                    Feel f = run(seed, tunings[d], weave);
                    reached += f.reached ? 1 : 0;
                    turnSum += f.turnSum;
                    turnTicks += f.turnTicks;
                    reachSum += f.reachTurnSum;
                    reachTicks += f.reachTicks;
                    offSum += f.offSum;
                    offTicks += f.offTicks;
                    most = Math.max(most, f.turnMost);
                    all.addAll(f.turns);
                    stills += f.stills;
                    stillTotal += f.stillTotal;
                    longest = Math.max(longest, f.stillLongest);
                    seconds += f.seconds;
                    lurkTicks += f.lurkTicks;
                    holdSum += f.holdTurnSum;
                    holdTicks += f.holdTicks;
                    slowest = Math.min(slowest, f.stillSlowest);
                    lurkSpeed += f.lurkSpeed;
                    if (f.stillLongest > 0) {
                        where.merge(f.stillWhere, 1, Integer::sum);
                    }
                }
                java.util.Collections.sort(all);
                // Every flawless swimmer gets out.
                if (!weave) {
                    assertEquals(runs, reached, names[d] + " flawless reached " + reached);
                }
                // Near the middle of its maw it turns but softly after them: a third of its rate on average.
                assertTrue(reachSum / Math.max(1, reachTicks) < Math.toDegrees(DepthHunt.TURN) / 3,
                        "turning within the maw's reach " + reachSum / Math.max(1, reachTicks));
                // It holds a straight swimmer near the middle of its maw (the owner, 2026-12-18: «держать его примерно в
                // центре своей пасти»): within half its rim on average while it is near (6 blocks on paper).
                if (!weave) {
                    assertTrue(offSum / Math.max(1, offTicks) < DepthChase.MAW_RIM / 2, "off its middle " + offSum / Math.max(1, offTicks));
                }
                assertTrue(most <= Math.toDegrees(DepthHunt.TURN) + 1e-3, "never faster than its rate: " + most);
                // It never stops: never under a block a second while it can be seen.
                assertEquals(0, stills, names[d] + ": it stood " + stills + " times, the longest " + longest + " s");
                double p95 = all.isEmpty() ? 0 : all.get((int) (all.size() * 0.95));
                System.out.println(String.format(java.util.Locale.ROOT,
                        "feel %s %s: %d/%d reached; turning in sight %.2f deg/s mean, %.2f p95, %.2f most;"
                                + " chasing within the maw's reach %.2f deg/s mean (%.0f%% of the time in sight), waiting at a shelter"
                                + " %.2f; standing (< %.0f b/s in sight) %.1f times a run, %.1f s a run, longest %.1f s, slowest"
                                + " %.2f b/s, the longest of each run began %s; waiting at a shelter %.1f s a run at %.2f b/s on average;"
                                + " %.0f s a run; off the middle of its maw while near %.1f blocks on average",
                        names[d], weave ? "weaving" : "straight", reached, runs, turnSum / Math.max(1, turnTicks), p95, most,
                        reachSum / Math.max(1, reachTicks), 100 * reachTicks / Math.max(1, turnTicks),
                        holdSum / Math.max(1, holdTicks), STILL, stills / (double) runs, stillTotal / runs, longest,
                        slowest > 98 ? 0 : slowest, where, lurkTicks * DT / runs,
                        lurkSpeed / Math.max(1, lurkTicks), seconds / runs, offSum / Math.max(1, offTicks)));
            }
        }
    }
}
