package tremor.client.depth;

import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.phys.Vec3;
import tremor.core.depth.DepthRoute;
import tremor.core.depth.DepthShelter;
import tremor.core.depth.DepthWall;
import tremor.network.TremorHuntPayload;

/**
 * A script's tool for the proof, never part of play ({@code /tremor depth autopilot flawless|slow}): the client swims
 * the player along the first act's route as a player would, so that a run at the normal tick rate shows whether the
 * chase can be won. It follows the light and the line from shelter to shelter: under each one's throat, up into the
 * pocket, breathes what the next leg needs (a slow player twice as long), down and on; after the last, into the
 * wall's hole. The flawless one sprint-swims all the way; the slow one keeps to 60% of that pace (it lets go of the
 * keys whenever it goes faster), which is what a hesitant player averages. It turns the view no faster than a quick
 * turn of the head and holds the keys itself.
 */
final class DepthRoutePilot {
    private enum Mode { SWIM, RISE, BREATHE, SINK, HOLE }

    /** The most it turns the view in a tick (degrees), its share of the pace when slow, and air to spare (ticks). */
    private static final double TURN = 16, SLOW = 0.6, SPARE = 50;
    /** How far ahead of itself on the hole's axis it aims once near the hole (blocks). */
    private static final double AHEAD = 1.2;
    private static Mode mode = Mode.SWIM;
    /** The shelter it goes to next, ticks in its mode, its air on reaching the pocket and the air it wants. */
    private static int next = 1, modeTicks, breathed, need;
    private static boolean driving;
    /** Ticks it has hardly moved while making for the hole. */
    private static int stuck;
    private static Vec3 last;
    private static double speed;

    private DepthRoutePilot() {
    }

