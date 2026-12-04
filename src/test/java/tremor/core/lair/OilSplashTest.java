package tremor.core.lair;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

class OilSplashTest {
    private static final long SEED = 0x5EED;
    private static final double HX = 1000.5, HZ = -400.5;

    private static List<OilSplash.Mark> all() {
        return OilSplash.marks(SEED, HX, HZ, HX - 320, HZ - 320, HX + 320, HZ + 320);
    }

    @Test
    void theSameForEveryoneOnlyWithinReachAndThickerNearTheLair() {
        List<OilSplash.Mark> marks = all();
        assertEquals(marks, all()); // from the seed alone
        int near = 0, far = 0;
        for (OilSplash.Mark m : marks) {
            double d = Math.hypot(m.x() - HX, m.z() - HZ);
            assertTrue(d <= OilSplash.REACH);
            if (d < 100) {
                near++;
            } else if (d > 200) {
                far++;
            }
        }
        double cellsNear = Math.PI * 100 * 100 / 576, cellsFar = Math.PI * (300 * 300 - 200 * 200) / 576.0;
        assertTrue(near / cellsNear > 0.85, near + " of " + cellsNear); // most cells near it
        assertTrue(far / cellsFar > 0.45 && far / cellsFar < 0.85, far + " of " + cellsFar); // about half at the edge
    }

    @Test
    void drawnOutTowardTheHeartAtAnyAngle() {
        Set<Long> angles = new HashSet<>();
        for (OilSplash.Mark m : all()) {
            double toHeart = Math.atan2(HZ - m.z(), HX - m.x());
            double off = Math.abs(Math.IEEEremainder(m.angle() - toHeart, 2 * Math.PI));
            assertTrue(off <= 0.08 + 1e-9);
            angles.add(Math.round(Math.toDegrees(m.angle())));
            // its texels lie mostly on the heart's side of its start
            long[] t = OilSplash.texels(m);
            double sum = 0;
            for (long v : t) {
                double px = ((int) (v >> 32) + 0.5) / 16 - m.x(), pz = ((int) v + 0.5) / 16 - m.z();
                sum += px * Math.cos(m.angle()) + pz * Math.sin(m.angle());
            }
            assertTrue(sum / t.length > 0.3);
        }
        assertTrue(angles.size() > 180, "angles " + angles.size()); // not snapped to a few directions (of 360 whole degrees)
    }

    @Test
    void aClusterOfManyDropsTwoOrThreeBlocksNoNeatShape() {
        for (OilSplash.Mark m : all().subList(0, 40)) {
            long[] t = OilSplash.texels(m);
            assertTrue(t.length > 80 && t.length < 900, "texels " + t.length);
            int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
            Set<Long> blocks = new HashSet<>();
            for (long v : t) {
                int x = (int) (v >> 32), z = (int) v;
                minX = Math.min(minX, x);
                maxX = Math.max(maxX, x);
                minZ = Math.min(minZ, z);
                maxZ = Math.max(maxZ, z);
                blocks.add((long) Math.floorDiv(x, 16) << 32 | (Math.floorDiv(z, 16) & 0xFFFFFFFFL));
                assertTrue(Math.abs(x / 16.0 - m.x()) <= OilSplash.SPAN && Math.abs(z / 16.0 - m.z()) <= OilSplash.SPAN);
            }
            double span = Math.hypot(maxX - minX, maxZ - minZ) / 16;
            assertTrue(span > 2 && span < 4.5, "span " + span);
            assertTrue(blocks.size() >= 2 && blocks.size() <= 12, "blocks " + blocks.size());
            assertArrayEquals(t, OilSplash.texels(m)); // the same every time
        }
    }

    @Test
    void coversItsOwnColumns() {
        OilSplash.Mark m = all().get(0);
        long[] t = OilSplash.texels(m);
        int bx = Math.floorDiv((int) (t[0] >> 32), 16), bz = Math.floorDiv((int) t[0], 16);
        assertTrue(OilSplash.covers(t, bx, bz));
        assertFalse(OilSplash.covers(t, bx + 50, bz));
    }

    @Test
    void aBrokenSpotHidesItsFloorAndThoseJustUnderIt() {
        int[] cleaned = {64};
        assertTrue(OilSplash.cleaned(64, cleaned)); // the block put back: still gone
        assertTrue(OilSplash.cleaned(63, cleaned)); // the floor under the hole
        assertTrue(OilSplash.cleaned(61, cleaned));
        assertFalse(OilSplash.cleaned(60, cleaned)); // a cave far under it keeps its own
        assertFalse(OilSplash.cleaned(65, cleaned)); // a floor built over it
        assertFalse(OilSplash.cleaned(64, new int[0]));
    }
}
