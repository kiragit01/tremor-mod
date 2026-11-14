package tremor.core.wasteland;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

class PetalGustTest {
    @Test
    void theyFillTheViewHangOverItThenAreAllBlownOff() {
        for (int side : new int[]{1, -1}) {
            List<PetalGust.Petal> petals = PetalGust.of(42 + side, side);
            int covered = 0, points = 0;
            for (int gx = 0; gx < 32; gx++) {
                for (int gy = 0; gy < 18; gy++) {
                    double x = (gx + 0.5) / 32, y = (gy + 0.5) / 18;
                    points++;
                    for (PetalGust.Petal p : petals) {
                        // Size is a share of the height; the screen is 16 by 9.
                        if (Math.abs(p.x() - x) < p.size() / 2 * 9 / 16 && Math.abs(p.y() - y) < p.size() / 2) {
                            covered++;
                            break;
                        }
                    }
                }
            }
            assertTrue(covered > points * 0.9, "the view full of them: " + covered + " of " + points);
            for (PetalGust.Petal p : petals) {
                assertTrue(PetalGust.shown(p, PetalGust.at(p, 0, side)) && PetalGust.shown(p, PetalGust.at(p, PetalGust.HOLD, side)),
                        "over the eyes until the gust");
                assertTrue(!PetalGust.shown(p, PetalGust.at(p, PetalGust.HOLD + PetalGust.GONE, side)), "blown off");
                assertTrue(side * (PetalGust.at(p, 1.5, side)[0] - p.x()) >= 0, "to the gust's side");
            }
        }
    }

    @Test
    void movingBlowsThemOffSooner() {
        assertEquals(1, PetalGust.rate(0));
        assertTrue(PetalGust.rate(0.1) > 2 && PetalGust.rate(0.28) > PetalGust.rate(0.1));
    }
}
