package tremor.fluid;

import net.minecraftforge.event.TickEvent;
import java.util.Map;
import java.util.WeakHashMap;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.SoundType;

/**
 * What the oil gives off instead of water's splashes, bubbles and sounds (which only water's tag brings): a few black
 * drops when a player steps or lands in it, none when they sink into its deep, nothing while they are under. (There
 * was a puff of drops there: thrown up past the eyes of the one sinking, each drop a block across, it covered their
 * sky in black squares as they went under.) Its steps are the oil's own, played as a block's are ({@link #BED_SOUND});
 * its other sounds are the trial's ({@code tremor.sound.TrialCue}: OIL_GRIP, OIL_PLUNGE, OIL_SINK, OIL_SURFACE). Drawn
 * on each client for the players it sees.
 */
public final class OilEffects {
    /** The oil's bed: mud, pitched low; its step the oil's own ({@code tremor.sound.TrialCue#OIL_STEP}). */
    public static final SoundType BED_SOUND = new SoundType(1.0F, 0.6F, SoundEvents.MUD_BREAK, tremor.sound.TrialCues.OIL_STEP,
            SoundEvents.MUD_PLACE, SoundEvents.MUD_HIT, SoundEvents.MUD_FALL);
    /** How much oil over the feet counts as its deep (blocks). */
    private static final double DEEP = 0.6;

    /** How deep each player stood in the oil the tick before; absent: not in it. */
    private static final Map<Player, Double> DEPTH = new WeakHashMap<>();

    private OilEffects() {
    }

    public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Player player = event.player;
        Level level = player.level();
        if (!level.isClientSide || player.isSpectator()) {
            return;
        }
        double depth = player.getFluidTypeHeight(TremorFluids.OIL_TYPE.get());
        Double before = depth > 0 ? DEPTH.put(player, depth) : DEPTH.remove(player);
        if (depth <= 0 || player.isEyeInFluidType(TremorFluids.OIL_TYPE.get())) {
            return;
        }
        double was = before == null ? 0 : before;
        double fall = -player.getDeltaMovement().y;
        if (was < DEEP && depth >= DEEP && fall > 0.05) {
            // Sinking into its deep: no drops; its sound is the trial's (TrialCue.OIL_GRIP, then OIL_PLUNGE).
        } else if (before == null && fall > 0.2) {
            drops(level, player, 6, 0.25);
        } else if (player.onGround() && player.getDeltaMovement().horizontalDistanceSqr() > 0.001
                && player.tickCount % 5 == 0) {
            drops(level, player, 2, 0.1);
        }
    }

    private static void drops(Level level, Player player, int count, double speed) {
        RandomSource random = player.getRandom();
        for (int i = 0; i < count; i++) {
            double a = random.nextDouble() * Math.PI * 2, r = random.nextDouble() * player.getBbWidth();
            level.addParticle(ParticleTypes.SQUID_INK, player.getX() + Math.cos(a) * r, player.getY() + 0.1,
                    player.getZ() + Math.sin(a) * r, Math.cos(a) * speed * 0.3, speed * (0.4 + random.nextDouble()),
                    Math.sin(a) * speed * 0.3);
        }
    }
}
