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
 * A mock for the owner to choose the look of the Depth scene's skip button by (2026-11-26: unobtrusive, bottom right,
 * held to skip): four ways at once, each filling as the key is held. 1, a pixel key cap whose one-pixel outline fills
 * round it; 2, the same, its outline a ragged cord of the lair's flesh creeping round; 3, "[Q] Пропустить" whose
 * letters light one by one; 4 (his own), the same words with the outline round "[Q]" filling. Shown only by the dev
 * switch {@code probe skipmock-on} (or {@code skipmock-<percent>} held at that fill); nothing of it is in play.
 */
public final class SkipMock {
    /** Shown at all; the fill held (0..1), or below 0 to fill over and over. */
    static boolean shown;
    static double held = -1;
    private static final String KEY = "Q", WORD = "Пропустить";
    private static final int[] FLESH = {0xFF2C080E, 0xFF3A0A12, 0xFF4A0E18, 0xFF6A1622};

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
        int right = g.guiWidth() - 6, y = g.guiHeight() - 4 * 22 - 8;
        for (int way = 0; way < 4; way++, y += 22) {
            g.drawString(font, String.valueOf(way + 1), right - 112, y + 3, 0xFF606060, false);
            int x = right - 100;
            switch (way) {
                case 0 -> {
                    cap(g, font, x, y);
                    outline(g, x - 2, y - 2, 17, 17, fill, 0xFFFFFFFF);
                    g.drawString(font, WORD, x + 20, y + 3, 0xFFA0A0A0, true);
                }
                case 1 -> {
                    cap(g, font, x, y);
                    cord(g, x - 3, y - 3, 19, 19, fill);
                    g.drawString(font, WORD, x + 20, y + 3, 0xFFA0A0A0, true);
                }
                case 2 -> {
                    String text = "[" + KEY + "] " + WORD;
                    int lit = (int) Math.floor(fill * text.length()), cx = x;
                    for (int i = 0; i < text.length(); i++) {
                        String c = String.valueOf(text.charAt(i));
                        g.drawString(font, c, cx, y + 3, i < lit ? 0xFFFFFFFF : 0xFF808080, true);
                        cx += font.width(c);
                    }
                }
                default -> {
                    String key = "[" + KEY + "]";
                    g.drawString(font, key + " " + WORD, x, y + 3, 0xFFA0A0A0, true);
                    outline(g, x - 2, y, font.width(key) + 3, 12, fill, 0xFFFFFFFF);
                }
            }
        }
    }

    /** A vanilla-like key cap, 13 by 13, with the key's letter. */
    private static void cap(GuiGraphics g, Font font, int x, int y) {
        g.fill(x, y, x + 13, y + 13, 0xFF1E1E1E);
        g.fill(x + 1, y + 1, x + 12, y + 12, 0xFF8B8B8B);
        g.fill(x + 1, y + 1, x + 12, y + 2, 0xFFC6C6C6);
        g.fill(x + 1, y + 1, x + 2, y + 12, 0xFFC6C6C6);
        g.fill(x + 1, y + 11, x + 12, y + 12, 0xFF555555);
        g.fill(x + 11, y + 1, x + 12, y + 12, 0xFF555555);
        g.drawString(font, KEY, x + 7 - font.width(KEY) / 2, y + 3, 0xFF202020, false);
    }

    /** The one-pixel outline of the w by h box at x, y lit clockwise from its top left as far as {@code fill}. */
    private static void outline(GuiGraphics g, int x, int y, int w, int h, double fill, int color) {
        int total = 2 * (w + h) - 4, lit = (int) Math.round(fill * total);
        for (int i = 0; i < lit; i++) {
            int[] p = around(x, y, w, h, i);
            g.fill(p[0], p[1], p[0] + 1, p[1] + 1, color);
        }
    }

    /** A ragged cord of flesh, two pixels thick, creeping clockwise round the box as far as {@code fill}. */
    private static void cord(GuiGraphics g, int x, int y, int w, int h, double fill) {
        int total = 2 * (w + h) - 4, lit = (int) Math.round(fill * total);
        for (int i = 0; i < lit; i++) {
            int[] p = around(x, y, w, h, i);
            int hash = (i * 0x45D9F3B) ^ (i >>> 3) * 0x119DE1F3;
            int shade = FLESH[Math.floorMod(hash, FLESH.length)];
            g.fill(p[0], p[1], p[0] + 1, p[1] + 1, shade);
            if ((hash & 3) != 0) { // the inner pixel too, mostly: a cord, uneven
                int ix = p[0] + (p[0] == x ? 1 : p[0] == x + w - 1 ? -1 : 0);
                int iy = p[1] + (p[1] == y ? 1 : p[1] == y + h - 1 ? -1 : 0);
                g.fill(ix, iy, ix + 1, iy + 1, FLESH[Math.floorMod(hash >> 4, FLESH.length)]);
            }
        }
        if (fill >= 1) { // closed: it tightens a shade darker all round
            outline(g, x + 1, y + 1, w - 2, h - 2, 1, 0x60000000);
        }
    }

    /** The i-th pixel of the outline of the w by h box at x, y, clockwise from its top left. */
    private static int[] around(int x, int y, int w, int h, int i) {
        if (i < w) {
            return new int[]{x + i, y};
        }
        i -= w;
        if (i < h - 1) {
            return new int[]{x + w - 1, y + 1 + i};
        }
        i -= h - 1;
        if (i < w - 1) {
            return new int[]{x + w - 2 - i, y + h - 1};
        }
        i -= w - 1;
        return new int[]{x, y + h - 2 - i};
    }
}
