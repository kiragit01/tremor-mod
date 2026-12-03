package tremor.core.lair;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;
import tremor.core.path.PathMap;
import tremor.core.shape.NestStrand;

class MainNestTest {
    @Test
    void aStrandCutOffGivesAVineForEveryBlockAndAHalfOfIt() {
        assertEquals(0, MainNest.vine(0.3));
        assertEquals(1, MainNest.vine(0.5));
        assertEquals(1, MainNest.vine(1.5));
        assertEquals(2, MainNest.vine(3));
        assertEquals(3, MainNest.vine(4.5));
        assertEquals(7, MainNest.vine(10));
        assertEquals(13, MainNest.vine(MainNest.LONGEST));
    }

    @Test
    void itsWayIsTheSameWorkedOutTwiceAsOnTheServerAndItsClients() {
        PathMap.Cells open = (x, y, z) -> y >= 100 && !(x == 3 && y <= 101 && Math.abs(z) <= 3);
        int[] legs = {8, 100, 0, 0, 0, 100, 7, 120};
        NestStrand.Way a = MainNest.way(open, new int[]{0, 100, 0}, legs, 99), b = MainNest.way(open, new int[]{0, 100, 0}, legs, 99);
        assertEquals(a.size(), b.size());
        for (int i = 0; i < a.size(); i++) {
            assertEquals(java.util.Arrays.toString(a.face(i)), java.util.Arrays.toString(b.face(i)));
        }
    }
}
