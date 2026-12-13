package tremor.client.hollow.parts;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.model.data.ModelData;
import org.joml.Quaternionf;
import tremor.block.LairVeinBlock;
import tremor.block.TremorBlocks;
import tremor.hollow.events.BiteRules;
import tremor.hollow.parts.HollowPart;
import tremor.hollow.parts.PartRules;
import tremor.hollow.parts.SurfacePath;

/**
 * What stands out of the rock in the hollow's events, by the owner's look rule (2026-11-28: «меня напрягают эти ровные
 * пиксели везде... щупальца крутые фактом того чтобы там реальные типа блоки используются визуально в свободном виде»):
 * no shape sculpted of little cubes on a texel grid; a thing with a body is real blocks of the creature's flesh (the
 * lair's own, their own textures) in free poses, each offset, turned, leaned and scaled its own way by the part's seed
 * and breathing its own breath, as the lair's knots and its grip's tentacles are ({@code tremor.client.lair.LairKnots},
 * {@code LairGrip}). The throat squeezing a way shut from all four sides, the burrow a tick drops out of, the ear's
 * drum, a trap's two lips. What is flat on them (the hole, the rings, the smear) is drawn as tiles by
 * {@link PartsRenderer}. Where each lump lies at rest is worked out once a part; each frame only its pose. Render
 * thread.
 */
final class EventLooks {
    /** A knot's tick lands this many ticks after it drops ({@code tremor.hollow.events.Knot#LANDS}). */
    private static final double LANDS = 14;
    /** A throat's lumps lie this far apart at rest (blocks). */
    private static final double APART = 0.4;
    private static final PoseStack POSE = new PoseStack();
    private static final RandomSource RANDOM = RandomSource.create(42);
    /** A block's cube as its model gives it, its faces by side (6: those facing no side). */
    private record Faces(BakedModel model, List<BakedQuad>[] sides) {
    }

    /** Each block's cube, asked of its model once, not seven times a lump a frame (the cube is the same every time). */
    private static final java.util.Map<BlockState, Faces> FACES = new java.util.HashMap<>();
    /**
     * The eye stands this far off the camera's point at the most (blocks): the view's bob shifts it (GameRenderer's
     * bobView: half a tenth across, a tenth down at a walk's full bob). A face turned away from the camera's point by
     * more is turned away from the eye too, and the game culls it ({@link #away}).
     */
    private static final float EYE_SHIFT = 0.12f;
    private static final org.joml.Vector3f MIDDLE = new org.joml.Vector3f(), FACING = new org.joml.Vector3f();
    /** The turn that lays a lump's own up along each side's way out of its rock. */
    private static final Quaternionf[] ONTO = new Quaternionf[6];
    private static BlockState flesh, lit, dim, dark, hot;
    private static final BlockState[] pale = new BlockState[4];
    private static VertexConsumer out;
    private static boolean glow;
    private static float[] shade;
    static int quads;

    static {
        for (int s = 0; s < 6; s++) {
            ONTO[s] = new Quaternionf().rotationTo(0, 1, 0, SurfacePath.DX[s], SurfacePath.DY[s], SurfacePath.DZ[s]);
        }
    }

    private EventLooks() {
    }

    /** Out of the world: the cubes asked of the models go. */
    static void forget() {
        FACES.clear();
    }

    /** What the lumps are drawn into from now on, whether this is the pass of what is lit from within, the sides' shade. */
    static void begin(VertexConsumer to, boolean lit, float[] shades) {
        out = to;
        glow = lit;
        shade = shades;
        if (flesh == null) {
            // The flesh most lumps are of is the web's own dim red, which the hollow's light shows; the lair's own
            // flesh is all but black there and only darkens a lump here and there (as the parts' texels: Poses).
            dim = TremorBlocks.LAIR_VEIN.get().defaultBlockState();
            EventLooks.lit = dim.setValue(LairVeinBlock.PULSE, 1);
            flesh = dim.setValue(LairVeinBlock.PULSE, 2);
            dark = TremorBlocks.LAIR_GRIP.get().defaultBlockState();
            hot = dark.setValue(tremor.block.LairGripBlock.CRACK, tremor.core.lair.Grip.LIT);
            for (int k = 0; k < 4; k++) {
                pale[k] = TremorBlocks.DEPTH_TEETH.get(k).get().defaultBlockState();
            }
        }
    }

    /** The lumps of {@code part}, if it is one of the events' pieces with a body. */
    static void draw(ClientLevel level, HollowPart part, PartsRenderer.Built built, double now, Vec3 cam) {
        CompoundTag geom = part.geom();
        switch (part.kind()) {
            case HollowPart.PLUG -> {
                if (built.lumps != null) {
                    wall(level, part, built, now, cam);
                }
            }
            case HollowPart.BUD -> {
                if (geom.getBoolean("self")) {
                    knot(level, part, now, cam);
                } else if (geom.contains("face")) {
                    boil(level, part, now, cam);
                }
            }
            case HollowPart.EAR -> ear(level, part, now, cam);
            case HollowPart.PLATE -> trap(level, part, now, cam);
            case HollowPart.TENTACLE -> {
                if (!glow) { // nothing of it is lit from within
                    quads += TentacleLooks.draw(out, shade, level, part, built, now, cam);
                }
            }
            default -> {
            }
        }
        if (built.chain != null && (geom.getBoolean("tentacle") || door(level, part))) {
            tentacle(level, part, built, now, cam);
        }
    }

