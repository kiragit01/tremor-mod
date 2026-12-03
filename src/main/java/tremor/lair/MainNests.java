package tremor.lair;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.stats.Stats;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.gameevent.GameEvent;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.Tags;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import tremor.Tremor;
import tremor.core.lair.LairShape;
import tremor.core.lair.MainNest;
import tremor.core.shape.NestStrand;
import tremor.lair.WorldLairData.Lair;
import tremor.network.TremorNestPayload;

/**
 * The main nests of a sleeping world lair's caves ({@link MainNest}) as the server rules them (the owner, 2026-12-03,
 * on the lead's «лоза идёт на звук»: «звучит интересно и непонятно. в целом можешь пробовать»). Its strands hear as the
 * sleepers do ({@link tremor.core.hearing.Hearing#perceived}), from over its middle, but more keenly ({@link #KEEN})
 * and no farther than {@link #HEARS}, waking nothing: a sound heard sends one strand creeping out over the rock toward
 * it ({@link NestStrand}), a block a second; there it lies listening for {@link #LISTEN} ticks; a new sound sends it on
 * from where its tip is; in the quiet it draws back into the nest. Shears on a face it lies on cut it there
 * ({@link #cut}): the part from the cut to its tip dies and drops lair vine ({@link MainNest#vine}), the rest draws back.
 * Its tip reaching a player takes them by the leg ({@link #grab}): held in place a moment as the oil bog holds one
 * (never moved, nor the camera), and the whole cave wakes: each sleeper of it stirs and lets a small one out at them, as
 * when one hears them; the raid does not begin. One strand out at a time a nest. Only while the lair sleeps.
 */
final class MainNests {
    /**
     * A nest hears a sound perceived at this share of the threshold a sleeper hears at: some three times as keenly
     * (a dropped thing or a footstep from across its cave; a sleeper hears a footstep some 7 blocks off, a thing landing
     * some 11), and none farther than this (blocks).
     */
    static final double KEEN = 0.35, HEARS = 24;
    /** It lies listening where it got to for this long (ticks), and holds a player this long (a second and a half). */
    static final int LISTEN = 120, HOLD = 30;
    /** A player whose middle is this near its tip (blocks, across: the tip under their feet) is taken, and up to this much above or below it. */
    static final double GRAB = 0.5, GRAB_UP = 1.1, GRAB_DOWN = 0.6;
    /** A sound this near where it is sent already sends it nowhere new (it listens on). */
    static final double SAME = 1.5;
    /** It is told now and then while out, for whoever comes near (ticks). */
    static final int TELL_EVERY = 40;
    /** Cut, it hears nothing for this long (ticks): the vine it gave falling by it sends it out no more. */
    static final int CUT_DEAF = 60;

    /** One nest's strand as the server has it. */
    static final class Nest {
        final int cave;
        final int[] at;
        final long seed;
        int phase = MainNest.REST;
        /** How far out its tip is (blocks of way), its way, and the sounds it was sent to ({x, y, z, from} each). */
        double tip;
        NestStrand.Way way;
        final List<int[]> legs = new ArrayList<>();
        /** When it began what it does, the part cut off it last (cut below 0: none), who it holds, when it took hold. */
        long since;
        float cut = -1, cutEnd;
        long cutAt, deafUntil;
        UUID held;
        long holdAt = Long.MIN_VALUE;

        Nest(LairShape shape, long seed, int cave) {
            this.cave = cave;
            at = MainNest.at(shape, cave);
            this.seed = MainNest.seed(seed, cave);
        }
    }

    private MainNests() {
    }

    static void register(IEventBus game) {
        game.addListener(MainNests::onRightClickBlock);
    }

    /** The nests of {@code live}'s caves, the heart's none (null there). */
    static Nest[] nests(Lair lair, WorldLairs.Live live) {
        if (live.nests == null) {
            Nest[] nests = new Nest[live.shape.chambers.size()];
            for (int c = 0; c < nests.length; c++) {
                nests[c] = live.shape.chambers.get(c).heart ? null : new Nest(live.shape, lair.seed, c);
            }
            live.nests = nests;
        }
        return live.nests;
    }

