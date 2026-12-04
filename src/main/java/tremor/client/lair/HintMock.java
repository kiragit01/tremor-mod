package tremor.client.lair;

import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.neoforge.common.Tags;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import tremor.Tremor;
import tremor.config.TremorConfig;
import tremor.core.lair.NestDrag;

/**
 * MOCK, does not ship (the owner, 2026-12-04: «нужно сделать своего стиля подсказки ... иконку которая либо сразу
 * показывает предметы которыми можно рубить ... либо ближайший подходящий инструмент ... может вайба как в детройде
 * когда тебе надо кликнуть быстрее»): hints of where to strike and with what, three looks to choose from, at the
 * tentacles that hang a player (in their own view and a friend's by them) and at a hollow's seam once its player has
 * stood at it 5 s without cutting ({@code probe hint-a|b|c|off}; {@code hint-hand-on|off}: as if nothing carried cut).
 * A: a small cut mark where a strike lands (the tentacle's lump under the crosshair, else its middle where the gash
 * opens; the seam's edge a cut starts from, then where it has come to), a plate of the icons of what cuts it beside it.
 * B: a thin strip along the object's own curve, bright where strikes land, a segment a strike, filling as they land.
 * C: the nearest fitting tool carried (the hand if none) at the place to strike in a ring of segments, one a strike (3
 * with a tool, 8 bare, the seam's 2 to 4), filling as they land, the next blinking and the ring throbbing a pixel out
 * to the strikes' quickest beat. Flat pixels of the lair's own palette at the GUI's pixel and vanilla's item icons,
 * placed by world points smoothed over a few ticks and drawn in this frame's view, so they keep to the object and
 * never jitter; eased in and out. The setting {@code effects.hints} turns it off.
 */
public final class HintMock {
    /** 0: off; 1 A, 2 B, 3 C. */
    static int mode;
    private static boolean handOnly;

    /** Points follow where they are over about this long (ticks); a hint eases in or out over this long (ticks). */
    private static final double SMOOTH = 2.5, FADE = 8;
    /** Where a strike lands on a tentacle: its middle, where NestHold opens the gash (at 0.5, some 0.1 wide). */
    private static final double ZONE0 = 0.38, ZONE1 = 0.62, STRIP0 = 0.12, STRIP1 = 0.88;
    /** The seam's hint comes after so long (ticks) within so far of its middle (blocks), in sight; it goes beyond AWAY. */
    private static final int WAIT = 100, SEAM_POINTS = 9;
    private static final double NEAR = 4, AWAY = 6;
    /** Hinted within this far of the eyes (blocks; a friend strikes within 6 of the feet). */
    private static final double REACH = 6;
    /** The ring throbs a pixel out once a beat (ticks: the quickest one player's strikes count, NestDrag.GAP). */
    private static final double BEAT = NestDrag.GAP;
    /** The lair's own colours: oil, the flesh dark to lit, its brightest (lair_vein, lair_vein_lit, lair_grip_lit). */
    private static final int OIL = 0x07070A, OIL2 = 0x0E0E13, RIM = 0x1E060A, DARK = 0x3A0A12, DARK2 = 0x4A0E18,
            MID = 0x8C1E28, LIT = 0xD64642, LIT2 = 0xE86E5C, PALE = 0xFFB48C;
    private static final ItemStack[] CUT_TENTACLE = {new ItemStack(Items.SHEARS), new ItemStack(Items.IRON_SWORD),
            new ItemStack(Items.IRON_AXE)};
    private static final ItemStack[] CUT_SEAM = {new ItemStack(Items.IRON_SWORD), new ItemStack(Items.IRON_AXE)};
    private static final Object SEAM = new Object();
    /** A bare fist, vanilla's skin tones (O outline, L lit, S skin, D shade). */
    private static final String[] HAND = {
            "................",
            "................",
            "..OOOOOOOOOOOOO.",
            "..OLLOLLOLLOLLO.",
            "..OSSOSSOSSOSSO.",
            "..ODDODDODDODDO.",
            "..OOOOOOOOOOOOO.",
            "..OLLLLLLLSSSSO.",
            "..OSSSSSSSDSSSO.",
            "..ODDDDDDDOSSSO.",
            "...OSSSSSSSSSO..",
            "...OSSSSSSSSDO..",
            "....OSSSSSSDO...",
            "....OSSSSSSDO...",
            "....OOOOOOOOO...",
            "................"};

