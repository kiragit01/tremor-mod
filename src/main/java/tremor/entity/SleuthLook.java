package tremor.entity;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.network.PacketDistributor;
import tremor.config.TremorConfig;
import tremor.core.behavior.PoliceRules;

import java.util.SplittableRandom;

/**
 * How a sleuth looks (the user's own drawing, 2026-11-12): the floor's top face bulging in texel cuboids on the block's
 * grid, a small ragged mound with loose lumps beside it, textured from the floor itself (drawn by the clients,
 * {@code tremor.client.render.SleuthRenderer}), and a crumb of its floor now and then while it moves. What it does is
 * {@link Sleuths}'. Every number provisional.
 */
final class SleuthLook {
    /** The instance the clients know it by (0 while none), and its seed. */
    private int pixel;
    private long pixelSeed;
    private double lastX = Double.NaN, lastZ;
    private long dustAt;

    /** This tick of its look; returns the share of its pace it crawls at now (it never stands). */
    double tick(ServerLevel level, PoliceRules.Dust d, SplittableRandom random, long now) {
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
            sendPixel(level, d, new tremor.network.TremorSleuthPayload(pixel, true, now, (float) d.x(), (float) d.z(),
                    d.floor(), (float) d.heading(), pixelSeed, 4));
        }
        lastX = d.x();
        lastZ = d.z();
        return 1;
    }

    /** It is gone (went off, its time is up): its mound sinks away on the clients. */
    void gone(ServerLevel level, PoliceRules.Dust d) {
        if (pixel != 0) {
            sendPixel(level, d, new tremor.network.TremorSleuthPayload(pixel, false, level.getGameTime(), (float) d.x(),
                    (float) d.z(), d.floor(), 0, pixelSeed, 4));
            pixel = 0;
        }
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
