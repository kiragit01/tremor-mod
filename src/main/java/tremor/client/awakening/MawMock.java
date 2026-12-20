package tremor.client.awakening;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Quaternionf;
import tremor.network.TremorMawPayload;
import tremor.sound.TremorSounds;

import java.util.ArrayList;
import java.util.List;

/**
 * A MOCK of a second kill, the ground's maw ({@code /tremor maw}, {@link TremorMawPayload}; the owner, 2026-12-20:
 * «пасть из земли звучит интересно, и я думаю её можно попробовать»), as the lead told it to him: «на месте поимки
 * земля рвётся на 6–8 зубчатых пластов из блоков этого места; за полсекунды они встают вокруг игрока и захлопываются
 * над ним с хрустом, потом медленно уходят обратно в землю». Only the look, on this client: it holds and hurts nobody
 * and no setting leads to it.
 * <p>
 * Each plate is a ragged, tapering row of copies of the place's own blocks, every copy a whole cube in a pose of its
 * own. A plate grows out of whatever is round the player there: the wall where one stands within {@link #REACH}
 * blocks of them that way, else the floor; and from a ceiling low over their head. They come out of the surface
 * ({@link #RISE} ticks), snap shut over the player ({@link #SNAP}), stand shut, trembling ({@link #HOLD}), and draw
 * back into it slowly ({@link #SINK}): every copy grows from nothing inside the block it comes out of and ends there.
 * Render thread only.
 */
public final class MawMock {
    static final float RISE = 9, SNAP = 3, HOLD = 24, SINK = 50;
    /** A wall this near the player (blocks) gives the plate of its side; farther, the floor does. */
    static final double REACH = 2.2;

    /** One plate: where it comes out, which way out of the surface, where its tip ends shut, and what it is made of. */
    private record Plate(Vec3 root, Vec3 out, Vec3 shut, BlockState tip, BlockState body, int copies, float thick,
                         long seed, BlockPos lit) {
    }

    private static ClientLevel owner;
    private static final List<Plate> plates = new ArrayList<>();
    private static Vec3 at;
    private static long start;
    private static boolean rumbled, cracked, sighed;

    private MawMock() {
    }

