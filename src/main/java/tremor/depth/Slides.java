package tremor.depth;

import net.minecraftforge.event.TickEvent;
import java.util.ArrayList;
import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Display;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import tremor.Tremor;
import tremor.entity.PerchBuild;

/**
 * Blocks sliding into place out of the wall beside them, as the world lair's closing does ({@link PerchBuild}'s
 * displays): the Depth's cave closing behind the player once they are out of the tunnels, and any block they break
 * there, or in the shaft they come up in on the wasteland's shore, filled back at once (the creature that closed the
 * way swallows their digging). A slide's display starts whole inside the wall it comes out of, smaller and a little
 * turned, so nothing of it shows at first; it swells out into its cell, most of the way fast, then settling; there its
 * block is laid under it and the display is kept over it a few ticks, a hair bigger (a client draws the block once its
 * section is rebuilt), then goes. A closing block is never laid where a player stands, nor within {@link #ROOM} of
 * them (a spectator, who goes through blocks, is no matter): it goes back into its wall, and its cell is free to be closed again. A block broken is held by a barrier at once (nobody falls into its hole
 * or steps into it), and comes back in one of two looks for the owner to compare ({@code /tremor depth refill}):
 * {@link Look#SMOOTH} slides it back; {@link Look#HUNT} slides it back running through other blocks' looks, quick at
 * first and slowing until it finds its own.
 */
public final class Slides {
    /** How a block broken after the tunnels comes back. */
    public enum Look { SMOOTH, HUNT }

    /** The look of the refill ({@code /tremor depth refill smooth|hunt}). */
    public static Look refill = Look.HUNT; // the owner, 2026-11-21: the hunt looks better
    /** Its display stays this long over the block laid under it. */
    static final int HOLD = 6;
    /** How long a refill slides back in, by its look (ticks). */
    static final int SMOOTH_TICKS = 12, HUNT_TICKS = 26;
    /** In the hunt, its own block is found this far into the slide (ticks); before, another look every 1, 2, 3... */
    static final int FOUND = 19;
    /**
     * A closing block is not laid within this much of a player (blocks): the client moves its player a tick or two
     * before the server hears of it, so one who jumped or ran into a block still swelling in was inside it on their
     * screen while the server had them just outside, and it was laid into them (the owner, 2026-12-19: «когда ты
     * запрыгиваешь в блоки в момент анимации поставки ... блок который спереди уже начал проигрывать анимацию -
     * ставиться»); a sprint-jump goes some 0.3 a tick across and 0.4 up.
     */
    static final double ROOM = 0.6;
    /** Flags of a block laid: told to the clients, no neighbour's shape changed for it. */
    static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    private static final class Slide {
        final ServerLevel level;
        final BlockPos pos;
        final BlockState state;
        final Display.BlockDisplay shown;
        /** Its offset into the wall, its size, its turning axis (x, z) and angle there. */
        final float[] start;
        final int ticks;
        final boolean refill, hunt;
        int t = -1;
        /** The look it shows now (the hunt's), and when it last changed. */
        BlockState looks;
        int changed;

        Slide(ServerLevel level, BlockPos pos, BlockState state, Display.BlockDisplay shown, float[] start, int ticks,
              boolean refill, boolean hunt) {
            this.level = level;
            this.pos = pos;
            this.state = state;
            this.shown = shown;
            this.start = start;
            this.ticks = ticks;
            this.refill = refill;
            this.hunt = hunt;
            looks = state;
        }
    }

    private static final List<Slide> SLIDES = new ArrayList<>();
    /** The looks the hunt runs through: the game's whole opaque blocks, no block of this mod (built once). */
    private static List<BlockState> looks;

    private Slides() {
    }

    /**
     * The block {@code state} closes the cell {@code pos}, swelling into it out of the wall on its {@code from} side
     * over {@code ticks}. False if something already slides into that cell.
     */
    public static boolean close(ServerLevel level, BlockPos pos, BlockState state, Direction from, int ticks) {
        if (busy(level, pos)) {
            return false;
        }
        SLIDES.add(new Slide(level, pos.immutable(), state, display(level, pos, state, from), start(pos, from), ticks,
                false, false));
        return true;
    }

