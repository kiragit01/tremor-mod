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
    /**
     * Iris's record of the entity being drawn, which it writes into every vertex as it is made (the pack's
     * {@code entityId}): read, and set; null without Iris (or Oculus, which has it under the same name).
     */
    private static final MethodHandle ENTITY = state("getCurrentRenderedEntity", MethodType.methodType(int.class)),
            SET_ENTITY = state("setCurrentEntity", MethodType.methodType(void.class, int.class));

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

    /**
     * Runs {@code draw} with the pack told no entity is being drawn, as for the world's blocks. A pack cuts the
     * shadows of entities short (Complementary at an eighth of its shadow distance, some 30 blocks off: the Depth's
     * creature's stand-in, drawn with the player, cast a shadow only that far round them, the owner, 2026-12-19:
     * «чет как-то оно не по размеру твари и верхняя часть просвечивается»).
     */
    public static void asWorld(Runnable draw) {
        int was = 0;
        boolean told = false;
        if (ENTITY != null && SET_ENTITY != null) {
            try {
                was = (int) ENTITY.invoke();
                SET_ENTITY.invoke(0);
                told = true;
            } catch (Throwable ignored) {
                // drawn as the entity it is drawn with
            }
        }
        try {
            draw.run();
        } finally {
            if (told) {
                try {
                    SET_ENTITY.invoke(was);
                } catch (Throwable ignored) {
                    // nothing more to put back
                }
            }
        }
    }

    /** Whether {@link #asWorld} can tell the pack so (Iris or Oculus found as expected). */
    public static boolean canTellWorld() {
        return ENTITY != null && SET_ENTITY != null;
    }

    private static MethodHandle state(String name, MethodType type) {
        try {
            Class<?> state = Class.forName("net.irisshaders.iris.uniforms.CapturedRenderingState");
            return MethodHandles.publicLookup().findVirtual(state, name, type).bindTo(state.getField("INSTANCE").get(null));
        } catch (Throwable t) {
            return null;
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
