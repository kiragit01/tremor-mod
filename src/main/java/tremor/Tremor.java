package tremor;

import com.mojang.logging.LogUtils;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.fml.loading.FMLEnvironment;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.VanillaGameEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingDropsEvent;
import net.minecraftforge.event.entity.living.LivingFallEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.event.level.ExplosionEvent;
import net.minecraftforge.event.level.PistonEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import org.slf4j.Logger;
import tremor.awakening.AwakeningManager;
import tremor.awakening.Craters;
import tremor.awakening.EdgeExits;
import tremor.awakening.Outcomes;
import tremor.block.TremorBlocks;
import tremor.command.TremorCommands;
import tremor.config.TremorConfig;
import tremor.debug.DebugParticles;
import tremor.entity.TremorManager;
import tremor.hearing.VibrationListener;
import tremor.hollow.HollowManager;
import tremor.hollow.HollowRules;
import tremor.hollow.SprintLock;
import tremor.hollow.level.HollowLevels;
import tremor.network.TremorNetwork;
import tremor.sound.TremorSounds;
import tremor.spawn.NaturalSpawner;
import tremor.world.LevelVoxelView;

@Mod(Tremor.MODID)
public final class Tremor {
    public static final String MODID = "tremor";
    public static final Logger LOGGER = LogUtils.getLogger();

