package tremor.hollow.level;

import java.util.ArrayList;
import java.util.LinkedHashMap;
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
 * Nothing is given that was not swallowed: with an empty belly no cache is laid, and what is broken out of one leaves
 * the belly ({@link #spilled}); what is not taken stays in the belly (the cache is emptied as the level ends, so the
 * clearing of the copy spills nothing). Greed against time: going in and back costs a runner some 8 to 15 seconds.
 * Server thread only.
 */
final class LevelCaches {
    /** Stacks a cache holds at most: a few. */
    static final int STACKS = 3;

    /** The caches laid, each with the belly's entries it holds. */
    private final Map<BlockPos, List<Belly.KeptItem>> held = new LinkedHashMap<>();
    private final List<String> laid = new ArrayList<>();
    private int opened;

    /** Lays a cache at each of {@code ends} while the belly has things for {@code player}; the cells changed. */
    List<BlockPos> lay(ServerLevel hollow, UUID player, List<Long> ends, List<Integer> steps) {
        List<Belly.KeptItem> pool = Belly.forCache(hollow.getServer(), player);
        List<BlockPos> changed = new ArrayList<>();
        int next = 0;
        for (int i = 0; i < ends.size() && next < pool.size(); i++) {
            List<Belly.KeptItem> take = List.copyOf(pool.subList(next, Math.min(pool.size(), next + STACKS)));
            next += take.size();
            BlockPos at = BlockPos.of(ends.get(i));
            hollow.setBlock(at, TremorBlocks.RUBBLE_CACHE.get().defaultBlockState(), Materials.FLAGS);
            if (!(hollow.getBlockEntity(at) instanceof RubbleCacheBlockEntity entity)) {
                continue;
            }
            entity.add(take.stream().map(Belly.KeptItem::stack).toList());
            held.put(at.immutable(), take);
            changed.add(at);
            laid.add(String.format(Locale.ROOT, "%d %d %d (%d steps off the way, %s)", at.getX(), at.getY(),
                    at.getZ(), steps.get(i), String.join(", ", take.stream().map(k -> k.stack().getCount() + " "
                            + BuiltInRegistries.ITEM.getKey(k.stack().getItem()).getPath()
                            + (k.player() == null ? " of nobody" : "")).toList())));
        }
        return changed;
    }

    /** The cache at {@code pos} broke open while the level ran: what it held leaves the belly. False if not ours. */
    boolean spilled(ServerLevel hollow, BlockPos pos) {
        List<Belly.KeptItem> entries = held.remove(pos);
        if (entries == null) {
            return false;
        }
        for (Belly.KeptItem entry : entries) {
            Belly.forget(hollow.getServer(), entry);
        }
        opened++;
        return true;
    }

    /** The level ends: what is left in the caches stays in the belly, and the caches hold nothing any more. */
    void clear(ServerLevel hollow) {
        for (BlockPos at : held.keySet()) {
            if (hollow.getBlockEntity(at) instanceof RubbleCacheBlockEntity entity) {
                entity.clearContent();
            }
        }
        held.clear();
    }

    boolean holds(BlockPos pos) {
        return held.containsKey(pos);
    }

    /** The caches still holding something. */
    List<BlockPos> positions() {
        return List.copyOf(held.keySet());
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
