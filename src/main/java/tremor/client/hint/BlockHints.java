package tremor.client.hint;

import java.util.HashMap;
import java.util.Map;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.BlockState;
import tremor.block.TremorBlocks;
import net.minecraftforge.event.TickEvent;

/**
 * Blocks a newcomer has to break and is not told to ({@link SpotHints}; the owner, 2026-12-05: «короче считай везде
 * можно добавить ведь мод практически полностью из новых механик для незнающего»): a rubble cache (it looks like
 * vanilla's suspicious gravel, so a brush is tried; a shovel breaks it quickest), and a heart node (the twins' hearts
 * too). The blocks within {@value #SCAN} blocks are found every {@value #EVERY} ticks; one broken since shows its ring
 * whole till the next look.
 */
public final class BlockHints {
    private static final int SCAN = 5, EVERY = 10;
    private static final ItemStack IRON_SHOVEL = new ItemStack(Items.IRON_SHOVEL), IRON_PICKAXE = new ItemStack(Items.IRON_PICKAXE);
    /** The blocks found: 1 a cache, 2 a heart node; negative: broken, kept a look more to show its ring whole. */
    private static final Map<BlockPos, Integer> FOUND = new HashMap<>();

    private BlockHints() {
    }

    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null || !SpotHints.on() || player.isSpectator()) {
            FOUND.clear();
            return;
        }
        if (mc.level.getGameTime() % EVERY == 0) {
            look(mc.level, player.blockPosition());
        }
        for (Map.Entry<BlockPos, Integer> e : FOUND.entrySet()) {
            BlockPos p = e.getKey();
            boolean cache = Math.abs(e.getValue()) == 1, there = e.getValue() > 0 && there(mc.level, p, cache);
            SpotHints.Spot s = SpotHints.spot(cache ? SpotHints.Thing.CACHE : SpotHints.Thing.HEART_NODE, p, 0);
            s.point(p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5);
            ItemStack tool = SpotHints.carried(t -> t.is(cache ? ItemTags.SHOVELS : ItemTags.PICKAXES));
            s.tool = tool.isEmpty() ? cache ? IRON_SHOVEL : IRON_PICKAXE : tool;
            s.done = there ? 0 : 1;
        }
    }

    private static void look(ClientLevel level, BlockPos at) {
        FOUND.values().removeIf(v -> v < 0);
        FOUND.keySet().removeIf(p -> p.distSqr(at) > (SCAN + 3) * (SCAN + 3)); // walked away from
        FOUND.replaceAll((p, v) -> there(level, p, v == 1) ? v : -v);
        for (BlockPos p : BlockPos.betweenClosed(at.offset(-SCAN, -SCAN, -SCAN), at.offset(SCAN, SCAN, SCAN))) {
            if (!FOUND.containsKey(p) && (there(level, p, true) || there(level, p, false))) {
                FOUND.put(p.immutable(), there(level, p, true) ? 1 : 2);
            }
        }
    }

    private static boolean there(ClientLevel level, BlockPos p, boolean cache) {
        BlockState state = level.getBlockState(p);
        return cache ? state.is(TremorBlocks.RUBBLE_CACHE.get()) : state.is(TremorBlocks.HEART_NODE.get());
    }
}
