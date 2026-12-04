package tremor.client.render;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import tremor.Tremor;
import tremor.client.depth.DepthClient;
import tremor.client.sound.TrialSoundscape;
import tremor.core.depth.DepthMotion;
import tremor.core.depth.DepthQuiet;
import tremor.core.depth.DepthRoute;
import tremor.core.depth.DepthShelter;

/**
 * The quiet stretches' events round the swimmer, played for {@link DepthQuietRenderer}. The owner threw out the far
 * pictures (2026-11-19: the eye, the silhouette, the mass; "rethink these events around the player"), so none of
 * these shows a far thing at all: what is vast and near is told only by what it does to the things the scene has
 * already, the lamp and its reach, the far lights, the snow, and the small life of the place.
 * <ul>
 *   <li>{@link DepthQuiet.Kind#HIDDEN}: the first shelter's lights, far off, go out one after another and its lit
 *   shell with them, from one side to the other, stay gone a few seconds and come back the same way: something has
 *   passed between them and the swimmer. Nothing of it is drawn: a veil of the water's own colour, its two edges
 *   stepped a block at a time, slides across just in front of the shelter and hides what is behind it;</li>
 *   <li>{@link DepthQuiet.Kind#FLEE}: small pale fish come out of the dark, dart past the swimmer on every side, all
 *   one way, parting round them, seen only where they cross the lamp's light, a few stragglers after the rest; then
 *   stillness, and from where they came the low sound of a body going by;</li>
 *   <li>{@link DepthQuiet.Kind#VISITOR}: one of them alone comes out of the dark to the swimmer's lamp, keeps in its
 *   light a few blocks before them wherever they turn it, then goes still, and is gone as fast as it can swim, away
 *   from where the low sound is: in the first frame's dark the dark the lamp points into (it goes back past their
 *   shoulder), on the route the way they came (it goes on ahead of them);</li>
 *   <li>{@link DepthQuiet.Kind#CURRENT}: the marine snow gathers speed one way past the swimmer, thick in the lamp's
 *   light with what the water brings, under the same low sound going by; it dies away, the water draws back a
 *   little and is still ({@link DepthClient#stream}). The swimmer is never moved.</li>
 * </ul>
 * The sound is the creature's own passing loop, lower ({@link TrialSoundscape#mass}): no new one.
 */
final class DepthQuietNear {
    private static final int HIDDEN = DepthQuiet.Kind.HIDDEN.ordinal(), FLEE = DepthQuiet.Kind.FLEE.ordinal(),
            CURRENT = DepthQuiet.Kind.CURRENT.ordinal(), VISITOR = DepthQuiet.Kind.VISITOR.ordinal();
    private static final Random random = new Random();
    /** The fleeing's and the current's way past the swimmer (a unit vector), and two ways square to it. */
    private static final double[] way = {1, 0, 0}, across = {0, 0, 1}, over = {0, 1, 0};

    private DepthQuietNear() {
    }

    /**
     * Begins {@code kind} for the swimmer whose eyes are at {@code eyes}, looking along {@code look}, {@code t} seconds
     * into the scene; false if it cannot be played here (no far lights to hide, no light for a small thing to come to).
     */
    static boolean begin(int kind, Vec3 eyes, Vec3 look, double t, boolean asked) {
        if (kind == HIDDEN) {
            if (!farLights(eyes, look, t, asked)) {
                Tremor.LOGGER.info("depth quiet: no far lights before the swimmer to hide");
                return false;
            }
            veil(eyes, t);
            return true;
        }
        if (kind == VISITOR) {
            if (!lamp(eyes, look)) {
                Tremor.LOGGER.info("depth quiet: no light before the swimmer for a small thing to come to");
                return false;
            }
            visit(eyes, look, t, asked);
            return true;
        }
        // On the route from behind the swimmer along its way on, a little to one side, as from what will come after
        // them; in the first frame's dark, or asked for by a film, across their view from either side.
        double flat = Math.max(1e-6, Math.hypot(look.x, look.z)), x = -look.z / flat, z = look.x / flat;
        double turn = Math.toRadians(25 * random.nextDouble());
        DepthRoute r = DepthClient.route();
        if (!asked && r != null && DepthClient.routeShown()) {
            double l = Math.max(1e-6, Math.hypot(r.x(1) - r.x(0), r.z(1) - r.z(0)));
            x = (r.x(1) - r.x(0)) / l;
            z = (r.z(1) - r.z(0)) / l;
            turn = Math.toRadians(10 + 25 * random.nextDouble());
        } else if (random.nextBoolean()) {
            x = -x;
            z = -z;
        }
        if (random.nextBoolean()) {
            turn = -turn;
        }
        double y = (random.nextDouble() - 0.5) * 0.24, c = Math.cos(turn), s = Math.sin(turn);
        double wx = x * c - z * s, wz = x * s + z * c, l = Math.sqrt(1 + y * y);
        way[0] = wx / l;
        way[1] = y / l;
        way[2] = wz / l;
        across[0] = -wz;
        across[1] = 0;
        across[2] = wx;
        over[0] = way[1] * across[2] - way[2] * across[1];
        over[1] = way[2] * across[0] - way[0] * across[2];
        over[2] = way[0] * across[1] - way[1] * across[0];
        if (kind == FLEE) {
            flee(eyes, look, t);
        }
        return true;
    }