    /** Whether a block slides into the cell {@code pos} now. */
    public static boolean busy(ServerLevel level, BlockPos pos) {
        for (Slide s : SLIDES) {
            if (s.level == level && s.pos.equals(pos)) {
                return true;
            }
        }
        return false;
    }

    /**
     * The block {@code state} just broken at {@code pos} comes back at once: a barrier holds the cell meanwhile, and
     * it slides back out of the wall behind it as seen from {@code eye} (or out of whatever wall is beside it), in the
     * look of the day.
     */
    public static void refill(ServerLevel level, BlockPos pos, BlockState state, Vec3 eye) {
        level.setBlock(pos, Blocks.BARRIER.defaultBlockState(), FLAGS);
        Vec3 away = Vec3.atCenterOf(pos).subtract(eye);
        Direction from = null;
        double best = -2;
        for (Direction d : Direction.values()) {
            BlockPos n = pos.relative(d);
            if (!solid(level, n)) {
                continue;
            }
            double along = (d.getStepX() * away.x + d.getStepY() * away.y + d.getStepZ() * away.z) / Math.max(1e-6, away.length());
            if (along > best) {
                best = along;
                from = d;
            }
        }
        boolean hunt = refill == Look.HUNT;
        Slide s = new Slide(level, pos.immutable(), state, display(level, pos, state, from), start(pos, from),
                hunt ? HUNT_TICKS : SMOOTH_TICKS, true, hunt);
        SLIDES.add(s);
        Tremor.LOGGER.info("slides: {} broken at {} {} {} comes back ({})", BuiltInRegistries.BLOCK.getKey(state.getBlock()),
                pos.getX(), pos.getY(), pos.getZ(), hunt ? "hunt" : "smooth");
    }

    /**
     * As {@link #refill}, but nothing slides in: the barrier holds the cell and the block is laid {@code ticks} on, heard
     * laid; how it comes back is the clients' to draw (a world lair's vines).
     */
    public static void hold(ServerLevel level, BlockPos pos, BlockState state, int ticks) {
        level.setBlock(pos, Blocks.BARRIER.defaultBlockState(), FLAGS);
        SLIDES.add(new Slide(level, pos.immutable(), state, null, null, ticks, true, false));
        Tremor.LOGGER.info("slides: {} broken at {} {} {} comes back (held)", BuiltInRegistries.BLOCK.getKey(state.getBlock()),
                pos.getX(), pos.getY(), pos.getZ());
    }

    /**
     * A block broken where the creature swallows digging (the Depth's cave and its shaft once out of the tunnels, the
     * shaft on the shore) comes back at once ({@link #refill}): the break is turned into the barrier and the slide,
     * nothing dropped. A cell coming back keeps its barrier. A block holding things is left to break as ever.
     */
    public static void onBlockBreak(net.minecraftforge.event.level.BlockEvent.BreakEvent broken) {
        if (!(broken.getLevel() instanceof ServerLevel level) || !(broken.getPlayer() instanceof ServerPlayer player)
                || player.isSpectator()) {
            return;
        }
        BlockPos pos = broken.getPos();
        if (busy(level, pos)) {
            broken.setCanceled(true);
            return;
        }
        if (!broken.getState().hasBlockEntity() // a cache or a barrel keeps what is in it: it breaks as ever
                && (Depth.swallows(level, pos) || tremor.wasteland.BellyEnding.swallows(level, pos))) {
            broken.setCanceled(true);
            refill(level, pos, broken.getState(), player.getEyePosition());
        }
    }

    /** Whether a closing block may go into a cell holding {@code here}: air, water, the oil, or a lamp's light. */
    public static boolean open(BlockState here) {
        return here.isAir() || here.is(Blocks.LIGHT) || !here.getFluidState().isEmpty();
    }

