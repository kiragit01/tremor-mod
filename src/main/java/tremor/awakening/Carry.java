package tremor.awakening;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.neoforged.neoforge.network.PacketDistributor;
import tremor.Tremor;
import tremor.config.TremorConfig;
import tremor.core.graph.SurfaceGraph;
import tremor.core.math.Vec3;
import tremor.core.math.VoxelPos;
import tremor.core.maw.Jaws;
import tremor.core.shape.AwakeningParams;
import tremor.core.shape.BumpParams;
import tremor.entity.Listeners;
import tremor.entity.MinorIds;
import tremor.entity.Police;
import tremor.entity.TremorEntity;
import tremor.entity.TremorManager;
import tremor.entity.TremorRuntime;
import tremor.network.TremorBlackoutPayload;
import tremor.network.TremorStatePayload;
import tremor.sound.TremorSounds;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The carry (a prototype for 1.5.0; the user, 2026-11-12): a police ({@link Police}) that reaches a player who could be
 * taken, where an Awakening would start, grabs them instead and carries them to its huge tremor, which swallows them.
 * <ol>
 *   <li>A hill rises under the player over {@value #SWALLOW_TICKS} ticks, as high and as wide as the Awakening's
 *   swallowing hill, the player rooted ({@link Root}: the head free to turn) and in the Darkness, while the police's
 *   own hill sinks into it: the police is gone with them. Then the screen goes black (the blackout of the hollow's
 *   entry).</li>
 *   <li>Under the full black a hill rises in front of the huge one, on its surface {@value #AHEAD_SIDES} side lengths
 *   of its hill ahead of it, and the player is moved into it, turned toward the huge one, and rooted there, as the
 *   victor of the hollow is in the hill they come out of; the hill at the old place sinks.</li>
 *   <li>The screen comes back on that hill's blocks around the player; it sinks halfway and holds them.</li>
 *   <li>The huge one crawls straight at them, and as the edge of its hill reaches them (its middle within
 *   {@value #MAW_SIDES} of its side lengths) it dives, the hill round them sinks flat, and its maw comes up out of the
 *   ground all round them and closes ({@link Jaws}; the owner, 2026-12-25). Where there is no room for a maw
 *   ({@link #room}) it crawls on over them (within {@value #RUN_OVER_SIDES}) and the hill swells back. Either way a real
 *   Awakening starts with it, its build-up skipped, then where a huge one swallows to ({@link #swallowInto}).</li>
 * </ol>
 * The hills are drawn as bumps of their own (as the listeners are), so everybody near sees them, and the huge one
 * coming. If the huge one is gone, or the player dies, logs out or leaves the dimension, the carry ends cleanly: the
 * root lets go, the Darkness and the black are taken away, the hills sink. Not saved. Server thread only; every number
 * here is provisional.
 */
public final class Carry {
    private enum Step { SWALLOW, DARK, HELD, RUN_OVER }

    /** The police grabs a player its bump has come this near (blocks, horizontally): its hill over them. */
    static final double GRAB_REACH = 3;
    /** The swallow hill rises this long (ticks)... */
    static final int SWALLOW_TICKS = 20;
    /** ...then the screen goes black over this long... */
    static final int FADE_TICKS = 10;
    /** ...and is black for sure this long after it was told (its fade, and a client a little behind). */
    static final int BLACK_TICKS = FADE_TICKS + 6;
    /** The hill before the huge one rises this long under the black... */
    static final int RISE_TICKS = 20;
    /** ...and the screen comes back this long after the move: risen, and drawn on the player's client by then. */
    static final int LIGHT_TICKS = RISE_TICKS + 10;
    /** A hill sinks (or sinks halfway) over this long. */
    static final int SINK_TICKS = 30;
    /** The hill before the huge one rises this many of its hill's side lengths ahead of it... */
    static final double AHEAD_SIDES = 1.5;
    /** ...and, the screen back, sinks to this share of its height and holds the player. */
    static final double HOLD_SHARE = 0.5;
    /** The huge one has run over the player once its middle is this many of its side lengths from them. */
    static final double RUN_OVER_SIDES = 0.5;
    /** Or, where its maw has room, it dives once its middle is this many of its side lengths from them. */
    static final double MAW_SIDES = 0.9;
    /** The spots looked at for one with room for its maw: so many times as far ahead. */
    private static final double[] FARTHER = {1, 1.35, 1.7};
    /** The huge one aims at the player again this often (ticks)... */
    static final int AIM_TICKS = 10;
    /** ...and swallows them all the same once it has come at them this long (ticks): something is in its way. */
    static final int RUN_OVER_TICKS = 20 * 20;
    /**
     * Run over, the player is not let out: the hill that held them swells back to its whole height over this long
     * (ticks) as the huge one sinks into the ground under them (an Awakening took it), and stands while they are
     * swallowed and this long more (into the black), then sinks.
     */
    static final int SWELL_TICKS = 10;
    static final int STAND_TICKS = 20;
    /** The police that grabbed is removed once its hill is this low (blocks), or this long after it began to sink. */
    static final double GONE_HEIGHT = 0.02;
    static final int GONE_TICKS = 60;
    /** The hills are as high and as wide as the Awakening's swallowing hill. */
    private static final AwakeningParams SHAPE = AwakeningParams.defaults();

    /** A hill of a carry, drawn as a bump of its own: rising or sinking eased at both ends, from where it is. */
    private static final class Hill {
        final ServerLevel level;
        final int instance = MinorIds.next();
        final Vec3 at;
        final BumpParams shape;
        final Set<UUID> told = new HashSet<>();
        double from, to;
        long since;
        int ticks;
        boolean synced;

        Hill(ServerLevel level, Vec3 at) {
            this.level = level;
            this.at = at;
            BumpParams d = BumpParams.defaults();
            double sigma = SHAPE.hillSigma();
            this.shape = new BumpParams(SHAPE.hillHeight(), sigma, sigma, sigma, d.trailLag(), d.trailSigma(), 0,
                    d.jitter());
        }

        /** A second move after this one: to {@code height} over {@code ticks} from game time {@code at}. */
        double thenHeight;
        int thenTicks;
        long thenAt = Long.MIN_VALUE;

        /** From its height now to {@code height} over {@code ticks} from {@code now}. */
        void to(double height, int ticks, long now) {
            from = height(now);
            to = height;
            since = now;
            this.ticks = ticks;
            thenAt = Long.MIN_VALUE;
        }

        /** Then, from game time {@code at} on, to {@code height} over {@code ticks}. */
        void then(double height, int ticks, long at) {
            thenHeight = height;
            thenTicks = ticks;
            thenAt = at;
        }

        double height(long now) {
            double t = ticks <= 0 ? 1 : Math.max(0, Math.min(1, (now - since) / (double) ticks));
            return from + (to - from) * t * t * (3 - 2 * t);
        }

        /** One tick; true once it has sunk and is gone. */
        boolean tick(long now) {
            if (thenAt != Long.MIN_VALUE && now >= thenAt) {
                to(thenHeight, thenTicks, now);
            }
            if (to <= 0 && now - since >= ticks) {
                PacketDistributor.sendToPlayersInDimension(level, TremorStatePayload.absent(instance, now));
                return true;
            }
            if (!synced || now % TremorConfig.COMMON.syncInterval.get() == 0) {
                synced = true;
                Listeners.sync(level, instance, shape, at, Vec3.UNIT_Y, Vec3.UNIT_X, Vec3.ZERO, height(now), 0, told,
                        now);
            }
            return false;
        }
    }

    /** A police that grabbed somebody, sinking away into the swallow hill since {@link #since}. */
    private record Sinking(TremorRuntime police, long since) {
    }

    private static final Map<UUID, Carry> CARRIES = new HashMap<>();
    private static final List<Hill> HILLS = new ArrayList<>();
    private static final List<Sinking> SINKING = new ArrayList<>();

    private final ServerLevel level;
    private final UUID target;
    /** The player object at the start: another one with the same UUID is the target respawned. */
    private final ServerPlayer instance;
    private final String name;
    /** The huge tremor it carries them to. */
    private final int parent;
    private final Root root = new Root();
    private Step step = Step.SWALLOW;
    private long since;
    private Hill swallow, hold;
    /** The screen was told to go black and has not been told to come back yet. */
    private boolean black;
    private boolean lit, sinking;
    /** There is room round them for the huge one's maw. */
    private boolean maw;
    /** When the Darkness given last ends; {@link Long#MIN_VALUE} while none is given. */
    private long darknessEnd = Long.MIN_VALUE;

    private Carry(ServerLevel level, ServerPlayer player, int parent) {
        this.level = level;
        this.target = player.getUUID();
        this.instance = player;
        this.name = player.getGameProfile().getName();
        this.parent = parent;
        this.since = level.getGameTime();
    }

    /** Whether {@code player} is being carried: nothing else takes them meanwhile ({@link AwakeningManager#takeable}). */
    public static boolean carried(UUID player) {
        return CARRIES.containsKey(player);
    }

    /** Whether {@code police} has grabbed somebody and sinks away with them. */
    public static boolean grabbing(TremorRuntime police) {
        for (Sinking s : SINKING) {
            if (s.police == police) {
                return true;
            }
        }
        return false;
    }

    /** Whether a police's bump at {@code bump} has come near enough to the feet at {@code feet} to grab them. */
    static boolean grabs(Vec3 bump, Vec3 feet) {
        return AwakeningRules.reaches(bump, feet, GRAB_REACH);
    }

    /**
     * {@code police} of the huge {@code parent} reached {@code player}: the carry begins. False (nothing happens) if the
     * player is carried already or the huge one is gone.
     */
    static boolean start(ServerLevel level, ServerPlayer player, TremorRuntime police, TremorRuntime parent) {
        if (carried(player.getUUID()) || parent == null || parent.entity() == null || police.entity() == null) {
            return false;
        }
        long now = level.getGameTime();
        Carry carry = new Carry(level, player, parent.entity().instance());
        CARRIES.put(carry.target, carry);
        carry.root.start(player);
        carry.darken(player);
        BlockPos under = BlockPos.containing(player.getX(), player.getY() - 0.2, player.getZ());
        carry.swallow = new Hill(level, new Vec3(under.getX() + 0.5, under.getY() + 0.5, under.getZ() + 0.5));
        carry.swallow.to(SHAPE.hillHeight(), SWALLOW_TICKS, now);
        HILLS.add(carry.swallow);
        // The police's own hill sinks into the swallow hill where it stands (it leaves: it strikes and hears nobody
        // meanwhile), and it is gone with the player.
        TremorEntity p = police.entity();
        p.setLeaving(true);
        police.setAi(false);
        SINKING.add(new Sinking(police, now));
        level.playSound(null, player.getX(), player.getY(), player.getZ(), TremorSounds.PULL, SoundSource.HOSTILE,
                (float) TremorConfig.COMMON.transitionVolume.getAsDouble(), 0.9f);
        Vec3 bump = p.crawler().position();
        Tremor.LOGGER.info(String.format(Locale.ROOT, "Police #%d of tremor #%d grabs %s at %.1f %.1f %.1f (its bump at "
                        + "%.1f %.1f %.1f): the carry begins", p.instance(), carry.parent, carry.name, player.getX(),
                player.getY(), player.getZ(), bump.x(), bump.y(), bump.z()));
        return true;
    }

    /** Each level tick, before the Awakenings ({@link AwakeningManager}): the carries go on, the hills rise and sink. */
    static void tick(ServerLevel level) {
        long now = level.getGameTime();
        for (Carry carry : List.copyOf(CARRIES.values())) {
            if (carry.level == level) {
                carry.tick(now);
            }
        }
        HILLS.removeIf(hill -> hill.level == level && hill.tick(now));
        SINKING.removeIf(s -> s.police.level() == level && sunk(s, now));
    }

    /** The target logs out: the carry ends before the player is saved, without the Darkness. */
    static void loggedOut(ServerPlayer player) {
        Carry carry = CARRIES.get(player.getUUID());
        if (carry != null) {
            carry.end("logged out");
        }
    }

    /** The server stops: every carry lets its player go. */
    static void clear() {
        for (Carry carry : List.copyOf(CARRIES.values())) {
            carry.end("the server stops");
        }
        HILLS.clear();
        SINKING.clear();
    }

    /** For {@code /tremor info}: the carries of {@code level}, one line each; null if there are none. */
    static String describe(ServerLevel level) {
        StringBuilder text = new StringBuilder();
        for (Carry carry : CARRIES.values()) {
            if (carry.level == level) {
                text.append(text.length() == 0 ? "" : "\n").append(String.format(Locale.ROOT,
                        "Carry of %s to tremor #%d: %s for %.1f s", carry.name, carry.parent,
                        carry.step.name().toLowerCase(Locale.ROOT).replace('_', '-'),
                        (level.getGameTime() - carry.since) / 20.0));
            }
        }
        return text.length() == 0 ? null : text.toString();
    }

    /** {@code /tremor carry}: the nearest police, or one sent out now, grabs whoever runs it, skipping the search. */
    public static LiteralArgumentBuilder<CommandSourceStack> command() {
        return Commands.literal("carry").executes(Carry::command);
    }

    private static int command(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        CommandSourceStack source = ctx.getSource();
        ServerPlayer player = source.getPlayerOrException();
        ServerLevel level = source.getLevel();
        if (!AwakeningManager.takeable(player)) {
            source.sendFailure(Component.literal("You cannot be taken now: survival mode, no Awakening, not carried"));
            return 0;
        }
        TremorRuntime police = null;
        double best = Double.POSITIVE_INFINITY;
        for (TremorRuntime runtime : TremorManager.runtimes(level)) {
            if (Police.parent(runtime) != null && !grabbing(runtime)) {
                double d = player.distanceToSqr(runtime.entity().crawler().position().x(),
                        runtime.entity().crawler().position().y(), runtime.entity().crawler().position().z());
                if (d < best) {
                    best = d;
                    police = runtime;
                }
            }
        }
        TremorRuntime parent = police == null ? null : Police.parent(police);
        if (police == null) {
            TremorRuntime runtime = tremor.debug.DebugProbe.tremor(level, player, player.getX(), player.getY(),
                    player.getZ());
            parent = runtime == null ? null : Police.parent(runtime) != null ? Police.parent(runtime) : runtime;
            police = parent == null || parent.entity() == null || !tremor.core.behavior.Mass.huge(parent.entity().mass())
                    ? null : Police.sendNow(parent);
        }
        if (police == null || !start(level, player, police, parent)) {
            source.sendFailure(Component.literal("No police and no huge tremor to send one (/tremor mass 4)"));
            return 0;
        }
        int instance = police.entity().instance();
        source.sendSuccess(() -> Component.literal("Police #" + instance + " grabs you"), false);
        return instance;
    }

    // ---- one carry ----

    private ServerPlayer player() {
        return level.getServer().getPlayerList().getPlayer(target);
    }

    private void tick(long now) {
        ServerPlayer player = player();
        String gone = player == null || player.hasDisconnected() ? "logged out" : !player.isAlive()
                || player != instance ? "died" : player.level() != level ? "left the dimension" : null;
        if (gone != null) {
            end(gone);
            return;
        }
        TremorRuntime big = TremorManager.byInstance(level, parent);
        if (big == null || big.entity() == null || big.entity().leaving() || big.absorbed()) {
            end("its huge tremor is gone");
            return;
        }
        root.hold(player);
        long t = now - since;
        switch (step) {
            case SWALLOW -> {
                darken(player);
                if (t >= SWALLOW_TICKS) {
                    blackout(player, true);
                    step(Step.DARK, now);
                }
            }
            case DARK -> {
                darken(player);
                if (t >= BLACK_TICKS) {
                    if (move(player, big, now)) {
                        step(Step.HELD, now);
                    } else {
                        end("no room before its huge tremor");
                    }
                }
            }
            case HELD -> {
                if (!lit && t >= LIGHT_TICKS) {
                    lit = true;
                    undarken(player);
                    blackout(player, false);
                }
                if (!sinking && t >= LIGHT_TICKS + FADE_TICKS) {
                    sinking = true;
                    hold.to(SHAPE.hillHeight() * HOLD_SHARE, SINK_TICKS, now);
                }
                if (t >= LIGHT_TICKS + FADE_TICKS + SINK_TICKS) {
                    double hunt = TremorConfig.COMMON.huntAt.get() + 5;
                    if (big.entity().anger() < hunt) {
                        big.setAnger(hunt); // it comes at a hunt's speed at least
                    }
                    step(Step.RUN_OVER, now);
                    aim(big, player);
                }
            }
            case RUN_OVER -> {
                if (t % AIM_TICKS == 0) {
                    aim(big, player);
                }
                Vec3 at = big.entity().crawler().position();
                double off = Math.hypot(at.x() - player.getX(), at.z() - player.getZ());
                if (off <= (maw ? MAW_SIDES : RUN_OVER_SIDES) * big.entity().shape().sigmaSide() || t >= RUN_OVER_TICKS) {
                    runOver(player, big, now, off);
                }
            }
        }
    }

    private void step(Step next, long now) {
        step = next;
        since = now;
    }

    /**
     * Under the full black: the hill before the huge one rises, the player is moved into it and rooted there, turned
     * toward the huge one; the swallow hill sinks. False if there is no floor to stand on before it.
     */
    private boolean move(ServerPlayer player, TremorRuntime big, long now) {
        Vec3 c = big.entity().crawler().position(), f = big.entity().crawler().forward();
        double fx = f.x(), fz = f.z(), length = Math.hypot(fx, fz);
        if (length < 1e-6) {
            fx = player.getX() - c.x();
            fz = player.getZ() - c.z();
            length = Math.hypot(fx, fz);
        }
        if (length < 1e-6) {
            fx = 0;
            fz = 1;
            length = 1;
        }
        double heading = Math.atan2(fz / length, fx / length);
        double ahead = AHEAD_SIDES * big.entity().shape().sigmaSide();
        BlockPos floor = null, any = null;
        for (int i = 0; i < 9 * FARTHER.length && floor == null; i++) {
            // Straight ahead first, then turned a little more each way: the ground right before it may be no floor. One
            // with room for its maw, else the first to stand on.
            double angle = heading + (i % 9 + 1) / 2 * 0.45 * (i % 9 % 2 == 0 ? -1 : 1), far = ahead * FARTHER[i / 9];
            long node = big.snap(BlockPos.containing(c.x() + Math.cos(angle) * far, c.y() + 1,
                    c.z() + Math.sin(angle) * far));
            BlockPos p = node == SurfaceGraph.NO_NODE ? null
                    : new BlockPos(VoxelPos.x(node), VoxelPos.y(node), VoxelPos.z(node));
            if (p != null && standable(p)) {
                any = any == null && i < 9 ? p : any;
                floor = room(p) ? p : null;
            }
        }
        maw = floor != null;
        floor = maw ? floor : any;
        if (floor == null) {
            return false;
        }
        double x = floor.getX() + 0.5, y = floor.getY() + 1, z = floor.getZ() + 0.5;
        float yaw = (float) Math.toDegrees(Math.atan2(c.z() - z, c.x() - x)) - 90;
        root.release();
        player.teleportTo(level, x, y, z, yaw, player.getXRot());
        root.start(player);
        swallow.to(0, SINK_TICKS, now);
        hold = new Hill(level, new Vec3(x, floor.getY() + 0.5, z));
        hold.to(SHAPE.hillHeight(), RISE_TICKS, now);
        HILLS.add(hold);
        Tremor.LOGGER.info(String.format(Locale.ROOT, "Carry: %s is put into a hill before tremor #%d at %.1f %.1f %.1f",
                name, parent, x, y, z));
        return true;
    }

    /** Whether a player can stand on {@code floor}: solid, with room for them over it. */
    private boolean standable(BlockPos floor) {
        return !level.getBlockState(floor).getCollisionShape(level, floor).isEmpty()
                && level.getBlockState(floor.above()).getCollisionShape(level, floor.above()).isEmpty()
                && level.getBlockState(floor.above(2)).getCollisionShape(level, floor.above(2)).isEmpty();
    }

    /** Whether the maw has room round one standing on {@code floor}: ground under all of its jaws, nothing solid over it. */
    private boolean room(BlockPos floor) {
        int r = (int) Math.ceil(Jaws.ROOT + 1);
        for (BlockPos p : BlockPos.betweenClosed(floor.offset(-r, 0, -r), floor.offset(r, 0, r))) {
            if (Math.hypot(p.getX() - floor.getX(), p.getZ() - floor.getZ()) > Jaws.ROOT + 1) {
                continue;
            }
            int top = 1;
            while (top >= -2 && level.getBlockState(p.above(top)).getCollisionShape(level, p.above(top)).isEmpty()) {
                top--;
            }
            if (top < -2) {
                return false;
            }
            for (int y = top + 1; y <= Jaws.HIGH + 1; y++) {
                if (!level.getBlockState(p.above(y)).getCollisionShape(level, p.above(y)).isEmpty()) {
                    return false;
                }
            }
        }
        return true;
    }

    /** The huge one heads for where the player stands (a goto, which its brain does not override). */
    static void aim(TremorRuntime big, ServerPlayer player) {
        long goal = big.snap(BlockPos.containing(player.getX(), player.getY() - 0.2, player.getZ()));
        if (goal != SurfaceGraph.NO_NODE) {
            big.moveTo(goal, null);
        }
    }

    /** The huge one has reached the player: it swallows them ({@link #swallowInto}). */
    private void runOver(ServerPlayer player, TremorRuntime big, long now, double off) {
        CARRIES.remove(target);
        root.release();
        boolean taken = swallowInto(level, player, big, maw);
        if (taken && maw) {
            hold.to(0, Jaws.STILL, now);
        } else if (taken) {
            hold.to(SHAPE.hillHeight(), SWELL_TICKS, now);
            hold.then(0, SINK_TICKS, now + SWELL_TICKS + TremorConfig.COMMON.awakening.swallowTicks.get()
                    + STAND_TICKS);
        } else {
            hold.to(0, SINK_TICKS, now);
        }
        Tremor.LOGGER.info(String.format(Locale.ROOT, "Carry: tremor #%d %s %s (%.1f blocks off)", parent,
                taken ? maw ? "dives, its maw takes" : "runs over and swallows" : "cannot swallow (an Awakening has them already), it lets go of",
                name, off));
        if (!taken) {
            undarken(player);
        }
    }

    /**
     * Where a huge tremor swallows the player it ran over, and the swallow itself: a real Awakening with it, its
     * build-up skipped, whose swallow leads into the trial ({@link AwakeningManager#intoTrial}). False if none can start
     * (another has them already: a command's).
     */
    private static boolean swallowInto(ServerLevel level, ServerPlayer player, TremorRuntime big, boolean maw) {
        return AwakeningManager.carried(level, player, big, maw) != null;
    }

    /** It ends without a swallow ({@code why}): the root lets go, the Darkness and the black go, the hills sink. */
    private void end(String why) {
        CARRIES.remove(target);
        long now = level.getGameTime();
        root.release();
        ServerPlayer player = player();
        if (player != null) {
            undarken(player);
            if (black) {
                blackout(player, false);
            }
        }
        if (swallow != null) {
            swallow.to(0, SINK_TICKS, now);
        }
        if (hold != null) {
            hold.to(0, SINK_TICKS, now);
        }
        Tremor.LOGGER.info("Carry of {} to tremor #{} ends: {}", name, parent, why);
    }

    private void blackout(ServerPlayer player, boolean dark) {
        black = dark;
        PacketDistributor.sendToPlayer(player, new TremorBlackoutPayload(dark, FADE_TICKS));
    }

    /** Keeps the player in the Darkness, as the Awakening does: a short one, renewed. */
    private void darken(ServerPlayer player) {
        MobEffectInstance current = player.getEffect(MobEffects.DARKNESS);
        if (current == null || current.endsWithin(AwakeningRules.DARKNESS_RENEW_TICKS)) {
            player.addEffect(new MobEffectInstance(MobEffects.DARKNESS, AwakeningRules.DARKNESS_TICKS, 0, false,
                    false));
            darknessEnd = level.getGameTime() + AwakeningRules.DARKNESS_TICKS;
        }
    }

    /** Takes the Darkness it gave away again, not a longer one (somebody else's). */
    private void undarken(ServerPlayer player) {
        if (darknessEnd == Long.MIN_VALUE) {
            return;
        }
        MobEffectInstance current = player.getEffect(MobEffects.DARKNESS);
        if (current != null && AwakeningRules.ownDarkness(current.getDuration(), darknessEnd, level.getGameTime())) {
            player.removeEffect(MobEffects.DARKNESS);
        }
        darknessEnd = Long.MIN_VALUE;
    }

    /** The police that grabbed: removed once its hill has sunk; true once it is gone. */
    private static boolean sunk(Sinking s, long now) {
        TremorEntity e = s.police.entity();
        if (e == null) {
            return true;
        }
        if (!e.massEasing(now) && e.crawler().amplitude() < GONE_HEIGHT || now - s.since > GONE_TICKS) {
            TremorManager.despawn(s.police);
            return true;
        }
        return false;
    }
}
