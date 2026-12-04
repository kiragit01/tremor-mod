package tremor.client.hollow.parts;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.client.model.data.ModelData;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import tremor.block.LairVeinBlock;
import tremor.block.TremorBlocks;
import tremor.core.lair.NestDrag;
import tremor.hollow.events.TentacleRules;
import tremor.hollow.parts.HollowPart;

/**
 * The tentacles standing across the way (event 10, {@code tremor.hollow.events.Tentacles}), drawn as the vine's grab
 * draws its own ({@code tremor.client.lair.NestHold}): lumps of flesh along each one's line, each a real block in a
 * free pose keeping its cube's shape, smaller to the tip, swaying slowly, more toward the tip, each its own way and
 * pace; in the hollow's flesh as its grip's tentacles are ({@link EventLooks}). Struck, a gash at its cut narrows and
 * darkens and the lumps there jolt (the grab's); struck through, the piece past the cut goes limp, falls, dries and
 * dies away from the cut ({@link Piece}), its stump staying. Every client draws the same from the server's numbers: the
 * piece is stepped a tick at a time from the moment of the cut. Render thread.
 */
final class TentacleLooks {
    /** Lumps this share of their size apart along the line (the grab's coil's gap). */
    private static final double GAP = 0.55;
    /** The gash reaches this far either way of the cut (blocks), narrowing what it reaches by this share at the most. */
    private static final double GASH = 0.28, NARROW = 0.45;
    /**
     * A stroke jolts the lumps at the gash this far (blocks), dying down over this long (ticks): the grab's; and the whole
     * tentacle shudders, its tip this far, so a stroke anywhere on it shows.
     */
    private static final double JOLT = 0.08, JOLT_TICKS = 6, SHUDDER = 0.06;
    /** The piece cut off is pushed on along the way this fast at its far end (blocks a tick), away from who cut it. */
    private static final double PUSH = 0.06;
    /**
     * The piece cut off, as the grab's ({@code NestHold}'s Rope, its numbers copied): falling this much faster a tick
     * (blocks), keeping this share of its speed, losing this share of it rubbing along a floor, held to itself in so many
     * passes a tick, kept out of the blocks by this share of a lump's size. Lying, it dries after {@link #SETTLE} ticks
     * over {@link #DRY}, shrinking by {@link #SHRINK} and darkening toward {@link #DEAD}, then dies away from the cut
     * over {@link #DIE_SPREAD} ticks, each lump over {@link #DIE_OVER}.
     */
    private static final double WEIGHT = 0.05, KEEP = 0.96, RUB = 0.45, HALF = 0.7, SHRINK = 0.15, DIE_SPREAD = 8, DIE_OVER = 5;
    private static final int PASSES = 12, SETTLE = 24, DRY = 30;
    private static final float[] DEAD = {0.5F, 0.42F, 0.38F};
    /** The piece is gone this long after the cut (ticks). */
    private static final int GONE = SETTLE + DRY + (int) (DIE_SPREAD + DIE_OVER) + 1;

    private static final PoseStack POSE = new PoseStack();
    private static final RandomSource RANDOM = RandomSource.create(42);
    private static BlockState flesh, dim, dark;
    /** Each flesh's cube, its faces by side (6: those facing no side), asked of its model once. */
    private static final java.util.Map<BlockState, List<List<BakedQuad>>> FACES = new java.util.HashMap<>();

    private TentacleLooks() {
    }

    /** Out of the world: the cubes asked of the models go (a resource pack may change them). */
    static void forget() {
        FACES.clear();
    }

    /** A tentacle's lumps at rest, worked out once from its telling, and the piece cut off it once it is cut. */
    static final class Kept {
        /** Each lump {x, y, z on its line, its size, yaw, tilt, spin, which flesh (0..1), how far along (blocks)}. */
        final List<double[]> lumps = new ArrayList<>();
        /** Its length and where it is cut (blocks along), the first lump past the cut. */
        double length, cut;
        int past;
        /** The way the way runs (the piece falls on along it), and the two ways it sways: along the way and across it. */
        Vec3 way, across;
        /** Its sway's paces (ticks a swing) and moments, by its seed. */
        double pace1, pace2, phase1, phase2, joltPhase;
        Piece piece;
    }

