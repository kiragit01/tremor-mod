package tremor.client.render;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import tremor.core.depth.DepthBody;
import tremor.core.depth.DepthGaze;
import tremor.core.depth.DepthLook;
import tremor.core.depth.DepthMotion;
import tremor.core.depth.Tumble;

/**
 * The creature's eye in the variants the owner chooses among ({@link DepthLook#EYES}, {@code /tremor depth eye
 * <name>}), cheap mocks to judge by eye. Each sits where {@link DepthRenderer#funnel} keeps the eye on the flank (eased
 * after the player) and is made of the hide's own columns pushed in or out ({@link #dent}), real block copies lit by
 * the world, hard texels lit by it, and a few hard texels of added light; nothing soft, and whatever comes or goes
 * swells, sinks or fades. The last three ({@code stare}, {@code stare-swarm}, {@code stare-ring}) are the swarm of
 * several pupils on black made to look: what their pupils do is {@link DepthGaze}'s, and here they are only drawn.
 */
final class DepthEyes {
    /** By their places in {@link DepthLook#EYES} (0, {@code black}, is the third pass's, drawn by the renderer). */
    static final int EYESHINE = 1, GUARDIAN = 2, SLIT = 3, BAR = 4, CLUSTER = 5, BLIND = 6, LIDS = 7, DILATED = 8,
            PIT = 9, MANY = 10, COMPOUND = 11, APERTURE = 12, SWARM = 13, VAST = 14, SWARM_CLUSTER = 15, SWARM_MANY = 16,
            BREATH = 17, MAELSTROM = 18, SWARM_CLUSTER_OLD = 19, SWARM_CLUSTER_BIG = 20, STARE = 21, STARE_SWARM = 22,
            STARE_RING = 23;
    /** How many times across the big swarm-cluster is the plain one. */
    static final double BIG = 1.6;
    /** One texel of the game's grain. */
    private static final double TX = 1 / 16.0;
    private static final int FULL = 0xF000F0;
    /** The swarm-cluster's pupils' own texture (tools/depth_pupil_texture.py). */
    private static final net.minecraft.resources.ResourceLocation WHITE = net.minecraft.resources.ResourceLocation
            .fromNamespaceAndPath(tremor.Tremor.MODID, "textures/entity/depth/pupil_block.png");
    /** The staring eyes' dark blocks' own texture (the same generator). */
    private static final net.minecraft.resources.ResourceLocation IRIS = net.minecraft.resources.ResourceLocation
            .fromNamespaceAndPath(tremor.Tremor.MODID, "textures/entity/depth/iris_block.png");

    private DepthEyes() {
    }

    // ---- what every variant shares: when it is open, and its frame on the flank ----

    /**
     * How far open the eye is at {@code t}: the funnel's quick opening, the lids' slow one over two and a half seconds,
     * the swarm-cluster's over one.
     */
    static double open(int eye, double t) {
        if (stares(eye)) {
            // Sharp, but seen; and it does not shut as the body sets off: it is carried away along the flank still
            // turned to the player, and shuts only once the dark has it.
            double opened = Math.max(0, Math.min(1, (t - DepthMotion.OPEN_AT) / STARE_OPENS));
            double closed = Math.max(0, Math.min(1, (t - DepthMotion.LEAVE_AT - STARE_STAYS) / 1.0));
            double o = opened * (1 - closed);
            return o * o * (3 - 2 * o);
        }
        if (eye != LIDS && eye != SWARM_CLUSTER && eye != SWARM_CLUSTER_BIG) {
            return DepthLook.funnelOpen(t);
        }
        // The swarm-cluster swells open over a second: in three ticks the funnel's columns sank more than a block between
        // two frames whenever a frame was late, and the pop counter caught copies coming at the throat.
        double opened = Math.max(0, Math.min(1, (t - DepthMotion.OPEN_AT) / (eye == LIDS ? 2.5 : 1.0)));
        double closed = Math.max(0, Math.min(1, (t - DepthMotion.LEAVE_AT) / DepthLook.FUNNEL_CLOSING));
        double o = opened * (1 - closed);
        return o * o * (3 - 2 * o);
    }

    /** Whether the variant pushes the hide in or out round its middle (so the skin's pass asks {@link #dent}). */
    static boolean dents(int eye) {
        return eye != EYESHINE && eye != CLUSTER && eye != MANY && eye != SWARM_MANY;
    }

    /** How far from its middle along the body the eye pushes the hide (blocks). */
    static double reach(int eye) {
        return eye == VAST ? 20 : eye == MAELSTROM ? 14 : eye == SWARM_CLUSTER_BIG ? DepthLook.FUNNEL_R * BIG + 4
                : stares(eye) ? DepthLook.FUNNEL_R * STARE_SOCKET + 4 : DepthLook.FUNNEL_R + 4;
    }

    /**
     * How long the eye's place on the flank takes to come after the player (seconds; the renderer eases it). A
     * staring eye crawls: its pupils do the following, and once the body sets off it stays where it is on the hide.
     */
    static double travel(int eye, double t) {
        // (It stays where it opened until it has found the player, and only then comes to their side.)
        return !stares(eye) ? 0.45 : t < DepthMotion.OPEN_AT + DepthGaze.FIND_AFTER + DepthGaze.FIND_OVER
                || t >= DepthMotion.LEAVE_AT ? Double.POSITIVE_INFINITY : STARE_CRAWL;
    }

    /** The eye's middle on the skin this frame (body space, breathing with it) and its axes: along, round, out. */
    private static final double[] MID = new double[3], A = {1, 0, 0}, B = new double[3], N = new double[3];

    private static void frame(double t) {
        double s = Math.sin(DepthRenderer.funnelTheta), c = Math.cos(DepthRenderer.funnelTheta);
        N[1] = s;
        N[2] = c;
        B[1] = c;
        B[2] = -s;
        double r = DepthBody.radius(DepthRenderer.funnelU, DepthRenderer.funnelTheta)
                + DepthLook.breath(DepthRenderer.funnelU, DepthRenderer.funnelTheta * DepthBody.RADIUS, t);
        MID[0] = DepthRenderer.funnelU;
        MID[1] = r * s;
        MID[2] = r * c;
    }

    /** The body-space point {@code x} along, {@code y} round and {@code z} out from {@code o} in the eye's axes. */
    private static double[] at(double[] o, double x, double y, double z) {
        return new double[]{o[0] + x, o[1] + y * B[1] + z * N[1], o[2] + y * B[2] + z * N[2]};
    }

    /** The camera from {@code o}, in the eye's axes (along, round, out). */
    private static double[] toCamera(double[] o) {
        return toward(o, new double[]{DepthRenderer.cu, DepthRenderer.cv, DepthRenderer.cw});
    }

    /** The body point {@code p} from {@code o}, in the eye's axes (along, round, out). */
    private static double[] toward(double[] o, double[] p) {
        double du = p[0] - o[0], dv = p[1] - o[1], dw = p[2] - o[2];
        return new double[]{du, dv * B[1] + dw * B[2], dv * N[1] + dw * N[2]};
    }

    /** The lens's face middle (body space): under the funnel's rim, slid toward the player, a hair out of its front. */
    private static double[] lensFace() {
        double[] mid = DepthLook.under(DepthRenderer.funnelU, DepthRenderer.funnelTheta,
                DepthLook.LENS_UNDER * DepthRenderer.funnelOpen);
        return at(mid, DepthRenderer.lensU, DepthRenderer.lensS, 0.53);
    }

    // ---- the hide pushed in or out ----

    /**
     * How far the hide is pushed in (blocks; out where negative) at {@code along} the body and {@code round} it (blocks
     * of arc) from the eye's middle, {@code r} the ragged distance from it.
     */
    static double dent(int eye, double along, double round, double r, double open, double throat) {
        switch (eye) {
            case GUARDIAN:
                return r < 4.6 ? -2.4 * open * (1 - r * r / (4.6 * 4.6)) : 0;
            case COMPOUND:
                return r < 3.8 ? -1.9 * open * (1 - r * r / (3.8 * 3.8)) : 0;
            case PIT: {
                // Rings of hide stepping inward a block and more at a time, and at its middle a throat into black.
                if (r < 1.2) {
                    return 22 * open;
                }
                return r < 5 ? 1.3 * open * Math.ceil((5 - r) / 0.95) : 0;
            }
            case LIDS: {
                // A seam along the body slowly parting into a narrow crack: a groove deep along its line and
                // shallowing off it, each column sliding by how near the line runs, so it never steps as it follows;
                // its edges ragged, each column of the body parting a little more or less.
                int column = (int) Math.floor(along + DepthRenderer.funnelU);
                double len = 3.6, a = Math.abs(round) / (0.7 + 0.6 * unit(column, 90));
                if (Math.abs(along) >= len || a >= 1.6) {
                    return 0;
                }
                return 4.5 * open * Math.sqrt(1 - along * along / (len * len)) * Math.pow((1.6 - a) / 1.6, 1.5);
            }
            case VAST:
                // A socket twenty-odd blocks across sinking into a black with no bottom to it.
                return r < 13 ? 30 * open * Math.pow((13 - r) / 13, 1.7) : r < 15.5 ? -0.5 * open * Math.sin(Math.PI * (r - 13) / 2.5) : 0;
            case SWARM_CLUSTER_BIG:
                return DepthLook.funnelDepth(r / BIG, open, throat);
            case STARE, STARE_SWARM, STARE_RING:
                return DepthLook.funnelDepth(r / STARE_SOCKET, open, throat);
            case MAELSTROM:
                return r < 9.5 ? 20 * open * Math.pow((9.5 - r) / 9.5, 1.6) : 0;
            default:
                return DepthLook.funnelDepth(r, open, throat);
        }
    }

    /**
     * A dim for a skin cell pushed {@code dent} in by the eye: a dome darker toward its rim, as the lantern at the camera
     * lights what faces it, so it reads as a bulge from the front too.
     */
    static double shade(int eye, double dent) {
        double high = eye == GUARDIAN ? 2.4 : eye == COMPOUND ? 1.9 : 0;
        if (high == 0 || dent > -0.01 || DepthRenderer.funnelOpen <= 0) {
            return 1;
        }
        return 0.55 + 0.45 * Math.min(1, -dent / (high * DepthRenderer.funnelOpen));
    }

