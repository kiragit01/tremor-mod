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

    /** {@link #DEFAULTS} for the reach of the fog, kept while the configured fog stays. */
    private static HollowParams params = DEFAULTS;
    private static double paramsReach = Double.NaN;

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
        ring = ring.withAmplitude(ring.amplitude() * release);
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
        }
        lastField = new HollowField(params, position, anchor,
                HollowShape.breathAmplitude(params, closeness) * release, gameTime / TICKS_PER_SECOND, rings,
                HollowPaths.ready() ? HollowPaths::at : null);
        return lastField;
    }

    /** The ground handed to the renderer last, or null: the beat's light on the floor moves with it. */
    static HollowField lastFrame() {
        return lastField;
    }

    /** The ground's params for the reach of the configured fog ({@link HollowFog#reach}). */
    private static HollowParams params() {
        double reach = HollowFog.reach();
        if (reach != paramsReach) {
            paramsReach = reach;
            params = DEFAULTS.withReach(reach);
        }
        return params;
    }

    /** Forgets everything, e.g. when the level changes. */
    public static void reset() {
        last = null;
        lastBeats = List.of();
        anchor = null;
        releaseStart = Double.NaN;
        lastField = null;
    }
}
