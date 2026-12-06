package tremor.client.hint;

import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.item.ItemStack;

/**
 * The look of a hint, look C of the mock (the owner, 2026-12-05: «C прям очень круто выглядит имхо. остальные слишком
 * дешево»): vanilla's icon of what does it in a ring of segments, a segment a strike, lit as the strikes land, the next
 * one blinking and the ring throbbing a pixel out to the strikes' quickest beat; flat pixels at the GUI's own pixel in
 * the lair's colours (oil, the flesh dark to lit, lair_grip_lit's brightest), no glow. Mended after the mock: it sits
 * beside the spot with a short tail pointing at it, so the spot itself stays in sight; a plate of oil lies under the
 * whole ring and the empty segments are of mid flesh, so they read on dark flesh too; the bare fist is drawn in
 * vanilla's own manner (an outline a shade darker than the skin, lit from the top left, a pixel's grain). Things to
 * throw come in turn, sliding through the ring. A place to
 * go has a mark of its own. It comes in with its segments built round one by one and its icon risen from below.
 */
final class HintDraw {
    /** The lair's own colours: oil, the flesh dark to lit, its brightest (lair_vein, lair_vein_lit, lair_grip_lit). */
    static final int OIL = 0x07070A, OIL2 = 0x0E0E13, DARK2 = 0x4A0E18, EMPTY = 0x6E1A24, MID = 0x8C1E28, LIT = 0xD64642,
            LIT2 = 0xE86E5C, PALE = 0xFFB48C;
    /** The ring's inside and outside radius (GUI pixels): its colour three pixels wide; the hint's whole radius. */
    static final int R0 = 11, R1 = 14, RADIUS = R1 + 2;
    /** The ring throbs a pixel out once a beat (ticks: one player's strikes at their quickest, NestDrag.GAP). */
    private static final double BEAT = tremor.core.lair.NestDrag.GAP;
    /** Things to throw each show this long (ticks), sliding over to the next for the last few. */
    private static final double TURN = 30, SLIDE = 5;

    /** A bare fist from the front, knuckles up (O outline, H light, S skin, D shade, K the line between the fingers). */
    private static final String[] FIST = {
            "................",
            "................",
            "...OOOOOOOOOOO..",
            "..OHHKHHKHHKHSO.",
            "..OHSKHSKHSKSDO.",
            "..OSSKSSKSSKSDO.",
            "..OOOOOOOOOOODO.",
            "..OHHHHHHHSSDDO.",
            "..OHSSSSSSDSSDO.",
            "..OSDDDDDDOSSDO.",
            "...OSSSSSSSSDO..",
            "...OSSSSSSSDDO..",
            "....OSSSSSSDO...",
            "....OSSSSSDDO...",
            "....OOOOOOOOO...",
            "................"};
    /**
     * The mark of a place to go, drawn as vanilla's own (its world list's warning mark; the owner, 2026-12-05: «выглядит
     * неочень»): a bar two pixels wide, outlined, the brightest at its top darkening down, and its dot apart (O oil,
     * P the brightest, L lit, D the flesh's lit).
     */
    private static final String[] GO = {
            "................",
            ".......OO.......",
            "......OPPO......",
            "......OPPO......",
            "......OPPO......",
            "......OPLO......",
            "......OLLO......",
            "......OLLO......",
            "......OLLO......",
            "......OLDO......",
            ".......OO.......",
            "................",
            ".......OO.......",
            "......OLLO......",
            "......OLDO......",
            ".......OO......."};

    /**
     * The key a hint asks for, on vanilla's own button sprite (point 6 of briefs/fixes-nests.md: of four looks side by
     * side, the cap of oil, this button, a small figure sneaking and the name alone in the ring, the button read best: it
     * is how the game's own controls show a key, so it reads as a key at once and in any language, and its grey stands
     * out on the dark flesh; the owner of the cap, 2026-12-05: «мне не нравится как выглядит»).
     */
    private static final net.minecraft.resources.ResourceLocation BUTTON =
            net.minecraft.resources.ResourceLocation.withDefaultNamespace("widget/button");

    private static final Canvas CANVAS = new Canvas();

    private HintDraw() {
    }