    /** Whether the block at {@code pos} is a wall a slide may come out of: whole, solid, nothing kept in it. */
    static boolean solid(ServerLevel level, BlockPos pos) {
        BlockState there = level.getBlockState(pos);
        return !there.isAir() && there.getFluidState().isEmpty() && !there.hasBlockEntity() && !there.is(Blocks.BARRIER)
                && there.isCollisionShapeFullBlock(level, pos);
    }

    /** Where a slide out of the {@code from} side starts: whole inside that wall, smaller, a little turned. */
    private static float[] start(BlockPos pos, Direction from) {
        float size = 0.7F, out = from == null ? 0 : 0.6F + size / 2;
        double axis = 2 * Math.PI * unit(pos, 1), angle = 0.24 * unit(pos, 2) - 0.12;
        int fx = from == null ? 0 : from.getStepX(), fy = from == null ? 0 : from.getStepY(), fz = from == null ? 0 : from.getStepZ();
        return new float[]{fx * out, fy * out, fz * out, from == null ? 0.05F : size, (float) Math.cos(axis),
                (float) Math.sin(axis), (float) angle};
    }

    /** The slide's display, at its start, in the cell's light as it is now (once its block is laid, the cell has none). */
    private static Display.BlockDisplay display(ServerLevel level, BlockPos pos, BlockState state, Direction from) {
        float[] f = start(pos, from);
        Display.BlockDisplay shown = PerchBuild.made(level, state, pos, 0, 0, 0);
        PerchBuild.move(shown, f[0], f[1], f[2], f[4], f[5], f[6], f[3], 0);
        CompoundTag tag = shown.saveWithoutId(new CompoundTag()), lit = new CompoundTag();
        lit.putInt("block", light(level, pos, LightLayer.BLOCK));
        lit.putInt("sky", light(level, pos, LightLayer.SKY));
        tag.put("brightness", lit);
        shown.load(tag);
        return PerchBuild.join(shown);
    }

    /** The cell's light, or the strongest beside it less one (a cell just broken has none of its own yet). */
    private static int light(ServerLevel level, BlockPos pos, LightLayer layer) {
        int most = level.getBrightness(layer, pos);
        for (Direction d : Direction.values()) {
            most = Math.max(most, level.getBrightness(layer, pos.relative(d)) - 1);
        }
        return most;
    }

    /** Each tick: every slide on. */
    public static void onServerTick(TickEvent.ServerTickEvent tick) {
        if (tick.phase != TickEvent.Phase.END) {
            return;
        }
        SLIDES.removeIf(Slides::step);
    }

    /** One tick of a slide; true once it is over. */
    private static boolean step(Slide s) {
        if (s.shown == null) { // held only (hold): its block laid when a slide's would be
            if (++s.t == 1 + s.ticks && s.level.getBlockState(s.pos).is(Blocks.BARRIER)) {
                s.level.setBlock(s.pos, s.state, FLAGS);
                s.level.playSound(null, s.pos, s.state.getSoundType().getPlaceSound(), SoundSource.BLOCKS, 0.8F, 0.6F);
            }
            return s.t >= 1 + s.ticks;
        }
        if (s.shown.isRemoved()) {
            if (s.refill && s.level.getBlockState(s.pos).is(Blocks.BARRIER)) {
                s.level.setBlock(s.pos, s.state, FLAGS); // its display was taken away: the block all the same
            }
            return true;
        }
        s.t++;
        float[] f = s.start;
        int fast = s.ticks * 3 / 5;
        if (s.t == 0 && (s.refill || s.level.random.nextInt(4) == 0)) {
            s.level.playSound(null, s.pos, s.state.getSoundType().getPlaceSound(), SoundSource.BLOCKS, 0.8F, 0.6F);
        }
        if (s.t == 1) {
            PerchBuild.move(s.shown, f[0] * 0.15F, f[1] * 0.15F, f[2] * 0.15F, f[4], f[5], f[6] * 0.15F,
                    f[3] + (1.004F - f[3]) * 0.85F, fast);
        } else if (s.t == 1 + fast) {
            PerchBuild.move(s.shown, 0, 0, 0, f[4], f[5], 0, 1.004F, s.ticks - fast);
        }
        if (s.hunt && s.t < s.ticks) {
            hunt(s);
        }
        if (s.t == 1 + s.ticks) {
            BlockState here = s.level.getBlockState(s.pos);
            boolean free = s.level.getEntitiesOfClass(ServerPlayer.class, new AABB(s.pos).inflate(ROOM),
                    p -> !p.isSpectator()).isEmpty();
            if (s.refill && here.is(Blocks.BARRIER)) {
                s.level.setBlock(s.pos, s.state, FLAGS); // the barrier kept everyone out of it
            } else if (!s.refill && free && open(here)) {
                s.level.setBlock(s.pos, s.state, FLAGS);
            } else if (!s.refill) {
                PerchBuild.move(s.shown, f[0], f[1], f[2], f[4], f[5], f[6], f[3], HOLD); // somebody stands there
            }
        } else if (s.t >= 1 + s.ticks + HOLD) {
            s.shown.discard();
            return true;
        }
        return false;
    }

