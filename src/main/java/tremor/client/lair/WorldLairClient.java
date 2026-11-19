package tremor.client.lair;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.NoopRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import tremor.block.TremorBlocks;
import tremor.client.ClientTremor;
import tremor.config.TremorConfig;
import tremor.core.behavior.Mass;
import tremor.core.behavior.Stage;
import tremor.core.lair.RaidRules;
import tremor.core.math.Vec3;
import tremor.core.shape.BumpFrame;
import tremor.core.shape.BumpParams;
import tremor.lair.LairEntities;
import tremor.lair.MiniTremor;
import tremor.lair.SleeperEntity;
import tremor.network.TremorLairPayload;

/**
 * What a client draws of the lairs in the world ({@code tremor.lair.WorldLairs}) besides their blocks: the bumps of the
 * sleepers and of the small ones in the ground, handed to the hill renderer as bumps of their own (as the shards'
 * mounds are, {@link tremor.client.ShardMounds}), so they are the ground's own blocks rising; the small ones' clumps
 * when they come up ({@link MiniRenderer}); and the nearest lair's stain for the seismograph. Render thread.
 */
public final class WorldLairClient {
    private static final Vec3 UP = new Vec3(0, 1, 0);
    /** A sleeper's breath (seconds a breath) and how much of its height it swings by. */
    private static final double BREATH_SECONDS = 3.6, BREATH = 0.42;
    /** A sleeper asleep and stirred stands this high per square root of its mass (blocks). */
    private static final double ASLEEP = 0.5, STIRRED = 1.25;
    /** Asleep it is this much wider than a tremor's hill of its mass. */
    private static final double SPREAD = 1.3;
    /** A small one's bump in the ground, and how much higher it stands while it is up (blocks). */
    private static final double MINI = 0.42, MINI_UP = 0.5;
    private static final BumpParams MINI_SHAPE = new BumpParams(MINI, 0.75, 1.1, 0.85, 0, 1, 0, 0.06);

    private static final List<Entity> SEEN = new ArrayList<>();
    private static long scanned = Long.MIN_VALUE;
    private static ClientLevel scannedLevel;

    private WorldLairClient() {
    }

