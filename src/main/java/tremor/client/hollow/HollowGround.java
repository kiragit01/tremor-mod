package tremor.client.hollow;

import net.minecraft.SharedConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import tremor.core.math.Vec3;
import tremor.core.shape.AwakeningField;
import tremor.core.shape.HollowField;
import tremor.core.shape.HollowParams;
import tremor.core.shape.HollowShape;
import tremor.core.shape.RippleParams;
import tremor.network.TremorHollowStatePayload;

import java.util.ArrayList;
import java.util.List;

/**
 * How the ground of the hollow moves around the local player this frame (SPEC 9, phase 2), from what
 * {@link ClientHollow} knows, for the deformation renderer ({@link HollowField}):
 * <ul>
 *     <li>the walls and the floor within {@link HollowParams#breathRadius} of the player heave out of step
 *     ("пространство ходит ходуном"), higher as the hollow closes ({@link HollowShape#breathAmplitude});</li>
 *     <li>on every beat of the node ({@link HollowPulse}) a ring runs out from it over the surfaces, drawn within
 *     {@link HollowParams#ringRadius} of the player, higher as the hollow closes ({@link HollowShape#nodeRing}) and
 *     where it passes the player ({@link HollowShape#crestShare}); the rings of a node that is gone run out from where
 *     it was. Only the rings that can reach around the player this frame are handed on
 *     ({@link HollowShape#ringNear}): a ring runs for many seconds, most of them far from the player;</li>
 *     <li>once the client no longer hears of the hollow while still in its level (the player is on the way out), all
 *     of it settles over {@link HollowParams#releaseSeconds} instead of snapping flat.</li>
 * </ul>
 * All of it only as far around the player as the black fog lets the player see ({@link HollowFog#reach},
 * {@link HollowParams#withReach}). The region the renderer scans for the ground is centred on the player and follows
 * the player once the player is {@link HollowParams#follow} blocks from its centre. Everything runs on the level's game
 * time. Render thread only.
 */
public final class HollowGround {
    private static final HollowParams DEFAULTS = HollowParams.defaults();
    private static final double TICKS_PER_SECOND = SharedConstants.TICKS_PER_SECOND;

    /** {@link #DEFAULTS} for the reach of the region scanned, kept while it stays. */
    private static HollowParams params = DEFAULTS;
    private static double paramsReach = Double.NaN;
    /**
     * The crest stands this share higher right at the player (the defaults' 0.4 made the walls of a one-wide way
     * close in hard as it passed underfoot)...
     */
    static final double NEAR_CREST = 0.15;
    /** ...and this share higher far down the ways ({@link HollowField#FAR_FULL} on), where the open eyes see it come. */
    static final double FAR_BOOST = 1.0;
    /** With the eyes open the ground's own heave calms by this share, so that a beat's crest stands against it. */
    static final double CALM = 0.85;

    /** The hollow as of the last frame it was known, kept to let its ground settle; null if none. */
    private static TremorHollowStatePayload last;
    private static List<HollowPulse.Beat> lastBeats = List.of();
    /** Centre of the region scanned for the ground; null until the first frame of a hollow. */
    private static Vec3 anchor;
    /** Game time the settling started at; NaN while the hollow is known. */
    private static double releaseStart = Double.NaN;
    private static HollowField lastField;

    private HollowGround() {
    }

