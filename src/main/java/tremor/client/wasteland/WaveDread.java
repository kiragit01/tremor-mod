package tremor.client.wasteland;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.FogRenderer;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.Mth;
import net.minecraft.world.level.material.FogType;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.client.event.ViewportEvent;
import tremor.block.TremorBlocks;
import tremor.core.shape.FrontField;
import tremor.network.TremorWastelandPayload;
import tremor.wasteland.Wasteland;

/**
 * How the wasteland reacts as the wave comes, all on the client and all eased, by how near its crest is to the
 * player: the haze closes in and turns a dull bruised rose-grey, the sky with it ({@link #dread}); petals and pale
 * dust stream past the player the way the wave goes, and chunks of ground are thrown up along its foot; the view
 * shakes a little, as much as the game's distortion effects setting allows. And as the oil takes the player, the dark
 * closes over their eyes on the way down to its surface ({@link #veil}).
 */
public final class WaveDread {
    /** The crest this near (blocks) or nearer: the haze at its thickest; this far or farther: as in the calm. */
    static final double DREAD_NEAR = 60, DREAD_FAR = 200;
    /** The haze from these distances in the calm to these when it is thickest (blocks). */
    static final float HAZE_NEAR_CALM = 80, HAZE_FAR_CALM = 220, HAZE_NEAR_DREAD = 50, HAZE_FAR_DREAD = 130;
    /** The bruised rose-grey the haze turns to. */
    static final float ROSE_R = 0.55F, ROSE_G = 0.45F, ROSE_B = 0.48F;
    /** The shake: this much (degrees) with the crest this near, nothing from this far. */
    static final double SHAKE_DEGREES = 1, SHAKE_NEAR = 15, SHAKE_FAR = 70;
    /** The air moves from this near (blocks); chunks of ground fly along the foot within this far of the player. */
    static final double WIND_FAR = 120, FOOT_REACH = 70;
    /**
     * The dark closes over the eyes of one sinking from this high over the oil's surface (blocks) and is whole at this
     * high: a hair over it, since the view begins a little in front of the eyes, and with the eyes that near the
     * surface it looked in under it, at the pit's floor, for a frame.
     */
    static final double VEIL_FROM = 1.2, VEIL_FULL = 0.06;

    /** How far the player is ahead of the crest now (blocks; negative: it has passed), and how much ridge is left. */
    private static double ahead = Double.POSITIVE_INFINITY, ridge;
    private static FrontField field;
    private static double travelled;
    /** 0 in the calm, 1 with the haze at its thickest: eased toward its aim, and once thick it stays. */
    private static double dread, shown;
    private static long lastNanos;

    private WaveDread() {
    }

    /** Told every frame of the wave around the player. */
    static void frame(FrontField f, double px, double pz, double travelledNow) {
        field = f;
        travelled = travelledNow;
        ahead = f.ahead(px, pz);
        ridge = f.ridge();
        tremor.client.sound.TrialSoundscape.wave(ahead, ridge); // heard by how near it is
        double aim = smooth((DREAD_FAR - Math.max(0, ahead)) / (DREAD_FAR - DREAD_NEAR));
        // The world does not go back to the calm once the wave has come near.
        dread = Math.max(dread, aim * Math.max(ridge, dread > 0.7 ? 1 : 0));
        long now = System.nanoTime();
        double dt = lastNanos == 0 ? 0 : Math.min(0.1, (now - lastNanos) / 1e9);
        lastNanos = now;
        shown += (dread - shown) * Math.min(1, dt / 1.5);
    }

    private static boolean active() {
        Minecraft mc = Minecraft.getInstance();
        TremorWastelandPayload s = WastelandGround.state();
        boolean on = mc.level != null && mc.level.dimension() == Wasteland.KEY && s.waving() && s.waveStart() >= 0;
        if (!on) {
            dread = shown = 0;
            ahead = Double.POSITIVE_INFINITY;
            field = null;
        }
        return on;
    }

