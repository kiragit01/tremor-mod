package tremor.client.render;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import tremor.block.LairVeinBlock;
import tremor.block.TremorBlocks;
import tremor.client.awakening.SwallowRingPaint;
import tremor.core.maw.Jaws;
import tremor.core.maw.Jaws.Piece;
import tremor.core.maw.Jaws.Stuff;
import tremor.network.TremorAwakeningPayload;
import tremor.network.TremorSwallowRingPayload;
import tremor.sound.TremorSounds;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static tremor.core.maw.Jaws.GAPE;
import static tremor.core.maw.Jaws.OVER;
import static tremor.core.maw.Jaws.RISE;
import static tremor.core.maw.Jaws.SHUT;
import static tremor.core.maw.Jaws.SINK;
import static tremor.core.maw.Jaws.SNAP;
import static tremor.core.maw.Jaws.STAND;
import static tremor.core.maw.Jaws.STILL;

/**
 * The huge one's maw closing round a player ({@link Jaws}), of the blocks of the ground there, the lairs' flesh and the
 * teeth of the creature of the Depth, out of its oil. It runs on this client from the Awakening's word to its end, also
 * after the player is gone from there; called off before it has shut, it opens and sinks back the way it came.
 */
public final class MawRenderer {
    /** The oil its jaws stand in: two bands of a swallow's ring, one within the other, this far out (blocks). */
    private static final double[] OIL = {Jaws.ROOT + 1.1, Jaws.ROOT};
    /** How much of the light is left on its flesh so long after it snapped (ticks); a beat runs down it this fast (blocks a tick), this wide, so often. */
    private static final double LEFT = 0.12, DARKENS = 12, BEAT = 0.7, BROAD = 0.7, BEATS = 11;
    /** The view shakes by up to so many degrees as it comes up and as it snaps shut, this near in full (blocks). */
    private static final double COMES = 0.3, SNAPS = 1.7, NEAR = 7;

    private static final class Maw {
        final int id;
        final ClientLevel level;
        final double x, y, z;
        final long from;
        final Jaws jaws;
        final double[] laid;
        final List<List<LooseCubes.Mesh>> looks = new ArrayList<>();
        /** Ticks since it dived, a tick ago and now: the server's clock, followed softly, for its own stumbles. */
        double before, now;
        boolean off;

        Maw(TremorAwakeningPayload p, ClientLevel level) {
            this.id = p.id();
            this.level = level;
            this.x = p.focus().x();
            this.y = p.focus().y();
            this.z = p.focus().z();
            this.from = p.phaseStart();
            this.jaws = new Jaws(p.id() * 31L + (long) Math.floor(x * 7 + z));
            this.laid = new double[Jaws.NUMBERS * jaws.pieces.size()];
            before = now = level.getGameTime() - from;
        }

        double at(double partialTick) {
            return before + (now - before) * partialTick;
        }
    }

    private static final List<Maw> maws = new ArrayList<>();
    /** Its flesh, dark and dim: a beat makes it dim. */
    private static final List<List<LooseCubes.Mesh>> FLESH = new ArrayList<>();

    private MawRenderer() {
    }

    /** An Awakening's state as told ({@code ClientAwakening}). */
    public static void accept(TremorAwakeningPayload p) {
        ClientLevel level = Minecraft.getInstance().level;
        if (!p.maw() || level == null) {
            return;
        }
        for (Maw maw : maws) {
            if (maw.id == p.id() && maw.level == level) {
                maw.off |= p.phase() == TremorAwakeningPayload.Phase.ENDED && maw.now < SHUT;
                return;
            }
        }
        if (p.phase() == TremorAwakeningPayload.Phase.SWALLOWING) {
            maws.add(dressed(new Maw(p, level)));
        }
    }