    // ---- per frame ----

    /** The guardian's pupil on its dome, the beads' looks, the slits along the flank, the blind eye's last sound. */
    private static double gx, gy;
    private static final int BEADS = 7;
    private static final double[][] beadLook = new double[BEADS][3];
    private static final int SLITS = 80;
    private static final double[] slitOpen = new double[SLITS], slitPupil = new double[SLITS];
    /** The slits open this frame (their numbers), the only ones the skin's pass looks at. */
    private static final int[] openSlits = new int[SLITS];
    private static int openCount;
    private static double openedFor;
    /** The eyeshine's strength, quick to come and go with the beam. */
    private static double shine;
    /** The swarm's own time, running quicker while the beam is on it (so nothing jumps as it quickens). */
    private static double swarmClock, whirlClock;
    /** The vast eye's heavy pupil, and the swarm's several pupils on its lens. */
    private static double vx, vy;
    private static final int PUPILS = 5, PUPILS_BIG = 12;
    private static final double[][] pupils = new double[PUPILS_BIG][2];
    /** The swarm-cluster's pupils' blocks and the dark blocks before its void, each tumbling on its own; made on first use. */
    private static Tumble[] pupilTumbles, massTumbles;
    /** White blocks to a pupil's clump at most. */
    private static final int CLUMP = 6;
    /** Where the swarm-cluster's pupils look (eased), their quick correction and its aim, and when it next comes. */
    private static double lookX, lookY, flickX, flickY, fx, fy, flickUntil;

    /** Moves what eases this frame ({@code dt} seconds of the scene's time). */
    static void update(int eye, double t, double dt) {
        frame(t);
        double open = DepthRenderer.funnelOpen;
        openedFor = open > 0 ? openedFor + dt : 0;
        swarmClock += dt * (1 + 0.8 * DepthRenderer.lit);
        // The maelstrom's inflow stops dead while the beam is on it, and takes up again after.
        whirlClock += dt * (1 - 0.95 * DepthRenderer.lit);
        if (eye == VAST) {
            // The heavy pupil: slow to turn, slower to settle.
            double[] toV = toCamera(MID);
            double tlV = Math.max(1e-6, len(toV));
            double k = 1 - Math.exp(-dt / 1.4), tx = toV[0] / tlV * 4.5, ty = toV[1] / tlV * 4.5, e = Math.hypot(tx, ty) / 3.5;
            if (e > 1) {
                tx /= e;
                ty /= e;
            }
            vx += (tx - vx) * k;
            vy += (ty - vy) * k;
        }
        boolean cluster = eye == SWARM_CLUSTER || eye == SWARM_CLUSTER_BIG;
        if (stares(eye)) {
            stare(eye, t, dt);
        }
        if (eye == SWARM_CLUSTER_OLD) {
            for (int n = 0; n < PUPILS; n++) {
                double[] want = {gx + 0.12 * Math.cos(n * 1.3), gy + 0.12 * Math.sin(n * 1.3)};
                if (openedFor < 0.6 + 2.4 * unit(n, 101)) {
                    int slot = (int) Math.floor(t / (0.6 + 0.8 * unit(n, 102)));
                    double a = 2 * Math.PI * unit(n * 37 + slot, 103), r = 0.4 + 1.1 * unit(n * 37 + slot, 104);
                    want = new double[]{r * Math.cos(a), r * Math.sin(a) * 1.2};
                }
                double k = 1 - Math.exp(-dt / (0.2 + 0.5 * unit(n, 105)));
                pupils[n][0] += (want[0] - pupils[n][0]) * k;
                pupils[n][1] += (want[1] - pupils[n][1]) * k;
            }
        }
        if (cluster) {
            if (pupilTumbles == null) {
                pupilTumbles = new Tumble[PUPILS_BIG * CLUMP];
                for (int n = 0; n < pupilTumbles.length; n++) {
                    pupilTumbles[n] = new Tumble(n * 7 + 3, 0.3, 3.4);
                }
                massTumbles = new Tumble[MASS_BIG.length];
                for (int n = 0; n < massTumbles.length; n++) {
                    massTumbles[n] = new Tumble(n * 13 + 1001, 0.04, 0.7);
                }
            }
            int pc = eye == SWARM_CLUSTER_BIG ? PUPILS_BIG : PUPILS, mc = (eye == SWARM_CLUSTER_BIG ? MASS_BIG : MASS).length;
            for (int n = 0; n < pc * CLUMP; n++) {
                pupilTumbles[n].advance(t, dt);
            }
            for (int n = 0; n < mc; n++) {
                massTumbles[n].advance(t, dt);
            }
        }
        shine += ((DepthRenderer.beamOn ? 1 : 0) - shine) * (1 - Math.exp(-dt / (DepthRenderer.beamOn ? 0.06 : 0.12)));
        double[] to = toCamera(MID);
        double tl = Math.max(1e-6, len(to));
        if (eye == GUARDIAN || eye == SWARM || eye == SWARM_CLUSTER || eye == BREATH || eye == SWARM_CLUSTER_OLD
                || eye == SWARM_CLUSTER_BIG) {
            double reach = eye == GUARDIAN ? 3.3 : eye == SWARM_CLUSTER_BIG ? 1.2 * BIG : 1.2, k = 1 - Math.exp(-dt / 0.25);
            double tx = to[0] / tl * reach * 1.4, ty = to[1] / tl * reach * 1.4, e = Math.hypot(tx, ty) / reach;
            if (e > 1) {
                tx /= e;
                ty /= e;
            }
            gx += (tx - gx) * k;
            gy += (ty - gy) * k;
        }
        if (cluster) {
            // The pupils move as one, to where the eye looks at the player: eased and a touch late, and now and then a
            // small quick correction, as an eye's own saccade.
            double s = eye == SWARM_CLUSTER_BIG ? BIG : 1, reach = 0.35 * s;
            double tx = to[0] / tl * reach * 1.4, ty = to[1] / tl * reach * 1.4, e = Math.hypot(tx, ty) / reach;
            if (e > 1) {
                tx /= e;
                ty /= e;
            }
            if (t > flickUntil || t < flickUntil - 3) {
                boolean jump = Math.random() < 0.6;
                fx = jump ? (Math.random() - 0.5) * 0.35 * s : 0;
                fy = jump ? (Math.random() - 0.5) * 0.35 * s : 0;
                flickUntil = t + 0.35 + Math.random() * 1.1;
            }
            double k = 1 - Math.exp(-dt / 0.3), q = 1 - Math.exp(-dt / 0.05);
            lookX += (tx - lookX) * k;
            lookY += (ty - lookY) * k;
            flickX += (fx - flickX) * q;
            flickY += (fy - flickY) * q;
        }
        if (eye == CLUSTER) {
            for (int n = 0; n < BEADS; n++) {
                double[] b = bead(n);
                double[] tc = toCamera(at(MID, b[0], b[1], 0));
                double l = Math.max(1e-6, len(tc));
                double[] want = {tc[0] / l, tc[1] / l, tc[2] / l};
                // Before it has found the player each looks about on its own, then comes to rest on them.
                if (openedFor < 0.4 + 2.2 * unit(n, 1)) {
                    int slot = (int) Math.floor(t / (0.5 + unit(n, 2)));
                    double a = 2 * Math.PI * unit(n * 31 + slot, 3), p = 0.3 + 0.6 * unit(n * 31 + slot, 4);
                    want = new double[]{Math.cos(a) * p, Math.sin(a) * p, Math.sqrt(1 - p * p)};
                }
                double k = 1 - Math.exp(-dt / (0.12 + 0.5 * unit(n, 5)));
                for (int c = 0; c < 3; c++) {
                    beadLook[n][c] += (want[c] - beadLook[n][c]) * k;
                }
            }
        }
        if (eye == MANY || eye == SWARM_MANY) {
            openCount = 0;
            for (int n = 0; n < SLITS; n++) {
                double[] s = slit(n);
                if (s == null) {
                    continue;
                }
                double[] p = DepthLook.under(s[0], s[1], 0);
                double du = DepthRenderer.cu - p[0], dv = DepthRenderer.cv - p[1], dw = DepthRenderer.cw - p[2];
                boolean near = du * du + dv * dv + dw * dw < (eye == SWARM_MANY ? 15 * 15 : 13 * 13);
                double k = 1 - Math.exp(-dt / (near ? 0.45 + 0.4 * unit(n, 6) : 0.6));
                slitOpen[n] += ((near ? 1 : 0) - slitOpen[n]) * k;
                slitPupil[n] += (Math.max(-1, Math.min(1, du / 6)) - slitPupil[n]) * (1 - Math.exp(-dt / 0.3));
                if (slitOpen[n] > 0.01) {
                    openSlits[openCount++] = n;
                }
            }
        }
    }

    // ---- the solid pass: block copies, turned with the body ----

