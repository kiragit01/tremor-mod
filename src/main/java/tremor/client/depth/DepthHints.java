package tremor.client.depth;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import tremor.client.hint.SpotHints;
import tremor.core.depth.DepthRoute;
import tremor.core.depth.DepthShelter;
import tremor.core.depth.DepthTunnels;
import tremor.depth.Depth;
import tremor.item.TremorItems;
import tremor.network.TremorOilPayload;
import net.minecraftforge.event.TickEvent;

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
    /** The oil this near the eyes (blocks), out of the rock, is coming (else the lamp faltering says so). */
    static final double OIL_NEAR = 8;
    /** In the cave after the tunnels this long (ticks) without going up: the stairs' foot is marked. */
    static final int CAVE = 10 * 20;
    /** By the wall at the open water's end (its hole this near the eyes, blocks) this long (ticks) without going in. */
    static final double WALL_NEAR = 10;
    static final int WALL = 5 * 20;
    private static final Object POCKET = new Object(), BARREL = new Object(), OIL = new Object(), STAIRS = new Object(),
            AIR = new Object(), MEET = new Object(), HOLE = new Object();
    private static double nearest = Double.NaN;
    private static long nearerAt, roomSince = -1, caveSince = -1, wallSince = -1;

    private DepthHints() {
    }

    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null || !SpotHints.on() || !DepthClient.here() || !DepthClient.state().active()) {
            nearest = Double.NaN;
            roomSince = -1;
            return;
        }
        long now = mc.level.getGameTime();
        Vec3 eye = player.getEyePosition();
        lamp(mc, player);
        tunnels(player, now, eye);
        hole(now, eye);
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

    /**
     * The hole in the wall at the open water's end, to one who has never gone through it (the owner, 2026-12-06: «эта
     * дыра в стене вообще не читается для новичков, типа после большой твари игрок подплывая к стене может не понять что
     * происходит»): its mark once they have been by the wall {@value #WALL} ticks without going in; in: learnt.
     */
    private static void hole(long now, Vec3 eye) {
        DepthRoute route = DepthClient.route();
        if (DepthClient.state().tunnels() >= 0 || route == null || SpotHints.learnt(SpotHints.Thing.HOLE)) {
            if (DepthClient.state().tunnels() >= 0 && !SpotHints.learnt(SpotHints.Thing.HOLE)) {
                SpotHints.learn(SpotHints.Thing.HOLE);
            }
            wallSince = -1;
            return;
        }
        int h = route.hole();
        Vec3 mouth = new Vec3(route.x(h), route.y(h), route.z(h));
        wallSince = eye.distanceTo(mouth) < WALL_NEAR ? wallSince < 0 ? now : wallSince : -1;
        if (wallSince >= 0) {
            SpotHints.Spot s = SpotHints.spot(SpotHints.Thing.HOLE, HOLE, 0);
            s.point(mouth.x, mouth.y, mouth.z);
            s.icon = SpotHints.Icon.GO;
            s.due = now - wallSince >= WALL;
        }
    }

    /** The plain lamp floating on arrival: the mark, take it (carried: learnt; the owner, 2026-12-05: «везде можно добавить»). */
    private static void lamp(Minecraft mc, LocalPlayer player) {
        if (player.getInventory().hasAnyMatching(i -> i.is(TremorItems.LAMP.get()))) {
            SpotHints.learn(SpotHints.Thing.LAMP);
            return;
        }
        for (ItemEntity e : mc.level.getEntitiesOfClass(ItemEntity.class, player.getBoundingBox().inflate(12),
                i -> i.getItem().is(TremorItems.LAMP.get()))) {
            SpotHints.Spot s = SpotHints.spot(SpotHints.Thing.LAMP, e, 0);
            s.point(e.getX(), e.getY() + 0.3, e.getZ());
            s.icon = SpotHints.Icon.GO;
        }
    }

    /**
     * In the tunnels: the oil coming at one who has never shone the ultraviolet, the lamp at the oil (shone: learnt; the
     * owner, 2026-12-05, on «зажми» on the lamp: «да»), and at the first meeting, while time stands, that ring at the
     * meeting's oil alone, with the key to hold; short of air in their first trial, the nearest pocket's mark (its
     * air reached: learnt); {@value #CAVE} ticks in the cave after them without going up, the mark at the stairs' foot
     * («тоже можно, если игрок не понимает что делать»; on a step: learnt).
     */
    private static void tunnels(LocalPlayer player, long now, Vec3 eye) {
        DepthTunnels t = DepthClient.state().tunnels() >= 0 ? DepthClient.tunnels() : null;
        if (t == null) {
            caveSince = -1;
            return;
        }
        TremorOilPayload oil = DepthClient.oil();
        Vec3 meet = DepthStop.stopped() > 0 ? DepthStop.oil() : null;
        if (meet != null) {
            // The first meeting, time standing till the lamp is held: one ring at its oil in place of the line, the lamp
            // and the key held (the owner, 2026-12-06, on «Удерживайте ЛКМ с лампой в руке»: «может на экране или
            // возле мазута тоже отображать подсказку и типа мини мышку с кликом по нужной клавише или просто ЛКМ
            // писать»), steady, gone as it is held. A key not the left button: its name on a key cap.
            SpotHints.Spot s = SpotHints.spot(SpotHints.Thing.UV, MEET, 0);
            s.point(meet.x, meet.y, meet.z);
            ItemStack lamp = SpotHints.carried(i -> i.is(TremorItems.UV_LAMP.get()));
            s.tool = lamp.isEmpty() ? new ItemStack(TremorItems.UV_LAMP.get()) : lamp;
            var key = Minecraft.getInstance().options.keyAttack;
            s.mouse = key.getKey().equals(com.mojang.blaze3d.platform.InputConstants.Type.MOUSE.getOrCreate(0));
            s.icon = s.mouse ? SpotHints.Icon.TOOL : SpotHints.Icon.KEY;
            s.key = key.getTranslatedKeyMessage().getString();
            s.timed = true; // a key cap's ring with no segment blinking either
            s.due = true;
            s.done = oil.uv() ? 1 : 0;
            if (oil.uv()) {
                SpotHints.learn(SpotHints.Thing.UV);
            }
        } else if (oil != null && oil.on() && !SpotHints.learnt(SpotHints.Thing.UV)) {
            double near = eye.distanceTo(new Vec3(oil.x(), oil.y(), oil.z()));
            if (oil.uv() || oil.falter() > 0 || near < OIL_NEAR && !oil.inRock()) {
                SpotHints.Spot s = SpotHints.spot(SpotHints.Thing.UV, OIL, 0);
                s.point(oil.x(), oil.y(), oil.z());
                ItemStack lamp = SpotHints.carried(i -> i.is(TremorItems.UV_LAMP.get()));
                s.tool = lamp.isEmpty() ? new ItemStack(TremorItems.UV_LAMP.get()) : lamp;
                s.done = oil.uv() ? 1 : 0;
                if (oil.uv()) {
                    SpotHints.learn(SpotHints.Thing.UV);
                }
            }
        }
        int[] pockets = t.pockets();
        if (pockets.length > 0 && !SpotHints.learnt(SpotHints.Thing.AIR) && player.getAirSupply() < player.getMaxAirSupply() / 2) {
            double best = Double.MAX_VALUE;
            double[] at = null;
            for (int i = 0; i < pockets.length; i++) {
                double[] a = t.pocketAir(i), w = DepthClient.tunnelPoint(a[0], a[1], a[2]);
                double d = eye.distanceTo(new Vec3(w[0], w[1], w[2]));
                if (d < best) {
                    best = d;
                    at = w;
                }
            }
            SpotHints.Spot s = SpotHints.spot(SpotHints.Thing.AIR, AIR, 0);
            s.point(at[0], at[1], at[2]);
            s.icon = SpotHints.Icon.GO;
            s.due = true; // short of air: it shows, the first trial alone
            s.done = best < 1.5 ? 1 : 0;
            if (best < 1.5) {
                SpotHints.learn(SpotHints.Thing.AIR);
            }
        }
        java.util.List<int[]> climb = t.climb();
        if (climb.size() < 3 || SpotHints.learnt(SpotHints.Thing.STAIRS)) {
            caveSince = -1;
            return;
        }
        double[] head = DepthClient.cellOf(eye.x, eye.y, eye.z), feet = DepthClient.cellOf(player.getX(), player.getY() + 0.1, player.getZ());
        boolean step = false;
        for (int i = 2; i < climb.size(); i++) {
            int[] c = climb.get(i);
            step |= c[0] == (int) Math.floor(feet[0]) && c[1] == (int) Math.floor(feet[1]) && c[2] == (int) Math.floor(feet[2]);
        }
        boolean cave = t.inCaveAir(head[0], head[1], head[2]);
        caveSince = cave || step ? caveSince < 0 ? now : caveSince : -1;
        if (caveSince < 0) {
            return;
        }
        int[] foot = climb.get(0);
        double[] w = DepthClient.tunnelPoint(foot[0] + 0.5, foot[1] + 0.5, foot[2] + 0.5);
        SpotHints.Spot s = SpotHints.spot(SpotHints.Thing.STAIRS, STAIRS, 0);
        s.point(w[0], w[1], w[2]);
        s.icon = SpotHints.Icon.GO;
        s.due = now - caveSince >= CAVE;
        s.done = step ? 1 : 0;
        if (step) {
            SpotHints.learn(SpotHints.Thing.STAIRS);
        }
    }
}
