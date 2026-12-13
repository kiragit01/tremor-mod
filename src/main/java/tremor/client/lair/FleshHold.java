package tremor.client.lair;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import tremor.block.TremorBlocks;
import tremor.core.lair.Grip;
import tremor.core.lair.MainNest;

/**
 * This client holds back a block its player would put into the creature's flesh it draws (the owner, 2026-12-13:
 * «предметы чтобы нельзя было ставить на гнезда и вот там где щупальца... и также препятствий в изнанке»), so that it
 * does not flash in and out: the server refuses it ({@code tremor.lair.WorldLairs#flesh},
 * {@code tremor.hollow.HollowRules#onBlockPlace}) by the same cells, which this client knows as it draws them: a lair's
 * main nests, its grip's tentacles and roots, its knots; the hollow's parts, membranes and wall sleepers, and what goes
 * against its ear. Only block items are looked at (what else places a block, the server alone refuses); the vine is put
 * down as ever. Asked only when a block is about to be placed. Main thread.
 */
public final class FleshHold {
    private FleshHold() {
    }

    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getLevel() instanceof ClientLevel level) || !(event.getItemStack().getItem() instanceof BlockItem item)
                || item.getBlock() == TremorBlocks.LAIR_VINE.get()) {
            return;
        }
        BlockPlaceContext context = item.updatePlacementContext(new BlockPlaceContext(event.getEntity(), event.getHand(),
                event.getItemStack(), event.getHitVec()));
        if (context == null || !context.canPlace()) {
            return; // nothing is placed anyway
        }
        BlockPos pos = context.getClickedPos();
        boolean flesh = tremor.hollow.HollowDimension.is(level)
                ? tremor.hollow.HollowRules.flesh(level.getBlockState(pos.relative(context.getClickedFace().getOpposite())))
                        || tremor.hollow.parts.PartFlesh.standsIn(level, pos)
                        || tremor.client.hollow.cut.MembraneClient.standsIn(level, pos)
                : standsIn(level, pos);
        if (flesh) {
            event.setUseItem(TriState.FALSE);
            tremor.Tremor.LOGGER.info("Flesh: {} held back at {} {} {}", item.getBlock(), pos.getX(), pos.getY(), pos.getZ());
        }
    }

    /** Whether a lair's flesh drawn here stands in cell {@code pos}, as the server rules it ({@code WorldLairs#flesh}). */
    static boolean standsIn(ClientLevel level, BlockPos pos) {
        for (WorldLairClient.Known known : WorldLairClient.KNOWN.values()) {
            if (known.level != level || !known.near(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, 0)) {
                continue;
            }
            int x = pos.getX() - known.x, y = pos.getY() - known.y, z = pos.getZ() - known.z;
            if (MainNest.standsIn(known.shape(), x, y, z)
                    || Grip.standsIn(LairGrip.grip(known).fingers, f -> Grip.crumbled(known.gripState, f), x, y, z)) {
                return true;
            }
        }
        return LairKnots.standsIn(level, pos);
    }
}
