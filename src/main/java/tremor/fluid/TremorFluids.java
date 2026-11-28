package tremor.fluid;

import net.minecraftforge.registries.RegistryObject;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.pathfinder.BlockPathTypes;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fluids.ForgeFlowingFluid;
import net.minecraftforge.fluids.FluidType;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import tremor.Tremor;
import tremor.block.TremorBlocks;

/**
 * The mod's fluids: the black oil ({@code tremor:oil}), first met in the wasteland's pool and later what the black
 * oil creature is made of. One swims in it, drowns in it, it breaks falls, as water, but it is thicker
 * ({@link OilType}); it is not in the water tag, so none of water's splashes, bubbles or sounds come with it; its own
 * are in {@link OilEffects}. Opaque and black (its textures, drawn solid; the fog inside it is black and about a block
 * deep: {@code tremor.client.OilClient}).
 */
public final class TremorFluids {
    private static final DeferredRegister<FluidType> TYPES =
            DeferredRegister.create(ForgeRegistries.Keys.FLUID_TYPES, Tremor.MODID);
    private static final DeferredRegister<Fluid> FLUIDS = DeferredRegister.create(Registries.FLUID, Tremor.MODID);

    /** Everything that is the oil, source and flowing. */
    public static final TagKey<Fluid> OIL_TAG =
            TagKey.create(Registries.FLUID, new ResourceLocation(Tremor.MODID, "oil"));

    public static final RegistryObject<FluidType> OIL_TYPE = TYPES.register("oil",
            () -> new OilType(FluidType.Properties.create()
                    .descriptionId("block.tremor.oil")
                    .canSwim(true)
                    .canDrown(true)
                    .canExtinguish(true)
                    .canConvertToSource(false)
                    .supportsBoating(false)
                    .fallDistanceModifier(0)
                    .motionScale(0.014)
                    .density(1500)
                    .viscosity(3000)
                    .pathType(BlockPathTypes.WATER)
                    .adjacentPathType(null)));

    public static final RegistryObject<ForgeFlowingFluid.Source> OIL =
            FLUIDS.register("oil", () -> new ForgeFlowingFluid.Source(properties()));
    public static final RegistryObject<ForgeFlowingFluid.Flowing> FLOWING_OIL =
            FLUIDS.register("flowing_oil", () -> new ForgeFlowingFluid.Flowing(properties()));

    private TremorFluids() {
    }

    /** Thick: it creeps a short way, and runs down a fall at about three blocks a second. */
    private static ForgeFlowingFluid.Properties properties() {
        return new ForgeFlowingFluid.Properties(OIL_TYPE, OIL, FLOWING_OIL)
                .block(TremorBlocks.OIL)
                .slopeFindDistance(2)
                .levelDecreasePerBlock(2)
                .tickRate(6)
                .explosionResistance(100);
    }

    public static void register(IEventBus modBus) {
        TYPES.register(modBus);
        FLUIDS.register(modBus);
    }
}
