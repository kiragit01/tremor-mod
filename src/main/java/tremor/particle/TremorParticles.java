package tremor.particle;

import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;
import tremor.Tremor;

/** The mod's particles. */
public final class TremorParticles {
    private static final DeferredRegister<ParticleType<?>> PARTICLES =
            DeferredRegister.create(ForgeRegistries.PARTICLE_TYPES, Tremor.MODID);

    /**
     * Small grey puffs of dust that rise and thin out: 1.21.1's dust plume (the dust of a brushed or broken decorated
     * pot), which 1.20.1 lacks; the NeoForge build puffs vanilla's. Drawn by {@code tremor.client.DustPlume}.
     */
    public static final RegistryObject<SimpleParticleType> DUST_PLUME =
            PARTICLES.register("dust_plume", () -> new SimpleParticleType(false));

    private TremorParticles() {
    }

    public static void register(IEventBus modBus) {
        PARTICLES.register(modBus);
    }
}