    /**
     * The event's tick, {@code tau} seconds after it began: the current itself, and each one's low sound, begun as
     * long before its moment as the loop takes to swell ({@link TrialSoundscape#mass}).
     */
    static void tick(int kind, double tau, double hush, Vec3 ear, Vec3 look) {
        double lasts = DepthQuiet.LASTS[kind];
        if (kind == CURRENT) {
            double s = flow(tau) * hush, speed = STREAM * s;
            // Its own snow comes a little ahead of it and thins before it dies, so none is left hanging in still water.
            DepthClient.stream(way[0] * speed, way[1] * speed, way[2] * speed,
                    DepthRenderer.smooth((tau - 0.3) / 2) * DepthRenderer.smooth((6 - tau) / 1.6) * hush);
            // The body going by that makes it: heard from up the current first, then past and down it.
            double along = -30 + 60 * tau / lasts;
            TrialSoundscape.mass(ear.add(way[0] * along, way[1] * along - 8, way[2] * along),
                    0.7 * swell(tau, lasts, 1.5) * hush, 0.9);
        } else if (kind == FLEE) {
            // From where they came, at its loudest once the last of them is by.
            TrialSoundscape.mass(ear.add(-way[0] * 34, -way[1] * 34 - 6, -way[2] * 34),
                    0.5 * swell(tau - FLEE_HEARD, lasts - FLEE_HEARD, 1.5) * hush, 0.85);
        } else if (kind == VISITOR) {
            if (hush < 1 && !visitHurried) {
                visitHurried = true; // the creature has set off meanwhile: it is gone at once
                visitBegan -= Math.max(0, VISIT_STILL - tau);
            }
            // From what it will flee, rising while it still keeps to the light.
            double flat = Math.max(1e-6, Math.hypot(look.x, look.z));
            double fx = visitFrom != null ? visitFrom[0] : look.x / flat, fz = visitFrom != null ? visitFrom[1] : look.z / flat;
            TrialSoundscape.mass(ear.add(fx * 34, -8, fz * 34),
                    0.5 * swell(tau - VISIT_HEARD, lasts - VISIT_HEARD, 1.5) * hush, 0.85);
        } else if (kind == HIDDEN && veilAt != null) {
            if (hush < 1) {
                veilEnds = true; // the creature has set off meanwhile: what hid them goes on by
            }
            TrialSoundscape.mass(new Vec3(veilAt[0], veilAt[1], veilAt[2]), 0.55 * swell(tau, lasts, 2) * hush, 0.85);
        }
    }

    /** Whether anything of an event is still to be drawn: the veil going on by, the last of the fleeing, the visitor. */
    static boolean live() {
        return veilAt != null || !darts.isEmpty() || visitor != null;
    }

    static void clear() {
        veilAt = null;
        visitor = null;
        darts.clear();
    }

    /** Draws what there is at {@code t} seconds into the scene; whether there was anything. */
    static boolean draw(Minecraft mc, MultiBufferSource.BufferSource buffers, Vec3 cam, Vector3f look, double t) {
        if (veilAt != null) {
            veil(buffers, cam, t - veilBegan);
        }
        if (!darts.isEmpty() || visitor != null) {
            VertexConsumer out = buffers.getBuffer(RenderType.solid());
            darts(mc.level, out, cam, look, t - fleeBegan);
            visitor(mc.level, out, cam, t);
            buffers.endBatch(RenderType.solid());
        }
        return live();
    }

    /** Up from nothing over {@code ease} seconds from the start and down to nothing by {@code lasts}, smoothly. */
    private static double swell(double tau, double lasts, double ease) {
        return DepthRenderer.smooth(tau / ease) * DepthRenderer.smooth((lasts - tau) / ease);
    }

    // ---- the lights hidden ----

    /** The veil's rows, a block high each, above and below the shelter's middle; and how far it reaches across (blocks). */
    private static final int VEIL_ROWS = 96;
    private static final double VEIL_SPAN = 90;
    /**
     * The veil lies this far in front of the shelter's foremost block (blocks) and must then be this far from the
     * swimmer when it begins: well past the lamp's last light (11 blocks out) and the snow that shows in it, so
     * nothing lit is seen to be cut off by it (a hide that near would itself be faintly lit down the beam: a first
     * guess, to be moved out if it is ever missed); and what hid the lights goes on by if the swimmer comes within
     * {@code VEIL_NEAR}.
     */
    private static final double VEIL_CLEAR = 2.2, VEIL_FAR = 15.5, VEIL_NEAR = 11;
    /** A shell's foremost block is never farther than this from its pocket's middle (blocks), spurs and all. */
    private static final double SHELL_MOST = 8;
    /**
     * The low sound comes first: the veil's front edge sets off this long after the event begins (seconds), so the
     * sound is at its loudest while the lights are gone. An edge's steps reach {@code RAGGED} blocks either way
     * (before its lean), and the veil is gone once its back edge is {@code VEIL_PAST} blocks past the shell (the
     * line's lanterns beyond it).
     */
    private static final double VEIL_WAITS = 1, VEIL_PAST = 30;
    private static final int RAGGED = 4;
    /** A point of the veil (in front of the shelter's middle), the level way toward the swimmer, the way it slides. */
    private static double[] veilAt, veilToward, veilAcross;
    /** Where across the view its front edge sets off (just short of the shell) and where the shell ends (blocks). */
    private static double veilFrom, veilTo;
    private static double veilBegan, veilSpeed, veilLength;
    private static int veilY;
    private static boolean veilEnds;
    /** How far each row's front edge leads and its back edge trails (blocks): stepped in whole blocks, as its hide is. */
    private static final int[] veilHead = new int[VEIL_ROWS], veilTail = new int[VEIL_ROWS];

