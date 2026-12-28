package tremor;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.gui.ConfigurationScreen;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import net.neoforged.neoforge.common.NeoForge;
import tremor.client.ClientBlackout;
import tremor.client.ClientTremor;
import tremor.client.dev.AutoTest;
import tremor.client.render.DeformationRenderer;
import tremor.client.sound.RustleSound;

@Mod(value = Tremor.MODID, dist = Dist.CLIENT)
public final class TremorClient {
    public TremorClient(IEventBus modBus, ModContainer container) {
        container.registerExtensionPoint(IConfigScreenFactory.class, ConfigurationScreen::new);

        modBus.addListener(DeformationRenderer::onModelBakingCompleted);
        modBus.addListener(tremor.client.render.SleuthRenderer::onModelBakingCompleted);
        modBus.addListener(tremor.client.sound.ResonanceDaze::onEngineLoaded); // a mod bus event
        modBus.addListener(tremor.client.sound.MimicSounds::onEngineLoaded);
        modBus.addListener(tremor.client.SeismographNeedle::onClientSetup);
        modBus.addListener(tremor.client.hollow.SinkOverlay::onRegisterGuiLayers);
        modBus.addListener(tremor.client.wasteland.ArrivalPetals::onRegisterGuiLayers);
        modBus.addListener(tremor.client.hollow.HollowTimeBar::onRegisterGuiLayers);
        modBus.addListener(tremor.client.MarksCounter::onRegisterGuiLayers);
        modBus.addListener(tremor.client.depth.SkipButton::onRegisterGuiLayers);
        modBus.addListener(tremor.client.hint.SpotHints::onRegisterGuiLayers); // the hints at the spot
        modBus.addListener(tremor.client.depth.SkipButton::onRegisterKeys);
        modBus.addListener(tremor.client.echo.EchoView::onRegisterKeys);
        modBus.addListener(tremor.client.HelmetLook::onAddLayers);
        modBus.addListener(tremor.client.HelmetLook::onRegisterModels);
        modBus.addListener(tremor.client.HelmetLook::onModelsBaked);
        tremor.client.depth.SkipButton.init();
        modBus.addListener(tremor.client.DebugProbeHud::onRegisterGuiLayers);
        modBus.addListener(tremor.client.ProbeTool::onRegisterKeys);
        modBus.addListener(tremor.client.QuicksandRenderer::onRegisterRenderers);
        modBus.addListener(tremor.client.ThumperRenderer::onRegisterRenderers);
        modBus.addListener(tremor.client.lair.VineCarpets::onRegisterRenderers);
        modBus.addListener(tremor.client.ThumperRenderer::onRegisterModels);
        modBus.addListener(tremor.client.lair.WorldLairClient::onRegisterRenderers);
        modBus.addListener(tremor.client.lair.LairPaint::onRegisterRenderers);
        modBus.addListener(tremor.client.hollow.WallSleepers::onRegisterRenderers);
        modBus.addListener(tremor.client.hollow.parts.PartsRenderer::onRegisterRenderers); // a mock of the look
        tremor.client.ProbeTool.init();
        tremor.client.ItemDescriptions.init();
        modBus.addListener(tremor.client.hollow.HollowSky::onRegisterDimensionEffects);
        modBus.addListener(tremor.client.wasteland.WastelandSky::onRegisterDimensionEffects);
        modBus.addListener(tremor.client.depth.DepthClient::onRegisterDimensionEffects);
        modBus.addListener(tremor.client.depth.DepthClient::onRegisterParticles);
        modBus.addListener(tremor.client.depth.DepthClient::onClientSetup);
        modBus.addListener(tremor.client.depth.DepthClient::onModelBakingCompleted);
        modBus.addListener(tremor.client.OilClient::onRegisterClientExtensions);
        modBus.addListener(tremor.client.hollow.CachePullClient::onRegisterClientExtensions); // the careful pull
        modBus.addListener(tremor.client.render.LensType::onRegisterNamedRenderTypes);
        modBus.addListener((net.neoforged.neoforge.client.event.RegisterShadersEvent event) -> {
            try {
                tremor.client.echo.EchoView.onRegisterShaders(event);
            } catch (java.io.IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        });

        IEventBus game = NeoForge.EVENT_BUS;
        tremor.client.render.RenderStats.stage(game, "ground", DeformationRenderer::onRenderLevelStage);
        tremor.client.render.RenderStats.stage(game, "sleuths", tremor.client.render.SleuthRenderer::onRenderLevelStage);
        tremor.client.render.RenderStats.stage(game, "cache pull", tremor.client.hollow.CachePullClient::onRenderLevelStage); // the careful pull (a mock)
        game.addListener(tremor.client.hollow.CachePullClient::onClientTick);
        // The membranes of flesh cut open with a blade (a mock).
        tremor.client.render.RenderStats.stage(game, "membranes", tremor.client.hollow.cut.MembraneClient::onRenderLevelStage);
        game.addListener(tremor.client.hollow.cut.MembraneClient::onClientTick);
        game.addListener(tremor.client.hollow.cut.MembraneClient::onInteraction);
        game.addListener(tremor.client.hollow.cut.MembraneClient::onHighlight);
        game.addListener(tremor.client.hollow.cut.MembraneClient::onPlayerTickPost);
        // The hints at the spot: the view they are placed by, when each shows, and the places that tell their things.
        game.addListener(tremor.client.hint.SpotHints::onRenderLevelStage);
        game.addListener(tremor.client.hint.SpotHints::onClientTick);
        game.addListener(tremor.client.hint.SpotHints::onLoggingOut);
        game.addListener(tremor.client.hollow.parts.PartHints::onClientTick);
        game.addListener(tremor.client.depth.DepthHints::onClientTick);
        game.addListener(tremor.client.hint.BlockHints::onClientTick);
        game.addListener(tremor.client.hollow.parts.PartsTouch::onPlayerTickPost); // the grip's tentacles, door cords
        game.addListener(tremor.client.hollow.parts.TentacleLooks::onPlayerTickPost); // the strands across the way
        game.addListener(tremor.client.hollow.parts.TentacleLooks::onInteraction);
        game.addListener(tremor.client.hollow.parts.HollowWatch::onCameraAngles); // a film's still camera (test only)
        game.addListener(net.neoforged.bus.api.EventPriority.LOWEST, tremor.client.hollow.parts.HollowWatch::onCameraDistance);
        game.addListener(tremor.client.DebugScramble::onDebugText);
        // No overworld rain or thunder in the mod's own dimensions.
        game.addListener(tremor.client.NoWeather::onClientTick);
        game.addListener(tremor.client.NoWeather::onRenderFrame);
        game.addListener(ClientTremor::onLoggingOut);
        game.addListener(tremor.client.DebugProbeHud::onLoggingOut);
        game.addListener(tremor.client.ProbeTool::onClientTick);
        game.addListener(tremor.client.ProbeTool::onMouseScroll);
        game.addListener(tremor.client.ProbeTool::onInteraction);
        game.addListener(tremor.client.depth.DepthClient::onInteraction);
        game.addListener(DeformationRenderer::onLoggingOut);
        game.addListener(RustleSound::onClientTick);
        game.addListener(tremor.client.sound.SoundFades::onClientTick);
        game.addListener(RustleSound::onLoggingOut);
        game.addListener(ClientBlackout::onRenderFrame);
        // Lowest priority: the black goes above everything else drawn on the HUD.
        game.addListener(EventPriority.LOWEST, ClientBlackout::onRenderGui);
        game.addListener(EventPriority.LOWEST, true, RenderGuiEvent.Pre.class, ClientBlackout::onRenderGuiCancelled);
        game.addListener(ClientBlackout::onScreenRender);
        game.addListener(ClientBlackout::onRespawn);
        game.addListener(ClientBlackout::onLoggingOut);
        game.addListener(tremor.client.awakening.ClientAwakening::onLoggingOut);
        game.addListener(tremor.client.hollow.ClientHollow::onLoggingOut);
        game.addListener(tremor.client.hollow.ClientHollow::onClientTick);
        // Lowest priority: the root's part is taken out of the view after other mods changed it.
        game.addListener(EventPriority.LOWEST, tremor.client.awakening.ClientRoot::onComputeFovModifier);
        // A rooted player's client holds it too: no movement keys, no sprint, no sideways momentum.
        game.addListener(tremor.client.awakening.ClientRoot::onMovementInput);
        game.addListener(tremor.client.awakening.ClientRoot::onPlayerTickPre);
        game.addListener(tremor.client.awakening.ClientRoot::onPlayerTickPost);
        // The node's pulse and the pull of the ground first: the sounds of the hollow follow them in the same tick.
        game.addListener(tremor.client.hollow.HollowPulse::onClientTick);
        game.addListener(tremor.client.hollow.HollowPaths::onClientTick);
        game.addListener(tremor.client.hollow.HollowDraught::onClientTick);
        game.addListener(tremor.client.hollow.HollowPulseFloor::onClientTick);
        tremor.client.render.RenderStats.stage(game, "hollow beat floor", tremor.client.hollow.HollowPulseFloor::onRenderLevelStage);
        // After the paths: the vein is traced again from the maps they walked.
        game.addListener(tremor.client.hollow.HollowEntryFlesh::onClientTick); // before the web: under it
        tremor.client.render.RenderStats.stage(game, "hollow entry flesh", tremor.client.hollow.HollowEntryFlesh::onRenderLevelStage);
        game.addListener(tremor.client.hollow.HollowVein::onClientTick);
        tremor.client.render.RenderStats.stage(game, "hollow vein", tremor.client.hollow.HollowVein::onRenderLevelStage);
        game.addListener(tremor.client.hollow.HollowWeb::onClientTick);
        tremor.client.render.RenderStats.stage(game, "hollow web", tremor.client.hollow.HollowWeb::onRenderLevelStage);
        tremor.client.render.RenderStats.stage(game, "hollow parts", tremor.client.hollow.parts.PartsRenderer::onRenderLevelStage); // over the web: a mock of the look
        game.addListener(tremor.client.hollow.HollowSink::onClientTick);
        game.addListener(tremor.client.hollow.HollowSight::onClientTick);
        // After the pulse: the wake of its rings counts a ring passing under the player for the sounds that follow.
        game.addListener(tremor.client.hollow.HollowWake::onClientTick);
        // The black fog of the hollow, at the lowest priority (also when cancelled): over what other mods set.
        game.addListener(EventPriority.LOWEST, true, net.neoforged.neoforge.client.event.ViewportEvent.RenderFog.class,
                tremor.client.hollow.HollowFog::onRenderFog);
        game.addListener(EventPriority.LOWEST, tremor.client.hollow.HollowFog::onComputeFogColor);
        game.addListener(tremor.client.hollow.HollowFog::onRenderFrame); // under a shader pack: its dark to the fog's
        // The wasteland prototype: its haze, and the pull into the black water.
        game.addListener(EventPriority.LOWEST, true, net.neoforged.neoforge.client.event.ViewportEvent.RenderFog.class,
                tremor.client.wasteland.WastelandSky::onRenderFog);
        game.addListener(tremor.client.wasteland.WastelandGround::onMovementInput);
        game.addListener(tremor.client.wasteland.WastelandGround::onPlayerTickPre);
        game.addListener(tremor.client.wasteland.WastelandGround::onLoggingOut);
        game.addListener(tremor.client.wasteland.BellyEndingClient::onPlayerTickPre);
        game.addListener(tremor.client.wasteland.BellyEndingClient::onLoggingOut);
        tremor.client.render.RenderStats.stage(game, "belly stain", tremor.client.wasteland.BellyStainPaint::onRenderLevelStage);
        game.addListener(tremor.client.wasteland.BellyStainPaint::onLoggingOut);
        tremor.client.render.RenderStats.stage(game, "swallow ring", tremor.client.awakening.SwallowRingPaint::onRenderLevelStage);
        game.addListener(tremor.client.awakening.SwallowRingPaint::onLoggingOut);
        tremor.client.render.RenderStats.stage(game, "hill stain", tremor.client.wasteland.HillReachPaint::onRenderLevelStage);
        tremor.client.lair.LairClient.register(game);
        game.addListener(tremor.client.wasteland.AbyssLight::onClientTick);
        game.addListener(tremor.client.wasteland.WastelandPilot::onClientTick);
        // After the haze above: the wave darkens and closes it as it comes, moves the air and shakes the view.
        game.addListener(EventPriority.LOWEST, true, net.neoforged.neoforge.client.event.ViewportEvent.RenderFog.class,
                tremor.client.wasteland.WaveDread::onRenderFog);
        game.addListener(EventPriority.LOWEST, tremor.client.wasteland.WaveDread::onComputeFogColor);
        game.addListener(tremor.client.wasteland.WaveDread::onComputeCameraAngles);
        game.addListener(tremor.client.wasteland.WaveDread::onClientTick);
        game.addListener(tremor.client.wasteland.ArrivalPetals::onClientTick);
        // The mirage: pieces of the player's own world glitching far off as the avalanche comes.
        game.addListener(tremor.client.render.MirageRenderer::onClientTick);
        tremor.client.render.RenderStats.stage(game, "mirage", tremor.client.render.MirageRenderer::onRenderLevelStage);
        game.addListener(tremor.client.render.MirageRenderer::onLoggingOut);
        // The Depth prototype: its water's fog, the marine snow, the push away from the creature, the creature.
        game.addListener(EventPriority.LOWEST, true, net.neoforged.neoforge.client.event.ViewportEvent.RenderFog.class,
                tremor.client.depth.DepthClient::onRenderFog);
        game.addListener(EventPriority.LOWEST, tremor.client.depth.DepthClient::onComputeFogColor);
        game.addListener(tremor.client.depth.DepthClient::onClientTick);
        game.addListener(tremor.client.depth.DepthClient::onCameraAngles);
        game.addListener(tremor.client.depth.DepthClient::onCameraDistance);
        game.addListener(tremor.client.depth.DepthClient::onPlayerTickPre);
        game.addListener(tremor.client.depth.DepthClient::onMovementInput);
        game.addListener(tremor.client.depth.DepthStop::onMovementInput);
        game.addListener(tremor.client.depth.DepthStop::onPlayerTickPre);
        game.addListener(tremor.client.depth.DepthStop::onRenderFrame);
        game.addListener(tremor.client.depth.DepthStop::onClientTick);
        game.addListener(tremor.client.depth.DepthClient::onLoggingOut);
        tremor.client.render.RenderStats.stage(game, "depth creature", tremor.client.render.DepthRenderer::onRenderLevelStage);
        // The wasteland's wave beyond the terrain loaded (a short render distance).
        tremor.client.render.RenderStats.stage(game, "wave far", tremor.client.render.WaveFar::onRenderLevelStage);
        // An overfull node bursts in nine waves, and the big creature comes down out of the sky.
        tremor.client.render.RenderStats.stage(game, "burst", tremor.client.render.BurstRenderer::onRenderLevelStage);
        game.addListener(tremor.client.render.BurstRenderer::onClientTick);
        game.addListener(tremor.client.render.BurstRenderer::onRenderFrame);
        game.addListener(tremor.client.render.BurstRenderer::onCameraAngles);
        game.addListener(tremor.client.render.BurstRenderer::onRenderFog);
        game.addListener(tremor.client.render.BurstRenderer::onFogColour);
        // The world heard as the creature hears it, over all that is drawn.
        game.addListener(EventPriority.LOWEST, tremor.client.echo.EchoView::onRenderLevelStage);
        game.addListener(tremor.client.echo.EchoView::onClientTick);
        game.addListener(tremor.client.echo.EchoView::onRenderHand);
        game.addListener(EventPriority.LOWEST, tremor.client.echo.EchoView::onHands);
        game.addListener(tremor.client.echo.EchoView::onFrameDone);
        // The huge one's maw closing round a player its police brought.
        tremor.client.render.RenderStats.stage(game, "maw", tremor.client.render.MawRenderer::onRenderLevelStage);
        game.addListener(tremor.client.render.MawRenderer::onClientTick);
        game.addListener(tremor.client.render.MawRenderer::onCameraAngles);
        // Under a shader pack, its stand-in in the pack's shadow pass, drawn there with the local player.
        game.addListener(tremor.client.render.DepthShadow::onRenderPlayer);
        // The quiet stretches' small events, after the creature (a lantern to falter is picked as it draws them).
        game.addListener(tremor.client.render.DepthQuietRenderer::onClientTick);
        tremor.client.render.RenderStats.stage(game, "depth quiet", tremor.client.render.DepthQuietRenderer::onRenderLevelStage);
        // Under a shader pack the Depth's water fog and the oil's, laid over the pack's finished frame.
        tremor.client.render.RenderStats.stage(game, "pack fog", tremor.client.render.PackFog::onRenderLevelStage);
        // After it: under a pack the light over the abyss is drawn over the laid haze, as the plain game draws it.
        tremor.client.render.RenderStats.stage(game, "abyss light", tremor.client.wasteland.AbyssLight::onRenderLevelStage);
        tremor.client.render.RenderStats.stage(game, "oil creature", tremor.client.render.OilRenderer::onRenderLevelStage);
        game.addListener(tremor.client.render.OilRenderer::onClientTick);
        // No running in the hollow: the sprint key is let go before the player's tick, a sprint stopped after it
        // (and a sprint's push taken off a jump).
        game.addListener(tremor.client.hollow.HollowEcho::onPlaySound);
        game.addListener(tremor.client.hollow.HollowEcho::onClientTick);
        game.addListener(tremor.client.hollow.HollowStride::onPlayerTickPre);
        game.addListener(tremor.client.hollow.HollowStride::onPlayerTickPost);
        game.addListener(tremor.client.hollow.HollowStride::onJump);
        // The emerging hill's clock first too: its rumble follows it in the same tick.
        game.addListener(tremor.client.awakening.ClientEmerge::onClientTick);
        // The trial's sounds: after the wasteland's, the Depth's and the lairs' own ticks, which tell them of this tick.
        tremor.client.sound.TrialSoundscape.register(game);
        game.addListener(tremor.client.sound.AwakeningSounds::onClientTick);
        game.addListener(tremor.client.sound.AwakeningSounds::onLoggingOut);
        game.addListener(tremor.client.sound.WorldSilence::onClientTick);
        // Lowest priority: the silence wraps the sound other mods settled on.
        game.addListener(EventPriority.LOWEST, tremor.client.sound.WorldSilence::onPlaySound);
        // Lowest too: no other mod's pick of a track plays in the mod's own places.
        game.addListener(EventPriority.LOWEST, true, net.neoforged.neoforge.client.event.SelectMusicEvent.class,
                tremor.client.sound.WorldSilence::onSelectMusic);
        game.addListener(tremor.client.sound.WorldSilence::onLoggingOut);
        game.addListener(tremor.client.sound.WorldSilence::onLevelUnload);
        // Fired on the sound engine's thread.
        game.addListener(tremor.client.sound.WorldSilence::onSoundStarted);
        game.addListener(tremor.client.sound.WorldSilence::onStreamStarted);
        // The Depth's first meeting: every sound slows and hushes with its run's time (after the silence, which it sets).
        game.addListener(tremor.client.sound.StillSounds::onClientTick);
        game.addListener(tremor.client.sound.StillSounds::onSoundStarted);
        game.addListener(tremor.client.sound.StillSounds::onStreamStarted);
        game.addListener(tremor.client.sound.ResonanceDaze::onClientTick);
        game.addListener(tremor.client.sound.ResonanceDaze::onSoundStarted);
        game.addListener(tremor.client.sound.ResonanceDaze::onStreamStarted);
        game.addListener(tremor.client.sound.MimicSounds::onSoundStarted); // the sound thread
        game.addListener(tremor.client.sound.MimicSounds::onStreamStarted);

        // Dev-only scripted run (gradlew runClientAutotest), left out of the players' jar (build.gradle).
        if (System.getProperty("tremor.autotest") != null) {
            AutoTest.init(modBus);
        }
    }
}
