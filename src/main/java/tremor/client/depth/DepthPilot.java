package tremor.client.depth;

import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.phys.Vec3;
import tremor.core.chase.ChasePace;
import tremor.core.depth.DepthAct;
import tremor.core.depth.DepthTunnels;
import tremor.depth.Depth;

/**
 * A film's and a proof's tool, never part of play ({@code /tremor depth pilot [slow]}): the client plays the Depth's
 * second act as a careful player would, with the game's own keys. Through the hole into the lamp room, to the barrel:
 * it opens it, takes the lamp, holds it, and swims on into the tunnel. Along the way it turns the view toward a point a
 * little ahead (never faster than a quick turn of the head). At a pocket, if the air would not last to the next stop,
 * if the charge is low, or if an oil bars a crossing before the next pocket and the charge is not full, it rises into
 * the air, breathes and cranks the lamp (holding the use key), and goes down again once it has what it needs and the
 * pursuer either lurks (it wavers when one leaves) or is far, or before the grace runs out. Swimming, it cranks
 * whenever nothing presses (the pursuer well behind, no barring oil near, the air enough for the slower swim). A
 * barring oil it passes as a player does, swimming straight on with the view along the way and the ultraviolet on
 * while the oil is in sight ahead. The pursuer it lights only when it is within a few blocks in open water,
 * turned on it, stopped, until it has drawn back. In the cave it climbs out and turns to the pool.
 * <p>
 * A slow player swims at 60% of the input and breathes twice as long as needed ({@link DepthClient#onMovementInput}).
 */
final class DepthPilot {
    private enum Mode { FETCH, ENTER, LAMP, SWIM, RISE, BREATHE, SINK, BACK, TURN, CLIMB, OUT }

    /** How far ahead along the way it aims (cells), and the most it turns the view in a tick (degrees). */
    private static final double AHEAD = 1.4, TURN = 16;
    /** A barring oil: how near its front is before the pilot shines on it, and how near it swims to it (blocks). */
    private static final double LIGHT_FROM = 6, WAIT_SHORT = 1.9;
    /** The crossing whose oil the pilot keeps the light on (its index along the way), or -1. */
    private static int barHeld = -1;
    private static Mode mode = Mode.FETCH;
    private static int index, lastPocket = -1, modeTicks, breatheTicks;
    private static boolean driving;
    /** Whether it holds the attack key for the ultraviolet. */
    private static boolean wantUv;
    /** Ticks the pursuer has been under the pocket the pilot breathes in. */
    private static int lurkTicks;
    /** Where the pursuer's head was a little while ago, to tell whether it lurks (stands). */
    private static Vec3 headBefore;
    private static int headStill;

    private DepthPilot() {
    }

