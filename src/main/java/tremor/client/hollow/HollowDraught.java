package tremor.client.hollow;

import net.minecraft.client.Minecraft;
import net.minecraft.client.ParticleStatus;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraftforge.event.TickEvent;
import tremor.network.TremorHollowDraughtPayload;
import tremor.network.TremorHollowStatePayload;
import tremor.sound.TremorSounds;

import java.util.List;

/**
 * The draught toward the escape tunnel of the hollow: near its mouth the dust of the hollow is drawn into it, slow out
 * in the open and quicker as it is drawn in, and on along the first blocks of the tunnel until it is gone in the dark;
 * and from the mouth comes a faint sound of moving air. Each mote goes its own wavering way, at its own place across
 * the way and over the floor, and the draught comes in uneven gusts and lulls, so the dust crowds toward the mouth
 * from all its open side, thicker near it, and fills the tunnel's width and height: never one neat line (the owner,
 * 2026-12-05: «все частицы в такую ровную линию собираются, и это не так круто»). Only within {@value #REACH} blocks
 * of the mouth: the tunnel is found by a player who looks, it is not shown from afar. The motes are pale specks of two
 * pixels lit only by the light where they are: the world's, and the heart's light when a beat's band runs along the
 * floor under them ({@link HollowPulseFloor#glow}), so in the dark they show as the beats pass. They fade in and out.
 * Off with {@code hollowSigns} off; fewer with the particle setting lower. Main thread only.
 */
public final class HollowDraught {
    /** Blocks from the mouth within which the draught is seen and heard. */
    static final double REACH = 9;
    /** Motes a tick at full particles, the player at the mouth, the draught at its usual pull; fewer farther off. */
    static final double RATE = 0.7;
    /** Motes start this near the mouth (blocks), at most, on its open side; more of them nearer. */
    static final double SPREAD = 5;
    /** How far off the middle of the tunnel a mote is drawn across it, at most (blocks; the tunnel is one wide). */
    static final double ACROSS = 0.4;

    private static int event;
    private static List<BlockPos> cells = List.of();
    private static Air air;
    /** The draught's strength now, 1 on the whole: it swells in gusts and dies down in lulls, at uneven times. */
    private static double gust = 1;
    private static double gustTo = 1;
    private static int gustLeft;

    private HollowDraught() {
    }

    public static void accept(TremorHollowDraughtPayload payload) {
        event = payload.event();
        cells = payload.cells();
    }

    public static void onClientTick(TickEvent.ClientTickEvent tick) {
        if (tick.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        LocalPlayer player = mc.player;
        TremorHollowStatePayload state = ClientHollow.state();
        boolean live = level != null && player != null && state != null && state.event() == event
                && cells.size() >= 3 && HollowPaths.on() && !mc.isPaused();
        BlockPos mouth = live ? cells.get(0) : null;
        double distance = live ? Math.sqrt(player.distanceToSqr(mouth.getX() + 0.5, mouth.getY() + 1,
                mouth.getZ() + 0.5)) : Double.MAX_VALUE;
        if (air != null && (air.isStopped() || air.level != level)) {
            air = null;
        }
        if (air == null && live && distance < REACH * 1.5) {
            air = new Air(level, mouth);
            mc.getSoundManager().play(air);
        }
        if (air != null) {
            air.target = live && air.mouth.equals(mouth) ? Math.max(0, 1 - distance / (REACH * 1.5)) : 0;
        }
        if (!live || distance > REACH) {
            return;
        }
        ParticleStatus setting = mc.options.particles().get();
        double share = setting == ParticleStatus.ALL ? 1 : setting == ParticleStatus.DECREASED ? 0.5 : 0;
        RandomSource random = level.random;
        if (--gustLeft <= 0) { // the next lull, steady draw or gust, held for an uneven while
            double roll = random.nextDouble();
            gustTo = roll < 0.25 ? 0.3 + random.nextDouble() * 0.3
                    : roll < 0.7 ? 0.8 + random.nextDouble() * 0.4 : 1.4 + random.nextDouble() * 0.5;
            gustLeft = 15 + random.nextInt(50);
        }
        gust += (gustTo - gust) * 0.07;
        // A gust brings a puff of dust, a lull only a few motes.
        double expected = RATE * share * gust * (0.4 + 0.6 * (1 - distance / REACH));
        int count = (int) Math.floor(expected + random.nextDouble());
        // Out of the tunnel: from the third cell in to the mouth, on the level.
        BlockPos in = cells.get(2);
        double outX = mouth.getX() - in.getX(), outZ = mouth.getZ() - in.getZ();
        double len = Math.max(1e-6, Math.sqrt(outX * outX + outZ * outZ));
        outX /= len;
        outZ /= len;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int i = 0; i < count; i++) {
            double angle = (random.nextDouble() * 2 - 1) * 1.3;
            double r = 1.2 + Math.pow(random.nextDouble(), 1.6) * (SPREAD - 1.2); // thicker near the mouth
            double cos = Math.cos(angle), sin = Math.sin(angle);
            double x = mouth.getX() + 0.5 + (outX * cos - outZ * sin) * r;
            double z = mouth.getZ() + 0.5 + (outZ * cos + outX * sin) * r;
            double y = mouth.getY() + 0.15 + random.nextDouble() * 1.7;
            pos.set(Mth.floor(x), Mth.floor(y), Mth.floor(z));
            if (level.getBlockState(pos).getCollisionShape(level, pos).isEmpty()) {
                mc.particleEngine.add(new Mote(level, x, y, z, cells, random));
            }
        }
    }

