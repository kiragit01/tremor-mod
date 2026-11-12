package tremor.entity;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.FloatTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.network.PacketDistributor;
import tremor.config.TremorConfig;
import tremor.core.behavior.PoliceRules;
import tremor.core.math.Vec3;
import tremor.core.shape.BumpParams;
import tremor.network.TremorStatePayload;
import tremor.world.LevelVoxelView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.UUID;

/**
 * How a sleuth looks and moves: mocks to choose from (the user, 2026-11-12: the grains of dust do not read at all, a
 * player cannot tell what or who they are), switched for all of them by {@code /tremor sleuths look <kind>}. What they
 * do stays the same in every look ({@link Sleuths}); only this changes. All drawn by the server with what the game
 * already has: phantom bumps as the listeners are drawn, block displays, the vanilla breaking cracks. Every number
 * provisional.
 */
final class SleuthLook {
    enum Kind {
        /**
         * The user's own (his drawing, 2026-11-12): the floor's top face bulging in texel cuboids on the block's grid, a
         * small ragged mound with loose lumps beside it, textured from the floor itself (drawn by the clients,
         * {@code tremor.client.render.SleuthRenderer}).
         */
        PIXEL,
        /** The first look: a grain or two of the floor block kicked up now and then. */
        DUST,
        /** A dark ragged spot under the floor: black dabs on the 16-texel grid of the blocks it passes, healing behind. */
        STAIN,
        /** A thin column of a phantom copy of the floor poking up as it goes; it stops now and then and sniffs. */
        FEELER,
        /** A tiny low bump in short jerky dashes with pauses, like a mouse, unlike a tremor's smooth crawl. */
        SCURRIER,
        /** The vanilla breaking cracks on the floor block over it, deepest there, healing behind. */
        CRACK,
        /** A mole's ridge: a line of the floor lifted a quarter of a block, settling behind it. */
        RIDGE,
        /** A stain that pokes a feeler up when it stops. */
        MIX;

        String id() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    /** The look of every sleuth now. */
    static Kind kind = Kind.PIXEL;

    /** A scurrier dashes this many times its pace... */
    static final double DASH = 3.5;
    /** The stain: its dabs fall this far from its middle at most (blocks), live this long, grow and fade this fast. */
    static final double STAIN_RADIUS = 0.6;
    static final int DAB_LIFE = 22, DAB_GROW = 3, DAB_FADE = 6;
    /** A crack fades a stage every this many ticks. */
    static final int CRACK_FADE = 3;
    /** The bumps of the bumpy looks: their whole height, then their lengths (front, back, side). */
    private static final BumpParams D = BumpParams.defaults();
    static final BumpParams FEELER_SHAPE = new BumpParams(1.7, 0.32, 0.32, 0.32, D.trailLag(), D.trailSigma(), 0, 0);
    static final BumpParams SCURRIER_SHAPE = new BumpParams(0.5, 0.5, 0.6, 0.45, D.trailLag(), D.trailSigma(), 0, 0.1);
    static final BumpParams RIDGE_SHAPE = new BumpParams(0.25, 0.5, 2.6, 0.42, D.trailLag(), D.trailSigma(), 0, 0);

    /** A dab of a stain: a flat black block display on the top of a floor block. */
    private static final class Dab {
        final Display.BlockDisplay shown;
        final float x, z, size;
        final long born;
        boolean grown, fading;

        Dab(Display.BlockDisplay shown, float x, float z, float size, long born) {
            this.shown = shown;
            this.x = x;
            this.z = z;
            this.size = size;
            this.born = born;
        }
    }

    /** A bump of a sleuth that is gone, sinking. */
    private record Fade(int instance, BumpParams shape, Vec3 at, double[] amplitude, Set<UUID> told) {
    }

    private static final Map<ServerLevel, List<Dab>> DABS = new HashMap<>();
    private static final Map<ServerLevel, Map<BlockPos, Integer>> CRACKS = new HashMap<>();
    private static final Map<ServerLevel, List<Fade>> FADES = new HashMap<>();

    private int moving = 1, paused;
    private double sniff;
    private int bump;
    private Kind bumpKind;
    private double amplitude;
    private boolean synced;
    private final Set<UUID> told = new HashSet<>();
    private double lastX = Double.NaN, lastZ;
    private long dustAt;
    /** The pixel look: the instance the clients know it by (0 while none), and its seed. */
    private int pixel;
    private long pixelSeed;

