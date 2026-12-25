package tremor.client.lair;

import java.util.HashMap;
import java.util.Map;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import tremor.core.lair.LairRules;
import tremor.core.lair.LairStain;
import tremor.network.TremorLairPayload;

/**
 * The pools and lairs this client has been told of ({@link TremorLairPayload}), drawn by {@link LairPaint}, and the
 * sinking into a lair's oil: while the server says so the player's own client pulls them down, eased in, and nothing
 * lifts them (the player's motion is the client's: pushed from the server it jerks, and the server never moves a view
 * or a body). Main thread only.
 */
public final class LairClient {
    /**
     * Pulled down toward this speed (blocks a tick), eased in over PULL_EASE ticks; sideways motion loses this share
     * of itself every tick.
     */
    private static final double PULL = 0.065, HOLD = 0.85;
    private static final int PULL_EASE = 12, PULL_MOST = 200;

    /** A pool or a lair as this client knows it, with what its painter keeps of it. */
    static final class Seen {
        TremorLairPayload p;
        final ClientLevel level;
        final LairStain stain;
        /** Let go far off ({@link #FORGET}), worked out again on the way back as on first sight. */
        LairPaint.Kept kept = new LairPaint.Kept();

        Seen(TremorLairPayload p, ClientLevel level) {
            this.p = p;
            this.level = level;
            this.stain = new LairStain(p.x(), p.z(), p.seed());
        }

        /** How far its stain reaches at game time {@code now} (blocks), before its breath. */
        double radius(double now) {
            return LairRules.radiusAt(p.r0(), p.t0(), p.r1(), p.t1(), now);
        }
    }

    static final Map<Integer, Seen> LAIRS = new HashMap<>();
    /**
     * A stain's painter lets go of what it worked out of it (the ground followed, every face's needs: some megabytes a
     * grown lair) once the player is this much farther off than it is drawn from ({@link LairPaint#FAR} past its radius).
     * Kept till the player left the level, a session among the world's many lairs (up to 100 now) held all it had met.
     */
    private static final double FORGET = 64;
    private static boolean sinking;
    private static int sinkTicks;
    /** The level the sinking began in: it is over once the player is anywhere else. */
    private static ClientLevel sinkLevel;

    private LairClient() {
    }

    public static void register(IEventBus game) {
        game.addListener(LairClient::onLoggingOut);
        game.addListener(LairClient::onClientTick);
        game.addListener(LairClient::onPlayerTickPre);
        game.addListener(LairClient::onMovementInput);
        tremor.client.render.RenderStats.stage(game, "lair stain", LairPaint::onRenderLevelStage);
        game.addListener(LairPaint::onSectionBuilt); // what changes a stain's ground: it is looked at again
        game.addListener(net.neoforged.neoforge.event.level.ChunkEvent.Load.class, LairPaint::onChunk);
        game.addListener(net.neoforged.neoforge.event.level.ChunkEvent.Unload.class, LairPaint::onChunk);
        game.addListener(OilSplashes::onRenderLevelStage); // the oil splashes drawn out toward a living lair
        game.addListener(OilSplashes::onLoggingOut);
        game.addListener(WorldLairClient::onClientTick);
        tremor.client.render.RenderStats.stage(game, "lair oil", LairBlots::onRenderLevelStage); // the oil on the rock, under the web
        tremor.client.render.RenderStats.stage(game, "shaft oil", ShaftBlots::onRenderLevelStage); // the same oil on the shaft out of the Depth's cave
        tremor.client.render.RenderStats.stage(game, "lair web", LairVeins::onRenderLevelStage);
        tremor.client.render.RenderStats.stage(game, "vine carpets", VineCarpets::onRenderLevelStage); // the vine carpets' strands at rest, from the video card
        game.addListener(VineCarpets::onLevelUnload);
        tremor.client.render.RenderStats.stage(game, "mend vines", MendVines::onRenderLevelStage); // a block mended, over the web
        game.addListener(LairBar::onBossBar);
        tremor.client.render.RenderStats.stage(game, "lair knots", LairKnots::onRenderLevelStage);
        game.addListener(LairNests::onRenderLevelStage); // the caves' main nests
        game.addListener(LairNests::onPlayerTickPost); // their clumps keep the player off
        game.addListener(LairNests::onRightClickBlock); // shears cutting a strand are not followed by the other hand
        game.addListener(FleshHold::onRightClickBlock); // no block into the flesh drawn here (the server refuses it)
        // A main nest's strand takes a player as a film: their body drawn in it, moved along it, its camera, the strikes.
        // Last of all: a mod cancelling the drawing of a player after it had moved the body would leave the pose pushed
        // with no Post to pop it (the game stops on a pose stack not empty).
        game.addListener(net.neoforged.bus.api.EventPriority.HIGHEST, NestHold::onRenderPlayerFirst); // Punchy Moves
        game.addListener(net.neoforged.bus.api.EventPriority.LOWEST, NestHold::onRenderPlayerPre);
        game.addListener(NestHold::onRenderPlayerPost);
        game.addListener(NestHold::onMovementInput);
        game.addListener(NestHold::onClientTick);
        game.addListener(net.neoforged.bus.api.EventPriority.HIGH, NestHold::onCameraAngles); // others' shakes on top
        game.addListener(net.neoforged.bus.api.EventPriority.LOWEST, NestHold::onCameraDistance); // after the autotest's
        game.addListener(net.neoforged.bus.api.EventPriority.LOWEST, NestHold::onComputeFov); // the film's eyes
        game.addListener(NestHold::onRenderLevelStage);
        game.addListener(NestReach::onInteraction); // a hand down a nest's mouth for its heart: before the strokes
        game.addListener(NestHold::onInteraction);
        game.addListener(NestHold::onRenderHand);
        game.addListener(NestReach::onClientTick);
        game.addListener(net.neoforged.bus.api.EventPriority.LOWEST, NestReach::onComputeFov); // leaning in, after the film's eyes
        game.addListener(NestReach::onRenderLevelStage);
        game.addListener(NestReach::onRenderHand);
        game.addListener(net.neoforged.bus.api.EventPriority.HIGHEST, NestBent::onRenderPlayer); // the same seen from outside
        game.addListener(LairHints::onClientTick); // the hints of the strands and the heart's lit point
        game.addListener(AvalancheClient::onClientTick);
        game.addListener(AvalancheClient::onCameraAngles);
        game.addListener(GripTouch::onPlayerTickPost);
        game.addListener(GripTouch::onInteraction);
        game.addListener(GripTouch::onHighlight);
        game.addListener(GripTouch::onClientTick);
    }