    private record Key(Object owner, int k) {
    }

    /** A tentacle or a seam hinted: its points (world) as fed and smoothed, how far it is through, eased in. */
    private static final class Track {
        double[] raw = new double[0], at, along = new double[0], size = new double[0], anchor;
        float[] sx = new float[0], sy = new float[0];
        boolean[] ok = new boolean[0];
        int n, side = -1, from, strikes, hits = -1, px = Integer.MIN_VALUE, py, plate = 1, slash = 1;
        long fed = -1;
        boolean want, seam, aimed, anchorOk;
        double through, shown, focus, struckAt = -1e9, ax, ay, far, tx = 1, ty;
    }

    private static final Map<Key, Track> TRACKS = new HashMap<>();
    private static final Matrix4f VIEW = new Matrix4f();
    private static final Vector4f P = new Vector4f();
    private static Vec3 from = Vec3.ZERO;
    private static org.joml.Vector3f look = new org.joml.Vector3f();
    private static long frame;
    private static double lastNow = Double.NaN;
    private static ClientLevel lastLevel;
    private static Track lastFocus;
    private static int stood, seamId = -1;
    private static boolean seamShowing;
    /** The cost: time spent this frame feeding (ns), then over so many frames drawn; pixels drawn. */
    private static long spent, costNanos, costFrames, costMost, costPixels;
    private static int pixels;

    private HintMock() {
    }

    public static boolean on() {
        return mode != 0;
    }

    public static String dev(String what) {
        if (what.startsWith("hand-")) {
            handOnly = what.endsWith("on");
            return "probe: hints as if nothing carried cut: " + handOnly;
        }
        int was = mode;
        mode = switch (what) {
            case "a" -> 1;
            case "b" -> 2;
            case "c" -> 3;
            case "off" -> 0;
            default -> throw new IllegalArgumentException("hint-a|b|c|off|hand-on|off");
        };
        if (was != mode) {
            logCost(was);
        }
        if (mode == 0) {
            TRACKS.clear();
            stood = 0;
            seamShowing = false;
        }
        return "probe: hints mock look " + "-ABC".charAt(mode);
    }

