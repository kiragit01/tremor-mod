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
    // 58: the oil splashes round the living lairs near a player and the spots broken clean (TremorSplashPayload); 59:
    // how far the player's run's time stands at the first meeting with the Depth's oil (TremorOilPayload.stopped)
    private static final String PROTOCOL = "59";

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
        clientbound(id++, TremorCuePayload.class, TremorCuePayload::read,
                payload -> tremor.client.sound.TrialSounds.accept(payload));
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