    /**
     * The hint with its middle at {@code x, y}, pointing at the spot {@code sx, sy}: {@code n} segments, {@code done}
     * of them lit ({@code flash}: the newest bright a moment after it landed), the icon of {@code icon} ({@code tool},
     * or {@code items} in turn) in it; {@code a}: how far it is in (0..1).
     */
    static void hint(GuiGraphics g, int x, int y, int sx, int sy, SpotHints.Icon icon, ItemStack tool, List<ItemStack> items,
                     int n, double done, double now, boolean flash, double a, int w, int h, String key, boolean steady) {
        int bump = flash ? 2 : now % BEAT < 1.5 ? 1 : 0, r0 = R0 + bump;
        plate(g, x, y, r0, a);
        ring(x, y, r0, n, done * n, now, flash, a, steady);
        tail(x, y, sx, sy, r0 + 3, a);
        net.minecraft.client.gui.Font font = Minecraft.getInstance().font;
        boolean fist = icon == SpotHints.Icon.TOOL && tool.isEmpty();
        if (fist || icon == SpotHints.Icon.GO) {
            sprite(fist ? FIST : GO, x - 8, y - 8, a, fist);
        }
        CANVAS.flush(g, a);
        if (icon == SpotHints.Icon.KEY) { // the key on vanilla's own button, as its controls show one, over the ring
            int bw = font.width(key) + 8, bh = 14;
            com.mojang.blaze3d.systems.RenderSystem.enableBlend();
            g.setColor(1, 1, 1, (float) a);
            g.blitSprite(BUTTON, x - bw / 2, y - bh / 2, bw, bh);
            g.setColor(1, 1, 1, 1);
            g.drawString(font, key, x - font.width(key) / 2, y - 3, Math.max(4, (int) Math.round(255 * a)) << 24 | 0xFFFFFF, true);
        }
        if (icon == SpotHints.Icon.TOOL && !tool.isEmpty()) {
            icon(g, tool, x - 8, y - 8, a);
        } else if (icon == SpotHints.Icon.THROW && !items.isEmpty()) {
            double turn = now / TURN;
            int i = (int) Math.floor(turn) % items.size(), j = (i + 1) % items.size();
            double slide = items.size() < 2 ? 0 : SpotHints.ease(SpotHints.clamp((turn - Math.floor(turn) - (1 - SLIDE / TURN)) / (SLIDE / TURN)));
            int off = (int) Math.round(16 * slide);
            if (a < 0.999) {
                icon(g, items.get(i), x - 8, y - 8, a);
            } else { // the one going sinks out of the ring's middle as the next comes down into it
                g.enableScissor(x - 8, y - 8, x + 8, y + 8);
                g.renderItem(items.get(i), x - 8, y - 8 + off);
                if (off > 0) {
                    g.renderItem(items.get(j), x - 8, y - 8 + off - 16);
                }
                g.disableScissor();
            }
        }
    }

    /** The plate of oil under the whole ring round {@code x, y} ({@code r0} its inside): the thing behind shows through
     * it a little. The canvas is left clear. */
    private static void plate(GuiGraphics g, int x, int y, int r0, double a) {
        CANVAS.clear();
        for (int dy = -r0 - 4; dy <= r0 + 3; dy++) {
            for (int dx = -r0 - 4; dx <= r0 + 3; dx++) {
                double ox = dx + 0.5, oy = dy + 0.5;
                if (ox * ox + oy * oy < (r0 + 3.5) * (r0 + 3.5)) {
                    CANVAS.put(x + dx, y + dy, OIL2, 0);
                }
            }
        }
        CANVAS.flush(g, a * 0.62);
        CANVAS.clear();
    }

    /**
     * A small mouse, its left button pressed (the owner, 2026-12-06: «мини мышку с кликом по нужной клавише»), in
     * vanilla's greys lit from the top left, the button in the ring's lit flesh (O oil, H light, S grey, D shade, L the
     * button, M its lower edge).
     */
    private static final String[] MOUSE = {
            ".OOOOOOO.",
            "OLLLOHHSO",
            "OLLLOHSSO",
            "OLLMOSSSO",
            "OOOOOOOOO",
            "OHSSSSSSO",
            "OHSSSSSSO",
            "OSSSSSSDO",
            "OSSSSSSDO",
            "OSSSSSDDO",
            ".OSSSDDO.",
            "..OOOOO.."};