    public static void onRegisterGuiLayers(RegisterGuiLayersEvent event) {
        event.registerBelow(VanillaGuiLayers.CROSSHAIR, ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "hint_mock"),
                HintMock::render);
    }

    /** Each frame, before the lair draws: the view the hints are placed by. */
    static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_SOLID_BLOCKS) {
            frame++;
            VIEW.set(event.getProjectionMatrix()).mul(event.getModelViewMatrix());
            from = event.getCamera().getPosition();
        }
    }

    // ---- what is hinted ----

    /** NestHold's probe call each frame: tentacle {@code k} of {@code nest} as drawn ({x, y, z, size, .., along} a lump). */
    static void tentacle(LairNests.Nest nest, int k, List<double[]> lumps, double now) {
        if (mode == 0) {
            return;
        }
        long began = System.nanoTime();
        Track t = TRACKS.computeIfAbsent(new Key(nest, k), key -> new Track());
        int hits = NestDrag.hits(nest.hits, k), n = lumps.size();
        t.want = nest.freeAt < 0 && nest.drag != null && now - nest.holdAt >= nest.drag.hang() && hits < NestDrag.THROUGH;
        if (t.hits >= 0 && hits > t.hits) {
            t.struckAt = now;
        }
        t.hits = hits;
        t.through = hits / (double) NestDrag.THROUGH;
        size(t, n);
        for (int i = 0; i < n; i++) {
            double[] l = lumps.get(i);
            t.raw[3 * i] = l[0];
            t.raw[3 * i + 1] = l[1];
            t.raw[3 * i + 2] = l[2];
            t.along[i] = l[8];
            t.size[i] = l[3];
        }
        t.fed = frame;
        spent += System.nanoTime() - began;
    }

    /**
     * MembraneClient's probe call each tick: the nearest membrane not yet open ({@code id}; -1: none), its side edges at
     * the row a cut runs along ({@code low}, {@code high}), how far a cut has come across (0..1) from which edge
     * ({@code side} 0 low, 1 high, -1 none yet), how many full blows cross it, how far its middle is, whether in sight.
     */
    public static void seam(int id, Vec3 low, Vec3 high, double through, int side, int blows, double distance, boolean seen) {
        Minecraft mc = Minecraft.getInstance();
        if (mode == 0 || mc.level == null) {
            return;
        }
        Key key = new Key(SEAM, id);
        for (Map.Entry<Key, Track> e : TRACKS.entrySet()) {
            if (e.getValue().seam && !e.getKey().equals(key)) {
                e.getValue().want = false; // another membrane, or none
            }
        }
        if (id != seamId) {
            seamId = id;
            stood = 0;
            seamShowing = false;
        }
        if (id < 0) {
            return;
        }
        if (seamShowing) {
            seamShowing = distance <= AWAY;
        } else {
            stood = distance <= NEAR && seen && through <= 0 ? stood + 1 : 0; // a cut begun first: they know
            seamShowing = stood >= WAIT;
        }
        Track t = TRACKS.computeIfAbsent(key, k -> new Track());
        t.seam = true;
        t.want = seamShowing && seen;
        if (through > t.through + 1e-3) {
            t.struckAt = mc.level.getGameTime();
        }
        t.through = through;
        t.side = side;
        t.strikes = blows;
        size(t, SEAM_POINTS);
        for (int i = 0; i < SEAM_POINTS; i++) {
            double f = i / (SEAM_POINTS - 1.0);
            t.raw[3 * i] = low.x + (high.x - low.x) * f;
            t.raw[3 * i + 1] = low.y + (high.y - low.y) * f;
            t.raw[3 * i + 2] = low.z + (high.z - low.z) * f;
            t.along[i] = f;
        }
    }

    private static void size(Track t, int n) {
        if (t.n != n) {
            t.n = n;
            t.raw = new double[3 * n];
            t.along = new double[n];
            t.size = new double[n];
            t.sx = new float[n];
            t.sy = new float[n];
            t.ok = new boolean[n];
            t.at = null;
        }
    }

    // ---- drawing ----

    private static void render(GuiGraphics g, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (mc.level != lastLevel) {
            lastLevel = mc.level;
            TRACKS.clear();
        }
        if (mode == 0 || mc.level == null || player == null || mc.options.hideGui || !TremorConfig.CLIENT.hints.get()
                || TRACKS.isEmpty()) {
            spent = 0;
            return;
        }
        long began = System.nanoTime();
        pixels = 0;
        double now = mc.level.getGameTime() + delta.getGameTimeDeltaPartialTick(false);
        double dt = Double.isNaN(lastNow) ? 0 : Math.max(0, Math.min(4, now - lastNow));
        lastNow = now;
        double follow = 1 - Math.exp(-dt / SMOOTH);
        look = mc.gameRenderer.getMainCamera().getLookVector();
        int w = g.guiWidth(), h = g.guiHeight();
        float cx = w / 2f, cy = h / 2f;
        Track focus = null;
        double best = Double.MAX_VALUE;
        for (Iterator<Track> it = TRACKS.values().iterator(); it.hasNext(); ) {
            Track t = it.next();
            if (!t.seam && t.fed != frame) {
                t.want = false; // not drawn this frame: cut through, let go, out of reach
            }
            if (t.at == null) {
                t.at = t.raw.clone();
            } else {
                for (int i = 0; i < t.raw.length; i++) {
                    t.at[i] += (t.raw[i] - t.at[i]) * follow;
                }
            }
            for (int i = 0; i < t.n; i++) {
                t.ok[i] = project(t.at[3 * i], t.at[3 * i + 1], t.at[3 * i + 2], w, h);
                t.sx[i] = P.x;
                t.sy[i] = P.y;
            }
            anchor(t, cx, cy, follow, w, h, player.blockInteractionRange());
            boolean inView = t.anchorOk && t.ax > -8 && t.ax < w + 8 && t.ay > -8 && t.ay < h + 8 && t.far <= REACH;
            t.shown = clamp(t.shown + (t.want && inView ? dt : -dt) / FADE);
            if (t.shown <= 0 && !t.want) {
                it.remove();
                continue;
            }
            if (t.want && inView) { // the one nearest the crosshair is hinted in full, kept unless another is much nearer
                double d = Math.hypot(t.ax - cx, t.ay - cy) - (t == lastFocus ? 12 : 0);
                if (d < best) {
                    best = d;
                    focus = t;
                }
            }
        }
        lastFocus = focus;
        for (Track t : TRACKS.values()) {
            t.focus = clamp(t.focus + (t == focus ? dt : -dt) / FADE);
            double a = ease(t.shown), f = ease(t.focus);
            if (a <= 0.01 || t.px == Integer.MIN_VALUE) {
                continue;
            }
            switch (mode) {
                case 1 -> drawA(g, t, a, f, w, h);
                case 2 -> drawB(g, t, a, f, now, w, h);
                default -> drawC(g, t, a * f, now, player);
            }
        }
        long took = System.nanoTime() - began + spent;
        spent = 0;
        if (pixels > 0) {
            costNanos += took;
            costMost = Math.max(costMost, took);
            costFrames++;
            costPixels += pixels;
            if (costFrames >= 600) {
                logCost(mode);
            }
        }
    }

    /** Where the hint sits on {@code t}, smoothed: the lump under the crosshair, else the gash; the seam's edge or cut. */
    private static void anchor(Track t, float cx, float cy, double follow, int w, int h, double reach) {
        int target;
        if (t.seam) {
            if (t.side >= 0) {
                t.from = t.side;
            } else if (t.ok[0] && t.ok[t.n - 1]) { // the edge nearer the crosshair, kept unless the other is much nearer
                double d0 = Math.hypot(t.sx[0] - cx, t.sy[0] - cy), d1 = Math.hypot(t.sx[t.n - 1] - cx, t.sy[t.n - 1] - cy);
                if (t.from == 0 ? d1 < d0 - 24 : d0 < d1 - 24) {
                    t.from = 1 - t.from;
                }
            }
            int k = (int) Math.round(Math.min(1, t.through) * (t.n - 1));
            target = t.from == 0 ? k : t.n - 1 - k;
        } else {
            int near = -1, gash = 0;
            double nd = Double.MAX_VALUE, gd = Double.MAX_VALUE;
            for (int i = 0; i < t.n; i++) {
                if (Math.abs(t.along[i] - 0.5) < gd) {
                    gd = Math.abs(t.along[i] - 0.5);
                    gash = i;
                }
                double d = along(t.at[3 * i], t.at[3 * i + 1], t.at[3 * i + 2], Math.max(0.28, t.size[i] * 1.6));
                if (d >= 0 && d <= reach && d < nd) {
                    nd = d;
                    near = i;
                }
            }
            t.aimed = near >= 0;
            target = t.aimed ? near : gash;
        }
        double x = t.at[3 * target], y = t.at[3 * target + 1], z = t.at[3 * target + 2];
        if (t.anchor == null) {
            t.anchor = new double[]{x, y, z};
        } else {
            t.anchor[0] += (x - t.anchor[0]) * follow;
            t.anchor[1] += (y - t.anchor[1]) * follow;
            t.anchor[2] += (z - t.anchor[2]) * follow;
        }
        t.far = from.distanceTo(new Vec3(t.anchor[0], t.anchor[1], t.anchor[2]));
        t.anchorOk = project(t.anchor[0], t.anchor[1], t.anchor[2], w, h);
        t.ax = P.x;
        t.ay = P.y;
        if (!t.anchorOk) {
            return;
        }
        // Whole pixels, moved only once it has gone most of one: no flicker on a pixel's edge as the view sways.
        boolean first = t.px == Integer.MIN_VALUE;
        if (first || Math.abs(t.ax - t.px) > 0.8) {
            t.px = (int) Math.round(t.ax);
        }
        if (first || Math.abs(t.ay - t.py) > 0.8) {
            t.py = (int) Math.round(t.ay);
        }
        int i0 = Math.max(0, target - 2), i1 = Math.min(t.n - 1, target + 2);
        if (t.ok[i0] && t.ok[i1]) {
            double ex = t.sx[i1] - t.sx[i0], ey = t.sy[i1] - t.sy[i0], len = Math.hypot(ex, ey);
            if (len > 1) { // the object's way on the screen there, smoothed too
                t.tx += (ex / len - t.tx) * follow * 0.6;
                t.ty += (ey / len - t.ty) * follow * 0.6;
                double l2 = Math.hypot(t.tx, t.ty);
                t.tx /= l2;
                t.ty /= l2;
            }
        }
    }

    /** A: a cut mark across the object where the strike lands; beside the one hinted, the icons of what cuts it. */
    private static void drawA(GuiGraphics g, Track t, double a, double f, int w, int h) {
        int x = t.px, y = t.py;
        // A cut across the object, as a blade's blow: a diagonal of whole pixels, the one more across its way on the
        // screen, kept till the other is much more so.
        double slashUp = Math.abs(t.tx - t.ty), slashDown = Math.abs(t.tx + t.ty); // |way . (1,-1)|, |way . (1,1)|
        if (t.slash > 0 ? slashUp > slashDown + 0.3 : slashDown > slashUp + 0.3) {
            t.slash = -t.slash;
        }
        int len = f > 0.5 ? 4 : 1;
        CANVAS.clear();
        for (int k = -len; k <= len; k++) {
            CANVAS.box(x + k - 1, y - t.slash * k - 1, 4, OIL, 0);
        }
        for (int k = -len; k <= len; k++) {
            CANVAS.box(x + k, y - t.slash * k, 2, k * t.slash > 0 ? PALE : LIT2, 1);
        }
        CANVAS.flush(g, a * (0.5 + 0.5 * f));
        icons(g, t, a * f, w, h);
    }

    /** Beside the place a strike lands on the one hinted, a plate of vanilla's icons of what cuts it. */
    private static void icons(GuiGraphics g, Track t, double pa, int w, int h) {
        if (pa <= 0.01) {
            return;
        }
        int x = t.px, y = t.py;
        ItemStack[] icons = t.seam ? CUT_SEAM : CUT_TENTACLE;
        int pw = icons.length * 17 + 3, ph = 20, gap = 11; // clear of the crosshair's arm
        if (t.plate > 0 ? x + gap + pw > w - 3 : x - gap - pw < 3) {
            t.plate = -t.plate; // the side with room, kept till it has none
        }
        // Beside the mark, never over the hotbar and the bars over it.
        int px = t.plate > 0 ? x + gap : x - gap - pw, py = Math.max(3, Math.min(h - ph - 52, y - ph / 2));
        CANVAS.clear();
        plate(px, py, pw, ph, t.seam ? 7 : 3);
        CANVAS.flush(g, pa);
        for (int i = 0; i < icons.length; i++) {
            icon(g, icons[i], px + 2 + i * 17, py + 2, pa);
        }
    }

    /**
     * B: a thin strip along the object, dim along it, bright where strikes land, a segment a strike: the next one
     * brightest, those landed dark as the cut; beside it, as A's, the icons of what cuts it.
     */
    private static void drawB(GuiGraphics g, Track t, double a, double f, double now, int w, int h) {
        double lo = t.seam ? 0 : STRIP0, hi = t.seam ? 1 : STRIP1, z0 = t.seam ? 0 : ZONE0, z1 = t.seam ? 1 : ZONE1;
        int n = t.seam ? t.strikes : strikes(tool(Minecraft.getInstance().player, false));
        double filled = Math.min(1, t.through) * n, zonePx = 0;
        for (int i = 0; i + 1 < t.n; i++) { // how long the zone is on the screen: the notches between its segments
            if (t.ok[i] && t.ok[i + 1]) {
                double u0 = u(t, i), u1 = u(t, i + 1), in = Math.max(0, Math.min(z1, Math.max(u0, u1)) - Math.max(z0, Math.min(u0, u1)));
                zonePx += Math.hypot(t.sx[i + 1] - t.sx[i], t.sy[i + 1] - t.sy[i]) * in / Math.max(1e-6, Math.abs(u1 - u0));
            }
        }
        double perSegment = zonePx / n;
        CANVAS.clear();
        for (int i = 0; i + 1 < t.n; i++) {
            if (!t.ok[i] || !t.ok[i + 1]) {
                continue;
            }
            double u0 = u(t, i), u1 = u(t, i + 1);
            int x0 = Math.round(t.sx[i]), y0 = Math.round(t.sy[i]), x1 = Math.round(t.sx[i + 1]), y1 = Math.round(t.sy[i + 1]);
            int steps = Math.max(1, Math.max(Math.abs(x1 - x0), Math.abs(y1 - y0)));
            for (int s = 0; s <= steps; s++) {
                double k = s / (double) steps, u = u0 + (u1 - u0) * k;
                if (u < lo || u > hi) {
                    continue;
                }
                int x = (int) Math.round(x0 + (x1 - x0) * k), y = (int) Math.round(y0 + (y1 - y0) * k);
                boolean zone = u >= z0 && u <= z1;
                CANVAS.box(x - 1, y - 1, zone ? 4 : 3, OIL, 0);
                int core;
                if (!zone) {
                    core = MID;
                } else {
                    double q = (u - z0) / (z1 - z0) * n, edge = Math.min(q - Math.floor(q), Math.ceil(q) - q) * perSegment;
                    int seg = Math.min(n - 1, (int) q);
                    if (edge < 1.4 && q > 0.05 && q < n - 0.05) {
                        core = OIL; // a notch between two segments
                    } else if (q < filled) {
                        core = DARK2; // landed: dark as the cut
                    } else {
                        core = seg == (int) filled ? PALE : LIT2; // the next strike's, then those after it
                    }
                }
                CANVAS.box(x, y, zone ? 2 : 1, core, 1);
            }
        }
        CANVAS.flush(g, a * (0.55 + 0.45 * f));
        icons(g, t, a * f, w, h);
    }

    /** C: the nearest fitting tool carried (the hand if none) in a ring of a segment a strike, filling, pulsing fast. */
    private static void drawC(GuiGraphics g, Track t, double a, double now, LocalPlayer player) {
        if (a <= 0.01) {
            return;
        }
        ItemStack tool = tool(player, t.seam);
        int n = t.seam ? t.strikes : strikes(tool);
        if (t.seam && tool.isEmpty()) {
            tool = CUT_SEAM[0]; // a fist only dents it: what it takes
        }
        double filled = Math.min(1, t.through) * n;
        boolean struck = now - t.struckAt < 3;
        int bump = struck ? 2 : now % BEAT < 1.5 ? 1 : 0, r0 = 11 + bump, x = t.px, y = t.py;
        CANVAS.clear();
        for (int dy = -r0 + 1; dy < r0 - 1; dy++) { // a dark disc behind the icon, the object showing through
            for (int dx = -r0 + 1; dx < r0 - 1; dx++) {
                if ((dx + 0.5) * (dx + 0.5) + (dy + 0.5) * (dy + 0.5) < (r0 - 1) * (r0 - 1)) {
                    CANVAS.put(x + dx, y + dy, OIL2, 0);
                }
            }
        }
        CANVAS.flush(g, a * 0.6);
        CANVAS.clear();
        ring(x, y, r0, n, filled, now, struck, a);
        if (tool.isEmpty()) {
            hand(x - 8, y - 8, a);
        }
        CANVAS.flush(g, a);
        if (!tool.isEmpty()) {
            icon(g, tool, x - 8, y - 8, a);
        }
    }

    /**
     * The ring round {@code x, y} from {@code r0} out, 3 pixels of colour in an outline of oil: {@code n} segments from
     * the top round clockwise with a notch between each, those {@code filled} lit (the newest bright a moment after a
     * strike), the next blinking, the rest dark; built in segment by segment as it eases in ({@code build}).
     */
    private static void ring(int x, int y, int r0, int n, double filled, double now, boolean flash, double build) {
        int r1 = r0 + 3, newest = (int) Math.ceil(filled) - 1, shown = (int) Math.ceil(build * n);
        boolean blink = (long) Math.floor(now / 2.5) % 2 == 0;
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
                if (d < r0 || d >= r1 || into < 0.8 || arc - into < 0.8) {
                    CANVAS.put(x + dx, y + dy, OIL, 0);
                    continue;
                }
                int c;
                if (q < filled) {
                    c = flash && seg == newest ? PALE : d >= r1 - 1 && ox < 0 && oy < 0 ? PALE : d < r0 + 1 ? LIT : LIT2;
                } else if (seg == (int) filled) {
                    c = blink ? LIT : MID;
                } else {
                    c = DARK2;
                }
                CANVAS.put(x + dx, y + dy, c, 1);
            }
        }
    }

    /** A plate of oil framed in flesh, lit above and left, a pixel of flesh out here and there along its edge. */
    private static void plate(int x, int y, int w, int h, int seed) {
        for (int i = x; i < x + w; i++) {
            for (int j = y; j < y + h; j++) {
                boolean edge = i == x || j == y || i == x + w - 1 || j == y + h - 1;
                boolean lit = i == x + 1 || j == y + 1, dim = i == x + w - 2 || j == y + h - 2;
                CANVAS.put(i, j, edge ? RIM : lit ? DARK2 : dim ? DARK : OIL, 0);
            }
        }
        for (int i = x + 1; i < x + w - 1; i++) {
            if (hash(i, 1, seed) % 4 == 0) {
                CANVAS.put(i, y - 1, DARK2, 0);
            }
            if (hash(i, 2, seed) % 5 == 0) {
                CANVAS.put(i, y + h, RIM, 0);
            }
        }
        for (int j = y + 2; j < y + h - 2; j++) {
            if (hash(j, 3, seed) % 4 == 0) {
                CANVAS.put(x - 1, j, DARK2, 0);
            }
            if (hash(j, 4, seed) % 5 == 0) {
                CANVAS.put(x + w, j, RIM, 0);
            }
        }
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

    /** The bare fist at {@code x, y}, risen in from below as the icons are. */
    private static void hand(int x, int y, double a) {
        int from = 16 - (int) Math.round(16 * a);
        for (int j = Math.max(0, from); j < 16; j++) {
            for (int i = 0; i < 16; i++) {
                int c = switch (HAND[j].charAt(i)) {
                    case 'O' -> 0x3B2418;
                    case 'L' -> 0xE6B89C;
                    case 'S' -> 0xC69680;
                    case 'D' -> 0x9C6E56;
                    default -> -1;
                };
                if (c >= 0) {
                    CANVAS.put(x + i, y + j, c, 2);
                }
            }
        }
    }

    // ---- the tool ----

    /** The fitting tool nearest the hand: held, else the hotbar's nearest the slot held, else anywhere carried; or none. */
    private static ItemStack tool(LocalPlayer p, boolean seam) {
        if (handOnly || p == null) {
            return ItemStack.EMPTY;
        }
        Inventory inv = p.getInventory();
        if (fits(p.getMainHandItem(), seam)) {
            return p.getMainHandItem();
        }
        for (int d = 1; d < 9; d++) {
            for (int s : new int[]{inv.selected - d, inv.selected + d}) {
                if (s >= 0 && s < 9 && fits(inv.items.get(s), seam)) {
                    return inv.items.get(s);
                }
            }
        }
        for (int s = 9; s < inv.items.size(); s++) {
            if (fits(inv.items.get(s), seam)) {
                return inv.items.get(s);
            }
        }
        return fits(p.getOffhandItem(), seam) ? p.getOffhandItem() : ItemStack.EMPTY;
    }

    /** Shears, a sword or an axe cut a tentacle in 3 (MainNests.strike); a sword or an axe the seam (Membranes). */
    private static boolean fits(ItemStack s, boolean seam) {
        return !s.isEmpty() && (s.is(ItemTags.SWORDS) || s.is(ItemTags.AXES) || !seam && s.is(Tags.Items.TOOLS_SHEAR));
    }

    private static int strikes(ItemStack tool) {
        return (int) Math.ceil(NestDrag.THROUGH / (double) (tool.isEmpty() ? NestDrag.BARE : NestDrag.TOOL));
    }

    // ---- small things ----

    /** The along of point {@code i} from the edge a seam's cut starts at (a tentacle's from its root). */
    private static double u(Track t, int i) {
        return t.seam && t.from == 1 ? 1 - t.along[i] : t.along[i];
    }

    /** How far along the look from the eyes it meets a ball round {@code x, y, z} (NestHold.aim's test); -1: never. */
    private static double along(double x, double y, double z, double r) {
        double ox = from.x - x, oy = from.y - y, oz = from.z - z;
        double b = ox * look.x + oy * look.y + oz * look.z, c = ox * ox + oy * oy + oz * oz - r * r, disc = b * b - c;
        if (disc < 0) {
            return -1;
        }
        double t = -b - Math.sqrt(disc);
        return t >= 0 ? t : -b + Math.sqrt(disc);
    }

    /** Where {@code x, y, z} falls on the GUI this frame into {@link #P}; false behind the eyes. */
    private static boolean project(double x, double y, double z, int w, int h) {
        P.set((float) (x - from.x), (float) (y - from.y), (float) (z - from.z), 1);
        VIEW.transform(P);
        if (P.w <= 0.05f) {
            return false;
        }
        P.x = (P.x / P.w + 1) / 2 * w;
        P.y = (1 - P.y / P.w) / 2 * h;
        return true;
    }

    private static double clamp(double v) {
        return Math.max(0, Math.min(1, v));
    }

    private static double ease(double v) {
        return v * v * (3 - 2 * v);
    }

    private static int hash(int a, int b, int c) {
        int h = a * 0x45D9F3B ^ b * 0x27D4EB2D ^ c * 0x165667B1;
        h ^= h >>> 15;
        h *= 0x2C1B3C6D;
        h ^= h >>> 12;
        return h & 0x7FFFFFFF;
    }

    private static void logCost(int of) {
        if (costFrames > 0) {
            Tremor.LOGGER.info(String.format(java.util.Locale.ROOT,
                    "HINTMOCK cost look %c: %d frames drawn, %.4f ms on average, %.4f ms at most, %d pixels on average",
                    "-ABC".charAt(of), costFrames, costNanos / 1e6 / costFrames, costMost / 1e6, costPixels / costFrames));
        }
        costNanos = costFrames = costMost = costPixels = 0;
    }

    /** The pixels of one shape before they are drawn, each once, a higher layer over a lower. */
    private static final Canvas CANVAS = new Canvas();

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

        void box(int x, int y, int size, int colour, int layer) {
            for (int i = 0; i < size; i++) {
                for (int j = 0; j < size; j++) {
                    put(x + i, y + j, colour, layer);
                }
            }
        }

        void flush(GuiGraphics g, double alpha) {
            if (x1 < x0) {
                return;
            }
            int a = Math.max(4, (int) Math.round(255 * clamp(alpha))) << 24;
            g.drawManaged(() -> { // one batch, a rectangle a run of one colour along a row
                for (int y = y0; y <= y1; y++) {
                    int row = y * w, run = -1, colour = 0;
                    for (int x = x0; x <= x1 + 1; x++) {
                        int c = x <= x1 ? grid[row + x] & 0xFFFFFF | (grid[row + x] == 0 ? -1 : 0) : -1;
                        if (x <= x1) {
                            pixels += grid[row + x] == 0 ? 0 : 1;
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
