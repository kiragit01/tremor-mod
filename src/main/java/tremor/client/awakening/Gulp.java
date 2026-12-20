package tremor.client.awakening;

import net.minecraft.client.Minecraft;
import net.minecraft.client.ParticleStatus;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import tremor.core.math.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import tremor.awakening.AwakeningRules;
import tremor.core.shape.AwakeningShape;
import tremor.network.TremorAwakeningPayload;

/**
 * What goes with the gulp of a killing hill ({@code awakening.onCatch} KILL; the owner, 2026-12-20: «по поводу глотка
 * ну хз, можно попробовать окей»), on this client; the hill's own clenching is {@link AwakeningGround}'s
 * ({@link AwakeningShape#gulp}). As it clenches, dust of the place's own block falls off it, with a few crumbs, and
 * the game's own cracks of breaking run over the ground round its foot, deeper with the second clench, and close again
 * as it lets go. The cracks are the game's ({@code destroyBlockProgress}) on the real blocks at its foot: the hill's
 * own blocks are copies, which the game cannot crack.
 */
public final class Gulp {
    /** Cracked blocks round one hill's foot, at most. */
    private static final int CRACKS = 10;
    /** The gulp is over this long (ticks) after its second clench began. */
    private static final int TAIL = 22;

    private Gulp() {
    }

    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || mc.isPaused()) {
            return;
        }
        for (TremorAwakeningPayload state : ClientAwakening.all()) {
            long t = state.gulp() == 0 || state.ambush() ? -1 : level.getGameTime() - state.gulp();
            if (t < 0 || t > AwakeningRules.GULP_SECOND_TICKS + TAIL) {
                continue;
            }
            double clench = Math.max(0, AwakeningShape.gulp(t, AwakeningRules.GULP_SECOND_TICKS));
            boolean second = t >= AwakeningRules.GULP_SECOND_TICKS;
            cracks(level, state, t == AwakeningRules.GULP_SECOND_TICKS + TAIL ? -1
                    : (int) Math.round(clench * (second ? 8 : 5)) - 1);
            if (clench > AwakeningShape.gulp(t - 1, AwakeningRules.GULP_SECOND_TICKS)
                    && mc.options.particles().get() != ParticleStatus.MINIMAL) {
                dust(mc, level, state, second ? 14 : 9);
            }
        }
    }

    /** The ground round the hill's foot cracks to {@code stage} (0..9; -1: whole again), the same blocks each tick. */
    private static void cracks(ClientLevel level, TremorAwakeningPayload state, int stage) {
        RandomSource random = RandomSource.create(state.id() * 7919L + state.gulp());
        Vec3 focus = state.focus();
        for (int i = 0; i < CRACKS; i++) {
            double a = random.nextDouble() * Math.PI * 2, r = 3.6 + random.nextDouble() * 2.2;
            int own = random.nextInt(3); // each a little behind or ahead of the others
            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
            for (int dy = 2; dy >= -3; dy--) {
                pos.set(focus.x() + Math.cos(a) * r, focus.y() + dy, focus.z() + Math.sin(a) * r);
                if (level.getBlockState(pos).isSolidRender(level, pos)
                        && !level.getBlockState(pos.above()).isSolidRender(level, pos.above())) {
                    level.destroyBlockProgress(-(4000 + state.id() * 16 + i), pos.immutable(),
                            stage < 0 ? -1 : Math.min(9, stage - 1 + own));
                    break;
                }
            }
        }
    }

    /** Dust of the place's own block, and a crumb or two, off the hill's sides. */
    private static void dust(Minecraft mc, ClientLevel level, TremorAwakeningPayload state, int count) {
        Vec3 focus = state.focus();
        BlockState ground = level.getBlockState(BlockPos.containing(focus.x(), focus.y() - 0.5, focus.z()));
        if (ground.isAir()) {
            return;
        }
        RandomSource random = level.getRandom();
        double sigma = AwakeningGround.PARAMS.hillSigma(), peak = AwakeningGround.PARAMS.hillHeight();
        for (int i = 0; i < count; i++) {
            double a = random.nextDouble() * Math.PI * 2, r = 0.4 + random.nextDouble() * sigma * 1.1;
            double y = focus.y() + peak * Math.exp(-r * r / (sigma * sigma)) + 0.15 + random.nextDouble() * 0.3;
            if (!level.getBlockState(BlockPos.containing(focus.x() + Math.cos(a) * r, y, focus.z() + Math.sin(a) * r))
                    .isAir()) {
                continue; // a wall or a low roof is there
            }
            mc.particleEngine.createParticle(new BlockParticleOption(i % 5 == 0 ? ParticleTypes.BLOCK
                    : ParticleTypes.FALLING_DUST, ground), focus.x() + Math.cos(a) * r, y, focus.z() + Math.sin(a) * r,
                    0, 0, 0);
        }
    }
}