    public static void accept(TremorMawPayload payload) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) {
            return;
        }
        owner = level;
        at = new Vec3(payload.x(), payload.y(), payload.z());
        start = payload.start();
        rumbled = cracked = sighed = false;
        plates.clear();
        RandomSource random = RandomSource.create(payload.start() * 31 + BlockPos.containing(at).asLong());
        int count = 6 + random.nextInt(3);
        double turn = random.nextDouble() * Math.PI * 2;
        for (int i = 0; i < count; i++) {
            double a = turn + (i + (random.nextDouble() - 0.5) * 0.6) * Math.PI * 2 / count;
            Vec3 way = new Vec3(Math.cos(a), 0, Math.sin(a));
            Plate plate = fromWall(level, way, random);
            plates.add(plate != null ? plate : fromFloor(level, way, random));
        }
        // A low ceiling bites down too.
        for (int up = 2; up <= 3; up++) {
            BlockPos over = BlockPos.containing(at.x, at.y + up, at.z);
            if (solid(level, over)) {
                for (int i = 0; i < 2; i++) {
                    double a = random.nextDouble() * Math.PI * 2;
                    Vec3 root = new Vec3(at.x + Math.cos(a) * 0.55, over.getY(), at.z + Math.sin(a) * 0.55);
                    plates.add(plate(level, root, new Vec3(0, -1, 0), at.add(0, 0.9 + random.nextDouble() * 0.4, 0),
                            BlockPos.containing(root.x, over.getY(), root.z), random));
                }
                break;
            }
        }
        plates.removeIf(p -> p == null);
    }

    /** The plate of a wall within {@link #REACH} of the player that {@code way}, at chest or head height; null: none. */
    private static Plate fromWall(ClientLevel level, Vec3 way, RandomSource random) {
        double high = 0.5 + random.nextDouble() * 1.1;
        for (double d = 0.5; d <= REACH; d += 0.25) {
            BlockPos pos = BlockPos.containing(at.x + way.x * d, at.y + high, at.z + way.z * d);
            if (solid(level, pos)) {
                Vec3 root = new Vec3(at.x + way.x * (d - 0.25), at.y + high, at.z + way.z * (d - 0.25));
                return plate(level, root, way.scale(-1), at.add(way.scale(-0.15)).add(0, high + 0.35, 0), pos, random);
            }
        }
        return null;
    }

    /** The plate of the floor a step and a half from the player that {@code way}: it closes over their head. */
    private static Plate fromFloor(ClientLevel level, Vec3 way, RandomSource random) {
        double d = 1.35 + random.nextDouble() * 0.5;
        for (int down = -1; down <= 3; down++) {
            BlockPos pos = BlockPos.containing(at.x + way.x * d, at.y - 0.5 - down, at.z + way.z * d);
            if (solid(level, pos) && !solid(level, pos.above())) {
                Vec3 root = new Vec3(at.x + way.x * d, pos.getY() + 1, at.z + way.z * d);
                return plate(level, root, new Vec3(0, 1, 0), at.add(way.scale(0.15 * random.nextDouble()))
                        .add(0, 2.0 + random.nextDouble() * 0.35, 0), pos, random);
            }
        }
        return null;
    }

    private static Plate plate(ClientLevel level, Vec3 root, Vec3 out, Vec3 shut, BlockPos from, RandomSource random) {
        BlockState tip = level.getBlockState(from);
        BlockPos deeper = BlockPos.containing(Vec3.atCenterOf(from).subtract(out));
        BlockState body = solid(level, deeper) ? level.getBlockState(deeper) : tip;
        float thick = 0.9F + random.nextFloat() * 0.2F;
        int copies = Math.max(3, (int) Math.ceil(root.distanceTo(shut) / 0.7));
        return new Plate(root, out, shut, tip, body, copies, thick, random.nextLong(),
                BlockPos.containing(root.add(out.scale(0.6))));
    }

    private static boolean solid(ClientLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        return !state.isAir() && state.isSolidRender(level, pos);
    }

    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES || plates.isEmpty()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || level != owner) {
            plates.clear();
            return;
        }
        float t = (float) (level.getGameTime() - start) + event.getPartialTick().getGameTimeDeltaPartialTick(false);
        if (t < 0) {
            return;
        }
        if (t >= RISE + SNAP + HOLD + SINK) {
            plates.clear();
            return;
        }
        sounds(level, t);
        // How far out of the surface (0..1) and how far shut (0..1).
        float sink = smooth((t - RISE - SNAP - HOLD) / SINK);
        float grown = t < RISE ? 1 - (1 - t / RISE) * (1 - t / RISE) : 1 - sink;
        float snap = Math.max(0, Math.min(1, (t - RISE) / SNAP));
        float shut = snap * snap * (1 - 0.35F * sink);
        float tremble = t > RISE + SNAP && sink == 0 ? Math.max(0, 1 - (t - RISE - SNAP) / 8) : 0;
        Vec3 cam = event.getCamera().getPosition();
        PoseStack pose = event.getPoseStack();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        var blocks = mc.getBlockRenderer();
        pose.pushPose();
        pose.translate(-cam.x, -cam.y, -cam.z);
        for (Plate plate : plates) {
            RandomSource random = RandomSource.create(plate.seed);
            int light = LevelRenderer.getLightColor(level, plate.lit);
            Vec3 toShut = plate.shut.subtract(plate.root);
            double length = toShut.length() * 1.08;
            Vec3 aim = toShut.normalize();
            // Open, it leans back from the player a little, a jaw agape.
            Vec3 back = aim.subtract(plate.out.scale(aim.dot(plate.out))).scale(-0.35);
            double step = length / plate.copies;
            Vec3 p = plate.root.subtract(plate.out.scale(0.45));
            // A plate, not a finger: two copies abreast at its root, one at its tip.
            Vec3 side = plate.out.cross(aim);
            side = side.lengthSqr() < 1e-4 ? new Vec3(1, 0, 0) : side.normalize();
            for (int i = 0; i < plate.copies; i++) {
                float along = (i + 1F) / plate.copies;
                double bend = shut * (0.25 + 0.75 * along);
                Vec3 dir = plate.out.add(back).scale(1 - bend).add(aim.scale(bend * 1.6)).normalize();
                p = p.add(dir.scale(step * grown));
                float size = plate.thick * (1 - 0.4F * along) * (0.85F + 0.3F * random.nextFloat())
                        * smooth(grown * 1.6F - along * 0.5F);
                double abreast = along < 0.7 ? 0.42 * (1 - along) * (i % 2 == 0 ? 1 : -1) : 0;
                float spin = random.nextFloat() * 6.283F, tiltX = (random.nextFloat() - 0.5F) * 0.7F,
                        tiltZ = (random.nextFloat() - 0.5F) * 0.7F;
                double jx = (random.nextDouble() - 0.5) * 0.22, jy = (random.nextDouble() - 0.5) * 0.22,
                        jz = (random.nextDouble() - 0.5) * 0.22;
                if (size <= 0.02F) {
                    continue;
                }
                double shake = tremble * 0.05 * Math.sin(t * 2.9 + i * 1.7 + spin);
                pose.pushPose();
                pose.translate(p.x + jx + shake + side.x * abreast, p.y + jy + side.y * abreast,
                        p.z + jz - shake + side.z * abreast);
                pose.mulPose(new Quaternionf().rotationTo(0, 1, 0, (float) dir.x, (float) dir.y, (float) dir.z));
                pose.mulPose(com.mojang.math.Axis.YP.rotation(spin));
                pose.mulPose(com.mojang.math.Axis.XP.rotation(tiltX));
                pose.mulPose(com.mojang.math.Axis.ZP.rotation(tiltZ));
                pose.scale(size, size, size);
                pose.translate(-0.5, -0.5, -0.5);
                blocks.renderSingleBlock(i == plate.copies - 1 ? plate.tip : plate.body, pose, buffers, light,
                        OverlayTexture.NO_OVERLAY);
                pose.popPose();
            }
        }
        pose.popPose();
        buffers.endBatch();
    }

    /** The ground tears (a low rumble), the maw snaps shut (rock cracking, and the place's own block breaking), sighs. */
    private static void sounds(ClientLevel level, float t) {
        if (!rumbled) {
            rumbled = true;
            play(level, TremorSounds.RUMBLE.get(), 0.9F, 0.7F);
        }
        if (!cracked && t >= RISE + SNAP - 1) {
            cracked = true;
            play(level, TremorSounds.CRACK.get(), 1.2F, 0.6F);
            if (!plates.isEmpty()) {
                play(level, plates.get(0).body.getSoundType().getBreakSound(), 1.4F, 0.55F);
            }
        }
        if (!sighed && t >= RISE + SNAP + HOLD) {
            sighed = true;
            play(level, TremorSounds.SIGH.get(), 0.6F, 0.8F);
        }
    }

    private static void play(ClientLevel level, SoundEvent sound, float volume, float pitch) {
        level.playLocalSound(at.x, at.y + 1, at.z, sound, SoundSource.HOSTILE, volume, pitch, false);
    }

    private static float smooth(float s) {
        return s <= 0 ? 0 : s >= 1 ? 1 : s * s * (3 - 2 * s);
    }
}