    /**
     * Whether {@code part}'s cord runs to a door (a wall or the throat): such a cord is of small blocks in free poses
     * too, as a grip's tentacle is but smaller (the owner, 2026-11-28, of a shut wall red on red: «как у щупалец чтобы
     * сплетение было из произвольных блоков, но наверное не такое большое»; a trial switch till his word of 2026-11-29:
     * «сплетение из блоков думаю по стандарту оставить»).
     */
    static boolean door(ClientLevel level, HollowPart part) {
        return level.getEntity(part.geom().getInt("target")) instanceof HollowPart to && to.kind() == HollowPart.PLUG;
    }

    // ---- the throat ----

    /**
     * A throat's lumps at rest over the open cells {@code cells} of the way's section across {@code way}: one every
     * {@value #APART} blocks or so, each {where it lies across the way, its height, the same two of the nearest point
     * of the rock round the section, how far that is, its size, its three sides' shares of it, its turn, its lean, its
     * own moment of the breath, how far along the way off the middle, which flesh}.
     */
    static float[][] throat(int[] cells, int way, long seed) {
        return wall(cells, way, seed, false, 1, 1);
    }

    /**
     * As {@link #throat}, for a plug or a veil: {@code even}, every lump a cube but for a hair (the owner's look
     * rule: a block keeps a cube's shape); of the lumps only {@code share} are kept, each {@code size} times as big (a
     * veil: small ones with the way showing between them).
     */
    static float[][] wall(int[] cells, int way, long seed, boolean even, double share, double size) {
        boolean alongX = SurfacePath.DX[way] != 0;
        Set<Long> open = new HashSet<>();
        int min = Integer.MAX_VALUE, max = Integer.MIN_VALUE, low = Integer.MAX_VALUE, top = Integer.MIN_VALUE;
        for (int i = 0; i + 2 < cells.length; i += 3) {
            int a = alongX ? cells[i + 2] : cells[i], b = cells[i + 1];
            open.add((long) a << 32 ^ b & 0xFFFFFFFFL);
            min = Math.min(min, a);
            max = Math.max(max, a);
            low = Math.min(low, b);
            top = Math.max(top, b);
        }
        Random random = new Random(seed ^ 0x54485254L);
        List<float[]> lumps = new ArrayList<>();
        int[] da = {1, -1, 0, 0}, db = {0, 0, 1, -1};
        for (double a = min + APART / 2; a < max + 1; a += APART) {
            for (double b = low + APART / 2; b < top + 1; b += APART) {
                double pa = a + (random.nextDouble() - 0.5) * 0.26, pb = b + (random.nextDouble() - 0.5) * 0.26;
                int ca = (int) Math.floor(pa), cb = (int) Math.floor(pb);
                if (!open.contains((long) ca << 32 ^ cb & 0xFFFFFFFFL)) {
                    continue;
                }
                double best = 99, ra = pa, rb = pb;
                for (int e = 0; e < 4; e++) {
                    // How far that way the rock is: to this cell's edge and over every open cell beyond it.
                    double far = da[e] > 0 ? ca + 1 - pa : da[e] < 0 ? pa - ca : db[e] > 0 ? cb + 1 - pb : pb - cb;
                    for (int k = 1; open.contains((long) (ca + k * da[e]) << 32 ^ (cb + k * db[e]) & 0xFFFFFFFFL); k++) {
                        far += 1;
                    }
                    if (far < best) {
                        best = far;
                        ra = pa + da[e] * far;
                        rb = pb + db[e] * far;
                    }
                }
                float wide = even ? 0.12f : 0.4f;
                float[] lump = {(float) pa, (float) pb, (float) ra, (float) rb, (float) best,
                        (float) (size * (0.5 + 0.24 * random.nextDouble())), 1 - wide / 2 + wide * random.nextFloat(),
                        1 - wide / 2 + wide * random.nextFloat(), 1 - wide / 2 + wide * random.nextFloat(), random.nextFloat() * 6.283f,
                        (random.nextFloat() - 0.5f) * 1.1f, random.nextFloat() * 6.283f, (random.nextFloat() - 0.5f) * 0.22f,
                        random.nextFloat()};
                if (random.nextDouble() < share || best < 0.3) { // a veil keeps its rim whole
                    lumps.add(lump);
                }
            }
        }
        return lumps.toArray(new float[0][]);
    }

    /**
     * The throat at {@code now}: open, a ragged ring of small lumps against the rock round the way; shutting, the
     * flesh comes out of the rock on all four sides, the lumps nearest it first, each sliding from the rock to its own
     * place and swelling as it comes, until they press together over the whole way and squeeze; opening, back the same
     * way, the middle first.
     */
    private static void wall(ClientLevel level, HollowPart part, PartsRenderer.Built built, double now, Vec3 cam) {
        CompoundTag geom = part.geom();
        boolean alongX = SurfacePath.DX[geom.getInt("way")] != 0, squeeze = geom.getBoolean("throat"), veil = geom.getBoolean("veil");
        double ticks = part.openTicks(now), open = ticks < 0 ? 0 : Math.min(1, ticks / PartRules.PLUG_OPEN_TICKS);
        double front = (1 - open) * (built.reach + 0.5), middle = alongX ? part.getX() : part.getZ();
        double across = alongX ? part.getZ() : part.getX();
        int light = light(level, part.getX(), part.getY(), part.getZ());
        for (float[] l : built.lumps) {
            double far = Math.hypot(l[0] - across, l[1] - part.getY());
            // A throat squeezes in from its rock; a plug withers open from its middle out, each lump shrinking where it
            // sits.
            double shut = squeeze ? smooth((front - l[4] + 0.25) / 0.5) : 1 - smooth((open * (built.span + 0.5) - far + 0.25) / 0.5);
            shut = Math.max(shut, l[4] < 0.35 ? 0.62 - l[4] : 0); // what stays round the open way
            if (shut < 0.02) {
                continue;
            }
            double at = squeeze ? shut : 1;
            double a = l[2] + (l[0] - l[2]) * at, b = l[3] + (l[1] - l[3]) * at;
            double size = l[5] * (squeeze ? 0.3 + 0.7 * shut : shut) * (1 + 0.05 * Math.sin(now / 30 + l[11])
                    + 0.06 * (1 - open) * Math.sin(now / 9 - 3 * (squeeze ? l[4] : far) + l[11]));
            double along = middle + l[12];
            // A veil is of the lair's darker flesh: of the heart's own red, as a plug is, the twin behind it did not
            // show (the films, 2026-11-28: dark red behind dark red).
            BlockState state = l[13] >= 0.86 || open > 0 && shut < 0.7 ? dark
                    : veil ? (l[13] < 0.5 ? dim : dark) : l[13] < 0.6 ? flesh : dim;
            lump(state, (alongX ? along : a) - cam.x, b - cam.y, (alongX ? a : along) - cam.z, 1, 0, 0, 0, size * l[6],
                    size * l[7], size * l[8], l[9] + 0.1f * (float) Math.sin(now / 40 + l[11]), l[10], light);
        }
    }

