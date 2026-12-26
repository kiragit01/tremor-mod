package tremor.client.lair;

import java.util.HashMap;
import java.util.Map;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.client.event.MovementInputUpdateEvent;
import org.joml.Matrix4f;
import tremor.core.lair.LairRules;
import tremor.core.lair.LairStain;
import tremor.core.lair.MainNest;
import tremor.lair.MiniTremor;
import tremor.lair.SleeperEntity;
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
        game.addListener(LairPaint::onRenderLevelStage);
        // 1.20.1 has no event for a section of blocks built again (NeoForge's AddSectionGeometryEvent): a stain's ground
        // is looked at again when a block the client sees changes (a client-only mixin, LairPaint.onBlockChanged), and
        // when a chunk comes or goes.
        game.addListener(net.minecraftforge.eventbus.api.EventPriority.NORMAL, false,
                net.minecraftforge.event.level.ChunkEvent.Load.class, LairPaint::onChunk);
        game.addListener(net.minecraftforge.eventbus.api.EventPriority.NORMAL, false,
                net.minecraftforge.event.level.ChunkEvent.Unload.class, LairPaint::onChunk);
        game.addListener(OilSplashes::onRenderLevelStage); // the oil splashes drawn out toward a living lair
        game.addListener(OilSplashes::onLoggingOut);
        game.addListener(WorldLairClient::onClientTick);
        game.addListener(LairBlots::onRenderLevelStage); // the oil on the rock, under the web
        game.addListener(ShaftBlots::onRenderLevelStage); // the same oil on the shaft out of the Depth's cave
        game.addListener(LairVeins::onRenderLevelStage);
        game.addListener(VineCarpets::onRenderLevelStage); // the vine carpets' strands at rest, from the video card
        game.addListener(VineCarpets::onLevelUnload);
        game.addListener(MendVines::onRenderLevelStage); // a block mended, over the web
        game.addListener(LairBar::onBossBar);
        game.addListener(LairKnots::onRenderLevelStage);
        game.addListener(LairNests::onRenderLevelStage); // the caves' main nests
        game.addListener(LairNests::onPlayerTickPost); // their clumps keep the player off
        game.addListener(LairNests::onRightClickBlock); // shears cutting a strand are not followed by the other hand
        game.addListener(FleshHold::onRightClickBlock); // no block into the flesh drawn here (the server refuses it)
        // A main nest's strand takes a player as a film: their body drawn in it, moved along it, its camera, the strikes.
        java.util.Objects.requireNonNull(NestHold.HELD); // 1.20.1: its arm pose made now, before any model is drawn
        // Last of all: a mod cancelling the drawing of a player after it had moved the body would leave the pose pushed
        // with no Post to pop it (the game stops on a pose stack not empty).
        game.addListener(net.minecraftforge.eventbus.api.EventPriority.HIGHEST, NestHold::onRenderPlayerFirst); // Punchy Moves
        game.addListener(net.minecraftforge.eventbus.api.EventPriority.LOWEST, NestHold::onRenderPlayerPre);
        game.addListener(NestHold::onRenderPlayerPost);
        game.addListener(NestHold::onMovementInput);
        game.addListener(NestHold::onClientTick);
        game.addListener(net.minecraftforge.eventbus.api.EventPriority.HIGH, NestHold::onCameraAngles); // others' shakes on top
        // After the autotest's distance, before DetachedCamera's (TremorClient registers it after this).
        game.addListener(net.minecraftforge.eventbus.api.EventPriority.LOWEST, NestHold::onCameraDistance);
        game.addListener(NestHold::onRenderLevelStage);
        game.addListener(NestReach::onInteraction); // a hand down a nest's mouth for its heart: before the strokes
        game.addListener(NestHold::onInteraction);
        game.addListener(NestHold::onRenderHand);
        game.addListener(NestReach::onClientTick);
        game.addListener(net.minecraftforge.eventbus.api.EventPriority.LOWEST, NestReach::onComputeFov);
        game.addListener(net.minecraftforge.eventbus.api.EventPriority.LOWEST, NestReach::onCameraAngles); // leaning in, after the film's eyes
        game.addListener(NestReach::onRenderLevelStage);
        game.addListener(NestReach::onRenderHand);
        game.addListener(net.minecraftforge.eventbus.api.EventPriority.HIGHEST, NestBent::onRenderPlayer); // the same seen from outside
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
    private static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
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

    /**
     * How far a lair's heart, a tulip's breath, a knot's, and a small one's or a strand's crawl carry (blocks). The heart is
     * heard all over its lair, the rest from this near.
     */
    private static final float HEART = 14, TULIP = 5, KNOT = 3.5F, CRAWL = 5;
    private static final double HEARD = 48;
    /** Whose noise is nobody's to be seen through the rock ({@link Noise}). */
    public static final int NOBODY = Integer.MIN_VALUE;

    /**
     * What of the lair {@code ear} is in makes a noise on this tick, for one who hears the world as the creature does
     * ({@code tremor.client.echo.EchoView}): its heart's beat, its nests' breath, their strands and its small ones crawling.
     */
    public static void noises(ClientLevel level, Vec3 ear, Noise out) {
        long now = level.getGameTime();
        for (WorldLairClient.Known known : WorldLairClient.KNOWN.values()) {
            if (known.level != level || !known.near(ear.x, ear.y, ear.z, 0)) {
                continue;
            }
            int[] h = known.shape().heartAt;
            if (known.stage >= 0 && known.sinceBeat(now - 1) < 1) { // a tick late: this one's beat may not have been told yet
                out.heard(new Vec3(known.x + h[0] + 0.5, known.y + h[1] + 0.5, known.z + h[2] + 0.5), HEART, -1);
            }
            LairNests.Nest[] nests = LairNests.nests(known);
            for (int i = 0; i < nests.length; i++) {
                LairNests.Nest nest = nests[i];
                if (nest == null) {
                    continue;
                }
                if (nest.which == 0 && nest.died == Long.MIN_VALUE && nest.breath(now) < 0.5 != nest.breath(now - 1) < 0.5) {
                    noise(ear, new Vec3(known.x + nest.at[0] + 0.5, known.y + nest.at[1] + 0.8, known.z + nest.at[2] + 0.5), TULIP, -2 - i, out);
                }
                if (nest.way != null && (nest.phase == MainNest.OUT || nest.phase == MainNest.BACK) && (now + 3 * i) % 9 == 0) {
                    double[] tip = nest.way.point(LairNests.tipNow(nest, now));
                    noise(ear, new Vec3(known.x + tip[0], known.y + tip[1], known.z + tip[2]), CRAWL, NOBODY, out);
                }
            }
        }
        for (Entity entity : level.entitiesForRendering()) {
            if (entity instanceof SleeperEntity knot && knot.mass() > 0 && LairKnots.breathesIn(knot, now)) {
                noise(ear, knot.position(), KNOT, knot.getId(), out);
            } else if (entity instanceof MiniTremor mini && (now + mini.getId()) % 9 == 0
                    && mini.distanceToSqr(mini.xOld, mini.yOld, mini.zOld) > 1e-3) {
                noise(ear, mini.position(), CRAWL, mini.getId(), out);
            }
        }
    }

    /** A noise: where, how far it carries (blocks), whose (an entity's id; -1: the lair's heart's; below: a main nest's, {@link #heard}; {@link #NOBODY}). */
    public interface Noise {
        void heard(Vec3 at, float reach, int who);
    }

    /** What of the lair {@code ear} is in made the noise of {@code who} ({@link #noises}), drawn once more, to be seen through the rock. */
    public static void heard(int who, Vec3 ear, double now, Vec3 cam) {
        MultiBufferSource.BufferSource buffers = tremor.client.render.DeformationRenderer.buffers(); // both kinds at once
        for (WorldLairClient.Known known : WorldLairClient.KNOWN.values()) {
            LairNests.Nest[] nests = LairNests.cached(known);
            if (known.level != Minecraft.getInstance().level || !known.near(ear.x, ear.y, ear.z, 0) || nests == null) {
                continue;
            }
            LairNests.Nest nest = who < -1 && -2 - who < nests.length ? nests[-2 - who] : null;
            if (who == -1) {
                int[] h = known.shape().heartAt;
                float x = (float) (known.x + h[0] + 0.5 - cam.x), y = (float) (known.y + h[1] + 0.5 - cam.y), z = (float) (known.z + h[2] + 0.5 - cam.z);
                float loud = Math.max(1, (float) Math.sqrt(x * x + y * y + z * z) / 32); // from afar no smaller than from this near
                LairVeins.heart(buffers.getBuffer(RenderType.solid()), new Matrix4f().translate(x, y, z).scale(loud).translate(-x, -y, -z),
                        known.level, known, now, cam);
            } else if (nest != null && nest.tulip != null) {
                NestTulip.draw(buffers.getBuffer(RenderType.solid()), buffers.getBuffer(RenderType.cutout()), new PoseStack(), Minecraft.getInstance(),
                        nest, known.x + nest.at[0] + 0.5, known.y + nest.at[1], known.z + nest.at[2] + 0.5, now, LightTexture.FULL_BRIGHT, cam);
            }
        }
        buffers.endBatch();
    }

    private static void noise(Vec3 ear, Vec3 at, float reach, int who, Noise out) {
        if (ear.closerThan(at, HEARD)) {
            out.heard(at, reach, who);
        }
    }

    /** While sinking, nothing lifts the player: no jumping or swimming up. */
    private static void onMovementInput(MovementInputUpdateEvent event) {
        if (sinking && event.getEntity() instanceof LocalPlayer) {
            event.getInput().jumping = false;
        }
    }

    private static void onPlayerTickPre(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.START) {
            return;
        }
        if (!sinking || !(event.player instanceof LocalPlayer player)) {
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