    /** {@code part}'s tentacle at {@code now}: its lumps standing (all of it, or its stump once cut) and the piece cut off. Quads. */
    static int draw(VertexConsumer out, float[] shade, ClientLevel level, HollowPart part, PartsRenderer.Built built,
                    double now, Vec3 cam) {
        if (flesh == null) { // the hollow's tentacle flesh, as EventLooks has it
            dim = TremorBlocks.LAIR_VEIN.get().defaultBlockState();
            flesh = dim.setValue(LairVeinBlock.PULSE, 2);
            dark = TremorBlocks.LAIR_GRIP.get().defaultBlockState();
        }
        if (built.tentacle == null) {
            built.tentacle = kept(part.geom());
        }
        Kept kept = built.tentacle;
        boolean cut = part.gone();
        int hits = part.hits(), cutAt = cut ? (int) Math.round(now - part.sinceGone(now)) : 0;
        int quads = 0;
        BlockPos.MutableBlockPos cell = new BlockPos.MutableBlockPos();
        double since = part.sinceHit(now);
        for (int i = 0; i < (cut ? kept.past : kept.lumps.size()); i++) {
            double[] l = pose(kept, i, now, hits, since);
            quads += lump(out, shade, level, cell, l, l[3], pick(kept, i, hits), cam, null, 0);
        }
        if (!cut) {
            kept.piece = null;
            return quads;
        }
        if (kept.piece == null || kept.piece.at != cutAt) {
            kept.piece = now - cutAt < GONE ? new Piece(kept, cutAt, hits) : null;
        }
        if (kept.piece != null && !kept.piece.gone(now)) {
            quads += kept.piece.draw(out, shade, level, cell, cam, now);
        }
        return quads;
    }

    /** A tentacle's lumps at rest from its telling: along its line from the root, each its own by its seed. */
    private static Kept kept(CompoundTag geom) {
        Kept kept = new Kept();
        double[] curve = new double[12];
        for (int j = 0; j < 12; j++) {
            curve[j] = geom.getDouble("c" + j);
        }
        double root = geom.getDouble("root"), tip = geom.getDouble("tip");
        double[] along = TentacleRules.lengths(curve, 64), p = new double[3];
        kept.length = along[along.length - 1];
        kept.cut = geom.getDouble("cut");
        Random random = new Random(geom.getLong("seed"));
        for (double s = 0; s <= kept.length; ) {
            double u = s / Math.max(1e-6, kept.length);
            double size = (root + (tip - root) * u) * (1 - TentacleRules.SPREAD + 2 * TentacleRules.SPREAD * random.nextDouble());
            TentacleRules.point(curve, TentacleRules.at(along, s), p);
            double j = TentacleRules.JITTER;
            kept.lumps.add(new double[]{p[0] + j * (2 * random.nextDouble() - 1), p[1] + j * (2 * random.nextDouble() - 1),
                    p[2] + j * (2 * random.nextDouble() - 1), size, random.nextFloat() * 6.283, (random.nextFloat() - 0.5) * 0.7,
                    random.nextFloat() * 6.283, random.nextDouble(), s});
            s += GAP * size;
        }
        kept.past = kept.lumps.size();
        for (int i = 0; i < kept.lumps.size(); i++) {
            if (kept.lumps.get(i)[8] >= kept.cut) {
                kept.past = i;
                break;
            }
        }
        Direction way = Direction.from3DDataValue(geom.getInt("way"));
        kept.way = new Vec3(way.getStepX(), 0, way.getStepZ());
        Vec3 line = new Vec3(curve[9] - curve[0], curve[10] - curve[1], curve[11] - curve[2]).normalize();
        Vec3 across = line.cross(kept.way);
        kept.across = across.lengthSqr() < 1e-6 ? new Vec3(0, 1, 0) : across.normalize();
        kept.pace1 = 80 + 40 * random.nextDouble();
        kept.pace2 = kept.pace1 * (1.25 + 0.25 * random.nextDouble());
        kept.phase1 = random.nextDouble();
        kept.phase2 = random.nextDouble();
        kept.joltPhase = 6.283 * random.nextDouble();
        return kept;
    }

