package tremor.client.lair;

import java.util.List;
import java.util.Random;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import tremor.block.LairGripBlock;
import tremor.block.TremorBlocks;
import tremor.core.lair.Grip;
import tremor.core.lair.RaidRules;
import tremor.lair.MiniTremor;

/**
 * The grip that clasps a lair's heart ({@link Grip}), drawn by this client as the heart is ({@link LairVeins}): each
 * finger a chain of the creature's flesh in lumps, thick at its foot on the floor (its roots crawling out over it), up
 * its corner of the socket and over onto the heart's shoulder, holding it. On a finger whose crack is open the crack
 * runs down it point to point in small lit texels, the heart's light flowing down through it on each beat; the point to
 * strike is a wide bright gash beating with the heart, the ones still to come dim knots along the crack, the burst ones
 * split open dark. Its points are the grip's blocks (invisible: what is struck; their states are the looks drawn
 * here). A finger broken away lets go: its tip lifts off the heart and it withers down into the floor; the heart sags
 * toward the gap ({@link #sag}). A small one mending a point latches onto the finger there: strands of it reach into
 * the crack and the crack's texels at that point go out one by one, from the bottom. Render thread.
 */
public final class LairGrip {
    /** Lumps a finger has besides three for each of its points; their size at its foot and at its tip (blocks). */
    private static final int LUMPS = 5;
    /** A finger broken away lets go over this many ticks: its tip lifts off over the first share, then it sinks. */
    private static final double LET_GO = 34, LIFT = 0.3;
    /** Crack texels a point has, their size, and how far either side of the crack's line they wander (blocks). */
    private static final int TEXELS = 7;
    private static final double TEXEL = 0.11, ZIG = 0.07;
    /** The heart sags this far toward each gap (blocks), and this far down for each, over this long (ticks). */
    private static final double SAG = 0.09, SAG_DOWN = 0.035, SAG_TICKS = 20;

    private LairGrip() {
    }

    /** What this client keeps of a lair's grip: its fingers, whether each was seen standing, when each let go. */
    static final class Held {
        final List<Grip.Finger> fingers;
        final boolean[] seen;
        final double[] goneAt;

        Held(List<Grip.Finger> fingers) {
            this.fingers = fingers;
            seen = new boolean[fingers.size()];
            goneAt = new double[fingers.size()];
            java.util.Arrays.fill(goneAt, Double.NaN);
        }
    }

    /** The heart's sag toward the gaps its fingers left {dx, dy, dz} (blocks) at {@code now}. */
    static double[] sag(WorldLairClient.Known known, double now) {
        Held held = known.grip;
        double[] sag = new double[3];
        if (held == null) {
            return sag;
        }
        for (int f = 0; f < held.fingers.size(); f++) {
            if (!Double.isNaN(held.goneAt[f])) {
                double s = smooth((now - held.goneAt[f]) / SAG_TICKS);
                int[] out = held.fingers.get(f).out();
                sag[0] += out[0] * SAG * s / Math.sqrt(2);
                sag[2] += out[1] * SAG * s / Math.sqrt(2);
                sag[1] -= SAG_DOWN * s;
            }
        }
        return sag;
    }