    /** This tick of its look; returns the share of its pace it crawls at now (0: it stands). */
    double tick(ServerLevel level, PoliceRules.Dust d, SplittableRandom random, long now) {
        double pace = pace(random);
        boolean pixelly = kind == Kind.PIXEL;
        if (!pixelly && pixel != 0) {
            pixelGone(level, d, now);
        }
        switch (kind) {
            case PIXEL -> {
                if (pixel == 0) {
                    pixel = MinorIds.next();
                    pixelSeed = random.nextLong();
                }
                // A crumb of its floor now and then while it moves (the user, 2026-11-13: a few, as before), none still.
                boolean moved = !Double.isNaN(lastX) && Math.hypot(d.x() - lastX, d.z() - lastZ) > 0.01;
                if (moved && now >= dustAt) {
                    dustAt = now + 5 + random.nextInt(8);
                    crumb(level, d, random);
                }
                if (now % 2 == 0) {
                    sendPixel(level, d, new tremor.network.TremorSleuthPayload(pixel, true, now, (float) d.x(),
                            (float) d.z(), d.floor(), (float) d.heading(), pixelSeed, 4));
                }
            }
            case DUST -> {
                if (now >= dustAt) {
                    dustAt = now + 3 + random.nextInt(4);
                    puff(level, d, 1 + random.nextInt(2));
                }
            }
            case STAIN -> stain(level, d, random, now);
            case CRACK -> crack(level, d, random);
            case MIX -> {
                if (paused == 0) {
                    stain(level, d, random, now);
                }
            }
            default -> {
            }
        }
        double target = switch (kind) {
            case FEELER -> paused > 0 ? 0.9 + 0.8 * Math.abs(Math.sin(sniff)) : 0.6;
            case SCURRIER -> moving > 0 ? 0.5 : 0.35;
            case RIDGE -> 0.25;
            case MIX -> paused > 0 ? 0.5 + 0.9 * Math.abs(Math.sin(sniff)) : 0;
            default -> 0;
        };
        sniff = paused > 0 ? sniff + 0.22 : 0;
        amplitude += (target - amplitude) * 0.3;
        drawBump(level, d, now);
        return pace;
    }

    /** It is gone (went off, its time is up, the look changed): its bump sinks; its dabs and cracks heal by themselves. */
    void gone(ServerLevel level, PoliceRules.Dust d) {
        if (pixel != 0) {
            pixelGone(level, d, level.getGameTime());
        }
        if (bump != 0) {
            FADES.computeIfAbsent(level, key -> new ArrayList<>()).add(new Fade(bump, shape(bumpKind),
                    new Vec3(d.x(), d.floor() + 0.5, d.z()), new double[]{amplitude}, told));
            bump = 0;
        }
        amplitude = 0;
    }

    /** Each tick, sleuths or not: dabs grow and fade, cracks heal, the bumps of sleuths gone sink. */
    static void tickWorld(ServerLevel level, long now) {
        List<Dab> dabs = DABS.get(level);
        if (dabs != null) {
            dabs.removeIf(dab -> tickDab(dab, now));
        }
        Map<BlockPos, Integer> cracks = CRACKS.get(level);
        if (cracks != null && now % CRACK_FADE == 0) {
            cracks.entrySet().removeIf(e -> {
                int stage = e.getValue() - 1;
                level.destroyBlockProgress(crackId(e.getKey()), e.getKey(), stage);
                e.setValue(stage);
                return stage < 0;
            });
        }
        List<Fade> fades = FADES.get(level);
        if (fades != null) {
            fades.removeIf(f -> {
                f.amplitude[0] *= 0.7;
                if (f.amplitude[0] < 0.02) {
                    PacketDistributor.sendToPlayersInDimension(level, TremorStatePayload.absent(f.instance, now));
                    return true;
                }
                Listeners.sync(level, f.instance, f.shape, f.at, Vec3.UNIT_Y, Vec3.UNIT_X, Vec3.ZERO, f.amplitude[0], 0,
                        f.told, now);
                return false;
            });
        }
    }

    /** Takes every dab, crack and sinking bump of {@code level} away at once (it unloads, or the mod is switched off). */
    static void clear(ServerLevel level) {
        List<Dab> dabs = DABS.remove(level);
        if (dabs != null) {
            dabs.forEach(dab -> dab.shown.discard());
        }
        Map<BlockPos, Integer> cracks = CRACKS.remove(level);
        if (cracks != null) {
            cracks.keySet().forEach(pos -> level.destroyBlockProgress(crackId(pos), pos, -1));
        }
        List<Fade> fades = FADES.remove(level);
        if (fades != null) {
            fades.forEach(f -> PacketDistributor.sendToPlayersInDimension(level,
                    TremorStatePayload.absent(f.instance, level.getGameTime())));
        }
    }

