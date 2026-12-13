package tremor.client.lair;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import tremor.core.lair.NestDrag;
import tremor.core.lair.NestSnake;

/**
 * The snakes of a main nest's open tulip as this client draws them ({@link NestSnake}): each a chain of the grab's lumps
 * of flesh, real blocks in free poses keeping a cube's shape, from its root in the cup up and forward to its head (the
 * last lumps a little bigger, a cobra's hood), swaying, each facing out of the cup its own way till it turns on whom it
 * strikes at; rearing back with its head lit and swollen before it strikes (the tell), lunging at where they stood and
 * drawing back, jerking aside when it dodges a stroke; risen out of the cup as it opens, sunk back as it shuts; one cut
 * through comes apart in two limp pieces as the tentacles do ({@link NestHold}). Render thread.
 */
final class NestSnakes {
    /** Lumps a snake; the last {@link #HOOD} of them its head, bigger. */
    static final int LUMPS = 18, HOOD = 3;
    /** Shut, they sink back into the cup over so many ticks. */
    private static final double SINK = 12;

    private NestSnakes() {
    }

    /** Where snake {@code i} of the nest of {@code first} roots in its cup (world). */
    static double[] root(WorldLairClient.Known known, LairNests.Nest first, int i) {
        double b = NestSnake.bearing(first.seed, i);
        return new double[]{known.x + first.at[0] + 0.5 + NestSnake.ROOT_OUT * Math.cos(b),
                known.y + first.at[1] + NestSnake.ROOT_UP, known.z + first.at[2] + 0.5 + NestSnake.ROOT_OUT * Math.sin(b)};
    }

    /** How far its snakes stand out of the cup now (0: sunk in it, 1: risen): risen as it opened, sunk as it shut. */
    static double risen(LairNests.Nest first, int i, double now) {
        if (first.opened != Long.MIN_VALUE) {
            return NestHold.smooth((now - first.opened - 3 * i) / NestSnake.RISE);
        }
        return first.shutAt == Long.MIN_VALUE ? 0 : 1 - NestHold.smooth((now - first.shutAt) / SINK);
    }

    /** Whether snake {@code i} is cut through now (its pieces fall instead). */
    static boolean cut(LairNests.Nest first, int i) {
        return NestDrag.hits(first.snakeHits, i) >= NestDrag.THROUGH;
    }

    /** The point of {@code e} a snake strikes at, between ticks (world): its chest, or its feet if a nest hangs it head down. */
    private static double[] chest(Entity e, float pt) {
        NestHold.Pose body = NestHold.pose(e, e.level().getGameTime() + pt, pt, true);
        if (body != null) {
            return body.at(0, 0.9, 0);
        }
        return new double[]{net.minecraft.util.Mth.lerp(pt, e.xo, e.getX()), net.minecraft.util.Mth.lerp(pt, e.yo, e.getY()) + 1.1,
                net.minecraft.util.Mth.lerp(pt, e.zo, e.getZ())};
    }

