package tremor.client.hollow.parts;

import org.junit.jupiter.api.Test;
import tremor.hollow.parts.PartRules;
import tremor.hollow.parts.SurfacePath;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The shapes of the hollow's parts ({@link Looks}); each is also written as a picture to {@code build/parts-preview}
 * (seen from in front, lit from the top left, a texel eight pixels), to look at without the game.
 */
class LooksTest {
    /** A way along x, two wide (z 0, 1) and three high (y 1..3). */
    private static final SurfacePath.Solid WAY = (x, y, z) -> !(y >= 1 && y <= 3 && z >= 0 && z <= 1 && x >= 0 && x <= 40);
    private static final int[][] COLOUR = {{0x2C, 0x08, 0x0E}, {0x5C, 0x14, 0x1E}, {0x8C, 0x1E, 0x28}, {0xFF, 0xB4, 0x8C},
            {0xD6, 0x46, 0x42}, {0x3A, 0x0C, 0x14}, {0xA0, 0x24, 0x30}};

    private static List<Tile> wallCord(int family) {
        long from = SurfacePath.face(2, 2, -1, 3), to = SurfacePath.face(9, 2, -1, 3);
        long[] faces = SurfacePath.find(WAY, from, to, 24);
        double[] line = SurfacePath.line(faces, SurfacePath.middle(from), SurfacePath.middle(to), 5);
        return Looks.cord(WAY, faces, line, family, 5);
    }

    @Test
    void aCordIsSmearedFromItsStartToItsEndNeverAStraightBand() throws IOException {
        List<Tile> tiles = wallCord(Looks.WEB);
        draw(tiles.stream().filter(tile -> tile.side == 3).toList(), "cord-0");
        // Across the cord's way, column by column of texels along the wall from block 3 to block 8: where it lies.
        int[] low = new int[96], top = new int[96];
        java.util.Arrays.fill(low, Integer.MAX_VALUE);
        java.util.Arrays.fill(top, Integer.MIN_VALUE);
        double[] p = new double[3];
        for (Tile tile : tiles) {
            for (int c = 0; c < 256 && tile.side == 3; c++) {
                tile.point((c & 15) + 0.5, (c >> 4) + 0.5, 0, p);
                int i = (int) Math.floor((p[0] - 3) * 16), j = (int) Math.floor(p[1] * 16);
                if (tile.has(c) && i >= 0 && i < 96) {
                    low[i] = Math.min(low[i], j);
                    top[i] = Math.max(top[i], j);
                }
            }
        }
        int widest = 0, lowest = Integer.MAX_VALUE, highest = Integer.MIN_VALUE;
        for (int i = 0; i < 96; i++) {
            assertTrue(top[i] >= low[i], "unbroken: a column of the wall with none of it at " + i);
            widest = Math.max(widest, top[i] - low[i] + 1);
            lowest = Math.min(lowest, low[i]);
            highest = Math.max(highest, top[i]);
        }
        assertTrue(widest > 16, "wider than a block somewhere: " + widest + " texels");
        assertTrue(highest - lowest > 20, "over more than a block and a quarter of the wall: " + (highest - lowest));
        // Gathered at both ends: within a quarter of a block of where it starts and ends.
        for (Tile tile : tiles) {
            for (int c = 0; c < 256; c++) {
                assertTrue(!tile.has(c) || tile.arc[c] > 0.3 && tile.arc[c] < 6.7 || tile.side != 3
                        || Math.abs((c >> 4) - 7.5) < 9, "spread at an end");
            }
        }
    }