    /** The grip of {@code known} drawn into {@code out} under the frame's matrix {@code m} (as the heart is). */
    static void draw(VertexConsumer out, Matrix4f m, ClientLevel level, WorldLairClient.Known known, double now, Vec3 cam) {
        int[] heart = known.shape().heartAt;
        BlockPos at = new BlockPos(known.x + heart[0], known.y + heart[1], known.z + heart[2]);
        if (!level.isLoaded(at) || cam.distanceToSqr(at.getX(), at.getY(), at.getZ()) > 48 * 48) {
            return;
        }
        if (known.grip == null) {
            known.grip = new Held(Grip.fingers(known.shape(), known.seed));
        }
        Held held = known.grip;
        int[] world = {known.x + heart[0], known.y + heart[1], known.z + heart[2]};
        List<MiniTremor> menders = level.getEntitiesOfClass(MiniTremor.class, new AABB(at).inflate(4),
                mini -> mini.state() == MiniTremor.MEND);
        BlockRenderDispatcher blocks = Minecraft.getInstance().getBlockRenderer();
        PoseStack pose = new PoseStack();
        pose.mulPose(m);
        BlockPos.MutableBlockPos cell = new BlockPos.MutableBlockPos();
        for (int f = 0; f < held.fingers.size(); f++) {
            Grip.Finger finger = held.fingers.get(f);
            int n = finger.points().size();
            int[] looks = new int[n];
            boolean standing = false;
            for (int i = 0; i < n; i++) {
                int[] p = finger.points().get(i);
                BlockState state = level.getBlockState(cell.set(known.x + p[0], known.y + p[1], known.z + p[2]));
                standing |= state.is(TremorBlocks.LAIR_GRIP.get());
                looks[i] = state.is(TremorBlocks.LAIR_GRIP.get()) ? state.getValue(LairGripBlock.CRACK) : Grip.BURST;
            }
            if (standing) {
                held.seen[f] = true;
                held.goneAt[f] = Double.NaN;
            } else if (held.seen[f] && Double.isNaN(held.goneAt[f])) {
                held.goneAt[f] = now; // broken away: it lets go
            }
            double go = Double.isNaN(held.goneAt[f]) ? 0 : (now - held.goneAt[f]) / LET_GO;
            if (!held.seen[f] || go >= 1) {
                continue;
            }
            finger(out, pose, blocks, level, known, finger, world, looks, go, now, cam, cell, menders);
        }
    }

    /** One finger: its lumps along its curve, its roots, and its crack. */
    private static void finger(VertexConsumer out, PoseStack pose, BlockRenderDispatcher blocks, ClientLevel level,
                               WorldLairClient.Known known, Grip.Finger finger, int[] heart, int[] looks, double go,
                               double now, Vec3 cam, BlockPos.MutableBlockPos cell, List<MiniTremor> menders) {
        int n = finger.points().size(), lumps = LUMPS + 3 * n;
        Random random = new Random(known.seed * 31 + finger.corner());
        BlockState flesh = TremorBlocks.LAIR_GRIP.get().defaultBlockState();
        double beat = thump(known.sinceBeat(now));
        double lift = smooth(go / LIFT), sink = smooth((go - LIFT) / (1 - LIFT));
        for (int k = 0; k < lumps; k++) {
            double t = k / (double) (lumps - 1);
            double[] p = place(finger, heart, t, lift, sink);
            double size = Grip.thickness(t) * (0.88 + 0.24 * random.nextDouble()) * (1 + 0.05 * beat)
                    * (1 - 0.25 * go);
            int point = Math.min(n - 1, (int) ((1 - t) * n));
            if (looks[point] == Grip.BURST && Math.abs(t - finger.pointT(point)) < 0.5 / n) {
                size *= 0.82; // split open
            }
            float yaw = random.nextFloat() * 6.283f, tilt = (random.nextFloat() - 0.5f) * 0.7f;
            lump(out, pose, blocks, flesh, p, size, size, yaw, tilt, light(level, p, cell), cam);
        }
        for (int[] r : finger.roots()) {
            for (int j = 0; j < 2; j++) {
                double[] p = {known.x + r[0] + 0.3 + 0.4 * random.nextDouble(), known.y + r[1] + 0.12 - 3.8 * sink,
                        known.z + r[2] + 0.3 + 0.4 * random.nextDouble()};
                double size = 0.55 + 0.2 * random.nextDouble();
                lump(out, pose, blocks, flesh, p, size, size * 0.4, random.nextFloat() * 6.283f, 0,
                        light(level, p, cell), cam);
            }
        }
        if (go > 0) {
            return; // let go: no crack any more
        }
        crack(out, pose, blocks, level, known, finger, heart, looks, now, cam, cell, menders);
    }