    static void tick(Minecraft mc) {
        LocalPlayer p = mc.player;
        TremorHuntPayload hunt = DepthClient.hunt();
        DepthRoute r = DepthClient.route();
        boolean on = p != null && hunt.pilot() > 0 && hunt.laid() && r != null && DepthClient.state().active()
                && DepthClient.state().tunnels() < 0;
        if (!on) {
            if (driving) {
                keys(mc.options, false, false);
                driving = false;
            }
            if (r == null || !hunt.laid() || !DepthClient.state().active()) {
                // A new run starts afresh; switched off and on within one run, it goes on where it was.
                mode = Mode.SWIM;
                next = 1;
                fetched = 0;
            }
            last = null;
            return;
        }
        driving = true;
        boolean slow = hunt.pilot() == 2;
        Vec3 c = p.position().add(0, p.getBbHeight() / 2, 0);
        // Its pace from its feet, not its middle: the middle jumps whenever the swimming pose comes or goes (the body
        // is shorter then), which read as speed and kept a slow player from ever pressing on.
        if (last != null) {
            speed += (p.position().distanceTo(last) * 20 - speed) * 0.2;
        }
        last = p.position();
        // Forward held only while slower than its pace: a slow player is let fall back to 60% of a sprint-swim.
        boolean go = !slow || speed < SLOW * DepthRoute.SWIM;
        while (next <= DepthRoute.SHELTERS && next < hunt.eaten().length && hunt.eaten()[next] >= 0 && mode == Mode.SWIM) {
            next++;
        }
        if (next > DepthRoute.SHELTERS && mode == Mode.SWIM) {
            mode = Mode.HOLE;
        }
        modeTicks++;
        if (p.tickCount % 40 == 0) {
            // For the proof's log: where it is and how it goes.
            tremor.Tremor.LOGGER.info(String.format(java.util.Locale.ROOT,
                    "depth pilot: %s to shelter %d, at %.1f %.1f %.1f, speed %.2f, air %d, swimming %s, sprinting %s",
                    mode, next, c.x, c.y, c.z, speed, p.getAirSupply(), p.isSwimming(), p.isSprinting()));
        }
        Options o = mc.options;
        if (hunt.pilot() == 7) {
            // A newcomer who knows nothing of the door ({@code autopilot naive}, for the film): straight at the first
            // shelter's light (its own lantern, where the line is tied), then a look round from there.
            int[] lamp = DepthShelter.chain(DepthClient.state().seed(), 1, r.x(2) - r.x(0), r.z(2) - r.z(0));
            Vec3 light = new Vec3(Math.floor(r.x(1)) + lamp[0] + 0.5, Math.floor(r.y(1)) + lamp[1] - 0.5,
                    Math.floor(r.z(1)) + lamp[2] + 0.5);
            boolean there = c.distanceTo(light) < 2.5;
            if (!there) {
                steer(p, light);
            }
            keys(o, !there, !there);
            return;
        }
        if (fetchLamp(mc, p, o)) {
            return;
        }
        switch (mode) {
            case SWIM -> {
                Vec3 under = under(r, next);
                steer(p, under);
                keys(o, go, go);
                // Right under the middle of the throat (two blocks wide), or it rises into its rim and sticks.
                if (Math.hypot(c.x - under.x, c.z - under.z) < 0.4 && Math.abs(c.y - under.y) < 1.5) {
                    set(Mode.RISE);
                }
            }
            case RISE -> {
                Vec3 pocket = pocket(r, next);
                // Up the throat's middle line, aiming a little above itself on it.
                steer(p, new Vec3(pocket.x, p.getEyeY() + 3, pocket.z));
                keys(o, go, go);
                if (p.getEyePosition().distanceTo(pocket) < 1.2 || modeTicks > 60) {
                    keys(o, false, false);
                    breathed = p.getAirSupply();
                    // Air for the next leg at its pace, from under this throat to under the next (or the hole).
                    double leg = under(r, next).distanceTo(next < DepthRoute.SHELTERS ? under(r, next + 1) : holeFront(r)) + 8;
                    need = (int) Math.min(p.getMaxAirSupply(), leg / ((slow ? SLOW : 1) * DepthRoute.SWIM) * 20 + SPARE);
                    set(Mode.BREATHE);
                }
            }
            case BREATHE -> {
                keys(o, false, false);
                if (p.isEyeInFluid(net.minecraft.tags.FluidTags.WATER) && modeTicks > 20) {
                    set(Mode.RISE); // not in the air after all: up again
                    return;
                }
                boolean enough = p.getAirSupply() >= need;
                if (enough && (!slow || modeTicks >= 2 * breathed(need - breathed))) {
                    set(Mode.SINK);
                }
            }
            case SINK -> {
                Vec3 under = under(r, next);
                steer(p, under.add(0, -3, 0.01));
                // Out of the air by sinking (nobody swims with their head in the air), then swimming down the throat.
                boolean inAir = !p.isEyeInFluid(net.minecraft.tags.FluidTags.WATER);
                keys(o, go && !inAir, go && !inAir);
                o.keyShift.setDown(inAir);
                if (c.y < under.y + 0.5 || modeTicks > 60) {
                    next++;
                    set(Mode.SWIM);
                }
            }
            case HOLE -> {
                // Toward the point out in front of the hole; once near, it follows the hole's axis a block ahead of
                // itself, so it comes onto the axis and swims in square (the hole is a block wide, and a touch of its
                // rim ends a sprint-swim). Two and a half ahead it came on too slowly and met the rim 0.2 off the
                // axis in 2 of 4 runs; and a tenth over the middle, as the swimming body hangs under the eyes.
                int[] n = DepthWall.facing(r);
                int h = r.hole();
                Vec3 mouth = new Vec3(Math.floor(r.x(h)) + 0.5, Math.floor(r.y(h)) + 0.5, Math.floor(r.z(h)) + 0.5);
                Vec3 eye = p.getEyePosition(), axis = new Vec3(n[0], 0, n[1]);
                double along = eye.subtract(mouth).dot(axis);
                Vec3 off = eye.subtract(mouth).subtract(axis.scale(along));
                boolean close = along > -8 && off.length() < 4;
                steer(p, close ? mouth.add(axis.scale(along + AHEAD)).add(0, 0.1, 0) : holeFront(r));
                stuck = close && speed < 1 ? stuck + 1 : stuck > 10 && stuck < 16 ? stuck + 1 : 0;
                // Caught on the rim (its sprint-swim lost, too tall for the hole): back off a moment and go again.
                boolean back = stuck > 10 && stuck < 16;
                keys(o, go && !back, go && !back);
                o.keyDown.setDown(back);
                if (stuck > 0 && stuck % 40 == 0) {
                    tremor.Tremor.LOGGER.info("depth pilot: stuck at the hole, eyes {} {} {}, mouth {} {} {}",
                            String.format(java.util.Locale.ROOT, "%.2f", eye.x), String.format(java.util.Locale.ROOT, "%.2f", eye.y),
                            String.format(java.util.Locale.ROOT, "%.2f", eye.z), mouth.x, mouth.y, mouth.z);
                }
            }
        }
    }