    /** Forgets everything (the server stops; the dabs, tagged, do not come back with their chunks). */
    static void clearAll() {
        DABS.clear();
        CRACKS.clear();
        FADES.clear();
    }

    // ---- inside ----

    /** The pixel sleuth is gone for the clients: its mound sinks away there. */
    private void pixelGone(ServerLevel level, PoliceRules.Dust d, long now) {
        sendPixel(level, d, new tremor.network.TremorSleuthPayload(pixel, false, now, (float) d.x(), (float) d.z(),
                d.floor(), 0, pixelSeed, 4));
        pixel = 0;
    }

    /** To the players within the sync range of it. */
    private static void sendPixel(ServerLevel level, PoliceRules.Dust d, tremor.network.TremorSleuthPayload payload) {
        double range = TremorConfig.COMMON.syncRange.get();
        for (net.minecraft.server.level.ServerPlayer player : level.players()) {
            if (player.distanceToSqr(d.x(), d.floor() + 1, d.z()) <= range * range) {
                PacketDistributor.sendToPlayer(player, payload);
            }
        }
    }

    /** Its crawl: smooth, or a scurrier's dashes and pauses, or a feeler's stops to sniff. */
    private double pace(SplittableRandom random) {
        if (kind != Kind.SCURRIER && kind != Kind.FEELER && kind != Kind.MIX) {
            moving = 1;
            paused = 0;
            return 1;
        }
        boolean dashes = kind == Kind.SCURRIER;
        if (moving > 0) {
            if (--moving == 0) {
                paused = dashes ? 10 + random.nextInt(26) : 25 + random.nextInt(26);
            }
            return dashes ? DASH : 1;
        }
        if (paused > 0 && --paused == 0) {
            moving = dashes ? 4 + random.nextInt(8) : 20 + random.nextInt(26);
        }
        return 0;
    }

    private static BumpParams shape(Kind kind) {
        return switch (kind) {
            case SCURRIER -> SCURRIER_SHAPE;
            case RIDGE -> RIDGE_SHAPE;
            default -> FEELER_SHAPE;
        };
    }

    /** The bump of a bumpy look, a bump of its own as the listeners are, made anew when the look changes. */
    private void drawBump(ServerLevel level, PoliceRules.Dust d, long now) {
        boolean bumpy = kind == Kind.FEELER || kind == Kind.SCURRIER || kind == Kind.RIDGE || kind == Kind.MIX;
        if (bump != 0 && bumpKind != kind) {
            gone(level, d);
        }
        Vec3 at = new Vec3(d.x(), d.floor() + 0.5, d.z());
        Vec3 velocity = Double.isNaN(lastX) ? Vec3.ZERO : new Vec3((d.x() - lastX) * 20, 0, (d.z() - lastZ) * 20);
        lastX = d.x();
        lastZ = d.z();
        if (!bumpy || amplitude < 0.01 && bump == 0) {
            return;
        }
        if (bump == 0) {
            bump = MinorIds.next();
            bumpKind = kind;
            told.clear();
            synced = false;
        }
        if (!synced || now % TremorConfig.COMMON.syncInterval.get() == 0) {
            synced = true;
            Vec3 forward = new Vec3(Math.cos(d.heading()), 0, Math.sin(d.heading()));
            Listeners.sync(level, bump, shape(kind), at, Vec3.UNIT_Y, forward, velocity, amplitude, 0, told, now);
        }
    }

    /** A dab or so of its stain at its head, on the 16-texel grid of the floor there. */
    private static void stain(ServerLevel level, PoliceRules.Dust d, SplittableRandom random, long now) {
        if (random.nextInt(5) == 0) {
            return;
        }
        double r = STAIN_RADIUS * Math.sqrt(random.nextDouble()), a = random.nextDouble() * Math.PI * 2;
        double x = d.x() + Math.cos(a) * r, z = d.z() + Math.sin(a) * r;
        int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
        int by = PoliceRules.floor(new LevelVoxelView(level), bx, d.floor(), bz, 1, 1);
        if (by == Integer.MIN_VALUE) {
            return;
        }
        int size = 1 + random.nextInt(3);
        float px = Math.min(16 - size, (int) Math.floor((x - bx) * 16)) / 16f;
        float pz = Math.min(16 - size, (int) Math.floor((z - bz) * 16)) / 16f;
        Display.BlockDisplay shown = new Display.BlockDisplay(EntityType.BLOCK_DISPLAY, level);
        shown.setPos(bx, by, bz);
        CompoundTag tag = shown.saveWithoutId(new CompoundTag());
        tag.put("block_state", NbtUtils.writeBlockState(Blocks.BLACK_CONCRETE.defaultBlockState()));
        tag.put("transformation", transformation(px, pz, 0.001f));
        shown.load(tag);
        level.addFreshEntity(shown);
        shown.addTag(Devour.TAG); // a dab saved with its chunk does not come back
        DABS.computeIfAbsent(level, key -> new ArrayList<>()).add(new Dab(shown, px, pz, size / 16f, now));
    }