    /**
     * The hunt: the display runs through other blocks' looks, a new one every tick at first, then every two, three
     * and more ticks, until at {@link #FOUND} it shows its own and keeps it.
     */
    private static void hunt(Slide s) {
        BlockState want;
        if (s.t >= FOUND) {
            want = s.state;
        } else {
            int every = 1 + s.t * s.t / 60; // 1 to 6 ticks a look
            if (s.t - s.changed < every && s.t > 0) {
                return;
            }
            List<BlockState> pool = looks();
            want = pool.isEmpty() ? s.state : pool.get(s.level.random.nextInt(pool.size()));
        }
        if (want != s.looks) {
            s.looks = want;
            s.changed = s.t;
            CompoundTag tag = s.shown.saveWithoutId(new CompoundTag());
            tag.put("block_state", NbtUtils.writeBlockState(want));
            s.shown.load(tag);
        }
    }

    /** The game's whole opaque blocks drawn by a model, nothing with contents or a fluid, none of this mod's, not grass. */
    static List<BlockState> looks() {
        if (looks == null) {
            List<BlockState> all = new ArrayList<>();
            for (Block block : BuiltInRegistries.BLOCK) {
                BlockState state = block.defaultBlockState();
                if (state.isAir() || !state.getFluidState().isEmpty() || state.hasBlockEntity()
                        || Tremor.MODID.equals(BuiltInRegistries.BLOCK.getKey(block).getNamespace())
                        || state.getRenderShape() != RenderShape.MODEL || state.is(Blocks.GRASS_BLOCK)
                        || !state.isSolidRender(EmptyBlockGetter.INSTANCE, BlockPos.ZERO)
                        || !Block.isShapeFullBlock(state.getShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO))) {
                    continue;
                }
                all.add(state);
            }
            looks = List.copyOf(all);
        }
        return looks;
    }

    /**
     * The slides in {@code level} at the cells {@code where} says are dropped: their displays go, and a cell a barrier
     * holds gets its block at once.
     */
    public static void drop(ServerLevel level, java.util.function.Predicate<BlockPos> where) {
        SLIDES.removeIf(s -> s.level == level && where.test(s.pos) && drop(s));
    }

    private static boolean drop(Slide s) {
        if (s.shown != null) {
            s.shown.discard();
        }
        if (s.refill && s.level.getBlockState(s.pos).is(Blocks.BARRIER)) {
            s.level.setBlock(s.pos, s.state, FLAGS);
        }
        return true;
    }

    public static void onServerStopped(net.minecraftforge.event.server.ServerStoppedEvent stopped) {
        SLIDES.clear(); // each place dropped its own slides as it was put back (the Depth's runs, the shore)
    }

    /** A number 0..1 of its own for a cell and {@code salt}. */
    private static double unit(BlockPos pos, long salt) {
        return (tremor.core.math.SeedMix.of(salt, pos.asLong()) >>> 11) * 0x1.0p-53;
    }
}
