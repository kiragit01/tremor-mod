package tremor.client.hint;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.function.Predicate;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RegisterGuiOverlaysEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.fml.loading.FMLPaths;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import tremor.Tremor;
import tremor.config.TremorConfig;

/**
 * Hints at the very spot (the owner's pick of the mock's looks, 2026-12-05: «C прям очень круто выглядит имхо»; «думаю
 * это будет круто именно как для обучения в первый раз»): where to strike and with what, where to throw a thing, where
 * to go, drawn by {@link HintDraw} beside the spot with a tail pointing at it. Each place tells its things here each
 * tick or frame ({@link #spot}): their points, how far done, what does it. A thing shows the first time this player
 * meets it ({@link Thing#first} ticks within its reach), and again whenever they stay by it {@link Thing#idle} ticks
 * without doing what it needs, or when its place says it is due (a lair's heart nobody strikes, the Depth's lost);
 * it stays till done or till they go off, and goes eased. Once they have done it (a strike of theirs landed, the
 * thing reached) it is learnt: no more at first sight, remembered for this player across games in
 * {@code config/tremor-hints.properties}. Only this client's player sees their hints. {@code effects.spotHints}
 * turns them off. Render thread.
 */
public final class SpotHints {
    /**
     * What is hinted, with when: shown after {@code first} ticks within {@code reach} (blocks from the eyes) the first
     * time (-1: never at first sight), again after {@code idle} ticks there with nothing done (-1: only when due).
     */
    public enum Thing {
        /** The tentacles holding a hung player, seen by them and by anyone by them. */
        HUNG(10, 120, 6),
        /** The strand hauling someone to its nest (to the others), or clinging to one's legs in a lair's closing. */
        HAUL(10, 40, 6),
        /** The lit point of the tentacles holding a lair's heart in a raid; nobody striking it a while, due to all in the lair. */
        HEART(20, -1, 8),
        /** The hollow's membrane across a way. */
        SEAM(20, 100, 4.5),
        /** The feelers of the hollow's ear. */
        EAR(20, 100, 4.5),
        /** The trap in the hollow's floor, sprung by a thing thrown onto it. */
        TRAP(20, 100, 4.5),
        /** The first air pocket of the Depth, in one's first trial, due once they are lost. */
        POCKET(-1, -1, 64),
        /** The barrel with the lamp in the Depth's lamp room, in one's first trial, due once they are lost there. */
        BARREL(-1, -1, 12),
        /** The node fallen at a lair heart's foot once its last tentacle let go: take it. */
        NODE(20, 100, 8),
        /** The tick mending a crack on a tentacle holding the heart, as it clings there: a blade kills it. */
        MENDER(4, 100, 8),
        /** A lair's heart not yet touched: touch it (a strike or a use) and the raid begins. */
        TOUCH(20, 100, 4.5),
        /** The small one come up at a player in the resonant helmet: struck as it bites, it dies. */
        SMALL(2, 100, 6),
        /** The heart in a main nest's open tulip, to one who has stood by it a while. */
        TULIP(-1, 100, 8),
        /** The throat, a way shut while it hears: sneak (or stand still) and it opens. */
        THROAT(20, 100, 6),
        /** A boil: of the tentacles holding a hollow's heart, or of an overgrown way. */
        BOIL(20, 100, 4.5),
        /** The twins: one heart broken, the other before its count runs out. */
        TWIN(20, 100, 32),
        /** A heart node: break it. */
        HEART_NODE(20, 100, 6),
        /** A rubble cache: break it, a shovel quickest. */
        CACHE(20, 100, 4.5),
        /** A cache pulled carefully: its knot, kept under the crosshair while the button is held. */
        PULL(20, 100, 4.5),
        /** The Depth's plain lamp floating on arrival: take it. */
        LAMP(20, 100, 8),
        /** The Depth's oil coming at one who has never shone the ultraviolet: the lamp's ultraviolet, at the oil. */
        UV(2, -1, 16),
        /** The tunnels' air pockets, to one short of air in their first trial. */
        AIR(-1, -1, 16),
        /** The stairs up out of the cave after the tunnels, to one who has stood in the cave a while. */
        STAIRS(-1, -1, 40),
        /** The hole in the wall at the open water's end, to one who has been by the wall a while without going in. */
        HOLE(-1, -1, 24);