    /**
     * The hint of a key held, not struck ({@link SpotHints.Spot#mouse}: the first meeting with the Depth's oil, time
     * standing till the lamp is held), its middle at {@code x, y}, pointing at the spot {@code sx, sy}: the ring of one,
     * lit as the moment to do it (it reads on the black oil, the dark one did not) and steady (no throb, no blink), the
     * tool in it, and the small mouse beside it on the right (over the ring its lit button was lost in the ring's own
     * colour), risen in from below as it eases in ({@code a}).
     */
    static void held(GuiGraphics g, int x, int y, int sx, int sy, ItemStack tool, double a) {
        plate(g, x, y, R0, a);
        ring(x, y, R0, 1, 1, 0, false, a, true);
        tail(x, y, sx, sy, R0 + 3, a);
        int size = MOUSE.length, from = size - (int) Math.round(size * a);
        for (int j = Math.max(0, from); j < size; j++) {
            for (int i = 0; i < MOUSE[j].length(); i++) {
                int c = switch (MOUSE[j].charAt(i)) {
                    case 'O' -> OIL;
                    case 'H' -> 0xECECEC;
                    case 'S' -> 0xC0C0C0;
                    case 'D' -> 0x8A8A8A;
                    case 'L' -> LIT2;
                    case 'M' -> LIT;
                    default -> -1;
                };
                if (c >= 0) {
                    CANVAS.put(x + R1 + 2 + i, y - 6 + j, c, 3); // beside the ring, a pixel clear of its outline
                }
            }
        }
        CANVAS.flush(g, a);
        icon(g, tool, x - 8, y - 8, a);
    }

    /**
     * The ring round {@code x, y} from {@code r0} out, 3 pixels of colour in an outline of oil: {@code n} segments from
     * the top round clockwise with a notch between each, those {@code filled} lit (the newest bright a moment after a
     * strike), the next blinking, the rest empty; built in segment by segment as it eases in ({@code build}).
     */
    private static void ring(int x, int y, int r0, int n, double filled, double now, boolean flash, double build, boolean steady) {
        int r1 = r0 + 3, newest = (int) Math.ceil(filled) - 1, shown = (int) Math.ceil(build * n);
        boolean blink = !steady && (long) Math.floor(now / 2.5) % 2 == 0;
        for (int dy = -r1 - 1; dy <= r1; dy++) {
            for (int dx = -r1 - 1; dx <= r1; dx++) {
                double ox = dx + 0.5, oy = dy + 0.5, d = Math.sqrt(ox * ox + oy * oy);
                if (d < r0 - 1 || d >= r1 + 1) {
                    continue;
                }
                double angle = Math.atan2(ox, -oy);
                if (angle < 0) {
                    angle += 2 * Math.PI;
                }
                double q = angle / (2 * Math.PI) * n, arc = 2 * Math.PI / n * d;
                int seg = Math.min(n - 1, (int) q);
                if (seg >= shown) {
                    continue;
                }
                double into = (q - seg) * arc;
                if (d < r0 || d >= r1 || n > 1 && (into < 0.8 || arc - into < 0.8)) {
                    CANVAS.put(x + dx, y + dy, OIL, 1);
                    continue;
                }
                int c;
                if (q < filled) {
                    c = flash && seg == newest ? PALE : d >= r1 - 1 && ox < 0 && oy < 0 ? PALE : d < r0 + 1 ? LIT : LIT2;
                } else if (seg == (int) filled) {
                    c = blink ? LIT2 : EMPTY; // the next to land
                } else {
                    c = d >= r1 - 1 && ox < 0 && oy < 0 ? MID : EMPTY;
                }
                CANVAS.put(x + dx, y + dy, c, 2);
            }
        }
    }

    /**
     * A short tail from the ring's outline ({@code r1} from {@code x, y}) toward the spot {@code sx, sy}: a wedge of
     * lit flesh in oil, joined to the ring and tapering to its tip a couple of pixels short of the spot, grown out as
     * the hint eases in. Drawn after the ring at its outline's layer, so it runs out of the ring's colour.
     */
    private static void tail(int x, int y, int sx, int sy, int r1, double a) {
        double ux = sx - x, uy = sy - y, len = Math.hypot(ux, uy), out = Math.min(5, len - r1 - 3) * a;
        if (out < 1) {
            return;
        }
        ux /= len;
        uy /= len;
        int box = r1 + 8;
        for (int dy = -box; dy <= box; dy++) {
            for (int dx = -box; dx <= box; dx++) {
                double ox = dx + 0.5, oy = dy + 0.5, along = ox * ux + oy * uy - r1, across = Math.abs(ox * uy - oy * ux);
                if (along < -0.5 || along > out + 1) {
                    continue;
                }
                double wide = 3.4 - 2.7 * Math.max(0, along) / (out + 1);
                if (across <= wide) {
                    CANVAS.put(x + dx, y + dy, across <= wide - 1 && along <= out ? LIT2 : OIL, 1);
                }
            }
        }
    }

