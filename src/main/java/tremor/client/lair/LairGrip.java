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
 * strike is a wide bright gash beating with the heart (how far strokes have cracked it laid on it as the game's own
 * cracking of a block being mined: {@link #drawCracking}), the ones still to come dim knots along the crack, the burst
 * ones split open dark. The grip has no blocks: how each finger and point looks is told with the heart
 * ({@link WorldLairClient.Known#gripState}), and {@link GripTouch} keeps the player off what is drawn here and strikes
 * its points. A finger broken away dies into the cave's own stone where it stands (the owner's choice: each one broken a
 * mark of the player's way, stone claws beside the living red ones): its light goes out, its lumps turn to stone one
 * after another from its foot up, each running through dying looks till it finds the stone, and its tip snaps off the
 * heart and drops; the claw stays, until in a spent lair it crumbles (struck with a pickaxe, or its floor dug away):
 * its lumps fall, into the hole if there is one, and break apart as stone does ({@link #crumbling}). Two spares behind
 * the client's switch {@code effects.gripEnding}: it recoils (convulses, lets go of the heart, whips back off it and is
 * dragged slowly down into its root, the floor round the root tearing up and settling over a raw wound that oozes oil)
 * or it withers (its light dies, it dries from the tip down, cracks along its length and falls apart in pieces that
 * sink into the oil floor). The heart sags toward the gap ({@link #sag}). A small one mending a point latches onto the
 * finger there: strands of it reach into the crack and the crack's texels at that point go out one by one, from the
 * bottom. Render thread.
 */
public final class LairGrip {
    /** Lumps a finger has besides three for each of its points; their size at its foot and at its tip (blocks). */
    static final int LUMPS = 5;
    /** A finger broken away recoils for this many ticks (its wound in the floor stays), or withers for this many. */
    private static final double RECOIL = 70, WITHER = 130;
    /** Withering, its pieces drop from this many ticks after it broke away (the tip's first, each next one this much later). */
    private static final double FALL = 62, NEXT_PIECE = 4;
    /** How fast a withered piece falls (blocks a tick, gained each tick) and sinks into the floor once down (blocks a tick). */
    private static final double GRAVITY = 0.045, SINK = 0.02;
    /**
     * Petrifying: its light goes out over DIM ticks; its lumps turn to stone one after another from its foot (from
     * STONE_FROM ticks on, the tip's STONE_SPREAD later), each running through dying looks for HUNT ticks; at SNAP its
     * tip (the lumps past TIP along it, the part on the heart) snaps off and drops.
     */
    private static final double DIM = 16, STONE_FROM = 6, STONE_SPREAD = 30, HUNT = 16, SNAP = 54;
    static final double TIP = 0.78;
    /** The looks a petrifying lump runs through on its way to stone (its own dark flesh among them). */
    private static final BlockState[] DYING = {
            TremorBlocks.LAIR_GRIP.get().defaultBlockState().setValue(LairGripBlock.CRACK, Grip.BURST),
            net.minecraft.world.level.block.Blocks.TUFF.defaultBlockState(),
            net.minecraft.world.level.block.Blocks.DEEPSLATE.defaultBlockState(),
            net.minecraft.world.level.block.Blocks.BLACKSTONE.defaultBlockState(),
            net.minecraft.world.level.block.Blocks.COBBLED_DEEPSLATE.defaultBlockState(),
            net.minecraft.world.level.block.Blocks.ANDESITE.defaultBlockState(),
            TremorBlocks.OILED_STONE.get().defaultBlockState(),
            net.minecraft.world.level.block.Blocks.STONE.defaultBlockState()};
    /** What a withered finger dries to: dead coral, as living coral dries. */
    private static final BlockState DRIED = net.minecraft.world.level.block.Blocks.DEAD_BRAIN_CORAL_BLOCK.defaultBlockState();
    /** Crack texels a point has, their size, and how far either side of the crack's line they wander (blocks). */
    private static final int TEXELS = 7;
    private static final double TEXEL = 0.11, ZIG = 0.07;
    /** The heart sags this far toward each gap (blocks), and this far down for each, over this long (ticks). */
    private static final double SAG = 0.09, SAG_DOWN = 0.035, SAG_TICKS = 20;

    /** The lumps of this frame's points to strike that show cracking: where each is (a unit cube's pose), and how far. */
    private record Cracked(PoseStack.Pose pose, int stage) {
    }

    private static final List<Cracked> CRACKED = new java.util.ArrayList<>();
    private static int shownCracking;

    private LairGrip() {
    }

    /**
     * The cracking of the points to strike drawn this frame, laid over their lumps in the game's own cracking textures,
     * dark: as cut-out texels of the blocks' atlas a hair off each face, not through the game's crumbling buffer, which a
     * shader pack does not draw at this stage (the owner, playing with Complementary, saw no cracking after a stroke).
     */
    static void drawCracking() {
        if (CRACKED.isEmpty()) {
            return;
        }
        net.minecraft.client.renderer.MultiBufferSource.BufferSource buffers =
                tremor.client.render.DeformationRenderer.buffers();
        VertexConsumer out = buffers.getBuffer(net.minecraft.client.renderer.RenderType.cutout());
        for (Cracked c : CRACKED) {
            ResonantSight.cracks(out, c.pose, c.stage, LightTexture.FULL_BRIGHT);
        }
        buffers.endBatch(net.minecraft.client.renderer.RenderType.cutout());
        CRACKED.clear();
    }

    /** What this client keeps of a lair's grip: its fingers, whether each was seen standing, when each let go. */
    static final class Held {
        final List<Grip.Finger> fingers;
        final boolean[] seen, snapped;
        /** When each broke away; how far each stone claw is fed back to flesh (0 to 1) and when that was worked out. */
        final double[] goneAt, revive, reviveAt;
        /** Each stone claw's stone (the floor it grew from, as first drawn); when it crumbled; its lumps falling. */
        final BlockState[] stone;
        final double[] crumbledAt;
        final double[][][] falling;

        Held(List<Grip.Finger> fingers) {
            this.fingers = fingers;
            seen = new boolean[fingers.size()];
            snapped = new boolean[fingers.size()];
            goneAt = new double[fingers.size()];
            revive = new double[fingers.size()];
            reviveAt = new double[fingers.size()];
            stone = new BlockState[fingers.size()];
            crumbledAt = new double[fingers.size()];
            falling = new double[fingers.size()][][];
            java.util.Arrays.fill(goneAt, Double.NaN);
            java.util.Arrays.fill(crumbledAt, Double.NaN);
        }
    }

    /**
     * What this client keeps of {@code known}'s grip, made the first time anything needs it: its fingers, however many,
     * from the lair's shape and seed (the one place the client works them out; the drawing and {@link GripTouch} go by it).
     */
    static Held grip(WorldLairClient.Known known) {
        if (known.grip == null) {
            known.grip = new Held(Grip.fingers(known.shape(), known.seed, known.more)); // its own, and those its failed raids grew
        }
        return known.grip;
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
        Held held = grip(known);
        int[] world = {known.x + heart[0], known.y + heart[1], known.z + heart[2]};
        List<MiniTremor> menders = level.getEntitiesOfClass(MiniTremor.class, new AABB(at).inflate(4),
                mini -> mini.state() == MiniTremor.MEND);
        BlockRenderDispatcher blocks = Minecraft.getInstance().getBlockRenderer();
        PoseStack pose = new PoseStack();
        pose.mulPoseMatrix(m);
        pose.last().normal().mul(new org.joml.Matrix3f(m)); // 1.21.1's mulPose turns the normals by m (a turn) too
        BlockPos.MutableBlockPos cell = new BlockPos.MutableBlockPos();
        for (int f = 0; f < held.fingers.size(); f++) {
            Grip.Finger finger = held.fingers.get(f);
            int n = finger.points().size();
            int[] looks = new int[n];
            boolean standing = !Grip.gone(known.gripState, f);
            for (int i = 0; i < n; i++) {
                looks[i] = standing ? Grip.look(known.gripState, f, i) : Grip.BURST;
            }
            int[] foot = finger.points().get(n - 1);
            if (!level.isLoaded(cell.set(known.x + foot[0], known.y + foot[1], known.z + foot[2]))) {
                continue;
            }
            if (standing) {
                held.seen[f] = true;
                held.goneAt[f] = Double.NaN;
            } else if (held.seen[f] && Double.isNaN(held.goneAt[f])) {
                held.goneAt[f] = now; // broken away: it ends
            }
            tremor.config.TremorConfig.GripEnding ending = tremor.config.TremorConfig.CLIENT.gripEnding.get();
            if (ending == tremor.config.TremorConfig.GripEnding.PETRIFY) {
                if (standing) {
                    held.snapped[f] = false;
                    held.revive[f] = 0;
                    held.crumbledAt[f] = Double.NaN;
                    held.falling[f] = null;
                    finger(out, pose, blocks, level, known, finger, world, looks, Double.NaN, false, now, cam, cell, menders);
                } else if (Grip.crumbled(known.gripState, f)) {
                    if (Double.isNaN(held.crumbledAt[f])) {
                        // Seen standing here as stone: it crumbles now; one gone before this client came is gone.
                        held.crumbledAt[f] = held.stone[f] != null ? now : Double.NEGATIVE_INFINITY;
                    }
                    crumbling(out, pose, blocks, level, known, held, f, world, now - held.crumbledAt[f], cam, cell);
                } else {
                    // Broken away: a stone claw for good (one broken before this client came: stone already).
                    petrified(out, pose, blocks, level, known, held, f, world, held.seen[f] ? now - held.goneAt[f] : 1e6,
                            now, cam, cell);
                }
                continue;
            }
            if (!held.seen[f]) {
                continue;
            }
            double gone = now - held.goneAt[f]; // NaN while it stands
            boolean wither = ending == tremor.config.TremorConfig.GripEnding.WITHER;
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
        int lit = -1;
        for (int i = 0; i < n; i++) {
            lit = looks[i] == Grip.LIT ? i : lit;
        }
        // The game's cracking stage (of its ten) for how far it is cracked: a third 3, half way 4, two thirds 6.
        int cracking = whole && lit >= 0 ? Grip.cracked(known.gripState, held(known, finger)) * 9 / RaidRules.CRACKED : 0;
        if (cracking != shownCracking && lit >= 0) { // what this client got of a stroke, told once a change
            shownCracking = cracking;
            tremor.Tremor.LOGGER.info("Lair grip: a lit point cracked {} of {}, drawn at the game's cracking stage {}",
                    Grip.cracked(known.gripState, held(known, finger)), RaidRules.CRACKED, cracking);
        }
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
                lump(out, pose, blocks, flesh, p, size, size, yaw, tilt, light(level, p, cell), cam,
                        point == lit ? cracking : 0);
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
            crack(out, pose, blocks, level, known, finger, heart, looks, cracking, now, cam, cell, menders);
        } else if (wither) {
            cracks(out, pose, blocks, level, finger, heart, foot, lumps, gone, dim, cam, cell);
        }
    }

    /**
     * Finger {@code f} broken away {@code a} ticks ago, dying into the cave's own stone where it stands: its light goes
     * out; its roots, then its lumps from its foot up, each run through dying looks (quick, then slower) till they find
     * the stone of the floor it grew from; then its tip, the part on the heart, snaps off with a crack (heard here) and
     * drops beside the socket, tumbling a little, and lies there. The claw and its tip stay.
     */
    private static void petrified(VertexConsumer out, PoseStack pose, BlockRenderDispatcher blocks, ClientLevel level,
                                  WorldLairClient.Known known, Held held, int f, int[] heart, double a, double now,
                                  Vec3 cam, BlockPos.MutableBlockPos cell) {
        Grip.Finger finger = held.fingers.get(f);
        double r = fed(level, known, held, f, heart, now);
        int n = finger.points().size(), lumps = LUMPS + 3 * n;
        Random random = new Random(known.seed * 31 + finger.corner());
        BlockState flesh = TremorBlocks.LAIR_GRIP.get().defaultBlockState();
        double[] foot = finger.at(0, heart);
        // Dried into the oil's black stone wherever it stands (the owner, 2026-11-28: «а можешь вернуть щупальцам
        // промасленным вид, оно выглядело более подходяще типа будто высохло»; it took the stone under its foot, oiled
        // on the old floor, grey since the floor is the world's own rock), as the server's crumbling has it.
        BlockState stone = held.stone[f];
        if (stone == null) {
            stone = TremorBlocks.OILED_STONE.get().defaultBlockState();
            held.stone[f] = stone;
        }
        double dim = smooth(a / DIM);
        int[] o = finger.out();
        double ox = o[0] / Math.sqrt(2), oz = o[1] / Math.sqrt(2);
        for (int k = 0; k < lumps; k++) {
            double t = k / (double) (lumps - 1);
            double size = Grip.thickness(t) * (0.88 + 0.24 * random.nextDouble());
            int point = Math.min(n - 1, (int) ((1 - t) * n));
            if (Math.abs(t - finger.pointT(point)) < 0.5 / n) {
                size *= 0.82; // split open where it was struck
            }
            float yaw = random.nextFloat() * 6.283f, tilt = (random.nextFloat() - 0.5f) * 0.7f;
            double[] p = finger.at(t, heart);
            if (t > TIP && a > SNAP) {
                // Its tip snapped off the heart: it drops beside the socket, a little out from it, and lies there.
                double fall = a - SNAP, top = p[1];
                p[0] += ox * 0.35 * Math.min(1, fall / 8);
                p[2] += oz * 0.35 * Math.min(1, fall / 8);
                double floor = surface(level, p, cell) + size * 0.42;
                p[1] = Math.max(floor, top - 0.5 * GRAVITY * fall * fall);
                tilt += (float) (Math.min(1, fall / 10) * 0.9);
            }
            BlockState look = r > 0 && t <= TIP ? dying(k, (r - 0.25 - 0.45 * (1 - t)) * RaidRules.FEED_TICKS, stone,
                    flesh, known.seed) : dying(k, a - STONE_FROM - STONE_SPREAD * t, flesh, stone, known.seed);
            if (t > TIP && a > SNAP) {
                p[1] -= 0.8 * smooth(r / 0.5); // fed back: its stone tip on the floor sinks away into it
                if (r > 0.1) {
                    // ...and a new one grows back onto the heart where it was.
                    double[] q = finger.at(t, heart);
                    double grown = size * smooth((r - 0.1) / 0.45);
                    lump(out, pose, blocks, flesh, q, grown, grown, yaw, tilt - (float) ((t - TIP) * 0.9),
                            dimmed(light(level, q, cell), dim * (1 - r)), cam);
                }
                if (p[1] + size / 2 < foot[1]) {
                    continue;
                }
            }
            int light = light(level, p, cell);
            lump(out, pose, blocks, look, p, size, size, yaw, tilt, look == flesh ? dimmed(light, dim * (1 - r)) : light, cam);
        }
        int j = 0;
        for (int[] root : finger.roots()) {
            for (int i = 0; i < 2; i++, j++) {
                double[] p = {known.x + root[0] + 0.3 + 0.4 * random.nextDouble(), known.y + root[1] + 0.12,
                        known.z + root[2] + 0.3 + 0.4 * random.nextDouble()};
                double size = 0.55 + 0.2 * random.nextDouble();
                float yaw = random.nextFloat() * 6.283f;
                BlockState look = r > 0 ? dying(100 + j, (r - 0.62) * RaidRules.FEED_TICKS - 2 * j, stone, flesh, known.seed)
                        : dying(100 + j, a - 2 - 2 * j, flesh, stone, known.seed);
                int light = light(level, p, cell);
                lump(out, pose, blocks, look, p, size, size * 0.4, yaw, 0, look == flesh ? dimmed(light, dim * (1 - r)) : light,
                        cam);
            }
        }
        if (a >= SNAP && a < SNAP + 40 && !held.snapped[f]) {
            held.snapped[f] = true; // heard once, as it snaps (not for one broken before this client came)
            double[] tip = finger.at(1, heart);
            level.playLocalSound(tip[0], tip[1], tip[2], tremor.sound.TremorSounds.CRACK.get(),
                    net.minecraft.sounds.SoundSource.HOSTILE, 1.3F, 0.8F, false);
        }
    }

    /** A stone claw crumbles over so long (ticks): its lumps all down and broken by then. */
    private static final double CRUMBLE = 80;

    /**
     * Stone claw {@code f} crumbling {@code a} ticks: its lumps, as {@link #petrified} drew them, fall one after another
     * from its foot up (its foot first: into the hole if its floor was dug away), its tip where it lay last, tumbling a
     * little, each breaking apart on what it comes down on ({@link #tick}: the stone's own crumbs and break).
     */
    private static void crumbling(VertexConsumer out, PoseStack pose, BlockRenderDispatcher blocks, ClientLevel level,
                                  WorldLairClient.Known known, Held held, int f, int[] heart, double a, Vec3 cam,
                                  BlockPos.MutableBlockPos cell) {
        if (!(a < CRUMBLE) || held.stone[f] == null) {
            return;
        }
        if (held.falling[f] == null) {
            held.falling[f] = falling(level, known, held, f, heart, cell);
        }
        for (double[] l : held.falling[f]) {
            double y = fallen(l, a), drop = Math.max(0, a - l[7]);
            if (!Double.isNaN(y)) {
                double[] p = {l[0], y, l[2]};
                lump(out, pose, blocks, held.stone[f], p, l[3], l[4], (float) l[5],
                        (float) (l[6] + Math.min(1, drop / 10) * 0.9), light(level, p, cell), cam);
            }
        }
    }

    /**
     * The lumps of stone claw {@code f} as {@link #petrified} draws them long after it broke away (its tip lying where
     * it dropped), each {x, y, z, size, height, yaw, tilt, when it starts to fall, the top of what it comes down on,
     * broken}.
     */
    private static double[][] falling(ClientLevel level, WorldLairClient.Known known, Held held, int f, int[] heart,
                                      BlockPos.MutableBlockPos cell) {
        Grip.Finger finger = held.fingers.get(f);
        int n = finger.points().size(), lumps = LUMPS + 3 * n;
        Random random = new Random(known.seed * 31 + finger.corner()), late = new Random(known.seed * 53 + finger.corner());
        int[] o = finger.out();
        double ox = o[0] / Math.sqrt(2), oz = o[1] / Math.sqrt(2);
        List<double[]> all = new java.util.ArrayList<>();
        for (int k = 0; k < lumps; k++) {
            double t = k / (double) (lumps - 1);
            double size = Grip.thickness(t) * (0.88 + 0.24 * random.nextDouble());
            int point = Math.min(n - 1, (int) ((1 - t) * n));
            if (Math.abs(t - finger.pointT(point)) < 0.5 / n) {
                size *= 0.82;
            }
            float yaw = random.nextFloat() * 6.283f, tilt = (random.nextFloat() - 0.5f) * 0.7f;
            double[] p = finger.at(t, heart);
            if (t > TIP) { // its tip, lying beside the socket where it dropped
                p[0] += ox * 0.35;
                p[2] += oz * 0.35;
                p[1] = surface(level, p, cell) + size * 0.42;
                tilt += 0.9f;
            }
            all.add(new double[]{p[0], p[1], p[2], size, size, yaw, tilt, t > TIP ? 1.2 * lumps + 4 * late.nextDouble()
                    : 1.2 * k + 2 * late.nextDouble(), t > TIP ? p[1] - size * 0.42 : surface(level, p, cell), 0});
        }
        for (int[] root : finger.roots()) {
            for (int i = 0; i < 2; i++) {
                double[] p = {known.x + root[0] + 0.3 + 0.4 * random.nextDouble(), known.y + root[1] + 0.12,
                        known.z + root[2] + 0.3 + 0.4 * random.nextDouble()};
                double size = 0.55 + 0.2 * random.nextDouble();
                all.add(new double[]{p[0], p[1], p[2], size, size * 0.4, random.nextFloat() * 6.283f, 0,
                        2 + 3 * late.nextDouble(), surface(level, p, cell), 0});
            }
        }
        return all.toArray(new double[0][]);
    }

    /** Where lump {@code l} of a crumbling claw is {@code a} ticks into it (its middle's height); NaN once it has broken. */
    private static double fallen(double[] l, double a) {
        double drop = a - l[7];
        if (drop <= 0) {
            return l[1];
        }
        double y = l[1] - 0.5 * GRAVITY * drop * drop;
        return y - l[4] / 2 < l[8] - 0.02 ? Double.NaN : y;
    }

    /** Each client tick: a crumbling claw's lumps that have come down on what they fell on break apart, as stone does. */
    static void tick(ClientLevel level, WorldLairClient.Known known, double now) {
        Held held = known.grip;
        for (int f = 0; held != null && f < held.fingers.size(); f++) {
            double[][] lumps = held.falling[f];
            BlockState stone = held.stone[f];
            for (int i = 0; lumps != null && stone != null && i < lumps.length; i++) {
                double[] l = lumps[i];
                if (l[9] == 0 && Double.isNaN(fallen(l, now - held.crumbledAt[f]))) {
                    l[9] = 1;
                    net.minecraft.util.RandomSource r = level.random;
                    for (int c = 0; c < 5; c++) {
                        level.addParticle(new net.minecraft.core.particles.BlockParticleOption(
                                        net.minecraft.core.particles.ParticleTypes.BLOCK, stone),
                                l[0] + (r.nextDouble() - 0.5) * l[3], l[8] + 0.1, l[2] + (r.nextDouble() - 0.5) * l[3],
                                (r.nextDouble() - 0.5) * 0.15, 0.1 * r.nextDouble(), (r.nextDouble() - 0.5) * 0.15);
                    }
                    if (i % 3 == 0) {
                        level.playLocalSound(l[0], l[8], l[2], stone.getSoundType().getBreakSound(),
                                net.minecraft.sounds.SoundSource.BLOCKS, 0.45F, 0.85F + 0.3F * r.nextFloat(), false);
                    }
                }
            }
        }
    }

    /**
     * How far stone claw {@code f} is fed back to flesh, 0 to 1: following the small one clinging to it to feed it while
     * nobody (this client's player) is at the grip, so that it is all flesh again as the server stands the finger up;
     * left, or the small one struck off it, it stones over again, a little slower.
     */
    private static double fed(ClientLevel level, WorldLairClient.Known known, Held held, int f, int[] heart, double now) {
        double[] mid = held.fingers.get(f).at(0.45, heart);
        MiniTremor feeder = null;
        for (MiniTremor m : level.getEntitiesOfClass(MiniTremor.class, new AABB(mid[0] - 2, mid[1] - 3, mid[2] - 2,
                mid[0] + 2, mid[1] + 2, mid[2] + 2), m -> m.state() == MiniTremor.FEED)) {
            feeder = m;
        }
        net.minecraft.world.entity.player.Player me = Minecraft.getInstance().player;
        double floor = known.y + known.shape().heart.y;
        boolean here = me != null && Math.hypot(me.getX() - heart[0] - 0.5, me.getZ() - heart[2] - 0.5) <= RaidRules.AWAY
                && me.getY() - floor <= RaidRules.SURFACE_HEIGHT && me.getY() > floor - 2;
        double target = feeder == null || here ? 0
                : Math.max(0, Math.min(1, (feeder.stateAge() - RaidRules.LATCH_TICKS) / (double) RaidRules.FEED_TICKS));
        double r = held.revive[f], dt = held.reviveAt[f] == 0 ? 0 : Math.max(0, now - held.reviveAt[f]);
        held.reviveAt[f] = now;
        r = target > r ? Math.min(target, r + dt * 1.5 / RaidRules.FEED_TICKS) : Math.max(target, r - dt / 40);
        held.revive[f] = r;
        return r;
    }

    /**
     * The look of a petrifying lump {@code into} ticks into its change (before it: its flesh): it runs through dying
     * looks, a new one every tick at first, then every two, three and more, till at HUNT it finds the stone and keeps it.
     */
    private static BlockState dying(int k, double into, BlockState flesh, BlockState stone, long seed) {
        if (into < 0) {
            return flesh;
        }
        if (into >= HUNT) {
            return stone;
        }
        int step = 0;
        for (double at = 0; at <= into; at += 1 + at * at / 40) {
            step++;
        }
        return DYING[(int) Math.floorMod(seed * 7 + k * 13L + step * 5L, DYING.length)];
    }

    /** The top of what lies under {@code p} (a few blocks down at most), for something dropping onto it. */
    private static double surface(ClientLevel level, double[] p, BlockPos.MutableBlockPos cell) {
        int x = (int) Math.floor(p[0]), z = (int) Math.floor(p[2]), y = (int) Math.floor(p[1]);
        for (int d = 0; d < 6; d++, y--) {
            cell.set(x, y - 1, z);
            if (!level.getBlockState(cell).getCollisionShape(level, cell).isEmpty()) {
                return y;
            }
        }
        return y;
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
        BlockState raw = TremorBlocks.LAIR_GRIP.get().defaultBlockState(), oil = TremorBlocks.OIL_MASS.get().defaultBlockState();
        BlockState hole = raw.setValue(LairGripBlock.CRACK, Grip.BURST);
        for (int i = 0; i < 6; i++) { // its oil welling out over the floor, slowly swelling and ebbing
            double ang = random.nextDouble() * 6.283, r = (0.25 + 0.5 * random.nextDouble()) * open;
            double ooze = 1 + 0.1 * Math.sin(now * 0.09 + i * 1.7);
            double[] q = {mid[0] + Math.cos(ang) * r, mid[1] + 0.004 + 0.003 * i, mid[2] + Math.sin(ang) * r};
            double size = (0.24 + 0.24 * random.nextDouble()) * open * ooze;
            lump(out, pose, blocks, oil, q, size, 0.04, (float) ang, 0, light, cam);
        }
        // The hole where its foot was, dark, and round it a ragged lip of its torn flesh standing up out of the floor.
        lump(out, pose, blocks, hole, new double[]{mid[0], mid[1] + 0.012, mid[2]}, 0.42 * open, 0.03, 0.3f, 0, light, cam);
        for (int i = 0; i < 6; i++) {
            double ang = i * Math.PI / 3 + 0.5 * random.nextDouble(), r = 0.22 + 0.1 * random.nextDouble();
            double[] q = {mid[0] + Math.cos(ang) * r, mid[1] + 0.04, mid[2] + Math.sin(ang) * r};
            double size = (0.16 + 0.1 * random.nextDouble()) * open;
            lump(out, pose, blocks, raw, q, size, (0.1 + 0.08 * random.nextDouble()) * open, (float) ang, 0.35f, light, cam);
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
                              WorldLairClient.Known known, Grip.Finger finger, int[] heart, int[] looks, int cracking,
                              double now, Vec3 cam, BlockPos.MutableBlockPos cell, List<MiniTremor> menders) {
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
                    dim, dark, cracking);
        }
    }

    /** A point's own mark on the crack: the one to strike a wide gash, bright, beating; a waiting one a dim knot; a burst one a dark hole with raw flesh round it. */
    private static void gash(VertexConsumer out, PoseStack pose, BlockRenderDispatcher blocks, ClientLevel level,
                             WorldLairClient.Known known, Grip.Finger finger, int[] heart, int look, double[] at,
                             double ox, double oz, double px, double pz, double left, double now, Vec3 cam,
                             BlockPos.MutableBlockPos cell, BlockState lit, BlockState dim, BlockState dark, int cracking) {
        if (left <= 0.02) {
            return;
        }
        double beat = thump(known.sinceBeat(now));
        if (look == Grip.LIT) {
            double core = (0.24 + 0.1 * beat) * left;
            lump(out, pose, blocks, lit, at, core, core * 1.4, 0.4f, 0, LightTexture.FULL_BRIGHT, cam, cracking);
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
        float pt = Minecraft.getInstance().getPartialTick();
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
        lump(out, pose, blocks, state, p, size, high, yaw, tilt, light, cam, 0);
    }

    /** {@link #lump}, showing the game's cracking stage {@code cracking} over it (0: none). */
    private static void lump(VertexConsumer out, PoseStack pose, BlockRenderDispatcher blocks, BlockState state,
                             double[] p, double size, double high, float yaw, float tilt, int light, Vec3 cam, int cracking) {
        pose.pushPose();
        pose.translate(p[0] - cam.x, p[1] - cam.y, p[2] - cam.z);
        pose.mulPose(Axis.YP.rotation(yaw));
        pose.mulPose(Axis.XP.rotation(tilt));
        pose.scale((float) size, (float) high, (float) size);
        pose.translate(-0.5, -0.5, -0.5);
        var model = blocks.getBlockModel(state);
        LairVeins.cube(out, pose.last(), model, state, light);
        if (cracking > 0) {
            CRACKED.add(new Cracked(copy(pose.last()), cracking));
        }
        pose.popPose();
    }

    /** A copy of {@code p} (1.20.1's pose has no {@code copy()}). */
    private static PoseStack.Pose copy(PoseStack.Pose p) {
        PoseStack stack = new PoseStack();
        stack.last().pose().set(p.pose());
        stack.last().normal().set(p.normal());
        return stack.last();
    }

    /** Which finger of {@code known}'s grip {@code finger} is (its place in the list the state is told by). */
    private static int held(WorldLairClient.Known known, Grip.Finger finger) {
        return known.grip == null ? 0 : known.grip.fingers.indexOf(finger);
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
