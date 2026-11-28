package tremor.lair;

import net.minecraftforge.registries.RegistryObject;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import tremor.Tremor;

/**
 * The game entities of a lair in the world ({@link WorldLairs}): the sleepers under its floor and the small ones they
 * let out. Neither is saved: the lair puts them back from what it keeps.
 */
public final class LairEntities {
    private static final DeferredRegister<EntityType<?>> TYPES = DeferredRegister.create(Registries.ENTITY_TYPE,
            Tremor.MODID);

    public static final RegistryObject<EntityType<SleeperEntity>> SLEEPER = TYPES.register("sleeper",
            () -> EntityType.Builder.<SleeperEntity>of(SleeperEntity::new, MobCategory.MISC).sized(0.5F, 0.5F)
                    .clientTrackingRange(8).updateInterval(2).noSummon().fireImmune().build("sleeper"));

    public static final RegistryObject<EntityType<MiniTremor>> MINI_TREMOR = TYPES.register(
            "mini_tremor", () -> EntityType.Builder.<MiniTremor>of(MiniTremor::new, MobCategory.MISC)
                    .sized(1.0F, 1.1F).clientTrackingRange(8).updateInterval(1).noSummon().fireImmune()
                    .build("mini_tremor"));

    private LairEntities() {
    }

    public static void register(IEventBus modBus) {
        TYPES.register(modBus);
    }
}
