package tremor.client.lair;

import java.util.IdentityHashMap;
import java.util.Map;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.neoforged.neoforge.client.event.CustomizeGuiOverlayEvent;
import tremor.core.lair.Grip;
import tremor.core.lair.RaidRules;

/**
 * The raid's bar (the owner, 2026-11-22: a progress bar for the lair once it is touched, that shows it well when
 * something is mended or fed back; striking, not cheap, in the mod's own look; then: not so even, and mending the
 * other way, left to right): the server's boss bar of a raid ({@code tremor.lair.WorldLairs#bar}) drawn in its place
 * as the grip itself, in hard pixels on the bar's own grid and the veins' own colours. A ragged cord of the heart's
 * flesh, thicker and thinner along it, lighter on top and darker under, its own for each lair; a piece of it for each
 * finger of the grip, torn notches between, the cord the longer the more fingers ({@link #STRETCH}). A finger's crack
 * runs through its piece as down the finger, its points bursting into black from the piece's right end (the tip) on,
 * the one to strike lit by the heart and splitting as it is struck; so what stands is on the left, as vanilla's bars,
 * and what is mended grows back left to right, lit and darkening. A finger broken away is dead ash, darker than the flesh (the owner: a broken one's grey was too bright),
 * crumbled away only the dark; breaking away, its pixels die out into ash one by one; fed back, it comes out of the
 * ash from the left, each pixel sorting through the looks before it settles. Never one flat colour (the owner: the
 * flashes were all one tone). With each beat of the heart its light runs out through the flesh from the middle, a
 * shade lighter and the veins lit, and the cord swells a pixel where it passes. Each end curls up into a claw. The
 * whole bar breathes up and down as the hollow's marks, drops into place as the raid begins and, at its end, drifts
 * up and fades as one. Render thread.
 */
public final class LairBar {
    private static final String KEY = "tremor.lair.bar";
    /** The bar's box (vanilla's is 182 by 5; the rows past 5 go below vanilla's spacing) and the cord's middle row. */
    private static final int W = 182, H = 9, MID = 4;
    /**
     * Each finger's stretch of the cord (pixels): the grip's own four fill vanilla's width, a grip grown stronger
     * makes it longer (the owner, 2026-11-27); never shorter than vanilla's, nor wider than this share of the screen.
     */
    private static final int STRETCH = 45;
    private static final double MOST = 0.6;
    /** Pixels under vanilla's place: at the top of its breath its title touched the screen's edge (the owner, 2026-11-26). */
    private static final int DOWN = 3;
    /** The veins' own colours (lair_vein, its dim and lit looks), the oil's black, a stone claw's grey: dark to light. */
    private static final int[] FLESH = {0x1e060a, 0x2c080e, 0x3a0a12, 0x4a0e18},
            DIM = {0x4a0e18, 0x5c141e, 0x6e1620, 0x8c1e28},
            LIT = {0x8c1e28, 0xb02834, 0xd64642, 0xe86e5c},
            OIL = {0x030304, 0x050507, 0x07070a, 0x0a0a0e},
            ASH = {0x111012, 0x161518, 0x1c1a1e, 0x221f24};
    private static final int RIM = 0x0b0809;
    /** A beat's light runs out from the middle this fast (pixels a tick), this long a tail (pixels); it swells the
     * cord within SWELL pixels behind its front. */
    private static final double BEAT_SPEED = 9, BEAT_TAIL = 14, SWELL = 6;
    /** How long a mend, a finger fed back and one breaking away show (ticks); the bar's coming in and going out. */
    private static final double MEND_TICKS = 14, REVIVE_TICKS = 18, BREAK_TICKS = 18, FADE_IN = 10, FADE_OUT = 30;
    /** The cord thins to a point over this many pixels at each end (the owner: its ends were cut off square), and goes
     * this far up the screen as it fades out at the raid's end (the owner, 2026-11-22). */
    private static final double TAPER = 7, RISE = 14;
    /*
     * Going, the whole bar drifts up and fades as one, eased in and out (the owner, 2026-11-22: not a wave from the
     * middle out, just smoothly). It breathes up and down as the hollow's marks do and drops into place with their
     * spring (tremor.client.NoticeMotion).
     */
    /**
     * A claw at each end, the cord's tip curling up (the owner: not just thinner, a pixel claw of the grip): its rows
     * from the top, '#' flesh, '+' its lit point; the right one as drawn, joined at its bottom left to the cord's end,
     * the left one mirrored.
     */
    private static final String[] CLAW = {
            "....+.",
            "....##",
            ".....#",
            "....##",
            "..###.",
            "###...",
            "##....",
    };

