package tremor.hollow.cut;

import tremor.network.TremorNetwork;
import net.minecraftforge.event.TickEvent;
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
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.server.ServerStoppingEvent;
import tremor.Tremor;
import tremor.block.LairVeinBlock;
import tremor.block.TremorBlocks;
import tremor.network.TremorCutPayload;
import tremor.network.TremorMembranePayload;
import tremor.sound.TremorSounds;

/**
 * MOCK, easy to remove (the owner, 2026-11-27: cutting the flesh of a wall open with a sword or an axe): the membranes
 * of flesh laid across tunnels and the cutting of them. {@code /tremor hollow cut [look [seed]]} lays one across the way
 * three blocks ahead of the player, filling the tunnel's section there (in the open, a sheet two wide and three high);
 * {@code cut test <wide> <high> <flat|old>} one of that many blocks before the player's eyes in the look of the
 * hollow's seam now or in the one before it was made flat ({@link Membrane#STEPPED}); {@code cut clear} takes them all
 * away. It is no block (the owner, of the lair heart's grip: «пусть лучше не подпускает
 * к себе как отталкивание шупалец у сердца в логове»): each client keeps its player off it and takes the crosshair on it
 * itself, so mobs, arrows, items and the rest pass through. The flesh and the cut are a {@link Membrane}, told to the
 * clients near by as they change. The client tells each blow its player strikes at one ({@link TremorCutPayload}),
 * with where the crosshair is on it; only a sword or an axe cuts (as only an axe strips a log), and only as far as its
 * swing had come back; anything else dents it. Blows are no noise (the owner: the hollow has no tremor to hear them).
 * Torn open, the way is clear; the remains hang until it is cleared. The server never moves anybody. Server thread.
 */
public final class Membranes {
    /** A membrane is laid this far ahead of the player (blocks); its section is looked for this far round that cell. */
    private static final int AHEAD = 3;
    /** It is told to the players this near (blocks), anew every this many ticks; it is cut from this near. */
    private static final double TOLD = 64, REACH = 7;
    private static final int TELL_EVERY = 40;

    private static final class Laid {
        final int id;
        final ServerLevel level;
        final BlockPos corner;
        final boolean alongX;
        final int wide, high;
        final long cells, born;
        final Membrane flesh;
        /** The look told to the clients: the flesh's, and maybe {@link Membrane#STEPPED}. */
        final int look;
        boolean untold = true;
        /** When each player's last blow at it was taken (game time). */
        final java.util.Map<java.util.UUID, Long> blows = new java.util.HashMap<>();

        Laid(int id, ServerLevel level, BlockPos corner, boolean alongX, int wide, int high, long cells,
             Membrane flesh, int look) {
            this.look = look;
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

    /** {@code /tremor hollow cut [look [seed]] | test <wide> <high> <flat|old> | clear} */
    public static LiteralArgumentBuilder<CommandSourceStack> command() {
        var size = Commands.argument("high", IntegerArgumentType.integer(1, 8)) // its cells fit a long's 64 bits
                .then(Commands.literal("flat").executes(ctx -> test(ctx, 0)))
                .then(Commands.literal("old").executes(ctx -> test(ctx, Membrane.STEPPED)));
        return Commands.literal("cut").executes(ctx -> lay(ctx, 0, null))
                .then(Commands.literal("test").then(Commands.argument("wide", IntegerArgumentType.integer(1, 8)).then(size)))
                .then(Commands.argument("look", IntegerArgumentType.integer(1, Membrane.LOOKS))
                        .executes(ctx -> lay(ctx, IntegerArgumentType.getInteger(ctx, "look") - 1, null))
                        .then(Commands.argument("seed", LongArgumentType.longArg()) // the films: the same flesh
                                .executes(ctx -> lay(ctx, IntegerArgumentType.getInteger(ctx, "look") - 1,
                                        LongArgumentType.getLong(ctx, "seed")))))
                .then(Commands.literal("clear").executes(Membranes::clear));
    }

    /** Whether the flesh may fill the cell {@code pos}: nothing there to collide with, no fluid. */
    public static boolean free(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        return state.getCollisionShape(level, pos).isEmpty() && state.getFluidState().isEmpty();
    }

    /**
     * The tunnel's section a membrane laid at {@code start} across {@code through} would fill ({@link Membrane#section}),
     * each cell {@code {x, y, z}}; null where it would be the open's sheet instead (that cell not free, or no tunnel).
     */
    public static List<int[]> section(ServerLevel level, BlockPos start, Direction through) {
        Direction aside = through.getClockWise();
        return Membrane.section(start.getX(), start.getY(), start.getZ(), aside.getStepX(), aside.getStepZ(),
                (x, y, z) -> free(level, new BlockPos(x, y, z)));
    }

    private static int lay(CommandContext<CommandSourceStack> ctx, int look, Long asked) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        ServerLevel level = player.serverLevel();
        Direction through = player.getDirection();
        BlockPos start = player.blockPosition().relative(through, AHEAD);
        clearNear(level, start);
        Laid laid = lay(level, start, through, look, asked);
        if (laid == null) {
            ctx.getSource().sendFailure(Component.literal("No room for a membrane ahead"));
            return 0;
        }
        ctx.getSource().sendSuccess(() -> Component.literal(String.format(Locale.ROOT,
                "A membrane of flesh %d wide and %d high at %s across %s (look %d)", laid.wide, laid.high,
                laid.corner.toShortString(), through.getAxis().getName(), look + 1)), false);
        return 1;
    }

