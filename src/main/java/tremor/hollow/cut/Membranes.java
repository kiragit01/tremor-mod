package tremor.hollow.cut;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import tremor.Tremor;
import tremor.block.LairVeinBlock;
import tremor.block.MembraneBlock;
import tremor.block.TremorBlocks;
import tremor.network.TremorCutPayload;
import tremor.network.TremorMembranePayload;
import tremor.sound.TremorSounds;

/**
 * MOCK, easy to remove (the owner, 2026-11-27: cutting the flesh of a wall open with a sword or an axe, in ways to
 * choose from): the membranes of flesh laid across tunnels and the cutting of them. {@code /tremor hollow cut
 * hack|vein|sweep [look]} lays one across the way three blocks ahead of the player, filling the tunnel's section there
 * (in the open, a sheet two wide and three high); {@code cut clear} takes them all away. Its cells are
 * {@link MembraneBlock}s, which only stand in the way; the flesh and the cut are a {@link Membrane}, told to the
 * clients near by as they change. The client tells what its player does at one ({@link TremorCutPayload}): a blow, and
 * each tick of attack held, with where the crosshair is on it; only a sword or an axe cuts, anything else dents it and
 * no more (as only an axe strips a log and only a brush clears suspicious sand: the short cut is for one who came with
 * a blade). A slip of {@link Membrane.Way#VEIN} and a blow of {@link Membrane.Way#HACK} are noise, heard as a block
 * broken is. Torn open, its cells are taken away and the way is clear; the remains hang until it is cleared. The
 * server never moves anybody's view. Server thread.
 */
public final class Membranes {
    /** A membrane is laid this far ahead of the player (blocks); its section is looked for this far round that cell. */
    private static final int AHEAD = 3, ASIDE = 3, BELOW = 1, ABOVE = 4;
    /** It is told to the players this near (blocks), anew every this many ticks; it is cut from this near. */
    private static final double TOLD = 64, REACH = 7;
    private static final int TELL_EVERY = 40;
    /** A held blade is heard every this many ticks of cutting. */
    private static final int HEARD_EVERY = 4;

    private static final class Laid {
        final int id;
        final ServerLevel level;
        final BlockPos corner;
        final boolean alongX;
        final int wide, high;
        final long cells, born;
        final Membrane flesh;
        boolean open, untold = true;
        int cutting;

        Laid(int id, ServerLevel level, BlockPos corner, boolean alongX, int wide, int high, long cells,
             Membrane flesh) {
            this.id = id;
            this.level = level;
            this.corner = corner;
            this.alongX = alongX;
            this.wide = wide;
            this.high = high;
            this.cells = cells;
            this.flesh = flesh;
            born = level.getGameTime();
        }

        BlockPos cell(int x, int y) {
            return alongX ? corner.offset(x, y, 0) : corner.offset(0, y, x);
        }

        boolean has(int x, int y) {
            return (cells >>> (x + y * wide) & 1) != 0;
        }

        Vec3 at(float u, float v) {
            double along = Math.max(0, Math.min(wide, u / Membrane.PIXELS));
            double up = Math.max(0, Math.min(high, v / Membrane.PIXELS));
            return alongX ? new Vec3(corner.getX() + along, corner.getY() + up, corner.getZ() + 0.5)
                    : new Vec3(corner.getX() + 0.5, corner.getY() + up, corner.getZ() + along);
        }

        float now() {
            return level.getGameTime() - born;
        }
    }

    private static final List<Laid> LAID = new ArrayList<>();
    private static int ids;

    private Membranes() {
    }

    /** {@code /tremor hollow cut <hack|vein|sweep> [look [seed]] | clear | points} */
    public static LiteralArgumentBuilder<CommandSourceStack> command() {
        LiteralArgumentBuilder<CommandSourceStack> cut = Commands.literal("cut");
        for (Membrane.Way way : Membrane.Way.values()) {
            cut.then(Commands.literal(way.name().toLowerCase(Locale.ROOT)).executes(ctx -> lay(ctx, way, 0, null))
                    .then(Commands.argument("look", IntegerArgumentType.integer(1, Membrane.LOOKS))
                            .executes(ctx -> lay(ctx, way, IntegerArgumentType.getInteger(ctx, "look") - 1, null))
                            .then(Commands.argument("seed", LongArgumentType.longArg()) // the films: the same flesh
                                    .executes(ctx -> lay(ctx, way, IntegerArgumentType.getInteger(ctx, "look") - 1,
                                            LongArgumentType.getLong(ctx, "seed"))))));
        }
        return cut.then(Commands.literal("clear").executes(Membranes::clear))
                .then(Commands.literal("points").executes(Membranes::points));
    }

