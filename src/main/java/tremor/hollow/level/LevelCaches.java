package tremor.hollow.level;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import tremor.block.RubbleCacheBlockEntity;
import tremor.block.TremorBlocks;
import tremor.entity.Belly;

/**
 * The caches of a level of the hollow (from the first mark, {@link Complications}): at the end of each side pocket the
 * planning dug for one ({@link WayPlanner.Plan#caches}), a lump of the crater's cache block holding a few stacks out of
 * the creature's belly ({@link Belly#forCache}): this player's own swallowed things first, then things of nobody known.
 * Nothing is given that was not swallowed, and nothing twice: with an empty belly no cache is laid; what a cache holds
 * is reserved in the belly ({@link Belly#hold}) while it lies there; broken out (by anybody, at any time while the
 * level is there), it leaves the belly ({@link #spilled}); when the level ends, the caches are emptied and what they
 * held is free in the belly again ({@link #clear}), so the clearing of the copy spills nothing. The bookkeeping is
 * {@link CacheLedger}. Greed against time: going in and back costs a runner some 8 to 15 seconds. Server thread only.
 */
final class LevelCaches {
    /** Stacks a cache holds at most: a few. */
    static final int STACKS = 3;

    private final CacheLedger<BlockPos, Belly.KeptItem> ledger = new CacheLedger<>();
    private final List<String> laid = new ArrayList<>();
    private int opened;

    /** Lays a cache at each of {@code ends} while the belly has things for {@code player}; the cells changed. */
    List<BlockPos> lay(ServerLevel hollow, UUID player, List<Long> ends, List<Integer> steps) {
        List<BlockPos> spots = ends.stream().map(BlockPos::of).toList();
        Map<BlockPos, List<Belly.KeptItem>> taken = ledger.lay(spots,
                Belly.forCache(hollow.getServer(), player), STACKS);
        List<BlockPos> changed = new ArrayList<>();
        for (Map.Entry<BlockPos, List<Belly.KeptItem>> cache : taken.entrySet()) {
            BlockPos at = cache.getKey();
            List<Belly.KeptItem> take = cache.getValue();
            hollow.setBlock(at, TremorBlocks.RUBBLE_CACHE.get().defaultBlockState(), Materials.FLAGS);
            if (!(hollow.getBlockEntity(at) instanceof RubbleCacheBlockEntity entity)) {
                ledger.spilled(at); // never reserved: free as they were
                continue;
            }
            Belly.hold(take);
            entity.add(take.stream().map(Belly.KeptItem::stack).toList());
            changed.add(at);
            laid.add(String.format(Locale.ROOT, "%d %d %d (%d steps off the way, %s)", at.getX(), at.getY(),
                    at.getZ(), steps.get(spots.indexOf(at)), String.join(", ", take.stream().map(k ->
                            k.stack().getCount() + " " + BuiltInRegistries.ITEM.getKey(k.stack().getItem()).getPath()
                                    + (k.player() == null ? " of nobody" : "")).toList())));
        }
        return changed;
    }

    /** The cache at {@code pos} broke open: what it held leaves the belly for good. False if not ours. */
    boolean spilled(ServerLevel hollow, BlockPos pos) {
        if (!ledger.holds(pos)) {
            return false;
        }
        for (Belly.KeptItem entry : ledger.spilled(pos)) {
            Belly.forget(hollow.getServer(), entry);
        }
        opened++;
        return true;
    }

    /** The level ends: the caches hold nothing any more, and what they held is free in the belly again. */
    void clear(ServerLevel hollow) {
        for (BlockPos at : ledger.spots()) {
            if (hollow.getBlockEntity(at) instanceof RubbleCacheBlockEntity entity) {
                entity.clearContent();
            }
        }
        Belly.release(ledger.clear());
    }

    boolean holds(BlockPos pos) {
        return ledger.holds(pos);
    }

    /** The caches still holding something. */
    List<BlockPos> positions() {
        return ledger.spots();
    }

    /** For the log and the status. */
    String describe(int wanted, int dug) {
        if (wanted == 0) {
            return "no caches";
        }
        return String.format(Locale.ROOT, "caches: %d wanted, %d pockets dug, %d laid%s, %d opened", wanted, dug,
                laid.size(), laid.isEmpty() ? (dug > 0 ? " (nothing in the belly for this player)" : "")
                        : ": " + String.join("; ", laid), opened);
    }
}
