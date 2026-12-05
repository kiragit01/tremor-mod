package tremor.client.depth;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import tremor.client.hint.SpotHints;
import tremor.core.depth.DepthRoute;
import tremor.core.depth.DepthShelter;
import tremor.core.depth.DepthTunnels;
import tremor.depth.Depth;

/**
 * The Depth's places hinted in a player's first trial ({@link SpotHints}; the owner, 2026-12-05: «если чел например
 * тупит на глубине, не понимает куда плыть, то первый воздушный карман будет тоже так подсвечен при первом
 * прохождение, или бочку чтоб фонарик взять»; «для моментов где надо просто открыть или подплыть в той же глубине может
 * сделать иконку восклицательного знака»), with the mark of a place to go. The first shelter's air pocket, once the
 * route is laid and the player is lost: {@value #LOST} ticks without coming {@value #NEARER} blocks nearer to it; it
 * goes once their head is in its air ({@code Depth.inShelter}'s 2 blocks). The barrel in the lamp room, once they have
 * been {@value #ROOM} ticks in the room without the lamp; it goes once they have it. Each is learnt then, for good.
 */
public final class DepthHints {
    /** Lost: this long (ticks) without coming this much nearer the first pocket (blocks; a swim there does 4 a second). */
    static final int LOST = 8 * 20;
    static final double NEARER = 4;
    /** In the lamp room this long (ticks) without the lamp. */
    static final int ROOM = 3 * 20;
    private static final Object POCKET = new Object(), BARREL = new Object();
    private static double nearest = Double.NaN;
    private static long nearerAt, roomSince = -1;

    private DepthHints() {
    }

    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null || !SpotHints.on() || !DepthClient.here() || !DepthClient.state().active()) {
            nearest = Double.NaN;
            roomSince = -1;
            return;
        }
        long now = mc.level.getGameTime();
        Vec3 eye = player.getEyePosition();
        DepthRoute route = DepthClient.route();
        long[] eaten = DepthClient.hunt().eaten();
        if (route != null && DepthClient.state().tunnels() < 0 && DepthClient.hunt().laid() && route.count() > 1
                && (eaten.length < 2 || eaten[1] < 0) && !SpotHints.learnt(SpotHints.Thing.POCKET)) {
            double x = Math.floor(route.x(1)) + DepthShelter.POCKET_X, y = Math.floor(route.y(1)) + DepthShelter.POCKET_Y,
                    z = Math.floor(route.z(1)) + DepthShelter.POCKET_Z, d = eye.distanceTo(new Vec3(x, y, z));
            if (Double.isNaN(nearest) || d < nearest - NEARER) {
                nearest = d;
                nearerAt = now;
            }
            SpotHints.Spot s = SpotHints.spot(SpotHints.Thing.POCKET, POCKET, 0);
            s.point(x, y, z);
            s.icon = SpotHints.Icon.GO;
            s.done = d < 2 ? 1 : 0;
            s.due = now - nearerAt >= LOST;
            if (d < 2) {
                SpotHints.learn(SpotHints.Thing.POCKET);
            }
        } else {
            nearest = Double.NaN;
        }
        DepthTunnels t = DepthClient.state().tunnels() >= 0 ? DepthClient.tunnels() : null;
        if (t == null || SpotHints.learnt(SpotHints.Thing.BARREL)) {
            roomSince = -1;
            return;
        }
        boolean has = Depth.hasLamp(player);
        double[] c = DepthClient.cellOf(player.getX(), player.getY() + 0.1, player.getZ());
        boolean in = t.inRoom((int) Math.floor(c[0]), (int) Math.floor(c[1]), (int) Math.floor(c[2]));
        roomSince = in && !has ? roomSince < 0 ? now : roomSince : -1;
        if (in || has) {
            int[] b = t.barrel();
            double[] top = DepthClient.tunnelPoint(b[0] + 0.5, b[1] + 1.05, b[2] + 0.5);
            SpotHints.Spot s = SpotHints.spot(SpotHints.Thing.BARREL, BARREL, 0);
            s.point(top[0], top[1], top[2]);
            s.icon = SpotHints.Icon.GO;
            s.done = has ? 1 : 0;
            s.due = roomSince >= 0 && now - roomSince >= ROOM;
            if (has) {
                SpotHints.learn(SpotHints.Thing.BARREL);
            }
        }
    }
}
