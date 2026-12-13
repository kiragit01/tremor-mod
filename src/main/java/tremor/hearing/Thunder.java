package tremor.hearing;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import net.minecraft.server.level.ServerLevel;
import tremor.config.TremorConfig;

/**
 * A lightning strike is the loudest sound in the world (the owner, 2026-12-10: «Молния становится самым громким звуком
 * в мире: твари в округе идут к месту удара, а пару секунд после раската не слышат шагов»): heard by every tremor
 * within its hearing's reach ({@code hearing.maxDistance}) however the ground carries it, and for
 * {@value SoundRules#THUNDER_DEAF_TICKS} ticks after it no step within that reach of it is heard by a tremor, a nest
 * or a sleeper of a lair, or a listener ({@link SoundRules#deafAfterThunder}). The strikes of the last moments, per
 * level, in memory; server thread only.
 */
public final class Thunder {
    private record Strike(double x, double z, long at) {
    }

    private static final Map<ServerLevel, List<Strike>> STRIKES = new WeakHashMap<>();

    private Thunder() {
    }

    /** Lightning struck at {@code x, z} now. */
    static void struck(ServerLevel level, double x, double z) {
        List<Strike> strikes = STRIKES.computeIfAbsent(level, l -> new ArrayList<>());
        long now = level.getGameTime();
        strikes.removeIf(s -> now - s.at >= SoundRules.THUNDER_DEAF_TICKS || now < s.at);
        strikes.add(new Strike(x, z, now));
    }

    /** Whether a step at {@code x, z} now is lost in the thunder of a strike near it. */
    static boolean deafens(ServerLevel level, double x, double z) {
        List<Strike> strikes = STRIKES.get(level);
        if (strikes == null || strikes.isEmpty()) {
            return false;
        }
        long now = level.getGameTime();
        double reach = TremorConfig.COMMON.hearingMaxDistance.get();
        for (Strike s : strikes) {
            if (SoundRules.deafAfterThunder(now - s.at, Math.hypot(x - s.x, z - s.z), reach)) {
                return true;
            }
        }
        return false;
    }
}