    // ---- the boil ----

    /**
     * A boil at {@code now} (over its flat stain and roots, {@link Looks#bud}): a knot of a few small blocks of flesh
     * crowded round a hot one, each a cube turned and leaned its own way, breathing; the hot one beats. A stroke
     * makes them all shrink for a moment and lights one more of them; bursting, they swell, fly apart along the rock
     * and are gone into it, the dark pit left on the face.
     */
    private static void boil(ClientLevel level, HollowPart part, double now, Vec3 cam) {
        CompoundTag geom = part.geom();
        int side = SurfacePath.side(geom.getLong("face"));
        double scale = geom.contains("size") ? geom.getDouble("size") : 1;
        double burst = part.gone() ? Math.min(1, part.sinceGone(now) / PartRules.BURST_TICKS) : 0;
        if (burst >= 1) {
            return;
        }
        double beat = (now + part.getId() * 7) % 26, thump = beat < 3 ? beat / 3 : Math.exp(-(beat - 3) / 6);
        double flinch = part.hits() > 0 ? part.sinceHit(now) / PartRules.FLINCH_TICKS : 2;
        double grown = (flinch < 1 ? 1 - 0.3 * Math.sin(Math.PI * flinch) * (1 - flinch) : 1) * (1 + 0.5 * burst) * (1 - burst * burst);
        double px = part.getX(), py = part.getY(), pz = part.getZ();
        Random random = new Random(geom.getLong("seed") ^ 0x424F494CL);
        int light = light(level, px + 0.3 * SurfacePath.DX[side], py + 0.3 * SurfacePath.DY[side], pz + 0.3 * SurfacePath.DZ[side]);
        int count = 5 + random.nextInt(2);
        for (int i = 0; i < count; i++) {
            double angle = 2 * Math.PI * (i + 0.7 * (random.nextDouble() - 0.5)) / count;
            double r = (0.15 + 0.05 * random.nextDouble()) * scale * (1 + 1.6 * burst);
            double size = (0.17 + 0.08 * random.nextDouble()) * scale * grown * (1 + 0.06 * Math.sin(now / 23 + i * 2.3));
            float lean = (random.nextFloat() - 0.5f) * 0.9f, yaw = random.nextFloat() * 6.283f;
            BlockState state = i < part.strokes() || burst > 0 ? lit : i % 3 == 0 ? dark : i % 3 == 1 ? dim : flesh;
            lump(state, px - cam.x, py - cam.y, pz - cam.z, side, r * Math.cos(angle), 0.4 * size, r * Math.sin(angle),
                    size, size, size, yaw, lean, light);
        }
        double core = 0.21 * scale * grown * (1 + 0.14 * thump);
        lump(thump > 0.3 || part.hits() > 0 ? hot : lit, px - cam.x, py - cam.y, pz - cam.z, side, 0, 0.55 * core, 0, core, core,
                core, random.nextFloat() * 6.283f + 0.05f * (float) Math.sin(now / 31), 0.3f, light);
    }

    // ---- a grip's tentacle ----

