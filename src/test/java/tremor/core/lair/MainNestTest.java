package tremor.core.lair;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
    void calmItFeelsItsWayStoppingAndGoingOnAngryItGoesSteadierAndFaster() {
        assertEquals(3, 20 * MainNest.outSpeed(0), 1e-9, "blocks a second calm");
        assertEquals(8, 20 * MainNest.outSpeed(1), 1e-9, "at full anger");
        for (long seed : new long[]{1, 77, 12345}) {
            int stops = 0, angryStops = 0;
            for (int t = 0; t < 4000; t++) {
                stops += MainNest.crept(seed, t, t + 1, 1) < 0.05 ? 1 : 0;
                angryStops += MainNest.crept(seed, t, t + 1, MainNest.feels(1)) < 0.05 ? 1 : 0;
            }
            assertTrue(stops > 20, "calm, it stops now and then: " + stops);
            assertTrue(angryStops * 20 < stops, "angry, it hardly ever stops: " + angryStops + " of " + stops);
            assertEquals(1, MainNest.crept(seed, 0, 4000, 1) / 4000, 0.2, "about its pace on the whole");
            assertEquals(1, MainNest.crept(seed, 0, 4000, MainNest.feels(1)) / 4000, 0.1);
            assertEquals(MainNest.crept(seed, 10, 30, 1), MainNest.crept(seed, 10, 20, 1) + MainNest.crept(seed, 20, 30, 1), 1e-9,
                    "a tick's worth the same on the server, a tick at a time, and its clients");
        }
    }

    @Test
    void itsWayIsTheSameWorkedOutTwiceAsOnTheServerAndItsClients() {
        PathMap.Cells open = (x, y, z) -> y >= 100 && !(x == 3 && y <= 101 && Math.abs(z) <= 3);
        int[] legs = {8, 100, 0, 0, 0, 0, 100, 7, 120, 0};
        NestStrand.Way a = MainNest.way(open, new int[]{0, 100, 0}, legs, 99), b = MainNest.way(open, new int[]{0, 100, 0}, legs, 99);
        assertEquals(a.size(), b.size());
        for (int i = 0; i < a.size(); i++) {
            assertEquals(java.util.Arrays.toString(a.face(i)), java.util.Arrays.toString(b.face(i)));
        }
    }
}
