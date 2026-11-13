package tremor.client.depth;

import java.lang.reflect.Method;

import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ViewportEvent;
import tremor.core.depth.DepthFilm;

/**
 * The film's free camera ({@link DepthFilm#camera}): the view is moved, after the game has set it up, to an offset
 * from the player in their facing's frame, looking at their eyes, eased so that it glides as they turn. The player
 * stays the camera's entity, so they (and a script's autopilot) play on as ever; a script pairs it with
 * {@code view back} so that the player's body is drawn and no hand is.
 */
final class DepthFilmCamera {
    /** How much of the way to where it should be the camera goes each tick. */
    private static final double EASE = 0.25;
    private static final Method SET_POSITION;

    static {
        Method m = null;
        try {
            m = Camera.class.getDeclaredMethod("setPosition", double.class, double.class, double.class);
            m.setAccessible(true);
        } catch (ReflectiveOperationException | RuntimeException e) {
            tremor.Tremor.LOGGER.warn("depth film: no free camera ({})", e.toString());
        }
        SET_POSITION = m;
    }

    /** Where the camera was a tick ago and is now (eased toward where it should be). */
    private static double[] before, now;

    private DepthFilmCamera() {
    }

    static void tick(Minecraft mc) {
        double[] c = DepthFilm.camera;
        LocalPlayer p = mc.player;
        if (c == null || p == null) {
            before = now = null;
            return;
        }
        double yaw = Math.toRadians(p.getYRot()), fx = -Math.sin(yaw), fz = Math.cos(yaw);
        // The player's right: their facing turned a quarter clockwise seen from above.
        double rx = -fz, rz = fx;
        double[] want = {p.getX() + rx * c[0] - fx * c[2], p.getEyeY() + c[1], p.getZ() + rz * c[0] - fz * c[2]};
        if (now == null) {
            before = now = want;
            return;
        }
        before = now;
        now = new double[]{now[0] + (want[0] - now[0]) * EASE, now[1] + (want[1] - now[1]) * EASE,
                now[2] + (want[2] - now[2]) * EASE};
    }

    static void onCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        LocalPlayer p = Minecraft.getInstance().player;
        double[] a = before, b = now;
        if (a == null || b == null || p == null || SET_POSITION == null || DepthFilm.camera == null) {
            return;
        }
        double k = event.getPartialTick();
        double x = a[0] + (b[0] - a[0]) * k, y = a[1] + (b[1] - a[1]) * k, z = a[2] + (b[2] - a[2]) * k;
        Vec3 eye = p.getEyePosition((float) k);
        double dx = eye.x - x, dy = eye.y - y, dz = eye.z - z;
        event.setYaw((float) Math.toDegrees(Math.atan2(-dx, dz)));
        event.setPitch((float) -Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz))));
        event.setRoll(0);
        try {
            SET_POSITION.invoke(event.getCamera(), x, y, z);
        } catch (ReflectiveOperationException e) {
            DepthFilm.camera = null;
        }
    }
}
