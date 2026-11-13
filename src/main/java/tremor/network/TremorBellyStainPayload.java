package tremor.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import tremor.Tremor;

/**
 * A stain of the belly's oil on the ground ({@code tremor.wasteland.BellyEnding}), drawn by the client pixel by pixel
 * ({@code tremor.client.wasteland.BellyStainPaint}): where it spreads from and when, and when it draws back. Sent again
 * with the same id when it starts drawing back.
 *
 * @param id          the stain, so that a later word about it is about the same one
 * @param x           its middle (blocks); {@code y} about the height of the ground there
 * @param start       the game time it starts spreading
 * @param recede      the game time it starts drawing back, or -1 while it holds
 * @param recedeTicks how long it takes to draw back (0: gone at once)
 * @param hold        the stain's clock stops here (seconds; 0: it runs on to the stain's full reach), and from there it
 *                    runs back as it draws back
 */
public record TremorBellyStainPayload(int id, double x, double y, double z, long start, long recede, int recedeTicks,
                                      float hold)
        implements CustomPacketPayload {
    public static final Type<TremorBellyStainPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "belly_stain"));

    public static final StreamCodec<FriendlyByteBuf, TremorBellyStainPayload> STREAM_CODEC = StreamCodec.ofMember(
            (p, buf) -> {
                buf.writeVarInt(p.id);
                buf.writeDouble(p.x);
                buf.writeDouble(p.y);
                buf.writeDouble(p.z);
                buf.writeLong(p.start);
                buf.writeLong(p.recede);
                buf.writeVarInt(p.recedeTicks);
                buf.writeFloat(p.hold);
            },
            buf -> new TremorBellyStainPayload(buf.readVarInt(), buf.readDouble(), buf.readDouble(), buf.readDouble(),
                    buf.readLong(), buf.readLong(), buf.readVarInt(), buf.readFloat()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