    /** The middle of the first shelter's pocket, or null where no route is drawn or its first shelter is no longer whole. */
    private static double[] shelter(double t) {
        DepthRoute r = DepthClient.route();
        if (r == null || !DepthClient.routeShown() || t < DepthMotion.END + 3 || DepthClient.state().tunnels() >= 0
                || DepthClient.shelterLeft(1, 0) < 1) {
            return null;
        }
        return new double[]{Math.floor(r.x(1)) + DepthShelter.POCKET_X, Math.floor(r.y(1)) + DepthShelter.POCKET_Y,
                Math.floor(r.z(1)) + DepthShelter.POCKET_Z};
    }

    /**
     * Whether the first shelter's lights stand far off before the swimmer's eyes at {@code t}: out of the dark, within
     * sight, far enough for the veil to lie beyond the lamp's light, and where the swimmer looks (a film that asks for
     * it need only have them in view). Never under a shader pack: the veil is the water's colour only as the game
     * itself draws the water, and what a pack would make of it has not been seen.
     */
    static boolean farLights(Vec3 eyes, Vec3 look, double t, boolean asked) {
        double[] s = shelter(t);
        if (s == null || ShaderPack.active()) {
            return false;
        }
        double dx = s[0] - eyes.x, dy = s[1] - eyes.y, dz = s[2] - eyes.z, d = Math.sqrt(dx * dx + dy * dy + dz * dz);
        return Math.hypot(dx, dz) >= VEIL_FAR + SHELL_MOST + VEIL_CLEAR && d <= DepthClient.fog() + 6
                && dx * look.x + dy * look.y + dz * look.z >= d * Math.cos(Math.toRadians(asked ? 75 : 35));
    }

    private static void veil(Vec3 eyes, double t) {
        double[] s = shelter(t);
        DepthRoute r = DepthClient.route();
        double nx = eyes.x - s[0], nz = eyes.z - s[2], nl = Math.max(1e-6, Math.hypot(nx, nz));
        nx /= nl;
        nz /= nl;
        // It slides the way the line leads on from the shelter, so the line's lanterns go out after the shelter's and
        // none of them stands where the veil sets off.
        double ax = -nz, az = nx;
        double on = (r.x(2) - r.x(1)) * ax + (r.z(2) - r.z(1)) * az;
        if (Math.abs(on) < 1 ? random.nextBoolean() : on < 0) {
            ax = -ax;
            az = -az;
        }
        // The shell's foremost block toward the swimmer, and how far it spans across the view (its lanterns hang
        // under its own blocks).
        double front = 0, from = 0, to = 0;
        for (int[] c : DepthShelter.cells(DepthClient.state().seed(), 1, r.x(2) - r.x(0), r.z(2) - r.z(0))) {
            if (c[3] < DepthShelter.AIR) {
                double x = c[0] + 0.5 - DepthShelter.POCKET_X, z = c[2] + 0.5 - DepthShelter.POCKET_Z;
                front = Math.max(front, x * nx + z * nz);
                from = Math.min(from, x * ax + z * az);
                to = Math.max(to, x * ax + z * az);
            }
        }
        front = Math.min(SHELL_MOST, front + 0.75) + VEIL_CLEAR;
        veilAt = new double[]{s[0] + nx * front, s[1], s[2] + nz * front};
        veilToward = new double[]{nx, 0, nz};
        veilAcross = new double[]{ax, 0, az};
        veilY = (int) Math.floor(s[1]) - VEIL_ROWS / 2;
        veilBegan = t;
        veilEnds = false;
        // Both edges lean the same way, a block every few rows.
        double lean = (random.nextDouble() - 0.5) * 0.4;
        ragged(veilHead, lean);
        ragged(veilTail, lean);
        // Its front edge sets off just clear of the shell's near side, whatever its steps and its lean.
        veilFrom = from - 0.5 - RAGGED - Math.abs(lean) * 10;
        veilTo = to + 1;
        veilSpeed = 5 + 1.5 * random.nextDouble();
        // Long enough to hide the whole shell for some three seconds.
        veilLength = to - from + veilSpeed * (2.6 + random.nextDouble());
        Tremor.LOGGER.info("depth quiet: the lights of the first shelter hidden from {} blocks off", String.format(
                java.util.Locale.ROOT, "%.1f", nl - front));
    }

    /**
     * An edge of a body of blocks, as seen against the shelter: runs of two to four rows at one step, each run a block
     * or so off the last, along an uneven curve that leans by {@code lean} blocks a row: a stepped outline, neither a
     * straight cut nor a comb.
     */
    private static void ragged(int[] rows, double lean) {
        double a = random.nextDouble() * 6.3, b = random.nextDouble() * 6.3;
        int walk = 0, n = 0;
        while (n < rows.length) {
            walk = Math.max(-1, Math.min(1, walk + random.nextInt(3) - 1));
            int lead = (int) Math.round(1.6 * Math.sin(n * 0.23 + a) + 1.2 * Math.sin(n * 0.61 + b)
                    + lean * (n - rows.length / 2)) + walk;
            for (int run = 2 + random.nextInt(3); run > 0 && n < rows.length; run--) {
                rows[n++] = lead;
            }
        }
    }