    @Test
    void theEventsFlatPiecesLieWhereTheyShould() {
        // The web over a held heart: on every open face, every thread hung on one of its boils; all torn, nothing left.
        List<Tile> wrap = Looks.wrap(5, 2, 5, 3, 9);
        assertEquals(5, wrap.size());
        double[] hitAt = new double[8];
        for (Tile tile : wrap) {
            int threads = 0, left = 0;
            Poses.wrap(tile, 1000, 3, hitAt, tile.nowHigh, tile.nowLook);
            for (int c = 0; c < 256; c++) {
                threads += tile.has(c) ? 1 : 0;
                left += tile.nowLook[c] >= 0 ? 1 : 0;
                assertTrue(!tile.has(c) || tile.group[c] >= 1 && tile.group[c] <= 3, "a thread on no boil");
            }
            assertTrue(threads > 60 && threads < 230, "threads' texels on a face: " + threads);
            assertEquals(0, left);
        }
        // The twins' skin: on the floor between them, from one to the other; the count's dark runs from the broken one.
        SurfacePath.Solid floor = (x, y, z) -> y <= 0;
        List<Tile> skin = Looks.skin(floor, new int[]{0, 1, 0}, new int[]{3, 1, 0}, 4);
        assertTrue(skin.size() >= 6, "the skin's faces: " + skin.size());
        int dead = 0, alive = 0;
        for (Tile tile : skin) {
            assertEquals(1, tile.side);
            Poses.skin(tile, 3, 1, 0.5, 3, -1, tile.nowHigh, tile.nowLook);
            for (int c = 0; c < 256; c++) {
                if (tile.nowLook[c] >= 0) {
                    assertTrue(tile.arc[c] >= 0 && tile.arc[c] <= 3.001);
                    boolean dark = tile.nowLook[c] == Poses.DEAD;
                    assertTrue(!dark || tile.arc[c] < 2.05, "dark ahead of the count at " + tile.arc[c]);
                    assertTrue(dark || tile.arc[c] > 1.0 || tile.role[c] == Tile.RIM, "alive behind the count at " + tile.arc[c]);
                    dead += dark ? 1 : 0;
                    alive += dark ? 0 : 1;
                }
            }
        }
        assertTrue(dead > 300 && alive > 300, dead + " dead, " + alive + " alive");
        // A burrow's hole: dark in the middle, flesh round it; and a twig or two on a cord changes none of its own texels.
        Tile pit = Looks.pit(SurfacePath.face(4, 2, -1, 3), 8, 8, 3, 4.4, 1, 0);
        assertEquals(1, pit.group[8 * 16 + 8]);
        int gum = 0;
        for (int c = 0; c < 256; c++) {
            gum += pit.has(c) && pit.group[c] == 2 ? 1 : 0;
        }
        assertTrue(gum > 15, "flesh round the hole: " + gum);
    }

    @Test
    void aBoilHasAHotGashInItsMiddle() throws IOException {
        for (int family : new int[]{Looks.WEB, Looks.FLESH}) {
            Tile tile = Looks.bud(SurfacePath.face(4, 2, -1, 3), 8, 8, family, 11);
            draw(List.of(tile), "bud-" + family);
            int core = 0, flesh = 0;
            for (int c = 0; c < 256; c++) {
                core += tile.has(c) && tile.role[c] == Tile.CORE ? 1 : 0;
                flesh += tile.has(c) ? 1 : 0;
            }
            assertTrue(core >= 8 && core <= 20, "texels of the gash: " + core);
            assertTrue(flesh > 90 && flesh < 190, "texels: " + flesh);
        }
    }

    /**
     * No test of anything ({@code tremor.core.shape.WallSmearTest} tests the smear): writes {@code scene-smear-<plain|
     * hollow>}, the rock smeared round a plug across the way at x 20: the way's south wall and under it its north wall,
     * each from in front, the plug at x 20.5 in the middle.
     */
    @Test
    void thePicturesOfTheSmearRoundAPlug() throws IOException {
        int[] cells = {20, 1, 0, 20, 2, 0, 20, 3, 0, 20, 1, 1, 20, 2, 1, 20, 3, 1};
        tremor.core.shape.WallSmear.Kept kept = new tremor.core.shape.WallSmear.Kept(cells, 0, 5, 9);
        kept.update(WAY::solid);
        float[] high = new float[256];
        int[] look = new int[256];
        for (double dim : new double[]{1, 0.5}) {
            List<BufferedImage> strips = new java.util.ArrayList<>();
            List<Tile> smear = kept.faces().stream().map(Looks::smear).toList();
            for (int side : new int[]{3, 2}) {
                Preview wall = new Preview(side, side == 3 ? 14 : -27, 4, 13, 3, 4, dim);
                for (Tile tile : smear) {
                    if (tile.side == side) {
                        Poses.smear(tile, Looks.FLESH, high, look);
                        wall.add(tile, high, look);
                    }
                }
                strips.add(wall.image());
            }
            Preview.write(Preview.join(strips, false), "scene-smear-" + (dim == 1 ? "plain" : "hollow"));
        }
    }

