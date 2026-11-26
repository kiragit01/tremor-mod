package tremor.client.depth;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import tremor.Tremor;

/**
 * A mock for the owner to choose the look of the Depth scene's skip button by. His words (2026-11-26): its edge
 * overgrown by the lair's flesh as the key is held, not a thin straight cord; then not that big, ragged on the inside
 * as well as out, with volume (lit above and left, shadowed below and right). Three ways of growing at once, bottom right: A round it from its top left, B out of its four corners,
 * C up both sides from its bottom to meet at its top. Shown only by the dev switch {@code probe skipmock-on} (or
 * {@code skipmock-<percent>} held at that fill); nothing of it is in play.
 */
public final class SkipMock {
    /** Shown at all; the fill held (0..1), or below 0 to fill over and over. */
    static boolean shown;
    static double held = -1;
    private static final String KEY = "Q", WORD = "Пропустить";
    /** The key cap's side (gui pixels): between the first mock's 13 and the second's 20, too big. */
    private static final int CAP = 16;
    /** The flesh, darkest to lightest (the lair vein's own tones), and its blackest rim. */
    private static final int[] FLESH = {0xFF2C080E, 0xFF3A0A12, 0xFF4A0E18, 0xFF5E1420};
    private static final int RIM = 0xFF1A0508, LIT = 0xFF7A1C2A, SEAM = 0xFF240609;
    /** How long behind its front a stretch of flesh takes to swell to its whole thickness (a share of the fill). */
    private static final double SWELL = 0.18;

    private SkipMock() {
    }

