package tremor.client.render;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/**
 * Whether a shader pack draws the frame (Iris, or Oculus, which keeps Iris's package and API). Under a pack the game's
 * own shaders are replaced by the pack's programs: the fog the mod sets through {@code RenderSystem} and the light map's
 * texture are not read by them, a shader the pack does not know writes nothing, and the chunk layers are drawn a second
 * time from the sun for the shadows. What the mod draws by such means asks here and takes its fallback.
 * <p>
 * Bound by reflection once: the mod is built and runs without Iris.
 */
public final class ShaderPack {
    private static final MethodHandle IN_USE = bind("isShaderPackInUse"), SHADOW_PASS = bind("isRenderingShadowPass");

    private ShaderPack() {
    }

    /** A pack is drawing the world now (false without Iris, with its shaders switched off, and outside a world). */
    public static boolean active() {
        return call(IN_USE);
    }

    /** The pack is drawing the world from the sun now, for its shadows (false without Iris). */
    public static boolean shadowPass() {
        return call(SHADOW_PASS);
    }

    /** Iris's pack switched on or off as its own key does (a probe for tests); says what was done. */
    public static String enable(boolean on) {
        try {
            Class<?> api = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
            Object config = api.getMethod("getConfig").invoke(api.getMethod("getInstance").invoke(null));
            Class.forName("net.irisshaders.iris.api.v0.IrisApiConfig").getMethod("setShadersEnabledAndApply", boolean.class)
                    .invoke(config, on);
            net.minecraft.client.multiplayer.ClientLevel level = net.minecraft.client.Minecraft.getInstance().level;
            return "probe: shaders " + (on ? "on" : "off") + (level == null ? ""
                    : ", an east face's shading now " + level.getShade(net.minecraft.core.Direction.EAST, true));
        } catch (Throwable t) {
            return "probe: shaders not switched (" + t + ")";
        }
    }

    private static boolean call(MethodHandle handle) {
        if (handle == null) {
            return false;
        }
        try {
            return (boolean) handle.invoke();
        } catch (Throwable t) {
            return false;
        }
    }

    /** {@code IrisApi.getInstance().<name>()} with the instance bound, or null without Iris. */
    private static MethodHandle bind(String name) {
        try {
            Class<?> api = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
            Object instance = api.getMethod("getInstance").invoke(null);
            return MethodHandles.publicLookup().findVirtual(api, name, MethodType.methodType(boolean.class))
                    .bindTo(instance);
        } catch (Throwable t) {
            return null;
        }
    }
}
