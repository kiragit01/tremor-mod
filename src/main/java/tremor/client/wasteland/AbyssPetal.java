package tremor.client.wasteland;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.resources.ResourceLocation;

/**
 * A cherry petal drifting on the slow air that draws toward the light over the abyss ({@link AbyssLight}): the game's
 * own petal (its sprites, size and spin) with its own way. The vanilla petal cannot be steered from outside (its
 * motion is protected and its wind fixed to one side of the world), so this is that petal, steered: far off it drifts
 * and slowly falls as a petal does, the air bending its way round and in toward the shaft; near the shaft it is drawn
 * down into the abyss and sinks out of sight into the black (the oil and the abyss are no ground to it). It fades in
 * where it is born; one that lands on the shore lies still and fades.
 */
final class AbyssPetal extends TextureSheetParticle {
    /** The air's pull in toward the shaft and round it (blocks a tick), at its strongest; eased in by {@link #EASE}. */
    static final double INWARD = 0.03, AROUND = 0.012;
    /** The share of the way to the air's speed a petal goes each tick: it takes several seconds to follow the air. */
    static final double EASE = 0.015;
    /** A petal's slow fall in the open air, and its sinking within {@link #SINK_REACH} of the shaft's axis (blocks a tick). */
    static final double FALL = 0.008, SINK = 0.06;
    static final double SINK_REACH = 4.5;
    /** Ticks a petal lives at most, and those it fades over once it lies still or its time is nearly up. */
    static final int LIFE = 1400, FADE = 30;

    private final double holeX, holeZ;
    private final float rotSpeed;
    private final float sway;
    private int lying = -1;

    AbyssPetal(ClientLevel level, double x, double y, double z, double holeX, double holeZ) {
        super(level, x, y, z);
        this.holeX = holeX;
        this.holeZ = holeZ;
        // The particles' atlas is the particle engine's own, registered with the texture manager (not a model atlas).
        TextureAtlas atlas = (TextureAtlas) Minecraft.getInstance().getTextureManager().getTexture(TextureAtlas.LOCATION_PARTICLES);
        setSprite(atlas.getSprite(ResourceLocation.withDefaultNamespace("cherry_" + random.nextInt(12))));
        rotSpeed = (float) Math.toRadians(random.nextBoolean() ? -30 : 30);
        sway = random.nextFloat() * 100;
        lifetime = LIFE - random.nextInt(LIFE / 3);
        float size = random.nextBoolean() ? 0.05F : 0.075F;
        quadSize = size;
        setSize(size, size);
        friction = 1;
        gravity = 0;
        hasPhysics = true;
        xd = yd = zd = 0;
    }

    @Override
    public ParticleRenderType getRenderType() {
        return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT;
    }

    @Override
    public void tick() {
        xo = x;
        yo = y;
        zo = z;
        if (age++ >= lifetime) {
            remove();
            return;
        }
        // Fading in from nothing where it is born, out at the end of its time or once it lies on the shore.
        int left = Math.min(Math.min(age, lifetime - age), lying < 0 ? FADE : FADE - (age - lying));
        alpha = Math.max(0, Math.min(1, left / (float) FADE));
        if (lying >= 0) {
            if (age - lying >= FADE) {
                remove();
            }
            return;
        }
        oRoll = roll;
        roll += rotSpeed / 20;
        double dx = holeX - x, dz = holeZ - z, r = Math.max(0.5, Math.hypot(dx, dz));
        // The air: in toward the shaft and a little round it, gentler far off; a petal's own flutter on top.
        double pull = Math.min(1, 24 / r);
        double t = (age + sway) * 0.07;
        double wantX = (dx / r * INWARD - dz / r * AROUND) * pull + Math.sin(t) * 0.006;
        double wantZ = (dz / r * INWARD + dx / r * AROUND) * pull + Math.cos(t * 1.3) * 0.006;
        double near = Math.max(0, Math.min(1, (SINK_REACH * 2 - r) / SINK_REACH));
        double wantY = -FALL - (SINK - FALL) * near * near * (3 - 2 * near);
        xd += (wantX - xd) * EASE;
        zd += (wantZ - zd) * EASE;
        yd += (wantY - yd) * EASE * 2;
        move(xd, yd, zd);
        if (onGround) {
            lying = age; // lies where it fell and fades
        }
    }
}
