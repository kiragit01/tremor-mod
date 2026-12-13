package tremor.hollow.events;

import net.minecraftforge.registries.RegistryObject;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import tremor.hollow.parts.HollowPart;
import tremor.hollow.parts.HollowParts;
import tremor.hollow.parts.PartRules;

/**
 * The ear of events 3 and 4 (the draft, 2026-11-27: the senses): a drum on the floor of the way (the owner's pick,
 * 2026-11-28: a pale membrane in a frame of flesh; {@link tremor.block.HollowEarBlock}, drawn by the clients), a web
 * cord ({@link HollowPart#EAR}) running from under it to what it sets off. It hears only the player's noise within
 * {@value #HEAR} blocks, never a sneaking step; hearing, it twitches wetly, rings run over its floor and a signal runs
 * along its cord. Breaking its block kills it: its cord withers from it. Its feelers can be cut ({@link #cut}): one
 * with none left is deaf. Server thread.
 */
public final class Ear {
    /** It hears the player's noise this near (blocks, from where a noise is made to its middle). */
    static final double HEAR = 4.5;
    /** It clicks this long (ticks), and it hears nothing more for this long after. */
    static final int ACTIVE = 30, DEAF = 60;
    private static final net.minecraftforge.registries.RegistryObject<tremor.block.HollowEarBlock> EAR =
            tremor.block.TremorBlocks.HOLLOW_EAR;

    final BlockPos block;
    HollowPart cord;
    private long activeUntil = Long.MIN_VALUE, deafUntil = Long.MIN_VALUE;
    /** When its signal reaches its cord's end (game time; {@link Long#MIN_VALUE}: none on its way). */
    private long due = Long.MIN_VALUE;
    /** Its feelers cut ({@link FeelerRules}), and till when the cut is no noise to it (game time). */
    private int feelers;
    private long cutQuietUntil = Long.MIN_VALUE;
    /** When a blow at its feelers last counted (game time). */
    private long struckAt = Long.MIN_VALUE / 2;
    /** The cut is no noise to the ear cut (ticks): a noise this soon after a blow at its feelers is not heard. */
    static final int CUT_QUIET = 10;

    private Ear(BlockPos block) {
        this.block = block;
    }

    /**
     * The cell for an ear by step {@code k} of {@code path}: one beside it across the way there ({@code heading} where
     * the way turns at it), off the way's own steps, where a player can stand and the floor is rock (so it stands by
     * the way); else the step itself if there is room over it to step across the sensor's half block (on a step of a
     * way two high the walk through found the way shut by it: run 20261127-180915). Either only where it is seen from
     * the two steps before it, near (in two hollows of six the films found the ear round a bend or off in the dark
     * till one stood by it: 2026-11-28). Null if none will do.
     */
    static BlockPos spot(Ways ways, java.util.List<BlockPos> path, int k, Direction heading) {
        ServerLevel level = ways.level;
        BlockPos cell = path.get(k);
        Direction here = k > 0 ? Ways.step(path.get(k - 1), cell) : null;
        for (Direction side : Ways.across(here != null ? here : heading)) {
            BlockPos beside = cell.relative(side);
            if (!path.contains(beside) && HollowParts.standable(level, beside) && HollowParts.solid(level, beside.below())
                    && seen(ways, path, k, beside)) {
                return beside;
            }
        }
        return HollowParts.standable(level, cell) && HollowParts.solid(level, cell.below())
                && HollowParts.passable(level, cell.above(2)) && seen(ways, path, k, cell) ? cell : null;
    }

    /** It is seen this near at the most, from each of the two steps before its own (blocks from the eye). */
    static final double SEEN = 4;

    /** Whether an ear in {@code at} is seen from steps {@code k - 1} and {@code k - 2} of {@code path}. */
    private static boolean seen(Ways ways, java.util.List<BlockPos> path, int k, BlockPos at) {
        Vec3 top = Vec3.atBottomCenterOf(at).add(0, 0.3, 0);
        return k >= 2 && ways.seen(path.get(k - 1), top, SEEN) && ways.seen(path.get(k - 2), top, SEEN);
    }

    /** Sets the ear's block at {@code block}. */
    static Ear set(ServerLevel level, BlockPos block) {
        level.setBlock(block, EAR.get().defaultBlockState(), 2);
        return new Ear(block);
    }

    boolean alive(ServerLevel level) {
        return level.getBlockState(block).is(EAR.get()) && !cord.gone();
    }

    /** Whether it can hear at all: alive, and some feeler of it left. */
    boolean hears(ServerLevel level) {
        return FeelerRules.hears(alive(level), feelers);
    }

