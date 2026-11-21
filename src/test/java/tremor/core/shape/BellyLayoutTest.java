package tremor.core.shape;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

class BellyLayoutTest {
    @Test
    void blotsStartAtTheCentreAndStayWithinReachAndTime() {
        for (long seed = 0; seed < 50; seed++) {
            List<int[]> cells = BellyLayout.blots(seed, 3.5, 40);
            boolean centre = false;
            Set<Integer> ticks = new HashSet<>();
            for (int[] c : cells) {
                assertTrue(Math.hypot(c[0], c[1]) <= 4.0, "beyond reach: " + Arrays.toString(c));
                assertTrue(c[2] >= 0 && c[2] <= 40, "out of time: " + Arrays.toString(c));
                centre |= c[0] == 0 && c[1] == 0 && c[2] == 0;
                ticks.add(c[2]);
            }
            assertTrue(centre, "no centre at tick 0, seed " + seed);
            assertTrue(cells.size() >= 12, "too few cells, seed " + seed + ": " + cells.size());
            // Ragged in time: many moments, not a ring turning at once.
            assertTrue(ticks.size() >= 6, "too few moments, seed " + seed);
        }
    }

    @Test
    void blotsAreRaggedNotAFullDisc() {
        int full = 0;
        for (long seed = 0; seed < 50; seed++) {
            if (BellyLayout.blots(seed, 3.5, 40).size() >= 45) { // a disc of radius 4 holds about 49 cells
                full++;
            }
        }
        assertTrue(full < 10, "too many full discs: " + full);
    }

    @Test
    void spreadKeepsOnePlaceToEachPartInAShuffledOrder() {
        double[] at = BellyLayout.spread(3, 8, 1.0);
        assertEquals(8, at.length);
        double[] sorted = at.clone();
        Arrays.sort(sorted);
        for (int i = 0; i < 8; i++) {
            assertTrue(sorted[i] >= -0.5 + i / 8.0 && sorted[i] <= -0.5 + (i + 1) / 8.0);
        }
        assertTrue(!Arrays.equals(sorted, at), "not shuffled");
    }

    @Test
    void flanksKeepClearOfTheMiddleAndUseBothSides() {
        for (long seed = 0; seed < 50; seed++) {
            double[] at = BellyLayout.flanks(seed, 3, 31, 24);
            assertEquals(3, at.length);
            boolean left = false, right = false;
            for (double a : at) {
                assertTrue(Math.abs(a) >= 31 && Math.abs(a) <= 55, "out of the flanks: " + a);
                left |= a < 0;
                right |= a > 0;
            }
            assertTrue(left && right, "one side only, seed " + seed);
        }
        assertEquals(0, BellyLayout.flanks(1, 0, 31, 24).length);
    }

    @Test
    void cachesLieAheadThenAboutThenFarAlongAndNeverCrowd() {
        Set<String> firsts = new HashSet<>();
        for (long seed = 0; seed < 2000; seed++) {
            double[][] at = BellyLayout.caches(BellyLayout.mix(seed, 6), 4, 3, 10);
            assertEquals(7, at.length);
            // The first of the player's own: straight ahead of the arrival ({0, 10}), four or five blocks off.
            assertTrue(Math.abs(at[0][0]) <= 0.7 && at[0][1] >= 5 && at[0][1] <= 6, "the first, seed " + seed);
            for (int i = 0; i < 7; i++) {
                if (i >= 1 && i < 4) {
                    // Before the arrival, on the shore: ahead of it, not far aside, and not in the oil.
                    double ahead = 10 - at[i][1];
                    assertTrue(ahead >= 3 && ahead <= 8.5 && Math.abs(at[i][0]) <= 1.6 * ahead,
                            "an own one out of sight, seed " + seed);
                } else if (i >= 4) {
                    assertTrue(Math.abs(at[i][0]) >= 16 && Math.abs(at[i][0]) <= 38 && at[i][1] >= 3 && at[i][1] <= 11,
                            "an old one out of its ground, seed " + seed);
                }
                for (int j = 0; j < i; j++) {
                    assertTrue(Math.hypot(at[i][0] - at[j][0], at[i][1] - at[j][1]) >= 3, "crowded, seed " + seed);
                }
            }
            // The old ones lie on both sides of the arrival.
            assertTrue(at[4][0] * at[5][0] < 0, "one side only, seed " + seed);
            firsts.add(Math.round(at[1][0] * 4) + " " + Math.round(at[1][1] * 4));
        }
        assertTrue(firsts.size() > 500, "the same places over and over: " + firsts.size());
        assertEquals(0, BellyLayout.caches(1, 0, 0, 10).length);
        // With none of the player's own the old ones keep their flanks.
        assertTrue(Math.abs(BellyLayout.caches(1, 0, 2, 10)[0][0]) >= 16);
    }