    /**
     * The crack down a finger, from its top to the lowest point it has reached: per point a jagged line of texels on
     * the finger's outer side, the heart's light flowing down it on each beat; the point to strike a wide bright gash
     * beating with the heart; the ones under it dim knots; the burst ones dark holes. A point a small one is mending
     * loses its texels one by one from the bottom, strands of the small one reaching in.
     */
    private static void crack(VertexConsumer out, PoseStack pose, BlockRenderDispatcher blocks, ClientLevel level,
                              WorldLairClient.Known known, Grip.Finger finger, int[] heart, int[] looks, double now,
                              Vec3 cam, BlockPos.MutableBlockPos cell, List<MiniTremor> menders) {
        int n = finger.points().size();
        // The grip's own looks, each nearly one colour: waiting (lit dimly from within), lit hot, burst (dark).
        BlockState grip = TremorBlocks.LAIR_GRIP.get().defaultBlockState();
        BlockState lit = grip.setValue(LairGripBlock.CRACK, Grip.LIT), dim = grip.setValue(LairGripBlock.CRACK, Grip.MARKED);
        BlockState dark = grip.setValue(LairGripBlock.CRACK, Grip.BURST);
        int[] o = finger.out();
        double ox = o[0] / Math.sqrt(2), oz = o[1] / Math.sqrt(2), px = -oz, pz = ox;
        Random random = new Random(known.seed * 17 + finger.corner());
        for (int i = 0; i < n; i++) {
            int look = looks[i];
            if (look == Grip.WHOLE) {
                continue;
            }
            double lo = (n - i - 1) / (double) n, hi = (n - i) / (double) n, mid = finger.pointT(i);
            double mended = 0;
            MiniTremor mender = null;
            double[] gash = finger.side(mid, heart, 0);
            for (MiniTremor mini : menders) {
                if (mini.distanceToSqr(gash[0], gash[1], gash[2]) < 1.4 * 1.4) {
                    mender = mini;
                    mended = Math.max(0, Math.min(1, (mini.stateAge() - RaidRules.LATCH_TICKS) / (double) RaidRules.MEND_TICKS));
                }
            }
            for (int c = 0; c < TEXELS; c++) {
                double t = lo + (c + 0.5) / TEXELS * (hi - lo);
                double zig = (random.nextDouble() * 2 - 1) * ZIG;
                double[] s = finger.side(t, heart, 0.01);
                double[] q = {s[0] + px * zig, s[1], s[2] + pz * zig};
                if (c < mended * TEXELS) {
                    // Closed by the small one, from the bottom up: its edges grown together over it, dark flesh.
                    lump(out, pose, blocks, TremorBlocks.LAIR_GRIP.get().defaultBlockState(), q, TEXEL * 1.5, TEXEL * 2.2,
                            (float) random.nextDouble() * 6.283f, 0, light(level, q, cell), cam);
                    continue;
                }
                // The heart's light comes down the crack on each beat: brightest just behind where it has come to.
                boolean flash = known.sinceBeat(now - (1 - t) * 6) < 3;
                BlockState texel = look == Grip.BURST ? dark : look == Grip.LIT || flash ? lit : dim;
                int light = look == Grip.BURST ? light(level, q, cell) : LightTexture.FULL_BRIGHT;
                double size = TEXEL * (look == Grip.LIT ? 1.25 : 1);
                lump(out, pose, blocks, texel, q, size, size * 1.6, (float) random.nextDouble() * 6.283f, 0, light, cam);
                if (mender != null) {
                    strand(out, pose, blocks, dim, mender, q, now, cam); // its strands reach into the crack
                }
            }
            gash(out, pose, blocks, level, known, finger, heart, look, gash, ox, oz, px, pz, 1 - mended, now, cam, cell, lit,
                    dim, dark);
        }
    }

    /** A point's own mark on the crack: the one to strike a wide gash, bright, beating; a waiting one a dim knot; a burst one a dark hole with raw flesh round it. */
    private static void gash(VertexConsumer out, PoseStack pose, BlockRenderDispatcher blocks, ClientLevel level,
                             WorldLairClient.Known known, Grip.Finger finger, int[] heart, int look, double[] at,
                             double ox, double oz, double px, double pz, double left, double now, Vec3 cam,
                             BlockPos.MutableBlockPos cell, BlockState lit, BlockState dim, BlockState dark) {
        if (left <= 0.02) {
            return;
        }
        double beat = thump(known.sinceBeat(now));
        if (look == Grip.LIT) {
            double core = (0.24 + 0.1 * beat) * left;
            lump(out, pose, blocks, lit, at, core, core * 1.4, 0.4f, 0, LightTexture.FULL_BRIGHT, cam);
            for (int r = 0; r < 6; r++) {
                double a = r * Math.PI / 3 + 0.3, w = (0.17 + 0.07 * beat) * left; // the gash's lips standing open
                double[] q = {at[0] + px * Math.cos(a) * w, at[1] + Math.sin(a) * w * 1.6, at[2] + pz * Math.cos(a) * w};
                lump(out, pose, blocks, lit, q, 0.12 * left, 0.15 * left, (float) a, 0, LightTexture.FULL_BRIGHT, cam);
            }
        } else if (look == Grip.MARKED) {
            double knot = 0.15 * left;
            lump(out, pose, blocks, dim, at, knot, knot * 1.3, 0.8f, 0, LightTexture.FULL_BRIGHT, cam);
        } else if (look == Grip.BURST) {
            int light = light(level, at, cell);
            for (int r = 0; r < 3; r++) {
                double[] q = {at[0] - ox * 0.04 + px * (r - 1) * 0.07, at[1] + (r - 1) * 0.05, at[2] - oz * 0.04 + pz * (r - 1) * 0.07};
                lump(out, pose, blocks, dark, q, 0.18, 0.24, r, 0, light, cam);
            }
            for (int r = 0; r < 4; r++) {
                double a = r * Math.PI / 2 + 0.7;
                double[] q = {at[0] + px * Math.cos(a) * 0.17, at[1] + Math.sin(a) * 0.22, at[2] + pz * Math.cos(a) * 0.17};
                lump(out, pose, blocks, dim, q, 0.09, 0.09, (float) a, 0, light, cam);
            }
        }
    }

