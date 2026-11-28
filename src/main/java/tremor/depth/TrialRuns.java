package tremor.depth;

import net.minecraftforge.event.TickEvent;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import tremor.Tremor;
import tremor.wasteland.BellyEnding;
import tremor.wasteland.Wasteland;

/**
 * The runs of the trial going on now: each taken player runs a trial of their own at the same time, in a region of
 * the wasteland and of the Depth of its own ({@link TrialSlots}: slot 0 is today's places). A run has its members,
 * one for now, each with the home they go back to; the wasteland, the Depth and the belly's ending each hold an event
 * of their own per run ({@code Wasteland}, {@code Depth}, {@code BellyEnding}), handing the run on from one to the
 * next. A run lasts while one of them holds it: once none does (the player home, lost, gone), its slot is free again
 * ({@link #sweep}). Kept only in memory, as the events are; cleared when the server stops.
 * <p>
 * One heavy build at a time across runs ({@link #build}): the Depth's route, the belly's ending formed, a wave's way
 * out; a run waiting for its turn holds its stage as it is (under its black, or its creature not yet off).
 */
public final class TrialRuns {
    /** Where a member of a run goes back to: where they were taken from. */
    public record Home(ResourceKey<Level> level, Vec3 pos, float yaw, float pitch) {
    }

    public static final class Run {
        public final int id, slot;
        /** The offset of this run's places from today's ({@link TrialSlots}). */
        public final int dx, dz;
        /** The members and their homes, in the order taken (one for now). */
        public final Map<UUID, Home> members = new LinkedHashMap<>();

        Run(int id, int slot) {
            this.id = id;
            this.slot = slot;
            this.dx = TrialSlots.dx(slot);
            this.dz = TrialSlots.dz(slot);
        }

        /** The first member, the one the run was opened for. */
        public UUID first() {
            return members.keySet().iterator().next();
        }

        public Home home(UUID member) {
            return members.get(member);
        }

        @Override
        public String toString() {
            return "run " + id + " in slot " + slot + " (" + dx + " " + dz + ")";
        }
    }

    private static final Map<Integer, Run> RUNS = new LinkedHashMap<>();
    private static int nextId = 1;
    /** The run whose heavy build goes on now, or 0; the run whose build ended last, and when (nanoseconds). */
    private static int builder, lastBuilder;
    private static long builtAt;
    /**
     * Another run's build starts no sooner than this after one ends: a one-tick build (a wave's way out over chunks not
     * yet there, 1 to 1.5 s) followed at once by another's would stack into one stall the server cannot catch up.
     */
    static final long BUILD_GAP_NANOS = 2_500_000_000L;

    private TrialRuns() {
    }

    /** The run {@code player} is in, or null. */
    public static Run of(UUID player) {
        for (Run run : RUNS.values()) {
            if (run.members.containsKey(player)) {
                return run;
            }
        }
        return null;
    }

    public static Run of(ServerPlayer player) {
        return of(player.getUUID());
    }

    public static Collection<Run> all() {
        return Collections.unmodifiableCollection(RUNS.values());
    }

    /**
     * Whether a new run could be opened for {@code player} now: they are in none, the wasteland and the Depth are
     * there, and a slot is free inside the world border.
     */
    public static boolean canTake(ServerPlayer player) {
        sweep(player.server);
        return of(player) == null && slot(player.server) >= 0;
    }

    /**
     * Opens a run for {@code player} alone, their home where they stand now; null if they are in one already or no
     * slot fits ({@link #canTake}).
     */
    public static Run open(ServerPlayer player) {
        return open(player, player.level().dimension(), player.position(), player.getYRot(), player.getXRot());
    }

    public static Run open(ServerPlayer player, ResourceKey<Level> level, Vec3 pos, float yaw, float pitch) {
        if (!canTake(player)) {
            return null;
        }
        Run run = new Run(nextId++, slot(player.server));
        run.members.put(player.getUUID(), new Home(level, pos, yaw, pitch));
        RUNS.put(run.id, run);
        Tremor.LOGGER.info("trial: {} opened for {}, {} running", run, player.getGameProfile().getName(), RUNS.size());
        return run;
    }

    /** The lowest slot free and inside the world border, or -1; none without the trial's dimensions. */
    private static int slot(MinecraftServer server) {
        ServerLevel wasteland = server.getLevel(Wasteland.KEY), depth = server.getLevel(Depth.KEY);
        if (wasteland == null || depth == null) {
            return -1;
        }
        for (int s = 0; s < TrialSlots.MAX_SLOTS; s++) {
            if (taken(s)) {
                continue;
            }
            double[] b = TrialSlots.box(s);
            if (inside(wasteland, b) && inside(depth, b)) {
                return s;
            }
        }
        return -1;
    }

    private static boolean taken(int slot) {
        for (Run run : RUNS.values()) {
            if (run.slot == slot) {
                return true;
            }
        }
        return false;
    }

    private static boolean inside(ServerLevel level, double[] b) {
        var border = level.getWorldBorder();
        return border.isWithinBounds(b[0], b[1]) && border.isWithinBounds(b[2], b[3]);
    }

    /** Frees the runs no stage holds any more: their players are home, lost or gone. */
    public static void sweep(MinecraftServer server) {
        List<Run> over = new ArrayList<>();
        for (Run run : RUNS.values()) {
            if (!Wasteland.holds(run) && !Depth.holds(run) && !BellyEnding.holds(run)) {
                over.add(run);
            }
        }
        for (Run run : over) {
            RUNS.remove(run.id);
            if (builder == run.id) {
                builder = 0;
            }
            Tremor.LOGGER.info("trial: {} is over, its slot free; {} running", run, RUNS.size());
        }
    }

    public static void onServerTick(TickEvent.ServerTickEvent tick) {
        if (tick.phase != TickEvent.Phase.END) {
            return;
        }
        if (!RUNS.isEmpty()) {
            sweep(tick.getServer());
        }
    }

    public static void onServerStopped(net.minecraftforge.event.server.ServerStoppedEvent stopped) {
        RUNS.clear();
        builder = lastBuilder = 0;
    }

    /**
     * Whether {@code run} may do its heavy build now: no other run is doing one (it takes the turn until
     * {@link #built}). Two runs' builds in the same seconds would stack their stalls.
     */
    public static boolean build(Run run) {
        if (builder != 0 && builder != run.id && !RUNS.containsKey(builder)) {
            builder = 0; // its run is over
        }
        if (builder == run.id) {
            return true;
        }
        if (builder == 0 && (lastBuilder == run.id || System.nanoTime() - builtAt >= BUILD_GAP_NANOS)) {
            builder = run.id;
            return true;
        }
        return false;
    }

    /** {@code run}'s heavy build is done: the next waiting run may start its own. */
    public static void built(Run run) {
        if (builder == run.id) {
            builder = 0;
            lastBuilder = run.id;
            builtAt = System.nanoTime();
        }
    }

    /** One line per run, for the status commands. */
    public static String describe() {
        if (RUNS.isEmpty()) {
            return "Trial: no run";
        }
        StringBuilder text = new StringBuilder("Trial: " + RUNS.size() + " run" + (RUNS.size() == 1 ? "" : "s"));
        for (Run run : RUNS.values()) {
            text.append("; ").append(run).append(", ").append(run.members.size()).append(" member")
                    .append(builder == run.id ? ", building" : "");
        }
        return text.toString();
    }
}