        final int first, idle;
        final double reach;

        Thing(int first, int idle, double reach) {
            this.first = first;
            this.idle = idle;
            this.reach = reach;
        }
    }

    /**
     * The icon in the ring: the fitting tool (the bare fist if none), things to throw in turn, a mark to go to, or a key
     * of the player's own (its name on a key cap, in vanilla's font).
     */
    public enum Icon {
        TOOL, THROW, GO, KEY
    }

    /** A thing as its place tells it: set its fields each time {@link #spot} gives it. */
    public static final class Spot {
        public final Thing thing;
        /** Its points in the world, three numbers a point, in order along it where it is long (a tentacle, a cut's row). */
        public double[] at = new double[0];
        /**
         * Each point's reach for the crosshair (how near the look's line must pass it, blocks): the hint goes to the one
         * the crosshair rests on within a block's reach; null: never (the hint stays on {@link #anchor}).
         */
        public double[] aim;
        /** The point hinted while the crosshair rests on none. */
        public int anchor;
        /** Strikes it takes, a segment of the ring each; how far it is done (0..1). */
        public int strikes = 1;
        public double done;
        public Icon icon = Icon.TOOL;
        /** The tool shown (empty: the bare fist), or the things shown in turn. */
        public ItemStack tool = ItemStack.EMPTY;
        public List<ItemStack> items = List.of();
        /** Its place's own rule says it shows now, whatever this player has learnt. */
        public boolean due;
        /** The name on the key cap of {@link Icon#KEY}. */
        public String key = "";
        /** Its ring lit only while {@link #open} (the moment to strike), else dark, with no segment blinking. */
        public boolean timed, open;
        /** A key held, not struck: a small mouse with its left button pressed by the tool, the ring lit and steady ({@link HintDraw#held}). */
        public boolean mouse;

        private long fed = Long.MIN_VALUE, metAt = Long.MIN_VALUE, nearAt = Long.MIN_VALUE, movedAt = Long.MIN_VALUE;
        private double was = -1, struckAt = -1e9, shown, focus, tx = 1, ty, ax, ay, far;
        /**
         * Its hint round its spot: the way it wants to be from it, the way it is drawn now (radians, the screen's y
         * down), going round toward that; which way round it last went to clear something ({@link #clear}), whether
         * it had to; when the crosshair last rested on one of its points (game time).
         */
        private double want, angle, aimedAt = -1e9;
        private int turn = 1;
        private boolean showing, anchorOk, gave, placed;
        private double[] smooth, spotAt;
        private float[] sx = new float[0], sy = new float[0];
        private boolean[] ok = new boolean[0];
        private int px = Integer.MIN_VALUE, py, dx, dy = -1, aimed = -1;

        private Spot(Thing thing) {
            this.thing = thing;
        }

        /** Room for {@code n} points (aimed at by the crosshair or not); what was there is kept if the count is the same. */
        public void points(int n, boolean aimed) {
            if (at.length != 3 * n) {
                at = new double[3 * n];
                smooth = null;
                sx = new float[n];
                sy = new float[n];
                ok = new boolean[n];
            }
            aim = aimed ? aim != null && aim.length == n ? aim : new double[n] : null;
            anchor = Math.min(anchor, n - 1);
        }

        /** One point only. */
        public void point(double x, double y, double z) {
            points(1, false);
            at[0] = x;
            at[1] = y;
            at[2] = z;
            anchor = 0;
        }

        int count() {
            return at.length / 3;
        }
    }

    private record Key(Thing thing, Object owner, int k) {
    }

    /** Within this far of the eyes a thing due is shown (a lair's heart to all in the lair). */
    private static final double DUE_REACH = 32;
    /** Shown, it stays till they are this much farther than its reach; walked off this long (ticks), it is met anew. */
    private static final double AWAY = 2;
    private static final int GONE = 40;
    /** Points follow where they are over about this long (ticks); a hint eases in or out over this long (ticks). */
    private static final double SMOOTH = 2.5, FADE = 8;
    /** From the spot to the middle of the hint (GUI pixels): its ring's edge, the tail, a gap left over the spot. */
    static final int OFFSET = 22;
    /** A hint moved more than this beside its spot in one frame (GUI pixels) jumped: logged, for the films' count. */
    private static final double JUMP = 8;
    /**
     * A hint goes round its spot toward where it wants to be over about {@link #TURN} ticks, never faster than
     * {@link #SPIN} radians a tick (half a turn in some 9 ticks): it glides, never jumps. To clear the crosshair, the
     * hotbar or the screen's edge it goes round in steps of {@link #STEP}, at most {@link #STEPS} of them either way.
     */
    private static final double TURN = 2, SPIN = 0.35, STEP = Math.PI / 18;
    private static final int STEPS = 18;
    /** The crosshair slipped off a thing's points, its hint stays on the point it rested on this long (ticks). */
    private static final double AIM_HOLD = 10;

