package tremor.lair;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gameevent.GameEvent;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import tremor.block.LairVeinBlock;
import tremor.block.TremorBlocks;
import tremor.core.lair.LairShape;
import tremor.depth.Slides;
import tremor.lair.WorldLairData.Lair;
import tremor.network.TremorLairPayload;
import tremor.sound.TremorSounds;

/**
 * The heart's cave of a world lair mends itself while the lair is alive (the owner, 2026-11-21: a stone claw hung in the
 * air once the floor under it was dug away): a block a player breaks of its floor, walls or roof (one block deep round
 * its air) or of its socket comes back at once, as at the Depth's way out (a barrier holds the cell meanwhile, the block
 * slides back in hunting for its look; with the experimental vine mending, {@link #regrow}, vine fills it, its walls
 * first, and turns into it, {@link #MEND_TICKS} later), and nothing is dropped. Heard as a block broken all
 * the same. Asleep, in its raid, on its way out and while it closes; a spent lair is dug as any ground is (its stone
 * claws crumble instead: {@link WorldLairs#crumble}). So does the floor under each cave's main nest (its top block within
 * {@link tremor.core.lair.MainNest#UNDER} of its middle: its tulip, roots and strands lie on it; the owner, 2026-12-06).
 * The rest of the passages, the other caves and the mouth break as ever, and so does what a player brought into the
 * cave, anything holding things, and the lair's heart.
 */
public final class LairMend {
    /**
     * How long a block broken here is held before it is laid again (ticks): a short pause, then the vine over its walls
     * and its open faces, each slow enough to be seen (the owner, 2026-11-28: «слишком быстро получается внутренность
     * заполняется и игрок даже не видит этого, наверное нужно микро кулдаун»; it was a slide's 26).
     */
    static final int MEND_TICKS = 42;

    private LairMend() {
    }

    static void register(IEventBus game) {
        game.addListener(LairMend::onBlockBreak);
        game.addListener(LairMend::onExplosion);
        game.addListener(LairMend::onPiston);
        game.addListener(LairMend::onServerStopping);
    }

    private static void onBlockBreak(BlockEvent.BreakEvent broken) {
        if (!(broken.getLevel() instanceof ServerLevel level) || !(broken.getPlayer() instanceof ServerPlayer player)
                || player.isSpectator()) {
            return;
        }
        BlockPos pos = broken.getPos();
        BlockState state = broken.getState();
        // A sleeper's knot is the creature's too, wherever it lies (the owner: digging one grows back and wakes it).
        SleeperEntity knot = WorldLairs.natural(state) ? WorldLairs.knot(level, pos) : null;
        if (knot == null && !swallows(level, pos, state)) {
            return;
        }
        broken.setCanceled(true);
        if (knot != null) {
            WorldLairs.dug(level, knot, player); // it wakes before anything else hears the digging
        }
        level.gameEvent(GameEvent.BLOCK_DESTROY, pos, GameEvent.Context.of(player, state)); // its sleepers hear it
        regrow(level, pos, state, player.getEyePosition());
    }

    /**
     * A block the lair guards, broken out (a pickaxe, an explosion, a stalactite's fall), comes back at once, sliding in
     * from beside it ({@link Slides#refill}). With the experimental vine mending ({@code worldLair.vineMending}, off by
     * default; the owner, 2026-11-28 night: the psychosis stays the default till the vine is light and finished): held
     * ({@link Slides#hold}) {@link #MEND_TICKS} ticks and drawn by the clients near as the living thing's own mending (the owner,
     * 2026-11-28: vine fills it pixel by pixel as oil spreads, its walls first, then turns into the block;
     * {@code tremor.client.lair.MendVines}), heard as wet flesh growing shut; the socket's flesh dark (a beat's flash it
     * was broken in would never go out).
     */
    public static void regrow(ServerLevel level, BlockPos pos, BlockState state, net.minecraft.world.phys.Vec3 from) {
        BlockState back = state.is(TremorBlocks.LAIR_VEIN.get()) && state.getValue(LairVeinBlock.PULSE)
                != LairVeinBlock.TORN ? state.setValue(LairVeinBlock.PULSE, 0) : state;
        boolean vine = tremor.config.TremorConfig.COMMON.worldLair.vineMending.get();
        // Told either way: the clients lay the lair's oil on in the hole while it is held (the owner, 2026-11-28).
        PacketDistributor.sendToPlayersNear(level, null, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, 64,
                TremorLairPayload.mend(pos, vine));
        if (!vine) {
            Slides.refill(level, pos, back, from); // as ever: it slides back in from beside it, hunting for its look
            return;
        }
        level.playSound(null, pos, TremorSounds.GRIP_MEND.get(), SoundSource.HOSTILE, 0.9F,
                0.85F + 0.3F * level.random.nextFloat());
        Slides.hold(level, pos, back, MEND_TICKS);
    }