    /**
     * A tentacle of the grip on a heart at rest (the owner, 2026-11-28: «было бы круто всё же произвольными блоками
     * этот визуал тоже сделать»; as the lair's own, {@code tremor.client.lair.LairGrip}): a chain of real blocks of
     * flesh along its cord's {@code line} over {@code faces} from the rim of its boil, {@code thin} there and
     * {@code thick} at its end, so that it never hides its boil (his: «его ближе к надрывам делать меньше... они
     * буквально перекрывают визуально надрывы»), each a cube turned and leaned its own way and sitting on the rock a
     * little off the line, then over an edge of the heart ({@code geom}'s {@code heart}, {@code over}) onto its next
     * side, holding it. A cord to a door has no heart: it ends where its line does. Each block {the point of the line
     * it sits by (3), the side of the rock there, off the line across (2), its size, its turn, its lean, its blocks
     * along the tentacle, its own moment of the breath, which flesh}.
     */
    static float[][] tentacle(long[] faces, double[] line, CompoundTag geom, long seed, double thin, double thick) {
        Random random = new Random(seed ^ 0x54454E54L);
        int n = line.length / 3, front = SurfacePath.side(faces[faces.length - 1]), over = geom.getInt("over");
        boolean holds = geom.contains("heart");
        double[] points = java.util.Arrays.copyOf(line, line.length + (holds && over >> 1 != front >> 1 ? 6 : 0));
        int[] sides = new int[points.length / 3 - 1];
        for (int i = 0; i < sides.length; i++) {
            sides[i] = i < faces.length ? SurfacePath.side(faces[i]) : i == n - 1 ? front : over;
        }
        if (points.length > line.length) {
            // Over the heart's edge between the side it comes in by and the next, and on across that one.
            BlockPos heart = BlockPos.of(geom.getLong("heart"));
            double[] middle = {heart.getX() + 0.5, heart.getY() + 0.5, heart.getZ() + 0.5};
            int[][] d = {SurfacePath.DX, SurfacePath.DY, SurfacePath.DZ};
            double far = 0.05 + 0.3 * random.nextDouble();
            for (int a = 0; a < 3; a++) {
                double along = d[a][front] == 0 && d[a][over] == 0 ? line[line.length - 3 + a] - middle[a] : 0;
                points[line.length + a] = middle[a] + 0.5 * d[a][front] + 0.5 * d[a][over] + along;
                points[line.length + 3 + a] = middle[a] + 0.5 * d[a][over] - far * d[a][front] + 0.7 * along;
            }
        }
        double total = SurfacePath.length(points);
        List<float[]> blocks = new ArrayList<>();
        // From the rim of its boil (a boil's blocks reach some 0.3 out from its middle at its size 1).
        double from = 0, s = 0.3 * (geom.contains("size") ? geom.getDouble("size") : 1);
        for (int i = 0; i < sides.length; i++) {
            double ax = points[3 * i], ay = points[3 * i + 1], az = points[3 * i + 2];
            double dx = points[3 * i + 3] - ax, dy = points[3 * i + 4] - ay, dz = points[3 * i + 5] - az;
            double length = Math.sqrt(dx * dx + dy * dy + dz * dz);
            while (s < from + length) {
                double t = (s - from) / length, size = (thin + (thick - thin) * s / total) * (0.85 + 0.3 * random.nextDouble());
                blocks.add(new float[]{(float) (ax + t * dx), (float) (ay + t * dy), (float) (az + t * dz), sides[i],
                        (float) ((random.nextDouble() - 0.5) * 0.16), (float) ((random.nextDouble() - 0.5) * 0.16), (float) size,
                        random.nextFloat() * 6.283f, (random.nextFloat() - 0.5f) * 0.9f, (float) s, random.nextFloat() * 6.283f,
                        random.nextFloat()});
                s += size * (0.5 + 0.2 * random.nextDouble());
            }
            from += length;
        }
        return blocks.toArray(new float[0][]);
    }

    /**
     * A grip's tentacle at {@code now}: still, breathing. Its boil burst, the slack runs along it from the boil: each
     * block lit as it passes, then dark and shrinking away where it sits, the tip on the heart last. A door's cord
     * the same (a trap's stays, as its flat cord does), and the signal along its flat cord lights its blocks too.
     */
    private static void tentacle(ClientLevel level, HollowPart part, PartsRenderer.Built built, double now, Vec3 cam) {
        double front = part.gone() && part.kind() != HollowPart.PLATE
                ? Math.max(0, part.sinceGone(now) - PartRules.BURST_TICKS) / 20 * PartRules.SLACK_SPEED : -1;
        double signal = PartsRenderer.signal(part, now);
        int light = light(level, part.getX(), part.getY(), part.getZ());
        for (float[] b : built.chain) {
            double size = b[6] * (1 + 0.04 * Math.sin(now / 30 + b[10]));
            BlockState state = signal >= 0 && Math.abs(b[9] - signal) < 0.4 ? lit
                    : b[11] < 0.15 ? dark : b[11] < 0.45 ? dim : flesh;
            if (front >= 0 && b[9] <= front + 0.35) {
                double behind = (front - b[9]) / PartRules.SLACK_SPEED * 20 / PartRules.WITHER_TICKS;
                state = behind < 0 ? lit : dark;
                size *= behind < 0 ? 1.08 : 1 - smooth(behind);
            }
            lump(state, b[0] - cam.x, b[1] - cam.y, b[2] - cam.z, (int) b[3], b[4], 0.4 * size, b[5], size, size, size, b[7],
                    b[8], light);
        }
    }

    // ---- the knot ----

