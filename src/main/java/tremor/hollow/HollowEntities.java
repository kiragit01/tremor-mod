package tremor.hollow;

import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import tremor.Tremor;

/** The game entities of the hollow's levels: the sleepers in the walls ({@link WallSleeper}). Not saved. */
public final class HollowEntities {
    private static final DeferredRegister<EntityType<?>> TYPES = DeferredRegister.create(Registries.ENTITY_TYPE,
            Tremor.MODID);

    public static final DeferredHolder<EntityType<?>, EntityType<WallSleeper>> WALL_SLEEPER = TYPES.register(
            "wall_sleeper", () -> EntityType.Builder.<WallSleeper>of(WallSleeper::new, MobCategory.MISC)
                    .sized(0.5F, 2.0F).clientTrackingRange(8).updateInterval(4).noSummon().fireImmune()
                    .build("wall_sleeper"));

    /** A part of the hollow's events (a mock of the look, {@link tremor.hollow.parts.HollowParts}). */
    public static final DeferredHolder<EntityType<?>, EntityType<tremor.hollow.parts.HollowPart>> PART = TYPES.register(
            "hollow_part", () -> EntityType.Builder.<tremor.hollow.parts.HollowPart>of(tremor.hollow.parts.HollowPart::new,
                            MobCategory.MISC).sized(0.5F, 0.5F).clientTrackingRange(8).updateInterval(20).noSummon()
                    .fireImmune().build("hollow_part"));

    private HollowEntities() {
    }

    public static void register(IEventBus modBus) {
        TYPES.register(modBus);
    }
}
