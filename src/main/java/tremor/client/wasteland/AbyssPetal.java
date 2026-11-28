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
 * motion is protected and its wind fixed to one side of the world), so this is that petal, steered by the air of a
 * drain: from the shore and the air far round it is drawn in toward the hole in a stream, winding round faster the
 * nearer it comes, and over the hole it circles as it sinks into it, fading out under the pool's top (the owner: the
 * way out read weakly; the petals lead the eye to it). It fades in where it is born; one that lands lies still and
 * fades.
 */
final class AbyssPetal extends TextureSheetParticle {
    /** The air's pull in toward the hole (blocks a tick), whole from twelve blocks in; eased in by {@link #EASE}. */
    static final double INWARD = 0.08;
    /** Its pull round the hole: this much over the distance (blocks), at most {@code AROUND_MAX} blocks a tick. */
    static final double AROUND = 0.9, AROUND_MAX = 0.14;
    /** Within this of the axis the pull in gives out, so the petals circle over the hole as they sink into it. */
    static final double CORE = 3;
    /** The share of the way to the air's speed a petal goes each tick: it takes several seconds to follow the air. */
    static final double EASE = 0.015;
    /**
     * A petal's slow fall in the open air, and its sinking within {@link #SINK_REACH} of the hole's axis (blocks a tick),
     * eased in from {@code SINK_EASE} blocks further out.
     */
    static final double FALL = 0.004, SINK = 0.05;
    static final double SINK_REACH = 5, SINK_EASE = 3;
    /** Within this of the hole a petal is over the pool of oil, never ground to it (blocks: the pool's edge at its nearest). */
    static final double OVER_OIL = tremor.core.shape.PoolEdge.OUTER - tremor.core.shape.PoolEdge.RAGGED - 2;
    /** Sinking into the hole it is gone this far under the pool's top, fading on the way down (blocks). */
    static final double UNDER = 4;
    /** Ticks a petal lives at most, and those it fades over once it lies still or its time is nearly up. */
    static final int LIFE = 1800, FADE = 30;

    private final double holeX, holeY, holeZ;
    private final float rotSpeed;
    private final float sway;
    private int lying = -1;

    AbyssPetal(ClientLevel level, double x, double y, double z, double holeX, double holeY, double holeZ) {
        super(level, x, y, z);
        this.holeX = holeX;
        this.holeY = holeY;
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
        // Fading in from nothing where it is born, out at the end of its time or once it lies on the shore, and out as
        // it sinks under the pool's top into the hole.
        int left = Math.min(Math.min(age, lifetime - age), lying < 0 ? FADE : FADE - (age - lying));
        double under = Math.min(1, (y - holeY + UNDER) / UNDER);
        if (under <= 0) {
            remove();
            return;
        }
        alpha = (float) Math.max(0, Math.min(under, left / (double) FADE));
        if (lying >= 0) {
            if (age - lying >= FADE) {
                remove();
            }
            return;
        }
        oRoll = roll;
        roll += rotSpeed / 20;
        double dx = holeX - x, dz = holeZ - z, r = Math.max(0.5, Math.hypot(dx, dz));
        // A drain's air: in toward the hole, quicker from twelve blocks in, giving out within CORE of the axis; round
        // it, the faster the nearer. A petal's own flutter on top.
        double core = Math.max(0, Math.min(1, (r - CORE) / CORE));
        double in = INWARD * (0.6 + 0.4 * Math.min(1, 12 / r)) * core * core * (3 - 2 * core);
        double round = Math.min(AROUND_MAX, AROUND / r);
        double t = (age + sway) * 0.07;
        double wantX = dx / r * in - dz / r * round + Math.sin(t) * 0.006;
        double wantZ = dz / r * in + dx / r * round + Math.cos(t * 1.3) * 0.006;
        double near = Math.max(0, Math.min(1, (SINK_REACH + SINK_EASE - r) / SINK_EASE));
        double wantY = -FALL - (SINK - FALL) * near * near * (3 - 2 * near);
        hasPhysics = r > OVER_OIL; // over the oil nothing stops it: it sinks into the oil and the hole alike
        xd += (wantX - xd) * EASE;
        zd += (wantZ - zd) * EASE;
        yd += (wantY - yd) * EASE * 2;
        move(xd, yd, zd);
        if (onGround) {
            lying = age; // lies where it fell and fades
        }
    }
}
