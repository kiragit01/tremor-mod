package tremor.client.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.Util;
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
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BushBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.event.TickEvent;
import tremor.block.LairVeinBlock;
import tremor.block.TremorBlocks;
import tremor.client.awakening.SwallowRingPaint;
import tremor.core.maw.Jaws;
import tremor.core.maw.Jaws.Cell;
import tremor.core.maw.Jaws.Piece;
import tremor.core.maw.Jaws.Stuff;
import tremor.network.TremorAwakeningPayload;
import tremor.network.TremorSwallowRingPayload;
import tremor.sound.TremorSounds;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import static tremor.core.maw.Jaws.FLAT;
import static tremor.core.maw.Jaws.OVER;
import static tremor.core.maw.Jaws.RISE;
import static tremor.core.maw.Jaws.SHUT;
import static tremor.core.maw.Jaws.SNAP;
import static tremor.core.maw.Jaws.STAND;
import static tremor.core.maw.Jaws.STILL;

/**
 * The huge one's maw closing round a player ({@link Jaws}), of the blocks of the ground there, the lairs' flesh and the
 * teeth of the creature of the Depth, out of its oil. It runs on this client from the Awakening's word to its end, also
 * after the player is gone from there; called off before it has shut, it opens and sinks back the way it came. Nothing of
 * the world changes for it but what grows there: that is hidden on this client while its copies ride the slabs.
 */
public final class MawRenderer {
    /** So much of the light is left on its flesh for one inside, so long after it snapped (ticks); from outside it stands in the day. */
    private static final double INSIDE = 0.12, DARKENS = 12;
    /** A beat runs down its flesh this fast (blocks a tick), this wide, so often (ticks). */
    private static final double BEAT = 0.7, BROAD = 0.7, BEATS = 11;
    /** The view shakes by up to so many degrees as the ground swells, as it comes up and as it snaps shut, this near in full (blocks). */
    private static final double SWELLS = 0.12, COMES = 0.3, SNAPS = 1.7, NEAR = 7;
    /** How far a copy lies out of the block it was, so that the two do not fight over a pixel: more from afar, as the oil's. */
    private static final double LIFT = 0.0015, LIFT_DISTANCE = 16;
    /** What grows is drawn on so long after it stands there again, till its chunk is built (ticks); hidden with no neighbour the wiser. */
    private static final int AFTER = 8, HIDES = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    /** What grows on a block of the ground: its place, its look, how far it stands off the middle. */
    private record Plant(BlockPos at, BlockState state, List<LooseCubes.Mesh> look, Vec3 off) {
    }

    /** A block of the ground round it that lies open: itself, what is seen where it was, what grows on it from below up. */
    private record Ground(BlockPos at, List<LooseCubes.Mesh> top, List<LooseCubes.Mesh> bare, List<Plant> plants) {
    }

    private static final class Maw {
        final int id;
        final ClientLevel level;
        final double x, y, z;
        final long from;
        final List<BlockPos> open = new ArrayList<>();
        final List<Cell> cells = new ArrayList<>();
        final CompletableFuture<Jaws> made;
        /** Once it is made: its look, by its pieces; and by its cells the ground there. */
        Jaws jaws;
        double[] laid;
        final List<List<LooseCubes.Mesh>> looks = new ArrayList<>();
        Ground[] ground;
        /** Whose plants a piece carries, by its pieces: a cell, or -1. */
        int[] grows;
        /** Ticks since it dived, a tick ago and now: the server's clock, followed softly, for its own stumbles. */
        double before, now;
        boolean off, hidden;
        int after;
        /** When each pool of its oil came (game time), 0: it is not there. */
        long[] welled = new long[Jaws.POOLS];

        Maw(TremorAwakeningPayload p, ClientLevel level) {
            this.id = p.id();
            this.level = level;
            this.x = p.focus().x();
            this.y = p.focus().y();
            this.z = p.focus().z();
            this.from = p.phaseStart();
            int reach = Mth.ceil(Jaws.TORN) + 1;
            BlockPos under = BlockPos.containing(x, y - 0.01, z);
            for (BlockPos column : BlockPos.betweenClosed(under.offset(-reach, 0, -reach), under.offset(reach, 0, reach))) {
                double dx = column.getX() + 0.5 - x, dz = column.getZ() + 0.5 - z;
                for (int up = 2; up >= -2 && Math.hypot(dx, dz) < Jaws.TORN; up--) {
                    BlockPos pos = column.above(up);
                    if (full(level, pos)) {
                        if (!full(level, pos.above()) && !full(level, pos.above(2))) {
                            open.add(pos);
                            cells.add(new Cell(dx, pos.getY() + 1 - y, dz));
                        }
                        break;
                    }
                }
            }
            long seed = id * 31L + (long) Math.floor(x * 7 + z);
            made = CompletableFuture.supplyAsync(() -> new Jaws(seed, cells), Util.backgroundExecutor());
            before = now = level.getGameTime() - from;
        }