    static void tick(Minecraft mc) {
        LocalPlayer p = mc.player;
        DepthTunnels t = DepthClient.tunnels();
        var oil = DepthClient.oil();
        // Before the hole the first act's autopilot drives, if it is on (DepthRoutePilot); this one takes over inside.
        boolean on = oil.pilot() && DepthClient.state().active() && t != null
                && p != null && DepthClient.here()
                && !(DepthClient.hunt().pilot() > 0 && DepthClient.state().tunnels() < 0);
        if (!on) {
            if (driving) {
                keys(mc.options, false, false, false, false);
                mc.options.keyUse.setDown(false);
                mc.options.keyAttack.setDown(false);
                wantUv = false;
                driving = false;
            }
            mode = Mode.FETCH;
            index = 0;
            lastPocket = -1;
            return;
        }
        driving = true;
        List<int[]> way = t.way();
        double[] c = DepthClient.cellOf(p.getX(), p.getY() + p.getBbHeight() / 2, p.getZ());
        double[] eye = DepthClient.cellOf(p.getX(), p.getEyeY(), p.getZ());
        int[] at = way.get(index);
        boolean lost = Math.pow(at[0] + 0.5 - c[0], 2) + Math.pow(at[1] + 0.5 - c[1], 2) + Math.pow(at[2] + 0.5 - c[2], 2) > 9;
        for (int i = lost ? 0 : index; i < (lost ? way.size() : Math.min(way.size(), index + 4)); i++) {
            int[] w = way.get(i);
            if (Math.pow(w[0] + 0.5 - c[0], 2) + Math.pow(w[1] + 0.5 - c[1], 2) + Math.pow(w[2] + 0.5 - c[2], 2) < 0.8 * 0.8) {
                index = i;
            }
        }
        modeTicks++;
        Options o = mc.options;
        int difficulty = DepthClient.legs(); // the server's word: the mod's difficulty as the game's
        DepthAct act = DepthAct.of(difficulty);
        ChasePace.Tuning tuning = DepthAct.pace(difficulty);
        boolean slow = oil.slow();
        double pace = DepthAct.SWIM * (slow ? 0.6 : 1);
        Vec3 headAt = oil.on() ? new Vec3(oil.x(), oil.y(), oil.z()) : null;
        double near = headAt == null ? Double.MAX_VALUE : headAt.distanceTo(p.getEyePosition());
        boolean seen = headAt != null && near < 10 && !oil.inRock() && clear(mc, p, headAt);
        if (headAt != null && headBefore != null && headAt.distanceToSqr(headBefore) < 1e-4) {
            headStill++;
        } else {
            headStill = 0;
        }
        headBefore = headAt;
        boolean lamp = Depth.hasLamp(p);
        double charge = oil.charge();
        // The next barred crossing ahead (by the client's own difficulty, as the server picks them).
        DepthTunnels.Crossing bar = null;
        for (DepthTunnels.Crossing x : t.barred(act.barred())) {
            if (x.at() >= index - 1 && (bar == null || x.at() < bar.at())) {
                bar = x;
            }
        }
        double toJunction = bar == null ? 99 : bar.at() - index;
        long barFront = bar == null ? Long.MIN_VALUE : barFront(t, bar, way, oil.body());
        // Out: some of it in the passage it shuts (its junction or its plug's cells toward the player).
        boolean barOut = barFront != Long.MIN_VALUE;
        if (bar == null || index > bar.at()) {
            barHeld = -1;
        }
        boolean crank = false;
        if (modeTicks % 10 == 1) {
            tremor.Tremor.LOGGER.info("pilot: {} at {} ({}) near {} charge {} bar {} out {} air {}", mode, index,
                    String.format(java.util.Locale.ROOT, "%.2f %.2f %.2f%s h%.1f%s%s%s", c[0], c[1], c[2], p.isInWater() ? " water" : "",
                            p.getBbHeight(), p.onGround() ? " ground" : "", p.isSwimming() ? " swim" : "", o.keyShift.isDown() ? " shift" : ""),
                    String.format(java.util.Locale.ROOT, "%.1f", Math.min(99, near)), String.format(java.util.Locale.ROOT, "%.2f", charge),
                    bar == null ? "-" : bar.at(), barOut, p.getAirSupply());
        }
        switch (mode) {
            case FETCH -> {
                // The plain lamp floats lit a few blocks off: swim to it, pick it up, and hold it in the off hand (the
                // main hand is for the ultraviolet lamp, once there is one).
                net.minecraft.world.item.Item plain = tremor.item.TremorItems.LAMP.get();
                int slot = -1;
                for (int i = 0; i < 9; i++) {
                    slot = p.getInventory().getItem(i).is(plain) ? i : slot;
                }
                if (p.getOffhandItem().is(plain) || modeTicks > 300) {
                    set(Mode.ENTER);
                } else if (slot >= 0) {
                    keys(o, false, false, false, false);
                    p.getInventory().selected = slot;
                    if (modeTicks % 6 == 0) {
                        net.minecraft.client.KeyMapping.click(o.keySwapOffhand.getKey());
                    }
                } else {
                    var floating = mc.level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                            p.getBoundingBox().inflate(12), it -> it.getItem().is(plain));
                    if (floating.isEmpty()) {
                        set(Mode.ENTER);
                    } else {
                        Vec3 lampAt = floating.get(0).position();
                        steer(p, DepthClient.cellOf(lampAt.x, lampAt.y + 0.2, lampAt.z));
                        keys(o, true, false, false, false);
                    }
                }
            }
            case ENTER -> {
                // Into the room, to the barrel on its shelf (with the lamp already, put further on by a film: on).
                if (lamp) {
                    set(Mode.SWIM);
                    return;
                }
                int[] b = t.barrel();
                double[] front = {b[0] - Math.signum(b[0]) + 0.5, 0.6, b[2] + 0.5};
                double d = Math.hypot(front[0] - c[0], front[2] - c[2]);
                if (c[2] < DepthTunnels.ROOM_START + 0.3) {
                    // Through the hole first, straight along it.
                    steer(p, new double[]{0.5, 0.5, DepthTunnels.ROOM_START + 1.5});
                    keys(o, true, true, false, false);
                } else if (d > 0.9) {
                    steer(p, new double[]{front[0], 1.0, front[2]});
                    keys(o, true, false, c[1] < 0.4, false);
                } else {
                    keys(o, false, false, false, false);
                    steer(p, new double[]{b[0] + 0.5, b[1] + 0.5, b[2] + 0.5}, 20);
                    if (modeTicks > 12 && mc.hitResult instanceof net.minecraft.world.phys.BlockHitResult hit
                            && mc.level.getBlockState(hit.getBlockPos()).is(net.minecraft.world.level.block.Blocks.BARREL)) {
                        net.minecraft.client.KeyMapping.click(o.keyUse.getKey());
                        set(Mode.LAMP);
                    }
                }
            }
            case LAMP -> {
                // The barrel open: the lamp out of it into the hotbar, held, and the barrel shut.
                if (mc.screen instanceof net.minecraft.client.gui.screens.inventory.ContainerScreen screen && modeTicks > 2) {
                    mc.gameMode.handleInventoryMouseClick(screen.getMenu().containerId, Depth.LAMP_SLOT, 0,
                            net.minecraft.world.inventory.ClickType.QUICK_MOVE, p);
                    p.closeContainer();
                }
                for (int i = 0; i < 9; i++) {
                    if (p.getInventory().getItem(i).is(tremor.item.TremorItems.UV_LAMP.get())) {
                        p.getInventory().selected = i;
                    }
                }
                if (lamp && mc.screen == null && modeTicks > 4) {
                    set(Mode.SWIM);
                } else if (modeTicks > 60) {
                    set(Mode.ENTER);
                }
            }
            case SWIM -> {
                int pk = lastPocket + 1 < t.pockets().length && index >= t.pockets()[lastPocket + 1] ? lastPocket + 1 : -1;
                if (pk >= 0) {
                    lastPocket = pk;
                    int pocket = t.pockets()[pk];
                    double need = (nextStop(t, pocket) - pocket) / pace * 20 + 60;
                    boolean barredNext = bar != null && bar.at() > pocket && bar.at() < nextStop(t, pocket);
                    if (p.getAirSupply() < need || charge < 0.7 || barredNext && charge < 0.97) {
                        breatheTicks = (int) Math.round(Math.max(0, Math.min(300, need) - p.getAirSupply()) / 4 * (slow ? 2 : 1));
                        set(Mode.RISE);
                        return;
                    }
                }
                if (t.inCaveAir(eye[0], eye[1], eye[2])) {
                    uv(o, false, oil.uv());
                    set(Mode.CLIMB);
                    return;
                }
                if (lamp && seen && near < 2.2 && charge > 0.1 && index < way.size() - 6) {
                    set(Mode.BACK);
                    return;
                }
                // As a player does (the owner: one shines, it gives back, one swims quickly right past it): the view
                // along the way, the ultraviolet on once the oil that shuts the way is near and in sight, and kept on
                // the crossing until past its junction (let go sooner, it comes out again); never into the oil: it
                // waits short of it while it draws back. It wells out again behind.
                boolean barNear = bar != null && toJunction < 12 && toJunction > -1.5;
                // Seen as the server lights it: the line meets nothing short of the oil's own block (a block with a
                // collider: a plain clear line to its middle never misses it, and the pilot never lit it).
                Vec3 frontAt = barOut ? world(center(barFront)) : null;
                boolean sight = barOut && reaches(mc, p, frontAt);
                if (barNear && barOut && sight && charge > 0 && p.getEyePosition().distanceTo(frontAt) < LIGHT_FROM) {
                    barHeld = bar.at();
                }
                boolean lightBar = barNear && barHeld == bar.at() && charge > 0;
                boolean shortOf = barOut && toJunction > -0.5
                        && frontAt.distanceTo(p.position().add(0, p.getBbHeight() / 2, 0)) < WAIT_SHORT;
                double wanted = ChasePace.wanted(tuning, DepthAct.SWIM);
                double stretch = (nextStop(t, index) - index) / (pace * 0.6) * 20;
                crank = lamp && !lightBar && charge < 1 && !barNear && near > wanted * 1.1 && p.getAirSupply() - stretch > 60;
                double[] middle = t.caveAir();
                double[] aim = index >= way.size() - 1 ? new double[]{middle[0], way.get(index)[1] + 3.2, middle[2]}
                        : ahead(way, c);
                uv(o, lightBar, oil.uv());
                // Out of the lamp room it sinks into the hole in the pool's floor: over the hole first (a player
                // standing in a pool one deep cannot swim down; the old way, crouched and pressing on, it stood on the
                // hole's edge for seconds, held there by the crouch), then down it.
                int hole = DepthTunnels.ROOM_START;
                while (hole < way.size() - 1 && way.get(hole)[1] >= way.get(DepthTunnels.ROOM_START)[1]) {
                    hole++;
                }
                int[] h = way.get(hole);
                // Until its eyes are under the water (afloat, it is held where it is: DepthClient) it cannot start
                // the swim that takes it on into the way one block high; once they are, it swims on as anywhere.
                if (lamp && index <= hole && c[2] > DepthTunnels.ROOM_START && c[2] < h[2] + 1 && !p.isUnderWater()) {
                    double off = Math.hypot(h[0] + 0.5 - c[0], h[2] + 0.5 - c[2]);
                    steer(p, new double[]{h[0] + 0.5, c[1] - 0.6, h[2] + 0.5}, TURN);
                    // Crouching only while afloat: standing on the floor, crouching would hold it at the hole's edge.
                    keys(o, off > 0.12, false, false, !p.onGround());
                    break;
                }
                steer(p, aim, TURN);
                keys(o, !shortOf, !crank && !shortOf, false, false);
            }
            case RISE -> {
                int[] w = way.get(index);
                steer(p, new double[]{w[0] + 0.5, w[1] + 3, w[2] + 0.5 + 0.01});
                keys(o, false, false, true, false);
                int kind = t.kind((int) Math.floor(eye[0]), (int) Math.floor(eye[1]), (int) Math.floor(eye[2]));
                if (kind == DepthTunnels.POCKET_AIR || kind == DepthTunnels.POCKET_LIGHT || modeTicks > 40) {
                    set(Mode.BREATHE);
                }
            }
            case BREATHE -> {
                keys(o, false, false, false, false);
                int[] w = way.get(index);
                steer(p, new double[]{w[0] + 0.5, w[1] + 0.3, w[2] + 0.51}, 10);
                uv(o, false, oil.uv());
                crank = lamp && charge < 0.995;
                // The grace runs only while the pursuer waits under the neck.
                lurkTicks = modeTicks <= 1 ? 0 : lurkTicks + (headAt != null && near < 7 ? 1 : 0);
                boolean graceLeft = lurkTicks < (tuning.grace() - 0.8) * 20;
                boolean lurks = headAt != null && headStill > 10 && near < 7;
                boolean safe = headAt == null || lurks || near > 9;
                if (!graceLeft || modeTicks >= breatheTicks && (charge >= 0.99 || !lamp) && safe) {
                    set(Mode.SINK);
                }
            }
            case SINK -> {
                keys(o, false, false, false, true);
                int[] w = way.get(index);
                uv(o, false, oil.uv());
                // Looking back down the way, toward where the pursuer lurks.
                if (headAt != null) {
                    steer(p, DepthClient.cellOf(headAt.x, headAt.y, headAt.z), 20);
                }
                if (p.isUnderWater() && c[1] < w[1] + 0.9 || modeTicks > 30) {
                    set(lamp && seen && near < 2.2 && charge > 0.1 ? Mode.BACK : Mode.SWIM);
                }
            }
            case BACK -> {
                keys(o, false, false, false, false);
                if (headAt != null) {
                    steer(p, DepthClient.cellOf(headAt.x, headAt.y, headAt.z), 30);
                }
                uv(o, seen && charge > 0.02, oil.uv());
                if (near > 4.5 || charge <= 0.02 || modeTicks > 40 || headAt == null) {
                    uv(o, false, oil.uv());
                    set(Mode.TURN);
                }
            }
            case TURN -> {
                keys(o, false, false, false, false);
                steer(p, ahead(way, c), 30);
                if (modeTicks > 6) {
                    set(Mode.SWIM);
                }
            }
            case CLIMB -> {
                int[] top = way.get(way.size() - 1);
                double[] middle = t.caveAir();
                double dx = middle[0] - top[0] - 0.5, dz = middle[2] - top[2] - 0.5, len = Math.max(1e-6, Math.hypot(dx, dz));
                steer(p, new double[]{top[0] + 0.5 + dx / len * 3.4, top[1] + 3.6, top[2] + 0.5 + dz / len * 3.4});
                keys(o, true, false, true, false);
                if (p.onGround() && !p.isInWater() && modeTicks > 3 || modeTicks > 60) {
                    keys(o, false, false, false, false);
                    set(Mode.OUT);
                }
            }
            case OUT -> {
                int[] top = way.get(way.size() - 1);
                List<int[]> climb = t.climb();
                if (modeTicks < 50 || climb.size() < 3) {
                    // A look back at the pool as the roof starts to go.
                    steer(p, new double[]{top[0] + 0.5, top[1] + 2.4, top[2] + 0.5}, 6);
                    keys(o, false, false, false, false);
                } else {
                    // Then out by the way out, by the daylight down it: to its foot, and up it step by step.
                    int[] foot = climb.get(0), first = climb.get(2);
                    int da = first[0] - foot[0], dk = first[2] - foot[2], floor = foot[1] - 1;
                    int step = Math.max(0, Math.min(DepthTunnels.CLIMB, (int) Math.floor(c[1] - 0.9 - floor + 0.2)));
                    double off = Math.hypot(foot[0] + step * da + 0.5 - c[0], foot[2] + step * dk + 0.5 - c[2]);
                    int next = step == 0 && off > 1.2 ? 0 : Math.min(DepthTunnels.CLIMB, step + 1);
                    double[] aim = {foot[0] + next * da + 0.5, floor + next + 1.6, foot[2] + next * dk + 0.5};
                    steer(p, aim, 20);
                    double to = Math.hypot(aim[0] - c[0], aim[2] - c[2]);
                    keys(o, true, false, next > 0 && to < 1.6 && p.onGround(), false);
                }
            }
        }
        o.keyUse.setDown(crank && p.getMainHandItem().is(tremor.item.TremorItems.UV_LAMP.get()) && mc.screen == null);
        o.keyAttack.setDown(wantUv && !crank && p.getMainHandItem().is(tremor.item.TremorItems.UV_LAMP.get()) && mc.screen == null);
    }

    /**
     * The foremost cell of a barring oil in the passage it shuts (its plug's cells toward the player first, then the
     * junction), or {@code Long.MIN_VALUE} if it lies back in its side way.
     */
    private static long barFront(DepthTunnels t, DepthTunnels.Crossing x, List<int[]> way, long[] body) {
        java.util.Set<Long> filled = new java.util.HashSet<>();
        for (long b : body) {
            double[] cell = DepthClient.cellOf(net.minecraft.core.BlockPos.of(b).getX() + 0.5,
                    net.minecraft.core.BlockPos.of(b).getY() + 0.5, net.minecraft.core.BlockPos.of(b).getZ() + 0.5);
            filled.add(DepthTunnels.key((int) Math.floor(cell[0]), (int) Math.floor(cell[1]), (int) Math.floor(cell[2])));
        }
        int j = x.at();
        for (int n = tremor.core.depth.DepthBar.PLUG; n >= 0; n--) {
            int[] c = way.get(j - n);
            long key = DepthTunnels.key(c[0], c[1], c[2]);
            if (filled.contains(key)) {
                return key;
            }
        }
        return Long.MIN_VALUE;
    }



    private static Vec3 world(double[] cell) {
        double[] w = DepthClient.tunnelPoint(cell[0], cell[1], cell[2]);
        return new Vec3(w[0], w[1], w[2]);
    }

    private static double[] center(long key) {
        return new double[]{DepthTunnels.a(key) + 0.5, DepthTunnels.b(key) + 0.5, DepthTunnels.k(key) + 0.5};
    }

    /** Whether the line from the eye to {@code to} meets nothing until 0.6 short of it (its own block). */
    private static boolean reaches(Minecraft mc, LocalPlayer p, Vec3 to) {
        Vec3 eye = p.getEyePosition();
        var hit = mc.level.clip(new net.minecraft.world.level.ClipContext(eye, to,
                net.minecraft.world.level.ClipContext.Block.COLLIDER, net.minecraft.world.level.ClipContext.Fluid.NONE, p));
        return hit.getType() == net.minecraft.world.phys.HitResult.Type.MISS || hit.getLocation().distanceTo(eye) > eye.distanceTo(to) - 0.6;
    }

    private static boolean clear(Minecraft mc, LocalPlayer p, Vec3 to) {
        return mc.level.clip(new net.minecraft.world.level.ClipContext(p.getEyePosition(), to,
                net.minecraft.world.level.ClipContext.Block.COLLIDER, net.minecraft.world.level.ClipContext.Fluid.NONE, p))
                .getType() == net.minecraft.world.phys.HitResult.Type.MISS;
    }

    /** Holds the attack key (with the lamp in hand) while the ultraviolet is wanted, until it is not. */
    private static void uv(Options o, boolean want, boolean on) {
        wantUv = want;
    }

    private static void set(Mode m) {
        mode = m;
        modeTicks = 0;
    }

    /** The next place to breathe after cell {@code i}: the next pocket, or the cave. */
    private static int nextStop(DepthTunnels t, int i) {
        for (int p : t.pockets()) {
            if (p > i) {
                return p;
            }
        }
        return t.way().size() + 2;
    }

    /** The point {@link #AHEAD} cells further along the way than the player at {@code c} (in cells). */
    private static double[] ahead(List<int[]> way, double[] c) {
        int i = Math.min(index, way.size() - 2);
        int[] a = way.get(i), b = way.get(i + 1);
        double f = (c[0] - a[0] - 0.5) * (b[0] - a[0]) + (c[1] - a[1] - 0.5) * (b[1] - a[1]) + (c[2] - a[2] - 0.5) * (b[2] - a[2]);
        double along = Math.min(way.size() - 1, i + Math.max(0, Math.min(1, f)) + AHEAD);
        int j = (int) Math.floor(along);
        int[] p = way.get(j), q = way.get(Math.min(way.size() - 1, j + 1));
        double g = along - j;
        return new double[]{p[0] + 0.5 + (q[0] - p[0]) * g, p[1] + 0.5 + (q[1] - p[1]) * g, p[2] + 0.5 + (q[2] - p[2]) * g};
    }

    private static void steer(LocalPlayer p, double[] cell) {
        steer(p, cell, TURN);
    }

    /** Turns the view toward a point in cells, no faster than {@code turn} degrees a tick. */
    private static void steer(LocalPlayer p, double[] cell, double turn) {
        double[] w = DepthClient.tunnelPoint(cell[0], cell[1], cell[2]);
        Vec3 to = new Vec3(w[0], w[1], w[2]).subtract(p.getEyePosition());
        float yaw = (float) Math.toDegrees(Math.atan2(-to.x, to.z));
        float pitch = (float) Math.toDegrees(-Math.atan2(to.y, Math.hypot(to.x, to.z)));
        float dy = net.minecraft.util.Mth.wrapDegrees(yaw - p.getYRot());
        p.setYRot(p.getYRot() + (float) Math.max(-turn, Math.min(turn, dy)));
        p.setXRot(p.getXRot() + (float) Math.max(-turn, Math.min(turn, pitch - p.getXRot())));
    }


    private static void keys(Options o, boolean forward, boolean sprint, boolean jump, boolean sneak) {
        o.keyDown.setDown(false);
        o.keyLeft.setDown(false);
        o.keyRight.setDown(false);
        o.keyUp.setDown(forward);
        o.keySprint.setDown(sprint);
        o.keyJump.setDown(jump);
        o.keyShift.setDown(sneak);
    }
}