    private static double smooth(double v) {
        v = Math.max(0, Math.min(1, v));
        return v * v * (3 - 2 * v);
    }

    /**
     * How far the dark has closed over the eyes of one the oil is taking, 0 (not at all) to 1 (wholly): the haze is
     * brought in and blackened by it until it is the oil's own fog, which takes over under the surface. Without it the
     * view went from the whole scene to black in one frame as the eyes crossed.
     */
    private static float veil(net.minecraft.client.Camera camera) {
        Minecraft mc = Minecraft.getInstance();
        TremorWastelandPayload s = WastelandGround.state();
        if (mc.level == null || mc.level.dimension() != Wasteland.KEY || s.phase() != TremorWastelandPayload.SINKING) {
            return 0;
        }
        net.minecraft.world.phys.Vec3 eye = camera.getPosition();
        net.minecraft.core.BlockPos oil = net.minecraft.core.BlockPos.containing(eye.x, s.holeY() - 1, eye.z);
        var fluid = mc.level.getFluidState(oil);
        if (!fluid.is(tremor.fluid.TremorFluids.OIL_TAG)) {
            return 0;
        }
        double over = eye.y - (oil.getY() + fluid.getHeight(mc.level, oil));
        return (float) smooth((VEIL_FROM - over) / (VEIL_FROM - VEIL_FULL));
    }

    /** The haze closes in; the sky's own fog closes in too, so the whole sky takes the haze's colour. */
    public static void onRenderFog(ViewportEvent.RenderFog event) {
        boolean on = active();
        if (event.getCamera().getFluidInCamera() != FogType.NONE || tremor.client.OilClient.cameraInOil(event.getCamera())) {
            return;
        }
        if (on && shown > 0) {
            float d = (float) shown;
            if (event.getMode() == FogRenderer.FogMode.FOG_TERRAIN) {
                event.setNearPlaneDistance(Mth.lerp(d, HAZE_NEAR_CALM, HAZE_NEAR_DREAD));
                event.setFarPlaneDistance(Mth.lerp(d, HAZE_FAR_CALM, HAZE_FAR_DREAD));
            } else {
                event.setNearPlaneDistance(0);
                event.setFarPlaneDistance(Mth.lerp(d * d, event.getFarPlaneDistance(), 6));
            }
            event.setCanceled(true);
        }
        float veil = veil(event.getCamera());
        if (veil > 0) {
            event.setNearPlaneDistance(Mth.lerp(veil, event.getNearPlaneDistance(), tremor.client.OilClient.FOG_START));
            event.setFarPlaneDistance(Mth.lerp(veil, event.getFarPlaneDistance(), tremor.client.OilClient.FOG_END));
            event.setCanceled(true);
        }
    }

    public static void onComputeFogColor(ViewportEvent.ComputeFogColor event) {
        boolean on = active();
        if (event.getCamera().getFluidInCamera() != FogType.NONE || tremor.client.OilClient.cameraInOil(event.getCamera())) {
            return;
        }
        if (on && shown > 0) {
            float d = (float) shown;
            event.setRed(Mth.lerp(d, event.getRed(), ROSE_R));
            event.setGreen(Mth.lerp(d, event.getGreen(), ROSE_G));
            event.setBlue(Mth.lerp(d, event.getBlue(), ROSE_B));
        }
        float veil = veil(event.getCamera());
        if (veil > 0) {
            event.setRed(Mth.lerp(veil, event.getRed(), tremor.client.OilClient.FOG_RED));
            event.setGreen(Mth.lerp(veil, event.getGreen(), tremor.client.OilClient.FOG_GREEN));
            event.setBlue(Mth.lerp(veil, event.getBlue(), tremor.client.OilClient.FOG_BLUE));
        }
    }