    /**
     * Lump {@code i} as it stands at {@code now}: swayed, more toward the tip; narrowed at the gash by {@code hits} of
     * {@link NestDrag#THROUGH}, jolted there and shuddering for a while {@code since} the last stroke. {x, y, z, size, yaw,
     * tilt, spin}.
     */
    private static double[] pose(Kept kept, int i, double now, int hits, double since) {
        double[] l = kept.lumps.get(i);
        double u = l[8] / Math.max(1e-6, kept.length), reach = TentacleRules.SWAY * Math.pow(u, 1.5);
        double a = 0.7 * reach * Math.sin(2 * Math.PI * (now / kept.pace1 + kept.phase1) - 1.3 * u);
        double b = 0.7 * reach * Math.sin(2 * Math.PI * (now / kept.pace2 + kept.phase2) - 1.1 * u);
        double gash = gash(kept, l[8]);
        double jolt = Math.max(0, 1 - since / JOLT_TICKS) * (JOLT * gash + SHUDDER * Math.pow(u, 1.2))
                * Math.sin(now * 2.1 + kept.joltPhase);
        double x = l[0] + kept.way.x * a + kept.across.x * (b + jolt);
        double y = l[1] + kept.way.y * a + kept.across.y * (b + jolt) + 0.5 * Math.abs(jolt);
        double z = l[2] + kept.way.z * a + kept.across.z * (b + jolt);
        return new double[]{x, y, z, l[3] * (1 - NARROW * gash * hits / NestDrag.THROUGH), l[4], l[5], l[6]};
    }

    /** How much of the gash lies on the lump {@code at} blocks along: 1 at the cut, nothing far from it. */
    private static double gash(Kept kept, double at) {
        double d = (at - kept.cut) / GASH;
        return Math.exp(-d * d);
    }

    /** Lump {@code i}'s flesh: dark here and there as the grip's, dark at the gash once it is deep. */
    private static BlockState pick(Kept kept, int i, int hits) {
        double[] l = kept.lumps.get(i);
        return l[7] < 0.15 || gash(kept, l[8]) * hits > NestDrag.THROUGH * 0.3 ? dark : l[7] < 0.45 ? dim : flesh;
    }

    /**
     * One real block of {@code state} in a free pose, {@code size} across, at {@code l} (from the camera: {@code cam}),
     * turned first by {@code turn} (null: not), dried {@code dry} of the way to a dead colour: the faces shaded as
     * {@link EventLooks}'s lumps are, in the place's light, never under the parts' floor.
     */
    private static int lump(VertexConsumer out, float[] shade, ClientLevel level, BlockPos.MutableBlockPos cell, double[] l,
                            double size, BlockState state, Vec3 cam, Quaternionf turn, float dry) {
        if (size < 0.02) {
            return 0;
        }
        int packed = LevelRenderer.getLightColor(level, cell.set(l[0], l[1] + 0.05, l[2]));
        int light = LightTexture.pack(Math.max(LightTexture.block(packed), PartsRenderer.LIGHT_FLOOR), LightTexture.sky(packed));
        POSE.pushPose();
        POSE.translate(l[0] - cam.x, l[1] - cam.y, l[2] - cam.z);
        if (turn != null) {
            POSE.mulPose(turn);
        }
        POSE.mulPose(Axis.YP.rotation((float) l[4]));
        POSE.mulPose(Axis.XP.rotation((float) l[5]));
        POSE.mulPose(Axis.YP.rotation((float) l[6]));
        POSE.scale((float) size, (float) size, (float) size);
        POSE.translate(-0.5, -0.5, -0.5);
        List<List<BakedQuad>> faces = FACES.computeIfAbsent(state, s -> {
            BakedModel model = Minecraft.getInstance().getBlockRenderer().getBlockModel(s);
            List<List<BakedQuad>> bySide = new ArrayList<>();
            for (int f = 0; f <= 6; f++) {
                RANDOM.setSeed(42);
                bySide.add(List.copyOf(model.getQuads(s, f < 6 ? Direction.from3DDataValue(f) : null, RANDOM, ModelData.EMPTY,
                        null)));
            }
            return bySide;
        });
        PoseStack.Pose last = POSE.last();
        int quads = 0;
        float r = 1 - (1 - DEAD[0]) * dry, g = 1 - (1 - DEAD[1]) * dry, b = 1 - (1 - DEAD[2]) * dry;
        for (int f = 0; f <= 6; f++) {
            float tone = f == 6 ? 1 : 0.55f + 0.45f * shade[f];
            for (BakedQuad quad : faces.get(f)) {
                out.putBulkData(last, quad, tone * r, tone * g, tone * b, 1, light, OverlayTexture.NO_OVERLAY);
                quads++;
            }
        }
        POSE.popPose();
        return quads;
    }