    public static void accept(TremorLairPayload p) {
        ClientLevel level = Minecraft.getInstance().level;
        switch (p.kind()) {
            case TremorLairPayload.STATE -> {
                Seen old = LAIRS.get(p.id());
                if (old != null && old.level == level && old.p.seed() == p.seed() && old.p.x() == p.x()
                        && old.p.z() == p.z()) {
                    if (old.p.y() != p.y()) {
                        old.kept.changed = true; // its middle's ground looked for from another height
                    }
                    old.p = p; // the same one: what its painter has worked out of it stays
                } else if (level != null) {
                    LAIRS.put(p.id(), new Seen(p, level));
                }
            }
            case TremorLairPayload.GONE -> {
                LAIRS.remove(p.id());
                WorldLairClient.KNOWN.remove(p.id()); // a lair in the world forgotten: its veins, heart and grip go
            }
            case TremorLairPayload.HEART -> WorldLairClient.accept(p);
            case TremorLairPayload.MEND -> {
                MendVines.accept(p);
                if (level != null) {
                    LairBlots.mending(level, net.minecraft.core.BlockPos.containing(p.x(), p.y(), p.z()));
                }
            }
            case TremorLairPayload.SINK -> {
                sinking = true;
                sinkTicks = 0;
                sinkLevel = level;
            }
            default -> sinking = false;
        }
    }

    private static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        LAIRS.clear();
        WorldLairClient.forget();
        AvalancheClient.forget();
        MendVines.forget();
        NestHold.reset();
        NestReach.reset();
        LairNests.forget();
        VineStir.forget();
        sinking = false;
    }

    /** The lairs of a level left behind are forgotten; those of this one are heard breathing. */
    private static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (LAIRS.isEmpty() || mc.level == null || mc.isPaused()) {
            return;
        }
        LAIRS.values().removeIf(seen -> seen.level != mc.level);
        for (Seen seen : LAIRS.values()) {
            if (mc.player != null && seen.kept.half >= 0 && Math.hypot(mc.player.getX() - seen.p.x(), mc.player.getZ()
                    - seen.p.z()) > LairPaint.FAR + Math.max(seen.p.r0(), seen.p.r1()) + FORGET) {
                seen.kept = new LairPaint.Kept();
            }
            // Heard breathing as its stain is seen to.
            double breath = seen.stain.breath(mc.level.getGameTime() / 20.0) / LairStain.BREATH;
            tremor.client.sound.TrialSoundscape.lair(seen.p, seen.radius(mc.level.getGameTime()), breath);
            // The stain of a lair in the world is of no stage (silent above): the lair itself is heard over all its
            // reach while it lives, its heart in its socket and its stain not drawing back (spent).
            WorldLairClient.Known known = (seen.p.flags() & TremorLairPayload.WORLD) != 0 && seen.p.r1() > 0
                    ? WorldLairClient.KNOWN.get(seen.p.id()) : null;
            if (known != null && known.stage >= 0 && known.level == seen.level) {
                tremor.client.sound.TrialSoundscape.worldLair(known.box(), known.stage, breath);
            }
        }
    }

    /** Whether the lair in the world {@code known} is spent, as its stain says: drawing back (no reach to go to). */
    static boolean spent(WorldLairClient.Known known) {
        for (Seen seen : LAIRS.values()) {
            if ((seen.p.flags() & TremorLairPayload.WORLD) != 0 && seen.level == known.level && seen.p.seed() == known.seed
                    && (int) Math.floor(seen.p.x()) == known.x && (int) Math.floor(seen.p.z()) == known.z) {
                return seen.p.r1() <= 0;
            }
        }
        return false;
    }

    /** While sinking, nothing lifts the player: no jumping or swimming up. */
    private static void onMovementInput(MovementInputUpdateEvent event) {
        if (sinking && event.getEntity() instanceof LocalPlayer) {
            event.getInput().jumping = false;
        }
    }

    private static void onPlayerTickPre(PlayerTickEvent.Pre event) {
        if (!sinking || !(event.getEntity() instanceof LocalPlayer player)) {
            return;
        }
        if (++sinkTicks > PULL_MOST || !player.isAlive() || player.level() != sinkLevel) {
            sinking = false; // moved on into the trial long since, or let go without a word
            return;
        }
        double ease = Math.min(1, sinkTicks / (double) PULL_EASE);
        ease = ease * ease * (3 - 2 * ease);
        Vec3 v = player.getDeltaMovement();
        // The oil holds what it has: sideways they all but stop (at half, one swimming across was out of the deep
        // again before their eyes were under, and never taken).
        player.setDeltaMovement(v.x * (1 - HOLD * ease), Math.min(v.y, v.y + (-PULL - v.y) * ease), v.z * (1 - HOLD * ease));
    }
}