    /**
     * The ground of the hollow around the local player at {@code gameTime} (the level's game time plus the partial
     * tick), or null if the player is in no hollow (and its ground has settled).
     */
    public static HollowField frame(double gameTime, float partialTick) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            reset();
            return null;
        }
        TremorHollowStatePayload state = ClientHollow.state();
        HollowParams params = params();
        double release = 1;
        List<HollowPulse.Beat> beats;
        if (state != null) {
            if (last == null || last.event() != state.event()) {
                anchor = null;
            }
            last = state;
            releaseStart = Double.NaN;
            beats = HollowPulse.pulses();
            lastBeats = beats;
        } else {
            if (last == null) {
                lastField = null;
                return null;
            }
            if (Double.isNaN(releaseStart)) {
                releaseStart = gameTime;
            }
            release = HollowShape.release(params, (gameTime - releaseStart) / TICKS_PER_SECOND);
            if (release <= 0) {
                reset();
                return null;
            }
            state = last;
            beats = lastBeats;
        }
        net.minecraft.world.phys.Vec3 p = player.getPosition(partialTick);
        Vec3 position = new Vec3(p.x, p.y, p.z);
        if (anchor == null || anchor.distanceSquared(position) > params.follow() * params.follow()) {
            anchor = position;
        }
        double closeness = ClientHollow.closeness(state);
        List<AwakeningField.Ring> rings = new ArrayList<>(beats.size());
        RippleParams ring = HollowPaths.ring(HollowShape.nodeRing(params, closeness));
        ring = ring.withAmplitude(ring.amplitude() * release * HollowPaths.shown());
        for (HollowPulse.Beat beat : beats) {
            // Each ring from the heart that beat (where it was, if it is broken since), along the open ways when
            // they are walked.
            BlockPos at = beat.node();
            Vec3 node = Vec3.voxelCenter(at.getX(), at.getY(), at.getZ());
            double distance = HollowPaths.ready()
                    ? HollowPaths.at(node, position.x(), position.y() + 0.5, position.z()) : node.distance(position);
            double age = (gameTime - beat.time()) / TICKS_PER_SECOND;
            if (HollowShape.ringNear(ring, age, distance, params.ringRadius())) {
                rings.add(new AwakeningField.Ring(node, age, ring));
            }
            logInSight(beat, ring.speed() * age, distance, state.nodes().size());
        }
        lastField = new HollowField(params, position, anchor,
                HollowShape.breathAmplitude(params, closeness) * release * (1 - CALM * HollowSight.open()), gameTime / TICKS_PER_SECOND, rings,
                HollowPaths.ready() ? HollowPaths::at : null, region().ringRadius() + params.follow(), FAR_BOOST,
                HollowStill.near(Minecraft.getInstance().level, position, Math.max(params.breathRadius(), params.ringRadius())));
        return lastField;
    }

    /** Beats whose wave was logged coming into the player's sight; the hearts living when the logging started. */
    private static final java.util.Set<Long> logged = new java.util.HashSet<>();
    private static int loggedLiving;
    private static double loggedFrom;

    /**
     * Logs when a wave first comes into the player's sight (its front within the fog's distance along the ways), for
     * 20 s after arrival and after a heart is broken: the measure of how soon and how often the sign is at the player.
     */
    private static void logInSight(HollowPulse.Beat beat, double front, double distance, int living) {
        if (!HollowPaths.ready()) {
            return;
        }
        double since = HollowPaths.sinceKnown();
        if (living != loggedLiving || since < loggedFrom) {
            loggedLiving = living;
            loggedFrom = since;
            logged.clear();
        }
        if (since - loggedFrom > 20 || front < distance - HollowFog.far() || front > distance + HollowFog.far() || logged.contains(beat.time())) {
            return;
        }
        logged.add(beat.time());
        tremor.Tremor.LOGGER.info("Hollow wave in sight: {} s after arrival ({} hearts living), from {} along {} "
                        + "blocks of way, shown {}", String.format(java.util.Locale.ROOT, "%.2f", since), living,
                beat.node().toShortString(), String.format(java.util.Locale.ROOT, "%.1f", distance),
                String.format(java.util.Locale.ROOT, "%.2f", HollowPaths.shown()));
    }

    /** The ground handed to the renderer last, or null: the beat's light on the floor moves with it. */
    static HollowField lastFrame() {
        return lastField;
    }

    /**
     * The params of the region scanned: for the reach of the configured fog ({@link HollowFog#reach}), or, once the
     * eyes begin to open ({@link HollowSight}), of the fog wide open, until they have shut again. Two sizes only, so
     * that the region is scanned anew only as the eyes open and when they have shut (the old ground is drawn meanwhile).
     */
    private static HollowParams region() {
        double reach = HollowSight.open() > 0.02 ? FogCurve.reach(HollowFog.widest()) : HollowFog.reach();
        if (reach != paramsReach) {
            paramsReach = reach;
            params = DEFAULTS.withReach(reach);
        }
        return params;
    }

    /** The ground's params this frame: the region's, the rings drawn as far as the fog lets one see now. */
    private static HollowParams params() {
        HollowParams p = region();
        double rings = Math.min(p.ringRadius(), HollowFog.far() + FogCurve.REACH_MARGIN);
        return new HollowParams(p.breathPeriod(), p.breathStart(), p.breathEnd(), p.swellScale(),
                Math.min(p.breathRadius(), DEFAULTS.breathRadius()), Math.min(p.breathFade(), DEFAULTS.breathRadius()),
                p.ring(), p.ringEnd(), rings, Math.min(p.ringFade(), rings), NEAR_CREST, p.crestRadius(), p.follow(),
                p.scanHeight(), p.releaseSeconds());
    }

    /** Forgets everything, e.g. when the level changes. */
    public static void reset() {
        HollowStill.reset();
        last = null;
        lastBeats = List.of();
        anchor = null;
        releaseStart = Double.NaN;
        lastField = null;
    }
}
