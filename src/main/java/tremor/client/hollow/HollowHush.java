package tremor.client.hollow;

import tremor.network.TremorHollowDarkPayload;

/**
 * The dark answering noise, on the client ({@code tremor.hollow.level.Hush} on the server): the hollow's fog closes in
 * while the player is loud, eased in within a fraction of a second and out again as the server opens it, never by a
 * jump, never nearer than {@value #FLOOR} blocks nor to less than {@value #SHARE} of the fog's own distance. Under a
 * shader pack it is left off (the owner's theory: the pack's own fog should stand in). Render thread.
 */
public final class HollowHush {
    /** At its closest the fog ends at this share of where it ends otherwise... */
    static final double SHARE = 0.7;
    /** ...but never nearer than this (blocks). */
    static final double FLOOR = 3.5;
    /** How fast what is drawn follows the server's level, closing and opening (time constants, seconds). */
    private static final double IN_SECONDS = 0.12, OUT_SECONDS = 0.45;

    private static float target;
    private static double shown;
    private static long nanos;

    private HollowHush() {
    }

    public static void accept(TremorHollowDarkPayload payload) {
        target = payload.level();
    }

    /** Where the fog that would end at {@code far} ends now. */
    static double tighten(double far) {
        if (ClientHollow.state() == null) {
            target = 0; // out of the hollow: the next one starts wide
        }
        long now = System.nanoTime();
        double seconds = nanos == 0 ? 1 : Math.min(1, (now - nanos) / 1e9);
        nanos = now;
        double goal = tremor.client.render.ShaderPack.active() ? 0 : target;
        shown += (goal - shown) * (1 - Math.exp(-seconds / (goal > shown ? IN_SECONDS : OUT_SECONDS)));
        double closest = Math.min(far, Math.max(FLOOR, far * SHARE));
        return far + (closest - far) * shown;
    }
}