    /** The variant's block copies, in the skin's own pass. */
    static void solid(int eye, VertexConsumer out, double t) {
        pupilsShown = 0;
        if (eye == SWARM_MANY) {
            sockets(out, t);
            return;
        }
        if (eye == MANY || DepthRenderer.funnelOpen <= 0.02) {
            return;
        }
        if (eye == SLIT || eye == BAR || eye == DILATED || eye == BLIND || eye == APERTURE || eye == SWARM
                || eye == SWARM_CLUSTER_OLD || eye == BREATH) {
            DepthRenderer.lens(out);
        }
        double open = DepthRenderer.smooth(DepthRenderer.funnelOpen);
        switch (eye) {
            case GUARDIAN -> {
                // A cube of bone sliding over the dome to keep on the player, half sunk in it.
                double r = Math.hypot(gx, gy), h = r < 4.6 ? 2.4 * DepthRenderer.funnelOpen * (1 - r * r / (4.6 * 4.6)) : 0;
                cube(out, DepthRenderer.bone, at(MID, gx, gy, h - 0.12), 0.75 * open, 0.8, null);
            }
            case CLUSTER -> {
                for (int n = 0; n < BEADS; n++) {
                    double[] b = bead(n);
                    double rise = DepthRenderer.smooth((DepthRenderer.funnelOpen * 1.6 - unit(n, 7) * 0.6) / 0.6);
                    double s = b[2];
                    cube(out, DepthRenderer.oilMesh, at(MID, b[0], b[1], -s / 2 - 0.06 + rise * s * 0.62), s, 0, null);
                }
            }
            case PIT -> {
                // Something faint at the bottom, turning slowly over itself: barely more than the black round it.
                for (int n = 0; n < 5; n++) {
                    double a = 2 * Math.PI * unit(n, 8) + t * (0.25 + 0.2 * unit(n, 9)) * (n % 2 == 0 ? 1 : -1);
                    double r = 0.5 + 0.6 * unit(n, 10), deep = 10 + 2.5 * unit(n, 11);
                    // Kept deep as the pit fills back, shrinking away under the closing hide.
                    cube(out, DepthRenderer.skin(n, 7, 900), at(MID, r * Math.cos(a), r * Math.sin(a), -deep),
                            (0.55 + 0.3 * unit(n, 12)) * open, -0.13, spin(t * 0.4, n));
                }
            }
            case APERTURE -> blades(out, open);
            case SWARM -> swarm(out, t, open);
            case VAST -> vast(out, open);
            case SWARM_CLUSTER -> {
                ring(out, 64, 2.7, 2.2, 0.35, 0.45, 1, 1 - 0.15 * DepthRenderer.lit, 0);
                cluster(out, t, 1, MASS, PUPILS);
            }
            case SWARM_CLUSTER_BIG -> {
                // The same eye 1.6 times across: its socket's blocks as many again round a ring as much wider.
                ring(out, 104, 2.7 * BIG, 2.2 * BIG, 0.4, 0.6, 0.8, 1 - 0.15 * DepthRenderer.lit, 500);
                cluster(out, t, BIG, MASS_BIG, PUPILS_BIG);
            }
            case STARE, STARE_SWARM, STARE_RING -> {
                double s = scale(eye);
                // The socket's blocks orbit outside the dark ones round the black, over the funnel's slope.
                ring(out, 120, 3.8 * s, 2.6 * s, 0.4, 0.6, 0.8, 1 - 0.1 * gaze.lit(), 500);
                black(out, t, s * STARE_BLACK, blackMid(s));
            }
            case SWARM_CLUSTER_OLD -> {
                ring(out, 64, 2.7, 2.2, 0.35, 0.45, 1, 1 - 0.15 * DepthRenderer.lit, 0);
                double[] face = lensFace();
                for (int n = 0; n < PUPILS; n++) {
                    cube(out, DepthRenderer.bone, at(face, pupils[n][0], pupils[n][1], 0.04), 0.42 * open, 0.9, null);
                }
            }
            case BREATH -> {
                // Pulsing with the hide's own breath, and drawn tight while it looks at the player in the beam.
                double breath = DepthLook.breath(DepthRenderer.funnelU, DepthRenderer.funnelTheta * DepthBody.RADIUS, t);
                ring(out, 64, 2.7, 2.2, 0.35, 0.45, 1, (1 + 1.3 * breath) * (1 - 0.45 * DepthRenderer.lit), 0);
                cube(out, DepthRenderer.bone, at(lensFace(), gx, gy, 0.05), 0.6 * open, 1, null);
            }
            case MAELSTROM -> maelstrom(out, open);
            default -> {
            }
        }
    }

    /**
     * The dark blocks living before the swarm-cluster's void: where each lies across the lens (along, round), how far out
     * of it, how big, and its hash, for the plain eye and the big one. Few and apart, a ragged grid of wide steps, so the
     * black shows between them.
     */
    private static final double[][] MASS = mass(1, 0), MASS_BIG = mass(BIG, 1000);

    private static double[][] mass(double s, int salt) {
        java.util.List<double[]> out = new java.util.ArrayList<>();
        double a = DepthLook.LENS_A * s, b = DepthLook.LENS_B * s, step = 1.35;
        int i = 0;
        for (double y = -b; y <= b; y += step) {
            for (double x = -a; x <= a; x += step, i++) {
                int h = salt + i;
                double px = x + (unit(h, 130) - 0.5) * step * 0.6, py = y + (unit(h, 131) - 0.5) * step * 0.6;
                if (px * px / (a * a) + py * py / (b * b) > 0.75 + 0.3 * unit(h, 132)) {
                    continue;
                }
                out.add(new double[]{px, py, 0.45 + 0.3 * unit(h, 134), 0.4 + 0.25 * unit(h, 133), h});
            }
        }
        return out.toArray(new double[0][]);
    }

    /**
     * The swarm-cluster's lens. Behind, a void: pure unlit black, where nothing can be seen, its outline ragged and
     * slowly shifting (half-block cubes over the lens, each shrinking away as the wandering edge passes it, so none
     * comes or goes at once). Before it a few dark blocks, apart, each tumbling slowly and jostling about its place:
     * what lives in the dark, lit as the hide over them is. Before those the pupils ({@link #pupilClumps}).
     * {@code s} is how many times across the plain eye it is.
     */
    private static void cluster(VertexConsumer out, double t, double s, double[][] mass, int pupilCount) {
        // A fifth wider than the old lens, so the pupils, a little before it, stay on black seen from aside too.
        double open = DepthRenderer.funnelOpen, grow = DepthRenderer.smooth(open);
        double[] mid = DepthLook.under(DepthRenderer.funnelU, DepthRenderer.funnelTheta, DepthLook.LENS_UNDER * s * open);
        mid = at(mid, DepthRenderer.lensU * s, DepthRenderer.lensS * s, 0);
        black(out, t, s * 1.2, mid);
        for (int n = 0; n < mass.length; n++) {
            double[] c = mass[n];
            int h = (int) c[4];
            // Each swells out of the void at its own moment as the eye opens, and sinks back into it as it shuts.
            double rise = DepthRenderer.smooth((open * 1.5 - 0.5 * unit(h, 135)) / 0.5);
            if (rise <= 0.01) {
                continue;
            }
            double[] d = Tumble.drift(t, h, 0.15 * s, 0.25);
            double[] p = at(mid, (c[0] + d[0]) * grow, (c[1] + d[1]) * grow, c[2] + d[2] * 0.5 - 1.2 * (1 - rise));
            // Coal: black in the dark, its grey grain showing each block in the beam (the oil's block is all but black,
            // its brightest texel 16 of 255). Lit as the hide over them is: down in the funnel the lantern is faint.
            cube(out, DepthRenderer.coal, p, c[3] * rise, 1, massTumbles[n].matrix(),
                    at(p, 0, 0, DepthLook.LENS_UNDER * s * open), 0);
        }
        pupilMid = mid;
        pupilScale = s;
        pupilsShown = pupilCount;
    }

    /**
     * The black of an eye, {@code s} times the old lens across, its middle at {@code mid}: a void of pure unlit black,
     * its outline ragged and slowly shifting (half-block cubes, each shrinking away as the wandering edge passes it,
     * so none comes or goes at once).
     */
    private static void black(VertexConsumer out, double t, double s, double[] mid) {
        double grow = DepthRenderer.smooth(DepthRenderer.funnelOpen);
        double a = DepthLook.LENS_A * s, b = DepthLook.LENS_B * s;
        int na = (int) Math.ceil(2 * a) + 1, nb = (int) Math.ceil(2 * b) + 1;
        double[][] size = new double[2 * na + 1][2 * nb + 1];
        for (int i = -na; i <= na; i++) {
            for (int j = -nb; j <= nb; j++) {
                double x = i * 0.5, y = j * 0.5, e = Math.sqrt(x * x / (a * a) + y * y / (b * b));
                size[i + na][j + nb] = Math.max(0, Math.min(1, (DepthLook.voidEdge(Math.atan2(y, x), t) - e) * a / 0.5));
            }
        }
        for (int i = -na; i <= na; i++) {
            for (int j = -nb; j <= nb; j++) {
                double one = size[i + na][j + nb];
                // Well inside, whole blocks a block apart fill it; the half steps between them only where one beside
                // is less than whole (the wandering edge), or the black would show slits there.
                if (one <= 0.01 || one >= 1 && (i % 2 != 0 || j % 2 != 0) && whole(size, i + na, j + nb)) {
                    continue;
                }
                for (int layer = 0; layer < 2; layer++) {
                    cube(out, DepthRenderer.oilMesh, at(mid, i * 0.5 * grow, j * 0.5 * grow, -layer), one * grow, 0, null);
                }
            }
        }
    }

    /** Whether every cube round {@code (i, j)} of the black's half-step grid is a whole one. */
    private static boolean whole(double[][] size, int i, int j) {
        for (int di = -1; di <= 1; di++) {
            for (int dj = -1; dj <= 1; dj++) {
                int x = i + di, y = j + dj;
                if (x < 0 || y < 0 || x >= size.length || y >= size[0].length || size[x][y] < 1) {
                    return false;
                }
            }
        }
        return true;
    }

    // ---- the staring eyes: the swarm of several pupils on black, made to look ----

    /** They open over this long, stay open this long after the body sets off, and crawl after the player this slowly. */
    private static final double STARE_OPENS = 0.3, STARE_STAYS = 6.5, STARE_CRAWL = 2.5;
    /**
     * A staring eye keeps itself where the player looks. Shut, it waits at the place of the flank they look at, no
     * farther than {@code STARE_OPENS_WITHIN} blocks from them (its pupils are still plain there in the water's haze),
     * so it opens in the middle of their view whether or not they turned to the creature; open, it comes to their
     * side but stays up to {@code STARE_KEEPS} blocks along the flank toward where they look, so it is not left at the
     * edge of a view that does not turn, and stays put while it is looked at.
     */
    private static final double STARE_OPENS_WITHIN = 28, STARE_KEEPS = 5;

