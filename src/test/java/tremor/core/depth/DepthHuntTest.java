package tremor.core.depth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import tremor.core.chase.ChasePace;

class DepthHuntTest {
    private static final double PACE = DepthRoute.SWIM, DT = 0.05;
    private static final ChasePace.Tuning[] ALL = {ChasePace.EASY, ChasePace.NORMAL, ChasePace.HARD};

    @Test
    void aSprintSwimmerIsKeptWithinABreathsSwimButNotCaughtAndOneWhoStopsIsCaught() {
        // The owner, 2026-12-18: it fell some 50 blocks behind a sprint-swimmer and was no fear; it is held within a
        // breath's sprint-swim of them, at its own pace there, closing in faster only beyond it.
        for (ChasePace.Tuning t : ALL) {
            DepthHunt h = DepthHunt.behind(0, 100, 0, 0, 1, 48, 0);
            double pz = 0, leash = DepthHunt.breath(t) * PACE;
            for (int n = 0; n < 20 * 90; n++) {
                pz -= PACE * DT;
                h.step(DT, t, PACE, 0, 100, pz, null);
                double behind = h.behind(0, 100, pz);
                assertFalse(h.pose().catches(0, 100, pz), "a sprint-swimmer is not caught");
                if (n > 20 * 60) {
                    assertTrue(behind > leash - 1 && behind < leash + DepthHunt.LEASH_RAMP, "held near the leash: " + behind);
                }
                if (n > 20 * 5 && behind < leash - 0.5) {
                    assertEquals(DepthHunt.pace(t) * PACE, h.speed(), 0.2, "its own pace within the leash");
                }
            }
            int n = 0;
            while (!h.pose().catches(0, 100, pz) && n < 20 * 120) {
                h.step(DT, t, PACE, 0, 100, pz, null);
                n++;
            }
            assertTrue(n < 20 * 120, "one who stops is caught");
        }
    }

    @Test
    void itNeverStopsButSlowsEarlySoTheBreathRunsOutAsItComesToTheMouthThenTakesOneWhoStays() {
        // The player breathes in a pocket at (0, 107, 0), its throat's foot seven blocks under it, the way on toward -x,
        // with the breath's 4.5 seconds before it; it comes from twelve blocks back along +x.
        DepthHunt h = new DepthHunt(12, 100, 0, new double[]{-1, 0, 0});
        double breath = DepthHunt.breath(ChasePace.NORMAL), t = 0, slowest = 99;
        while (t < breath - 0.05) {
            h.step(DT, ChasePace.NORMAL, PACE, 0, 107, 0, DepthHunt.ahead(0, 107, 0, breath - t));
            t += DT;
            if (t > 1) {
                slowest = Math.min(slowest, h.speed());
            }
            assertFalse(h.touches(0, 107, 0, 1.5), "not before the breath runs out");
        }
        assertTrue(slowest >= DepthHunt.LEAST * DepthHunt.pace(ChasePace.NORMAL) * PACE - 1e-6, "always swimming: " + slowest);
        assertEquals(DepthHunt.STOP, h.toShelter(0, 107, 0), 1.0, "at the mouth as the breath runs out");
        int n = 0;
        while (!h.touches(0, 107, 0, 1.5) && n < 20 * 10) {
            h.step(DT, ChasePace.NORMAL, PACE, 0, 107, 0, DepthHunt.ahead(0, 107, 0, 0));
            n++;
        }
        assertTrue(n < 20 * 2, "then takes it at once: " + n);
    }

    @Test
    void whileTheyBreatheItComesAtThePocketMawFirst() {
        // It comes up some thirty-five degrees off the pocket they breathe in: it swings, heavily, to bring them to the
        // middle of its maw, so its maw and not its flank comes to the pocket (the owner, 2026-12-18: «там где был
        // воздушный карман она вот боком ломала всё»).
        double[] f = {-Math.cos(Math.toRadians(60)), 0, Math.sin(Math.toRadians(60))};
        DepthHunt h = new DepthHunt(60, 100, -30, f);
        for (int n = 0; n < 20 * 40; n++) {
            h.step(DT, ChasePace.NORMAL, PACE, 0, 107, 0, DepthHunt.ahead(0, 107, 0, 40.05 - n * DT));
            assertFalse(h.touches(0, 107, 0, 1.5), "never takes the shelter while the breath lasts");
        }
        double[] b = h.pose().body(0, 107, 0);
        assertTrue(Math.hypot(b[1], b[2]) < 6, "the pocket near the middle of its maw: " + Math.hypot(b[1], b[2]));
    }

    @Test
    void aSwimmerALittlePastItsTeethCanStillSwimOut() {
        // A swimmer still in its way until it has them seven blocks past its teeth, then sprint-swimming straight on: it
        // never catches them; one who stays is caught within the second.
        for (boolean stays : new boolean[]{false, true}) {
            DepthHunt h = new DepthHunt(30, 100, 0, new double[]{-1, 0, 0});
            double teeth = DepthChase.front(DepthChase.MAW_RIM), px = 0;
            int n = 0;
            while (h.pose().body(px, 100, 0)[0] < teeth + 7 && n < 20 * 60) {
                h.step(DT, ChasePace.HARD, PACE, px, 100, 0, null);
                assertFalse(h.pose().catches(px, 100, 0), "not before its teeth");
                n++;
            }
            boolean caught = false;
            for (int k = 0; k < 20 * 10 && !caught; k++) {
                px -= stays ? 0 : PACE * DT;
                h.step(DT, ChasePace.HARD, PACE, px, 100, 0, null);
                caught = h.pose().catches(px, 100, 0);
            }
            assertEquals(stays, caught, stays ? "one who stays is caught" : "one who swims out gets away");
        }
    }

