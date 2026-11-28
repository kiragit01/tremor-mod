package tremor.client.lair;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import net.minecraft.client.Minecraft;
import net.minecraft.client.ParticleStatus;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.client.event.ViewportEvent;
import tremor.Tremor;
import tremor.core.lair.Avalanche;
import tremor.core.lair.LairShape;
import tremor.sound.TremorSounds;

/**
 * The lair in the world closing behind its runner reads as an avalanche (the owner, 2026-11-21), all on this client,
 * from the front the server tells ({@link WorldLairClient.Known#front}): a rumble coming on with the front, the mod's
 * own deep sounds in layers at uneven gaps, heard from where the front is and the louder the nearer it comes; dust of
 * the ceiling's own block falling from it, and a few crumbs, between the front and the runner and the thicker the
 * nearer the front, none where there is no roof; the view shaking as the front comes within a dozen blocks, the most
 * at the runner's back, as much as the distortion effects setting allows. All of it swells in as the closing sets out
 * and dies away once it stops ({@link Avalanche#ease}). The closing itself (its pace, whom it catches) is the server's.
 */
public final class AvalancheClient {
    /** A front not told of again for this long (ticks) has stopped: its lair was dropped, or its player left. */
    static final int STALE = 10;
    /** The view turns this far off (degrees) at most: the front at the back, the swell full. */
    static final double SHAKE_DEGREES = 1.4;
    /** The shake follows its aim over about this long (s): the tick's steps smoothed out frame by frame. */
    static final double SHAKE_SETTLE = 0.15;
    /** So much dust a tick at the full swell, and crumbs (a share of one a tick). */
    static final double DUST = 7, CRUMBS = 0.6;
    /** Dust falls this far either side of the way's line (blocks): across the tunnel; in the heart's cave, this far round the player. */
    static final double ACROSS = 1.6, CAVE_ACROSS = 6;
    /** Crumbs fall within this far ahead of the front (points of the way): the roof breaking up where it closes. */
    static final double CRUMBS_AHEAD = 3;

    /** 0 to 1, evenly ({@link Avalanche#ease}); what it drives takes it through {@link Avalanche#smooth}. */
    private static double swell;
    /** Where the front was last told (it is heard there as it dies away), and how hard the view should shake. */
    private static double frontX, frontY, frontZ, aimShake, shownShake;
    private static long lastFrame;
    private static final List<Layer> LAYERS = new ArrayList<>();
    /** Ticks to the next clip of each layer. */
    private static final int[] NEXT = new int[Avalanche.Layer.values().length];
    /** For the log: what was started this second, and the counts and costs of this second and of the whole. */
    private static final StringBuilder STARTED = new StringBuilder();
    private static int ticks, dust, crumbs, layers, allDust, allCrumbs, allLayers;
    private static long nanos, worst, allNanos, allWorst;

    private AvalancheClient() {
    }

