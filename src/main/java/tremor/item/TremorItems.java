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
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;
import tremor.Tremor;

/**
 * The things made from the entity (SPEC 15, stage 5): the shard a destroyed node gives (one by default,
 * {@code tremor.awakening.Outcomes}), the seismograph (its needle points at the entity, client side
 * {@code tremor.client.SeismographNeedle}) and the geophone ({@link GeophoneBlock}); the "muffled steps" enchantment
 * is data ({@code data/tremor/enchantment/muffled_steps.json}), its book a recipe. The debug probe is for
 * operators (in the operator tab). Registered by {@link Tremor}.
 */
public final class TremorItems {
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(Tremor.MODID);
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(Tremor.MODID);
    private static final DeferredRegister<net.minecraft.world.item.CreativeModeTab> TABS =
            DeferredRegister.create(net.minecraft.core.registries.Registries.CREATIVE_MODE_TAB, Tremor.MODID);

    public static final DeferredItem<Item> SHARD = ITEMS.registerSimpleItem("tremor_shard",
            new Item.Properties().rarity(Rarity.UNCOMMON));
    public static final DeferredItem<Item> SEISMOGRAPH = ITEMS.registerSimpleItem("seismograph",
            new Item.Properties().stacksTo(1));
    /** The operator's multitool: what the entity is up to, and filming it ({@link DebugProbeItem}). */
    public static final DeferredItem<DebugProbeItem> DEBUG_PROBE = ITEMS.registerItem("debug_probe",
            DebugProbeItem::new, new Item.Properties().stacksTo(1).rarity(Rarity.EPIC));
    public static final DeferredBlock<GeophoneBlock> GEOPHONE = BLOCKS.registerBlock("geophone", GeophoneBlock::new,
            BlockBehaviour.Properties.of()
                    .mapColor(MapColor.DEEPSLATE)
                    .strength(3.0F, 6.0F)
                    .requiresCorrectToolForDrops()
                    .lightLevel(state -> state.getValue(GeophoneBlock.POWER) > 0 ? 3 : 0)
                    .noOcclusion() // a low instrument: its neighbours keep their faces
                    .sound(SoundType.DEEPSLATE));
    public static final DeferredItem<BlockItem> GEOPHONE_ITEM = ITEMS.registerSimpleBlockItem(GEOPHONE);

    public static final DeferredItem<ResonanceArrowItem> RESONANCE_ARROW = ITEMS.registerItem("resonance_arrow",
            ResonanceArrowItem::new, new Item.Properties());

    public static final DeferredItem<HushCharmItem> HUSH_CHARM = ITEMS.registerItem("hush_charm",
            HushCharmItem::new, new Item.Properties().stacksTo(16).rarity(Rarity.RARE));

    /** The Depth's ultraviolet lamp, found in its tunnels ({@link UvLampItem}); not in any creative tab. */
    public static final DeferredItem<UvLampItem> UV_LAMP = ITEMS.registerItem("uv_lamp", UvLampItem::new,
            new Item.Properties().stacksTo(1));

    /** The belly's ending: chooses which of the mobs on the shore come home ({@link BellyLureItem}). */
    public static final DeferredItem<BellyLureItem> BELLY_LURE = ITEMS.registerItem("belly_lure",
            BellyLureItem::new, new Item.Properties().durability(BellyLureItem.USES).rarity(Rarity.RARE));

    /** The Depth's plain hand lamp, given on arrival: the ordinary beam shines while a lamp is in hand. */
    public static final DeferredItem<Item> LAMP = ITEMS.registerSimpleItem("lamp", new Item.Properties().stacksTo(1));

    /** Shows a lair's small ones' hearts ({@link ResonantHelmetItem}): no longer made, any helmet is; not in any creative tab. */
    public static final DeferredItem<ResonantHelmetItem> RESONANT_HELMET = ITEMS.registerItem("resonant_helmet",
            ResonantHelmetItem::new, new Item.Properties());

    /** What is left of a main nest's heart torn out by hand ({@code tremor.lair.NestHands}): eight round a helmet make it an {@link EchoHelmet}. */
    public static final DeferredItem<Item> NEST_HEART = ITEMS.registerSimpleItem("nest_heart",
            new Item.Properties().rarity(Rarity.UNCOMMON));

    private static final DeferredRegister<RecipeSerializer<?>> RECIPES =
            DeferredRegister.create(net.minecraft.core.registries.Registries.RECIPE_SERIALIZER, Tremor.MODID);
    static final Supplier<RecipeSerializer<?>> KEEPING = RECIPES.register("shaped_keeping",
            () -> new KeepingRecipe.Serializer<>(RecipeSerializer.SHAPED_RECIPE, KeepingRecipe::new));
    static final Supplier<RecipeSerializer<?>> RESONANT = RECIPES.register("shapeless_resonant",
            () -> new KeepingRecipe.Serializer<>(RecipeSerializer.SHAPELESS_RECIPE, ResonantRecipe::new));

    /**
     * The mod's own creative tab, all its things in one place, the node too (the owner, 2026-11-26); the debug probe
     * stays in the operators' tab, as vanilla keeps its debug stick there.
     */
    public static final net.neoforged.neoforge.registries.DeferredHolder<net.minecraft.world.item.CreativeModeTab,
            net.minecraft.world.item.CreativeModeTab> TAB = TABS.register("tremor", () ->
            net.minecraft.world.item.CreativeModeTab.builder()
                    .title(net.minecraft.network.chat.Component.translatable("itemGroup.tremor"))
                    .icon(() -> new ItemStack(SHARD.get()))
                    .displayItems((parameters, out) -> {
                        ItemStack resonant = ResonantHelmetItem.of(new ItemStack(Items.IRON_HELMET));
                        out.accept(SHARD);
                        out.accept(SEISMOGRAPH);
                        out.accept(HUSH_CHARM);
                        out.accept(resonant);
                        out.accept(NEST_HEART);
                        out.accept(EchoHelmet.of(resonant));
                        out.accept(RESONANCE_ARROW);
                        out.accept(UV_LAMP);
                        out.accept(LAMP);
                        out.accept(BELLY_LURE);
                        out.accept(GEOPHONE_ITEM);
                        out.accept(tremor.block.TremorBlocks.THUMPER_ITEM);
                        out.accept(tremor.block.TremorBlocks.NODE_ITEM);
                        out.accept(tremor.block.TremorBlocks.LAIR_VINE_ITEM);
                    })
                    .build());

    private TremorItems() {
    }

    public static void register(IEventBus modBus) {
        BLOCKS.register(modBus);
        ITEMS.register(modBus);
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