    /**
     * The lumps of snake {@code i} of the nest of {@code first} as drawn now: {x, y, z, size, yaw, tilt, spin, look (0
     * flesh, 1 darker, 2 lit), u along it from the root}; empty while sunk.
     */
    static List<double[]> lumps(ClientLevel level, WorldLairClient.Known known, LairNests.Nest first, int i, double now) {
        double risen = risen(first, i, now);
        List<double[]> out = new ArrayList<>(LUMPS);
        if (risen <= 0.001) {
            return out;
        }
        float pt = (float) (now - Math.floor(now));
        double[] r = root(known, first, i);
        double phase = (first.seed >>> 7 & 1023) / 163.0 + 2.1 * i;
        // Which way it faces: whom it strikes at, else out of its cup its own way (the three stand round it apart).
        long at = first.snakeAt[i];
        double s = at == Long.MIN_VALUE ? Double.MAX_VALUE : now - at;
        Entity target = at != Long.MIN_VALUE && s < NestSnake.TELL + NestSnake.LUNGE + NestSnake.RECOIL ? level.getEntity(first.snakeAim[i]) : null;
        double[] look = target != null ? chest(target, pt) : null;
        double b = NestSnake.bearing(first.seed, i);
        double want = look == null ? b : Math.atan2(look[2] - r[2], look[0] - r[0]);
        double[] face = first.snakeFace;
        if (Double.isNaN(face[i])) {
            face[i] = want;
        }
        double dt = Math.max(0, Math.min(5, now - first.snakeFaceAt[i]));
        first.snakeFaceAt[i] = now;
        face[i] += Math.IEEEremainder(want - face[i], 2 * Math.PI) * Math.min(1, 0.15 * dt);
        double fx = Math.cos(face[i]), fz = Math.sin(face[i]);
        // Where its head is: swaying idle; reared back, lit and swollen over the tell; lunged; drawn back; jerked aside.
        double sway = 0.18 * Math.sin(now / 23 + phase), bob = 0.08 * Math.sin(now / 17 + 1.3 * phase);
        double[] idle = {r[0] + fx * NestSnake.HOOD - fz * sway, r[1] + NestSnake.STAND + bob, r[2] + fz * NestSnake.HOOD + fx * sway};
        double[] head = idle.clone();
        double tell = 0;
        if (s < NestSnake.TELL) {
            tell = NestHold.smooth(s / NestSnake.TELL);
            double shiver = 0.025 * tell * Math.sin(now * 3.1);
            head = new double[]{idle[0] - fx * 0.35 * tell - fz * shiver, idle[1] + 0.2 * tell, idle[2] - fz * 0.35 * tell + fx * shiver};
        } else if (s < NestSnake.TELL + NestSnake.LUNGE + NestSnake.RECOIL) {
            if (first.snakeToFor[i] != at) { // where it lunges: where they stood as it lunged, as this client saw them
                first.snakeToFor[i] = at;
                first.snakeTo[i] = target != null ? chest(target, pt)
                        : new double[]{idle[0] + fx * 1.6, idle[1] - 0.6, idle[2] + fz * 1.6};
            }
            double[] to = first.snakeTo[i], back = {idle[0] - fx * 0.35, idle[1] + 0.2, idle[2] - fz * 0.35};
            if (s < NestSnake.TELL + NestSnake.LUNGE) {
                double k = NestHold.smooth((s - NestSnake.TELL) / NestSnake.LUNGE);
                head = lerp(back, to, k);
                tell = 1 - 0.5 * k;
            } else {
                double k = NestHold.smooth((s - NestSnake.TELL - NestSnake.LUNGE) / NestSnake.RECOIL);
                head = lerp(to, idle, k);
                tell = 0.5 * (1 - k);
            }
        }
        double reel = now - first.snakeReel[i];
        if (first.snakeReel[i] != Long.MIN_VALUE && reel >= 0 && reel < NestSnake.REEL_OVER) {
            // Parried: thrown back and up, shaking, its light gone out, and back over its sway.
            double k = reel < 4 ? NestHold.smooth(reel / 4) : 1 - NestHold.smooth((reel - 4) / (NestSnake.REEL_OVER - 4));
            double shake = 0.06 * k * Math.sin(now * 2.7);
            head = new double[]{head[0] - fx * 0.55 * k - fz * shake, head[1] + 0.3 * k, head[2] - fz * 0.55 * k + fx * shake};
            tell = 0;
        }
        double d = now - first.snakeDodge[i];
        if (first.snakeDodge[i] != Long.MIN_VALUE && d >= 0 && d < NestSnake.DODGE_OVER) {
            double k = d < 3 ? NestHold.smooth(d / 3) : 1 - NestHold.smooth((d - 3) / (NestSnake.DODGE_OVER - 3));
            double side = ((first.snakeDodge[i] & 1) == 0 ? 1 : -1) * 0.55 * k;
            head = new double[]{head[0] - fz * side, head[1] - 0.15 * k, head[2] + fx * side};
        }
        // Sunk or rising: its head comes up out of the cup.
        head = lerp(r, head, risen);
        // The chain: up from the root, curving forward to the head.
        double[] p1 = {r[0], r[1] + 0.95 * risen, r[2]};
        double hx = head[0] - r[0], hz = head[2] - r[2], hn = Math.max(1e-3, Math.hypot(hx, hz));
        double[] p2 = {head[0] - hx / hn * 0.45, head[1] + 0.12, head[2] - hz / hn * 0.45};
        Random random = new Random(first.seed * 53 + i);
        for (int j = 0; j < LUMPS; j++) {
            double u = j / (double) (LUMPS - 1), v = 1 - u;
            double[] p = new double[3];
            for (int q = 0; q < 3; q++) {
                p[q] = v * v * v * r[q] + 3 * v * v * u * p1[q] + 3 * v * u * u * p2[q] + u * u * u * head[q];
            }
            boolean hood = j >= LUMPS - HOOD;
            double size = (hood ? 0.27 + 0.03 * (LUMPS - 1 - j == 1 ? 1 : 0) : 0.3 - 0.1 * u) * (0.9 + 0.2 * random.nextDouble());
            if (hood) {
                size *= 1 + 0.2 * tell;
            }
            // Risen out of the cup lump by lump; cut through, grown back so from its root (NestSnake#grown).
            double grown = NestHold.smooth((Math.min(risen, cut(first, i) ? NestSnake.grown(first.snakeCut[i], now) : 1)
                    * (LUMPS + 3) - j) / 3);
            int lookOf = hood && tell > 0.4 ? 2 : random.nextDouble() < 0.12 ? 1 : 0;
            out.add(new double[]{p[0], p[1], p[2], size * grown, random.nextFloat() * 6.283, (random.nextFloat() - 0.5) * 0.7,
                    random.nextFloat() * 6.283, lookOf, u});
        }
        return out;
    }

