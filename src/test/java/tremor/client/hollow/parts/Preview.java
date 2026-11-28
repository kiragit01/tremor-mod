package tremor.client.hollow.parts;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * A picture of the hollow's parts on a wall without the game, for looking at their shapes and poses ({@link Looks},
 * {@link Poses}): the wall seen from in front and a little from the upper left, so that a raised texel shows its left
 * and upper sides; each texel in its look's own texture and tone as {@link PartsRenderer} draws it, the rock a grey
 * noise like stone. Not the game's light or fog: {@code dim} darkens what is not lit from within, about as the hollow
 * does a few blocks off.
 */
final class Preview {
    /** A texel of height shifts its top this many texels down and right. */
    private static final double SLANT = 0.5;
    /** The shade of a wall's face, and of a raised texel's sides against its top. */
    private static final double WALL = 0.8, SIDE = 0.72;
    private static final int[][] SPRITES = sprites();

    /** The plane's side, where its left edge and its top are in the world, its size in texels. */
    private final int side, w, h, scale;
    private final double left, top, dim;
    private final int[][] ground;
    /** What stands on it: {i, j, height in eighths of a texel, the top's colour, the sides'}. */
    private final List<int[]> texels = new ArrayList<>();

    /** A wall of rock {@code blocks} wide and {@code high} blocks high, seen from side {@code side} of its blocks. */
    Preview(int side, double left, double top, int blocks, int high, int scale, double dim) {
        this.side = side;
        this.left = left;
        this.top = top;
        this.scale = scale;
        this.dim = dim;
        w = 16 * blocks;
        h = 16 * high;
        ground = new int[w][h];
        for (int i = 0; i < w; i++) {
            for (int j = 0; j < h; j++) {
                ground[i][j] = grey(stone(i, j) * WALL * dim);
            }
        }
    }

    /** The open way behind the wall's plane, from block (a, b) to (a2, b2) of the picture: dark. */
    Preview hole(int a, int b, int a2, int b2) {
        for (int i = 16 * a; i < 16 * a2; i++) {
            for (int j = 16 * b; j < 16 * b2; j++) {
                ground[i][j] = 0x050506;
            }
        }
        return this;
    }

    /** A tile as it stands in {@code high} and {@code look}. */
    Preview add(Tile tile, float[] high, int[] look) {
        double[] p = new double[3];
        for (int c = 0; c < 256; c++) {
            if (look[c] < 0) {
                continue;
            }
            tile.point((c & 15) + 0.5, (c >> 4) + 0.5, 0, p);
            int i = (int) Math.floor((across(p) - left) * 16), j = (int) Math.floor((top - p[1]) * 16);
            if (i < 0 || j < 0 || i >= w || j >= h) {
                continue;
            }
            int l = look[c], sprite = Poses.SPRITE[l];
            double tone = Poses.TONE[l] * (Poses.GLOWS[l] ? 1 : dim);
            int rgb = sprite < 0 ? grey(stone(i, j) * WALL) : SPRITES[sprite][c];
            texels.add(new int[]{i, j, Math.round(high[c] * 8), scaled(rgb, tone), scaled(rgb, tone * SIDE)});
        }
        return this;
    }

    BufferedImage image() {
        BufferedImage image = new BufferedImage(w * scale, h * scale, BufferedImage.TYPE_INT_RGB);
        for (int i = 0; i < w; i++) {
            for (int j = 0; j < h; j++) {
                square(image, i * scale, j * scale, ground[i][j]);
            }
        }
        // The low ones first; each smeared from its foot to its top, which leaves its left and upper sides showing.
        texels.sort(Comparator.comparingInt((int[] t) -> t[2]).thenComparingInt(t -> t[0] + t[1]));
        for (int[] t : texels) {
            int shift = (int) Math.round(t[2] / 8.0 * SLANT * scale);
            for (int k = 0; k < shift; k++) {
                square(image, t[0] * scale + k, t[1] * scale + k, t[4]);
            }
            square(image, t[0] * scale + Math.max(0, shift), t[1] * scale + Math.max(0, shift), t[3]);
        }
        return image;
    }

    private void square(BufferedImage image, int x, int y, int rgb) {
        for (int a = 0; a < scale; a++) {
            for (int b = 0; b < scale; b++) {
                if (x + a >= 0 && y + b >= 0 && x + a < image.getWidth() && y + b < image.getHeight()) {
                    image.setRGB(x + a, y + b, rgb);
                }
            }
        }
    }

    /** How far along the plane a point lies, left to right as seen from in front. */
    private double across(double[] p) {
        return switch (side) {
            case 3 -> p[0];
            case 2 -> -p[0];
            case 4 -> p[2];
            default -> -p[2];
        };
    }

    /** Stone's brightness at a texel, 0 to 1: its grey noise, the same in every block. */
    private static double stone(int i, int j) {
        return (118 + 26 * Tile.unit(i & 15, j & 15, 99) + 8 * Tile.unit((i & 15) / 3, (j & 15) / 2, 98)) / 255;
    }

    private static int grey(double v) {
        int g = (int) Math.max(0, Math.min(255, Math.round(255 * v)));
        return g << 16 | g << 8 | g;
    }

    private static int scaled(int rgb, double tone) {
        return (int) Math.min(255, (rgb >> 16 & 255) * tone) << 16 | (int) Math.min(255, (rgb >> 8 & 255) * tone) << 8
                | (int) Math.min(255, (rgb & 255) * tone);
    }

    /** The looks' own textures, as the mod has them. */
    private static int[][] sprites() {
        int[][] all = new int[Poses.TEXTURES.length][256];
        for (int s = 0; s < all.length; s++) {
            try {
                BufferedImage image = ImageIO.read(new File("src/main/resources/assets/tremor/textures/block/"
                        + Poses.TEXTURES[s] + ".png"));
                for (int c = 0; c < 256; c++) {
                    all[s][c] = image.getRGB(c & 15, c >> 4) & 0xFFFFFF;
                }
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        }
        return all;
    }

    /** Pictures side by side (a row), or one under another, with a gap. */
    static BufferedImage join(List<BufferedImage> images, boolean row) {
        int gap = 8, w = 0, h = 0;
        for (BufferedImage image : images) {
            w = row ? w + image.getWidth() + gap : Math.max(w, image.getWidth());
            h = row ? Math.max(h, image.getHeight()) : h + image.getHeight() + gap;
        }
        BufferedImage all = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        int at = 0;
        for (BufferedImage image : images) {
            all.getGraphics().drawImage(image, row ? at : 0, row ? 0 : at, null);
            at += (row ? image.getWidth() : image.getHeight()) + gap;
        }
        return all;
    }

    static void write(BufferedImage image, String name) throws IOException {
        File out = new File("build/parts-preview/" + name + ".png");
        out.getParentFile().mkdirs();
        ImageIO.write(image, "png", out);
    }
}