    private static final Map<Key, Spot> SPOTS = new HashMap<>();
    private static final Matrix4f VIEW = new Matrix4f();
    private static final Vector4f P = new Vector4f();
    private static Vec3 from = Vec3.ZERO;
    private static org.joml.Vector3f look = new org.joml.Vector3f();
    private static double lastNow = Double.NaN;
    private static Spot lastFocus;
    /** What feeding and drawing took this frame (ns), and over the frames a hint was drawn: for the frame's cost. */
    private static long spent, costNanos, costFrames, costMost;

    private SpotHints() {
    }

    /** Whether hints are on (the setting). */
    public static boolean on() {
        return TremorConfig.CLIENT.spotHints.get();
    }

    /**
     * Thing {@code thing} of {@code owner} (its {@code k}-th; the owner as kept by its place, the same object while it
     * lasts) as its place tells it now: fill in its fields. A thing not told for a couple of ticks is not there to be
     * done (gone, out of sight, done with).
     */
    public static Spot spot(Thing thing, Object owner, int k) {
        long began = System.nanoTime();
        Spot s = SPOTS.computeIfAbsent(new Key(thing, owner, k), key -> new Spot(thing));
        ClientLevel level = Minecraft.getInstance().level;
        s.fed = level == null ? 0 : level.getGameTime();
        s.due = false;
        spent += System.nanoTime() - began;
        return s;
    }

    // ---- when ----