    /**
     * Where the eye's place on the flank ought to be (along the body, round it): {@code beside} the player (the
     * renderer's own), or for a staring eye toward where they look, along {@code (lu, lv, lw)} in the body's space;
     * {@code shut}, the place it will open at.
     */
    static double[] place(int eye, double[] beside, boolean shut, double lu, double lv, double lw) {
        if (!stares(eye)) {
            return beside;
        }
        double gap = Math.max(0, Math.hypot(DepthRenderer.cv, DepthRenderer.cw) - DepthBody.RADIUS);
        double[] seen = DepthLook.funnelSeen(DepthRenderer.cu, DepthRenderer.cv, DepthRenderer.cw, lu, lv, lw,
                shut ? STARE_OPENS_WITHIN : Math.hypot(gap, STARE_KEEPS));
        return seen != null ? seen : beside;
    }
    /**
     * Their black: how many times the old lens across. Wide: the knot of pupils is small in it and has room to go to
     * the player's side of it, which is how the eye is seen to look; and the dark blocks round the opening lie on it.
     */
    private static final double STARE_BLACK = 1.65;
    /** Their socket, the funnel in the hide: how many times the plain one across, to hold the black. */
    private static final double STARE_SOCKET = 1.9;
    /**
     * The pupils rise out of the socket, as far as {@code STARE_RISE} times the eye's scale (blocks: to stand over the
     * socket's orbiting blocks), to keep the player in sight over its rim when they are low over the hide (as when the
     * eye opens far along the flank, or the body carries it off): {@code lift} is how far they stand out now, eased.
     */
    private static final double STARE_RISE = 2.9;
    private static double lift;
    /** How many dark blocks live round the black. */
    private static final int IRIS_BLOCKS = 84;
    /** The gaze of the staring eye in use ({@link DepthGaze}), which eye it was made for, and the light on each pupil. */
    private static DepthGaze gaze;
    private static int gazeOf = -1;
    private static double[] gazeLight;
    private static Tumble[] irisTumbles;

    /** Whether the eye is one of the staring ones: the swarm of pupils that finds the player and holds on them. */
    static boolean stares(int eye) {
        return eye >= STARE;
    }

    /** How many times across the plain swarm-cluster a staring eye is. */
    private static double scale(int eye) {
        return BIG;
    }

    /** The middle of a staring eye's black: under the funnel's rim, sinking there as it opens. */
    private static double[] blackMid(double s) {
        return DepthLook.under(DepthRenderer.funnelU, DepthRenderer.funnelTheta,
                DepthLook.LENS_UNDER * s * DepthRenderer.funnelOpen);
    }

    /**
     * How far out of the black's middle pupil {@code n}'s own middle hangs: clear of the black's face, each at its
     * depth, and risen by {@link #lift}.
     */
    private static double pupilOut(int n) {
        return 0.6 + gaze.size(n) / 2 + gaze.at(n)[2] + lift;
    }

