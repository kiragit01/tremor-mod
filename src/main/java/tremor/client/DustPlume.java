package tremor.client;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.BaseAshSmokeParticle;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.util.FastColor;
import net.minecraftforge.client.event.RegisterParticleProvidersEvent;
import tremor.particle.TremorParticles;

/**
 * {@link TremorParticles#DUST_PLUME}: 1.21.1's {@code DustPlumeParticle} as it is (a lilac grey a little darker at
 * random, a lift of 0.15, a short life), over the mod's own sprites (textures/particle/dust_plume_*), so the dust reads
 * on Forge 1.20.1 as vanilla's does on NeoForge.
 */
public final class DustPlume extends BaseAshSmokeParticle {
    private static final int COLOR_RGB24 = 0xBAB1C2;

    private DustPlume(ClientLevel level, double x, double y, double z, double xSpeed, double ySpeed, double zSpeed,
                      SpriteSet sprites) {
        super(level, x, y, z, 0.7F, 0.6F, 0.7F, xSpeed, ySpeed + 0.15F, zSpeed, 1.0F, sprites, 0.5F, 7, 0.5F, false);
        float f = (float) Math.random() * 0.2F;
        this.rCol = FastColor.ARGB32.red(COLOR_RGB24) / 255.0F - f;
        this.gCol = FastColor.ARGB32.green(COLOR_RGB24) / 255.0F - f;
        this.bCol = FastColor.ARGB32.blue(COLOR_RGB24) / 255.0F - f;
    }

    @Override
    public void tick() {
        this.gravity = 0.88F * this.gravity;
        this.friction = 0.92F * this.friction;
        super.tick();
    }

    public static void onRegisterParticles(RegisterParticleProvidersEvent event) {
        event.registerSpriteSet(TremorParticles.DUST_PLUME.get(),
                sprites -> (type, level, x, y, z, dx, dy, dz) -> new DustPlume(level, x, y, z, dx, dy, dz, sprites));
    }
}
