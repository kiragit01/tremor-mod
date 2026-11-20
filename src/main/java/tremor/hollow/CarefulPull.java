package tremor.hollow;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import tremor.Tremor;
import tremor.block.RubbleCacheBlockEntity;
import tremor.block.TremorBlocks;
import tremor.hollow.level.Complications;
import tremor.network.TremorCachePullPayload;

/**
 * MOCK, easy to remove (the owner's idea, 2026-11-20: hold and pull something out carefully, "cuts along a seam",
 * while panic presses; to be tried by his hands): with {@code /tremor hollow caches careful} a cache
 * ({@code tremor:rubble_cache}) is not broken but pulled out. The player holds use on it; a seam ({@link Seam})
 * crawls raggedly across the face they hold it by, one for each of four stages, shown on the block by vanilla's
 * breaking cracks; the crosshair must be kept on the end of the cut (the client kicks the aim a little at each beat
 * of the heart, the server never moves the view). Off it more than about a third of a second is a slip: a tearing
 * sound, which is noise as a block broken is (it wakes sleepers, closes the dark, is heard by tremors), and a stage
 * lost. Four stages done: the cache breaks open and the things come out (out of the belly, as when broken). Letting go
 * of use ends the pull and its progress. Server thread only.
 */
public final class CarefulPull {
    /**
     * Use not repeated on the cache for this long ends the pull (vanilla repeats a held use every 4 ticks, but only
     * while the crosshair is on the block): longer than a slip takes, so that a look off the block is a slip.
     */
    private static final int LET_GO_TICKS = 16;
    /** The aim the server knows lags the client by about this much (ticks). */
    private static final int LAG_TICKS = 2;

    private static final class Pull {
        final BlockPos pos;
        final Direction face;
        final long seed;
        int stage;
        long stageStart;
        long lastUse;
        int off;

        Pull(BlockPos pos, Direction face, long seed, long now) {
            this.pos = pos;
            this.face = face;
            this.seed = seed;
            this.stageStart = now;
            this.lastUse = now;
        }
    }

    private static final Map<UUID, Pull> PULLS = new HashMap<>();
    /** Debug, for films: the client steers the aim itself along the seam and slips once. */
    private static boolean autopilot;

    public static void autopilot(boolean on) {
        autopilot = on;
    }

    private CarefulPull() {
    }

    private static boolean isCache(ServerLevel level, BlockPos pos) {
        return level.getBlockState(pos).is(TremorBlocks.RUBBLE_CACHE.get());
    }