    /**
     * A mote of the hollow's dust caught in the draught: drawn toward the mouth, then from cell to cell along the
     * tunnel, quicker the nearer it is drawn in and in a gust; each at its own place across the way and over the floor,
     * which sways slowly, and out in the open its way swings to and fro; gone a few cells in.
     */
    private static final class Mote extends TextureSheetParticle {
        private final List<BlockPos> path;
        /** Its own place across the way and over the floor, and its own pace in the draught. */
        private final double side;
        private final double rise;
        private final double pace;
        /** Its own slow swings: phases (radians) and rates (radians a tick), out of step with every other mote's. */
        private final double p1, p2, p3;
        private final double w1, w2, w3;
        private final float peak;
        private final float grey;
        /** Its height over the floor now. */
        private double over;
        private double glow;
        private int next;
        private double speed;
        private boolean leaving;
        private int leftAt;

        Mote(ClientLevel level, double x, double y, double z, List<BlockPos> path, RandomSource random) {
            super(level, x, y, z);
            setSprite(((TextureAtlas) Minecraft.getInstance().getTextureManager()
                    .getTexture(TextureAtlas.LOCATION_PARTICLES))
                    .getSprite(new ResourceLocation("generic_0")));
            this.path = path;
            rise = y - path.get(0).getY();
            over = rise;
            side = (random.nextDouble() * 2 - 1) * 0.26;
            pace = 0.75 + random.nextDouble() * 0.55;
            p1 = random.nextDouble() * Math.PI * 2;
            p2 = random.nextDouble() * Math.PI * 2;
            p3 = random.nextDouble() * Math.PI * 2;
            w1 = 0.04 + random.nextDouble() * 0.08;
            w2 = 0.04 + random.nextDouble() * 0.08;
            w3 = 0.04 + random.nextDouble() * 0.08;
            lifetime = 400;
            // Two pixels, pale: a mote of the hollow's dust has only the light that is really there to be seen by.
            quadSize = 0.055f + random.nextFloat() * 0.012f;
            grey = 0.82f + random.nextFloat() * 0.1f;
            setColor(grey, grey * 0.96f, grey * 0.9f);
            peak = 0.55f + random.nextFloat() * 0.3f;
            alpha = 0;
            speed = 0.015 + random.nextDouble() * 0.01;
            friction = 1;
            gravity = 0;
            hasPhysics = false;
        }

