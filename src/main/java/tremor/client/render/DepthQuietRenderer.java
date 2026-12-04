package tremor.client.render;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CompletableFuture;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.event.TickEvent;
import org.joml.Quaternionf;
import tremor.Tremor;
import tremor.client.depth.DepthClient;
import tremor.client.sound.TrialSoundscape;
import tremor.client.sound.TrialSounds;
import tremor.core.depth.DepthBody;
import tremor.core.depth.DepthChase;
import tremor.core.depth.DepthQuiet;
import tremor.core.depth.DepthSpine;
import tremor.network.TremorDepthPayload;
import tremor.network.TremorHuntPayload;
import tremor.sound.TrialCue;

/**
 * Plays the Depth's quiet stretches' small events ({@link DepthQuiet}) on the client, each cheap and none popping in or
 * out:
 * <ul>
 *   <li>a distant call: the creature's moan, quiet and low, from somewhere far off in the dark;</li>
 *   <li>a vast mass passing far below: a coarse copy of the creature's body ({@link DepthQuiet#coarse}) moving along
 *   its own spine ({@link DepthSpine}), drawn as the sun is, going along with the swimmer, so it reads as far beyond
 *   the fog however near it is drawn: a slow shape a little darker than the water, swelling in and fading, under the
 *   body's own passing sound, lower ({@link TrialSoundscape#mass});</li>
 *   <li>bubbles rising from below in front of the swimmer: the game's own, seen where the lantern's light is;</li>
 *   <li>a route lantern faltering for a moment ({@link #lantern}, DepthRenderer's hook);</li>
 *   <li>debris sinking past: small blocks tumbling down out of the dark through the lantern's light and on;</li>
 *   <li>far off in the dark a dim eye of hard pixels opening, its pupil finding the swimmer, and closing;</li>
 *   <li>rarely, another creature as huge: the same coarse copy drawn in the water's own colour, so it is never seen,
 *   until a cloud of plankton far behind it flares up in hard pixels and dies over about a second, and for that
 *   instant its outline shows against it, bent as it swims;</li>
 *   <li>and the four round the swimmer, which show no far thing ({@link DepthQuietNear}): the first shelter's far
 *   lights hidden and shown again, small fish fleeing past, one of them come to the lamp, a current streaming the
 *   snow.</li>
 * </ul>
 * Everything is drawn through the mod's own buffers (under Iris the game's are drawn under the camera's matrix), the
 * far things at {@link #FAR} blocks or less, past the fog and with no fog of their own (the game's untextured quads),
 * every colour mixed from the fog's: nothing of theirs is darker or lighter than the water unless meant.
 */
public final class DepthQuietRenderer {
    private static final int CALL = DepthQuiet.Kind.CALL.ordinal(), MASS = DepthQuiet.Kind.MASS.ordinal(),
            BUBBLES = DepthQuiet.Kind.BUBBLES.ordinal(), FALTER = DepthQuiet.Kind.FALTER.ordinal(),
            DEBRIS = DepthQuiet.Kind.DEBRIS.ordinal(), EYE = DepthQuiet.Kind.EYE.ordinal(),
            SILHOUETTE = DepthQuiet.Kind.SILHOUETTE.ordinal();
    /** From this kind on, the events round the swimmer ({@link DepthQuietNear}). */
    private static final int NEAR = DepthQuiet.Kind.HIDDEN.ordinal();
    private static final int FULL = 0xF000F0;
    /**
     * How far off the far things are drawn (blocks), at most: inside the floor 110 blocks down and the surface 90 up
     * for every way they are drawn in (a little below level to a little above), which would hide them otherwise, the
     * fog having made them the water's colour.
     */
    private static final double FAR = 150;
    /** How much darker than the water the mass below grows at most. */
    private static final double MASS_DARK = 0.75;
    /** The middle of the far body's length, where it is at the event's middle (its flare, for the silhouette). */
    private static final double MID_U = 380;
    /** The plankton's light at a cloud's edge and its middle. */
    private static final float[] PLANKTON = {0.18f, 0.66f, 0.92f}, PLANKTON_CORE = {0.66f, 0.95f, 1.0f};
    /** The far eye's colour, how bright it is at most, and its texel (degrees across). */
    private static final float[] EYE_COLOUR = {0.86f, 0.72f, 0.38f};
    private static final double EYE_DIM = 0.55, EYE_TEXEL = 0.42;
    /** The eye's almond: half its width (texels) in its middle row and the rows above and below it, outward. */
    private static final int[] EYE_HALF = {7, 6, 5, 3};
    private static final BlockState[] DEBRIS_BLOCKS = {Blocks.COBBLED_DEEPSLATE.defaultBlockState(),
            Blocks.TUFF.defaultBlockState(), Blocks.GRAVEL.defaultBlockState(), Blocks.DEEPSLATE.defaultBlockState(),
            Blocks.BASALT.defaultBlockState(), Blocks.BONE_BLOCK.defaultBlockState()};
    /** A coarse face's four corners in its cell (0 or 1 along u, v, w), by its side. */
    private static final int[][][] CORNER = new int[6][4][3];

