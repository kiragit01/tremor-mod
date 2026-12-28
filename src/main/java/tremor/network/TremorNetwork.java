package tremor.network;

import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;
import tremor.Tremor;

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
    // 91: whether the nest's heart torn out is its owner's to keep (nest_heart)

    private static final String PROTOCOL = "91";

    private static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(Tremor.MODID, "main"), () -> PROTOCOL, PROTOCOL::equals, PROTOCOL::equals);

    private TremorNetwork() {
    }

    public static void register() {
        int id = 0;
        // Handler bodies only run on the client, so client classes are never loaded on a dedicated server.
        clientbound(id++, TremorStatePayload.class, TremorStatePayload::read,
                payload -> tremor.client.ClientTremor.acceptState(payload));
        clientbound(id++, TremorShapePayload.class, TremorShapePayload::read,
                payload -> tremor.client.ClientTremor.acceptShape(payload));
        clientbound(id++, TremorHollowDarkPayload.class, TremorHollowDarkPayload::read,
                payload -> tremor.client.hollow.HollowHush.accept(payload));
        clientbound(id++, TremorBlackoutPayload.class, TremorBlackoutPayload::read,
                payload -> tremor.client.ClientBlackout.accept(payload));
        clientbound(id++, TremorAwakeningPayload.class, TremorAwakeningPayload::read,
                payload -> tremor.client.awakening.ClientAwakening.accept(payload));
        clientbound(id++, TremorStepRipplePayload.class, TremorStepRipplePayload::read,
                payload -> tremor.client.awakening.ClientAwakening.acceptRipple(payload));
        clientbound(id++, TremorHollowStatePayload.class, TremorHollowStatePayload::read,
                payload -> tremor.client.hollow.ClientHollow.accept(payload));
        clientbound(id++, TremorHollowDraughtPayload.class, TremorHollowDraughtPayload::read,
                payload -> tremor.client.hollow.HollowDraught.accept(payload));
        clientbound(id++, TremorMarksPayload.class, TremorMarksPayload::read,
                payload -> tremor.client.MarksCounter.accept(payload));
        clientbound(id++, TremorWastelandPayload.class, TremorWastelandPayload::read,
                payload -> tremor.client.wasteland.WastelandGround.accept(payload));
        clientbound(id++, TremorMiragePayload.class, TremorMiragePayload::read,
                payload -> tremor.client.render.MirageRenderer.accept(payload));
        clientbound(id++, TremorBellyPayload.class, TremorBellyPayload::read,
                payload -> tremor.client.wasteland.BellyEndingClient.accept(payload));
        clientbound(id++, TremorBellyStainPayload.class, TremorBellyStainPayload::read,
                payload -> tremor.client.wasteland.BellyStainPaint.accept(payload));
        clientbound(id++, TremorSwallowRingPayload.class, TremorSwallowRingPayload::read,
                payload -> tremor.client.awakening.SwallowRingPaint.accept(payload));
        clientbound(id++, TremorBurstPayload.class, TremorBurstPayload::read,
                payload -> tremor.client.render.BurstRenderer.accept(payload.scene()));
        clientbound(id++, TremorEchoPayload.class, TremorEchoPayload::read,
                payload -> tremor.client.echo.EchoView.accept(payload));
        clientbound(id++, TremorShaftPayload.class, TremorShaftPayload::read,
                payload -> tremor.client.lair.ShaftBlots.accept(payload));
        clientbound(id++, TremorDepthPayload.class, TremorDepthPayload::read,
                payload -> tremor.client.depth.DepthClient.accept(payload));
        clientbound(id++, TremorOilPayload.class, TremorOilPayload::read,
                payload -> tremor.client.depth.DepthClient.acceptOil(payload));
        clientbound(id++, TremorHuntPayload.class, TremorHuntPayload::read,
                payload -> tremor.client.depth.DepthClient.acceptHunt(payload));
        clientbound(id++, TremorRitualPayload.class, TremorRitualPayload::read,
                payload -> tremor.client.sound.WorldSilence.ritualStill(payload.still()));
        clientbound(id++, TremorSplashPayload.class, TremorSplashPayload::read,
                payload -> tremor.client.lair.OilSplashes.accept(payload));
        clientbound(id++, TremorLairPayload.class, TremorLairPayload::read,
                payload -> tremor.client.lair.LairClient.accept(payload));
        clientbound(id++, TremorVinePayload.class, TremorVinePayload::read,
                payload -> tremor.client.lair.WorldLairClient.acceptScraped(payload));
        clientbound(id++, TremorNestPayload.class, TremorNestPayload::read,
                payload -> tremor.client.lair.LairNests.accept(payload));
        clientbound(id++, TremorNestHeartPayload.class, TremorNestHeartPayload::read,
                payload -> tremor.client.lair.LairNests.acceptHeart(payload));
        serverbound(id++, TremorNestStrikePayload.class, TremorNestStrikePayload::read,
                (payload, player) -> tremor.lair.MainNests.strike(player, payload.id(), payload.cave(), payload.strand(),
                        payload.tentacle(), payload.at()));
        serverbound(id++, TremorStrandPayload.class, TremorStrandPayload::read, (payload, player) -> {
            if (player.level().getEntity(payload.id()) instanceof tremor.hollow.parts.HollowPart part) {
                part.cut(player, payload.at());
            }
        });
        clientbound(id++, TremorCuePayload.class, TremorCuePayload::read,
                payload -> tremor.client.sound.TrialSounds.accept(payload));
        clientbound(id++, TremorMimicPayload.class, TremorMimicPayload::read,
                payload -> tremor.client.sound.MimicSounds.accept(payload));
        clientbound(id++, TremorDebugPayload.class, TremorDebugPayload::read,
                payload -> tremor.client.DebugProbeHud.accept(payload));
        serverbound(id++, TremorUvPayload.class, TremorUvPayload::read,
                (payload, player) -> tremor.depth.Depth.onUvKey(player, payload.held()));
        serverbound(id++, TremorDepthSkipPayload.class, TremorDepthSkipPayload::read,
                (payload, player) -> tremor.depth.Depth.onSkip(player));
        clientbound(id++, TremorSleuthPayload.class, TremorSleuthPayload::read,
                payload -> tremor.client.render.SleuthRenderer.accept(payload));
        clientbound(id++, TremorReportPayload.class, TremorReportPayload::read,
                payload -> tremor.client.ProbeReport.accept(payload));
        serverbound(id++, TremorHollowDrawnPayload.class, TremorHollowDrawnPayload::read,
                (payload, player) -> tremor.hollow.HollowManager.clientDrawn(player));
        // The careful pull out of a cache (a mock, easy to remove with tremor.hollow.CarefulPull).
        clientbound(id++, TremorCachePullPayload.class, TremorCachePullPayload::read,
                payload -> tremor.client.hollow.CachePullClient.accept(payload));
        // The membranes of flesh cut open with a blade (a mock, easy to remove with tremor.hollow.cut).
        clientbound(id++, TremorMembranePayload.class, TremorMembranePayload::read,
                payload -> tremor.client.hollow.cut.MembraneClient.accept(payload));
        serverbound(id++, TremorCutPayload.class, TremorCutPayload::read,
                (payload, player) -> tremor.hollow.cut.Membranes.onCut(player, payload));
        serverbound(id++, TremorClickPayload.class, TremorClickPayload::read,
                (payload, player) -> tremor.hearing.Echolocation.click(player));
    }

    /** Sends a message of the client's to the server. */
    public static void sendToServer(TremorPayload payload) {
        CHANNEL.sendToServer(payload);
    }

    public static void sendToPlayer(ServerPlayer player, TremorPayload payload) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), payload);
    }

    public static void sendToPlayersInDimension(ServerLevel level, TremorPayload payload) {
        CHANNEL.send(PacketDistributor.DIMENSION.with(level::dimension), payload);
    }

    /** The players within {@code radius} of the point in {@code level}, but {@code excluded} (may be null). */
    public static void sendToPlayersNear(ServerLevel level, ServerPlayer excluded, double x, double y, double z,
                                         double radius, TremorPayload payload) {
        CHANNEL.send(PacketDistributor.NEAR.with(() -> new PacketDistributor.TargetPoint(excluded, x, y, z, radius,
                level.dimension())), payload);
    }

    private static <T extends TremorPayload> void clientbound(int id, Class<T> type, Function<FriendlyByteBuf, T> read,
                                                              Consumer<T> handler) {
        CHANNEL.messageBuilder(type, id, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(TremorPayload::write)
                .decoder(read)
                .consumerMainThread((payload, context) -> handler.accept(payload))
                .add();
    }

    /** A message of the client's; the handler gets the player who sent it. */
    private static <T extends TremorPayload> void serverbound(int id, Class<T> type, Function<FriendlyByteBuf, T> read,
                                                              BiConsumer<T, ServerPlayer> handler) {
        CHANNEL.messageBuilder(type, id, NetworkDirection.PLAY_TO_SERVER)
                .encoder(TremorPayload::write)
                .decoder(read)
                .consumerMainThread((payload, context) -> handler.accept(payload, context.get().getSender()))
                .add();
    }
}