    /** A small smooth shake of the view, nearer the crest more. */
    public static void onComputeCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        if (!active() || ridge <= 0) {
            return;
        }
        double near = smooth((SHAKE_FAR - Math.abs(ahead)) / (SHAKE_FAR - SHAKE_NEAR)) * ridge;
        double scale = Minecraft.getInstance().options.screenEffectScale().get();
        double a = SHAKE_DEGREES * near * scale;
        if (a <= 0) {
            return;
        }
        double t = System.nanoTime() / 1e9;
        // Sums of incommensurate sines: smooth, never repeating to the eye.
        event.setYaw(event.getYaw() + (float) (a * 0.6 * (Math.sin(t * 7.3) * 0.6 + Math.sin(t * 11.9 + 1.3) * 0.4)));
        event.setPitch(event.getPitch() + (float) (a * (Math.sin(t * 9.1 + 0.4) * 0.6 + Math.sin(t * 14.7 + 2.1) * 0.4)));
        event.setRoll(event.getRoll() + (float) (a * 0.5 * Math.sin(t * 5.3 + 0.9)));
    }

    /** The air streaming past the way the wave goes, and the ground thrown up along its foot. */
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (!active() || mc.player == null || mc.isPaused() || field == null) {
            return;
        }
        TremorWastelandPayload s = WastelandGround.state();
        double dx = s.dirX(), dz = s.dirZ(), len = Math.hypot(dx, dz);
        dx /= len;
        dz /= len;
        var random = mc.player.getRandom();
        double wind = smooth((WIND_FAR - Math.max(0, ahead)) / WIND_FAR) * ridge;
        int streaks = (int) Math.floor(wind * 10 + random.nextDouble());
        for (int i = 0; i < streaks; i++) {
            // Spawned upwind of the player, carried past and beyond.
            double side = (random.nextDouble() - 0.5) * 30, back = 8 + random.nextDouble() * 10;
            double x = mc.player.getX() - dx * back - dz * side, z = mc.player.getZ() - dz * back + dx * side;
            double y = mc.player.getY() + random.nextDouble() * 6;
            double speed = 0.25 + 0.6 * wind;
            var particle = random.nextDouble() < 0.4 ? ParticleTypes.CHERRY_LEAVES : ParticleTypes.WHITE_ASH;
            var spawned = mc.particleEngine.createParticle(particle, x, y, z, 0, 0, 0);
            if (spawned != null) {
                spawned.setParticleSpeed(dx * speed, 0.02, dz * speed);
            }
        }
        if (ridge <= 0) {
            return;
        }
        // Along the foot of the face, near the player: chunks of the ground flung up and forward.
        BlockParticleOption chunk = new BlockParticleOption(ParticleTypes.BLOCK,
                TremorBlocks.WASTELAND_GROUND.get().defaultBlockState());
        double footAhead = FrontField.FACE * 1.4;
        double px = mc.player.getX(), pz = mc.player.getZ();
        double along = (px - s.originX()) * dx + (pz - s.originZ()) * dz, across = (px - s.originX()) * -dz + (pz - s.originZ()) * dx;
        int chunks = (int) Math.floor(40 * ridge + random.nextDouble());
        for (int i = 0; i < chunks; i++) {
            double sAt = across + (random.nextDouble() - 0.5) * 2 * FOOT_REACH;
            double dAt = travelled + field.lead(sAt) + footAhead + (random.nextDouble() - 0.5) * 6;
            double x = s.originX() + dx * dAt - dz * sAt, z = s.originZ() + dz * dAt + dx * sAt;
            if (Math.hypot(x - px, z - pz) > FOOT_REACH || Math.abs(along - dAt) > 2 * FOOT_REACH) {
                continue;
            }
            double h = field.at(x, s.holeY(), z);
            if (h < 1) {
                continue;
            }
            double up = 0.25 + random.nextDouble() * 0.45, forward = 0.2 + random.nextDouble() * 0.5;
            mc.level.addParticle(chunk, x, s.holeY() + h * 0.5, z, dx * forward, up, dz * forward);
        }
    }
}