    /** What a lair's bar keeps between frames: how each finger stood, and when it last changed and how. */
    private static final class State {
        final int more;
        final int[] points;
        final double[] health, changedAt, from;
        final boolean[] gone;
        double firstAt = Double.NaN, endAt = Double.NaN;

        State(int more, int[] points) {
            this.more = more;
            this.points = points;
            int n = points.length;
            health = new double[n];
            changedAt = new double[n];
            from = new double[n];
            gone = new boolean[n];
            java.util.Arrays.fill(changedAt, -1e9);
            java.util.Arrays.fill(health, -1); // not seen yet: no change to show
        }
    }

    private static final Map<WorldLairClient.Known, State> STATES = new IdentityHashMap<>();

    /** Whether this client has drawn {@code known}'s raid bar (its heart was touched), for the hints. */
    static boolean raided(WorldLairClient.Known known) {
        return STATES.containsKey(known);
    }

    private LairBar() {
    }

    /** A boss bar is drawn: ours is drawn here instead, with its name over it as vanilla's. */
    static void onBossBar(CustomizeGuiOverlayEvent.BossEventProgress event) {
        if (!(event.getBossEvent().getName().getContents() instanceof TranslatableContents t) || !KEY.equals(t.getKey())) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            return;
        }
        WorldLairClient.Known known = null;
        for (WorldLairClient.Known k : WorldLairClient.KNOWN.values()) {
            if (k.level == mc.level && k.near(mc.player.getX(), mc.player.getY(), mc.player.getZ(), 24)) {
                known = k;
                break;
            }
        }
        if (known == null) {
            return; // not one this client knows: vanilla's bar
        }
        event.setCanceled(true);
        event.setIncrement(event.getIncrement() + H - 5 + DOWN);
        STATES.keySet().removeIf(k -> k.level != mc.level || !WorldLairClient.KNOWN.containsValue(k));
        State state = STATES.get(known);
        if (state == null || state.more != known.more) { // its grip grew a finger, or came back as its own
            java.util.List<Grip.Finger> fingers = Grip.fingers(known.shape(), known.seed, known.more);
            int[] points = new int[fingers.size()];
            for (int f = 0; f < points.length; f++) {
                points[f] = Math.max(1, fingers.get(f).points().size());
            }
            state = new State(known.more, points);
            STATES.put(known, state);
        }
        double now = mc.level.getGameTime() + event.getPartialTick().getGameTimeDeltaPartialTick(false);
        tremor.client.Hints.show(event.getBossEvent().getProgress() <= 0.001F ? "escape" : "raid");
        draw(event.getGuiGraphics(), mc.font, event.getX(), event.getY() - 2 + DOWN, known, state, now,
                event.getBossEvent().getName(), event.getBossEvent().getProgress() <= 0.001F);
    }

    /** The bar of {@code known} with its name; {@code ending}: the server says the raid is over (its progress at 0). */
    private static void draw(GuiGraphics g, Font font, int x, int y, WorldLairClient.Known known, State s, double now,
                             Component name, boolean ending) {
        long bits = known.gripState, seed = known.seed;
        int n = s.points.length;
        int width = Math.max(W, Math.min(2 + n * STRETCH, (int) (g.guiWidth() * MOST)));
        x += (W - width) / 2; // centred where vanilla's bar is
        boolean allGone = true;
        for (int f = 0; f < n; f++) {
            boolean gone = Grip.gone(bits, f);
            double health = health(bits, f, s.points[f]);
            allGone &= gone;
            if (s.health[f] >= 0 && (health != s.health[f] || gone != s.gone[f])) {
                s.from[f] = s.health[f];
                s.changedAt[f] = now;
            }
            s.health[f] = health;
            s.gone[f] = gone;
        }
        if (Double.isNaN(s.firstAt)) {
            s.firstAt = now;
        }
        s.endAt = ending || allGone ? Double.isNaN(s.endAt) ? now : s.endAt : Double.NaN;
        // It goes once the last finger's pixels have died out (they would go unseen under its fading).
        double gone = Double.isNaN(s.endAt) ? 0 : Math.max(0, Math.min(1, (now - s.endAt - BREAK_TICKS) / FADE_OUT));
        double alpha = Math.min(1, (now - s.firstAt) / FADE_IN);
        if (alpha <= 0.02 || gone >= 1) {
            return;
        }
        // The whole bar breathes up and down as the hollow's marks, after dropping into place with their spring.
        double in = Math.min(1, (now - s.firstAt) / tremor.client.NoticeMotion.IN);
        g.pose().pushPose();
        g.pose().translate(0, (float) (tremor.client.NoticeMotion.breath(now) - 3 * (1 - tremor.client.NoticeMotion.backOut(in))), 0);
        double went = going(gone);
        if (alpha * (1 - went) > 0.05) {
            int a0 = (int) Math.round(255 * alpha * (1 - went)) << 24;
            g.drawString(font, name, x + width / 2 - font.width(name) / 2,
                    y - 9 - (int) Math.round(RISE * went), 0xFFFFFF | a0); // clear of the cord's lumps
        }
        double sinceBeat = known.sinceBeat(now), middle = width / 2.0;
        // Where each finger's piece starts along the cord (its notch before it).
        int inner = width - 2;
        int[] start = new int[n + 1];
        for (int f = 0; f < n; f++) {
            start[f + 1] = start[f] + inner / n + (f < inner % n ? 1 : 0);
        }
        int a = (int) Math.round(255 * alpha * (1 - went)) << 24, yc = y - (int) Math.round(RISE * went);
        for (int c = 0; c < width; c++) {
            double behind = sinceBeat * BEAT_SPEED - Math.abs(c + 0.5 - middle);
            if (c == 0 || c == width - 1) {
                claw(g, x + c, yc, c == 0, a, behind, seed);
                continue;
            }
            // The cord's own ragged thickness here, thinning toward the claws at either end and as it goes; a pixel
            // more where a beat's light is passing.
            double taper = Math.min(1, Math.min(c, width - 1 - c) / TAPER) * (1 - 0.6 * went);
            int swell = behind >= 0 && behind < SWELL ? 1 : 0;
            int top = MID - (int) Math.round((2 + lump(seed, c, 0) + swell) * taper);
            int bottom = MID + (int) Math.round((2 + lump(seed, c, 1) + swell) * taper);
            for (int v = Math.max(0, top - 1); v <= Math.min(H - 1, bottom + 1); v++) {
                boolean edge = v < top || v > bottom;
                int colour;
                if (edge) {
                    colour = RIM;
                } else {
                    int u = c - 1, f = 0;
                    while (f < n - 1 && u >= start[f + 1]) {
                        f++;
                    }
                    // A torn notch between two pieces, wandering a pixel either way row by row.
                    int notch = f < n - 1 ? start[f + 1] + (int) (mix(seed + 13L * f, v, 0) % 3) - 1 : Integer.MAX_VALUE;
                    int before = f > 0 ? start[f] + (int) (mix(seed + 13L * (f - 1), v, 0) % 3) - 1 : Integer.MIN_VALUE;
                    if (u == notch || u == before) {
                        colour = mix(seed + 5L * c, v, 3) % 4 == 0 ? FLESH[0] : RIM; // torn: a thread of flesh across
                    } else {
                        if (u < before) {
                            f--; // the notch wandered right: this column is still the piece before's
                        }
                        int w = start[f + 1] - start[f];
                        colour = flesh(f, (u - start[f] + 0.5) / w, u - start[f], w, c, v, v == top, v == bottom, bits,
                                s, now, behind, seed);
                    }
                }
                g.fill(x + c, yc + v, x + c + 1, yc + v + 1, colour | a);
            }
        }
        g.pose().popPose();
    }

    /**
     * A claw at an end of the cord, its bottom joined to the cord's last column at {@code (cx, y)}: the left one
     * mirrored; lit a shade as a beat's light reaches it.
     */
    private static void claw(GuiGraphics g, int cx, int y, boolean left, int a, double behind, long seed) {
        int rows = CLAW.length, cols = CLAW[0].length();
        boolean lit = behind >= 0 && behind < BEAT_TAIL;
        for (int r = 0; r < rows; r++) {
            for (int k = 0; k < cols; k++) {
                char ch = CLAW[r].charAt(k);
                int px = left ? cx - k : cx + k, py = y + MID + 2 - rows + r;
                if (ch == '.') {
                    // The rim round it: a dark pixel beside one of its own.
                    boolean by = false;
                    for (int[] d : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                        int rr = r + d[1], kk = k + d[0];
                        by |= rr >= 0 && rr < rows && kk >= 0 && kk < cols && CLAW[rr].charAt(kk) != '.';
                    }
                    if (by) {
                        g.fill(px, py, px + 1, py + 1, RIM | a);
                    }
                    continue;
                }
                int shade = (int) (mix(seed + (left ? 1 : 2), k, r) & 3);
                int colour = ch == '+' ? LIT[2 + (shade & 1)] : lit ? DIM[shade] : r < 2 ? DIM[shade >> 1] : FLESH[shade];
                g.fill(px, py, px + 1, py + 1, colour | a);
            }
        }
    }

    /** A pixel's look flicking through the palettes, two ticks a look, as flesh comes back (its own pace by hash). */
    private static int shuffled(long hash, double now) {
        long k = mix(hash, (int) Math.floor(now / 2), 1);
        int[][] looks = {LIT, DIM, FLESH, DIM};
        return looks[(int) (k & 3)][(int) (k >>> 2 & 3)];
    }

    /** How much of finger {@code f} stands (1 whole, 0 broken away): its points not burst, the lit one's cracking off. */
    private static double health(long bits, int f, int points) {
        if (Grip.gone(bits, f)) {
            return 0;
        }
        int burst = 0;
        for (int i = 0; i < points; i++) {
            burst += Grip.look(bits, f, i) == Grip.BURST ? 1 : 0;
        }
        return Math.max(0, 1 - (burst + Grip.cracked(bits, f) / (double) RaidRules.CRACKED) / points);
    }

    /**
     * One pixel of finger {@code f}'s piece: {@code along} its share from the left (the foot; the tip is the right),
     * {@code u} its column in the piece of {@code w}, {@code v} its row, on the cord's top or bottom row; {@code behind}
     * how far behind a beat's light front it is (pixels).
     */
    private static int flesh(int f, double along, int u, int w, int c, int v, boolean topRow, boolean bottomRow,
                             long bits, State s, double now, double behind, long seed) {
        int points = s.points[f];
        boolean gone = s.gone[f];
        double since = now - s.changedAt[f];
        long hash = mix(seed + 31L * f, u, v);
        int shade = (int) (hash & 3);
        if (gone) {
            int colour = Grip.crumbled(bits, f) ? OIL[shade]
                    : mix(seed + 3L * f, u / 2, v) % 7 == 0 ? OIL[shade] // the ash cracked through
                    : (hash >>> 24) % 41 == 0 ? FLESH[1] // an ember of the flesh left in it
                    : ASH[topRow ? 3 : bottomRow ? 0 : shade];
            if (since < BREAK_TICKS) {
                // Breaking away, its flesh goes out pixel by pixel (the owner: as the pixels die out, not a flash):
                // each flicks through the looks a moment and is ash, at its own time.
                double dies = (hash >>> 16) % 1000 / 1000.0 * (BREAK_TICKS - 4);
                colour = since < dies ? FLESH[shade] : since < dies + 4 ? shuffled(hash, now) : colour;
            }
            return colour;
        }
        double torn = ((int) (mix(seed + 11L * f, v, 5) % 3) - 1) * 0.6 / w; // each point's edge ragged row by row
        int i = Math.max(0, Math.min(points - 1, (int) ((1 - along - torn) * points))); // its points from the tip, right
        int look = Grip.look(bits, f, i);
        int colour;
        if (look == Grip.BURST) {
            colour = (hash >>> 8 & 3) == 0 ? OIL[shade] : FLESH[0]; // burst: torn dark flesh, black through it
        } else {
            // Flesh, lighter on top and darker under, a vein wandering through it; the crack where it has run.
            int vein = MID + (int) Math.round(Math.sin(u * 0.55 + f * 1.7) * 1.4);
            int vein2 = MID + 1 + (int) Math.round(Math.sin(u * 0.31 + f * 2.3 + 1.1) * 1.6);
            colour = topRow ? DIM[shade >> 1] : bottomRow ? FLESH[shade >> 1] : v == vein ? DIM[shade]
                    : v == vein2 ? FLESH[3] : (hash >>> 20) % 23 == 0 ? OIL[shade] : FLESH[shade]; // a fainter vein, pores
            if (topRow && mix(seed, c - (int) Math.floor(now / 6), 77) % 41 == 0) {
                colour = LIT[2 + (shade & 1)]; // a wet glint creeping along the top
            }
            int crackAt = (int) ((1 - (i + 0.5) / points) * w), wander = (int) (mix(seed + 7L * f, i, v) % 3) - 1;
            if (look != Grip.WHOLE && u == crackAt + wander) {
                colour = look == Grip.LIT ? LIT[Math.min(3, 1 + shade / 2 + (behind >= 0 && behind < 4 ? 1 : 0))]
                        : DIM[2 + (shade & 1)];
            } else if (look == Grip.LIT && Math.abs(u - crackAt - wander) == 1) {
                // The heart's light round the one to strike; struck half through, the crack splits wider.
                colour = Grip.cracked(bits, f) * 2 >= RaidRules.CRACKED ? LIT[shade & 1] : DIM[3];
            }
            if (behind >= 0 && behind < BEAT_TAIL && look != Grip.LIT) { // a beat's light passing through the flesh
                double near = 1 - behind / BEAT_TAIL;
                boolean veinHere = v == vein;
                colour = near > 0.66 ? veinHere ? LIT[shade & 1] : DIM[shade] : near > 0.33 ? veinHere ? DIM[3] : DIM[shade >> 1]
                        : FLESH[Math.min(3, shade + 1)];
            }
        }
        // Flesh coming back (the owner: as if its textures were sorted through): each pixel flicks through the looks
        // and settles at its own moment; fed back, from the left on, out of the ash; mended, the mended part.
        double jitter = (hash >>> 16) % 1000 / 1000.0;
        if (s.from[f] == 0 && since < REVIVE_TICKS) {
            double settle = (along * 0.7 + 0.3 * jitter) * REVIVE_TICKS;
            return since < settle - 5 ? ASH[shade] : since < settle ? shuffled(hash, now) : colour;
        }
        if (s.health[f] > s.from[f] && since < MEND_TICKS && along >= s.from[f] - 0.5 / w && along < s.health[f]) {
            return since < jitter * MEND_TICKS ? shuffled(hash, now) : colour;
        }
        return colour;
    }

    /** How far the bar has gone, {@code gone} of the way (0..1), eased in and out. */
    private static double going(double gone) {
        double t = Math.max(0, Math.min(1, gone));
        return t * t * t * (t * (6 * t - 15) + 10);
    }

    /** How far the cord bulges at column {@code c} on side {@code side} (0 or 1 pixels): smooth, its own for the lair. */
    private static int lump(long seed, int c, int side) {
        int cell = Math.floorDiv(c, 7);
        double t = (c - cell * 7) / 7.0, e = t * t * (3 - 2 * t);
        double a = mix(seed + side, cell, 99) % 1000 / 1000.0, b = mix(seed + side, cell + 1, 99) % 1000 / 1000.0;
        return a + (b - a) * e > 0.55 ? 1 : 0;
    }

    /** A pixel's own number, the same every frame. */
    private static long mix(long seed, int u, int v) {
        long z = seed * 0x9E3779B97F4A7C15L + u * 0xBF58476D1CE4E5B9L + v * 0x94D049BB133111EBL;
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return (z ^ (z >>> 31)) & Long.MAX_VALUE;
    }
}
