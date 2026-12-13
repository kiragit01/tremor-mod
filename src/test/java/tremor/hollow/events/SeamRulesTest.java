package tremor.hollow.events;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import tremor.hollow.cut.Membrane;

class SeamRulesTest {
    /** Open cells by "x y z": the rest is rock. */
    private static Membrane.Free open(Set<String> cells) {
        return (x, y, z) -> cells.contains(x + " " + y + " " + z);
    }

    /** A tunnel along z from z0 to z1, {@code wide} across x from 0, {@code high} up from y 0. */
    private static Set<String> tunnel(int wide, int high, int z0, int z1) {
        Set<String> cells = new HashSet<>();
        for (int z = z0; z <= z1; z++) {
            for (int x = 0; x < wide; x++) {
                for (int y = 0; y < high; y++) {
                    cells.add(x + " " + y + " " + z);
                }
            }
        }
        return cells;
    }

    private static List<int[]> straight(int z0, int z1) {
        List<int[]> path = new ArrayList<>();
        for (int z = z0; z <= z1; z++) {
            path.add(new int[]{0, 0, z});
        }
        return path;
    }

    @Test
    void aFistsBlowsAndTheSecondsByTheWidth() {
        assertEquals(7, SeamRules.fistBlows(1));
        assertEquals(13, SeamRules.fistBlows(2)); // the lead's count: a fist on a seam of 2 blocks
        assertEquals(20, SeamRules.fistBlows(3));
        assertEquals(5.5, SeamRules.seconds(1), 1e-9);
        assertEquals(8.5, SeamRules.seconds(2), 1e-9);
        assertEquals(12, SeamRules.seconds(3), 1e-9);
        assertEquals(SeamRules.seconds(2), EventKind.SEAM_ACROSS.seconds, 1e-9);
        // A steady fist (a blow every 6 ticks, MembraneTest) is well inside them.
        for (int wide = 1; wide <= 3; wide++) {
            assertTrue(SeamRules.fistBlows(wide) * 0.3 < SeamRules.seconds(wide) - SeamRules.BY);
        }
    }

    @Test
    void itShutsATunnelNotAHall() {
        // A tunnel two wide and three high: its whole section, the membrane fills it.
        List<int[]> section = Membrane.section(0, 0, 5, 1, 0, open(tunnel(2, 3, 0, 10)));
        assertEquals(6, section.size());
        assertArrayEquals(new int[]{2, 3}, SeamRules.size(section, true));
        assertTrue(SeamRules.fits(SeamRules.size(section, true)));
        // Wider than three, or higher than four: a hall, no seam (the open's sheet would not shut it).
        assertFalse(SeamRules.fits(SeamRules.size(Membrane.section(0, 0, 5, 1, 0, open(tunnel(4, 3, 0, 10))), true)));
        assertFalse(SeamRules.fits(SeamRules.size(Membrane.section(0, 0, 5, 1, 0, open(tunnel(2, 5, 0, 10))), true)));
        // Running out of the window round it: the open, none.
        assertNull(Membrane.section(0, 0, 5, 1, 0, open(tunnel(8, 3, 0, 10))));
        // Its first cell rock: none.
        assertNull(Membrane.section(5, 0, 5, 1, 0, open(tunnel(2, 3, 0, 10))));
        // A way along x: the section spans z.
        Set<String> alongX = new HashSet<>();
        for (int x = 0; x <= 10; x++) {
            for (int y = 0; y < 2; y++) {
                alongX.add(x + " " + y + " 0");
            }
        }
        List<int[]> one = Membrane.section(5, 0, 0, 0, 1, open(alongX));
        assertArrayEquals(new int[]{1, 2}, SeamRules.size(one, false));
    }

    @Test
    void theWayPastItMustBeWalkableNotADeadEndNorTooLowToGoDown() {
        Set<String> cells = tunnel(1, 2, 0, 12);
        List<int[]> path = straight(0, 12);
        assertTrue(SeamRules.passable(path, 4, 4 + SeamRules.PAST, open(cells)));
        // A dead end: the way ends before the steps past it.
        assertFalse(SeamRules.passable(straight(0, 6), 4, 4 + SeamRules.PAST, open(cells)));
        // A block across it two steps on.
        Set<String> shut = new HashSet<>(cells);
        shut.remove("0 1 7");
        assertFalse(SeamRules.passable(path, 4, 4 + SeamRules.PAST, open(shut)));
        // Going down a step under a roof two high: the head going down has no room (his first seam's way).
        List<int[]> down = new ArrayList<>();
        Set<String> low = new HashSet<>();
        for (int z = 0; z <= 12; z++) {
            int y = z < 7 ? 0 : -1;
            down.add(new int[]{0, y, z});
            low.add("0 " + y + " " + z);
            low.add("0 " + (y + 1) + " " + z);
        }
        assertFalse(SeamRules.passable(down, 4, 4 + SeamRules.PAST, open(low)));
        low.add("0 1 7"); // three high where it steps down: room
        assertTrue(SeamRules.passable(down, 4, 4 + SeamRules.PAST, open(low)));
        // Steps that are not next to each other (a jump of two): no.
        List<int[]> gap = straight(0, 12);
        gap.set(6, new int[]{0, 0, 9});
        assertFalse(SeamRules.passable(gap, 4, 4 + SeamRules.PAST, open(cells)));
    }
}