    /** A strand of a small one reaching into the crack: a few small lumps of its flesh from its body to the crack. */
    private static void strand(VertexConsumer out, PoseStack pose, BlockRenderDispatcher blocks, BlockState flesh,
                               MiniTremor mender, double[] to, double now, Vec3 cam) {
        float pt = Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false);
        net.minecraft.world.phys.Vec3 from = mender.getPosition(pt).add(0, 0.3, 0);
        double grow = Math.max(0, Math.min(1, (mender.stateAge() + pt - RaidRules.LATCH_TICKS * 0.6) / 6.0));
        for (int s = 1; s <= 6; s++) {
            double f = s / 7.0 * grow;
            double[] q = {from.x + (to[0] - from.x) * f, from.y + (to[1] - from.y) * f + 0.04 * Math.sin(now * 0.7 + s),
                    from.z + (to[2] - from.z) * f};
            lump(out, pose, blocks, flesh, q, 0.1, 0.1, s, 0, LightTexture.FULL_BRIGHT, cam); // lit from the crack
        }
    }

    /** Where the finger's lump at {@code t} lies, lifting off the heart ({@code lift}) and sinking into the floor ({@code sink}) as it lets go. */
    private static double[] place(Grip.Finger finger, int[] heart, double t, double lift, double sink) {
        double[] p = finger.at(t, heart);
        if (lift > 0) {
            double off = lift * Math.max(0, t - 0.55) / 0.45;
            int[] o = finger.out();
            p[0] += o[0] * 0.5 * off;
            p[1] += 0.25 * off;
            p[2] += o[1] * 0.5 * off;
        }
        p[1] -= 3.8 * sink;
        return p;
    }

    /** One lump: a block's model scaled {@code size} across and {@code high} up, turned, its middle at {@code p}. */
    private static void lump(VertexConsumer out, PoseStack pose, BlockRenderDispatcher blocks, BlockState state,
                             double[] p, double size, double high, float yaw, float tilt, int light, Vec3 cam) {
        pose.pushPose();
        pose.translate(p[0] - cam.x, p[1] - cam.y, p[2] - cam.z);
        pose.mulPose(Axis.YP.rotation(yaw));
        pose.mulPose(Axis.XP.rotation(tilt));
        pose.scale((float) size, (float) high, (float) size);
        pose.translate(-0.5, -0.5, -0.5);
        LairVeins.cube(out, pose.last(), blocks.getBlockModel(state), state, light);
        pose.popPose();
    }

    private static int light(ClientLevel level, double[] p, BlockPos.MutableBlockPos cell) {
        return LevelRenderer.getLightColor(level, cell.set(p[0], p[1], p[2]));
    }

    /** How far a beat's swelling stands {@code ticks} after it (as the heart's). */
    private static double thump(double ticks) {
        return ticks < 0 ? 0 : ticks < 1.5 ? ticks / 1.5 : Math.exp(-(ticks - 1.5) / 2.6);
    }

    private static double smooth(double x) {
        double t = Math.max(0, Math.min(1, x));
        return t * t * (3 - 2 * t);
    }
}