    /** Moves the staring eye's gaze this frame: where the player is from it, and the lantern's light on each pupil. */
    private static void stare(int eye, double t, double dt) {
        double s = scale(eye);
        if (gaze == null || gazeOf != eye) {
            gaze = new DepthGaze(DepthLook.starePupils(eye - STARE), DepthLook.LENS_A * s * STARE_BLACK,
                    DepthLook.LENS_B * s * STARE_BLACK, DepthLook.stareRoll(eye - STARE), 31);
            gazeOf = eye;
            gazeLight = new double[gaze.count()];
        }
        if (irisTumbles == null) {
            irisTumbles = new Tumble[IRIS_BLOCKS];
            for (int n = 0; n < IRIS_BLOCKS; n++) {
                irisTumbles[n] = new Tumble(n * 19 + 3001, 0.05, 0.9);
            }
        }
        if (DepthRenderer.funnelOpen <= 0) {
            gaze.shut();
            lift = 0;
            return;
        }
        for (Tumble tumble : irisTumbles) {
            tumble.advance(t, dt);
        }
        // It looks at the player's own eyes: seen from outside themselves (the third person), not at where the camera hangs.
        double[] who = {DepthRenderer.cu, DepthRenderer.cv, DepthRenderer.cw};
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && !mc.options.getCameraType().isFirstPerson()) {
            float partial = mc.getTimer().getGameTimeDeltaPartialTick(false);
            net.minecraft.world.phys.Vec3 eyes = mc.player.getEyePosition(partial);
            who = tremor.client.depth.DepthClient.pose(t, partial).body(eyes.x, eyes.y, eyes.z);
        }
        double[] mid = blackMid(s), c = toward(mid, who);
        // The lower the player is over the hide, the farther the pupils stand out of the socket to see them over its rim.
        double low = DepthRenderer.smooth((0.75 - c[2] / Math.max(1e-6, len(c))) / 0.45);
        lift += (STARE_RISE * s * low - lift) * (1 - Math.exp(-dt / 0.5));
        for (int n = 0; n < gaze.count(); n++) {
            double[] p = gaze.at(n), w = at(mid, p[0], p[1], pupilOut(n));
            // The real light where the pupil hangs: the lantern's, as far as it reaches into the funnel.
            double level = DepthRenderer.blockAt(DepthRenderer.cu - w[0], w[1] - DepthRenderer.cv, w[2] - DepthRenderer.cw);
            gazeLight[n] = DepthRenderer.smooth((level - 2.5) / 6);
        }
        gaze.advance(t, dt, c[0], c[1], c[2] - 1 - lift, gazeLight);
    }

    /**
     * The dark blocks that live round a staring eye's black, before it: a ragged ring of them crowding the edge of the
     * opening the pupils look out of, a few lying farther out over the black's own edge, each tumbling slowly and
     * jostling about its place, each of a dark texture of its own and lit as the hide over it is, so in the dark they
     * are black and in the lantern's light one sees what the dark is made of. In the light they draw in over the black
     * ({@link DepthGaze#opening}), and ease out again in the dark.
     */
    private static void iris(VertexConsumer out, double t, double s) {
        double open = DepthRenderer.funnelOpen, grow = DepthRenderer.smooth(open);
        double[] mid = blackMid(s), o = gaze.opening();
        for (int n = 0; n < IRIS_BLOCKS; n++) {
            // Each swells out of the black at its own moment as the eye opens, and sinks back into it as it shuts.
            double rise = DepthRenderer.smooth((open * 1.5 - 0.5 * unit(n, 170)) / 0.5);
            if (rise <= 0.01) {
                continue;
            }
            double size = (0.4 + 0.42 * unit(n, 171)) * Math.pow(s / BIG, 0.5), far = unit(n, 172);
            double[] d = Tumble.drift(t, 4000 + n, 0.16, 0.3);
            // Round the opening at its own place, slowly creeping round it one way or the other; its inner face leans a
            // little over the opening's edge, and one in three lies farther out. Never a neat ring: the dark stands
            // off the opening by a lump here and a lump there, slowly shifting (only ever outward: the pupils' room).
            double a = 2 * Math.PI * (n + 0.9 * unit(n, 173)) / IRIS_BLOCKS + 0.04 * t * (unit(n, 174) - 0.5);
            double lump = 1.1 * s / BIG * Math.pow(DepthLook.noise(1.7 * Math.cos(a) + 0.05 * t + 31, 1.7 * Math.sin(a) + 17), 2);
            double beyond = 0.35 * size + lump + (far > 0.66 ? 1.6 * (far - 0.66) / 0.34 * s / BIG : 0) + d[0];
            double x = (o[0] + beyond) * Math.cos(a), y = (o[1] + beyond) * Math.sin(a);
            double[] p = at(mid, x * grow, y * grow, 0.55 + size / 2 + 0.5 * unit(n, 175) + 0.5 * d[2] - 1.4 * (1 - rise));
            // Lit by the lantern as the hide over it is, but by a rule of its own and not the game's light map, which
            // at the first act's dozen blocks left a texture this dark all but black on black: nothing in the dark,
            // its own tones whole from a light of nine up.
            double[] lit = at(p, 0, 0, DepthLook.LENS_UNDER * s * open);
            double light = DepthRenderer.blockAt(DepthRenderer.cu - lit[0], lit[1] - DepthRenderer.cv, lit[2] - DepthRenderer.cw);
            // And the pupils' own white falls on the dark blocks nearest them, faintly: where no lantern is on the eye
            // it is seen by itself, and one sees which side of it the pupils have gone to.
            double glow = 0;
            for (int m = 0; m < gaze.count(); m++) {
                double[] q = gaze.at(m);
                double dx = q[0] - x, dy = q[1] - y, dz = pupilOut(m) - 0.55 - size / 2;
                glow += 0.5 * gaze.size(m) * gaze.size(m) / (0.6 + dx * dx + dy * dy + dz * dz);
            }
            int shade = (int) Math.round(255 * Math.max(DepthRenderer.smooth((light - 1) / 8), Math.min(0.9, glow) * rise));
            ownCube(out, p, size * rise, irisTumbles[n].matrix(), 0xff000000 | shade << 16 | shade << 8 | shade, FULL, 0.45);
        }
    }

    /**
     * A staring eye's pupils: each one white block of the mod's own, full bright, where its gaze has it
     * ({@link DepthGaze}): darting about the black and tumbling until it finds the player, then in its place in the
     * knot, a face turned to the player, still; smaller in the lantern's light.
     */
    private static void pupils(VertexConsumer out, double s) {
        double open = DepthRenderer.funnelOpen, grow = DepthRenderer.smooth(open);
        double[] mid = blackMid(s);
        for (int n = 0; n < gaze.count(); n++) {
            // Each swells out of the black at its own moment as the eye opens, and sinks back into it as it shuts.
            double rise = DepthRenderer.smooth((open * 1.4 - 0.4 * unit(n, 136)) / 0.6);
            if (rise <= 0.01) {
                continue;
            }
            double[] p = gaze.at(n);
            ownCube(out, at(mid, p[0] * grow, p[1] * grow, pupilOut(n) - 1.2 * (1 - rise)), gaze.size(n) * rise,
                    emitted(gaze.matrix(n)), 0xffffffff, FULL, 0.5);
        }
    }

    /**
     * A turning given in the eye's axes (its columns a cube's three axes: along, round, out) as the emitted space has
     * it (x against the body's length), for {@link #ownCube}; one axis is turned about so it stays a turning and not
     * a mirror (a cube looks the same).
     */
    private static double[][] emitted(double[][] m) {
        double[][] e = new double[3][3];
        for (int c = 0; c < 3; c++) {
            double sign = c == 0 ? -1 : 1;
            e[0][c] = -m[0][c] * sign;
            e[1][c] = (m[1][c] * B[1] + m[2][c] * N[1]) * sign;
            e[2][c] = (m[1][c] * B[2] + m[2][c] * N[2]) * sign;
        }
        return e;
    }

    /** Where {@link #cluster} left the lens this frame, for the pupils drawn after the solid pass. */
    private static double[] pupilMid;
    private static double pupilScale;
    private static int pupilsShown;

    /**
     * The swarm-cluster's pupils: each one tight clump of white blocks of the mod's own (cold, near white, full bright)
     * that touch and overlap, each block tumbling on its own wandering axes and drifting no more than about 0.15 block
     * from its place in the clump; the clumps uneven in size and apart ({@link DepthLook#pupilPlaces}), all moving as one
     * to where the eye looks; in the beam each draws together and shrinks a little, in the dark it loosens.
     */
    private static void pupilClumps(VertexConsumer out, double t) {
        if (pupilMid == null || pupilsShown == 0) {
            return;
        }
        double open = DepthRenderer.funnelOpen, lit = DepthRenderer.lit, s = pupilScale;
        double[][] places = DepthLook.pupilPlaces(pupilsShown, s);
        double loose = 1.15 - 0.4 * lit, shrink = 1 - 0.12 * lit;
        for (int n = 0; n < pupilsShown; n++) {
            double grow = DepthRenderer.smooth((open * 1.4 - 0.4 * unit(n, 136)) / 0.6);
            if (grow <= 0.01) {
                continue;
            }
            double scale = places[n][2], cx = lookX + flickX + places[n][0], cy = lookY + flickY + places[n][1];
            int blocks = 4 + (int) (unit(n, 140) * (CLUMP - 3));
            for (int k = 0; k < blocks; k++) {
                int m = n * CLUMP + k;
                double ang = 2 * Math.PI * (k + 0.4 * unit(m, 141)) / blocks, rr = k == 0 ? 0 : 0.16 * scale * loose;
                double[] d = Tumble.drift(t, m + 77, 0.08, 0.3);
                double size = scale * (0.3 + 0.1 * unit(m, 142)) * shrink * grow;
                double[] p = at(pupilMid, cx + rr * Math.cos(ang) + d[0], cy + rr * Math.sin(ang) + d[1],
                        0.9 + 0.1 * unit(m, 143) + d[2] - 0.9 * (1 - grow));
                ownCube(out, p, size, pupilTumbles[m].matrix(), 0xffffffff, FULL, -1);
            }
        }
    }

    /**
     * One cube of a texture of the mod's own (the buffer's), its middle at body point {@code p}, {@code size} across,
     * turned by {@code m}, of the colour and at the light given: emitted face by face with the texture's corners, so it
     * needs no block of its own. With a {@code dimmest} of 0 or more its faces are shaded as the lantern at the
     * player's eyes would light them, not by the game's fixed lights: a face square to the player whole, one edge-on
     * to them {@code dimmest} of it; so a block that turns a face to the player brightens as it does.
     */
    private static void ownCube(VertexConsumer out, double[] p, double size, double[][] m, int colour, int light,
                                double dimmest) {
        float cx = (float) (DepthRenderer.cu - p[0]), cy = (float) (p[1] - DepthRenderer.cv), cz = (float) (p[2] - DepthRenderer.cw);
        double h = size / 2, far = Math.max(1e-6, Math.sqrt(cx * cx + cy * cy + cz * cz));
        for (int f = 0; f < 6; f++) {
            int axis = f / 2;
            double sign = f % 2 == 0 ? -1 : 1;
            double[] n = new double[3], u = new double[3], v = new double[3];
            n[axis] = sign;
            u[(axis + 1) % 3] = 1;
            v[(axis + 2) % 3] = 1;
            double[] nr = turn(m, n), ur = turn(m, u), vr = turn(m, v);
            int tone = colour;
            float nx = (float) nr[0], ny = (float) nr[1], nz = (float) nr[2];
            if (dimmest >= 0) {
                // Toward the camera, which the emitted space is laid out round.
                double facing = Math.max(0, -(nr[0] * cx + nr[1] * cy + nr[2] * cz) / far);
                tone = colour(colour & 0xffffff, dimmest + (1 - dimmest) * Math.pow(facing, 0.7));
                // Up, which the game's own lights leave whole: the shading above is all there is.
                nx = 0;
                ny = 1;
                nz = 0;
            }
            double[][] corner = {{-1, -1, 0, 1}, {1, -1, 1, 1}, {1, 1, 1, 0}, {-1, 1, 0, 0}};
            // Wound so the face looks along its normal (culling keeps only the outside).
            boolean flip = sign < 0;
            for (int c = 0; c < 4; c++) {
                double[] q = corner[flip ? 3 - c : c];
                float x = (float) (cx + (nr[0] + ur[0] * q[0] + vr[0] * q[1]) * h);
                float y = (float) (cy + (nr[1] + ur[1] * q[0] + vr[1] * q[1]) * h);
                float z = (float) (cz + (nr[2] + ur[2] * q[0] + vr[2] * q[1]) * h);
                out.addVertex(x, y, z, tone, (float) q[2], (float) q[3], OverlayTexture.NO_OVERLAY, light, nx, ny, nz);
            }
        }
    }

    private static double[] turn(double[][] m, double[] v) {
        return new double[]{m[0][0] * v[0] + m[0][1] * v[1] + m[0][2] * v[2], m[1][0] * v[0] + m[1][1] * v[1] + m[1][2] * v[2],
                m[2][0] * v[0] + m[2][1] * v[1] + m[2][2] * v[2]};
    }

    /** The aperture: six blades of the hide's blocks sliding in and turning as a camera's shutter shuts in the beam. */
    private static void blades(VertexConsumer out, double open) {
        double shut = DepthRenderer.smooth(DepthRenderer.lit);
        double[] o = DepthLook.under(DepthRenderer.funnelU, DepthRenderer.funnelTheta, (DepthLook.LENS_UNDER - 0.9) * DepthRenderer.funnelOpen);
        double inner = 2.7 - 2.45 * shut, twist = 0.7 * shut;
        for (int k = 0; k < 6; k++) {
            for (int m = 0; m < 5; m++) {
                // Each blade a wedge widening outward, so shut they meet and close the hole.
                double r = (inner + m * 0.62) * open, a = k * Math.PI / 3 + twist + m * 0.16;
                int across = 1 + m / 2;
                for (int c = 0; c < across; c++) {
                    double off = (c - (across - 1) / 2.0) * 0.55 * open;
                    double x = r * Math.cos(a) - off * Math.sin(a), y = (r * Math.sin(a) + off * Math.cos(a)) * 1.15;
                    cube(out, DepthRenderer.skin(k, m * 7 + c, 901), at(o, x, y, 0.12 * m), 0.78 * open, 1, null);
                }
            }
        }
    }

    /**
     * A ring of {@code count} of the hide's blocks round {@code o} (body space, the eye's axes), each tumbling on its own
     * small orbit, radius {@code inner} to {@code inner + spread} times {@code tight}, sizes {@code size0} to
     * {@code size0 + sizeSpread} (bigger outward), {@code speed} times the usual, rising out of the hide as the eye
     * opens; {@code salt} keeps one ring's blocks from another's.
     */
    private static void ring(VertexConsumer out, int count, double inner, double spread, double size0, double sizeSpread,
                             double speed, double tight, int salt) {
        ring(out, MID, count, inner, spread, size0, sizeSpread, speed, tight, salt, DepthRenderer.funnelOpen);
    }

    private static void ring(VertexConsumer out, double[] o, int count, double inner, double spread, double size0,
                             double sizeSpread, double speed, double tight, int salt, double open) {
        for (int n = 0; n < count; n++) {
            int m = n + salt;
            double rise = DepthRenderer.smooth((open * 1.5 - 0.5 * unit(m, 20)) / 0.5);
            if (rise <= 0.01) {
                continue;
            }
            double c = swarmClock * speed, out01 = unit(m, 24);
            double turn = (0.5 + 1.6 * unit(m, 21)) * (unit(m, 22) < 0.3 ? -1 : 1), phase = 2 * Math.PI * unit(m, 23);
            double a = phase + turn * c, radius = (inner + spread * out01) * tight + 0.35 * Math.sin(c * (1.3 + unit(m, 25)) + phase * 3);
            double tilt = (unit(m, 26) - 0.5) * 0.7, epi = 0.25 + 0.4 * unit(m, 27), ea = c * (3 + 3 * unit(m, 28)) + phase;
            double x = radius * Math.cos(a) + epi * Math.cos(ea), y = radius * Math.sin(a) * 1.1 + epi * Math.sin(ea);
            double z = 0.4 + radius * Math.sin(a) * tilt * 0.4 + 0.5 * unit(m, 29) + 0.3 * Math.sin(ea * 0.7);
            double[] p = at(o, x, y, -1.2 + (z + 1.2) * rise);
            cube(out, DepthRenderer.skin(m, 3, 902), p, (size0 + sizeSpread * out01 * (0.6 + 0.4 * unit(m, 30))) * rise, 1,
                    spin(c * (0.6 + 1.4 * unit(m, 31)), m));
        }
    }

    /**
     * The vast swarm: a socket twenty-odd blocks across round a black that has no bottom, its blocks the bigger the
     * farther out, the outer ring of them two blocks and more, all turning slowly, heavily; deep in the black a pupil of
     * bone three blocks across that turns to the player slowly and settles slower.
     */
    private static void vast(VertexConsumer out, double open) {
        ring(out, 70, 9, 5.5, 0.5, 1.9, 0.3, 1 - 0.08 * DepthRenderer.lit, 300);
        ring(out, 40, 5.5, 3, 0.4, 0.6, 0.45, 1 - 0.08 * DepthRenderer.lit, 400);
        double r = Math.hypot(vx, vy), floor = 30 * DepthRenderer.funnelOpen * Math.pow(Math.max(0, 13 - r) / 13, 1.7);
        cube(out, DepthRenderer.bone, at(MID, vx, vy, -Math.min(floor, 4.5) + 0.2), 3 * open, 0.75, null);
    }

    /**
     * The maelstrom: blocks of the hide drawn round and down into the black, spiralling in from the rim, sinking and
     * shrinking as they go, new ones rising at the rim; while the beam is on it the whole inflow stops dead, the blocks
     * hanging where they are, and takes up again after.
     */
    private static void maelstrom(VertexConsumer out, double open) {
        for (int n = 0; n < 90; n++) {
            double f = whirlClock * (0.08 + 0.06 * unit(n, 110)) + unit(n, 111), life = f - Math.floor(f);
            double r = 8.5 * (1 - life) + 0.5, a = 2 * Math.PI * unit(n, 112) + life * (5 + 3 * unit(n, 113));
            double deep = 7 * life * life, grow = Math.min(1, life / 0.08) * (1 - life * 0.6);
            double[] p = at(MID, r * Math.cos(a), r * Math.sin(a) * 1.1, (0.8 - deep) * open);
            cube(out, DepthRenderer.skin(n, 5, 903), p, (0.6 + 0.8 * unit(n, 114)) * grow * open, 1,
                    spin(whirlClock * (0.5 + unit(n, 115)), n));
        }
    }

    /**
     * Many swarms along the flank: as the body slides past, a small socket of the hide's blocks gathers out of the
     * scattered water round each place near the player, a black lens in it and a cube of bone turned to them; behind,
     * it falls apart, its blocks flung out and sinking.
     */
    private static void sockets(VertexConsumer out, double t) {
        for (int c = 0; c < openCount; c++) {
            int n = openSlits[c];
            double[] s = slit(n);
            double formed = DepthRenderer.smooth(slitOpen[n]), sn = Math.sin(s[1]), cs = Math.cos(s[1]);
            double rr = DepthBody.radius(s[0], s[1]);
            double[] o = {s[0], rr * sn, DepthBody.centerW(s[0]) + rr * cs};
            // The socket's own axes are the flank's there (round the body at its angle).
            double[] keepB = B.clone(), keepN = N.clone();
            B[1] = cs;
            B[2] = -sn;
            N[1] = sn;
            N[2] = cs;
            for (int k = 0; k < 20; k++) {
                int m = n * 31 + k;
                double a = 2 * Math.PI * unit(m, 120) + swarmClock * (0.6 + unit(m, 121)) * (k % 3 == 0 ? -1 : 1);
                double r = 1.5 + 1.1 * unit(m, 122), fling = (1 - formed) * (2.5 + 2 * unit(m, 123));
                double[] p = at(o, (r + fling) * Math.cos(a), (r + fling) * Math.sin(a), 0.3 + 0.4 * unit(m, 124) - 1.6 * (1 - formed));
                cube(out, DepthRenderer.skin(m, 6, 904), p, (0.35 + 0.35 * unit(m, 125)) * Math.min(1, formed * 2.5), 1,
                        spin(swarmClock * (0.8 + unit(m, 126)), m));
            }
            // A round black lens: small cubes over a disc, no square to it.
            for (int k = 0; k < 21; k++) {
                int kx = k % 5 - 2, ky = k / 5 - 2;
                if (kx * kx + ky * ky > 5) {
                    continue;
                }
                cube(out, DepthRenderer.oilMesh, at(o, kx * 0.38, ky * 0.38, -0.3), 0.5 * formed, 0, null);
            }
            double look = Math.max(-0.4, Math.min(0.4, (DepthRenderer.cu - s[0]) / 10));
            cube(out, DepthRenderer.bone, at(o, look, 0, 0.12), 0.42 * formed, 1, null);
            System.arraycopy(keepB, 0, B, 0, 3);
            System.arraycopy(keepN, 0, N, 0, 3);
        }
    }

    /**
     * The swarm: the socket as some sixty of the hide's blocks, each tumbling on its own small orbit round the eye, a
     * ring that never settles; tighter and quicker while the beam is on it, rising out of the hide as it opens and
     * sinking back as it shuts. In its middle the black lens and on it a cube of bone keeping on the player.
     */
    private static void swarm(VertexConsumer out, double t, double open) {
        double agitated = DepthRenderer.lit;
        for (int n = 0; n < 64; n++) {
            double rise = DepthRenderer.smooth((DepthRenderer.funnelOpen * 1.5 - 0.5 * unit(n, 20)) / 0.5);
            if (rise <= 0.01) {
                continue;
            }
            double speed = (0.5 + 1.6 * unit(n, 21)) * (unit(n, 22) < 0.3 ? -1 : 1), c = swarmClock;
            double phase = 2 * Math.PI * unit(n, 23), a = phase + speed * c;
            double radius = (2.7 + 2.2 * unit(n, 24)) * (1 - 0.15 * agitated)
                    + 0.35 * Math.sin(c * (1.3 + unit(n, 25)) + phase * 3);
            // Its orbit tipped a little out of the hide's plane, and a small quick loop on it.
            double tilt = (unit(n, 26) - 0.5) * 0.7, epi = 0.25 + 0.4 * unit(n, 27), ea = c * (3 + 3 * unit(n, 28)) + phase;
            double x = radius * Math.cos(a) + epi * Math.cos(ea), y = radius * Math.sin(a) * 1.1 + epi * Math.sin(ea);
            double z = 0.4 + radius * Math.sin(a) * tilt + 0.5 * unit(n, 29) + 0.3 * Math.sin(ea * 0.7);
            // Out of the hide below its place as it rises.
            double[] p = at(MID, x, y, -1.2 + (z + 1.2) * rise);
            cube(out, DepthRenderer.skin(n, 3, 902), p, (0.35 + 0.45 * unit(n, 30)) * rise, 1,
                    spin(c * (0.6 + 1.4 * unit(n, 31)), n));
        }
        double[] face = lensFace();
        cube(out, DepthRenderer.bone, at(face, gx, gy, 0.05), 0.6 * open, 1, null);
    }

    // ---- the texels: lit by the world, or added light ----

    /** The variant's texels, after the skin's pass: those lit by the world, then those of added light. */
    static void texels(int eye, double t) {
        if (eye != MANY && DepthRenderer.funnelOpen <= 0.02) {
            return;
        }
        MultiBufferSource.BufferSource buffers = DeformationRenderer.buffers(); // the mod's own: under Iris the game's are drawn under the camera's matrix
        if (stares(eye)) {
            iris(DepthRenderer.turned(buffers.getBuffer(RenderType.entitySolid(IRIS))), t, scale(eye));
            buffers.endBatch();
            pupils(DepthRenderer.turned(buffers.getBuffer(RenderType.entitySolid(WHITE))), scale(eye));
            buffers.endBatch();
            return;
        }
        if (eye == SWARM_CLUSTER || eye == SWARM_CLUSTER_BIG) {
            pupilClumps(DepthRenderer.turned(buffers.getBuffer(RenderType.entitySolid(WHITE))), t);
            buffers.endBatch();
        }
        VertexConsumer lit = DepthRenderer.turned(buffers.getBuffer(RenderType.entitySolid(DepthRenderer.PUPIL)));
        switch (eye) {
            case BAR -> bar(lit);
            case DILATED -> dilated(lit);
            case BLIND -> blind(lit);
            case CLUSTER -> beadPupils(lit);
            case COMPOUND -> facets(lit);
            default -> {
            }
        }
        buffers.endBatch();
        VertexConsumer glow = DepthRenderer.turned(buffers.getBuffer(eye == EYESHINE ? GlowType.onTop(DepthRenderer.PUPIL)
                : RenderType.eyes(DepthRenderer.PUPIL)));
        switch (eye) {
            case EYESHINE -> eyeshine(glow);
            case SLIT -> slitPupil(glow);
            case LIDS -> glint(glow, t);
            case MANY -> slitPupils(glow);
            default -> {
            }
        }
        buffers.endBatch();
    }

    /**
     * Eyeshine: nothing in the dark; while the beam is on it, the hide throws it back as a hard flat almond of pale
     * green, a slit of a darker step up its middle, brighter the squarer the camera looks at it, gone when the beam
     * leaves (eased over a few ticks).
     */
    private static void eyeshine(VertexConsumer glow) {
        double[] to = toCamera(MID);
        double square = to[2] / Math.max(1e-6, len(to));
        double k = 0.62 * shine * DepthRenderer.smooth(DepthRenderer.funnelOpen)
                * (square > 0.96 ? 1 : square > 0.85 ? 0.62 : 0.32);
        if (k < 0.01) {
            return;
        }
        for (int x = -24; x < 24; x++) {
            for (int y = -11; y < 11; y++) {
                double ex = (x + 0.5) / 24, ey = (y + 0.5) / 11, edge = 1 - ex * ex;
                if (Math.abs(ey) >= edge) {
                    continue;
                }
                boolean rim = Math.abs(ey) > edge - 0.2 || Math.abs(ex) > 0.9;
                boolean slit = Math.abs(x + 0.5) < 2.2;
                int c = slit ? 0x3a4d24 : rim ? pick(0x7fa048, 0x6e8e3e, x, y) : pick(0xc4e47c, 0xb2d46c, x, y);
                tex(glow, at(MID, x * TX, y * TX, 0.3), c, k, FULL);
            }
        }
    }

    /** Slit: an upright slit of hard pale texels on the black lens, five wide in the dark, one in the beam. */
    private static void slitPupil(VertexConsumer glow) {
        double[] face = at(lensFace(), DepthRenderer.pupilA, DepthRenderer.pupilB, 0);
        double width = 1 + Math.round(4 * (1 - DepthRenderer.lit)), k = 0.65 * DepthRenderer.smooth(DepthRenderer.funnelOpen);
        for (int y = -18; y < 18; y++) {
            // Tapering to a texel at both ends, its middle column a step brighter.
            int row = (int) Math.max(1, Math.round(width * Math.sqrt(1 - Math.pow((y + 0.5) / 18, 2))));
            for (int x = -row / 2; x < row - row / 2; x++) {
                tex(glow, at(face, x * TX, y * TX, 0), x == 0 ? 0xf3e9bb : 0xc8b682, k, FULL);
            }
        }
    }

    /** Bar: an iris in three flat tones of ochre, texel by texel, across it a black bar that thins in the beam. */
    private static void bar(VertexConsumer lit) {
        double[] face = at(lensFace(), DepthRenderer.pupilA, DepthRenderer.pupilB, 0);
        int light = DepthRenderer.lightAt(face), size = 26;
        double barHalf = 4 - 2.5 * DepthRenderer.lit;
        double grow = DepthRenderer.smooth(DepthRenderer.funnelOpen);
        for (int x = -size; x < size; x++) {
            for (int y = -size; y < size; y++) {
                double r = Math.hypot(x + 0.5, y + 0.5);
                if (r >= size * grow) {
                    continue;
                }
                int c;
                if (Math.abs(y + 0.5) < barHalf && Math.abs(x + 0.5) < 19 - Math.abs(y + 0.5) * 0.5) {
                    c = 0x0c0a08;
                } else if (r < 13) {
                    c = pick(0xb88a3c, 0x9e7230, x, y);
                } else if (r < 20) {
                    c = pick(0x8a5f22, 0x76501c, x, y);
                } else {
                    c = pick(0x5a3d16, 0x4a3112, x, y);
                }
                tex(lit, at(face, x * TX, y * TX, 0), c, 1, light);
            }
        }
    }

    /** Dilated: nearly all pupil (the black lens) with a thin ring of pale iris, which widens in the beam. */
    private static void dilated(VertexConsumer lit) {
        double[] face = at(lensFace(), DepthRenderer.pupilA, DepthRenderer.pupilB, 0);
        int light = DepthRenderer.lightAt(face), size = 28;
        double grow = DepthRenderer.smooth(DepthRenderer.funnelOpen), pupil = (25 - 11 * DepthRenderer.lit) * grow;
        for (int x = -size; x < size; x++) {
            for (int y = -size; y < size; y++) {
                double r = Math.hypot(x + 0.5, y + 0.5), round = Math.atan2(y + 0.5, x + 0.5);
                // Never a neat ring: both its edges waver round it.
                double in = pupil * (1 + 0.12 * (DepthLook.noise(2.5 * Math.cos(round) + 4, 2.5 * Math.sin(round)) - 0.5));
                double out = size * grow * (1 + 0.08 * (DepthLook.noise(2.5 * Math.cos(round) + 9, 2.5 * Math.sin(round) + 3) - 0.5));
                if (r < in || r >= out) {
                    continue;
                }
                int c = r > out - 1.5 ? 0x5a6454 : unit(x * 131 + y, 81) < 0.1 ? 0x606a58 : pick(0x9aa58f, 0x848f7a, x, y);
                tex(lit, at(face, x * TX, y * TX, 0), c, 1, light);
            }
        }
    }

    /** Blind: the whole lens milky, flat tones in clouds, no pupil; it turns after the player's sounds, not the beam. */
    private static void blind(VertexConsumer lit) {
        double[] face = lensFace();
        int light = DepthRenderer.lightAt(face);
        double grow = DepthRenderer.smooth(DepthRenderer.funnelOpen);
        for (int x = -32; x < 32; x++) {
            for (int y = -40; y < 40; y++) {
                double ex = (x + 0.5) / 32, ey = (y + 0.5) / 40;
                if (ex * ex + ey * ey >= grow * grow) {
                    continue;
                }
                double cloud = DepthLook.noise(x / 9.0 + 3, y / 9.0 + 7);
                int c = cloud > 0.62 ? pick(0x9ea7a1, 0x929b95, x, y) : cloud > 0.4 ? pick(0xbec5be, 0xb1b9b3, x, y)
                        : pick(0xd5dad2, 0xc9cfc7, x, y);
                tex(lit, at(face, x * TX, y * TX, 0), c, 1, light);
            }
        }
    }

    /** The beads' pupils: two by two pale texels on each, where its look leaves it. */
    private static void beadPupils(VertexConsumer lit) {
        for (int n = 0; n < BEADS; n++) {
            double[] b = bead(n), l = beadLook[n];
            double rise = DepthRenderer.smooth((DepthRenderer.funnelOpen * 1.6 - unit(n, 7) * 0.6) / 0.6);
            double s = b[2], m = Math.max(Math.abs(l[0]), Math.max(Math.abs(l[1]), Math.abs(l[2])));
            if (rise < 0.3 || m < 1e-6) {
                continue;
            }
            double[] c = at(MID, b[0], b[1], -s / 2 - 0.06 + rise * s * 0.62);
            // Where its look leaves the cube, on that face, a hair out.
            int axis = Math.abs(l[0]) == m ? 0 : Math.abs(l[1]) == m ? 1 : 2;
            double h = s / 2 + 0.01;
            double[] p = at(c, l[0] / m * h, l[1] / m * h, l[2] / m * h);
            double[] du = axis == 0 ? B : A, dv = axis == 2 ? B : N;
            double[] corner = {p[0] - (du[0] + dv[0]) * TX, p[1] - (du[1] + dv[1]) * TX, p[2] - (du[2] + dv[2]) * TX};
            double[] out = axis == 0 ? new double[]{Math.signum(l[0]), 0, 0}
                    : axis == 1 ? scale(B, Math.signum(l[1])) : scale(N, Math.signum(l[2]));
            quad(lit, corner, scale(du, 2 * TX), scale(dv, 2 * TX), out, 0xffe6dcc2, DepthRenderer.lightAt(p));
        }
    }

    /**
     * Compound: the dome's top as small flat facets, each tipped a little its own way: dark, and each catching the
     * lantern on its own, a step or two brighter, when it turns to the camera.
     */
    private static void facets(VertexConsumer lit) {
        double open = DepthRenderer.funnelOpen;
        for (double x = -3.5; x < 3.5; x += 0.5) {
            for (double y = -3.5; y < 3.5; y += 0.5) {
                double cx = x + 0.25, cy = y + 0.25, r = Math.hypot(cx, cy);
                if (r > 3.2) {
                    continue;
                }
                double h = 1.9 * open * (1 - r * r / (3.8 * 3.8)) + 0.04, size = 0.54 * DepthRenderer.smooth(open);
                // The dome's normal, tipped by a hash.
                double sl = 2 * 1.9 * open / (3.8 * 3.8);
                int ix = (int) Math.floor(x * 2), iy = (int) Math.floor(y * 2);
                double nx = cx * sl + (unit(ix * 37 + iy, 40) - 0.5) * 0.45, ny = cy * sl + (unit(ix * 37 + iy, 41) - 0.5) * 0.45;
                double nl = Math.sqrt(nx * nx + ny * ny + 1);
                double[] n = {nx / nl, ny / nl, 1 / nl};
                double[] p = at(MID, cx, cy, h);
                double[] to = toCamera(p);
                double tl = Math.max(1e-6, len(to)), facing = (to[0] * n[0] + to[1] * n[1] + to[2] * n[2]) / tl;
                int light = DepthRenderer.lightAt(p);
                boolean seen = (light >> 4) >= 5;
                int c = seen && facing > 0.997 ? 0xb9c6da : seen && facing > 0.985 ? 0x4c566a : pick(0x0f1117, 0x15181f, ix, iy);
                // The facet: a square of half a block square to its own normal.
                double[] ua = norm3(new double[]{1 - n[0] * n[0], -n[0] * n[1], -n[0] * n[2]});
                double[] va = {n[1] * ua[2] - n[2] * ua[1], n[2] * ua[0] - n[0] * ua[2], n[0] * ua[1] - n[1] * ua[0]};
                // (Shrinking with the dome as it sinks back, so no flat field of them is left on the hide.)
                double[] du = body(scale(ua, size)), dv = body(scale(va, size));
                double[] corner = {p[0] - (du[0] + dv[0]) / 2, p[1] - (du[1] + dv[1]) / 2, p[2] - (du[2] + dv[2]) / 2};
                quad(lit, corner, du, dv, body(n), 0xff000000 | c, light);
            }
        }
    }

    /** Lids: inside the crack one hard line of glint, sliding along it with the camera as a wet light would. */
    private static void glint(VertexConsumer glow, double t) {
        double[] to = toCamera(MID);
        double open = DepthRenderer.funnelOpen;
        if (open < 0.15) {
            return;
        }
        double along = Math.max(-2.2, Math.min(2.2, -to[0] / Math.max(1e-6, len(to)) * 3)) * Math.min(1, open * 1.5);
        int half = (int) Math.round(6 + 6 * open);
        double light = Math.min(1, (DepthRenderer.lightAt(MID) >> 4) / 12.0);
        for (int x = -half; x < half; x++) {
            tex(glow, at(MID, along + x * TX, 0, -1.6), 0xeef2ff, (0.25 + 0.75 * light) * Math.min(1, open * 2), FULL);
        }
    }

    // ---- many along the flank ----

    /** Slit {@code n} of those along the flank: its middle along the body and its angle round it, or null. */
    private static double[] slit(int n) {
        double u = DepthBody.HEAD + 6 + n * 7 + 3 * unit(n, 50);
        if (u > DepthBody.BODY + 90) {
            return null;
        }
        // On a row of cells (its middle half a block off a whole height), within a few blocks of the flank's middle.
        int row = (int) Math.floor((unit(n, 51) - 0.5) * 9);
        return new double[]{u, Math.PI + Math.asin((row + 0.5) / DepthBody.radius(u, Math.PI))};
    }

    /** Whether slice {@code i} lies near an open slit (the skin's pass asks {@link #dentMany} only there). */
    static boolean nearMany(int i) {
        for (int c = 0; c < openCount; c++) {
            double[] s = slit(openSlits[c]);
            if (Math.abs(i + 0.5 - s[0]) < 3.5) {
                return true;
            }
        }
        return false;
    }

    /** How far the hide at cell middle {@code (u, v, w)} sinks into the slits along the flank. */
    static double dentMany(double u, double v, double w) {
        double theta = Math.atan2(v, w - DepthBody.centerW(u)), most = 0;
        for (int c = 0; c < openCount; c++) {
            int n = openSlits[c];
            double[] s = slit(n);
            if (Math.abs(u - s[0]) >= 2.2) {
                continue;
            }
            double round = Math.abs(Math.IEEEremainder(theta - s[1], 2 * Math.PI)) * DepthBody.RADIUS;
            double o = slitOpen[n] * Math.sqrt(1 - Math.pow((u - s[0]) / 2.2, 2));
            most = Math.max(most, round < 0.5 ? 2.6 * o : round < 1.5 ? 0.5 * o : 0);
        }
        return most;
    }

    /** In each open slit a small pupil of hard pale texels, sliding along it to keep on the player. */
    private static void slitPupils(VertexConsumer glow) {
        for (int n = 0; n < SLITS; n++) {
            double[] s = slit(n);
            if (s == null || slitOpen[n] < 0.2) {
                continue;
            }
            double sn = Math.sin(s[1]), cs = Math.cos(s[1]);
            double r = DepthBody.radius(s[0], s[1]) - 1.2;
            double[] p = {s[0] + slitPupil[n] * 1.3, r * sn, DepthBody.centerW(s[0]) + r * cs};
            double k = 0.7 * DepthRenderer.smooth((slitOpen[n] - 0.2) / 0.5);
            for (int x = -1; x < 1; x++) {
                for (int y = -1; y < 2; y++) {
                    double[] q = {p[0] + x * TX, p[1] + y * TX * cs + 0.02 * sn, p[2] - y * TX * sn + 0.02 * cs};
                    quadGlow(glow, q, sn, cs, y == 0 ? 0xe9cc84 : 0xc4a660, k);
                }
            }
        }
    }

    private static void quadGlow(VertexConsumer glow, double[] q, double sn, double cs, int c, double k) {
        double[] du = {TX, 0, 0}, dv = {0, TX * cs, -TX * sn}, n = {0, sn, cs};
        quad(glow, q, du, dv, n, colour(c, k), FULL);
    }

    // ---- small helpers ----

    /** Bead {@code n}: where it sits round the eye's middle (along, round) and how big it is. */
    private static double[] bead(int n) {
        double a = 2 * Math.PI * n / BEADS + 0.7 * unit(n, 60), r = n == 0 ? 0.3 : 1.2 + 1.9 * unit(n, 61);
        return new double[]{r * Math.cos(a), r * Math.sin(a), 0.5 + 0.35 * unit(n, 62)};
    }

    /** One texel's quad on the eye's plane (its corner at {@code p}), facing out of the hide. */
    private static void tex(VertexConsumer out, double[] p, int rgb, double k, int light) {
        quad(out, p, scale(A, TX), scale(B, TX), N, colour(rgb, k), light);
    }

    /** A quad in the body's space: corner {@code p}, sides {@code du} and {@code dv}, facing {@code n}. */
    private static void quad(VertexConsumer out, double[] p, double[] du, double[] dv, double[] n, int colour, int light) {
        // The emitted x runs against u.
        float x = (float) (DepthRenderer.cu - p[0]), y = (float) (p[1] - DepthRenderer.cv), z = (float) (p[2] - DepthRenderer.cw);
        float ux = (float) -du[0], uy = (float) du[1], uz = (float) du[2], vx = (float) -dv[0], vy = (float) dv[1], vz = (float) dv[2];
        float nx = (float) -n[0], ny = (float) n[1], nz = (float) n[2];
        if ((uy * vz - uz * vy) * nx + (uz * vx - ux * vz) * ny + (ux * vy - uy * vx) * nz < 0) {
            float sx = ux, sy = uy, sz = uz;
            ux = vx;
            uy = vy;
            uz = vz;
            vx = sx;
            vy = sy;
            vz = sz;
        }
        vertex(out, x, y, z, colour, light, nx, ny, nz);
        vertex(out, x + ux, y + uy, z + uz, colour, light, nx, ny, nz);
        vertex(out, x + ux + vx, y + uy + vy, z + uz + vz, colour, light, nx, ny, nz);
        vertex(out, x + vx, y + vy, z + vz, colour, light, nx, ny, nz);
    }

    private static void vertex(VertexConsumer out, float x, float y, float z, int colour, int light, float nx, float ny,
                               float nz) {
        out.addVertex(x, y, z, colour, 0.5f, 0.5f, OverlayTexture.NO_OVERLAY, light, nx, ny, nz);
    }

    /**
     * One block copy centred at body point {@code p}, {@code size} of a block, lit by the world there times
     * {@code dim} (a negative dim: that shade whatever the light), turned by {@code spin} about its middle if given.
     */
    static void cube(VertexConsumer out, VertexList mesh, double[] p, double size, double dim, double[][] spin) {
        cube(out, mesh, p, size, dim, spin, p, 0);
    }

    /**
     * {@link #cube}, lit by the world's light at body point {@code litAt} instead of at its middle, and never by less
     * than block light {@code least}.
     */
    static void cube(VertexConsumer out, VertexList mesh, double[] p, double size, double dim, double[][] spin,
                     double[] litAt, double least) {
        if (size <= 0.01) {
            return;
        }
        double x = DepthRenderer.cu - p[0] - 0.5, y = p[1] - DepthRenderer.cv - 0.5, z = p[2] - DepthRenderer.cw - 0.5;
        double light = Math.min(15, DepthRenderer.blockAt(DepthRenderer.cu - litAt[0], litAt[1] - DepthRenderer.cv,
                litAt[2] - DepthRenderer.cw) * 1.3);
        light = Math.max(light, least);
        float shade = (float) (dim < 0 ? -dim : dim * Math.min(1, 0.1 + 0.9 * light / 5));
        VertexConsumer to = spin == null ? out : new Spun(out, (float) x + 0.5f, (float) y + 0.5f, (float) z + 0.5f, spin);
        mesh.emitLitGrown(to, (float) x, (float) y, (float) z, (float) ((size - 1) / 2), (int) Math.round(light * 16), shade);
    }

    /** A turning about two axes at angle {@code a}, the axes hashed by {@code n}. */
    private static double[][] spin(double a, int n) {
        double b = a * (0.6 + 0.8 * unit(n, 70)) + n, ca = Math.cos(a + n), sa = Math.sin(a + n), cb = Math.cos(b), sb = Math.sin(b);
        return new double[][]{{ca, -sa * cb, sa * sb}, {sa, ca * cb, -ca * sb}, {0, sb, cb}};
    }

    /** Passes vertices on turned about a middle (the emitted space's), normals with them. */
    private static final class Spun implements VertexConsumer {
        private final VertexConsumer to;
        private final float cx, cy, cz;
        private final double[][] m;

        Spun(VertexConsumer to, float cx, float cy, float cz, double[][] m) {
            this.to = to;
            this.cx = cx;
            this.cy = cy;
            this.cz = cz;
            this.m = m;
        }

        @Override
        public void addVertex(float x, float y, float z, int color, float u, float v, int overlay, int light, float nx,
                              float ny, float nz) {
            float px = x - cx, py = y - cy, pz = z - cz;
            to.addVertex(cx + (float) (m[0][0] * px + m[0][1] * py + m[0][2] * pz),
                    cy + (float) (m[1][0] * px + m[1][1] * py + m[1][2] * pz),
                    cz + (float) (m[2][0] * px + m[2][1] * py + m[2][2] * pz), color, u, v, overlay, light,
                    (float) (m[0][0] * nx + m[0][1] * ny + m[0][2] * nz), (float) (m[1][0] * nx + m[1][1] * ny + m[1][2] * nz),
                    (float) (m[2][0] * nx + m[2][1] * ny + m[2][2] * nz));
        }

        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            throw new UnsupportedOperationException();
        }

        @Override
        public VertexConsumer setColor(int r, int g, int b, int a) {
            throw new UnsupportedOperationException();
        }

        @Override
        public VertexConsumer setUv(float u, float v) {
            throw new UnsupportedOperationException();
        }

        @Override
        public VertexConsumer setUv1(int u, int v) {
            throw new UnsupportedOperationException();
        }

        @Override
        public VertexConsumer setUv2(int u, int v) {
            throw new UnsupportedOperationException();
        }

        @Override
        public VertexConsumer setNormal(float x, float y, float z) {
            throw new UnsupportedOperationException();
        }
    }

    /** A vector of the eye's axes (along, round, out) in the body's space. */
    private static double[] body(double[] e) {
        return new double[]{e[0], e[1] * B[1] + e[2] * N[1], e[1] * B[2] + e[2] * N[2]};
    }

    /** One of two tones by a hash of the texel: the game's grain, never a gradient. */
    private static int pick(int a, int b, int x, int y) {
        return unit(x * 131 + y, 80) < 0.5 ? a : b;
    }

    /** An opaque colour of {@code rgb} times {@code k} (added light carries its strength in its colour). */
    private static int colour(int rgb, double k) {
        int r = (int) Math.round((rgb >> 16 & 255) * k), g = (int) Math.round((rgb >> 8 & 255) * k), b = (int) Math.round((rgb & 255) * k);
        return 0xff000000 | Math.min(255, r) << 16 | Math.min(255, g) << 8 | Math.min(255, b);
    }

    private static double[] scale(double[] v, double k) {
        return new double[]{v[0] * k, v[1] * k, v[2] * k};
    }

    private static double len(double[] v) {
        return Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
    }

    private static double[] norm3(double[] v) {
        return scale(v, 1 / Math.max(1e-9, len(v)));
    }

    private static double unit(int n, int salt) {
        return DepthLook.unit(n, salt, 0, 77);
    }
}