    /**
     * The veil: every row hidden from where its front edge set off to where it is now, less what its back edge has
     * shown again; quads of the water's own colour with no fog of their own, drawn after the route's lights, which
     * they cover, and before the snow, which they hide behind them. It ends when its back edge is well past.
     */
    private static void veil(MultiBufferSource.BufferSource buffers, Vec3 cam, double tau) {
        double head = veilFrom + veilSpeed * Math.max(0, tau - VEIL_WAITS);
        if (veilEnds || (cam.x - veilAt[0]) * veilToward[0] + (cam.z - veilAt[2]) * veilToward[2] < VEIL_NEAR) {
            // No longer far off: its back edge comes on at once, from just short of the shell.
            veilLength = Math.min(veilLength, head - veilFrom);
            veilEnds = false;
        }
        double tail = head - veilLength;
        if (tail > veilTo + VEIL_PAST) {
            veilAt = null;
            return;
        }
        // The water's colour as the screen was cleared with it: rounded as the game's own clearing rounds it.
        float[] fog = RenderSystem.getShaderFogColor();
        int red = Math.round(fog[0] * 255), green = Math.round(fog[1] * 255), blue = Math.round(fog[2] * 255);
        VertexConsumer out = buffers.getBuffer(RenderType.debugQuads());
        double ox = veilAt[0] - cam.x, oz = veilAt[2] - cam.z;
        for (int row = 0; row < VEIL_ROWS; row++) {
            double from = Math.max(tail + veilTail[row], veilFrom + veilHead[row]),
                    to = Math.min(VEIL_SPAN, head + veilHead[row]);
            if (to <= from) {
                continue;
            }
            float y0 = (float) (veilY + row - cam.y), y1 = y0 + 1;
            float x0 = (float) (ox + veilAcross[0] * from), z0 = (float) (oz + veilAcross[2] * from),
                    x1 = (float) (ox + veilAcross[0] * to), z1 = (float) (oz + veilAcross[2] * to);
            out.vertex(x0, y0, z0).color(red, green, blue, 255).endVertex();
            out.vertex(x1, y0, z1).color(red, green, blue, 255).endVertex();
            out.vertex(x1, y1, z1).color(red, green, blue, 255).endVertex();
            out.vertex(x0, y1, z0).color(red, green, blue, 255).endVertex();
        }
        buffers.endBatch(RenderType.debugQuads());
    }

    // ---- the small fish: the fleeing, and the one that comes to the lamp ----

    /** How far up their way the fleeing come from and how far down it they go (blocks): the dark, past the lamp. */
    private static final double FLEE_FROM = 22, FLEE_TO = 28;
    /**
     * Over how many blocks at either end of its way a fleeing one grows out of nothing and shrinks back to nothing (a
     * few frames at its pace): both ends lie out in the dark, but not always out of a shelter's lights.
     */
    private static final double FLEE_FADE = 3;
    /** None comes nearer the swimmer's eyes than this (blocks); from {@code SWERVE} in they bend round. */
    private static final double SWERVE = 3.6, SWERVE_NEAR = 2;
    /** Seconds into the fleeing when the low sound from where they came is begun (it is heard some two seconds on). */
    private static final double FLEE_HEARD = 1.6;
    /**
     * A body's pieces head to tail, in the game's own texels (a sixteenth of a block each at its full size, so its
     * pixels are the size of every block's): the head and the body, and the tail's fin, tall and thin as the game's
     * fishes' are. Each one's length, height and width; and how far each sways, as a share of the whole length.
     */
    private static final double[][] PIECE = {{2, 2, 1.5}, {3, 2, 1.5}, {2, 3, 0.25}};
    private static final double[] PIECE_SWAY = {0.03, 0.08, 0.18};
    private static final int LONG = 7;
    /** Its eye: a dark texel on either flank of the head (a bar through it, just proud of the skin), and how dark. */
    private static final double[] EYE = {0.9, 0.9, 1.75};
    private static final float EYE_DARK = 0.1f;
    /** The wave down a body: its turns a second at a dart's pace, and how many of it lie along the body (radians). */
    private static final double WAG_RATE = 2 * Math.PI * 6.5, WAG_TURNS = 2 * Math.PI * 0.8;
    /** Under this block light a body is drawn darker than the game would, to black at none (as the creature's hide is). */
    private static final double DARK_BELOW = 5;
    /** How bright each side of a piece is: its ends, its belly and its back (dark above, as a fish is), its flanks. */
    private static final float[][] SHADE = {{0.7f, 0.7f}, {0.8f, 0.5f}, {0.95f, 0.95f}};
    /** The pale blocks a skin is taken from: speckled ones, whose pixels differ enough to be seen on so small a thing. */
    private static final Block[] SKINS = {Blocks.DIORITE, Blocks.DIORITE, Blocks.CALCITE, Blocks.DEAD_BRAIN_CORAL_BLOCK};

    /**
     * One of the small fish. Fleeing: where its way passes the swimmer's side and when (seconds into the fleeing), its
     * pace and how that pulses (it darts), its weave across its way and up and down. Its size (blocks a texel), its
     * wave's phase, its skin and where on that block's texture its pixels are taken from.
     */
    private static final class Dart {
        double x, y, z, at, speed, pulse, pulseRate, pulsePhase, weaveA, rateA, phaseA, weaveB, rateB, phaseB, texel, wag;
        TextureAtlasSprite skin;
        int u, v;
    }

