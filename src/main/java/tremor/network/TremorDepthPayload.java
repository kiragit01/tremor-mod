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
 * @param start      game time the scene started at (the player out of the black); -1: no scene
 * @param visibility how far one sees under water (blocks)
 * @param skin       {@link #FLESH} or {@link #EATEN}
 * @param x          where the player arrived, which the scene is laid out round
 * @param eye        the eye's width (blocks)
 */
public record TremorDepthPayload(long start, int visibility, int skin, double x, double y, double z, double eye)
        implements CustomPacketPayload {
    public static final int EATEN = 0, FLESH = 1;
    public static final TremorDepthPayload INACTIVE = new TremorDepthPayload(-1, 48, EATEN, 0, 0, 0, 12);

    public static final Type<TremorDepthPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "depth"));

    public static final StreamCodec<FriendlyByteBuf, TremorDepthPayload> STREAM_CODEC =
            StreamCodec.ofMember(TremorDepthPayload::write, TremorDepthPayload::read);

    private void write(FriendlyByteBuf buf) {
        buf.writeLong(start);
        buf.writeVarInt(visibility);
        buf.writeVarInt(skin);
        buf.writeDouble(x);
        buf.writeDouble(y);
        buf.writeDouble(z);
        buf.writeDouble(eye);
    }

    private static TremorDepthPayload read(FriendlyByteBuf buf) {
        return new TremorDepthPayload(buf.readLong(), buf.readVarInt(), buf.readVarInt(), buf.readDouble(),
                buf.readDouble(), buf.readDouble(), buf.readDouble());
    }

    public boolean active() {
        return start >= 0;
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