    @Test
    void aPileLiesWholeOrInFewPartsNeverPieceByPiece() {
        Set<Integer> wholeOrSplit = new HashSet<>();
        for (int most : new int[]{1, 16, 64}) {
            for (int total = 1; total <= 300; total++) {
                for (long seed = 0; seed < 20; seed++) {
                    int[] parts = BellyLayout.parts(total, most, seed);
                    String what = total + " stacking to " + most + ", seed " + seed + ": " + Arrays.toString(parts);
                    assertEquals(total, Arrays.stream(parts).sum(), "lost or doubled, " + what);
                    int fewest = (total + most - 1) / most;
                    for (int p : parts) {
                        assertTrue(p >= 1 && p <= most, "a part over a stack, " + what);
                        // Never piece by piece: at least 16 (a stack, if less) wherever the pile holds that to a part.
                        assertTrue(p >= Math.min(Math.min(16, most), total / parts.length), "a small part, " + what);
                    }
                    if (total <= Math.min(16, most)) {
                        assertEquals(1, parts.length, "a small pile split, " + what);
                    } else if (total <= most) {
                        assertTrue(parts.length <= 3, "too many parts, " + what);
                        for (int p : parts) {
                            assertTrue(parts.length == 1 || p >= 16, "a part under 16, " + what);
                        }
                        if (total == 64) {
                            wholeOrSplit.add(parts.length);
                        }
                    } else {
                        assertTrue(parts.length == fewest || parts.length == fewest + 1, "too many parts, " + what);
                    }
                }
            }
        }
        assertEquals(Set.of(1, 2, 3), wholeOrSplit, "a stack lies whole or in two or three parts, by the seed");
        // Four tools of one kind do not stack: four things. Ninety-three torches: two or three parts of at least 16.
        assertEquals(List.of(1, 1, 1, 1), Arrays.stream(BellyLayout.parts(4, 1, 7)).boxed().toList());
        int[] torches = BellyLayout.parts(93, 64, 7);
        assertTrue(torches.length >= 2 && torches.length <= 3 && Arrays.stream(torches).min().getAsInt() >= 16);
    }

    @Test
    void everyPieceOfAPileIsInExactlyOnePart() {
        java.util.Random random = new java.util.Random(5);
        for (int trial = 0; trial < 500; trial++) {
            int[] counts = new int[1 + random.nextInt(70)];
            for (int i = 0; i < counts.length; i++) {
                counts[i] = random.nextInt(4) == 0 ? 1 + random.nextInt(64) : 1; // mostly single pieces, as a lair keeps them
            }
            int total = Arrays.stream(counts).sum();
            int[] parts = BellyLayout.parts(total, 64, trial);
            int[][] share = BellyLayout.shares(counts, parts);
            for (int p = 0; p < parts.length; p++) {
                assertEquals(parts[p], Arrays.stream(share[p]).sum(), "a part not made up, trial " + trial);
            }
            for (int e = 0; e < counts.length; e++) {
                int in = 0;
                for (int[] row : share) {
                    assertTrue(row[e] >= 0);
                    in += row[e];
                }
                assertEquals(counts[e], in, "an entry lost or doubled, trial " + trial);
            }
        }
    }

    @Test
    void mixedSeedsGiveUnrelatedFirstNumbers() {
        // new Random(seed + i).nextDouble() comes out within a few thousandths for neighbouring i; mixed, the first
        // numbers of neighbouring indices, and of neighbouring seeds, fill the whole range.
        for (int way = 0; way < 2; way++) {
            int[] tenths = new int[10];
            for (int i = 0; i < 1000; i++) {
                long seed = way == 0 ? BellyLayout.mix(77, i) : BellyLayout.mix(i, 3);
                tenths[(int) (new java.util.Random(seed).nextDouble() * 10)]++;
            }
            for (int count : tenths) {
                assertTrue(count > 60 && count < 140, "not spread: " + Arrays.toString(tenths));
            }
        }
        assertTrue(BellyLayout.mix(5, 1) != BellyLayout.mix(5, 2) && BellyLayout.mix(5, 1) != BellyLayout.mix(6, 1));
        assertEquals(BellyLayout.mix(5, 1), BellyLayout.mix(5, 1));
    }
}
