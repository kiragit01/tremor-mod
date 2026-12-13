package tremor.client.render;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import tremor.core.depth.DepthBody;
import tremor.core.depth.DepthGaze;
import tremor.core.depth.DepthLook;
import tremor.core.depth.DepthMotion;
import tremor.core.depth.Tumble;

/**
 * The creature's eye, the staring one (the owner's, 2026-11-28: the other variants are gone): the swarm of several
 * pupils on black, made to look, where {@link DepthRenderer#funnel} keeps the eye on the flank (eased after the
 * player); the hide's own columns pushed in round it ({@link #dent}), real block copies lit by the world, its dark
 * blocks and pupils; nothing soft, and whatever comes or goes swells, sinks or fades. What its pupils do is
 * {@link DepthGaze}'s, and here they are only drawn. Also the one cube copy the maw's teeth and whirl are drawn with
 * ({@link #cube}).
 */
final class DepthEyes {
    /** How many times the old lens across the eye is (it was the big swarm-cluster's). */
    static final double BIG = 1.6;

    private static final int FULL = 0xF000F0;

    /** The pupils' own texture (tools/depth_pupil_texture.py). */
    private static final net.minecraft.resources.ResourceLocation WHITE = new net.minecraft.resources.ResourceLocation(
            tremor.Tremor.MODID, "textures/entity/depth/pupil_block.png");

    /** The staring eyes' dark blocks' own texture (the same generator). */
    private static final net.minecraft.resources.ResourceLocation IRIS = new net.minecraft.resources.ResourceLocation(
            tremor.Tremor.MODID, "textures/entity/depth/iris_block.png");

    private DepthEyes() {
    }

    // ---- when it is open, and its frame on the flank ----

    /**
     * How far open the eye is at {@code t}: sharp, but seen; and it does not shut as the body sets off: it is carried

     * away along the flank still turned to the player, and shuts only once the dark has it.
     */
    static double open(double t) {
        double opened = Math.max(0, Math.min(1, (t - DepthMotion.OPEN_AT) / STARE_OPENS));
        double closed = Math.max(0, Math.min(1, (t - DepthMotion.LEAVE_AT - STARE_STAYS) / 1.0));
        double o = opened * (1 - closed);
        return o * o * (3 - 2 * o);
    }

    /** How far from its middle along the body the eye pushes the hide (blocks). */
    static double reach() {
        return DepthLook.FUNNEL_R * STARE_SOCKET + 4;
    }