    /**
     * A knot at {@code now}: a burrow, lips of flesh in a ring round a dark hole in the rock, pursing: the hole opens
     * and closes with their breath. Heard, the lips light and spread wide and its tick pushes out of the hole and
     * drops to the floor under it, the lair's small one as it comes out of a lair's knot (a lit lump with two bits of
     * flesh beside it), sinking into the floor where it comes up; the lips slacken, dim and stay.
     */
    private static void knot(ClientLevel level, HollowPart part, double now, Vec3 cam) {
        CompoundTag geom = part.geom();
        int side = SurfacePath.side(geom.getLong("face"));
        double px = part.getX(), py = part.getY(), pz = part.getZ();
        double gone = part.gone() ? part.sinceGone(now) : -1;
        Random random = new Random(geom.getLong("seed") ^ 0x4B4E4F54L);
        int light = light(level, px + 0.3 * SurfacePath.DX[side], py + 0.3 * SurfacePath.DY[side], pz + 0.3 * SurfacePath.DZ[side]);
        double wide = gone < 0 ? 0 : smooth(gone / PartRules.BURST_TICKS);
        double slack = gone < 0 ? 0 : smooth((gone - PartRules.BURST_TICKS - LANDS) / 50);
        double ring = 0.14 + 0.07 * (0.5 + 0.5 * Math.sin(now / 34 + part.getId()));
        ring += (0.34 - ring) * wide - 0.05 * slack;
        int lips = 7;
        for (int i = 0; i < lips; i++) {
            double angle = 2 * Math.PI * (i + 0.5 * (random.nextDouble() - 0.5)) / lips, size = 0.21 + 0.09 * random.nextDouble();
            float lean = (random.nextFloat() - 0.5f) * 0.7f;
            double breath = 1 + 0.07 * Math.sin(now / 22 + i * 1.9), up = 0.06 + 0.04 * random.nextDouble();
            BlockState state = gone >= 0 && slack < 0.05 ? lit : slack > 0.5 ? (i % 2 == 0 ? dark : dim) : i % 3 == 0 ? dim : flesh;
            size *= breath * (1 - 0.35 * slack);
            lump(state, px - cam.x, py - cam.y, pz - cam.z, side, ring * Math.cos(angle), up, ring * Math.sin(angle),
                    size * 1.3, size * 0.8, size, (float) -(angle + Math.PI / 2) + 0.3f * lean, lean, light);
        }
        for (int i = 0; i < 5; i++) {
            // Smaller ones farther out, where the burrow's flesh runs into the rock.
            double angle = random.nextDouble() * 6.283, r = 0.36 + 0.1 * random.nextDouble(), size = 0.12 + 0.07 * random.nextDouble();
            lump(i % 2 == 0 ? dim : dark, px - cam.x, py - cam.y, pz - cam.z, side, r * Math.cos(angle), 0.03, r * Math.sin(angle),
                    size * 1.2, size * 0.7 * (1 + 0.08 * Math.sin(now / 26 + i)), size, random.nextFloat() * 6.283f,
                    (random.nextFloat() - 0.5f) * 0.6f, light);
        }
        if (gone < 0 || !geom.contains("under")) {
            return;
        }
        // Its tick: out of the hole along the rock's way out, down to the floor under it, into the floor.
        BlockPos under = BlockPos.of(geom.getLong("under"));
        double t = gone - PartRules.BURST_TICKS, pushed = 0.45 * smooth(gone / PartRules.BURST_TICKS);
        double sx = px + SurfacePath.DX[side] * pushed, sy = py + SurfacePath.DY[side] * pushed, sz = pz + SurfacePath.DZ[side] * pushed;
        double lx = under.getX() + 0.5, ly = under.getY() + 0.21, lz = under.getZ() + 0.5;
        double u = Math.max(0, Math.min(1, t / LANDS)), landed = Math.max(0, t - LANDS);
        double x = sx + (lx - sx) * smooth(u), z = sz + (lz - sz) * smooth(u);
        double y = sy + (ly - sy) * u * u - 0.32 * smooth(landed / 6);
        double top = smooth(gone / 6) * (1 - smooth((landed - 2) / 6));
        if (top < 0.02) {
            return;
        }
        double heading = 0.3 * t + part.getId(), size = 0.46 * top * (1 + 0.06 * Math.sin(now * 1.4));
        int at = light(level, x, y + 0.3, z);
        lump(lit, x - cam.x, y - cam.y, z - cam.z, 1, 0, 0, 0, size, 0.42 * top, size * 1.15, (float) (Math.PI / 2 - heading), 0.25f, at);
        for (int i = -1; i <= 1; i += 2) {
            lump(i < 0 ? dim : flesh, x - cam.x, y - cam.y, z - cam.z, 1, -Math.sin(heading) * i * 0.22, -0.08,
                    Math.cos(heading) * i * 0.22, 0.27 * top, 0.24 * top, 0.32 * top, (float) (Math.PI / 2 - heading) + i * 0.5f,
                    0.1f * i, at);
        }
    }

    // ---- the ear ----