        @Override
        public void tick() {
            if (!leaving) {
                // Where it is drawn to: the next cell, at its own swaying place across the tunnel there (square to
                // the way the tunnel goes) and over its floor.
                double across = Mth.clamp(side + 0.12 * Math.sin(w1 * age + p1) + 0.05 * Math.sin(w2 * 2.7 * age + p2),
                        -ACROSS, ACROSS);
                over = Mth.clamp(rise + 0.2 * Math.sin(w2 * age + p3) + 0.07 * Math.sin(w3 * 2.3 * age + p1),
                        0.12, 1.85);
                BlockPos to = path.get(next);
                int k = Math.min(next, path.size() - 2);
                double alongX = path.get(k + 1).getX() - path.get(k).getX();
                double alongZ = path.get(k + 1).getZ() - path.get(k).getZ();
                double along = Math.max(1e-6, Math.sqrt(alongX * alongX + alongZ * alongZ));
                double tx = to.getX() + 0.5 - alongZ / along * across - x, ty = to.getY() + over - y;
                double tz = to.getZ() + 0.5 + alongX / along * across - z;
                double d = Math.sqrt(tx * tx + ty * ty + tz * tz);
                if (d < 0.6) {
                    next++;
                    if (next >= path.size() || next > 5) {
                        leaving = true;
                        leftAt = age;
                    }
                } else {
                    // The pull grows as it nears the mouth and in the tunnel, and with the draught's gusts.
                    double pull = (next > 0 ? 0.11 : 0.015 + 0.06 / Math.max(1, d)) * pace * (0.45 + 0.55 * gust);
                    speed += (pull - speed) * 0.08;
                    // Out in the open its way swings to and fro, less as it nears the mouth, so that it gets in.
                    double swing = next > 0 ? 0
                            : (0.55 * Math.sin(w3 * age + p2) + 0.25 * Math.sin(w1 * 3.1 * age + p3))
                            * Mth.clamp((d - 0.7) / 2.5, 0, 1);
                    double cos = Math.cos(swing), sin = Math.sin(swing), hx = tx / d, hz = tz / d;
                    xd = (hx * cos - hz * sin) * speed + (random.nextDouble() - 0.5) * 0.01;
                    yd = ty / d * speed + (random.nextDouble() - 0.5) * 0.006;
                    zd = (hz * cos + hx * sin) * speed + (random.nextDouble() - 0.5) * 0.01;
                }
            }
            if (leaving && age - leftAt > 12) {
                remove();
            }
            super.tick();
            // The heart's light caught as a beat's band passes under it: it reddens with it, then pales again.
            glow = HollowPulseFloor.glow(x, y - over + 0.5, z, level.getGameTime());
            setColor((float) (grey + (0.86 - grey) * glow), (float) (grey * 0.96 * (1 - 0.75 * glow)),
                    (float) (grey * 0.9 * (1 - 0.7 * glow)));
            float in = Math.min(1, age / 10f);
            float out = leaving ? Math.max(0, 1 - (age - leftAt) / 12f) : 1;
            float end = Math.min(1, (lifetime - age) / 12f); // one too slow to get in fades too, never cut off
            alpha = peak * in * Math.min(out, end);
        }

        @Override
        protected int getLightColor(float partialTick) {
            // Only light that is there: the world's where it floats, and the heart's when a beat's band runs under it.
            int light = super.getLightColor(partialTick);
            int heart = (int) Math.round(15 * glow) << 4;
            return (light & 0xFFFF0000) | Math.max(light & 0xFFFF, heart);
        }

        @Override
        public ParticleRenderType getRenderType() {
            return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT;
        }
    }

    /** The faint air from the mouth, a loop that follows how near the player is and dies away without a cut. */
    private static final class Air extends AbstractTickableSoundInstance {
        private final ClientLevel level;
        private final BlockPos mouth;
        private double target;
        private double gain;

        Air(ClientLevel level, BlockPos mouth) {
            super(TremorSounds.DRAUGHT.get(), SoundSource.AMBIENT, SoundInstance.createUnseededRandom());
            this.level = level;
            this.mouth = mouth;
            looping = true;
            delay = 0;
            volume = 0;
            x = mouth.getX() + 0.5;
            y = mouth.getY() + 1;
            z = mouth.getZ() + 0.5;
        }

        @Override
        public void tick() {
            gain += (target - gain) * 0.05;
            volume = (float) (0.35 * gain);
            if (target == 0 && gain < 0.005) {
                stop();
            }
        }

        @Override
        public boolean canStartSilent() {
            return true;
        }
    }
}