    public static void onRegisterGuiLayers(RegisterGuiLayersEvent event) {
        event.registerAbove(VanillaGuiLayers.HOTBAR, ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "skip_mock"),
                SkipMock::render);
    }

    /** The dev switch: "on", "off" or a fill in percent to hold. */
    public static String dev(String what) {
        switch (what) {
            case "on" -> {
                shown = true;
                held = -1;
            }
            case "off" -> shown = false;
            default -> {
                shown = true;
                held = Math.max(0, Math.min(100, Integer.parseInt(what))) / 100.0;
            }
        }
        return "probe: skip mock " + (shown ? held < 0 ? "on, filling" : "at " + Math.round(held * 100) + " %" : "off");
    }

    private static void render(GuiGraphics g, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        if (!shown || mc.level == null) {
            return;
        }
        double fill = held >= 0 ? held : Math.min(1, (mc.level.getGameTime() % 60) / 45.0);
        Font font = mc.font;
        int right = g.guiWidth() - 8, y = g.guiHeight() - 3 * 28 - 6;
        for (int way = 0; way < 3; way++, y += 28) {
            int x = right - 96;
            g.drawString(font, String.valueOf((char) ('A' + way)), x - 16, y + 4, 0xFF606060, false);
            flesh(g, x, y, fill, way);
            cap(g, font, x, y);
            flesh(g, x, y, fill, way + 8); // the inner edge laid over the cap's border: overgrown, not around
            g.drawString(font, WORD, x + CAP + 8, y + 4, 0xFFA0A0A0, true);
        }
    }

    /** A vanilla-like key cap, CAP by CAP, with the key's letter. */
    private static void cap(GuiGraphics g, Font font, int x, int y) {
        g.fill(x, y, x + CAP, y + CAP, 0xFF1E1E1E);
        g.fill(x + 1, y + 1, x + CAP - 1, y + CAP - 1, 0xFF8B8B8B);
        g.fill(x + 1, y + 1, x + CAP - 1, y + 3, 0xFFC6C6C6);
        g.fill(x + 1, y + 1, x + 3, y + CAP - 1, 0xFFC6C6C6);
        g.fill(x + 1, y + CAP - 3, x + CAP - 1, y + CAP - 1, 0xFF555555);
        g.fill(x + CAP - 3, y + 1, x + CAP - 1, y + CAP - 1, 0xFF555555);
        g.drawString(font, KEY, x + CAP / 2 - font.width(KEY) / 2 + 1, y + CAP / 2 - 4, 0xFF202020, false);
    }

    /**
     * The flesh round the cap at x, y as far as {@code fill}, grown the given way (0 A, 1 B, 2 C; plus 8: only the
     * pixel it lays over the cap's own border). Each pixel of the cap's outline has a time the flesh reaches it; behind
     * its front it swells from nothing to its own thickness, two to four pixels, ragged outward by a hashed noise.
     */
    private static void flesh(GuiGraphics g, int x, int y, double fill, int way) {
        boolean over = way >= 8;
        way &= 7;
        int n = 4 * (CAP - 1);
        for (int i = 0; i < n; i++) {
            int[] p = edge(i);
            double reach = reach(way, p[0], p[1]);
            double age = (fill - reach) / SWELL;
            if (fill >= 1) {
                age = Math.max(age, 1);
            }
            if (age <= 0) {
                continue;
            }
            // One to two pixels out, now and then three (his word: the band came out far too big at two to four).
            int whole = 1 + (int) Math.round(1.2 * noise(i * 0.31 + way * 7.7)) + (hash(i, way, 1) % 9 == 0 ? 1 : 0);
            int thick = (int) Math.ceil(Math.min(1, age) * whole);
            int px = x + p[0], py = y + p[1], ox = p[2], oy = p[3];
            boolean lit = ox < 0 || oy < 0; // the top and left sides catch the light, the others are in shadow
            if (over) {
                // Over the cap itself, 0 to 1 pixel in, as it swells: its inner edge ragged too, a dark seam at it.
                int inner = thick < 2 ? 0 : hash(i, way, 5) % 2;
                for (int k = 0; k < inner + (thick >= 2 ? 1 : 0); k++) {
                    int qx = px - ox * k, qy = py - oy * k;
                    int color = k == inner ? SEAM : FLESH[lit ? 2 + hash(i, way, 6) % 2 : hash(i, way, 6) % 2];
                    g.fill(qx, qy, qx + 1, qy + 1, color);
                }
                continue;
            }
            for (int k = 1; k <= thick; k++) {
                int qx = px + ox * k, qy = py + oy * k;
                int tone = hash(i + 11 * k, way, 4) % 2;
                int color = k == thick ? RIM : lit ? (k == thick - 1 && hash(i, way, 3) % 3 == 0 ? LIT : FLESH[2 + tone])
                        : FLESH[tone];
                g.fill(qx, qy, qx + 1, qy + 1, color);
                if (ox != 0 && oy != 0) { // a corner: fill the two pixels beside the diagonal too, no holes
                    g.fill(qx - ox, qy, qx - ox + 1, qy + 1, color);
                    g.fill(qx, qy - oy, qx + 1, qy - oy + 1, color);
                }
            }
        }
    }

    /** When the flesh reaches the outline pixel (cx, cy) of the cap, a share of the whole fill, by the way it grows. */
    private static double reach(int way, int cx, int cy) {
        double s = CAP - 1, perimeter = 4 * s;
        return switch (way) {
            case 0 -> { // round from the top left, clockwise
                double along = cy == 0 ? cx : cx == s ? s + cy : cy == s ? 3 * s - cx : 4 * s - cy;
                yield along / perimeter;
            }
            case 1 -> { // out of the four corners towards the middles of the sides
                double fromCorner = cy == 0 || cy == s ? Math.min(cx, s - cx) : Math.min(cy, s - cy);
                yield fromCorner / (s / 2) * 0.85;
            }
            default -> { // up both sides from the bottom's middle, meeting in the top's middle
                if (cy == s) {
                    yield Math.abs(cx - s / 2) / s * 0.3;
                }
                if (cy == 0) {
                    yield 1 - Math.abs(cx - s / 2) / s * 0.3 - 0.15;
                }
                yield 0.15 + 0.7 * (s - cy) / s;
            }
        };
    }

    /** The i-th pixel of the cap's outline clockwise from its top left, with its outward direction. */
    private static int[] edge(int i) {
        int s = CAP - 1;
        if (i < s) {
            return new int[]{i, 0, i == 0 ? -1 : 0, -1};
        }
        i -= s;
        if (i < s) {
            return new int[]{s, i, 1, i == 0 ? -1 : 0};
        }
        i -= s;
        if (i < s) {
            return new int[]{s - i, s, i == 0 ? 1 : 0, 1};
        }
        i -= s;
        return new int[]{0, s - i, -1, i == 0 ? 1 : 0};
    }

    /** A smooth noise of t in 0..1: hashed values at whole steps, eased between. */
    private static double noise(double t) {
        int a = (int) Math.floor(t);
        double f = t - a, e = f * f * (3 - 2 * f);
        return (hash(a, 0, 9) % 1000) / 1000.0 * (1 - e) + (hash(a + 1, 0, 9) % 1000) / 1000.0 * e;
    }

    private static int hash(int a, int b, int c) {
        int h = a * 0x45D9F3B ^ b * 0x119DE1F3 ^ c * 0x27D4EB2D;
        h ^= h >>> 15;
        h *= 0x2C1B3C6D;
        h ^= h >>> 12;
        return h & 0x7FFFFFFF;
    }
}