    /**
     * An ear at {@code now} (the owner on the pale drum, 2026-11-28: «визуально эта перепонка белая и тд выглядит
     * херово и сильно выбивается и не читается»): a low knot of dark flesh on the floor with feelers standing out of
     * it, each a stalk of a few small blocks, swaying slowly, each its own way, and leaning toward the player when
     * they are near: it listens for them (as the sculk sensor's feelers, which every player knows for a thing that
     * hears). Hearing, the feelers shiver and their tips light (and rings run over the floor under it:
     * {@link Poses#drum}); dead, they droop into the knot and dim.
     */
    private static void ear(ClientLevel level, HollowPart part, double now, Vec3 cam) {
        double px = part.getX(), py = part.getY(), pz = part.getZ();
        double dead = part.gone() ? smooth(part.sinceGone(now) / 24) : 0;
        double heard = part.since() ? part.sinceHit(now) : 1e9;
        double shiver = heard < 34 ? Math.sin(heard * 1.9) * Math.exp(-heard / 12) : 0;
        boolean lights = heard < 30 && dead == 0;
        Random random = new Random(part.geom().getLong("seed") ^ 0x454152L);
        int light = light(level, px, py + 0.5, pz);
        double x = px - cam.x, y = py - cam.y, z = pz - cam.z;
        // The knot it grows from: a few blocks of the darker flesh, low on the floor.
        for (int i = 0; i < 4; i++) {
            double angle = 2 * Math.PI * (i + 0.6 * (random.nextDouble() - 0.5)) / 4, r = 0.09 + 0.05 * random.nextDouble();
            double size = (0.15 + 0.05 * random.nextDouble()) * (1 - 0.2 * dead) * (1 + 0.04 * Math.sin(now / 28 + i * 2.3));
            lump(i % 2 == 0 ? dark : dim, x, y, z, 1, r * Math.cos(angle), 0.32 * size, r * Math.sin(angle), size, size, size,
                    random.nextFloat() * 6.283f, (random.nextFloat() - 0.5f) * 0.7f, light);
        }
        // The feelers: toward the player a little, when they are near.
        LocalPlayer player = Minecraft.getInstance().player;
        double tx = 0, tz = 0;
        if (player != null) {
            double dx = player.getX() - px, dz = player.getZ() - pz, far = Math.max(0.3, Math.hypot(dx, dz));
            double pull = 0.2 * smooth((7 - far) / 4);
            tx = dx / far * pull;
            tz = dz / far * pull;
        }
        int cut = part.hits();
        double[] when = cutTimes(part, cut, now);
        boolean deaf = tremor.hollow.events.FeelerRules.deaf(cut);
        if (deaf) {
            tx = tz = 0; // deaf, it goes still: it leans to nobody, sways and shivers no more
            shiver = 0;
        }
        for (int f = 0; f < 4; f++) {
            double angle = 2 * Math.PI * (f + 0.7 * (random.nextDouble() - 0.5)) / 4, r = 0.08 + 0.06 * random.nextDouble();
            double out = 0.18 + 0.2 * random.nextDouble(), rest = 0.7 + 0.35 * random.nextDouble(), tall = rest * (1 - 0.7 * dead);
            double sway = deaf ? 0 : 0.05 * Math.sin(now / (17 + 3 * f) + f * 1.7), own = random.nextDouble() * 6.283;
            // Cut ({@link FeelerRules}): notched, then hanging by a thread over its cut, then off: the part above the
            // cut falls to the floor and sinks away into it, darkening; the stump stays.
            int stage = tremor.hollow.events.FeelerRules.stage(cut, f);
            double since = now - when[f], fold = 0, fall = 0, gone = 0;
            if (stage == tremor.hollow.events.FeelerRules.NOTCHED) {
                fold = 0.3 * smooth(since / 4);
            } else if (stage == tremor.hollow.events.FeelerRules.THREAD) {
                fold = 0.3 + 1.6 * smooth(since / 6) + 0.12 * Math.sin(since * 0.35) * Math.exp(-since / 30);
            } else if (stage == tremor.hollow.events.FeelerRules.OFF) {
                fold = when[4 + f] == 2 ? 1.9 : when[4 + f] == 1 ? 0.3 : 0; // off as it hung, notched or stood
                fall = smooth(since / 8);
                gone = smooth((since - 20) / 50);
            }
            double ca = Math.cos(angle), sa = Math.sin(angle);
            double[] pivot = null;
            // Up its stalk: farther out, swayed and shivering more toward its tip, drooping out once dead. Each block
            // lies over the one below by near half of itself (spaced along the stalk as it stands at rest, so as many
            // every frame), so it is whole to its lit tip (the owner, 2026-11-28, of seven blocks spaced apart, the lit
            // one floating at the end: «наконечники леветируют... пусть всё же оно цельным будет»).
            int k = 0;
            for (double t = 0; t <= 1; k++) {
                double bend = t * t, grown = (0.115 - 0.05 * t) * (0.9 + 0.2 * random.nextDouble());
                double off = r + out * (bend + dead * t) + 0.09 * shiver * bend * Math.sin(own + 5 * f);
                double size = grown * (1 - 0.3 * dead);
                boolean tip = t > 0.86, above = stage != tremor.hollow.events.FeelerRules.WHOLE && t > CUT_AT;
                double lx = off * ca + bend * (tx + sway * Math.cos(own)), ly = 0.1 + tall * t, lz = off * sa + bend * (tz + sway * Math.sin(own));
                float yaw = random.nextFloat() * 6.283f + (float) sway, tilt = (random.nextFloat() - 0.5f) * 0.6f;
                if (stage != tremor.hollow.events.FeelerRules.WHOLE && pivot == null && t > CUT_AT) {
                    pivot = new double[]{lx, ly, lz};
                    size *= stage == tremor.hollow.events.FeelerRules.NOTCHED ? 0.6 : 0.35; // the notch, the thread
                }
                BlockState state = tip && lights && !deaf ? lit : dead > 0.5 || deaf ? dark : tip ? flesh : k % 2 == 0 ? dim : flesh;
                if (above && pivot != null) {
                    if (gone >= 1) {
                        t += 0.55 * grown / Math.hypot(rest, 2 * t * out);
                        continue;
                    }
                    // Folded over its cut about the level line across its way out, then fallen to the floor.
                    double qx = lx - pivot[0], qy = ly - pivot[1], qz = lz - pivot[2];
                    double along = qx * ca + qz * sa, across = -qx * sa + qz * ca;
                    double c = Math.cos(fold), sn = Math.sin(fold);
                    double nAlong = along * c + qy * sn, nY = -along * sn + qy * c;
                    lx = pivot[0] + nAlong * ca - across * sa;
                    lz = pivot[2] + nAlong * sa + across * ca;
                    ly = pivot[1] + nY;
                    double floor = 0.5 * size;
                    if (fall > 0) {
                        // Down onto the floor, lying out from its stump the way it stood, then sinking away into it.
                        double reach = 0.08 + Math.sqrt(qx * qx + qy * qy + qz * qz);
                        lx += (pivot[0] + reach * ca - lx) * fall;
                        lz += (pivot[2] + reach * sa - lz) * fall;
                        ly += (floor - ly) * fall;
                        ly -= 0.6 * size * gone;
                    } else {
                        ly = Math.max(ly, floor); // hanging, it rests on the floor rather than in it
                    }
                    size *= 1 - 0.4 * gone;
                    tilt += (float) fold;
                    if (stage == tremor.hollow.events.FeelerRules.OFF && fall > 0.5) {
                        state = gone > 0.3 ? dark : dim;
                    }
                }
                lump(state, x, y, z, 1, lx, ly, lz, size, size, size, yaw, tilt, light);
                t += 0.55 * grown / Math.hypot(rest, 2 * t * out); // the stalk's way at rest there, per t
            }
        }
    }

