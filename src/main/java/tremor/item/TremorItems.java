package tremor.item;

import java.util.function.Supplier;

import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;
import net.minecraftforge.registries.RegistryObject;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.level.block.Block;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.DeferredRegister;
import tremor.Tremor;

/**
 * The things made from the entity (SPEC 15, stage 5): the shard a destroyed node gives (one by default,
 * {@code tremor.awakening.Outcomes}), the seismograph (its needle points at the entity, client side
 * {@code tremor.client.SeismographNeedle}) and the geophone ({@link GeophoneBlock}); the "muffled steps" enchantment
 * ({@link MuffledStepsEnchantment}) comes only from its book's recipe. The debug probe is for operators (in the
 * operator tab). Registered by {@link Tremor}.
 */
public final class TremorItems {
    private static final DeferredRegister<Item> ITEMS = DeferredRegister.create(ForgeRegistries.ITEMS, Tremor.MODID);
    private static final DeferredRegister<Block> BLOCKS = DeferredRegister.create(ForgeRegistries.BLOCKS, Tremor.MODID);
    private static final DeferredRegister<net.minecraft.world.item.CreativeModeTab> TABS =
            DeferredRegister.create(net.minecraft.core.registries.Registries.CREATIVE_MODE_TAB, Tremor.MODID);

    public static final RegistryObject<Item> SHARD = ITEMS.register("tremor_shard",
            () -> new Item(new Item.Properties().rarity(Rarity.UNCOMMON)));
    public static final RegistryObject<Item> SEISMOGRAPH = ITEMS.register("seismograph",
            () -> new Item(new Item.Properties().stacksTo(1)));
    /** The operator's multitool: what the entity is up to, and filming it ({@link DebugProbeItem}). */
    public static final RegistryObject<Item> DEBUG_PROBE = ITEMS.register("debug_probe",
            () -> new DebugProbeItem(new Item.Properties().stacksTo(1).rarity(Rarity.EPIC)));
    public static final RegistryObject<GeophoneBlock> GEOPHONE = BLOCKS.register("geophone",
            () -> new GeophoneBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.DEEPSLATE)
                    .strength(3.0F, 6.0F)
                    .requiresCorrectToolForDrops()
                    .lightLevel(state -> state.getValue(GeophoneBlock.POWER) > 0 ? 3 : 0)
                    .noOcclusion() // a low instrument: its neighbours keep their faces
                    .sound(SoundType.DEEPSLATE)));
    private static final DeferredRegister<Enchantment> ENCHANTMENTS =
            DeferredRegister.create(ForgeRegistries.ENCHANTMENTS, Tremor.MODID);
    public static final RegistryObject<Enchantment> MUFFLED_STEPS =
            ENCHANTMENTS.register("muffled_steps", MuffledStepsEnchantment::new);
    public static final RegistryObject<BlockItem> GEOPHONE_ITEM = ITEMS.register("geophone",
            () -> new BlockItem(GEOPHONE.get(), new Item.Properties()));

    public static final RegistryObject<Item> RESONANCE_ARROW = ITEMS.register("resonance_arrow",
            () -> new ResonanceArrowItem(new Item.Properties()));

    public static final RegistryObject<Item> HUSH_CHARM = ITEMS.register("hush_charm",
            () -> new HushCharmItem(new Item.Properties().stacksTo(16).rarity(Rarity.RARE)));

    /** The Depth's ultraviolet lamp, found in its tunnels ({@link UvLampItem}); not in any creative tab. */
    public static final RegistryObject<UvLampItem> UV_LAMP = ITEMS.register("uv_lamp",
            () -> new UvLampItem(new Item.Properties().stacksTo(1)));

    /** The belly's ending: chooses which of the mobs on the shore come home ({@link BellyLureItem}). */
    public static final RegistryObject<BellyLureItem> BELLY_LURE = ITEMS.register("belly_lure",
            () -> new BellyLureItem(new Item.Properties().durability(BellyLureItem.USES).rarity(Rarity.RARE)));

    /** The Depth's plain hand lamp, given on arrival: the ordinary beam shines while a lamp is in hand. */
    public static final RegistryObject<Item> LAMP = ITEMS.register("lamp",
            () -> new Item(new Item.Properties().stacksTo(1)));

    /** Shows a lair's small ones' hearts ({@link ResonantHelmetItem}): no longer made, any helmet is; not in any creative tab. */
    public static final RegistryObject<ResonantHelmetItem> RESONANT_HELMET = ITEMS.register("resonant_helmet",
            () -> new ResonantHelmetItem(new Item.Properties()));

    /** What is left of a main nest's heart torn out by hand ({@code tremor.lair.NestHands}): eight round a helmet make it an {@link EchoHelmet}. */
    public static final RegistryObject<Item> NEST_HEART = ITEMS.register("nest_heart",
            () -> new Item(new Item.Properties().rarity(Rarity.UNCOMMON)));

    private static final DeferredRegister<RecipeSerializer<?>> RECIPES =
            DeferredRegister.create(ForgeRegistries.RECIPE_SERIALIZERS, Tremor.MODID);
    static final Supplier<RecipeSerializer<?>> KEEPING = RECIPES.register("shaped_keeping",
            () -> new KeepingRecipe.Serializer<>(RecipeSerializer.SHAPED_RECIPE, KeepingRecipe::new));
    static final Supplier<RecipeSerializer<?>> RESONANT = RECIPES.register("shapeless_resonant",
            () -> new KeepingRecipe.Serializer<>(RecipeSerializer.SHAPELESS_RECIPE, ResonantRecipe::new));

    /**
     * The mod's own creative tab, all its things in one place, the node too (the owner, 2026-11-26); the debug probe
     * stays in the operators' tab, as vanilla keeps its debug stick there.
     */
    public static final RegistryObject<net.minecraft.world.item.CreativeModeTab> TAB = TABS.register("tremor", () ->
            net.minecraft.world.item.CreativeModeTab.builder()
                    .title(net.minecraft.network.chat.Component.translatable("itemGroup.tremor"))
                    .icon(() -> new ItemStack(SHARD.get()))
                    .displayItems((parameters, out) -> {
                        ItemStack resonant = ResonantHelmetItem.of(new ItemStack(Items.IRON_HELMET));
                        out.accept(SHARD.get());
                        out.accept(SEISMOGRAPH.get());
                        out.accept(HUSH_CHARM.get());
                        out.accept(resonant);
                        out.accept(NEST_HEART.get());
                        out.accept(EchoHelmet.of(resonant));
                        out.accept(RESONANCE_ARROW.get());
                        out.accept(UV_LAMP.get());
                        out.accept(LAMP.get());
                        out.accept(BELLY_LURE.get());
                        out.accept(GEOPHONE_ITEM.get());
                        out.accept(tremor.block.TremorBlocks.THUMPER_ITEM.get());
                        out.accept(tremor.block.TremorBlocks.NODE_ITEM.get());
                        out.accept(tremor.block.TremorBlocks.LAIR_VINE_ITEM.get());
                    })
                    .build());

    private TremorItems() {
    }

    public static void register(IEventBus modBus) {
        BLOCKS.register(modBus);
        ITEMS.register(modBus);
        ENCHANTMENTS.register(modBus);
        TABS.register(modBus);
        RECIPES.register(modBus);
        modBus.addListener(TremorItems::onCreativeTabs);
    }

    private static void onCreativeTabs(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.OP_BLOCKS && event.hasPermissions()) {
            event.accept(DEBUG_PROBE);
        }
    }
}