    private static final List<Dart> darts = new ArrayList<>();
    private static double fleeBegan;
    private static final double[] HEAD = new double[3], NEXT = new double[3];
    private static final double[][] AXES = new double[3][3];
    private static final BlockPos.MutableBlockPos POS = new BlockPos.MutableBlockPos();

    /**
     * The fleeing made: a few shoals, each keeping together in its own place across the way and at its own moment,
     * most of them where the swimmer looks (where the lamp is); two or three ahead of all the rest, and a few alone
     * after them. Each begins far up the way, in the dark, so none is seen to appear.
     */
    private static void flee(Vec3 eyes, Vec3 look, double t) {
        darts.clear();
        fleeBegan = t;
        // The lamp's light lies along the look: where that falls across the way.
        double la = look.x * across[0] + look.y * across[1] + look.z * across[2],
                lb = look.x * over[0] + look.y * over[1] + look.z * over[2];
        double first = FLEE_FROM / 9.0;
        for (int n = 2 + random.nextInt(2); n > 0; n--) {
            double reach = 3 + 6 * random.nextDouble();
            darts.add(dart(eyes, la * reach + random.nextGaussian() * 1.5, lb * reach + random.nextGaussian() * 1.2,
                    first + 0.5 * random.nextDouble()));
        }
        int shoals = 4 + random.nextInt(3);
        for (int s = 0; s < shoals; s++) {
            // A shoal is all of one kind, and crosses the lamp's light where it is strong.
            double when = first + 0.6 + 2.4 * (s + random.nextDouble()) / shoals, reach = 4.5 + 6 * random.nextDouble();
            double a = la * reach + random.nextGaussian() * 1.6, b = lb * reach + random.nextGaussian() * 1.3;
            if (s == shoals - 1) {
                // One of them anywhere round the swimmer: they pass on every side.
                double turn = random.nextDouble() * 2 * Math.PI, far = 4 + 6 * random.nextDouble();
                a = far * Math.cos(turn);
                b = far * Math.sin(turn);
            }
            TextureAtlasSprite skin = skin();
            for (int n = 7 + random.nextInt(9); n > 0; n--) {
                Dart d = dart(eyes, a + random.nextGaussian() * 1.4, b + random.nextGaussian() * 1.0,
                        when + random.nextGaussian() * 0.25);
                d.skin = skin;
                darts.add(d);
            }
        }
        double late = first + 2.9;
        for (int n = 2 + random.nextInt(3); n > 0; n--) {
            late += 0.2 + 0.45 * random.nextDouble();
            double reach = 3 + 8 * random.nextDouble();
            darts.add(dart(eyes, la * reach + random.nextGaussian() * 3, lb * reach + random.nextGaussian() * 2, late));
        }
    }

    private static Dart dart(Vec3 eyes, double a, double b, double at) {
        Dart d = new Dart();
        d.x = eyes.x + across[0] * a + over[0] * b;
        d.y = eyes.y + across[1] * a + over[1] * b;
        d.z = eyes.z + across[2] * a + over[2] * b;
        d.at = at;
        d.speed = 8.5 + 3 * random.nextDouble();
        d.pulse = 0.2 + 0.25 * random.nextDouble();
        d.pulseRate = 2 * Math.PI * (1.5 + 1.5 * random.nextDouble());
        d.pulsePhase = random.nextDouble() * 6.3;
        d.weaveA = 0.2 + 0.5 * random.nextDouble();
        d.rateA = 2 * Math.PI * (0.45 + 0.6 * random.nextDouble());
        d.phaseA = random.nextDouble() * 6.3;
        d.weaveB = 0.12 + 0.3 * random.nextDouble();
        d.rateB = 2 * Math.PI * (0.4 + 0.7 * random.nextDouble());
        d.phaseB = random.nextDouble() * 6.3;
        d.texel = (0.65 + 0.35 * random.nextDouble()) / 16;
        d.wag = random.nextDouble() * 6.3;
        d.skin = skin();
        d.u = random.nextInt(5);
        d.v = random.nextInt(12);
        return d;
    }

    private static TextureAtlasSprite skin() {
        return Minecraft.getInstance().getBlockRenderer().getBlockModel(SKINS[random.nextInt(SKINS.length)]
                .defaultBlockState()).getParticleIcon();
    }

    /** Where a dart's head is {@code a} seconds after it passes the swimmer's side (before: negative). */
    private static double place(Dart d, double a, double[] into) {
        double along = d.speed * (a + d.pulse / d.pulseRate * Math.sin(d.pulseRate * a + d.pulsePhase));
        double sa = d.weaveA * Math.sin(d.rateA * a + d.phaseA), sb = d.weaveB * Math.sin(d.rateB * a + d.phaseB);
        into[0] = d.x + way[0] * along + across[0] * sa + over[0] * sb;
        into[1] = d.y + way[1] * along + across[1] * sa + over[1] * sb;
        into[2] = d.z + way[2] * along + across[2] * sa + over[2] * sb;
        return along;
    }

