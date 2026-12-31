package tremor.hearing;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.Heightmap;
import tremor.config.TremorConfig;
import tremor.core.math.Vec3;
import tremor.hollow.HollowDimension;

/**
 * Rain drums on the ground from everywhere and drowns what else is in it (the owner, 2026-12-31: «при дожде тварь
 * гораздо хуже ведь слышит звуки? если нет, то надо сделать. типа дождь ведь оттовсюду типа звук дает и сбивает всё»).
 * Where it falls on the place a sound goes into the ground or on whoever listens, down to {@value #DEEP} blocks under
 * the ground's top or a roof (leaves are none), {@code hearing.rainFactor} of the sound and of the way it is heard from
 * is left, in a thunderstorm less ({@link SoundRules#underRain}). Snow is silent, a cave below it dry; no weather in the hollow, whose biomes are copies.
 */
final class Rain {
    static final int DEEP = 8;

    private Rain() {
    }

    /** Share of a sound from {@code source} the rain leaves for {@code listener}. */
    static double leaves(ServerLevel level, Vec3 source, Vec3 listener) {
        return level.isRaining() && !HollowDimension.is(level) && (over(level, source) || over(level, listener))
                ? SoundRules.underRain(TremorConfig.COMMON.rainFactor.get(), level.isThundering()) : 1;
    }

    private static boolean over(ServerLevel level, Vec3 at) {
        BlockPos top = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                BlockPos.containing(at.x(), at.y(), at.z()));
        return at.y() > top.getY() - DEEP
                && level.getBiome(top).value().getPrecipitationAt(top) == Biome.Precipitation.RAIN;
    }
}