    /** Each tick of a sleeping lair someone is near: each strand on as it goes. */
    static void tick(ServerLevel level, Lair lair, WorldLairs.Live live, long now) {
        for (Nest nest : nests(lair, live)) {
            if (nest == null || nest.phase == MainNest.REST) {
                continue;
            }
            switch (nest.phase) {
                case MainNest.OUT -> {
                    nest.tip = Math.min(nest.way.length(), nest.tip + MainNest.OUT_SPEED);
                    if (nest.tip >= nest.way.length()) {
                        phase(level, lair, nest, MainNest.LIE, now);
                    } else if ((now - nest.since) % 16 == 0) {
                        double[] p = nest.way.point(nest.tip);
                        level.playSound(null, lair.x + p[0], lair.y + p[1], lair.z + p[2],
                                tremor.sound.TremorSounds.CRAWLER_CREEP.get(), SoundSource.HOSTILE, 0.3F, 1.35F);
                    }
                    reaches(level, lair, live, nest, now);
                }
                case MainNest.LIE -> {
                    if (now - nest.since >= LISTEN) {
                        phase(level, lair, nest, MainNest.BACK, now);
                    }
                    reaches(level, lair, live, nest, now);
                }
                case MainNest.BACK -> {
                    nest.tip = Math.max(0, nest.tip - MainNest.BACK_SPEED);
                    if (nest.tip <= 0) {
                        nest.legs.clear();
                        nest.way = null;
                        phase(level, lair, nest, MainNest.REST, now);
                    }
                }
                case MainNest.HOLD -> {
                    ServerPlayer player = level.getPlayerByUUID(nest.held) instanceof ServerPlayer p ? p : null;
                    if (player == null || now - nest.holdAt >= HOLD || player.isDeadOrDying()) {
                        letGo(level, lair, nest, player, now);
                    }
                }
                default -> {
                }
            }
            if (nest.phase != MainNest.REST && (now - nest.since) % TELL_EVERY == TELL_EVERY - 1) {
                tell(level, lair, nest, now);
            }
        }
    }

    /** {@code nest} begins {@code phase} now, its players told. */
    private static void phase(ServerLevel level, Lair lair, Nest nest, int phase, long now) {
        nest.phase = phase;
        nest.since = now;
        tell(level, lair, nest, now);
        WorldLairs.status(level, "worldlair: NEST " + (phase == MainNest.REST ? "REST" : phase == MainNest.OUT ? "OUT"
                : phase == MainNest.LIE ? "LIE" : phase == MainNest.BACK ? "BACK" : "HOLD"));
    }

    /** A lair's sleep is over (its raid began) or nobody is near: its strands let go of whoever they hold. */
    static void drop(ServerLevel level, WorldLairs.Live live) {
        if (live.nests == null) {
            return;
        }
        Lair lair = WorldLairs.lair(level, live.id);
        long now = level.getGameTime();
        for (Nest nest : live.nests) {
            if (nest != null && nest.phase == MainNest.HOLD && level.getPlayerByUUID(nest.held) instanceof ServerPlayer p) {
                tremor.awakening.Root.grip(p, false);
            }
            if (nest != null && nest.phase != MainNest.REST && lair != null) {
                nest.phase = MainNest.BACK; // its clients draw it back in (the server has done with it)
                tell(level, lair, nest, now);
            }
        }
        live.nests = null;
    }

    // ---- hearing ----

    /** Whether a sleeping lair near enough for a sound to matter has a nest (they listen with nothing else near). */
    static boolean listens(WorldLairs.Live live) {
        return live.phase == WorldLairs.Phase.ASLEEP && live.shape != null && live.shape.chambers.size() > 1;
    }