    /** Where up a feeler it is cut (its share of the stalk). */
    private static final double CUT_AT = 0.4;
    /**
     * Per ear part: the cut as last seen, and when each feeler last changed its stage (client game time), then the stage
     * each was at before it came off. A feeler already cut when first seen
     * changed long ago.
     */
    private static final java.util.Map<HollowPart, double[]> CUTS = new java.util.WeakHashMap<>();

    private static double[] cutTimes(HollowPart part, int cut, double now) {
        double[] seen = CUTS.get(part);
        if (seen == null) {
            seen = new double[9];
            java.util.Arrays.fill(seen, 0, 4, -1e9);
            for (int f = 0; f < 4; f++) {
                seen[4 + f] = 2;
            }
            seen[8] = cut;
            CUTS.put(part, seen);
        }
        int was = (int) seen[8];
        if (was != cut) {
            for (int f = 0; f < 4; f++) {
                int a = tremor.hollow.events.FeelerRules.stage(was, f), b = tremor.hollow.events.FeelerRules.stage(cut, f);
                if (a != b) {
                    seen[f] = now;
                    if (b == tremor.hollow.events.FeelerRules.OFF) {
                        seen[4 + f] = a;
                    }
                }
            }
            seen[8] = cut;
        }
        return seen;
    }

    // ---- the trap ----

    /** Which way a trap's mouth lies on its floor (radians, from +x toward +z), by its seed. */
    static double mouthTurn(long seed) {
        return new Random(seed ^ 0x4D4F5554L).nextDouble() * Math.PI;
    }

    /**
     * A trap at {@code now} (the owner's idea, 2026-11-28): a mouth lying flush in the floor, two rows of small cubes
     * of flesh sunk into it to their tops either side of a dark slit, a few pale teeth along the slit. Open at rest.
     * Sprung, it draws back and quivers a beat, then closes fast and eased, a little past, and settles
     * ({@link BiteRules#trapShut}): on one who steps on it its lips lit for a moment as they meet and lifting, it holds,
     * and opens again slowly; on a thing thrown onto it it chews and stays shut, drying dark.
     */
    private static void trap(ClientLevel level, HollowPart part, double now, Vec3 cam) {
        long face = part.geom().getLong("face"), seed = part.geom().getLong("seed");
        double px = SurfacePath.x(face) + 0.5, py = SurfacePath.y(face) + 1, pz = SurfacePath.z(face) + 0.5;
        double turn = mouthTurn(seed), cos = Math.cos(turn), sin = Math.sin(turn), shut = 0, dead = 0;
        boolean bit = false;
        if (part.gone()) {
            // Gone as its jaws meet on the thing (or on it as it lay, shut): the settle, then the chewing.
            double t = part.sinceGone(now);
            shut = BiteRules.trapShut(BiteRules.TRAP_MEET_TICKS + t) - (t < 60 ? 0.3 * Math.abs(Math.sin(t * 0.45)) * (1 - t / 60) : 0);
            dead = smooth((t - 60) / 60);
        } else if (part.since()) {
            // Sprung: the build-up, the close, the overshoot and settle; open again after its rest.
            double t = part.sinceHit(now);
            shut = BiteRules.trapShut(t) * (1 - smooth((t - BiteRules.TRAP_OPENS_TICKS) / 20));
            bit = part.item().isEmpty() && t >= BiteRules.TRAP_MEET_TICKS && t < BiteRules.TRAP_MEET_TICKS + 8; // lit on a bite, not on a thing
        }
        Random random = new Random(seed ^ 0x54524150L);
        int light = light(level, px, py + 0.5, pz);
        for (int lip = -1; lip <= 1; lip += 2) {
            for (int i = 0; i < 4; i++) {
                double t = (i - 1.5 + 0.3 * (random.nextDouble() - 0.5)) / 1.5, along = 0.3 * t;
                double size = (0.19 + 0.04 * random.nextDouble()) * (1 + 0.04 * Math.sin(now / 26 + i * 2.1 + lip)) * (1 - 0.15 * dead);
                double off = lip * (0.085 + 0.2 * (1 - shut) + 0.03 * random.nextDouble()) * (1 - 0.25 * t * t);
                double top = 0.05 + 0.02 * random.nextDouble() + 0.07 * shut * (1 - dead);
                float lean = (random.nextFloat() - 0.5f) * 0.25f;
                BlockState state = dead > 0.5 ? dark : bit ? lit : (i + lip) % 2 == 0 ? flesh : dim;
                lump(state, px - cam.x, py - cam.y, pz - cam.z, 1, along * cos - off * sin, top - size / 2, along * sin + off * cos,
                        size, size, size, (float) -turn + lean, (float) (lip * 0.25 * shut) + lean, light);
                if (i < 3) {
                    // A tooth between two of the lip's cubes, on the slit's edge, leaning in.
                    double tooth = 0.1 * (1 - 0.5 * dead), ta = along + 0.1, to = off - lip * (size / 2 - 0.02);
                    lump(pale[(i + (lip + 1) / 2) % 4], px - cam.x, py - cam.y, pz - cam.z, 1, ta * cos - to * sin,
                            top + 0.03 - tooth / 2 - 0.05 * dead, ta * sin + to * cos, tooth, tooth, tooth,
                            (float) -turn + 2 * lean, (float) (-lip * 0.5), light);
                }
            }
        }
    }

