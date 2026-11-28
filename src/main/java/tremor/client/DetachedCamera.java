package tremor.client;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

import net.minecraft.client.Camera;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.client.event.ViewportEvent;
import tremor.Tremor;

/**
 * The detached view's distance from the eyes, which 1.21.1 lets its event set (the film's camera, the autotest's
 * {@code view} step). Forge 1.20.1 has no such event, and sets the camera up before the angles' event: backed off four
 * blocks along the player's own look. So a distance asked for in this frame's angles' event is kept here, and once
 * every listener has turned the view (this one comes last) the camera is set again as 1.21.1 sets it: at the eyes,
 * turned by the angles, backed off along its look as far as that, no farther than blocks let it. The camera's members
 * are reached by their Mojang names in development, their SRG names in a release. Render thread only.
 */
public final class DetachedCamera {
    /** The distance asked for in this frame's angles' event, or -1. */
    private static double distance = -1;
    private static Method setPosition, setRotation, move, maxZoom;
    private static Field eyeHeight, eyeHeightOld;
    private static boolean resolved;

    private DetachedCamera() {
    }

    /** Asks for the detached view this far from the eyes in this frame (from an angles' event listener). */
    public static void distance(double blocks) {
        distance = blocks;
    }

    /** Game bus, lowest priority: the camera set again by the distance asked for, if any. */
    public static void onCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        double d = distance;
        distance = -1;
        Camera camera = event.getCamera();
        Entity entity = camera.getEntity();
        if (d < 0 || !camera.isDetached() || entity == null || !resolve()) {
            return;
        }
        float k = (float) event.getPartialTick();
        try {
            float eye = Mth.lerp(k, eyeHeightOld.getFloat(camera), eyeHeight.getFloat(camera));
            setPosition.invoke(camera, Mth.lerp(k, entity.xo, entity.getX()),
                    Mth.lerp(k, entity.yo, entity.getY()) + eye, Mth.lerp(k, entity.zo, entity.getZ()));
            setRotation.invoke(camera, event.getYaw(), event.getPitch());
            move.invoke(camera, -(double) maxZoom.invoke(camera, d), 0.0, 0.0);
        } catch (ReflectiveOperationException | RuntimeException e) {
            setPosition = null;
            Tremor.LOGGER.warn("Cannot set the detached camera's distance ({}); it stays at the game's own",
                    e.toString());
        }
    }

    private static boolean resolve() {
        if (!resolved) {
            resolved = true;
            try {
                setPosition = method("setPosition", "m_90584_", double.class, double.class, double.class);
                setRotation = method("setRotation", "m_90572_", float.class, float.class);
                move = method("move", "m_90568_", double.class, double.class, double.class);
                maxZoom = method("getMaxZoom", "m_90566_", double.class);
                eyeHeight = field("eyeHeight", "f_90562_");
                eyeHeightOld = field("eyeHeightOld", "f_90563_");
            } catch (ReflectiveOperationException | RuntimeException e) {
                setPosition = null;
                Tremor.LOGGER.warn("Cannot reach the camera ({}); the detached view stays at the game's own distance",
                        e.toString());
            }
        }
        return setPosition != null;
    }

    private static Method method(String name, String srg, Class<?>... types) throws NoSuchMethodException {
        Method m;
        try {
            m = Camera.class.getDeclaredMethod(name, types);
        } catch (NoSuchMethodException e) {
            m = Camera.class.getDeclaredMethod(srg, types);
        }
        m.setAccessible(true);
        return m;
    }

    private static Field field(String name, String srg) throws NoSuchFieldException {
        Field f;
        try {
            f = Camera.class.getDeclaredField(name);
        } catch (NoSuchFieldException e) {
            f = Camera.class.getDeclaredField(srg);
        }
        f.setAccessible(true);
        return f;
    }
}
