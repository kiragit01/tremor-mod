package tremor.lair;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.stats.Stats;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.gameevent.GameEvent;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.Tags;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import tremor.Tremor;
import tremor.core.lair.LairShape;
import tremor.core.lair.LairWeb;
import tremor.core.shape.WebTexels;
import tremor.lair.WorldLairData.Lair;
import tremor.network.TremorVinePayload;

/**
 * The vine of a won world lair is gathered with shears, as vanilla's vines are (the owner, 2026-11-26: «может как раз
 * давать возможность собирать лозу в целом со стен и тд и чтоб чел потом мог куда угодно поставить чтоб
 * распростронялась типа»): shears used on a face the vine still lies on as its clients draw it take the vine off that
 * face, drop one vine ({@code tremor.block.TremorBlocks#LAIR_VINE_ITEM}) out of it and wear the shears by one, with the sound of
 * shears cutting a vine. The vine lies on the faces of the lair's rock until it dries away ({@link LairWeb#shows}), and on
 * the faces of the blocks its closing laid toward the open way, which carry on the web of the rock behind them, never
 * drying ({@code tremor.client.lair.ClosingCoat}). A living lair's vine cannot be taken. The faces taken are kept with
 * the lair ({@link Lair#scraped}) and told to its clients, which thin its web out there ({@code tremor.client.lair.LairVeins}).
 */
final class VineScrape {
    /** A click while the heart's ways are still being walked is done once they are, this many ticks at most later. */
    private static final int WAIT = 40;
    /** The blocks a closing laid in a row in front of the rock, at most, its web carried on through them. */
    private static final int LAYERS = 32;
    private static final List<Object[]> PENDING = new ArrayList<>();

    private VineScrape() {
    }

    static void register(IEventBus game) {
        game.addListener(VineScrape::onRightClickBlock);
        game.addListener(VineScrape::onServerTick);
    }

    private static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !(event.getEntity() instanceof ServerPlayer player)
                || event.getFace() == null || !event.getItemStack().is(Tags.Items.TOOLS_SHEAR)) {
            return;
        }
        int done = scrape(level, player, event.getPos(), event.getFace(), event.getHand());
        if (done == 0) {
            return;
        }
        if (done < 0) {
            PENDING.add(new Object[]{level, player.getUUID(), event.getPos(), event.getFace(), event.getHand(),
                    level.getGameTime()});
        }
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
    }

    /** The clicks waiting for a lair's ways to be walked, done or let go. */
    private static void onServerTick(ServerTickEvent.Post event) {
        PENDING.removeIf(p -> {
            ServerLevel level = (ServerLevel) p[0];
            if (level.getGameTime() - (long) p[5] > WAIT
                    || !(level.getPlayerByUUID((UUID) p[1]) instanceof ServerPlayer player)) {
                return true;
            }
            return scrape(level, player, (BlockPos) p[2], (Direction) p[3], (InteractionHand) p[4]) >= 0;
        });
    }

    /**
     * Shears in {@code hand} of {@code player} on face {@code side} of the block at {@code pos}: 1 if they took the vine off
     * it, 0 if there is none to take, -1 if not known yet (its lair's ways being walked).
     */
    private static int scrape(ServerLevel level, ServerPlayer player, BlockPos pos, Direction side, InteractionHand hand) {
        ItemStack shears = player.getItemInHand(hand);
        BlockPos open = pos.relative(side);
        if (player.isSpectator() || !shears.is(Tags.Items.TOOLS_SHEAR) || !level.getBlockState(pos).isSolidRender(level, pos)
                || level.getBlockState(open).isSolidRender(level, open)) {
            return 0; // no web is drawn there: its block gone, or the face covered (the closing laid over it)
        }
        long now = level.getGameTime();
        for (Lair lair : WorldLairData.get(level).lairs()) {
            int[] box = lair.formed && lair.spent && lair.won ? WorldLairs.outline(lair) : null;
            int x = pos.getX() - lair.x, y = pos.getY() - lair.y, z = pos.getZ() - lair.z;
            if (box == null || x < box[0] - 1 || x > box[3] + 1 || y < box[1] - 1 || y > box[4] + 1 || z < box[2] - 1
                    || z > box[5] + 1) {
                continue;
            }
            if (!WorldLairs.shaped(lair)) {
                WorldLairs.prepare(lair);
                return -1;
            }
            LairShape shape = WorldLairs.shape(lair);
            long face = LairShape.key(x, y, z) << 3 | side.ordinal();
            if (lair.scraped.contains(face) || lair.scraped.size() >= TremorVinePayload.MOST) {
                return 0;
            }
            // A block its closing laid in its air carries the web of the rock it slid out of, behind the face seen.
            int s = side.ordinal(), rx = x, ry = y, rz = z;
            for (int i = 0; i < LAYERS && shape.air(rx, ry, rz); i++) {
                rx -= WebTexels.DX[s];
                ry -= WebTexels.DY[s];
                rz -= WebTexels.DZ[s];
            }
            boolean laid = rx != x || ry != y || rz != z;
            if (laid && WorldLairs.bowlCell(new int[]{x, y, z})) {
                return 0; // the closing leaves the mouth's bowl open: a block there is a player's, with no web drawn on it
            }
            Boolean shows = LairWeb.shows(shape, rx, ry, rz, s, laid ? 0 : (now - lair.wonAt) / 24000.0);
            if (shows == null) {
                return -1;
            }
            if (!shows) {
                return 0;
            }
            lair.scraped.add(face);
            WorldLairData.get(level).setDirty();
            Block.popResourceFromFace(level, pos, side, new ItemStack(tremor.block.TremorBlocks.LAIR_VINE_ITEM.get()));
            shears.hurtAndBreak(1, player, LivingEntity.getSlotForHand(hand));
            level.playSound(null, pos, SoundEvents.GROWING_PLANT_CROP, SoundSource.BLOCKS, 1.0F, 1.0F);
            level.gameEvent(player, GameEvent.SHEAR, pos);
            player.awardStat(Stats.ITEM_USED.get(shears.getItem()));
            player.swing(hand, true);
            TremorVinePayload told = told(lair);
            for (ServerPlayer near : level.players()) {
                if (WorldLairs.about(lair, near.getX(), near.getZ(), WorldLairs.STAIN_TRACK)) {
                    PacketDistributor.sendToPlayer(near, told);
                }
            }
            Tremor.LOGGER.info("Lair #{}: {} scrapes the vine off {} {} {} ({}{}), {} faces scraped", lair.id,
                    player.getGameProfile().getName(), pos.getX(), pos.getY(), pos.getZ(), side,
                    laid ? ", a block its closing laid" : "", lair.scraped.size());
            return 1;
        }
        return 0;
    }

    /** What the clients of {@code lair} are told of the faces of its web the shears took off. */
    static TremorVinePayload told(Lair lair) {
        return new TremorVinePayload(-1_000_000 - lair.id, lair.scraped.toLongArray());
    }
}
