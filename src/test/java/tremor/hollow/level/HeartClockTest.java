package tremor.hollow.level;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class HeartClockTest {
    private static final double EPS = 1e-9;

    @Test
    void aBrokenHeartGrantsTheWalkToTheNextAtTheLeastTheConfigsSeconds() {
        assertEquals(30.5, HeartClock.heartSeconds(20, 64, 58), EPS, "back 64 steps, out 58, at 4 blocks a second");
        assertEquals(20, HeartClock.heartSeconds(20, 30, 34), EPS, "short ways: the config's");
        assertEquals(20, HeartClock.heartSeconds(20, 0, 0), EPS, "a twin, none of the plan left");
    }

    @Test
    void asManyHeartsAsTremorsMergedFourAtMost() {
        assertEquals(1, HeartClock.hearts(1, true));
        assertEquals(2, HeartClock.hearts(2, true));
        assertEquals(3, HeartClock.hearts(3, true));
        assertEquals(4, HeartClock.hearts(4, true));
        // A huge one swallowing into the hollow (from a bog, an ambush, the wasteland in use): the most.
        assertEquals(4, HeartClock.hearts(9, true));
        assertEquals(1, HeartClock.hearts(0, true));
        // The switch off: always one.
        assertEquals(1, HeartClock.hearts(3, false));
    }

    @Test
    void hollowsOfThreeAndFourHeartsAreCopiedWiderTheOthersAsTheConfigSays() {
        assertEquals(32, HeartClock.radius(32, 1));
        assertEquals(32, HeartClock.radius(32, 2));
        assertEquals(HeartClock.MOST_HEARTS_RADIUS, HeartClock.radius(32, 3));
        assertEquals(HeartClock.MOST_HEARTS_RADIUS, HeartClock.radius(32, 4));
        // A copy set wider already stays as it is.
        assertEquals(48, HeartClock.radius(48, 4));
    }

    @Test
    void withoutHeartsBrokenTheClockIsTheOneOfOneHeart() {
        HeartClock clock = new HeartClock();
        assertEquals(1, clock.breath(0, 60), EPS);
        assertEquals(0.5, clock.breath(600, 60), EPS);
        assertEquals(0, clock.breath(1200, 60), EPS);
        assertEquals(0, clock.breath(5000, 60), EPS);
        // No limit: always all the time left.
        assertEquals(1, clock.breath(5000, 0), EPS);
    }

    @Test
    void withoutTimeAddedTheClosingGoesAtItsFullPace() {
        HeartClock clock = new HeartClock();
        for (int t = 1; t <= 100; t++) {
            clock.tick();
            assertEquals(1, clock.pace(t, 60), EPS);
        }
    }

    @Test
    void aBrokenHeartsTimeComesInOverASecondNeverJumping() {
        HeartClock clock = new HeartClock();
        long ticks = 800; // 40 s of 60 used: a third left
        double before = clock.breath(ticks, 60);
        assertEquals(1 / 3.0, before, EPS);
        clock.grant(40);
        assertTrue(clock.ramping());
        double last = before;
        for (int i = 0; i < HeartClock.RAMP_TICKS; i++) {
            ticks++;
            clock.tick();
            double now = clock.breath(ticks, 60);
            assertTrue(now > last, "the bar fills while the time comes in");
            // In steps of a twentieth of the gain (and the tick used): no jump.
            assertTrue(now - last < 0.04, "a jump of " + (now - last));
            last = now;
        }
        assertFalse(clock.ramping());
        assertEquals(40, clock.addedSeconds(), EPS);
        // 60 + 40 s in all, 41 s of it used: 59 s left, nearly all the 60 s given.
        assertEquals(59 / 60.0, clock.breath(ticks, 60), EPS);
        // Broken early, more is added than was used: the bar is full and over.
        HeartClock early = new HeartClock();
        early.grant(40);
        for (int i = 0; i < HeartClock.RAMP_TICKS; i++) {
            early.tick();
        }
        assertEquals(1 + 40 / 60.0 - 0.5, early.breath(600, 60), EPS);
        // The time runs out 40 s later than without the heart.
        assertTrue(clock.breath(1999, 60) > 0);
        assertEquals(0, clock.breath(2000, 60), EPS);
    }

    @Test
    void theClosingSlowsWithTheTimeAddedNeverGoesBackAndNeverFinishesEarly() {
        ClosingSchedule.Params params = new ClosingSchedule.Params(200, 25, 6, 0.08, 0.02, 3, 80, 160, 4, 30, 12);
        ClosingSchedule one = new ClosingSchedule(params);
        ClosingSchedule three = new ClosingSchedule(params);
        HeartClock clock = new HeartClock();
        double base = 60;
        // The same noise in both: steady walking.
        for (int t = 1; t <= 1200; t++) {
            one.noise(t % 10 == 0 ? 3 : 0);
            one.tick();
        }
        double last = three.radius();
        int t = 0;
        while (clock.breath(t, base) > 0) {
            t++;
            if (t == 400 || t == 900) {
                clock.grant(40); // two hearts broken, the third ends it
            }
            clock.tick();
            three.pace(clock.pace(t, base));
            three.noise(t % 10 == 0 ? 3 : 0);
            three.tick();
            assertTrue(three.radius() <= last + EPS, "the closing went back at tick " + t);
            last = three.radius();
        }
        assertEquals(2800, t);
        // By the end of its longer clock it has closed about as far as the one of one heart by the end of its own,
        // and no further.
        assertEquals(one.radius(), three.radius(), 0.1);
        assertTrue(three.closed() < 1, "closed before the time ran out");
    }
}