    private static double smooth(double x) {
        double t = Math.max(0, Math.min(1, x));
        return t * t * (3 - 2 * t);
    }

    // ---- the piece cut off: limp ----

    /**
     * The piece of a tentacle past its cut, gone limp under its weight as a rope of its lumps, each keeping its cube shape
     * and turned as the rope turns: as the vine's grab's pieces ({@code NestHold}'s Rope, trimmed to a piece held by
     * nothing): pushed on along the way, it topples, falls and settles on the floor (kept out of the blocks), dries there
     * and dies away from the cut. Made from the lumps as they stood at the tick of the cut and stepped a tick at a time
     * from there, the same on every client.
     */
    private static final class Piece {
        final int at, n;
        final double[] x, y, z, px, py, pz, ox, oy, oz, size, order, rest;
        final float[] yaw, tilt, spin;
        final BlockState[] state;
        /** Each lump's way along the rope when cut: its cube turns as the rope turns from it. */
        final Vector3f[] along;
        final double dryAt;
        long tick;

        Piece(Kept kept, int at, int hits) {
            this.at = at;
            n = kept.lumps.size() - kept.past;
            x = new double[n];
            y = new double[n];
            z = new double[n];
            px = new double[n];
            py = new double[n];
            pz = new double[n];
            size = new double[n];
            order = new double[n];
            yaw = new float[n];
            tilt = new float[n];
            spin = new float[n];
            state = new BlockState[n];
            double far = Math.max(1e-6, kept.length - kept.cut);
            for (int i = 0; i < n; i++) {
                int k = kept.past + i;
                double[] l = pose(kept, k, at, hits, 0); // as it stood at the stroke that cut it, jolting
                x[i] = l[0];
                y[i] = l[1];
                z[i] = l[2];
                size[i] = l[3];
                yaw[i] = (float) l[4];
                tilt[i] = (float) l[5];
                spin[i] = (float) l[6];
                state[i] = pick(kept, k, hits);
                order[i] = Math.max(0, kept.lumps.get(k)[8] - kept.cut) / far;
                double push = PUSH * order[i]; // the far end most: it topples away from the cut
                px[i] = x[i] - kept.way.x * push;
                py[i] = y[i];
                pz[i] = z[i] - kept.way.z * push;
            }
            ox = x.clone();
            oy = y.clone();
            oz = z.clone();
            rest = new double[Math.max(0, n - 1)];
            for (int i = 0; i + 1 < n; i++) {
                rest[i] = Math.sqrt(sq(x[i + 1] - x[i]) + sq(y[i + 1] - y[i]) + sq(z[i + 1] - z[i]));
            }
            along = new Vector3f[n];
            for (int i = 0; i < n; i++) {
                along[i] = way(i, x, y, z);
            }
            tick = at;
            dryAt = at + SETTLE;
        }

        /** The way along the rope at lump {@code i} of the lumps at {@code ax, ay, az}: from the one before to the one after. */
        Vector3f way(int i, double[] ax, double[] ay, double[] az) {
            int a = Math.max(0, i - 1), b = Math.min(n - 1, i + 1);
            Vector3f v = new Vector3f((float) (ax[b] - ax[a]), (float) (ay[b] - ay[a]), (float) (az[b] - az[a]));
            return v.lengthSquared() < 1e-10F ? new Vector3f(0, 1, 0) : v.normalize();
        }

