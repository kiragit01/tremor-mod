package tremor.hollow;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;

import org.junit.jupiter.api.Test;

class StandSpotsTest {

    @Test
    void thePlaceItselfComesFirstThenStraightUp() {
        List<StandSpots.Offset> offsets = StandSpots.offsets();
        assertEquals(new StandSpots.Offset(0, 0, 0), offsets.get(0));
        assertEquals(new StandSpots.Offset(0, 1, 0), offsets.get(1));
        // A block down costs as much as two up; up comes first among equals.
        assertEquals(new StandSpots.Offset(0, 2, 0), offsets.get(2));
        assertEquals(new StandSpots.Offset(0, -1, 0), offsets.get(3));
        assertEquals(new StandSpots.Offset(0, 3, 0), offsets.get(4));
    }

    @Test
    void theNearOnesComeFirstAsWhenTheyWereAll() {
        // Over a crater the search goes out past its rim; a place built over still finds the same spot beside it.
        List<StandSpots.Offset> offsets = StandSpots.offsets();
        int near = 5 * 5 * (StandSpots.DOWN + StandSpots.UP + 1);
        for (int i = 0; i < offsets.size(); i++) {
            StandSpots.Offset offset = offsets.get(i);
            assertEquals(i < near, Math.max(Math.abs(offset.dx()), Math.abs(offset.dz())) <= 2, "at " + i);
        }
        assertTrue(StandSpots.RADIUS >= 15, "past the rim of a crater of the default radius from its middle");
    }

    @Test
    void everyOffsetOnceNearestFirst() {
        List<StandSpots.Offset> offsets = StandSpots.offsets();
        int side = 2 * StandSpots.RADIUS + 1;
        assertEquals(side * side * (StandSpots.DOWN + StandSpots.UP + 1), offsets.size());
        assertEquals(offsets.size(), new HashSet<>(offsets).size());
        for (int i = 1; i < offsets.size(); i++) {
            assertTrue(StandSpots.cost(offsets.get(i - 1)) <= StandSpots.cost(offsets.get(i)), "at " + i);
        }
        for (StandSpots.Offset offset : offsets) {
            assertTrue(Math.abs(offset.dx()) <= StandSpots.RADIUS && Math.abs(offset.dz()) <= StandSpots.RADIUS);
            assertTrue(offset.dy() >= -StandSpots.DOWN && offset.dy() <= StandSpots.UP);
        }
    }
    @Test
    void aroundIsThePlaceThenItsFourSidesThenItsCornersOnItsOwnLevel() {
        List<StandSpots.Offset> around = StandSpots.around(1);
        assertEquals(9, around.size());
        assertEquals(new StandSpots.Offset(0, 0, 0), around.get(0));
        for (int i = 1; i < 9; i++) {
            StandSpots.Offset o = around.get(i);
            assertEquals(0, o.dy());
            assertEquals(i <= 4 ? 1 : 2, o.dx() * o.dx() + o.dz() * o.dz(), "at " + i);
        }
        assertEquals(25, StandSpots.around(2).size());
    }

    @Test
    void ownCraterOnlyAfterADefeatAndAtItsSwallowPointOrBottom() {
        assertTrue(StandSpots.ownCrater(true, 100.5, -40.5, 100.5, -40.5)); // the swallow point itself
        assertTrue(StandSpots.ownCrater(true, 100.5, -40.5, 101.5, -39.5)); // its bottom, by the column nearest it
        assertFalse(StandSpots.ownCrater(false, 100.5, -40.5, 100.5, -40.5)); // a victory, an escape, none decided
        assertFalse(StandSpots.ownCrater(true, 100.5, -40.5, 108.5, -40.5)); // another's crater, 8 blocks off
    }
}
