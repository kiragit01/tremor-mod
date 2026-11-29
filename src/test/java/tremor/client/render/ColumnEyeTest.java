package tremor.client.render;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ColumnEyeTest {
    /** The axes as Column.eyeRoom takes them: x, y, z. */
    private static final int X = 0, Y = 1, Z = 2;
    /** A standing player's eyes over the floor block they stand on (its corner at 0, 0, 0). */
    private static final double EYE = 1 + 1.62;

    @Test
    void theFloorUnderTheEyesStopsShortOfThem() {
        double room = Column.eyeRoom(Y, 1, 0.5, EYE, 0.5, false);
        assertEquals(1.62 - Column.EYE_CLEAR, room, 1e-9);
        // The carry holds the player in its hill halfway (1.5 blocks): about as much may stand, the look kept.
        assertEquals(1.5, room, 0.1);
        // A plant riding on it keeps its top as far short.
        assertEquals(room - 1, Column.eyeRoom(Y, 1, 0.5, EYE, 0.5, true), 1e-9);
    }

    @Test
    void aBlockRoundAsLowFartherHigher() {
        double under = Column.eyeRoom(Y, 1, 0.5, EYE, 0.5, false);
        assertEquals(under, Column.eyeRoom(Y, 1, -0.5, EYE, 0.5, false), 1e-9); // the column beside
        assertEquals(under, Column.eyeRoom(Y, 1, -0.5, EYE, -0.5, false), 1e-9); // the one at the corner
        double two = Column.eyeRoom(Y, 1, -1.5, EYE, 0.5, false);
        assertEquals(under + Column.EYE_SLOPE * (1.5 - Column.EYE_FREE), two, 1e-9);
        assertTrue(Column.eyeRoom(Y, 1, -3.5, EYE, 0.5, false) > two);
    }

    @Test
    void everyWayAlike() {
        // A roof two and a half blocks over the floor (its block's corner 1.38 over the eyes), a wall half a block off.
        assertEquals(1.38 - Column.EYE_CLEAR, Column.eyeRoom(Y, -1, 0.5, -1.38, 0.5, false), 1e-9);
        assertEquals(0.5 - Column.EYE_CLEAR, Column.eyeRoom(X, -1, -0.5, 0.5, 0.5, false), 1e-9);
        assertEquals(0.5 - Column.EYE_CLEAR, Column.eyeRoom(Z, -1, 0.5, 0.5, -0.5, false), 1e-9);
        assertEquals(0.5 - Column.EYE_CLEAR, Column.eyeRoom(X, 1, 1.5, 0.5, 0.5, false), 1e-9);
        assertEquals(0.5 - Column.EYE_CLEAR, Column.eyeRoom(Z, 1, 0.5, 0.5, 1.5, false), 1e-9);
    }

    @Test
    void neverWhereItCannotComeBeforeTheEyes() {
        // A step whose top is over the eyes: its copies go up from above them.
        assertEquals(Double.POSITIVE_INFINITY, Column.eyeRoom(Y, 1, -0.5, 0.62, 0.5, false));
        // The floor's face just under the eyes: nothing rises at all.
        assertTrue(Column.eyeRoom(Y, 1, 0.5, 1.1, 0.5, false) < 0);
    }

    @Test
    void acrossIsZeroOverTheColumn() {
        assertEquals(0, Column.across(Y, 0.5, 9, 0.5), 1e-12);
        assertEquals(0, Column.across(Y, 0, -3, 1), 1e-12);
        assertEquals(0.5, Column.across(Y, 1.5, 0, 0.5), 1e-12);
        assertEquals(Math.sqrt(0.5), Column.across(Y, -0.5, 0, 1.5), 1e-12);
        assertEquals(2, Column.across(X, 7, 3, 0.5), 1e-12);
        assertEquals(1, Column.across(Z, 2, 0.5, -4), 1e-12);
    }
}