    private static double[] lerp(double[] a, double[] b, double k) {
        return new double[]{a[0] + (b[0] - a[0]) * k, a[1] + (b[1] - a[1]) * k, a[2] + (b[2] - a[2]) * k};
    }

    private static double sq(double x) {
        return x * x;
    }

    /** The snakes of the nest of {@code first} as they stand now, those cut torn into limp pieces once ({@link NestHold#tearSnake}). Quads. */
    static int draw(VertexConsumer out, PoseStack pose, ClientLevel level, WorldLairClient.Known known, LairNests.Nest first,
                    Vec3 cam, double now) {
        int quads = 0;
        for (int i = 0; i < NestSnake.SNAKES; i++) {
            List<double[]> lumps = lumps(level, known, first, i, now);
            if (lumps.isEmpty()) {
                continue;
            }
            if (cut(first, i)) {
                long torn = first.snakeCut[i] != Long.MIN_VALUE ? first.snakeCut[i] : first.opened;
                // Once a cut, while it still stands (risen: its nest's death shuts the cup as it tears them): its two pieces fall.
                if (torn != Long.MIN_VALUE && first.snakeTorn[i] != torn) {
                    first.snakeTorn[i] = torn;
                    NestHold.tearSnake(known, first, i, wholeLumps(level, known, first, i, now), now);
                }
                if (NestSnake.grown(first.snakeCut[i], now) <= 0) {
                    continue;
                }
                for (double[] l : lumps) { // growing back out of the cup from its root
                    quads += NestHold.lump(out, pose, level, l, l[3], (int) l[7], cam);
                }
                continue;
            }
            int hits = NestDrag.hits(first.snakeHits, i);
            double jolt = first.snakeHitSeen[i] < 0 ? 0 : 0.08 * Math.max(0, 1 - (now - first.snakeHitSeen[i]) / 6);
            for (double[] l : lumps) {
                double gash = Math.exp(-sq((l[8] - 0.5) / 0.08));
                double size = l[3] * (1 - 0.45 * gash * hits / NestDrag.THROUGH);
                l[0] += jolt * gash * Math.sin(now * 2.1 + i);
                l[1] += jolt * gash * 0.5;
                int look = gash * hits > NestDrag.THROUGH * 0.3 ? 1 : (int) l[7];
                quads += NestHold.lump(out, pose, level, l, size, look, cam);
            }
        }
        return quads;
    }

    /** The lumps of snake {@code i} as they stood whole (for its pieces as it is cut through): {@link #lumps} grown full. */
    private static List<double[]> wholeLumps(ClientLevel level, WorldLairClient.Known known, LairNests.Nest first, int i,
                                             double now) {
        long cut = first.snakeCut[i];
        first.snakeCut[i] = Long.MIN_VALUE; // drawn as it stood
        int hits = first.snakeHits;
        first.snakeHits = NestDrag.hits(hits, i, 0);
        try {
            return lumps(level, known, first, i, now);
        } finally {
            first.snakeCut[i] = cut;
            first.snakeHits = hits;
        }
    }

    /**
     * The snake of {@code first}'s nest the line from {@code eye} along {@code look} meets first within {@code reach}:
     * {i, distance, 1 if it meets its head (the hood's lumps, lit in its tell) else 0}, or null.
     */
    static double[] aim(ClientLevel level, WorldLairClient.Known known, LairNests.Nest first, Vec3 eye, Vec3 look, double reach,
                        double now) {
        double[] best = null;
        for (int i = 0; i < NestSnake.SNAKES; i++) {
            if (cut(first, i)) {
                continue;
            }
            List<double[]> lumps = lumps(level, known, first, i, now);
            for (int j = 0; j < lumps.size(); j++) {
                double[] l = lumps.get(j);
                if (l[3] < 0.05) {
                    continue;
                }
                double t = NestHold.along(eye, look, l[0], l[1], l[2], Math.max(0.25, l[3] * 1.6));
                if (t >= 0 && t <= reach && (best == null || t < best[1])) {
                    best = new double[]{i, t, j >= LUMPS - HOOD - 1 ? 1 : 0};
                }
            }
        }
        return best;
    }

}
