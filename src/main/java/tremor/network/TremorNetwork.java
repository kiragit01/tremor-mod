package tremor.network;

import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

public final class TremorNetwork {
    // 44: a won world lair's time in its heart message (its web dries away); 45: the wasteland's mirage;
    // 46: the wasteland's sleeping hills; 47: the membranes of flesh and the cutting of them (a mock); 48: a sleeping
    // hill's last touch in the wasteland payload; 49: the shaft out of the Depth's cave, the oil painted on its rock;
    // 50: the Depth's oil word tells its body and stains only when they change (same); 51: the Depth's looks the game
    // does not use gone (the 1:8 model's payload, the eye's width, the skins', maws' and oil's looks); 52: the Awakening's
    // word without the swallow's looks, the bog's puddle word gone; 53: a sleuth's word tells its point in the world (on
    // walls and roofs too); 54: a membrane's look may carry the seam's old test look (Membrane.STEPPED); 55: one sleuths'
    // word a tick to each player for all of them, packed small (Compact); 56: the lair payload's MEND kind, a block a
    // world lair mends (the clients draw its vines); 57: the faces of a won world lair's web the shears took off (vine);
    // 58 on main: the oil splashes round the living lairs near a player and the spots broken clean (TremorSplashPayload)
    // 58 to 67 on proto/nests. 58: the strand of a lair cave's main nest (nest); 59: who it holds, its tentacles struck (nest), a stroke at one
    // (nest_strike); 60: where along the strand hauling someone a stroke went (nest_strike) and it was struck last (nest);
    // 61: the anger a nest's strand was sent at with each sound, and the nest's anger now (nest)
    // 62: a strand that only clings in a lair's closing (nest: phase 5, the player it clings to)
    // 63: each sound a strand is sent to tells how far it had grown back (nest legs, six numbers)
    // 64: a nest's strands, up to three (nest and nest_strike: which strand; nest: where it hangs whoever it holds)
    // 65: a nest's heart (nest_heart: its life and most, its healing, when struck); 66: its tulip's snakes (nest_heart);
    // 67: when a nest died (nest_heart)
    // 68: main's 58 and proto/nests' 67 together
    // 69: the push of a hit on a hung body (nest); 70: a snake parried and cut (nest_heart, nest_strike)
    // 71: a nest's tulip's roots, loose or drawn back, each in the rock, pulled out or tied (nest_heart)
    // 72: a root pulled: how far drawn out, toward where, when it jerked back (nest_heart); a hold on one (nest_strike)
    // 73: a root tied: how far the vine is wound round it, when the last was tied (nest_heart)
    // 69 on proto/hollowtentacles: a stroke at a strand across the hollow's way, where along it (strand_strike)
    // 74: the nests line's 73 and proto/hollowtentacles' 69 together (the test build proto/alltest)
    // 59 on proto/depthoil: how far the player's run's time stands at the first meeting with the Depth's oil
    // (TremorOilPayload.stopped)
    // 75: 74 and proto/depthoil's 59 together (the test build proto/alltest)
    // 76 on proto/fixnests: a nest's flinch, the one it held just cut free (nest_heart); when it last squeezed the
    // body it hangs (nest)
    // 76 on proto/depthmeet: whether a Depth run is its player's first trial (TremorDepthPayload.first)
    // 77: proto/fixnests' 76 and proto/depthmeet's 76 together (the test build proto/alltest)
    // 79 on proto/tremorgrowth: how far a grown tremor's hill is drawn out toward its prey, and who that is
    // (TremorStatePayload.stretch, prey)
    // 80 on proto/nestkill: a nest's breath, how it died, when a horn or a bell flared it open (nest_heart)
    // 81 on proto/nestkill: the nest's heart at the bottom of its cup; its roots, the horn's flare gone (nest_heart)
    // 83 on proto/rare: the mimic's sound played back from under the ground, muffled (mimic)
    // 84 on proto/r25-creature: how far apart a tremor's states come, a calm one's slowly (TremorStatePayload.next)
    // 86 on proto/handgrip: the bare hand at a nest's heart (nest_heart; nest_strike's tentacle 9)
    // 87 on proto/260: an overfull node bursts in nine waves (burst)
    // 89: the world heard as the creature hears it (echo)
    // 90: whether the nest's heart torn out is its owner's to keep (nest_heart)

    private static final String PROTOCOL = "90";