    static {
        int[][] square = {{0, 0}, {1, 0}, {1, 1}, {0, 1}};
        for (int d = 0; d < 6; d++) {
            int a = d < 2 ? 1 : d < 4 ? 2 : 0, b = (a + 1) % 3, c = (a + 2) % 3;
            for (int n = 0; n < 4; n++) {
                CORNER[d][n][a] = DepthQuiet.STEP[d][a] > 0 ? 1 : 0;
                CORNER[d][n][b] = square[n][0];
                CORNER[d][n][c] = square[n][1];
            }
        }
    }

    private static final Random random = new Random();
    private static DepthQuiet.Clock clock;
    private static long clockFor = Long.MIN_VALUE;
    private static double lastT = Double.NaN;
    /** The event playing (-1 none), when it began (seconds into the scene), and whether a command asked for it. */
    private static int kind = -1;
    private static double began;
    private static boolean forced;
    /** Eases to nothing over a second once the stretch is no longer quiet: the creature set off meanwhile. */
    private static double hush = 1;
    /** Which way it is from the camera (a unit vector), and the level way square to it, the view's right. */
    private static double[] dir = {1, 0, 0}, right = {0, 0, 1};
    // This event's frame cost, for the log.
    private static int frames;
    private static long nanos, most;

    // The far creature: its coarse faces, its spine, and its way: an arc round o of radius arcR, at arc length 0 at
    // o + arcR * a going along b, at farR from the camera; its speed; when its flare is; the cloud's texels.
    private static CompletableFuture<int[]> coarse;
    private static final DepthSpine SPINE = new DepthSpine();
    private static final double[] BEND_V = new double[DepthBody.LENGTH], BEND_W = new double[DepthBody.LENGTH];
    private static double[] arcO, arcA, arcB, viewUp;
    private static double arcR, farR, farSpeed, midAt, flashAt;
    /** Per texel: x, y, z (from the camera, at the creature's own scale), size, delay, twinkle's phase, strength, core. */
    private static float[] cloud = new float[0];

    // The eye: where its pupil starts.
    private static int pupilFrom;

    // The faltering lantern: the one picked (as it was drawn last), the best seen while picking, and its flame's steps.
    private static double[] lantern, best;
    private static double bestAhead;
    private static final int[] FLAME = new int[44];

    // The springs bubbles rise from.
    private static final List<double[]> springs = new ArrayList<>();

    /**
     * A piece of debris: its block, where it is now and a tick ago, its way, its tumble, its size, its age, the heights
     * it sinks from and to.
     */
    private static final class Piece {
        BlockState state;
        double x, y, z, ox, oy, oz, vx, vy, vz, ax, ay, az, spin, turn, size, delay, age, top, bottom;
    }

    /**
     * Over how many blocks of its fall a piece grows out of nothing and shrinks back to nothing at its end (one or two
     * seconds at its pace): under a shader pack the water is clear and bright, and one that came or went at once was
     * seen to.
     */
    private static final double DEBRIS_FADE = 2;

    private static final List<Piece> pieces = new ArrayList<>();

    private DepthQuietRenderer() {
    }