    /** What each of its blocks is of: the ground's, of the column it lies over once shut, the one under it now and then. */
    private static Maw dressed(Maw maw) {
        Map<Long, List<LooseCubes.Mesh>> meshes = new HashMap<>();
        FLESH.clear();
        for (int pulse : new int[]{0, 2}) {
            FLESH.add(LooseCubes.meshes(maw.level, meshes, TremorBlocks.LAIR_VEIN.get().defaultBlockState().setValue(LairVeinBlock.PULSE, pulse), BlockPos.ZERO));
        }
        maw.jaws.lay(SHUT, maw.laid);
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int i = 0; i < maw.jaws.pieces.size(); i++) {
            Piece piece = maw.jaws.pieces.get(i);
            maw.looks.add(switch (piece.stuff()) {
                case GROUND -> LooseCubes.meshes(maw.level, meshes, ground(maw, maw.laid[Jaws.NUMBERS * i], maw.laid[Jaws.NUMBERS * i + 2],
                        piece.look() % 3 == 0 ? 1 : 0, at), at);
                case FLESH -> piece.look() == 0 ? LooseCubes.meshes(maw.level, meshes, TremorBlocks.LAIR_GRIP.get().defaultBlockState(), at)
                        : FLESH.get(piece.look() > 13 ? 1 : 0);
                case TOOTH -> LooseCubes.meshes(maw.level, meshes, TremorBlocks.DEPTH_TEETH.get(piece.look()).get().defaultBlockState(), at);
            });
        }
        return maw;
    }

    /** The ground's block so far off its middle, {@code under} so many of the top one; {@code at} is left there. */
    private static BlockState ground(Maw maw, double dx, double dz, int under, BlockPos.MutableBlockPos at) {
        for (int pass = 0; pass < 2; pass++) { // there, else under the player
            at.set(Math.floor(maw.x + (pass == 0 ? dx : 0)), Math.floor(maw.y) + 2, Math.floor(maw.z + (pass == 0 ? dz : 0)));
            for (int down = 0; down < 7; down++, at.move(0, -1, 0)) {
                if (maw.level.getBlockState(at).isCollisionShapeFullBlock(maw.level, at)) {
                    at.move(0, -under, 0);
                    BlockState state = maw.level.getBlockState(at);
                    return state.isCollisionShapeFullBlock(maw.level, at) ? state : maw.level.getBlockState(at.move(0, under, 0));
                }
            }
        }
        return Blocks.DIRT.defaultBlockState();
    }

    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        maws.removeIf(maw -> maw.level != mc.level || maw.now > OVER || maw.off && maw.now < STILL);
        if (mc.isPaused()) {
            return;
        }
        for (Maw maw : maws) {
            maw.before = maw.now;
            maw.now += maw.off ? -1.5 : Math.max(0.2, Math.min(2, 1 + 0.1 * (maw.level.getGameTime() - maw.from - maw.now - 1)));
            if (!maw.off) {
                happens(maw);
            }
        }
    }

    /** What is heard of it and what flies up. */
    private static void happens(Maw maw) {
        RandomSource random = maw.level.random;
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        if (passes(maw, 1)) {
            sound(maw, TremorSounds.RUMBLE.get(), 1, 0.55f);
        }
        for (int i = 0; i < OIL.length; i++) {
            if (passes(maw, STILL - 8 + 4 * i)) {
                ring(maw, i, -1);
            } else if (passes(maw, SHUT + STAND + SINK / 2 + 4 * i)) {
                ring(maw, i, maw.level.getGameTime());
            }
        }
        if (passes(maw, STILL)) {
            sound(maw, TremorSounds.RUMBLE.get(), 1.2f, 0.8f);
            sound(maw, TremorSounds.CRACK.get(), 1, 0.6f);
        }
        if (passes(maw, STILL + RISE / 2.0)) {
            sound(maw, TremorSounds.GRIP_SPLIT.get(), 1, 0.6f);
        }
        if (passes(maw, STILL + RISE)) {
            sound(maw, TremorSounds.SIGH.get(), 1.5f, 0.6f);
        }
        if (passes(maw, SHUT - 1)) {
            sound(maw, TremorSounds.STRIKE.get(), 1.5f, 0.6f);
            sound(maw, TremorSounds.CRACK.get(), 1.5f, 0.5f);
            sound(maw, SoundEvents.BONE_BLOCK_BREAK, 2, 0.5f);
        }
        if (passes(maw, SHUT + STAND)) {
            sound(maw, TremorSounds.RUMBLE.get(), 1, 0.6f);
        }
        boolean comes = maw.now > STILL && maw.now < STILL + RISE, snaps = passes(maw, SHUT), sinks = maw.now > SHUT + STAND && maw.now < SHUT + STAND + 0.7 * SINK;
        for (int i = 0; i < (snaps ? 40 : comes ? 12 : sinks ? 8 : 0); i++) {
            double a = 2 * Math.PI * random.nextDouble(), r = snaps ? 2.5 * random.nextDouble() : Jaws.ROOT + 1.1 * random.nextDouble();
            double x = Math.cos(a) * r, z = Math.sin(a) * r;
            maw.level.addParticle(new BlockParticleOption(ParticleTypes.BLOCK, ground(maw, x, z, 0, at)), maw.x + x, maw.y + (snaps ? 4.4 - 0.3 * r : 0.15), maw.z + z,
                    0.1 * random.nextGaussian(), snaps ? 0.1 : 0.2 + 0.3 * random.nextDouble(), 0.1 * random.nextGaussian());
            if (i % 6 == 0 && !snaps) {
                var type = ground(maw, x, z, 0, at).getSoundType();
                sound(maw, type.getBreakSound(), 0.8f, 0.5f + 0.2f * random.nextFloat());
            }
        }
    }

    private static boolean passes(Maw maw, double at) {
        return maw.before < at && maw.now >= at;
    }

    private static void ring(Maw maw, int i, long recede) {
        SwallowRingPaint.accept(new TremorSwallowRingPayload(-2 * maw.id - i - 1, maw.x, maw.y, maw.z, (float) OIL[i], maw.level.getGameTime(), recede));
    }

    private static void sound(Maw maw, SoundEvent event, float volume, float pitch) {
        maw.level.playLocalSound(maw.x, maw.y + 1, maw.z, event, SoundSource.HOSTILE, volume, pitch, false);
    }

    public static void onCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        Minecraft mc = Minecraft.getInstance();
        double shake = 0, s = 0;
        for (Maw maw : maws) {
            double t = maw.at(event.getPartialTick()), since = t - SHUT + 1;
            double here = Jaws.open(t) * (1 - Jaws.open(t)) * 4 * COMES + (since > 0 && !maw.off ? SNAPS * Math.exp(-since / 5) : 0);
            shake = Math.max(shake, here / Math.max(1, event.getCamera().getPosition().distanceTo(new Vec3(maw.x, maw.y, maw.z)) / NEAR));
            s = t / 20;
        }
        shake *= mc.options.screenEffectScale().get();
        if (shake > 0.01) {
            event.setRoll(event.getRoll() + (float) (shake * Math.sin(s * 43)));
            event.setPitch(event.getPitch() + (float) (shake * 0.7 * Math.sin(s * 57 + 1)));
        }
    }

    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES || maws.isEmpty()) {
            return;
        }
        Vec3 cam = event.getCamera().getPosition();
        float partialTick = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        MultiBufferSource.BufferSource buffers = DeformationRenderer.buffers();
        VertexConsumer solid = buffers.getBuffer(RenderType.solid()), cutout = buffers.getBuffer(RenderType.cutoutMipped());
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        double[] m = new double[9];
        for (Maw maw : maws) {
            double t = maw.at(partialTick);
            if (maw.level != Minecraft.getInstance().level || t < STILL) {
                continue;
            }
            maw.jaws.lay(t, maw.laid);
            double lit = 1 - (1 - LEFT) * Math.max(0, Math.min(1, (t - SHUT + SNAP / 2.0) / DARKENS)), beats = (t - STILL) % BEATS * BEAT;
            for (int i = 0; i < maw.looks.size(); i++) {
                int o = Jaws.NUMBERS * i;
                Piece piece = maw.jaws.pieces.get(i);
                double y = maw.y + maw.laid[o + 1];
                if (y + piece.size() < maw.y - 2) {
                    continue; // deep in the ground
                }
                double x = maw.x + maw.laid[o], z = maw.z + maw.laid[o + 2];
                int light = LevelRenderer.getLightColor(maw.level, at.set(Math.floor(x), Math.floor(Math.max(y, maw.y + 1)), Math.floor(z)));
                int sky = light >> 20 & 15, block = light >> 4 & 15;
                List<LooseCubes.Mesh> look = maw.looks.get(i);
                if (piece.stuff() != Stuff.GROUND) {
                    sky = (int) Math.round(sky * lit);
                    block = (int) Math.round(block * lit);
                    if (piece.stuff() == Stuff.FLESH && piece.look() > 0 && Math.abs(Jaws.HIGH - piece.up() - beats) < BROAD) {
                        look = FLESH.get(1);
                    }
                }
                System.arraycopy(maw.laid, o + 3, m, 0, 9);
                LooseCubes.cube(solid, cutout, look, x - cam.x, y - cam.y, z - cam.z, piece.size(), m, sky, block, 1, 1);
            }
        }
        buffers.endBatch(RenderType.solid());
        buffers.endBatch(RenderType.cutoutMipped());
    }
}
