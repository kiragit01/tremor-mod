package tremor.client.hollow;

import net.minecraft.SharedConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraftforge.event.TickEvent;
import tremor.core.shape.HollowParams;
import tremor.core.shape.Ripple;
import net.minecraft.core.BlockPos;
import tremor.network.TremorHollowStatePayload;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

/**
 * The beats of the node of the hollow the local player is in (SPEC 9 phase 2: "пульсирующий блок-узел ... выдаёт себя
 * сердцебиением и рябью в такт пульсу"), kept by the client at the pace the server sends ({@link
 * TremorHollowStatePayload#beatTicks}, quicker as the hollow closes; {@link PulseClock}). Every beat runs a ring out
 * from the node over the ground ({@link HollowGround}) and sounds the heartbeat at the node
 * ({@code tremor.client.sound.HollowSounds}), both from here, so they keep time together.
 * <p>
 * The pulse runs on the level's game time (it stops while the game is paused or the server stands still) while
 * {@link ClientHollow} knows a node; the first beat comes soon after the client learns of it. A beat is remembered
 * for as long as its ring runs. Everything is dropped when the client level changes. Main thread only.
 */
public final class HollowPulse {
    /** Beats are remembered this long (game ticks): as long as the ring of a beat runs ({@link Ripple#active}). */
    static final int MEMORY_TICKS = (int) Math.ceil(Math.max(HollowParams.defaults().ring().duration(),
            HollowPaths.DURATION) * SharedConstants.TICKS_PER_SECOND) + 1;
    /** At most this many beats are remembered (the oldest go first). */
    static final int MAX_BEATS = 128;
    /**
     * Game time one client tick lets pass for the pulse at most, so that a jump of the clock (the server caught up
     * after a stall) beats once instead of in a burst.
     */
    static final int MAX_STEP_TICKS = 20;

    private static final PulseClock clock = new PulseClock();

    /** A beat: when, and the heart it came from (several hearts beat in turn). */
    public record Beat(long time, BlockPos node) {
    }

    /** The remembered beats, oldest first. */
    private static final Deque<Beat> beats = new ArrayDeque<>();
    private static ClientLevel owner;
    /** Whether the pulse runs: the client knows a node. */
    private static boolean running;
    /** Event of the hollow whose node beats. */
    private static int event;
    /** Game time the pulse was last advanced to. */
    private static long lastTime;
    /** Beats so far, counted on: tells the sounds that a beat came. */
    private static int count;

    private HollowPulse() {
    }

    /** Advances the pulse to the level's game time, and forgets the beats whose rings have run out. */
    public static void onClientTick(TickEvent.ClientTickEvent tick) {
        if (tick.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level != owner) {
            owner = level;
            running = false;
            beats.clear();
        }
        if (level == null) {
            return;
        }
        long now = level.getGameTime();
        while (!beats.isEmpty() && (now - beats.peekFirst().time() > MEMORY_TICKS || beats.peekFirst().time() > now)) {
            beats.removeFirst();
        }
        TremorHollowStatePayload state = ClientHollow.state();
        if (state == null || state.nodes().isEmpty() || state.beatTicks() <= 0) {
            running = false;
            return;
        }
        if (!running || state.event() != event) {
            if (state.event() != event) {
                beats.clear();
            }
            running = true;
            event = state.event();
            lastTime = now;
            clock.start(state.beatTicks() / state.nodes().size());
            if (beats.isEmpty()) {
                seed(now, state);
            }
            return;
        }
        long elapsed = Math.min(now - lastTime, MAX_STEP_TICKS);
        lastTime = now;
        // Each living heart beats once a period, in turn: as many beats to a period as hearts are left.
        if (clock.advance(elapsed, state.beatTicks() / (double) state.nodes().size()) > 0) {
            beats.addLast(new Beat(now, state.nodes().get(PulseClock.turn(count, state.nodes().size()))));
            count++;
            while (beats.size() > MAX_BEATS) {
                beats.removeFirst();
            }
        }
    }

    /**
     * The hearts have beaten all along: the beats before the player came, back as far as a ring runs, so that the
     * waves are already spread along every way on arrival (the first one born now would take 10 s and more to come
     * from a heart 50 blocks of way off). In turn, as they will go on beating.
     */
    private static void seed(long now, TremorHollowStatePayload state) {
        int living = state.nodes().size();
        double interval = state.beatTicks() / (double) living;
        int back = (int) Math.min(MAX_BEATS, Math.floor(MEMORY_TICKS / interval));
        for (int j = back; j >= 1; j--) {
            long time = now - Math.round(j * interval);
            beats.addLast(new Beat(time, state.nodes().get(PulseClock.turn(count - j, living))));
        }
    }

    /** Game times of the beats whose rings may still run, oldest first. */
    public static List<Long> beats() {
        return beats.stream().map(Beat::time).toList();
    }

    /** The beats whose rings may still run, each with the heart it came from, oldest first. */
    public static List<Beat> pulses() {
        return List.copyOf(beats);
    }

    /** The heart the last beat came from, or null if none has beaten. */
    public static BlockPos lastNode() {
        return beats.isEmpty() ? null : beats.peekLast().node();
    }

    /** Beats so far: changes with every beat. */
    public static int count() {
        return count;
    }
}