    // ---- the clock and the events' ticks ----

    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.isPaused()) {
            return;
        }
        double t = DepthClient.time(0);
        if (!(t >= 0)) {
            end();
            pieces.clear();
            DepthQuietNear.clear();
            lastT = Double.NaN;
            return;
        }
        if (coarse == null) {
            coarse = CompletableFuture.supplyAsync(DepthQuiet::coarse);
        }
        TremorDepthPayload s = DepthClient.state();
        if (clock == null || clockFor != s.start() || t < lastT - 1) {
            // A new run, or the scene's time set back (a film's jump): a new clock, nothing left playing.
            clock = new DepthQuiet.Clock(s.seed() ^ s.start() ^ Double.doubleToLongBits(t));
            clockFor = s.start();
            end();
            DepthQuietNear.clear();
        }
        lastT = t;
        TremorHuntPayload h = DepthClient.hunt();
        boolean up = h.opening() == 1, busy = s.chase() >= 0 || h.on() || s.tunnels() >= 0;
        var who = tremor.client.Subject.of(mc);
        var camera = mc.gameRenderer.getMainCamera();
        Vec3 eyes = who != null ? who.getEyePosition() : camera.getPosition();
        Vec3 look = who != null ? who.getViewVector(1) : new Vec3(camera.getLookVector());
        int due = clock.tick(t, up, s.play(), busy, DepthClient.routeShown(), DepthQuietNear.farLights(eyes, look, t, false),
                DepthQuietNear.lamp(eyes, look)), asked = DepthQuiet.forced;
        if (asked >= 0) {
            DepthQuiet.forced = -1;
            begin(mc, asked, t, !DepthQuiet.forcedNatural, eyes, look);
        } else if (due >= 0 && kind < 0) {
            begin(mc, due, t, false, eyes, look);
        }
        hush = forced || DepthQuiet.quiet(t, up, s.play(), busy) ? 1 : Math.max(0, hush - 0.05);
        if (kind >= 0) {
            step(mc, t - began, look);
        }
        DepthQuietNear.swim(eyes, look, t);
        sink();
    }

    private static void begin(Minecraft mc, int k, double t, boolean asked, Vec3 eyes, Vec3 look) {
        end();
        if (k >= NEAR && !DepthQuietNear.begin(k, eyes, look, t, asked)) {
            return;
        }
        kind = k;
        began = t;
        forced = asked;
        hush = 1;
        double flat = Math.max(1e-6, Math.hypot(look.x, look.z)), fx = look.x / flat, fz = look.z / flat;
        // Near where the swimmer looks, so that it may be seen but is not always: in front when asked for.
        double turn = (random.nextDouble() * 2 - 1) * (asked ? 0.15 : 0.8);
        double pitch = Math.toRadians(k == MASS ? -14 - 10 * random.nextDouble() : k == EYE ? -10 + 14 * random.nextDouble()
                : k == SILHOUETTE ? -12 + 18 * random.nextDouble() : 0);
        double dx = fx * Math.cos(turn) - fz * Math.sin(turn), dz = fx * Math.sin(turn) + fz * Math.cos(turn);
        dir = new double[]{dx * Math.cos(pitch), Math.sin(pitch), dz * Math.cos(pitch)};
        right = new double[]{-dz, 0, dx};
        Tremor.LOGGER.info("depth quiet: {} at {} s{}", DepthQuiet.Kind.values()[k],
                String.format(java.util.Locale.ROOT, "%.1f", t), asked ? " (asked for)" : "");
        if (k == CALL) {
            double a = random.nextDouble() * 2 * Math.PI;
            TrialSounds.at(TrialCue.LEVIATHAN_MOAN, eyes.add(80 * Math.cos(a), -18, 80 * Math.sin(a)),
                    0.22f + 0.12f * random.nextFloat(), 0.84f + 0.1f * random.nextFloat());
        } else if (k == MASS || k == SILHOUETTE) {
            far(k == MASS, asked);
        } else if (k == BUBBLES) {
            springs.clear();
            for (int n = 1 + random.nextInt(3); n > 0; n--) {
                double ahead = 3.5 + 3 * random.nextDouble(), across = (random.nextDouble() * 2 - 1) * 2.5;
                springs.add(new double[]{eyes.x + fx * ahead - fz * across, eyes.y - 5 - 2 * random.nextDouble(),
                        eyes.z + fz * ahead + fx * across});
            }
        } else if (k == FALTER) {
            lantern = best = null;
            bestAhead = Math.cos(Math.toRadians(asked ? 70 : 40));
            for (int n = 0; n < FLAME.length; n++) {
                // Sputtering, deepest in the middle, then caught again: never quite the same twice.
                double deep = Math.sin(Math.PI * n / (FLAME.length - 1));
                FLAME[n] = (int) Math.max(0, Math.round(15 - deep * (5 + 10 * random.nextDouble())));
            }
        } else if (k == DEBRIS) {
            for (int n = 5 + random.nextInt(4); n > 0; n--) {
                Piece p = new Piece();
                p.state = DEBRIS_BLOCKS[random.nextInt(DEBRIS_BLOCKS.length)];
                double ahead = 3.5 + 5 * random.nextDouble(), across = (random.nextDouble() * 2 - 1) * 4;
                // From high enough that no light reaches it and the fog has it half, down as far.
                p.x = p.ox = eyes.x + fx * ahead - fz * across;
                p.y = p.oy = eyes.y + 14 + 4 * random.nextDouble();
                p.z = p.oz = eyes.z + fz * ahead + fx * across;
                p.top = p.y;
                p.bottom = eyes.y - 16;
                double drift = random.nextDouble() * 2 * Math.PI, sway = 0.05 + 0.1 * random.nextDouble();
                p.vx = sway * Math.cos(drift);
                p.vz = sway * Math.sin(drift);
                p.vy = -(1 + 0.6 * random.nextDouble());
                double ax = random.nextGaussian(), ay = random.nextGaussian(), az = random.nextGaussian();
                double al = Math.max(1e-6, Math.sqrt(ax * ax + ay * ay + az * az));
                p.ax = ax / al;
                p.ay = ay / al;
                p.az = az / al;
                p.spin = Math.toRadians(25 + 45 * random.nextDouble()) * (random.nextBoolean() ? 1 : -1);
                p.turn = random.nextDouble() * 2 * Math.PI;
                p.size = 0.18 + 0.24 * random.nextDouble();
                p.delay = 3 * random.nextDouble();
                pieces.add(p);
            }
        } else if (k == EYE) {
            pupilFrom = random.nextBoolean() ? 2 : -2;
        }
    }

    /** The event's tick, {@code tau} seconds after it began. */
    private static void step(Minecraft mc, double tau, Vec3 look) {
        if (tau < 0 || tau > DepthQuiet.LASTS[kind]) {
            end();
            return;
        }
        Vec3 ear = mc.gameRenderer.getMainCamera().getPosition();
        if (kind >= NEAR) {
            DepthQuietNear.tick(kind, tau, hush, ear, look);
        } else if (kind == MASS) {
            double loud = 0.55 * swell(tau, DepthQuiet.LASTS[MASS], 4) * hush;
            TrialSoundscape.mass(ear.add(dir[0] * 40, dir[1] * 40, dir[2] * 40), loud, 0.72);
        } else if (kind == BUBBLES) {
            double strength = swell(tau, DepthQuiet.LASTS[BUBBLES] - 0.6, 1.4) * hush;
            for (int n = 0; n < springs.size(); n++) {
                double[] at = springs.get(n);
                if (n == 0 && (Math.abs(tau - 0.3) < 0.026 || Math.abs(tau - 2.6) < 0.026)) {
                    mc.level.playLocalSound(at[0], at[1], at[2], SoundEvents.BUBBLE_COLUMN_UPWARDS_AMBIENT,
                            SoundSource.AMBIENT, 0.8f, 0.72f + 0.16f * random.nextFloat(), false);
                }
                for (int m = (int) (strength * 2.4 + random.nextDouble()); m > 0; m--) {
                    double x = at[0] + (random.nextDouble() - 0.5) * 0.5, y = at[1] + random.nextDouble() * 0.5,
                            z = at[2] + (random.nextDouble() - 0.5) * 0.5;
                    if (mc.level.getFluidState(BlockPos.containing(x, y, z)).isEmpty()) {
                        continue;
                    }
                    var bubble = mc.particleEngine.createParticle(ParticleTypes.BUBBLE_COLUMN_UP, x, y, z, 0, 0, 0);
                    if (bubble != null) {
                        bubble.setLifetime(240); // up past the swimmer's eyes at the game's bubbles' pace
                    }
                }
            }
        } else if (kind == EYE && Math.abs(tau - 0.7) < 0.026) {
            TrialSounds.at(TrialCue.EYE_OPEN, ear.add(dir[0] * 60, dir[1] * 60, dir[2] * 60), 0.14f, 0.72f);
        }
    }

    /** The debris sinking, after its event too, until it is gone below. */
    private static void sink() {
        for (int n = pieces.size() - 1; n >= 0; n--) {
            Piece p = pieces.get(n);
            p.age += 0.05;
            p.ox = p.x;
            p.oy = p.y;
            p.oz = p.z;
            if (p.age < p.delay) {
                continue;
            }
            p.x += p.vx / 20;
            p.y += p.vy / 20;
            p.z += p.vz / 20;
            if (p.y < p.bottom || p.age > 40) {
                pieces.remove(n);
            }
        }
    }

    /** The event over: its frame cost to the log. */
    private static void end() {
        if (kind >= 0 && frames > 0) {
            Tremor.LOGGER.info("depth quiet: {} over, drawn in {} frames, {} ms a frame, {} ms the most",
                    DepthQuiet.Kind.values()[kind], frames, String.format(java.util.Locale.ROOT, "%.3f", nanos / 1e6 / frames),
                    String.format(java.util.Locale.ROOT, "%.3f", most / 1e6));
        }
        kind = -1;
        frames = 0;
        nanos = most = 0;
        lantern = best = null;
    }

    /** Up from nothing over {@code ease} seconds from the start and down to nothing by {@code lasts}, smoothly. */
    private static double swell(double tau, double lasts, double ease) {
        return DepthRenderer.smooth(tau / ease) * DepthRenderer.smooth((lasts - tau) / ease);
    }

    // ---- the far creature's set-up ----

    private static void far(boolean mass, boolean asked) {
        farR = mass ? 750 + 250 * random.nextDouble() : 1300 + 600 * random.nextDouble();
        arcR = mass ? 2600 + 1600 * random.nextDouble() : 750 + 650 * random.nextDouble();
        farSpeed = mass ? 42 : 26;
        flashAt = asked ? 1.5 : 1.2 + 1.6 * random.nextDouble();
        midAt = mass ? DepthQuiet.LASTS[MASS] / 2 : flashAt;
        // Its way where it is: level and square to the line of sight, either way; it bends about it toward the view's
        // up or down, so it is seen bent and not foreshortened, tilted a little toward or away.
        double way = random.nextBoolean() ? 1 : -1, tilt = random.nextDouble() - 0.5, bend = random.nextBoolean() ? 1 : -1;
        arcB = new double[]{right[0] * way, 0, right[2] * way};
        double rl = Math.max(1e-6, Math.sqrt(arcB[0] * arcB[0] + arcB[2] * arcB[2]));
        arcB[0] /= rl;
        arcB[2] /= rl;
        viewUp = cross(arcB, dir);
        double[] inward = new double[3];
        for (int c = 0; c < 3; c++) {
            inward[c] = bend * (Math.cos(tilt) * viewUp[c] + Math.sin(tilt) * dir[c]);
        }
        arcA = new double[]{-inward[0], -inward[1], -inward[2]};
        arcO = new double[]{dir[0] * farR + arcR * inward[0], dir[1] * farR + arcR * inward[1],
                dir[2] * farR + arcR * inward[2]};
        // The path its head came along, as long as its body: every slice lies where the head passed (DepthSpine).
        SPINE.clear();
        double head = headArc(0);
        for (double s = head - DepthBody.LENGTH - 60; s < head; s += 4) {
            double[] p = arc(s);
            SPINE.record(p[0], p[1], p[2]);
        }
        cloud = mass ? new float[0] : cloud();
    }

    /**
     * The plankton far behind the silhouette: a broad flat cloud of texels behind part of it, thick in its middle and
     * ragged at its edges, lit from its middle outward.
     */
    private static float[] cloud() {
        int count = 3400;
        float[] c = new float[count * 8];
        // Right behind some part of it as it is at the flare, the head end more often, a little above or below.
        double[] part = arc(MID_U - 520 * Math.pow(random.nextDouble(), 1.5));
        double pl = Math.sqrt(part[0] * part[0] + part[1] * part[1] + part[2] * part[2]), back = (pl + 700) / pl;
        double cy = (random.nextDouble() * 2 - 1) * 120;
        double[] middle = new double[3];
        for (int a = 0; a < 3; a++) {
            middle[a] = part[a] * back + viewUp[a] * cy;
        }
        for (int n = 0; n < count; n++) {
            double gx, gy;
            do {
                gx = random.nextDouble() + random.nextDouble() - 1;
                gy = random.nextDouble() + random.nextDouble() - 1;
            } while (gx * gx + gy * gy > 1);
            double off = Math.sqrt(gx * gx + gy * gy), core = 1 - off, deep = (random.nextDouble() - 0.5) * 200;
            for (int a = 0; a < 3; a++) {
                c[n * 8 + a] = (float) (middle[a] + arcB[a] * gx * 820 + viewUp[a] * gy * 430 + dir[a] * deep);
            }
            c[n * 8 + 3] = (float) ((9 + 9 * random.nextDouble()) * (1 + 0.6 * core));
            c[n * 8 + 4] = (float) (0.16 * off + 0.03 * random.nextDouble());
            c[n * 8 + 5] = random.nextFloat();
            c[n * 8 + 6] = (float) ((0.75 + 0.6 * core) * (0.8 + 0.4 * random.nextDouble()));
            c[n * 8 + 7] = (float) core;
        }
        return c;
    }

    private static double headArc(double tau) {
        return MID_U + farSpeed * (tau - midAt);
    }

    private static double[] arc(double s) {
        double a = s / arcR, c = Math.cos(a), sn = Math.sin(a);
        return new double[]{arcO[0] + arcR * (c * arcA[0] + sn * arcB[0]), arcO[1] + arcR * (c * arcA[1] + sn * arcB[1]),
                arcO[2] + arcR * (c * arcA[2] + sn * arcB[2])};
    }

    private static double[] arcWay(double s) {
        double a = s / arcR, c = Math.cos(a), sn = Math.sin(a);
        return new double[]{c * arcB[0] - sn * arcA[0], c * arcB[1] - sn * arcA[1], c * arcB[2] - sn * arcA[2]};
    }

    private static double[] cross(double[] a, double[] b) {
        double[] c = {a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
        double l = Math.max(1e-9, Math.sqrt(c[0] * c[0] + c[1] * c[1] + c[2] * c[2]));
        return new double[]{c[0] / l, c[1] / l, c[2] / l};
    }

    // ---- drawing ----

    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES
                || kind < 0 && pieces.isEmpty() && !DepthQuietNear.live() || !DepthClient.here()) {
            return;
        }
        DeformationRenderer.withCamera(event, DepthQuietRenderer::render);
    }

    private static void render(RenderLevelStageEvent event) {
        float partialTick = event.getPartialTick();
        double t = DepthClient.time(partialTick);
        if (!(t >= 0)) {
            return;
        }
        long start = System.nanoTime();
        Minecraft mc = Minecraft.getInstance();
        MultiBufferSource.BufferSource buffers = DeformationRenderer.buffers();
        double tau = t - began, drawn = Math.min(FAR, 0.45 * mc.gameRenderer.getDepthFar());
        boolean drew = !pieces.isEmpty();
        if (kind == MASS || kind == SILHOUETTE) {
            drew |= farCreature(buffers, tau, t, drawn);
        } else if (kind == EYE) {
            drew |= eye(buffers, tau, drawn);
        } else if (kind == FALTER && lantern == null && best != null) {
            lantern = best; // picked from the lanterns the creature's renderer drew this frame (before this)
            Tremor.LOGGER.info("depth quiet: the lantern at {} falters", String.format(java.util.Locale.ROOT,
                    "%.1f %.1f %.1f", best[0], best[1], best[2]));
        }
        best = null;
        debris(mc, buffers, event.getCamera().getPosition(), partialTick);
        drew |= DepthQuietNear.draw(mc, buffers, event.getCamera().getPosition(), event.getCamera().getLookVector(), t);
        if (kind >= 0 && drew) {
            long took = System.nanoTime() - start;
            frames++;
            nanos += took;
            most = Math.max(most, took);
        }
    }

    /**
     * The light a lantern of the route drawn at {@code (x, y, z)} (the top of its bail) is drawn with: full, or, while
     * one falters, that one's flame. The one is picked among those drawn as the event begins: within sight and not at
     * hand, nearest the middle of the view, and only one the client draws alone (the shelters' own are the world's
     * blocks under the copy, which would stay lit).
     */
    public static int lantern(double x, double y, double z) {
        if (kind != FALTER) {
            return FULL;
        }
        if (lantern == null) {
            var camera = Minecraft.getInstance().gameRenderer.getMainCamera();
            double dx = x - camera.getPosition().x, dy = y - camera.getPosition().y, dz = z - camera.getPosition().z;
            double d = Math.sqrt(dx * dx + dy * dy + dz * dz);
            var look = camera.getLookVector();
            double ahead = (dx * look.x() + dy * look.y() + dz * look.z()) / Math.max(1e-6, d);
            if (d > 5 && d < DepthClient.fog() - 2 && ahead > bestAhead
                    && !Minecraft.getInstance().level.getBlockState(BlockPos.containing(x, y - 0.5, z)).is(Blocks.LANTERN)) {
                bestAhead = ahead;
                best = new double[]{x, y, z};
            }
            return FULL;
        }
        double dx = x - lantern[0], dy = y - lantern[1], dz = z - lantern[2];
        if (dx * dx + dy * dy + dz * dz > 4) {
            return FULL;
        }
        lantern = new double[]{x, y, z}; // it sways on the line
        double ticks = (lastT - began) * 20 + Minecraft.getInstance().getPartialTick();
        int n = (int) Math.floor(ticks);
        double a = flame(n), b = flame(n + 1), level = a + (b - a) * (ticks - n);
        return LightTexture.pack((int) Math.round(level), 0);
    }

    private static int flame(int n) {
        return n < 0 || n >= FLAME.length ? 15 : FLAME[n];
    }

    /** The mass below or the silhouette with its plankton: the coarse body along its spine, sun-like. */
    private static boolean farCreature(MultiBufferSource.BufferSource buffers, double tau, double t, double drawn) {
        boolean mass = kind == MASS;
        double s = headArc(tau);
        double[] head = arc(s);
        SPINE.record(head[0], head[1], head[2]);
        double dark = mass ? MASS_DARK * swell(tau, DepthQuiet.LASTS[MASS], 4) * hush : 0, since = tau - flashAt;
        int[] faces = coarse == null ? null : coarse.getNow(null);
        // In the water's own colour the silhouette is nothing to see but where it hides the flare: drawn only then.
        if (faces == null || (mass ? dark < 0.003 : since < 0 || since > 2)) {
            return false;
        }
        DepthChase.Pose pose = DepthChase.Pose.facing(head[0], head[1], head[2], arcWay(s));
        SPINE.offsets(pose, t, BEND_V, BEND_W);
        double k = drawn / farR;
        float[] fog = RenderSystem.getShaderFogColor();
        int colour = DepthRenderer.colorFromFloat(1, (float) (fog[0] * (1 - dark)), (float) (fog[1] * (1 - dark)),
                (float) (fog[2] * (1 - dark)));
        double[] f = pose.f(), up = pose.up(), side = pose.side();
        VertexConsumer out = buffers.getBuffer(RenderType.debugQuads());
        int cell = DepthQuiet.CELL, span = DepthQuiet.SPAN;
        for (int p : faces) {
            int i = p & 63, j = (p >> 6 & 63) - span, w = (p >> 12 & 63) - span;
            for (int[] c : CORNER[p >> 18]) {
                double u = (i + c[0]) * cell, v = (j + c[1]) * cell, x = (w + c[2]) * cell;
                int slice = Math.max(0, Math.min(DepthBody.LENGTH - 1, (int) u));
                v += BEND_V[slice];
                x += BEND_W[slice];
                out.vertex((float) ((head[0] - u * f[0] + v * up[0] + x * side[0]) * k),
                        (float) ((head[1] - u * f[1] + v * up[1] + x * side[1]) * k),
                        (float) ((head[2] - u * f[2] + v * up[2] + x * side[2]) * k)).color(colour).endVertex();
            }
        }
        buffers.endBatch(RenderType.debugQuads());
        if (!mass) {
            plankton(buffers, since, k, fog);
        }
        return true;
    }

    /**
     * The cloud's texels flaring from its middle outward and dying over about a second, each twinkling at its own
     * pace; behind the body, so the body's faces just drawn hide those it stands before.
     */
    private static void plankton(MultiBufferSource.BufferSource buffers, double since, double k, float[] fog) {
        VertexConsumer out = buffers.getBuffer(RenderType.debugQuads());
        for (int n = 0; n < cloud.length; n += 8) {
            double a = since - cloud[n + 4];
            if (a <= 0) {
                continue;
            }
            double b = Math.min(1, a / 0.06) * Math.exp(-a / 0.32) * cloud[n + 6]
                    * (0.72 + 0.28 * Math.sin(2 * Math.PI * (a * 6.5 + cloud[n + 5]))) * hush;
            if (b < 0.02) {
                continue;
            }
            b = Math.min(1, b);
            float core = cloud[n + 7];
            int colour = DepthRenderer.colorFromFloat(1, mix(fog[0], PLANKTON[0] + (PLANKTON_CORE[0] - PLANKTON[0]) * core, b),
                    mix(fog[1], PLANKTON[1] + (PLANKTON_CORE[1] - PLANKTON[1]) * core, b),
                    mix(fog[2], PLANKTON[2] + (PLANKTON_CORE[2] - PLANKTON[2]) * core, b));
            texel(out, cloud[n] * k, cloud[n + 1] * k, cloud[n + 2] * k, cloud[n + 3] * k / 2, arcB, viewUp, colour);
        }
        buffers.endBatch(RenderType.debugQuads());
    }

    /**
     * The far eye: an almond of hard texels, dim, its lids drawing apart row by row from its middle and together
     * again, its pupil a slit of the water's own colour that moves to the middle once it is open: it has found the
     * swimmer.
     */
    private static boolean eye(MultiBufferSource.BufferSource buffers, double tau, double drawn) {
        double open = (DepthRenderer.smooth((tau - 0.7) / 0.6) - DepthRenderer.smooth((tau - 3.7) / 0.6)) * hush;
        if (open <= 0.002) {
            return false;
        }
        float[] fog = RenderSystem.getShaderFogColor();
        double texel = drawn * Math.tan(Math.toRadians(EYE_TEXEL));
        double[] up = cross(right, dir);
        int pupil = tau < 1.75 ? pupilFrom : 0;
        VertexConsumer out = buffers.getBuffer(RenderType.debugQuads());
        int rows = EYE_HALF.length - 1;
        for (int row = -rows; row <= rows; row++) {
            double shown = Math.max(0, Math.min(1, open * (rows + 1) - Math.abs(row)));
            if (shown <= 0) {
                continue;
            }
            int half = EYE_HALF[Math.abs(row)];
            for (int col = -half; col <= half; col++) {
                if (col == pupil) {
                    continue;
                }
                // A texel's own shade, as the game's are, and darker at the almond's rim.
                double grain = 0.88 + 0.24 * (((col * 73856093) ^ (row * 19349663)) & 255) / 255.0;
                double b = EYE_DIM * grain * (Math.abs(col) == half || Math.abs(row) == rows ? 0.72 : 1);
                int colour = DepthRenderer.colorFromFloat(1, mix(fog[0], EYE_COLOUR[0] * b, shown),
                        mix(fog[1], EYE_COLOUR[1] * b, shown), mix(fog[2], EYE_COLOUR[2] * b, shown));
                texel(out, dir[0] * drawn + (right[0] * col + up[0] * row) * texel,
                        dir[1] * drawn + (right[1] * col + up[1] * row) * texel,
                        dir[2] * drawn + (right[2] * col + up[2] * row) * texel, texel / 2, right, up, colour);
            }
        }
        buffers.endBatch(RenderType.debugQuads());
        return true;
    }

    /** The debris: each a small block tumbling as it sinks, lit by the world where it is (black but in the light). */
    private static void debris(Minecraft mc, MultiBufferSource.BufferSource buffers, Vec3 cam, float partialTick) {
        if (pieces.isEmpty()) {
            return;
        }
        PoseStack pose = new PoseStack();
        for (Piece p : pieces) {
            if (p.age < p.delay) {
                continue;
            }
            double x = p.ox + (p.x - p.ox) * partialTick, y = p.oy + (p.y - p.oy) * partialTick,
                    z = p.oz + (p.z - p.oz) * partialTick;
            int light = LevelRenderer.getLightColor(mc.level, BlockPos.containing(x, y, z));
            pose.pushPose();
            pose.translate(x - cam.x, y - cam.y, z - cam.z);
            pose.mulPose(new Quaternionf().rotationAxis((float) (p.turn + p.spin * (p.age - p.delay + partialTick / 20.0)),
                    (float) p.ax, (float) p.ay, (float) p.az));
            float size = (float) (p.size * DepthRenderer.smooth((p.top - y) / DEBRIS_FADE)
                    * DepthRenderer.smooth((y - p.bottom) / DEBRIS_FADE));
            pose.scale(size, size, size);
            pose.translate(-0.5, -0.5, -0.5);
            mc.getBlockRenderer().renderSingleBlock(p.state, pose, buffers, light, OverlayTexture.NO_OVERLAY);
            pose.popPose();
        }
        buffers.endBatch();
    }

    /** A square texel facing the camera, its middle at {@code (x, y, z)} from it, {@code half} its half side. */
    private static void texel(VertexConsumer out, double x, double y, double z, double half, double[] across, double[] up,
                              int colour) {
        double ax = across[0] * half, ay = across[1] * half, az = across[2] * half;
        double ux = up[0] * half, uy = up[1] * half, uz = up[2] * half;
        out.vertex((float) (x - ax + ux), (float) (y - ay + uy), (float) (z - az + uz)).color(colour).endVertex();
        out.vertex((float) (x - ax - ux), (float) (y - ay - uy), (float) (z - az - uz)).color(colour).endVertex();
        out.vertex((float) (x + ax - ux), (float) (y + ay - uy), (float) (z + az - uz)).color(colour).endVertex();
        out.vertex((float) (x + ax + ux), (float) (y + ay + uy), (float) (z + az + uz)).color(colour).endVertex();
    }

    private static float mix(float from, double to, double k) {
        return (float) (from + (to - from) * k);
    }
}