    /** How many ticks a flawless player breathes to gain {@code more} ticks of air (vanilla: 4 a tick). */
    private static int breathed(int more) {
        return Math.max(0, more) / 4;
    }

    /** The middle of shelter {@code i}'s pocket. */
    private static Vec3 pocket(DepthRoute r, int i) {
        return new Vec3(Math.floor(r.x(i)) + DepthShelter.POCKET_X, Math.floor(r.y(i)) + DepthShelter.POCKET_Y,
                Math.floor(r.z(i)) + DepthShelter.POCKET_Z);
    }

    /** A point well under shelter {@code i}'s throat, clear of its shell: from there it rises straight up. */
    private static Vec3 under(DepthRoute r, int i) {
        return new Vec3(Math.floor(r.x(i)) + DepthShelter.MOUTH_X, Math.floor(r.y(i)) + DepthShelter.MOUTH_Y - 5,
                Math.floor(r.z(i)) + DepthShelter.MOUTH_Z);
    }

    /** A few blocks out in front of the wall's hole. */
    private static Vec3 holeFront(DepthRoute r) {
        int[] n = DepthWall.facing(r);
        int h = r.hole();
        return new Vec3(Math.floor(r.x(h)) + 0.5 - n[0] * 4, Math.floor(r.y(h)) + 0.5, Math.floor(r.z(h)) + 0.5 - n[1] * 4);
    }

    private static void set(Mode m) {
        mode = m;
        modeTicks = 0;
    }

    /** Turns the view toward a point (from the eyes), no faster than {@link #TURN} a tick. */
    private static void steer(LocalPlayer p, Vec3 at) {
        Vec3 to = at.subtract(p.getEyePosition());
        float yaw = (float) Math.toDegrees(Math.atan2(-to.x, to.z));
        float pitch = (float) Math.toDegrees(-Math.atan2(to.y, Math.hypot(to.x, to.z)));
        float dy = net.minecraft.util.Mth.wrapDegrees(yaw - p.getYRot());
        p.setYRot(p.getYRot() + (float) Math.max(-TURN, Math.min(TURN, dy)));
        p.setXRot(p.getXRot() + (float) Math.max(-TURN, Math.min(TURN, pitch - p.getXRot())));
    }

    /**
     * The plain lamp first, as the tunnels' pilot does it: swim to it where it floats near the arrival, pick it up and
     * hold it in the off hand, so the first act is seen by its beam. False once it is held or none floats near.
     */
    private static boolean fetchLamp(Minecraft mc, LocalPlayer p, Options o) {
        net.minecraft.world.item.Item plain = tremor.item.TremorItems.LAMP.get();
        if (p.getOffhandItem().is(plain)) {
            return false;
        }
        fetched++;
        if (fetched > 300) {
            return false; // never stuck on it: on without the lamp
        }
        for (int i = 0; i < 9; i++) {
            if (p.getInventory().getItem(i).is(plain)) {
                keys(o, false, false);
                p.getInventory().selected = i;
                if (fetched % 6 == 0) {
                    net.minecraft.client.KeyMapping.click(o.keySwapOffhand.getKey());
                }
                return true;
            }
        }
        var floating = mc.level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                p.getBoundingBox().inflate(12), it -> it.getItem().is(plain));
        if (floating.isEmpty()) {
            return false;
        }
        floating.sort(java.util.Comparator.comparingDouble(it -> it.distanceToSqr(p)));
        steer(p, floating.get(0).position().add(0, 0.2, 0));
        // Sprint-swimming, so it goes where it looks, up or down too.
        keys(o, true, true);
        return true;
    }

    /** Ticks spent fetching the plain lamp this run. */
    private static int fetched;

    private static void keys(Options o, boolean forward, boolean sprint) {
        o.keyUp.setDown(forward);
        o.keySprint.setDown(sprint);
        o.keyShift.setDown(false);
        o.keyDown.setDown(false);
    }
}