    /** One tick of a dab: it grows the tick after it came, fades when its time is up; true once it is gone. */
    private static boolean tickDab(Dab dab, long now) {
        if (dab.shown.isRemoved()) {
            return true;
        }
        if (!dab.grown) {
            dab.grown = true;
            resize(dab, dab.size, DAB_GROW);
        } else if (!dab.fading && now - dab.born >= DAB_LIFE) {
            dab.fading = true;
            resize(dab, 0.001f, DAB_FADE);
        } else if (dab.fading && now - dab.born >= DAB_LIFE + DAB_FADE + 1) {
            dab.shown.discard();
            return true;
        }
        return false;
    }

    private static void resize(Dab dab, float size, int ticks) {
        CompoundTag tag = dab.shown.saveWithoutId(new CompoundTag());
        tag.put("transformation", transformation(dab.x, dab.z, size));
        tag.putInt("interpolation_duration", ticks);
        tag.putInt("start_interpolation", 0);
        dab.shown.load(tag);
    }

    /** A flat square {@code size} across at {@code (x, z)} of its block, just over the block's top. */
    private static CompoundTag transformation(float x, float z, float size) {
        CompoundTag t = new CompoundTag();
        t.put("translation", floats(x, 1.001f, z));
        t.put("left_rotation", floats(0, 0, 0, 1));
        t.put("right_rotation", floats(0, 0, 0, 1));
        t.put("scale", floats(size, 0.004f, size));
        return t;
    }

    private static ListTag floats(float... values) {
        ListTag list = new ListTag();
        for (float v : values) {
            list.add(FloatTag.valueOf(v));
        }
        return list;
    }

    /** The block it is under cracked deepest, now and then one beside it less: they heal over a few seconds. */
    private static void crack(ServerLevel level, PoliceRules.Dust d, SplittableRandom random) {
        BlockPos under = BlockPos.containing(d.x(), d.floor(), d.z());
        crackAt(level, under, 9);
        if (random.nextInt(4) == 0) {
            crackAt(level, under.offset(random.nextInt(3) - 1, 0, random.nextInt(3) - 1), 3 + random.nextInt(4));
        }
    }

    private static void crackAt(ServerLevel level, BlockPos pos, int stage) {
        Map<BlockPos, Integer> cracks = CRACKS.computeIfAbsent(level, key -> new HashMap<>());
        Integer had = cracks.get(pos);
        if ((had == null || had < stage) && !level.getBlockState(pos).isAir()) {
            cracks.put(pos.immutable(), stage);
            level.destroyBlockProgress(crackId(pos), pos, stage);
        }
    }

    /** One breaker per cracked block (the client keeps one crack per breaker); never a player's id. */
    private static int crackId(BlockPos pos) {
        return -1 - Math.floorMod(Long.hashCode(pos.asLong()), 1 << 30);
    }

    /** One small crumb of its floor block thrown up somewhere on its mound (about a third of a block round it). */
    private static void crumb(ServerLevel level, PoliceRules.Dust d, SplittableRandom random) {
        double x = d.x() + (random.nextDouble() - 0.5) * 0.6, z = d.z() + (random.nextDouble() - 0.5) * 0.6;
        BlockState floor = level.getBlockState(BlockPos.containing(x, d.floor(), z));
        if (!floor.isAir()) {
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, floor), x, d.floor() + 1.1, z, 1, 0.02,
                    0.01, 0.02, 0.02);
        }
    }

    /** Dust of its floor block kicked up at its point, {@code count} grains. */
    static void puff(ServerLevel level, PoliceRules.Dust d, int count) {
        BlockState floor = level.getBlockState(BlockPos.containing(d.x(), d.floor(), d.z()));
        if (floor.isAir()) {
            return;
        }
        double spread = count > 4 ? 0.25 : 0.06;
        level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, floor), d.x(), d.floor() + 1.05, d.z(),
                count, spread, 0.02, spread, count > 4 ? 0.15 : 0.04);
    }
}