        double at(double partialTick) {
            return before + (now - before) * partialTick;
        }

        /** Hides what grows on the slabs, or shows it again where nothing else has come. */
        void hide(boolean hide) {
            if (ground == null || hidden == hide) {
                return;
            }
            hidden = hide;
            // shortcut: one that is dug up meanwhile by somebody comes back for this client till its chunk is sent anew
            for (Ground g : ground) {
                for (Plant plant : g == null ? List.<Plant>of() : g.plants) {
                    if (level.getBlockState(plant.at) == (hide ? plant.state : Blocks.AIR.defaultBlockState())) {
                        level.setBlock(plant.at, hide ? Blocks.AIR.defaultBlockState() : plant.state, HIDES);
                    }
                }
            }
        }
    }

    private static final List<Maw> maws = new ArrayList<>();
    /** Its flesh, dark and dim: a beat makes it dim. */
    private static final List<List<LooseCubes.Mesh>> FLESH = new ArrayList<>();

    private MawRenderer() {
    }

    private static boolean full(ClientLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        return state.getRenderShape() == RenderShape.MODEL && state.isCollisionShapeFullBlock(level, pos);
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
            maws.add(new Maw(p, level));
        }
    }

    /** What each of its blocks is of: a slab's are the ground's own there, the clods of the column they lie over once shut. */
    private static void dress(Maw maw) {
        Jaws jaws = maw.made.join();
        Map<Long, List<LooseCubes.Mesh>> meshes = new HashMap<>();
        FLESH.clear();
        for (int pulse : new int[]{0, 2}) {
            FLESH.add(LooseCubes.meshes(maw.level, meshes, TremorBlocks.LAIR_VEIN.get().defaultBlockState().setValue(LairVeinBlock.PULSE, pulse), BlockPos.ZERO));
        }
        Map<Long, Integer> columns = new HashMap<>();
        for (int i = 0; i < maw.open.size(); i++) {
            columns.put(BlockPos.asLong(maw.open.get(i).getX(), 0, maw.open.get(i).getZ()), i);
        }
        maw.ground = new Ground[maw.open.size()];
        maw.laid = new double[Jaws.NUMBERS * jaws.pieces.size()];
        maw.grows = new int[jaws.pieces.size()];
        jaws.lay(SHUT, maw.laid);
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (Piece piece : jaws.pieces) {
            if (piece.cell() >= 0) {
                maw.ground[piece.cell()] = ground(maw.level, maw.open.get(piece.cell()));
            }
        }
        for (int i = 0; i < jaws.pieces.size(); i++) {
            Piece piece = jaws.pieces.get(i);
            maw.grows[i] = piece.cell();
            maw.looks.add(switch (piece.stuff()) {
                case GROUND -> {
                    if (piece.cell() >= 0) {
                        yield maw.ground[piece.cell()].top;
                    }
                    BlockState of = ground(maw, maw.laid[Jaws.NUMBERS * i], maw.laid[Jaws.NUMBERS * i + 2], piece.look(), at);
                    if (piece.look() == 0 && piece.size() > 0.6) {
                        int cell = columns.getOrDefault(BlockPos.asLong(at.getX(), 0, at.getZ()), -1);
                        maw.grows[i] = cell >= 0 && maw.ground[cell] != null ? cell : -1;
                    }
                    yield LooseCubes.meshes(maw.level, meshes, of, at);
                }
                case FLESH -> piece.look() == 0 ? LooseCubes.meshes(maw.level, meshes, TremorBlocks.LAIR_GRIP.get().defaultBlockState(), at)
                        : FLESH.get(piece.look() > 13 ? 1 : 0);
                case TOOTH -> LooseCubes.meshes(maw.level, meshes, TremorBlocks.DEPTH_TEETH.get(piece.look()).get().defaultBlockState(), at);
                case PLANT -> List.of();
            });
        }
        maw.jaws = jaws;
    }

    private static Ground ground(ClientLevel level, BlockPos at) {
        BlockState state = level.getBlockState(at), below = full(level, at.below()) ? level.getBlockState(at.below()) : state;
        List<Plant> plants = new ArrayList<>();
        for (int up = 1; up <= 2; up++) {
            BlockPos pos = at.above(up);
            BlockState plant = level.getBlockState(pos);
            if (!(plant.getBlock() instanceof BushBlock || plant.canBeReplaced()) || plant.isAir() || plant.hasBlockEntity() || !plant.getFluidState().isEmpty()) {
                break;
            }
            plants.add(new Plant(pos, plant, LooseCubes.there(level, plant, pos), plant.getOffset(level, pos)));
        }
        return new Ground(at, LooseCubes.there(level, state, at), LooseCubes.there(level, below, at.below()), plants);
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

    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        maws.removeIf(maw -> maw.level != mc.level || maw.after > AFTER);
        if (mc.isPaused()) {
            return;
        }
        for (Maw maw : maws) {
            maw.before = maw.now;
            if (maw.off ? maw.now < FLAT : maw.now > OVER) {
                maw.hide(false);
                maw.after++;
                continue;
            }
            maw.now += maw.off ? -1.5 : Math.max(0.2, Math.min(2, 1 + 0.1 * (maw.level.getGameTime() - maw.from - maw.now - 1)));
            if (maw.jaws == null && maw.made.isDone()) {
                dress(maw);
            }
            if (!maw.off) {
                happens(maw);
            }
            for (int i = 0; maw.jaws != null && i < maw.jaws.oil.length; i++) {
                if (maw.off ? maw.welled[i] > 0 : passes(maw, OVER - 20 - i)) {
                    pool(maw, i, maw.level.getGameTime());
                    maw.welled[i] = 0;
                } else if (!maw.off && passes(maw, maw.jaws.oil[i][3])) {
                    maw.welled[i] = maw.level.getGameTime();
                    pool(maw, i, -1);
                }
            }
        }
    }

    /** What is heard of it and what flies up. */
    private static void happens(Maw maw) {
        RandomSource random = maw.level.random;
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        if (maw.now >= FLAT - 1) {
            maw.hide(true);
        }
        if (passes(maw, 1)) {
            sound(maw, TremorSounds.RUMBLE.get(), 1, 0.55f);
        }
        if (passes(maw, FLAT + 3)) {
            sound(maw, TremorSounds.CRACK.get(), 0.6f, 0.8f);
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
        boolean swells = maw.now > FLAT && maw.now < STILL, comes = maw.now > STILL && maw.now < STILL + RISE, snaps = passes(maw, SHUT),
                sinks = maw.now > SHUT + STAND && maw.now < OVER - 2;
        for (int i = 0; i < (snaps ? 40 : comes ? 12 : sinks ? 6 : swells ? 3 : 0); i++) {
            double a = 2 * Math.PI * random.nextDouble(), r = snaps ? 2.5 * random.nextDouble() : Jaws.ROOT + 2.5 * random.nextDouble();
            double x = Math.cos(a) * r, z = Math.sin(a) * r;
            BlockState of = ground(maw, x, z, 0, at);
            maw.level.addParticle(new BlockParticleOption(ParticleTypes.BLOCK, of), maw.x + x, snaps ? maw.y + 4.8 - 0.3 * r : at.getY() + 1.1, maw.z + z,
                    0.1 * random.nextGaussian(), snaps ? 0.1 : (swells ? 0.05 : 0.2) + 0.3 * random.nextDouble(), 0.1 * random.nextGaussian());
            if (i % 6 == 0 && !snaps && (comes || random.nextInt(3) == 0)) {
                sound(maw, of.getSoundType().getBreakSound(), 0.8f, 0.5f + 0.2f * random.nextFloat());
            }
        }
    }

    private static boolean passes(Maw maw, double at) {
        return maw.before < at && maw.now >= at;
    }

    /** A pool of its oil: a swallow's ring so small that it is full. */
    private static void pool(Maw maw, int i, long recede) {
        double[] oil = maw.jaws.oil[i];
        SwallowRingPaint.accept(new TremorSwallowRingPayload(-maw.jaws.oil.length * maw.id - i - 1, maw.x + oil[0], maw.y, maw.z + oil[1], (float) oil[2], maw.welled[i], recede));
    }

    private static void sound(Maw maw, SoundEvent event, float volume, float pitch) {
        maw.level.playLocalSound(maw.x, maw.y + 1, maw.z, event, SoundSource.HOSTILE, volume, pitch, false);
    }

    public static void onCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        Minecraft mc = Minecraft.getInstance();
        double shake = 0, s = 0;
        for (Maw maw : maws) {
            double t = maw.at(event.getPartialTick()), since = t - SHUT + 1, swells = Mth.clamp((t - FLAT) / (STILL - FLAT), 0, 1);
            double here = SWELLS * swells * (1 - Jaws.open(t)) + Jaws.open(t) * (1 - Jaws.open(t)) * 4 * COMES + (since > 0 && !maw.off ? SNAPS * Math.exp(-since / 5) : 0);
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
        float partialTick = event.getPartialTick();
        // 1.20.1: the camera's turn is in the event's pose, not in the matrix things are drawn by.
        PoseStack view = RenderSystem.getModelViewStack();
        view.pushPose();
        view.last().pose().set(event.getPoseStack().last().pose());
        RenderSystem.applyModelViewMatrix();
        MultiBufferSource.BufferSource buffers = DeformationRenderer.buffers();
        VertexConsumer solid = buffers.getBuffer(RenderType.solid()), cutout = buffers.getBuffer(RenderType.cutoutMipped());
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        double[] m = new double[9];
        for (Maw maw : maws) {
            double t = maw.at(partialTick);
            if (maw.level != Minecraft.getInstance().level || maw.jaws == null || t < FLAT - 1 && !maw.hidden) {
                continue;
            }
            maw.jaws.lay(Math.min(t, OVER), maw.laid);
            double off = cam.distanceTo(new Vec3(maw.x, maw.y, maw.z)), lift = LIFT * Math.max(1, off / LIFT_DISTANCE), beats = (t - STILL) % BEATS * BEAT;
            double lit = off > Jaws.ROOT ? 1 : 1 - (1 - INSIDE) * Math.max(0, Math.min(1, (t - SHUT + SNAP / 2.0) / DARKENS));
            int middle = LevelRenderer.getLightColor(maw.level, at.set(Math.floor(maw.x), Math.floor(maw.y + 1), Math.floor(maw.z)));
            for (int i = 0; i < maw.looks.size(); i++) {
                int o = Jaws.NUMBERS * i;
                Piece piece = maw.jaws.pieces.get(i);
                double y = maw.y + maw.laid[o + 1], size = piece.size();
                if (y + size < maw.y - 2.5) {
                    continue; // deep in the ground
                }
                double x = maw.x + maw.laid[o], z = maw.z + maw.laid[o + 2];
                System.arraycopy(maw.laid, o + 3, m, 0, 9);
                Cell cell = piece.cell() < 0 ? null : maw.cells.get(piece.cell());
                at.set(Math.floor(x), Math.floor(Math.max(y, maw.y + (cell == null ? 1 : cell.top() + 0.5))), Math.floor(z));
                int light = maw.level.getBlockState(at).isSolidRender(maw.level, at) ? middle : LevelRenderer.getLightColor(maw.level, at);
                int sky = light >> 20 & 15, block = light >> 4 & 15;
                if (piece.stuff() == Stuff.GROUND) {
                    boolean moved = cell == null || Math.abs(maw.laid[o + 1] + 0.5 - cell.top()) + Math.abs(1 - m[4]) > 1e-6;
                    if (cell != null && moved) { // bare earth is seen where the slab was
                        Ground g = maw.ground[piece.cell()];
                        LooseCubes.cube(solid, cutout, g.bare, g.at.getX() + 0.5 - cam.x, g.at.getY() + 0.5 - cam.y, g.at.getZ() + 0.5 - cam.z, 1 + lift, SQUARE, sky, block, 1, 1);
                    }
                    if (moved) {
                        LooseCubes.cube(solid, cutout, maw.looks.get(i), x - cam.x, y - cam.y, z - cam.z, cell == null ? size : 1 + 4 * lift, m, sky, block, 1, 1);
                    }
                } else if (piece.stuff() != Stuff.PLANT) {
                    boolean beat = piece.stuff() == Stuff.FLESH && piece.look() > 0 && Math.abs(Jaws.HIGH - piece.a() - beats) < BROAD;
                    double here = piece.stuff() == Stuff.TOOTH && piece.b() >= 0 ? 1 : lit; // the claws stay out in the day
                    LooseCubes.cube(solid, cutout, beat ? FLESH.get(1) : maw.looks.get(i), x - cam.x, y - cam.y, z - cam.z, size, m,
                            (int) Math.round(sky * here), (int) Math.round(block * here), 1, 1);
                }
                List<Plant> plants = maw.grows[i] < 0 ? List.of() : maw.ground[maw.grows[i]].plants;
                for (int up = 0; up < plants.size(); up++) {
                    Plant plant = plants.get(up);
                    double a = plant.off.x * size, b = (plant.off.y + up + (piece.stuff() == Stuff.PLANT ? 0 : 1)) * size, c = plant.off.z * size;
                    ShaderPack.ofBlock(cutout, plant.state);
                    LooseCubes.cube(solid, cutout, plant.look, x + m[0] * a + m[1] * b + m[2] * c - cam.x, y + m[3] * a + m[4] * b + m[5] * c - cam.y,
                            z + m[6] * a + m[7] * b + m[8] * c - cam.z, size, m, sky, block, 1, 1);
                    ShaderPack.ofBlock(cutout, null);
                }
            }
        }
        buffers.endBatch(RenderType.solid());
        buffers.endBatch(RenderType.cutoutMipped());
        view.popPose();
        RenderSystem.applyModelViewMatrix();
    }

    private static final double[] SQUARE = {1, 0, 0, 0, 1, 0, 0, 0, 1};
}