    /** Each tick: whether each thing shows, by what the player has done with it and how long they have been by it. */
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null || SPOTS.isEmpty()) {
            return;
        }
        long now = mc.level.getGameTime();
        Vec3 eye = player.getEyePosition();
        for (Iterator<Spot> it = SPOTS.values().iterator(); it.hasNext(); ) {
            Spot s = it.next();
            boolean fresh = now - s.fed <= 2 && s.count() > 0;
            int a = 3 * Math.min(s.anchor, s.count() - 1);
            double far = fresh ? eye.distanceTo(new Vec3(s.at[a], s.at[a + 1], s.at[a + 2])) : Double.MAX_VALUE;
            boolean near = far <= s.thing.reach + (s.showing ? AWAY : 0) || s.due && far <= DUE_REACH;
            if (!fresh || !near) {
                s.showing = false;
                if (now - s.nearAt > GONE) {
                    s.metAt = Long.MIN_VALUE; // walked off: met anew when they come back
                }
                if (now - s.fed > 200 && s.shown <= 0) {
                    it.remove();
                }
                continue;
            }
            s.nearAt = now;
            if (s.metAt == Long.MIN_VALUE) {
                s.metAt = now;
            }
            if (s.was >= 0 && s.done > s.was + 1e-6) { // a strike landed, a step of it done
                s.movedAt = now;
                s.struckAt = now;
                if (far <= s.thing.reach + AWAY) {
                    learn(s.thing);
                }
            }
            s.was = s.done;
            if (s.done >= 1) {
                s.showing = false; // done: it goes, its last segment lit
                continue;
            }
            if (!s.showing) {
                String why = HintRules.why(s.due, s.thing.first, s.thing.idle, now, s.metAt, s.movedAt, learnt(s.thing));
                if (why != null) {
                    s.showing = true;
                    Tremor.LOGGER.info("Spot hints: {} shows ({}, {} ticks after it was met)",
                            s.thing.name().toLowerCase(Locale.ROOT), why, now - s.metAt);
                }
            }
        }
    }

    // ---- where ----

    public static void onRegisterGuiOverlays(RegisterGuiOverlaysEvent event) {
        // Below the hotbar: on 1.20.1 it comes before the crosshair, so this is where 1.21.1's "below the crosshair" is.
        event.registerBelow(VanillaGuiOverlay.HOTBAR.id(), "spot_hints",
                (gui, graphics, partialTick, width, height) -> render(graphics, partialTick));
    }

    /** Each frame, before the level's own things draw: the view the hints are placed by. */
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_SOLID_BLOCKS) {
            VIEW.set(event.getProjectionMatrix()).mul(event.getPoseStack().last().pose()); // 1.20.1: the rotation is here
            from = event.getCamera().getPosition();
            look = event.getCamera().getLookVector();
        }
    }

    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        SPOTS.clear();
        lastFocus = null;
    }

    private static void render(GuiGraphics g, float partialTick) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (SPOTS.isEmpty() || mc.level == null || player == null || mc.options.hideGui || !on()) {
            spent = 0;
            return;
        }
        long began = System.nanoTime();
        double now = mc.level.getGameTime() + partialTick;
        double dt = Double.isNaN(lastNow) ? 0 : Math.max(0, Math.min(4, now - lastNow));
        lastNow = now;
        double follow = 1 - Math.exp(-dt / SMOOTH);
        int w = g.guiWidth(), h = g.guiHeight();
        float cx = w / 2f, cy = h / 2f;
        Spot focus = null;
        double best = Double.MAX_VALUE;
        for (Spot s : SPOTS.values()) {
            int n = s.count();
            if (n == 0) {
                continue; // not told its points yet
            }
            if (s.smooth == null || s.smooth.length != s.at.length) {
                s.smooth = s.at.clone();
            } else {
                for (int i = 0; i < s.at.length; i++) {
                    s.smooth[i] += (s.at[i] - s.smooth[i]) * follow;
                }
            }
            for (int i = 0; i < n; i++) {
                s.ok[i] = project(s.smooth[3 * i], s.smooth[3 * i + 1], s.smooth[3 * i + 2], w, h);
                s.sx[i] = P.x;
                s.sy[i] = P.y;
            }
            place(s, follow, player.getBlockReach(), w, h, now, dt);
            boolean inView = s.anchorOk && s.ax > -8 && s.ax < w + 8 && s.ay > -8 && s.ay < h + 8;
            s.shown = clamp(s.shown + (s.showing && inView ? dt : -dt) / FADE);
            if (s.showing && inView) {
                // The one the crosshair rests on is shown; else the one shown already, unless another is much nearer
                // the crosshair; else the nearest (a hung body's sway brings each tentacle nearer by turns).
                double d = Math.hypot(s.ax - cx, s.ay - cy) - (s.aimed >= 0 ? 1000 : 0) - (s == lastFocus ? 80 : 0);
                if (d < best) {
                    best = d;
                    focus = s;
                }
            }
        }
        lastFocus = focus;
        boolean drawn = false;
        for (Spot s : SPOTS.values()) {
            s.focus = clamp(s.focus + (s == focus ? dt : -dt) / FADE);
            double a = ease(s.shown) * ease(s.focus);
            if (s.mouse && a > 0.01 && s.px != Integer.MIN_VALUE) {
                HintDraw.held(g, s.px + s.dx, s.py + s.dy, s.px, s.py, s.tool, a);
                drawn = true;
                continue;
            }
            if (a > 0.01 && s.px != Integer.MIN_VALUE) {
                HintDraw.hint(g, s.px + s.dx, s.py + s.dy, s.px, s.py, s.icon, s.tool, s.items, Math.max(1, s.strikes),
                        s.timed ? s.open || s.done >= 1 ? 1 : 0 : Math.min(1, s.done), now,
                        s.timed ? s.open : now - s.struckAt < 3, a, w, h, s.key, s.timed);
                drawn = true;
            }
        }
        long took = System.nanoTime() - began + spent;
        spent = 0;
        if (drawn) {
            costNanos += took;
            costMost = Math.max(costMost, took);
            if (++costFrames >= 600) {
                Tremor.LOGGER.info(String.format(Locale.ROOT, "Spot hints: %d frames drawn with a hint, %.4f ms on average, %.4f ms at most",
                        costFrames, costNanos / 1e6 / costFrames, costMost / 1e6));
                costNanos = costFrames = costMost = 0;
            }
        }
    }

    /**
     * Where the hint of {@code s} sits: its spot (the point the crosshair rests on, kept {@link #AIM_HOLD} ticks after it
     * slips off, else its anchor), smoothed, in whole pixels; and the hint beside it, across the thing's way on the screen
     * (above a single point), on the side with room, kept there till the other has much more. It never jumps: it goes
     * round its spot to where it wants to be ({@link #SPIN}), and where that would cover the crosshair, the hotbar or the
     * screen's edge, the least way round to a clear place ({@link #clear}). The owner, 2026-12-06: «подсказки иногда
     * может теребить в разные стороны типа иногда справа иногда слева ... просто местами прям жестко теребит подсказку».
     */
    private static void place(Spot s, double follow, double reach, int w, int h, double now, double dt) {
        int n = s.count(), target = Math.min(s.anchor, n - 1);
        if (s.aim != null) {
            int near = -1;
            double nd = Double.MAX_VALUE;
            for (int i = 0; i < n; i++) {
                double d = along(s.smooth[3 * i], s.smooth[3 * i + 1], s.smooth[3 * i + 2], s.aim[i]);
                if (d >= 0 && d <= reach && d < nd) {
                    nd = d;
                    near = i;
                }
            }
            if (near >= 0) {
                s.aimed = near;
                s.aimedAt = now;
            } else if (now - s.aimedAt > AIM_HOLD || s.aimed >= n) {
                s.aimed = -1; // grazed off a moment, it stays: a swaying thing under the crosshair does not toss it about
            }
            target = s.aimed >= 0 ? s.aimed : target;
        }
        double x = s.smooth[3 * target], y = s.smooth[3 * target + 1], z = s.smooth[3 * target + 2];
        if (s.spotAt == null) {
            s.spotAt = new double[]{x, y, z};
        } else {
            s.spotAt[0] += (x - s.spotAt[0]) * follow;
            s.spotAt[1] += (y - s.spotAt[1]) * follow;
            s.spotAt[2] += (z - s.spotAt[2]) * follow;
        }
        s.far = from.distanceTo(new Vec3(s.spotAt[0], s.spotAt[1], s.spotAt[2]));
        s.anchorOk = project(s.spotAt[0], s.spotAt[1], s.spotAt[2], w, h);
        s.ax = P.x;
        s.ay = P.y;
        if (!s.anchorOk) {
            return;
        }
        // Whole pixels, moved only once it has gone most of one: no flicker on a pixel's edge as the view sways.
        boolean first = s.px == Integer.MIN_VALUE;
        if (first || Math.abs(s.ax - s.px) > 0.8) {
            s.px = (int) Math.round(s.ax);
        }
        if (first || Math.abs(s.ay - s.py) > 0.8) {
            s.py = (int) Math.round(s.ay);
        }
        int i0 = Math.max(0, target - 2), i1 = Math.min(n - 1, target + 2);
        boolean way = false;
        if (i1 > i0 && s.ok[i0] && s.ok[i1]) {
            double ex = s.sx[i1] - s.sx[i0], ey = s.sy[i1] - s.sy[i0], len = Math.hypot(ex, ey);
            if (len > 1) { // the thing's way on the screen there, smoothed too
                s.tx += (ex / len - s.tx) * follow * 0.6;
                s.ty += (ey / len - s.ty) * follow * 0.6;
                double l2 = Math.max(1e-6, Math.hypot(s.tx, s.ty));
                s.tx /= l2;
                s.ty /= l2;
                way = true;
            }
        }
        // Across its way, the side up and toward the screen's middle; above a single point (below at the screen's top);
        // a thing seen end on a moment (no way on the screen): where it wanted to be.
        double ux, uy;
        if (way) {
            double ox = -s.ty, oy = s.tx; // one side across; the other is its negative
            double toward = (w / 2.0 - s.px) * ox + (h / 2.0 - s.py) * oy;
            double score = -oy * 40 + toward * 0.3, kept = Math.cos(s.want) * ox + Math.sin(s.want) * oy;
            boolean side = kept >= 0 ? score > -30 : score > 30; // keep the side it is on till the other is much better
            ux = side ? ox : -ox;
            uy = side ? oy : -oy;
        } else if (s.placed && n > 1) {
            ux = Math.cos(s.want);
            uy = Math.sin(s.want);
        } else {
            ux = 0;
            uy = s.py < OFFSET + 18 ? 1 : -1;
        }
        s.want = Math.atan2(uy, ux);
        double to = clear(s, s.want, w, h);
        if (first || !s.placed) {
            s.angle = to;
            s.placed = true;
        } else { // round its spot toward there, eased and no faster than SPIN
            double d = Math.IEEEremainder(to - s.angle, 2 * Math.PI) * (1 - Math.exp(-dt / TURN));
            s.angle += Math.max(-SPIN * dt, Math.min(SPIN * dt, d));
        }
        int nx = (int) Math.round(Math.cos(s.angle) * OFFSET), ny = (int) Math.round(Math.sin(s.angle) * OFFSET);
        if (first || Math.abs(nx - s.dx) + Math.abs(ny - s.dy) > 1) {
            if (!first && Math.hypot(nx - s.dx, ny - s.dy) > JUMP) {
                Tremor.LOGGER.info("Spot hints: {} hint jumped from {} {} to {} {} beside its spot", s.thing.name()
                        .toLowerCase(Locale.ROOT), s.dx, s.dy, nx, ny);
            }
            s.dx = nx;
            s.dy = ny;
        }
    }

    /**
     * The way round its spot (radians, the screen's y down) nearest {@code want} where the hint of {@code s} covers
     * nothing ({@link #covers}): {@code want} itself if it is clear (by a margin once it had to give way, so it does not
     * go back and forth on the edge); else the first clear one going round in steps of {@link #STEP}, the way it went
     * round last unless the other way is much nearer; {@code want} if none is.
     */
    private static double clear(Spot s, double want, int w, int h) {
        if (!covers(s, want, w, h, s.gave ? 4 : 0)) {
            s.gave = false;
            return want;
        }
        int kept = 0, other = 0;
        for (int k = 1; k <= STEPS && (kept == 0 || other == 0); k++) {
            kept = kept == 0 && !covers(s, want + s.turn * k * STEP, w, h, 0) ? k : kept;
            other = other == 0 && !covers(s, want - s.turn * k * STEP, w, h, 0) ? k : other;
        }
        if (kept == 0 && other == 0) {
            return want;
        }
        if (kept == 0 || other != 0 && other + 3 < kept) {
            s.turn = -s.turn;
            kept = other;
        }
        s.gave = true;
        return want + s.turn * kept * STEP;
    }

    private static boolean covers(Spot s, double a, int w, int h, int margin) {
        return covers(s.px + (int) Math.round(Math.cos(a) * OFFSET), s.py + (int) Math.round(Math.sin(a) * OFFSET), w, h, margin);
    }

    /** Whether a hint with its middle at {@code x, y} would cover the crosshair or the hotbar, or leave the screen. */
    private static boolean covers(int x, int y, int w, int h, int margin) {
        int r = HintDraw.RADIUS + 2 + margin;
        return x < r || x > w - r || y < r || y > h - 52 - r || Math.hypot(x - w / 2.0, y - h / 2.0) < r + 4;
    }

    // ---- what the player has learnt ----

    private static final Properties LEARNT = new Properties();
    private static boolean loaded;

    private static Path file() {
        return FMLPaths.CONFIGDIR.get().resolve("tremor-hints.properties");
    }

    private static String key(Thing thing) {
        return Minecraft.getInstance().getUser().getProfileId() + "." + thing.name().toLowerCase(Locale.ROOT);
    }

    private static void load() {
        if (loaded) {
            return;
        }
        loaded = true;
        if (Files.exists(file())) {
            try (Reader in = Files.newBufferedReader(file())) {
                LEARNT.load(in);
                String mine = Minecraft.getInstance().getUser().getProfileId() + ".";
                Tremor.LOGGER.info("Spot hints: {} read, this player has learnt {}", file().getFileName(), LEARNT.stringPropertyNames()
                        .stream().filter(k -> k.startsWith(mine)).map(k -> k.substring(mine.length())).sorted().toList());
            } catch (IOException e) {
                Tremor.LOGGER.warn("Spot hints: could not read {}: {}", file(), e.toString());
            }
        }
    }

    private static void save() {
        try (Writer out = Files.newBufferedWriter(file())) {
            LEARNT.store(out, "Tremor: the hints this computer's players have learnt (a player's id, a thing)");
        } catch (IOException e) {
            Tremor.LOGGER.warn("Spot hints: could not write {}: {}", file(), e.toString());
        }
    }

    /** Whether this player has done {@code thing} once (in any game). */
    public static boolean learnt(Thing thing) {
        load();
        return LEARNT.containsKey(key(thing));
    }

    /** This player has done {@code thing}: no more hints of it at first sight. */
    public static void learn(Thing thing) {
        load();
        if (LEARNT.setProperty(key(thing), "learnt") == null) {
            save();
            Tremor.LOGGER.info("Spot hints: {} learnt", thing.name().toLowerCase(Locale.ROOT));
        }
    }

    /**
     * Dev and films: {@code forget} every thing this player learnt, or {@code learn} them all; {@code look}: the
     * player's look turned to the hint showing (else the nearest thing told), as a hand on the mouse would.
     */
    public static String dev(String what) {
        if (what.equals("look")) {
            LocalPlayer p = Minecraft.getInstance().player;
            Vec3 eye = p == null ? Vec3.ZERO : p.getEyePosition();
            Spot best = null;
            double nearest = Double.MAX_VALUE;
            for (Spot s : SPOTS.values()) {
                int a = 3 * Math.min(s.anchor, s.count() - 1);
                double d = s.count() == 0 ? Double.MAX_VALUE
                        : eye.distanceTo(new Vec3(s.at[a], s.at[a + 1], s.at[a + 2])) - (s.showing ? 1000 : 0);
                if (d < nearest) {
                    nearest = d;
                    best = s;
                }
            }
            if (p == null || best == null) {
                return "probe: no hint to look at";
            }
            int a = 3 * Math.min(best.anchor, best.count() - 1);
            double dx = best.at[a] - eye.x, dy = best.at[a + 1] - eye.y, dz = best.at[a + 2] - eye.z;
            float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz)), pitch = (float) -Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz)));
            p.setYRot(yaw);
            p.setXRot(pitch);
            p.yRotO = yaw;
            p.xRotO = pitch;
            return "probe: the look turned to the " + best.thing.name().toLowerCase(Locale.ROOT) + " hint";
        }
        load();
        for (Thing t : Thing.values()) {
            if (what.equals("forget")) {
                LEARNT.remove(key(t));
            } else if (what.equals("learn")) {
                LEARNT.setProperty(key(t), "learnt");
            } else {
                throw new IllegalArgumentException("hints-forget|learn|look");
            }
        }
        save();
        return "probe: hints " + (what.equals("forget") ? "all to learn again" : "all learnt");
    }

    // ---- small things ----

    /** The name of {@code mapping}'s key as keyboards print it, in any language ({@link HintRules#keyName}). */
    public static String keyName(net.minecraft.client.KeyMapping mapping) {
        return HintRules.keyName(mapping.getKey().getName(), mapping.getTranslatedKeyMessage().getString());
    }

    /**
     * The fitting thing {@code fits} nearest the hand: held, else the hotbar's nearest the slot held, else anywhere
     * carried, else the off hand; or empty.
     */
    public static ItemStack carried(Predicate<ItemStack> fits) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null) {
            return ItemStack.EMPTY;
        }
        Inventory inv = p.getInventory();
        if (fits(p.getMainHandItem(), fits)) {
            return p.getMainHandItem();
        }
        for (int d = 1; d < 9; d++) {
            for (int s : new int[]{inv.selected - d, inv.selected + d}) {
                if (s >= 0 && s < 9 && fits(inv.items.get(s), fits)) {
                    return inv.items.get(s);
                }
            }
        }
        for (int s = 9; s < inv.items.size(); s++) {
            if (fits(inv.items.get(s), fits)) {
                return inv.items.get(s);
            }
        }
        return fits(p.getOffhandItem(), fits) ? p.getOffhandItem() : ItemStack.EMPTY;
    }

    private static boolean fits(ItemStack s, Predicate<ItemStack> fits) {
        return !s.isEmpty() && fits.test(s);
    }

    /** How far along the look from the eyes it meets a ball round {@code x, y, z}; -1: never. */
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

    static double clamp(double v) {
        return Math.max(0, Math.min(1, v));
    }

    static double ease(double v) {
        return v * v * (3 - 2 * v);
    }
}
