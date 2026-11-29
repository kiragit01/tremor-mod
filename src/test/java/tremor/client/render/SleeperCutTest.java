package tremor.client.render;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import tremor.client.hollow.WallSleepers;
import tremor.core.math.Vec3;
import tremor.core.shape.BumpFrame;
import tremor.core.shape.BumpShape;
import tremor.hollow.SleeperSwell;

/**
 * A sleeper in the hollow's wall is drawn as its solid box is: only the six blocks of the wall the box spans move, none
 * beyond the box, and none more than a couple of pixels short of it once it swells (no invisible wall ahead of the
 * drawn one), so nothing of it is drawn where a player may stand.
 */
class SleeperCutTest {
    /** The way's cell 100 64 50, the wall north of it: the wall's face at z 50, its blocks' middles at z 49.5. */
    private static final double X = 100.5, Y = 64, Z = 50;

    @Test
    void theBulgeIsItsBoxAndNothingElse() {
        BumpFrame frame = new BumpFrame(new Vec3(X, Y + 1, Z), new Vec3(0, 0, 1), new Vec3(0, 1, 0));
        double worstAsleep = 0, worstSwollen = 0;
        for (int reach = 1; reach <= 3; reach++) {
            for (double swell = 0; swell <= 1.0001; swell += 0.05) {
                for (double rest = SleeperSwell.ASLEEP * (1 - SleeperSwell.BREATH); rest <= 0.53 + 1e-9; rest += 0.05) {
                    double out = rest + (reach + SleeperSwell.OVERLAP - rest) * swell;
                    double[] cap = WallSleepers.cap(X, Y, Z, 0, 1, out);
                    for (double time = 0; time < 6; time += 0.37) {
                        for (int bx = 96; bx <= 104; bx++) {
                            for (int by = 62; by <= 67; by++) {
                                double cx = bx + 0.5, cy = by + 0.5, cz = Z - 0.5;
                                double h = Math.min(BumpShape.height(WallSleepers.shape(out, swell), frame, cx, cy, cz,
                                        time), HeightField.capAt(cap, cx, cy, cz));
                                boolean own = bx >= 99 && bx <= 101 && by >= 64 && by <= 65;
                                if (!own) {
                                    assertEquals(0, h, 1e-12, "moved outside its box at " + bx + " " + by);
                                    continue;
                                }
                                assertTrue(h <= out + 1e-12);
                                if (swell >= 0.34) {
                                    worstSwollen = Math.max(worstSwollen, out - h);
                                } else if (swell == 0) {
                                    worstAsleep = Math.max(worstAsleep, out - h);
                                }
                            }
                        }
                    }
                }
            }
        }
        assertTrue(worstSwollen <= 2.5 / 16, "swollen, a block of it " + worstSwollen * 16 + " px short of its box");
        assertTrue(worstAsleep <= 3.0 / 16, "asleep, a block of it " + worstAsleep * 16 + " px short of its box");
    }
}
