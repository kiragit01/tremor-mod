package tremor.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import tremor.Tremor;

/**
 * The Depth's scene for its one player's client ({@code tremor.depth.Depth}): the client plays the whole scene from
 * the time it started ({@link tremor.core.depth.DepthMotion}); sent when it starts and whenever a setting changes, and
 * an inactive one at the end.
 *
 * @param start      game time the scene started at (the player out of the black), before the world's first tick for a
 *                   scene moved on in a young world ({@code /tremor depth at}); {@link #NO_SCENE}: no scene
 * @param visibility how far one sees under water (blocks)
 * @param tail       the tail's switches ({@link #TAIL_OFF}, {@link #tailRate})
 * @param x          where the player arrived, which the scene is laid out round
 * @param play       whether the scene goes on into play: the route ({@link tremor.core.depth.DepthRoute}) after the
 *                   first frame
 * @param seed       the route's seed
 * @param chase      game time the creature set off along the route after the player; -1: not yet
 * @param tunnels    game time the player swam into the hole, into the tunnels ({@link tremor.core.depth.DepthTunnels});
 *                   -1: not yet
 * @param first      whether the run is its player's first trial: its tunnels have the first meeting's stretch
 *                   ({@link tremor.core.depth.DepthTunnels#MEET})
 */
public record TremorDepthPayload(long start, int visibility, int tail, double x, double y, double z, boolean play,
                                 long seed, long chase, long tunnels, boolean first)
        implements CustomPacketPayload {
    /** The tail of lagging blocks switched off ({@code /tremor depth tail off}). */
    public static final int TAIL_OFF = 1 << 16;

    /** How many blocks a second the tail sheds ({@code /tremor depth tail <n>}), from bit 17; 0: the default. */
    public static int tailRate(int tail) {
        return tail >>> 17 & 0xFF;
    }

    /** No scene ({@link #start}): a start may be negative (a scene moved on before the world's first tick). */
    public static final long NO_SCENE = Long.MIN_VALUE;

    public static final TremorDepthPayload INACTIVE = new TremorDepthPayload(NO_SCENE, 48, 0, 0, 0, 0, false, 0, -1, -1, false);

    public static final Type<TremorDepthPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "depth"));

    public static final StreamCodec<FriendlyByteBuf, TremorDepthPayload> STREAM_CODEC =
            StreamCodec.ofMember(TremorDepthPayload::write, TremorDepthPayload::read);

    private void write(FriendlyByteBuf buf) {
        buf.writeLong(start);
        buf.writeVarInt(visibility);
        buf.writeVarInt(tail);
        buf.writeDouble(x);
        buf.writeDouble(y);
        buf.writeDouble(z);
        buf.writeBoolean(play);
        buf.writeLong(seed);
        buf.writeLong(chase);
        buf.writeLong(tunnels);
        buf.writeBoolean(first);
    }

    private static TremorDepthPayload read(FriendlyByteBuf buf) {
        return new TremorDepthPayload(buf.readLong(), buf.readVarInt(), buf.readVarInt(), buf.readDouble(),
                buf.readDouble(), buf.readDouble(), buf.readBoolean(), buf.readLong(), buf.readLong(), buf.readLong(),
                buf.readBoolean());
    }

    public boolean active() {
        return start != NO_SCENE;
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