    /** A client tick: the nearest closing's front, the swell, the rumble's layers and the dust. */
    static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || mc.player == null || mc.isPaused()) {
            return;
        }
        long began = System.nanoTime(), now = level.getGameTime();
        Vec3 eye = mc.player.getEyePosition();
        WorldLairClient.Known closing = null;
        double near = Double.MAX_VALUE;
        for (WorldLairClient.Known known : WorldLairClient.KNOWN.values()) {
            if (known.level != level || known.front <= 0 || now - known.toldAt > STALE) {
                continue;
            }
            double[] f = frontAt(known);
            double d = eye.distanceTo(new Vec3(f[0], f[1], f[2]));
            if (d < near) {
                near = d;
                closing = known;
                frontX = f[0];
                frontY = f[1];
                frontZ = f[2];
            }
        }
        if (closing == null && swell <= 0) {
            return;
        }
        if (swell <= 0) {
            // It sets out: the rumble first, the others a little after, each at its own gap from then on.
            for (Avalanche.Layer kind : Avalanche.Layer.values()) {
                NEXT[kind.ordinal()] = kind == Avalanche.Layer.RUMBLE ? 0 : kind.gap(level.random.nextDouble()) / 2;
            }
        }
        swell = Avalanche.ease(swell, closing != null ? 1 : 0, 0.05);
        double s = Avalanche.smooth(swell), distance = eye.distanceTo(new Vec3(frontX, frontY, frontZ));
        // Crossing the heart cave's floor it closes nothing: no shake from it there, wherever the runner passes it.
        aimShake = closing != null && closing.front < closing.shape().foot ? 0 : s * Avalanche.shake(distance);
        if (closing != null && closing.takenAt != Long.MIN_VALUE) {
            aimShake = Math.max(aimShake, Avalanche.quake((now - closing.takenAt) / 20.0)); // the place shudders once
        }
        rumble(mc, level, closing != null);
        if (closing != null) {
            dust(mc, level, closing, s);
        }
        long took = System.nanoTime() - began;
        nanos += took;
        worst = Math.max(worst, took);
        if (++ticks % 20 == 0 || swell <= 0) {
            log(mc, closing, distance);
        }
        if (swell <= 0) {
            quiet();
        }
    }

    /** Where the closing's front is: on the way, at a walker's middle height; heard from the heart cave's door until it is there. */
    static double[] frontAt(WorldLairClient.Known known) {
        List<double[]> route = known.shape().route;
        double f = Math.min(Math.max(known.front, known.shape().foot), route.size() - 1);
        int i = (int) f;
        double[] a = route.get(i), b = route.get(Math.min(route.size() - 1, i + 1));
        double t = f - i;
        return new double[]{known.x + a[0] + (b[0] - a[0]) * t + 0.5, known.y + a[1] + (b[1] - a[1]) * t + 1,
                known.z + a[2] + (b[2] - a[2]) * t + 0.5};
    }

    /** The layers that have played out are let go; while the closing comes on, each layer's next clip starts in its turn. */
    private static void rumble(Minecraft mc, ClientLevel level, boolean on) {
        LAYERS.removeIf(layer -> layer.isStopped() || !mc.getSoundManager().isActive(layer));
        if (!on) {
            return; // dying away: no new clip; those sounding go down with the swell
        }
        RandomSource random = level.random;
        for (Avalanche.Layer kind : Avalanche.Layer.values()) {
            if (--NEXT[kind.ordinal()] > 0) {
                continue;
            }
            NEXT[kind.ordinal()] = kind.gap(random.nextDouble());
            Layer layer = new Layer(level, kind, random);
            mc.getSoundManager().play(layer);
            LAYERS.add(layer);
            layers++;
            STARTED.append(String.format(Locale.ROOT, "%s%s pitch %.2f volume %.2f at %.1f", STARTED.isEmpty() ? "" : ", ",
                    kind.name().toLowerCase(Locale.ROOT), layer.tone(), layer.loud(), layer.heardFrom()));
        }
    }

    /**
     * Dust of the ceiling falls between the front and the player, thickest at the front: from under a real roof over
     * the lair's air still open (none where the roof is gone, nor once a cell is closed), and now and then a crumb.
     */
    private static void dust(Minecraft mc, ClientLevel level, WorldLairClient.Known known, double s) {
        ParticleStatus setting = mc.options.particles().get();
        double share = setting == ParticleStatus.ALL ? 1 : setting == ParticleStatus.DECREASED ? 0.5 : 0;
        if (share <= 0) {
            return;
        }
        LairShape shape = known.shape();
        RandomSource random = level.random;
        int at = shape.chased(mc.player.getX() - known.x, mc.player.getY() - known.y, mc.player.getZ() - known.z, 6);
        double ahead = at == LairShape.HEART ? known.front : at;
        boolean cave = at == LairShape.HEART; // still by the heart: its own roof sheds dust all round them
        int falls = (int) Math.floor(DUST * s * share + random.nextDouble());
        int all = falls + (random.nextDouble() < CRUMBS * s * share ? 1 : 0);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int k = 0; k < all; k++) {
            boolean crumb = k >= falls;
            double point = Avalanche.dust(known.front, crumb ? Math.min(ahead, known.front + CRUMBS_AHEAD) : ahead,
                    random.nextDouble());
            double[] p = cave && !crumb ? new double[]{mc.player.getX() - known.x - 0.5, mc.player.getY() - known.y,
                    mc.player.getZ() - known.z - 0.5} : shape.route.get((int) Math.min(shape.route.size() - 1, Math.round(point)));
            double across = cave && !crumb ? CAVE_ACROSS : ACROSS;
            int cx = (int) Math.floor(p[0] + 0.5 + (random.nextDouble() * 2 - 1) * across);
            int cz = (int) Math.floor(p[2] + 0.5 + (random.nextDouble() * 2 - 1) * across);
            int roof = shape.roofNear(cx, (int) Math.floor(p[1]), cz);
            if (roof == Integer.MIN_VALUE) {
                continue;
            }
            pos.set(known.x + cx, known.y + roof, known.z + cz);
            BlockState ceiling = level.getBlockState(pos);
            if (!ceiling.isCollisionShapeFullBlock(level, pos) || !level.getBlockState(pos.below()).isAir()) {
                continue;
            }
            // On the roof's underside, falling from there.
            double x = pos.getX() + 0.1 + 0.8 * random.nextDouble(), y = pos.getY() - 0.02;
            double z = pos.getZ() + 0.1 + 0.8 * random.nextDouble();
            Particle particle = mc.particleEngine.createParticle(new BlockParticleOption(crumb ? ParticleTypes.BLOCK
                    : ParticleTypes.FALLING_DUST, ceiling), x, y, z, 0, 0, 0);
            if (particle == null) {
                continue;
            }
            if (crumb) {
                // Straight down off the roof (a crumb of a broken block flies off every way), and lies a moment.
                particle.setParticleSpeed(0, 0, 0);
                particle.setLifetime(30 + random.nextInt(30));
                crumbs++;
            } else {
                // Shaken loose, it is falling already and finer than vanilla's (which hangs a while under the roof,
                // big flakes bunched there like snow).
                particle.setParticleSpeed(0, -0.03 - 0.06 * random.nextDouble(), 0);
                particle.scale(0.75F);
                dust++;
            }
        }
    }

    /** The view shakes as the front nears ({@link Avalanche#shake}): on this client only, added to where it looks. */
    static void onCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        long t = System.nanoTime();
        double dt = lastFrame == 0 ? 0 : Math.min(0.1, (t - lastFrame) / 1e9);
        lastFrame = t;
        shownShake += (aimShake - shownShake) * Math.min(1, dt / SHAKE_SETTLE);
        Minecraft mc = Minecraft.getInstance();
        if (shownShake < 1e-4 || mc.isPaused()) {
            return;
        }
        double a = SHAKE_DEGREES * shownShake * mc.options.screenEffectScale().get(), s = t / 1e9;
        // Sums of sines that never fall into step: a tremble of a few a second, never repeating to the eye.
        event.setYaw(event.getYaw() + (float) (a * 0.7 * (Math.sin(s * 31) * 0.6 + Math.sin(s * 47 + 1.3) * 0.4)));
        event.setPitch(event.getPitch() + (float) (a * (Math.sin(s * 37 + 0.4) * 0.6 + Math.sin(s * 53 + 2.1) * 0.4)));
        event.setRoll(event.getRoll() + (float) (a * 0.5 * Math.sin(s * 23 + 0.9)));
    }

    /** A line a second while it sounds (the films carry no sound): the front, the swell, the shake, the clips, the cost. */
    private static void log(Minecraft mc, WorldLairClient.Known closing, double distance) {
        StringBuilder sounding = new StringBuilder();
        for (Layer layer : LAYERS) {
            sounding.append(sounding.isEmpty() ? "" : "/").append(String.format(Locale.ROOT, "%.2f", layer.loud()));
        }
        MinecraftServer server = mc.getSingleplayerServer();
        int n = ticks % 20 == 0 ? 20 : ticks % 20;
        Tremor.LOGGER.info(String.format(Locale.ROOT, "Avalanche: %.1f blocks to the front%s, swell %.2f, shake %.2f deg;"
                        + " started [%s]; sounding %d [%s]; %d dust, %d crumbs; %.3f ms a tick (worst %.3f)%s",
                distance, closing == null ? " (stopped)" : String.format(Locale.ROOT, " (point %.1f)", closing.front),
                swell, SHAKE_DEGREES * aimShake * mc.options.screenEffectScale().get(), STARTED, LAYERS.size(), sounding,
                dust, crumbs, nanos / 1e6 / n, worst / 1e6, server == null ? ""
                        : String.format(Locale.ROOT, "; the server %.2f ms a tick", server.getAverageTickTime())));
        allDust += dust;
        allCrumbs += crumbs;
        allLayers += layers;
        allNanos += nanos;
        allWorst = Math.max(allWorst, worst);
        STARTED.setLength(0);
        dust = crumbs = layers = 0;
        nanos = worst = 0;
    }

    /** Died away: the last clips (silent by now) stop, and the whole is told. */
    private static void quiet() {
        for (Layer layer : LAYERS) {
            Minecraft.getInstance().getSoundManager().stop(layer);
        }
        LAYERS.clear();
        Tremor.LOGGER.info(String.format(Locale.ROOT, "Avalanche: quiet after %d ticks; %d clips, %d dust, %d crumbs;"
                + " %.3f ms a tick (worst %.3f)", ticks, allLayers, allDust, allCrumbs, allNanos / 1e6 / Math.max(1, ticks),
                allWorst / 1e6));
        forget();
    }

    /** Forgets it all (logout; a level left behind stops its sounds anyway). */
    static void forget() {
        for (Layer layer : LAYERS) {
            Minecraft.getInstance().getSoundManager().stop(layer);
        }
        LAYERS.clear();
        swell = aimShake = shownShake = 0;
        java.util.Arrays.fill(NEXT, 0);
        STARTED.setLength(0);
        ticks = dust = crumbs = layers = allDust = allCrumbs = allLayers = 0;
        nanos = worst = allNanos = allWorst = 0;
    }

    /**
     * One clip of the rumble: heard from the front (a little off it, its own way), as loud as the swell and its
     * nearness allow ({@link Avalanche#loudness}, worked out here: the game's own falloff is not used), so it comes on
     * with the front and dies away with the swell, never cut.
     */
    private static final class Layer extends AbstractTickableSoundInstance {
        private final ClientLevel level;
        private final Avalanche.Layer kind;
        private final double offX, offY, offZ;
        private double heard;

        Layer(ClientLevel level, Avalanche.Layer kind, RandomSource random) {
            super(sound(kind), SoundSource.HOSTILE, SoundInstance.createUnseededRandom());
            this.level = level;
            this.kind = kind;
            this.pitch = kind.pitch(random.nextDouble());
            this.attenuation = Attenuation.NONE;
            this.relative = false;
            offX = (random.nextDouble() - 0.5) * 3;
            offY = (random.nextDouble() - 0.5) * 1.5;
            offZ = (random.nextDouble() - 0.5) * 3;
            follow(); // where and how loud before it starts: no jump at its first tick
        }

        private static SoundEvent sound(Avalanche.Layer kind) {
            return switch (kind) {
                case RUMBLE -> TremorSounds.RUMBLE.get();
                case CRACK -> TremorSounds.CRACK.get();
            };
        }

        private void follow() {
            x = frontX + offX;
            y = frontY + offY;
            z = frontZ + offZ;
            heard = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition().distanceTo(new Vec3(x, y, z));
            volume = (float) (kind.volume * Avalanche.smooth(swell) * Avalanche.loudness(heard));
        }

        /** How far off it is heard (blocks), how loud and how high it is set (the game's own getters want it played). */
        double heardFrom() {
            return heard;
        }

        float loud() {
            return volume;
        }

        float tone() {
            return pitch;
        }

        @Override
        public boolean canStartSilent() {
            return true;
        }

        @Override
        public void tick() {
            if (Minecraft.getInstance().level != level) {
                stop();
                return;
            }
            follow();
        }
    }
}