    /** Whatever membrane stood near {@code start} is taken away. */
    private static void clearNear(ServerLevel level, BlockPos start) {
        for (Iterator<Laid> it = LAID.iterator(); it.hasNext(); ) {
            Laid old = it.next();
            if (old.level == level && old.corner.closerThan(start, 8)) {
                it.remove();
                tell(old, true);
            }
        }
    }

    /**
     * {@code cut test <wide> <high> <flat|old>}: a membrane {@code wide} by {@code high} blocks ({@link #AHEAD} ahead,
     * across the player's way, its middle before their eyes, standing on their floor; only its free cells), in the
     * seam's look now or ({@code look} {@link Membrane#STEPPED}) in the one before it was made flat: to cut both at
     * different sizes.
     */
    private static int test(CommandContext<CommandSourceStack> ctx, int look) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        ServerLevel level = player.serverLevel();
        Direction through = player.getDirection(), aside = through.getClockWise();
        int wide = IntegerArgumentType.getInteger(ctx, "wide"), high = IntegerArgumentType.getInteger(ctx, "high");
        BlockPos start = player.blockPosition().relative(through, AHEAD).relative(aside, -(wide - 1) / 2);
        clearNear(level, start);
        Set<BlockPos> section = new HashSet<>();
        for (int x = 0; x < wide; x++) {
            for (int y = 0; y < high; y++) {
                BlockPos at = start.relative(aside, x).above(y);
                if (free(level, at)) {
                    section.add(at);
                }
            }
        }
        Laid laid = section.isEmpty() ? null : laid(level, section, start, through, look, null);
        if (laid == null) {
            ctx.getSource().sendFailure(Component.literal("No room for a membrane ahead"));
            return 0;
        }
        ctx.getSource().sendSuccess(() -> Component.literal(String.format(Locale.ROOT,
                "A membrane of flesh %d wide and %d high at %s across %s, %s; cut it with a sword or an axe", laid.wide,
                laid.high, laid.corner.toShortString(), through.getAxis().getName(),
                look == Membrane.STEPPED ? "the old look (slabs a texel square)" : "the look now (a flat sheet)")), false);
        return 1;
    }

    /**
     * Lays a membrane across {@code through} filling the way's section at {@code start} (a block up if that one is
     * not free), as the command does; its id, or -1 if there is no room. A hollow's seam lays its own so.
     */
    public static int lay(ServerLevel level, BlockPos start, Direction through, Long asked) {
        Laid laid = lay(level, start, through, 0, asked);
        return laid == null ? -1 : laid.id;
    }