    /** The fleeing: each where its time puts it, so nothing of it is kept from tick to tick. */
    private static void darts(ClientLevel level, VertexConsumer out, Vec3 cam, Vector3f look, double tau) {
        double sight = DepthClient.fog();
        boolean left = false;
        for (Dart d : darts) {
            double a = tau - d.at, along = place(d, a, HEAD);
            if (along > FLEE_TO) {
                continue;
            }
            left = true;
            if (along < -FLEE_FROM) {
                continue;
            }
            place(d, a + 0.04, NEXT);
            double fx = NEXT[0] - HEAD[0], fy = NEXT[1] - HEAD[1], fz = NEXT[2] - HEAD[2];
            double fl = Math.max(1e-9, Math.sqrt(fx * fx + fy * fy + fz * fz));
            double dx = HEAD[0] - cam.x, dy = HEAD[1] - cam.y, dz = HEAD[2] - cam.z;
            double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (dist <= sight && dx * look.x() + dy * look.y() + dz * look.z() >= -1.5) {
                body(level, out, d, cam, dx, dy, dz, fx / fl, fy / fl, fz / fl, d.wag + WAG_RATE * tau, 1,
                        DepthRenderer.smooth((along + FLEE_FROM) / FLEE_FADE)
                                * DepthRenderer.smooth((FLEE_TO - along) / FLEE_FADE));
            }
        }
        if (!left) {
            darts.clear();
        }
    }

    /**
     * A small fish with its head {@code (x, y, z)} from the camera, swimming along the unit vector {@code (fx, fy,
     * fz)}: its pieces head to tail, a wave running down them (at {@code wave} radians, as strong as {@code sway}),
     * bent out round the swimmer's eyes. Its pixels are a pale block's own, at the game's size, and it takes the
     * world's light where it is, eased between blocks, and is black where none falls: seen only in the lamp's light
     * or the lanterns'. It is drawn {@code grow} of its size (0 to 1): it grows out of nothing, never appears at once.
     */
    private static void body(ClientLevel level, VertexConsumer out, Dart d, Vec3 cam, double x, double y, double z,
                             double fx, double fy, double fz, double wave, double sway, double grow) {
        double dist = Math.sqrt(x * x + y * y + z * z);
        if (dist < SWERVE) {
            double k = (SWERVE_NEAR + (SWERVE - SWERVE_NEAR) * dist / SWERVE) / Math.max(1e-3, dist);
            x *= k;
            y *= k;
            z *= k;
        }
        double lit = light(level, cam.x + x, cam.y + y, cam.z + z);
        if (lit < 0.05) {
            return; // black in the black
        }
        // Under a shader pack the water behind it is not black, so black hides nothing: there it grows out of nothing
        // as the light begins instead, and shrinks back where the light ends.
        double texel = d.texel * grow * (ShaderPack.active() ? DepthRenderer.smooth(lit / DARK_BELOW) : 1);
        if (texel < d.texel * 0.01) {
            return;
        }
        float dim = (float) Math.min(1, lit / DARK_BELOW);
        int light = (int) Math.round(lit * 16);
        // Its own side and up, square to its way.
        double sl = Math.max(1e-6, Math.hypot(fx, fz)), sx = -fz / sl, sz = fx / sl;
        AXES[1][0] = -sz * fy;
        AXES[1][1] = sz * fx - sx * fz;
        AXES[1][2] = sx * fy;
        double behind = 0, length = LONG * texel;
        for (int n = 0; n < PIECE.length; n++) {
            double[] p = PIECE[n];
            double mid = behind + p[0] * texel / 2;
            behind += p[0] * texel;
            double turn = wave - WAG_TURNS * mid / length;
            double off = length * PIECE_SWAY[n] * sway * Math.sin(turn);
            double yaw = Math.atan(PIECE_SWAY[n] * sway * WAG_TURNS * Math.cos(turn)), c = Math.cos(yaw), s = Math.sin(yaw);
            AXES[0][0] = fx * c + sx * s;
            AXES[0][1] = fy * c;
            AXES[0][2] = fz * c + sz * s;
            AXES[2][0] = sx * c - fx * s;
            AXES[2][1] = -fy * s;
            AXES[2][2] = sz * c - fz * s;
            double px = x - fx * mid + sx * off, py = y - fy * mid, pz = z - fz * mid + sz * off;
            piece(out, d, texel, p, (d.u + 3 * n) % 11, px, py, pz, dim, light);
            if (n == 0) {
                // Its eye: forward and above the head's middle.
                double f = 0.45 * texel, h = 0.3 * texel;
                piece(out, d, texel, EYE, d.u, px + AXES[0][0] * f + AXES[1][0] * h, py + AXES[0][1] * f + AXES[1][1] * h,
                        pz + AXES[0][2] * f + AXES[1][2] * h, dim * EYE_DARK, light);
            }
        }
    }