        /** One tick: each lump on as it went, falling; held to its neighbours as far apart as they were; out of the blocks. */
        void step(ClientLevel level, BlockPos.MutableBlockPos cell) {
            for (int i = 0; i < n; i++) {
                ox[i] = x[i];
                oy[i] = y[i];
                oz[i] = z[i];
                double vx = (x[i] - px[i]) * KEEP, vy = (y[i] - py[i]) * KEEP, vz = (z[i] - pz[i]) * KEEP;
                px[i] = x[i];
                py[i] = y[i];
                pz[i] = z[i];
                x[i] += vx;
                y[i] += vy - WEIGHT;
                z[i] += vz;
            }
            for (int pass = 0; pass < PASSES; pass++) {
                for (int i = 0; i + 1 < n; i++) {
                    double dx = x[i + 1] - x[i], dy = y[i + 1] - y[i], dz = z[i + 1] - z[i];
                    double d = Math.sqrt(dx * dx + dy * dy + dz * dz);
                    if (d < 1e-6) {
                        continue;
                    }
                    double off = (d - rest[i]) / d * 0.5;
                    x[i] += dx * off;
                    y[i] += dy * off;
                    z[i] += dz * off;
                    x[i + 1] -= dx * off;
                    y[i + 1] -= dy * off;
                    z[i + 1] -= dz * off;
                }
            }
            for (int i = 0; i < n; i++) {
                collide(level, i, cell);
            }
        }

        /** Lump {@code i} out of what it came into: off a wall either way; onto a floor, rubbed along it. */
        void collide(ClientLevel level, int i, BlockPos.MutableBlockPos cell) {
            double h = size[i] * HALF;
            for (int side = 0; side < 4; side++) {
                double ex = x[i] + (side == 0 ? h : side == 1 ? -h : 0), ez = z[i] + (side == 2 ? h : side == 3 ? -h : 0);
                if (level.getBlockState(cell.set(Mth.floor(ex), Mth.floor(y[i]), Mth.floor(ez))).getCollisionShape(level, cell).isEmpty()) {
                    continue;
                }
                if (side < 2) {
                    x[i] = px[i] = side == 0 ? cell.getX() - h : cell.getX() + 1 + h;
                } else {
                    z[i] = pz[i] = side == 2 ? cell.getZ() - h : cell.getZ() + 1 + h;
                }
            }
            cell.set(Mth.floor(x[i]), Mth.floor(y[i] - h), Mth.floor(z[i]));
            VoxelShape shape = level.getBlockState(cell).getCollisionShape(level, cell);
            if (!shape.isEmpty() && y[i] - h < cell.getY() + shape.max(Direction.Axis.Y)) {
                y[i] = py[i] = cell.getY() + shape.max(Direction.Axis.Y) + h;
                px[i] += (x[i] - px[i]) * RUB;
                pz[i] += (z[i] - pz[i]) * RUB;
            }
        }

        /** Stepped up to {@code now} and drawn between its last two ticks, dried and dying as far as it is then. */
        int draw(VertexConsumer out, float[] shade, ClientLevel level, BlockPos.MutableBlockPos cell, Vec3 cam, double now) {
            for (int steps = 0; tick < (long) Math.floor(now) && steps < 400; steps++) {
                tick++;
                step(level, cell);
            }
            double f = Mth.clamp(now - tick, 0, 1), dry = smooth((now - dryAt) / DRY), dies = dryAt + DRY;
            double[] ax = new double[n], ay = new double[n], az = new double[n];
            for (int i = 0; i < n; i++) {
                ax[i] = Mth.lerp(f, ox[i], x[i]);
                ay[i] = Mth.lerp(f, oy[i], y[i]);
                az[i] = Mth.lerp(f, oz[i], z[i]);
            }
            int quads = 0;
            for (int i = 0; i < n; i++) {
                double grown = 1 - smooth((now - dies - DIE_SPREAD * order[i]) / DIE_OVER);
                quads += lump(out, shade, level, cell, new double[]{ax[i], ay[i], az[i], 0, yaw[i], tilt[i], spin[i]},
                        size[i] * grown * (1 - SHRINK * dry), state[i], cam,
                        new Quaternionf().rotationTo(along[i], way(i, ax, ay, az)), (float) dry);
            }
            return quads;
        }

        boolean gone(double now) {
            return now > at + GONE;
        }
    }

    private static double sq(double x) {
        return x * x;
    }
}