    // ---- a twin heart ----

    /**
     * The heart at {@code at} once more over itself, its faces open to the air exactly as the game draws them (lit from
     * within, each side's shade): drawn under a thinner fog, it shows from farther than the block itself does.
     */
    static void heart(ClientLevel level, BlockPos at, Vec3 cam) {
        BlockState state = level.getBlockState(at);
        if (!state.is(TremorBlocks.HEART_NODE.get())) {
            return;
        }
        List<BakedQuad>[] faces = faces(state);
        POSE.pushPose();
        POSE.translate(at.getX() - cam.x, at.getY() - cam.y, at.getZ() - cam.z);
        PoseStack.Pose last = POSE.last();
        BlockPos.MutableBlockPos next = new BlockPos.MutableBlockPos();
        for (Direction side : Direction.values()) {
            if (level.getBlockState(next.setWithOffset(at, side)).isSolidRender(level, next)) {
                continue;
            }
            float tone = shade[side.get3DDataValue()];
            for (BakedQuad quad : faces[side.get3DDataValue()]) {
                out.putBulkData(last, quad, tone, tone, tone, 1, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY);
                quads++;
            }
        }
        POSE.popPose();
    }

    // ---- a lump ----

    /**
     * One real block of {@code state} in a free pose: its middle ({@code lx, ly, lz}) off the point ({@code x, y, z},
     * from the camera) in the frame of a rock's {@code side} ({@code ly} out of it), {@code w} by {@code h} (out) by
     * {@code l}, turned {@code yaw} about its way out and leaned {@code tilt}. The lit flesh is drawn in the pass of
     * what is lit from within, at full brightness; the rest in the place's light, its faces shaded a little.
     */
    private static void lump(BlockState state, double x, double y, double z, int side, double lx, double ly, double lz,
                             double w, double h, double l, float yaw, float tilt, int light) {
        if ((state == lit || state == hot) != glow || w < 0.02 || h < 0.02 || l < 0.02) {
            return;
        }
        POSE.pushPose();
        POSE.translate(x, y, z);
        POSE.mulPose(ONTO[side]);
        POSE.translate(lx, ly, lz);
        POSE.mulPose(Axis.YP.rotation(yaw));
        POSE.mulPose(Axis.XP.rotation(tilt));
        POSE.scale((float) w, (float) h, (float) l);
        POSE.translate(-0.5, -0.5, -0.5);
        List<BakedQuad>[] faces = faces(state);
        PoseStack.Pose last = POSE.last();
        for (int f = 0; f <= 6; f++) {
            if (f < 6 && away(last, f)) {
                continue;
            }
            float tone = glow ? 1 : f == 6 ? 1 : 0.55f + 0.45f * shade[f];
            for (BakedQuad quad : faces[f]) {
                out.putBulkData(last, quad, tone, tone, tone, 1, glow ? LightTexture.FULL_BRIGHT : light, OverlayTexture.NO_OVERLAY);
                quads++;
            }
        }
        POSE.popPose();
    }

    /**
     * {@code state}'s cube as its model gives it, by side (6: the faces facing none), any layer (a rock's own blocks too);
     * asked again of a new model (the resources reloaded: the old faces hold the old atlas's places).
     */
    static List<BakedQuad>[] faces(BlockState state) {
        BakedModel model = Minecraft.getInstance().getBlockRenderer().getBlockModel(state);
        Faces faces = FACES.get(state);
        if (faces == null || faces.model() != model) {
            @SuppressWarnings("unchecked")
            List<BakedQuad>[] sides = new List[7];
            for (int f = 0; f <= 6; f++) {
                RANDOM.setSeed(42); // a model of several turns of a block (the lair's veins) takes the same one each time
                sides[f] = List.copyOf(model.getQuads(state, f < 6 ? Direction.from3DDataValue(f) : null, RANDOM,
                        ModelData.EMPTY, null));
            }
            faces = new Faces(model, sides);
            FACES.put(state, faces);
        }
        return faces.sides();
    }

    /**
     * Whether side {@code f} of the unit cube posed by {@code last} (from the camera) is turned away from the eye
     * wherever the view's bob puts it ({@link #EYE_SHIFT}): the game would cull it, so it is not handed on (about half
     * of a cube's faces, the same pixels). Every face is while {@code DepthFilm.whole} (a check's: as before).
     */
    static boolean away(PoseStack.Pose last, int f) {
        if (tremor.core.depth.DepthFilm.whole) {
            return false;
        }
        Direction d = Direction.from3DDataValue(f);
        last.pose().transformPosition(0.5f + 0.5f * d.getStepX(), 0.5f + 0.5f * d.getStepY(), 0.5f + 0.5f * d.getStepZ(),
                MIDDLE);
        last.normal().transform(d.getStepX(), d.getStepY(), d.getStepZ(), FACING);
        return MIDDLE.dot(FACING) > EYE_SHIFT * FACING.length();
    }

    /** The place's light at a point, never under the parts' floor ({@link PartsRenderer#LIGHT_FLOOR}). */
    private static int light(ClientLevel level, double x, double y, double z) {
        int packed = LevelRenderer.getLightColor(level, BlockPos.containing(x, y, z));
        return LightTexture.pack(Math.max(LightTexture.block(packed), PartsRenderer.LIGHT_FLOOR), LightTexture.sky(packed));
    }

    static double smooth(double x) {
        x = Math.max(0, Math.min(1, x));
        return x * x * (3 - 2 * x);
    }
}