    /**
     * A blow at its feelers by {@code player}: shears snip one off, any other blow cuts one by its damage
     * ({@link FeelerRules}, {@link tremor.item.Blows#struck}; blows {@link tremor.core.lair.NestDrag#GAP} ticks apart at the
     * closest); what struck wears as vanilla's does. Not a noise to it. Whether a feeler was struck.
     */
    boolean cut(ServerLevel level, net.minecraft.server.level.ServerPlayer player, boolean shears, long now) {
        int f = FeelerRules.pick(feelers, Math.atan2(player.getZ() - (block.getZ() + 0.5), player.getX() - (block.getX() + 0.5)));
        if (f < 0 || !alive(level) || !shears && now - struckAt < tremor.core.lair.NestDrag.GAP) {
            return false;
        }
        double damage = 0;
        if (!shears) {
            struckAt = now;
            damage = tremor.item.Blows.struck(player, FeelerRules.LIFE, FeelerRules.HAND, FeelerRules.SHEARS); // before the wear
        }
        feelers = shears ? FeelerRules.snip(feelers, f) : FeelerRules.strike(feelers, f, damage);
        cord.feelers(feelers);
        cutQuietUntil = now + CUT_QUIET;
        boolean off = FeelerRules.stage(feelers, f) == FeelerRules.OFF;
        level.playSound(null, block, shears ? SoundEvents.SHEEP_SHEAR : off ? SoundEvents.SLIME_SQUISH_SMALL
                : SoundEvents.SLIME_ATTACK, SoundSource.PLAYERS, 0.9f, 0.8f + 0.2f * level.random.nextFloat());
        if (shears) {
            player.getMainHandItem().hurtAndBreak(1, player, p -> p.broadcastBreakEvent(net.minecraft.world.entity.EquipmentSlot.MAINHAND));
        } else {
            tremor.item.ToolWear.strike(player);
        }
        tremor.Tremor.LOGGER.info("Hollow events: the ear at {}: feeler {} {} ({} of {}) by {}{}", Placed.text(block), f,
                off ? "cut off" : FeelerRules.stage(feelers, f) == FeelerRules.NOTCHED ? "notched" : "hanging by a thread",
                FeelerRules.hits(feelers, f), tremor.core.lair.NestDrag.THROUGH,
                shears ? "shears" : String.format(java.util.Locale.ROOT, "a blow of %.1f damage", damage),
                FeelerRules.deaf(feelers) ? ": none left, it is deaf" : "");
        return true;
    }

    /** The ear of the events {@code player} is in whose block is {@code pos}, if any. */
    private static Ear at(net.minecraft.server.level.ServerPlayer player, BlockPos pos) {
        return HollowEvents.earAt(player, pos);
    }

    /** A blow at an ear's block, whatever is in hand: a feeler of it cut by its damage (breaking it goes on as ever). */
    public static void onLeftClickBlock(net.minecraftforge.event.entity.player.PlayerInteractEvent.LeftClickBlock event) {
        if (event.getAction() != net.minecraftforge.event.entity.player.PlayerInteractEvent.LeftClickBlock.Action.START
                || !(event.getEntity() instanceof net.minecraft.server.level.ServerPlayer player)
                || !(event.getLevel() instanceof ServerLevel level) || !level.getBlockState(event.getPos()).is(EAR.get())) {
            return;
        }
        Ear ear = at(player, event.getPos());
        if (ear != null) {
            ear.cut(level, player, false, level.getGameTime());
        }
    }

    /** Shears used on an ear's block: a feeler of it snipped off. */
    public static void onRightClickBlock(net.minecraftforge.event.entity.player.PlayerInteractEvent.RightClickBlock event) {
        if (!event.getItemStack().is(net.minecraft.world.item.Items.SHEARS) || !event.getLevel().getBlockState(event.getPos()).is(EAR.get())) {
            return;
        }
        if (event.getEntity() instanceof net.minecraft.server.level.ServerPlayer player && event.getLevel() instanceof ServerLevel level
                && event.getHand() == net.minecraft.world.InteractionHand.MAIN_HAND) {
            Ear ear = at(player, event.getPos());
            if (ear == null || !ear.cut(level, player, true, level.getGameTime())) {
                return;
            }
            player.swing(event.getHand(), true);
        }
        event.setCanceled(true);
        event.setCancellationResult(net.minecraft.world.InteractionResult.SUCCESS);
    }

    /** A noise of the player at {@code at}, {@code loudness} into the ground: whether it heard it (its signal sets out). */
    boolean hear(ServerLevel level, Vec3 at, double loudness, long now) {
        if (loudness <= 0 || now < deafUntil || now < cutQuietUntil || !hears(level)
                || at.distanceTo(Vec3.atCenterOf(block)) > HEAR) {
            return false;
        }
        // A wet twitch of flesh, low, as the doors' sounds are (the owner, 2026-11-28, of the sculk sensor's clicks:
        // «звук получается как у скалка и надо бы наверное другой»).
        level.playSound(null, block, SoundEvents.SLIME_SQUISH, SoundSource.HOSTILE, 1.0f,
                0.6f + 0.1f * level.random.nextFloat());
        activeUntil = now + ACTIVE;
        deafUntil = now + ACTIVE + DEAF;
        cord.mark(true);
        due = now + Math.round(PartRules.BURST_TICKS / 2 + cord.geom().getDouble("length") / PartRules.SIGNAL_SPEED * 20);
        tremor.Tremor.LOGGER.info("Hollow events: the ear at {} heard a noise {} blocks off", Placed.text(block),
                String.format(java.util.Locale.ROOT, "%.1f", at.distanceTo(Vec3.atCenterOf(block))));
        return true;
    }

    /** Each tick: its clicking stops, a dead one's cord withers; true once its signal reaches the cord's end. */
    boolean tick(ServerLevel level, long now) {
        if (activeUntil != Long.MIN_VALUE && now >= activeUntil) {
            activeUntil = Long.MIN_VALUE;
            if (level.getBlockState(block).is(EAR.get())) {
                level.playSound(null, block, SoundEvents.SLIME_BLOCK_STEP, SoundSource.HOSTILE, 0.8f, 0.6f);
            }
        }
        if (!cord.gone() && !level.getBlockState(block).is(EAR.get())) {
            cord.end(); // killed: the slack runs along its cord from it, and nothing it says arrives any more
            due = Long.MIN_VALUE;
            tremor.Tremor.LOGGER.info("Hollow events: the ear at {} was broken", Placed.text(block));
        }
        if (due != Long.MIN_VALUE && now >= due) {
            due = Long.MIN_VALUE;
            return true;
        }
        return false;
    }

    /** It goes with its level (its block too, if it still stands). */
    void end(ServerLevel level) {
        if (level.getBlockState(block).is(EAR.get())) {
            level.setBlock(block, Blocks.AIR.defaultBlockState(), 2);
        }
    }
}
