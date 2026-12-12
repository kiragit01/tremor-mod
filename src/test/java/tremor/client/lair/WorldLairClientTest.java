package tremor.client.lair;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Random;

import org.junit.jupiter.api.Test;

class WorldLairClientTest {
    /** The old lookup: the last kept beat at or before {@code at}, scanned from the newest. */
    private static double scanned(long[] beats, int count, double at) {
        for (int i = count - 1; i >= 0; i--) {
            if (beats[i] <= at) {
                return at - beats[i];
            }
        }
        return 1e9;
    }

    private static double since(long[] beats, double at, int beat) {
        return beat < 0 ? 1e9 : at - beats[beat];
    }

    /**
     * A face's texels looked up between the beats of its nearest and farthest texel ({@code LairVeins.draw}) come out as
     * the old scan through every kept beat did, to the bit: beats in order and out of it (a beat told by the server
     * before the client's own), a face whose arcs a beat's front crosses or not, none kept, more than are kept.
     */
    @Test
    void aTexelsBeatLookedForBetweenItsFacesEndsIsTheOneTheWholeScanFinds() {
        Random r = new Random(7);
        for (int round = 0; round < 400; round++) {
            long[] beats = new long[64];
            int count = 0;
            long t = 1000;
            for (int n = r.nextInt(90); n > 0; n--) { // as Known.beat keeps them: the latest 64, oldest first
                t += r.nextInt(8) == 0 ? -r.nextInt(30) : 5 + r.nextInt(40);
                if (count == 64) {
                    System.arraycopy(beats, 1, beats, 0, --count);
                }
                beats[count++] = t;
            }
            double now = t + r.nextDouble() * 60, perBlock = 20 / 8.0;
            float least = r.nextFloat() * 40, most = least + r.nextFloat() * (r.nextBoolean() ? 2 : 30);
            int near = WorldLairClient.Known.latest(beats, now - least * perBlock, -1, count - 1);
            int far = WorldLairClient.Known.latest(beats, now - most * perBlock, -1, count - 1);
            assertEquals(scanned(beats, count, now - least * perBlock), since(beats, now - least * perBlock, near));
            for (int k = 0; k < 50; k++) {
                // As a face's arcs are: its least and most are the smallest and largest of them.
                float arc = k == 0 ? least : k == 1 ? most : Math.min(most, least + r.nextFloat() * (most - least));
                double when = now - arc * perBlock;
                assertEquals(scanned(beats, count, when), since(beats, when, WorldLairClient.Known.latest(beats, when,
                        far, near)), "round " + round + ", arc " + arc);
            }
        }
    }
}