    private static boolean free(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        return state.is(TremorBlocks.MEMBRANE.get())
                || state.getCollisionShape(level, pos).isEmpty() && state.getFluidState().isEmpty();
    }

    private static int lay(CommandContext<CommandSourceStack> ctx, Membrane.Way way, int look, Long asked)
            throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        ServerLevel level = player.serverLevel();
        Direction through = player.getDirection(), aside = through.getClockWise();
        BlockPos start = player.blockPosition().relative(through, AHEAD);
        // Whatever stood near is taken away first.
        for (Iterator<Laid> it = LAID.iterator(); it.hasNext(); ) {
            Laid old = it.next();
            if (old.level == level && old.corner.closerThan(start, 8)) {
                it.remove();
                takeAway(old);
            }
        }
        if (!free(level, start)) {
            start = start.above();
        }
        // The tunnel's section: the free cells joined to that one in its plane; running out of the window, the open.
        Set<BlockPos> section = new HashSet<>();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        boolean open = !free(level, start);
        if (!open) {
            section.add(start);
            queue.add(start);
        }
        while (!queue.isEmpty() && !open) {
            BlockPos at = queue.poll();
            for (Direction d : new Direction[] {aside, aside.getOpposite(), Direction.UP, Direction.DOWN}) {
                BlockPos next = at.relative(d);
                if (!free(level, next) || section.contains(next)) {
                    continue;
                }
                int across = (next.getX() - start.getX()) * aside.getStepX()
                        + (next.getZ() - start.getZ()) * aside.getStepZ();
                int up = next.getY() - start.getY();
                if (Math.abs(across) > ASIDE || up < -BELOW || up > ABOVE) {
                    open = true;
                    break;
                }
                section.add(next);
                queue.add(next);
            }
        }
        if (open) { // a sheet two wide and three high
            section.clear();
            for (int x = 0; x < 2; x++) {
                for (int y = 0; y < 3; y++) {
                    BlockPos at = start.relative(aside, x).above(y);
                    if (free(level, at)) {
                        section.add(at);
                    }
                }
            }
        }
        if (section.isEmpty()) {
            ctx.getSource().sendFailure(Component.literal("No room for a membrane ahead"));
            return 0;
        }
        boolean alongX = through.getAxis() == Direction.Axis.Z;
        int minA = Integer.MAX_VALUE, maxA = Integer.MIN_VALUE, minY = Integer.MAX_VALUE, maxY = Integer.MIN_VALUE;
        for (BlockPos at : section) {
            int a = alongX ? at.getX() : at.getZ();
            minA = Math.min(minA, a);
            maxA = Math.max(maxA, a);
            minY = Math.min(minY, at.getY());
            maxY = Math.max(maxY, at.getY());
        }
        int wide = maxA - minA + 1, high = maxY - minY + 1;
        BlockPos corner = alongX ? new BlockPos(minA, minY, start.getZ()) : new BlockPos(start.getX(), minY, minA);
        long cells = 0;
        BlockState cell = TremorBlocks.MEMBRANE.get().defaultBlockState()
                .setValue(MembraneBlock.AXIS, through.getAxis());
        for (BlockPos at : section) {
            cells |= 1L << ((alongX ? at.getX() : at.getZ()) - minA + (at.getY() - minY) * wide);
            level.setBlock(at, cell, Block.UPDATE_ALL);
        }
        int id = ++ids;
        long seed = asked != null ? asked
                : (corner.asLong() ^ 0x5DEECE66DL) * 0x9E3779B97F4A7C15L + id * 0xBF58476D1CE4E5B9L;
        Laid laid = new Laid(id, level, corner, alongX, wide, high, cells,
                new Membrane(wide, high, cells, seed, way, look));
        LAID.add(laid);
        tell(laid, false);
        ctx.getSource().sendSuccess(() -> Component.literal(String.format(Locale.ROOT,
                "A membrane of flesh %d wide and %d high at %s across %s, to be cut %s (look %d)", wide, high,
                corner.toShortString(), through.getAxis().getName(), way == Membrane.Way.HACK ? "blow by blow"
                        : way == Membrane.Way.VEIN ? "along its vein" : "in one sweep", look + 1)), false);
        Tremor.LOGGER.info("Membrane {}: {} by {} at {} along {}, {}, look {}, seed {}", id, wide, high,
                corner.toShortString(), alongX ? "x" : "z", way, look + 1, seed);
        return 1;
    }

    private static int clear(CommandContext<CommandSourceStack> ctx) {
        int count = LAID.size();
        LAID.forEach(Membranes::takeAway);
        LAID.clear();
        ctx.getSource().sendSuccess(() -> Component.literal(count + " membrane" + (count == 1 ? "" : "s")
                + " taken away"), false);
        return count;
    }

    /** For the films' scripts: where the last one stands and its vein's texels in turn. */
    private static int points(CommandContext<CommandSourceStack> ctx) {
        if (LAID.isEmpty()) {
            ctx.getSource().sendFailure(Component.literal("No membrane"));
            return 0;
        }
        Laid laid = LAID.get(LAID.size() - 1);
        StringBuilder text = new StringBuilder(String.format(Locale.ROOT,
                "membrane %d corner %d %d %d along %s size %d %d vein", laid.id, laid.corner.getX(),
                laid.corner.getY(), laid.corner.getZ(), laid.alongX ? "x" : "z", laid.flesh.w, laid.flesh.h));
        for (int i : laid.flesh.veinTexels()) {
            text.append(' ').append(i % laid.flesh.w).append(',').append(i / laid.flesh.w);
        }
        ctx.getSource().sendSuccess(() -> Component.literal(text.toString()), false);
        return 1;
    }

    /** Whether a membrane's cell is at {@code pos}: one that is not takes itself away ({@link MembraneBlock}). */
    public static boolean owns(ServerLevel level, BlockPos pos) {
        for (Laid laid : LAID) {
            if (laid.level == level && !laid.open) {
                int x = laid.alongX ? pos.getX() - laid.corner.getX() : pos.getZ() - laid.corner.getZ();
                int y = pos.getY() - laid.corner.getY();
                boolean plane = laid.alongX ? pos.getZ() == laid.corner.getZ() : pos.getX() == laid.corner.getX();
                if (plane && x >= 0 && y >= 0 && x < laid.wide && y < laid.high && laid.has(x, y)) {
                    return true;
                }
            }
        }
        return false;
    }

    public static void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level) || LAID.isEmpty()) {
            return;
        }
        long time = level.getGameTime();
        for (Iterator<Laid> it = LAID.iterator(); it.hasNext(); ) {
            Laid laid = it.next();
            if (laid.level != level || !level.isLoaded(laid.corner)) {
                continue;
            }
            if (!laid.open && !cellsStand(laid)) { // something else took its place (the hollow cleared)
                it.remove();
                takeAway(laid);
                continue;
            }
            if (laid.flesh.tick(laid.now()) == Membrane.Did.TORN) {
                torn(laid);
            }
            if (laid.flesh.torn() && !laid.open && laid.now() >= laid.flesh.tornAt() + Membrane.PASSABLE) {
                laid.open = true;
                cells(laid, Blocks.AIR.defaultBlockState());
            }
            if (laid.untold || (time + laid.id) % TELL_EVERY == 0) {
                tell(laid, false);
            }
        }
    }

    public static void onServerStopping(ServerStoppingEvent event) {
        LAID.forEach(Membranes::takeAway);
        LAID.clear();
    }

    private static boolean cellsStand(Laid laid) {
        for (int y = 0; y < laid.high; y++) {
            for (int x = 0; x < laid.wide; x++) {
                if (laid.has(x, y)) {
                    return laid.level.getBlockState(laid.cell(x, y)).is(TremorBlocks.MEMBRANE.get());
                }
            }
        }
        return false;
    }

    private static void cells(Laid laid, BlockState state) {
        for (int y = 0; y < laid.high; y++) {
            for (int x = 0; x < laid.wide; x++) {
                if (laid.has(x, y) && laid.level.getBlockState(laid.cell(x, y)).is(TremorBlocks.MEMBRANE.get())) {
                    laid.level.setBlock(laid.cell(x, y), state, Block.UPDATE_ALL);
                }
            }
        }
    }

    private static void takeAway(Laid laid) {
        if (!laid.open) {
            laid.open = true;
            cells(laid, Blocks.AIR.defaultBlockState());
        }
        tell(laid, true);
    }

    private static void tell(Laid laid, boolean gone) {
        laid.untold = false;
        Membrane m = laid.flesh;
        int[] cuts = m.cuts();
        float[] cutAts = new float[cuts.length], healAts = new float[cuts.length];
        for (int k = 0; k < cuts.length; k++) {
            cutAts[k] = m.cutAt(cuts[k]);
            healAts[k] = m.healAt(cuts[k]);
        }
        Vec3 middle = laid.at(m.w / 2f, m.h / 2f);
        PacketDistributor.sendToPlayersNear(laid.level, null, middle.x, middle.y, middle.z, TOLD,
                new TremorMembranePayload(laid.id, gone, laid.corner, laid.alongX, laid.wide, laid.high, laid.cells,
                        m.seed, m.way.ordinal(), m.look, laid.born, m.tornAt(), m.head(), m.fromEnd(), m.slipAt(),
                        m.stuckUntil(), m.dentU(), m.dentV(), m.dentAt(), m.dentPush(), cuts, cutAts, healAts));
    }

    /** What a player does at a membrane, as their client tells it. */
    public static void onCut(Player sender, TremorCutPayload cut) {
        if (!(sender instanceof ServerPlayer player) || !Float.isFinite(cut.u()) || !Float.isFinite(cut.v())) {
            return;
        }
        Laid laid = null;
        for (Laid l : LAID) {
            laid = l.id == cut.id() && l.level == player.level() ? l : laid;
        }
        if (laid == null) {
            return;
        }
        Vec3 at = laid.at(cut.u(), cut.v());
        if (player.getEyePosition().distanceToSqr(at) > REACH * REACH) {
            return;
        }
        Membrane m = laid.flesh;
        ItemStack held = player.getMainHandItem();
        boolean axe = held.is(ItemTags.AXES), blade = axe || held.is(ItemTags.SWORDS);
        float now = laid.now();
        Membrane.Did did = Membrane.Did.NOTHING;
        if (cut.act() == TremorCutPayload.BLOW) {
            // The flesh gives away from the one who struck it.
            double side = laid.alongX ? at.z - player.getZ() : at.x - player.getX();
            did = m.hit(cut.u(), cut.v(), blade, axe, side >= 0 ? 1 : -1, now);
            if (did == Membrane.Did.DENT) {
                sound(laid, at, SoundEvents.SCULK_BLOCK_HIT, 0.9F, 0.6F);
            } else if (did == Membrane.Did.CUT) {
                sound(laid, at, SoundEvents.PLAYER_ATTACK_SWEEP, 0.5F, 1.2F);
                sound(laid, at, TremorSounds.GRIP_SPLIT.get(), 0.8F, 0.9F + 0.3F * laid.level.random.nextFloat());
                chips(laid, at, 6);
                // A blow is loud: heard as a block broken is (it wakes sleepers, tremors hear it).
                laid.level.gameEvent(GameEvent.BLOCK_DESTROY, BlockPos.containing(at), GameEvent.Context.of(player));
            }
        } else if (cut.act() == TremorCutPayload.HELD && blade) {
            did = m.drag(cut.u(), cut.v(), now);
            float[] point = m.blade();
            Vec3 where = point == null ? at : laid.at(point[0], point[1]);
            if (did == Membrane.Did.CUT && laid.cutting++ % HEARD_EVERY == 0) {
                sound(laid, where, TremorSounds.GRIP_SPLIT.get(), 0.45F, 1.3F + 0.3F * laid.level.random.nextFloat());
                chips(laid, where, 2);
            } else if (did == Membrane.Did.SLIP) {
                sound(laid, where, TremorSounds.GRIP_BURST.get(), 1.0F, 0.6F);
                sound(laid, where, TremorSounds.GRIP_MEND.get(), 0.8F, 1.2F);
                laid.level.gameEvent(GameEvent.BLOCK_DESTROY, BlockPos.containing(where), GameEvent.Context.of(player));
                Tremor.LOGGER.info("Membrane {}: {} slipped, the cut back to {} of {}", laid.id,
                        player.getGameProfile().getName(), m.head(), m.veinTexels().length);
            } else if (did == Membrane.Did.TORN) {
                torn(laid);
            }
        } else if (cut.act() == TremorCutPayload.LET_GO) {
            m.release();
        }
        laid.untold |= did != Membrane.Did.NOTHING;
    }

    private static void torn(Laid laid) {
        Vec3 middle = laid.at(laid.flesh.w / 2f, laid.flesh.h / 2f);
        sound(laid, middle, TremorSounds.GRIP_TEAR.get(), 1.4F, 0.9F);
        chips(laid, middle, 24);
        laid.untold = true;
        Tremor.LOGGER.info("Membrane {}: torn open {} ticks after it was laid", laid.id, laid.flesh.tornAt());
    }

    private static void sound(Laid laid, Vec3 at, SoundEvent sound, float volume, float pitch) {
        laid.level.playSound(null, at.x, at.y, at.z, sound, SoundSource.BLOCKS, volume, pitch);
    }

    /** Bits of the flesh fly off, as bits of a block being broken do. */
    private static void chips(Laid laid, Vec3 at, int count) {
        double spread = count > 8 ? 0.45 : 0.06;
        laid.level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, // the flesh's lit look: seen in the dark
                        TremorBlocks.LAIR_VEIN.get().defaultBlockState().setValue(LairVeinBlock.PULSE, 1)),
                at.x, at.y, at.z, count,
                laid.alongX ? spread : 0.05, spread, laid.alongX ? 0.05 : spread, 0.03);
    }
}