    public Tremor() {
        IEventBus modBus = FMLJavaModLoadingContext.get().getModEventBus();
        TremorSwitch.init(); // the game rule doTremor
        ModLoadingContext.get().registerConfig(ModConfig.Type.COMMON, TremorConfig.COMMON_SPEC);
        ModLoadingContext.get().registerConfig(ModConfig.Type.CLIENT, TremorConfig.CLIENT_SPEC);

        TremorNetwork.register();
        TremorSounds.register(modBus);
        tremor.particle.TremorParticles.register(modBus);
        tremor.effect.TremorEffects.register(modBus);
        TremorBlocks.register(modBus);
        tremor.lair.LairEntities.register(modBus);
        tremor.lair.LairGen.register(modBus); // the lair as a structure of the world's generation
        tremor.hollow.HollowEntities.register(modBus);
        tremor.fluid.TremorFluids.register(modBus);
        tremor.item.TremorItems.register(modBus);
        tremor.advancement.TremorTriggers.register(modBus); // the moments the hints (advancements) open at
        modBus.addListener((net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent event) ->
                event.enqueueWork(tremor.item.ResonanceArrowItem::registerDispenser));
        tremor.hollow.HollowDrops.register(modBus);

        IEventBus game = MinecraftForge.EVENT_BUS;
        game.addListener(TremorCommands::register);
        game.addListener(tremor.hearing.Echolocation::onServerTick);
        game.addListener(tremor.hearing.Echolocation::onServerStopped);
        game.addListener(tremor.hearing.Echolocation::onPlayerLoggedOut);
        // Lowest priority: a death another listener cancelled is none.
        game.addListener(EventPriority.LOWEST, false, LivingDeathEvent.class, tremor.hearing.Echolocation::onLivingDeath);
        game.addListener(tremor.awakening.NodeBurst::onServerTick);
        game.addListener(tremor.awakening.NodeBurst::onServerStopping);
        game.addListener(tremor.hollow.HollowDigging::onBreakSpeed);
        game.addListener(tremor.hollow.HollowDigging::onPlace);
        game.addListener(tremor.hollow.HollowDigging::onPlayerTick);
        game.addListener(tremor.hollow.HollowDigging::onChangedDimension);
        game.addListener(tremor.hollow.HollowLight::onPlayerTick);
        game.addListener(tremor.hollow.HollowLight::onChangedDimension);
        game.addListener(tremor.hollow.HollowLight::onPlayerLoggedOut);
        game.addListener(tremor.hollow.HollowLight::onServerStopped);
        // The trial (the wasteland, the Depth, the belly's ending): what holds for its player.
        game.addListener(tremor.depth.TrialRules::onLivingDamage);
        game.addListener(tremor.depth.TrialRules::onUseTotem);
        game.addListener(EventPriority.HIGHEST, false, LivingDropsEvent.class, tremor.depth.TrialRules::onLivingDrops);
        game.addListener(tremor.depth.TrialRules::onExperienceDrop);
        game.addListener(tremor.depth.TrialRules::onPlayerTick);
        game.addListener(tremor.depth.TrialRules::onPlace);
        game.addListener(tremor.depth.TrialRules::onBreakSpeed);

        game.addListener(TremorManager::onLevelLoad);
        game.addListener(TremorManager::onLevelUnload);
        game.addListener(TremorManager::onBlockBreak);
        game.addListener(TremorManager::onLevelTick);
        // After the entities' tick: the routes for filming go on.
        game.addListener(tremor.entity.Routes::onLevelTick);
        game.addListener(tremor.entity.Routes::onServerStopped);
        game.addListener(tremor.entity.Devour::onLevelTick);
        game.addListener(tremor.entity.Crown::onLevelTick);
        game.addListener(tremor.entity.Devour::onDrops);
        // Lowest priority: marks what a dead player's drops are once every other listener has had them.
        game.addListener(EventPriority.LOWEST, false, LivingDropsEvent.class, tremor.entity.Devour::onPlayerDrops);
        game.addListener(tremor.entity.Devour::onToss);
        game.addListener(tremor.entity.Devour::onEntityJoin);
        game.addListener(tremor.entity.Gnaw::onEntityJoin);
        game.addListener(tremor.entity.Devour::onServerStopped);
        game.addListener(tremor.entity.Frenzy::onItemToss);
        game.addListener(tremor.entity.Frenzy::onLevelTick);
        game.addListener(tremor.entity.Frenzy::onServerStopped);
        game.addListener(tremor.entity.Ritual::onLevelTick);
        game.addListener(tremor.entity.Ritual::onServerStopped);
        // Highest priority: the multitude is let go before the Awakenings' mud goes back and TremorManager drops its runtimes.
        game.addListener(EventPriority.HIGHEST, false, ServerStoppingEvent.class, tremor.entity.Ritual::onServerStopping);
        game.addListener(tremor.entity.StalactiteCrawlers::onLevelTick);
        game.addListener(EventPriority.LOWEST, tremor.entity.StalactiteCrawlers::onBlockBreak); // a cancel wins
        game.addListener(tremor.entity.StalactiteCrawlers::onServerStopped);
        game.addListener(tremor.entity.Listeners::onLevelTick);
        game.addListener(EventPriority.LOWEST, tremor.entity.Listeners::onBlockBreak);
        game.addListener(tremor.entity.Listeners::onServerStopped);
        game.addListener(tremor.entity.ResonanceArrows::onEntityJoin);
        game.addListener(tremor.entity.ResonanceArrows::onLevelTick);
        game.addListener(tremor.entity.ResonanceArrows::onImpact);
        game.addListener(tremor.entity.ResonanceArrows::onUseItem);
        game.addListener(tremor.hollow.Marks::onClone);
        game.addListener(tremor.depth.Depth::onClone);
        game.addListener(tremor.entity.ResonanceArrows::onServerStopped);
        game.addListener(tremor.entity.Traps::onLevelTick);
        game.addListener(tremor.entity.Traps::onPlayerTick);
        game.addListener(tremor.entity.Traps::onLivingDeath);
        game.addListener(EventPriority.LOWEST, tremor.entity.Traps::onItemExpire); // after any that gives it more time
        game.addListener(tremor.entity.Traps::onServerStopped);
        game.addListener(tremor.entity.Jukeboxes::onLevelTick);
        game.addListener(EventPriority.NORMAL, false, net.minecraftforge.event.PlayLevelSoundEvent.AtPosition.class,
                tremor.entity.Mimic::onSound);
        game.addListener(EventPriority.NORMAL, false, net.minecraftforge.event.PlayLevelSoundEvent.AtEntity.class,
                tremor.entity.Mimic::onSound);
        game.addListener(tremor.entity.Herds::onLevelTick);
        game.addListener(tremor.entity.Processions::onLevelTick);
        game.addListener(tremor.entity.Processions::onServerStopped);
        game.addListener(tremor.entity.NightEvents::onLevelTick);
        game.addListener(tremor.entity.NightEvents::onClone);
        game.addListener(tremor.entity.NightEvents::onServerStopped);
        game.addListener(tremor.entity.Jukeboxes::onServerStopped);
        tremor.lair.WorldLairs.register(game);
        tremor.lair.LairGen.registerGame(game);
        tremor.lair.FarBeat.register(game);
        tremor.lair.OilSplashes.register(game);
        game.addListener(tremor.hearing.Voices::onLevelTick);
        game.addListener(tremor.hearing.Voices::onPlayerLoggedIn);
        // Lowest priority, cancelled ones included: what matters is the final state of the world.
        game.addListener(EventPriority.LOWEST, true, BlockEvent.NeighborNotifyEvent.class,
                TremorManager::onNeighborNotify);
        game.addListener(EventPriority.LOWEST, true, BlockEvent.NeighborNotifyEvent.class,
                tremor.block.VineCarpetBlockEntity::onNeighborNotify);
        game.addListener(EventPriority.LOWEST, false, ExplosionEvent.Detonate.class, TremorManager::onExplosion);
        game.addListener(EventPriority.LOWEST, false, PistonEvent.Post.class, TremorManager::onPistonMoved);
        game.addListener(TremorManager::onChunkLoad);
        game.addListener(TremorManager::onPlayerLoggedIn);
        game.addListener(TremorManager::onPlayerChangedDimension);
        game.addListener(TremorManager::onPlayerRespawn);
        game.addListener(TremorManager::onServerStopping);
        // Hearing (SPEC 7). Lowest priority: a game event or fall another mod cancels is not heard.
        game.addListener(EventPriority.LOWEST, false, VanillaGameEvent.class, VibrationListener::onGameEvent);
        game.addListener(EventPriority.LOWEST, false, LivingFallEvent.class, VibrationListener::onLivingFall);
        game.addListener(LevelVoxelView::onTagsUpdated);
        // Natural spawn (SPEC 11).
        game.addListener(NaturalSpawner::onLevelTick);
        game.addListener(NaturalSpawner::onLevelUnload);
        // After TremorManager's tick listener: draws the state of this tick.
        game.addListener(DebugParticles::onLevelTick);
        game.addListener(DebugParticles::onServerStopping);
        game.addListener(tremor.debug.DebugProbe::onPlayerTick);
        game.addListener(tremor.debug.DebugProbe::onPlayerLoggedOut);
        game.addListener(tremor.debug.DebugProbe::onServerStopped);
        // The hollow (SPEC 9, 12): its events, and the rules inside it.
        game.addListener(HollowManager::onServerTick);
        // The wasteland, a prototype of 1.5.0's opening act, entered by a debug command.
        game.addListener(tremor.wasteland.Wasteland::onServerTick);
        game.addListener(tremor.wasteland.Wasteland::onPlayerLoggedOut);
        game.addListener(tremor.wasteland.Wasteland::onLivingDeath);
        game.addListener(tremor.wasteland.Wasteland::onChangedDimension);
        game.addListener(tremor.wasteland.Wasteland::onServerStopping);
        game.addListener(tremor.wasteland.Wasteland::onServerStopped);
        game.addListener(tremor.wasteland.WastelandScene::onChunkLoad);
        game.addListener(tremor.wasteland.WastelandScene::onChunkLoadOld);
        game.addListener(EventPriority.LOW, false, net.minecraftforge.event.entity.EntityJoinLevelEvent.class,
                tremor.wasteland.Swallowing::onEntityJoin);
        game.addListener(tremor.wasteland.Swallowing::onPearlLand);
        game.addListener(tremor.wasteland.Swallowing::onServerTick);
        game.addListener(tremor.wasteland.Swallowing::onServerStopped);
        game.addListener(tremor.wasteland.BellyEnding::onServerTick);
        game.addListener(tremor.wasteland.BellyEnding::onPlayerLoggedOut);
        game.addListener(tremor.wasteland.BellyEnding::onLivingDeath);
        game.addListener(tremor.wasteland.BellyEnding::onChangedDimension);
        game.addListener(tremor.wasteland.BellyEnding::onServerStopping);
        game.addListener(tremor.wasteland.BellyEnding::onEntityJoin);
        game.addListener(tremor.wasteland.BellyEnding::onEntityInteract);
        // The Depth, a prototype of the first frame of 1.5.0's second act, entered by a debug command.
        game.addListener(tremor.depth.Depth::onServerTick);
        game.addListener(tremor.depth.TrialRuns::onServerTick);
        game.addListener(tremor.depth.TrialRuns::onServerStopped);
        game.addListener(tremor.depth.Depth::onItemToss);
        game.addListener(tremor.depth.Depth::onEntityJoin);
        game.addListener(tremor.depth.Slides::onBlockBreak);
        game.addListener(tremor.depth.Slides::onServerTick);
        game.addListener(tremor.depth.Slides::onServerStopped);
        game.addListener(tremor.depth.Depth::onPlayerLoggedOut);
        game.addListener(tremor.depth.Depth::onLivingDeath);
        game.addListener(tremor.depth.Depth::onChangedDimension);
        game.addListener(tremor.depth.Depth::onServerStopping);
        // The oil's own drops and sounds (client side of the tick), instead of water's.
        game.addListener(tremor.fluid.OilEffects::onPlayerTick);
        game.addListener(TremorSwitch::onServerTick);
        game.addListener(HollowManager::onPlayerLoggedOut);
        game.addListener(HollowManager::onServerStopped);
        // The level inside the hollow (SPEC 9, stage 4c); HollowManager prepares and ticks it.
        game.addListener(HollowLevels::onServerStopped);
        game.addListener(HollowRules::onRightClickBlock);
        game.addListener(HollowRules::onRightClickItem);
        game.addListener(HollowRules::onToolModification);
        game.addListener(HollowRules::onItemFished);
        game.addListener(HollowRules::onBlockPlace);
        // Lowest priority: a placing is the player's once everyone else let it be.
        game.addListener(EventPriority.LOWEST, false, BlockEvent.EntityPlaceEvent.class, HollowRules::onBlockPlaced);
        // Lowest priority, cancelled ones included: the block changed whatever the listeners did.
        game.addListener(EventPriority.LOWEST, true, BlockEvent.NeighborNotifyEvent.class,
                HollowRules::onNeighborNotify);
        game.addListener(HollowRules::onBlockBreak);
        game.addListener(HollowRules::onPistonMove);
        // Lowest priority: takes the blocks away from the explosion after everyone else saw them.
        game.addListener(EventPriority.LOWEST, false, ExplosionEvent.Detonate.class, HollowRules::onExplosion);
        game.addListener(HollowRules::onServerTick);
        game.addListener(HollowRules::onServerStopped);
        game.addListener(HollowRules::onPotentialSpawns);
        game.addListener(HollowRules::onEntityJoinLevel);
        game.addListener(HollowRules::onEntityLeaveLevel);
        game.addListener(HollowRules::onTravelToDimension);
        game.addListener(HollowRules::onEnderPearl);
        // High priority: a player dead in the hollow has their things go into the belly before anyone else takes them.
        game.addListener(EventPriority.HIGH, false, LivingDropsEvent.class, HollowRules::onLivingDrops);
        game.addListener(HollowRules::onExperienceDrop);
        // High priority: before HollowManager's listener ends the event (the place to drop at is still known).
        game.addListener(EventPriority.HIGH, false, PlayerEvent.PlayerLoggedOutEvent.class, HollowRules::onPlayerLoggedOut);
        // No running in the hollow, whatever the client sends.
        game.addListener(SprintLock::onPlayerTick);
        // The careful pull out of a cache (a mock, easy to remove with its class).
        game.addListener(tremor.hollow.CarefulPull::onLeftClickBlock);
        // The hollow's ear: its feelers cut by a blade or shears.
        game.addListener(tremor.hollow.events.Ear::onLeftClickBlock);
        game.addListener(tremor.hollow.events.Ear::onRightClickBlock);
        game.addListener(tremor.hollow.CarefulPull::onBreakSpeed);
        game.addListener(tremor.hollow.CarefulPull::onPlayerTick);
        // The membranes of flesh cut open with a blade (a mock, easy to remove with its package).
        game.addListener(tremor.hollow.cut.Membranes::onLevelTick);
        game.addListener(tremor.hollow.cut.Membranes::onServerStopping);
        // The Awakening (SPEC 9, stage 4b). Its tick comes after TremorManager's: it sees the stage of this tick.
        game.addListener(AwakeningManager::onLevelTick);
        game.addListener(AwakeningManager::onLevelUnload);
        game.addListener(AwakeningManager::onPlayerLoggedOut);
        game.addListener(AwakeningManager::onPlayerChangedDimension);
        game.addListener(AwakeningManager::onPlayerRespawn);
        game.addListener(AwakeningManager::onPlayerLoggedIn);
        // Lowest priority: a death another listener cancelled is none.
        game.addListener(EventPriority.LOWEST, false, LivingDeathEvent.class, AwakeningManager::onLivingDeath);
        game.addListener(AwakeningManager::onLivingDrops);
        // Highest priority: the fall of a rooted target does not happen, for anybody else either.
        game.addListener(EventPriority.HIGHEST, false, LivingFallEvent.class, AwakeningManager::onLivingFall);
        // High priority: the entities go deep before TremorManager drops its runtimes.
        game.addListener(EventPriority.HIGH, false, ServerStoppingEvent.class, AwakeningManager::onServerStopping);
        // The craters of defeats and edge escapes (SPEC 9 "Исходы"), dug over many ticks.
        game.addListener(Craters::onServerTick);
        game.addListener(Craters::onServerStopped);
        // The things that waited for the crater of a defeat lie at its swallow point, while the levels are there.
        game.addListener(Outcomes::onServerStopping);
        game.addListener(EventPriority.LOW, false, LivingDropsEvent.class, tremor.entity.Frenzy::onPlayerDrops);
        // Where escapes through the edge come out (SPEC 9 "Побег"), once the real chunks there are loaded.
        game.addListener(EdgeExits::onServerTick);
        game.addListener(EdgeExits::onServerStopped);
        // A player who survived a defeat is weakened once out of the hollow.
        HollowManager.addEndListener(Outcomes::onHollowEnded);
        HollowManager.addEndListener(AwakeningManager::onHollowEnded);
        HollowManager.addEndListener(HollowLevels::onHollowEnded);
        // What a death in the trial leaves in the world: the pool, the lair, the way back.
        tremor.lair.Lairs.register(game);

        if (FMLEnvironment.dist == Dist.CLIENT) {
            TremorClient.init(modBus);
        }
    }
}