    /** Takes membrane {@code id} away (its remains too). */
    public static void remove(int id) {
        for (Iterator<Laid> it = LAID.iterator(); it.hasNext(); ) {
            Laid laid = it.next();
            if (laid.id == id) {
                it.remove();
                tell(laid, true);
            }
        }
    }

    /** Whether a whole membrane stands across cell {@code pos} ({@link Membrane#covers}): no block is put there. */
    public static boolean standsIn(net.minecraft.world.level.Level level, BlockPos pos) {
        for (Laid laid : LAID) {
            if (laid.level == level && !laid.flesh.torn() && Membrane.covers(laid.corner.getX(), laid.corner.getY(),
                    laid.corner.getZ(), laid.alongX, laid.wide, laid.high, laid.cells, pos.getX(), pos.getY(), pos.getZ())) {
                return true;
            }
        }
        return false;
    }

    /** Whether membrane {@code id} has been torn open (or is gone). */
    public static boolean torn(int id) {
        for (Laid laid : LAID) {
            if (laid.id == id) {
                return laid.flesh.tornAt() != Membrane.NEVER;
            }
        }
        return true;
    }

    private static Laid lay(ServerLevel level, BlockPos start, Direction through, int look, Long asked) {
        Direction aside = through.getClockWise();
        if (!free(level, start)) {
            start = start.above();
        }
        // The tunnel's section: the free cells joined to that one in its plane; running out of the window, the open.
        Set<BlockPos> section = new HashSet<>();
        List<int[]> cells = section(level, start, through);
        if (cells != null) {
            cells.forEach(c -> section.add(new BlockPos(c[0], c[1], c[2])));
        } else { // a sheet two wide and three high
            for (int x = 0; x < 2; x++) {
                for (int y = 0; y < 3; y++) {
                    BlockPos at = start.relative(aside, x).above(y);
                    if (free(level, at)) {
                        section.add(at);
                    }
                }
            }
        }
        return section.isEmpty() ? null : laid(level, section, start, through, look, asked);
    }

    /** A membrane over {@code section} (free cells in one plane across {@code through}, that of {@code start}). */
    private static Laid laid(ServerLevel level, Set<BlockPos> section, BlockPos start, Direction through, int look,
                             Long asked) {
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
        for (BlockPos at : section) {
            cells |= 1L << ((alongX ? at.getX() : at.getZ()) - minA + (at.getY() - minY) * wide);
        }
        int id = ++ids;
        long seed = asked != null ? asked
                : (corner.asLong() ^ 0x5DEECE66DL) * 0x9E3779B97F4A7C15L + id * 0xBF58476D1CE4E5B9L;
        Laid laid = new Laid(id, level, corner, alongX, wide, high, cells,
                new Membrane(wide, high, cells, seed, look & ~Membrane.STEPPED), look);
        LAID.add(laid);
        tell(laid, false);
        Tremor.LOGGER.info("Membrane {}: {} by {} at {} along {}, look {}{}, seed {}", id, wide, high,
                corner.toShortString(), alongX ? "x" : "z", (look & ~Membrane.STEPPED) + 1,
                (look & Membrane.STEPPED) != 0 ? " (the old sheet of slabs)" : "", seed);
        return laid;
    }

    private static int clear(CommandContext<CommandSourceStack> ctx) {
        int count = LAID.size();
        LAID.forEach(laid -> tell(laid, true));
        LAID.clear();
        ctx.getSource().sendSuccess(() -> Component.literal(count + " membrane" + (count == 1 ? "" : "s")
                + " taken away"), false);
        return count;
    }