    /** A sprite of {@link #FIST}'s or {@link #GO}'s letters at {@code x, y}, risen in from below as it eases in. */
    private static void sprite(String[] rows, int x, int y, double a, boolean skin) {
        int size = rows.length, from = size - (int) Math.round(size * a);
        for (int j = Math.max(0, from); j < size; j++) {
            for (int i = 0; i < rows[j].length(); i++) {
                int c = skin ? skin(rows[j].charAt(i), i, j) : mark(rows[j].charAt(i));
                if (c >= 0) {
                    CANVAS.put(x + i, y + j, c, 3);
                }
            }
        }
    }

    /** A pixel of the fist: vanilla's default skin's tones, each a little its own (as vanilla's pixels are). */
    private static int skin(char letter, int i, int j) {
        int grain = (i * 7 + j * 13) % 5 == 0 ? -1 : (i * 3 + j * 5) % 7 == 0 ? 1 : 0;
        int[] ramp = {0x5A3622, 0x7E5038, 0x9C6B53, 0xB4846D, 0xC99A80, 0xDDB197};
        int k = switch (letter) {
            case 'O' -> 0;
            case 'K' -> 1;
            case 'D' -> 2 + grain;
            case 'S' -> 3 + grain;
            case 'H' -> 4 + Math.max(0, grain);
            default -> -1;
        };
        return k < 0 ? -1 : ramp[Math.max(0, Math.min(5, k))];
    }

    private static int mark(char letter) {
        return switch (letter) {
            case 'O' -> OIL;
            case 'P' -> PALE;
            case 'L' -> LIT2;
            case 'D' -> LIT;
            default -> -1;
        };
    }

    /** Vanilla's item icon at {@code x, y}, risen into its place from below as it eases in. */
    private static void icon(GuiGraphics g, ItemStack stack, int x, int y, double a) {
        int up = (int) Math.round(16 * a);
        if (up <= 0) {
            return;
        }
        g.enableScissor(x, y + 16 - up, x + 16, y + 16);
        g.renderItem(stack, x, y);
        g.disableScissor();
    }

    /** The pixels of one shape before they are drawn, each once, a higher layer over a lower. */
    private static final class Canvas {
        /** Each GUI pixel: 0 untouched, else its layer + 1 in the top byte over its colour; the box touched. */
        private int[] grid = new int[0];
        private int w, h, x0, y0, x1, y1;

        void clear() {
            Minecraft mc = Minecraft.getInstance();
            int gw = mc.getWindow().getGuiScaledWidth(), gh = mc.getWindow().getGuiScaledHeight();
            if (gw != w || gh != h) {
                w = gw;
                h = gh;
                grid = new int[w * h];
            }
            x0 = y0 = Integer.MAX_VALUE;
            x1 = y1 = Integer.MIN_VALUE;
        }

        void put(int x, int y, int colour, int layer) {
            if (x < 0 || y < 0 || x >= w || y >= h) {
                return;
            }
            int i = y * w + x, was = grid[i];
            if (was == 0 || layer + 1 >= was >>> 24) {
                grid[i] = layer + 1 << 24 | colour;
                x0 = Math.min(x0, x);
                y0 = Math.min(y0, y);
                x1 = Math.max(x1, x);
                y1 = Math.max(y1, y);
            }
        }

        void flush(GuiGraphics g, double alpha) {
            if (x1 < x0) {
                return;
            }
            int a = Math.max(4, (int) Math.round(255 * SpotHints.clamp(alpha))) << 24;
            g.drawManaged(() -> { // one batch, a rectangle a run of one colour along a row
                for (int y = y0; y <= y1; y++) {
                    int row = y * w, run = -1, colour = 0;
                    for (int x = x0; x <= x1 + 1; x++) {
                        int c = x <= x1 ? grid[row + x] & 0xFFFFFF | (grid[row + x] == 0 ? -1 : 0) : -1;
                        if (x <= x1) {
                            grid[row + x] = 0;
                        }
                        if (c != colour || run < 0) {
                            if (run >= 0 && colour != -1) {
                                g.fill(run, y, x, y + 1, a | colour);
                            }
                            run = x;
                            colour = c;
                        }
                    }
                }
            });
            x0 = y0 = Integer.MAX_VALUE;
            x1 = y1 = Integer.MIN_VALUE;
        }
    }
}