    /**
     * No test of anything: writes the pictures of each family's parts on their wall as they stand at moments of their
     * story ({@link Preview}), plain and about as dark as the hollow shows them: {@code scene-wall-*} (a column for
     * each family, web, flesh, skin; down it the boil and its cord at rest, struck once, struck twice, bursting, the
     * slack half way along the cord, all over) and {@code scene-plug-*} (a row for each family; along it the plug shut
     * with its hole pursed and wide, then withering open).
     */
    @Test
    void thePicturesOfEachFamilysScenes() throws IOException {
        float[] high = new float[256];
        int[] look = new int[256];
        long from = SurfacePath.face(2, 2, -1, 3), to = SurfacePath.face(9, 2, -1, 3);
        long[] faces = SurfacePath.find(WAY, from, to, 24);
        double[] line = SurfacePath.line(faces, SurfacePath.point(from, 8, 8), SurfacePath.middle(to), 5);
        double half = PartRules.BURST_TICKS + SurfacePath.length(line) / 2 / PartRules.SLACK_SPEED * 20;
        // Each moment of the boil and its cord: {now, strokes, ticks since the last, ticks since it burst}.
        double[][] moments = {{4, 0, 1e6, -1}, {40, 1, 3, -1}, {60, 2, 30, -1}, {70, 3, 5, 5}, {100, 3, half, half},
                {300, 3, 200, 200}};
        for (double dim : new double[]{1, 0.5}) {
            List<BufferedImage> walls = new java.util.ArrayList<>();
            for (int family : new int[]{Looks.WEB, Looks.FLESH, Looks.SKIN}) {
                List<Tile> cord = Looks.cord(WAY, faces, line, family, 5);
                Tile bud = Looks.bud(from, 8, 8, family, 5);
                List<BufferedImage> strips = new java.util.ArrayList<>();
                for (double[] m : moments) {
                    Preview wall = new Preview(3, 1, 4, 10, 3, 4, dim);
                    for (Tile tile : cord) {
                        Poses.cord(tile, family, m[0], m[3], high, look);
                        wall.add(tile, high, look);
                    }
                    Poses.bud(bud, family, Looks.reach(List.of(bud)), m[0], 0, (int) m[1], m[2], m[3], high, look);
                    strips.add(wall.add(bud, high, look).image());
                }
                walls.add(Preview.join(strips, false));
            }
            Preview.write(Preview.join(walls, true), "scene-wall-" + (dim == 1 ? "plain" : "hollow"));
        }
    }

    /** The tiles of one plane, from in front. */
    private static void draw(List<Tile> tiles, String name) throws IOException {
        double[] p = new double[3];
        double x0 = 1e9, y0 = 1e9, x1 = -1e9, y1 = -1e9;
        for (Tile tile : tiles) {
            for (int k = 0; k < 4; k++) {
                tile.point(k % 2 * 16, k / 2 * 16, 0, p);
                double across = across(tile, p);
                x0 = Math.min(x0, across);
                x1 = Math.max(x1, across);
                y0 = Math.min(y0, p[1]);
                y1 = Math.max(y1, p[1]);
            }
        }
        int w = (int) Math.round((x1 - x0) * 16), h = (int) Math.round((y1 - y0) * 16), scale = 8;
        float[][] high = new float[w][h];
        int[][] rgb = new int[w][h];
        for (float[] row : high) {
            java.util.Arrays.fill(row, Float.NaN);
        }
        for (Tile tile : tiles) {
            for (int c = 0; c < 256; c++) {
                if (!tile.has(c)) {
                    continue;
                }
                tile.point((c & 15) + 0.5, (c >> 4) + 0.5, 0, p);
                int i = (int) Math.floor((across(tile, p) - x0) * 16), j = (int) Math.floor((y1 - p[1]) * 16);
                high[i][j] = tile.h[c];
                int[] colour = COLOUR[tile.role[c]];
                double tone = 0.85 + 0.3 * tile.n[c];
                rgb[i][j] = (int) Math.min(255, colour[0] * tone) << 16 | (int) Math.min(255, colour[1] * tone) << 8
                        | (int) Math.min(255, colour[2] * tone);
            }
        }
        BufferedImage image = new BufferedImage(w * scale, h * scale, BufferedImage.TYPE_INT_RGB);
        for (int i = 0; i < w; i++) {
            for (int j = 0; j < h; j++) {
                int colour = 0x3A3A3E;
                if (!Float.isNaN(high[i][j])) {
                    // Lit from the top left: a step up from the texel above or to the left is light, down is shade.
                    float left = i > 0 && !Float.isNaN(high[i - 1][j]) ? high[i - 1][j] : 0;
                    float up = j > 0 && !Float.isNaN(high[i][j - 1]) ? high[i][j - 1] : 0;
                    double tone = 1 + 0.18 * Math.max(-2, Math.min(2, high[i][j] - left + high[i][j] - up));
                    int c = rgb[i][j];
                    colour = (int) Math.min(255, (c >> 16 & 255) * tone) << 16 | (int) Math.min(255, (c >> 8 & 255) * tone) << 8
                            | (int) Math.min(255, (c & 255) * tone);
                }
                for (int a = 0; a < scale; a++) {
                    for (int b = 0; b < scale; b++) {
                        image.setRGB(i * scale + a, j * scale + b, colour);
                    }
                }
            }
        }
        File out = new File("build/parts-preview/" + name + ".png");
        out.getParentFile().mkdirs();
        ImageIO.write(image, "png", out);
    }

    /** How far along its plane a point lies, left to right as seen from in front. */
    private static double across(Tile tile, double[] p) {
        return switch (tile.side) {
            case 3 -> p[0];
            case 2 -> -p[0];
            case 4 -> p[2];
            default -> -p[2];
        };
    }
}