    /** Use held on a cache, in careful mode: the pull starts, or goes on. */
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (!Complications.careful() || !(event.getEntity() instanceof ServerPlayer player)
                || !(player.level() instanceof ServerLevel level) || !isCache(level, event.getPos())) {
            return;
        }
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
        long now = level.getGameTime();
        Pull pull = PULLS.get(player.getUUID());
        if (pull != null && pull.pos.equals(event.getPos())) {
            pull.lastUse = now;
            return;
        }
        pull = new Pull(event.getPos().immutable(), event.getFace() == null ? Direction.UP : event.getFace(),
                level.getRandom().nextLong(), now);
        PULLS.put(player.getUUID(), pull);
        send(player, pull, true);
        Tremor.LOGGER.info("Careful pull: {} begins at {} by its {} face", player.getGameProfile().getName(),
                pull.pos.toShortString(), pull.face.getName());
    }

    /** In careful mode a cache is not broken, only pulled. */
    public static void onBreakSpeed(PlayerEvent.BreakSpeed event) {
        if (Complications.careful() && event.getState().is(TremorBlocks.RUBBLE_CACHE.get())) {
            event.setNewSpeed(0);
        }
    }

    /** Each tick of a player pulling: the cut goes on, the aim is checked, a stage is won or lost. */
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !(player.level() instanceof ServerLevel level)) {
            return;
        }
        Pull pull = PULLS.get(player.getUUID());
        if (pull == null) {
            return;
        }
        long now = level.getGameTime();
        if (!isCache(level, pull.pos) || now - pull.lastUse > LET_GO_TICKS
                || player.distanceToSqr(Vec3.atCenterOf(pull.pos)) > 36) {
            end(player, level, pull, "let go at stage " + pull.stage);
            return;
        }
        double share = (now - pull.stageStart) / (double) Seam.STAGE_TICKS;
        if (share >= 1) {
            pull.stage++;
            if (pull.stage >= Seam.STAGES) {
                end(player, level, pull, "done");
                level.destroyBlock(pull.pos, false, player); // it spills what it holds
                return;
            }
            pull.stageStart = now;
            pull.off = 0;
            cracks(level, pull);
            send(player, pull, true);
            return;
        }
        if (share < 0) {
            return; // the pause after a slip
        }
        int[] rows = Seam.rows(pull.seed, pull.stage);
        double[] head = Seam.head(rows, pull.stage, (now - LAG_TICKS - pull.stageStart) / (double) Seam.STAGE_TICKS);
        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getLookAngle();
        double[] aim = Seam.aim(pull.pos.getX(), pull.pos.getY(), pull.pos.getZ(), pull.face.get3DDataValue(),
                new double[] {eye.x, eye.y, eye.z},
                new double[] {look.x, look.y, look.z});
        boolean on = aim != null && Math.hypot(aim[0] - head[0], aim[1] - head[1]) <= Seam.TOLERANCE;
        pull.off = on ? 0 : pull.off + 1;
        if (pull.off > Seam.OFF_TICKS) {
            slip(player, level, pull, now);
        }
    }

    /** Off the seam too long: it tears (noise), a stage is lost, the cut starts again in a moment. */
    private static void slip(ServerPlayer player, ServerLevel level, Pull pull, long now) {
        pull.stage = Math.max(0, pull.stage - 1);
        pull.stageStart = now + Seam.SLIP_PAUSE;
        pull.off = 0;
        Vec3 at = Vec3.atCenterOf(pull.pos);
        level.playSound(null, at.x, at.y, at.z, SoundEvents.SUSPICIOUS_GRAVEL_BREAK, SoundSource.BLOCKS, 1.2f, 0.55f);
        level.playSound(null, at.x, at.y, at.z, SoundEvents.WOOL_BREAK, SoundSource.BLOCKS, 1.0f, 0.5f);
        level.gameEvent(GameEvent.BLOCK_DESTROY, pull.pos, GameEvent.Context.of(player)); // heard as a block broken
        cracks(level, pull);
        send(player, pull, true);
        Tremor.LOGGER.info("Careful pull: {} slipped at {}, back to stage {}", player.getGameProfile().getName(),
                pull.pos.toShortString(), pull.stage);
    }

    private static void end(ServerPlayer player, ServerLevel level, Pull pull, String why) {
        PULLS.remove(player.getUUID());
        level.destroyBlockProgress(crackId(pull), pull.pos, -1);
        send(player, pull, false);
        Tremor.LOGGER.info("Careful pull: {} at {}: {}", player.getGameProfile().getName(), pull.pos.toShortString(),
                why);
    }

    private static void cracks(ServerLevel level, Pull pull) {
        level.destroyBlockProgress(crackId(pull), pull.pos, pull.stage == 0 ? -1 : pull.stage * 2 + 1);
    }

    /** The cracks' own breaker id, apart from any player's mining. */
    private static int crackId(Pull pull) {
        return 0x7A000000 ^ pull.pos.hashCode();
    }

    private static void send(ServerPlayer player, Pull pull, boolean active) {
        PacketDistributor.sendToPlayer(player, new TremorCachePullPayload(active, pull.pos, pull.face.get3DDataValue(),
                pull.seed, pull.stage, pull.stageStart, autopilot));
    }

    /** {@code /tremor hollow cache here}: a cache with a few test things two blocks in front of {@code player}. */
    public static BlockPos placeTestCache(ServerPlayer player) {
        BlockPos at = player.blockPosition().relative(player.getDirection(), 2);
        ServerLevel level = player.serverLevel();
        level.setBlock(at, TremorBlocks.RUBBLE_CACHE.get().defaultBlockState(), Block.UPDATE_ALL);
        if (level.getBlockEntity(at) instanceof RubbleCacheBlockEntity cache) {
            cache.add(List.of(new ItemStack(Items.BREAD, 5), new ItemStack(Items.TORCH, 12),
                    new ItemStack(Items.IRON_INGOT, 3)));
        }
        return at;
    }
}