    /**
     * How long the eye's place on the flank takes to come after the player (seconds; the renderer eases it): it crawls,
     * its pupils doing the following, and once the body sets off it stays where it is on the hide; it stays where it
     * opened until it has found the player, and only then comes to their side.
     */
    static double travel(double t) {
        return t < DepthMotion.OPEN_AT + DepthGaze.FIND_AFTER + DepthGaze.FIND_OVER || t >= DepthMotion.LEAVE_AT
                ? Double.POSITIVE_INFINITY : STARE_CRAWL;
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

    /** The body point {@code p} from {@code o}, in the eye's axes (along, round, out). */
    private static double[] toward(double[] o, double[] p) {
        double du = p[0] - o[0], dv = p[1] - o[1], dw = p[2] - o[2];
        return new double[]{du, dv * B[1] + dw * B[2], dv * N[1] + dw * N[2]};
    }

    // ---- the hide pushed in or out ----

    /** How far the hide is pushed in (blocks) at {@code r}, the ragged distance from the eye's middle. */

    static double dent(double r, double open, double throat) {
        return DepthLook.funnelDepth(r / STARE_SOCKET, open, throat);
    }

    // ---- per frame ----

    /** The swarm's own time, running quicker while the beam is on it (so nothing jumps as it quickens). */
    private static double swarmClock;

    /** Moves what eases this frame ({@code dt} seconds of the scene's time). */
    static void update(double t, double dt) {
        frame(t);
        swarmClock += dt * (1 + 0.8 * DepthRenderer.lit);
        stare(t, dt);
    }

    // ---- the solid pass: block copies, turned with the body ----

    /** The eye's block copies, in the skin's own pass. */
    static void solid(VertexConsumer out, double t) {
        if (DepthRenderer.funnelOpen <= 0.02) {
            return;
        }
        double s = BIG;
        // The socket's blocks orbit outside the dark ones round the black, over the funnel's slope.
        ring(out, 120, 3.8 * s, 2.6 * s, 0.4, 0.6, 0.8, 1 - 0.1 * gaze.lit(), 500);
        black(out, t, s * STARE_BLACK, blackMid(s));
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
     * Where the eye's place on the flank ought to be (along the body, round it): toward where the player looks, along
     * {@code (lu, lv, lw)} in the body's space, else {@code beside} them (the renderer's own); {@code shut}, the place
     * it will open at.
     */
    static double[] place(double[] beside, boolean shut, double lu, double lv, double lw) {
        double gap = Math.max(0, Math.hypot(DepthRenderer.sv, DepthRenderer.sw) - DepthBody.RADIUS);
        double[] seen = DepthLook.funnelSeen(DepthRenderer.su, DepthRenderer.sv, DepthRenderer.sw, lu, lv, lw,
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

    private static double[] gazeLight;

    private static Tumble[] irisTumbles;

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

    /**
     * The gaze's rehearsal ({@link DepthRenderer#rehearse}): a gaze of its own, never drawn, run through the first
     * seconds of an opening (darting, finding the player, holding, the lantern on it), so its code is compiled before
     * the eye opens; on two slow cores its first run cost a frame of 100 ms. Nothing of the eye's own gaze moves.
     */
    static void rehearseGaze(double t) {
        double s = BIG;
        DepthGaze g = new DepthGaze(DepthLook.starePupils(), DepthLook.LENS_A * s * STARE_BLACK,
                DepthLook.LENS_B * s * STARE_BLACK, DepthLook.stareRoll(), 31);
        double[] light = new double[g.count()];
        Tumble tumble = new Tumble(3001, 0.05, 0.9);
        for (int n = 0; n < 60; n++) {
            if (n == 40) {
                java.util.Arrays.fill(light, 1);
            }
            g.advance(t + n * 0.05, 0.05, 0.3 * Math.sin(n), 0.2 * Math.cos(n), 6, light);
            tumble.advance(t + n * 0.05, 0.05);
        }
    }

    /** Moves the staring eye's gaze this frame: where the player is from it, and the lantern's light on each pupil. */
    private static void stare(double t, double dt) {
        double s = BIG;
        if (gaze == null) {
            gaze = new DepthGaze(DepthLook.starePupils(), DepthLook.LENS_A * s * STARE_BLACK,
                    DepthLook.LENS_B * s * STARE_BLACK, DepthLook.stareRoll(), 31);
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
        // It looks at the player's own eyes, not at where the camera hangs (the third person, a film's or a replay's).
        double[] who = {DepthRenderer.su, DepthRenderer.sv, DepthRenderer.sw};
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
                VertexList.put(out, x, y, z, tone, (float) q[2], (float) q[3], light, nx, ny, nz);
            }
        }
    }

    private static double[] turn(double[][] m, double[] v) {
        return new double[]{m[0][0] * v[0] + m[0][1] * v[1] + m[0][2] * v[2], m[1][0] * v[0] + m[1][1] * v[1] + m[1][2] * v[2],
                m[2][0] * v[0] + m[2][1] * v[1] + m[2][2] * v[2]};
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

    // ---- the texels: lit by the world, or added light ----

    /** The eye's texels, after the skin's pass: the dark blocks round the opening, then the pupils. */
    static void texels(double t) {
        if (DepthRenderer.funnelOpen <= 0.02) {
            return;
        }
        if (DepthRenderer.rehearsing) {
            iris(DepthRenderer.turned(DepthRenderer.NOWHERE), t, BIG);
            pupils(DepthRenderer.turned(DepthRenderer.NOWHERE), BIG);
            return;
        }
        MultiBufferSource.BufferSource buffers = DeformationRenderer.buffers(); // the mod's own: under Iris the game's are drawn under the camera's matrix
        iris(DepthRenderer.turned(buffers.getBuffer(RenderType.entitySolid(IRIS))), t, BIG);
        buffers.endBatch();
        pupils(DepthRenderer.turned(buffers.getBuffer(RenderType.entitySolid(WHITE))), BIG);
        buffers.endBatch();
    }

    // ---- the cube copies ----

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
        DepthRenderer.vertices += mesh.emitLitGrown(to, (float) x, (float) y, (float) z, (float) ((size - 1) / 2),
                (int) Math.round(light * 16), shade);
    }

    /** One turning consumer for every cube of the maw, set anew for each (they are drawn one at a time). */
    private static final Spun SPUN = new Spun(null, 0, 0, 0, null);

    /**
     * {@link #cube} at body point {@code (u, v, w)}, lit there but never by less than block light {@code least}: the
     * maw's teeth and whirl, thousands of blocks a frame. None is drawn that lies wholly out of view, no face of one
     * turned away from the camera (the game would throw that away itself), so nothing seen changes
     * ({@link DepthRenderer#cubeHidden}); and nothing is made anew for one.
     */
    static void cube(VertexConsumer out, VertexList mesh, double u, double v, double w, double size, double dim,
                     double[][] spin, double least) {
        if (size <= 0.01) {
            return;
        }
        double x = DepthRenderer.cu - u - 0.5, y = v - DepthRenderer.cv - 0.5, z = w - DepthRenderer.cw - 0.5;
        int hidden = DepthRenderer.cubeHidden(x + 0.5, y + 0.5, z + 0.5, size, spin);
        if (hidden < 0) {
            return;
        }
        double light = Math.max(Math.min(15, DepthRenderer.blockAt(x + 0.5, y + 0.5, z + 0.5) * 1.3), least);
        float shade = (float) (dim < 0 ? -dim : dim * Math.min(1, 0.1 + 0.9 * light / 5));
        VertexConsumer to = spin == null ? out : SPUN.set(out, (float) x + 0.5f, (float) y + 0.5f, (float) z + 0.5f, spin);
        DepthRenderer.vertices += mesh.emitLitGrown(to, (float) x, (float) y, (float) z, (float) ((size - 1) / 2), hidden,
                (int) Math.round(light * 16), shade);
    }

    /** A turning about two axes at angle {@code a}, the axes hashed by {@code n}. */
    private static double[][] spin(double a, int n) {
        double b = a * (0.6 + 0.8 * unit(n, 70)) + n, ca = Math.cos(a + n), sa = Math.sin(a + n), cb = Math.cos(b), sb = Math.sin(b);
        return new double[][]{{ca, -sa * cb, sa * sb}, {sa, ca * cb, -ca * sb}, {0, sb, cb}};
    }

    /** Passes vertices on turned about a middle (the emitted space's), normals with them. */
    private static final class Spun implements VertexConsumer, VertexList.Whole {
        private VertexConsumer to;
        private float cx, cy, cz;
        private double[][] m;

        Spun(VertexConsumer to, float cx, float cy, float cz, double[][] m) {
            set(to, cx, cy, cz, m);
        }

        Spun set(VertexConsumer to, float cx, float cy, float cz, double[][] m) {
            this.to = to;
            this.cx = cx;
            this.cy = cy;
            this.cz = cz;
            this.m = m;
            return this;
        }

        @Override
        public void vertex(float x, float y, float z, float red, float green, float blue, float alpha, float u, float v,
                           int overlay, int light, float nx, float ny, float nz) {
            float px = x - cx, py = y - cy, pz = z - cz;
            to.vertex(cx + (float) (m[0][0] * px + m[0][1] * py + m[0][2] * pz),
                    cy + (float) (m[1][0] * px + m[1][1] * py + m[1][2] * pz),
                    cz + (float) (m[2][0] * px + m[2][1] * py + m[2][2] * pz), red, green, blue, alpha, u, v, overlay,
                    light, (float) (m[0][0] * nx + m[0][1] * ny + m[0][2] * nz),
                    (float) (m[1][0] * nx + m[1][1] * ny + m[1][2] * nz), (float) (m[2][0] * nx + m[2][1] * ny + m[2][2] * nz));
        }

        /** {@link #vertex} with its colour whole (VertexList.put): turned the same way. */
        @Override
        public void put(float x, float y, float z, int argb, float u, float v, int light, float nx, float ny, float nz) {
            float px = x - cx, py = y - cy, pz = z - cz;
            VertexList.put(to, cx + (float) (m[0][0] * px + m[0][1] * py + m[0][2] * pz),
                    cy + (float) (m[1][0] * px + m[1][1] * py + m[1][2] * pz),
                    cz + (float) (m[2][0] * px + m[2][1] * py + m[2][2] * pz), argb, u, v, light,
                    (float) (m[0][0] * nx + m[0][1] * ny + m[0][2] * nz), (float) (m[1][0] * nx + m[1][1] * ny + m[1][2] * nz),
                    (float) (m[2][0] * nx + m[2][1] * ny + m[2][2] * nz));
        }

        @Override
        public VertexConsumer vertex(double x, double y, double z) {
            throw new UnsupportedOperationException();
        }

        @Override
        public VertexConsumer color(int r, int g, int b, int a) {
            throw new UnsupportedOperationException();
        }

        @Override
        public VertexConsumer uv(float u, float v) {
            throw new UnsupportedOperationException();
        }

        @Override
        public VertexConsumer overlayCoords(int u, int v) {
            throw new UnsupportedOperationException();
        }

        @Override
        public VertexConsumer uv2(int u, int v) {
            throw new UnsupportedOperationException();
        }

        @Override
        public VertexConsumer normal(float x, float y, float z) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void endVertex() {
            throw new UnsupportedOperationException();
        }

        @Override
        public void defaultColor(int r, int g, int b, int a) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void unsetDefaultColor() {
            throw new UnsupportedOperationException();
        }
    }

    /** A vector of the eye's axes (along, round, out) in the body's space. */
    private static double[] body(double[] e) {
        return new double[]{e[0], e[1] * B[1] + e[2] * N[1], e[1] * B[2] + e[2] * N[2]};
    }

    /** An opaque colour of {@code rgb} times {@code k} (added light carries its strength in its colour). */
    private static int colour(int rgb, double k) {
        int r = (int) Math.round((rgb >> 16 & 255) * k), g = (int) Math.round((rgb >> 8 & 255) * k), b = (int) Math.round((rgb & 255) * k);
        return 0xff000000 | Math.min(255, r) << 16 | Math.min(255, g) << 8 | Math.min(255, b);
    }

    private static double len(double[] v) {
        return Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
    }

    private static double unit(int n, int salt) {
        return DepthLook.unit(n, salt, 0, 77);
    }
}
