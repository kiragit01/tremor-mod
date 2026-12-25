package tremor.core.maw;

import org.junit.jupiter.api.Test;
import tremor.core.lair.PetalFold;
import tremor.core.maw.Jaws.Cell;
import tremor.core.maw.Jaws.Piece;
import tremor.core.maw.Jaws.Stuff;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JawsTest {
    /** Ground with a step in it. */
    private static final List<Cell> GROUND = new ArrayList<>();

    static {
        for (int x = -8; x <= 8; x++) {
            for (int z = -8; z <= 8; z++) {
                if (Math.hypot(x, z) < Jaws.TORN) {
                    GROUND.add(new Cell(x, x > 4 ? 1 : 0, z));
                }
            }
        }
    }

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
    void theTornGroundKeepsOutOfTheJawsAndOfItself() {
        for (long seed = 0; seed < 3; seed++) {
            Jaws jaws = new Jaws(seed, GROUND);
            for (double t : new double[]{Jaws.SHUT - Jaws.SNAP, Jaws.SHUT + 6}) { // but for the crumbs in the air
                double[][] boxes = boxes(jaws, t);
                for (int i = 0; i < boxes.length; i++) {
                    Piece a = jaws.pieces.get(i);
                    for (int j = 0; j < boxes.length && a.stuff() == Stuff.GROUND && boxes[i][1] > -0.5 && !a.part().loose(); j++) {
                        Piece b = jaws.pieces.get(j);
                        double deep = i == j || b.stuff() == Stuff.PLANT || b.part().loose() || boxes[j][1] < -0.5 ? 0 : PetalFold.deep(boxes[i], boxes[j]);
                        assertTrue(deep < 0.2, seed + " at " + t + ": " + a + " " + deep + " into " + b);
                    }
                }
            }
        }
    }

    @Test
    void noBlockOfTheTornGroundHangsInTheAirAlone() {
        for (long seed = 0; seed < 6; seed++) {
            Jaws jaws = new Jaws(seed, GROUND);
            double[][] boxes = boxes(jaws, Jaws.SHUT - Jaws.SNAP);
            for (int i = 0; i < boxes.length; i++) {
                Piece a = jaws.pieces.get(i);
                double low = boxes[i][1] - 0.5 * (Math.abs(boxes[i][7]) + Math.abs(boxes[i][10]) + Math.abs(boxes[i][13]));
                if (a.stuff() != Stuff.GROUND || a.cell() < 0 || low < GROUND.get(a.cell()).top() + 0.25) {
                    continue;
                }
                boolean held = false;
                for (int j = 0; j < boxes.length && !held; j++) {
                    held = i != j && jaws.pieces.get(j).part() == a.part() && jaws.pieces.get(j).size() == 1
                            && Math.hypot(Math.hypot(boxes[i][0] - boxes[j][0], boxes[i][1] - boxes[j][1]), boxes[i][2] - boxes[j][2]) < 1.3;
                }
                assertTrue(held, seed + ": " + a + " at " + boxes[i][0] + " " + boxes[i][1] + " " + boxes[i][2]);
            }
        }
    }

    @Test
    void itComesOutOfTheGroundAndTheGroundFallsBackIntoItsPlace() {
        Jaws jaws = new Jaws(3, GROUND);
        for (double t : new double[]{0, Jaws.FLAT, Jaws.OVER}) {
            double[][] boxes = boxes(jaws, t);
            for (int i = 0; i < boxes.length; i++) {
                Piece piece = jaws.pieces.get(i);
                if (piece.cell() < 0) {
                    assertTrue(boxes[i][1] + 0.87 * piece.size() <= 1, t + ": " + piece);
                } else {
                    Cell cell = GROUND.get(piece.cell());
                    assertEquals(cell.x(), boxes[i][0], 1e-6);
                    assertEquals(cell.top() + (piece.stuff() == Stuff.PLANT ? 0.5 : -0.5), boxes[i][1], 1e-6);
                    assertEquals(cell.z(), boxes[i][2], 1e-6);
                }
            }
        }
    }

    @Test
    void itTouchesNobodyInItTillItSnaps() {
        Jaws jaws = new Jaws(3, GROUND);
        for (double t = Jaws.FLAT; t <= Jaws.SHUT - Jaws.SNAP; t++) {
            double[][] boxes = boxes(jaws, t);
            for (int i = 0; i < boxes.length; i++) {
                double half = 0.87 * jaws.pieces.get(i).size();
                assertTrue(jaws.pieces.get(i).stuff() == Stuff.PLANT || Math.hypot(boxes[i][0], boxes[i][2]) - half > 0.3 || boxes[i][1] - half > 1.8
                        || boxes[i][1] + half < 0, t + ": " + jaws.pieces.get(i));
            }
        }
    }
}
