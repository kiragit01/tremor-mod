package tremor.core.lair;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** The bare hand at a nest's heart ({@link NestHand}): when it tears it out, when it is caught, every way of letting go. */
class NestHandTest {
    /** What the hand of one who holds on does in the end, begun at breath {@code from} of a calm nest, and after how long. */
    private static int[] held(double from) {
        for (int t = 1; t < 200; t++) {
            int does = NestHand.next(t, (from + t / (double) NestBreath.BREATH) % 1, false, true);
            if (does != NestHand.PULLS) {
                return new int[]{does, t};
            }
        }
        throw new AssertionError("it never ends");
    }

    @Test
    void heldOnThroughAnOutBreathItTearsTheHeartOut() {
        assertEquals(NestHand.TORN, held(0.5)[0]);
        assertEquals(NestHand.TORN, held(0.6)[0]);
        assertEquals(NestHand.TEARS, held(0.6)[1]);
    }

    @Test
    void begunTooLateInTheOutBreathItIsCaughtAsTheBreathTurns() {
        int[] late = held(0.9);
        assertEquals(NestHand.CAUGHT, late[0]);
        assertTrue(0.9 + late[1] / (double) NestBreath.BREATH >= 1, "not before the breath turns in");
        assertTrue(0.9 + late[1] / (double) NestBreath.BREATH < 1.02, "and at once as it does");
    }

    @Test
    void aboutASecondOfEachOutBreathIsSoonEnoughAndNoMore() {
        int soon = 0;
        for (int t = 0; t < NestBreath.BREATH / 2; t++) {
            soon += held(0.5 + t / (double) NestBreath.BREATH)[0] == NestHand.TORN ? 1 : 0;
        }
        assertTrue(soon >= 20 && soon <= 32, "ticks of an out-breath of 48 soon enough: " + soon);
    }

    @Test
    void aHeartKeptIsTakenAwayAfterItsLastBeatAndGoneAsTheEchoBegins() {
        assertEquals(0, NestHand.taken(NestHand.BEATS[NestHand.BEATS.length - 1] + 6));
        assertEquals(1, NestHand.taken(NestHand.GONE));
        assertTrue((NestHand.OFF | NestHand.KEPT | NestHand.FREED) <= Byte.MAX_VALUE, "told in one byte");
    }

    @Test
    void aNestAngeredWhileTheHandIsInCatchesIt() {
        assertEquals(NestHand.CAUGHT, NestHand.next(4, 0.7, true, true));
        assertEquals(NestHand.PULLS, NestHand.next(4, 0.7, false, true));
    }

    @Test
    void theKeyLetGoTheHandLeavesWhateverTheBreath() {
        assertEquals(NestHand.LEAVES, NestHand.next(4, 0.7, false, false));
        assertEquals(NestHand.LEAVES, NestHand.next(4, 0.01, true, false));
        assertEquals(NestHand.LEAVES, NestHand.next(NestHand.TEARS, 0.7, false, false));
    }

    @Test
    void aHandAMomentFromTearingItOutAsTheBreathTurnsStillDoes() {
        int near = NestHand.TEARS - NestHand.LATE;
        assertEquals(NestHand.PULLS, NestHand.next(near, 0.01, false, true));
        assertEquals(NestHand.CAUGHT, NestHand.next(near - 1, 0.01, false, true));
        assertEquals(NestHand.CAUGHT, NestHand.next(near, 0.01, true, true), "but not an angered nest's");
        assertEquals(NestHand.TORN, NestHand.next(NestHand.TEARS, 0.03, false, true));
    }

    @Test
    void theHeartGivesByJerksAndIsAllButOutAsItTears() {
        assertEquals(0, NestHand.drawn(NestHand.JERKS[0]), 1e-9);
        double before = 0;
        for (int at : NestHand.JERKS) {
            double still = NestHand.drawn(at), after = NestHand.drawn(at + 2);
            assertTrue(after - still > 0.2, "it gives at " + at);
            assertTrue(still >= before - 0.05, "and holds what it gave");
            before = still;
        }
        assertEquals(1, NestHand.drawn(NestHand.TEARS), 0.06);
        assertEquals(0, NestHand.jerk(NestHand.JERKS[0]), 1e-9);
        assertEquals(1, NestHand.jerk(NestHand.JERKS[1] + 1), 1e-9);
    }

    @Test
    void itsStrandsPartOneByOneTheLastAsItTearsOut() {
        for (int i = 1; i < NestHand.PARTS.length; i++) {
            assertTrue(NestHand.PARTS[i] > NestHand.PARTS[i - 1]);
        }
        assertTrue(NestHand.PARTS[NestHand.PARTS.length - 3] < NestHand.TEARS);
        assertTrue(NestHand.PARTS[NestHand.PARTS.length - 1] >= NestHand.TEARS);
    }

    @Test
    void caughtItIsSqueezedThreeTimesBeforeTheStrandComesAndHardestAsItHurts() {
        int n = 0;
        for (int t = 0; t < NestHand.HOLDS; t++) {
            n += NestHand.squeezes(t) ? 1 : 0;
            if (NestHand.squeezes(t)) {
                assertTrue(NestHand.squeeze(t) > 0.7 && NestHand.squeeze(t + 1) > 0.95, "tight at " + t);
                assertTrue(NestHand.squeeze(t + 12) < 0.3, "eased off after " + t);
            }
        }
        assertEquals(3, n);
        assertFalse(NestHand.squeezes(0));
    }

    @Test
    void thePetalsHoldingAHandTakeThreeStrokesOrOneOfShears() {
        assertEquals(3, NestDrag.blows(NestDrag.IRON, NestHand.LIFE), "of an iron sword");
        assertEquals(3, NestDrag.blows(NestHand.LIFE / NestHand.HAND, NestHand.LIFE), "of a bare hand");
        assertEquals(1, NestDrag.blows(NestHand.LIFE / NestHand.SHEARS, NestHand.LIFE), "of shears");
    }

    @Test
    void aBodyBentOverTheRimReachesTheHeartWithItsOwnArm() {
        for (int side = -1; side <= 1; side += 2) {
            for (double out = 0.77; out < NestHand.RIM - 0.08; out += 0.05) { // how far before its feet the hand is, blocks
                for (double up = 0.4; up < 0.75; up += 0.1) { // how high it is over the floor
                    double x = 0, y = 24 - up * 16 / 0.9375, z = -out * 16 / 0.9375;
                    NestLean.Bow bow = NestLean.bow(x, y, z, side, 1);
                    double[] s = bow.shoulder();
                    double reach = Math.sqrt(s[0] * s[0] + (s[1] - y) * (s[1] - y) + (s[2] - z) * (s[2] - z));
                    String at = side + " " + out + " " + up;
                    assertEquals(NestLean.ARM + bow.drawn(x, y, z), reach, 0.6, "the arm ends at the heart: " + at);
                    assertTrue(Math.toDegrees(bow.lean()) < 78, "it bends, it does not fold: " + at + " " + Math.toDegrees(bow.lean()));
                }
            }
        }
        NestLean.Bow upright = NestLean.bow(0, 18, -14, 1, 0);
        assertEquals(0, upright.neckY(), 1e-9);
        assertEquals(0, upright.neckZ(), 1e-9);
        assertEquals(2, upright.shoulder()[1], 1e-9);
    }
}