    /**
     * A piece of a body: a box of {@code p} texels of {@code texel} blocks with its middle at {@code (x, y, z)} from
     * the camera along {@link #AXES} (its length, its up, its side), each face a patch of its skin's texture as many
     * texels across as the face is, from {@code u} texels in.
     */
    private static void piece(VertexConsumer out, Dart d, double texel, double[] p, int u, double x, double y, double z,
                              float dim, int light) {
        for (int axis = 0; axis < 3; axis++) {
            int one = (axis + 1) % 3, two = (axis + 2) % 3;
            double[] n = AXES[axis], a = AXES[one], b = AXES[two];
            double hn = p[axis] * texel / 2, ha = p[one] * texel / 2, hb = p[two] * texel / 2;
            int wide = (int) Math.ceil(p[one]), tall = (int) Math.ceil(p[two]);
            for (int side = 0; side < 2; side++) {
                int sign = side == 0 ? -1 : 1, shade = Math.round(255 * dim * SHADE[axis][side]);
                for (int corner = 0; corner < 4; corner++) {
                    // Round the face against the clock seen from outside: the far side's the other way round.
                    int k = sign > 0 ? corner : 3 - corner, ca = k == 1 || k == 2 ? 1 : -1, cb = k >= 2 ? 1 : -1;
                    out.vertex((float) (x + n[0] * hn * sign + a[0] * ha * ca + b[0] * hb * cb),
                                    (float) (y + n[1] * hn * sign + a[1] * ha * ca + b[1] * hb * cb),
                                    (float) (z + n[2] * hn * sign + a[2] * ha * ca + b[2] * hb * cb))
                            .color(shade, shade, shade, 255)
                            // 1.20.1's sprites take texels (0..16), 1.21.1's a share (0..1).
                            .uv(d.skin.getU(u + (ca > 0 ? wide : 0)), d.skin.getV(d.v + (cb > 0 ? tall : 0)))
                            .uv2(light)
                            .normal((float) (n[0] * sign), (float) (n[1] * sign), (float) (n[2] * sign))
                            .endVertex();
                }
            }
        }
    }

    /** The block light at a place, eased between the eight blocks round it (0 to 15). */
    private static double light(ClientLevel level, double x, double y, double z) {
        double fx = x - 0.5, fy = y - 0.5, fz = z - 0.5;
        int bx = (int) Math.floor(fx), by = (int) Math.floor(fy), bz = (int) Math.floor(fz);
        double tx = fx - bx, ty = fy - by, tz = fz - bz, sum = 0;
        for (int c = 0; c < 8; c++) {
            int ax = c & 1, ay = c >> 1 & 1, az = c >> 2 & 1;
            sum += (ax == 1 ? tx : 1 - tx) * (ay == 1 ? ty : 1 - ty) * (az == 1 ? tz : 1 - tz)
                    * level.getBrightness(LightLayer.BLOCK, POS.set(bx + ax, by + ay, bz + az));
        }
        return sum;
    }

    // ---- the one that comes to the lamp ----

    /**
     * It keeps this far before the swimmer's eyes along their look (blocks: where the lamp's light is brightest);
     * goes still this many seconds in and is gone a moment later; its low sound is begun this many seconds in. It
     * swims a block and more to each beat of its tail.
     */
    private static final double VISIT_OFF = 3.4, VISIT_STILL = 5.6, VISIT_GONE = 5.95, VISIT_HEARD = 1.8, VISIT_BEAT = 1.3;
    /**
     * It grows out of nothing over its first {@code VISIT_FADE} seconds, and is forgotten once fled {@code VISIT_FAR}
     * blocks off, shrunk to nothing over the last five: both lie out in the dark, but not always out of a shelter's
     * lights.
     */
    private static final double VISIT_FADE = 0.5, VISIT_FAR = 30;
    private static Dart visitor;
    private static double visitBegan, visitSwum, visitSwumWas;
    private static boolean visitHurried;
    /** The level way to what it will flee, or null: the way the swimmer looks when it does. */
    private static double[] visitFrom;
    /** Where it is and was a tick ago, its pace (blocks a second), the way it heads, and the way it flees. */
    private static final double[] visitAt = new double[3], visitWas = new double[3], visitPace = new double[3],
            visitHeads = new double[3], visitFlees = new double[3];

    /** Whether the swimmer's lamp lights the water before their eyes, where the visitor keeps: a light to come to. */
    static boolean lamp(Vec3 eyes, Vec3 look) {
        return light(Minecraft.getInstance().level, eyes.x + look.x * VISIT_OFF, eyes.y + look.y * VISIT_OFF,
                eyes.z + look.z * VISIT_OFF) >= 6;
    }

    /** One fish alone, begun out in the dark to one side of where the swimmer looks, beyond the lamp's light. */
    private static void visit(Vec3 eyes, Vec3 look, double t, boolean asked) {
        visitor = dart(eyes, 0, 0, 0);
        visitBegan = t;
        visitHurried = false;
        // What it will flee: on the route what comes after the swimmer, back along the way they came; in the first
        // frame's dark (or asked for by a film) whatever is out in the dark the lamp points into then, as the
        // creature will be.
        DepthRoute r = DepthClient.route();
        visitFrom = null;
        if (!asked && r != null && DepthClient.routeShown()) {
            double l = Math.max(1e-6, Math.hypot(r.x(0) - r.x(1), r.z(0) - r.z(1)));
            visitFrom = new double[]{(r.x(0) - r.x(1)) / l, (r.z(0) - r.z(1)) / l};
        }
        double turn = Math.toRadians(45 + 35 * random.nextDouble()) * (random.nextBoolean() ? 1 : -1);
        double c = Math.cos(turn), s = Math.sin(turn), x = look.x * c - look.z * s, z = look.x * s + look.z * c;
        visitAt[0] = eyes.x + x * 11;
        visitAt[1] = eyes.y + look.y * 11 + 3 * (random.nextDouble() - 0.3);
        visitAt[2] = eyes.z + z * 11;
        for (int a = 0; a < 3; a++) {
            visitWas[a] = visitAt[a];
            visitPace[a] = visitFlees[a] = 0;
        }
        visitHeads[0] = -x;
        visitHeads[1] = 0;
        visitHeads[2] = -z;
        visitSwum = visitSwumWas = 0;
    }

