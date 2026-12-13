package tremor.client.hollow.parts;

import java.util.Locale;

import net.minecraft.client.Camera;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.ViewportEvent;

/**
 * Test only ({@code probe hollowcam-ahead,up,aside}): a film's camera standing still where another player in the same
 * hollow might stand, so far on along where the player faces now and aside (blocks, short of a wall), at a standing
 * player's eyes over the floor there and so far up, looking at the player from there for the rest of the take (their
 * body drawn as others see it);
 * {@code hollowcam-off}: the player's own view again. The vine's grab's films have the same for its nests
 * ({@code NestHold}'s cam-at). Main thread.
 */
public final class HollowWatch {
    private static Vec3 at;
    private static java.lang.reflect.Method setPosition;
    private static boolean reflected;

    private HollowWatch() {
    }

    public static String dev(String what) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null) {
            return "probe: no player";
        }
        if (what.equals("off")) {
            at = null;
            mc.options.setCameraType(CameraType.FIRST_PERSON);
            return "probe: the player's own view";
        }
        String[] by = what.split(",");
        double ahead = Double.parseDouble(by[0]), up = by.length > 1 ? Double.parseDouble(by[1]) : 0;
        double aside = by.length > 2 ? Double.parseDouble(by[2]) : 0, yaw = Math.toRadians(p.getYRot());
        double fx = -Math.sin(yaw), fz = Math.cos(yaw);
        Vec3 from = p.position().add(0, 0.5, 0), to = from.add(fx * ahead - fz * aside, 0, fz * ahead + fx * aside);
        var hit = mc.level.clip(new net.minecraft.world.level.ClipContext(from, to,
                net.minecraft.world.level.ClipContext.Block.COLLIDER, net.minecraft.world.level.ClipContext.Fluid.NONE, p));
        if (hit.getType() != net.minecraft.world.phys.HitResult.Type.MISS) { // short of the wall
            to = hit.getLocation().subtract(to.subtract(from).normalize().scale(0.35));
        }
        // On the floor there (the way may go up or down past the tentacles), at a standing player's eyes.
        net.minecraft.core.BlockPos.MutableBlockPos cell = new net.minecraft.core.BlockPos.MutableBlockPos();
        double y = to.y;
        for (int k = 0; k < 16; k++) {
            boolean open = mc.level.getBlockState(cell.set(to.x, y, to.z)).getCollisionShape(mc.level, cell).isEmpty();
            boolean under = mc.level.getBlockState(cell.set(to.x, y - 1, to.z)).getCollisionShape(mc.level, cell).isEmpty();
            if (open && !under) {
                break;
            }
            y += open ? -1 : 1; // down to the floor, or up out of the rock
        }
        at = new Vec3(to.x, Math.floor(y) + p.getEyeHeight() + up, to.z);
        mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
        return String.format(Locale.ROOT, "probe: the film watched from %.1f %.1f %.1f", at.x, at.y, at.z);
    }

    /** The still camera looks at the player's chest. */
    public static void onCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        Minecraft mc = Minecraft.getInstance();
        if (at == null || mc.player == null || event.getCamera().getEntity() != mc.player) {
            return;
        }
        Vec3 look = mc.player.getPosition((float) event.getPartialTick()).add(0, 1.1, 0).subtract(at);
        event.setYaw((float) Math.toDegrees(Math.atan2(-look.x, look.z)));
        event.setPitch((float) Math.toDegrees(-Math.atan2(look.y, Math.hypot(look.x, look.z))));
        event.setRoll(0);
    }

    /**
     * The detached view put where the camera stands, backed off from it by nothing: last of the angles' listeners but
     * {@code DetachedCamera}'s (registered after it), whose distance asked for (the autotest's) it takes back.
     */
    public static void onCameraDistance(ViewportEvent.ComputeCameraAngles event) {
        if (at != null && place(event.getCamera(), at)) {
            tremor.client.DetachedCamera.distance(-1);
        }
    }

    /** The camera put at {@code where} (the game's own setting of it); false: it cannot be moved. */
    private static boolean place(Camera camera, Vec3 where) {
        if (!reflected) {
            reflected = true;
            try {
                try {
                    setPosition = Camera.class.getDeclaredMethod("setPosition", Vec3.class);
                } catch (NoSuchMethodException e) {
                    setPosition = Camera.class.getDeclaredMethod("m_90581_", Vec3.class); // a release's SRG name
                }
                setPosition.setAccessible(true);
            } catch (ReflectiveOperationException | RuntimeException e) {
                setPosition = null;
            }
        }
        if (setPosition == null) {
            return false;
        }
        try {
            setPosition.invoke(camera, where);
            return true;
        } catch (ReflectiveOperationException | RuntimeException e) {
            setPosition = null;
            return false;
        }
    }
}