    /**
     * A sound in {@code lair} asleep: a nest that hears it ({@link #KEEN}, {@link #HEARS}) sends its strand toward it
     * (on from where its tip is, if it is out), unless it holds someone, or is already sent there (it listens on), or
     * has gone to {@link MainNest#LEGS} sounds already.
     */
    static void heard(ServerLevel level, Lair lair, WorldLairs.Live live, tremor.hearing.Vibration vibration,
                      tremor.world.LevelVoxelView view, tremor.core.hearing.HearingParams params, long now) {
        tremor.core.math.Vec3 source = vibration.source();
        for (Nest nest : nests(lair, live)) {
            if (nest == null || nest.phase == MainNest.HOLD || nest.legs.size() >= MainNest.LEGS || now < nest.deafUntil) {
                continue;
            }
            tremor.core.math.Vec3 ear = new tremor.core.math.Vec3(lair.x + nest.at[0] + 0.5, lair.y + nest.at[1] + 0.5,
                    lair.z + nest.at[2] + 0.5);
            if (source.distance(ear) > HEARS) {
                continue;
            }
            double heard = tremor.core.hearing.Hearing.perceived(view, source, ear, vibration.loudness(),
                    vibration.footing(), vibration.foliage(view), params);
            if (heard < params.threshold() * KEEN) {
                continue;
            }
            int[] to = target(live.shape, source.x() - lair.x, source.y() - lair.y, source.z() - lair.z);
            if (!nest.legs.isEmpty()) {
                int[] last = nest.legs.get(nest.legs.size() - 1);
                if (Math.hypot(last[0] - to[0], last[2] - to[2]) < SAME && Math.abs(last[1] - to[1]) <= 1) {
                    if (nest.phase == MainNest.LIE) {
                        nest.since = now; // it listens on
                    }
                    continue;
                }
            }
            int from = nest.way == null ? 0 : nest.way.index(nest.tip);
            nest.legs.add(new int[]{to[0], to[1], to[2], from});
            long began = System.nanoTime();
            nest.way = MainNest.way(live.shape::air, nest.at, legs(nest), nest.seed);
            double ms = (System.nanoTime() - began) / 1e6;
            phase(level, lair, nest, MainNest.OUT, now);
            Tremor.LOGGER.info("Lair #{}: the main nest of cave {} hears {} ({} heard, {} its threshold) {} blocks off: "
                            + "its strand creeps out to {} {} {}, {} blocks of way ({} ms)", lair.id, nest.cave + 1, vibration.event(),
                    String.format(Locale.ROOT, "%.3f", heard), String.format(Locale.ROOT, "%.3f", params.threshold() * KEEN),
                    String.format(Locale.ROOT, "%.1f", source.distance(ear)), lair.x + to[0], lair.y + to[1], lair.z + to[2],
                    String.format(Locale.ROOT, "%.1f", nest.way.length()), String.format(Locale.ROOT, "%.2f", ms));
        }
    }

    /** The open cell over the floor where a sound at {@code x, y, z} (from the mouth) is, for a strand to go to. */
    static int[] target(LairShape shape, double x, double y, double z) {
        int cx = (int) Math.floor(x), cy = (int) Math.floor(y), cz = (int) Math.floor(z);
        int floor = shape.floorNear(cx, cy, cz);
        return new int[]{cx, floor == Integer.MIN_VALUE ? cy : floor, cz};
    }

    private static int[] legs(Nest nest) {
        int[] out = new int[4 * nest.legs.size()];
        for (int k = 0; k < nest.legs.size(); k++) {
            System.arraycopy(nest.legs.get(k), 0, out, 4 * k, 4);
        }
        return out;
    }

    // ---- the grab ----