    @Test
    void aStepAsideIsFollowedWithWeight() {
        // Far off, facing the player, who steps aside some seven degrees (25 blocks off its axis).
        DepthHunt h = new DepthHunt(200, 100, 0, new double[]{-1, 0, 0});
        double[] before = h.heading();
        for (int n = 0; n < 10; n++) {
            h.step(DT, ChasePace.NORMAL, PACE, 0, 100, 25, null);
        }
        double[] now = h.heading();
        double turned = Math.acos(Math.min(1, before[0] * now[0] + before[1] * now[1] + before[2] * now[2]));
        assertTrue(turned < DepthHunt.TURN * 0.5 / 3, "slow to start: " + Math.toDegrees(turned));
        for (int n = 0; n < 20 * 12; n++) {
            h.step(DT, ChasePace.NORMAL, PACE, 0, 100, 25, null);
        }
        double[] b = h.pose().body(0, 100, 25);
        assertTrue(Math.hypot(b[1], b[2]) < 5, "then brings them near the middle of its maw: " + Math.hypot(b[1], b[2]));
    }

    @Test
    void itGivesThreeQuartersOfTheGraceToBreatheButNeverLessThanABreath() {
        assertEquals(4.5, DepthHunt.breath(ChasePace.NORMAL), 1e-9);
        assertEquals(6, DepthHunt.breath(ChasePace.EASY), 1e-9);
        assertEquals(4, DepthHunt.breath(ChasePace.HARD), 1e-9);
        // Set out for a shelter forty blocks off along level water (its throat's foot right before them): a sprint there,
        // up its throat, and the breath.
        assertEquals(47 / DepthRoute.SWIM + 4.5, DepthHunt.due(ChasePace.NORMAL, 40, 100, 0, 0, 107, 0), 1e-9);
    }

    @Test
    void dodgesNearTheMiddleOfItsMawBarelyMoveIt() {
        // The owner, 2026-12-18: «простые там движения игрока вниз вверх не должны приводить к тому что тварь за игроком
        // легко так дергается». Sixteen blocks behind a player fleeing at full pace who dodges five blocks left and right
        // and bobs three up and down: its axis tilts by less than a degree and its head rises or sinks a fraction of a block.
        DepthHunt h = new DepthHunt(16, 100, 0, new double[]{-1, 0, 0});
        double[] before = h.heading();
        double px = 0;
        for (int n = 0; n < 20 * 8; n++) {
            double t = n * DT, side = 5 * Math.sin(Math.PI * t), up = 3 * Math.sin(2 * Math.PI * t + 1);
            px -= PACE * DT;
            h.step(DT, ChasePace.NORMAL, PACE, px, 100 + up, side, null);
            assertEquals(100, h.y(), 0.5, "barely rises or sinks after them");
            assertTrue(h.behind(px, 100 + up, side) > 0, "never caught");
            double[] now = h.heading();
            double cos = before[0] * now[0] + before[1] * now[1] + before[2] * now[2];
            assertTrue(Math.acos(Math.min(1, cos)) < Math.toRadians(1), "its axis barely tilts");
        }
    }

    @Test
    void oneWellOffTheMiddleOfItsMawBringsItRoundHeavily() {
        // A player twelve blocks under its axis, sixteen before it, keeping ahead of it: it turns down toward them, never
        // faster than its rate, and shifts down toward them, so they are nearer its middle.
        DepthHunt h = new DepthHunt(16, 100, 0, new double[]{-1, 0, 0});
        double[] before = h.heading();
        double px = 0;
        for (int n = 0; n < 20 * 6; n++) {
            px -= DepthHunt.pace(ChasePace.NORMAL) * PACE * DT;
            h.step(DT, ChasePace.NORMAL, PACE, px, 88, 0, null);
            double[] now = h.heading();
            double cos = before[0] * now[0] + before[1] * now[1] + before[2] * now[2];
            assertTrue(Math.acos(Math.min(1, cos)) <= DepthHunt.TURN * DT + 1e-9, "heavily");
            before = now;
        }
        assertTrue(h.heading()[1] < -0.02, "turns down toward them: " + h.heading()[1]);
        double[] b = h.pose().body(px, 88, 0);
        assertTrue(Math.hypot(b[1], b[2]) < 8, "nearer its middle: " + Math.hypot(b[1], b[2]));
    }

    @Test
    void outsideItsMawsReachItTurnsHeavily() {
        // Far off, the player well out to its side: it turns after them, slowly, no faster than its rate.
        DepthHunt h = new DepthHunt(0, 100, 0, new double[]{1, 0, 0});
        double[] before = h.heading();
        for (int n = 0; n < 20 * 3; n++) {
            h.step(DT, ChasePace.NORMAL, PACE, 60, 100, 60, null);
        }
        double[] now = h.heading();
        double turned = Math.acos(Math.min(1, before[0] * now[0] + before[1] * now[1] + before[2] * now[2]));
        assertTrue(turned > Math.toRadians(1) && turned <= DepthHunt.TURN * 3 + 1e-9, "turns, heavily: " + Math.toDegrees(turned));
    }

    @Test
    void itNeverTurnsFasterThanItsRate() {
        DepthHunt h = new DepthHunt(0, 100, 0, new double[]{1, 0, 0});
        double[] before = h.heading();
        for (int n = 0; n < 200; n++) {
            h.step(DT, ChasePace.HARD, PACE, -50, 100, 3, null);
            double[] now = h.heading();
            double cos = before[0] * now[0] + before[1] * now[1] + before[2] * now[2];
            assertTrue(Math.acos(Math.min(1, cos)) <= DepthHunt.TURN * DT + 1e-9);
            before = now;
        }
    }
}