    public static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(LairEntities.SLEEPER.get(), NoopRenderer::new);
        event.registerEntityRenderer(LairEntities.MINI_TREMOR.get(), MiniRenderer::new);
    }

    /** The bumps of this frame: every sleeper and small one near the camera (looked for once a tick). */
    public static List<ClientTremor.RenderState> states(ClientLevel level, float partialTick) {
        if (level == null) {
            return List.of();
        }
        long tick = level.getGameTime();
        if (tick != scanned || level != scannedLevel) {
            scanned = tick;
            scannedLevel = level;
            SEEN.clear();
            net.minecraft.world.phys.Vec3 camera = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
            double across = 2 * TremorConfig.CLIENT.deformationDistance();
            SEEN.addAll(level.getEntitiesOfClass(Entity.class, AABB.ofSize(camera, across, across, across),
                    e -> e instanceof SleeperEntity || e instanceof MiniTremor));
        }
        if (SEEN.isEmpty()) {
            return List.of();
        }
        double ticks = tick + partialTick, now = ticks / 20.0;
        List<ClientTremor.RenderState> states = new ArrayList<>(SEEN.size());
        for (Entity e : SEEN) {
            if (e.isRemoved()) {
                continue;
            }
            net.minecraft.world.phys.Vec3 at = e.getPosition(partialTick);
            Vec3 forward = forward(e);
            ClientTremor.RenderState state = e instanceof SleeperEntity s ? sleeper(s, at, forward, ticks, now)
                    : mini((MiniTremor) e, at, forward, partialTick, now);
            if (state != null) {
                states.add(state);
            }
        }
        return states;
    }

    private static Vec3 forward(Entity e) {
        double dx = e.getX() - e.xo, dz = e.getZ() - e.zo, d = Math.hypot(dx, dz);
        return d > 1e-4 ? new Vec3(dx / d, 0, dz / d) : new Vec3(Math.sin(e.getId()), 0, Math.cos(e.getId()));
    }

    private static ClientTremor.RenderState sleeper(SleeperEntity s, net.minecraft.world.phys.Vec3 at, Vec3 forward,
                                                    double ticks, double now) {
        double mass = Math.max(0, s.shownMass);
        if (mass < 0.02) {
            return null;
        }
        double root = Math.sqrt(mass);
        double breath = 1 + BREATH * Math.sin(2 * Math.PI * now / BREATH_SECONDS + s.getId() * 1.7);
        double stir = s.stirred(ticks);
        double height = ASLEEP * root * breath + (STIRRED * root - ASLEEP * root * breath) * stir;
        double risen = s.shownRisen;
        height += (Mass.height(BumpParams.defaults().amplitude(), Math.max(1, mass)) - height) * risen;
        height *= 1 - s.shownSunk;
        if (height < 0.02) {
            return null;
        }
        BumpParams shape = Mass.shape(BumpParams.defaults(), Math.max(1, mass))
                .scaled((SPREAD + (1 - SPREAD) * risen) * Math.min(1, 0.4 + mass))
                .withAmplitude(height);
        return new ClientTremor.RenderState(new BumpFrame(new Vec3(at.x, at.y, at.z), UP, forward), shape,
                Math.max(height, STIRRED * root), now, Integer.MIN_VALUE / 2 + s.getId(), Stage.HUNTING, Double.NaN, null);
    }

    private static ClientTremor.RenderState mini(MiniTremor m, net.minecraft.world.phys.Vec3 at, Vec3 forward,
                                                 float partialTick, double now) {
        double age = m.stateAge() + partialTick;
        double height = MINI * (1 + 0.12 * Math.sin(now * 5 + m.getId()));
        switch (m.state()) {
            case MiniTremor.UP -> height += MINI_UP * up(age);
            case MiniTremor.BURST -> height *= Math.max(0, 1 - age / RaidRules.BURST_TICKS);
            case MiniTremor.SINK -> height *= Math.max(0, 1 - age / MiniTremor.SINK_TICKS);
            default -> height *= Math.min(1, (m.tickCount + partialTick) / 10.0); // it rises out of its sleeper
        }
        if (height < 0.02) {
            return null;
        }
        return new ClientTremor.RenderState(new BumpFrame(new Vec3(at.x, at.y, at.z), UP, forward),
                MINI_SHAPE.withAmplitude(height), MINI + MINI_UP, now, Integer.MIN_VALUE / 2 + m.getId(),
                Stage.HUNTING, Double.NaN, null);
    }

    /** How far up a small one is at {@code age} ticks into its rise, 0..1: up fast, held, down again. */
    static double up(double age) {
        return SleeperEntity.smooth(age / RaidRules.RISE_TICKS)
                * (1 - SleeperEntity.smooth((age - (RaidRules.UP_TICKS - RaidRules.SINK_TICKS)) / RaidRules.SINK_TICKS));
    }

    /**
     * The nearest lair in the world whose stain this client knows, within {@code range} blocks of {@code x, z}:
     * {x, z} of its hole, or null.
     */
    public static double[] nearestLair(ClientLevel level, double x, double z, double range) {
        double[] best = null;
        double bestD = range * range;
        for (LairClient.Seen seen : LairClient.LAIRS.values()) {
            if (seen.level != level || (seen.p.flags() & TremorLairPayload.WORLD) == 0 || seen.p.r1() <= 0) {
                continue;
            }
            double d = (seen.p.x() - x) * (seen.p.x() - x) + (seen.p.z() - z) * (seen.p.z() - z);
            if (d < bestD) {
                bestD = d;
                best = new double[]{seen.p.x(), seen.p.z()};
            }
        }
        return best;
    }

    /**
     * A small one up out of the ground: a solid clump of the ground's blocks and the oil's, each its own size and
     * turn, rising out of the floor, wobbling, sinking back; struck, they fly apart and shrink to nothing.
     */
    static final class MiniRenderer extends EntityRenderer<MiniTremor> {
        private static final int BLOCKS = 7;
        private final BlockRenderDispatcher blocks;

        MiniRenderer(EntityRendererProvider.Context context) {
            super(context);
            blocks = context.getBlockRenderDispatcher();
            shadowRadius = 0;
        }

        @Override
        public void render(MiniTremor mini, float yaw, float partialTick, PoseStack pose, MultiBufferSource buffers,
                           int light) {
            int state = mini.state();
            if (state != MiniTremor.UP && state != MiniTremor.BURST) {
                return;
            }
            float age = mini.stateAge() + partialTick;
            BlockState ground = mini.level().getBlockState(net.minecraft.core.BlockPos.containing(mini.getX(),
                    mini.getY() - 0.5, mini.getZ()));
            BlockState oil = TremorBlocks.OILED_STONE.get().defaultBlockState();
            BlockState flesh = TremorBlocks.LAIR_VEIN.get().defaultBlockState(); // the creature's own, among the ground's
            if (ground.isAir() || !ground.getFluidState().isEmpty()) {
                ground = oil;
            }
            Random random = new Random(mini.getId() * 0x9E3779B97F4A7C15L);
            double up = state == MiniTremor.UP ? up(age) : 1;
            for (int i = 0; i < BLOCKS; i++) {
                double ox = (random.nextDouble() - 0.5) * 0.75, oz = (random.nextDouble() - 0.5) * 0.75;
                double high = random.nextDouble();
                float size = 0.3F + 0.3F * random.nextFloat(), spin = random.nextFloat() * 6.283F,
                        wobble = random.nextFloat() * 6.283F;
                int pick = random.nextInt(7);
                BlockState block = pick < 2 ? flesh : pick < 4 ? oil : ground;
                double x = ox, z = oz, y;
                float scale = size;
                if (state == MiniTremor.UP) {
                    y = -0.75 + up * (0.7 + 0.45 * high) + 0.035 * Math.sin(age * 0.9 + wobble);
                } else {
                    double t = age;
                    x = ox * (1 + 0.5 * t);
                    z = oz * (1 + 0.5 * t);
                    y = 0.35 + 0.45 * high + 0.13 * t - 0.014 * t * t;
                    scale = size * (float) Math.max(0, 1 - t / RaidRules.BURST_TICKS);
                }
                if (scale <= 0.01) {
                    continue;
                }
                pose.pushPose();
                pose.translate(x, y, z);
                pose.mulPose(Axis.YP.rotation(spin + age * 0.04F));
                pose.mulPose(Axis.XP.rotation((float) Math.sin(wobble + age * 0.2) * 0.25F));
                pose.scale(scale, scale, scale);
                pose.translate(-0.5, -0.5, -0.5);
                blocks.renderSingleBlock(block, pose, buffers, light, OverlayTexture.NO_OVERLAY);
                pose.popPose();
            }
        }

        @Override
        public ResourceLocation getTextureLocation(MiniTremor mini) {
            return InventoryMenu.BLOCK_ATLAS;
        }
    }
}