    /** Whether the tip of {@code nest}'s strand has reached a player: it takes them. */
    private static void reaches(ServerLevel level, Lair lair, WorldLairs.Live live, Nest nest, long now) {
        double[] p = nest.way.point(nest.tip);
        double x = lair.x + p[0], y = lair.y + p[1], z = lair.z + p[2];
        for (ServerPlayer player : level.players()) {
            double up = player.getY() - y;
            if (!player.isSpectator() && !player.isCreative() && Math.hypot(player.getX() - x, player.getZ() - z) < GRAB
                    && up < GRAB_UP && up > -GRAB_DOWN) {
                grab(level, lair, live, nest, player, now);
                return;
            }
        }
    }

    /**
     * {@code nest}'s strand takes {@code player} by the leg: held in place ({@link #HOLD} ticks, as the oil bog holds one:
     * never moved, the camera theirs), and the cave wakes: each of its sleepers stirs and lets a small one out at them.
     */
    static void grab(ServerLevel level, Lair lair, WorldLairs.Live live, Nest nest, ServerPlayer player, long now) {
        nest.held = player.getUUID();
        nest.holdAt = now;
        tremor.awakening.Root.grip(player, true);
        double[] p = nest.way.point(nest.tip);
        level.playSound(null, lair.x + p[0], lair.y + p[1], lair.z + p[2], tremor.sound.TremorSounds.PULL.get(),
                SoundSource.HOSTILE, 1.2F, 0.6F);
        level.playSound(null, lair.x + nest.at[0] + 0.5, lair.y + nest.at[1], lair.z + nest.at[2] + 0.5,
                tremor.sound.TremorSounds.RUMBLE.get(), SoundSource.HOSTILE, 1.4F, 0.8F);
        int woke = 0, out = 0;
        for (var e : live.sentries.entrySet()) {
            SleeperEntity s = e.getValue();
            if (s.isRemoved() || live.shape.sleepers.get(e.getKey())[3] != nest.cave) {
                continue;
            }
            s.stir(now);
            woke++;
            if (WorldLairs.roomFor(live, player) && WorldLairs.mini(level, lair, live, s, player, 1) != null) {
                out++;
            }
        }
        phase(level, lair, nest, MainNest.HOLD, now);
        Tremor.LOGGER.info("Lair #{}: the strand of cave {}'s main nest takes {} by the leg at {} {} {}: {} sleepers of "
                        + "the cave stir, {} small ones out", lair.id, nest.cave + 1, player.getGameProfile().getName(),
                (int) Math.floor(player.getX()), (int) Math.floor(player.getY()), (int) Math.floor(player.getZ()), woke, out);
    }

    /** {@code nest} lets go of whoever it held (null: gone): it draws back. */
    private static void letGo(ServerLevel level, Lair lair, Nest nest, ServerPlayer player, long now) {
        if (player != null) {
            tremor.awakening.Root.grip(player, false);
        }
        nest.held = null;
        phase(level, lair, nest, MainNest.BACK, now);
    }

    // ---- the cut ----