    /**
     * The visitor's tick, {@code t} seconds into the scene: it makes for the light before the swimmer's eyes in
     * little darts and wanders about it there, wherever they turn their lamp; then it is still; then it flees from
     * what it has felt ({@link #visitFrom}), and is forgotten once far.
     */
    static void swim(Vec3 eyes, Vec3 look, double t) {
        if (visitor == null) {
            return;
        }
        double tau = t - visitBegan, wx = 0, wy = 0, wz = 0, turns = 0.5;
        if (tau < VISIT_STILL) {
            double flat = Math.max(1e-6, Math.hypot(look.x, look.z)), rx = -look.z / flat, rz = look.x / flat;
            double side = Math.sin(0.9 * tau + visitor.phaseA), up = -0.3 + 0.3 * Math.sin(1.3 * tau + visitor.phaseB);
            wx = (eyes.x + look.x * VISIT_OFF + rx * side - visitAt[0]) * 1.8;
            wy = (eyes.y + look.y * VISIT_OFF + up - visitAt[1]) * 1.8;
            wz = (eyes.z + look.z * VISIT_OFF + rz * side - visitAt[2]) * 1.8;
            double pace = Math.sqrt(wx * wx + wy * wy + wz * wz);
            double most = 4.6 * (0.55 + 0.45 * Math.abs(Math.sin(Math.PI * 1.1 * tau + visitor.pulsePhase)));
            if (pace > most) {
                wx *= most / pace;
                wy *= most / pace;
                wz *= most / pace;
            }
            turns = 0.22;
        } else if (tau >= VISIT_GONE) {
            if (visitFlees[0] == 0 && visitFlees[2] == 0) {
                double turn = Math.toRadians(25 + 25 * random.nextDouble()) * (random.nextBoolean() ? 1 : -1);
                double flat = Math.max(1e-6, Math.hypot(look.x, look.z)), c = Math.cos(turn), s = Math.sin(turn);
                double fx = visitFrom != null ? visitFrom[0] : look.x / flat, fz = visitFrom != null ? visitFrom[1] : look.z / flat;
                visitFlees[0] = -(fx * c - fz * s);
                visitFlees[1] = 0.3 * (random.nextDouble() - 0.5);
                visitFlees[2] = -(fx * s + fz * c);
            }
            wx = visitFlees[0] * 12.5;
            wy = visitFlees[1] * 12.5;
            wz = visitFlees[2] * 12.5;
            turns = 0.4;
        }
        visitSwumWas = visitSwum;
        double pace = 0;
        for (int a = 0; a < 3; a++) {
            visitWas[a] = visitAt[a];
            visitPace[a] += ((a == 0 ? wx : a == 1 ? wy : wz) - visitPace[a]) * turns;
            visitAt[a] += visitPace[a] / 20;
            pace += visitPace[a] * visitPace[a];
        }
        pace = Math.sqrt(pace);
        visitSwum += pace / 20;
        if (pace > 0.4) {
            // It heads the way it swims, turning to it over a few ticks.
            double l = 0;
            for (int a = 0; a < 3; a++) {
                visitHeads[a] += (visitPace[a] / pace - visitHeads[a]) * 0.45;
                l += visitHeads[a] * visitHeads[a];
            }
            l = Math.max(1e-6, Math.sqrt(l));
            for (int a = 0; a < 3; a++) {
                visitHeads[a] /= l;
            }
        }
        if (tau > VISIT_GONE && eyes.distanceToSqr(visitAt[0], visitAt[1], visitAt[2]) > VISIT_FAR * VISIT_FAR) {
            visitor = null;
        }
    }

    /** The visitor, between its last two ticks; its tail beats as it swims, and hardly while it hangs in the light. */
    private static void visitor(ClientLevel level, VertexConsumer out, Vec3 cam, double t) {
        if (visitor == null) {
            return;
        }
        double k = t * 20 - Math.floor(t * 20), swum = visitSwumWas + (visitSwum - visitSwumWas) * k;
        double pace = (visitSwum - visitSwumWas) * 20;
        double x = visitWas[0] + (visitAt[0] - visitWas[0]) * k - cam.x,
                y = visitWas[1] + (visitAt[1] - visitWas[1]) * k - cam.y,
                z = visitWas[2] + (visitAt[2] - visitWas[2]) * k - cam.z;
        body(level, out, visitor, cam, x, y, z, visitHeads[0], visitHeads[1], visitHeads[2],
                2 * Math.PI * (swum / VISIT_BEAT + 0.6 * (t - visitBegan)), 0.3 + 0.7 * Math.min(1, pace / 6),
                DepthRenderer.smooth((t - visitBegan) / VISIT_FADE)
                        * DepthRenderer.smooth((VISIT_FAR - Math.sqrt(x * x + y * y + z * z)) / 5));
    }

    // ---- the current ----

    /** The current at its hardest (blocks a tick: some five blocks a second, faster than anyone swims). */
    private static final double STREAM = 0.26;

    /**
     * How hard the current runs {@code tau} seconds in, as a share of its hardest: it gathers over two seconds and
     * more, holds, dies away; then the water draws back a little the other way and is still.
     */
    private static double flow(double tau) {
        double back = tau > 7.6 && tau < 9 ? Math.sin(Math.PI * (tau - 7.6) / 1.4) : 0;
        return DepthRenderer.smooth((tau - 0.8) / 2.4) * DepthRenderer.smooth((7.4 - tau) / 2.4) - 0.2 * back * back;
    }
}
