package tremor.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import tremor.Tremor;

/**
 * The edge of a grown tremor's swallow, a band of its oil on the ground ({@code tremor.core.shape.SwallowRing}), drawn
 * by the client pixel by pixel ({@code tremor.client.awakening.SwallowRingPaint}). Sent again with the same id when it
 * starts drawing back.
 *
 * @param id     the ring, so that a later word about it is about the same one
 * @param x      the middle of the swallow (blocks); {@code y} the height of the ground there
 * @param edge   how far out the mud reaches (blocks)
 * @param start  the game time it starts running round
 * @param recede the game time it starts drawing back, or -1 while it holds
 */
public record TremorSwallowRingPayload(int id, double x, double y, double z, float edge, long start, long recede)
        implements CustomPacketPayload {
    public static final Type<TremorSwallowRingPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "swallow_ring"));

    public static final StreamCodec<FriendlyByteBuf, TremorSwallowRingPayload> STREAM_CODEC = StreamCodec.ofMember(
            (p, buf) -> {
                buf.writeVarInt(p.id);
                buf.writeDouble(p.x);
                buf.writeDouble(p.y);
                buf.writeDouble(p.z);
                buf.writeFloat(p.edge);
                buf.writeLong(p.start);
                buf.writeLong(p.recede);
            },
            buf -> new TremorSwallowRingPayload(buf.readVarInt(), buf.readDouble(), buf.readDouble(), buf.readDouble(),
                    buf.readFloat(), buf.readLong(), buf.readLong()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