    private TremorNetwork() {
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar(PROTOCOL);
        // Handler bodies only run on the client, so client classes are never loaded on a dedicated server.
        registrar.playToClient(TremorStatePayload.TYPE, TremorStatePayload.STREAM_CODEC,
                (payload, context) -> tremor.client.ClientTremor.acceptState(payload));
        registrar.playToClient(TremorShapePayload.TYPE, TremorShapePayload.STREAM_CODEC,
                (payload, context) -> tremor.client.ClientTremor.acceptShape(payload));
        registrar.playToClient(TremorHollowDarkPayload.TYPE, TremorHollowDarkPayload.STREAM_CODEC,
                (payload, context) -> tremor.client.hollow.HollowHush.accept(payload));
        registrar.playToClient(TremorBlackoutPayload.TYPE, TremorBlackoutPayload.STREAM_CODEC,
                (payload, context) -> tremor.client.ClientBlackout.accept(payload));
        registrar.playToClient(TremorAwakeningPayload.TYPE, TremorAwakeningPayload.STREAM_CODEC,
                (payload, context) -> tremor.client.awakening.ClientAwakening.accept(payload));
        registrar.playToClient(TremorStepRipplePayload.TYPE, TremorStepRipplePayload.STREAM_CODEC,
                (payload, context) -> tremor.client.awakening.ClientAwakening.acceptRipple(payload));
        registrar.playToClient(TremorHollowStatePayload.TYPE, TremorHollowStatePayload.STREAM_CODEC,
                (payload, context) -> tremor.client.hollow.ClientHollow.accept(payload));
        registrar.playToClient(TremorHollowDraughtPayload.TYPE, TremorHollowDraughtPayload.STREAM_CODEC,
                (payload, context) -> tremor.client.hollow.HollowDraught.accept(payload));
        registrar.playToClient(TremorMarksPayload.TYPE, TremorMarksPayload.STREAM_CODEC,
                (payload, context) -> tremor.client.MarksCounter.accept(payload));
        registrar.playToClient(TremorWastelandPayload.TYPE, TremorWastelandPayload.STREAM_CODEC,
                (payload, context) -> tremor.client.wasteland.WastelandGround.accept(payload));
        registrar.playToClient(TremorMiragePayload.TYPE, TremorMiragePayload.STREAM_CODEC,
                (payload, context) -> tremor.client.render.MirageRenderer.accept(payload));
        registrar.playToClient(TremorBellyPayload.TYPE, TremorBellyPayload.STREAM_CODEC,
                (payload, context) -> tremor.client.wasteland.BellyEndingClient.accept(payload));
        registrar.playToClient(TremorBellyStainPayload.TYPE, TremorBellyStainPayload.STREAM_CODEC,
                (payload, context) -> tremor.client.wasteland.BellyStainPaint.accept(payload));
        registrar.playToClient(TremorSwallowRingPayload.TYPE, TremorSwallowRingPayload.STREAM_CODEC,
                (payload, context) -> tremor.client.awakening.SwallowRingPaint.accept(payload));
        registrar.playToClient(TremorBurstPayload.TYPE, TremorBurstPayload.STREAM_CODEC,
                (payload, context) -> tremor.client.render.BurstRenderer.accept(payload.scene()));
        registrar.playToClient(TremorEchoPayload.TYPE, TremorEchoPayload.STREAM_CODEC,
                (payload, context) -> tremor.client.echo.EchoView.accept(payload));
        registrar.playToClient(TremorShaftPayload.TYPE, TremorShaftPayload.STREAM_CODEC,
                (payload, context) -> tremor.client.lair.ShaftBlots.accept(payload));
        registrar.playToClient(TremorDepthPayload.TYPE, TremorDepthPayload.STREAM_CODEC,
                (payload, context) -> tremor.client.depth.DepthClient.accept(payload));
        registrar.playToClient(TremorOilPayload.TYPE, TremorOilPayload.STREAM_CODEC,
                (payload, context) -> tremor.client.depth.DepthClient.acceptOil(payload));
        registrar.playToClient(TremorHuntPayload.TYPE, TremorHuntPayload.STREAM_CODEC,
                (payload, context) -> tremor.client.depth.DepthClient.acceptHunt(payload));
        registrar.playToClient(TremorRitualPayload.TYPE, TremorRitualPayload.STREAM_CODEC,
                (payload, context) -> tremor.client.sound.WorldSilence.ritualStill(payload.still()));
        registrar.playToClient(TremorSplashPayload.TYPE, TremorSplashPayload.STREAM_CODEC,
                (payload, context) -> tremor.client.lair.OilSplashes.accept(payload));
        registrar.playToClient(TremorLairPayload.TYPE, TremorLairPayload.STREAM_CODEC,
                (payload, context) -> tremor.client.lair.LairClient.accept(payload));
        registrar.playToClient(TremorVinePayload.TYPE, TremorVinePayload.STREAM_CODEC,
                (payload, context) -> tremor.client.lair.WorldLairClient.acceptScraped(payload));
        registrar.playToClient(TremorNestPayload.TYPE, TremorNestPayload.STREAM_CODEC,
                (payload, context) -> tremor.client.lair.LairNests.accept(payload));
        registrar.playToClient(TremorNestHeartPayload.TYPE, TremorNestHeartPayload.STREAM_CODEC,
                (payload, context) -> tremor.client.lair.LairNests.acceptHeart(payload));
        registrar.playToServer(TremorNestStrikePayload.TYPE, TremorNestStrikePayload.STREAM_CODEC,
                (payload, context) -> tremor.lair.MainNests.strike((net.minecraft.server.level.ServerPlayer) context.player(),
                        payload.id(), payload.cave(), payload.strand(), payload.tentacle(), payload.at()));
        registrar.playToServer(TremorStrandPayload.TYPE, TremorStrandPayload.STREAM_CODEC, (payload, context) -> {
            if (context.player().level().getEntity(payload.id()) instanceof tremor.hollow.parts.HollowPart part) {
                part.cut(context.player(), payload.at());
            }
        });
        registrar.playToClient(TremorCuePayload.TYPE, TremorCuePayload.STREAM_CODEC,
                (payload, context) -> tremor.client.sound.TrialSounds.accept(payload));
        registrar.playToClient(TremorMimicPayload.TYPE, TremorMimicPayload.STREAM_CODEC,
                (payload, context) -> tremor.client.sound.MimicSounds.accept(payload));
        registrar.playToClient(TremorDebugPayload.TYPE, TremorDebugPayload.STREAM_CODEC,
                (payload, context) -> tremor.client.DebugProbeHud.accept(payload));
        registrar.playToServer(TremorUvPayload.TYPE, TremorUvPayload.STREAM_CODEC,
                (payload, context) -> tremor.depth.Depth.onUvKey(context.player(), payload.held()));
        registrar.playToServer(TremorClickPayload.TYPE, TremorClickPayload.STREAM_CODEC,
                (payload, context) -> tremor.hearing.Echolocation.click((net.minecraft.server.level.ServerPlayer) context.player()));
        registrar.playToServer(TremorDepthSkipPayload.TYPE, TremorDepthSkipPayload.STREAM_CODEC,
                (payload, context) -> tremor.depth.Depth.onSkip(context.player()));
        registrar.playToClient(TremorSleuthPayload.TYPE, TremorSleuthPayload.STREAM_CODEC,
                (payload, context) -> tremor.client.render.SleuthRenderer.accept(payload));
        registrar.playToClient(TremorReportPayload.TYPE, TremorReportPayload.STREAM_CODEC,
                (payload, context) -> tremor.client.ProbeReport.accept(payload));
        registrar.playToServer(TremorHollowDrawnPayload.TYPE, TremorHollowDrawnPayload.STREAM_CODEC,
                (payload, context) -> tremor.hollow.HollowManager.clientDrawn(context.player()));
        // The careful pull out of a cache (a mock, easy to remove with tremor.hollow.CarefulPull).
        registrar.playToClient(TremorCachePullPayload.TYPE, TremorCachePullPayload.STREAM_CODEC,
                (payload, context) -> tremor.client.hollow.CachePullClient.accept(payload));
        // The membranes of flesh cut open with a blade (a mock, easy to remove with tremor.hollow.cut).
        registrar.playToClient(TremorMembranePayload.TYPE, TremorMembranePayload.STREAM_CODEC,
                (payload, context) -> tremor.client.hollow.cut.MembraneClient.accept(payload));
        registrar.playToServer(TremorCutPayload.TYPE, TremorCutPayload.STREAM_CODEC,
                (payload, context) -> tremor.hollow.cut.Membranes.onCut(context.player(), payload));
    }
}
