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
 * here). A finger broken away ends one of two ways (the client's switch {@code effects.gripEnding}, to compare): it
 * recoils (convulses, lets go of the heart, whips back off it and is dragged slowly down into its root, the floor
 * round the root tearing up and settling over a raw wound that oozes oil) or it withers (its light dies, it dries from
 * the tip down, cracks along its length and falls apart in pieces that sink into the oil floor); the heart sags toward
 * the gap ({@link #sag}). A small one mending a point latches onto the finger there: strands of it reach into the crack
 * and the crack's texels at that point go out one by one, from the bottom. Render thread.
 */
public final class LairGrip {
    /** Lumps a finger has besides three for each of its points; their size at its foot and at its tip (blocks). */
    private static final int LUMPS = 5;
    /** A finger broken away recoils for this many ticks (its wound in the floor stays), or withers for this many. */
    private static final double RECOIL = 70, WITHER = 130;
    /** Withering, its pieces drop from this many ticks after it broke away (the tip's first, each next one this much later). */
    private static final double FALL = 62, NEXT_PIECE = 4;
    /** How fast a withered piece falls (blocks a tick, gained each tick) and sinks into the floor once down (blocks a tick). */
    private static final double GRAVITY = 0.045, SINK = 0.02;
    /** What a withered finger dries to: dead coral, as living coral dries. */
    private static final BlockState DRIED = net.minecraft.world.level.block.Blocks.DEAD_BRAIN_CORAL_BLOCK.defaultBlockState();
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
                held.goneAt[f] = now; // broken away: it ends
            }
            if (!held.seen[f]) {
                continue;
            }
            double gone = now - held.goneAt[f]; // NaN while it stands
            boolean wither = tremor.config.TremorConfig.CLIENT.gripEnding.get() == tremor.config.TremorConfig.GripEnding.WITHER;
            if (gone >= 0 && !wither) {
                wound(out, pose, blocks, level, known, finger, gone, now, cam, cell);
            }
            if (gone >= (wither ? WITHER : RECOIL)) {
                continue;
            }
            finger(out, pose, blocks, level, known, finger, world, looks, gone, wither, now, cam, cell, menders);
        }
    }

    /**
     * One finger: its lumps along its curve, its roots, and its crack; broken away {@code gone} ticks ago (NaN: it
     * stands), recoiling or withering ({@code wither}).
     */
    private static void finger(VertexConsumer out, PoseStack pose, BlockRenderDispatcher blocks, ClientLevel level,
                               WorldLairClient.Known known, Grip.Finger finger, int[] heart, int[] looks, double gone,
                               boolean wither, double now, Vec3 cam, BlockPos.MutableBlockPos cell,
                               List<MiniTremor> menders) {
        int n = finger.points().size(), lumps = LUMPS + 3 * n;
        Random random = new Random(known.seed * 31 + finger.corner());
        BlockState flesh = TremorBlocks.LAIR_GRIP.get().defaultBlockState();
        boolean whole = Double.isNaN(gone);
        double beat = whole ? thump(known.sinceBeat(now)) : 0, dim = whole || !wither ? 0 : smooth(gone / 16);
        double[] foot = finger.at(0, heart);
        for (int k = 0; k < lumps; k++) {
            double t = k / (double) (lumps - 1);
            double size = Grip.thickness(t) * (0.88 + 0.24 * random.nextDouble()) * (1 + 0.05 * beat);
            int point = Math.min(n - 1, (int) ((1 - t) * n));
            if (looks[point] == Grip.BURST && Math.abs(t - finger.pointT(point)) < 0.5 / n) {
                size *= 0.82; // split open
            }
            float yaw = random.nextFloat() * 6.283f, tilt = (random.nextFloat() - 0.5f) * 0.7f;
            if (wither && !whole) {
                withered(out, pose, blocks, level, finger, heart, foot, k, lumps, size, yaw, tilt, gone, dim, cam, cell);
                continue;
            }
            double[] p = whole ? finger.at(t, heart) : recoil(finger, heart, foot, t, gone);
            if (p[1] + size / 2 > foot[1]) { // under the floor it is gone
                lump(out, pose, blocks, flesh, p, size, size, yaw, tilt, light(level, p, cell), cam);
            }
        }
        for (int[] r : finger.roots()) {
            for (int j = 0; j < 2; j++) {
                double[] p = {known.x + r[0] + 0.3 + 0.4 * random.nextDouble(), known.y + r[1] + 0.12,
                        known.z + r[2] + 0.3 + 0.4 * random.nextDouble()};
                double size = 0.55 + 0.2 * random.nextDouble();
                float yaw = random.nextFloat() * 6.283f;
                double dry = 0;
                if (!whole) {
                    // Dragged under with the rest of it; or, withered, dried last and sunk into the floor.
                    p[1] -= wither ? 0.6 * smooth((gone - FALL - 24) / 40) : 0.7 * smooth((gone - 14) / 40);
                    dry = wither ? smooth((gone - 56) / 6) : 0;
                }
                int light = dimmed(light(level, p, cell), dim);
                double own = 1 - 0.12 * dry, skin = 0.82 + 0.3 * dry;
                lump(out, pose, blocks, flesh, p, size * own, size * 0.4 * own, yaw, 0, light, cam);
                if (dry > 0) {
                    lump(out, pose, blocks, DRIED, p, size * skin, size * 0.4 * skin, yaw + 0.3f, 0, light, cam);
                }
            }
        }
        if (whole) {
            crack(out, pose, blocks, level, known, finger, heart, looks, now, cam, cell, menders);
        } else if (wither) {
            cracks(out, pose, blocks, level, finger, heart, foot, lumps, gone, dim, cam, cell);
        }
    }

    /**
     * Where the lump at {@code t} of a finger torn away is {@code a} ticks after: it convulses, its clasp opens off the
     * heart, it whips back out about its foot (the base first, the tip after it, overshooting and settling), then it
     * is dragged slowly down into the floor it grew from as if reeled into its root, its lumps sliding down its length
     * and under.
     */
    private static double[] recoil(Grip.Finger finger, int[] heart, double[] foot, double t, double a) {
        double u = t - 1.25 * smooth((a - 18) / (RECOIL - 22));
        if (u < 0) {
            return new double[]{foot[0], foot[1] + u * 2.5, foot[2]}; // down into the floor at its root
        }
        double[] p = finger.at(u, heart);
        int[] o = finger.out();
        double ox = o[0] / Math.sqrt(2), oz = o[1] / Math.sqrt(2);
        double shudder = 0.09 * smooth(a / 3) * (1 - smooth((a - 10) / 8));
        double s1 = Math.sin(a * 2.7 + u * 11), s2 = Math.sin(a * 3.3 + u * 7 + 1.3);
        p[0] += ox * shudder * s1;
        p[2] += oz * shudder * s1;
        p[1] += 0.6 * shudder * s2;
        double open = smooth((a - 6) / 8) * Math.max(0, u - 0.5) / 0.5; // its clasp opens off the heart
        p[0] += ox * 0.5 * open;
        p[2] += oz * 0.5 * open;
        p[1] += 0.3 * open;
        double whip = 1.1 * smooth((a - 12 - 3 * u) / 4) + 0.25 * Math.sin(Math.PI * smooth((a - 15 - 3 * u) / 8));
        double along = (p[0] - foot[0]) * ox + (p[2] - foot[2]) * oz, up = p[1] - foot[1];
        double c = Math.cos(whip), s = Math.sin(whip), turned = along * c + up * s;
        p[0] += (turned - along) * ox;
        p[2] += (turned - along) * oz;
        p[1] = foot[1] + Math.max(0.1, up * c - along * s);
        return p;
    }

    /**
     * Where a finger tore back into the floor, {@code a} ticks after: the floor round its root torn up and settling
     * back (its own blocks' copies), then a raw wound in the floor where its foot was, the creature's oil welling out
     * of it over the floor; the wound stays.
     */
    private static void wound(VertexConsumer out, PoseStack pose, BlockRenderDispatcher blocks, ClientLevel level,
                              WorldLairClient.Known known, Grip.Finger finger, double a, double now, Vec3 cam,
                              BlockPos.MutableBlockPos cell) {
        int[] f = finger.points().get(finger.points().size() - 1);
        List<int[]> torn = new java.util.ArrayList<>(finger.roots());
        torn.add(0, f);
        Random random = new Random(known.seed * 41 + finger.corner());
        for (int i = 0; i < torn.size(); i++) {
            int[] c = torn.get(i);
            float tilt = (random.nextBoolean() ? 1 : -1) * (0.7f + 0.4f * random.nextFloat());
            float yaw = random.nextInt(4) * (float) (Math.PI / 2);
            double rise = 0.3 * smooth((a - 13 - 1.5 * i) / 4) * (1 - smooth((a - 19 - 1.5 * i) / 22));
            BlockPos under = new BlockPos(known.x + c[0], known.y + c[1] - 1, known.z + c[2]);
            BlockState floor = level.getBlockState(under);
            if (rise > 0.004 && floor.isSolidRender(level, under)) {
                double[] p = {under.getX() + 0.5, under.getY() + 0.5 + rise, under.getZ() + 0.5};
                lump(out, pose, blocks, floor, p, 1, 1, yaw, tilt * (float) rise, LevelRenderer.getLightColor(level, under.above()), cam);
            }
        }
        double open = smooth((a - 22) / 40);
        if (open <= 0) {
            return;
        }
        double[] mid = {known.x + f[0] + 0.5, known.y + f[1], known.z + f[2] + 0.5};
        int light = light(level, new double[]{mid[0], mid[1] + 0.3, mid[2]}, cell);
        BlockState raw = TremorBlocks.LAIR_GRIP.get().defaultBlockState();
        BlockState fresh = raw.setValue(LairGripBlock.CRACK, Grip.LIT), oil = TremorBlocks.OIL_MASS.get().defaultBlockState();
        for (int i = 0; i < 6; i++) { // its oil welling out over the floor, slowly swelling and ebbing
            double ang = random.nextDouble() * 6.283, r = (0.25 + 0.5 * random.nextDouble()) * open;
            double ooze = 1 + 0.1 * Math.sin(now * 0.09 + i * 1.7);
            double[] q = {mid[0] + Math.cos(ang) * r, mid[1] + 0.004 + 0.003 * i, mid[2] + Math.sin(ang) * r};
            double size = (0.24 + 0.24 * random.nextDouble()) * open * ooze;
            lump(out, pose, blocks, oil, q, size, 0.04, (float) ang, 0, light, cam);
        }
        for (int i = 0; i < 4; i++) { // the raw flesh in the hole where its foot was, torn
            double ang = random.nextDouble() * 6.283, r = 0.06 + 0.14 * random.nextDouble();
            double[] q = {mid[0] + Math.cos(ang) * r, mid[1] + 0.03 + 0.012 * i, mid[2] + Math.sin(ang) * r};
            double size = (0.22 + 0.12 * random.nextDouble()) * open;
            lump(out, pose, blocks, i < 3 ? raw : fresh, q, size, 0.08 + 0.06 * open, (float) ang, (float) (0.3 * ang % 0.4),
                    light, cam);
        }
        // Out of its middle the oil wells up again and again, swelling into a bead and spreading flat.
        double well = (now * 0.03 + known.seed % 7) % 1;
        double bead = 0.12 * open * Math.sin(Math.PI * well);
        lump(out, pose, blocks, oil, new double[]{mid[0], mid[1] + 0.02 + bead * 0.4, mid[2]},
                (0.16 + 0.2 * Math.sin(Math.PI * well)) * open, 0.02 + bead, 0.6f, 0, light, cam);
    }

    /**
     * A lump of a finger withering where it stood, {@code a} ticks after it broke away: its light dies ({@code dim});
     * it dries from the tip toward its foot, a dead skin growing over it a corner at a time; in pieces of three lumps,
     * the tip's first, it comes apart, drops to the floor tumbling a little and sinks into it.
     */
    private static void withered(VertexConsumer out, PoseStack pose, BlockRenderDispatcher blocks, ClientLevel level,
                                 Grip.Finger finger, int[] heart, double[] foot, int k, int lumps, double size,
                                 float yaw, float tilt, double a, double dim, Vec3 cam, BlockPos.MutableBlockPos cell) {
        double t = k / (double) (lumps - 1);
        double[] p = finger.at(t, heart);
        int piece = (lumps - 1 - k) / 3;
        double fall = a - FALL - NEXT_PIECE * piece;
        if (fall > 0) {
            int top = lumps - 1 - 3 * piece;
            double[] c = finger.at(Math.max(0, top - 1) / (double) (lumps - 1), heart);
            double land = Math.sqrt(2 * Math.max(0, c[1] - foot[1] - 0.25) / GRAVITY), in = Math.min(fall, land);
            double turn = Math.min(1.1, 0.09 * in) * ((piece & 1) == 0 ? 1 : -1), drift = 0.15 * in / Math.max(1, land);
            int[] o = finger.out();
            double ox = o[0] / Math.sqrt(2), oz = o[1] / Math.sqrt(2);
            double along = (p[0] - c[0]) * ox + (p[2] - c[2]) * oz, up = p[1] - c[1];
            double cs = Math.cos(turn), sn = Math.sin(turn), turned = along * cs + up * sn;
            p[0] += (turned - along + drift) * ox;
            p[2] += (turned - along + drift) * oz;
            p[1] = c[1] - 0.5 * GRAVITY * in * in + up * cs - along * sn - Math.max(0, fall - land) * SINK;
        }
        if (p[1] + size / 2 < foot[1]) {
            return; // swallowed by the floor
        }
        int light = dimmed(light(level, p, cell), dim);
        double dry = smooth((a - 10 - 46 * (1 - t)) / 6);
        double own = size * (1 - 0.12 * dry);
        lump(out, pose, blocks, TremorBlocks.LAIR_GRIP.get().defaultBlockState(), p, own, own, yaw, tilt, light, cam);
        if (dry > 0) {
            double skin = size * (0.82 + 0.3 * dry); // turned a little from it: its corners come through first
            lump(out, pose, blocks, DRIED, p, skin, skin, yaw + 0.3f, tilt, light, cam);
        }
    }

    /**
     * A withering finger's cracks: once dry, dark cracks open round it where its pieces will part, the tip's first;
     * a piece dropping away takes its crack with it; where a piece sinks, the oil of the floor wells round it and closes.
     */
    private static void cracks(VertexConsumer out, PoseStack pose, BlockRenderDispatcher blocks, ClientLevel level,
                               Grip.Finger finger, int[] heart, double[] foot, int lumps, double a, double dim, Vec3 cam,
                               BlockPos.MutableBlockPos cell) {
        BlockState dark = TremorBlocks.LAIR_GRIP.get().defaultBlockState().setValue(LairGripBlock.CRACK, Grip.BURST);
        BlockState oil = TremorBlocks.OIL_MASS.get().defaultBlockState();
        int[] o = finger.out();
        double ox = o[0] / Math.sqrt(2), oz = o[1] / Math.sqrt(2), px = -oz, pz = ox;
        int pieces = (lumps + 2) / 3;
        for (int j = 0; j < pieces; j++) {
            int top = lumps - 1 - 3 * j, low = top - 2;
            double fall = a - FALL - NEXT_PIECE * j;
            if (low > 0) {
                double tj = (low - 0.5) / (lumps - 1);
                double open = smooth((a - 48 - 2 * j) / 8) * (1 - smooth(fall / 3));
                if (open > 0) {
                    double[] q = finger.at(tj, heart);
                    double r = Grip.thickness(tj) * 0.42;
                    int light = dimmed(light(level, q, cell), dim);
                    for (int i = 0; i < 4; i++) {
                        double ang = i * Math.PI / 2 + 0.4 * j;
                        double[] e = {q[0] + (ox * Math.cos(ang) + px * Math.sin(ang)) * r, q[1] + 0.03 * (i - 1.5),
                                q[2] + (oz * Math.cos(ang) + pz * Math.sin(ang)) * r};
                        lump(out, pose, blocks, dark, e, TEXEL * 1.5 * open, TEXEL * 0.9 * open, (float) ang, 0, light, cam);
                    }
                }
            }
            if (fall > 0) {
                double[] c = finger.at(Math.max(0, top - 1) / (double) (lumps - 1), heart);
                double land = Math.sqrt(2 * Math.max(0, c[1] - foot[1] - 0.25) / GRAVITY);
                double sunk = Math.max(0, fall - land) * SINK, well = Math.sin(Math.PI * Math.min(1, sunk / 0.9));
                if (sunk > 0 && well > 0.02) {
                    double[] m = {c[0] + ox * 0.15, foot[1], c[2] + oz * 0.15};
                    int light = light(level, new double[]{m[0], m[1] + 0.3, m[2]}, cell);
                    for (int i = 0; i < 3; i++) {
                        double ang = i * 2.1 + j;
                        double[] q = {m[0] + Math.cos(ang) * 0.22, m[1] + 0.004 + 0.003 * i, m[2] + Math.sin(ang) * 0.22};
                        lump(out, pose, blocks, oil, q, 0.42 * well, 0.04, (float) ang, 0, light, cam);
                    }
                }
            }
        }
    }

    /** A packed light {@code light} dimmed by {@code by} (0 to 1: all but a little of it gone at 1). */
    private static int dimmed(int light, double by) {
        if (by <= 0) {
            return light;
        }
        double keep = 1 - 0.85 * by;
        return LightTexture.pack((int) Math.round(LightTexture.block(light) * keep),
                (int) Math.round(LightTexture.sky(light) * keep));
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