    /**
     * What a player cannot break here an explosion breaks as any, but it comes back at once as after a pickaxe (the
     * owner, 2026-11-24: creepers and TNT blew away what he could not dig and the nests, the heart and its grip hung in
     * the air; then: let it blow, and the blocks come back by themselves): nothing of it drops.
     */
    private static void onExplosion(net.neoforged.neoforge.event.level.ExplosionEvent.Detonate detonate) {
        if (detonate.getLevel() instanceof ServerLevel level) {
            net.minecraft.world.phys.Vec3 from = detonate.getExplosion().center();
            detonate.getAffectedBlocks().removeIf(pos -> {
                BlockState state = level.getBlockState(pos);
                if (!guarded(level, pos, state)) {
                    return false;
                }
                regrow(level, pos, state, from);
                return true;
            });
        }
    }

    /** ...nor does a piston push or pull it (or break it in passing): the piston does not move at all. */
    private static void onPiston(net.neoforged.neoforge.event.level.PistonEvent.Pre pre) {
        net.minecraft.world.level.block.piston.PistonStructureResolver moves = pre.getStructureHelper();
        if (!(pre.getLevel() instanceof ServerLevel level) || moves == null || !moves.resolve()) {
            return;
        }
        for (java.util.List<BlockPos> part : java.util.List.of(moves.getToPush(), moves.getToDestroy())) {
            for (BlockPos pos : part) {
                if (guarded(level, pos, level.getBlockState(pos))) {
                    pre.setCanceled(true);
                    return;
                }
            }
        }
    }

    /** Whether nothing may break or move the block of {@code state} at {@code pos}: a sleeper's knot, a heart's cave's own. */
    public static boolean guarded(ServerLevel level, BlockPos pos, BlockState state) {
        return WorldLairs.natural(state) && WorldLairs.knot(level, pos) != null || swallows(level, pos, state);
    }

    /** Before the levels are saved: a block still coming back is laid at once (no barrier is left in a cave). */
    private static void onServerStopping(ServerStoppingEvent stopping) {
        for (ServerLevel level : stopping.getServer().getAllLevels()) {
            Slides.drop(level, pos -> in(level, pos, true, false) || in(level, pos, false, false)
                    || WorldLairs.knot(level, pos) != null);
        }
    }

    /**
     * Whether a block of {@code state} broken at {@code pos} is a heart's cave's own: of its ground, the ground's own
     * stuff ({@link WorldLairs#natural}); in its air, only its socket's rock (the ground's own, or the oiled stone of a
     * lair made before) and flesh where the socket stands, anything else there was brought (or laid by its closing).
     */
    static boolean swallows(ServerLevel level, BlockPos pos, BlockState state) {
        return WorldLairs.natural(state) && in(level, pos, true, true) || (WorldLairs.natural(state)
                || state.is(TremorBlocks.OILED_STONE.get()) || state.is(TremorBlocks.LAIR_VEIN.get()))
                && in(level, pos, false, true);
    }

    /**
     * Whether {@code pos} is of the heart's cave of a formed lair ({@code alive}: of one alive, not spent): of its ground
     * or the floor under a main nest ({@code ground}), else of its socket's blocks.
     */
    private static boolean in(ServerLevel level, BlockPos pos, boolean ground, boolean alive) {
        for (Lair lair : WorldLairData.get(level).lairs()) {
            if (!lair.formed || alive && !WorldLairs.alive(level, lair)) {
                continue;
            }
            int[] box = WorldLairs.outlineNow(lair);
            int x = pos.getX() - lair.x, y = pos.getY() - lair.y, z = pos.getZ() - lair.z;
            // Its cave's ground (a block deep) and its socket lie within a block of the box of its air: a block broken,
            // blown up or pushed anywhere else in the world is not looked at (it had every lair's grip and socket worked
            // out anew, each time), nor its shape worked out for it.
            if (x < box[0] - 1 || x > box[3] + 1 || y < box[1] - 1 || y > box[4] + 1 || z < box[2] - 1 || z > box[5] + 1) {
                continue;
            }
            LairShape shape = WorldLairs.shape(lair);
            if (ground ? shape.heartGround(x, y, z) || tremor.core.lair.MainNest.under(shape, x, y, z)
                    : socket(lair, shape).contains(LairShape.key(x, y, z))) {
                return true;
            }
        }
        return false;
    }

    /** The blocks of {@code lair}'s socket ({@link tremor.core.lair.Grip#socket}), worked out once a lair. */
    private static java.util.Set<Long> socket(Lair lair, LairShape shape) {
        if (lair.socket == null) {
            lair.socket = tremor.core.lair.Grip.socket(shape, lair.seed);
        }
        return lair.socket;
    }
}
