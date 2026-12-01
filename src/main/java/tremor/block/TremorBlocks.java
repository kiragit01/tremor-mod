package tremor.block;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;
import tremor.Tremor;

/**
 * The mod's blocks: the node and the soft ground, only ever placed by the level inside the hollow (SPEC 9, phase 2;
 * {@link tremor.hollow.level.HollowLevels}) and without items, so nothing drops them and nothing places them; the
 * ground of an ambush's quicksand in the real world ({@link #QUICKSAND}), placed by it alone; and the
 * caches of rubble on the bottom of a crater ({@link #RUBBLE_CACHE}), with an item for commands.
 */
public final class TremorBlocks {
    /** Immune to explosions, as bedrock. */
    private static final float BLAST_PROOF = 3_600_000;
    /** The node's light level: the block next to it is barely lit, the tunnel around it dark. */
    public static final int NODE_LIGHT = 4;

    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(Tremor.MODID);
    private static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, Tremor.MODID);
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(Tremor.MODID);

    /**
     * The node (SPEC 9, "Узел"): a pulsing block somewhere in the hollow; a player who breaks it wins. A few seconds by
     * hand, much less with a pickaxe ({@code #minecraft:mineable/pickaxe}); drops nothing and neither explosions nor
     * pistons move or break it. Up close it looks lit (emissive), but its light ({@value #NODE_LIGHT}) dies within a
     * few blocks: it is found by its beat and its rings, not by a glow down the tunnels ("Сквозь туман он не
     * светится").
     */
    public static final DeferredBlock<HeartNodeBlock> HEART_NODE = BLOCKS.registerBlock("heart_node",
            HeartNodeBlock::new, BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_RED)
                    .strength(2.5F, BLAST_PROOF)
                    .lightLevel(state -> TremorBlocks.NODE_LIGHT)
                    .emissiveRendering((state, level, pos) -> true)
                    .hasPostProcess((state, level, pos) -> true)
                    .sound(SoundType.SCULK_CATALYST)
                    .pushReaction(PushReaction.BLOCK)
                    .noLootTable()
                    .isValidSpawn((state, level, pos, type) -> false));

    /**
     * The soft ground (SPEC 9, "Затягивание"): what the ground under a player who stands still turns into, sinking
     * level by level ({@link MireBlock#SOFTNESS}); it sets back into the copied block once the player is off it.
     * Unbreakable (the player gets out by moving, or by digging the ground around), drops nothing, never moved.
     */
    public static final DeferredBlock<MireBlock> MIRE = BLOCKS.registerBlock("mire", MireBlock::new,
            BlockBehaviour.Properties.of()
                    .mapColor(MapColor.TERRACOTTA_CYAN)
                    .strength(-1.0F, BLAST_PROOF)
                    .sound(SoundType.MUD)
                    .pushReaction(PushReaction.BLOCK)
                    .noLootTable()
                    .isValidSpawn((state, level, pos, type) -> false)
                    .isViewBlocking((state, level, pos) -> true)
                    .isSuffocating((state, level, pos) -> false));

    /**
     * A cache of rubble (SPEC 9, "Поражение": the things of a player the ground killed, scattered over the bottom of
     * the crater and partly buried; {@link tremor.awakening.CraterCaches}): looks like suspicious gravel (with a faint
     * glint now and then when it lies open), as hard as gravel ({@code #minecraft:mineable/shovel}) and drops a gravel
     * ({@code loot_table/blocks/rubble_cache.json}); whatever breaks it spills what it holds, a command that replaces it
     * empties it first ({@link RubbleCacheBlock}). It does not fall, pistons do not move it.
     */
    public static final DeferredBlock<RubbleCacheBlock> RUBBLE_CACHE = BLOCKS.registerBlock("rubble_cache",
            RubbleCacheBlock::new, BlockBehaviour.Properties.of()
                    .mapColor(MapColor.STONE)
                    .strength(0.6F)
                    .sound(SoundType.SUSPICIOUS_GRAVEL)
                    .pushReaction(PushReaction.BLOCK));

    /**
     * The ground of an ambush's quicksand in the real world ({@link QuicksandBlock}): soft as the {@link #MIRE}, but it
     * looks like the block it was ({@link QuicksandBlockEntity}, drawn by the client); only ever placed by the quicksand
     * ({@code tremor.awakening.Quicksand}), which puts that block back. No item, nothing of its own to drop (broken from
     * outside: what the block it was drops), never moved, no explosion breaks it.
     */
    public static final DeferredBlock<QuicksandBlock> QUICKSAND = BLOCKS.registerBlock("quicksand",
            QuicksandBlock::new, BlockBehaviour.Properties.of()
                    .mapColor(MapColor.DIRT)
                    .strength(0.5F, BLAST_PROOF)
                    .sound(SoundType.MUD)
                    .noOcclusion()
                    .dynamicShape()
                    .pushReaction(PushReaction.BLOCK)
                    .noLootTable()
                    .isValidSpawn((state, level, pos, type) -> false)
                    .isViewBlocking((state, level, pos) -> true)
                    .isSuffocating((state, level, pos) -> false));

    /**
     * The tender pink ground of the wasteland ({@code tremor.wasteland}): it only lies in that dimension, so it drops
     * nothing and is very hard to dig; its steps are as quiet as the plain is silent.
     */
    public static final DeferredBlock<net.minecraft.world.level.block.Block> WASTELAND_GROUND =
            BLOCKS.registerSimpleBlock("wasteland_ground", BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_PINK)
                    .strength(50.0F, BLAST_PROOF)
                    .sound(SoundType.WOOL)
                    .noLootTable()
                    .isValidSpawn((state, level, pos, type) -> false));

    /**
     * The wasteland's ground where its pool's oil lay and drained away ({@code WastelandScene.Drain}): dark and wet,
     * clumps of the black left in it; it squelches underfoot.
     */
    public static final DeferredBlock<net.minecraft.world.level.block.Block> WASTELAND_GROUND_SOAKED =
            BLOCKS.registerSimpleBlock("wasteland_ground_soaked", BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_BLACK)
                    .strength(50.0F, BLAST_PROOF)
                    .sound(SoundType.MUD)
                    .noLootTable()
                    .isValidSpawn((state, level, pos, type) -> false));

    /** The drained lake's bed next to its oil, where it went last: nearly black, still wet. */
    public static final DeferredBlock<net.minecraft.world.level.block.Block> WASTELAND_GROUND_SOAKED_WET =
            BLOCKS.registerSimpleBlock("wasteland_ground_soaked_wet", BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_BLACK)
                    .strength(50.0F, BLAST_PROOF)
                    .sound(SoundType.MUD)
                    .noLootTable()
                    .isValidSpawn((state, level, pos, type) -> false));

    /** The drained lake's bed toward its old shore, where it went first: the pink coming back, the oil a grey crust. */
    public static final DeferredBlock<net.minecraft.world.level.block.Block> WASTELAND_GROUND_SOAKED_DRY =
            BLOCKS.registerSimpleBlock("wasteland_ground_soaked_dry", BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_GRAY)
                    .strength(50.0F, BLAST_PROOF)
                    .sound(SoundType.PACKED_MUD)
                    .noLootTable()
                    .isValidSpawn((state, level, pos, type) -> false));

    /** The paler patches of the wasteland's ground: the same ground, another look. */
    public static final DeferredBlock<net.minecraft.world.level.block.Block> WASTELAND_GROUND_PALE =
            BLOCKS.registerSimpleBlock("wasteland_ground_pale", BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_PINK)
                    .strength(50.0F, BLAST_PROOF)
                    .sound(SoundType.WOOL)
                    .noLootTable()
                    .isValidSpawn((state, level, pos, type) -> false));

    /** Layers of the pink ground for the plain's soft relief ({@link WastelandLayerBlock}). */
    public static final DeferredBlock<WastelandLayerBlock> WASTELAND_LAYER = BLOCKS.registerBlock("wasteland_layer",
            WastelandLayerBlock::new, BlockBehaviour.Properties.of()
                    // Solid for fluids, however thin: the oil never washes a layer away.
                    .forceSolidOn()
                    .mapColor(MapColor.COLOR_PINK)
                    .strength(50.0F, BLAST_PROOF)
                    .sound(SoundType.WOOL)
                    .noLootTable()
                    .isValidSpawn((state, level, pos, type) -> false));

    /** Layers of the pale ground. */
    public static final DeferredBlock<WastelandLayerBlock> WASTELAND_LAYER_PALE = BLOCKS.registerBlock(
            "wasteland_layer_pale", WastelandLayerBlock::new, BlockBehaviour.Properties.of()
                    // Solid for fluids, however thin: the oil never washes a layer away.
                    .forceSolidOn()
                    .mapColor(MapColor.COLOR_PINK)
                    .strength(50.0F, BLAST_PROOF)
                    .sound(SoundType.WOOL)
                    .noLootTable()
                    .isValidSpawn((state, level, pos, type) -> false));

    /** Layers of the drained lake's bed, for its slopes as soft as the plain's relief, in its three tide bands. */
    public static final DeferredBlock<WastelandLayerBlock> WASTELAND_LAYER_SOAKED = soakedLayer("wasteland_layer_soaked",
            MapColor.COLOR_BLACK, SoundType.MUD);
    public static final DeferredBlock<WastelandLayerBlock> WASTELAND_LAYER_SOAKED_WET = soakedLayer(
            "wasteland_layer_soaked_wet", MapColor.COLOR_BLACK, SoundType.MUD);
    public static final DeferredBlock<WastelandLayerBlock> WASTELAND_LAYER_SOAKED_DRY = soakedLayer(
            "wasteland_layer_soaked_dry", MapColor.COLOR_GRAY, SoundType.PACKED_MUD);

    private static DeferredBlock<WastelandLayerBlock> soakedLayer(String name, MapColor color, SoundType sound) {
        return BLOCKS.registerBlock(name, WastelandLayerBlock::new, BlockBehaviour.Properties.of()
                .forceSolidOn()
                .mapColor(color)
                .strength(50.0F, BLAST_PROOF)
                .sound(sound)
                .noLootTable()
                .isValidSpawn((state, level, pos, type) -> false));
    }

    /**
     * The black oil around the hole of the wasteland ({@link OilBedBlock}): a bed sunk a little into the plain, always
     * holding the oil. Nothing breaks it by hand, it drops nothing, its steps are thick and wet.
     */
    public static final DeferredBlock<OilBedBlock> OIL_BED = BLOCKS.registerBlock("oil_bed", OilBedBlock::new,
            BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_BLACK)
                    .strength(-1.0F, BLAST_PROOF)
                    .sound(tremor.fluid.OilEffects.BED_SOUND)
                    .noLootTable()
                    .pushReaction(PushReaction.BLOCK)
                    .isValidSpawn((state, level, pos, type) -> false));

    /**
     * The creature's oil as a whole block: never placed in the world, only there to give the renderer a model for the
     * body of the wasteland's wave under its crust of ground.
     */
    public static final DeferredBlock<net.minecraft.world.level.block.Block> OIL_MASS = BLOCKS.registerSimpleBlock(
            "oil_mass", BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_BLACK).strength(-1.0F, BLAST_PROOF)
                    .noLootTable());

    static {
        // The rock in running oil the shafts out of the Depth's cave were walled in (2026-11-21) is gone: the oil is
        // painted on their own rock now. One left in a world saved meanwhile loads as that rock.
        BLOCKS.addAlias(ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "oil_wall"),
                ResourceLocation.withDefaultNamespace("cobbled_deepslate"));
    }

    /**
     * The teeth of the Depth's creature: never placed, only drawn round its maw. Their own textures, vanilla's bone,
     * calcite and dripstone palettes noised pixel by pixel (tools/depth-tooth-texture.py), since vanilla's own pale
     * blocks read as smooth cream cubes or as the bone block one knows.
     */
    public static final java.util.List<DeferredBlock<net.minecraft.world.level.block.Block>> DEPTH_TEETH =
            java.util.stream.IntStream.rangeClosed(1, 4)
                    .mapToObj(n -> BLOCKS.registerSimpleBlock("depth_tooth_" + n, BlockBehaviour.Properties.of()
                            .mapColor(MapColor.QUARTZ).strength(-1.0F, BLAST_PROOF).noLootTable()))
                    .toList();

    /** The black oil as a liquid in the level ({@link tremor.fluid.TremorFluids}). */
    public static final DeferredBlock<net.minecraft.world.level.block.LiquidBlock> OIL = BLOCKS.registerBlock("oil",
            properties -> new net.minecraft.world.level.block.LiquidBlock(tremor.fluid.TremorFluids.OIL.get(),
                    properties), BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_BLACK)
                    .replaceable()
                    .noCollission()
                    .strength(100.0F)
                    .pushReaction(PushReaction.DESTROY)
                    .noLootTable()
                    .liquid()
                    .sound(SoundType.EMPTY));

    /**
     * The trap's thumper ({@link ThumperBlock}): strikes the ground on a redstone signal. An iron rod with a copper plate
     * and a heavy collar of an anvil's iron, as heavy as an anvil to dig; pistons do not move it (a block entity draws
     * its collar).
     */
    public static final DeferredBlock<ThumperBlock> THUMPER = BLOCKS.registerBlock("thumper", ThumperBlock::new,
            BlockBehaviour.Properties.of()
                    .mapColor(MapColor.DEEPSLATE)
                    .strength(3.5F, 6.0F)
                    .requiresCorrectToolForDrops()
                    // Not solid: no oil of a node's pool lies on it (the pool takes the node under it for its middle).
                    .noOcclusion()
                    .sound(SoundType.HEAVY_CORE));
    public static final DeferredItem<BlockItem> THUMPER_ITEM = ITEMS.registerSimpleBlockItem(THUMPER);
    /** When its last stroke began ({@link ThumperBlockEntity}): its collar is drawn from it. */
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<ThumperBlockEntity>> THUMPER_ENTITY =
            BLOCK_ENTITIES.register("thumper",
                    () -> BlockEntityType.Builder.of(ThumperBlockEntity::new, THUMPER.get()).build(null));

    /**
     * The trap's node ({@link NodeBlock}): given by command for now ({@code /tremor trap node}), later by a lair. No
     * loot table (dug out with Silk Touch it drops itself with what it holds, else it bursts); pistons do not move it.
     */
    public static final DeferredBlock<NodeBlock> NODE = BLOCKS.registerBlock("node", NodeBlock::new,
            BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_RED)
                    .strength(2.5F, 6.0F)
                    .requiresCorrectToolForDrops()
                    .sound(SoundType.SCULK_CATALYST)
                    .pushReaction(PushReaction.BLOCK)
                    .noLootTable()
                    .isValidSpawn((state, level, pos, type) -> false));
    public static final DeferredItem<BlockItem> NODE_ITEM = ITEMS.registerItem("node", properties ->
            new BlockItem(NODE.get(), properties) {
                /** Burnt, blown up or pricked on the ground, it bursts there ({@code Traps#lost}). */
                @Override
                public void onDestroyed(net.minecraft.world.entity.item.ItemEntity entity) {
                    super.onDestroyed(entity);
                    tremor.entity.Traps.lost(entity);
                }
            });
    /** What a {@link #NODE} holds. */
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<NodeBlockEntity>> NODE_ENTITY =
            BLOCK_ENTITIES.register("node", () -> BlockEntityType.Builder.of(NodeBlockEntity::new, NODE.get()).build(null));

    /**
     * The walls of a lair in the world ({@code tremor.lair.WorldLairs}): stone black with the creature's oil. Dug as
     * deepslate, it gives cobbled deepslate (the oil is the creature's, not a thing to carry off).
     */
    public static final DeferredBlock<net.minecraft.world.level.block.Block> OILED_STONE = BLOCKS.registerSimpleBlock(
            "oiled_stone", BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_BLACK)
                    .strength(3.0F, 6.0F)
                    .requiresCorrectToolForDrops()
                    .sound(tremor.fluid.OilEffects.BED_SOUND));

    /** The creature's flesh in a lair's socket ({@link LairVeinBlock}), flashing with each beat of the heart. */
    public static final DeferredBlock<LairVeinBlock> LAIR_VEIN = BLOCKS.registerBlock("lair_vein", LairVeinBlock::new,
            BlockBehaviour.Properties.of()
                    .mapColor(MapColor.CRIMSON_HYPHAE)
                    .strength(3.0F, 6.0F)
                    .requiresCorrectToolForDrops()
                    .lightLevel(LairVeinBlock::light)
                    .emissiveRendering((state, level, pos) -> state.getValue(LairVeinBlock.PULSE) % 2 == 1)
                    .sound(SoundType.SCULK));

    /** The heart of a lair in the world ({@link LairHeartBlock}): only touched, never broken. */
    public static final DeferredBlock<LairHeartBlock> LAIR_HEART = BLOCKS.registerBlock("lair_heart",
            LairHeartBlock::new, BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_RED)
                    .strength(-1.0F, BLAST_PROOF)
                    .lightLevel(LairHeartBlock::light)
                    .noOcclusion()
                    .sound(SoundType.SCULK_CATALYST)
                    .pushReaction(PushReaction.BLOCK)
                    .noLootTable()
                    .isValidSpawn((state, level, pos, type) -> false));

    /**
     * The grip on a lair's heart ({@link LairGripBlock}): drawn by the client; only its lit points burst, struck with
     * a pickaxe; never broken as a block. The break sound of a point bursting is wet flesh (its crunch is played with it).
     */
    public static final DeferredBlock<LairGripBlock> LAIR_GRIP = BLOCKS.registerBlock("lair_grip", LairGripBlock::new,
            BlockBehaviour.Properties.of()
                    .mapColor(MapColor.CRIMSON_HYPHAE)
                    .strength(-1.0F, BLAST_PROOF)
                    .lightLevel(LairGripBlock::light)
                    .noOcclusion()
                    .sound(SoundType.SCULK)
                    .pushReaction(PushReaction.BLOCK)
                    .noLootTable()
                    .isValidSpawn((state, level, pos, type) -> false));

    /**
     * The ear of the hollow's events ({@link HollowEarBlock}): broken by hand in a moment, drops nothing. It sounds of
     * wet flesh, the slime block's sounds low (the owner, 2026-11-28: not the sculk's).
     */
    public static final DeferredBlock<HollowEarBlock> HOLLOW_EAR = BLOCKS.registerBlock("hollow_ear",
            properties -> new HollowEarBlock(properties, false), BlockBehaviour.Properties.of()
                    .mapColor(MapColor.CRIMSON_HYPHAE)
                    .strength(1.5F)
                    .noOcclusion()
                    .sound(new SoundType(1.0F, 0.6F, SoundEvents.SLIME_BLOCK_BREAK, SoundEvents.SLIME_BLOCK_STEP,
                            SoundEvents.SLIME_BLOCK_PLACE, SoundEvents.SLIME_BLOCK_HIT, SoundEvents.SLIME_BLOCK_FALL))
                    .pushReaction(PushReaction.DESTROY)
                    .noLootTable()
                    .isValidSpawn((state, level, pos, type) -> false));

    /**
     * The veil between twin hearts of the hollow's events ({@code tremor.hollow.events.Twins}): the hollow's own flesh
     * in the way, broken by hand in about a second, drops nothing. Drawn by the clients
     * ({@code tremor.client.hollow.parts.EventLooks}).
     */
    public static final DeferredBlock<HollowEarBlock> HOLLOW_VEIL = BLOCKS.registerBlock("hollow_veil",
            properties -> new HollowEarBlock(properties, true), BlockBehaviour.Properties.of()
                    .mapColor(MapColor.CRIMSON_HYPHAE)
                    .strength(0.6F)
                    .noOcclusion()
                    .sound(SoundType.SCULK)
                    .pushReaction(PushReaction.BLOCK)
                    .noLootTable()
                    .isValidSpawn((state, level, pos, type) -> false));

    /**
     * The lair's vine set down as a carpet ({@link VineCarpetBlock}), placed as glow lichen is and as soft: no collision,
     * broken in a moment, shears take it whole (a vine a face, {@code loot_table/blocks/lair_vine.json}); it sounds of
     * the sculk's veins. Its item is the vine scraped off a won lair ({@code tremor.lair.VineScrape}): nothing makes it.
     */
    public static final DeferredBlock<VineCarpetBlock> LAIR_VINE = BLOCKS.registerBlock("lair_vine", VineCarpetBlock::new,
            BlockBehaviour.Properties.of()
                    .mapColor(MapColor.CRIMSON_HYPHAE)
                    .replaceable()
                    .noCollission()
                    .strength(0.2F)
                    .sound(SoundType.SCULK_VEIN)
                    .pushReaction(PushReaction.DESTROY));

    public static final DeferredItem<BlockItem> LAIR_VINE_ITEM = ITEMS.registerSimpleBlockItem(LAIR_VINE);

    /** What a {@link #LAIR_VINE} keeps for its clients. */
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<VineCarpetBlockEntity>>
            LAIR_VINE_ENTITY = BLOCK_ENTITIES.register("lair_vine",
            () -> BlockEntityType.Builder.of(VineCarpetBlockEntity::new, LAIR_VINE.get()).build(null));

    /** What a {@link #QUICKSAND} was. */
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<QuicksandBlockEntity>>
            QUICKSAND_ENTITY = BLOCK_ENTITIES.register("quicksand",
            () -> BlockEntityType.Builder.of(QuicksandBlockEntity::new, QUICKSAND.get()).build(null));

    /** What a {@link #RUBBLE_CACHE} holds. */
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<RubbleCacheBlockEntity>>
            RUBBLE_CACHE_ENTITY = BLOCK_ENTITIES.register("rubble_cache",
            () -> BlockEntityType.Builder.of(RubbleCacheBlockEntity::new, RUBBLE_CACHE.get()).build(null));

    /** The item of a {@link #RUBBLE_CACHE} (for {@code /give} and {@code /setblock}; placed, it holds nothing). */
    public static final DeferredItem<BlockItem> RUBBLE_CACHE_ITEM = ITEMS.registerSimpleBlockItem(RUBBLE_CACHE);

    private TremorBlocks() {
    }

    public static void register(IEventBus modBus) {
        BLOCKS.register(modBus);
        BLOCK_ENTITIES.register(modBus);
        ITEMS.register(modBus);
    }
}