    public static void onLevelTick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        if (!(event.level instanceof ServerLevel level) || LAID.isEmpty()) {
            return;
        }
        long time = level.getGameTime();
        for (Laid laid : LAID) {
            if (laid.level != level || !level.isLoaded(laid.corner)) {
                continue;
            }
            Membrane.Did did = laid.flesh.tick(laid.now());
            if (did == Membrane.Did.TORN) {
                torn(laid);
            } else if (did == Membrane.Did.WEAVE) {
                float[] tip = laid.flesh.tip(laid.now());
                if (tip != null) { // the flesh begins to grow back over the cut: hurry
                    Vec3 at = laid.at(tip[0], tip[1]);
                    sound(laid, at, TremorSounds.GRIP_MEND.get(), 0.7F, 0.8F + 0.2F * level.random.nextFloat());
                }
            }
            if (laid.untold || (time + laid.id) % TELL_EVERY == 0) {
                tell(laid, false);
            }
        }
    }

    public static void onServerStopping(ServerStoppingEvent event) {
        LAID.clear();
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
        TremorNetwork.sendToPlayersNear(laid.level, null, middle.x, middle.y, middle.z, TOLD,
                new TremorMembranePayload(laid.id, gone, laid.corner, laid.alongX, laid.wide, laid.high, laid.cells,
                        m.seed, laid.look, laid.born, m.tornAt(), m.dentU(), m.dentV(), m.dentAt(), m.dentPush(), cuts,
                        cutAts, healAts));
    }

    /** A blow a player strikes at a membrane, as their client tells it. */
    public static void onCut(Player sender, TremorCutPayload cut) {
        if (!(sender instanceof ServerPlayer player) || player.isSpectator() || !player.isAlive()
                || !Float.isFinite(cut.u()) || !Float.isFinite(cut.v())) {
            return; // the client sends none of a spectator's or a dead player's blows; a modified one might
        }
        Laid laid = null;
        for (Laid l : LAID) {
            laid = l.id == cut.id() && l.level == player.level() ? l : laid;
        }
        if (laid == null) {
            return;
        }
        // Blows faster than a player can strike are a modified client's (the core review): each would be a sound for
        // everyone near and a line in the log.
        long time = laid.level.getGameTime();
        if (Membrane.tooSoon(laid.blows.get(player.getUUID()), time)) {
            return;
        }
        laid.blows.put(player.getUUID(), time);
        Vec3 at = laid.at(cut.u(), cut.v());
        if (player.getEyePosition().distanceToSqr(at) > REACH * REACH) {
            return;
        }
        ItemStack held = player.getMainHandItem();
        boolean axe = held.is(ItemTags.AXES);
        // A blow takes the weapon's damage as far as its swing had come back, as on a mob, then the swing comes back anew
        // (point 9 of briefs/fixes-nests.md): its power is that over an iron sword's full swing.
        double damage = tremor.item.Blows.struck(player), power = damage / tremor.core.lair.NestDrag.IRON;
        tremor.item.ToolWear.strike(player); // wears as on a mob (read after: a blade worn out by it still cuts)
        boolean blade = power >= Membrane.WEAKEST;
        // The flesh gives away from the one who struck it.
        double side = laid.alongX ? at.z - player.getZ() : at.x - player.getX();
        Membrane.Did did = laid.flesh.hit(cut.u(), cut.v(), power, axe, side >= 0 ? 1 : -1, laid.now());
        Tremor.LOGGER.info("Membrane {}: a blow at {} {} with {} ({} damage): {}", laid.id,
                String.format(Locale.ROOT, "%.1f", cut.u()), String.format(Locale.ROOT, "%.1f", cut.v()),
                held.isEmpty() ? "a bare hand" : held.getItem(), String.format(Locale.ROOT, "%.1f", damage), did);
        if (did == Membrane.Did.DENT) {
            sound(laid, at, SoundEvents.SCULK_BLOCK_HIT, 0.9F, blade ? 0.8F : 0.6F);
            if (blade) {
                sound(laid, at, SoundEvents.PLAYER_ATTACK_WEAK, 0.5F, 0.8F); // nothing to bite on
            }
        } else if (did == Membrane.Did.CUT) {
            sound(laid, at, SoundEvents.PLAYER_ATTACK_SWEEP, 0.5F, 1.2F);
            sound(laid, at, TremorSounds.GRIP_SPLIT.get(), 0.5F + 0.3F * (float) Math.min(1, power),
                    0.9F + 0.3F * laid.level.random.nextFloat());
            float[] tip = laid.flesh.tip(laid.now() + 4);
            chips(laid, tip == null ? at : laid.at(tip[0], tip[1]), 6);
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
