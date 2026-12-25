package tremor.core.maw;

import org.junit.jupiter.api.Test;
import tremor.core.lair.PetalFold;

import static org.junit.jupiter.api.Assertions.assertTrue;

class JawsTest {
    private static double[][] boxes(Jaws jaws, double t) {
        double[] at = new double[Jaws.NUMBERS * jaws.pieces.size()];
        jaws.lay(t, at);
        double[][] boxes = new double[jaws.pieces.size()][];
        for (int i = 0; i < boxes.length; i++) {
            int o = Jaws.NUMBERS * i;
            double h = jaws.pieces.get(i).size() / 2;
            boxes[i] = PetalFold.box(at[o], at[o + 1], at[o + 2], h, h, h, new double[]{at[o + 3], at[o + 6], at[o + 9]},
                    new double[]{at[o + 4], at[o + 7], at[o + 10]}, new double[]{at[o + 5], at[o + 8], at[o + 11]});
        }
        return boxes;
    }

    @Test
    void itsBlocksKeepOutOfEachOtherTillItSnaps() {
        for (long seed = 0; seed < 2; seed++) {
            Jaws jaws = new Jaws(seed);
            for (double t = Jaws.STILL + 2; t <= Jaws.SHUT - Jaws.SNAP; t += 4) {
                double[][] boxes = boxes(jaws, t);
                for (int i = 0; i < boxes.length; i++) {
                    for (int j = i + 1; j < boxes.length && boxes[i][1] > -0.5; j++) {
                        double deep = boxes[j][1] > -0.5 ? PetalFold.deep(boxes[i], boxes[j]) : 0;
                        assertTrue(deep < 0.13, seed + " at " + t + ": " + jaws.pieces.get(i) + " " + deep + " into " + jaws.pieces.get(j));
                    }
                }
            }
        }
    }

    @Test
    void itComesOutOfTheGroundAndGoesBackIntoIt() {
        Jaws jaws = new Jaws(3);
        for (double t : new double[]{0, Jaws.STILL, Jaws.OVER}) {
            double[][] boxes = boxes(jaws, t);
            for (int i = 0; i < boxes.length; i++) {
                assertTrue(boxes[i][1] + 0.87 * jaws.pieces.get(i).size() <= 0, t + ": " + jaws.pieces.get(i));
            }
        }
    }

    @Test
    void itTouchesNobodyInItTillItSnaps() {
        Jaws jaws = new Jaws(3);
        for (double t = Jaws.STILL; t <= Jaws.SHUT - Jaws.SNAP; t++) {
            double[][] boxes = boxes(jaws, t);
            for (int i = 0; i < boxes.length; i++) {
                double half = 0.87 * jaws.pieces.get(i).size();
                assertTrue(Math.hypot(boxes[i][0], boxes[i][2]) - half > 0.3 || boxes[i][1] - half > 1.8 || boxes[i][1] + half < 0,
                        t + ": " + jaws.pieces.get(i));
            }
        }
    }
}