    /** Shears on a face a strand lies on cut it there ({@link #cut}). */
    private static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !(event.getEntity() instanceof ServerPlayer player)
                || event.getFace() == null || !event.getItemStack().is(Tags.Items.TOOLS_SHEAR) || player.isSpectator()) {
            return;
        }
        if (cut(level, player, event.getPos(), event.getFace(), event.getHand())) {
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.SUCCESS);
        }
    }

    /**
     * Shears in {@code hand} of {@code player} on face {@code side} of the block at {@code pos}: if a sleeping lair's
     * strand lies there (out of its nest), it is cut where it first comes onto that face: the part from there to its
     * tip dies away (its clients fade it from the cut out) and gives {@link MainNest#vine} lair vine out of the face; the
     * rest draws back into the nest. Whether it cut one.
     */
    static boolean cut(ServerLevel level, ServerPlayer player, BlockPos pos, net.minecraft.core.Direction side,
                       net.minecraft.world.InteractionHand hand) {
        long now = level.getGameTime();
        for (WorldLairs.Live live : WorldLairs.lives(level)) {
            Lair lair = live.phase == WorldLairs.Phase.ASLEEP && live.nests != null ? WorldLairs.lair(level, live.id) : null;
            if (lair == null) {
                continue;
            }
            int x = pos.getX() - lair.x, y = pos.getY() - lair.y, z = pos.getZ() - lair.z;
            for (Nest nest : live.nests) {
                if (nest == null || nest.way == null || nest.phase == MainNest.REST) {
                    continue;
                }
                double arc = nest.way.on(x, y, z, side.ordinal(), nest.tip);
                if (Double.isNaN(arc)) {
                    continue;
                }
                double length = nest.tip - arc;
                int vine = MainNest.vine(length);
                if (vine > 0) {
                    // Off the cut, toward who cut it: cut at the root, out from under the clump.
                    double[] p = nest.way.point(arc);
                    net.minecraft.world.entity.item.ItemEntity item = new net.minecraft.world.entity.item.ItemEntity(level,
                            lair.x + p[0], lair.y + p[1] + 0.15, lair.z + p[2],
                            new ItemStack(tremor.block.TremorBlocks.LAIR_VINE_ITEM.get(), vine));
                    double dx = player.getX() - item.getX(), dz = player.getZ() - item.getZ(), d = Math.max(0.1, Math.hypot(dx, dz));
                    item.setDeltaMovement(dx / d * 0.12, 0.22, dz / d * 0.12);
                    item.setDefaultPickUpDelay();
                    level.addFreshEntity(item);
                }
                ItemStack shears = player.getItemInHand(hand);
                shears.hurtAndBreak(1, player, LivingEntity.getSlotForHand(hand));
                level.playSound(null, pos, SoundEvents.GROWING_PLANT_CROP, SoundSource.BLOCKS, 1.0F, 0.8F);
                level.playSound(null, pos, tremor.sound.TremorSounds.GRIP_TEAR.get(), SoundSource.HOSTILE, 0.6F, 1.4F);
                level.gameEvent(player, GameEvent.SHEAR, pos);
                player.awardStat(Stats.ITEM_USED.get(shears.getItem()));
                player.swing(hand, true);
                nest.cut = (float) arc;
                nest.cutEnd = (float) nest.tip;
                nest.cutAt = now;
                nest.deafUntil = now + CUT_DEAF;
                nest.tip = arc;
                if (nest.phase == MainNest.HOLD) {
                    letGo(level, lair, nest, player.getUUID().equals(nest.held) ? player
                            : level.getPlayerByUUID(nest.held) instanceof ServerPlayer p ? p : null, now);
                } else {
                    phase(level, lair, nest, MainNest.BACK, now);
                }
                Tremor.LOGGER.info("Lair #{}: {} cuts the strand of cave {}'s main nest {} blocks from it at {} {} {} ({}): "
                                + "{} blocks of it cut off, {} vine", lair.id, player.getGameProfile().getName(), nest.cave + 1,
                        String.format(Locale.ROOT, "%.1f", arc), pos.getX(), pos.getY(), pos.getZ(), side,
                        String.format(Locale.ROOT, "%.1f", length), vine);
                WorldLairs.status(level, "worldlair: NEST CUT " + vine);
                return true;
            }
        }
        return false;
    }

    // ---- told ----

    /** What the clients near {@code lair} are told of {@code nest}'s strand now. */
    static void tell(ServerLevel level, Lair lair, Nest nest, long now) {
        float rate = nest.phase == MainNest.OUT ? (float) MainNest.OUT_SPEED
                : nest.phase == MainNest.BACK ? (float) -MainNest.BACK_SPEED : 0;
        TremorNestPayload told = new TremorNestPayload(-1_000_000 - lair.id, nest.cave, nest.phase, (float) nest.tip, now,
                rate, legs(nest), nest.cut, nest.cutEnd, nest.cutAt);
        for (ServerPlayer player : level.players()) {
            if (WorldLairs.about(lair, player.getX(), player.getZ(), WorldLairs.STAIN_TRACK)) {
                PacketDistributor.sendToPlayer(player, told);
            }
        }
    }
}
